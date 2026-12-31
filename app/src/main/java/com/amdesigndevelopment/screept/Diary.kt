package com.amdesigndevelopment.screept

import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * When the app was woken up in the background and how late: the only way to know what a phone did while nobody was looking.
 * It never leaves the phone by itself, and holds no names, addresses or messages.
 */
object Diary {
    private const val MOST = 400
    /** Longer than any "it did not arrive these days", and then the times of the owner are nobody's business */
    private const val KEEP_DAYS = 14
    private val lines = ArrayDeque<String>()
    private var file: File? = null

    @Synchronized fun open(where: File) {
        file = where
        lines.clear()
        try {
            if (!where.isFile) return
            val all = where.readLines()
            lines.addAll(recent(all, System.currentTimeMillis()).takeLast(MOST))
            if (lines.size < all.size) where.writeText(lines.joinToString("") { it + "\n" })
        } catch (_: Exception) { } // it is only a help
    }

    /** The lines have no year: a date still to come is of the year before */
    internal fun recent(all: List<String>, now: Long): List<String> {
        val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
        val year = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.YEAR)
        val day = 86_400_000L
        return all.dropWhile { line ->
            val time = try {
                val text = line.substringBefore("  ")
                format.parse("$year-$text")!!.time.takeIf { it <= now + day } ?: format.parse("${year - 1}-$text")!!.time
            } catch (_: Exception) { 0L }
            now - time > KEEP_DAYS * day
        }
    }

    @Synchronized fun note(what: String) {
        lines += SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT).format(Date()) + "  " + what
        try {
            if (lines.size > MOST + 100) {
                val kept = recent(lines.toList(), System.currentTimeMillis()).takeLast(MOST)
                lines.clear()
                lines.addAll(kept)
                file?.writeText(lines.joinToString("\n", postfix = "\n"))
            } else file?.appendText(lines.last() + "\n")
        } catch (_: Exception) { }
    }

    @Synchronized fun text() = "ScreepT, " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + ", Android " + android.os.Build.VERSION.RELEASE + "\n" + lines.joinToString("\n")
}
