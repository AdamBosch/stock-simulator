package com.adambosch.stocksim.engine

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

object DecimalSerializer : KSerializer<BigDecimal> {
    override val descriptor = PrimitiveSerialDescriptor("Decimal", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: BigDecimal) = encoder.encodeString(value.toPlainString())
    override fun deserialize(decoder: Decoder) = BigDecimal(decoder.decodeString())
}

object InstantSerializer : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("Instant", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): Instant = Instant.parse(decoder.decodeString())
}

object LocalDateSerializer : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor("LocalDate", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
}

/** Exact decimal. Money and share counts never touch floating point. */
typealias Decimal = @Serializable(DecimalSerializer::class) BigDecimal
typealias Time = @Serializable(InstantSerializer::class) Instant
typealias Day = @Serializable(LocalDateSerializer::class) LocalDate

enum class Side { LONG, SHORT }

enum class OrderType(val side: Side, val opens: Boolean) {
    BUY(Side.LONG, true),
    SELL(Side.LONG, false),
    SHORT(Side.SHORT, true),
    COVER(Side.SHORT, false),
}

/** How much to trade: a share count, a dollar amount, or everything held. */
@Serializable
sealed interface Amount {
    @Serializable
    data class Shares(val quantity: Decimal) : Amount

    @Serializable
    data class Dollars(val value: Decimal) : Amount

    @Serializable
    data object All : Amount
}

/**
 * An open position. [quantity] is always positive; [side] gives the direction.
 *
 * [basis] is what the shares cost (long) or what they sold for (short).
 * [locked] is the money held for a short: the sale proceeds plus the user's own deposit. Zero for longs.
 */
@Serializable
data class Position(
    val symbol: String,
    val name: String,
    val side: Side,
    val quantity: Decimal,
    val basis: Decimal,
    val locked: Decimal,
    val openedAt: Time,
) {
    val averagePrice: BigDecimal get() = basis.divide(quantity, PRICE_SCALE, ROUNDING)

    /** What this position adds to the account's total value at [price]. */
    fun equity(price: BigDecimal): BigDecimal {
        val market = money(quantity * price)
        return if (side == Side.LONG) market else locked - market
    }

    fun profit(price: BigDecimal): BigDecimal {
        val market = money(quantity * price)
        return if (side == Side.LONG) market - basis else basis - market
    }
}

/** An order placed while the market was closed. It fills at the next open. */
@Serializable
data class PendingOrder(
    val id: Long,
    val symbol: String,
    val name: String,
    val type: OrderType,
    val amount: Amount,
    val placedAt: Time,
)

enum class ActivityKind {
    BUY, SELL, SHORT, COVER, FORCED_COVER, DIVIDEND, DIVIDEND_CHARGE, SPLIT, REJECTED, CANCELLED
}

/** One line of account history. [cashChange] sums to the change in cash since the account started. */
@Serializable
data class Activity(
    val id: Long,
    val time: Time,
    val kind: ActivityKind,
    val symbol: String,
    val quantity: Decimal? = null,
    val price: Decimal? = null,
    val cashChange: Decimal = BigDecimal.ZERO,
    val profit: Decimal? = null,
    val note: String? = null,
)

/** Account value on one day, with the S&P 500 fund's price for comparison. */
@Serializable
data class DailyValue(val date: Day, val value: Decimal, val benchmarkPrice: Decimal? = null)

@Serializable
data class Account(
    val startingCash: Decimal,
    val startedAt: Time,
    val cash: Decimal,
    val positions: List<Position> = emptyList(),
    val pending: List<PendingOrder> = emptyList(),
    val activity: List<Activity> = emptyList(),
    val daily: List<DailyValue> = emptyList(),
    val benchmarkStart: Decimal? = null,
    val appliedActions: Set<String> = emptySet(),
    val nextId: Long = 1,
) {
    fun position(symbol: String) = positions.find { it.symbol == symbol }

    /** Total value, or null while a held symbol has no price yet. */
    fun equity(prices: Map<String, BigDecimal>): BigDecimal? =
        positions.fold(cash) { total, p -> total + p.equity(prices[p.symbol] ?: return null) }

    companion object {
        val DEFAULT_CASH = BigDecimal("5000.00")

        fun new(now: Instant, cash: BigDecimal = DEFAULT_CASH) =
            Account(startingCash = money(cash), startedAt = now, cash = money(cash))
    }
}

/** A split or cash dividend announced by the company. */
sealed interface CorporateAction {
    val id: String
    val symbol: String
    val exDate: LocalDate

    data class Dividend(
        override val id: String,
        override val symbol: String,
        override val exDate: LocalDate,
        val perShare: BigDecimal,
    ) : CorporateAction

    data class Split(
        override val id: String,
        override val symbol: String,
        override val exDate: LocalDate,
        val newShares: BigDecimal,
        val oldShares: BigDecimal,
        val newSymbol: String? = null,
    ) : CorporateAction
}
