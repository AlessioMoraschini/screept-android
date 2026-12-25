package com.amdesigndevelopment.screept.ui

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.amdesigndevelopment.screept.*
import com.amdesigndevelopment.screept.R

/** "Share" from another app: a text goes in the box of the chosen chat (to be read before it leaves), files after a question */
@Composable
fun SendToScreen(ui: Ui, text: String?, files: List<Uri>) {
    var person by remember { mutableStateOf<Person?>(null) }
    val rows = ui.state.rows.filter { text != null || !it.group }
    Page(stringResource(R.string.send_to), ui::back) {
        if (rows.isEmpty()) Body(stringResource(R.string.no_chats))
        for (r in rows) Row(Modifier.fillMaxWidth().clip(corner).clickable {
            if (text != null) {
                ui.drafts[r.key] = text
                ui.replace(Screen.Talk(r.key))
            } else person = ui.state.people[r.key.substring(1)]
        }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(r.title, r.key.substring(1), r.avatar, 44.dp, r.link, r.group)
            Column(Modifier.padding(start = 12.dp)) { Body(r.title); if (!r.group) Hint(stateText(r.link, r.time)) }
        }
    }
    person?.let { p -> if (files.isNotEmpty()) AskSend(ui, p, files) { person = null; ui.replace(Screen.Talk("c" + p.id)) } }
}
