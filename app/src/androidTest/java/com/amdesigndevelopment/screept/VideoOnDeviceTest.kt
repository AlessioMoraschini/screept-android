package com.amdesigndevelopment.screept

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.media.*
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.amdesigndevelopment.screept.VideoMaker.useIt
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CancellationException

/** Videos made by the phone itself: four coloured quarters, a sound, a place. What is seen after each change is looked at */
@RunWith(AndroidJUnit4::class)
class VideoOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "video-test").apply { deleteRecursively(); mkdirs() }
    private val red = Color.RED; private val green = Color.GREEN; private val blue = Color.BLUE; private val white = Color.WHITE

    private fun drain(c: MediaCodec, end: Boolean, out: (java.nio.ByteBuffer, MediaCodec.BufferInfo) -> Unit, format: (MediaFormat) -> Unit) {
        val b = MediaCodec.BufferInfo()
        while (true) {
            val i = c.dequeueOutputBuffer(b, if (end) 100_000 else 0)
            if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) format(c.outputFormat)
            else if (i >= 0) {
                if (b.size > 0 && b.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) out(c.getOutputBuffer(i)!!, b)
                val last = b.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                c.releaseOutputBuffer(i, false)
                if (last) return
            } else if (!end) return
        }
    }

    private class Piece(val data: ByteArray, val info: MediaCodec.BufferInfo)

    /** 640x360, 4 s; red green / blue white, stored so and shown turned by [hint] */
    private fun film(hint: Int, k: Int = 1): Uri {
        val video = ArrayList<Piece>(); var vf: MediaFormat? = null
        val v = MediaCodec.createEncoderByType("video/avc")
        v.configure(MediaFormat.createVideoFormat("video/avc", 640 * k, 360 * k).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 3_000_000); setInteger(MediaFormat.KEY_FRAME_RATE, 25); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        v.start()
        fun keep(to: ArrayList<Piece>) = { d: java.nio.ByteBuffer, b: MediaCodec.BufferInfo -> to += Piece(ByteArray(b.size).also { d.position(b.offset); d.get(it) }, MediaCodec.BufferInfo().apply { set(0, b.size, b.presentationTimeUs, b.flags) }) }
        val drawn = arrayOfNulls<ByteArray>(3)
        for (n in 0 until 100) {
            val i = v.dequeueInputBuffer(2_000_000)
            val image = v.getInputImage(i)!!
            for ((p, plane) in image.planes.withIndex()) {
                val before = drawn[p]
                if (before != null) { plane.buffer.put(before, 0, minOf(before.size, plane.buffer.remaining())); continue } // a point at a time is slow
                val step = if (p == 0) 1 else 2
                for (y in 0 until 360 * k / step) for (x in 0 until 640 * k / step) {
                    val c = if (y < 180 * k / step) (if (x < 320 * k / step) red else green) else if (x < 320 * k / step) blue else white
                    val r = Color.red(c); val g = Color.green(c); val b = Color.blue(c)
                    val value = when (p) { 0 -> 16 + (66 * r + 129 * g + 25 * b) / 256; 1 -> 128 + (-38 * r - 74 * g + 112 * b) / 256; else -> 128 + (112 * r - 94 * g - 18 * b) / 256 }
                    plane.buffer.put(y * plane.rowStride + x * plane.pixelStride, value.toByte())
                }
            }
            if (n == 0) for ((p, plane) in image.planes.withIndex()) drawn[p] = plane.buffer.duplicate().let { d -> d.rewind(); ByteArray(d.remaining()).also(d::get) }
            v.queueInputBuffer(i, 0, 640 * k * 360 * k * 3 / 2, n * 40_000L, if (n == 99) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
            drain(v, n == 99, keep(video)) { vf = it }
        }
        v.release()
        val sound = ArrayList<Piece>(); var af: MediaFormat? = null
        val a = MediaCodec.createEncoderByType("audio/mp4a-latm")
        a.configure(MediaFormat.createAudioFormat("audio/mp4a-latm", 44100, 1).apply { setInteger(MediaFormat.KEY_BIT_RATE, 64000); setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC) }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        a.start()
        val chunks = 4 * 44100 / 1024
        for (n in 0..chunks) {
            val i = a.dequeueInputBuffer(2_000_000)
            val b = a.getInputBuffer(i)!!
            repeat(1024) { b.putShort((Math.sin((n * 1024 + it) * 0.06) * 9000).toInt().toShort()) }
            a.queueInputBuffer(i, 0, 2048, n * 1024 * 1_000_000L / 44100, if (n == chunks) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
            drain(a, n == chunks, keep(sound)) { af = it }
        }
        a.release()
        val file = File(dir, "film$hint-$k.mp4")
        val m = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        m.setLocation(45.65f, 9.6f); m.setOrientationHint(hint)
        val vt = m.addTrack(vf!!); val at = m.addTrack(af!!)
        m.start()
        for (p in video) m.writeSampleData(vt, java.nio.ByteBuffer.wrap(p.data), p.info)
        for (p in sound) m.writeSampleData(at, java.nio.ByteBuffer.wrap(p.data), p.info)
        m.stop(); m.release()
        return Uri.fromFile(file)
    }

    private class Seen(val w: Int, val h: Int, val millis: Long, val quarters: List<Int>, val place: String?, val sound: Boolean, val rotation: String?)

    private fun look(data: ByteArray): Seen {
        val f = File(dir, "out.mp4").apply { writeBytes(data) }
        return MediaMetadataRetriever().useIt { r ->
            r.setDataSource(f.path)
            val b = r.getFrameAtTime(500_000, MediaMetadataRetriever.OPTION_CLOSEST)!!
            fun near(x: Float, y: Float) = b.getPixel((b.width * x).toInt(), (b.height * y).toInt()).let { c ->
                listOf(red, green, blue, white).minBy { Math.abs(Color.red(c) - Color.red(it)) + Math.abs(Color.green(c) - Color.green(it)) + Math.abs(Color.blue(c) - Color.blue(it)) } }
            Seen(b.width, b.height, r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong(),
                listOf(near(.2f, .2f), near(.8f, .2f), near(.2f, .8f), near(.8f, .8f)), r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION),
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != null, r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION))
        }
    }

    private fun make(uri: Uri, e: Edit, side: Int, limit: Long = 50_000_000): ByteArray {
        val bytes = File(uri.path!!).length()
        val info = VideoMaker.info(context, uri, bytes)!!
        val t = System.currentTimeMillis()
        return VideoMaker.make(context, uri, info, e, side, limit) { true }.also {
            Log.i("VideoTest", "$e $side: $bytes -> ${it.size} (said ${VideoMaker.estimate(info, e, side)}) in ${System.currentTimeMillis() - t} ms")
            assertFalse(String(it, Charsets.ISO_8859_1).contains("com.android"))
        }
    }

    @Test fun turnedCutSmallerShorter() {
        val straight = film(0)
        assertNotNull(look(File(straight.path!!).readBytes()).place)
        look(make(straight, Edit(), 320)).let { s ->
            assertEquals(320 to 180, s.w to s.h); assertEquals(listOf(red, green, blue, white), s.quarters)
            assertNull(s.place); assertTrue(s.sound); assertEquals(4000.0, s.millis.toDouble(), 150.0)
        }
        assertEquals(listOf(blue, red, white, green), look(make(straight, Edit().turned(), 0)).also { assertEquals(360 to 640, it.w to it.h) }.quarters)
        assertEquals(listOf(green, red, white, blue), look(make(straight, Edit().flipped(), 0)).quarters)
        look(make(straight, Edit(area = Area(0.5f, 0f, 1f, 1f), from = 1000, to = 2500, mute = true), 0)).let { s ->
            assertEquals(320 to 360, s.w to s.h); assertEquals(listOf(green, green, white, white), s.quarters)
            assertFalse(s.sound); assertEquals(1500.0, s.millis.toDouble(), 120.0)
        }
    }

    @Test fun filmedWithThePhoneUpright() {
        val upright = film(90) // seen: blue red / white green
        look(make(upright, Edit(), 320)).let { s ->
            assertEquals(180 to 320, s.w to s.h); assertEquals(listOf(blue, red, white, green), s.quarters); assertTrue(s.rotation == null || s.rotation == "0")
        }
        assertEquals(listOf(white, blue, green, red), look(make(upright, Edit().turned(), 0)).quarters)
        // only the end is cut: the pictures are copied, the rotation stays written in the file
        look(make(upright, Edit(to = 2000), 0)).let { s ->
            assertEquals(listOf(blue, red, white, green), s.quarters); assertNull(s.place); assertEquals(2000.0, s.millis.toDouble(), 120.0); assertTrue(s.sound)
        }
    }

    @Test fun stoppedOrTooBigLeavesNothing() {
        val uri = film(0)
        val info = VideoMaker.info(context, uri, File(uri.path!!).length())!!
        assertThrows(CancellationException::class.java) { VideoMaker.make(context, uri, info, Edit(), 320, 50_000_000) { it < 0.4f } }
        assertThrows(VideoMaker.TooBig::class.java) { make(uri, Edit(), 320, 20_000) }
        assertTrue(File(context.cacheDir, Files.SHARED).listFiles().orEmpty().none { it.name.startsWith("making") })
    }

    /** The usual case: nothing chosen, only the metadata go away */
    @Test fun untouchedKeepsThePicturesAndLosesThePlace() {
        val film = File(film(90).path!!).readBytes()
        val before = look(film)
        val after = look(screept.crypter.link.LinkVideo.clean(film)!!)
        assertNotNull(before.place); assertNull(after.place)
        assertEquals(before.quarters, after.quarters); assertEquals(before.millis, after.millis); assertEquals(before.rotation, after.rotation); assertTrue(after.sound)
    }

    @Test fun biggerThanSaidIsMadeSmaller() {
        val uri = film(0, 2)
        val full = make(uri, Edit().flipped(), 0).size
        val less = make(uri, Edit().flipped(), 854).size
        assertTrue("$less < $full", less < full - 1000)
        look(make(uri, Edit().flipped(), 0, (full + less) / 2L)).let { assertTrue("${it.w}", it.w <= 854); assertEquals(listOf(green, red, white, blue), it.quarters) }
    }

    @Test fun photosTurnedCutAndDrawn() {
        val b = Bitmap.createBitmap(800, 400, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        for ((i, color) in listOf(red, green, blue, white).withIndex()) c.drawRect(i % 2 * 400f, i / 2 * 200f, i % 2 * 400f + 400, i / 2 * 200f + 200, Paint().apply { this.color = color })
        val data = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
        fun open(r: Media.Ready) = android.graphics.BitmapFactory.decodeByteArray(r.data, 0, r.data.size)
        fun Bitmap.near(x: Float, y: Float, color: Int) = getPixel((width * x).toInt(), (height * y).toInt()).let { p -> assertTrue("%x %x".format(p, color), Math.abs(Color.red(p) - Color.red(color)) + Math.abs(Color.green(p) - Color.green(color)) + Math.abs(Color.blue(p) - Color.blue(color)) < 90) }
        open(Media.photo("a.jpg", data, Edit().turned(), 400, 90, true)!!).let { assertEquals(200 to 400, it.width to it.height); it.near(.25f, .25f, blue); it.near(.75f, .25f, red); it.near(.75f, .75f, green) }
        open(Media.photo("a.jpg", data, Edit().flipped().withSeenArea(Area(0f, 0f, 0.5f, 1f)), 0, 0, true)!!).let { assertEquals(400 to 400, it.width to it.height); it.near(.5f, .25f, green); it.near(.5f, .75f, white) }
        val drawn = Edit().turned().let { it.copy(strokes = listOf(Stroke(Color.BLACK, 0.1f, it.original(0.1f, 0.5f).toList() + it.original(0.9f, 0.5f).toList()))) }
        open(Media.photo("a.jpg", data, drawn, 0, 0, true)!!).let { it.near(.2f, .5f, Color.BLACK); it.near(.8f, .5f, Color.BLACK); it.near(.25f, .25f, blue) }
        assertArrayEquals("not touched", data, Media.photo("a.jpg", data, Edit(), 0, 0, false)!!.data)
        assertTrue(Media.photo("a.jpg", data, Edit(), 0, 0, true)!!.name.startsWith("photo-"))
    }
}
