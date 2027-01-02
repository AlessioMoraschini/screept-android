package com.amdesigndevelopment.screept

import screept.crypter.engine.Identity
import screept.crypter.engine.SecureLink
import screept.crypter.link.LinkBackup
import screept.crypter.link.LinkHistory
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import java.util.UUID

/**
 * The saved conversations: the log is the engine's [LinkHistory]. Attachments are different from the desktop, where they are
 * all read in memory with the log: here each one is its own file, sealed in pieces with the same key and opened only when
 * it is looked at. The log keeps its name and, in place of the text, "blob|size".
 *
 * The attachments of a chat that is not saved are too big for the memory: they stay in a folder of their own, sealed with a key that
 * exists only in the memory of this run. When the app ends nobody can open them any more, and the next start deletes them.
 */
class Archive(private val dir: File, identity: Identity) {

    private val history = LinkHistory(dir, identity)
    private val key = SecureLink.historyKey(identity)
    private val blobs = File(dir, "blobs").apply { mkdirs() }
    private val passing = File(dir, "passing").apply { deleteRecursively(); mkdirs() }
    private val passingKey = ByteArray(32).also { SecureRandom().nextBytes(it) }

    /** The chats the memory has whole: read in this run, or that had nothing on the disk */
    private val whole = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** False when the disk has something that the memory does not: a log that could not be read must not be written again from the little that came after */
    fun isWhole(contactId: String) = contactId in whole || (try { history.lines(contactId).isEmpty() } catch (e: Exception) { false }).also { if (it) whole += contactId }

    fun load(contactId: String): List<Msg> = history.lines(contactId).also { whole += contactId }.map { e ->
        if (e.isFile) {
            val (blob, size) = e.text.split('|').let { it[0] to (it.getOrNull(1)?.toLongOrNull() ?: 0L) }
            val there = blob.isNotEmpty() && blobFile(blob).isFile
            Msg(e.mine, e.time, "", FileRef(e.fileName, size, blob.takeIf { there }))
        } else Msg(e.mine, e.time, e.text)
    }

    /** The conversation as it goes in a backup: every attachment with its bytes, one at a time in the memory */
    fun backup(contactId: String, out: LinkBackup.Lines) = history.lines(contactId).forEach { e ->
        val blob = e.text.substringBefore('|')
        val data = if (!e.isFile || blob.isEmpty()) null else try {
            java.io.ByteArrayOutputStream().also { copyTo(blob, it) }.toByteArray()
        } catch (gone: FileNotFoundException) { null } // anything else must not pass for a good backup
        out.line(contactId, if (e.isFile) LinkHistory.Entry(e.mine, e.time, "", e.fileName, data) else e)
    }

    /** A line of a backup, kept as this phone does */
    fun restore(contactId: String, e: LinkHistory.Entry) {
        val data = e.bytes()
        append(contactId, listOf(Msg(e.mine, e.time, e.text, if (e.isFile) FileRef(e.fileName, data?.size?.toLong() ?: 0, data?.let { put(it, true) }) else null)))
    }

    fun append(contactId: String, msgs: List<Msg>) {
        isWhole(contactId) // a new one: after this line it has something
        history.append(contactId, msgs.map(::entry), null)
    }

    /** The log without the lines taken out: written apart and moved over the old one, so a crash never loses it */
    fun rewrite(contactId: String, msgs: List<Msg>) {
        if (!isWhole(contactId)) throw IOException(NOT_READ)
        history.rewrite(contactId, msgs.map(::entry))
    }

    /** Until when each contact has read, by contact: the log of the engine has no place for it */
    fun saveMarks(marks: Map<String, Long>) {
        val to = File(dir, MARKS)
        if (marks.isEmpty()) { to.delete(); return }
        val tmp = File(dir, "$MARKS.tmp")
        tmp.outputStream().use { seal(key, marks.entries.joinToString("\n") { "${it.key}=${it.value}" }.toByteArray(), it) }
        Files.move(tmp.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    fun loadMarks(): Map<String, Long> = try {
        val text = java.io.ByteArrayOutputStream().also { out -> File(dir, MARKS).inputStream().use { open(key, it, out) } }.toString("UTF-8")
        text.lines().associate { it.substringBefore('=') to it.substringAfter('=').toLong() }
    } catch (e: Exception) { emptyMap() } // none yet, or damaged: only the colour of the ticks is lost

    /** The files that wait for their contact, by contact: the log has only what left. Their bytes are attachments like the others */
    fun saveWaiting(files: List<Pair<String, Msg>>) {
        val to = File(dir, WAITING)
        if (files.isEmpty()) { to.delete(); return }
        val tmp = File(dir, "$WAITING.tmp")
        val text = files.joinToString("\n") { (id, m) -> listOf(id, m.time, m.file!!.size, m.file.blob, m.file.name.replace('\n', ' ')).joinToString("|") }
        tmp.outputStream().use { seal(key, text.toByteArray(), it) }
        Files.move(tmp.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    fun loadWaiting(): Map<String, List<Msg>> = try {
        val text = java.io.ByteArrayOutputStream().also { out -> File(dir, WAITING).inputStream().use { open(key, it, out) } }.toString("UTF-8")
        text.lines().map { it.split('|', limit = 5) }.filter { it.size == 5 && blobFile(it[3]).isFile }
            .groupBy({ it[0] }) { Msg(true, it[1].toLong(), "", FileRef(it[4], it[2].toLong(), it[3]), waiting = true) }
    } catch (e: Exception) { emptyMap() } // none, or damaged

    /** What was being written and has not left yet, by chat */
    fun saveDrafts(drafts: Map<String, Draft>) {
        val to = File(dir, DRAFTS)
        if (drafts.isEmpty()) { to.delete(); return }
        val bytes = java.io.ByteArrayOutputStream()
        DataOutputStream(bytes).use { d ->
            for ((chat, draft) in drafts) {
                d.writeUTF(chat)
                d.writeLong(draft.answers?.time ?: -1)
                d.writeBoolean(draft.answers?.mine ?: false)
                draft.text.toByteArray().let { d.writeInt(it.size); d.write(it) }
            }
        }
        val tmp = File(dir, "$DRAFTS.tmp")
        tmp.outputStream().use { seal(key, bytes.toByteArray(), it) }
        Files.move(tmp.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    fun loadDrafts(): Map<String, Draft> = try {
        val d = DataInputStream(java.io.ByteArrayOutputStream().also { out -> File(dir, DRAFTS).inputStream().use { open(key, it, out) } }.toByteArray().inputStream())
        buildMap {
            while (d.available() > 0) {
                val chat = d.readUTF()
                val time = d.readLong()
                val mine = d.readBoolean()
                put(chat, Draft(String(ByteArray(d.readInt()).also { d.readFully(it) }), if (time < 0) null else Answered(time, mine)))
            }
        }
    } catch (e: Exception) { emptyMap() } // none, or damaged

    fun delete(contactId: String) = history.delete(contactId)

    private fun entry(m: Msg) =
        LinkHistory.Entry(m.mine, m.time, if (m.file == null) m.text else "${m.file.blob?.takeUnless(::passes).orEmpty()}|${m.file.size}", m.file?.name, null)

    // ------------------------------------------------------------------------------------------ attachments

    private fun passes(id: String) = id.startsWith(PASSING)
    private fun blobFile(id: String) = File(if (passes(id)) passing else blobs, UUID.fromString(id.removePrefix(PASSING)).toString())
    private fun keyOf(id: String) = if (passes(id)) passingKey else key

    fun put(data: ByteArray, saved: Boolean): String {
        val id = (if (saved) "" else PASSING) + UUID.randomUUID()
        val to = blobFile(id)
        val tmp = File(to.path + ".tmp")
        try {
            tmp.outputStream().buffered().use { seal(keyOf(id), data, it) }
            if (!tmp.renameTo(to)) throw IOException("Cannot create $id")
        } finally {
            tmp.delete() // half a file, when there is no more space: it would take what is left
        }
        return id
    }

    /** The same attachment on the other side of "save this chat"; null when it cannot be read any more */
    fun move(blob: String, saved: Boolean): String? {
        if (passes(blob) != saved) return blob
        return try {
            val data = java.io.ByteArrayOutputStream().also { copyTo(blob, it) }.toByteArray()
            put(data, saved).also { drop(blob) }
        } catch (e: Exception) {
            if (saved) blob else null.also { drop(blob) } // what must not be saved goes away in any case
        }
    }

    fun copyTo(blob: String, out: OutputStream) = blobFile(blob).inputStream().buffered().use { open(keyOf(blob), it, out) }

    fun drop(blob: String) {
        blobFile(blob).delete()
    }

    /** Attachments no line speaks of any more (a chat that was not saved, or a crash half way) */
    fun sweep(used: Set<String>) {
        blobs.listFiles()?.filter { it.name !in used }?.forEach { it.delete() }
    }

    companion object {
        const val NOT_READ = "The saved chat cannot be read"
        private const val PIECE = 512 * 1024
        private const val PASSING = "~"
        private const val MARKS = "read.marks"
        private const val WAITING = "files.waiting"
        private const val DRAFTS = "drafts"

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
