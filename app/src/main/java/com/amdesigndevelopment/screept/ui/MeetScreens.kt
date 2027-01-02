package com.amdesigndevelopment.screept.ui

import android.Manifest
import android.content.ClipboardManager
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.amdesigndevelopment.screept.*
import com.amdesigndevelopment.screept.R
import com.google.zxing.client.android.Intents
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import screept.crypter.group.GroupInvite
import screept.crypter.link.LinkGroups
import screept.crypter.link.LinkSessionManager

@Composable
fun Scrolling(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp), content = content)

/** Whether a chat may use the server, with what it means: the same choice of the desktop */
@Composable
fun Routing(ui: Ui, on: Boolean, change: (Boolean) -> Unit) {
    val server = ui.state.server.url.isNotEmpty()
    Toggle(stringResource(R.string.route_switch), stringResource(if (!server) R.string.route_no_server else if (on) R.string.route_on else R.string.route_off), on && server, server, change)
}

/** Whether a new chat is saved and may use the server. In the simple mode only what is not as usual is shown */
@Composable
private fun NewChatOptions(ui: Ui, save: Boolean, viaServer: Boolean, setSave: (Boolean) -> Unit, setServer: (Boolean) -> Unit) {
    val level by ui.chat.prefs.levelShown.collectAsState()
    val more = level >= Level.ADVANCED
    // decided when the mode changes, or a switch would vanish under the finger
    val showSave = remember(level) { more || !save }
    val showServer = remember(level) { more || !viaServer }
    if (showSave) Toggle(stringResource(R.string.save_chat), stringResource(R.string.save_chat_note), save, change = setSave)
    if (showServer) Routing(ui, viaServer, setServer)
}

/** The access code of the server, asked where it is missed: it is the one of the settings */
@Composable
private fun CodeField(ui: Ui, saved: () -> Unit = {}) {
    var code by remember { mutableStateOf("") }
    Text(stringResource(R.string.code_needed), color = colors.amber)
    Field(stringResource(R.string.server_code), code, keyboard = KeyboardOptions(keyboardType = KeyboardType.Password), transformation = PasswordVisualTransformation()) { code = it }
    Secondary(stringResource(R.string.save), Modifier.fillMaxWidth(), code.isNotBlank()) { ui.chat.setServerCode(code.trim()); saved() }
}

/** Who has a user name on the same server gets the invite in the chat: nothing to share */
@Composable
private fun InviteByName(ui: Ui, minutes: Int, sent: (Chat.Invite, String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf(false) }
    Field(stringResource(R.string.invite_name), name) { name = it.trim(); problem = null }
    Secondary(stringResource(R.string.invite_name_go), Modifier.fillMaxWidth(), name.isNotEmpty() && !busy) {
        if (busy) return@Secondary
        busy = true
        problem = null
        scope.launch {
            try { sent(ui.chat.inviteByName(name, minutes), name); code = false } catch (e: Exception) {
                code = LinkSessionManager.isCodeNeeded(e)
                problem = if (code) null else Problems.named(context, e, name)
            }
            busy = false
        }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.accent, trackColor = colors.line)
    problem?.let { Text(it, color = colors.danger) }
    if (code) CodeField(ui) { code = false }
}

/** Somebody invites us by our user name: it comes from the server, sealed for this phone */
@Composable
fun NamedDialog(ui: Ui, n: Named) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember(n) { mutableStateOf(false) }
    var problem by remember(n) { mutableStateOf<String?>(null) }
    val who = if (n.name.isEmpty() || n.name.equals(n.user, true)) n.user else "${n.user} (${n.name})"
    AlertDialog({}, { TextButton({
        if (busy) return@TextButton
        busy = true
        problem = null
        scope.launch {
            try { ui.chat.accept(n)?.let { ui.go(Screen.Talk(it)) } } catch (e: Exception) { problem = Problems.join(context, e, "", ui.chat.transport) ?: Problems.text(context, e.message ?: e.toString()) }
            busy = false
        }
    }, enabled = !busy) { Text(stringResource(R.string.accept), color = colors.accent, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton({ ui.chat.decline(n) }, enabled = !busy) { Text(stringResource(R.string.reject), color = colors.danger) } },
        containerColor = colors.panel, title = { Text(stringResource(R.string.named_title), fontSize = 18.sp) }, text = {
            Scrolling {
                Body(stringResource(R.string.named_text, who))
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.accent, trackColor = colors.line)
                problem?.let { Text(it, color = colors.danger) }
            }
        })
}

/**
 * Finds again a contact who cannot be reached (we changed address, or they did, or both): first it calls, then it offers an invite.
 * The engine recognises the key of who uses it, so the same chat goes on, with what was still waiting to leave.
 */
@Composable
private fun ColumnScope.Resync(ui: Ui, p: Person, tried: Boolean) {
    val online = p.link == Link.ONLINE
    Row(Modifier.fillMaxWidth().clip(corner).background(colors.field).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(p.name, p.id, p.avatar, 44.dp, p.link, back = colors.field)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(stringResource(if (online) R.string.resync_done else if (tried) R.string.resync_missing else R.string.resync_calling, p.name),
                color = if (online) colors.accent else colors.text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            if (p.queued > 0) Hint(stringResource(R.string.queued, p.queued))
        }
    }
    if (!online && !tried) LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.accent, trackColor = colors.line)
    if (online) Secondary(stringResource(R.string.resync_reconnect), Modifier.fillMaxWidth(), icon = Icons.Default.Sync) { ui.chat.reconnect(p.id) }
    if (!online && tried) Body(stringResource(R.string.resync_text, p.name))
}

/** No more than a day: who finds the text of an old invite could use it */
private val inviteDurations = listOf(10, 30, 60, 6 * 60, 12 * 60, 24 * 60)

@Composable
fun InviteScreen(ui: Ui, groupId: String?, again: String?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var invite by remember { mutableStateOf<Chat.Invite?>(null) }
    var state by remember { mutableStateOf(Chat.InviteState.WAITING) }
    var problem by remember { mutableStateOf<String?>(null) }
    val relay = ui.state.relay.isNotEmpty()
    // to find somebody again, and from mobile data, the relay is the way that works
    var viaRelay by rememberSaveable { mutableStateOf(relay && (again != null || ui.chat.transport == Transport.MOBILE || ui.chat.prefs.onlyProxy.on)) }
    var address by rememberSaveable { mutableStateOf("") }
    var sentTo by remember { mutableStateOf<String?>(null) }
    var trouble by remember { mutableStateOf<String?>(null) }
    var needsCode by remember { mutableStateOf(false) }
    val lost = again?.let { ui.state.people[it] }
    // a chat that is only direct stays so: its details, or the switch below, change it
    var byServer by rememberSaveable { mutableStateOf(if (lost == null) ui.state.server.on else ui.state.server.on && lost.viaServer) }
    val server = ui.state.server.on && byServer && !(viaRelay && relay)
    val minutes by ui.chat.prefs.inviteMinutes.flow.collectAsState()
    // already online when the page was opened: it is not a reason to leave it
    val wasOnline = remember { lost?.link == Link.ONLINE }
    var tried by rememberSaveable { mutableStateOf(again == null) }

    var making by remember { mutableStateOf(false) }
    var another by remember { mutableStateOf(false) }

    fun create() {
        if (making) { another = true; return } // two together: one would stay valid with nobody seeing it
        making = true
        invite?.let(ui.chat::cancel)
        invite = null
        sentTo = null
        scope.launch {
            try {
                invite = ui.chat.invite(groupId, viaRelay && relay, address, ui.chat.prefs.inviteMinutes.value, again, byServer)
                state = Chat.InviteState.WAITING
                problem = null
            } catch (e: Exception) { problem = Problems.text(context, e.message ?: e.toString()) }
            making = false
            if (another) { another = false; create() }
        }
    }
    LaunchedEffect(tried) {
        if (!tried && !wasOnline) {
            ui.chat.call(again!!)
            delay(7000)
            tried = true
        } else if (tried && invite == null) create()
    }
    if (again != null) LaunchedEffect(lost?.link) {
        if (lost?.link == Link.ONLINE && !wasOnline) {
            invite?.let(ui.chat::cancel) // nobody else should use it
            delay(1200) // the time to read it
            ui.back()
        }
    }
    LaunchedEffect(invite) { while (true) { invite?.let { state = ui.chat.stateOf(it); trouble = ui.chat.serverProblem(it); needsCode = ui.chat.needsCode(it) }; delay(1000) } }
    // leaving the page does not cancel it: the person may be reading the text right now

    val title = when {
        again != null -> stringResource(R.string.resync)
        groupId != null -> stringResource(R.string.invite_title_group, ui.state.groups[groupId]?.title.orEmpty())
        else -> stringResource(R.string.invite_title)
    }
    @Composable fun duration(m: Int) = if (m % 60 != 0) stringResource(R.string.invite_minutes, m) else stringResource(R.string.invite_hours, m / 60)
    Page(title, ui::back) {
        if (lost != null) {
            Resync(ui, lost, tried)
            if (lost.link == Link.ONLINE) return@Page
            if (!tried) {
                Secondary(stringResource(R.string.resync_now), Modifier.fillMaxWidth()) { tried = true }
                return@Page
            }
        }
        val level = LevelPicker(ui) // the invite on the screen stays the same: it may have been sent already
        val more = level >= Level.ADVANCED
        if (ui.state.socks.isNotEmpty() && !(viaRelay && relay)) Banner(stringResource(R.string.invite_shows_address), true)
        when {
            viaRelay && relay -> Hint(stringResource(R.string.invite_relay_info))
            ui.chat.transport == Transport.NONE -> Banner(stringResource(R.string.invite_none), true)
            server -> Hint(stringResource(R.string.invite_server_info))
            ui.chat.transport == Transport.MOBILE -> Banner(stringResource(R.string.invite_mobile), true, stringResource(R.string.join_scan) to { ui.replace(Screen.Join("")) })
            else -> Hint(stringResource(R.string.invite_lan))
        }
        problem?.let { Text(it, color = colors.danger) }
        if (server && state == Chat.InviteState.WAITING) {
            if (needsCode) CodeField(ui) else trouble?.let { Text(stringResource(R.string.invite_server_problem, Problems.text(LocalContext.current, it)), color = colors.amber) }
        }
        sentTo?.let { if (state == Chat.InviteState.WAITING) Text(stringResource(R.string.invite_name_sent, it), color = colors.accent, fontWeight = FontWeight.Bold) }
        invite?.let { i ->
            if (state == Chat.InviteState.WAITING) Qr(i.text, Modifier.widthIn(max = 340.dp).fillMaxWidth().align(Alignment.CenterHorizontally))
            Text(stringResource(when (state) {
                Chat.InviteState.WAITING -> R.string.invite_waiting
                Chat.InviteState.USED -> R.string.invite_used
                Chat.InviteState.EXPIRED -> R.string.invite_expired
            }), color = if (state == Chat.InviteState.EXPIRED) colors.amber else colors.accent, fontWeight = FontWeight.Bold)
            if (state == Chat.InviteState.WAITING) {
                Primary(stringResource(R.string.share), Modifier.fillMaxWidth(), icon = Icons.Default.Share) { Files.shareText(context, i.text) }
                Secondary(stringResource(R.string.copy), Modifier.fillMaxWidth(), icon = Icons.Default.ContentCopy) { copy(context, i.text) }
            } else Primary(stringResource(R.string.invite_new), Modifier.fillMaxWidth()) { create() }
        }
        if (more && groupId == null && lost == null && ui.state.server.on) InviteByName(ui, minutes) { made, name ->
            invite?.let(ui.chat::cancel) // the one sent takes its place, as text too
            invite = made
            state = Chat.InviteState.WAITING
            sentTo = name
        }
        if (more) {
            val last = { m: Int ->
                // not while one is being made, or that one would stay valid with nobody seeing it
                if (m != minutes && (invite != null || problem != null)) {
                    ui.chat.prefs.inviteMinutes.value = m
                    if (state != Chat.InviteState.USED) create()
                }
            }
            Body(stringResource(R.string.invite_valid))
            Options(minutes, inviteDurations.with(minutes).map { it to duration(it) }, last)
            if (level == Level.NERD) OwnNumber(stringResource(R.string.own_invite), minutes, 1..inviteDurations.last(), last)
            Hint(stringResource(R.string.invite_valid_note))
        } else Hint(stringResource(R.string.invite_valid_basic, duration(minutes)))
        if (lost != null) {
            Secondary(stringResource(R.string.resync_received, lost.name), Modifier.fillMaxWidth(), icon = Icons.Default.QrCodeScanner) { ui.replace(Screen.Join("")) }
            Hint(stringResource(R.string.resync_open_note))
        } else Body(stringResource(R.string.invite_text))
        if (more) {
            if (relay) Toggle(stringResource(R.string.invite_via_relay), null, viaRelay) { viaRelay = it; create() }
            Toggle(stringResource(R.string.invite_by_server), if (ui.state.server.on) null else stringResource(R.string.route_no_server), byServer && ui.state.server.on, ui.state.server.on) {
                byServer = it
                if (again != null) ui.chat.setViaServer(again, it) // for that chat, from now on
                create()
            }
            if (level == Level.NERD || address.isNotEmpty()) Field(stringResource(R.string.invite_address), address) { address = it }
            Secondary(stringResource(R.string.invite_new), Modifier.fillMaxWidth()) { create() }
        } else if (address.isNotEmpty()) Field(stringResource(R.string.invite_address), address) { address = it } // the next invite uses it
    }
}

/** One place for everything received: an invite to a chat, to a group, or somebody's request to enter one of ours */
@Composable
fun JoinScreen(ui: Ui, received: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf(received) }
    var viaServer by rememberSaveable { mutableStateOf(ui.state.server.on) } // direct first anyway
    var needsCode by remember { mutableStateOf(false) }
    var save by rememberSaveable { mutableStateOf(ui.chat.prefs.saveChats.on) }
    var myName by rememberSaveable { mutableStateOf(ui.state.myName) }
    var past by rememberSaveable { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var advice by remember { mutableStateOf<String?>(null) }
    var request by remember { mutableStateOf<Pair<Offer, LinkGroups.JoinOffer>?>(null) }
    var kind = Pasted.of(text)
    val group = if (kind == Pasted.GROUP) remember(text) { try { GroupInvite.parse(text.trim()).name() } catch (e: Exception) { null } } else null
    if (kind == Pasted.GROUP && group == null) kind = Pasted.UNKNOWN

    fun go() {
        if (busy) return // a second touch comes before the button is off
        busy = true
        problem = null
        needsCode = false
        scope.launch {
            try {
                when (kind) {
                    Pasted.CHAT -> {
                        val before = ui.chat.alreadyKnown(text) != null
                        val key = ui.chat.join(text, ui.chat.knownViaServer(text) ?: viaServer, save) // a chat we have goes on as it was
                        if (key == null) { ui.back(); return@launch } // the list says that we wait
                        ui.replace(Screen.Talk(key))
                        if (before) return@launch // the same chat goes on: nobody has to accept anybody
                        // the other side is comparing the number right now, before accepting: show ours, as on the desktop
                        if (!ui.chat.isVerified(key.substring(1))) ui.go(Screen.Safety(key.substring(1)))
                    }
                    Pasted.GROUP -> ui.chat.joinGroup(text.trim(), myName.ifBlank { ui.state.myName }.ifBlank { "?" }, past).let { if (it == null) ui.back() else ui.replace(Screen.Talk(it)) }
                    Pasted.REQUEST -> request = ui.chat.readRequest(text)
                    else -> {}
                }
            } catch (e: Exception) {
                advice = Problems.serverReason(e)?.let(context::getString) ?: if (kind == Pasted.CHAT) Problems.join(context, e, text, ui.chat.transport) else null
                needsCode = LinkSessionManager.isCodeNeeded(e)
                problem = Problems.text(context, e.message ?: e.toString())
            }
            busy = false
        }
    }
    var noCamera by rememberSaveable { mutableStateOf(false) }
    val scan = rememberLauncherForActivityResult(ScanContract()) { result ->
        noCamera = result.contents == null && ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
        result.contents?.let {
            text = Pasted.find(it)
            if (Pasted.of(text) == Pasted.CHAT) go() // the camera was the choice: nothing else to ask
        }
    }
    Page(stringResource(R.string.join_title), ui::back) {
        val level = LevelPicker(ui)
        val prompt = stringResource(R.string.join_scan_prompt)
        Primary(stringResource(R.string.join_scan), Modifier.fillMaxWidth(), !busy, Icons.Default.QrCodeScanner) {
            scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt(prompt).setBeepEnabled(false).setOrientationLocked(false)
                .addExtra(Intents.Scan.SCAN_TYPE, Intents.Scan.NORMAL_SCAN)
                // its own text says that the camera is broken: ours says what to do
                .addExtra(Intents.Scan.SHOW_MISSING_CAMERA_PERMISSION_DIALOG, false))
        }
        if (noCamera) Text(stringResource(R.string.no_camera), color = colors.amber)
        Secondary(stringResource(R.string.join_paste), Modifier.fillMaxWidth(), !busy, Icons.Default.ContentPaste) {
            text = Pasted.find(context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty())
        }
        Field(stringResource(R.string.join_text), text, lines = 3) { text = it }
        if (kind != Pasted.NOTHING) Text(when (kind) {
            Pasted.CHAT -> stringResource(R.string.paste_chat)
            Pasted.GROUP -> stringResource(R.string.paste_group, group.orEmpty())
            Pasted.REQUEST -> stringResource(R.string.paste_request)
            else -> stringResource(R.string.paste_unknown)
        }, color = if (kind == Pasted.UNKNOWN) colors.amber else colors.accent, fontWeight = FontWeight.Bold)
        val known = if (kind == Pasted.CHAT) remember(text) { ui.chat.alreadyKnown(text) } else null
        if (known != null) Hint(stringResource(R.string.resync_known, known))
        else if (kind == Pasted.CHAT) {
            NewChatOptions(ui, save, viaServer, { save = it }, { viaServer = it })
        }
        if (kind == Pasted.GROUP) {
            if (level >= Level.ADVANCED || myName != ui.state.myName || myName.isBlank()) Field(stringResource(R.string.group_my_name), myName) { myName = it }
            if (level >= Level.ADVANCED || remember(level) { !past }) Toggle(stringResource(R.string.group_join_history), stringResource(R.string.group_join_history_note), past) { past = it }
        }
        if (kind != Pasted.NOTHING && kind != Pasted.UNKNOWN) {
            Primary(stringResource(when (kind) { Pasted.REQUEST -> R.string.join_check; Pasted.GROUP -> R.string.group_join_go; else -> R.string.join_connect }), Modifier.fillMaxWidth(), !busy) { go() }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.accent, trackColor = colors.line)
        problem?.let {
            Text(it, color = colors.danger)
            if (needsCode) CodeField(ui) { needsCode = false; problem = null } else Hint(advice ?: stringResource(R.string.join_failed_help))
        }
    }
    request?.let { (shown, offer) ->
        val extra = if (shown.wantsPast) " " + stringResource(R.string.group_offer_past) else ""
        AlertDialog({ request = null }, {
            TextButton({ ui.chat.acceptOffer(offer); request = null; ui.back() }) { Text(stringResource(R.string.accept), color = colors.accent, fontWeight = FontWeight.Bold) }
        }, dismissButton = { TextButton({ request = null }) { Text(stringResource(R.string.cancel)) } }, containerColor = colors.panel, text = {
            Scrolling {
                Body(stringResource(R.string.group_offer, shown.who, shown.groupName) + extra)
                Body(stringResource(R.string.group_import_check, shown.who))
                SafetyNumber(shown.code)
            }
        })
    }
}

/** Somebody used an invite of ours: shown over anything else, it waits two minutes */
@Composable
fun RequestDialog(ui: Ui, r: Request) {
    var name by remember(r.id) { mutableStateOf(r.name) }
    var viaServer by remember(r.id) { mutableStateOf(ui.state.server.on) }
    var save by remember(r.id) { mutableStateOf(ui.chat.prefs.saveChats.on) }
    AlertDialog({}, { TextButton({ ui.chat.answer(r, name, viaServer, save); ui.replaceTop(Screen.Talk("c" + r.id)) }) { Text(stringResource(R.string.accept), color = colors.accent, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton({ ui.chat.answer(r, null, false) }) { Text(stringResource(R.string.reject), color = colors.danger) } },
        containerColor = colors.panel, title = { Text(stringResource(R.string.request_title), fontSize = 18.sp) }, text = {
            Scrolling {
                if (r.instead != null) Banner(stringResource(R.string.request_instead, r.instead), true)
                Body(stringResource(R.string.request_text))
                SafetyNumber(r.safety)
                Field(stringResource(R.string.request_name), name) { name = it }
                NewChatOptions(ui, save, viaServer, { save = it }, { viaServer = it })
            }
        })
}

@Composable
fun SafetyScreen(ui: Ui, id: String) {
    val p = ui.state.people[id] ?: return
    Page(stringResource(R.string.safety_title), ui::back) {
        if (p.link != Link.ONLINE) Text(stringResource(R.string.join_wait, p.name), color = colors.accent, fontWeight = FontWeight.Bold)
        else if (!p.verified) Text(stringResource(R.string.joined, p.name), color = colors.accent, fontWeight = FontWeight.Bold)
        Primary(stringResource(R.string.safety_chat), Modifier.fillMaxWidth(), p.link == Link.ONLINE || p.verified, onClick = ui::back)
        Body(stringResource(R.string.safety_text, p.name))
        SafetyNumber(p.safety)
        Toggle(stringResource(R.string.safety_done), null, p.verified) { ui.chat.setVerified(id, it) }
    }
}

@Composable
fun DetailsScreen(ui: Ui, key: String) {
    var deleting by remember { mutableStateOf(false) }
    val id = key.substring(1)
    if (key[0] == 'g') GroupDetails(ui, ui.state.groups[id] ?: return) { deleting = true }
    else PersonDetails(ui, ui.state.people[id] ?: return) { deleting = true }
    if (deleting) AskDelete(ui, key) { deleting = false; if (it) ui.home() }
}

@Composable
private fun PersonDetails(ui: Ui, p: Person, delete: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(if (p.nameCustom) p.name else "") }
    var addresses by rememberSaveable { mutableStateOf(p.addresses.joinToString(", ")) }
    var relay by rememberSaveable { mutableStateOf(p.relay) }
    var forgetting by remember { mutableStateOf(false) }
    val wrong = stringResource(R.string.bad_address)
    val badAddress = wrong.takeIf { !Chat.split(addresses).all(Chat::isAddress) }
    val badRelay = wrong.takeIf { relay.isNotBlank() && !Chat.isAddress(relay) }
    var writing by remember { mutableStateOf(false) }
    val shown = rememberSaveable { addresses }
    Autosave(Triple(name.trim(), if (badAddress == null) addresses else shown, if (badRelay == null) relay.trim() else p.relay),
        Triple(if (p.nameCustom) p.name else "", shown, p.relay), writing) { (n, a, r) ->
        // the addresses learnt meanwhile are not overwritten by the ones read when this page was opened
        ui.chat.editContact(p.id, n, if (a == shown) p.addresses else Chat.split(a), r)
    }
    Page(p.name, ui::back) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(p.name, p.id, p.avatar, 72.dp, p.shown)
            Column(Modifier.padding(start = 16.dp)) { Body(stateText(p.shown, p.lastSeen)); if (p.queued > 0) Hint(stringResource(R.string.queued, p.queued)) }
        }
        Primary(stringResource(R.string.resync), Modifier.fillMaxWidth(), icon = Icons.Default.Sync) { ui.go(Screen.Invite(null, p.id)) }
        Secondary(stringResource(if (p.verified) R.string.verified else R.string.verify), Modifier.fillMaxWidth(), icon = if (p.verified) Icons.Default.VerifiedUser else Icons.Default.Shield) { ui.go(Screen.Safety(p.id)) }
        Toggle(stringResource(R.string.save_chat), stringResource(R.string.save_chat_note), p.saved) { if (it) ui.chat.setSaved(p.id, true) else forgetting = true }
        Heading(stringResource(R.string.route_title))
        Routing(ui, p.viaServer) { ui.chat.setViaServer(p.id, it) }
        if (p.viaServer && !p.serverKnown) Hint(stringResource(R.string.route_other_missing))
        Heading(stringResource(R.string.details))
        Column(Modifier.onFocusChanged { writing = it.hasFocus }, Arrangement.spacedBy(12.dp)) {
        Field(stringResource(R.string.details_name), name) { name = it }
        Advanced {
            Field(stringResource(R.string.details_addresses), addresses, lines = 2, problem = badAddress) { addresses = it }
            Field(stringResource(R.string.details_relay), relay, problem = badRelay) { relay = it }
        }
        }
        Hint(stringResource(R.string.autosave))
        Secondary(stringResource(R.string.delete_chat), Modifier.fillMaxWidth(), danger = true, onClick = delete)
    }
    if (forgetting) Ask(null, stringResource(R.string.save_chat_off), stringResource(R.string.delete), true, { forgetting = false }) { ui.chat.setSaved(p.id, false); forgetting = false }
}

@Composable
private fun GroupDetails(ui: Ui, g: Group, delete: () -> Unit) {
    var relay by rememberSaveable { mutableStateOf(g.relay) }
    Page(g.title, ui::back) {
        Hint(groupState(g))
        if (!g.joining && !g.left) {
            Heading(stringResource(R.string.group_members))
            for (m in g.members) Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(m.name, m.name, null, 32.dp)
                Text(m.name + if (m.me) " (" + stringResource(R.string.group_you) + ")" else "", Modifier.padding(start = 12.dp), color = colors.text)
            }
            Secondary(stringResource(R.string.group_invite), Modifier.fillMaxWidth(), icon = Icons.Default.PersonAdd) { ui.go(Screen.Invite(g.id, null)) }
            Hint(stringResource(R.string.group_no_files))
            Advanced {
                Hint(stringResource(R.string.group_relay_note))
                Field(stringResource(R.string.group_relay), relay) { relay = it }
                Secondary(stringResource(R.string.group_relay_save), Modifier.fillMaxWidth()) { ui.chat.setGroupRelay(g.id, relay) }
            }
        }
        Secondary(stringResource(if (g.joining || g.left) R.string.delete_chat else R.string.group_leave_delete), Modifier.fillMaxWidth(), danger = true, onClick = delete)
    }
}

@Composable
fun NewGroupScreen(ui: Ui) {
    var name by rememberSaveable { mutableStateOf("") }
    var mine by rememberSaveable { mutableStateOf(ui.state.myName) }
    var relay by rememberSaveable { mutableStateOf("") }
    val badRelay = stringResource(R.string.bad_address).takeIf { relay.isNotBlank() && !Chat.isAddress(relay) }
    Page(stringResource(R.string.group_new), ui::back) {
        val level = LevelPicker(ui)
        Body(stringResource(R.string.group_new_text))
        Field(stringResource(R.string.group_name), name) { name = it.take(60) }
        // in the simple mode the name of the profile is enough
        if (level >= Level.ADVANCED || mine != ui.state.myName || mine.isBlank()) Field(stringResource(R.string.group_my_name), mine) { mine = it.take(40) }
        if (level == Level.NERD || relay.isNotEmpty()) {
            Field(stringResource(R.string.group_relay), relay, problem = badRelay) { relay = it }
            Hint(stringResource(R.string.group_relay_note))
        }
        var made by remember { mutableStateOf(false) } // two quick touches would make two
        Primary(stringResource(R.string.create), Modifier.fillMaxWidth(), name.isNotBlank() && mine.isNotBlank() && badRelay == null && !made) {
            if (made) return@Primary
            made = true
            ui.chat.createGroup(name.trim(), mine.trim(), relay.trim()) { if (it == null) made = false else ui.replace(Screen.Talk(it)) }
        }
    }
}

@Composable
fun TicketScreen(ui: Ui, groupId: String) {
    val context = LocalContext.current
    val ticket by produceState<Pair<String, String>?>(null) { value = try { ui.chat.ticket(groupId) } catch (e: Exception) { null } }
    Page(stringResource(R.string.group_ticket_show), ui::back) {
        Body(stringResource(R.string.group_ticket))
        ticket?.let { (text, code) ->
            Hint(text.take(120) + "…")
            Primary(stringResource(R.string.share), Modifier.fillMaxWidth(), icon = Icons.Default.Share) { Files.shareText(context, text) }
            Secondary(stringResource(R.string.copy), Modifier.fillMaxWidth(), icon = Icons.Default.ContentCopy) { copy(context, text) }
            Body(stringResource(R.string.group_ticket_code))
            SafetyNumber(code)
        }
    }
}
