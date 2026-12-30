package com.adambosch.stocksim.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import kotlin.math.roundToInt

data class Series(val name: String, val color: Color, val values: List<BigDecimal?>)

/**
 * Lines over evenly spaced points, all on one dollar axis. Touch or drag to read a point.
 * [labels] names each point and must be as long as every series.
 */
@Composable
fun LineChart(series: List<Series>, labels: List<String>, description: String, modifier: Modifier = Modifier) {
    val count = labels.size
    val numbers = series.flatMap { s -> s.values.filterNotNull() }.map { it.toDouble() }
    if (count < 2 || numbers.isEmpty()) return

    var picked by remember(labels) { mutableStateOf<Int?>(null) }
    val shown = picked ?: (count - 1)
    val colors = LocalMarketColors.current
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val surface = MaterialTheme.colorScheme.surfaceContainerLow
    val axisStyle = MaterialTheme.typography.labelSmall.copy(color = ink)
    val measurer = rememberTextMeasurer()

    val low = numbers.min()
    val high = numbers.max()
    val spread = (high - low).coerceAtLeast(0.01)

    Column(modifier) {
        Text(labels[shown], style = MaterialTheme.typography.labelMedium, color = ink)
        Row(
            Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            series.forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (series.size > 1) Canvas(Modifier.size(10.dp)) { drawCircle(s.color) }
                    Text(
                        listOfNotNull(s.name.takeIf { series.size > 1 }, s.values[shown]?.let(::dollars)).joinToString(" "),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
        Canvas(
            Modifier.fillMaxWidth().height(200.dp)
                .semantics { contentDescription = description }
                .pointerInput(labels) {
                    detectTapGestures(onPress = { picked = indexAt(it.x, size.width, count); tryAwaitRelease(); picked = null })
                }
                .pointerInput(labels) {
                    detectHorizontalDragGestures(
                        onDragEnd = { picked = null }, onDragCancel = { picked = null },
                    ) { change, _ -> picked = indexAt(change.position.x, size.width, count) }
                }
        ) {
            fun x(i: Int) = size.width * i / (count - 1)
            // The strips above and below the lines hold the highest and lowest value.
            val strip = 18.dp.toPx()
            fun y(v: Double) = (strip + (size.height - 2 * strip) * (1 - (v - low) / spread)).toFloat()

            listOf(high, (high + low) / 2, low).forEach { v ->
                drawLine(colors.grid, Offset(0f, y(v)), Offset(size.width, y(v)), 1.dp.toPx())
            }
            series.asReversed().forEach { s ->
                val path = Path()
                var started = false
                s.values.forEachIndexed { i, v ->
                    if (v != null) {
                        if (started) path.lineTo(x(i), y(v.toDouble())) else path.moveTo(x(i), y(v.toDouble()))
                        started = true
                    }
                }
                drawPath(path, s.color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            listOf(high to true, low to false).forEach { (v, above) ->
                val text = measurer.measure(dollars(BigDecimal(v)), axisStyle)
                drawText(text, topLeft = Offset(0f, if (above) y(v) - text.size.height - 2.dp.toPx() else y(v) + 2.dp.toPx()))
            }
            picked?.let { i ->
                drawLine(ink, Offset(x(i), 0f), Offset(x(i), size.height), 1.dp.toPx())
                series.forEach { s ->
                    s.values[i]?.let {
                        val at = Offset(x(i), y(it.toDouble()))
                        drawCircle(surface, 6.dp.toPx(), at)
                        drawCircle(s.color, 4.dp.toPx(), at)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(labels.first(), style = axisStyle)
            Text(labels.last(), style = axisStyle)
        }
    }
}

private fun indexAt(x: Float, width: Int, count: Int) = (x / width * (count - 1)).roundToInt().coerceIn(0, count - 1)
