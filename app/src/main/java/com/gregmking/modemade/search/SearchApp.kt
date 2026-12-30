package com.gregmking.modemade.search

import android.app.Application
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
                val key = withContext(Dispatchers.IO) { settings.key }
                emitAll(perplexity.ask(key, talk, instructions(ZonedDateTime.now(), wishes = ""), effort))
            }
        }
    }
    internal var ask = AppAskState()
        private set

    /** The panel is gone, and everything in it. */
    internal fun forget() {
        session.clear()
        ask = AppAskState()
    }
}
