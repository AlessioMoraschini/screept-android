package com.amdesigndevelopment.screept

import com.amdesigndevelopment.screept.ui.hidden
import com.amdesigndevelopment.screept.ui.markup
import com.amdesigndevelopment.screept.ui.with
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.*
import org.junit.Test
import screept.crypter.link.LinkQr
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.random.Random
import screept.crypter.link.server.ServerException

class PartsTest {

    /** Without internet the text of Android is technical and in English */
    @Test
    fun noInternetIsToldInWords() {
        for (raw in listOf("Unable to resolve host \"x.example\": No address associated with hostname", "Failed to connect to /10.0.2.2:18443",
            "failed to connect to x.example/1.2.3.4 (port 443) after 10000ms", "timeout", "connect timed out", "The server cannot be reached, check the internet connection"))
            assertEquals(raw, R.string.err_unreachable, Problems.textOf(raw))
        assertEquals("ours goes first", R.string.err_inviter, Problems.textOf("Could not connect to the inviter: connect timed out"))
        assertNull(Problems.textOf("HTTP 500"))
    }

    @Test
    fun theLevelIsSimpleOnlyOnANewPhone() {
        assertEquals(Level.BASIC, Level.first(null, true))
        assertEquals(Level.ADVANCED, Level.first(null, false))
        for (level in Level.entries) for (new in listOf(true, false)) assertEquals(level, Level.first(level.name, new))
        assertEquals("a level of another version", Level.ADVANCED, Level.first("WIZARD", false))
    }

    /** A choice that is hidden goes on working, so it is told; the others are not worth a line */
    @Test
    fun hiddenChoicesAreTold() {
        val all = listOf(Triple(Level.ADVANCED, true, 1), Triple(Level.ADVANCED, false, 2), Triple(Level.NERD, true, 3))
        assertEquals(listOf(1, 3), hidden(Level.BASIC, all))
        assertEquals(listOf(3), hidden(Level.ADVANCED, all))
        assertEquals(emptyList<Int>(), hidden(Level.NERD, all))
        assertEquals(listOf(10, 30, 45, 60), listOf(10, 30, 60).with(45))
        assertEquals(listOf(10, 30), listOf(10, 30).with(30))
    }

    @Test
    fun markupStylesOnlyWhatIsMarked() {
        val m = markup("a **b c** *d* `e*f*` 2 * 3 * 4 **open")
        assertEquals("a b c d e*f* 2 * 3 * 4 **open", m.text)
        assertEquals(listOf("b c", "d", "e*f*"), m.spanStyles.map { m.text.substring(it.start, it.end) })
        assertEquals("", markup("").text)
        assertEquals("****", markup("****").text)
        assertTrue(markup("https://example.com").getLinkAnnotations(0, 19).isEmpty())
    }

    /** The code on the screen, read by a decoder that is not ours */
    @Test
    fun qrIsReadByAnotherDecoder() {
        for (length in listOf(155, 283, 600)) {
            val text = "scpt-link:1:" + (1..length - 12).map { ('A'..'Z').random(Random(it)) }.joinToString("")
            val cells = LinkQr.encode(text)
            val side = (cells.size + 8) * 4
            val pixels = IntArray(side * side) { i ->
                val x = i % side / 4 - 4
                val y = i / side / 4 - 4
                if (y in cells.indices && x in cells.indices && cells[y][x]) 0 else 0xFFFFFF
            }
            val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(side, side, pixels)))
            assertEquals(text, QRCodeReader().decode(bitmap).text)
        }
    }

    @Test
    fun attachmentsOnDiskAreSealed() {
        val key = Random(1).nextBytes(32)
        for (size in listOf(0, 1, 65536, 200_001)) {
            val data = Random(size).nextBytes(size)
            val sealed = ByteArrayOutputStream().also { Archive.seal(key, data, it) }.toByteArray()
            fun open(k: ByteArray, bytes: ByteArray) = ByteArrayOutputStream().also { Archive.open(k, bytes.inputStream(), it) }.toByteArray()
            assertArrayEquals(data, open(key, sealed))
            assertThrows(Exception::class.java) { open(Random(2).nextBytes(32), sealed) }
            assertThrows(Exception::class.java) { open(key, sealed.copyOf(sealed.size - 1)) }
            assertThrows(Exception::class.java) { open(key, sealed.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }) }
        }
    }

    @Test
    fun pastedTextIsRecognised() {
        assertEquals(Pasted.NOTHING, Pasted.of("  "))
        assertEquals(Pasted.CHAT, Pasted.of(" scpt-link:1:abc\n"))
        assertEquals(Pasted.GROUP, Pasted.of("scpt-group:1:abc"))
        assertEquals(Pasted.REQUEST, Pasted.of("scpt-group-join:1:abc"))
        assertEquals(Pasted.UNKNOWN, Pasted.of("hello"))
        assertEquals(listOf("a:1", "b:2"), Chat.split(" a:1, b:2;\n"))
        assertTrue(Chat.isAddress("10.0.0.1:47650"))
        assertFalse(Chat.isAddress("nowhere"))
    }

    /** A missing translation or a different placeholder is a crash or an English line in the Italian app */
    @Test
    fun italianMatchesEnglish() {
        val en = strings("values")
        val it = strings("values-it")
        assertEquals(en.keys, it.keys)
        val holder = Regex("%\\d\\$[sd]|%[sd]")
        for ((id, text) in en) assertEquals(id, holder.findAll(text).map { m -> m.value }.toSortedSet(), holder.findAll(it.getValue(id)).map { m -> m.value }.toSortedSet())
    }

    @Test
    fun aFailedInviteSaysWhatToDo() {
        fun failed(last: Exception) = IOException("Could not connect to the inviter: " + last.message, last)
        val refused = failed(IOException("x", ConnectException("failed to connect: ECONNREFUSED (Connection refused)")))
        val silent = failed(IOException("x", SocketTimeoutException("timeout")))
        val home = listOf("192.168.1.20:47650")
        val everywhere = home + "[2001:db8::1]:47650"
        assertEquals(R.string.join_mobile, Problems.joinReason(silent, false, home, Transport.MOBILE))
        assertEquals(R.string.join_no_answer, Problems.joinReason(silent, false, everywhere, Transport.MOBILE))
        assertEquals(R.string.join_closed, Problems.joinReason(refused, false, home, Transport.LAN))
        assertEquals(R.string.join_no_answer, Problems.joinReason(silent, false, home, Transport.LAN))
        assertEquals(R.string.join_no_network, Problems.joinReason(silent, false, home, Transport.NONE))
        assertEquals(R.string.join_not_recognized, Problems.joinReason(failed(EOFException()), false, home, Transport.LAN))
        assertNull(Problems.joinReason(silent, true, home, Transport.LAN))
        assertNull(Problems.joinReason(IOException("The invite has expired"), false, home, Transport.LAN))
    }

    @Test
    fun whatTheServerRefusesIsSaid() {
        assertEquals(R.string.code_needed, Problems.serverReason(IOException("x", ServerException(401, "access_code", "A valid access code is needed"))))
        assertNull(Problems.serverReason(IOException("Could not connect to the inviter")))
    }

    private fun strings(folder: String): Map<String, String> {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$folder/strings.xml")).getElementsByTagName("string")
        return (0 until nodes.length).associate { nodes.item(it).attributes.getNamedItem("name").nodeValue to nodes.item(it).textContent }
    }
}
