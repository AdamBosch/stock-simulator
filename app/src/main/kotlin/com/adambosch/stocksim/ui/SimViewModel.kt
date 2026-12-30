package com.adambosch.stocksim.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.adambosch.stocksim.SimApp
import com.adambosch.stocksim.data.AlpacaKeys
import com.adambosch.stocksim.data.AlpacaPriceSource
import com.adambosch.stocksim.data.Asset
import com.adambosch.stocksim.data.BENCHMARK
import com.adambosch.stocksim.data.Bar
import com.adambosch.stocksim.data.ChartRange
import com.adambosch.stocksim.data.INDEX_FUNDS
import com.adambosch.stocksim.data.OrderOutcome
import com.adambosch.stocksim.data.POPULAR_STOCKS
import com.adambosch.stocksim.data.PriceSourceException
import com.adambosch.stocksim.data.Quote
import com.adambosch.stocksim.data.SimState
import com.adambosch.stocksim.data.Simulator
import com.adambosch.stocksim.engine.Amount
import com.adambosch.stocksim.engine.OrderType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SimViewModel(app: Application) : AndroidViewModel(app) {
    private val sim = app as SimApp
    private val simulator: Simulator get() = sim.simulator.value

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<SimState> = sim.simulator.flatMapLatest { it.state }
        .stateIn(viewModelScope, SharingStarted.Eagerly, simulator.state.value)

    val isSample: Boolean get() = simulator.source.isSample

    suspend fun sync() = simulator.sync()

    suspend fun loadQuotes(symbols: Collection<String>) = simulator.loadQuotes(symbols)

    suspend fun order(asset: Asset, type: OrderType, amount: Amount): OrderOutcome =
        simulator.order(asset.symbol, asset.name, type, amount)

    fun cancel(orderId: Long) = viewModelScope.launch { simulator.cancel(orderId) }

    fun reset() = viewModelScope.launch {
        simulator.reset()
        simulator.sync()
    }

    suspend fun chart(symbol: String, range: ChartRange): Result<List<Bar>> = try {
        Result.success(simulator.source.chart(symbol, range))
    } catch (e: PriceSourceException) {
        Result.failure(e)
    }

    /** Exact ticker first, then tickers that start with the text, then names that contain it. */
    suspend fun search(query: String): Result<List<Asset>> = try {
        val q = query.trim()
        val rank = { a: Asset ->
            when {
                a.symbol.equals(q, ignoreCase = true) -> 0
                a.symbol.startsWith(q, ignoreCase = true) -> 1
                a.name.startsWith(q, ignoreCase = true) -> 2
                a.name.contains(q, ignoreCase = true) -> 3
                else -> 4
            }
        }
        val matches = sim.assets.get(simulator.source).map { it to rank(it) }.filter { it.second < 4 }
        Result.success(matches.sortedWith(compareBy({ it.second }, { it.first.symbol })).take(30).map { it.first })
    } catch (e: PriceSourceException) {
        Result.failure(e)
    }

    suspend fun asset(symbol: String): Asset {
        val known = runCatching { sim.assets.get(simulator.source) }.getOrDefault(emptyList())
        val familiar = (INDEX_FUNDS + POPULAR_STOCKS).find { it.symbol == symbol }
        val listed = known.find { it.symbol == symbol }
        return Asset(symbol, familiar?.name ?: listed?.name ?: symbol, listed?.shortable ?: true)
    }

    /** Fetches a real price with the keys and saves them only if that works. Returns the price as proof. */
    suspend fun connect(id: String, secret: String): Result<Quote> {
        val keys = AlpacaKeys(id.trim(), secret.trim())
        if (keys.id.isEmpty() || keys.secret.isEmpty()) return failure("Enter both the key and the secret.")
        if ((keys.id + keys.secret).any { it <= ' ' || it > '~' }) {
            return failure("The key or secret contains a character that is not allowed.")
        }
        return try {
            val source = AlpacaPriceSource(keys)
            source.clock()
            val quote = source.quotes(listOf(BENCHMARK))[BENCHMARK] ?: return failure("Alpaca answered, but sent no price. Try again soon.")
            sim.useKeys(keys)
            viewModelScope.launch { simulator.sync() }
            Result.success(quote)
        } catch (e: PriceSourceException) {
            Result.failure(e)
        }
    }

    private fun failure(message: String) = Result.failure<Quote>(PriceSourceException(message))

    fun disconnect() {
        sim.useKeys(null)
        viewModelScope.launch { simulator.sync() }
    }
}
