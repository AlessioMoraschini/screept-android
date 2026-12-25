package com.amdesigndevelopment.screept.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

/**
 * The little markup of the chat, with the rules of the desktop (ChatMarkdown): **bold**, *italic* and `code`. Only styles on
 * plain text: nothing a contact sends becomes a link, a picture or HTML.
 */
fun markup(text: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c == '`') {
            val end = text.indexOf('`', i + 1)
            if (end > i + 1) {
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(text.substring(i + 1, end)) }
                i = end + 1
                continue
            }
        } else if (c == '*') {
            val marker = if (text.startsWith("**", i)) "**" else "*"
            val from = i + marker.length
            val end = text.indexOf(marker, from)
            if (end > from && !text[from].isWhitespace() && !text[end - 1].isWhitespace()) {
                val style = if (marker == "**") SpanStyle(fontWeight = FontWeight.Bold) else SpanStyle(fontStyle = FontStyle.Italic)
                withStyle(style) { append(text.substring(from, end)) }
                i = end + marker.length
                continue
            }
        }
        append(c)
        i++
    }
}
