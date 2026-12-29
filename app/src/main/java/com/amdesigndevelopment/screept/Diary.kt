package com.amdesigndevelopment.screept

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * When the app was woken up in the background and how late: the only way to know what a phone did while nobody was looking.
 * It never leaves the phone by itself, and holds no names, addresses or messages.
 */
object Diary {
    private const val MOST = 400
    private val lines = ArrayDeque<String>()
    private var file: File? = null

    @Synchronized fun open(where: File) {
        file = where
        lines.clear()
        try { if (where.isFile) lines.addAll(where.readLines().takeLast(MOST)) } catch (_: Exception) { } // it is only a help
    }

    @Synchronized fun note(what: String) {
        lines += SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT).format(Date()) + "  " + what
        try {
            if (lines.size > MOST + 100) {
                while (lines.size > MOST) lines.removeFirst()
                file?.writeText(lines.joinToString("\n", postfix = "\n"))
            } else file?.appendText(lines.last() + "\n")
        } catch (_: Exception) { }
    }

    @Synchronized fun text() = "ScreepT, " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + ", Android " + android.os.Build.VERSION.RELEASE + "\n" + lines.joinToString("\n")
}
