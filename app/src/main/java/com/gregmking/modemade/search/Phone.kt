package com.gregmking.modemade.search

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.PersistableBundle
import android.provider.Settings
import androidx.core.net.toUri

/** For what stands over the panel for a while, and isn't leaving it. */
internal fun Intent.comingBack(): Intent = addFlags(Intent.FLAG_ACTIVITY_NO_USER_ACTION)

/** Opens a page in a browser tab over the panel, so that Back leads to the answer again. False without a browser. */
internal fun Context.openWeb(address: String): Boolean = try {
    // What makes it a tab, for browsers that know how. Others open as they always do.
    startActivity(Intent(Intent.ACTION_VIEW, address.toUri()).putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) }).comingBack())
    true
} catch (_: ActivityNotFoundException) {
    false
}

/** Where Android keeps its choice of assistant. Some phones only have the page above it. */
internal fun Context.openAssistantSetting() {
    for (page in listOf(Settings.ACTION_VOICE_INPUT_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) try {
        return startActivity(Intent(page).comingBack())
    } catch (_: ActivityNotFoundException) {
        continue
    }
}

/** Where Android keeps the voices that read aloud. Its page has no public name. */
internal fun Context.openVoiceSettings() {
    for (page in listOf("com.android.settings.TTS_SETTINGS", Settings.ACTION_ACCESSIBILITY_SETTINGS)) try {
        return startActivity(Intent(page).comingBack())
    } catch (_: ActivityNotFoundException) {
        continue
    }
}

/** Where someone can allow what they turned down. */
internal fun Context.openAppSettings() = startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()).comingBack())

/** Marked as private, so the phone doesn't show it as it is copied. */
internal fun Context.copy(text: String) = getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(getString(R.string.product_name), text).apply {
    description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
})

internal fun Context.share(text: String) = startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null).comingBack())
