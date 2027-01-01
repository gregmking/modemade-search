package com.gregmking.modemade.search

import android.app.Application
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gregmking.modemade.common.languageOf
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
    /** Everyone there is to choose from, by name. */
    internal open val providers: List<Provider> by lazy { listOf(Claude(), Grok(), OpenAI(), Perplexity()) }
    internal val settings by lazy { Settings(this, vault) }
    /** Who answers. Null until someone has chosen, and while there is no key for the one they chose. */
    internal val provider get() = providers.find { it.id == settings.choice && settings.hasKey(it) }
    /** Who got the last question. By the time something is wrong with it, someone may have chosen another. */
    internal var asked by mutableStateOf<Provider?>(null)
        private set
    internal val session by lazy {
        SearchSession(MainScope()) { talk, effort ->
            flow {
                val provider = provider ?: throw Refused(Trouble.Key)
                asked = provider
                val (key, wishes) = withContext(Dispatchers.IO) { settings.key(provider) to settings.wishes }
                emitAll(provider.ask(key, talk, instructions(ZonedDateTime.now(), provider.citing, wishes), effort))
            }
        }
    }
    internal open val reader by lazy { AttachmentReader(this) }
    internal val attachments by lazy { Attachments(MainScope(), reader) { session.turns.flatMap { it.attachments } } }
    internal val screen = Screen()
    internal open val voice: Reader by lazy { PhoneReader(this) }
    internal val speaking by lazy { Speaking(MainScope(), voice, ::languageOf) }
    /** Whether Modemade Voice could write down what is said. */
    internal open val hasVoiceApp get() = voiceApp() != null
    internal open val ears: Ears by lazy { PhoneEars(this) }
    internal val listening by lazy { Listening(ears, settings) }
    internal var ask by mutableStateOf(AppAskState())
        private set
    internal var reading = Reading()
        private set
    internal val leaving by lazy { Leaving(this) }
    internal val isEmpty get() = session.turns.isEmpty() && session.trouble == null && ask.field.text.isEmpty() && attachments.list.isEmpty() && !attachments.isReading && screen.picture == null

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(leaving)
        session.onIdle = { FinishService.stop(this) }
    }

    /** The one that was seen last, for as long as it is there. What the app holds is shown there. */
    internal var panel: SearchActivity? = null

    /** The panel comes in anew, also with something kept from before. */
    internal fun arrive() { ask = AppAskState(ask.field) }

    /** Writes what is said where it could be typed. */
    internal fun listen() {
        val field = ask.field
        speaking.stop()
        listening.start(field.text.toString()) { field.setTextAndPlaceCursorAtEnd(it) }
    }

    /** The panel is gone, or was left for too long, and so is everything in it. */
    internal fun forget() {
        leaving.settle()
        listening.cancel()
        listening.forgetTrouble()
        attachments.clear()
        screen.forget()
        speaking.stop()
        speaking.forgetTrouble()
        session.clear()
        ask = AppAskState()
        reading = Reading()
    }
}
