package com.amdesigndevelopment.screept.ui

import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amdesigndevelopment.screept.*
import com.amdesigndevelopment.screept.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import screept.crypter.engine.Identity
import screept.crypter.link.LinkBackup
import screept.crypter.link.LinkSessionManager
import screept.crypter.link.server.LinkServerClient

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
    var saved by rememberSaveable { mutableStateOf(false) }
    var backup by remember { mutableStateOf<Uri?>(null) }
    val restored = stringResource(R.string.backup_restored)
    val focus = LocalFocusManager.current // the keyboard would come back over the answer
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { backup = it }
    val weak = stringResource(R.string.password_weak)
    val saveFirst = stringResource(R.string.password_save_first)
    val differs = stringResource(R.string.password_differs)

    fun go() {
        if (!exists && Identity.missing(password.toCharArray()).isNotEmpty()) { problem = weak; return }
        if (!exists && password != again) { problem = differs; return }
        if (!exists && !saved) { problem = saveFirst; return }
        busy = true
        problem = null
        scope.launch {
            val chars = password.toCharArray()
            try {
                ui.chat.prefs.keepOpen.on = keep // before: once the chat is open this page, and what it is doing, are gone
                if (exists) ui.chat.unlock(chars, keep) else ui.chat.create(name, chars, keep)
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
        if (!exists) Text(stringResource(R.string.password_lost), color = colors.amber, fontSize = 15.sp, lineHeight = 21.sp)
        Field(stringResource(R.string.password), password, keyboard = secret, transformation = PasswordVisualTransformation()) { password = it }
        if (!exists) {
            Strength(password)
            Field(stringResource(R.string.password_again), again, keyboard = secret, transformation = PasswordVisualTransformation()) { again = it }
            Toggle(stringResource(R.string.password_saved), null, saved) { saved = it }
        }
        Toggle(stringResource(R.string.keep_open), stringResource(R.string.keep_open_note), keep) { keep = it }
        problem?.let { Text(it, color = colors.danger) }
        Primary(stringResource(if (exists) R.string.unlock else R.string.create_key), Modifier.fillMaxWidth(), !busy && password.isNotEmpty()) { go() }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.accent, trackColor = colors.line)
        Secondary(stringResource(R.string.backup_restore), Modifier.fillMaxWidth(), !busy) { focus.clearFocus(); pick.launch(arrayOf("*/*")) }
        if (exists) TextButton({ forgot = true }) { Text(stringResource(R.string.forgot), color = colors.muted) }
        Hint(stringResource(R.string.beta_short))
    }
    backup?.let { from ->
        AskPassword(stringResource(R.string.backup_restore), stringResource(if (exists) R.string.backup_restore_replace else R.string.backup_restore_text), stringResource(R.string.backup_back), { backup = null }) { chars ->
            backup = null
            busy = true
            problem = null
            scope.launch {
                try {
                    ui.chat.prefs.keepOpen.on = keep
                    ui.chat.restoreBackup(from, chars, keep)
                    Toast.makeText(context.applicationContext, restored, Toast.LENGTH_LONG).show()
                } catch (e: Exception) {
                    problem = Problems.text(context, e.message ?: e.toString())
                }
                chars.fill('\u0000')
                exists = ui.chat.vault.exists
                busy = false
            }
        }
    }
    if (forgot) Ask(null, stringResource(R.string.forgot_confirm), stringResource(R.string.start_again), true, { forgot = false }) {
        forgot = false
        scope.launch {
            try { ui.chat.startAgain(); exists = false; password = "" } catch (e: Exception) { problem = Problems.text(context, e.message ?: e.toString()) }
        }
    }
}

/** What the password of a new key still lacks, and how strong it is: told while it is typed, as in the Crypter of the desktop */
@Composable
private fun Strength(password: String) {
    val missing = Identity.missing(password.toCharArray())
    val bits = PasswordMeter.bits(password)
    val color = if (bits < PasswordMeter.FAIR) colors.danger else if (bits < PasswordMeter.GOOD) colors.amber else colors.green
    if (password.isNotEmpty()) {
        LinearProgressIndicator({ (bits / PasswordMeter.FULL.toFloat()).coerceIn(0.03f, 1f) }, Modifier.fillMaxWidth(), color = color, trackColor = colors.line)
        Text(stringResource(PasswordMeter.words(bits)), color = color, fontSize = 13.sp)
    }
    Column {
        for (need in Identity.PasswordNeed.entries) {
            val text = when (need) {
                Identity.PasswordNeed.LENGTH -> stringResource(R.string.need_length, Identity.MIN_PASSWORD)
                Identity.PasswordNeed.UPPER -> stringResource(R.string.need_upper)
                Identity.PasswordNeed.LOWER -> stringResource(R.string.need_lower)
                Identity.PasswordNeed.DIGIT -> stringResource(R.string.need_digit)
                else -> stringResource(R.string.need_symbol)
            }
            Text((if (need in missing) "○ " else "✓ ") + text, color = if (need in missing) colors.muted else colors.green, fontSize = 13.sp)
        }
    }
}

/** The password goes to [onYes], who wipes it */
@Composable
private fun AskPassword(title: String, text: String, yes: String, onNo: () -> Unit, onYes: (CharArray) -> Unit) {
    var password by remember { mutableStateOf("") }
    Ask(title, text, yes, false, onNo, {
        Field(stringResource(R.string.password), password, Modifier.padding(top = 12.dp), keyboard = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            transformation = PasswordVisualTransformation()) { password = it }
    }) { if (password.isNotEmpty()) onYes(password.toCharArray()) }
}

@Composable
private fun BackupSettings(ui: Ui) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    // only in the memory, between the question and the choice of the place
    var password by remember { mutableStateOf<CharArray?>(null) }
    val done = stringResource(R.string.backup_done)
    val again = stringResource(R.string.backup_again)
    val wrong = stringResource(R.string.wrong_password)
    val place = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { to ->
        val chars = password
        password = null
        if (to == null) { chars?.fill('\u0000'); return@rememberLauncherForActivityResult }
        if (chars == null) { // the screen was made again meanwhile and the password is gone: the file is there, empty
            try { DocumentsContract.deleteDocument(context.contentResolver, to) } catch (_: Exception) {}
            problem = again
            return@rememberLauncherForActivityResult
        }
        busy = true
        scope.launch {
            try {
                ui.chat.exportBackup(to, chars)
                Toast.makeText(context, done, Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                problem = Problems.text(context, e.message ?: e.toString())
                try { DocumentsContract.deleteDocument(context.contentResolver, to) } catch (_: Exception) {} // half a backup is not one
            }
            chars.fill('\u0000')
            busy = false
        }
    }
    Secondary(stringResource(R.string.backup_export), Modifier.fillMaxWidth(), !busy) { asking = true }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.accent, trackColor = colors.line)
    problem?.let { Text(it, color = colors.danger) }
    Hint(stringResource(R.string.backup_hint))
    if (asking) AskPassword(stringResource(R.string.backup_export), stringResource(R.string.backup_export_text), stringResource(R.string.backup_go), { asking = false }) { chars ->
        asking = false
        problem = null
        busy = true
        scope.launch {
            val right = ui.chat.isPassword(chars)
            busy = false
            if (!right) { problem = wrong; chars.fill('\u0000'); return@launch }
            password = chars
            place.launch("ScreepT_" + SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date()) + LinkBackup.EXTENSION)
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
    var writing by remember { mutableStateOf(false) }
    Autosave(name to picture, ui.state.myName to ui.state.myAvatar, writing) { (n, p) -> ui.chat.setProfile(n, p) }
    Page(stringResource(R.string.profile), ui::back) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Avatar(name, "me", picture, 88.dp)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Secondary(stringResource(R.string.profile_choose)) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                if (picture != null) Secondary(stringResource(R.string.profile_remove)) { picture = null }
            }
        }
        Field(stringResource(R.string.your_name), name, Modifier.onFocusChanged { writing = it.hasFocus }) { name = it.take(40) }
        Hint(stringResource(R.string.profile_hint))
        Hint(stringResource(R.string.autosave))
    }
}

@Composable
fun SettingsScreen(ui: Ui) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = ui.chat.prefs
    var strict by remember { mutableStateOf(false) }
    var wiping by remember { mutableStateOf(false) }
    var shorter by remember { mutableStateOf<Int?>(null) }
    @Composable fun Flag(flag: Prefs.Flag, text: Int, note: Int?, changed: (Boolean) -> Unit = {}) {
        val on by flag.flow.collectAsState()
        Toggle(stringResource(text), note?.let { stringResource(it) }, on) { flag.on = it; changed(it) }
    }
    Page(stringResource(R.string.settings), ui::back) {
        Hint(stringResource(R.string.autosave))
        val level = LevelPicker(ui, true)
        val more = level >= Level.ADVANCED
        HiddenChoices(ui, level)
        Primary(stringResource(R.string.look_title), Modifier.fillMaxWidth(), icon = Icons.Default.Palette) { ui.go(Screen.Appearance) }
        Heading(stringResource(R.string.settings_general))
        if (more) Flag(prefs.saveChats, R.string.save_new_chats, R.string.save_new_chats_note)
        Flag(prefs.notify, R.string.settings_notify, null)
        if (more) Flag(prefs.preview, R.string.settings_preview, R.string.settings_preview_note)
        HorizontalDivider(color = colors.line)
        Heading(stringResource(R.string.settings_background))
        Flag(prefs.stayReachable, R.string.settings_reachable, R.string.settings_reachable_note) { ChatService.start(context) }
        val battery by prefs.batteryMode.collectAsState()
        if (more) Options(battery, listOf(Battery.INSTANT to stringResource(R.string.battery_instant), Battery.BALANCED to stringResource(R.string.battery_balanced),
            Battery.SAVER to stringResource(R.string.battery_saver))) { prefs.battery = it; ChatService.rearrange() }
        if (more) Hint(stringResource(when (battery) {
            Battery.INSTANT -> R.string.battery_instant_note
            Battery.BALANCED -> R.string.battery_balanced_note
            Battery.SAVER -> R.string.battery_saver_note
        }))
        BackgroundCare(ui, level)
        HorizontalDivider(color = colors.line)
        Heading(stringResource(R.string.settings_security))
        if (more) Secondary(stringResource(R.string.strict), Modifier.fillMaxWidth(), icon = Icons.Default.Shield) { strict = true }
        Flag(prefs.hideContent, R.string.settings_hide, null)
        Flag(prefs.lock, R.string.settings_lock, null) {
            if (it && !context.getSystemService(KeyguardManager::class.java).isDeviceSecure) {
                prefs.lock.on = false
                Toast.makeText(context, R.string.settings_lock_none, Toast.LENGTH_LONG).show()
            }
        }
        val lock by prefs.lock.flow.collectAsState()
        val lockAfter by prefs.lockAfter.flow.collectAsState()
        if (lock && more) Options(lockAfter, listOf(0, 60, 300).with(lockAfter).map { it to if (it == 0) stringResource(R.string.lock_at_once) else stringResource(R.string.lock_minutes, it / 60) }) { prefs.lockAfter.value = it }
        if (lock && level == Level.NERD) OwnNumber(stringResource(R.string.own_lock), lockAfter / 60, 0..1440) { prefs.lockAfter.value = it * 60 }
        if (more) {
        Flag(prefs.showPresence, R.string.show_presence, R.string.show_presence_note)
        Flag(prefs.readReceipts, R.string.read_receipts, R.string.read_receipts_note)
        Flag(prefs.cleanPhotos, R.string.clean_photos, R.string.clean_photos_note)
        Body(stringResource(R.string.keep_title))
        val keep by prefs.keepDays.flow.collectAsState()
        val choose = { days: Int -> if (days == 0) prefs.keepDays.value = 0 else shorter = days }
        Options(keep, listOf(0, 1, 7, 30).with(keep).map { it to if (it == 0) stringResource(R.string.keep_always) else if (it == 1) stringResource(R.string.keep_day) else stringResource(R.string.keep_days, it) }, choose)
        if (level == Level.NERD) OwnNumber(stringResource(R.string.own_keep), keep, 0..3650, choose)
        Hint(stringResource(R.string.keep_note))
        }
        HorizontalDivider(color = colors.line)
        ServerSettings(ui, level)
        if (more) HorizontalDivider(color = colors.line)
        NetworkSettings(ui, level)
        HorizontalDivider(color = colors.line)
        BackupSettings(ui)
        Secondary(stringResource(R.string.lock_now), Modifier.fillMaxWidth()) {
            scope.launch { ui.home(); ChatService.stop(context); ui.chat.lockNow() }
        }
        Hint(stringResource(R.string.lock_now_note))
        Secondary(stringResource(R.string.wipe), Modifier.fillMaxWidth(), danger = true) { wiping = true }
        Heading(stringResource(R.string.about))
        Hint(stringResource(R.string.about_text, BuildConfig.VERSION_NAME))
        PrivacyButton()
        Secondary(stringResource(R.string.licenses), Modifier.fillMaxWidth()) { ui.go(Screen.Licenses) }
        BetaText()
        UpdateSettings(ui)
    }
    if (strict) Ask(stringResource(R.string.strict), stringResource(R.string.strict_text), stringResource(R.string.strict_go), false, { strict = false }) {
        strict = false
        val secure = context.getSystemService(KeyguardManager::class.java).isDeviceSecure
        prefs.hideContent.on = true
        prefs.preview.on = false
        prefs.cleanPhotos.on = true
        prefs.showPresence.on = false
        prefs.readReceipts.on = false
        prefs.lock.on = secure
        prefs.lockAfter.value = 0
        prefs.keepOpen.on = false
        ui.chat.vault.forget()
        if (!secure) Toast.makeText(context, R.string.settings_lock_none, Toast.LENGTH_LONG).show()
    }
    shorter?.let { days ->
        Ask(stringResource(R.string.keep_title), stringResource(R.string.keep_confirm, days * 24), stringResource(R.string.delete), true, { shorter = null }) { prefs.keepDays.value = days; shorter = null }
    }
    if (wiping) Ask(stringResource(R.string.wipe), stringResource(R.string.wipe_text), stringResource(R.string.wipe_go), true, { wiping = false }) {
        wiping = false
        // Android deletes everything the app has, the key in the Keystore too, and ends it
        context.getSystemService(ActivityManager::class.java).clearApplicationUserData()
    }
}

/** The choices proposed, and the one in use when it is another */
fun List<Int>.with(used: Int) = if (used in this) this else (this + used).sorted()

/** The labels of what is not as at the beginning and is not shown at this [level]: each one with the level that shows it */
fun hidden(level: Level, changed: List<Triple<Level, Boolean, Int>>) = changed.filter { (from, on, _) -> on && from > level }.map { it.third }

/** What is hidden goes on working: who chose it must know it is there */
@Composable
private fun HiddenChoices(ui: Ui, level: Level) {
    val p = ui.chat.prefs
    val s = ui.state
    @Composable fun Prefs.Flag.now() = flow.collectAsState().value
    val names = hidden(level, listOf(
        Triple(Level.ADVANCED, !p.saveChats.now(), R.string.level_not_saved),
        Triple(Level.ADVANCED, p.preview.now(), R.string.settings_preview),
        Triple(Level.ADVANCED, p.batteryMode.collectAsState().value != Battery.BALANCED, R.string.level_battery),
        Triple(Level.ADVANCED, !p.showPresence.now(), R.string.level_no_presence),
        Triple(Level.ADVANCED, !p.readReceipts.now(), R.string.level_no_receipts),
        Triple(Level.ADVANCED, !p.cleanPhotos.now(), R.string.level_no_clean),
        Triple(Level.ADVANCED, p.keepDays.flow.collectAsState().value > 0, R.string.level_keep),
        Triple(Level.ADVANCED, p.lock.now() && p.lockAfter.flow.collectAsState().value != 60, R.string.level_lock),
        Triple(Level.ADVANCED, !s.server.share, R.string.level_no_share),
        Triple(Level.ADVANCED, s.server.user.isNotEmpty(), R.string.level_user),
        Triple(Level.ADVANCED, s.relay.isNotEmpty(), R.string.level_relay),
        Triple(Level.NERD, s.socks.isNotEmpty(), R.string.level_proxy),
        Triple(Level.NERD, p.onlyProxy.now(), R.string.only_proxy),
        Triple(Level.NERD, s.savedPort != 0 && s.savedPort != LinkSessionManager.DEFAULT_PORT, R.string.level_port),
    ))
    if (names.isNotEmpty()) Text(stringResource(R.string.level_hidden) + names.map { "\n• " + stringResource(it) }.joinToString(""), color = colors.amber, fontSize = 13.sp, lineHeight = 18.sp)
}

/** Who wrote the parts of the app, and the text of their license: whoever gives away the app must give these too */
@Composable
fun LicensesScreen(ui: Ui) = Page(stringResource(R.string.licenses), ui::back) {
    val context = LocalContext.current
    val text = remember { context.resources.openRawResource(R.raw.licenses).bufferedReader().use { it.readText() } }
    SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { text.split("\n\n").filter { it.isNotBlank() }.forEach { Hint(it.trim('\n')) } } }
}

@Composable
private fun PrivacyButton() {
    val context = LocalContext.current
    val part = if (LocalConfiguration.current.locales[0].language == "it") "#chat" else "#chat-en"
    Secondary(stringResource(R.string.privacy_policy), Modifier.fillMaxWidth()) { context.browse(PRIVACY_PAGE + part) }
}

@Composable
private fun ServerSettings(ui: Ui, level: Level) {
    val s = ui.state.server
    var url by rememberSaveable { mutableStateOf(s.url) }
    var code by rememberSaveable { mutableStateOf(s.code) }
    var user by rememberSaveable { mutableStateOf(s.user) }
    var share by rememberSaveable { mutableStateOf(s.share) }
    var allowed by rememberSaveable { mutableStateOf(s.allowed) }
    val badUser = stringResource(R.string.server_bad_user).takeIf { user.isNotEmpty() && !user.matches(Regex(LinkSessionManager.USERNAME)) }
    val badUrl = stringResource(R.string.server_bad_url).takeIf { url.isNotBlank() && !LinkServerClient.isValidUrl(url.trim().trimEnd('/')) }
    var writing by remember { mutableStateOf(false) }
    val more = level >= Level.ADVANCED
    LaunchedEffect(level) { writing = false } // the field with the cursor may be gone
    // what is wrong is told and stays as it was, the rest is saved
    Autosave(ServerConfig(if (badUrl == null) url.trim() else s.url, code.trim(), if (badUser == null) user else s.user, share, allowed = allowed),
        ServerConfig(s.url, s.code, s.user, s.share, allowed = s.allowed), writing) { ui.chat.setServer(it) }
    Heading(stringResource(R.string.server_title))
    if (more) {
        Hint(stringResource(R.string.server_hint))
        Hint(stringResource(R.string.server_privacy_hint))
        PrivacyButton()
        Toggle(stringResource(R.string.server_auto), null, allowed) { allowed = it }
    } else if (!s.on) {
        Text(stringResource(R.string.server_off), color = colors.amber)
        Secondary(stringResource(R.string.server_use), Modifier.fillMaxWidth()) {
            if (url.isBlank()) url = LinkServerClient.DEFAULT_URL
            allowed = true
        }
    } else Hint(if (s.url == LinkServerClient.DEFAULT_URL) stringResource(R.string.server_official) else stringResource(R.string.server_other, s.url))
    Column(Modifier.onFocusChanged { writing = it.hasFocus }, Arrangement.spacedBy(12.dp)) {
    if (more) Field(stringResource(R.string.server_url), url, problem = badUrl, keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri)) { url = it }
    if (more && url.trim().startsWith("http://")) Hint(stringResource(R.string.server_plain))
    if (more || s.closed) Field(stringResource(R.string.server_code), code, keyboard = KeyboardOptions(keyboardType = KeyboardType.Password), transformation = PasswordVisualTransformation()) { code = it }
    if (more) Field(stringResource(R.string.server_user), user, problem = badUser) { user = it.trim() } // keyboards add a space
    }
    if (more) Toggle(stringResource(R.string.server_share), null, share) { share = it }
    // the engine says "ok" also when it had no reason to call the server
    val used = s.on && (s.user.isNotEmpty() || ui.state.people.values.any { it.viaServer })
    if (ui.state.checking) Hint(stringResource(R.string.server_checking))
    else if (s.closed) Text(stringResource(R.string.code_needed), color = colors.amber)
    else if (s.busy) Hint(stringResource(R.string.server_busy))
    else if (!used) { if (more) Hint(stringResource(R.string.server_unused)) } else if (s.status.isNotEmpty()) Hint(if (s.status == "ok") stringResource(R.string.server_works) else stringResource(R.string.server_status, s.status))
    val traffic by produceState<LinkServerClient.Traffic?>(null, s.status, s.url, used) { value = if (used && s.status == "ok") ui.chat.traffic(null) else null }
    traffic?.let { t ->
        val again = android.text.format.DateFormat.getTimeFormat(LocalContext.current).format(java.util.Date(t.resetsSeconds * 1000))
        Hint(stringResource(R.string.traffic_state, t.percent(0), t.limit(0) shr 20, again))
        val note by ui.chat.prefs.trafficNote.flow.collectAsState()
        if (more) Toggle(stringResource(R.string.traffic_note), null, note) { ui.chat.prefs.trafficNote.on = it }
    }
}

@Composable
private fun NetworkSettings(ui: Ui, level: Level) {
    var port by rememberSaveable { mutableStateOf(ui.state.savedPort.toString()) }
    var relay by rememberSaveable { mutableStateOf(ui.state.relay) }
    var socks by rememberSaveable { mutableStateOf(ui.state.socks) }
    val badPort = stringResource(R.string.bad_port).takeIf { (port.toIntOrNull() ?: 0) !in 1024..65535 }
    val wrong = stringResource(R.string.bad_address)
    val badRelay = wrong.takeIf { relay.isNotBlank() && !Chat.isAddress(relay) }
    val scope = rememberCoroutineScope()
    val only by ui.chat.prefs.onlyProxy.flow.collectAsState()
    val badSocks = wrong.takeIf { (socks.isNotBlank() || only) && !Chat.isAddress(socks) }
    var writing by remember { mutableStateOf(false) }
    Autosave(Triple(if (badPort == null) port.toInt() else ui.state.savedPort, if (badRelay == null) relay.trim() else ui.state.relay, if (badSocks == null) socks.trim() else ui.state.socks),
        Triple(ui.state.savedPort, ui.state.relay, ui.state.socks), writing) { (p, r, s) -> ui.chat.setNetwork(p, r, s) }
    LaunchedEffect(level) { writing = false }
    if (level < Level.ADVANCED) return // nobody needs these to chat
    Heading(stringResource(R.string.settings_connection))
    Column(Modifier.onFocusChanged { writing = it.hasFocus }, Arrangement.spacedBy(12.dp)) {
    Field(stringResource(R.string.settings_relay), relay, problem = badRelay) { relay = it }
    Hint(stringResource(R.string.relay_how))
    if (level == Level.NERD) {
    Field(stringResource(R.string.settings_socks), socks, problem = badSocks) { socks = it }
    Toggle(stringResource(R.string.only_proxy), stringResource(R.string.only_proxy_note), only, only || ui.state.socks.isNotEmpty()) {
        ui.chat.prefs.onlyProxy.on = it
        scope.launch { ui.chat.restart() }
    }
    Field(stringResource(R.string.settings_port), port, problem = badPort, keyboard = KeyboardOptions(keyboardType = KeyboardType.Number)) { port = it }
    }
    }
    Hint(stringResource(R.string.settings_ip_note))
}
