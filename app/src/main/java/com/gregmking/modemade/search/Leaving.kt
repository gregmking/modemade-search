package com.gregmking.modemade.search

import android.app.Activity
import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.SystemClock

private const val MINUTE = 60_000L

/** Who leaves without closing finds everything as it was for a while. After that it is erased, whether they come back or not. */
internal class Leaving(private val app: SearchApp) : Application.ActivityLifecycleCallbacks {
    /** They went to read one of the sources, which takes longer. */
    var isReading = false
    /** How many of the app's pages can be seen. */
    private var here = 0
    val isInSight get() = here > 0
    /** When time is up, by a clock that also runs while the phone sleeps. */
    private var until: Long? = null
    private val handler = Handler(app.mainLooper)
    private val timer = Runnable(::check)
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val alarm by lazy { PendingIntent.getBroadcast(app, 0, Intent(app, EraseReceiver::class.java), PendingIntent.FLAG_IMMUTABLE) }

    override fun onActivityStarted(activity: Activity) {
        if (here++ > 0) return
        // Before anything is drawn.
        check()
        settle()
    }

    override fun onActivityStopped(activity: Activity) {
        if (--here > 0 || activity.isChangingConfigurations || app.isEmpty) return
        val time = if (isReading) 10 * MINUTE else 2 * MINUTE
        val end = SystemClock.elapsedRealtime() + time
        until = end
        // The timer is for an app that Android lets run. The alarm wakes one that is paused, and may come some minutes late.
        handler.postDelayed(timer, time)
        alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, end, alarm)
        if (app.session.isWorking) FinishService.start(app)
    }

    /** Erases everything if time is up. */
    fun check() {
        if (SystemClock.elapsedRealtime() >= (until ?: return)) app.forget()
    }

    /** There is nothing to wait for any more. */
    fun settle() {
        FinishService.stop(app)
        if (until == null) return
        until = null
        handler.removeCallbacks(timer)
        alarms.cancel(alarm)
    }

    // Also where the source opened beside the panel, which then never went out of sight.
    override fun onActivityResumed(activity: Activity) { isReading = false }

    // Android would keep a picture of the answer for longer than the app does.
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = activity.setRecentsScreenshotEnabled(false)

    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}

/** Wakes the app to erase what it holds. */
class EraseReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = (context.applicationContext as SearchApp).leaving.check()
}
