package com.gregmking.modemade.search

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

private const val CHANNEL = "finishing"

/** Keeps Android from pausing the app while it finishes a search someone has left. It says nothing of the question. Main thread only. */
class FinishService : Service() {
    private val awake by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "search:finish").apply { setReferenceCounted(false) } }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android ends the app unless each start shows this, also when the search is already over.
        try {
            getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.finishing_channel), NotificationManager.IMPORTANCE_LOW))
            val notification = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_search).setContentTitle(getString(R.string.finishing)).build()
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) startForeground(1, notification)
            else startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
            isShown = true
        } catch (_: RuntimeException) {
            // Not allowed now. The search goes on for as long as Android lets it.
            isWanted = false
        }
        if (isWanted) awake.acquire(LONGEST) else stopSelf()
        return START_NOT_STICKY
    }

    // Android gives it about three minutes. The first is called on Android 14, the second from 15 on.
    override fun onTimeout(startId: Int) = stop(this)
    override fun onTimeout(startId: Int, fgsType: Int) = stop(this)

    override fun onDestroy() {
        awake.release()
        isShown = false
        super.onDestroy()
    }

    companion object {
        /** Longer than any search takes. */
        private const val LONGEST = 170_000L
        private var isWanted = false
        private var isShown = false

        fun start(context: Context) {
            if (isWanted) return
            isWanted = true
            try {
                context.startForegroundService(Intent(context, FinishService::class.java))
            } catch (_: RuntimeException) {
                isWanted = false
            }
        }

        fun stop(context: Context) {
            isWanted = false
            // One that is still starting ends itself.
            if (isShown) context.stopService(Intent(context, FinishService::class.java))
        }
    }
}
