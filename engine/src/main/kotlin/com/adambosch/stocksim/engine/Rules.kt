package com.adambosch.stocksim.engine

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

val MARKET_ZONE: ZoneId = ZoneId.of("America/New_York")
internal const val PRICE_SCALE = 4
internal const val SHARE_SCALE = 6
internal val ROUNDING = RoundingMode.HALF_UP

fun money(value: BigDecimal): BigDecimal = value.setScale(2, ROUNDING)

sealed interface TradeResult {
    data class Done(val account: Account) : TradeResult
    data class Rejected(val reason: String) : TradeResult
}

/** What an order would do, shown to the user before they confirm it. */
data class Preview(val quantity: BigDecimal, val value: BigDecimal, val cashChange: BigDecimal)

/**
 * All trading rules, as pure functions from one [Account] to the next.
 * Nothing here knows about Android, the network or the clock.
 */
object Rules {
    /** Share of a short's opening value the user puts up, on top of the sale proceeds. */
    val SHORT_DEPOSIT = BigDecimal("0.50")

    /** A short is closed once its locked money is below this multiple of the cost to buy it back. */
    val SHORT_LIMIT = BigDecimal("1.30")

    fun preview(account: Account, symbol: String, type: OrderType, amount: Amount, price: BigDecimal): Result<Preview> {
        fun fail(reason: String) = Result.failure<Preview>(IllegalArgumentException(reason))
        if (price.signum() <= 0) return fail("No price is available for $symbol.")

        val held = account.position(symbol)
        if (held != null && held.side != type.side) {
            return fail(
                if (held.side == Side.SHORT) "You are short $symbol. Close the short first."
                else "You own $symbol. Sell your shares first."
            )
        }
        if (!type.opens && held == null) {
            return fail(if (type == OrderType.SELL) "You do not own $symbol." else "You are not short $symbol.")
        }

        val quantity = when (amount) {
            is Amount.Shares -> amount.quantity.setScale(SHARE_SCALE, RoundingMode.DOWN)
            is Amount.Dollars -> amount.value.divide(price, SHARE_SCALE, RoundingMode.DOWN)
            Amount.All -> if (type.opens) return fail("Enter an amount.") else held!!.quantity
        }
        val value = money(quantity * price)
        if (quantity.signum() <= 0 || value.signum() <= 0) return fail("The amount is too small.")
        if (!type.opens && quantity > held!!.quantity) {
            return fail("You only have ${held.quantity.stripTrailingZeros().toPlainString()} shares.")
        }

        val cashChange = when (type) {
            OrderType.BUY -> value.negate()
            OrderType.SELL -> value
            OrderType.SHORT -> money(value * SHORT_DEPOSIT).negate()
            OrderType.COVER -> share(held!!.locked, quantity, held.quantity) - value
        }
        if (type.opens && account.cash + cashChange < BigDecimal.ZERO) {
            return fail("Not enough cash. This needs \$${cashChange.negate().toPlainString()} and you have \$${account.cash.toPlainString()}.")
        }
        return Result.success(Preview(quantity, value, cashChange))
    }

    fun trade(
        account: Account,
        symbol: String,
        name: String,
        type: OrderType,
        amount: Amount,
        price: BigDecimal,
        time: Instant,
    ): TradeResult {
        val p = preview(account, symbol, type, amount, price).getOrElse { return TradeResult.Rejected(it.message!!) }
        val kind = ActivityKind.valueOf(type.name)
        return TradeResult.Done(
            if (type.opens) open(account, symbol, name, type.side, p, price, time, kind)
            else close(account, symbol, p, price, time, kind)
        )
    }

    private fun open(
        account: Account, symbol: String, name: String, side: Side, p: Preview,
        price: BigDecimal, time: Instant, kind: ActivityKind,
    ): Account {
        val held = account.position(symbol)
        val lock = if (side == Side.SHORT) p.value - p.cashChange else money(BigDecimal.ZERO)
        val next = held?.copy(
            quantity = held.quantity + p.quantity,
            basis = held.basis + p.value,
            locked = held.locked + lock,
        ) ?: Position(symbol, name, side, p.quantity, p.value, lock, time)
        return account
            .copy(cash = account.cash + p.cashChange, positions = account.positions.filter { it.symbol != symbol } + next)
            .log(time, kind, symbol, p.quantity, price, p.cashChange)
    }

    private fun close(
        account: Account, symbol: String, p: Preview,
        price: BigDecimal, time: Instant, kind: ActivityKind, note: String? = null,
    ): Account {
        val held = account.position(symbol)!!
        val basis = share(held.basis, p.quantity, held.quantity)
        val left = held.copy(
            quantity = held.quantity - p.quantity,
            basis = held.basis - basis,
            locked = held.locked - share(held.locked, p.quantity, held.quantity),
        )
        val profit = if (held.side == Side.LONG) p.value - basis else basis - p.value
        val positions = account.positions.mapNotNull {
            if (it.symbol != symbol) it else left.takeIf { l -> l.quantity.signum() > 0 }
        }
        return account.copy(cash = account.cash + p.cashChange, positions = positions)
            .log(time, kind, symbol, p.quantity, price, p.cashChange, profit, note)
    }

    /** The part of [total] that belongs to [part] out of [whole] shares. Closing everything leaves no stray cents. */
    private fun share(total: BigDecimal, part: BigDecimal, whole: BigDecimal): BigDecimal =
        if (part.compareTo(whole) == 0) total else (total * part).divide(whole, 2, ROUNDING)

    /** The price above which a short is closed. */
    fun shortLimitPrice(position: Position): BigDecimal =
        position.locked.divide(position.quantity * SHORT_LIMIT, 2, RoundingMode.DOWN)

    /** Closes every short whose losses passed the limit at the given prices. */
    fun closeRiskyShorts(account: Account, prices: Map<String, BigDecimal>, time: Instant): Account =
        account.positions.filter { it.side == Side.SHORT }.fold(account) { acc, p ->
            val price = prices[p.symbol] ?: return@fold acc
            if (p.locked >= p.quantity * price * SHORT_LIMIT) return@fold acc
            val value = money(p.quantity * price)
            close(
                acc, p.symbol, Preview(p.quantity, value, p.locked - value), price, time,
                ActivityKind.FORCED_COVER, "The price rose past the safety limit, so the short was closed.",
            )
        }

    fun placePending(
        account: Account, symbol: String, name: String, type: OrderType, amount: Amount,
        estimatedPrice: BigDecimal, now: Instant,
    ): TradeResult {
        if (account.pending.any { it.symbol == symbol }) {
            return TradeResult.Rejected("An order for $symbol is already waiting. Cancel it first.")
        }
        preview(account, symbol, type, amount, estimatedPrice).onFailure { return TradeResult.Rejected(it.message!!) }
        val order = PendingOrder(account.nextId, symbol, name, type, amount, now)
        return TradeResult.Done(account.copy(pending = account.pending + order, nextId = account.nextId + 1))
    }

    fun cancelPending(account: Account, id: Long, now: Instant): Account {
        val order = account.pending.find { it.id == id } ?: return account
        return account.copy(pending = account.pending - order)
            .log(now, ActivityKind.CANCELLED, order.symbol, note = "${order.type.label()} order cancelled.")
    }

    /** Fills a waiting order at the opening price, or records why it could not fill. */
    fun fillPending(account: Account, id: Long, price: BigDecimal, time: Instant): Account {
        val order = account.pending.find { it.id == id } ?: return account
        val without = account.copy(pending = account.pending - order)
        return when (val r = trade(without, order.symbol, order.name, order.type, order.amount, price, time)) {
            is TradeResult.Done -> r.account
            is TradeResult.Rejected ->
                without.log(time, ActivityKind.REJECTED, order.symbol, note = "${order.type.label()} order not filled. ${r.reason}")
        }
    }

    /**
     * Applies a split or dividend once. It only counts for positions opened before the ex-date,
     * because later buyers already paid the adjusted price.
     */
    fun applyAction(account: Account, action: CorporateAction): Account {
        if (action.id in account.appliedActions) return account
        val held = account.position(action.symbol) ?: return account
        if (!held.openedAt.atZone(MARKET_ZONE).toLocalDate().isBefore(action.exDate)) return account
        val marked = account.copy(appliedActions = account.appliedActions + action.id)
        val time = action.exDate.atStartOfDay(MARKET_ZONE).toInstant()
        return when (action) {
            is CorporateAction.Dividend -> {
                val total = money(held.quantity * action.perShare)
                val change = if (held.side == Side.LONG) total else total.negate()
                val kind = if (held.side == Side.LONG) ActivityKind.DIVIDEND else ActivityKind.DIVIDEND_CHARGE
                marked.copy(cash = marked.cash + change).log(time, kind, held.symbol, held.quantity, action.perShare, change, change)
            }
            is CorporateAction.Split -> {
                val quantity = (held.quantity * action.newShares).divide(action.oldShares, SHARE_SCALE, RoundingMode.DOWN)
                val symbol = action.newSymbol ?: held.symbol
                if (quantity.signum() <= 0) return marked
                marked.copy(positions = marked.positions.map {
                    if (it.symbol == held.symbol) it.copy(symbol = symbol, quantity = quantity) else it
                }).log(
                    time, ActivityKind.SPLIT, symbol, quantity,
                    note = "${plain(action.newShares)}-for-${plain(action.oldShares)} split.",
                )
            }
        }
    }

    /** Records today's value, replacing an earlier reading from the same day. */
    fun recordValue(account: Account, prices: Map<String, BigDecimal>, benchmark: BigDecimal?, date: LocalDate): Account {
        val value = account.equity(prices) ?: return account
        return account.copy(
            daily = account.daily.filter { it.date != date } + DailyValue(date, value, benchmark),
            benchmarkStart = account.benchmarkStart ?: benchmark,
        )
    }

    private fun plain(v: BigDecimal) = v.stripTrailingZeros().toPlainString()
}

fun OrderType.label() = name.lowercase().replaceFirstChar { it.uppercase() }

private fun Account.log(
    time: Instant, kind: ActivityKind, symbol: String, quantity: BigDecimal? = null, price: BigDecimal? = null,
    cashChange: BigDecimal = BigDecimal.ZERO, profit: BigDecimal? = null, note: String? = null,
) = copy(activity = activity + Activity(nextId, time, kind, symbol, quantity, price, cashChange, profit, note), nextId = nextId + 1)
