package com.adambosch.stocksim.data

import com.adambosch.stocksim.engine.CorporateAction
import com.adambosch.stocksim.engine.MARKET_ZONE
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.absoluteValue
import kotlin.math.exp
import kotlin.math.sin

/** Made-up prices that always move, so the app can be tried without a data key. The market never closes. */
class SamplePriceSource(private val now: () -> Instant = Instant::now) : PriceSource {
    override val isSample = true

    override suspend fun clock() = MarketClock(now(), isOpen = true, nextOpen = null)

    override suspend fun quotes(symbols: Collection<String>): Map<String, Quote> {
        val time = now()
        val midnight = time.atZone(MARKET_ZONE).toLocalDate().atStartOfDay(MARKET_ZONE).toInstant()
        return symbols.associateWith { Quote(it, price(it, time), price(it, midnight), time) }
    }

    override suspend fun chart(symbol: String, range: ChartRange): List<Bar> {
        val (span, count) = when (range) {
            ChartRange.DAY -> Duration.ofHours(6) to 72
            ChartRange.MONTH -> Duration.ofDays(30) to 22
            ChartRange.YEAR -> Duration.ofDays(365) to 250
            ChartRange.FIVE_YEARS -> Duration.ofDays(5 * 365) to 260
        }
        val end = now()
        val step = span.dividedBy(count.toLong())
        return (count downTo 0).map { bar(symbol, end - step.multipliedBy(it.toLong())) }
    }

    override suspend fun dailyBars(symbol: String, from: LocalDate) =
        generateSequence(from) { it.plusDays(1) }
            .map { it.atTime(9, 30).atZone(MARKET_ZONE).toInstant() }
            .takeWhile { it <= now() }
            .map { bar(symbol, it) }.toList()

    override suspend fun corporateActions(symbols: Collection<String>, from: LocalDate, to: LocalDate) =
        emptyList<CorporateAction>()

    override suspend fun assets() = INDEX_FUNDS + POPULAR_STOCKS

    private fun bar(symbol: String, time: Instant) = price(symbol, time).let { Bar(time, it, it) }

    /** A sum of slow and fast waves, seeded by the symbol: repeatable, but not obviously regular. */
    private fun price(symbol: String, time: Instant): BigDecimal {
        val seed = symbol.fold(7) { h, c -> h * 31 + c.code }.absoluteValue
        val days = time.toEpochMilli() / 86_400_000.0
        fun wave(period: Double, size: Double, n: Int) = size * sin(2 * PI * (days / period + (seed / (n * 13 + 1)) % 97 / 97.0))
        val move = wave(900.0, 0.25, 1) + wave(170.0, 0.10, 2) + wave(31.0, 0.05, 3) + wave(6.3, 0.02, 4) +
            wave(0.9, 0.008, 5) + wave(0.13, 0.004, 6) + wave(0.021, 0.002, 7) + wave(0.0013, 0.0008, 8)
        val base = 40.0 + seed % 360
        return BigDecimal(base * exp(move)).setScale(2, RoundingMode.HALF_UP)
    }
}
