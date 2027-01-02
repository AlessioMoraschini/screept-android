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

/** "Share" from another app: a text goes in the box of the chosen chat (to be read before it leaves), files after a question, and the text that came with them goes in the box when they leave */
@Composable
fun SendToScreen(ui: Ui, text: String?, files: List<Uri>) {
    val rows = ui.state.rows.filter { files.isEmpty() || !it.group }
    Page(stringResource(R.string.send_to), ui::back) {
        if (rows.isEmpty()) Body(stringResource(R.string.no_chats))
        for (r in rows) Row(Modifier.fillMaxWidth().clip(corner).clickable {
            if (files.isNotEmpty()) ui.replace(Screen.Send(r.key.substring(1), files, text)) else {
                if (text != null) ui.chat.draft(r.key, ui.chat.draft(r.key).plus(text))
                ui.replace(Screen.Talk(r.key))
            }
        }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(r.title, r.key.substring(1), r.avatar, 44.dp, r.link, r.group)
            Column(Modifier.padding(start = 12.dp)) { Body(r.title); if (!r.group) Hint(stateText(r.link, r.time)) }
        }
    }
}
