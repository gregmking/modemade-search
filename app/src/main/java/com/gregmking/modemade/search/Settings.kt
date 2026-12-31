package com.gregmking.modemade.search

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.util.Base64
import java.io.IOException

/** Kept in the app's private storage, and never backed up. */
@SuppressLint("UseKtx") // The shorter way to edit doesn't say whether it worked.
internal class Settings(context: Context, private val vault: Vault) {
    private val prefs = context.getSharedPreferences("search", Context.MODE_PRIVATE)

    /** The id of the provider someone chose. There is none until they do. */
    val choice: String? get() = prefs.getString(CHOICE, null)

    /** Whether it was kept. */
    fun choose(provider: Provider): Boolean = prefs.edit().putString(CHOICE, provider.id).commit()

    fun hasKey(provider: Provider) = prefs.contains(provider.record)

    fun key(provider: Provider) = read(provider.record)

    /** Whether it was kept. */
    fun saveKey(provider: Provider, key: String) = write(provider.record, key.trim())

    /** Whether it is gone. */
    fun removeKey(provider: Provider): Boolean = prefs.edit().remove(provider.record).commit()

    private val Provider.record get() = "${id}_key"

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

    /** Holding the power button opens Search listening, rather than with the keyboard, unless someone wants it otherwise. */
    var listensFirst: Boolean
        get() = prefs.getBoolean("listens", true)
        set(value) = prefs.edit().putBoolean("listens", value).apply()

    /** Modemade Voice writes down what is said, in place of the phone's own recognizer, for as long as it can. */
    var usesVoice: Boolean
        get() = prefs.getBoolean("voice", false)
        set(value) = prefs.edit().putBoolean("voice", value).apply()

    /** Ways that turned out not to work with this phone's recognizer. An update of the phone may change that. */
    var deafWays: Set<Way>
        get() = if (prefs.getString(DEAF_ON, null) != Build.FINGERPRINT) emptySet() else prefs.getStringSet(DEAF, null).orEmpty().mapNotNull { name -> Way.entries.find { it.name == name } }.toSet()
        set(value) = prefs.edit().putString(DEAF_ON, Build.FINGERPRINT).putStringSet(DEAF, value.map { it.name }.toSet()).apply()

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
        const val CHOICE = "provider"
        const val WISHES = "wishes"
        const val DEAF = "deaf"
        const val DEAF_ON = "deaf_on"
    }
}
