package com.gregmking.modemade.search

import android.app.KeyguardManager
import android.app.assist.AssistContent
import android.app.assist.AssistStructure
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** What Android starts for whoever chose Search as the phone's assistant. There is nothing for it to do until the power button is held. */
class AssistantService : VoiceInteractionService()

class AssistantSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = AssistantSession(this)
}

/** Opens the panel, and passes on the picture of the screen, which comes a little later. */
internal class AssistantSession(context: Context) : VoiceInteractionSession(context) {
    private val app = context.applicationContext as SearchApp

    override fun onPrepareShow(args: Bundle?, showFlags: Int) {
        // The panel is a page of its own.
        setUiEnabled(false)
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        // It would take the picture along with whatever is due to be erased.
        app.leaving.check()
        // Of a locked phone there is nothing to ask about, and over the panel it would be a picture of the panel.
        val isUseful = !app.leaving.isInSight && !context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        if (isUseful) app.screen.expect(isOff = userDisabledShowContext and SHOW_WITH_SCREENSHOT != 0)
        startAssistantActivity(Intent(SearchActivity.intent(context)).setAction(Intent.ACTION_ASSIST))
    }

    override fun onHandleScreenshot(screenshot: Bitmap?) {
        app.screen.came(screenshot)
        hide()
    }

    /** What Android knows about the page comes along with a picture. Nobody looks at it. */
    override fun onHandleAssist(state: AssistState) = Unit
    @Deprecated("Deprecated in Java")
    override fun onHandleAssist(data: Bundle?, structure: AssistStructure?, content: AssistContent?) = Unit
}

/** A picture of what was on the screen when the power button was held. It stays here unless someone adds it. Main thread only. */
@Stable
internal class Screen {
    var picture by mutableStateOf<Bitmap?>(null)
        private set
    private var isExpected = false
    /** Android's switch for it is off, so none will come. */
    var isOff by mutableStateOf(false)
        private set
    /** Someone wanted one all the same, and should know why there is none. */
    var isMissed by mutableStateOf(false)

    fun expect(isOff: Boolean = false) {
        forget()
        this.isOff = isOff
        isExpected = true
    }

    /** One that comes after someone has left is dropped. */
    fun came(new: Bitmap?) {
        if (isExpected) picture = new
        isExpected = false
    }

    fun forget() {
        picture = null
        isExpected = false
        isOff = false
        isMissed = false
    }
}
