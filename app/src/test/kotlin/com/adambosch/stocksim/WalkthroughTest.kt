package com.adambosch.stocksim

import android.app.Application
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.view.WindowCompat
import androidx.test.core.app.ApplicationProvider
import com.adambosch.stocksim.data.AccountFile
import com.adambosch.stocksim.data.SamplePriceSource
import com.adambosch.stocksim.data.ThemeChoice
import com.adambosch.stocksim.data.ThemeStore
import com.adambosch.stocksim.engine.Account
import com.adambosch.stocksim.engine.Amount
import com.adambosch.stocksim.engine.MARKET_ZONE
import com.adambosch.stocksim.engine.OrderType
import com.adambosch.stocksim.engine.Rules
import com.adambosch.stocksim.engine.TradeResult
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.math.BigDecimal
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Uses the real app with sample prices. Run with -Proborazzi.test.record=true to save pictures of each screen. */
@OptIn(ExperimentalTestApi::class, ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xhdpi")
class WalkthroughTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    private val seed = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Application>()
            app.filesDir.mkdirs()
            seedAccount?.let { AccountFile(File(app.filesDir, "account-sample.json")).save(it) }
        }
    }
    private val seedAccount get() = if (name.contains("history")) accountWithHistory() else null
    private var name = ""

    @get:Rule val rules: RuleChain = RuleChain
        .outerRule { base, description -> name = description.methodName; base }
        .around(seed).around(compose)

    private fun picture(file: String) {
        compose.waitForIdle()
        captureScreenRoboImage("build/screens/$file.png")
    }

    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text, substring = true), 10_000)
    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    @Test fun `buy a stock, check activity, then reset`() {
        waitFor("no investments yet")
        waitFor("$5,000.00")
        picture("1-empty")

        tap("Find stocks")
        waitFor("Popular stocks")
        waitFor("%")
        picture("2-market")
        compose.onNode(hasSetTextAction()).performTextInput("nvid")
        waitFor("Results")
        compose.waitUntilAtLeastOneExists(hasText("NVDA"), 10_000)
        tap("NVDA")

        waitFor("Last traded")
        compose.waitUntilAtLeastOneExists(hasContentDescription("NVDA went", substring = true), 10_000)
        picture("3-stock")
        compose.onNodeWithText("Buy").performScrollTo().performClick()
        waitFor("Buy NVDA")
        compose.onNodeWithText("Buy now").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("9000")
        waitFor("Not enough cash")
        compose.onNodeWithText("Shares").performClick()
        compose.onNodeWithText("Dollars").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("1000")
        waitFor("Cash used")
        picture("4-buy")
        tap("Buy now")
        waitFor("Your shares")

        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Company or ticker"), 10_000)
        compose.onNode(hasSetTextAction()).performClick()
        tap("Activity")
        waitFor("Bought NVDA")
        picture("5-activity")

        tap("Settings")
        waitFor("Use real prices")
        picture("6-settings")
        // The "You bought NVDA" message covers the bottom of the screen for a few seconds.
        compose.waitUntilDoesNotExist(hasText("You bought NVDA."), 10_000)
        compose.onNodeWithText("Reset account").performScrollTo().performClick()
        tap("Reset")
        tap("Activity")
        waitFor("will appear here")
    }

    @Test fun `history with a short`() {
        waitFor("Locked in shorts")
        waitFor("S&P 500")
        picture("7-portfolio")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasAnyDescendant(hasText("TSLA")))
        tap("TSLA")
        waitFor("Closes by itself above")
        compose.onNodeWithText("Short").performScrollTo().performClick()
        waitFor("Short TSLA")
        compose.onNode(hasSetTextAction()).performTextInput("500")
        waitFor("the short closes by itself")
        picture("8-short")
    }

    @Test @Config(qualifiers = "+night") fun `history in the dark theme`() {
        waitFor("Locked in shorts")
        waitFor("S&P 500")
        picture("9-dark")
    }

    @Test fun `picking dark keeps every screen with history dark and is remembered`() {
        waitFor("Locked in shorts")
        tap("Settings")
        waitFor("Same as phone")
        compose.onNodeWithText("Dark").performScrollTo().performClick()
        compose.onNodeWithText("Dark").assertIsSelected()
        picture("dark-settings")
        tap("Market")
        waitFor("%")
        picture("dark-market")
        tap("Activity")
        waitFor("Shorted TSLA")
        picture("dark-activity")
        tap("Portfolio")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasAnyDescendant(hasText("TSLA")))
        tap("TSLA")
        compose.waitUntilAtLeastOneExists(hasContentDescription("TSLA went", substring = true), 10_000)
        picture("dark-stock")
        compose.onNodeWithText("Short").performScrollTo().performClick()
        waitFor("Short TSLA")
        compose.onNode(hasSetTextAction()).performTextInput("500")
        waitFor("the short closes by itself")
        picture("dark-short")
        assertEquals(ThemeChoice.DARK, ThemeStore(compose.activity).load())
        assertFalse(WindowCompat.getInsetsController(compose.activity.window, compose.activity.window.decorView).isAppearanceLightStatusBars)
    }

    private fun accountWithHistory(): Account = runBlocking {
        val now = Instant.now()
        val start = now.minus(40, ChronoUnit.DAYS)
        val then = SamplePriceSource { start }.quotes(listOf("SPY", "AAPL", "TSLA"))
        var account = Account.new(start)
        fun trade(symbol: String, type: OrderType, dollars: Int) {
            account = (Rules.trade(account, symbol, symbol, type, Amount.Dollars(BigDecimal(dollars)), then.getValue(symbol).price, start) as TradeResult.Done).account
        }
        trade("SPY", OrderType.BUY, 1500)
        trade("AAPL", OrderType.BUY, 1200)
        trade("TSLA", OrderType.SHORT, 800)
        for (days in 0L..39L) {
            val day = start.plus(days, ChronoUnit.DAYS)
            val prices = SamplePriceSource { day }.quotes(listOf("SPY", "AAPL", "TSLA")).mapValues { it.value.price }
            account = Rules.recordValue(account, prices, prices.getValue("SPY"), day.atZone(MARKET_ZONE).toLocalDate())
        }
        account
    }
}
