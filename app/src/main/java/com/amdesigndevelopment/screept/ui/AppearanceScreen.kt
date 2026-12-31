package com.amdesigndevelopment.screept.ui

import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amdesigndevelopment.screept.*
import com.amdesigndevelopment.screept.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Asks the keyboard not to learn from what is written here (a keyboard that wants to can still do it: Android only asks) */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun Quiet(content: @Composable () -> Unit) = InterceptPlatformTextInput({ request, next ->
    next.startInputMethod(PlatformTextInputMethodRequest { info ->
        request.createInputConnection(info).also { info.imeOptions = info.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING }
    })
}, content)

/** Drawn once behind the messages, which scroll above it */
@Composable
fun ChatBackdrop(modifier: Modifier = Modifier) {
    val p = colors
    val look = p.look
    val context = LocalContext.current
    val picture by produceState<ImageBitmap?>(null, look.picture, look.backdrop) {
        value = if (look.backdrop == Backdrop.PICTURE) withContext(Dispatchers.IO) { Files.wallpaper(context)?.asImageBitmap() } else null
    }
    Box(modifier.clipToBounds().background(p.chatBg)) {
        picture?.let {
            Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(p.chatBg.copy(alpha = look.dimPercent / 100f)))
        }
        val ink = Palette.mix(p.chatBg, p.accent, if (p.dark) 0.20f else 0.24f)
        when (look.backdrop) {
            Backdrop.GRADIENT -> Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Palette.mix(p.chatBg, p.accent, 0.30f), p.chatBg, Palette.mix(p.chatBg, p.accent, 0.12f)))))
            Backdrop.DOTS -> Box(Modifier.fillMaxSize().drawWithCache { onDrawBehind { grid(26.dp.toPx()) { at, _ -> drawCircle(ink, 1.4.dp.toPx(), at) } } })
            Backdrop.STRINGS -> Box(Modifier.fillMaxSize().drawWithCache { onDrawBehind { strings(ink) } })
            Backdrop.PAWS -> Box(Modifier.fillMaxSize().drawWithCache { onDrawBehind { grid(74.dp.toPx()) { at, n -> paw(ink, at, 8.dp.toPx(), if (n % 2 == 0) -22f else 18f) } } })
            else -> {}
        }
    }
}

private inline fun DrawScope.grid(step: Float, draw: (Offset, Int) -> Unit) {
    var row = 0
    var y = step / 2
    while (y < size.height + step) {
        var x = if (row % 2 == 0) step / 2 else step
        while (x < size.width + step) { draw(Offset(x, y), row); x += step }
        y += step
        row++
    }
}

/** Six strings, each a little thinner, and the frets */
private fun DrawScope.strings(ink: Color) {
    val gap = size.width / 6
    for (s in 0 until 6) drawLine(ink, Offset(gap * (s + 0.5f), 0f), Offset(gap * (s + 0.5f), size.height), (3.2f - s * 0.45f).dp.toPx())
    var y = 0f
    var fret = 132.dp.toPx()
    while (y < size.height) {
        y += fret
        fret *= 0.944f // the ratio of a real neck: every fret is a semitone
        if (fret < 40.dp.toPx()) fret = 40.dp.toPx()
        drawLine(ink.copy(alpha = 0.5f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
    }
}

private fun DrawScope.paw(ink: Color, at: Offset, r: Float, turn: Float) = rotate(turn, at) {
    drawOval(ink, Offset(at.x - r * 0.85f, at.y - r * 0.2f), Size(r * 1.7f, r * 1.35f))
    for ((dx, dy) in listOf(-1.05f to -0.35f, -0.4f to -0.95f, 0.4f to -0.95f, 1.05f to -0.35f)) {
        drawOval(ink, Offset(at.x + dx * r - r * 0.27f, at.y + dy * r - r * 0.38f), Size(r * 0.54f, r * 0.76f))
    }
}

fun bubbleShape(look: Look, mine: Boolean, first: Boolean) = when (look.shape) {
    BubbleShape.SQUARE -> RoundedCornerShape(6.dp)
    BubbleShape.ROUND -> RoundedCornerShape(18.dp)
    BubbleShape.TAIL -> RoundedCornerShape(if (first && !mine) 4.dp else 18.dp, if (first && mine) 4.dp else 18.dp, 18.dp, 18.dp)
}

private val inks = listOf(0xFF2FB5A8, 0xFF3D8BFD, 0xFF6C7BF2, 0xFF9B6DF0, 0xFFD65DB1, 0xFFE5576B, 0xFFE8743B, 0xFFE0A53C, 0xFF7DAF54, 0xFF3FAE6A, 0xFF5C8D99, 0xFF9AA0A8).map { it.toInt() }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Inks(title: Int, chosen: Int, choose: (Int) -> Unit) {
    Body(stringResource(title))
    val automatic = stringResource(R.string.look_automatic)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (ink in listOf(0) + inks) {
            val on = ink == chosen
            val name = if (ink == 0) automatic else "#%06X".format(ink and 0xFFFFFF)
            Box(Modifier.size(44.dp).clip(CircleShape).selectable(on, role = Role.RadioButton) { choose(ink) }.semantics { contentDescription = name }.padding(4.dp)
                .border(2.dp, if (on) colors.text else Color.Transparent, CircleShape).padding(4.dp).clip(CircleShape)
                .background(if (ink == 0) colors.field else Color(ink)), Alignment.Center) {
                if (ink == 0) Text("A", color = colors.text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                else if (on) Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = Color.White)
            }
        }
    }
}

/** A few alternatives, all visible */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> Options(chosen: T, all: List<Pair<T, String>>, choose: (T) -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((value, label) in all) FilterChip(value == chosen, { choose(value) }, { Text(label) }, shape = RoundedCornerShape(50))
    }

@Composable
private fun Percent(title: String, value: Int, range: IntRange, step: Int, change: (Int) -> Unit) {
    Body("$title: $value%")
    Slider(value.toFloat(), { change((it / step).roundToInt() * step) }, valueRange = range.first.toFloat()..range.last.toFloat(), steps = (range.last - range.first) / step - 1)
}

@Composable
fun AppearanceScreen(ui: Ui) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = ui.chat.prefs
    val look by prefs.lookFlow.collectAsState()
    val bad = stringResource(R.string.profile_bad)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { Files.setWallpaper(context, uri) }
            if (ok) prefs.look = prefs.look.copy(backdrop = Backdrop.PICTURE, picture = System.currentTimeMillis())
            else Toast.makeText(context, bad, Toast.LENGTH_SHORT).show()
        }
    }
    fun choosePicture() = pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    Column(Modifier.fillMaxSize().background(colors.panel).safeDrawingPadding()) {
        Bar(stringResource(R.string.look_title), ui::back)
        Preview(190.dp) // stays in sight while everything below is tried
        Scrolling(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Heading(stringResource(R.string.look_theme))
            Options(look.mode, listOf(Mode.SYSTEM to stringResource(R.string.look_system), Mode.LIGHT to stringResource(R.string.look_light),
                Mode.DARK to stringResource(R.string.look_dark), Mode.BLACK to stringResource(R.string.look_black))) { prefs.look = look.copy(mode = it) }
            Heading(stringResource(R.string.look_colours))
            Inks(R.string.look_accent, look.accent) { prefs.look = look.copy(accent = it) }
            Inks(R.string.look_bubble, look.bubble) { prefs.look = look.copy(bubble = it) }
            Inks(R.string.look_tint, look.tint) { prefs.look = look.copy(tint = it) }
            Heading(stringResource(R.string.look_backdrop))
            Options(look.backdrop, listOf(Backdrop.PLAIN to stringResource(R.string.look_plain), Backdrop.GRADIENT to stringResource(R.string.look_gradient),
                Backdrop.DOTS to stringResource(R.string.look_dots), Backdrop.STRINGS to stringResource(R.string.look_strings),
                Backdrop.PAWS to stringResource(R.string.look_paws), Backdrop.PICTURE to stringResource(R.string.look_picture))) {
                if (it == Backdrop.PICTURE) choosePicture() else {
                    Files.dropWallpaper(context)
                    prefs.look = look.copy(backdrop = it)
                }
            }
            if (look.backdrop == Backdrop.PICTURE) {
                Percent(stringResource(R.string.look_dim), look.dimPercent, 0..90, 5) { prefs.look = look.copy(dimPercent = it) }
                Hint(stringResource(R.string.look_picture_note))
            }
            Heading(stringResource(R.string.look_messages))
            Options(look.shape, listOf(BubbleShape.SQUARE to stringResource(R.string.look_square), BubbleShape.ROUND to stringResource(R.string.look_round),
                BubbleShape.TAIL to stringResource(R.string.look_tail))) { prefs.look = look.copy(shape = it) }
            Percent(stringResource(R.string.look_text), look.textPercent, 80..150, 5) { prefs.look = look.copy(textPercent = it) }
            Toggle(stringResource(R.string.look_compact), null, look.compact) { prefs.look = look.copy(compact = it) }
            Secondary(stringResource(R.string.look_reset), Modifier.fillMaxWidth()) { Files.dropWallpaper(context); prefs.look = Look() }
        }
    }
}

@Composable
private fun Preview(height: Dp) {
    val look = colors.look
    Box(Modifier.fillMaxWidth().height(height).padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, colors.line, RoundedCornerShape(12.dp))) {
        ChatBackdrop(Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().padding(12.dp), Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
            for ((mine, text) in listOf(false to R.string.look_sample_in, true to R.string.look_sample_out)) Box(Modifier.fillMaxWidth(), if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
                Text(stringResource(text), Modifier.clip(bubbleShape(look, mine, true)).background(if (mine) colors.bubbleOut else colors.bubbleIn).padding(horizontal = 12.dp, vertical = 7.dp),
                    color = colors.text, fontSize = 15.sp)
            }
        }
    }
}
