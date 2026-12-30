package com.adambosch.stocksim

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.adambosch.stocksim.data.PriceSourceException
import com.adambosch.stocksim.data.Quote
import com.adambosch.stocksim.data.SimState
import com.adambosch.stocksim.data.ThemeChoice
import com.adambosch.stocksim.engine.Account
import com.adambosch.stocksim.ui.SettingsScreen
import com.adambosch.stocksim.ui.StockSimTheme
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.math.BigDecimal
import java.time.Instant

@OptIn(ExperimentalTestApi::class, ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xhdpi")
class SettingsTest {
    @get:Rule val compose = createComposeRule()

    private val quote = Quote("SPY", BigDecimal("687.31"), null, Instant.now())
    private var state by mutableStateOf(SimState(Account.new(Instant.now())))
    private var isSample by mutableStateOf(true)

    private fun show() = compose.setContent {
        StockSimTheme(isDark = false) {
            SettingsScreen(
                state, isSample, ThemeChoice.LIGHT, {}, PaddingValues(),
                connect = { _, secret ->
                    if (secret == "good") {
                        isSample = false
                        Result.success(quote)
                    } else Result.failure(PriceSourceException("Alpaca refused the request."))
                },
                check = {
                    state = state.copy(error = null, updatedAt = Instant.now(), quotes = mapOf("SPY" to quote))
                    true
                },
                onDisconnect = { isSample = true }, onReset = {},
            )
        }
    }

    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text, substring = true), 5_000)

    @Test fun `wrong keys say so and good keys show a real price`() {
        show()
        compose.onNodeWithText("API key").performTextInput("id")
        compose.onNodeWithText("API secret").performTextInput("bad")
        compose.onNodeWithText("Connect").performClick()
        waitFor("Not connected. Alpaca refused the request.")

        compose.onNodeWithText("API secret").performTextClearance()
        compose.onNodeWithText("API secret").performTextInput("good")
        compose.onNodeWithText("Connect").performClick()
        waitFor("Your API keys work")
        waitFor("$687.31")
        captureScreenRoboImage("build/screens/keys-work.png")
        compose.onNodeWithText("Done").performClick()

        compose.onNodeWithText("Check now").performClick()
        waitFor("Connected and working")
        captureScreenRoboImage("build/screens/keys-status.png")

        state = state.copy(error = "Could not reach Alpaca.")
        waitFor("Not working right now")
        compose.onNodeWithText("Could not reach Alpaca.").assertIsDisplayed()
    }
}
