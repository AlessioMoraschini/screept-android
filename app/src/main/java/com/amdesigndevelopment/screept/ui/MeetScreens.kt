package com.amdesigndevelopment.screept.ui

import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amdesigndevelopment.screept.*
import com.amdesigndevelopment.screept.R
import com.google.zxing.client.android.Intents
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import screept.crypter.group.GroupInvite
import screept.crypter.link.LinkGroups

@Composable
fun Scrolling(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp), content = content)

/** Whether a chat may use the server, with what it means: the same choice of the desktop */
@Composable
fun Routing(ui: Ui, on: Boolean, change: (Boolean) -> Unit) {
    val server = ui.state.server.url.isNotEmpty()
    Toggle(stringResource(R.string.route_switch), stringResource(if (!server) R.string.route_no_server else if (on) R.string.route_on else R.string.route_off), on && server, server, change)
}

@Composable
fun InviteScreen(ui: Ui, groupId: String?, again: String?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var invite by remember { mutableStateOf<Chat.Invite?>(null) }
    var state by remember { mutableStateOf(Chat.InviteState.WAITING) }
    var problem by remember { mutableStateOf<String?>(null) }
    var viaRelay by rememberSaveable { mutableStateOf(false) }
    var address by rememberSaveable { mutableStateOf("") }
    val relay = ui.state.relay.isNotEmpty()

    fun create() {
        invite?.let(ui.chat::cancel)
        invite = null
        scope.launch {
            try {
                invite = ui.chat.invite(groupId, viaRelay && relay, address, 30)
                state = Chat.InviteState.WAITING
                problem = null
            } catch (e: Exception) { problem = Problems.text(context, e.message ?: e.toString()) }
        }
    }
    LaunchedEffect(Unit) { create() }
    LaunchedEffect(invite) { while (true) { invite?.let { state = ui.chat.stateOf(it) }; delay(1000) } }
    // leaving the page does not cancel it: the person may be reading the text right now

    val title = when {
        again != null -> stringResource(R.string.invite_again) + ": " + ui.state.people[again]?.name.orEmpty()
        groupId != null -> stringResource(R.string.invite_title_group, ui.state.groups[groupId]?.title.orEmpty())
        else -> stringResource(R.string.invite_title)
    }
    Page(title, ui::back) {
        when {
            viaRelay && relay -> Hint(stringResource(R.string.invite_relay_info))
            ui.chat.transport == Transport.NONE -> Banner(stringResource(R.string.invite_none), true)
            ui.chat.transport == Transport.MOBILE -> Banner(stringResource(R.string.invite_mobile), true, stringResource(R.string.join_scan) to { ui.replace(Screen.Join("")) })
            else -> Hint(stringResource(R.string.invite_lan))
        }
        problem?.let { Text(it, color = colors.danger) }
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
        Body(stringResource(R.string.invite_text))
        Advanced {
            if (relay) Toggle(stringResource(R.string.invite_via_relay), null, viaRelay) { viaRelay = it; create() }
            Field(stringResource(R.string.invite_address), address) { address = it }
            Secondary(stringResource(R.string.invite_new)) { create() }
        }
    }
}

/** One place for everything received: an invite to a chat, to a group, or somebody's request to enter one of ours */
@Composable
fun JoinScreen(ui: Ui, received: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf(received) }
    var viaServer by rememberSaveable { mutableStateOf(false) }
    var myName by rememberSaveable { mutableStateOf(ui.state.myName) }
    var past by rememberSaveable { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var request by remember { mutableStateOf<Pair<Offer, LinkGroups.JoinOffer>?>(null) }
    var kind = Pasted.of(text)
    val group = if (kind == Pasted.GROUP) remember(text) { try { GroupInvite.parse(text.trim()).name() } catch (e: Exception) { null } } else null
    if (kind == Pasted.GROUP && group == null) kind = Pasted.UNKNOWN

    fun go() {
        busy = true
        problem = null
        scope.launch {
            try {
                when (kind) {
                    Pasted.CHAT -> {
                        val key = ui.chat.join(text, viaServer)
                        ui.replace(Screen.Talk(key))
                        // the other side is comparing the number right now, before accepting: show ours, as on the desktop
                        if (!ui.chat.isVerified(key.substring(1))) ui.go(Screen.Safety(key.substring(1)))
                    }
                    Pasted.GROUP -> ui.replace(Screen.Talk(ui.chat.joinGroup(text.trim(), myName.ifBlank { ui.state.myName }.ifBlank { "?" }, past)))
                    Pasted.REQUEST -> request = ui.chat.readRequest(text)
                    else -> {}
                }
            } catch (e: Exception) {
                problem = Problems.text(context, e.message ?: e.toString())
            }
            busy = false
        }
    }
    val scan = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let {
            text = it
            if (Pasted.of(it) == Pasted.CHAT && !viaServer) go() // the camera was the choice: nothing else to ask
        }
    }
    Page(stringResource(R.string.join_title), ui::back) {
        val prompt = stringResource(R.string.join_scan_prompt)
        Primary(stringResource(R.string.join_scan), Modifier.fillMaxWidth(), !busy, Icons.Default.QrCodeScanner) {
            scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt(prompt).setBeepEnabled(false).setOrientationLocked(false)
                .addExtra(Intents.Scan.SCAN_TYPE, Intents.Scan.NORMAL_SCAN))
        }
        Secondary(stringResource(R.string.join_paste), Modifier.fillMaxWidth(), !busy, Icons.Default.ContentPaste) {
            text = context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
        }
        Field(stringResource(R.string.join_text), text, lines = 3) { text = it }
        if (kind != Pasted.NOTHING) Text(when (kind) {
            Pasted.CHAT -> stringResource(R.string.paste_chat)
            Pasted.GROUP -> stringResource(R.string.paste_group, group.orEmpty())
            Pasted.REQUEST -> stringResource(R.string.paste_request)
            else -> stringResource(R.string.paste_unknown)
        }, color = if (kind == Pasted.UNKNOWN) colors.amber else colors.accent, fontWeight = FontWeight.Bold)
        if (kind == Pasted.CHAT) Routing(ui, viaServer) { viaServer = it }
        if (kind == Pasted.GROUP) {
            Field(stringResource(R.string.group_my_name), myName) { myName = it }
            Toggle(stringResource(R.string.group_join_history), stringResource(R.string.group_join_history_note), past) { past = it }
        }
        if (kind != Pasted.NOTHING && kind != Pasted.UNKNOWN) {
            Primary(stringResource(when (kind) { Pasted.REQUEST -> R.string.join_check; Pasted.GROUP -> R.string.group_join_go; else -> R.string.join_connect }), Modifier.fillMaxWidth(), !busy) { go() }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.accent, trackColor = colors.line)
        problem?.let {
            Text(it, color = colors.danger)
            Hint(stringResource(R.string.join_failed_help))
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
    var name by remember(r.id) { mutableStateOf("") }
    var viaServer by remember(r.id) { mutableStateOf(false) }
    AlertDialog({}, { TextButton({ ui.chat.answer(r, name, viaServer); ui.replaceTop(Screen.Talk("c" + r.id)) }) { Text(stringResource(R.string.accept), color = colors.accent, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton({ ui.chat.answer(r, null, false) }) { Text(stringResource(R.string.reject), color = colors.danger) } },
        containerColor = colors.panel, title = { Text(stringResource(R.string.request_title), fontSize = 18.sp) }, text = {
            Scrolling {
                Body(stringResource(R.string.request_text))
                SafetyNumber(r.safety)
                Field(stringResource(R.string.request_name), name) { name = it }
                Routing(ui, viaServer) { viaServer = it }
            }
        })
}

@Composable
fun SafetyScreen(ui: Ui, id: String) {
    val p = ui.state.people[id] ?: return
    Page(stringResource(R.string.safety_title), ui::back) {
        if (p.link != Link.ONLINE) Text(stringResource(R.string.join_wait, p.name), color = colors.accent, fontWeight = FontWeight.Bold)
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
    Page(p.name, ui::back) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(p.name, p.id, p.avatar, 72.dp, p.link)
            Column(Modifier.padding(start = 16.dp)) { Body(stateText(p.link, p.lastSeen)); if (p.queued > 0) Hint(stringResource(R.string.queued, p.queued)) }
        }
        Secondary(stringResource(if (p.verified) R.string.verified else R.string.verify), Modifier.fillMaxWidth(), icon = if (p.verified) Icons.Default.VerifiedUser else Icons.Default.Shield) { ui.go(Screen.Safety(p.id)) }
        Toggle(stringResource(R.string.save_chat), stringResource(R.string.save_chat_note), p.saved) { if (it) ui.chat.setSaved(p.id, true) else forgetting = true }
        Heading(stringResource(R.string.route_title))
        Routing(ui, p.viaServer) { ui.chat.setViaServer(p.id, it) }
        if (p.viaServer && !p.serverKnown) Hint(stringResource(R.string.route_other_missing))
        Heading(stringResource(R.string.details))
        Field(stringResource(R.string.details_name), name) { name = it }
        Advanced {
            Field(stringResource(R.string.details_addresses), addresses, lines = 2, problem = badAddress) { addresses = it }
            Field(stringResource(R.string.details_relay), relay, problem = badRelay) { relay = it }
            Secondary(stringResource(R.string.invite_again), Modifier.fillMaxWidth()) { ui.go(Screen.Invite(null, p.id)) }
        }
        Primary(stringResource(R.string.save), Modifier.fillMaxWidth(), badAddress == null && badRelay == null) {
            // the addresses learnt meanwhile are not overwritten by the ones read when this page was opened
            val typed = Chat.split(addresses)
            ui.chat.editContact(p.id, name, if (addresses == p.addresses.joinToString(", ")) p.addresses else typed, relay)
            ui.back()
        }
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
    Page(stringResource(R.string.group_new), ui::back) {
        Body(stringResource(R.string.group_new_text))
        Field(stringResource(R.string.group_name), name) { name = it.take(60) }
        Field(stringResource(R.string.group_my_name), mine) { mine = it.take(40) }
        Primary(stringResource(R.string.create), Modifier.fillMaxWidth(), name.isNotBlank() && mine.isNotBlank()) {
            ui.chat.createGroup(name.trim(), mine.trim()) { ui.replace(Screen.Talk(it)) }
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
