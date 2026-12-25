package com.amdesigndevelopment.screept

import android.Manifest
import android.app.KeyguardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.os.SystemClock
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import androidx.core.os.BundleCompat
import androidx.lifecycle.lifecycleScope
import com.amdesigndevelopment.screept.ui.*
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
    @Parcelize data object NewGroup : Screen
    @Parcelize data object Profile : Screen
    @Parcelize data object Settings : Screen
}

/** What the screens can use: the last snapshot, the chat, and where to go */
class Ui(val chat: Chat) {
    var state by mutableStateOf(Snapshot())
    val stack = mutableStateListOf<Screen>(Screen.Chats)
    /** What was being written in a chat that was left */
    val drafts = HashMap<String, String>()

    fun go(s: Screen) { stack.add(s); shown() }
    fun replace(s: Screen) { stack.removeAt(stack.lastIndex); go(s) }
    fun replaceTop(s: Screen) { home(); go(s) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex); shown() }
    fun home() { while (stack.size > 1) stack.removeAt(stack.lastIndex); shown() }
    /** Rotation, or Android closing the page behind a picker: the place and the drafts come back */
    fun save(to: Bundle) {
        to.putParcelableArrayList("stack", ArrayList(stack))
        to.putStringArrayList("drafts", ArrayList(drafts.flatMap { listOf(it.key, it.value) }))
    }

    fun restore(from: Bundle) {
        BundleCompat.getParcelableArrayList(from, "stack", Screen::class.java)?.takeIf { it.isNotEmpty() }?.let { stack.clear(); stack.addAll(it) }
        from.getStringArrayList("drafts")?.chunked(2)?.forEach { (key, text) -> drafts[key] = text }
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
    private val askOwner = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { asking = false; if (it.resultCode == RESULT_OK) unlocked() else finish() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        ui = Ui(app.chat)
        state?.let(ui::restore)
        locked = app.chat.prefs.lock.on && !freshlyUnlocked()
        lifecycleScope.launch { app.chat.state.collect { ui.state = it } }
        lifecycleScope.launch { app.chat.notes.collect { Toast.makeText(this@MainActivity, it, Toast.LENGTH_LONG).show() } }
        lifecycleScope.launch {
            combine(app.chat.prefs.hideContent.flow, app.chat.prefs.lock.flow) { a, b -> a || b }.collect {
                if (it) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
        lifecycleScope.launch {
            app.chat.prefs.light.flow.collect {
                val bars = if (it) SystemBarStyle.light(0, 0) else SystemBarStyle.dark(0)
                enableEdgeToEdge(bars, bars)
            }
        }
        lifecycleScope.launch {
            app.chat.phase.collect {
                if (it == Chat.Phase.OPEN && Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (state == null) receive(intent)
        setContent {
            val light by app.chat.prefs.light.flow.collectAsState()
            ScreepTTheme(light) { Root() }
        }
    }

    @Composable
    private fun Root() {
        val phase by app.chat.phase.collectAsState()
        val requests by app.chat.requests.collectAsState()
        Box(Modifier.fillMaxSize().background(colors.panel)) {
            if (locked) return@Box
            if (phase != Chat.Phase.OPEN) {
                // for a moment, while the kept password opens it
                if (phase == Chat.Phase.CLOSED && !app.chat.vault.opensAlone) DoorScreen(ui)
                return@Box
            }
            BackHandler(ui.stack.size > 1) { ui.back() }
            val screen = ui.stack.last()
            key(screen) {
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
                    Screen.NewGroup -> NewGroupScreen(ui)
                    Screen.Profile -> ProfileScreen(ui)
                    Screen.Settings -> SettingsScreen(ui)
                }
            }
            requests.firstOrNull()?.let { RequestDialog(ui, it) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receive(intent)
    }

    /** From a notification, an invite touched in another app, or "share" */
    private fun receive(intent: Intent) {
        intent.getStringExtra(Notifier.KEY)?.let { return ui.replaceTop(Screen.Talk(it)) }
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString?.let { ui.replaceTop(Screen.Join(it)) }
            Intent.ACTION_SEND -> {
                val file = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                if (file != null) ui.replaceTop(Screen.SendTo(null, safe(listOf(file))))
                else if (text != null) ui.replaceTop(if (Pasted.of(text) == Pasted.UNKNOWN) Screen.SendTo(text, emptyList()) else Screen.Join(text.trim()))
            }
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let {
                ui.replaceTop(Screen.SendTo(null, safe(it)))
            }
        }
    }

    /** Another app could name our own files, or a path, to make us send them: only content of other apps is accepted */
    private fun safe(uris: List<Uri>) = uris.filter { it.scheme == "content" && it.authority?.startsWith(packageName) != true }

    override fun onStart() {
        super.onStart()
        app.visible = true
        if (app.chat.prefs.lock.on && !freshlyUnlocked()) {
            locked = true
            @Suppress("DEPRECATION") // the simplest way that works from Android 8 on, with fingerprint, face or PIN
            val ask = getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent("ScreepT", null)
            if (ask == null) unlocked() else if (!asking) {
                asking = true
                askOwner.launch(ask)
            }
        } else locked = false
        ui.shown()
        app.chat.screen(!locked)
        ChatService.screenChanged(true)
        if (app.chat.vault.opensAlone || app.chat.phase.value == Chat.Phase.OPEN) {
            ChatService.start(this)
            app.chat.callEverybody()
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        ui.save(out)
    }

    override fun onStop() {
        super.onStop()
        app.visible = false
        if (!locked) lastSeen = SystemClock.elapsedRealtime()
        app.chat.screen(false)
        ChatService.screenChanged(false)
    }

    private fun unlocked() {
        lastSeen = SystemClock.elapsedRealtime()
        locked = false
        app.chat.screen(true)
    }

    private fun freshlyUnlocked() = lastSeen != 0L && SystemClock.elapsedRealtime() - lastSeen < 60_000

    private companion object {
        /** When the owner was last seen using the app: for a minute it is not asked again */
        @Volatile var lastSeen = 0L
    }
}
