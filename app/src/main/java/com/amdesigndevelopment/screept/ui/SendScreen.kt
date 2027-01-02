package com.amdesigndevelopment.screept.ui

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.text.format.DateUtils
import android.text.format.Formatter
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke as Line
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.amdesigndevelopment.screept.*
import com.amdesigndevelopment.screept.R
import com.amdesigndevelopment.screept.VideoMaker.useIt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import screept.crypter.link.LinkFiles
import screept.crypter.link.server.LinkServerClient
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private enum class Tool { NONE, CUT, COLOURS, DRAW, TRIM }

/** Never sent at the first touch: what, to whom, how big, and with what changes */
@Composable
fun SendScreen(ui: Ui, id: String, uris: List<Uri>, text: String?) {
    val context = LocalContext.current
    val chat = ui.chat
    val prefs = chat.prefs
    val person = ui.state.people[id] ?: return ui.home()
    var files by rememberSaveable { mutableStateOf(ArrayList(uris)) }
    var edits by rememberSaveable { mutableStateOf(ArrayList(uris.map { Edit() })) }
    var at by rememberSaveable { mutableIntStateOf(0) }
    var tool by rememberSaveable { mutableStateOf(Tool.NONE) }
    var clean by rememberSaveable { mutableStateOf(prefs.cleanPhotos.on) }
    var side by rememberSaveable { mutableIntStateOf(prefs.photoSide.value) }
    var quality by rememberSaveable { mutableIntStateOf(prefs.photoQuality.value) }
    var videoSide by rememberSaveable { mutableIntStateOf(prefs.videoSide.value) }
    var started by rememberSaveable { mutableStateOf(false) }
    var words by rememberSaveable { mutableStateOf(text) }
    val preparing by chat.preparing.collectAsState()
    LaunchedEffect(started, preparing) {
        val p = preparing
        if (started && p != null && p.over) {
            started = false
            chat.preparing.value = null
            if (p.failed.isEmpty()) return@LaunchedEffect ui.replaceTop(Screen.Talk("c$id"))
            // what did not leave stays here, to change something and try again
            val left = files.indices.filter { files[it] in p.failed }
            edits = ArrayList(left.map { edits[it] }); files = ArrayList(left.map { files[it] }); at = 0
        }
    }
    if (files.isEmpty()) return ui.replaceTop(Screen.Talk("c$id"))
    BackHandler(tool != Tool.NONE) { tool = Tool.NONE }
    val uri = files[at]
    val edit = edits[at]
    fun change(e: Edit) { edits = ArrayList(edits).also { it[at] = e } }

    val name = remember(uri) { chat.nameOf(uri) }
    val kind = remember(uri) { Media.kind(context, uri, name) }
    val kinds = remember(files) { files.map { Media.kind(context, it, chat.nameOf(it)) } }
    val bytes = remember(uri) { chat.sizeOf(uri) }
    val info by produceState<VideoInfo?>(null, uri) { value = if (kind == Media.Kind.VIDEO) withContext(Dispatchers.IO) { VideoMaker.info(context, uri, bytes) } else null }
    val base by produceState<Bitmap?>(null, uri, if (kind == Media.Kind.VIDEO) edit.from else 0L) {
        value = withContext(Dispatchers.IO) { if (kind == Media.Kind.PHOTO) chat.peek(uri) else if (kind == Media.Kind.VIDEO) frame(context, uri, edit.from) else null }
    }
    val sizes = remember { mutableStateMapOf<Uri, Long>() }
    LaunchedEffect(uri, edit, side, quality, videoSide, clean, info) {
        if (kind == Media.Kind.PHOTO) {
            sizes.remove(uri)
            delay(350) // still moving a slider
            chat.trial(uri, edit, side, quality, clean)?.let { sizes[uri] = it }
        } else sizes[uri] = info?.let { estimate(it, edit, videoSide) } ?: bytes
    }

    Column(Modifier.fillMaxSize().background(colors.panel).safeDrawingPadding()) {
        Bar(stringResource(R.string.send_files_to, person.name), { if (tool != Tool.NONE) tool = Tool.NONE else ui.back() })
        Stage(kind, base, info, edit, tool, name, bytes, uri, Modifier.weight(1f).fillMaxWidth().background(colors.chatBg), ::change)
        if (tool != Tool.NONE) ToolBar(tool, edit, info, base, uri, ::change) { tool = Tool.NONE }
        else Column(Modifier.fillMaxWidth().heightIn(max = min(340f, LocalConfiguration.current.screenHeightDp * 0.42f).dp).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp)) {
            if (files.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 6.dp), Arrangement.spacedBy(6.dp)) {
                files.forEachIndexed { i, u ->
                    Box {
                        Thumb(chat, u, kinds[i], Modifier.size(56.dp).clip(corner).border(2.dp, if (i == at) colors.accent else colors.line, corner).clickable { at = i })
                        Icon(Icons.Default.Close, stringResource(R.string.delete), Modifier.align(Alignment.TopEnd).size(20.dp).clip(CircleShape).background(colors.panel).clickable {
                            files = ArrayList(files).also { it.removeAt(i) }; edits = ArrayList(edits).also { it.removeAt(i) }
                            at = (if (i < at) at - 1 else at).coerceIn(0, max(0, files.lastIndex))
                        }, tint = colors.text)
                    }
                }
            }
            if (kind != Media.Kind.OTHER && base != null) Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                if (kind == Media.Kind.VIDEO) Act(Icons.Default.ContentCut, R.string.edit_trim) { tool = Tool.TRIM }
                Act(Icons.Default.Crop, R.string.edit_cut) { tool = Tool.CUT }
                Act(Icons.AutoMirrored.Filled.RotateRight, R.string.edit_turn) { change(edit.turned()) }
                Act(Icons.Default.Flip, R.string.edit_flip) { change(edit.flipped()) }
                Act(Icons.Default.Tune, R.string.edit_colours) { tool = Tool.COLOURS }
                if (kind == Media.Kind.PHOTO) Act(Icons.Default.Brush, R.string.edit_draw) { tool = Tool.DRAW }
                else Act(if (edit.mute) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, R.string.edit_sound) { change(edit.copy(mute = !edit.mute)) }
                if (edit != Edit()) Act(Icons.Default.Restore, R.string.edit_reset) { change(Edit()) }
            }
            if (Media.Kind.PHOTO in kinds && kind != Media.Kind.VIDEO) {
                Heading(stringResource(R.string.photo_size))
                Chips(Media.SIDES, side, { if (it == 0) stringResource(R.string.size_original) else stringResource(listOf(R.string.size_large, R.string.size_medium, R.string.size_small)[Media.SIDES.indexOf(it) - 1]) }) { side = it }
                if (prefs.levelShown.collectAsState().value >= Level.ADVANCED) {
                    Heading(stringResource(R.string.photo_quality))
                    Chips(Media.QUALITIES, quality, { if (it == 0) stringResource(R.string.size_original) else "$it%" }) { quality = it }
                }
            }
            info?.let { i ->
                Heading(stringResource(R.string.video_size))
                // one that does not fit is made smaller from the start, and the sizes that are too much are not there to be chosen
                val fits = VideoMaker.fit(i, edit, videoSide, LinkFiles.MAX_FILE_BYTES)
                Chips(VideoMaker.SIDES.filter { it < max(i.width, i.height) && (it == fits || VideoMaker.estimate(i, edit, it) <= LinkFiles.MAX_FILE_BYTES) }, fits.takeIf { it < max(i.width, i.height) } ?: 0,
                    { if (it == 0) stringResource(R.string.size_original) else "${it * 9 / 16 / 2 * 2}p" }) { videoSide = it }
            }
            val now = sizes[uri]
            val made = kind == Media.Kind.PHOTO || info != null
            val big = made && (now ?: 0) > LinkFiles.MAX_FILE_BYTES
            Text((if (bytes > 0) Formatter.formatShortFileSize(context, bytes) else "") + if (made) "  →  " + (now?.let { (if (kind == Media.Kind.VIDEO) "≈ " else "") + Formatter.formatShortFileSize(context, it) } ?: "…") else "",
                Modifier.padding(top = 6.dp), color = if (big) colors.amber else colors.text, fontSize = 14.sp)
            if (big) Hint(stringResource(R.string.video_too_big))
            if (kinds.any { it != Media.Kind.OTHER }) Toggle(stringResource(R.string.clean_photos), stringResource(R.string.clean_photos_note), clean) { clean = it }
            Traffic(ui, person, files.sumOf { sizes[it] ?: chat.sizeOf(it) }) {
                // the ones not opened yet count too, for what they will be
                LaunchedEffect(files, side, quality, videoSide, clean) {
                    for ((i, u) in files.withIndex()) if (i != at) when (kinds[i]) {
                        Media.Kind.PHOTO -> chat.trial(u, edits[i], side, quality, clean)?.let { sizes[u] = it }
                        Media.Kind.VIDEO -> withContext(Dispatchers.IO) { VideoMaker.info(context, u, chat.sizeOf(u)) }?.let { sizes[u] = estimate(it, edits[i], videoSide) }
                        else -> {}
                    }
                }
            }
            if (chat.transport == Transport.MOBILE) Hint(stringResource(R.string.send_files_mobile))
        }
        if (tool == Tool.NONE) Primary(stringResource(R.string.send) + if (files.size > 1) " (${files.size})" else "", Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), icon = Icons.AutoMirrored.Filled.Send) {
            if (Media.Kind.PHOTO in kinds) { prefs.photoSide.value = side; prefs.photoQuality.value = quality }
            if (info != null && bytes <= LinkFiles.MAX_FILE_BYTES) prefs.videoSide.value = videoSide // not the one a big video needed
            if (!started) started = chat.sendFiles(id, files.mapIndexed { i, u -> Outgoing(u, kinds[i], edits[i]) }, side, quality, videoSide, clean)
            if (started) words?.let { ui.chat.draft("c$id", ui.chat.draft("c$id").plus(it)); words = null }
        }
    }
    preparing?.takeIf { !it.over }?.let { p ->
        AlertDialog({}, { TextButton({ chat.stopPreparing() }) { Text(stringResource(R.string.cancel)) } }, containerColor = colors.panel,
            title = { Text(stringResource(R.string.preparing, p.index + 1, p.total), fontSize = 18.sp) },
            text = { LinearProgressIndicator({ p.done }, Modifier.fillMaxWidth(), color = colors.accent, trackColor = colors.line) })
    }
}

private fun estimate(i: VideoInfo, e: Edit, side: Int) = VideoMaker.estimate(i, e, VideoMaker.fit(i, e, side, LinkFiles.MAX_FILE_BYTES))

private fun frame(context: android.content.Context, uri: Uri, millis: Long): Bitmap? = try {
    MediaMetadataRetriever().useIt { r ->
        r.setDataSource(context, uri)
        r.getFrameAtTime(millis * 1000, MediaMetadataRetriever.OPTION_CLOSEST)?.let { b ->
            val scale = 1280f / max(b.width, b.height)
            if (scale >= 1) b else Bitmap.createScaledBitmap(b, max(1, (b.width * scale).toInt()), max(1, (b.height * scale).toInt()), true)
        }?.let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }
    }
} catch (e: Exception) { null } catch (e: OutOfMemoryError) { null }

@Composable
private fun Traffic(ui: Ui, person: Person, size: Long, measure: @Composable () -> Unit) {
    val note by ui.chat.prefs.trafficNote.flow.collectAsState()
    val traffic by produceState<LinkServerClient.Traffic?>(null, person.id) { if (note) value = ui.chat.traffic(person.id) }
    traffic?.let { t ->
        measure()
        val after = t.percent(size)
        Hint(stringResource(R.string.traffic_send, t.percent(0), after))
        LinearProgressIndicator({ (after / 100f).coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = if (after > 100) colors.amber else colors.accent, trackColor = colors.line)
        if (after > 100) Text(stringResource(R.string.traffic_over), color = colors.amber, fontSize = 14.sp)
        Toggle(stringResource(R.string.traffic_note), stringResource(R.string.traffic_where), note) { ui.chat.prefs.trafficNote.on = it }
    }
}

@Composable
private fun Act(icon: ImageVector, text: Int, click: () -> Unit) = IconButton(click) { Icon(icon, stringResource(text), tint = colors.text) }

/** For who listens to the screen: a colour has no words */
private fun Modifier.named(name: String, chosen: Boolean) = semantics { contentDescription = name; selected = chosen }

@Composable
private fun <T> Chips(all: List<T>, chosen: T, name: @Composable (T) -> String, choose: (T) -> Unit) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { for (v in all) FilterChip(v == chosen, { choose(v) }, { Text(name(v)) }) }

@Composable
private fun Thumb(chat: Chat, uri: Uri, kind: Media.Kind, modifier: Modifier) {
    val context = LocalContext.current
    val picture by produceState<Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) { if (kind == Media.Kind.PHOTO) chat.peek(uri, 160) else if (kind == Media.Kind.VIDEO) frame(context, uri, 0) else null }
    }
    Box(modifier, Alignment.Center) {
        picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Icon(Icons.AutoMirrored.Filled.InsertDriveFile, null, tint = colors.muted)
        if (kind == Media.Kind.VIDEO) Icon(Icons.Default.PlayArrow, null, tint = Color.White)
    }
}

// ------------------------------------------------------------------------------------------------ the picture

private val INK = listOf(Color.White to R.string.ink_white, Color.Black to R.string.ink_black, Color(0xFFE53935) to R.string.ink_red, Color(0xFFFFB300) to R.string.ink_yellow,
    Color(0xFF43A047) to R.string.ink_green, Color(0xFF1E88E5) to R.string.ink_blue, Color(0xFFD81B60) to R.string.ink_pink)
private var ink by mutableStateOf(INK[2].first)
private var thick by mutableFloatStateOf(0.008f)

@Composable
private fun Stage(kind: Media.Kind, base: Bitmap?, info: VideoInfo?, edit: Edit, tool: Tool, name: String, bytes: Long, uri: Uri, modifier: Modifier, change: (Edit) -> Unit) {
    val context = LocalContext.current
    var playing by remember { mutableStateOf(false) }
    if (base == null) return Column(modifier, Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(if (kind == Media.Kind.OTHER) Icons.AutoMirrored.Filled.InsertDriveFile else Icons.Default.Image, null, Modifier.size(56.dp), tint = colors.muted)
        Body(name)
        if (bytes > 0) Hint(Formatter.formatShortFileSize(context, bytes))
    }
    val shown = if (tool == Tool.CUT) edit.copy(area = Area()) else edit
    val picture by produceState<Bitmap?>(null, base, shown) { value = withContext(Dispatchers.Default) { Media.draw(base, shown, 1280) } }
    val latest by rememberUpdatedState(edit)
    var line by remember { mutableStateOf<List<Offset>>(emptyList()) }
    BoxWithConstraints(modifier.padding(10.dp), Alignment.Center) {
        val p = picture ?: return@BoxWithConstraints
        val scale = min(constraints.maxWidth / p.width.toFloat(), constraints.maxHeight / p.height.toFloat())
        val w = p.width * scale
        val h = p.height * scale
        val near = with(LocalDensity.current) { 36.dp.toPx() }
        val gesture = when (tool) {
            Tool.CUT -> Modifier.pointerInput(uri, w, h) {
                var grip = Grip.ALL
                detectDragGestures({ grip = Grip.at(it, latest.seenArea, size.width, size.height, near) }) { c, by ->
                    c.consume()
                    change(latest.withSeenArea(grip.move(latest.seenArea, by.x / size.width, by.y / size.height, ratio?.let { r -> r * size.height / size.width })))
                }
            }
            Tool.DRAW -> Modifier.pointerInput(uri, w, h) {
                awaitEachGesture {
                    val first = awaitFirstDown()
                    first.consume()
                    line = listOf(first.position)
                    drag(first.id) { c -> c.consume(); if ((c.position - line.last()).getDistance() > 3) line = line + c.position }
                    val a = latest.seenArea
                    val points = line.flatMap { latest.original(a.left + it.x / size.width * a.width, a.top + it.y / size.height * a.height).toList() }
                    // the width is a part of the whole picture, and here only a part of it may be on the screen
                    val part = max(size.width.toFloat(), size.height.toFloat()) / max(size.width / a.width, size.height / a.height)
                    change(latest.copy(strokes = latest.strokes + Stroke(ink.toArgb(), thick * part, points)))
                    line = emptyList()
                }
            }
            else -> Modifier
        }
        Canvas(Modifier.size(with(LocalDensity.current) { w.toDp() }, with(LocalDensity.current) { h.toDp() }).then(if (tool == Tool.NONE) Modifier else Modifier.systemGestureExclusion()).then(gesture)) {
            drawImage(p.asImageBitmap(), dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.toInt(), size.height.toInt()))
            if (tool == Tool.CUT) frameOf(edit.seenArea)
            if (line.isNotEmpty()) drawIntoCanvas {
                val s = Stroke(ink.toArgb(), thick, line.flatMap { o -> listOf(o.x / size.width, o.y / size.height) })
                it.nativeCanvas.drawPath(Media.path(s, size.width, size.height), Media.pen(s, max(size.width, size.height)))
            }
        }
        if (info != null && tool != Tool.CUT) FilledIconButton({ playing = true }, Modifier.size(56.dp), colors = IconButtonDefaults.filledIconButtonColors(Color.Black.copy(alpha = 0.5f), Color.White)) {
            Icon(Icons.Default.PlayArrow, stringResource(R.string.play), Modifier.size(32.dp))
        }
    }
    if (playing) Player(uri, edit) { playing = false }
}

/** The part that will leave, as it was filmed: the cut and the colours are in the picture behind */
@Composable
private fun Player(uri: Uri, edit: Edit, close: () -> Unit) = Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
    var view by remember { mutableStateOf<VideoView?>(null) }
    LaunchedEffect(view) {
        val v = view ?: return@LaunchedEffect
        while (true) {
            delay(60)
            if (edit.to > 0 && v.currentPosition >= edit.to) close()
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black).clickable(onClick = close), Alignment.Center) {
        AndroidView({ c ->
            VideoView(c).apply {
                setOnPreparedListener { if (edit.mute) it.setVolume(0f, 0f); seekTo(edit.from.toInt()); start() }
                setOnCompletionListener { close() }
                setOnErrorListener { _, _, _ -> close(); true }
                setVideoURI(uri)
                view = this
            }
        }, onRelease = { it.stopPlayback() })
    }
}

private fun DrawScope.frameOf(a: Area) {
    val r = Rect(a.left * size.width, a.top * size.height, a.right * size.width, a.bottom * size.height)
    val dark = Color.Black.copy(alpha = 0.55f)
    drawRect(dark, Offset.Zero, Size(size.width, r.top))
    drawRect(dark, Offset(0f, r.bottom), Size(size.width, size.height - r.bottom))
    drawRect(dark, Offset(0f, r.top), Size(r.left, r.height))
    drawRect(dark, Offset(r.right, r.top), Size(size.width - r.right, r.height))
    drawRect(Color.White, r.topLeft, r.size, style = Line(1.5.dp.toPx()))
    for (i in 1..2) {
        val x = r.left + r.width * i / 3
        val y = r.top + r.height * i / 3
        drawLine(Color.White.copy(alpha = 0.5f), Offset(x, r.top), Offset(x, r.bottom))
        drawLine(Color.White.copy(alpha = 0.5f), Offset(r.left, y), Offset(r.right, y))
    }
    for (o in listOf(r.topLeft, r.topRight, r.bottomLeft, r.bottomRight)) drawCircle(Color.White, 7.dp.toPx(), o)
}

/** Width divided by height of what is cut; null = free */
private var ratio by mutableStateOf<Float?>(null)

/** What of the frame is held by the finger: -1, 0 or 1 for each direction; both 0 = all of it */
internal class Grip(private val x: Int, private val y: Int) {
    /** @param shape width divided by height, in parts of the picture */
    fun move(a: Area, dx: Float, dy: Float, shape: Float?): Area {
        if (x == 0 && y == 0) {
            val mx = dx.coerceIn(-a.left, 1 - a.right)
            val my = dy.coerceIn(-a.top, 1 - a.bottom)
            return Area(a.left + mx, a.top + my, a.right + mx, a.bottom + my)
        }
        val l = if (x < 0) (a.left + dx).coerceIn(0f, a.right - LEAST) else a.left
        val r = if (x > 0) (a.right + dx).coerceIn(a.left + LEAST, 1f) else a.right
        val t = if (y < 0) (a.top + dy).coerceIn(0f, a.bottom - LEAST) else a.top
        val b = if (y > 0) (a.bottom + dy).coerceIn(a.top + LEAST, 1f) else a.bottom
        return if (shape == null) Area(l, t, r, b) else shaped(Area(l, t, r, b), shape, x, y)
    }

    companion object {
        const val LEAST = 0.06f
        val ALL = Grip(0, 0)

        fun at(p: Offset, a: Area, w: Int, h: Int, near: Float): Grip {
            fun side(v: Float, low: Float, high: Float) = if (abs(v - low) <= min(near, (high - low) / 3 + near / 3) && abs(v - low) <= abs(v - high)) -1 else if (abs(v - high) <= min(near, (high - low) / 3 + near / 3)) 1 else 0
            return Grip(side(p.x, a.left * w, a.right * w), side(p.y, a.top * h, a.bottom * h))
        }

        /** The same frame with the wanted shape, inside the picture; the side that is not held stays where it is */
        fun shaped(a: Area, shape: Float, x: Int = 0, y: Int = 0): Area {
            var w = a.width
            var h = w / shape
            if (y != 0 && x == 0 || h > a.height && x == 0) { h = a.height; w = h * shape }
            val roomW = if (x < 0) a.right else if (x > 0) 1 - a.left else 1f
            val roomH = if (y < 0) a.bottom else if (y > 0) 1 - a.top else 1f
            val fit = min(1f, min(roomW / w, roomH / h))
            w *= fit; h *= fit
            val l = if (x < 0) a.right - w else if (x > 0) a.left else ((a.left + a.right - w) / 2).coerceIn(0f, 1 - w)
            val t = if (y < 0) a.bottom - h else if (y > 0) a.top else ((a.top + a.bottom - h) / 2).coerceIn(0f, 1 - h)
            return Area(l, t, l + w, t + h)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolBar(tool: Tool, edit: Edit, info: VideoInfo?, base: Bitmap?, uri: Uri, change: (Edit) -> Unit, done: () -> Unit) {
    val before = remember { edit }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
        when (tool) {
            Tool.CUT -> if (base != null) {
                val shape = (if (edit.turns % 2 == 1) base.height / base.width.toFloat() else base.width / base.height.toFloat())
                Chips(listOf(null, 1f, 4 / 3f, 3 / 4f, 16 / 9f, 9 / 16f), ratio, { r ->
                    when (r) { null -> stringResource(R.string.cut_free); 1f -> "1:1"; 4 / 3f -> "4:3"; 3 / 4f -> "3:4"; 16 / 9f -> "16:9"; else -> "9:16" }
                }) { r ->
                    ratio = r
                    if (r != null) change(edit.withSeenArea(Grip.shaped(Area(), r / shape)))
                }
            }
            Tool.COLOURS -> {
                @Composable fun slider(text: Int, value: Float, set: (Float) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(text), Modifier.width(96.dp), color = colors.text, fontSize = 14.sp)
                    Slider(value, { set(if (abs(it) < 0.04f) 0f else it) }, Modifier.weight(1f), valueRange = -1f..1f)
                }
                slider(R.string.colour_light, edit.light) { change(edit.copy(light = it)) }
                slider(R.string.colour_contrast, edit.contrast) { change(edit.copy(contrast = it)) }
                slider(R.string.colour_colour, edit.colour) { change(edit.copy(colour = it)) }
            }
            Tool.DRAW -> FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(4.dp)) {
                for ((c, name) in INK) Box(Modifier.size(34.dp).clip(CircleShape).background(c).border(if (c == ink) 4.dp else 1.dp, if (c == ink) colors.accent else colors.muted, CircleShape).named(stringResource(name), c == ink).clickable { ink = c })
                listOf(0.004f, 0.008f, 0.02f, 0.05f).forEachIndexed { i, t -> Box(Modifier.size(38.dp).clip(CircleShape).background(if (t == thick) colors.bubbleOut else colors.panel).named(stringResource(R.string.ink_width, i + 1), t == thick).clickable { thick = t }, Alignment.Center) {
                    Box(Modifier.size((5 + t * 420).dp).clip(CircleShape).background(colors.text))
                } }
                IconButton({ change(edit.copy(strokes = edit.strokes.dropLast(1))) }, enabled = edit.strokes.isNotEmpty()) { Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.undo), tint = if (edit.strokes.isEmpty()) colors.line else colors.text) }
            }
            Tool.TRIM -> if (info != null) {
                val end = if (edit.to > 0) edit.to else info.millis
                var range by remember(uri) { mutableStateOf(edit.from.toFloat()..end.toFloat()) }
                RangeSlider(range, { range = it }, Modifier.padding(horizontal = 16.dp).systemGestureExclusion(), valueRange = 0f..info.millis.toFloat(), onValueChangeFinished = {
                    val from = range.start.toLong()
                    val to = max(range.endInclusive.toLong(), min(info.millis, from + 500))
                    change(edit.copy(from = min(from, max(0, to - 500)), to = if (to >= info.millis) 0 else to))
                })
                fun clock(ms: Float) = DateUtils.formatElapsedTime((ms / 1000).toLong()) + "." + (ms / 100).toLong() % 10
                Hint("${clock(range.start)}  -  ${clock(range.endInclusive)}   (${clock(range.endInclusive - range.start)})")
            }
            Tool.NONE -> {}
        }
        Row(Modifier.fillMaxWidth(), Arrangement.End) {
            TextButton({ change(before); done() }) { Text(stringResource(R.string.cancel), color = colors.muted) }
            TextButton(done) { Text(stringResource(R.string.done)) }
        }
    }
}
