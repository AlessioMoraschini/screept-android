package com.amdesigndevelopment.screept

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlin.concurrent.thread

/**
 * Keeps the chat alive when the app is not on the screen. There is no server that could wake the phone up, so it must
 * stay connected by itself:
 * - while somebody is connected the processor is kept awake, or the ping every 30 s would stop and the line drop;
 * - when nobody is, the phone may sleep and an alarm calls the contacts about every 15 minutes (Android decides exactly when).
 * With "stay reachable" off it only covers the time to go to another app and come back.
 */
class ChatService : Service() {

    private val chat get() = (application as App).chat
    private lateinit var awake: PowerManager.WakeLock
    private val main = Handler(Looper.getMainLooper())
    private val giveUp = Runnable {
        thread { chat.close() }
        stopSelf()
    }

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        running = this
        awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ScreepT:connected").apply { setReferenceCounted(false) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING else 0
            ServiceCompat.startForeground(this, 1, notification(), type)
        } catch (e: IllegalStateException) { // Android did not allow it now: the next time the app is opened
            Log.w("ScreepT", "Not started in the foreground", e)
            stopSelf()
            return START_NOT_STICKY
        }
        awake.acquire(30_000) // time to open and to call everybody
        val alarm = intent?.action == ACTION_CALL
        thread(name = "chat opening") {
            if (!chat.openIfPossible()) stopSelf()
            else if (alarm) chat.callEverybody()
        }
        scheduleCall()
        screen((application as App).visible)
        return if (chat.prefs.stayReachable.on) START_STICKY else START_NOT_STICKY
    }

    private fun notification() = NotificationCompat.Builder(this, Notifier.SERVICE).setSmallIcon(R.drawable.ic_stat_chat).setColor(Notifier.ACCENT)
        .setContentTitle(getString(R.string.service_title)).setContentText(getString(R.string.service_text)).setOngoing(true)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).build()

    private fun screen(visible: Boolean) {
        main.removeCallbacks(giveUp)
        if (!visible && !chat.prefs.stayReachable.on) main.postDelayed(giveUp, GRACE_MILLIS)
    }

    @SuppressLint("WakelockTimeout") // released as soon as nobody is connected, see onlineChanged
    private fun online(count: Int) {
        if (count > 0) awake.acquire() else awake.acquire(20_000)
    }

    /** Again and again, until the service ends */
    private fun scheduleCall() {
        if (chat.prefs.stayReachable.on) {
            getSystemService(AlarmManager::class.java)
                .setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + CALL_MILLIS, callIntent(this))
        }
    }

    override fun onDestroy() {
        running = null
        main.removeCallbacks(giveUp)
        if (awake.isHeld) awake.release()
    }

    /** After a restart of the phone, an update of the app, or the alarm */
    class Wake : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val chat = (context.applicationContext as App).chat
            if (!chat.prefs.stayReachable.on || !chat.vault.opensAlone) return
            if (intent.action == ACTION_CALL && running != null) running?.called() else start(context, intent.action == ACTION_CALL)
        }
    }

    private fun called() {
        awake.acquire(30_000)
        if (chat.onlineCount > 0) online(chat.onlineCount)
        chat.callEverybody()
        scheduleCall()
    }

    companion object {
        private const val ACTION_CALL = "screept.CALL"
        private const val CALL_MILLIS = 15 * 60_000L
        private const val GRACE_MILLIS = 5 * 60_000L
        @Volatile private var running: ChatService? = null

        private fun callIntent(context: Context) =
            PendingIntent.getBroadcast(context, 0, Intent(context, Wake::class.java).setAction(ACTION_CALL), PendingIntent.FLAG_IMMUTABLE)

        fun start(context: Context, call: Boolean = false) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, ChatService::class.java).setAction(if (call) ACTION_CALL else null))
            } catch (e: IllegalStateException) { // from the background Android may say no
                Log.w("ScreepT", "Service not started", e)
            }
        }

        fun stop(context: Context) {
            context.getSystemService(AlarmManager::class.java).cancel(callIntent(context))
            context.stopService(Intent(context, ChatService::class.java))
        }

        fun screenChanged(visible: Boolean) { running?.screen(visible) }

        fun onlineChanged(context: Context, count: Int) { running?.let { s -> s.main.post { if (running === s) s.online(count) } } }
    }
}
