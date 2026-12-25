package com.amdesigndevelopment.screept.ui

import android.app.KeyguardManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amdesigndevelopment.screept.*
import com.amdesigndevelopment.screept.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MIN_PASSWORD = 8

/** First start (a new key) or the password of the one that is here */
@Composable
fun DoorScreen(ui: Ui) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var exists by remember { mutableStateOf(ui.chat.vault.exists) }
    var name by rememberSaveable { mutableStateOf("") }
    // not saveable: a password must not end in the saved state of the system
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var keep by rememberSaveable { mutableStateOf(ui.chat.prefs.keepOpen.on) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var forgot by remember { mutableStateOf(false) }
    val secret = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false)
    val short = stringResource(R.string.password_short)
    val differs = stringResource(R.string.password_differs)

    fun go() {
        if (!exists && password.length < MIN_PASSWORD) { problem = short; return }
        if (!exists && password != again) { problem = differs; return }
        busy = true
        problem = null
        scope.launch {
            val chars = password.toCharArray()
            try {
                if (exists) ui.chat.unlock(chars, keep) else ui.chat.create(name, chars, keep)
                ui.chat.prefs.keepOpen.on = keep
                ChatService.start(context)
            } catch (e: Exception) {
                problem = Problems.text(context, e.message ?: e.toString())
            }
            chars.fill('\u0000')
            busy = false
        }
    }
    Page("ScreepT", null) {
        Text(stringResource(R.string.start_title), color = colors.accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        if (!exists) {
            Body(stringResource(R.string.start_text))
            Field(stringResource(R.string.your_name), name) { name = it.take(40) }
        }
        Field(stringResource(R.string.password), password, keyboard = secret, transformation = PasswordVisualTransformation()) { password = it }
        if (!exists) {
            Field(stringResource(R.string.password_again), again, keyboard = secret, transformation = PasswordVisualTransformation()) { again = it }
            Hint(stringResource(R.string.password_note))
        }
        Toggle(stringResource(R.string.keep_open), stringResource(R.string.keep_open_note), keep) { keep = it }
        problem?.let { Text(it, color = colors.danger) }
        Primary(stringResource(if (exists) R.string.unlock else R.string.create_key), Modifier.fillMaxWidth(), !busy && password.isNotEmpty()) { go() }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.accent, trackColor = colors.line)
        if (exists) TextButton({ forgot = true }) { Text(stringResource(R.string.forgot), color = colors.muted) }
        Hint(stringResource(R.string.beta_short))
    }
    if (forgot) Ask(null, stringResource(R.string.forgot_confirm), stringResource(R.string.start_again), true, { forgot = false }) {
        forgot = false
        scope.launch {
            try { ui.chat.startAgain(); exists = false; password = "" } catch (e: Exception) { problem = e.message }
        }
    }
}

@Composable
fun ProfileScreen(ui: Ui) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf(ui.state.myName) }
    var picture by remember { mutableStateOf(ui.state.myAvatar) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val small = withContext(Dispatchers.IO) {
                try { context.contentResolver.openInputStream(uri)?.use { it.readBytes() }?.let(Files::avatar) } catch (e: Exception) { null }
            }
            if (small != null) picture = small else Toast.makeText(context, R.string.profile_bad, Toast.LENGTH_SHORT).show()
        }
    }
    Page(stringResource(R.string.profile), ui::back) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Avatar(name, "me", picture, 88.dp)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Secondary(stringResource(R.string.profile_choose)) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                if (picture != null) Secondary(stringResource(R.string.profile_remove)) { picture = null }
            }
        }
        Field(stringResource(R.string.your_name), name) { name = it.take(40) }
        Hint(stringResource(R.string.profile_hint))
        Primary(stringResource(R.string.save), Modifier.fillMaxWidth()) { ui.chat.setProfile(name, picture); ui.back() }
    }
}

@Composable
fun SettingsScreen(ui: Ui) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = ui.chat.prefs
    @Composable fun Flag(flag: Prefs.Flag, text: Int, note: Int?, changed: (Boolean) -> Unit = {}) {
        val on by flag.flow.collectAsState()
        Toggle(stringResource(text), note?.let { stringResource(it) }, on) { flag.on = it; changed(it) }
    }
    Page(stringResource(R.string.settings), ui::back) {
        Heading(stringResource(R.string.settings_general))
        Flag(prefs.stayReachable, R.string.settings_reachable, R.string.settings_reachable_note) { ChatService.start(context) }
        Secondary(stringResource(R.string.settings_battery), Modifier.fillMaxWidth()) {
            try { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } catch (e: Exception) { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
        Hint(stringResource(R.string.settings_battery_note))
        Flag(prefs.notify, R.string.settings_notify, null)
        Flag(prefs.preview, R.string.settings_preview, R.string.settings_preview_note)
        Flag(prefs.hideContent, R.string.settings_hide, null)
        Flag(prefs.lock, R.string.settings_lock, null) {
            if (it && !context.getSystemService(KeyguardManager::class.java).isDeviceSecure) {
                prefs.lock.on = false
                Toast.makeText(context, R.string.settings_lock_none, Toast.LENGTH_LONG).show()
            }
        }
        Flag(prefs.light, R.string.settings_light, null)
        HorizontalDivider(color = colors.line)
        ServerSettings(ui)
        HorizontalDivider(color = colors.line)
        NetworkSettings(ui)
        HorizontalDivider(color = colors.line)
        Secondary(stringResource(R.string.lock_now), Modifier.fillMaxWidth()) {
            scope.launch { ui.home(); ChatService.stop(context); ui.chat.lockNow() }
        }
        Hint(stringResource(R.string.lock_now_note))
        Heading(stringResource(R.string.about))
        Hint(stringResource(R.string.about_text, BuildConfig.VERSION_NAME))
        Secondary(stringResource(R.string.about_site), Modifier.fillMaxWidth()) {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/AlessioMoraschini/screept-android")))
        }
    }
}

@Composable
private fun ServerSettings(ui: Ui) {
    val s = ui.state.server
    var url by rememberSaveable { mutableStateOf(s.url) }
    var code by rememberSaveable { mutableStateOf(s.code) }
    var user by rememberSaveable { mutableStateOf(s.user) }
    var share by rememberSaveable { mutableStateOf(s.share) }
    val badUser = stringResource(R.string.server_bad_user).takeIf { user.isNotEmpty() && !user.matches(Regex("[a-z0-9._-]{3,24}")) }
    Heading(stringResource(R.string.server_title))
    Hint(stringResource(R.string.server_hint))
    Field(stringResource(R.string.server_url), url, keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri)) { url = it }
    Field(stringResource(R.string.server_code), code, keyboard = KeyboardOptions(keyboardType = KeyboardType.Password), transformation = PasswordVisualTransformation()) { code = it }
    Field(stringResource(R.string.server_user), user, problem = badUser) { user = it }
    Toggle(stringResource(R.string.server_share), null, share) { share = it }
    // the engine says "ok" also when it had no reason to call the server
    val used = s.url.isNotEmpty() && (s.user.isNotEmpty() || ui.state.people.values.any { it.viaServer })
    if (!used) Hint(stringResource(R.string.server_unused)) else if (s.status.isNotEmpty()) Hint(stringResource(R.string.server_status, s.status))
    Primary(stringResource(R.string.save), Modifier.fillMaxWidth(), badUser == null) { ui.chat.setServer(ServerConfig(url, code, user, share)) }
}

@Composable
private fun NetworkSettings(ui: Ui) {
    var port by rememberSaveable { mutableStateOf(ui.state.savedPort.toString()) }
    var relay by rememberSaveable { mutableStateOf(ui.state.relay) }
    var socks by rememberSaveable { mutableStateOf(ui.state.socks) }
    val badPort = stringResource(R.string.bad_port).takeIf { (port.toIntOrNull() ?: 0) !in 1024..65535 }
    val wrong = stringResource(R.string.bad_address)
    val badRelay = wrong.takeIf { relay.isNotBlank() && !Chat.isAddress(relay) }
    val badSocks = wrong.takeIf { socks.isNotBlank() && !Chat.isAddress(socks) }
    Heading(stringResource(R.string.settings_connection))
    Field(stringResource(R.string.settings_relay), relay, problem = badRelay) { relay = it }
    Field(stringResource(R.string.settings_socks), socks, problem = badSocks) { socks = it }
    Field(stringResource(R.string.settings_port), port, problem = badPort, keyboard = KeyboardOptions(keyboardType = KeyboardType.Number)) { port = it }
    Hint(stringResource(R.string.settings_ip_note))
    Primary(stringResource(R.string.save), Modifier.fillMaxWidth(), badPort == null && badRelay == null && badSocks == null) { ui.chat.setNetwork(port.toInt(), relay, socks) }
}
