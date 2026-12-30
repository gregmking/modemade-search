package com.gregmking.modemade.search

import android.content.Context
import android.util.Base64
import androidx.core.content.edit
import java.io.IOException

/** Kept in the app's private storage, and never backed up. */
internal class Settings(context: Context, private val vault: Vault) {
    private val prefs = context.getSharedPreferences("search", Context.MODE_PRIVATE)

    val hasKey get() = prefs.contains(KEY)

    /** The Perplexity key, encrypted where it is kept. Empty without one, or if this phone can't read it any more. Slow: not for the main thread. */
    val key: String
        get() = try {
            prefs.getString(KEY, null)?.let { vault.decrypt(Base64.decode(it, Base64.NO_WRAP), KEY).decodeToString() }.orEmpty()
        } catch (_: IOException) {
            ""
        } catch (_: IllegalArgumentException) {
            ""
        }

    /** Whether it was kept. */
    fun saveKey(key: String): Boolean = try {
        prefs.edit(commit = true) { putString(KEY, Base64.encodeToString(vault.encrypt(key.trim().toByteArray(), KEY), Base64.NO_WRAP)) }
        this.key == key.trim()
    } catch (_: IOException) {
        false
    }

    fun removeKey() = prefs.edit(commit = true) { remove(KEY) }

    private companion object {
        const val KEY = "perplexity_key"
    }
}
