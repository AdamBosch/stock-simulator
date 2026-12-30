package com.adambosch.stocksim.data

import android.content.Context
import androidx.core.content.edit
import com.adambosch.stocksim.engine.Account
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Duration

private val json = Json { ignoreUnknownKeys = true }

/** The account as one JSON file, swapped in whole so a crash never leaves half a file. */
class AccountFile(private val file: File) {
    fun load(): Account? = if (file.exists()) json.decodeFromString(Account.serializer(), file.readText()) else null
    fun save(account: Account) = file.replaceText(json.encodeToString(Account.serializer(), account))
}

/** The list of tradable stocks is several megabytes, so it is downloaded once a week. */
class AssetCache(private val file: File, private val maxAge: Duration = Duration.ofDays(7)) {
    private val serializer = ListSerializer(Asset.serializer())

    suspend fun get(source: PriceSource): List<Asset> {
        if (source.isSample) return source.assets()
        val saved = runCatching { json.decodeFromString(serializer, file.readText()) }.getOrNull()
        val age = System.currentTimeMillis() - file.lastModified()
        if (saved != null && age < maxAge.toMillis()) return saved
        return try {
            source.assets().also { file.replaceText(json.encodeToString(serializer, it)) }
        } catch (e: PriceSourceException) {
            saved ?: throw e
        }
    }
}

private fun File.replaceText(text: String) {
    val temp = File(parentFile, "$name.tmp")
    temp.writeText(text)
    Files.move(temp.toPath(), toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
}

enum class ThemeChoice(val label: String) { SYSTEM("Same as phone"), LIGHT("Light"), DARK("Dark") }

class ThemeStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load() = ThemeChoice.entries.find { it.name == prefs.getString("theme", null) } ?: ThemeChoice.SYSTEM
    fun save(choice: ThemeChoice) = prefs.edit { putString("theme", choice.name) }
}

/** Alpaca keys in private app storage. The backup rules keep this file off other devices. */
class KeyStore(context: Context) {
    private val prefs = context.getSharedPreferences("alpaca_keys", Context.MODE_PRIVATE)

    fun load(): AlpacaKeys? {
        val id = prefs.getString("id", null) ?: return null
        val secret = prefs.getString("secret", null) ?: return null
        return AlpacaKeys(id, secret)
    }

    fun save(keys: AlpacaKeys?) = prefs.edit(commit = true) {
        if (keys == null) clear() else putString("id", keys.id).putString("secret", keys.secret)
    }
}
