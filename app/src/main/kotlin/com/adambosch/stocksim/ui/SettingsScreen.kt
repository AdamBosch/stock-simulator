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
import com.adambosch.stocksim.data.ThemeChoice
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    isSample: Boolean, theme: ThemeChoice, onTheme: (ThemeChoice) -> Unit, padding: PaddingValues,
    connect: suspend (String, String) -> String?, onDisconnect: () -> Unit, onReset: () -> Unit,
) {
    var confirmReset by remember { mutableStateOf(false) }
    Column(
        Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (isSample) ConnectForm(connect) else Panel {
            Text("Real prices are on", fontWeight = FontWeight.SemiBold)
            Text("Prices come from Alpaca. The free plan uses trades from one exchange, so they can differ slightly from other apps.", Modifier.padding(vertical = 8.dp))
            OutlinedButton(onDisconnect) { Text("Remove keys") }
        }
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
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text("Reset account?") },
        text = { Text("This deletes your positions and history. It cannot be undone.") },
        confirmButton = { TextButton({ confirmReset = false; onReset() }) { Text("Reset") } },
        dismissButton = { TextButton({ confirmReset = false }) { Text("Keep account") } },
    )
}

@Composable
private fun ConnectForm(connect: suspend (String, String) -> String?) {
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
                    error = connect(id, secret)
                    checking = false
                }
            },
            Modifier.padding(top = 12.dp), enabled = !checking,
        ) { Text(if (checking) "Checking keys" else "Connect") }
    }
}
