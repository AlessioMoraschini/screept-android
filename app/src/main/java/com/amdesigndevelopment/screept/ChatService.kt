package com.amdesigndevelopment.screept

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
 * stay connected by itself. The other side drops the line after 90 s of silence, and the pings of the engine stop when the processor
 * sleeps, so while somebody is connected ([Battery]):
 * - INSTANT keeps the processor awake;
 * - BALANCED lets it sleep and wakes it for a moment every [TICK_MILLIS] to say "I am here" ([Chat.keepAlive]). In deep sleep Android
 *   grants that only to the apps the user took out of the battery optimization: without it the processor is kept awake there;
 * - SAVER does nothing: the line drops, and comes back with the next call.
 * When nobody is connected the phone sleeps and an alarm calls the contacts about every 15 minutes (Android decides exactly when).
 * With "stay reachable" off it only covers the time to go to another app and come back.
 */
class ChatService : Service() {

    private val chat get() = (application as App).chat
    private val power get() = getSystemService(PowerManager::class.java)
    private val alarms get() = getSystemService(AlarmManager::class.java)
    /** Without an end, only when [arrange] says so */
    private lateinit var awake: PowerManager.WakeLock
    /** For the time of doing something */
    private lateinit var moment: PowerManager.WakeLock
    private var momentUntil = 0L
    private var count = 0
    private var lastOnline = 0L
    private var oldPeer = false
    /** Whether Android starts it again by itself: decided when it is started */
    private var sticky = false
    /** When the next tick rings; 0 = none is set. Whatever happens meanwhile does not put it off */
    private var tickAt = 0L
    private val tick = AlarmManager.OnAlarmListener { ticked() }
    private val sleepChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = arrange()
    }
    private val main = Handler(Looper.getMainLooper())
    private val giveUp = Runnable {
        thread { chat.close() }
        stopSelf()
    }

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        running = this
        awake = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ScreepT:connected").apply { setReferenceCounted(false) }
        moment = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ScreepT:moment").apply { setReferenceCounted(false) }
        ContextCompat.registerReceiver(this, sleepChanged, IntentFilter(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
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
        sticky = chat.prefs.stayReachable.on
        Diary.note("service started" + (intent?.action?.let { " by $it" } ?: if (intent == null) " again by Android" else ""))
        begin(intent?.action == ACTION_CALL)
        return if (sticky) START_STICKY else START_NOT_STICKY
    }

    private fun begin(alarm: Boolean) {
        stayAwake(30_000) // time to open and to call everybody
        thread(name = "chat opening") {
            if (!chat.openIfPossible()) stopSelf()
            else {
                if (alarm) chat.callEverybody()
                main.post { // what is known only now that the chat is open
                    arrange()
                    if (alarm) waitForWho()
                }
            }
        }
        scheduleCall()
        screen((application as App).visible)
    }

    private fun notification() = NotificationCompat.Builder(this, Notifier.SERVICE).setSmallIcon(R.drawable.ic_stat_chat).setColor(Notifier.ACCENT)
        .setContentTitle(getString(R.string.service_title)).setOngoing(true).setSilent(true).setShowWhen(false)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).build()

    private fun screen(visible: Boolean) {
        main.removeCallbacks(giveUp)
        if (!visible && !chat.prefs.stayReachable.on) main.postDelayed(giveUp, GRACE_MILLIS)
        arrange()
    }

    @Synchronized private fun stayAwake(millis: Long) {
        val until = SystemClock.elapsedRealtime() + millis
        if (until <= momentUntil) return // a shorter time would cut the one already granted
        momentUntil = until
        moment.acquire(millis)
    }

    private fun online(now: Int) {
        if (now > 0 || count > 0) lastOnline = SystemClock.elapsedRealtime()
        count = now
        arrange()
    }

    /** Always on the main thread: who keeps the line up from now on, the processor or the alarm */
    @SuppressLint("WakelockTimeout") // released as soon as nobody is connected
    private fun arrange() {
        if (running !== this) return
        val mode = chat.prefs.battery
        val free = power.isIgnoringBatteryOptimizations(packageName)
        val mail = chat.hasLetters()
        val letters = mail || chat.waitsForSomebody()
        val hold = mail && mode == Battery.INSTANT || count > 0 && (mode == Battery.INSTANT || mode == Battery.BALANCED && (oldPeer || power.isDeviceIdleMode && !free))
        if (hold) awake.acquire() else if (awake.isHeld) awake.release()
        val recent = lastOnline != 0L && SystemClock.elapsedRealtime() - lastOnline < RETRY_MILLIS
        // also when the processor is kept awake: some phones freeze the app all the same, and only an alarm gets through
        if (mode == Battery.SAVER || (application as App).visible || !(count > 0 || recent || letters)) {
            alarms.cancel(tick)
            alarms.cancel(tickIntent(this))
            tickAt = 0
            return
        }
        // a line has to be kept up; without one the phone only asks the server whether there is something, seldom when nobody writes
        val talking = System.currentTimeMillis() - chat.talkedAt < TALK_MILLIS
        val pause = if (!hold && (count > 0 || recent || talking)) TICK_MILLIS else MAIL_MILLIS
        val idle = power.isDeviceIdleMode && !free
        val at = if (tickAt > SystemClock.elapsedRealtime()) tickAt else SystemClock.elapsedRealtime() + pause
        tickAt = at
        if (free || idle) alarms.cancel(tick) else alarms.cancel(tickIntent(this)) // the permission may have just changed: one kind only
        try {
            // the first kind rings also in deep sleep, but only for who was taken out of the optimization; the second needs no permission
            if (free) alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, tickIntent(this))
            // in deep sleep the second would not ring at all: this one does, when Android wants (about every 9 minutes at most)
            else if (idle) alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, tickIntent(this))
            else alarms.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, "ScreepT:tick", tick, main)
        } catch (e: SecurityException) { // Android says that the app is free, and then refuses
            if (power.isDeviceIdleMode) alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, tickIntent(this))
            else alarms.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, "ScreepT:tick", tick, main)
        }
    }

    private fun ticked() {
        Diary.note("looked for messages" + late(tickAt) + (if (power.isDeviceIdleMode) ", deep sleep" else "") + (if (chat.transport == Transport.NONE) ", no network" else ""))
        tickAt = 0
        stayAwake(4_000)
        thread(name = "chat keep alive") {
            if (chat.usesServer()) stayAwake(10_000) // a request to the site takes longer than a frame on an open line
            val recent = lastOnline != 0L && SystemClock.elapsedRealtime() - lastOnline < RETRY_MILLIS
            val old = if (count > 0 || recent) !chat.keepAlive() else oldPeer.also { chat.checkMail() }
            main.post { oldPeer = old; arrange() }
            main.postDelayed({ if (running === this && chat.somebodyCalls()) stayAwake(60_000) }, 7_000)
        }
    }

    private fun late(due: Long): String {
        val seconds = (SystemClock.elapsedRealtime() - due) / 1000
        return if (due == 0L || seconds < 10) "" else " $seconds s LATE"
    }

    /** Again and again, until the service ends */
    private fun scheduleCall() {
        if (chat.prefs.stayReachable.on) {
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + CALL_MILLIS, callIntent(this))
        }
    }

    override fun onDestroy() {
        Diary.note("service ended")
        running = null
        if (!(application as App).visible) Files.forget(this) // from now on no alarm would do it
        main.removeCallbacks(giveUp)
        unregisterReceiver(sleepChanged)
        alarms.cancel(tick)
        alarms.cancel(tickIntent(this))
        if (awake.isHeld) awake.release()
        if (moment.isHeld) moment.release()
    }

    /** After a restart of the phone, an update of the app, or the alarm */
    class Wake : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            running?.let { if (intent.action == ACTION_TICK) return it.ticked() }
            val chat = (context.applicationContext as App).chat
            if (!chat.prefs.stayReachable.on || !chat.vault.opensAlone) return
            if (intent.action == ACTION_CALL && running != null) running?.called() else start(context, intent.action == ACTION_CALL || intent.action == ACTION_TICK)
        }
    }

    private fun called() {
        Diary.note("called everybody")
        stayAwake(30_000)
        online(chat.onlineCount)
        chat.callEverybody()
        waitForWho()
        scheduleCall()
    }

    /** Who is at the server may need a minute to meet us: awake until then, but only if there is somebody */
    private fun waitForWho() {
        main.postDelayed({ if (running === this && (chat.somebodyWaits() || chat.somebodyCalls())) stayAwake(60_000) }, 20_000)
    }

    companion object {
        private const val ACTION_CALL = "screept.CALL"
        private const val ACTION_TICK = "screept.TICK"
        /** Under the 90 s after which the other side gives up, with room for a late alarm */
        private const val TICK_MILLIS = 55_000L
        /** How long who has just gone is called at every tick, before leaving it to the slower alarm */
        private const val RETRY_MILLIS = 5 * 60_000L
        /** With nobody connected: how often the server is asked for messages, and for how long after the last one it is asked at every tick */
        private const val MAIL_MILLIS = 3 * 60_000L
        private const val TALK_MILLIS = 20 * 60_000L
        private const val CALL_MILLIS = 15 * 60_000L
        private const val GRACE_MILLIS = 5 * 60_000L
        @Volatile private var running: ChatService? = null

        private fun callIntent(context: Context) =
            PendingIntent.getBroadcast(context, 0, wake(context, ACTION_CALL), PendingIntent.FLAG_IMMUTABLE)

        private fun tickIntent(context: Context) =
            PendingIntent.getBroadcast(context, 1, wake(context, ACTION_TICK), PendingIntent.FLAG_IMMUTABLE)

        /** In the queue of what is urgent: the other one waits when the phone is busy or the app is frozen */
        private fun wake(context: Context, action: String) = Intent(context, Wake::class.java).setAction(action).addFlags(Intent.FLAG_RECEIVER_FOREGROUND)

        fun start(context: Context, call: Boolean = false) {
            // already there: started again it would show once more the notification that the user has just swiped away
            running?.let { s -> if (s.sticky == s.chat.prefs.stayReachable.on) { s.main.post { if (running === s) s.begin(call) }; return } }
            try {
                ContextCompat.startForegroundService(context, Intent(context, ChatService::class.java).setAction(if (call) ACTION_CALL else null))
            } catch (e: IllegalStateException) { // from the background Android may say no
                Log.w("ScreepT", "Service not started", e)
            }
        }

        fun stop(context: Context) {
            context.getSystemService(AlarmManager::class.java).cancel(callIntent(context))
            context.getSystemService(AlarmManager::class.java).cancel(tickIntent(context))
            context.stopService(Intent(context, ChatService::class.java))
        }

        /** Something is arriving or leaving: the processor must not fall asleep half way */
        fun busy(millis: Long = 10_000) { running?.stayAwake(millis) }

        /** The choice about the battery changed */
        fun rearrange() { running?.let { s -> s.chat.batteryChanged(); s.main.post(s::arrange) } }

        fun screenChanged(visible: Boolean) { running?.screen(visible) }

        fun onlineChanged(context: Context, count: Int) { running?.let { s -> s.main.post { if (running === s) s.online(count) } } }
    }
}
