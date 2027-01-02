package com.amdesigndevelopment.screept.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amdesigndevelopment.screept.Files
import com.amdesigndevelopment.screept.Level
import com.amdesigndevelopment.screept.Link
import com.amdesigndevelopment.screept.R
import com.amdesigndevelopment.screept.Ui
import screept.crypter.link.LinkQr
import java.util.Calendar
import java.util.Date

val corner = RoundedCornerShape(6.dp)

@Composable
fun Bar(title: String, back: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().background(colors.panel).heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back != null) IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = colors.text) } else Spacer(Modifier.width(12.dp))
        Text(title, Modifier.weight(1f), color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

/** A thin line that moves while the server is asked for new messages; its place is always there, so that nothing jumps */
@Composable
fun Checking(on: Boolean) = Box(Modifier.fillMaxWidth().height(2.dp).background(colors.panel)) {
    if (on) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = colors.accent, trackColor = colors.panel)
}

/** A page of settings, details, questions: bar on top, the rest scrolls and stays above the keyboard */
@Composable
fun Page(title: String, back: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(colors.panel).safeDrawingPadding()) {
        Bar(title, back)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
fun Primary(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null, onClick: () -> Unit) =
    Button(onClick, modifier.heightIn(min = 48.dp), enabled, corner, contentPadding = PaddingValues(horizontal = 14.dp)) { Label(text, icon, FontWeight.Bold) }

@Composable
fun Secondary(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null, danger: Boolean = false, onClick: () -> Unit) =
    OutlinedButton(onClick, modifier.heightIn(min = 48.dp), enabled, corner, border = androidx.compose.foundation.BorderStroke(1.dp, if (danger) colors.danger else colors.line),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = if (danger) colors.danger else colors.text),
        contentPadding = PaddingValues(horizontal = 14.dp)) { Label(text, icon, FontWeight.Medium) }

@Composable
private fun Label(text: String, icon: ImageVector?, weight: FontWeight) {
    if (icon != null) {
        Icon(icon, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
    }
    Text(text, fontWeight = weight, textAlign = TextAlign.Center)
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) = Text(text, modifier, color = colors.muted, fontSize = 13.sp, lineHeight = 18.sp)

@Composable
fun Body(text: String) = Text(text, color = colors.text, fontSize = 15.sp, lineHeight = 21.sp)

@Composable
fun Heading(text: String) = Text(text, Modifier.padding(top = 8.dp), color = colors.accent, fontWeight = FontWeight.Bold, fontSize = 14.sp)

@Composable
fun Field(label: String, value: String, modifier: Modifier = Modifier, lines: Int = 1, problem: String? = null, keyboard: KeyboardOptions = KeyboardOptions.Default,
          transformation: VisualTransformation = VisualTransformation.None, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = lines == 1, minLines = lines, maxLines = maxOf(lines, 6), shape = corner,
        isError = problem != null, supportingText = problem?.let { { Text(it) } }, keyboardOptions = keyboard, visualTransformation = transformation)

@Composable
fun Toggle(text: String, note: String?, on: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(corner).toggleable(value = on, enabled = enabled, role = Role.Switch, onValueChange = change).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Body(text)
            if (note != null) Hint(note)
        }
        Switch(on, null, enabled = enabled)
    }
}

/** How many settings to show, the same choice wherever it is: it changes only what is seen */
@Composable
fun LevelPicker(ui: Ui, note: Boolean = false): Level {
    val level by ui.chat.prefs.levelShown.collectAsState()
    Column(Modifier.fillMaxWidth()) {
        if (note) Body(stringResource(R.string.level_title))
        Options(level, listOf(Level.BASIC to stringResource(R.string.level_basic), Level.ADVANCED to stringResource(R.string.level_advanced),
            Level.NERD to stringResource(R.string.level_nerd))) { ui.chat.prefs.level = it }
        if (note) Hint(stringResource(when (level) {
            Level.BASIC -> R.string.level_basic_note
            Level.ADVANCED -> R.string.level_advanced_note
            Level.NERD -> R.string.level_nerd_note
        }))
    }
    return level
}

/** A number of one's own, besides the ones proposed: it counts only when the button is pressed */
@Composable
fun OwnNumber(label: String, value: Int, range: IntRange, set: (Int) -> Unit) {
    var text by rememberSaveable(value) { mutableStateOf(value.toString()) }
    val number = text.toIntOrNull()?.takeIf { it in range }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Field(label, text, Modifier.weight(1f), problem = if (number == null) "${range.first}–${range.last}" else null,
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Number)) { text = it.trim() }
        Secondary(stringResource(R.string.save), enabled = number != null && number != value) { number?.let(set) }
    }
}

/** What few people need, folded: as in the dialogs of the desktop */
@Composable
fun Advanced(content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.clip(corner).clickable { open = !open }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null, tint = colors.muted)
            Text(stringResource(R.string.advanced), color = colors.muted, fontSize = 14.sp)
        }
        if (open) content()
    }
}

/** The notices above a list: with big letters on a small phone they would leave it no room, so they scroll in a part of the [room] of both */
@Composable
fun Notices(room: Dp, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.heightIn(max = room * 0.6f).verticalScroll(rememberScrollState()), content = content)

/** A notice above a conversation, with what can be done about it */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Banner(text: String, warn: Boolean = false, vararg actions: Pair<String, () -> Unit>) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp).clip(corner).background(colors.field)
        .border(1.dp, (if (warn) colors.amber else colors.accent).copy(alpha = 0.55f), corner).padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = if (actions.isEmpty()) 10.dp else 2.dp)) {
        Text(text, color = colors.text, fontSize = 13.sp, lineHeight = 18.sp)
        if (actions.isNotEmpty()) FlowRow(Modifier.fillMaxWidth(), Arrangement.End) {
            for ((label, run) in actions) TextButton(run) { Text(label, color = colors.accent, fontWeight = FontWeight.Bold) }
        }
    }
}

/** Rounded square with the first letter, or the picture; a dot says who is online, two heads that it is a group */
@Composable
fun Avatar(name: String, id: String, picture: ByteArray?, size: Dp, link: Link? = null, group: Boolean = false, back: Color = colors.panel) {
    val image = remember(picture) { picture?.let { Files.decode(it, 256)?.asImageBitmap() } }
    Box(Modifier.size(size)) {
        val shape = RoundedCornerShape(size * 0.17f)
        if (image != null) Image(image, null, Modifier.fillMaxSize().clip(shape), contentScale = ContentScale.Crop)
        else Box(Modifier.fillMaxSize().clip(shape).background(Palette.avatar(id)), Alignment.Center) {
            val letter = if (name.isEmpty()) "?" else String(Character.toChars(Character.toUpperCase(name.codePointAt(0))))
            // as large as the square, not as the text of the phone: it would fall out
            val fits = with(LocalDensity.current) { (size * 0.42f).toSp() }
            Text(letter, color = Color.White, fontWeight = FontWeight.Bold, fontSize = fits)
        }
        val mark = Modifier.align(Alignment.BottomEnd).offset(3.dp, 3.dp).size(size * 0.34f).clip(CircleShape).background(back).padding(2.dp)
        if (group) Icon(Icons.Default.Group, null, mark, tint = colors.text)
        else if (link == Link.ONLINE || link == Link.CONNECTING) Box(mark) {
            Box(Modifier.fillMaxSize().clip(CircleShape).background(if (link == Link.ONLINE) colors.green else colors.amber))
        }
    }
}

/** Always black on white with its margin, whatever the theme: it must be read by a camera */
@Composable
fun Qr(text: String, modifier: Modifier = Modifier) {
    val cells = remember(text) { LinkQr.encode(text) }
    val label = "QR"
    Canvas(modifier.aspectRatio(1f).clip(corner).background(Color.White).semantics { contentDescription = label }) {
        val side = size.minDimension / (cells.size + 8)
        for (y in cells.indices) for (x in cells.indices) if (cells[y][x]) {
            // a hair wider, or the edges between two cells show as thin lines
            drawRect(Color.Black, Offset((x + 4) * side, (y + 4) * side), Size(side + 0.6f, side + 0.6f))
        }
    }
}

/** The digits to compare, large and in groups */
@Composable
fun SafetyNumber(number: String) = Text(number, Modifier.fillMaxWidth().clip(corner).background(colors.chatBg).padding(14.dp), color = colors.accent,
    fontFamily = FontFamily.Monospace, fontSize = 18.sp, lineHeight = 28.sp, textAlign = TextAlign.Center)

@Composable
fun Ask(title: String?, text: String, yes: String, danger: Boolean = false, onNo: () -> Unit, more: @Composable () -> Unit = {}, onYes: () -> Unit) = AlertDialog(
    onDismissRequest = onNo, shape = RoundedCornerShape(10.dp), containerColor = colors.panel,
    title = title?.let { { Text(it, fontSize = 18.sp) } }, text = { Column(Modifier.verticalScroll(rememberScrollState())) { Body(text); more() } },
    confirmButton = { TextButton(onYes) { Text(yes, color = if (danger) colors.danger else colors.accent, fontWeight = FontWeight.Bold) } },
    dismissButton = { TextButton(onNo) { Text(stringResource(R.string.cancel), color = colors.muted) } },
)

fun html(text: String): AnnotatedString = AnnotatedString.fromHtml(text)

private fun AnnotatedString.Companion.fromHtml(text: String) = androidx.compose.ui.text.AnnotatedString.Builder().apply {
    // only <b> and <br>, written by us in the strings
    for (part in text.replace("<br>", "\n").split("<b>")) {
        val end = part.indexOf("</b>")
        if (end < 0) append(part) else {
            pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold))
            append(part.substring(0, end))
            pop()
            append(part.substring(end + 4))
        }
    }
}.toAnnotatedString()

object Times {
    fun clock(context: Context, time: Long): String = DateFormat.getTimeFormat(context).format(Date(time))

    private fun date(context: Context, time: Long): String = DateFormat.getDateFormat(context).format(Date(time))

    fun daysAgo(time: Long): Int {
        fun day(t: Long) = Calendar.getInstance().run { timeInMillis = t; set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0); timeInMillis }
        return Math.round((day(System.currentTimeMillis()) - day(time)) / 86_400_000.0).toInt()
    }

    fun day(context: Context, time: Long): String = when (daysAgo(time)) {
        0 -> context.getString(R.string.today)
        1 -> context.getString(R.string.yesterday)
        else -> date(context, time)
    }

    fun brief(context: Context, time: Long): String = if (time == 0L) "" else if (daysAgo(time) == 0) clock(context, time) else day(context, time)

    fun long(context: Context, time: Long): String = when (daysAgo(time)) {
        0 -> context.getString(R.string.when_today, clock(context, time))
        1 -> context.getString(R.string.when_yesterday, clock(context, time))
        else -> context.getString(R.string.when_date, date(context, time), clock(context, time))
    }
}

@Composable
fun stateText(link: Link, lastSeen: Long): String = when {
    link == Link.ONLINE -> stringResource(R.string.online)
    lastSeen > 0 -> stringResource(R.string.last_seen, Times.long(LocalContext.current, lastSeen))
    link == Link.AWAY -> stringResource(R.string.behind)
    link == Link.CONNECTING -> stringResource(R.string.connecting)
    else -> stringResource(R.string.offline)
}
