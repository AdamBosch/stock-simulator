package com.adambosch.stocksim

import com.adambosch.stocksim.data.AccountFile
import com.adambosch.stocksim.data.Asset
import com.adambosch.stocksim.data.Bar
import com.adambosch.stocksim.data.ChartRange
import com.adambosch.stocksim.data.MarketClock
import com.adambosch.stocksim.data.OrderOutcome
import com.adambosch.stocksim.data.PriceSource
import com.adambosch.stocksim.data.PriceSourceException
import com.adambosch.stocksim.data.Quote
import com.adambosch.stocksim.data.Simulator
import com.adambosch.stocksim.engine.ActivityKind
import com.adambosch.stocksim.engine.Amount
import com.adambosch.stocksim.engine.CorporateAction
import com.adambosch.stocksim.engine.OrderType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

class SimulatorTest {
    @get:Rule val folder = TemporaryFolder()

    private var now = Instant.parse("2026-12-14T15:00:00Z") // Monday, market open
    private lateinit var file: File
    private lateinit var simulator: Simulator

    private val source = object : PriceSource {
        override val isSample = false
        var open = true
        var broken = false
        val prices = mutableMapOf("SPY" to "600", "ABC" to "100")
        var days = emptyList<Bar>()
        var actions = emptyList<CorporateAction>()

        override suspend fun clock() = if (broken) throw PriceSourceException("offline") else MarketClock(now, open, null)
        override suspend fun quotes(symbols: Collection<String>) = symbols.distinct().mapNotNull { s ->
            prices[s]?.let { s to Quote(s, BigDecimal(it), null, now) }
        }.toMap()
        override suspend fun chart(symbol: String, range: ChartRange) = emptyList<Bar>()
        override suspend fun dailyBars(symbol: String, from: LocalDate) = days
        override suspend fun corporateActions(symbols: Collection<String>, from: LocalDate, to: LocalDate) =
            actions.filter { it.symbol in symbols && it.exDate >= from && it.exDate <= to }
        override suspend fun assets() = emptyList<Asset>()
    }

    @Before fun setUp() {
        file = File(folder.root, "account.json")
        simulator = newSimulator()
    }

    private fun newSimulator() = Simulator(source, AccountFile(file)) { now }
    private val account get() = simulator.state.value.account
    private fun shares(n: Int) = Amount.Shares(BigDecimal(n))
    private fun day(date: String, open: String) = Bar(Instant.parse("${date}T05:00:00Z"), BigDecimal(open), BigDecimal(open))
    private fun assertCash(expected: String) = assertEquals(0, BigDecimal(expected).compareTo(account.cash))

    @Test fun `an open-market order fills and is still there after a restart`() = runBlocking {
        assertEquals(OrderOutcome.Filled, simulator.order("ABC", "Abc", OrderType.BUY, shares(10)))
        assertCash("4000")
        val before = account
        simulator = newSimulator()
        assertEquals(before, account)
    }

    @Test fun `a night order fills at the next opening price, not at today's`() = runBlocking {
        source.open = false
        now = Instant.parse("2026-12-14T23:00:00Z")
        assertEquals(OrderOutcome.Waiting, simulator.order("ABC", "Abc", OrderType.BUY, shares(10)))
        source.days = listOf(day("2026-12-14", "90"))
        simulator.sync()
        assertEquals(1, account.pending.size)

        // The app stays closed for two days.
        now = Instant.parse("2026-12-16T18:00:00Z")
        source.days += listOf(day("2026-12-15", "110"), day("2026-12-16", "130"))
        simulator.sync()
        assertCash("3900")
        assertEquals(Instant.parse("2026-12-15T14:30:00Z"), account.positions.single().openedAt)
    }

    @Test fun `an order placed before the open waits until 9 30`() = runBlocking {
        source.open = false
        now = Instant.parse("2026-12-14T13:00:00Z")
        simulator.order("ABC", "Abc", OrderType.BUY, shares(1))
        source.days = listOf(day("2026-12-14", "105"))
        simulator.sync()
        assertEquals(1, account.pending.size)
        now = Instant.parse("2026-12-14T14:30:00Z")
        simulator.sync()
        assertCash("4895")
    }

    @Test fun `a split is applied before the short safety check`() = runBlocking {
        simulator.order("ABC", "Abc", OrderType.SHORT, shares(10))
        now = Instant.parse("2026-12-15T15:00:00Z")
        source.prices["ABC"] = "1000"
        source.actions = listOf(CorporateAction.Split("s", "ABC", LocalDate.of(2026, 12, 15), BigDecimal(1), BigDecimal(10)))
        simulator.sync()
        assertEquals(0, BigDecimal.ONE.compareTo(account.positions.single().quantity))
        simulator.sync()
        assertEquals(1, account.activity.count { it.kind == ActivityKind.SPLIT })
    }

    @Test fun `risky shorts close only while the market is open`() = runBlocking {
        simulator.order("ABC", "Abc", OrderType.SHORT, shares(10))
        source.prices["ABC"] = "120"
        source.open = false
        simulator.sync()
        assertEquals(1, account.positions.size)
        source.open = true
        simulator.sync()
        assertTrue(account.positions.isEmpty())
        assertCash("4800")
    }

    @Test fun `being offline changes nothing and shows why`() = runBlocking {
        source.broken = true
        assertFalse(simulator.sync())
        assertEquals("offline", simulator.state.value.error)
        assertEquals(OrderOutcome.Rejected("offline"), simulator.order("ABC", "Abc", OrderType.BUY, shares(1)))
        assertCash("5000")
        source.broken = false
        assertTrue(simulator.sync())
        assertEquals(null, simulator.state.value.error)
    }

    @Test fun `reset brings back the starting money`() = runBlocking {
        simulator.order("ABC", "Abc", OrderType.BUY, shares(10))
        simulator.reset()
        assertCash("5000")
        assertTrue(account.positions.isEmpty() && account.activity.isEmpty())
    }
}
