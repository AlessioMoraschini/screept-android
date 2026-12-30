package com.amdesigndevelopment.screept.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.amdesigndevelopment.screept.R

const val APP_SOURCE = "https://github.com/AlessioMoraschini/screept-android"
const val PRIVACY_PAGE = "https://www.am-design-development.com/privacy/"
const val ENGINE_SOURCE = "https://github.com/AlessioMoraschini/ScreepT_Repository"

/** Before anything else, once: what this app is not. Who updates from a version without it sees it too */
@Composable
fun BetaScreen(accept: () -> Unit) = Page(stringResource(R.string.beta_title), null) {
    BetaText()
    Primary(stringResource(R.string.beta_accept), Modifier.fillMaxWidth(), onClick = accept)
}

/** The disclaimer and where the code is: at the first start and in the settings */
@Composable
fun BetaText() {
    val context = LocalContext.current
    Banner(stringResource(R.string.beta_headline), warn = true)
    Body(stringResource(R.string.beta_text))
    Body(stringResource(R.string.beta_open))
    Secondary(stringResource(R.string.beta_app_source), Modifier.fillMaxWidth(), icon = Icons.Default.Code) { context.browse(APP_SOURCE) }
    Secondary(stringResource(R.string.beta_engine_source), Modifier.fillMaxWidth(), icon = Icons.Default.Code) { context.browse(ENGINE_SOURCE) }
    Hint(stringResource(R.string.beta_no_warranty))
}

fun Context.browse(url: String) = try {
    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
} catch (e: ActivityNotFoundException) {
    Toast.makeText(this, url, Toast.LENGTH_LONG).show() // no browser on this phone
}
