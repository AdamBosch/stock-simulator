package com.adambosch.stocksim

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.adambosch.stocksim.data.ThemeChoice
import com.adambosch.stocksim.ui.ActivityScreen
import com.adambosch.stocksim.ui.MarketScreen
import com.adambosch.stocksim.ui.PortfolioScreen
import com.adambosch.stocksim.ui.SettingsScreen
import com.adambosch.stocksim.ui.SimViewModel
import com.adambosch.stocksim.ui.StockScreen
import com.adambosch.stocksim.ui.StockSimTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as SimApp
        setContent {
            val choice by app.theme.collectAsStateWithLifecycle()
            val isDark = when (choice) {
                ThemeChoice.SYSTEM -> isSystemInDarkTheme()
                ThemeChoice.LIGHT -> false
                ThemeChoice.DARK -> true
            }
            // The clock and battery icons must match the app, even when the phone uses the other theme.
            LaunchedEffect(isDark) {
                val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { isDark }
                enableEdgeToEdge(bars, bars)
            }
            StockSimTheme(isDark) { App(choice, app::useTheme) }
        }
    }
}

private enum class Tab(val route: String, val title: String, val icon: Int) {
    PORTFOLIO("portfolio", "Portfolio", R.drawable.ic_portfolio),
    MARKET("market", "Market", R.drawable.ic_market),
    ACTIVITY("activity", "Activity", R.drawable.ic_activity),
    SETTINGS("settings", "Settings", R.drawable.ic_settings),
}

private const val REFRESH_MILLIS = 15_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(theme: ThemeChoice, onTheme: (ThemeChoice) -> Unit, viewModel: SimViewModel = viewModel { SimViewModel(this[APPLICATION_KEY]!!) }) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val symbol = entry?.arguments?.getString("symbol")
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                viewModel.sync()
                delay(REFRESH_MILLIS)
            }
        }
    }

    fun openTab(tab: Tab) = nav.navigate(tab.route) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(symbol ?: Tab.entries.find { it.route == route }?.title ?: "") },
                navigationIcon = {
                    if (symbol != null) IconButton({ nav.popBackStack() }) { Icon(painterResource(R.drawable.ic_back), "Back") }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = route == tab.route, onClick = { openTab(tab) },
                        icon = { Icon(painterResource(tab.icon), null) }, label = { Text(tab.title) },
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val open = { s: String -> nav.navigate("stock/$s") }
        NavHost(nav, Tab.PORTFOLIO.route) {
            composable(Tab.PORTFOLIO.route) {
                PortfolioScreen(state, viewModel.isSample, padding, open, { openTab(Tab.MARKET) }, { viewModel.cancel(it) })
            }
            composable(Tab.MARKET.route) { MarketScreen(state, padding, viewModel::search, viewModel::loadQuotes, open) }
            composable(Tab.ACTIVITY.route) { ActivityScreen(state.account, padding) }
            composable(Tab.SETTINGS.route) {
                SettingsScreen(
                    state, viewModel.isSample, theme, onTheme, padding,
                    viewModel::connect, viewModel::sync, viewModel::disconnect,
                ) { viewModel.reset() }
            }
            composable("stock/{symbol}") {
                StockScreen(
                    it.arguments?.getString("symbol")!!, state, padding,
                    viewModel::asset, viewModel::chart, viewModel::loadQuotes, viewModel::order,
                ) { message -> scope.launch { snackbar.showSnackbar(message) } }
            }
        }
    }
}
