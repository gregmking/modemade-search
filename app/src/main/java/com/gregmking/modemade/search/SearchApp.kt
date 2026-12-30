package com.gregmking.modemade.search

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gregmking.modemade.design.api.AppAskState
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

/** Holds the search someone is at, and what is being typed, in memory only. They outlast a turn of the phone, but not the app. */
open class SearchApp : Application() {
    internal open val vault get() = Vault.device
    internal open val perplexity by lazy { Perplexity() }
    internal val settings by lazy { Settings(this, vault) }
    internal val session by lazy {
        SearchSession(MainScope()) { talk, effort ->
            flow {
                val (key, wishes) = withContext(Dispatchers.IO) { settings.key to settings.wishes }
                emitAll(perplexity.ask(key, talk, instructions(ZonedDateTime.now(), wishes), effort))
            }
        }
    }
    internal var ask by mutableStateOf(AppAskState())
        private set
    internal var reading = Reading()
        private set
    internal val leaving by lazy { Leaving(this) }
    internal val isEmpty get() = session.turns.isEmpty() && session.trouble == null && ask.field.text.isEmpty()

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(leaving)
        session.onIdle = { FinishService.stop(this) }
    }

    /** The panel is gone, or was left for too long, and so is everything in it. */
    internal fun forget() {
        leaving.settle()
        session.clear()
        ask = AppAskState()
        reading = Reading()
    }
}
