package com.adambosch.stocksim.data

import com.adambosch.stocksim.engine.CorporateAction
import com.adambosch.stocksim.engine.MARKET_ZONE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.util.concurrent.TimeUnit

data class AlpacaKeys(val id: String, val secret: String)

/**
 * Real prices from Alpaca's free Basic plan, using the keys of a paper trading account.
 * Live prices come from the IEX exchange only. The licence covers personal use, not showing prices to others.
 */
class AlpacaPriceSource(
    private val keys: AlpacaKeys,
    private val dataUrl: HttpUrl = "https://data.alpaca.markets/".toHttpUrl(),
    private val tradingUrl: HttpUrl = "https://paper-api.alpaca.markets/".toHttpUrl(),
    private val now: () -> Instant = Instant::now,
) : PriceSource {
    override val isSample = false

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .build()

    override suspend fun clock(): MarketClock = get(tradingUrl, "v2/clock") {
        val o = it.jsonObject
        MarketClock(o.time("timestamp"), o.text("is_open") == "true", o.time("next_open"))
    }

    override suspend fun quotes(symbols: Collection<String>): Map<String, Quote> {
        if (symbols.isEmpty()) return emptyMap()
        val params = mapOf("symbols" to symbols.distinct().joinToString(","), "feed" to "iex")
        return get(dataUrl, "v2/stocks/snapshots", params) { json ->
            json.jsonObject.mapNotNull { (symbol, value) ->
                (value as? JsonObject)?.let { quote(symbol, it) }?.let { symbol to it }
            }.toMap()
        }
    }

    private fun quote(symbol: String, o: JsonObject): Quote? {
        val trade = o["latestTrade"] as? JsonObject
        val daily = o["dailyBar"] as? JsonObject
        val previous = o["prevDailyBar"] as? JsonObject
        val price = trade?.decimal("p")?.takeIf { it.signum() > 0 } ?: daily?.decimal("c") ?: return null
        val time = (trade ?: daily)!!.time("t")
        // Before the open, "dailyBar" still describes the last session, so that session's close is the reference.
        val dailyIsOlder = daily != null && daily.time("t").marketDate() < time.marketDate()
        return Quote(symbol, price, (if (dailyIsOlder) daily else previous)?.decimal("c"), time)
    }

    override suspend fun chart(symbol: String, range: ChartRange): List<Bar> {
        val today = now().marketDate()
        val (timeframe, start) = when (range) {
            ChartRange.DAY -> "5Min" to today.minusDays(6)
            ChartRange.MONTH -> "1Day" to today.minusMonths(1)
            ChartRange.YEAR -> "1Day" to today.minusYears(1)
            ChartRange.FIVE_YEARS -> "1Week" to today.minusYears(5)
        }
        // No feed or end date: the free plan then serves all exchanges, up to 15 minutes ago.
        val bars = bars(symbol, timeframe, start, mapOf("adjustment" to "split"))
        if (range != ChartRange.DAY) return bars
        val regular = bars.filter {
            val t = it.time.atZone(MARKET_ZONE).toLocalTime()
            t >= LocalTime.of(9, 30) && t < LocalTime.of(16, 0)
        }
        val session = regular.lastOrNull()?.time?.marketDate()
        return regular.filter { it.time.marketDate() == session }
    }

    override suspend fun dailyBars(symbol: String, from: LocalDate) =
        bars(symbol, "1Day", from, mapOf("adjustment" to "raw", "feed" to "iex"))

    private suspend fun bars(symbol: String, timeframe: String, start: LocalDate, extra: Map<String, String>): List<Bar> {
        val params = mapOf("symbols" to symbol, "timeframe" to timeframe, "start" to start.toString(), "limit" to "10000") + extra
        return get(dataUrl, "v2/stocks/bars", params) { json ->
            ((json.jsonObject["bars"] as? JsonObject)?.get(symbol)?.jsonArray).orEmpty().map {
                val o = it.jsonObject
                Bar(o.time("t"), o.decimal("o")!!, o.decimal("c")!!)
            }
        }
    }

    override suspend fun corporateActions(
        symbols: Collection<String>, from: LocalDate, to: LocalDate,
    ): List<CorporateAction> {
        if (symbols.isEmpty()) return emptyList()
        val found = mutableListOf<CorporateAction>()
        var page: String? = null
        do {
            val params = buildMap {
                put("symbols", symbols.distinct().joinToString(","))
                put("types", "cash_dividend,forward_split,reverse_split")
                put("start", from.toString())
                put("end", to.toString())
                put("limit", "1000")
                page?.let { put("page_token", it) }
            }
            page = get(dataUrl, "v1/corporate-actions", params) { json ->
                val groups = json.jsonObject["corporate_actions"] as? JsonObject
                fun each(name: String, read: (JsonObject) -> CorporateAction) =
                    (groups?.get(name)?.jsonArray).orEmpty().mapTo(found) { read(it.jsonObject) }
                each("cash_dividends") {
                    CorporateAction.Dividend(it.text("id")!!, it.text("symbol")!!, it.date("ex_date"), it.decimal("rate")!!)
                }
                each("forward_splits", ::split)
                each("reverse_splits", ::split)
                json.jsonObject.text("next_page_token")
            }
        } while (page != null)
        return found
    }

    private fun split(o: JsonObject) = CorporateAction.Split(
        o.text("id")!!, o.text("symbol")!!, o.date("ex_date"),
        o.decimal("new_rate")!!, o.decimal("old_rate")!!, o.text("new_symbol")?.takeIf { it.isNotBlank() },
    )

    override suspend fun assets(): List<Asset> =
        get(tradingUrl, "v2/assets", mapOf("status" to "active", "asset_class" to "us_equity")) { json ->
            json.jsonArray.map { it.jsonObject }
                .filter { it.text("tradable") == "true" && it.text("exchange") != "OTC" }
                .map { Asset(it.text("symbol")!!, it.text("name").orEmpty(), it.text("shortable") == "true") }
        }

    private suspend fun <T> get(
        base: HttpUrl, path: String, params: Map<String, String> = emptyMap(), read: (JsonElement) -> T,
    ): T = withContext(Dispatchers.IO) {
        val url = base.newBuilder().addPathSegments(path)
            .apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        val request = Request.Builder().url(url)
            .header("APCA-API-KEY-ID", keys.id)
            .header("APCA-API-SECRET-KEY", keys.secret)
            .build()
        val body = try {
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw PriceSourceException(explain(response.code))
                response.body.string()
            }
        } catch (e: IOException) {
            throw PriceSourceException("Could not reach Alpaca. Check your internet connection.", e)
        }
        try {
            read(Json.parseToJsonElement(body))
        } catch (e: Exception) {
            if (e is SerializationException || e is RuntimeException) {
                throw PriceSourceException("Alpaca sent an answer this app does not understand.", e)
            }
            throw e
        }
    }

    private fun explain(code: Int) = when (code) {
        401, 403 -> "Alpaca refused the request. Check your API keys in Settings."
        429 -> "Too many requests to Alpaca. Prices will update again in a minute."
        else -> "Alpaca had a problem (code $code). Try again soon."
    }
}

internal fun Instant.marketDate(): LocalDate = atZone(MARKET_ZONE).toLocalDate()

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.decimal(key: String): BigDecimal? = text(key)?.toBigDecimalOrNull()
private fun JsonObject.time(key: String): Instant = OffsetDateTime.parse(getValue(key).jsonPrimitive.content).toInstant()
private fun JsonObject.date(key: String): LocalDate = LocalDate.parse(getValue(key).jsonPrimitive.content)
