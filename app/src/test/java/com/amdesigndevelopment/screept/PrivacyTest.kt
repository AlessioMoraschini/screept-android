package com.amdesigndevelopment.screept

import androidx.compose.ui.graphics.Color
import com.amdesigndevelopment.screept.ui.Palette
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import screept.crypter.engine.Identity
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.File

/** What must not leave the phone, and what must not stay on it */
class PrivacyTest {

    @get:Rule val folder = TemporaryFolder()

    // the Java of the PC has pictures, but the Android classpath of the tests hides them: called by name
    private val io = Class.forName("javax.imageio.ImageIO")
    private val kind = Class.forName("java.awt.image.BufferedImage")
    private fun encoded(type: String): ByteArray {
        val image = kind.getConstructor(Int::class.java, Int::class.java, Int::class.java).newInstance(40, 24, 1)
        val set = kind.getMethod("setRGB", Int::class.java, Int::class.java, Int::class.java)
        for (x in 0 until 40) for (y in 0 until 24) set.invoke(image, x, y, x * 6 * 65536 + y * 10 * 256 + 90)
        val out = ByteArrayOutputStream()
        io.getMethod("write", Class.forName("java.awt.image.RenderedImage"), String::class.java, OutputStream::class.java).invoke(null, image, type, out)
        return out.toByteArray()
    }
    private fun pixels(d: ByteArray): List<Any> {
        val image = io.getMethod("read", InputStream::class.java).invoke(null, ByteArrayInputStream(d))
        val get = kind.getMethod("getRGB", Int::class.java, Int::class.java)
        return List(40 * 24) { get.invoke(image, it % 40, it / 40)!! }
    }
    private fun ByteArray.has(text: String) = String(this, Charsets.ISO_8859_1).contains(text)

    private fun segment(marker: Int, body: ByteArray) = byteArrayOf(-1, marker.toByte(), ((body.size + 2) shr 8).toByte(), (body.size + 2).toByte()) + body

    /** Little endian, orientation 6, then something that must disappear */
    private val exif = "Exif\u0000\u0000II*\u0000".toByteArray(Charsets.ISO_8859_1) + byteArrayOf(8, 0, 0, 0, 1, 0, 0x12, 1, 3, 0, 1, 0, 0, 0, 6, 0, 0, 0, 0, 0, 0, 0) + "GPS-SECRET".toByteArray()

    @Test fun aJpegLosesEverythingButThePictureAndItsOrientation() {
        val plain = encoded("jpg")
        val dirty = plain.copyOf(2) + segment(0xE1, exif) + segment(0xE1, "http://ns.adobe.com/xap SECRET".toByteArray()) + segment(0xFE, "SECRET comment".toByteArray()) +
            plain.copyOfRange(2, plain.size) + "ftyp SECRET video".toByteArray()
        val clean = Metadata.clean(dirty)!!
        assertFalse(clean.has("SECRET"))
        assertTrue(clean.has("Exif"))
        assertEquals(6, clean[2 + 4 + 6 + 8 + 2 + 9].toInt())
        assertEquals(pixels(plain), pixels(clean))
        assertArrayEquals("a second time nothing changes", clean, Metadata.clean(clean))
        assertFalse(Metadata.clean(plain)!!.has("Exif"))
    }

    @Test fun aPngLosesItsTexts() {
        val plain = encoded("png")
        fun chunk(name: String, body: String) = byteArrayOf(0, 0, 0, body.length.toByte()) + name.toByteArray() + body.toByteArray() + ByteArray(4)
        val dirty = plain.copyOf(33) + chunk("tEXt", "Author SECRET") + chunk("eXIf", "SECRET") + plain.copyOfRange(33, plain.size) + "SECRET".toByteArray()
        val clean = Metadata.clean(dirty)!!
        assertFalse(clean.has("SECRET"))
        assertEquals(pixels(plain), pixels(clean))
    }

    @Test fun aWebpLosesExifAndXmp() {
        fun chunk(name: String, body: ByteArray) = name.toByteArray() + byteArrayOf(body.size.toByte(), 0, 0, 0) + body + ByteArray(body.size and 1)
        val body = "WEBP".toByteArray() + chunk("VP8X", ByteArray(10).also { it[0] = 0x2C }) + chunk("VP8 ", ByteArray(7) { 5 }) + chunk("EXIF", "SECRET".toByteArray()) + chunk("XMP ", "SECRET!".toByteArray())
        val clean = Metadata.clean("RIFF".toByteArray() + byteArrayOf(body.size.toByte(), 0, 0, 0) + body)!!
        assertFalse(clean.has("SECRET"))
        assertEquals(0x20, clean[20].toInt())
        assertEquals(clean.size - 8, clean[4].toInt())
    }

    @Test fun damagedPicturesAreRefusedAndNeverCrash() {
        assertNull(Metadata.clean(ByteArray(0)))
        assertNull(Metadata.clean("hello".toByteArray()))
        for (type in listOf("jpg", "png")) encoded(type).let { d -> for (cut in 1 until d.size - 12 step 3) assertNull("$type $cut", Metadata.clean(d.copyOf(cut))) }
    }

    @Test fun anAttachmentOfAChatNotSavedCannotBeReadByTheNextRun() {
        val dir = folder.newFolder()
        val id = Identity.generate()
        val data = ByteArray(600_000) { it.toByte() }
        fun read(a: Archive, blob: String) = ByteArrayOutputStream().also { a.copyTo(blob, it) }.toByteArray()
        val a = Archive(dir, id)
        val passing = a.put(data, false)
        assertArrayEquals(data, read(a, passing))
        val file = File(dir, "passing").listFiles()!!.single()
        val stolen = file.readBytes()

        // even who copied the file, and has the key of the chat, cannot open it after the end of the run
        val b = Archive(dir, id)
        assertEquals(0, File(dir, "passing").listFiles()!!.size)
        file.writeBytes(stolen)
        assertThrows(Exception::class.java) { read(b, passing) }

        // from "do not save" to "save", and back
        val kept = b.move(b.put(data, false), true)!!
        assertArrayEquals(data, read(Archive(dir, id), kept))
        val gone = b.move(kept, false)!!
        assertEquals(0, File(dir, "blobs").listFiles()!!.size)
        assertArrayEquals(data, read(b, gone))
    }

    @Test fun anyChosenColourStaysReadable() {
        for (mode in Mode.entries) for (dark in listOf(true, false)) for (ink in listOf(0xFF000000, 0xFFFFFFFF, 0xFFFFFF00, 0xFF0000FF, 0xFF2B2D30, 0xFF2FB5A8)) {
            if ((mode == Mode.LIGHT) == dark && mode != Mode.SYSTEM) continue
            val p = Palette(dark, Look(mode, ink.toInt(), ink.toInt(), ink.toInt()))
            val name = "$mode $dark ${ink.toString(16)}"
            fun check(what: String, a: Color, b: Color, least: Float) = assertTrue("$name $what ${Palette.contrast(a, b)}", Palette.contrast(a, b) >= least)
            check("accent", p.accent, p.panel, 3f)
            check("mine", p.text, p.bubbleOut, 4.5f)
            check("theirs", p.text, p.bubbleIn, 4.5f)
            check("button", p.onAccent, p.accent, 2.4f)
        }
    }

    @Test fun anInviteIsFoundInsideAMessage() {
        val invite = "scpt-link:1:" + "aB3_-".repeat(20)
        assertEquals(invite, Pasted.find("Ciao, ecco: $invite\ngrazie"))
        assertEquals(invite, Pasted.find("  $invite "))
        assertEquals("solo testo", Pasted.find("solo testo"))
    }

    @Test fun theLogOfTheBackgroundForgetsAfterTwoWeeks() {
        val format = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT)
        val now = format.parse("2027-01-05 12:00:00")!!.time
        val lines = listOf("damaged", "12-10 08:00:00  app started", "12-21 12:00:00  too old", "12-23 08:00:00  last year", "01-05 11:59:00  message arrived")
        assertEquals(lines.drop(3), Diary.recent(lines, now))
        assertEquals(emptyList<String>(), Diary.recent(lines, format.parse("2027-02-20 12:00:00")!!.time))
    }

    /** The Apache License asks to give a copy of it, and the notices, with the app */
    @Test fun theLicensesTravelWithTheApp() {
        val text = File("src/main/res/raw/licenses.txt").readText()
        for (name in listOf("AndroidX", "Kotlin", "coroutines", "ZXing Android Embedded", "Guava", "JSpecify", "TERMS AND CONDITIONS FOR USE, REPRODUCTION, AND DISTRIBUTION"))
            assertTrue(name, text.contains(name))
    }

    @Test fun warningsCanBeReadOnEveryTheme() {
        for (mode in listOf(Mode.LIGHT, Mode.DARK, Mode.BLACK)) {
            val p = Palette(mode != Mode.LIGHT, Look(mode = mode))
            for ((name, ink) in listOf("amber" to p.amber, "green" to p.green, "danger" to p.danger, "muted" to p.muted))
                assertTrue("$name on $mode: " + Palette.contrast(ink, p.panel), Palette.contrast(ink, p.panel) >= 4.5f)
        }
    }
}
