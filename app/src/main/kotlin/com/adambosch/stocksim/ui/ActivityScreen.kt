package com.adambosch.stocksim.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.adambosch.stocksim.engine.Account
import com.adambosch.stocksim.engine.Activity
import com.adambosch.stocksim.engine.ActivityKind

@Composable
fun ActivityScreen(account: Account, padding: PaddingValues) {
    if (account.activity.isEmpty()) {
        Text("Your trades, dividends and splits will appear here.", Modifier.padding(padding).padding(16.dp))
        return
    }
    LazyColumn(Modifier.padding(padding).padding(horizontal = 16.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
        items(account.activity.asReversed(), key = Activity::id) { a ->
            val lines = listOfNotNull(
                a.quantity?.let { q -> shareCount(q) + (a.price?.let { " at ${dollars(it)}" } ?: "") },
                a.note,
                momentText(a.time),
            )
            TwoSidedRow(
                "${a.kind.title()} ${a.symbol}", lines.joinToString("\n"),
                if (a.cashChange.signum() == 0) "" else signedDollars(a.cashChange),
                a.profit?.takeIf { a.kind.closesPosition }?.let { (if (it.signum() < 0) "Loss " else "Profit ") + dollars(it.abs()) } ?: "",
                a.profit?.let { changeColor(it) } ?: MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

private val ActivityKind.closesPosition
    get() = this == ActivityKind.SELL || this == ActivityKind.COVER || this == ActivityKind.FORCED_COVER

private fun ActivityKind.title() = when (this) {
    ActivityKind.BUY -> "Bought"
    ActivityKind.SELL -> "Sold"
    ActivityKind.SHORT -> "Shorted"
    ActivityKind.COVER -> "Closed short"
    ActivityKind.FORCED_COVER -> "Short closed automatically"
    ActivityKind.DIVIDEND -> "Dividend from"
    ActivityKind.DIVIDEND_CHARGE -> "Dividend owed on"
    ActivityKind.SPLIT -> "Split"
    ActivityKind.REJECTED -> "Not filled"
    ActivityKind.CANCELLED -> "Cancelled"
}
