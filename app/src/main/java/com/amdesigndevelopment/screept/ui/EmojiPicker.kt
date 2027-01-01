package com.amdesigndevelopment.screept.ui

import android.content.Context
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amdesigndevelopment.screept.Prefs
import com.amdesigndevelopment.screept.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** All the emoji of Unicode that this phone can draw, with their names in English and in Italian (res/raw/emoji.txt) */
object Emoji {
    class One(val text: String, private val toned: Boolean, val words: String) {
        /** The colour of the skin goes right after the first sign, in place of what asks for a coloured picture */
        fun with(tone: Int): String {
            if (!toned || tone !in 1..5) return text
            val first = Character.charCount(text.codePointAt(0))
            return text.substring(0, first) + String(Character.toChars(0x1F3FA + tone)) + text.substring(first).removePrefix("\uFE0F")
        }
    }

    class Section(val title: Int, val all: List<One>)

    private val titles = listOf(R.string.emoji_faces, R.string.emoji_people, R.string.emoji_nature, R.string.emoji_food, R.string.emoji_travel,
        R.string.emoji_play, R.string.emoji_objects, R.string.emoji_symbols, R.string.emoji_flags)

    @Volatile private var sections: List<Section>? = null

    fun parse(text: String, draws: (String) -> Boolean): List<List<One>> {
        val out = ArrayList<ArrayList<One>>()
        for (line in text.lineSequence()) {
            val parts = line.split('\t')
            if (parts.size == 3) { if (draws(parts[0])) out.last() += One(parts[0], parts[1] == "1", parts[2]) }
            else if (line.startsWith("#")) out += ArrayList<One>()
        }
        return out
    }

    suspend fun load(context: Context): List<Section> = sections ?: withContext(Dispatchers.Default) {
        val paint = Paint()
        parse(context.resources.openRawResource(R.raw.emoji).bufferedReader().use { it.readText() }, paint::hasGlyph)
            .mapIndexed { i, all -> Section(titles[i], all) }.also { sections = it }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmojiPicker(prefs: Prefs, close: () -> Unit, chosen: (String) -> Unit) {
    val context = LocalContext.current
    val sections by produceState(emptyList<Emoji.Section>()) { value = Emoji.load(context) }
    val recent = remember { prefs.emoji }
    val tone by prefs.tone.flow.collectAsState()
    var search by remember { mutableStateOf("") }
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val words = search.trim().lowercase().split(' ').filter { it.isNotEmpty() }
    val found = remember(words, sections) {
        if (words.isEmpty()) emptyList() else sections.flatMap { it.all }.filter { e -> words.all { w -> e.words.startsWith(w) || e.words.contains(" $w") } }
    }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = colors.panel) {
        Column(Modifier.padding(horizontal = 12.dp).fillMaxHeight(0.75f)) {
            Field(stringResource(R.string.search), search) { search = it }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                // to a section: its place is after the titles and the emoji before it
                if (words.isEmpty()) sections.forEachIndexed { i, s ->
                    Cell(s.all.first().text, 22) { scope.launch { grid.scrollToItem(1 + recent.size + sections.take(i).sumOf { it.all.size + 1 }) } }
                }
            }
            LazyVerticalGrid(GridCells.Adaptive(46.dp), Modifier.weight(1f), grid) {
                val pick = { e: String -> prefs.emoji = listOf(e) + prefs.emoji; chosen(e) }
                if (words.isNotEmpty()) {
                    items(found) { e -> Cell(e.with(tone), 28) { pick(e.with(tone)) } }
                    if (found.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Hint(stringResource(R.string.emoji_none), Modifier.padding(12.dp)) }
                } else {
                    item(span = { GridItemSpan(maxLineSpan) }) { Heading(stringResource(R.string.emoji_recent)) }
                    items(recent) { e -> Cell(e, 28) { pick(e) } }
                    sections.forEach { s ->
                        item(span = { GridItemSpan(maxLineSpan) }) { Heading(stringResource(s.title)) }
                        items(s.all) { e -> Cell(e.with(tone), 28) { pick(e.with(tone)) } }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                val hand = Emoji.One("✋", true, "")
                for (t in 0..5) Box(Modifier.clip(CircleShape).background(if (t == tone) colors.bubbleOut else colors.panel)) { Cell(hand.with(t), 22) { prefs.tone.value = t } }
            }
        }
    }
}

@Composable
fun Cell(emoji: String, size: Int, click: () -> Unit) =
    Box(Modifier.size(46.dp).clip(CircleShape).clickable(onClick = click), Alignment.Center) { Text(emoji, fontSize = size.sp, color = colors.text, maxLines = 1, softWrap = false) }
