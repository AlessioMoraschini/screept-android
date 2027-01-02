package com.amdesigndevelopment.screept.ui

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amdesigndevelopment.screept.*
import com.amdesigndevelopment.screept.R


@Composable
fun ListScreen(ui: Ui) {
    val s = ui.state
    var search by rememberSaveable { mutableStateOf("") }
    BackHandler(search.isNotEmpty()) { search = "" }
    Column(Modifier.fillMaxSize().background(colors.panel).safeDrawingPadding()) {
        Bar("ScreepT", null) {
            IconButton({ ui.go(Screen.Profile) }) { Avatar(s.myName, "me", s.myAvatar, 30.dp) }
            IconButton({ ui.go(Screen.Settings) }) { Icon(Icons.Default.Settings, stringResource(R.string.settings), tint = colors.text) }
        }
        Checking(s.checking)
        Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Primary(stringResource(R.string.join), Modifier.weight(1f), icon = Icons.Default.QrCodeScanner) { ui.go(Screen.Join("")) }
                Secondary(stringResource(R.string.invite), Modifier.weight(1f), icon = Icons.Default.QrCode2) { ui.go(Screen.Invite(null, null)) }
            }
        }
        BoxWithConstraints(Modifier.weight(1f)) {
            val room = maxHeight
            Column(Modifier.fillMaxSize()) {
                Notices(room) {
                    GlobalBanners(ui) // first who waits for an answer
                    UpdateBanner(ui)
                    BackgroundBanner(ui)
                }
                if (s.rows.isEmpty()) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(16.dp)) {
                        Text(stringResource(R.string.start_title), color = colors.accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text(html(stringResource(R.string.welcome_steps)), color = colors.text, fontSize = 15.sp, lineHeight = 22.sp)
                    }
                } else {
                    // few chats are seen at a glance
                    if (s.rows.size > 6 || search.isNotEmpty()) Field(stringResource(R.string.search), search, Modifier.padding(horizontal = 12.dp).padding(bottom = 6.dp)) { search = it }
                    LazyColumn(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                        items(s.rows.filter { search.isBlank() || it.title.contains(search.trim(), true) }, { it.key }) { ChatRow(ui, it) }
                    }
                }
            }
        }
        TextButton({ ui.go(Screen.NewGroup) }, Modifier.padding(horizontal = 6.dp)) {
            Icon(Icons.Default.GroupAdd, null, Modifier.size(20.dp), tint = colors.accent)
            Text(stringResource(R.string.group_new), Modifier.padding(start = 8.dp), color = colors.accent)
        }
        HorizontalDivider(color = colors.line)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.SpaceBetween) {
            Hint(if (ui.chat.transport == Transport.NONE) stringResource(R.string.no_network) else stringResource(R.string.listening, s.port), Modifier.weight(1f))
            // half the row at most: with big fonts it took it all, the text beside it became a column of letters and hid the chats
            Hint(stringResource(R.string.beta_short), Modifier.weight(1f, fill = false).padding(start = 12.dp))
        }
    }
}

/** What waits for an answer and does not belong to one chat only */
@Composable
fun GlobalBanners(ui: Ui) {
    val context = LocalContext.current
    for (a in ui.state.awaited.take(2)) {
        val far = a.until - System.currentTimeMillis() > 12 * 3600_000L
        val text = stringResource(R.string.awaited, DateUtils.formatDateTime(context, a.until, DateUtils.FORMAT_SHOW_TIME or if (far) DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL else 0))
        Banner(if (a.group == null) text else a.group + ": " + text, false, stringResource(R.string.cancel) to { ui.chat.stopWaiting(a) })
    }
    for (o in ui.state.overInvites.take(2)) Banner((if (o.isEmpty()) "" else "$o: ") + stringResource(R.string.awaited_over), true, stringResource(R.string.close) to { ui.chat.understood(o) })
    for (o in ui.state.offers.take(2)) {
        val text = stringResource(R.string.group_offer, o.who, o.groupName) + if (o.wantsPast) " " + stringResource(R.string.group_offer_past) else ""
        Banner(text, true, stringResource(R.string.reject) to { ui.chat.declineOffer(o) }, stringResource(R.string.accept) to { ui.chat.acceptOffer(o) })
    }
    for (v in ui.state.votes.take(2)) {
        val title = ui.state.groups[v.group]?.title.orEmpty()
        val text = stringResource(if (v.rejoin) R.string.group_vote_rejoin else R.string.group_vote_history, v.who, v.approvals, v.required)
        Banner("$title: $text", true, stringResource(R.string.group_later) to { ui.chat.later(v) }, stringResource(R.string.group_approve) to { ui.chat.approve(v) })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRow(ui: Ui, r: ChatEntry) {
    var menu by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val fresh = r.unread > 0 || r.asks
    Box {
        Row(Modifier.fillMaxWidth().clip(corner).combinedClickable(onLongClick = { menu = true }) { ui.go(Screen.Talk(r.key)) }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(r.title, r.key.substring(1), r.avatar, 48.dp, r.link, r.group)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(r.title, Modifier.weight(1f, false), color = colors.text, fontWeight = if (fresh) FontWeight.Bold else FontWeight.Medium, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (r.favourite) Icon(Icons.Default.Star, null, Modifier.padding(start = 4.dp).size(16.dp), tint = colors.star)
                    Spacer(Modifier.weight(0.01f))
                }
                Text(r.preview.ifEmpty { if (r.group) groupState(ui.state.groups[r.key.substring(1)]) else stateText(r.link, r.time) },
                    color = if (fresh) colors.text else colors.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(Modifier.padding(start = 8.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(Times.brief(LocalContext.current, r.time), color = if (fresh) colors.accent else colors.muted, fontSize = 12.sp)
                if (fresh) Box(Modifier.defaultMinSize(20.dp, 20.dp).clip(CircleShape).background(if (r.asks) colors.amber else colors.accent).padding(horizontal = 6.dp), Alignment.Center) {
                    Text(if (r.asks) "!" else r.unread.toString(), color = colors.onAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                } else if (r.waiting) Icon(Icons.Default.Schedule, stringResource(R.string.waiting), Modifier.size(16.dp), tint = colors.muted)
            }
        }
        DropdownMenu(menu, { menu = false }, containerColor = colors.field) {
            DropdownMenuItem({ Text(stringResource(if (r.favourite) R.string.favourite_remove else R.string.favourite_add)) }, { menu = false; ui.chat.setFavourite(r.key, !r.favourite) })
            DropdownMenuItem({ Text(stringResource(R.string.details)) }, { menu = false; ui.go(Screen.Details(r.key)) })
            DropdownMenuItem({ Text(stringResource(R.string.delete_chat), color = colors.danger) }, { menu = false; deleting = true })
        }
    }
    if (deleting) AskDelete(ui, r.key) { deleting = false }
}

@Composable
fun AskDelete(ui: Ui, key: String, done: (Boolean) -> Unit) {
    val id = key.substring(1)
    val g = ui.state.groups[id]
    val p = ui.state.people[id]
    val text = when {
        g != null && (g.left || g.joining) -> stringResource(R.string.delete_group_waiting, g.title)
        g != null -> stringResource(if (g.members.size == 1) R.string.delete_group_last else R.string.delete_group_text, g.title)
        p != null -> stringResource(R.string.delete_contact_text, p.name) +
            if (p.sharedGroups.isEmpty()) "" else "\n\n" + stringResource(R.string.delete_contact_groups, p.sharedGroups.joinToString())
        else -> return
    }
    Ask(stringResource(R.string.delete_chat), text, stringResource(R.string.delete), true, { done(false) }) {
        ui.chat.deleteChat(key)
        done(true)
    }
}

@Composable
fun groupState(g: Group?): String = when {
    g == null -> ""
    g.joining -> g.admission?.let { stringResource(R.string.group_admission_short, it.approvals, it.required) } ?: stringResource(R.string.group_joining)
    g.left -> stringResource(R.string.group_left_short)
    g.members.size == 1 -> stringResource(R.string.group_only_you)
    else -> stringResource(R.string.group_members_n, g.members.size)
}
