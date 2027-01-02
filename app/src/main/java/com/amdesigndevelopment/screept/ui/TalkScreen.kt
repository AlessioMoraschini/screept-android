package com.amdesigndevelopment.screept.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import screept.crypter.link.LinkQuote
import screept.crypter.link.LinkSessionManager
import com.amdesigndevelopment.screept.*
import com.amdesigndevelopment.screept.R
import screept.crypter.link.server.LinkServerClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun TalkScreen(ui: Ui, key: String) {
    val id = key.substring(1)
    val person = ui.state.people[id].takeIf { key[0] == 'c' }
    val group = ui.state.groups[id].takeIf { key[0] == 'g' }
    if (person == null && group == null) return
    var deleting by remember { mutableStateOf(false) }
    var how by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var forgetting by remember { mutableStateOf(false) }
    var search by rememberSaveable(key) { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    var answering by remember(key) { mutableStateOf(ui.chat.draft(key).answers) }
    fun answer(m: Msg?) { answering = m?.let(::Answered); ui.chat.draft(key, ui.chat.draft(key).copy(answers = answering)) }
    val givenBack by ui.chat.givenBack.collectAsState()
    LaunchedEffect(givenBack) { answering = ui.chat.draft(key).answers }
    BackHandler(search != null) { search = null }

    Column(Modifier.fillMaxSize().background(colors.panel).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(ui::back) { Icon(Icons.Default.ArrowBackIosNew, stringResource(R.string.back), Modifier.size(20.dp), tint = colors.text) }
            Row(Modifier.weight(1f).clip(corner).clickable { ui.go(Screen.Details(key)) }.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(person?.name ?: group!!.title, id, person?.avatar, 40.dp, person?.shown, group != null)
                Column(Modifier.padding(start = 10.dp)) {
                    Text(person?.name ?: group!!.title, color = colors.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(subtitle(person, group), color = if (person != null && (person.typing || person.shown == Link.ONLINE)) colors.accent else colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (person != null) IconButton({ ui.go(Screen.Invite(null, id)) }) {
                Icon(Icons.Default.Sync, stringResource(R.string.resync), tint = if (person.away) colors.accent else colors.text)
            } else if (!group!!.joining && !group.left && group.members.size > 1) IconButton({
                ui.chat.callGroup(id)
                Toast.makeText(context, R.string.resync_group, Toast.LENGTH_SHORT).show()
            }) { Icon(Icons.Default.Sync, stringResource(R.string.resync), tint = if (group.away != null) colors.accent else colors.text) }
            if (person != null) IconButton({ ui.go(Screen.Safety(id)) }) {
                Icon(if (person.verified) Icons.Default.VerifiedUser else Icons.Default.Shield, stringResource(if (person.verified) R.string.verified else R.string.verify), tint = if (person.verified) colors.green else colors.muted)
            } else if (!group!!.joining && !group.left) IconButton({ ui.go(Screen.Invite(id, null)) }) {
                Icon(Icons.Default.PersonAdd, stringResource(R.string.group_invite), tint = colors.text)
            }
            Box {
                IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more), tint = colors.text) }
                DropdownMenu(menu, { menu = false }, containerColor = colors.field) {
                    @Composable fun item(text: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color = colors.text, run: () -> Unit) =
                        DropdownMenuItem({ Text(stringResource(text), color = color) }, { menu = false; run() }, leadingIcon = { Icon(icon, null, tint = if (color == colors.text) colors.muted else color) })
                    item(R.string.search, Icons.Default.Search) { search = "" }
                    item(R.string.details, Icons.Default.Info) { ui.go(Screen.Details(key)) }
                    if (person != null) {
                        item(R.string.save_chat, if (person.saved) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank) {
                            if (person.saved) forgetting = true else ui.chat.setSaved(id, true)
                        }
                        item(R.string.clear_chat, Icons.Default.CleaningServices) { clearing = true }
                    }
                    item(if (group != null && !group.left && !group.joining) R.string.group_leave_delete else R.string.delete_chat, Icons.Default.Delete, colors.danger) { deleting = true }
                }
            }
        }
        search?.let { s ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Field(stringResource(R.string.search), s, Modifier.weight(1f)) { search = it }
                IconButton({ search = null }) { Icon(Icons.Default.Close, stringResource(R.string.close), tint = colors.text) }
            }
        }
        val all = if (person != null) ui.state.chats[id].orEmpty() else group!!.lines
        val words = search?.trim().orEmpty()
        val fold = remember(all) { LinkQuote.fold(all, Msg.view) }
        val lines = if (words.isEmpty()) fold.lines else remember(fold, words) { fold.lines.filter { LinkQuote.body(it.text).contains(words, true) || it.file?.name?.contains(words, true) == true } }
        val writes = group == null || group.canWrite
        BoxWithConstraints(Modifier.weight(1f)) { val room = maxHeight; ChatBackdrop(Modifier.matchParentSize()); Column(Modifier.fillMaxSize()) {
            Notices(room) {
                GlobalBanners(ui)
                if (person != null) PersonBanner(ui, person) else GroupBanners(ui, group!!) { deleting = true }
            }
            if (person != null && !person.saved) Pill(stringResource(R.string.not_saved), Icons.Default.VisibilityOff)
            Lines(ui, key, lines, fold, person, if (writes) ::answer else null) { how = true }
        } }
        Composer(ui, key, person, writes, answering?.find(fold.lines)) { answer(null) }
    }
    if (deleting) AskDelete(ui, key) { deleting = false; if (it) ui.back() }
    if (clearing) Ask(stringResource(R.string.clear_chat), stringResource(R.string.clear_chat_text, person?.name.orEmpty()), stringResource(R.string.delete), true, { clearing = false }) { ui.chat.clearChat(id); clearing = false }
    if (forgetting) Ask(null, stringResource(R.string.save_chat_off), stringResource(R.string.save_chat_stop), true, { forgetting = false }) { ui.chat.setSaved(id, false); forgetting = false }
    if (how) AlertDialog({ how = false }, { TextButton({ how = false }) { Text(stringResource(R.string.close)) } }, containerColor = colors.panel,
        title = { Text(stringResource(R.string.notice_title), fontSize = 18.sp) }, text = { Scrolling { Body(stringResource(R.string.notice_text)) } })
}

@Composable
private fun subtitle(p: Person?, g: Group?): String {
    if (p == null) return groupState(g) + if (g!!.joining || g.left || g.members.size < 2) "" else ": " + g.members.joinToString { it.name }
    if (p.typing) return stringResource(R.string.typing)
    // first where my messages are: on a narrow phone the end of the line is cut
    return when {
        p.queued > 0 -> stringResource(R.string.queued, p.queued) + "  -  "
        p.left > 0 -> stringResource(R.string.left_there, p.left) + "  -  "
        else -> ""
    } + stateText(p.shown, p.lastSeen)
}

@Composable
private fun PersonBanner(ui: Ui, p: Person) {
    if (!p.away) return
    val call = stringResource(R.string.try_now) to { ui.chat.call(p.id) }
    val again = stringResource(R.string.resync) to { ui.go(Screen.Invite(null, p.id)) }
    when {
        ui.chat.transport == Transport.NONE -> Banner(stringResource(R.string.no_network))
        p.viaServer && ui.state.server.closed && ui.state.relay.isEmpty() -> Banner(stringResource(R.string.away_server_closed, p.name), true,
            stringResource(R.string.away_server_settings) to { ui.go(Screen.Settings) }, call)
        p.waits.isNotEmpty() -> {
            val text = stringResource(when (p.waits) {
                LinkSessionManager.WAIT_OFF -> R.string.wait_off
                LinkSessionManager.WAIT_FIRST -> R.string.wait_first
                LinkSessionManager.WAIT_FULL -> R.string.wait_full
                else -> R.string.wait_rate
            }, p.name)
            if (p.waits == LinkSessionManager.WAIT_OFF) Banner(text, true, call, stringResource(R.string.wait_allow) to { ui.chat.setViaServer(p.id, true) })
            else Banner(text, true, again, call)
        }
        p.letters -> Banner(stringResource(R.string.away_letters, p.name), false, call)
        p.meets -> Banner(stringResource(R.string.away_meets, p.name), false, again, call)
        ui.chat.transport == Transport.MOBILE -> Banner(stringResource(R.string.away_mobile, p.name, stringResource(R.string.route_switch)), false,
            stringResource(R.string.details) to { ui.go(Screen.Details("c" + p.id)) }, again)
        else -> Banner(stringResource(R.string.away_text, p.name), false, again, call)
    }
}

@Composable
private fun GroupBanners(ui: Ui, g: Group, delete: () -> Unit) {
    if (g.joining) {
        if (g.admission != null) Banner(stringResource(R.string.group_admission_text, g.admission.approvals, g.admission.required))
        else Banner(stringResource(R.string.group_joining_text), false, stringResource(R.string.group_ticket_show) to { ui.go(Screen.Ticket(g.id)) })
        return
    }
    if (g.left) return Banner(stringResource(R.string.group_left), true, stringResource(R.string.delete_chat) to delete)
    if (!g.canWrite) Banner(stringResource(R.string.group_no_key))
    if (g.members.size == 1) Banner(stringResource(R.string.group_alone), false, stringResource(R.string.group_invite) to { ui.go(Screen.Invite(g.id, null)) })
    else if (g.away != null) Banner(stringResource(R.string.group_away))
    if (g.askedPast != null) Banner(stringResource(R.string.group_history_wait, g.locked, g.askedPast.approvals, g.askedPast.required))
    else if (g.locked > 0 && g.canWrite && g.members.size > 1) Banner(stringResource(R.string.group_locked, g.locked), false, stringResource(R.string.group_history_ask) to { ui.chat.askPast(g.id) })
}

@Composable
private fun ColumnScope.Lines(ui: Ui, key: String, lines: List<Msg>, fold: LinkQuote.Folded<Msg>, person: Person?, answer: ((Msg) -> Unit)?, how: () -> Unit) {
    val context = LocalContext.current
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val far by remember { derivedStateOf { list.firstVisibleItemIndex > 4 } }
    val newest = lines.lastOrNull()
    var lit by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(lit) { if (lit != null) { delay(1200); lit = null } }
    // a new line is followed when it is mine or when the end was on the screen; who reads further up is not moved
    val last = remember { arrayOf(newest?.key) }
    LaunchedEffect(newest?.key) {
        if (newest?.key == last[0]) return@LaunchedEffect // back from another page: nothing new, and the place is kept
        // the list keeps still the line on the screen: when many arrive together, that line is now as many places further up
        val before = lines.indexOfLast { it.key == last[0] }
        val arrived = if (before < 0) 0 else lines.size - 1 - before
        last[0] = newest?.key
        val first = list.firstVisibleItemIndex
        if (newest != null && (newest.mine || first - arrived <= 1)) if (first <= 1) list.animateScrollToItem(0) else list.scrollToItem(0)
    }
    Box(Modifier.weight(1f)) {
    LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(horizontal = 10.dp, vertical = 8.dp), reverseLayout = true) {
        itemsIndexed(lines.asReversed(), { _, m -> m.key }) { i, m ->
            val before = lines.getOrNull(lines.size - 2 - i)
            Column(Modifier.fillMaxWidth()) {
                if (before == null || Times.daysAgo(before.time) != Times.daysAgo(m.time)) Pill(Times.day(context, m.time))
                Swiped(answer?.let { { it(m) } }, if (lit == m.key) colors.accent.copy(alpha = 0.25f) else Color.Transparent) {
                    Bubble(ui, key, m, person, before?.author != m.author || before?.mine != m.mine, fold, answer) { to ->
                        val at = lines.indexOfFirst { it.key == to.key }
                        if (at >= 0) scope.launch { list.animateScrollToItem(lines.size - 1 - at); lit = to.key }
                    }
                }
            }
        }
        item("how") { Pill(stringResource(R.string.notice_encrypted), Icons.Default.Lock, how) }
    }
    if (far) SmallFloatingActionButton({ scope.launch { list.scrollToItem(0) } }, Modifier.align(Alignment.BottomEnd).padding(12.dp), androidx.compose.foundation.shape.CircleShape, colors.field, colors.text) {
        Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.to_last))
    }
    }
}

@Composable
private fun Pill(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: (() -> Unit)? = null) {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), Alignment.Center) {
        Row(Modifier.clip(RoundedCornerShape(50)).background(colors.bubbleIn).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 12.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) Icon(icon, null, Modifier.padding(end = 6.dp).size(12.dp), tint = colors.muted)
            Text(text, color = colors.muted, fontSize = 12.sp)
        }
    }
}

/** Dragged to the right a message is answered; the whole line follows the finger, not only the bubble */
@Composable
private fun Swiped(answer: (() -> Unit)?, light: Color, content: @Composable () -> Unit) {
    val touch = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val shift = remember { Animatable(0f) }
    val enough = with(LocalDensity.current) { 56.dp.toPx() }
    val run by rememberUpdatedState(answer)
    Box(Modifier.fillMaxWidth().background(light, corner).then(if (answer == null) Modifier else Modifier.pointerInput(Unit) {
        var pulled = 0f
        fun home() { scope.launch { shift.animateTo(0f) } }
        detectHorizontalDragGestures({ pulled = 0f }, { if (pulled >= enough) run?.invoke(); home() }, ::home) { change, by ->
            val before = pulled
            pulled += by
            if (pulled > 0) change.consume()
            if (before < enough && pulled >= enough) touch.performHapticFeedback(HapticFeedbackType.LongPress)
            scope.launch { shift.snapTo(pulled.coerceIn(0f, enough) + (pulled - enough).coerceAtLeast(0f) * 0.2f) }
        }
    })) {
        if (shift.value > 0) Icon(Icons.AutoMirrored.Filled.Reply, null, Modifier.align(Alignment.CenterStart).padding(start = 8.dp).size(24.dp)
            .graphicsLayer { alpha = (shift.value / enough).coerceAtMost(1f) }, tint = if (shift.value >= enough) colors.accent else colors.muted)
        Box(Modifier.offset { IntOffset(shift.value.roundToInt(), 0) }) { content() }
    }
}

/** Whose message it is: what a quote says of itself is not believed, only what is here */
@Composable
private fun writer(m: Msg?, person: Person?) = when {
    m == null -> stringResource(R.string.quote)
    m.mine -> stringResource(R.string.me)
    else -> m.author ?: person?.name.orEmpty()
}

@Composable
private fun QuoteBox(who: String, text: String, color: Color, modifier: Modifier = Modifier) {
    Row(modifier.clip(RoundedCornerShape(4.dp)).background(color.copy(alpha = 0.13f)).height(IntrinsicSize.Min)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(color))
        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            Text(who, color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(markup(text), color = colors.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun words(m: Msg) = m.file?.let { "📎 " + it.name } ?: LinkQuote.body(m.text).replace('\n', ' ').take(200)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Reactions(ui: Ui, key: String, m: Msg, all: List<LinkQuote.Reaction<Msg>>, enabled: Boolean) {
    if (all.isEmpty()) return
    val mine = all.firstOrNull { it.mine }?.emoji
    FlowRow(Modifier.padding(top = 4.dp), Arrangement.spacedBy(4.dp), Arrangement.spacedBy(4.dp)) {
        for ((emoji, who) in all.groupBy { it.emoji }) {
            val names = who.map { if (it.mine) stringResource(R.string.me) else it.author ?: ui.state.people[key.drop(1)]?.name.orEmpty() }.joinToString()
            Row(Modifier.clip(RoundedCornerShape(50)).background(if (emoji == mine) colors.accent.copy(alpha = 0.35f) else colors.muted.copy(alpha = 0.18f))
                .clickable(enabled) { ui.chat.react(key, m, emoji) }.semantics { contentDescription = "$emoji $names" }.padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(emoji, fontSize = 16.sp, color = colors.text)
                if (who.size > 1 || m.author != null) Text(if (who.size > 2) " ${who.size}" else " $names", fontSize = 12.sp, color = colors.muted, maxLines = 1)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(ui: Ui, key: String, m: Msg, person: Person?, first: Boolean, fold: LinkQuote.Folded<Msg>, answer: ((Msg) -> Unit)?, find: (Msg) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val look = colors.look
    val square = look.shape == BubbleShape.SQUARE
    val group = if (person == null) ui.state.groups[key.drop(1)] else null
    val bar = if (m.mine) colors.accent else colors.muted.copy(alpha = 0.6f)
    val file = m.file
    val ready = file?.blob != null && file.done == null && file.error == null
    val noApp = stringResource(R.string.no_app)
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Files.mime(file?.name.orEmpty()))) { to ->
        val blob = file?.blob
        if (to != null && blob != null) ui.chat.saveFile(blob, to)
    }
    /** Gives a copy to another app. The file may be damaged, the phone full, the app not there */
    fun lend(give: suspend () -> Boolean) {
        scope.launch {
            val problem = try { if (give()) null else noApp } catch (e: CancellationException) { throw e } catch (e: Exception) { Problems.text(context, e.message ?: e.toString()) }
            if (problem != null) Toast.makeText(context, problem, Toast.LENGTH_SHORT).show()
        }
    }
    fun open() { if (ready && file.isImage) ui.go(Screen.Picture(file)) else if (ready) lend { Files.open(context, ui.chat, file) } }
    Box(Modifier.fillMaxWidth().padding(top = if (look.compact) (if (first) 4.dp else 1.dp) else if (first) 8.dp else 3.dp), if (m.mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(Modifier.widthIn(min = 72.dp, max = 310.dp).clip(bubbleShape(look, m.mine, first)).background(if (m.mine) colors.bubbleOut else colors.bubbleIn)
            .drawBehind { // the thin bar of the desktop bubbles, on the side of who writes
                val w = 2.5.dp.toPx()
                if (square) drawRect(bar, Offset(if (m.mine) size.width - w else 0f, 0f), Size(w, size.height))
            }
            .combinedClickable(onLongClick = { menu = true }) { open() }.padding(horizontal = 12.dp, vertical = if (look.compact) 4.dp else 7.dp)) {
            if (!m.mine && m.author != null && first) Text(m.author, color = Palette.avatar(m.author), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            val quote = remember(m.text) { if (file == null) LinkQuote.of(m.text) else null }
            val quoted = fold.quoted[m]
            if (quote != null) QuoteBox(writer(quoted, person), quoted?.let(::words) ?: quote.snippet, if (quoted?.author != null && !quoted.mine) Palette.avatar(quoted.author) else colors.accent,
                Modifier.padding(vertical = 4.dp).then(if (quoted != null) Modifier.combinedClickable(onLongClick = { menu = true }) { find(quoted) } else Modifier))
            if (file != null) FileBox(ui, file) else Text(remember(m.text) { markup(LinkQuote.body(m.text)) }, color = colors.text, fontSize = 15.sp, lineHeight = 20.sp)
            Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                // where it is, in words too: a little clock alone says nothing to who sees it for the first time
                if (m.mine && (m.waiting || m.left)) Text(stringResource(if (m.waiting) R.string.waiting else R.string.on_server) + "  ", color = if (m.waiting) colors.amber else colors.muted, fontSize = 11.sp)
                Text(Times.clock(context, m.time), color = colors.muted, fontSize = 11.sp)
                // nothing in the groups, where nobody says what arrived to whom
                if (m.mine && m.author == null && file?.done == null && file?.error == null) {
                    val receipts by ui.chat.prefs.readReceipts.flow.collectAsState()
                    val read = m.read && receipts
                    if (!m.left || read) Icon(if (read) Icons.Default.DoneAll else if (m.waiting) Icons.Default.Schedule else Icons.Default.Check,
                        stringResource(if (read) R.string.read else if (m.waiting) R.string.waiting else R.string.delivered),
                        Modifier.padding(start = 4.dp).size(if (read) 15.dp else 13.dp), tint = if (read) colors.accent else colors.muted)
                }
            }
            Reactions(ui, key, m, fold.reactions(m), answer != null)
        }
        if (picking) EmojiPicker(ui.chat.prefs, { picking = false }) { picking = false; ui.chat.react(key, m, it) }
        DropdownMenu(menu, { menu = false }, containerColor = colors.field) {
            @Composable fun item(text: Int, run: () -> Unit) = DropdownMenuItem({ Text(stringResource(text)) }, { menu = false; run() })
            if (answer != null && file?.done == null && file?.error == null) {
                Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    for (e in remember { ui.chat.prefs.emoji.take(5) }) Cell(e, 24) { menu = false; ui.chat.react(key, m, e) }
                    IconButton({ menu = false; picking = true }) { Icon(Icons.Default.AddReaction, stringResource(R.string.more_emoji), tint = colors.muted) }
                }
                item(R.string.reply) { answer(m) }
            }
            if (file == null) {
                item(R.string.copy) { copy(context, if (fold.quoted[m] != null) LinkQuote.body(m.text) else m.text) }
                item(R.string.share) { Files.shareText(context, if (fold.quoted[m] != null) LinkQuote.body(m.text) else m.text) }
            } else if (ready) {
                item(R.string.save_as) { saveAs.launch(file.name) }
                item(R.string.share) { lend { Files.share(context, ui.chat, file); true } }
                item(R.string.open_with) { lend { Files.open(context, ui.chat, file) } }
            }
            if (person != null && file?.done == null) {
                if (m.waiting) item(R.string.file_give_up) { ui.chat.deleteMessage(person.id, m, false) }
                if (!m.waiting) item(R.string.delete_me) { ui.chat.deleteMessage(person.id, m, false) }
                if (m.mine && file?.error == null && !m.waiting && !m.left && (person.link == Link.ONLINE || person.link == Link.AWAY || person.letters)) item(R.string.delete_all) { ui.chat.deleteMessage(person.id, m, true) }
            }
            if (group != null) {
                item(R.string.delete_me) { ui.chat.deleteGroupMessage(group.id, m, false) }
                if (m.mine && !group.left) item(R.string.delete_all) { ui.chat.deleteGroupMessage(group.id, m, true) }
            }
        }
    }
}

@Composable
private fun FileBox(ui: Ui, f: FileRef) {
    val context = LocalContext.current
    if (f.isImage && f.blob != null && f.error == null) {
        val picture by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, f.blob) { value = Files.picture(ui.chat, f.blob, 720)?.asImageBitmap() }
        picture?.let { Image(it, f.name, Modifier.padding(bottom = 4.dp).heightIn(max = 320.dp).clip(corner), contentScale = ContentScale.Fit) }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(if (f.isImage) Icons.Default.Image else Icons.AutoMirrored.Filled.InsertDriveFile, null, Modifier.size(22.dp), tint = colors.accent)
        Column(Modifier.padding(start = 8.dp)) {
            Text(f.name, color = colors.text, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val state = when {
                f.error != null -> stringResource(when (f.error) {
                    "too_big" -> R.string.file_err_too_big
                    "busy" -> R.string.file_err_busy
                    "damaged" -> R.string.file_err_damaged
                    Chat.FULL -> R.string.file_err_full
                    "offline" -> R.string.file_err_offline
                    "old_peer" -> R.string.file_err_old_peer
                    else -> R.string.file_err_interrupted
                })
                f.done == null && f.blob == null -> stringResource(R.string.file_missing)
                else -> Formatter.formatShortFileSize(context, f.size)
            }
            Text(state, color = if (f.error != null) colors.danger else colors.muted, fontSize = 12.sp)
        }
    }
    if (f.done != null) LinearProgressIndicator({ if (f.size == 0L) 0f else f.done.toFloat() / f.size }, Modifier.padding(vertical = 6.dp).fillMaxWidth(), color = colors.accent, trackColor = colors.line)
}

@Composable
private fun Composer(ui: Ui, key: String, person: Person?, enabled: Boolean, answering: Msg?, answered: () -> Unit) {
    val context = LocalContext.current
    var text by remember(key) { mutableStateOf(ui.chat.draft(key).text) }
    val givenBack by ui.chat.givenBack.collectAsState()
    LaunchedEffect(givenBack) { text = ui.chat.draft(key).text }
    fun write(now: String) { text = now; ui.chat.draft(key, ui.chat.draft(key).copy(text = now)) }
    fun tooLong() = Toast.makeText(context, context.getString(R.string.too_long, if (key[0] == 'g') Chat.MAX_GROUP_BYTES else Chat.MAX_TEXT), Toast.LENGTH_SHORT).show()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(answering?.key) { if (answering != null) { focus.requestFocus(); keyboard?.show() } }
    fun choose(files: List<Uri>) { if (files.isNotEmpty() && person != null) ui.go(Screen.Send(person.id, files)) }
    var attach by remember { mutableStateOf(false) }
    var typingAt by remember { mutableLongStateOf(0L) }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { choose(it) }
    val documents = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { choose(it) }
    val group = key[0] == 'g'

    fun send() {
        if (text.isBlank()) return
        val whole = ui.chat.compose(key, text, answering?.key)
        if (ui.chat.tooLong(key, whole)) return tooLong()
        val typed = ui.chat.draft(key).copy(text = text)
        answered()
        write("")
        ui.chat.send(key, whole, typed) // last: when it cannot leave, it comes back in the box
        typingAt = 0
    }
    if (answering != null) Row(Modifier.fillMaxWidth().background(colors.chatBg).padding(start = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Filled.Reply, null, Modifier.padding(horizontal = 10.dp).size(22.dp), tint = colors.accent)
        QuoteBox(writer(answering, person), words(answering), colors.accent, Modifier.weight(1f))
        IconButton(answered) { Icon(Icons.Default.Close, stringResource(R.string.cancel), tint = colors.muted) }
    }
    Row(Modifier.fillMaxWidth().background(colors.chatBg).padding(8.dp), verticalAlignment = Alignment.Bottom) {
        Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(colors.panel), verticalAlignment = Alignment.Bottom) {
            if (!group) Box {
                IconButton({ attach = true }) { Icon(Icons.Default.AttachFile, stringResource(R.string.attach), tint = colors.muted) }
                DropdownMenu(attach, { attach = false }, containerColor = colors.field) {
                    DropdownMenuItem({ Text(stringResource(R.string.attach_photo)) }, { attach = false; photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) })
                    DropdownMenuItem({ Text(stringResource(R.string.attach_file)) }, { attach = false; documents.launch(arrayOf("*/*")) })
                }
            } else Spacer(Modifier.width(14.dp))
            BasicTextField(text, {
                if (it.length > Chat.MAX_TEXT && it.length > text.length) return@BasicTextField tooLong() // it could not leave, and the page would stop answering
                write(it)
                val now = System.currentTimeMillis()
                if (person != null && it.isNotEmpty() && now - typingAt > 3000) {
                    typingAt = now
                    ui.chat.typing(person.id, true)
                } else if (person != null && it.isEmpty() && typingAt != 0L) {
                    typingAt = 0
                    ui.chat.typing(person.id, false)
                }
            }, Modifier.weight(1f).focusRequester(focus).heightIn(min = 48.dp).padding(top = 14.dp, bottom = 14.dp, end = 12.dp), enabled, textStyle = TextStyle(colors.text, 16.sp),
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences), maxLines = 6, cursorBrush = SolidColor(colors.accent),
                decorationBox = { inner -> Box { if (text.isEmpty()) Text(stringResource(R.string.type_here), color = colors.muted, fontSize = 16.sp); inner() } })
        }
        FilledIconButton(::send, Modifier.padding(start = 8.dp).size(48.dp), enabled && text.isNotBlank(), colors = IconButtonDefaults.filledIconButtonColors(colors.accent, Color.White, colors.line, colors.muted)) {
            Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.send), Modifier.size(22.dp))
        }
    }
}

fun copy(context: Context, text: String) {
    val clip = ClipData.newPlainText("ScreepT", text)
    clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, R.string.copied, Toast.LENGTH_SHORT).show()
}

@Composable
fun PictureScreen(ui: Ui, file: FileRef) {
    var bad by remember(file.blob) { mutableStateOf(false) }
    val picture by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, file.blob) { value = Files.picture(ui.chat, file.blob!!, 3000)?.asImageBitmap(); bad = value == null }
    var zoom by remember { mutableFloatStateOf(1f) }
    var shift by remember { mutableStateOf(Offset.Zero) }
    val touch = rememberTransformableState { z, pan, _ ->
        zoom = (zoom * z).coerceIn(1f, 8f)
        shift = if (zoom == 1f) Offset.Zero else shift + pan
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        picture?.let { Image(it, file.name, Modifier.fillMaxSize().transformable(touch).graphicsLayer(zoom, zoom, translationX = shift.x, translationY = shift.y), contentScale = ContentScale.Fit) }
        if (bad) Text(stringResource(R.string.picture_bad), Modifier.align(Alignment.Center).padding(24.dp), color = Color.White)
        IconButton(ui::back, Modifier.safeDrawingPadding()) { Icon(Icons.Default.Close, stringResource(R.string.close), tint = Color.White) }
    }
}
