package com.adambosch.stocksim.data

import com.adambosch.stocksim.engine.Account
import com.adambosch.stocksim.engine.Amount
import com.adambosch.stocksim.engine.MARKET_ZONE
import com.adambosch.stocksim.engine.OrderType
import com.adambosch.stocksim.engine.PendingOrder
import com.adambosch.stocksim.engine.Rules
import com.adambosch.stocksim.engine.TradeResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.math.BigDecimal
import java.time.Instant

data class SimState(
    val account: Account,
    val quotes: Map<String, Quote> = emptyMap(),
    val clock: MarketClock? = null,
    val updatedAt: Instant? = null,
    val error: String? = null,
) {
    val prices: Map<String, BigDecimal> get() = quotes.mapValues { it.value.price }
}

sealed interface OrderOutcome {
    data object Filled : OrderOutcome
    data object Waiting : OrderOutcome
    data class Rejected(val reason: String) : OrderOutcome
}

/**
 * Joins the trading rules to a price source and a saved account.
 * Everything that changes the account runs under one lock and catches up on missed events first.
 */
class Simulator(
    val source: PriceSource,
    private val file: AccountFile,
    private val now: () -> Instant = Instant::now,
) {
    private val lock = Mutex()
    private val _state = MutableStateFlow(SimState(file.load() ?: Account.new(now())))
    val state: StateFlow<SimState> = _state.asStateFlow()

    /** Updates prices and applies whatever happened since the last visit. Returns false on failure. */
    suspend fun sync(): Boolean = lock.withLock {
        try {
            catchUp()
            true
        } catch (e: PriceSourceException) {
            _state.update { it.copy(error = e.message) }
            false
        }
    }

    suspend fun loadQuotes(symbols: Collection<String>) {
        try {
            val quotes = source.quotes(symbols)
            _state.update { it.copy(quotes = it.quotes + quotes) }
        } catch (e: PriceSourceException) {
            _state.update { it.copy(error = e.message) }
        }
    }

    suspend fun order(symbol: String, name: String, type: OrderType, amount: Amount): OrderOutcome = lock.withLock {
        try {
            catchUp(extra = symbol)
        } catch (e: PriceSourceException) {
            return OrderOutcome.Rejected(e.message!!)
        }
        val state = _state.value
        val quote = state.quotes[symbol] ?: return OrderOutcome.Rejected("No price is available for $symbol.")
        val open = state.clock!!.isOpen
        val result =
            if (open) Rules.trade(state.account, symbol, name, type, amount, quote.price, now())
            else Rules.placePending(state.account, symbol, name, type, amount, quote.price, now())
        when (result) {
            is TradeResult.Rejected -> OrderOutcome.Rejected(result.reason)
            is TradeResult.Done -> {
                commit(recordValue(result.account, state.quotes))
                if (open) OrderOutcome.Filled else OrderOutcome.Waiting
            }
        }
    }

    suspend fun cancel(orderId: Long) = lock.withLock { commit(Rules.cancelPending(_state.value.account, orderId, now())) }

    suspend fun reset() = lock.withLock { commit(Account.new(now())) }

    private suspend fun catchUp(extra: String? = null) {
        val clock = source.clock()
        val start = _state.value.account
        var account = applyMissedEvents(start)

        val wanted = account.positions.map { it.symbol } + account.pending.map { it.symbol } + BENCHMARK + listOfNotNull(extra)
        val fresh = source.quotes(wanted)
        val quotes = _state.value.quotes + fresh
        if (clock.isOpen) account = Rules.closeRiskyShorts(account, fresh.mapValues { it.value.price }, now())
        account = recordValue(account, quotes)

        if (account != start) commit(account)
        _state.update { it.copy(quotes = quotes, clock = clock, updatedAt = now(), error = null) }
    }

    /** Fills waiting orders and applies splits and dividends in the order they happened. */
    private suspend fun applyMissedEvents(start: Account): Account {
        val symbols = (start.positions.map { it.symbol } + start.pending.map { it.symbol }).distinct()
        if (symbols.isEmpty()) return start

        val firstDay = (start.positions.map { it.openedAt } + start.pending.map { it.placedAt }).min().marketDate()
        // Actions are sometimes published late. Applied ones are remembered, so looking back twice is harmless.
        val from = maxOf(firstDay, (start.daily.lastOrNull()?.date ?: firstDay).minusDays(LOOK_BACK_DAYS))
        val actions = source.corporateActions(symbols, from, now().marketDate())
            .filter { it.exDate <= now().marketDate() }
            .map { a -> a.exDate.atStartOfDay(MARKET_ZONE).toInstant() to { acc: Account -> Rules.applyAction(acc, a) } }

        val fills = start.pending.mapNotNull { order ->
            openingAfter(order)?.let { (time, price) ->
                time to { acc: Account -> Rules.fillPending(acc, order.id, price, time) }
            }
        }
        return (actions + fills).sortedBy { it.first }.fold(start) { acc, (_, apply) -> apply(acc) }
    }

    private suspend fun openingAfter(order: PendingOrder): Pair<Instant, BigDecimal>? =
        source.dailyBars(order.symbol, order.placedAt.marketDate())
            .map { it.time.marketDate().atTime(9, 30).atZone(MARKET_ZONE).toInstant() to it.open }
            .firstOrNull { (open, _) -> open >= order.placedAt && open <= now() }

    /** Values belong to the day of the latest benchmark trade, so a weekend visit updates Friday. */
    private fun recordValue(account: Account, quotes: Map<String, Quote>): Account {
        val benchmark = quotes[BENCHMARK] ?: return account
        return Rules.recordValue(account, quotes.mapValues { it.value.price }, benchmark.price, benchmark.time.marketDate())
    }

    private fun commit(account: Account) {
        file.save(account)
        _state.update { it.copy(account = account) }
    }

    private companion object {
        const val LOOK_BACK_DAYS = 14L
    }
}
