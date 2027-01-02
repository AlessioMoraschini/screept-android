package com.amdesigndevelopment.screept

import android.os.Parcelable
import kotlinx.parcelize.Parcelize
import screept.crypter.link.LinkFiles
import screept.crypter.link.LinkQuote
import screept.crypter.link.LinkSessionManager
import java.util.concurrent.atomic.AtomicLong

/** An attachment: [blob] is its sealed copy on the phone (null = not there), [done] the bytes moved while it travels */
@Parcelize
data class FileRef(val name: String, val size: Long, val blob: String?, val done: Long? = null, val error: String? = null) : Parcelable {
    val isImage get() = name.substringAfterLast('.', "").lowercase() in setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "heic")
}

data class Msg(
    val mine: Boolean,
    val time: Long,
    val text: String,
    val file: FileRef? = null,
    /** Mine, and not surely arrived: it leaves by itself when the contact is back */
    val waiting: Boolean = false,
    /** Mine, left at the server: the contact finds it as soon as it opens the app */
    val left: Boolean = false,
    val author: String? = null,
    /** Mine, and the contact had it on the screen */
    val read: Boolean = false,
    val key: Long = next.incrementAndGet(),
    /** Its id in the group; null in a chat between two */
    val line: String? = null,
    /** In a group: two people can have the same name */
    val authorId: String? = null,
) {
    /** What names it when the contact is asked to delete it: the same on both sides */
    val deleteName get() = if (file == null) text else LinkFiles.deleteMark(file.name, file.size)

    /** On the disk only what is complete */
    val saveable get() = file == null || (!waiting && file.done == null && file.error == null)

    companion object {
        private val next = AtomicLong()

        /** For the replies and the reactions, that are texts of a known form */
        val view = object : LinkQuote.Lines<Msg> {
            override fun mine(m: Msg) = m.mine
            override fun author(m: Msg) = m.author
            override fun text(m: Msg) = m.text
            override fun file(m: Msg) = m.file?.name
            override fun who(m: Msg) = m.authorId ?: m.author
        }
    }
}

/** The message that is being answered. [Msg.key] changes at every start of the app, this does not */
data class Answered(val time: Long, val mine: Boolean, val key: Long = 0) {
    constructor(m: Msg) : this(m.time, m.mine, m.key)

    fun find(lines: List<Msg>): Msg? = lines.filter { it.time == time && it.mine == mine }.let { all -> all.firstOrNull { it.key == key } ?: all.lastOrNull() }
}

/** What is being written in a chat, and what it answers to */
data class Draft(val text: String = "", val answers: Answered? = null) {
    val empty get() = text.isEmpty() && answers == null

    /** Something else to write (shared, or an answer that could not leave) never takes the place of what was there */
    fun plus(more: String) = copy(text = if (text.isBlank()) more else text.trimEnd() + "\n" + more)

    /** What could not leave comes back before what was written after it */
    fun after(back: Draft) = (if (text.isBlank()) back else back.plus(text)).copy(answers = answers ?: back.answers)
}

/** AWAY = connected, but without the app on the screen: only for show, see [Person.shown] */
enum class Link { OFFLINE, CONNECTING, ONLINE, AWAY }

data class Person(
    val id: String, val name: String, val nameCustom: Boolean, val link: Link, val lastSeen: Long, val queued: Int, val unread: Int,
    val avatar: ByteArray?, val verified: Boolean, val saved: Boolean, val viaServer: Boolean, val serverKnown: Boolean,
    val addresses: List<String>, val relay: String, val safety: String, val typing: Boolean,
    /** Not reachable for a while; [meets] = it will be found again even if both addresses change */
    val away: Boolean, val meets: Boolean, val favourite: Boolean, val sharedGroups: List<String>,
    /** What the owner of this phone reads: "online" is who has the app in front, not who is just reachable */
    val shown: Link,
    /** Texts at the server; [letters] = what is written now goes there; [waits] = why the others stay on this phone, see LinkSessionManager.whyItWaits */
    val left: Int, val letters: Boolean, val waits: String,
)

data class Vote(val group: String, val id: String, val rejoin: Boolean, val who: String, val approvals: Int, val required: Int) {
    val key get() = "$group/$id" + if (rejoin) "/in" else "/past"
}

data class Member(val name: String, val me: Boolean)

data class Group(
    val id: String, val title: String, val joining: Boolean, val left: Boolean, val canWrite: Boolean, val members: List<Member>,
    val lines: List<Msg>, val locked: Int, val unread: Int, val admission: Vote?, val askedPast: Vote?, val relay: String,
    val favourite: Boolean, val asks: Boolean,
    /** Nobody can be reached: the people to call again, or null when somebody can */
    val away: List<Person>?,
)

/** One line of the list */
data class ChatEntry(
    val key: String, val title: String, val group: Boolean, val preview: String, val time: Long, val unread: Int, val link: Link,
    val avatar: ByteArray?, val favourite: Boolean, val asks: Boolean, val waiting: Boolean,
)

data class Offer(val key: String, val groupId: String, val groupName: String, val who: String, val via: String?, val wantsPast: Boolean, val code: String)

/** [instead]: the contact the invite was made for, who has another key than who used it */
data class Request(val id: String, val safety: String, val until: Long, val instead: String? = null, val name: String = "")

/** Somebody who found us by our user name on the server and invites us */
data class Named(val id: String, val user: String, val name: String)

/** An invite of somebody who was not there: it is tried again until [until]. [group] = its name, null for a chat between two */
data class Awaited(val id: String, val group: String?, val until: Long)

/** Everything the screens show, made anew at every change: the screens never touch the engine */
data class Snapshot(
    val rows: List<ChatEntry> = emptyList(),
    val people: Map<String, Person> = emptyMap(),
    val groups: Map<String, Group> = emptyMap(),
    val chats: Map<String, List<Msg>> = emptyMap(),
    val offers: List<Offer> = emptyList(),
    val votes: List<Vote> = emptyList(),
    val awaited: List<Awaited> = emptyList(),
    /** Invites that were waited for and are of no use any more: the group, or empty */
    val overInvites: List<String> = emptyList(),
    val myName: String = "",
    val myAvatar: ByteArray? = null,
    val port: Int = 0,
    val server: ServerConfig = ServerConfig(),
    val relay: String = "",
    val socks: String = "",
    val savedPort: Int = 0,
    /** The server is being asked for new messages */
    val checking: Boolean = false,
    /** Made from an open chat: before that there is nobody in it, and a page would take everything for deleted */
    val open: Boolean = false,
) {
    /** The page speaks of a chat that is not here */
    fun lacks(s: Screen) = when (s) {
        is Screen.Talk -> !has(s.key)
        is Screen.Details -> !has(s.key)
        is Screen.Safety -> s.id !in people
        is Screen.Ticket -> s.group !in groups
        else -> false
    }

    private fun has(key: String) = key.substring(1) in if (key[0] == 'g') groups else people
}

data class ServerConfig(val url: String = "", val code: String = "", val user: String = "", val share: Boolean = true, val status: String = "", val allowed: Boolean = true) {
    /** New chats and invites use it by themselves when the direct way fails */
    val on get() = allowed && url.isNotEmpty()
    /** Only who has its access code gets in, and ours is missing or wrong */
    val closed get() = on && status == LinkSessionManager.SERVER_CLOSED
    val busy get() = on && status == LinkSessionManager.SERVER_BUSY
}
