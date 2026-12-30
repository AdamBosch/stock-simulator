package com.adambosch.stocksim.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.adambosch.stocksim.data.Asset
import com.adambosch.stocksim.data.Bar
import com.adambosch.stocksim.data.ChartRange
import com.adambosch.stocksim.data.OrderOutcome
import com.adambosch.stocksim.data.Quote
import com.adambosch.stocksim.data.SimState
import com.adambosch.stocksim.engine.Amount
import com.adambosch.stocksim.engine.MARKET_ZONE
import com.adambosch.stocksim.engine.OrderType
import com.adambosch.stocksim.engine.Rules
import com.adambosch.stocksim.engine.Side
import com.adambosch.stocksim.engine.label
import com.adambosch.stocksim.engine.money
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun StockScreen(
    symbol: String, state: SimState, padding: PaddingValues,
    loadAsset: suspend (String) -> Asset, loadChart: suspend (String, ChartRange) -> Result<List<Bar>>,
    loadQuotes: suspend (Collection<String>) -> Unit,
    order: suspend (Asset, OrderType, Amount) -> OrderOutcome, onMessage: (String) -> Unit,
) {
    var asset by remember { mutableStateOf(Asset(symbol, symbol)) }
    var range by rememberSaveable { mutableStateOf(ChartRange.DAY) }
    // The last chart stays up while the next one loads, so nothing on the screen moves.
    var chart by remember { mutableStateOf<LoadedChart?>(null) }
    val loaded = remember { mutableMapOf<ChartRange, LoadedChart>() }
    var trading by rememberSaveable { mutableStateOf<OrderType?>(null) }

    LaunchedEffect(symbol) { loadQuotes(listOf(symbol)) }
    LaunchedEffect(symbol) { asset = loadAsset(symbol) }
    LaunchedEffect(symbol, range) {
        loaded[range]?.let { chart = it }
        val fresh = LoadedChart(range, loadChart(symbol, range))
        if (fresh.bars.isSuccess) loaded[range] = fresh
        if (fresh.bars.isSuccess || range !in loaded) chart = fresh
    }
    // Held symbols refresh with the portfolio. Others are refreshed from here, at the same pace.
    LaunchedEffect(state.updatedAt) {
        if (state.updatedAt != null && state.account.position(symbol) == null) loadQuotes(listOf(symbol))
    }

    val quote = state.quotes[symbol]
    val held = state.account.position(symbol)
    Column(
        Modifier.padding(padding).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column {
            Text(asset.name, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(quote?.let { dollars(it.price) } ?: "Loading price", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            val change = quote?.let { rangeChange(it, chart) }
            Text(
                change?.let { "${signedDollars(it.amount)} (${signedPercent(it.amount, it.base)}) ${it.period}" } ?: "",
                color = changeColor(change?.amount ?: BigDecimal.ZERO), minLines = 1,
            )
            quote?.let {
                Text(
                    "Last traded ${age(it.time, Instant.now())}",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Panel {
            PriceChart(symbol, chart, isLoading = chart?.range != range)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChartRange.entries.forEach { r -> FilterChip(r == range, { range = r }, { Text(r.label) }) }
            }
        }
        held?.let { p ->
            Panel {
                Text(if (p.side == Side.LONG) "Your shares" else "Your short", fontWeight = FontWeight.SemiBold)
                LabelValue("Amount", shareCount(p.quantity))
                LabelValue(if (p.side == Side.LONG) "Average cost" else "Average sale price", dollars(money(p.averagePrice)))
                quote?.let {
                    val profit = p.profit(it.price)
                    LabelValue(
                        if (profit.signum() < 0) "Loss" else "Profit",
                        "${signedDollars(profit)} (${signedPercent(profit, p.basis)})", changeColor(profit),
                    )
                }
                if (p.side == Side.SHORT) {
                    LabelValue("Locked money", dollars(p.locked))
                    LabelValue("Closes by itself above", dollars(Rules.shortLimitPrice(p)))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val (open, close) = when (held?.side) {
                Side.LONG -> OrderType.BUY to OrderType.SELL
                Side.SHORT -> OrderType.COVER to OrderType.SHORT
                null -> OrderType.BUY to OrderType.SHORT
            }
            val ready = quote != null
            Button({ trading = open }, Modifier.weight(1f), enabled = ready) { Text(buttonText(open)) }
            OutlinedButton(
                { trading = close }, Modifier.weight(1f), enabled = ready && (close != OrderType.SHORT || asset.shortable),
            ) { Text(buttonText(close)) }
        }
        if (!asset.shortable) Text("$symbol cannot be shorted.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    val type = trading
    if (type != null && quote != null) {
        TradeSheet(asset, type, state, quote, order, { trading = null }) { message ->
            trading = null
            onMessage(message)
        }
    }
}

private fun buttonText(type: OrderType) = if (type == OrderType.COVER) "Close short" else type.label()

private fun filledText(type: OrderType, symbol: String) = when (type) {
    OrderType.BUY -> "You bought $symbol."
    OrderType.SELL -> "You sold $symbol."
    OrderType.SHORT -> "You are now short $symbol."
    OrderType.COVER -> "You closed your $symbol short."
}

private class LoadedChart(val range: ChartRange, val bars: Result<List<Bar>>)

private class RangeChange(val amount: BigDecimal, val base: BigDecimal, val period: String)

/** The price change over the period that the chart on screen covers. */
private fun rangeChange(quote: Quote, chart: LoadedChart?): RangeChange? {
    val range = chart?.range ?: ChartRange.DAY
    if (range == ChartRange.DAY) {
        return quote.previousClose?.let { RangeChange(quote.price - it, it, "from the last close") }
    }
    val first = chart?.bars?.getOrNull()?.firstOrNull() ?: return null
    val today = Instant.now().atZone(MARKET_ZONE).toLocalDate()
    val (start, period) = when (range) {
        ChartRange.MONTH -> today.minusMonths(1) to "in the past month"
        ChartRange.YEAR -> today.minusYears(1) to "in the past year"
        else -> today.minusYears(5) to "in the past 5 years"
    }
    // A company that listed recently has a shorter history than the range asks for.
    val firstDay = first.time.atZone(MARKET_ZONE).toLocalDate()
    val isShort = firstDay > start.plusDays(14)
    return RangeChange(quote.price - first.close, first.close, if (isShort) "since ${fullDay.format(firstDay)}" else period)
}

private val fullDay = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

@Composable
private fun PriceChart(symbol: String, chart: LoadedChart?, isLoading: Boolean) {
    val list = chart?.bars?.getOrNull()
    Box(contentAlignment = Alignment.Center) {
        if (chart == null || list == null || list.size < 2) {
            // An invisible chart holds the exact space that the real one needs.
            LineChart(
                listOf(Series("", Color.Transparent, listOf(BigDecimal.ONE, BigDecimal.TEN))), listOf("", ""), "",
                Modifier.alpha(0f).clearAndSetSemantics {},
            )
            if (chart != null && !isLoading) {
                Text(chart.bars.exceptionOrNull()?.message ?: "No price history for this period.")
            }
        } else {
            val format = remember(chart) {
                DateTimeFormatter.ofPattern(
                    when (chart.range) { ChartRange.DAY -> "h:mm a"; ChartRange.MONTH -> "MMM d"; else -> "MMM d, yyyy" }, Locale.US,
                )
            }
            LineChart(
                listOf(Series(symbol, LocalMarketColors.current.line, list.map { it.close })),
                remember(chart) {
                    list.map { format.format(it.time.atZone(MARKET_ZONE)) + if (chart.range == ChartRange.DAY) " ET" else "" }
                },
                "$symbol went from ${dollars(list.first().close)} to ${dollars(list.last().close)} in this period.",
                Modifier.alpha(if (isLoading) 0.4f else 1f),
            )
        }
        if (isLoading) CircularProgressIndicator()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TradeSheet(
    asset: Asset, type: OrderType, state: SimState, quote: Quote,
    order: suspend (Asset, OrderType, Amount) -> OrderOutcome, onDismiss: () -> Unit, onDone: (String) -> Unit,
) = ModalBottomSheet(onDismiss, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
    TradeForm(asset, type, state, quote, order, onDone)
}

@Composable
fun TradeForm(
    asset: Asset, type: OrderType, state: SimState, quote: Quote,
    order: suspend (Asset, OrderType, Amount) -> OrderOutcome, onDone: (String) -> Unit,
) {
    var inDollars by rememberSaveable { mutableStateOf(type.opens) }
    var text by rememberSaveable { mutableStateOf("") }
    var all by rememberSaveable { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var refusal by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val number = text.toBigDecimalOrNull()
    val amount = when {
        all -> Amount.All
        number == null -> null
        inDollars -> Amount.Dollars(number)
        else -> Amount.Shares(number)
    }
    val preview = amount?.let { Rules.preview(state.account, asset.symbol, type, it, quote.price) }
    val isOpen = state.clock?.isOpen == true

    Column(
        Modifier.padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("${buttonText(type)} ${asset.symbol}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(inDollars && !all, { inDollars = true; all = false; text = "" }, { Text("Dollars") })
            FilterChip(!inDollars && !all, { inDollars = false; all = false; text = "" }, { Text("Shares") })
            if (!type.opens) FilterChip(all, { all = !all; text = "" }, { Text("Everything") })
        }
        if (!all) OutlinedTextField(
            text,
            { new ->
                // Commas are typed as decimal points on some keyboards.
                val clean = new.replace(',', '.')
                if (clean.matches(if (inDollars) DOLLAR_INPUT else SHARE_INPUT)) text = clean
                refusal = null
            },
            Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(if (inDollars) "Amount in dollars" else "Number of shares") },
            prefix = if (inDollars) ({ Text("$") }) else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            isError = preview?.isFailure == true,
        )
        LabelValue("Price now", dollars(quote.price))
        LabelValue("Free cash", dollars(state.account.cash))
        preview?.onSuccess { p ->
            LabelValue("Shares", shareCount(p.quantity))
            LabelValue(if (p.cashChange.signum() < 0) "Cash used" else "Cash returned", dollars(p.cashChange.abs()))
            if (type == OrderType.SHORT) {
                val held = state.account.position(asset.symbol)
                val locked = (held?.locked ?: BigDecimal.ZERO) + p.value - p.cashChange
                val limit = locked.divide((p.quantity + (held?.quantity ?: BigDecimal.ZERO)) * Rules.SHORT_LIMIT, 2, RoundingMode.DOWN)
                Text("You profit if the price falls. If it rises above ${dollars(limit)}, the short closes by itself at a loss.")
            }
        }?.onFailure { Text(it.message ?: "", color = MaterialTheme.colorScheme.error) }
        if (!isOpen) Text("The market is closed. This order waits and fills at the next opening price.")
        refusal?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            {
                sending = true
                scope.launch {
                    val outcome = order(asset, type, amount!!)
                    sending = false
                    when (outcome) {
                        OrderOutcome.Filled -> onDone(filledText(type, asset.symbol))
                        OrderOutcome.Waiting -> onDone("Your order waits for the market to open.")
                        is OrderOutcome.Rejected -> refusal = outcome.reason
                    }
                }
            },
            Modifier.fillMaxWidth(), enabled = !sending && preview?.isSuccess == true,
        ) { Text(if (isOpen) "${buttonText(type)} now" else "Place order") }
        Text(
            "Simulated money, not financial advice.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val DOLLAR_INPUT = Regex("""\d{0,9}(\.\d{0,2})?""")
private val SHARE_INPUT = Regex("""\d{0,9}(\.\d{0,6})?""")
