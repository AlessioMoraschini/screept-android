package com.amdesigndevelopment.screept

import android.Manifest
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.os.BundleCompat
import androidx.lifecycle.lifecycleScope
import com.amdesigndevelopment.screept.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize

sealed interface Screen : Parcelable {
    @Parcelize data object Chats : Screen
    @Parcelize data class Talk(val key: String) : Screen
    @Parcelize data class Invite(val group: String?, val again: String?) : Screen
    @Parcelize data class Join(val text: String) : Screen
    @Parcelize data class Safety(val id: String) : Screen
    @Parcelize data class Details(val key: String) : Screen
    @Parcelize data class Ticket(val group: String) : Screen
    @Parcelize data class Picture(val file: FileRef) : Screen
    @Parcelize data class SendTo(val text: String?, val files: List<Uri>) : Screen
    @Parcelize data class Send(val person: String, val files: List<Uri>, val text: String? = null) : Screen
    @Parcelize data object NewGroup : Screen
    @Parcelize data object Profile : Screen
    @Parcelize data object Settings : Screen
    @Parcelize data object Appearance : Screen
    @Parcelize data object Licenses : Screen
}

/** What the screens can use: the last snapshot, the chat, and where to go */
class Ui(val chat: Chat) {
    var state by mutableStateOf(Snapshot())
    val stack = mutableStateListOf<Screen>(Screen.Chats)

    fun go(s: Screen) { if (stack.last() != s) stack.add(s); shown() } // touched twice
    fun replace(s: Screen) { stack.removeAt(stack.lastIndex); go(s) }
    fun replaceTop(s: Screen) { home(); go(s) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex); shown() }
    fun home() { while (stack.size > 1) stack.removeAt(stack.lastIndex); shown() }
    /** The page speaks of a chat that is not there: deleted, or refused by the other one */
    fun lost(s: Screen) = state.lacks(s)

    /** Rotation, or Android closing the page behind a picker: the place comes back, and the drafts that are not on the disk */
    fun save(to: Bundle) {
        to.putParcelableArrayList("stack", ArrayList(stack))
        to.putStringArrayList("drafts", ArrayList(chat.loose().flatMap { listOf(it.key, it.value.text) }))
    }

    fun restore(from: Bundle) {
        BundleCompat.getParcelableArrayList(from, "stack", Screen::class.java)?.takeIf { it.isNotEmpty() }?.let { stack.clear(); stack.addAll(it) }
        from.getStringArrayList("drafts")?.chunked(2)?.forEach { (key, text) -> if (chat.draft(key).empty) chat.draft(key, Draft(text)) }
    }

    fun shown() = chat.show((stack.last() as? Screen.Talk)?.key)
}

class MainActivity : ComponentActivity() {

    private val app get() = application as App
    private lateinit var ui: Ui
    private var locked by mutableStateOf(false)
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    /** The question is on the screen: coming back from it passes through onStart before its answer arrives */
    private var asking = false
    /** Gone somewhere else while it was asked: Android takes the question away and says "cancelled", but only when the app comes back */
    private var wentAway = false
    private val askOwner = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        asking = false
        if (it.resultCode == RESULT_OK) unlocked() else if (wentAway) askNow() else finish()
    }

    /** Before Android 11 the question is a page that covers this one: this one stops anyway, and only these words of Android tell that the user left */
    private val leaving = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { if (asking) wentAway = true }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        ui = Ui(app.chat)
        state?.let(ui::restore)
        asking = state?.getBoolean(ASKING) == true
        // in another process: Android ended the one that was asking
        wentAway = state?.getBoolean(WENT_AWAY) == true || asking && state?.getString(PROCESS) != process
        if (Build.VERSION.SDK_INT < 30) {
            @Suppress("DEPRECATION") // Home and the recent apps; others may send it too: the worst they get is that the PIN is asked again
            val words = IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS).apply { addAction(Intent.ACTION_SCREEN_OFF) }
            ContextCompat.registerReceiver(this, leaving, words, ContextCompat.RECEIVER_EXPORTED)
        }
        locked = app.chat.prefs.lock.on && !freshlyUnlocked()
        lifecycleScope.launch { app.chat.state.collect { ui.state = it } }
        lifecycleScope.launch { app.chat.notes.collect { Toast.makeText(this@MainActivity, it, Toast.LENGTH_LONG).show() } }
        lifecycleScope.launch {
            combine(app.chat.prefs.hideContent.flow, app.chat.prefs.lock.flow) { a, b -> a || b }.collect {
                if (it) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
        lifecycleScope.launch {
            app.chat.prefs.lookFlow.collect { look ->
                val dark = when (look.mode) {
                    Mode.SYSTEM -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
                    Mode.LIGHT -> false
                    else -> true
                }
                val bars = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
                enableEdgeToEdge(bars, bars)
            }
        }
        lifecycleScope.launch {
            app.chat.phase.collect {
                if (it != Chat.Phase.OPEN) return@collect
                ChatService.start(this@MainActivity) // here and not in the page of the password: that one is gone as soon as the chat opens
                if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        // Android keeps a picture of the last screen on the disk, for the recent apps: not of this one
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        window.decorView.filterTouchesWhenObscured = true // another app drawing over this one cannot steal a "yes"
        // opened again from the recent apps it gets the old one: what was shared then is not shared now
        if (state == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) receive(intent)
        // before Android 9 a box that goes away gives the cursor to the next one, and the keyboard comes up by itself: here it goes to nobody
        if (Build.VERSION.SDK_INT < 28) findViewById<View>(android.R.id.content).isFocusableInTouchMode = true
        setContent {
            val look by app.chat.prefs.lookFlow.collectAsState()
            ScreepTTheme(look) { Quiet { Root() } }
        }
    }

    @Composable
    private fun Root() {
        val phase by app.chat.phase.collectAsState()
        val stuck by app.chat.stuck.collectAsState()
        val requests by app.chat.requests.collectAsState()
        val named by app.chat.named.collectAsState()
        Box(Modifier.fillMaxSize().background(colors.panel)) {
            if (locked) return@Box
            val accepted by app.chat.prefs.betaAccepted.flow.collectAsState()
            if (!accepted) {
                BetaScreen { app.chat.prefs.betaAccepted.on = true }
                return@Box
            }
            if (phase != Chat.Phase.OPEN || !ui.state.open) { // the two do not arrive in the same moment
                // for a moment, while the kept password opens it
                if (phase == Chat.Phase.CLOSED && (stuck || !app.chat.vault.opensAlone)) DoorScreen(ui)
                else LinearProgressIndicator(Modifier.align(Alignment.Center).width(120.dp), color = colors.accent, trackColor = colors.line)
                return@Box
            }
            BackHandler(ui.stack.size > 1) { ui.back() }
            val screen = ui.stack.last()
            val lost = ui.lost(screen)
            LaunchedEffect(screen, lost) {
                if (!lost) return@LaunchedEffect
                delay(1500) // one just made may not be in the list yet
                ui.home()
            }
            // the pages below keep their place in a long list, those that were left forget everything
            val places = rememberSaveableStateHolder()
            val open = ui.stack.toList()
            val before = remember { mutableSetOf<Screen>() }
            LaunchedEffect(open) {
                (before - open.toSet()).forEach(places::removeState)
                before.clear()
                before += open
            }
            key(screen) { places.SaveableStateProvider(screen) {
                when (screen) {
                    Screen.Chats -> ListScreen(ui)
                    is Screen.Talk -> TalkScreen(ui, screen.key)
                    is Screen.Invite -> InviteScreen(ui, screen.group, screen.again)
                    is Screen.Join -> JoinScreen(ui, screen.text)
                    is Screen.Safety -> SafetyScreen(ui, screen.id)
                    is Screen.Details -> DetailsScreen(ui, screen.key)
                    is Screen.Ticket -> TicketScreen(ui, screen.group)
                    is Screen.Picture -> PictureScreen(ui, screen.file)
                    is Screen.SendTo -> SendToScreen(ui, screen.text, screen.files)
                    is Screen.Send -> SendScreen(ui, screen.person, screen.files, screen.text)
                    Screen.NewGroup -> NewGroupScreen(ui)
                    Screen.Profile -> ProfileScreen(ui)
                    Screen.Settings -> SettingsScreen(ui)
                    Screen.Appearance -> AppearanceScreen(ui)
                    Screen.Licenses -> LicensesScreen(ui)
                }
            } }
            requests.firstOrNull()?.let { RequestDialog(ui, it) } ?: named.firstOrNull()?.let { NamedDialog(ui, it) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receive(intent)
    }

    /** From a notification, an invite touched in another app, or "share" */
    private fun receive(intent: Intent) {
        intent.getStringExtra(Notifier.KEY)?.takeIf { it.matches(Regex("[cg][0-9a-f]{8,}")) }?.let { return ui.replaceTop(Screen.Talk(it)) }
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString?.let { ui.replaceTop(Screen.Join(it)) }
            Intent.ACTION_SEND -> {
                val file = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                val text = sharedText(intent)
                if (file != null) ui.replaceTop(Screen.SendTo(text, safe(listOf(file))))
                else if (text != null) ui.replaceTop(if (Pasted.of(Pasted.find(text)) == Pasted.UNKNOWN) Screen.SendTo(text, emptyList()) else Screen.Join(Pasted.find(text)))
            }
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let {
                ui.replaceTop(Screen.SendTo(sharedText(intent), safe(it)))
            }
        }
    }

    private fun sharedText(intent: Intent): String? {
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() } ?: return null
        if (text.length <= Chat.MAX_TEXT) return text
        Toast.makeText(this, getString(R.string.too_long, Chat.MAX_TEXT), Toast.LENGTH_LONG).show()
        return null
    }

    /** Another app could name our own files, or a path, to make us send them: only content of other apps is accepted */
    private fun safe(uris: List<Uri>) = uris.filter { it.scheme == "content" && it.authority?.startsWith(packageName) != true }

    override fun onStart() {
        super.onStart()
        shownOne = this
        app.visible = true
        if (app.chat.prefs.lock.on && !freshlyUnlocked()) {
            locked = true
            Files.forget(this)
            if (!asking) askNow()
        } else locked = false
        ui.shown()
        app.chat.screen(!locked)
        ChatService.screenChanged(true)
        if (app.chat.vault.opensAlone || app.chat.phase.value == Chat.Phase.OPEN) {
            ChatService.start(this)
            app.chat.callEverybody()
        }
    }

    override fun onResume() {
        super.onResume()
        app.background.refresh()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        ui.save(out)
        out.putBoolean(ASKING, asking)
        out.putBoolean(WENT_AWAY, wentAway)
        out.putString(PROCESS, process)
    }

    override fun onStop() {
        super.onStop()
        if (!locked) lastSeen = SystemClock.elapsedRealtime()
        if (asking && Build.VERSION.SDK_INT >= 30 && !isChangingConfigurations) wentAway = true
        if (shownOne !== this) return // left with "back" and opened again: the new page starts before the old one stops
        shownOne = null
        app.visible = false
        app.chat.screen(false)
        ChatService.screenChanged(false)
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT < 30) unregisterReceiver(leaving)
        super.onDestroy()
    }

    private fun askNow() {
        wentAway = false
        @Suppress("DEPRECATION") // the simplest way that works from Android 8 on, with fingerprint, face or PIN
        val ask = getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent("ScreepT", null) ?: return unlocked()
        asking = true
        askOwner.launch(ask)
    }

    private fun unlocked() {
        lastSeen = SystemClock.elapsedRealtime()
        locked = false
        app.chat.screen(true)
    }

    private fun freshlyUnlocked() = lastSeen != 0L && SystemClock.elapsedRealtime() - lastSeen < app.chat.prefs.lockAfter.value * 1000L

    private companion object {
        const val ASKING = "asking"
        const val WENT_AWAY = "went away"
        const val PROCESS = "process"
        val process = java.util.UUID.randomUUID().toString()
        /** When the owner was last seen using the app: for a minute it is not asked again */
        @Volatile var lastSeen = 0L
        /** Compared and never used: which of two pages is the one on the screen. Null when none is */
        @Suppress("StaticFieldLeak")
        var shownOne: MainActivity? = null
    }
}
