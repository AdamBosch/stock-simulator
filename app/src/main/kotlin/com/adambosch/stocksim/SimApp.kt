package com.adambosch.stocksim

import android.app.Application
import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.adambosch.stocksim.data.AccountFile
import com.adambosch.stocksim.data.AlpacaKeys
import com.adambosch.stocksim.data.AlpacaPriceSource
import com.adambosch.stocksim.data.AssetCache
import com.adambosch.stocksim.data.KeyStore
import com.adambosch.stocksim.data.SamplePriceSource
import com.adambosch.stocksim.data.Simulator
import com.adambosch.stocksim.data.ThemeChoice
import com.adambosch.stocksim.data.ThemeStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.concurrent.TimeUnit

class SimApp : Application() {
    private val keyStore by lazy { KeyStore(this) }
    private val current by lazy { MutableStateFlow(simulatorFor(keyStore.load())) }

    private val themeStore by lazy { ThemeStore(this) }
    private val currentTheme by lazy { MutableStateFlow(themeStore.load()) }

    val theme: StateFlow<ThemeChoice> get() = currentTheme
    val simulator: StateFlow<Simulator> get() = current
    val assets by lazy { AssetCache(File(filesDir, "assets.json")) }

    fun useTheme(choice: ThemeChoice) {
        themeStore.save(choice)
        currentTheme.value = choice
    }

    /** Saves the keys and switches prices. Sample and real prices each keep their own account. */
    fun useKeys(keys: AlpacaKeys?) {
        keyStore.save(keys)
        current.value = simulatorFor(keys)
        scheduleSync(this, enabled = keys != null)
    }

    private fun simulatorFor(keys: AlpacaKeys?) =
        if (keys == null) Simulator(SamplePriceSource(), AccountFile(File(filesDir, "account-sample.json")))
        else Simulator(AlpacaPriceSource(keys), AccountFile(File(filesDir, "account-real.json")))
}

/** Keeps shorts, waiting orders and the daily value up to date while the app is closed. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        (applicationContext as SimApp).simulator.value.sync()
        return Result.success() // The next run comes soon enough, so failures are not retried.
    }
}

private fun scheduleSync(context: Context, enabled: Boolean) {
    val work = WorkManager.getInstance(context)
    if (!enabled) {
        work.cancelUniqueWork("sync")
        return
    }
    val request = PeriodicWorkRequestBuilder<SyncWorker>(30, TimeUnit.MINUTES)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .build()
    work.enqueueUniquePeriodicWork("sync", ExistingPeriodicWorkPolicy.KEEP, request)
}
