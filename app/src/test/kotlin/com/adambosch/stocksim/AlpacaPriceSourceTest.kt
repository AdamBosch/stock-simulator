package com.adambosch.stocksim

import com.adambosch.stocksim.data.AlpacaKeys
import com.adambosch.stocksim.data.AlpacaPriceSource
import com.adambosch.stocksim.data.ChartRange
import com.adambosch.stocksim.data.PriceSourceException
import com.adambosch.stocksim.engine.CorporateAction
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

/** Answers follow the shapes in Alpaca's API reference and official SDK. */
class AlpacaPriceSourceTest {
    private val server = MockWebServer()
    private lateinit var source: AlpacaPriceSource

    @Before fun start() {
        server.start()
        source = AlpacaPriceSource(AlpacaKeys("key", "secret"), server.url("/"), server.url("/")) { Instant.parse("2026-12-30T17:00:00Z") }
    }

    @After fun stop() = server.close()

    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse(code = code, body = body))

    @Test fun `clock reads offset times and sends the keys`() = runBlocking {
        answer("""{"is_open":false,"next_close":"2026-12-31T16:00:00-05:00","next_open":"2026-12-31T09:30:00-05:00","timestamp":"2026-12-30T18:15:22.123456789-05:00"}""")
        val clock = source.clock()
        assertFalse(clock.isOpen)
        assertEquals(Instant.parse("2026-12-31T14:30:00Z"), clock.nextOpen)
        val request = server.takeRequest()
        assertEquals("/v2/clock", request.url.encodedPath)
        assertEquals("key", request.headers["APCA-API-KEY-ID"])
        assertEquals("secret", request.headers["APCA-API-SECRET-KEY"])
    }

    @Test fun `quotes keep exact prices and pick the right previous close`() = runBlocking {
        answer(
            """{
            "SPY":{"latestTrade":{"t":"2026-12-30T16:59:58.123Z","p":687.31},
                   "dailyBar":{"t":"2026-12-30T05:00:00Z","o":685,"c":687.3},"prevDailyBar":{"t":"2026-12-29T05:00:00Z","o":1,"c":684.1}},
            "EARLY":{"latestTrade":{"t":"2026-12-30T13:00:00Z","p":11},
                   "dailyBar":{"t":"2026-12-29T05:00:00Z","o":1,"c":10},"prevDailyBar":{"t":"2026-12-28T05:00:00Z","o":1,"c":9}},
            "QUIET":{"latestTrade":null,"dailyBar":{"t":"2026-12-29T05:00:00Z","o":1,"c":5.5},"prevDailyBar":null},
            "NONE":{"latestTrade":null,"dailyBar":null,"prevDailyBar":null},
            "GONE":null}"""
        )
        val quotes = source.quotes(listOf("SPY", "EARLY", "QUIET", "NONE", "GONE"))
        assertEquals(setOf("SPY", "EARLY", "QUIET"), quotes.keys)
        assertEquals(BigDecimal("687.31"), quotes.getValue("SPY").price)
        assertEquals(BigDecimal("684.1"), quotes.getValue("SPY").previousClose)
        assertEquals(BigDecimal("10"), quotes.getValue("EARLY").previousClose)
        assertEquals(BigDecimal("5.5"), quotes.getValue("QUIET").price)
        assertNull(quotes.getValue("QUIET").previousClose)
        val url = server.takeRequest().url
        assertEquals("iex", url.queryParameter("feed"))
        assertEquals("SPY,EARLY,QUIET,NONE,GONE", url.queryParameter("symbols"))
    }

    @Test fun `day chart keeps only regular hours of the last session`() = runBlocking {
        fun bar(t: String, c: String) = """{"t":"$t","o":1,"h":1,"l":1,"c":$c,"v":1,"n":1,"vw":1}"""
        answer(
            """{"bars":{"SPY":[${bar("2026-12-29T15:00:00Z", "1")},${bar("2026-12-30T14:25:00Z", "2")},
            ${bar("2026-12-30T14:30:00Z", "3")},${bar("2026-12-30T20:55:00Z", "4")},${bar("2026-12-30T21:00:00Z", "5")}]},"next_page_token":null}"""
        )
        assertEquals(listOf("3", "4"), source.chart("SPY", ChartRange.DAY).map { it.close.toString() })
    }

    @Test fun `missing bars mean an empty chart`() = runBlocking {
        answer("""{"bars":{},"next_page_token":null}""")
        assertTrue(source.chart("SPY", ChartRange.YEAR).isEmpty())
    }

    @Test fun `corporate actions follow pages`() = runBlocking {
        answer(
            """{"corporate_actions":{"cash_dividends":[{"id":"d","symbol":"KO","cusip":"x","rate":0.51,"special":false,"foreign":false,"process_date":"2026-12-15","ex_date":"2026-12-01"}],
            "forward_splits":[{"id":"f","symbol":"NVDA","cusip":"x","new_rate":10,"old_rate":1,"process_date":"2026-12-10","ex_date":"2026-12-10"}]},"next_page_token":"next"}"""
        )
        answer(
            """{"corporate_actions":{"reverse_splits":[{"id":"r","symbol":"OLD","new_symbol":"NEW","old_cusip":"x","new_cusip":"y","new_rate":1,"old_rate":20,"process_date":"2026-12-11","ex_date":"2026-12-11"}]},"next_page_token":null}"""
        )
        val found = source.corporateActions(listOf("KO", "NVDA", "OLD"), LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 30))
        assertEquals(
            listOf(
                CorporateAction.Dividend("d", "KO", LocalDate.of(2026, 12, 1), BigDecimal("0.51")),
                CorporateAction.Split("f", "NVDA", LocalDate.of(2026, 12, 10), BigDecimal("10"), BigDecimal("1")),
                CorporateAction.Split("r", "OLD", LocalDate.of(2026, 12, 11), BigDecimal("1"), BigDecimal("20"), "NEW"),
            ), found,
        )
        server.takeRequest()
        assertEquals("next", server.takeRequest().url.queryParameter("page_token"))
    }

    @Test fun `assets leave out untradable and over-the-counter stocks`() = runBlocking {
        fun asset(symbol: String, exchange: String, tradable: Boolean) =
            """{"symbol":"$symbol","name":"$symbol Inc","exchange":"$exchange","tradable":$tradable,"shortable":false,"fractionable":true,"class":"us_equity","status":"active","id":"x","marginable":true}"""
        answer("[${asset("A", "NYSE", true)},${asset("B", "NYSE", false)},${asset("C", "OTC", true)}]")
        val assets = source.assets()
        assertEquals(listOf("A"), assets.map { it.symbol })
        assertFalse(assets.single().shortable)
    }

    @Test fun `failures become readable messages`() {
        fun messageFor(code: Int, body: String = ""): String {
            answer(body, code)
            return assertThrows(PriceSourceException::class.java) { runBlocking { source.clock() } }.message!!
        }
        assertTrue("API keys" in messageFor(403))
        assertTrue("Too many" in messageFor(429))
        assertTrue("does not understand" in messageFor(200, "<html>"))
        assertTrue("does not understand" in messageFor(200, "{}"))
    }
}
