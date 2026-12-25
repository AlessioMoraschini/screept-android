package com.amdesigndevelopment.screept

import screept.crypter.engine.Identity
import screept.crypter.engine.SecureLink
import screept.crypter.link.LinkHistory
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * The saved conversations: the log is the engine's [LinkHistory]. Attachments are different from the desktop, where they are
 * all read in memory with the log: here each one is its own file, sealed in pieces with the same key and opened only when
 * it is looked at. The log keeps its name and, in place of the text, "blob|size".
 */
class Archive(private val dir: File, identity: Identity) {

    private val history = LinkHistory(dir, identity)
    private val rewriteDir = File(dir, "rewrite")
    private val key = SecureLink.historyKey(identity)
    private val blobs = File(dir, "blobs").apply { mkdirs() }
    private val identityForRewrite = identity

    fun load(contactId: String): List<Msg> = history.load(contactId).map { e ->
        if (e.isFile) {
            val (blob, size) = e.text.split('|').let { it[0] to (it.getOrNull(1)?.toLongOrNull() ?: 0L) }
            val there = blob.isNotEmpty() && blobFile(blob).isFile
            Msg(e.mine, e.time, "", FileRef(e.fileName, size, blob.takeIf { there }))
        } else Msg(e.mine, e.time, e.text)
    }

    fun append(contactId: String, msgs: List<Msg>) = history.append(contactId, msgs.map(::entry), null)

    /** The log without the lines taken out: written apart and moved over the old one, so a crash never loses it */
    fun rewrite(contactId: String, msgs: List<Msg>) {
        val fresh = LinkHistory(rewriteDir, identityForRewrite)
        fresh.delete(contactId)
        if (msgs.isEmpty()) {
            history.delete(contactId)
            return
        }
        fresh.append(contactId, msgs.map(::entry), null)
        val log = rewriteDir.listFiles()!!.single { it.name.endsWith(".hist") }
        Files.move(log.toPath(), File(dir, log.name).toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    fun delete(contactId: String) = history.delete(contactId)

    private fun entry(m: Msg) =
        LinkHistory.Entry(m.mine, m.time, if (m.file == null) m.text else "${m.file.blob.orEmpty()}|${m.file.size}", m.file?.name, null)

    // ------------------------------------------------------------------------------------------ attachments

    private fun blobFile(id: String) = File(blobs, UUID.fromString(id).toString())

    fun put(data: ByteArray): String {
        val id = UUID.randomUUID().toString()
        val tmp = File(blobs, "$id.tmp")
        tmp.outputStream().buffered().use { seal(key, data, it) }
        if (!tmp.renameTo(blobFile(id))) throw IOException("Cannot create $id")
        return id
    }

    fun copyTo(blob: String, out: OutputStream) = blobFile(blob).inputStream().buffered().use { open(key, it, out) }

    fun drop(blob: String) {
        blobFile(blob).delete()
    }

    /** Attachments no line speaks of any more (a chat that was not saved, or a crash half way) */
    fun sweep(used: Set<String>) {
        blobs.listFiles()?.filter { it.name !in used }?.forEach { it.delete() }
    }

    companion object {
        private const val PIECE = 512 * 1024

        /** Each piece carries its number and whether it is the last: pieces cannot be cut, swapped or repeated unseen */
        fun seal(key: ByteArray, data: ByteArray, out: OutputStream) {
            val d = DataOutputStream(out)
            var from = 0
            var index = 0
            do {
                val n = minOf(PIECE, data.size - from)
                val piece = ByteBuffer.allocate(5 + n).putInt(index++).put(if (from + n == data.size) 1 else 0).put(data, from, n).array()
                val sealed = SecureLink.sealLocal(key, piece)
                d.writeInt(sealed.size)
                d.write(sealed)
                from += n
            } while (from < data.size)
            d.flush()
        }

        fun open(key: ByteArray, input: InputStream, out: OutputStream) {
            val d = DataInputStream(input)
            var index = 0
            while (true) {
                val size = try { d.readInt() } catch (e: EOFException) { throw IOException("Damaged file", e) }
                if (size !in 1..PIECE + 1024) throw IOException("Damaged file")
                val plain = SecureLink.openLocal(key, ByteArray(size).also { d.readFully(it) })
                val b = ByteBuffer.wrap(plain)
                if (b.getInt() != index++) throw IOException("Damaged file")
                val last = b.get().toInt() == 1
                out.write(plain, 5, plain.size - 5)
                if (last) return
            }
        }
    }
}
