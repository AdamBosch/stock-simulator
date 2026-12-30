package com.adambosch.stocksim

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.adambosch.stocksim.data.Asset
import com.adambosch.stocksim.data.Bar
import com.adambosch.stocksim.data.ChartRange
import com.adambosch.stocksim.data.OrderOutcome
import com.adambosch.stocksim.data.PriceSourceException
import com.adambosch.stocksim.data.Quote
import com.adambosch.stocksim.data.SimState
import com.adambosch.stocksim.engine.Account
import com.adambosch.stocksim.ui.StockScreen
import com.adambosch.stocksim.ui.StockSimTheme
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.math.BigDecimal
import java.time.Instant
import java.time.temporal.ChronoUnit

@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xhdpi")
class StockScreenTest {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.now()
    private var answers = ChartRange.entries.associateWith { CompletableDeferred<Result<List<Bar>>>() }.toMutableMap()

    private fun bars(from: String, daysAgo: Long) = Result.success(
        listOf(Bar(now.minus(daysAgo, ChronoUnit.DAYS), BigDecimal(from), BigDecimal(from)), Bar(now, BigDecimal("110"), BigDecimal("110"))),
    )

    private fun buttonTop() = compose.onNodeWithText("1Y").getUnclippedBoundsInRoot().top
    private fun answer(range: ChartRange, result: Result<List<Bar>>) {
        answers.getValue(range).complete(result)
        compose.waitForIdle()
    }

    @Before fun show() {
        val quote = Quote("ABC", BigDecimal("110"), BigDecimal("100"), now)
        // The loading spinner never stops moving, so the test moves time by hand.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            StockSimTheme(isDark = false) {
                StockScreen(
                    "ABC", SimState(Account.new(now), mapOf("ABC" to quote)), PaddingValues(),
                    loadAsset = { Asset(it, "Abc") }, loadChart = { _, range -> answers.getValue(range).await() },
                    loadQuotes = {}, order = { _, _, _ -> OrderOutcome.Filled }, onMessage = {},
                )
            }
        }
        step()
    }

    private fun step() = compose.mainClock.advanceTimeBy(500)

    @Test fun `range buttons never move and the change follows the range`() {
        val top = buttonTop()
        compose.onNodeWithText("+\$10.00 (+10.00%) from the last close").assertExists()
        answer(ChartRange.DAY, bars("101", 0)); step()
        assertEquals(top, buttonTop())

        compose.onNodeWithText("1M").performClick(); step()
        assertEquals(top, buttonTop())
        captureScreenRoboImage("build/screens/range-loading.png")

        // Switching again before the month arrives must work, and the late month must not replace the year.
        compose.onNodeWithText("1Y").performClick(); step()
        compose.onNodeWithText("1Y").assertIsSelected()
        answer(ChartRange.MONTH, bars("88", 30)); step()
        answer(ChartRange.YEAR, bars("55", 365)); step()
        compose.onNodeWithText("+\$55.00 (+100.00%) in the past year").assertExists()
        assertEquals(top, buttonTop())
        captureScreenRoboImage("build/screens/range-year.png")

        compose.onNodeWithText("1M").performClick(); step()
        compose.onNodeWithText("+\$22.00 (+25.00%) in the past month").assertExists()

        compose.onNodeWithText("5Y").performClick(); step()
        answer(ChartRange.FIVE_YEARS, Result.failure(PriceSourceException("No connection."))); step()
        compose.onNodeWithText("No connection.").assertExists()
        assertEquals(top, buttonTop())

        // A range seen before comes back at once, even while it reloads.
        answers[ChartRange.DAY] = CompletableDeferred()
        compose.onNodeWithText("1D").performClick(); step()
        compose.onNodeWithText("+\$10.00 (+10.00%) from the last close").assertExists()
        assertEquals(top, buttonTop())
    }

    @Test fun `a recent listing says when its history starts`() {
        answer(ChartRange.DAY, bars("101", 0)); step()
        compose.onNodeWithText("5Y").performClick(); step()
        answer(ChartRange.FIVE_YEARS, bars("220", 200)); step()
        compose.onNodeWithText("(\u221250.00%) since", substring = true).assertExists()
    }
}
