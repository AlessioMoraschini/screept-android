package com.amdesigndevelopment.screept

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow

enum class Mode { SYSTEM, LIGHT, DARK, BLACK }
enum class Backdrop { PLAIN, GRADIENT, DOTS, STRINGS, PAWS, PICTURE }
enum class BubbleShape { SQUARE, ROUND, TAIL }

/** How the app looks. A colour equal to 0 means "the one of the theme" */
data class Look(
    val mode: Mode = Mode.DARK, val accent: Int = 0, val bubble: Int = 0, val tint: Int = 0, val backdrop: Backdrop = Backdrop.PLAIN,
    val shape: BubbleShape = BubbleShape.SQUARE, val textPercent: Int = 100, val dimPercent: Int = 45, val compact: Boolean = false,
    /** Changes when the picture behind the chats does */
    val picture: Long = 0,
)

/** INSTANT: the processor never sleeps while somebody is online. BALANCED: it sleeps and wakes up to keep the line. SAVER: the line may drop */
enum class Battery { INSTANT, BALANCED, SAVER }

/** How many settings are shown. It only hides and shows: what was chosen stays and keeps working, whatever the level */
enum class Level {
    BASIC, ADVANCED, NERD;

    companion object {
        /** A new phone starts simple; who had the app before keeps seeing the settings they know */
        fun first(saved: String?, newPhone: Boolean) = entries.firstOrNull { it.name == saved } ?: if (newPhone) BASIC else ADVANCED
    }
}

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

    inner class Number(private val name: String, default: Int) {
        val flow = MutableStateFlow(prefs.getInt(name, default))
        var value: Int
            get() = flow.value
            set(value) {
                prefs.edit { putInt(name, value) }
                flow.value = value
            }
    }

    private inline fun <reified E : Enum<E>> read(name: String, default: E): E =
        enumValues<E>().firstOrNull { it.name == prefs.getString(name, null) } ?: default

    /** Keep listening while the app is not on the screen */
    val stayReachable = Flag("stay_reachable", true)
    val notify = Flag("notify", true)
    /** The text of the message in the notification (never on the lock screen). Off: Android may keep a history of the notifications */
    val preview = Flag("preview", false)
    val hideContent = Flag("hide_content", true)
    val lock = Flag("lock", false)
    /** Seconds away from the app before the owner is asked again */
    val lockAfter = Number("lock_after", 60)
    /** The last choice about keeping the password: proposed again when it is asked */
    val keepOpen = Flag("keep_open", true)
    /** What a new chat starts with; each one can be changed */
    val saveChats = Flag("save_chats", true)
    /** How long the invites last: the last choice */
    val inviteMinutes = Number("invite_minutes", 30)
    /** Messages older than this are deleted from this phone; 0 = never */
    val keepDays = Number("keep_days", 0)
    /** Place, date and camera are taken out of the pictures before they leave */
    val cleanPhotos = Flag("clean_photos", true)
    /** Before files go through the server: how much of its traffic of the day is used */
    val trafficNote = Flag("traffic_note", true)
    /** Contacts see when the app is on the screen */
    val showPresence = Flag("show_presence", true)
    /** Says what was read, and shows what the others have read: both or none */
    val readReceipts = Flag("read_receipts", true)
    /** Nothing goes out, and nobody comes in, except through the proxy */
    val onlyProxy = Flag("only_proxy", false)

    /** The disclaimer was read and accepted: beta, cryptography not verified by third parties, no warranty */
    val betaAccepted = Flag("beta_accepted", false)

    /** Looks for new versions once a day, and installs them */
    val autoUpdate = Flag("auto_update", false)
    /** The question about it was answered */
    val updateAsked = Flag("update_asked", false)
    /** When it last looked, in seconds */
    val updateChecked = Number("update_checked", 0)
    /** The question about staying awake in the background was answered */
    val backgroundAsked = Flag("background_asked", false)
    /** Until when, in seconds, the times the phone closed the app were read */
    val gapSeen = Number("gap_seen", 0)

    /** The last ones used, the newest first */
    var emoji: List<String>
        get() = prefs.getString("emoji", null)?.split(' ') ?: listOf("👍", "❤️", "😂", "😮", "😢", "🙏")
        set(value) = prefs.edit { putString("emoji", value.distinct().take(24).joinToString(" ")) }
    /** Skin colour of the emoji that have one: 0 = yellow, 1..5 */
    val tone = Number("emoji_tone", 0)
    /** How photos and videos leave: the last choice. The longest side in pixels (0 = as it is) and the quality in percent (0 = as it is) */
    val photoSide = Number("photo_side", 0)
    val photoQuality = Number("photo_quality", 0)
    val videoSide = Number("video_side", 0)

    private val levelFlow = MutableStateFlow(Level.first(prefs.getString("level", null), prefs.all.isEmpty()).also { first ->
        if (!prefs.contains("level")) prefs.edit { putString("level", first.name) } // now: at the next start this phone is no longer new
    })
    val levelShown get() = levelFlow
    var level: Level
        get() = levelFlow.value
        set(value) {
            prefs.edit { putString("level", value.name) }
            levelFlow.value = value
        }

    private val batteryFlow = MutableStateFlow(read("battery", Battery.BALANCED))
    val batteryMode get() = batteryFlow
    var battery: Battery
        get() = batteryFlow.value
        set(value) {
            prefs.edit { putString("battery", value.name) }
            batteryFlow.value = value
        }

    val lookFlow = MutableStateFlow(Look().let { d ->
        Look(
            read("mode", if (prefs.getBoolean("light", false)) Mode.LIGHT else d.mode), // "light" is the switch of 0.1.0
            prefs.getInt("accent", 0), prefs.getInt("bubble", 0), prefs.getInt("tint", 0), read("backdrop", d.backdrop), read("shape", d.shape),
            prefs.getInt("text_percent", 100), prefs.getInt("dim_percent", d.dimPercent), prefs.getBoolean("compact", false), prefs.getLong("picture", 0),
        )
    })
    var look: Look
        get() = lookFlow.value
        set(l) {
            prefs.edit {
                putString("mode", l.mode.name); putInt("accent", l.accent); putInt("bubble", l.bubble); putInt("tint", l.tint)
                putString("backdrop", l.backdrop.name); putString("shape", l.shape.name); putInt("text_percent", l.textPercent)
                putInt("dim_percent", l.dimPercent); putBoolean("compact", l.compact); putLong("picture", l.picture)
            }
            lookFlow.value = l
        }
}
