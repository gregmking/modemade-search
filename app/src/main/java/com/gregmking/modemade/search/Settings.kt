package com.gregmking.modemade.search

import android.annotation.SuppressLint
import android.content.Context
import android.util.Base64
import java.io.IOException

/** Kept in the app's private storage, and never backed up. */
@SuppressLint("UseKtx") // The shorter way to edit doesn't say whether it worked.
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
        prefs.edit().putString(KEY, Base64.encodeToString(vault.encrypt(key.trim().toByteArray(), KEY), Base64.NO_WRAP)).commit() && this.key == key.trim()
    } catch (_: IOException) {
        false
    }

    /** Whether it is gone. */
    fun removeKey(): Boolean = prefs.edit().remove(KEY).commit()

    private companion object {
        const val KEY = "perplexity_key"
    }
}
