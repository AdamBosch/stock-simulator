package com.adambosch.stocksim.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adambosch.stocksim.data.SimState
import java.math.BigDecimal

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Card(
    modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
) { Column(Modifier.padding(16.dp), content = content) }

@Composable
fun SectionTitle(text: String) =
    Text(text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

@Composable
fun changeColor(change: BigDecimal): Color = when (change.signum()) {
    1 -> LocalMarketColors.current.gain
    -1 -> LocalMarketColors.current.loss
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
fun TwoSidedRow(
    title: String, subtitle: String, value: String, detail: String,
    detailColor: Color = MaterialTheme.colorScheme.onSurfaceVariant, onClick: (() -> Unit)? = null,
) = Row(
    Modifier.fillMaxWidth()
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Column(Modifier.weight(1f)) {
        Text(title, fontWeight = FontWeight.SemiBold)
        Text(
            subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis,
        )
    }
    Column(horizontalAlignment = Alignment.End) {
        Text(value, fontWeight = FontWeight.SemiBold)
        Text(detail, color = detailColor, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun LabelValue(label: String, value: String, valueColor: Color = Color.Unspecified) = Row(
    Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween,
) {
    Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, fontWeight = FontWeight.Medium, color = valueColor)
}

fun marketStatus(state: SimState, isSample: Boolean): String = when {
    isSample -> "Sample prices, not real"
    state.clock == null -> "Connecting"
    state.clock.isOpen -> "Market open"
    else -> "Market closed" + (state.clock.nextOpen?.let { ", opens ${openText(it)}" } ?: "")
}
