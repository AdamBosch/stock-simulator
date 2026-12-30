package com.adambosch.stocksim.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Colours with a fixed meaning that Material does not name. */
data class MarketColors(val gain: Color, val loss: Color, val line: Color, val benchmark: Color, val grid: Color)

private val lightMarket = MarketColors(
    gain = Color(0xFF006C10), loss = Color(0xFFB3261E),
    line = Color(0xFF257DE0), benchmark = Color(0xFFF47230), grid = Color(0xFFE7E7E7),
)
private val darkMarket = MarketColors(
    gain = Color(0xFF53C556), loss = Color(0xFFFF8A80),
    line = Color(0xFF338CED), benchmark = Color(0xFFE76624), grid = Color(0xFF303030),
)

val LocalMarketColors = staticCompositionLocalOf { lightMarket }

private val light = lightColorScheme(
    primary = Color(0xFF0B5D42), onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEBDD), onPrimaryContainer = Color(0xFF06291D),
    secondary = Color(0xFF0B5D42), secondaryContainer = Color(0xFFDCEBE3), onSecondaryContainer = Color(0xFF12281F),
    background = Color(0xFFF7F9F8), onBackground = Color(0xFF191919),
    surface = Color(0xFFF7F9F8), onSurface = Color(0xFF191919), onSurfaceVariant = Color(0xFF5A605D),
    surfaceContainer = Color(0xFFEDF2EF), surfaceContainerLow = Color.White, surfaceContainerHigh = Color(0xFFF1F5F3), surfaceContainerHighest = Color(0xFFE2E9E5),
    outlineVariant = Color(0xFFBCC8C2),
)
private val dark = darkColorScheme(
    primary = Color(0xFF7CE0B0), onPrimary = Color(0xFF00382A),
    primaryContainer = Color(0xFF0B4D38), onPrimaryContainer = Color(0xFFCDEBDD),
    secondary = Color(0xFF7CE0B0), secondaryContainer = Color(0xFF24382F), onSecondaryContainer = Color(0xFFDCEBE3),
    background = Color(0xFF0E1110), onBackground = Color(0xFFEFEFEF),
    surface = Color(0xFF0E1110), onSurface = Color(0xFFEFEFEF), onSurfaceVariant = Color(0xFFA5ADA9),
    surfaceContainer = Color(0xFF181C1A), surfaceContainerLow = Color(0xFF191919), surfaceContainerHigh = Color(0xFF212624), surfaceContainerHighest = Color(0xFF2A302D),
    outlineVariant = Color(0xFF4A544F),
)

@Composable
fun StockSimTheme(isDark: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalMarketColors provides if (isDark) darkMarket else lightMarket) {
        MaterialTheme(colorScheme = if (isDark) dark else light, content = content)
    }
}
