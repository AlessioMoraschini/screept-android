package com.amdesigndevelopment.screept

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import android.os.Parcelable
import kotlinx.parcelize.Parcelize
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/** A part of a picture, from 0 to 1 */
@Parcelize
data class Area(val left: Float = 0f, val top: Float = 0f, val right: Float = 1f, val bottom: Float = 1f) : Parcelable {
    val width get() = right - left
    val height get() = bottom - top
    val whole get() = left <= 0f && top <= 0f && right >= 1f && bottom >= 1f
}

/** A line drawn with the finger: x, y, x, y... from 0 to 1 in the picture as it was taken; the width is a part of its longest side */
@Parcelize
data class Stroke(val color: Int, val width: Float, val points: List<Float>) : Parcelable

/**
 * What the user changed of a photo or a video. Everything is kept in the measures of the original, so nothing is lost by
 * turning it more times or changing one's mind.
 */
@Parcelize
data class Edit(
    /** Quarters of a turn to the right, then mirrored if [flip] */
    val turns: Int = 0, val flip: Boolean = false, val area: Area = Area(),
    /** From -1 to 1 */
    val light: Float = 0f, val contrast: Float = 0f, val colour: Float = 0f,
    val strokes: List<Stroke> = emptyList(),
    /** Only of a video: from and to in milliseconds (0 = the end), and without sound */
    val from: Long = 0, val to: Long = 0, val mute: Boolean = false,
) : Parcelable {
    /** The picture itself is another one: it must be encoded again */
    val redrawn get() = turns != 0 || flip || !area.whole || light != 0f || contrast != 0f || colour != 0f || strokes.isNotEmpty()

    fun turned() = copy(turns = Math.floorMod(turns + if (flip) -1 else 1, 4))
    fun flipped() = copy(flip = !flip)

    /** From the original to what is seen, both from 0 to 1 */
    fun seen(x: Float, y: Float): Pair<Float, Float> {
        val (a, b) = when (turns) { 1 -> 1 - y to x; 2 -> 1 - x to 1 - y; 3 -> y to 1 - x; else -> x to y }
        return (if (flip) 1 - a else a) to b
    }

    fun original(x: Float, y: Float): Pair<Float, Float> {
        val a = if (flip) 1 - x else x
        return when (turns) { 1 -> y to 1 - a; 2 -> 1 - a to 1 - y; 3 -> 1 - y to a; else -> a to y }
    }

    private fun Area.through(f: (Float, Float) -> Pair<Float, Float>): Area {
        val (a, b) = f(left, top)
        val (c, d) = f(right, bottom)
        return Area(minOf(a, c), minOf(b, d), maxOf(a, c), maxOf(b, d))
    }

    /** The chosen part as it is seen */
    val seenArea get() = area.through(::seen)
    fun withSeenArea(a: Area) = copy(area = a.through(::original))

    fun colors(): FloatArray {
        val m = ColorMatrix().apply { setSaturation(1 + colour) }
        val c = 1 + contrast * if (contrast > 0) 1f else 0.7f
        val shift = 128 * (1 - c) + light * 90
        m.postConcat(ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, shift, 0f, c, 0f, 0f, shift, 0f, 0f, c, 0f, shift, 0f, 0f, 0f, 1f, 0f)))
        return m.array
    }
}

/** Something chosen to be sent, and what was changed of it */
class Outgoing(val uri: Uri, val kind: Media.Kind, val edit: Edit)

/** Photos on their way out: turned, cut, drawn on, smaller, without what the camera wrote in them */
object Media {
    /** Beyond this a phone has not the memory to turn a picture */
    private const val MOST_SIDE = 4096
    val SIDES = listOf(0, 2560, 1600, 1024)
    val QUALITIES = listOf(0, 90, 75, 55)

    enum class Kind { PHOTO, VIDEO, OTHER }

    /** One thing to send: ready, with the name it leaves with */
    class Ready(val name: String, val data: ByteArray)

    fun kind(context: Context, uri: Uri, name: String): Kind {
        val type = context.contentResolver.getType(uri)?.takeIf { it != "application/octet-stream" } ?: Files.mime(name)
        return if (type.startsWith("image/") && !type.startsWith("image/svg") && type != "image/gif") Kind.PHOTO else if (type.startsWith("video/")) Kind.VIDEO else Kind.OTHER
    }

    fun fresh(what: String) = what + "-" + UUID.randomUUID().toString().take(6)

    /** @return null when it cannot be read, or when what must be taken out could not be */
    fun photo(name: String, data: ByteArray, e: Edit, side: Int, quality: Int, clean: Boolean): Ready? {
        if (!e.redrawn && side == 0 && quality == 0) return if (clean) Files.anonymous(name, data)?.let { Ready(it.first, it.second) } else Ready(name, data)
        val source = decode(data, if (side == 0) MOST_SIDE else side) ?: return null
        val out = draw(source, e, side)
        val png = quality == 0 && out.hasAlpha() && data.size > 3 && data[1] == 'P'.code.toByte()
        val bytes = ByteArrayOutputStream()
        if (png) out.compress(Bitmap.CompressFormat.PNG, 100, bytes) else out.compress(Bitmap.CompressFormat.JPEG, if (quality == 0) 92 else quality, bytes)
        val plain = !e.redrawn && !clean && bytes.size() >= data.size
        if (plain) return Ready(name, data) // it was already smaller than this
        if (!e.redrawn && clean && bytes.size() >= data.size) Files.anonymous(name, data)?.takeIf { it.second.size <= bytes.size() }?.let { return Ready(it.first, it.second) }
        return Ready((if (clean) fresh("photo") else name.substringBeforeLast('.')) + if (png) ".png" else ".jpg", bytes.toByteArray())
    }

    /** As big as it is needed, or as this phone can hold */
    fun decode(data: ByteArray, side: Int): Bitmap? = Files.decode(data, side) ?: if (side > 1600) Files.decode(data, 1600) else null

    fun draw(source: Bitmap, e: Edit, side: Int): Bitmap {
        val sideways = e.turns % 2 == 1
        val wide = if (sideways) source.height else source.width
        val high = if (sideways) source.width else source.height
        val part = e.seenArea
        val w = part.width * wide
        val h = part.height * high
        val scale = if (side in 1 until max(w, h).toInt()) side / max(w, h) else 1f
        val out = Bitmap.createBitmap(max(1, (w * scale).roundToInt()), max(1, (h * scale).roundToInt()), Bitmap.Config.ARGB_8888)
        out.setHasAlpha(source.hasAlpha())
        val canvas = Canvas(out)
        val to = Matrix().apply {
            postTranslate(-source.width / 2f, -source.height / 2f)
            postRotate(90f * e.turns)
            if (e.flip) postScale(-1f, 1f)
            postTranslate(wide / 2f - part.left * wide, high / 2f - part.top * high)
            postScale(scale, scale)
        }
        canvas.concat(to)
        canvas.drawBitmap(source, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { if (e.light != 0f || e.contrast != 0f || e.colour != 0f) colorFilter = ColorMatrixColorFilter(e.colors()) })
        for (s in e.strokes) canvas.drawPath(path(s, source.width.toFloat(), source.height.toFloat()), pen(s, max(source.width, source.height).toFloat()))
        return out
    }

    fun pen(s: Stroke, longest: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = s.color; style = Paint.Style.STROKE; strokeWidth = s.width * longest; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    fun path(s: Stroke, w: Float, h: Float) = Path().apply {
        for (i in 0 until s.points.size - 1 step 2) if (i == 0) moveTo(s.points[0] * w, s.points[1] * h) else lineTo(s.points[i] * w, s.points[i + 1] * h)
        if (s.points.size == 2) lineTo(s.points[0] * w + 0.1f, s.points[1] * h) // a dot
    }
}
