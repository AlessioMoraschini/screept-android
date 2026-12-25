package com.amdesigndevelopment.screept

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow

/** What belongs to this phone and not to the chat (which keeps its own settings in its sealed file) */
class Prefs(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    inner class Flag(private val name: String, default: Boolean) {
        val flow = MutableStateFlow(prefs.getBoolean(name, default))
        var on: Boolean
            get() = flow.value
            set(value) {
                prefs.edit { putBoolean(name, value) }
                flow.value = value
            }
    }

    /** Keep listening while the app is not on the screen */
    val stayReachable = Flag("stay_reachable", true)
    val notify = Flag("notify", true)
    /** The text of the message in the notification (never on the lock screen) */
    val preview = Flag("preview", true)
    val hideContent = Flag("hide_content", false)
    val lock = Flag("lock", false)
    val light = Flag("light", false)
    /** The last choice about keeping the password: proposed again when it is asked */
    val keepOpen = Flag("keep_open", true)
}
