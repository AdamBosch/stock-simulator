package com.adambosch.stocksim.data

import com.adambosch.stocksim.engine.CorporateAction
import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

@Serializable
data class Asset(val symbol: String, val name: String, val shortable: Boolean = true)

data class Quote(val symbol: String, val price: BigDecimal, val previousClose: BigDecimal?, val time: Instant)

data class Bar(val time: Instant, val open: BigDecimal, val close: BigDecimal)

data class MarketClock(val now: Instant, val isOpen: Boolean, val nextOpen: Instant?)

enum class ChartRange(val label: String) { DAY("1D"), MONTH("1M"), YEAR("1Y"), FIVE_YEARS("5Y") }

/** Where prices come from. Changing data provider means writing one more of these. */
interface PriceSource {
    val isSample: Boolean

    suspend fun clock(): MarketClock

    /** Latest prices. Symbols without a price are left out. */
    suspend fun quotes(symbols: Collection<String>): Map<String, Quote>

    suspend fun chart(symbol: String, range: ChartRange): List<Bar>

    /** Unadjusted daily bars from [from] until now, used to fill orders at the opening price. */
    suspend fun dailyBars(symbol: String, from: LocalDate): List<Bar>

    suspend fun corporateActions(symbols: Collection<String>, from: LocalDate, to: LocalDate): List<CorporateAction>

    /** Every stock and fund that can be traded. */
    suspend fun assets(): List<Asset>
}

/** A failure with a message that can be shown to the user as it is. */
class PriceSourceException(message: String, cause: Throwable? = null) : Exception(message, cause)

const val BENCHMARK = "SPY"

val INDEX_FUNDS = listOf(
    Asset("SPY", "S&P 500 (SPDR ETF)"),
    Asset("QQQ", "Nasdaq-100 (Invesco ETF)"),
    Asset("DIA", "Dow Jones Industrial Average (SPDR ETF)"),
    Asset("IWM", "Russell 2000 small companies (iShares ETF)"),
    Asset("VTI", "Total US stock market (Vanguard ETF)"),
)

val POPULAR_STOCKS = listOf(
    Asset("AAPL", "Apple"),
    Asset("MSFT", "Microsoft"),
    Asset("NVDA", "NVIDIA"),
    Asset("GOOGL", "Alphabet"),
    Asset("AMZN", "Amazon"),
    Asset("META", "Meta Platforms"),
    Asset("TSLA", "Tesla"),
    Asset("NFLX", "Netflix"),
    Asset("AMD", "Advanced Micro Devices"),
    Asset("DIS", "Walt Disney"),
    Asset("KO", "Coca-Cola"),
    Asset("JPM", "JPMorgan Chase"),
)
