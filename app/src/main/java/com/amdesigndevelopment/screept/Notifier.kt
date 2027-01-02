package com.amdesigndevelopment.screept

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.graphics.drawable.IconCompat
import kotlin.concurrent.thread

class Notifier(private val context: Context, private val prefs: Prefs) {

    private val manager = NotificationManagerCompat.from(context)
    /** The lines not read yet of each chat, to show them together */
    private val lines = HashMap<String, MutableList<Pair<Long, String>>>()

    init {
        context.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
            NotificationChannel(MESSAGES, context.getString(R.string.channel_messages), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(SERVICE, context.getString(R.string.channel_service), NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) },
        ))
    }

    private val allowed
        get() = prefs.notify.on && (Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    @SuppressLint("MissingPermission") // [allowed]
    @Synchronized fun message(key: String, title: String, text: String, avatar: ByteArray?) {
        if (!allowed) return
        val shown = if (prefs.preview.on) text else context.getString(R.string.notification_hidden)
        val all = lines.getOrPut(key) { mutableListOf() }.apply { add(System.currentTimeMillis() to shown) }
        val icon = avatar?.let(::small)
        val who = Person.Builder().setName(title).setKey(key).apply { if (icon != null) setIcon(IconCompat.createWithBitmap(icon)) }.build()
        val style = NotificationCompat.MessagingStyle(Person.Builder().setName(context.getString(R.string.me)).build())
        all.takeLast(6).forEach { (time, line) -> style.addMessage(line, time, who) }
        val reply = NotificationCompat.Action.Builder(0, context.getString(R.string.reply), action(key, ACTION_REPLY, PendingIntent.FLAG_MUTABLE))
            .addRemoteInput(RemoteInput.Builder(REPLY).setLabel(context.getString(R.string.type_here)).build())
            .setAuthenticationRequired(true).build() // not from a phone found on a table
        // on the lock screen: that something arrived, not from whom nor what
        val outside = base(context.getString(R.string.notification_hidden)).build()
        manager.notify(key, MESSAGE_ID, base(title).setStyle(style).setPublicVersion(outside)
            .setContentIntent(open(key)).addAction(reply)
            .addAction(0, context.getString(R.string.mark_read), action(key, ACTION_READ, PendingIntent.FLAG_IMMUTABLE)).build())
    }

    @SuppressLint("MissingPermission") // [allowed]
    fun request() {
        if (allowed) manager.notify(Chat.REQUEST_KEY, MESSAGE_ID, base(context.getString(R.string.request_title))
            .setContentText(context.getString(R.string.request_notification)).setContentIntent(open(null)).build())
    }

    @SuppressLint("MissingPermission") // [allowed]
    fun update(version: String) {
        if (allowed) manager.notify(UPDATE, MESSAGE_ID, base(context.getString(R.string.update_ready, version))
            .setCategory(NotificationCompat.CATEGORY_STATUS).setSilent(true).setContentIntent(open(null)).build())
    }

    private fun base(title: String) = NotificationCompat.Builder(context, MESSAGES).setSmallIcon(R.drawable.ic_stat_chat).setColor(ACCENT)
        .setContentTitle(title).setAutoCancel(true).setCategory(NotificationCompat.CATEGORY_MESSAGE)
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        // with the app open the list already shows it: a banner would cover the bar of the chat being read
        .setSilent((context.applicationContext as App).visible)

    /** An answer that could not leave: its text waits in the box of the chat */
    @SuppressLint("MissingPermission") // [allowed]
    fun notSent(key: String, why: String) {
        if (allowed) manager.notify(key, MESSAGE_ID, base(context.getString(R.string.app_name)).setContentText(why)
            .setStyle(NotificationCompat.BigTextStyle().bigText(why)).setContentIntent(open(key)).build())
    }

    /** The chat was locked: nothing of it stays on the screen of the phone */
    @Synchronized fun clear() {
        lines.clear()
        for (n in context.getSystemService(NotificationManager::class.java).activeNotifications) if (n.id == MESSAGE_ID && n.tag != UPDATE) manager.cancel(n.tag, n.id)
    }

    @Synchronized fun cancel(key: String) {
        lines.remove(key)
        manager.cancel(key, MESSAGE_ID)
    }

    private fun small(picture: ByteArray) = BitmapFactory.Options().run {
        inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(picture, 0, picture.size, this)
        inSampleSize = maxOf(1, minOf(outWidth, outHeight) / 128)
        inJustDecodeBounds = false
        BitmapFactory.decodeByteArray(picture, 0, picture.size, this)
    }

    private fun open(key: String?) = PendingIntent.getActivity(context, key.hashCode(),
        Intent(context, MainActivity::class.java).putExtra(KEY, key).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun action(key: String, what: String, flag: Int) = PendingIntent.getBroadcast(context, (what + key).hashCode(),
        Intent(context, ActionReceiver::class.java).setAction(what).putExtra(KEY, key), flag or PendingIntent.FLAG_UPDATE_CURRENT)

    /** "Reply" and "Read" of a notification */
    class ActionReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val chat = (context.applicationContext as App).chat
            val key = intent.getStringExtra(KEY) ?: return
            val text = if (intent.action == ACTION_REPLY) RemoteInput.getResultsFromIntent(intent)?.getCharSequence(REPLY)?.toString() else null
            val work = goAsync() // Android may have started the app only for this: the chat has to be opened first
            thread {
                try { chat.fromNotification(key, text) } finally { work.finish() }
            }
        }
    }

    companion object {
        const val SERVICE = "service"
        const val KEY = "chat"
        const val ACCENT = 0xFF2FB5A8.toInt()
        private const val MESSAGES = "messages"
        private const val MESSAGE_ID = 2
        private const val UPDATE = "update"
        private const val REPLY = "reply"
        private const val ACTION_REPLY = "screept.REPLY"
        private const val ACTION_READ = "screept.READ"
    }
}
