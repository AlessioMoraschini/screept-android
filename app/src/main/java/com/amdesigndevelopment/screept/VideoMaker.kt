package com.amdesigndevelopment.screept

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import screept.crypter.link.LinkVideo
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What is known of a video before touching it. [width] and [height] are as it is seen */
class VideoInfo(val width: Int, val height: Int, val millis: Long, val bytes: Long, val fps: Int)

/**
 * Videos on their way out: shorter, smaller, cut, turned, without sound. Only with what Android has inside (decoder, GL, encoder,
 * muxer). The sound is copied as it is. When only the end is cut, or the sound goes away, the pictures are copied too.
 */
object VideoMaker {
    /** The longest side */
    val SIDES = listOf(0, 1920, 1280, 854, 640)
    private const val WAIT = 10_000L

    fun info(context: Context, uri: Uri, bytes: Long): VideoInfo? = try {
        MediaMetadataRetriever().useIt { r ->
            r.setDataSource(context, uri)
            fun n(key: Int) = r.extractMetadata(key)?.toFloatOrNull()?.toInt() ?: 0
            val w = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val h = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            val sideways = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0
            val millis = n(MediaMetadataRetriever.METADATA_KEY_DURATION).toLong()
            val frames = if (Build.VERSION.SDK_INT >= 28) n(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT) else 0
            if (w <= 0 || h <= 0 || millis <= 0) null
            else VideoInfo(if (sideways) h else w, if (sideways) w else h, millis, bytes, if (frames > 0) (frames * 1000L / millis).toInt().coerceIn(1, 240) else 30)
        }
    } catch (e: Exception) { null }

    fun <T> MediaMetadataRetriever.useIt(work: (MediaMetadataRetriever) -> T): T = try { work(this) } finally { release() }

    /** Of what is seen after the cut: even numbers, as the encoders want */
    fun size(info: VideoInfo, e: Edit, side: Int): Pair<Int, Int> {
        val sideways = e.turns % 2 == 1
        val a = e.seenArea
        val w = a.width * if (sideways) info.height else info.width
        val h = a.height * if (sideways) info.width else info.height
        val scale = if (side > 0) min(1f, side / max(w, h)) else 1f
        return max(16, (w * scale / 2).roundToInt() * 2) to max(16, (h * scale / 2).roundToInt() * 2)
    }

    fun bitrate(info: VideoInfo, w: Int, h: Int): Int {
        val wanted = w.toLong() * h * min(info.fps, 30) * 0.085
        val source = info.bytes * 8000 / info.millis // smaller than it was, never bigger
        val part = w.toDouble() * h / (info.width.toDouble() * info.height)
        return min(wanted, max(source * min(1.0, part * 1.4), 150_000.0)).toInt().coerceIn(150_000, 20_000_000)
    }

    fun encodes(e: Edit, side: Int, info: VideoInfo) = e.redrawn || e.from > 0 || side in 1 until max(info.width, info.height)

    /** How big it will be, more or less */
    fun estimate(info: VideoInfo, e: Edit, side: Int): Long {
        val millis = (if (e.to > 0) e.to else info.millis) - e.from
        if (!encodes(e, side, info)) return info.bytes * millis / info.millis
        val (w, h) = size(info, e, side)
        return (bitrate(info, w, h) + if (e.mute) 0 else 128_000) * millis / 8000
    }

    /** [side], or the biggest one under it with which this video stays in [limit]: each video has its own, a big one does not shrink the others */
    fun fit(info: VideoInfo, e: Edit, side: Int, limit: Long): Int =
        if (estimate(info, e, side) <= limit) side
        else SIDES.drop(1).firstOrNull { (side == 0 || it < side) && it < max(info.width, info.height) && estimate(info, e, it) <= limit * 9 / 10 } ?: SIDES.last()

    /**
     * When it comes out bigger than [limit] it is made again, smaller: encoders do not keep to the size they are asked for.
     * @param progress from 0 to 1; false stops the work
     * @return the video, always without metadata
     */
    fun make(context: Context, uri: Uri, info: VideoInfo, e: Edit, side: Int, limit: Long, progress: (Float) -> Boolean): ByteArray {
        var now = side
        while (true) try {
            return once(context, uri, info, e, now, limit, progress)
        } catch (big: TooBig) {
            val (w, h) = size(info, e, now)
            now = SIDES.firstOrNull { it in 1 until max(w, h) } ?: throw big
        }
    }

    private fun once(context: Context, uri: Uri, info: VideoInfo, e: Edit, side: Int, limit: Long, progress: (Float) -> Boolean): ByteArray {
        val dir = File(context.cacheDir, Files.SHARED).apply { mkdirs() }
        val file = File(dir, "making-" + UUID.randomUUID())
        RandomAccessFile(file, "rw").use { raw ->
            file.delete() // it stays only as long as it is open: whatever happens nothing is left on the disk
            val muxer = MediaMuxer(raw.fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                Work(context, uri, info, e, side, muxer, limit, progress).run()
            } finally {
                try { muxer.release() } catch (stopped: IllegalStateException) { /* nothing was written */ }
            }
            if (raw.length() > limit) throw TooBig()
            val data = ByteArray(raw.length().toInt())
            raw.seek(0)
            raw.readFully(data)
            return LinkVideo.clean(data) ?: throw IOException("Not cleaned")
        }
    }

    class TooBig : IOException()

    private class Work(val context: Context, val uri: Uri, val info: VideoInfo, val e: Edit, val side: Int, val muxer: MediaMuxer, val limit: Long, val progress: (Float) -> Boolean) {
        val from = e.from * 1000
        val to = if (e.to > 0) e.to * 1000 else Long.MAX_VALUE
        val length = (if (e.to > 0) e.to else info.millis) * 1000 - from
        var written = 0L
        val buffer: ByteBuffer = ByteBuffer.allocateDirect(4 * 1024 * 1024)

        fun source(kind: String): Pair<MediaExtractor, MediaFormat>? {
            val x = MediaExtractor()
            x.setDataSource(context, uri, null)
            for (i in 0 until x.trackCount) {
                val f = x.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)!!.startsWith(kind)) {
                    x.selectTrack(i)
                    return x to f
                }
            }
            x.release()
            return null
        }

        fun write(track: Int, data: ByteBuffer, b: MediaCodec.BufferInfo) {
            written += b.size
            if (written > limit) throw TooBig()
            muxer.writeSampleData(track, data, b)
        }

        fun tell(time: Long) { if (!progress((time.toFloat() / length).coerceIn(0f, 1f))) throw CancellationException() }

        fun run() {
            val (video, format) = source("video/") ?: throw IOException("No pictures")
            val sound = if (e.mute) null else source("audio/")
            try {
                if (encodes(e, side, info)) encode(video, format, sound) else {
                    val v = muxer.addTrack(format)
                    val a = sound?.let { muxer.addTrack(it.second) }
                    if (format.containsKey(MediaFormat.KEY_ROTATION)) muxer.setOrientationHint(format.getInteger(MediaFormat.KEY_ROTATION))
                    muxer.start()
                    copy(video, v, true)
                    if (a != null) copy(sound.first, a, false)
                }
                muxer.stop()
            } finally {
                video.release()
                sound?.first?.release()
            }
        }

        fun copy(x: MediaExtractor, track: Int, tells: Boolean) {
            if (from > 0) x.seekTo(from, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val b = MediaCodec.BufferInfo()
            while (true) {
                val time = x.sampleTime
                val size = if (time < 0) -1 else x.readSampleData(buffer, 0)
                if (size < 0) return
                if (time in from until to) {
                    b.set(0, size, time - from, if (x.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    write(track, buffer, b)
                    if (tells) tell(b.presentationTimeUs)
                } else if (!tells && time >= to) return // the pictures may come out of order
                x.advance()
            }
        }

        fun encode(x: MediaExtractor, format: MediaFormat, sound: Pair<MediaExtractor, MediaFormat>?) {
            val hint = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0
            format.setInteger(MediaFormat.KEY_ROTATION, 0) // turned here, with the rest
            if (Build.VERSION.SDK_INT >= 31) format.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            var decoder: MediaCodec? = null
            var screen: Screen? = null
            var surface: Surface? = null
            try {
                val (w, h) = fitting(encoder, size(info, e, side))
                val wanted = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE, bitrate(info, w, h))
                    setInteger(MediaFormat.KEY_FRAME_RATE, min(info.fps, 30))
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
                }
                encoder.configure(wanted, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                surface = encoder.createInputSurface()
                encoder.start()
                screen = Screen(surface, w, h, e, hint)
                decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
                decoder.configure(format, screen.input, null, 0)
                decoder.start()
                pump(x, decoder, encoder, screen, sound)
            } finally {
                try { decoder?.release() } catch (ignored: IllegalStateException) { }
                screen?.release()
                encoder.release()
                surface?.release()
            }
        }

        /** The nearest size this encoder takes */
        fun fitting(encoder: MediaCodec, size: Pair<Int, Int>): Pair<Int, Int> {
            val can = encoder.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities
            var (w, h) = size
            repeat(20) {
                val a = max(2, w / can.widthAlignment * can.widthAlignment)
                val b = max(2, h / can.heightAlignment * can.heightAlignment)
                if (can.isSizeSupported(a, b)) return a to b
                val small = w < can.supportedWidths.lower || h < can.supportedHeights.lower
                w = (w * if (small) 1.25f else 0.85f).roundToInt()
                h = (h * if (small) 1.25f else 0.85f).roundToInt()
            }
            throw IOException("Size not supported: ${size.first}x${size.second}")
        }

        fun pump(x: MediaExtractor, decoder: MediaCodec, encoder: MediaCodec, screen: Screen, sound: Pair<MediaExtractor, MediaFormat>?) {
            x.seekTo(from, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val gap = 1_000_000L / 31 // a video at 60 pictures a second leaves with 30
            val b = MediaCodec.BufferInfo()
            var fed = false
            var decoded = false
            var last = Long.MIN_VALUE / 2
            var video = -1
            var quiet = System.nanoTime()
            while (true) {
                if (!fed) decoder.dequeueInputBuffer(0).let { i ->
                    if (i >= 0) {
                        val time = x.sampleTime
                        val size = if (time < 0) -1 else x.readSampleData(decoder.getInputBuffer(i)!!, 0)
                        // a little beyond the end: the pictures are not kept in the order they are seen
                        if (size < 0 || time > (if (to == Long.MAX_VALUE) to else to + 1_000_000)) {
                            decoder.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            fed = true
                        } else {
                            decoder.queueInputBuffer(i, 0, size, time, 0)
                            x.advance()
                        }
                    }
                }
                if (!decoded) decoder.dequeueOutputBuffer(b, 0).let { i ->
                    if (i >= 0) {
                        val time = b.presentationTimeUs
                        val shown = b.size > 0 && time in from until to && time - last >= gap
                        decoder.releaseOutputBuffer(i, shown)
                        if (shown) {
                            screen.draw((time - from) * 1000)
                            last = time
                        }
                        if (b.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            encoder.signalEndOfInputStream()
                            decoded = true
                        }
                        quiet = System.nanoTime()
                    }
                }
                val i = encoder.dequeueOutputBuffer(b, WAIT)
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    video = muxer.addTrack(encoder.outputFormat)
                    val a = sound?.let { muxer.addTrack(it.second) }
                    muxer.start()
                    if (a != null) copy(sound.first, a, false)
                } else if (i >= 0) {
                    if (b.size > 0 && b.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        write(video, encoder.getOutputBuffer(i)!!, b)
                        tell(b.presentationTimeUs)
                    }
                    encoder.releaseOutputBuffer(i, false)
                    if (b.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    quiet = System.nanoTime()
                }
                if (System.nanoTime() - quiet > 15_000_000_000L) throw IOException("The video codec of this phone stopped")
            }
        }
    }

    /** Between the decoder and the encoder: every picture is drawn turned, cut and smaller */
    private class Screen(to: Surface, val w: Int, val h: Int, e: Edit, hint: Int) {
        private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        private val context: android.opengl.EGLContext
        private val window: android.opengl.EGLSurface
        private val texture = IntArray(1)
        private val frames: SurfaceTexture
        private val thread = HandlerThread("video-frames").apply { start() }
        private val arrived = Semaphore(0)
        private val program: Int
        private val corners: ByteBuffer
        private val turn = FloatArray(16)
        private val colors = e.colors()
        val input: Surface

        init {
            val v = IntArray(2)
            check(EGL14.eglInitialize(display, v, 0, v, 1))
            val config = arrayOfNulls<EGLConfig>(1)
            EGL14.eglChooseConfig(display, intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGLExt.EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE), 0, config, 0, 1, v, 0)
            context = EGL14.eglCreateContext(display, config[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            window = EGL14.eglCreateWindowSurface(display, config[0], to, intArrayOf(EGL14.EGL_NONE), 0)
            check(EGL14.eglMakeCurrent(display, window, window, context)) { "No GL" }
            program = GLES20.glCreateProgram()
            for ((type, text) in listOf(GLES20.GL_VERTEX_SHADER to VERTEX, GLES20.GL_FRAGMENT_SHADER to FRAGMENT)) {
                val s = GLES20.glCreateShader(type)
                GLES20.glShaderSource(s, text)
                GLES20.glCompileShader(s)
                GLES20.glAttachShader(program, s)
            }
            GLES20.glLinkProgram(program)
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, v, 0)
            check(v[0] != 0) { "GL: " + GLES20.glGetProgramInfoLog(program) }
            GLES20.glGenTextures(1, texture, 0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture[0])
            for (p in listOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p, GLES20.GL_LINEAR)
            for (p in listOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p, GLES20.GL_CLAMP_TO_EDGE)
            frames = SurfaceTexture(texture[0])
            frames.setOnFrameAvailableListener({ arrived.release() }, Handler(thread.looper))
            input = Surface(frames)
            // each corner of what is written, and the point of the picture (as it is stored) that goes there
            val a = e.seenArea
            val stored = Edit(turns = hint / 90 % 4)
            corners = ByteBuffer.allocateDirect(4 * 4 * 4).order(ByteOrder.nativeOrder())
            for ((x, y) in listOf(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f)) {
                val (ox, oy) = e.original(a.left + x * a.width, a.top + y * a.height)
                val (sx, sy) = stored.original(ox, oy)
                corners.putFloat(x * 2 - 1).putFloat(1 - y * 2).putFloat(sx).putFloat(1 - sy) // GL counts from the bottom
            }
        }

        fun draw(nanos: Long) {
            if (!arrived.tryAcquire(5, TimeUnit.SECONDS)) throw IOException("No picture from the decoder")
            frames.updateTexImage()
            frames.getTransformMatrix(turn)
            GLES20.glViewport(0, 0, w, h)
            GLES20.glUseProgram(program)
            for ((name, at) in listOf("place" to 0, "point" to 8)) {
                val i = GLES20.glGetAttribLocation(program, name)
                corners.position(at)
                GLES20.glVertexAttribPointer(i, 2, GLES20.GL_FLOAT, false, 16, corners)
                GLES20.glEnableVertexAttribArray(i)
            }
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "turn"), 1, false, turn, 0)
            // the matrix of the colours, 4 rows of 5 numbers with the shift out of 255
            val m = FloatArray(16)
            for (r in 0..3) for (c in 0..3) m[c * 4 + r] = colors[r * 5 + c]
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "colors"), 1, false, m, 0)
            GLES20.glUniform4f(GLES20.glGetUniformLocation(program, "shift"), colors[4] / 255, colors[9] / 255, colors[14] / 255, 0f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            EGLExt.eglPresentationTimeANDROID(display, window, nanos)
            if (!EGL14.eglSwapBuffers(display, window)) throw IOException("GL")
        }

        fun release() {
            input.release()
            frames.release()
            thread.quitSafely()
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, window)
            EGL14.eglDestroyContext(display, context)
            EGL14.eglReleaseThread()
        }

        private companion object {
            const val VERTEX = "attribute vec4 place; attribute vec4 point; uniform mat4 turn; varying vec2 at; void main() { gl_Position = place; at = (turn * point).xy; }"
            const val FRAGMENT = "#extension GL_OES_EGL_image_external : require\nprecision mediump float; varying vec2 at; uniform samplerExternalOES film; uniform mat4 colors; uniform vec4 shift; " +
                "void main() { gl_FragColor = clamp(colors * vec4(texture2D(film, at).rgb, 1.0) + shift, 0.0, 1.0); }"
        }
    }
}
