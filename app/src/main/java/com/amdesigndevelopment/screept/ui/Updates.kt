package com.amdesigndevelopment.screept.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.amdesigndevelopment.screept.*
import com.amdesigndevelopment.screept.R

/** Asks before what cannot be undone, and for the permission of Android when it is missing. Call the result to start */
@Composable
private fun installer(ui: Ui): () -> Unit {
    val context = LocalContext.current
    val updater = (context.applicationContext as App).updater
    var sure by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (updater.allowed) updater.install() }
    fun go() {
        if (updater.allowed) updater.install()
        else permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName)))
    }
    if (sure) Ask(stringResource(R.string.update_install), stringResource(R.string.update_loses), stringResource(R.string.update_install), true, { sure = false }) { sure = false; go() }
    return { if (ui.chat.canRestart()) go() else sure = true }
}

/** In the list of the chats: the question, once, and the new version when it is ready */
@Composable
fun UpdateBanner(ui: Ui) {
    val updater = (LocalContext.current.applicationContext as App).updater
    val prefs = ui.chat.prefs
    val asked by prefs.updateAsked.flow.collectAsState()
    val state by updater.state.collectAsState()
    var later by remember { mutableStateOf(false) }
    val install = installer(ui)
    val ready = state as? Updater.State.Ready
    if (ready != null && !later) Banner(stringResource(R.string.update_ready, ready.version) + ". " + stringResource(R.string.update_closes), false,
        stringResource(R.string.group_later) to { later = true }, stringResource(R.string.update_install) to install)
    else if (!asked) Banner(stringResource(R.string.update_question), false, stringResource(R.string.update_no) to { prefs.updateAsked.on = true },
        stringResource(R.string.update_yes) to { prefs.updateAsked.on = true; prefs.autoUpdate.on = true; updater.tick() })
}

@Composable
fun UpdateSettings(ui: Ui) {
    val updater = (LocalContext.current.applicationContext as App).updater
    val prefs = ui.chat.prefs
    val auto by prefs.autoUpdate.flow.collectAsState()
    val state by updater.state.collectAsState()
    val install = installer(ui)
    Heading(stringResource(R.string.updates))
    Toggle(stringResource(R.string.update_auto), stringResource(R.string.update_auto_note), auto) {
        prefs.autoUpdate.on = it
        prefs.updateAsked.on = true
        if (it) updater.tick()
    }
    when (val s = state) {
        is Updater.State.Ready -> {
            Primary(stringResource(R.string.update_install_n, s.version), Modifier.fillMaxWidth(), onClick = install)
            Hint(stringResource(R.string.update_closes))
        }
        else -> Secondary(stringResource(R.string.about_updates), Modifier.fillMaxWidth(), s !is Updater.State.Checking && s !is Updater.State.Downloading) { updater.check() }
    }
    when (val s = state) {
        Updater.State.Checking -> Hint(stringResource(R.string.update_checking))
        Updater.State.Latest -> Hint(stringResource(R.string.update_latest))
        is Updater.State.Downloading -> Hint(stringResource(R.string.update_downloading, s.version, s.percent))
        is Updater.State.Failed -> Hint(stringResource(R.string.update_error, Problems.text(LocalContext.current, s.why)))
        else -> {}
    }
}
