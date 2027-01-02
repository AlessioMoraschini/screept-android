package com.amdesigndevelopment.screept

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.LruCache
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/** Attachments on their way out of the sealed archive: pictures on the screen, copies for other apps */
object Files {
    const val SHARED = "shared"
    /** How long the app chosen by the user has to read a copy in clear */
    private const val LEND_MILLIS = 10 * 60_000L
    /** A picture bigger than this is not decoded: a small file can hold an enormous one */
    private const val MAX_PIXELS = 200_000_000L

    private val pictures = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    fun mime(name: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"

    suspend fun picture(chat: Chat, blob: String, side: Int): Bitmap? {
        pictures.get("$blob/$side")?.let { return it }
        return try {
            val out = ByteArrayOutputStream()
            chat.copyFile(blob, out)
            decode(out.toByteArray(), side)?.also { pictures.put("$blob/$side", it) }
        } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null }
    }

    /** Nothing seen stays in the memory, nothing lent stays on the disk */
    fun forget(context: Context) {
        pictures.evictAll()
        File(context.cacheDir, SHARED).deleteRecursively()
    }

    /** The copies nobody should still be reading: the app can stay alive for days */
    fun sweepLent(context: Context) {
        File(context.cacheDir, SHARED).listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > LEND_MILLIS }?.forEach { it.deleteRecursively() }
    }

    private val CLEANED = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "bmp", "tif", "tiff", "dng", "avif")

    /**
     * A picture ready to leave: no metadata, and a name that does not tell when it was taken. A format that cannot be cleaned as it is
     * becomes a JPEG. @return null when it could not be done: then it must not be sent
     */
    fun anonymous(name: String, data: ByteArray): Pair<String, ByteArray>? {
        val type = name.substringAfterLast('.', "").lowercase()
        val fresh = "photo-" + UUID.randomUUID().toString().take(6)
        Metadata.clean(data)?.let { clean ->
            val kind = when (clean[0].toInt()) { -1 -> "jpg"; 'R'.code -> "webp"; else -> "png" }
            return "$fresh.$kind" to clean
        }
        if (type !in CLEANED && !isPicture(data)) return name to data
        if (type == "gif") return name to data // made by an app, not by a camera; it would stop moving
        val picture = decode(data, 4096) ?: return null
        return "$fresh.jpg" to ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
    }

    private fun isPicture(data: ByteArray) = BitmapFactory.Options().run {
        inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(data, 0, data.size, this)
        outWidth > 0
    }

    // ------------------------------------------------------------------------------------------- behind the chats

    private fun wallpaperFile(context: Context) = File(context.noBackupFilesDir, "wallpaper.jpg")

    /** Made again smaller: it is only looked at, and what the camera wrote in it goes away */
    fun setWallpaper(context: Context, uri: Uri): Boolean = try {
        val picture = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }?.let { decode(it, 1600) }
        picture != null && wallpaperFile(context).outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 85, it) }
    } catch (e: Exception) { false } catch (e: OutOfMemoryError) { false }

    fun wallpaper(context: Context): Bitmap? = try { BitmapFactory.decodeFile(wallpaperFile(context).path) } catch (e: OutOfMemoryError) { null }

    fun dropWallpaper(context: Context) { wallpaperFile(context).delete() }

    fun decode(data: ByteArray, side: Int): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, o)
        if (o.outWidth <= 0 || o.outWidth.toLong() * o.outHeight > MAX_PIXELS) null else {
            o.inJustDecodeBounds = false
            o.inSampleSize = Integer.highestOneBit(maxOf(1, maxOf(o.outWidth, o.outHeight) / side))
            BitmapFactory.decodeByteArray(data, 0, data.size, o)?.let { upright(it, data) }
        }
    } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null }

    private fun upright(bitmap: Bitmap, data: ByteArray): Bitmap {
        val degrees = try { ExifInterface(ByteArrayInputStream(data)).rotationDegrees } catch (e: Exception) { 0 }
        return if (degrees == 0) bitmap else
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)
    }

    /** The picture chosen for the profile: square, small, without what the camera wrote in it (place, date) */
    fun avatar(data: ByteArray): ByteArray? {
        val b = decode(data, 1024) ?: return null
        val side = minOf(b.width, b.height)
        val square = Bitmap.createBitmap(b, (b.width - side) / 2, (b.height - side) / 2, side, side)
        val small = if (side > 512) Bitmap.createScaledBitmap(square, 512, 512, true) else square
        return ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
    }

    /** A copy in clear, in a folder emptied at every start, readable only by the app chosen by the user */
    private suspend fun lend(context: Context, chat: Chat, file: FileRef): Uri {
        val dir = File(context.cacheDir, SHARED + "/" + UUID.randomUUID()).apply { mkdirs() }
        val copy = File(dir, file.name)
        copy.outputStream().buffered().use { chat.copyFile(file.blob!!, it) }
        return FileProvider.getUriForFile(context, context.packageName + ".files", copy)
    }

    suspend fun open(context: Context, chat: Chat, file: FileRef): Boolean {
        val uri = lend(context, chat, file)
        return try {
            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime(file.name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            true
        } catch (e: ActivityNotFoundException) { false }
    }

    suspend fun share(context: Context, chat: Chat, file: FileRef) {
        val uri = lend(context, chat, file)
        val send = Intent(Intent.ACTION_SEND).setType(mime(file.name)).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uri)
        context.startActivity(Intent.createChooser(send, null))
    }

    fun shareText(context: Context, text: String) =
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
}
