package com.amdesigndevelopment.screept

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Whether Android lets messages arrive while the app is not on the screen, and what to ask it when it does not */
class Background(private val app: App) {

    enum class Care { FINE, NO_NOTIFICATIONS, SLOWED, RESTRICTED }

    /** From when to when the app was not running, though it should have been */
    data class Gap(val from: Long, val to: Long)

    private val started = System.currentTimeMillis()
    private val _care = MutableStateFlow(look())
    val care = _care.asStateFlow()
    private val _gap = MutableStateFlow(closedByThePhone())
    val gap = _gap.asStateFlow()

    private fun look(): Care = when {
        !NotificationManagerCompat.from(app).areNotificationsEnabled() -> Care.NO_NOTIFICATIONS
        Build.VERSION.SDK_INT >= 28 && app.getSystemService(ActivityManager::class.java).isBackgroundRestricted -> Care.RESTRICTED
        !app.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(app.packageName) -> Care.SLOWED
        else -> Care.FINE
    }

    /** The page is on the screen, maybe back from the settings of the phone */
    fun refresh() {
        val now = look()
        if (now == _care.value) return
        _care.value = now
        ChatService.rearrange() // the alarms it may use have changed
    }

    fun gapSeen() {
        app.chat.prefs.gapSeen.value = (started / 1000).toInt()
        _gap.value = null
    }

    /** Android tells how the app ended only from version 11 on */
    private fun closedByThePhone(): Gap? {
        if (Build.VERSION.SDK_INT < 30 || !app.chat.prefs.stayReachable.on || !app.chat.vault.opensAlone) return null
        val last = app.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 1).firstOrNull() ?: return null
        val updated = app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime
        val boot = started - SystemClock.elapsedRealtime()
        val from = last.timestamp
        return Gap(from, started).takeIf { isGap(last.reason, from, started, boot, updated, app.chat.prefs.gapSeen.value * 1000L) }
    }

    @SuppressLint("BatteryLife") // a chat that has to stay reachable without a push service is what this permission is for
    fun settings(): Intent = when (_care.value) {
        Care.NO_NOTIFICATIONS -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, app.packageName)
        Care.SLOWED -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, own())
        else -> page()
    }

    /** The page of the app in the settings of the phone */
    fun page() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, own())

    /** Android wants a notification for what stays connected, and only the user can hide it: here is where */
    fun fixedNotice(): Intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, app.packageName)
        .putExtra(Settings.EXTRA_CHANNEL_ID, Notifier.SERVICE)

    fun fixedNoticeShown() = app.getSystemService(NotificationManager::class.java).getNotificationChannel(Notifier.SERVICE)?.importance != NotificationManager.IMPORTANCE_NONE

    fun open(context: Context, what: Intent) {
        try { context.startActivity(what) } catch (e: Exception) { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }

    private fun own() = Uri.fromParts("package", app.packageName, null)

    companion object {
        private const val SHORT_MILLIS = 5 * 60_000L

        /** An end that has nothing to do with the phone closing the app is not one, nor what Android repaired by itself in a few minutes */
        fun isGap(reason: Int, from: Long, to: Long, boot: Long, updated: Long, seen: Long): Boolean =
            reason !in setOf(ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR, ApplicationExitInfo.REASON_EXIT_SELF,
                ApplicationExitInfo.REASON_INITIALIZATION_FAILURE, ApplicationExitInfo.REASON_PERMISSION_CHANGE) &&
                to - from >= SHORT_MILLIS && from > boot && from > updated && from > seen
    }
}
