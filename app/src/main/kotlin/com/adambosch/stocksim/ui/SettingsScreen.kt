package com.adambosch.stocksim.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.adambosch.stocksim.data.BENCHMARK
import com.adambosch.stocksim.data.Quote
import com.adambosch.stocksim.data.SimState
import com.adambosch.stocksim.data.ThemeChoice
import kotlinx.coroutines.launch
import java.time.Instant

@Composable
fun SettingsScreen(
    state: SimState, isSample: Boolean, theme: ThemeChoice, onTheme: (ThemeChoice) -> Unit, padding: PaddingValues,
    connect: suspend (String, String) -> Result<Quote>, check: suspend () -> Boolean, onDisconnect: () -> Unit, onReset: () -> Unit,
) {
    var confirmReset by remember { mutableStateOf(false) }
    // Kept here because the form disappears as soon as the keys are accepted.
    var proof by remember { mutableStateOf<Quote?>(null) }
    Column(
        Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (isSample) ConnectForm(connect) { proof = it } else ConnectionStatus(state, check, onDisconnect)
        Panel {
            Text("Theme", fontWeight = FontWeight.SemiBold)
            FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeChoice.entries.forEach { t -> FilterChip(t == theme, { onTheme(t) }, { Text(t.label) }) }
            }
        }
        Panel {
            Text("Start over", fontWeight = FontWeight.SemiBold)
            Text("Go back to $5,000 and clear your trades and history.", Modifier.padding(vertical = 8.dp))
            OutlinedButton({ confirmReset = true }) { Text("Reset account") }
        }
        Text(
            "Simulated money, not financial advice.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    proof?.let {
        AlertDialog(
            onDismissRequest = { proof = null },
            title = { Text("Your API keys work") },
            text = {
                Text(
                    "Alpaca just sent a real price: ${it.symbol}, the S&P 500 fund, at ${dollars(it.price)} " +
                        "(last traded ${age(it.time, Instant.now())}). Your real-price account is ready.",
                )
            },
            confirmButton = { TextButton({ proof = null }) { Text("Done") } },
        )
    }
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text("Reset account?") },
        text = { Text("This deletes your positions and history. It cannot be undone.") },
        confirmButton = { TextButton({ confirmReset = false; onReset() }) { Text("Reset") } },
        dismissButton = { TextButton({ confirmReset = false }) { Text("Keep account") } },
    )
}

@Composable
private fun ConnectionStatus(state: SimState, check: suspend () -> Boolean, onDisconnect: () -> Unit) = Panel {
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    val quote = state.quotes[BENCHMARK]
    val checked = state.updatedAt

    Text("Real prices from Alpaca", fontWeight = FontWeight.SemiBold)
    Column(Modifier.padding(vertical = 8.dp)) {
        when {
            state.error != null -> {
                Text("Not working right now", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Medium)
                Text(state.error)
            }
            checked == null -> Text("Checking the connection")
            else -> Text("Connected and working", color = LocalMarketColors.current.gain, fontWeight = FontWeight.Medium)
        }
        if (checked != null) LabelValue("Last successful check", momentText(checked))
        if (quote != null) LabelValue("${quote.symbol} price", dollars(quote.price))
    }
    Text(
        "The free plan uses trades from one exchange, so prices can differ slightly from other apps.",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            {
                checking = true
                scope.launch {
                    check()
                    checking = false
                }
            },
            enabled = !checking,
        ) { Text(if (checking) "Checking" else "Check now") }
        OutlinedButton(onDisconnect) { Text("Remove keys") }
    }
}

@Composable
private fun ConnectForm(connect: suspend (String, String) -> Result<Quote>, onConnected: (Quote) -> Unit) {
    var id by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val links = LocalUriHandler.current

    Panel {
        Text("Use real prices", fontWeight = FontWeight.SemiBold)
        Text(
            "The app is showing made-up prices. Create a free Alpaca account, open its paper trading page, and generate API keys. " +
                "Your real-price account starts with a new $5,000.",
            Modifier.padding(vertical = 8.dp),
        )
        TextButton({ links.openUri("https://app.alpaca.markets/signup") }) { Text("Open Alpaca") }
        OutlinedTextField(id, { id = it }, Modifier.fillMaxWidth(), label = { Text("API key") }, singleLine = true)
        OutlinedTextField(
            secret, { secret = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("API secret") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
        )
        error?.let { Text(it, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error) }
        Button(
            {
                checking = true
                scope.launch {
                    error = null
                    connect(id, secret).onSuccess(onConnected).onFailure { error = "Not connected. ${it.message}" }
                    checking = false
                }
            },
            Modifier.padding(top = 12.dp), enabled = !checking,
        ) { Text(if (checking) "Checking keys" else "Connect") }
    }
}
