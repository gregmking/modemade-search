package com.gregmking.modemade.search

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Leaves a choice, and a key that isn't one, so that the panel opens on an emulator. It is never part of a release. */
class ProfileKey : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as SearchApp
        val provider = app.providers.first()
        app.settings.saveKey(provider, "not a key")
        app.settings.choose(provider)
    }
}
