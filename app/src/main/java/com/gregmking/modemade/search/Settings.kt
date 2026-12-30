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

    /** The Perplexity key. */
    val key get() = read(KEY)

    /** Whether it was kept. */
    fun saveKey(key: String) = write(KEY, key.trim())

    /** Whether it is gone. */
    fun removeKey(): Boolean = prefs.edit().remove(KEY).commit()

    /** How someone wants to be answered, in their own words. */
    val wishes get() = read(WISHES)

    /** Whether they were kept, or are gone if there are none. */
    fun saveWishes(wishes: String): Boolean {
        if (wishes.isNotBlank()) return write(WISHES, wishes.trim())
        return prefs.edit().remove(WISHES).commit()
    }

    /** The tile says so itself: Android can't be asked. */
    var hasTile: Boolean
        get() = prefs.getBoolean("tile", false)
        set(value) = prefs.edit().putBoolean("tile", value).apply()

    /** Encrypted where it is kept. Empty if there is nothing, or if this phone can't read it any more. Slow: not for the main thread. */
    private fun read(name: String): String = try {
        prefs.getString(name, null)?.let { vault.decrypt(Base64.decode(it, Base64.NO_WRAP), name).decodeToString() }.orEmpty()
    } catch (_: IOException) {
        ""
    } catch (_: IllegalArgumentException) {
        ""
    }

    private fun write(name: String, value: String): Boolean = try {
        prefs.edit().putString(name, Base64.encodeToString(vault.encrypt(value.toByteArray(), name), Base64.NO_WRAP)).commit() && read(name) == value
    } catch (_: IOException) {
        false
    }

    private companion object {
        const val KEY = "perplexity_key"
        const val WISHES = "wishes"
    }
}
