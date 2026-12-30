package com.adambosch.stocksim.ui

import com.adambosch.stocksim.engine.MARKET_ZONE
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val MINUS = "\u2212"

fun dollars(value: BigDecimal): String {
    val text = NumberFormat.getCurrencyInstance(Locale.US).format(value.abs())
    return if (value.signum() < 0) MINUS + text else text
}

fun signedDollars(value: BigDecimal) = if (value.signum() > 0) "+" + dollars(value) else dollars(value)

fun signedPercent(change: BigDecimal, base: BigDecimal): String {
    if (base.signum() == 0) return "0.00%"
    val percent = change.multiply(BigDecimal(100)).divide(base, 2, RoundingMode.HALF_UP)
    val sign = when (percent.signum()) { 1 -> "+"; -1 -> MINUS; else -> "" }
    return "$sign${percent.abs().toPlainString()}%"
}

fun shareCount(quantity: BigDecimal): String {
    val text = quantity.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    return if (text == "1") "1 share" else "$text shares"
}

fun age(time: Instant, now: Instant): String {
    val d = Duration.between(time, now)
    return when {
        d.toMinutes() < 1 -> "just now"
        d.toHours() < 1 -> "${d.toMinutes()} min ago"
        d.toDays() < 1 -> "${d.toHours()} h ago"
        else -> dayText(time)
    }
}

private val dayFormat = DateTimeFormatter.ofPattern("MMM d", Locale.US)
private val momentFormat = DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.US)
private val openFormat = DateTimeFormatter.ofPattern("EEE h:mm a", Locale.US)

fun dayText(time: Instant): String = dayFormat.format(time.atZone(MARKET_ZONE))
fun momentText(time: Instant): String = momentFormat.format(time.atZone(ZoneId.systemDefault()))
fun openText(time: Instant): String = openFormat.format(time.atZone(ZoneId.systemDefault()))
