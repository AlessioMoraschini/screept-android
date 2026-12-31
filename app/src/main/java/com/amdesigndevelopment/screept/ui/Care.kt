package com.amdesigndevelopment.screept.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.amdesigndevelopment.screept.App
import com.amdesigndevelopment.screept.Background.Care
import com.amdesigndevelopment.screept.Battery
import com.amdesigndevelopment.screept.R
import com.amdesigndevelopment.screept.Diary
import com.amdesigndevelopment.screept.Files
import com.amdesigndevelopment.screept.Level
import com.amdesigndevelopment.screept.Ui
import kotlinx.coroutines.delay

/**
 * Saves by itself what was changed, once the writing is over: the keyboard was closed, the field, the page or the app was left. Never
 * letter by letter: half an address would be the one of somebody else.
 *
 * @param writing one of the fields has the cursor
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> Autosave(value: T, saved: T, writing: Boolean, save: (T) -> Unit) {
    val now by rememberUpdatedState(value)
    val keep by rememberUpdatedState(save)
    val last = remember { arrayOf<Any?>(saved) }
    val keys = LocalConfiguration.current.keyboard != Configuration.KEYBOARD_NOKEYS // with a real keyboard none is ever on the screen
    val typing = writing && (WindowInsets.isImeVisible || keys)
    fun commit() {
        if (now == last[0]) return
        last[0] = now
        keep(now)
    }
    LaunchedEffect(value, typing) {
        delay(300) // going from one field to another the keyboard may close for a moment
        if (!typing) commit()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { commit() }
    DisposableEffect(Unit) { onDispose { commit() } }
}

/** Above the list: the phone closed the app, or slows it down and nobody was asked yet */
@Composable
fun BackgroundBanner(ui: Ui) {
    val context = LocalContext.current
    val background = (context.applicationContext as App).background
    val prefs = ui.chat.prefs
    val gap by background.gap.collectAsState()
    val care by background.care.collectAsState()
    val asked by prefs.backgroundAsked.flow.collectAsState()
    val updateAsked by prefs.updateAsked.flow.collectAsState()
    val reachable by prefs.stayReachable.flow.collectAsState()
    var help by remember { mutableStateOf(false) }
    gap?.let {
        Banner(stringResource(R.string.gap_text, Times.long(context, it.from), Times.clock(context, it.to)), true,
            stringResource(R.string.gap_ok) to { background.gapSeen() }, stringResource(R.string.gap_what) to { help = true })
    }
    // one question at a time, and only when there is somebody who can write
    if (gap == null && reachable && !asked && updateAsked && care != Care.FINE && prefs.battery != Battery.SAVER && ui.state.rows.isNotEmpty()) {
        Banner(stringResource(R.string.care_ask), false, stringResource(R.string.care_no) to { prefs.backgroundAsked.on = true },
            stringResource(R.string.care_yes) to { prefs.backgroundAsked.on = true; background.open(context, background.settings()) })
    }
    if (help) Ask(stringResource(R.string.gap_what), stringResource(R.string.gap_help), stringResource(R.string.care_page), false, { help = false }) {
        help = false
        background.gapSeen()
        background.open(context, background.page())
    }
}

/** In the settings: how things are, and the button that puts them right */
@Composable
fun BackgroundCare(ui: Ui, level: Level) {
    val context = LocalContext.current
    val background = (context.applicationContext as App).background
    val care by background.care.collectAsState()
    val reachable by ui.chat.prefs.stayReachable.flow.collectAsState()
    var help by remember { mutableStateOf(false) }
    if (!reachable) return
    Text(stringResource(when (care) {
        Care.FINE -> R.string.care_fine
        Care.NO_NOTIFICATIONS -> R.string.care_no_notifications
        Care.SLOWED -> R.string.care_slowed
        Care.RESTRICTED -> R.string.care_restricted
    }), color = if (care == Care.FINE) colors.green else colors.amber)
    if (care != Care.FINE) Primary(stringResource(when (care) {
        Care.NO_NOTIFICATIONS -> R.string.care_notifications
        Care.SLOWED -> R.string.care_allow
        else -> R.string.care_page
    }), Modifier.fillMaxWidth()) { background.open(context, background.settings()) }
    if (!ui.chat.vault.opensAlone) Hint(stringResource(R.string.care_password))
    if (level >= Level.ADVANCED && background.fixedNoticeShown()) {
        Hint(stringResource(R.string.notice_fixed_note))
        Secondary(stringResource(R.string.notice_fixed), Modifier.fillMaxWidth()) { background.open(context, background.fixedNotice()) }
    }
    Secondary(stringResource(R.string.care_late), Modifier.fillMaxWidth()) { help = true }
    if (level == Level.NERD) {
        Secondary(stringResource(R.string.diary_share), Modifier.fillMaxWidth()) { Files.shareText(context, Diary.text()) }
        Hint(stringResource(R.string.diary_note))
    }
    if (help) Ask(stringResource(R.string.care_late), stringResource(R.string.gap_help), stringResource(R.string.care_page), false, { help = false }) {
        help = false
        background.open(context, background.page())
    }
}
