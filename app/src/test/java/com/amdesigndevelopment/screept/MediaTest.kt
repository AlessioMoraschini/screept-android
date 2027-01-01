package com.amdesigndevelopment.screept

import com.amdesigndevelopment.screept.ui.Emoji
import com.amdesigndevelopment.screept.ui.Grip
import org.junit.Assert.*
import org.junit.Test
import screept.crypter.link.LinkQuote
import screept.crypter.link.LinkVideo
import java.io.File
import java.nio.ByteBuffer

class MediaTest {

    @Test fun everyEmojiOfTheListIsAReaction() {
        val all = Emoji.parse(File("src/main/res/raw/emoji.txt").readText()) { true }
        assertEquals(9, all.size)
        assertTrue(all.sumOf { it.size } > 1900)
        for (e in all.flatten()) for (tone in 0..5) {
            val text = e.with(tone)
            assertTrue(text, LinkQuote.isEmoji(text))
            assertEquals(text, LinkQuote.of("$text\n> hello")!!.emoji)
        }
        assertEquals("👍🏽", all.flatten().first { it.text == "👍" }.with(3))
        assertEquals("✌🏿", all.flatten().first { it.text.startsWith("✌") }.with(5))
        assertTrue(all.flatten().first { it.text == "🍕" }.words.contains("pizza"))
    }

    @Test fun whatIsSeenAndTheOriginalAreTheSamePoint() {
        var e = Edit()
        for (step in 0 until 16) {
            for ((x, y) in listOf(0.1f to 0.2f, 0.9f to 0.4f)) {
                val (a, b) = e.seen(x, y)
                val (c, d) = e.original(a, b)
                assertEquals(x, c, 1e-5f); assertEquals(y, d, 1e-5f)
                val (ta, tb) = e.turned().seen(x, y) // a quarter to the right of what is seen, also when it is mirrored
                assertEquals(1 - b, ta, 1e-5f); assertEquals(a, tb, 1e-5f)
                assertEquals(1 - a, e.flipped().seen(x, y).first, 1e-5f)
            }
            e = if (step % 5 == 4) e.flipped() else e.turned()
        }
        val cut = Edit(turns = 1).withSeenArea(Area(0.1f, 0.2f, 0.5f, 0.9f))
        assertEquals(0.1f, cut.seenArea.left, 1e-5f); assertEquals(0.9f, cut.seenArea.bottom, 1e-5f)
    }

    @Test fun theFrameNeverLeavesThePicture() {
        val random = java.util.Random(1)
        for (shape in listOf(null, 1f, 1.78f, 0.4f)) for (x in -1..1) for (y in -1..1) {
            var a = if (shape == null) Area() else Grip.shaped(Area(), shape)
            repeat(200) {
                a = Grip(x, y).move(a, random.nextFloat() - 0.5f, random.nextFloat() - 0.5f, shape)
                assertTrue("$a", a.left >= -1e-4 && a.top >= -1e-4 && a.right <= 1.0001 && a.bottom <= 1.0001 && a.width > 0.01 && a.height > 0.01)
                if (shape != null) assertEquals(shape, a.width / a.height, 0.02f * shape)
            }
        }
    }

    private fun box(name: String, vararg parts: ByteArray): ByteArray {
        val body = parts.fold(ByteArray(0)) { a, b -> a + b }
        return ByteBuffer.allocate(8 + body.size).putInt(8 + body.size).put(name.toByteArray(Charsets.ISO_8859_1)).put(body).array()
    }
    private fun ints(vararg v: Int) = ByteBuffer.allocate(v.size * 4).also { b -> v.forEach(b::putInt) }.array()
    private fun track(kind: String, at: Int, vararg sizes: Int) = box("trak", box("tkhd", ints(0, 777, 777, 1)), box("mdia", box("mdhd", ints(0, 777, 777, 600)),
        box("hdlr", ints(0, 0) + kind.toByteArray() + ints(0, 0, 0) + "SECRET phone\u0000".toByteArray()),
        box("minf", box("stbl", box("stsz", ints(0, 0, sizes.size, *sizes)), box("stsc", ints(0, 1, 1, sizes.size, 1)), box("stco", ints(0, 1, at))))), box("udta", "SECRET".toByteArray()))
    private fun ByteArray.has(s: String) = String(this, Charsets.ISO_8859_1).contains(s)

    @Test fun videosLoseWhatTellsWhoMadeThem() {
        val head = box("ftyp", "isom".toByteArray() + ints(0))
        val at = head.size + 8
        val film = head + box("mdat", "PICTURES".toByteArray() + "SECRETplace".toByteArray() + "SOUND".toByteArray()) + box("moov",
            box("mvhd", ints(0, 777, 777, 600)), track("vide", at, 5, 3), track("mebx", at + 8, 6, 5), track("soun", at + 19, 5),
            box("udta", box("©xyz", "SECRET+45.6".toByteArray())), box("meta", "SECRET".toByteArray())) + box("uuid", "SECRET".toByteArray())
        val clean = LinkVideo.clean(film)!!
        assertEquals(film.size, clean.size)
        for (s in listOf("SECRET", "mebx", "udta", "meta", "©xyz", "uuid")) assertFalse(s, clean.has(s))
        assertFalse(clean.has(String(ints(777), Charsets.ISO_8859_1)))
        for (s in listOf("PICTURES", "SOUND", "vide", "soun")) assertTrue(s, clean.has(s))
        assertTrue("the original is not touched", film.has("SECRET"))
        assertArrayEquals(clean, LinkVideo.clean(clean))
        assertNull(LinkVideo.clean("hello, this is not a film".toByteArray()))
        val random = java.util.Random(2)
        for (cut in 1 until film.size) LinkVideo.clean(film.copyOf(cut)) // damaged: null, never an exception
        repeat(3000) { LinkVideo.clean(film.clone().also { d -> d[random.nextInt(d.size)] = random.nextInt().toByte() }) }
    }
}
