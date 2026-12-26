package com.amdesigndevelopment.screept

import java.io.ByteArrayOutputStream

/**
 * Takes out of a picture what tells who took it, where, when and with what (EXIF, GPS, XMP, comments, thumbnails, the video of
 * a "motion photo"), without touching the image: the pixels are copied as they are. Only what is known to be needed to draw it is
 * kept, so a kind of metadata nobody thought of is dropped too.
 */
object Metadata {

    /** @return the picture without metadata, or null when it is not one of these formats or it is damaged */
    fun clean(d: ByteArray): ByteArray? = try {
        when {
            at(d, 0, 0xFF, 0xD8, 0xFF) -> jpeg(d)
            at(d, 0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> png(d)
            text(d, 0) == "RIFF" && text(d, 8) == "WEBP" -> webp(d)
            else -> null
        }
    } catch (e: IndexOutOfBoundsException) { null } catch (e: IllegalArgumentException) { null }

    private fun at(d: ByteArray, i: Int, vararg bytes: Int) = d.size >= i + bytes.size && bytes.indices.all { d[i + it].toInt() and 0xFF == bytes[it] }
    private fun text(d: ByteArray, i: Int) = if (d.size < i + 4) "" else String(d, i, 4, Charsets.ISO_8859_1)
    private fun u8(d: ByteArray, i: Int) = d[i].toInt() and 0xFF
    private fun u16(d: ByteArray, i: Int) = (u8(d, i) shl 8) or u8(d, i + 1)
    private fun u32(d: ByteArray, i: Int) = (u16(d, i) shl 16) or u16(d, i + 2)

    private fun jpeg(d: ByteArray): ByteArray? {
        val out = ByteArrayOutputStream(d.size)
        out.write(d, 0, 2)
        var turned = 1
        val kept = ByteArrayOutputStream(d.size)
        var i = 2
        while (true) {
            if (u8(d, i) != 0xFF) return null
            while (u8(d, i + 1) == 0xFF) i++ // fill bytes
            val marker = u8(d, i + 1)
            if (marker == 0xD9) { // what follows the end is another picture, or a video: not copied
                if (turned != 1) out.write(orientation(turned))
                kept.writeTo(out)
                out.write(0xFF); out.write(0xD9)
                return out.toByteArray()
            }
            val size = u16(d, i + 2)
            if (size < 2 || i + 2 + size > d.size) return null
            val isIcc = marker == 0xE2 && size >= 14 && String(d, i + 4, 11, Charsets.ISO_8859_1) == "ICC_PROFILE"
            val isAdobe = marker == 0xEE && size >= 7 && String(d, i + 4, 5, Charsets.ISO_8859_1) == "Adobe"
            val picture = marker in 0xC0..0xCF || marker in 0xDA..0xDF
            if (marker == 0xE1) exifOrientation(d, i + 4, size - 2)?.let { turned = it }
            if (picture || isIcc || isAdobe) kept.write(d, i, 2 + size)
            i += 2 + size
            if (marker == 0xDA) { // the compressed pixels, up to the next real marker
                val from = i
                while (u8(d, i) != 0xFF || u8(d, i + 1) == 0 || u8(d, i + 1) in 0xD0..0xD7) i++
                kept.write(d, from, i - from)
            }
        }
    }

    /** 1..8, or null: without it a photo taken with the phone upright would arrive lying down */
    private fun exifOrientation(d: ByteArray, from: Int, size: Int): Int? {
        if (size < 14 || String(d, from, 6, Charsets.ISO_8859_1) != "Exif\u0000\u0000") return null
        val t = from + 6
        val end = from + size
        val little = u8(d, t) == 0x49
        fun s(i: Int) = if (i + 2 > end) 0 else if (little) u8(d, i) or (u8(d, i + 1) shl 8) else u16(d, i)
        fun l(i: Int) = if (little) s(i) or (s(i + 2) shl 16) else (s(i) shl 16) or s(i + 2)
        val ifd = t + l(t + 4)
        if (ifd < t || ifd >= end) return null
        for (n in 0 until s(ifd)) {
            val e = ifd + 2 + n * 12
            if (e + 12 > end) return null
            if (s(e) == 0x0112) return s(e + 8).takeIf { it in 1..8 }
        }
        return null
    }

    private fun orientation(value: Int) = byteArrayOf(-1, 0xE1.toByte(), 0, 34) + "Exif\u0000\u0000MM\u0000*".toByteArray(Charsets.ISO_8859_1) +
        byteArrayOf(0, 0, 0, 8, 0, 1, 0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, value.toByte(), 0, 0, 0, 0, 0, 0)

    private val pngNeeded = setOf("IHDR", "PLTE", "IDAT", "IEND", "tRNS", "gAMA", "cHRM", "sRGB", "iCCP", "sBIT", "cICP", "acTL", "fcTL", "fdAT")

    private fun png(d: ByteArray): ByteArray? {
        val out = ByteArrayOutputStream(d.size)
        out.write(d, 0, 8)
        var i = 8
        while (true) {
            val size = u32(d, i)
            if (size < 0 || size > d.size - i - 12) return null
            val name = text(d, i + 4)
            if (name in pngNeeded) out.write(d, i, size + 12)
            if (name == "IEND") return out.toByteArray()
            i += size + 12
        }
    }

    private val webpNeeded = setOf("VP8 ", "VP8L", "VP8X", "ALPH", "ANIM", "ANMF", "ICCP")

    private fun webp(d: ByteArray): ByteArray? {
        fun le(i: Int) = u8(d, i) or (u8(d, i + 1) shl 8) or (u8(d, i + 2) shl 16) or (u8(d, i + 3) shl 24)
        val body = ByteArrayOutputStream(d.size)
        val end = minOf(d.size.toLong(), le(4).toLong() + 8).toInt()
        var i = 12
        while (i + 8 <= end) {
            val size = le(i + 4)
            if (size < 0 || size > end - i - 8) return null
            val whole = minOf(8 + size + (size and 1), end - i)
            val name = text(d, i)
            if (name in webpNeeded) {
                val chunk = d.copyOfRange(i, i + whole)
                if (name == "VP8X") chunk[8] = (chunk[8].toInt() and 0x0C.inv()).toByte() // "has EXIF", "has XMP"
                body.write(chunk)
            }
            i += whole
        }
        if (body.size() == 0) return null
        val size = body.size() + 4
        return "RIFF".toByteArray() + byteArrayOf(size.toByte(), (size shr 8).toByte(), (size shr 16).toByte(), (size shr 24).toByte()) +
            "WEBP".toByteArray() + body.toByteArray()
    }
}
