package com.adambosch.stocksim.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.adambosch.stocksim.R
import com.adambosch.stocksim.data.Asset
import com.adambosch.stocksim.data.INDEX_FUNDS
import com.adambosch.stocksim.data.POPULAR_STOCKS
import com.adambosch.stocksim.data.SimState
import kotlinx.coroutines.delay

@Composable
fun MarketScreen(
    state: SimState, padding: PaddingValues,
    search: suspend (String) -> Result<List<Asset>>, loadQuotes: suspend (Collection<String>) -> Unit,
    onOpen: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<Result<List<Asset>>?>(null) }

    LaunchedEffect(query) {
        if (query.isBlank()) {
            found = null
            loadQuotes((INDEX_FUNDS + POPULAR_STOCKS).map { it.symbol })
        } else {
            delay(300) // Wait for a pause in typing.
            found = search(query)
            found?.getOrNull()?.takeIf { it.isNotEmpty() }?.let { list -> loadQuotes(list.map { it.symbol }) }
        }
    }

    Column(Modifier.padding(padding).padding(horizontal = 16.dp)) {
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(top = 16.dp),
            label = { Text("Company or ticker") }, singleLine = true,
            leadingIcon = { Icon(painterResource(R.drawable.ic_market), null) },
        )
        LazyColumn(contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val result = found
            when {
                query.isBlank() -> {
                    item { Assets("Index funds", INDEX_FUNDS, state, onOpen) }
                    item { Assets("Popular stocks", POPULAR_STOCKS, state, onOpen) }
                }
                result == null -> item { Text("Searching") }
                result.isFailure -> item { Text(result.exceptionOrNull()?.message ?: "Search failed.") }
                result.getOrThrow().isEmpty() -> item { Text("Nothing matches \"${query.trim()}\".") }
                else -> item { Assets("Results", result.getOrThrow(), state, onOpen) }
            }
        }
    }
}

@Composable
private fun Assets(title: String, assets: List<Asset>, state: SimState, onOpen: (String) -> Unit) {
    SectionTitle(title)
    Panel(Modifier.padding(top = 8.dp)) {
        assets.forEach { a ->
            val quote = state.quotes[a.symbol]
            val change = quote?.previousClose?.let { quote.price - it }
            TwoSidedRow(
                a.symbol, a.name, quote?.let { dollars(it.price) } ?: "",
                change?.let { signedPercent(it, quote.previousClose) } ?: "",
                change?.let { changeColor(it) } ?: androidx.compose.ui.graphics.Color.Unspecified,
            ) { onOpen(a.symbol) }
        }
    }
}
