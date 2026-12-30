package com.adambosch.stocksim.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.adambosch.stocksim.data.SimState
import com.adambosch.stocksim.engine.Account
import com.adambosch.stocksim.engine.Amount
import com.adambosch.stocksim.engine.PendingOrder
import com.adambosch.stocksim.engine.Position
import com.adambosch.stocksim.engine.Side
import com.adambosch.stocksim.engine.label
import com.adambosch.stocksim.engine.money
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun PortfolioScreen(
    state: SimState, isSample: Boolean, padding: PaddingValues,
    onOpen: (String) -> Unit, onFindStocks: () -> Unit, onCancel: (Long) -> Unit,
) {
    val account = state.account
    val value = account.equity(state.prices)
    LazyColumn(
        Modifier.padding(padding).padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Portfolio value", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value?.let(::dollars) ?: "Loading prices", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            if (value != null) {
                val gain = value - account.startingCash
                Text(
                    "${signedDollars(gain)} (${signedPercent(gain, account.startingCash)}) since the start",
                    color = changeColor(gain),
                )
            }
            Text(
                marketStatus(state, isSample), Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            state.error?.let { Text(it, Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.error) }
        }
        if (account.daily.size > 1) item { HistoryChart(account) }
        item {
            Panel {
                LabelValue("Free cash", dollars(account.cash))
                val locked = account.positions.fold(BigDecimal.ZERO) { sum, p -> sum + p.locked }
                if (locked.signum() > 0) LabelValue("Locked in shorts", dollars(locked))
                if (account.cash.signum() < 0) {
                    Text("Your cash is below zero. Sell something or reset the account in Settings.", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        if (account.pending.isNotEmpty()) item {
            SectionTitle("Waiting for the market to open")
            Panel { account.pending.forEach { PendingRow(it, onCancel) } }
        }
        if (account.positions.isEmpty()) {
            item {
                Panel {
                    Text("You have no investments yet.", fontWeight = FontWeight.SemiBold)
                    Text("Pick a stock or an index fund to buy your first shares.", Modifier.padding(top = 4.dp, bottom = 12.dp))
                    Button(onFindStocks) { Text("Find stocks") }
                }
            }
        } else {
            item { Holdings("Shares you own", account.positions.filter { it.side == Side.LONG }, state, onOpen) }
            item { Holdings("Shorts", account.positions.filter { it.side == Side.SHORT }, state, onOpen) }
        }
    }
}

@Composable
private fun Holdings(title: String, positions: List<Position>, state: SimState, onOpen: (String) -> Unit) {
    if (positions.isEmpty()) return
    SectionTitle(title)
    Panel(Modifier.padding(top = 8.dp)) {
        positions.sortedByDescending { it.basis }.forEach { p ->
            val price = state.quotes[p.symbol]?.price
            val profit = price?.let(p::profit)
            TwoSidedRow(
                p.symbol, shareCount(p.quantity),
                price?.let { dollars(money(p.quantity * it)) } ?: "No price",
                profit?.let { "${signedDollars(it)} (${signedPercent(it, p.basis)})" } ?: "",
                profit?.let { changeColor(it) } ?: MaterialTheme.colorScheme.onSurfaceVariant,
            ) { onOpen(p.symbol) }
        }
    }
}

@Composable
private fun PendingRow(order: PendingOrder, onCancel: (Long) -> Unit) = Row(
    Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically,
) {
    val amount = when (val a = order.amount) {
        is Amount.Dollars -> dollars(a.value)
        is Amount.Shares -> shareCount(a.quantity)
        Amount.All -> "everything"
    }
    Text("${order.type.label()} ${order.symbol}, $amount")
    TextButton({ onCancel(order.id) }) { Text("Cancel") }
}

private val chartDay = DateTimeFormatter.ofPattern("MMM d", Locale.US)

@Composable
private fun HistoryChart(account: Account) {
    val colors = LocalMarketColors.current
    val start = account.benchmarkStart
    val benchmark = account.daily.map { d ->
        if (start == null || start.signum() == 0) null
        else d.benchmarkPrice?.let { (account.startingCash * it).divide(start, 2, RoundingMode.HALF_UP) }
    }
    Panel {
        LineChart(
            listOf(
                Series("You", colors.line, account.daily.map { it.value }),
                Series("S&P 500", colors.benchmark, benchmark),
            ),
            account.daily.map { chartDay.format(it.date) },
            "Your portfolio went from ${dollars(account.daily.first().value)} to ${dollars(account.daily.last().value)}." +
                (benchmark.last()?.let { " The same money in the S&P 500 would be ${dollars(it)}." } ?: ""),
        )
    }
}
