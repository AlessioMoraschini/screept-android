package com.amdesigndevelopment.screept

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import screept.crypter.link.LinkBackup
import screept.crypter.engine.CryptoException
import screept.crypter.engine.Identity
import screept.crypter.group.GroupInvite
import screept.crypter.group.GroupNode
import screept.crypter.link.LinkContact
import screept.crypter.link.LinkFiles
import screept.crypter.link.LinkGroups
import screept.crypter.link.LinkInvite
import screept.crypter.link.LinkNet
import screept.crypter.link.LinkQuote
import screept.crypter.link.LinkSessionManager
import screept.crypter.link.LinkVideo
import screept.crypter.link.LinkWaitingJoin
import screept.crypter.link.server.LinkServerClient
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.BindException
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * The chat without a screen: owns the engine of ScreepT ([LinkSessionManager]), listens to it and turns what happens into
 * one [Snapshot]. It lives as long as the process; [ChatService] keeps the process alive. The engine blocks (network, disk),
 * so nothing here is ever called on the main thread except the functions that only start a coroutine.
 */
class Chat(private val context: Context, val vault: Vault, val prefs: Prefs) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** One at a time and in order: texts leave as they were written */
    private val inOrder = Executors.newSingleThreadExecutor { Thread(it, "chat actions") }.asCoroutineDispatcher()
    val notifier = Notifier(context, prefs)
    private val network = NetworkWatch(context) { scope.launch { networkChanged() } }

    @Volatile private var identity: Identity? = null
    @Volatile private var manager: LinkSessionManager? = null
    @Volatile private var archive: Archive? = null
    private val startLock = Any()

    /** Guards the conversations and what belongs to them */
    private val lock = Any()
    private val chats = HashMap<String, List<Msg>>()
    private val unread = HashMap<String, Int>()
    private val groupUnread = HashMap<String, Int>()
    private val known = HashSet<String>()
    private val typingUntil = ConcurrentHashMap<String, Long>()
    private val awaySince = ConcurrentHashMap<String, Long>()
    private val arriving = ConcurrentHashMap<String, Long>()
    private val givenVotes = ConcurrentHashMap.newKeySet<String>()
    private val laterVotes = ConcurrentHashMap.newKeySet<String>()
    private val announcedVotes = ConcurrentHashMap.newKeySet<String>()
    /** Invites made to find somebody again: contact id to invite. Whoever uses one with another key is not that person */
    private val resyncs = ConcurrentHashMap<String, LinkInvite>()
    /** Who has the app in front; missing = a version that does not say it (the PC, 0.1.0). With when each one left it */
    private val inFront = ConcurrentHashMap<String, Boolean>()
    private val leftAt = ConcurrentHashMap<String, Long>()
    /** Until when each contact has read what we wrote. Guarded by [lock] */
    private val readUntil = HashMap<String, Long>()
    /** What we have read and they do not know yet: it waits for the connection, in memory only */
    private val owed = ConcurrentHashMap<String, List<String>>()
    /** What each connected contact was told about this phone */
    private val told = ConcurrentHashMap<String, Boolean>()
    /** Who has a line now */
    private val lined = ConcurrentHashMap.newKeySet<String>()
    /** "Save this chat" chosen before the contact exists */
    private val saveChoice = ConcurrentHashMap<String, Boolean>()
    private val waitingRequests = ConcurrentHashMap<String, LinkSessionManager.ContactRequest>()

    enum class Phase { CLOSED, OPENING, OPEN }

    private val _phase = MutableStateFlow(Phase.CLOSED)
    /** It could not open by itself: the door is shown, or there would be no way out */
    val stuck = MutableStateFlow(false)
    /** Why the last try to open it failed: the page of the password goes away while it opens, and comes back without knowing */
    val closedBecause = MutableStateFlow<String?>(null)
    val phase = _phase.asStateFlow()
    private val _state = MutableStateFlow(Snapshot())
    val state: StateFlow<Snapshot> = _state.asStateFlow()
    private val _requests = MutableStateFlow<List<Request>>(emptyList())
    val requests = _requests.asStateFlow()
    private val _named = MutableStateFlow<List<Named>>(emptyList())
    val named = _named.asStateFlow()
    private val waitingNamed = java.util.concurrent.ConcurrentHashMap<String, LinkSessionManager.NamedInvite>()
    /** Short words for the user, already in their language */
    val notes = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val transport get() = network.transport

    /** The chat on the screen: "c" + contact or "g" + group; null when the list or something else is shown */
    @Volatile private var openKey: String? = null
    @Volatile private var visible = false
    val onlineCount get() = manager?.contacts()?.count { it.isHere } ?: 0

    private val changes = Channel<Unit>(Channel.CONFLATED)

    /** What is being written in each chat, by key */
    private val drafts = ConcurrentHashMap<String, Draft>()
    private val draftChanges = Channel<Unit>(Channel.CONFLATED)
    /** The saved chats whose file lacks something, because the phone was full: written again whole as soon as it can be. Guarded by [lock] */
    private val behind = HashSet<String>()

    init {
        scope.launch {
            for (x in changes) {
                if (visible) publish() // nobody is looking: it is made when the screen comes back
                delay(40)
            }
        }
        scope.launch {
            while (true) { // who stopped typing, who has been away for a while
                delay(if (visible) 2000 else 30000)
                if (manager != null && visible) refresh()
                leaveAll()
                saveBehind()
            }
        }
        scope.launch {
            for (x in draftChanges) {
                delay(500) // not at every letter
                saveDrafts()
            }
        }
    }

    init {
        scope.launch { prefs.keepDays.flow.collect { expire() } }
        scope.launch { prefs.showPresence.flow.collect { tellPresence() } }
    }

    private fun refresh() { changes.trySend(Unit) }

    private fun say(id: Int, vararg args: Any) { notes.tryEmit(context.getString(id, *args)) }

    private fun say(e: Exception) = say(e.message ?: e.toString())

    private fun say(problem: String) { notes.tryEmit(Problems.text(context, problem)) }

    // ------------------------------------------------------------------------------------------- opening, closing

    /** First start: a new key for this phone. It is another person than the PC: two devices cannot share one key. */
    suspend fun create(name: String, password: CharArray, remember: Boolean) = withContext(Dispatchers.IO) {
        synchronized(startLock) {
            if (vault.exists) return@withContext // touched twice: a second key would take the place of the one the chat is open with
            val id = vault.create(password)
            if (remember) vault.remember(id)
            open(id)
            manager!!.setProfile(name, null)
        }
        refresh()
    }

    suspend fun unlock(password: CharArray, remember: Boolean) = withContext(Dispatchers.IO) {
        val id = vault.open(password)
        if (remember) vault.remember(id) else vault.forget()
        open(id)
    }

    /** Opens without asking when it can. Blocking: not on the main thread. */
    fun openIfPossible(): Boolean = synchronized(startLock) {
        if (manager != null) return true
        try {
            val id = identity ?: vault.openAlone()
            stuck.value = id == null
            if (id == null) return false
            open(id)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Cannot open the chat", e)
            say(R.string.cannot_open, Problems.text(context, e.message ?: e.toString()))
            stuck.value = true
            false
        }
    }

    private fun open(id: Identity) = synchronized(startLock) {
        if (manager != null) return
        _phase.value = Phase.OPENING
        val began = SystemClock.elapsedRealtime()
        var opening: LinkSessionManager? = null
        try {
            identity = id
            val store = Archive(vault.dir, id)
            archive = store
            val file = File(vault.dir, "link_chat.state")
            // with "only through the proxy" nobody in this network can even see that something listens
            val bind = if (prefs.onlyProxy.on) "127.0.0.1" else null
            val m = try {
                LinkSessionManager(id, file, bind, -1, events)
            } catch (busy: BindException) {
                LinkSessionManager(id, file, bind, 0, events)
            }
            opening = m
            var whole = true
            synchronized(lock) {
                readUntil.putAll(store.loadMarks())
                val held = store.loadWaiting()
                for (c in m.contacts()) {
                    // also in the state of the engine: that is what a backup takes to a PC, and brings from there
                    m.setReadUntil(c, readUntil[c.id()] ?: 0)
                    if (c.readUntil() > 0) readUntil[c.id()] = c.readUntil()
                    known += c.id()
                    unread[c.id()] = maxOf(c.unread(), unread[c.id()] ?: 0)
                    // what arrived while this was loading is on the disk already
                    chats[c.id()] = if (c.isPersistent) (try { store.load(c.id()) } catch (e: Exception) { // one that cannot be read must not close all the others
                        Log.w(TAG, "Cannot read a chat", e)
                        whole = false
                        say(Archive.NOT_READ)
                        emptyList()
                    }).map { it.copy(read = it.mine && it.time <= (readUntil[c.id()] ?: 0)) } else chats[c.id()].orEmpty()
                    if (c.isPersistent) held[c.id()]?.let { chats[c.id()] = (chats[c.id()].orEmpty() + it).sortedBy { l -> l.time } }
                    markWaiting(c, true)
                }
                if (whole) store.sweep(chats.values.flatten().mapNotNull { it.file?.blob }.toSet())
            }
            for (g in m.groups().ids()) groupUnread[g] = m.groups().unread(g)
            for (j in m.waitingJoins()) if (!j.isGroup) saveChoice[j.contactId()] = j.note() == SAVED
            manager = m
            m.setAttentive(attentive())
            expire()
            network.start()
            for ((key, draft) in store.loadDrafts()) if (kept(key)) drafts.merge(key, draft) { now, before -> if (now.text == before.text) now else before.plus(now.text) }
            publish() // before the pages are there: one made on nothing would save that nothing
            stuck.value = false
            closedBecause.value = null
            _phase.value = Phase.OPEN
            refresh()
            Log.i(TAG, "Open in ${SystemClock.elapsedRealtime() - began} ms, ${SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()} ms from the start")
            Unit
        } catch (e: Exception) {
            manager = null
            opening?.close()
            archive = null
            closedBecause.value = Problems.text(context, e.message ?: e.toString())
            _phase.value = Phase.CLOSED
            throw e
        }
    }

    /** Says goodbye to everybody and stops listening. The key stays in memory: opening again asks nothing. */
    fun close() = synchronized(startLock) {
        network.stop()
        val m = manager ?: return
        saveBehind()
        saveDrafts()
        val written = HashMap(drafts)
        manager = null
        m.close()
        synchronized(lock) {
            chats.clear(); unread.clear(); known.clear(); groupUnread.clear(); readUntil.clear(); behind.clear()
        }
        resyncs.clear(); saveChoice.clear(); restUntil.clear(); tries.clear(); overInvites.clear(); arriving.clear()
        lined.clear(); told.clear(); inFront.clear(); leftAt.clear(); typingUntil.clear(); awaySince.clear(); owed.clear(); waitingRequests.clear()
        for ((key, d) in written) drafts.remove(key, d) // not what came back while it was closing
        Files.forget(context)
        _requests.value = emptyList()
        _named.value = emptyList()
        waitingNamed.clear()
        _phase.value = Phase.CLOSED
        _state.value = Snapshot()
    }

    /** Closes and opens at once with the same key: for what is decided when it starts listening */
    suspend fun restart() = withContext(NonCancellable + Dispatchers.IO) {
        close()
        openIfPossible()
    }

    /** Closes and forgets the key: the password is needed again */
    suspend fun lockNow() = withContext(NonCancellable + Dispatchers.IO) { // the page that asks for it goes away at once
        synchronized(startLock) { // or the service could open it again half way
            close()
            notifier.clear()
            identity?.clear()
            identity = null
            vault.forget()
        }
    }

    /** False when it is not the password of this key */
    suspend fun isPassword(password: CharArray) = withContext(Dispatchers.IO) {
        try { vault.open(password).clear(); true } catch (e: CryptoException) { false }
    }

    /** Key, contacts, groups and saved chats in one sealed file. Made here first: what is written where the user wants is whole. */
    private fun exportBackup(to: Uri, password: CharArray) {
        val m = manager ?: throw IOException(Problems.CLOSED)
        val store = archive ?: throw IOException(Problems.CLOSED)
        val made = File(context.cacheDir, "backup.tmp")
        try {
            made.outputStream().buffered().use { out ->
                LinkBackup.export(m.savedFiles(), vault.keyFile, password, out) { lines ->
                    for (c in m.contacts()) if (c.isPersistent) store.backup(c.id(), lines)
                }
            }
            (context.contentResolver.openOutputStream(to, "wt") ?: throw IOException("Cannot write the file")).use { out -> made.inputStream().use { it.copyTo(out) } }
        } finally {
            made.delete()
        }
    }

    enum class Backup { NONE, WRITING }
    val backup = MutableStateFlow(Backup.NONE)

    /** It goes on also when the page that asked for it is not there any more, and says how it ended. The password is wiped */
    fun backUp(to: Uri, password: CharArray) {
        if (!backup.compareAndSet(Backup.NONE, Backup.WRITING)) return
        hold(to)
        scope.launch {
            var done = false
            try {
                exportBackup(to, password)
                done = true
                say(R.string.backup_done)
            } catch (e: Exception) { Log.w(TAG, "Backup not written", e); say(e) } catch (e: OutOfMemoryError) { say(e.toString()) } finally {
                password.fill('\u0000')
                if (!done) discard(to) // half a backup is not one
                letGo(to)
                backup.value = Backup.NONE
            }
        }
    }

    /** A copy of an attachment where the user wants it: whole or not at all, whatever happens to the page */
    fun saveFile(blob: String, to: Uri) {
        hold(to)
        scope.launch {
            try {
                (context.contentResolver.openOutputStream(to) ?: throw IOException("Cannot write the file")).use { copyFile(blob, it) }
                say(R.string.saved_file)
            } catch (e: Exception) {
                discard(to)
                say(e)
            } finally { letGo(to) }
        }
    }

    /** The right to write there ends with the page that asked for the place, and the app can be closed while it is being written. On the main thread, at once */
    private fun hold(file: Uri) { try { context.contentResolver.takePersistableUriPermission(file, BOTH) } catch (e: SecurityException) { Log.w(TAG, "Not for long", e) } }

    private fun letGo(file: Uri) { try { context.contentResolver.releasePersistableUriPermission(file, BOTH) } catch (_: SecurityException) { } }

    fun discard(file: Uri) { try { DocumentsContract.deleteDocument(context.contentResolver, file) } catch (_: Exception) { } }

    /** From the door: the chat is closed */
    suspend fun restoreBackup(from: Uri, password: CharArray, remember: Boolean) = withContext(NonCancellable + Dispatchers.IO) {
        synchronized(startLock) {
            check(manager == null)
            val id = (context.contentResolver.openInputStream(from) ?: throw IOException("Cannot read the file")).buffered().use { vault.restore(it, password) }
            identity?.clear()
            identity = null
            if (remember) vault.remember(id)
            open(id)
        }
        say(R.string.backup_restored) // from here: the page that asked for it is not there any more
    }

    suspend fun startAgain() = withContext(Dispatchers.IO) {
        close()
        identity?.clear()
        identity = null
        vault.startAgain()
    }

    // --------------------------------------------------------------------------------------------- the network

    /**
     * Wi-Fi to mobile data, another Wi-Fi, a VPN: the old connections are dead even if nobody says so, and the engine would
     * notice only after 90 seconds. They are dropped and everybody is called again from the new address.
     */
    private suspend fun networkChanged() {
        val m = manager ?: return
        if (network.transport == Transport.NONE) return
        for (c in m.contacts()) {
            scope.launch { if (c.state() == LinkContact.State.ONLINE) m.disconnect(c) }
        }
        for (wait in longArrayOf(700, 2000, 5000, 10000)) {
            delay(wait)
            if (m !== manager) return
            m.contacts().filter { it.state() == LinkContact.State.OFFLINE }.forEach(m::connectNow)
            if (wait == 2000L) m.tellServer() // now the old lines are closed: the others learn the new address and that we look for them
        }
    }

    /** Finds the lines that only look alive and calls who is not connected (opening the app or a chat, the alarm in the background) */
    fun callEverybody() {
        expire()
        Files.sweepLent(context)
        (context.applicationContext as App).updater.tick()
        if (network.transport == Transport.NONE) return
        manager?.wakeUp()
    }

    fun usesServer() = manager?.serverEnabled() ?: false

    /** Somebody can leave messages for us at the server, so it is worth asking */
    fun hasLetters() = manager?.let { m -> m.contacts().any(m::leavesLetters) } ?: false

    /** One small question to the server: is there something for me? */
    fun checkMail() {
        val m = manager ?: return
        if (network.transport == Transport.NONE) return
        if (filesWait()) m.tellServer() else m.checkMail() // for a file it has to know who is there, not only what was left
        leaveAll()
    }

    /**
     * Something waits for somebody: a file of ours, an invite of ours or of others. Worth a look now and then, like the letters. Invites
     * expire, files do not: after an hour (the engine does not call any more either) the calls every quarter of an hour are enough.
     */
    fun waitsForSomebody() = manager?.let { it.openInvites() > 0 || it.waitingJoins().isNotEmpty() || filesWait() } ?: false

    private fun filesWait() = synchronized(lock) { chats.values.any { l -> l.any { it.mine && it.waiting && it.file != null && System.currentTimeMillis() - it.time < FILE_LOOK_MILLIS } } }

    /** Somebody is meeting us right now, or asked for it */
    fun somebodyCalls() = manager?.somebodyCalls() ?: false

    /** The engine asks the server often while somebody looks, or when the owner prefers speed to battery */
    private fun attentive() = visible || prefs.battery == Battery.INSTANT

    fun batteryChanged() { act { it.setAttentive(attentive()) } }

    /** When somebody last wrote, either way: the phone looks more often for a while */
    @Volatile var talkedAt = 0L
        private set
    @Volatile private var checking = false

    /** Somebody is there and not connected yet: worth staying awake a little longer */
    fun somebodyWaits() = manager?.somebodyWaits() ?: false

    fun call(id: String) = act { m -> contact(m, id)?.let { m.open(it) } }

    /** A line that looks alive and is not: closed and made again */
    fun reconnect(id: String) = act { m ->
        contact(m, id)?.let {
            if (it.state() == LinkContact.State.ONLINE) {
                m.disconnect(it)
                delay(600)
            }
            m.open(it)
        }
    }

    fun callGroup(id: String) = act { m -> m.groups().contactsIn(id).forEach(m::open) }

    /**
     * One tiny frame to everybody connected, so that the line stays up while the processor sleeps: the engine sends its own pings only
     * when it is awake. "Stopped typing" is the one that means nothing and that every version understands.
     * @return false when somebody has a version too old for it
     */
    fun keepAlive(): Boolean {
        val m = manager ?: return true
        val online = m.contacts().filter { it.state() == LinkContact.State.ONLINE }
        for (c in online) scope.launch { m.sendTyping(c, false) }
        // only who has just gone: calling everybody every minute would keep the phone awake for nothing
        val since = System.currentTimeMillis() - JUST_GONE_MILLIS
        if (network.transport != Transport.NONE) {
            m.contacts().filter { !it.isHere && it.state() == LinkContact.State.OFFLINE && it.lastSeen() > since }.forEach(m::connectNow)
            m.tellServer()
            leaveAll()
        }
        return online.all { it.peerLevel() >= LinkFiles.LEVEL_FILES }
    }

    // ------------------------------------------------------------------------------------------------- actions

    private fun act(block: suspend (LinkSessionManager) -> Unit) { inTurn(block = block) }

    private fun inTurn(closed: () -> Unit = {}, block: suspend (LinkSessionManager) -> Unit): Job = scope.launch(inOrder) {
        val m = manager ?: return@launch closed()
        try {
            block(m)
        } catch (e: Exception) {
            say(e)
        }
        refresh()
    }

    private fun contact(m: LinkSessionManager, id: String) = m.contacts().firstOrNull { it.id() == id }

    fun screen(visible: Boolean) {
        this.visible = visible
        if (!visible) scope.launch { saveDrafts() } // from now on Android can end the app without a word
        act { it.setAttentive(attentive()) }
        tellPresence()
        if (visible) {
            Files.sweepLent(context)
            scope.launch { expire() }
            seen()
            refresh()
        }
    }

    /**
     * Tells who is connected if the app is in front. The engine has no frame for this: it goes as "delete the text X" where X is a text that
     * nobody ever wrote, so the versions that do not know it look for it, do not find it and do nothing.
     */
    private fun tellPresence() {
        scope.launch(inOrder) {
            val m = manager ?: return@launch
            val here = visible && prefs.showPresence.on
            for (c in m.contacts()) {
                if (!c.takesFiles() || told[c.id()] == here) continue
                // without a line only "not any more" is worth a letter, to who still believes the contrary
                if (c.state() != LinkContact.State.ONLINE && (here || told[c.id()] != true || !m.leavesLetters(c))) continue
                if (m.sendDelete(c, if (here) HERE else NOT_HERE)) told[c.id()] = here
            }
        }
    }

    /**
     * Read receipts travel like the presence, see [tellPresence]: "delete the text X", X made from the message. One for each message, so that two
     * equal ones are not confused; each also covers everything before it, so one lost on the way does no harm.
     */
    private fun haveRead(c: LinkContact, lines: List<Msg>) {
        if (lines.isEmpty() || !prefs.readReceipts.on) return
        owed.merge(c.id(), lines.map(::receipt)) { a, b -> (a + b).takeLast(MOST_RECEIPTS) }
        tellRead()
    }

    private fun tellRead() {
        scope.launch(inOrder) {
            val m = manager ?: return@launch
            for (c in m.contacts()) {
                val line = c.state() == LinkContact.State.ONLINE
                if (!c.takesFiles() || !line && !m.leavesLetters(c)) continue
                val all = owed.remove(c.id()) ?: continue
                // without a line each one is a letter: the last covers the others
                val left = (if (line) all else all.takeLast(1)).dropWhile { m.sendDelete(c, it) }
                if (left.isNotEmpty()) owed.merge(c.id(), left) { newer, older -> older + newer }
            }
        }
    }

    private fun receipt(m: Msg) = "screept:read:" + LinkSessionManager.textTag(if (m.file == null) m.text else "file:" + m.file.size).joinToString("") { "%02x".format(it) }

    /** @return false when it is not a receipt of something we wrote */
    private fun wasRead(c: LinkContact, tag: ByteArray): Boolean {
        synchronized(lock) {
            val all = chats[c.id()] ?: return false
            val from = maxOf(0, all.size - MOST_RECEIPTS)
            // the last of equal ones: who was away tells only the last read. First among what surely arrived, "at the server" may be old news
            val fits = (from until all.size).filter { all[it].mine && !all[it].read && !all[it].waiting && LinkSessionManager.textTag(receipt(all[it])).contentEquals(tag) }
            val at = fits.lastOrNull { !all[it].left } ?: fits.lastOrNull() ?: return false
            chats[c.id()] = all.mapIndexed { i, m -> if (m.mine && !m.read && (i == at || i < at && m.file?.done == null)) m.copy(read = true) else m }
            readUntil[c.id()] = maxOf(readUntil[c.id()] ?: 0, all[at].time)
            saveMarks()
        }
        manager?.setReadUntil(c, synchronized(lock) { readUntil[c.id()] ?: 0 })
        refresh()
        return true
    }

    /** Guarded by [lock]. Of the chats that are not saved nothing is written */
    private fun saveMarks() {
        val saved = manager?.contacts()?.filter { it.isPersistent }?.map { it.id() }?.toSet() ?: return
        try { archive?.saveMarks(readUntil.filterKeys { it in saved }) } catch (e: IOException) { say(e) }
    }

    private fun presence(id: String, here: Boolean) {
        if (inFront.put(id, here) != false && !here) leftAt[id] = System.currentTimeMillis()
        refresh()
    }

    fun show(key: String?) {
        if (key != null && key != openKey) manager?.wakeUp()
        openKey = key
        seen()
    }

    private fun seen() {
        val key = openKey ?: return
        if (!visible) return
        notifier.cancel(key)
        act { m -> markSeen(m, key) }
    }

    private fun markSeen(m: LinkSessionManager, key: String) {
        if (key[0] == 'g') {
            m.groups().markRead(key.substring(1))
            synchronized(lock) { groupUnread[key.substring(1)] = 0 }
        } else contact(m, key.substring(1))?.let {
            val fresh = synchronized(lock) {
                val count = unread.put(it.id(), 0) ?: 0
                chats[it.id()].orEmpty().filter { l -> !l.mine && l.file?.error == null }.takeLast(count)
            }
            m.setUnread(it, 0)
            haveRead(it, fresh)
        }
    }

    /** "Reply" (with [text]) and "Read", also when the app was not running. Blocking, until it is done */
    fun fromNotification(key: String, text: String?) {
        val why = if (!openIfPossible()) R.string.reply_not_sent else if (text != null && tooLong(key, text.trim())) R.string.err_too_long else 0
        if (why != 0) {
            if (text == null) return
            draft(key, draft(key).plus(text.trim()))
            givenBack.value++ // that chat may be the page left open
            return notifier.notSent(key, context.getString(why))
        }
        ChatService.start(context)
        notifier.cancel(key)
        if (text != null) send(key, compose(key, text, null), Draft(text.trim()))
        val last = inTurn { m -> markSeen(m, key) }
        runBlocking { withTimeoutOrNull(8000) { last.join() } }
    }

    fun tooLong(key: String, text: String) = if (key[0] == 'g') text.toByteArray().size > MAX_GROUP_BYTES else text.length > MAX_TEXT

    fun linesOf(key: String): List<Msg> = if (key[0] == 'g') state.value.groups[key.substring(1)]?.lines.orEmpty() else synchronized(lock) { chats[key.substring(1)].orEmpty() }

    /** What will leave: with the words it answers to before it, when it is a reply */
    fun compose(key: String, text: String, to: Long?): String {
        val body = text.trim()
        val lines = if (to == null) emptyList() else linesOf(key)
        val target = lines.firstOrNull { it.key == to } ?: return LinkQuote.typed(body)
        return LinkQuote.reply(lines, Msg.view, target, body)
    }

    /** The same emoji again takes it back */
    fun react(key: String, to: Msg, emoji: String) {
        val lines = linesOf(key)
        val target = lines.firstOrNull { it.key == to.key } ?: return
        val mine = LinkQuote.fold(lines, Msg.view).reactions(target).firstOrNull { it.mine }
        LinkQuote.reaction(lines, Msg.view, target, if (mine?.emoji == emoji) LinkQuote.NONE else emoji)?.let { send(key, it, null) }
    }

    /** Each time a text that could not leave went back in its draft */
    val givenBack = MutableStateFlow(0)

    /** [typed] is what comes back to be written when it cannot leave: null for a reaction, which nobody wrote */
    fun send(key: String, text: String, typed: Draft?) {
        fun giveBack(why: String) {
            if (typed == null) return
            draft(key, draft(key).after(typed))
            givenBack.value++
            if (!visible) notifier.notSent(key, why)
        }
        inTurn({ giveBack(context.getString(R.string.reply_not_sent)) }) { m -> // closed meanwhile, or opening again
            try { sendNow(m, key, text.trim()) } catch (e: Exception) {
                giveBack(Problems.text(context, e.message ?: e.toString()))
                throw e
            }
        }
    }

    private fun sendNow(m: LinkSessionManager, key: String, clean: String) {
        if (clean.isEmpty()) return
        if (key[0] == 'g') {
            m.groups().send(key.substring(1), clean)
        } else {
            val c = contact(m, key.substring(1)) ?: return
            val msg = Msg(true, System.currentTimeMillis(), clean)
            add(c, msg)
            talkedAt = System.currentTimeMillis()
            try { m.send(c, clean) } catch (e: Exception) {
                removeLine(c, msg.key) // it would look delivered
                throw e
            }
            markWaiting(c)
        }
    }

    fun typing(id: String, on: Boolean) {
        scope.launch { manager?.let { m -> contact(m, id)?.let { m.sendTyping(it, on) } } }
    }

    /** What is being made ready to leave: which one, and how much of it from 0 to 1. [over] = nothing left to do, [failed] = what did not leave */
    data class Preparing(val index: Int, val total: Int, val done: Float = 0f, val over: Boolean = false, val failed: List<Uri> = emptyList())
    val preparing = MutableStateFlow<Preparing?>(null)
    @Volatile private var stopped = false
    private val oneAtATime = Mutex()
    /** After a file that did not leave: when the next try is, by contact; and how many times each one was lost half way */
    private val restUntil = ConcurrentHashMap<String, Long>()
    private val tries = ConcurrentHashMap<Long, Int>()
    /** Who has a turn already */
    private val inLine = ConcurrentHashMap.newKeySet<String>()

    fun stopPreparing() { stopped = true }

    /**
     * Each one is changed as the user asked, then leaves. It goes on also when the page is not there any more.
     *
     * @param clean photos and videos leave without place, date, camera and original name
     * @return false when nothing can be sent. Who is not there gets them later
     */
    fun sendFiles(id: String, files: List<Outgoing>, side: Int, quality: Int, videoSide: Int, clean: Boolean): Boolean {
        val m = manager ?: return false
        val c = contact(m, id) ?: return false
        if (c.state() == LinkContact.State.ONLINE && !c.takesFiles()) return false.also { say(R.string.file_old_peer, c.name()) }
        stopped = false
        preparing.value = Preparing(0, files.size)
        scope.launch {
            val failed = ArrayList<Uri>()
            for ((i, f) in files.withIndex()) {
                preparing.value = Preparing(i, files.size)
                val ready = if (stopped) null else try {
                    ready(f, side, quality, videoSide, clean) { preparing.value = Preparing(i, files.size, it); !stopped }
                } catch (e: Exception) {
                    if (e is VideoMaker.TooBig) say(R.string.file_too_big, nameOf(f.uri)) else if (!stopped) {
                        Log.w(TAG, "not prepared", e)
                        if (f.kind == Media.Kind.VIDEO) say(R.string.video_failed, nameOf(f.uri)) else say(e)
                    }
                    null
                } catch (e: OutOfMemoryError) {
                    say(R.string.file_too_big, nameOf(f.uri))
                    null
                }
                if (ready == null || !putInLine(id, ready)) failed += f.uri
            }
            if (!c.isHere && failed.size < files.size) say(R.string.file_offline, c.name())
            preparing.value = Preparing(files.size - 1, files.size, 1f, true, failed)
        }
        return true
    }

    /** Null when it cannot leave: the reason was told */
    private fun ready(f: Outgoing, side: Int, quality: Int, videoSide: Int, clean: Boolean, progress: (Float) -> Boolean): Media.Ready? {
        val name = nameOf(f.uri)
        if (f.kind == Media.Kind.VIDEO) {
            val info = VideoMaker.info(context, f.uri, sizeOf(f.uri))
            val fresh = if (clean) Media.fresh("video") else name.substringBeforeLast('.')
            val fit = if (info == null) 0 else VideoMaker.fit(info, f.edit, videoSide, LinkFiles.MAX_FILE_BYTES)
            if (info != null && (VideoMaker.encodes(f.edit, fit, info) || f.edit.to > 0 || f.edit.mute))
                return Media.Ready("$fresh.mp4", VideoMaker.make(context, f.uri, info, f.edit, fit, LinkFiles.MAX_FILE_BYTES, progress))
            val whole = read(f.uri) ?: return null.also { say(R.string.file_too_big, name) }
            if (!clean) return Media.Ready(name, whole)
            val safe = LinkVideo.clean(whole) ?: return null.also { say(R.string.file_not_cleaned, name) }
            return Media.Ready(fresh + "." + name.substringAfterLast('.', "mp4"), safe)
        }
        val whole = read(f.uri) ?: return null.also { say(R.string.file_too_big, name) }
        if (f.kind == Media.Kind.PHOTO) return Media.photo(name, whole, f.edit, side, quality, clean) ?: null.also { say(R.string.file_not_cleaned, name) }
        if (!clean) return Media.Ready(name, whole)
        return Files.anonymous(name, whole)?.let { Media.Ready(it.first, it.second) } ?: null.also { say(R.string.file_not_cleaned, name) }
    }

    /** A photo not sent yet, to look at it */
    fun peek(uri: Uri, side: Int = 1280) = try { read(uri)?.let { Media.decode(it, side) } } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null }

    /** How big a photo would leave: made for real, one at a time */
    suspend fun trial(uri: Uri, e: Edit, side: Int, quality: Int, clean: Boolean): Long? = trying.withLock {
        withContext(Dispatchers.Default) {
            try { read(uri)?.let { Media.photo(nameOf(uri), it, e, side, quality, clean)?.data?.size?.toLong() } } catch (x: Exception) { null } catch (x: OutOfMemoryError) { null }
        }
    }
    private val trying = Mutex()

    /** Ready to leave: it is in the chat and, sealed, on the disk. It goes at once, or when the contact is there */
    private fun putInLine(id: String, ready: Media.Ready): Boolean {
        val m = manager ?: return false
        val c = contact(m, id) ?: return false
        val store = archive ?: return false
        try {
            val blob = store.put(ready.data, c.isPersistent)
            add(c, Msg(true, System.currentTimeMillis(), "", FileRef(LinkFiles.safeName(ready.name), ready.data.size.toLong(), blob), waiting = true))
        } catch (e: IOException) {
            say(e)
            return false
        }
        keepWaiting()
        if (!c.isHere) m.callIn(c, true)
        leave(id)
        return true
    }

    /** The files that wait for somebody who is there leave; the others are called, seldom */
    private fun leaveAll() {
        val m = manager ?: return
        val who = synchronized(lock) { chats.filterValues { l -> l.any { it.mine && it.waiting && it.file != null } }.keys.toList() }
        for (c in m.contacts()) if (c.id() in who) {
            m.callIn(c, false)
            leave(c.id())
        }
    }

    /** In the order they were chosen, one at a time */
    private fun leave(id: String) {
        val m = manager ?: return
        if (contact(m, id)?.isHere != true) return
        if (!inLine.add(id)) return
        scope.launch {
            oneAtATime.withLock {
                inLine.remove(id) // from here on a new file needs a new turn
                withContext(Dispatchers.IO) { while (sendNext(id)) { /* the next one */ } }
            }
        }
    }

    /** @return false when there is nothing else to send now */
    private fun sendNext(id: String): Boolean {
        val m = manager ?: return false
        val c = contact(m, id) ?: return false
        val store = archive ?: return false
        if (!c.isHere || (restUntil[id] ?: 0) > System.currentTimeMillis()) return false
        val msg = synchronized(lock) { chats[id].orEmpty().firstOrNull { it.mine && it.waiting && it.file != null } } ?: return false
        val file = msg.file!!
        change(id, msg.key) { it.copy(waiting = false, file = it.file!!.copy(done = 0)) }
        ChatService.busy(60_000)
        val failure = try {
            val data = ByteArrayOutputStream(file.size.toInt()).also { store.copyTo(file.blob!!, it) }.toByteArray()
            m.sendFile(c, file.name, data) { done ->
                ChatService.busy()
                change(id, msg.key) { it.copy(file = it.file!!.copy(done = done)) }
            }
            null
        } catch (e: IOException) {
            if (e.message in KNOWN_FILE_ERRORS) e.message!! else LinkFiles.ERR_INTERRUPTED
        } catch (e: screept.crypter.engine.CryptoException) { LinkFiles.ERR_DAMAGED } catch (e: OutOfMemoryError) { LinkFiles.ERR_TOO_BIG }
        if (m !== manager) return false // closed meanwhile: the list on the disk still has it
        if (failure == null) finishFile(c, msg.key) { it.copy(file = it.file!!.copy(done = null)) } else {
            val away = failure == LinkFiles.ERR_OFFLINE
            val lost = tries.merge(msg.key, if (away) 0 else 1) { a, b -> a + b }!!
            if (failure == LinkFiles.ERR_TOO_BIG || failure == LinkFiles.ERR_DAMAGED || lost >= FILE_TRIES) change(id, msg.key) { it.copy(file = it.file!!.copy(done = null, error = failure)) }
            else { // the line dropped half way: it begins again
                change(id, msg.key) { it.copy(waiting = true, file = it.file!!.copy(done = null)) }
                restUntil[id] = System.currentTimeMillis() + if (away) FILE_AWAY_MILLIS else FILE_REST_MILLIS
            }
        }
        keepWaiting()
        return true
    }

    /** The files of the saved chats that have not arrived are remembered on the disk: they leave also after Android ended the app */
    private fun keepWaiting() {
        val m = manager ?: return
        synchronized(lock) {
            if (m !== manager) return
            val files = m.contacts().filter { it.isPersistent }.flatMap { c ->
                chats[c.id()].orEmpty().filter { it.mine && it.file?.blob != null && (it.waiting || it.file.done != null) }.map { c.id() to it }
            }
            try { archive?.saveWaiting(files) } catch (e: IOException) { say(e) }
        }
    }

    /** Null when it is over the limit; read with a bound, whatever size the other app declares */
    private fun read(uri: Uri): ByteArray? = (context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot read $uri")).use { input ->
        // sized at once: growing by doubling would need twice the memory
        val out = ByteArrayOutputStream(maxOf(input.available(), 0).coerceAtMost(LinkFiles.MAX_FILE_BYTES.toInt()) + 1)
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > LinkFiles.MAX_FILE_BYTES) return null
        }
        out.toByteArray()
    }

    /** 0 when the other app does not say it */
    fun sizeOf(uri: Uri): Long = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L } ?: 0L
    } catch (e: RuntimeException) { 0L }

    /**
     * How much of the traffic of today is used at the server. Null when it does not count, does not answer, or (with [id]) when the
     * two are connected directly and nothing passes there.
     */
    suspend fun traffic(id: String?): LinkServerClient.Traffic? = withContext(Dispatchers.IO) {
        val m = manager ?: return@withContext null
        val c = id?.let { contact(m, it) ?: return@withContext null }
        try {
            if (c != null && !m.passesServer(c)) null else m.serverTraffic(c)
        } catch (e: IOException) { null }
    }

    fun nameOf(uri: Uri): String {
        val name = try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        } catch (e: RuntimeException) { null }
        return name ?: uri.lastPathSegment ?: "file"
    }

    suspend fun copyFile(blob: String, out: OutputStream) = withContext(Dispatchers.IO) { (archive ?: throw IOException(Problems.CLOSED)).copyTo(blob, out) }

    fun deleteMessage(id: String, msg: Msg, forEverybody: Boolean) = act { m ->
        val c = contact(m, id) ?: return@act
        val all = linesOf("c$id")
        val at = all.indexOfFirst { it.key == msg.key }
        if (at < 0) return@act
        val line = all[at]
        if (forEverybody) { // how many times it was said, from this one on
            val back = all.drop(at).count { it.mine && !it.waiting && it.file?.done == null && it.file?.error == null && it.deleteName == line.deleteName }
            if (!m.sendDelete(c, LinkSessionManager.deleteName(line.deleteName, back))) return@act say(R.string.delete_all_offline)
        } else for (x in reactionsTo(all, listOf(line)) + line) { // what waits for the contact does not leave any more
            if (!x.mine || x.file != null || !x.waiting && !x.left) continue
            val back = all.drop(all.indexOfFirst { it.key == x.key }).count { it.mine && it.file == null && it.waiting == x.waiting && it.left == x.left && it.text == x.text }
            if (x.left) m.hidePosted(c, x.text, back)
            else if (!m.takeBack(c, x.text, back) && x.key == line.key) return@act say(R.string.delete_left)
        }
        removeLine(c, msg.key)
    }

    fun deleteGroupMessage(group: String, msg: Msg, forEverybody: Boolean) = act { m ->
        val behind = if (forEverybody) emptyList() else linesOf("g$group").let { all -> LinkQuote.fold(all, Msg.view).behind(all.firstOrNull { it.key == msg.key } ?: msg) }
        for (l in behind) l.line?.let { m.groups().deleteMessage(group, it, false) }
        msg.line?.let { m.groups().deleteMessage(group, it, forEverybody) }
    }

    fun setSaved(id: String, on: Boolean) = act { m ->
        val c = contact(m, id) ?: return@act
        m.setPersistent(c, on)
        synchronized(lock) {
            val store = archive ?: return@synchronized
            if (!on) store.delete(id)
            chats[id] = chats[id].orEmpty().map { l -> if (l.file?.blob == null) l else l.copy(file = l.file.copy(blob = store.move(l.file.blob, on))) }
            if (on) rewrite(id) else behind -= id
            saveMarks()
        }
        keepWaiting()
        saveDrafts()
        Files.forget(context)
    }

    /** The messages go away from this phone, the contact stays; what has not left yet stays too, because it will leave */
    fun clearChat(id: String) = act { m ->
        val c = contact(m, id) ?: return@act
        synchronized(lock) {
            // a damaged log has more than these lines, and all of it has to go: it is written again even when nothing seems to be there
            if (c.isPersistent && archive?.isWhole(id) == false) archive?.delete(id)
            keepOnly(c) { it.waiting || it.file?.done != null }
            if (c.isPersistent) rewrite(id)
        }
        Files.forget(context)
        notifier.cancel("c$id")
    }

    /** Guarded by [lock] */
    private fun keepOnly(c: LinkContact, wanted: (Msg) -> Boolean) {
        val all = chats[c.id()].orEmpty()
        val old = all.filterNot(wanted)
        if (old.isEmpty()) return
        val gone = (old + reactionsTo(all, old).filterNot { it.waiting }).toSet()
        val left = all - gone
        chats[c.id()] = left
        if (c.isPersistent) rewrite(c.id())
        gone.forEach { l -> l.file?.blob?.let { archive?.drop(it) } }
    }

    /** A reaction holds the first words of its message: it goes away with it */
    private fun reactionsTo(all: List<Msg>, gone: List<Msg>) = LinkQuote.fold(all, Msg.view).let { f -> gone.flatMap(f::behind) }

    /** Messages older than the user wants (only the chats between two: the log of a group belongs to all its members) */
    private fun expire() {
        val days = prefs.keepDays.value
        val m = manager ?: return
        if (days <= 0) return
        val limit = System.currentTimeMillis() - days * 86_400_000L
        try {
            synchronized(lock) { for (c in m.contacts()) keepOnly(c) { it.time >= limit || it.waiting || it.file?.done != null } }
        } catch (e: Exception) { say(e) }
        refresh()
    }

    fun setVerified(id: String, on: Boolean) = act { m -> contact(m, id)?.let { m.setVerified(it, on) } }

    fun setViaServer(id: String, on: Boolean) = act { m -> contact(m, id)?.let { m.setViaServer(it, on) } }

    fun editContact(id: String, name: String, addresses: List<String>, relay: String) = act { m ->
        contact(m, id)?.let {
            m.rename(it, name)
            m.setAddresses(it, addresses, relay.trim())
            m.connectNow(it)
        }
    }

    fun setFavourite(key: String, on: Boolean) = act { m ->
        if (!m.setFavourite(key, on)) say(R.string.favourite_full, LinkSessionManager.MAX_FAVOURITES)
    }

    fun deleteChat(key: String) = act { m ->
        val id = key.substring(1)
        notifier.cancel(key)
        if (key[0] == 'g') {
            m.groups().remove(id)
            synchronized(lock) { groupUnread.remove(id) }
            draft(key, Draft())
        } else contact(m, id)?.let {
            m.remove(it)
            forget(id)
        }
        Files.forget(context)
        m.setFavourite(key, false)
    }

    private fun forget(id: String) = synchronized(lock) {
        chats.remove(id)?.forEach { line -> line.file?.blob?.let { archive?.drop(it) } }
        unread.remove(id)
        known.remove(id)
        behind.remove(id)
        draft("c$id", Draft())
        archive?.delete(id)
        typingUntil.remove(id)
        awaySince.remove(id)
        inFront.remove(id)
        leftAt.remove(id)
        told.remove(id)
        owed.remove(id)
        if (readUntil.remove(id) != null) saveMarks()
        keepWaiting()
    }

    // ------------------------------------------------------------------------------------------ invites and joining

    data class Invite(val text: String, val link: LinkInvite, val groupId: String?)

    /** The proxy of the chat, for anything else that leaves the app; null = none is set */
    fun proxy(): Proxy? {
        val m = manager ?: throw IOException(Problems.CLOSED)
        val at = LinkNet.splitAddress(m.socksProxy())
        if (at == null && (prefs.onlyProxy.on || m.socksProxy().isNotEmpty())) throw IOException(context.getString(R.string.bad_address))
        return at?.let { Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved(it[0] as String, it[1] as Int)) }
    }

    /** Nothing would be lost by ending the app now: chats that are not saved, files on their way, who waits for an answer */
    fun canRestart(): Boolean {
        val m = manager ?: return false
        if (waitingRequests.isNotEmpty()) return false
        return synchronized(lock) { m.contacts().all { c -> chats[c.id()].orEmpty().let { l -> (c.isPersistent || l.isEmpty()) && l.none { it.file?.done != null } } } }
    }

    suspend fun invite(groupId: String?, viaRelay: Boolean, address: String, minutes: Int, again: String? = null, byServer: Boolean = false): Invite = withContext(Dispatchers.IO) {
        val m = manager ?: throw IOException(Problems.CLOSED)
        val hints = split(address)
        // an invite lists the addresses of this phone, unless it goes through a relay
        if (prefs.onlyProxy.on && !(viaRelay && m.relay().isNotEmpty())) throw IOException(context.getString(R.string.only_proxy_invite))
        if (groupId == null) m.createInvite(viaRelay, hints, minutes, byServer).let {
            if (again != null) resyncs[again] = it
            Invite(it.toText(), it, null)
        }
        else m.groups().invite(groupId, viaRelay, hints, minutes, byServer).let { Invite(it.toText(), LinkInvite.parse(it.linkInvite()), groupId) }
    }

    /** Sends an invite to who has that user name on the server: there is nothing to share */
    suspend fun inviteByName(name: String, minutes: Int): Invite = withContext(Dispatchers.IO) {
        val m = manager ?: throw IOException(Problems.CLOSED)
        // it carries the addresses of this phone too, readable only by who receives it
        if (prefs.onlyProxy.on) throw IOException(context.getString(R.string.only_proxy_invite))
        val link = m.inviteByName(name, minutes)
        Invite(link.toText(), link, null)
    }

    /** What the server answers to an invite that waits: null when all is well */
    fun serverProblem(invite: Invite): String? = manager?.serverProblem(invite.link)

    fun needsCode(invite: Invite): Boolean = manager?.serverNeedsCode(invite.link) == true

    fun setServerCode(code: String) = act { m ->
        m.setServerCode(code)
        say(R.string.saved)
    }

    fun decline(n: Named) {
        _named.update { all -> all - n }
        waitingNamed.remove(n.id)?.let { manager?.declineNamed(it) }
    }

    /** @return the key of the chat to open, null when who invites is not there now and it will be tried again; when it fails the invite stays */
    suspend fun accept(n: Named): String? = withContext(Dispatchers.IO) {
        val invite = waitingNamed[n.id] ?: throw IOException("The invite has expired")
        val m = manager ?: throw IOException(Problems.CLOSED)
        val key = try { "c" + m.acceptNamed(invite).id() } catch (e: Exception) {
            if (!LinkSessionManager.canWait(e)) throw e
            m.waitForInviter(invite, if (prefs.saveChats.on) SAVED else "")
            saveChoice[invite.contactId()] = prefs.saveChats.on
            null
        }
        waitingNamed.remove(n.id)
        _named.update { all -> all - n }
        refresh()
        key
    }

    enum class InviteState { WAITING, USED, EXPIRED }

    fun stateOf(invite: Invite): InviteState = when {
        manager?.isPending(invite.link) == true -> InviteState.WAITING
        invite.link.isExpired(System.currentTimeMillis() / 1000) -> InviteState.EXPIRED
        else -> InviteState.USED
    }

    fun cancel(invite: Invite) = act { m -> m.cancelInvite(invite.link) }

    /** @return the key of the chat to open */
    /** @return the key of the chat; null when who invites is not there now: it will be tried again, seldom, until the invite expires */
    suspend fun join(text: String, viaServer: Boolean, save: Boolean): String? = withContext(Dispatchers.IO) {
        val m = manager ?: throw IOException(Problems.CLOSED)
        whoInvites(text)?.let { saveChoice[it] = save }
        try { "c" + m.acceptInvite(text, viaServer).id() } catch (e: Exception) { waitFor(m, e, text, "", false, viaServer, if (save) SAVED else "") }
    }

    private fun waitFor(m: LinkSessionManager, e: Exception, text: String, myName: String, past: Boolean, viaServer: Boolean, note: String): String? {
        if (!LinkSessionManager.canWait(e)) throw e
        m.waitForInviter(text, myName, past, viaServer, note)
        refresh()
        return null
    }

    fun stopWaiting(a: Awaited) = act { m -> m.waitingJoins().firstOrNull { it.id() == a.id }?.let(m::stopWaiting) }

    private val overInvites = java.util.concurrent.CopyOnWriteArrayList<String>()

    fun understood(over: String) { overInvites.remove(over); refresh() }

    /** The id of who made the invite, as a contact; null when the text is not an invite */
    private fun whoInvites(text: String) = try { LinkInvite.parse(text).fingerprint().joinToString("") { "%02x".format(java.util.Locale.ROOT, it) } } catch (e: Exception) { null }

    /** The contact who made this invite, when we already have them: using it continues the same chat */
    fun alreadyKnown(text: String): String? = whoInvites(text)?.let { id -> manager?.let { contact(it, id) } }?.name()

    /** How the chat with who made this invite goes on: null when it is a new one */
    fun knownViaServer(text: String): Boolean? = whoInvites(text)?.let { id -> manager?.let { contact(it, id) } }?.viaServer()

    fun isVerified(id: String) = manager?.let { contact(it, id) }?.isVerified ?: true

    suspend fun joinGroup(text: String, myName: String, past: Boolean): String? = withContext(Dispatchers.IO) {
        val m = manager ?: throw IOException(Problems.CLOSED)
        val byServer = m.serverEnabled()
        try { "g" + m.groups().join(text, myName, past, byServer).groupIdHex } catch (e: Exception) { waitFor(m, e, text, myName, past, byServer, "") }
    }

    /** Somebody's request to enter a group that came as text: the code must be compared before saying yes */
    suspend fun readRequest(text: String): Pair<Offer, LinkGroups.JoinOffer> = withContext(Dispatchers.IO) {
        val offer = (manager ?: throw IOException(Problems.CLOSED)).groups().importRequest(text)
        describe(offer) to offer
    }

    fun answer(request: Request, name: String?, viaServer: Boolean, save: Boolean = true) {
        _requests.update { all -> all.filter { it.id != request.id } }
        notifier.cancel(REQUEST_KEY)
        val r = waitingRequests.remove(request.id) ?: return
        saveChoice[request.id] = save
        if (name == null) r.reject() else r.accept(name, viaServer)
    }

    // --------------------------------------------------------------------------------------------------- groups

    fun createGroup(name: String, myName: String, relay: String, done: (String?) -> Unit) = act { m -> // null when it was not made: the reason was told
        var id: String? = null
        try {
            id = m.groups().create(name, myName)
            if (relay.isNotEmpty()) m.groups().setRelay(id, relay)
            publish()
        } finally { withContext(Dispatchers.Main) { done(id?.let { "g$it" }) } }
    }

    fun acceptOffer(offer: Offer) = act { m ->
        m.groups().pendingOffers(null).firstOrNull { describe(it).key == offer.key }?.let { accept(m, it) }
    }

    fun acceptOffer(offer: LinkGroups.JoinOffer) = act { m -> accept(m, offer) }

    private fun accept(m: LinkSessionManager, offer: LinkGroups.JoinOffer) {
        m.groups().acceptJoin(offer)
        val inside = m.groups().with(offer.groupIdHex) { it.listsMember(offer.request) } == true
        if (inside) say(R.string.group_let_in, offer.request.name(), offer.groupName) else say(R.string.group_votes_needed, offer.request.name())
    }

    fun declineOffer(offer: Offer) = act { m ->
        m.groups().pendingOffers(null).firstOrNull { describe(it).key == offer.key }?.let(m.groups()::declineJoin)
    }

    fun approve(vote: Vote) = act { m ->
        givenVotes += vote.key
        try {
            m.groups().approve(vote.group, vote.id)
        } catch (e: Exception) {
            givenVotes -= vote.key
            throw e
        }
    }

    fun later(vote: Vote) {
        laterVotes += vote.key
        refresh()
    }

    fun askPast(groupId: String) = act { m -> m.groups().requestHistory(groupId) }

    fun setGroupRelay(groupId: String, address: String) = act { m ->
        if (address.isNotBlank() && !isAddress(address)) throw IOException("Relay address must be host:port")
        m.groups().setRelay(groupId, address)
    }

    /** Text and code of our request, for when who invited us cannot be reached */
    suspend fun ticket(groupId: String): Pair<String, String> = withContext(Dispatchers.IO) {
        (manager ?: throw IOException(Problems.CLOSED)).groups().ticket(groupId).let { it.requestText to it.safetyCode }
    }

    // ------------------------------------------------------------------------------------------- profile and settings

    fun setProfile(name: String, avatar: ByteArray?) = act { m -> m.setProfile(name, avatar) }

    fun setNetwork(port: Int, relay: String, socks: String) = act { m ->
        m.saveSettings(port, relay, socks, false)
        say(R.string.saved)
    }

    fun setServer(config: ServerConfig) = act { m ->
        m.setServerAllowed(config.allowed)
        if (!m.saveServerSettings(config.url, config.code, config.user, config.share)) return@act say(R.string.server_bad_url)
        checking = true // the page says that something is going on
        refresh()
        val answer = try { m.serverCheck() } finally { checking = false; refresh() }
        if (answer == "ok") say(R.string.server_works) else if (answer == LinkSessionManager.SERVER_CLOSED) say(R.string.code_needed)
        else if (answer == LinkSessionManager.SERVER_BUSY) say(R.string.server_busy) else say(R.string.server_check_failed, answer)
    }

    // --------------------------------------------------------------------------------------- what the engine tells

    private fun add(c: LinkContact, msg: Msg) {
        // late news of a chat just deleted must not bring it back
        if (manager?.contacts()?.contains(c) == false) return
        synchronized(lock) {
            chats[c.id()] = chats[c.id()].orEmpty() + msg
            if (c.isPersistent && msg.saveable) append(c.id(), msg)
        }
        refresh()
    }

    /**
     * Guarded by [lock], like [rewrite]. On a full phone it fails, and that must not stop the message: one of mine would look sent without having
     * left, one of theirs the engine would not show a second time.
     */
    private fun append(id: String, msg: Msg) {
        if (id in behind && archive?.isWhole(id) == true) return rewrite(id)
        try { archive?.append(id, listOf(msg)) } catch (e: Exception) { notSaved(id, e) }
    }

    private fun rewrite(id: String) {
        try {
            archive?.rewrite(id, chats[id].orEmpty().filter { it.saveable })
            behind -= id
        } catch (e: Exception) { notSaved(id, e) }
    }

    private fun notSaved(id: String, e: Exception) {
        Log.w(TAG, "Chat not saved", e)
        if (behind.add(id)) say(e)
    }

    private fun saveBehind() = synchronized(lock) { behind.filter { archive?.isWhole(it) == true }.forEach(::rewrite) }

    // ------------------------------------------------------------------------------------------------- drafts

    fun draft(key: String) = drafts[key] ?: Draft()

    fun draft(key: String, draft: Draft) {
        val before = if (draft.empty) drafts.remove(key) else drafts.put(key, draft)
        if (draft.text.isEmpty() && before?.text?.isNotEmpty() == true) scope.launch { saveDrafts() } // it has just left: at once, or it could come back
        else if (before != draft) draftChanges.trySend(Unit)
    }

    /** Those of the chats that are not saved stay in the memory */
    private fun kept(key: String) = key[0] == 'g' || manager?.contacts()?.firstOrNull { it.id() == key.substring(1) }?.isPersistent == true

    /** What only the memory has, for when Android ends the app behind another one; a very long text would not fit there */
    fun loose(): Map<String, Draft> = drafts.filter { (key, d) -> !kept(key) && d.text.length <= MAX_TEXT }

    private val draftLock = Any()

    private fun saveDrafts() {
        synchronized(draftLock) {
            if (manager == null) return
            try { archive?.saveDrafts(drafts.filterKeys(::kept)) } catch (e: Exception) { Log.w(TAG, "Drafts not saved", e) }
        }
    }

    private fun change(id: String, key: Long, edit: (Msg) -> Msg) {
        synchronized(lock) { chats[id]?.let { l -> chats[id] = l.map { if (it.key == key) edit(it) else it } } }
        refresh()
    }

    private fun finishFile(c: LinkContact, key: Long, edit: (Msg) -> Msg) {
        change(c.id(), key) { m -> // "save this chat" may have changed while the file was travelling
            edit(m).let { d -> d.file?.blob?.let { b -> archive?.let { d.copy(file = d.file.copy(blob = it.move(b, c.isPersistent))) } } ?: d }
        }
        synchronized(lock) {
            val all = chats[c.id()].orEmpty().filter { it.saveable }
            val line = all.firstOrNull { it.key == key }
            // what was written while it travelled is on the disk already, and comes after it
            if (c.isPersistent && line != null) { if (line === all.last()) append(c.id(), line) else rewrite(c.id()) }
        }
    }

    private fun removeLine(c: LinkContact, key: Long) {
        synchronized(lock) {
            val all = chats[c.id()] ?: return
            val gone = all.firstOrNull { it.key == key } ?: return
            val renamed = LinkQuote.without(all, Msg.view, gone) // the reactions to the same words, that count from the end
            val left = (all - (reactionsTo(all, listOf(gone)) + gone).toSet()).map { l -> renamed[l]?.takeIf { !l.waiting && !l.left }?.let { l.copy(text = it) } ?: l }
            chats[c.id()] = left
            if (c.isPersistent) rewrite(c.id())
            gone.file?.blob?.let { archive?.drop(it) }
            if (gone.waiting) keepWaiting()
        }
        refresh()
    }

    /** Where each of my last lines is: still here, at the server, or arrived. The first time ([add]) what only the engine has gets a line */
    private fun markWaiting(c: LinkContact, add: Boolean = false) = synchronized(lock) {
        val missing = c.queuedTexts().toMutableList()
        val left = c.postedTexts().toMutableList()
        val marked = chats[c.id()].orEmpty().asReversed().map { m ->
            if (!m.mine || m.file != null) m else {
                val waits = missing.lastIndexOf(m.text).takeIf { it >= 0 }?.let { missing.removeAt(it); true } ?: false
                val there = !waits && left.lastIndexOf(m.text).takeIf { it >= 0 }?.let { left.removeAt(it); true } ?: false
                if (m.waiting == waits && m.left == there) m else m.copy(waiting = waits, left = there)
            }
        }.asReversed()
        chats[c.id()] = if (!add) marked else marked + left.map { Msg(true, System.currentTimeMillis(), it, left = true) } +
            missing.map { Msg(true, System.currentTimeMillis(), it, waiting = true) }
    }

    private val events = object : LinkSessionManager.Events {

        override fun stateChanged(contact: LinkContact) {
            val line = contact.state() == LinkContact.State.ONLINE
            if (!line) lined.remove(contact.id())
            if (line) {
                if (lined.add(contact.id())) { // a new line: said again, and the files do not rest any more
                    told.remove(contact.id())
                    restUntil.remove(contact.id())
                }
                ChatService.busy()
                tellPresence()
                tellRead()
            } else if (contact.isHere) { // it only has no line now: what it said of itself is still true
                typingUntil.remove(contact.id())
            } else {
                typingUntil.remove(contact.id())
                told.remove(contact.id())
                if (inFront[contact.id()] == true) presence(contact.id(), false)
            }
            if (synchronized(lock) { contact.id() in chats }) markWaiting(contact)
            ChatService.onlineChanged(context, onlineCount)
            if (contact.isHere) leave(contact.id())
            refresh()
        }

        /** On the desktop a chat is saved only if asked; a phone closes apps all the time, so here it is saved from the start */
        override fun contactsChanged() {
            val m = manager ?: return
            for (c in m.contacts()) {
                val fresh = synchronized(lock) { known.add(c.id()).also { if (it) chats.putIfAbsent(c.id(), emptyList()) } }
                if (fresh) m.setPersistent(c, saveChoice.remove(c.id()) ?: prefs.saveChats.on)
            }
            refresh()
        }

        /** The engine confirms the text to the sender when this returns: it must be on the disk by then */
        override fun messageReceived(contact: LinkContact, text: String, timeMillis: Long) {
            ChatService.busy()
            Diary.note("message arrived, written ${(System.currentTimeMillis() - timeMillis) / 1000} s ago")
            talkedAt = System.currentTimeMillis()
            typingUntil.remove(contact.id())
            val msg = Msg(false, timeMillis, text)
            add(contact, msg)
            val preview = LinkQuote.preview(text)
            // a reaction taken back, or to a message that is not here any more: nothing to look at
            if (preview.isEmpty() && text.isNotEmpty() || LinkQuote.saysNothing(linesOf("c" + contact.id()), Msg.view, msg)) haveRead(contact, listOf(msg))
            else arrived(contact, preview, msg)
        }

        private fun arrived(contact: LinkContact, preview: String, msg: Msg) {
            val key = "c" + contact.id()
            if (visible && openKey == key) return haveRead(contact, listOf(msg))
            val count = synchronized(lock) { (unread[contact.id()] ?: 0) + 1 }.also { unread[contact.id()] = it }
            manager?.setUnread(contact, count)
            notifier.message(key, contact.name(), preview, contact.avatar())
            refresh()
        }

        override fun messageDeleted(contact: LinkContact, tag: ByteArray) {
            if (tag.contentEquals(HERE_TAG)) return presence(contact.id(), true)
            if (tag.contentEquals(NOT_HERE_TAG)) return presence(contact.id(), false)
            if (wasRead(contact, tag)) return
            val line = synchronized(lock) {
                val same = HashMap<String, Int>()
                chats[contact.id()]?.lastOrNull { l ->
                    !l.mine && l.saveable && LinkSessionManager.textTag(LinkSessionManager.deleteName(l.deleteName, (same[l.deleteName] ?: 0) + 1).also { same.merge(l.deleteName, 1, Int::plus) }).contentEquals(tag)
                }
            }
            if (line != null) removeLine(contact, line.key)
        }

        override fun typing(contact: LinkContact, typing: Boolean) {
            if (typing) typingUntil[contact.id()] = System.currentTimeMillis() + 6000 else typingUntil.remove(contact.id())
            refresh()
        }

        override fun fileProgress(contact: LinkContact, id: Int, incoming: Boolean, name: String, done: Long, total: Long) {
            ChatService.busy()
            if (!incoming) return
            val key = arriving[contact.id() + "/" + id]
            if (key != null) return change(contact.id(), key) { it.copy(file = it.file!!.copy(done = done)) }
            val msg = Msg(false, System.currentTimeMillis(), "", FileRef(name, total, null, done = done))
            arriving[contact.id() + "/" + id] = msg.key
            add(contact, msg)
        }

        override fun fileFinished(contact: LinkContact, id: Int, incoming: Boolean, name: String, data: ByteArray?, error: String?, timeMillis: Long) {
            if (!incoming) return
            var key = arriving.remove(contact.id() + "/" + id)
            if (key == null) { // refused before it started
                val msg = Msg(false, timeMillis, "", FileRef(name, 0, null, done = 0))
                key = msg.key
                add(contact, msg)
            }
            val result = try {
                FileRef(name, data?.size?.toLong() ?: 0, data?.let { archive?.put(it, contact.isPersistent) }, error = error)
            } catch (e: Exception) {
                say(e)
                FileRef(name, 0, null, error = if (Problems.textOf(e.toString()) == R.string.err_full) FULL else LinkFiles.ERR_DAMAGED)
            }
            finishFile(contact, key) { it.copy(file = result) }
            if (error == null) arrived(contact, "📎 $name", Msg(false, timeMillis, "", result))
        }

        override fun contactRequest(request: LinkSessionManager.ContactRequest) {
            ChatService.busy(REQUEST_MILLIS)
            val m = manager
            // somebody else used the invite made for a contact of ours
            val instead = resyncs.entries.firstOrNull { (id, link) -> id != request.contactId() && m?.isPending(link) == false && !link.isExpired(System.currentTimeMillis() / 1000) }
                ?.also { resyncs.remove(it.key) }?.let { e -> m?.contacts()?.firstOrNull { it.id() == e.key }?.name() }
            val r = Request(request.contactId(), request.safetyNumber(), System.currentTimeMillis() + REQUEST_MILLIS, instead, request.invitedName())
            waitingRequests[r.id] = request
            _requests.update { all -> all.filter { it.id != r.id } + r }
            if (!visible) notifier.request()
            scope.launch {
                delay(REQUEST_MILLIS)
                _requests.update { all -> all.filter { it != r } }
                if (waitingRequests.remove(r.id, request)) notifier.cancel(REQUEST_KEY)
            }
        }

        override fun namedInvite(invite: LinkSessionManager.NamedInvite) {
            val n = Named(invite.contactId(), invite.username(), invite.name())
            waitingNamed[n.id] = invite
            _named.update { all -> all.filter { it.id != n.id } + n }
            if (!visible) notifier.request()
        }

        override fun joinEnded(join: LinkWaitingJoin, contact: LinkContact?, problem: Exception?) {
            if (problem != null) overInvites += join.groupName() else {
                ChatService.busy(30_000)
                val name = contact?.name() ?: join.groupName()
                if (visible) say(R.string.awaited_met, name)
                else if (contact != null) notifier.message("c" + contact.id(), name, context.getString(R.string.awaited_met, name), contact.avatar())
            }
            refresh()
        }

        override fun notice(contact: LinkContact, code: String) {
            when (code) {
                LinkSessionManager.NOTICE_REUNITED -> {
                    resyncs.remove(contact.id())
                    say(R.string.event_reunited, contact.name())
                }
                LinkSessionManager.NOTICE_NOT_ACCEPTED -> {
                    forget(contact.id())
                    say(R.string.event_not_accepted, contact.name())
                }
                // "lost" is everyday life on a phone: the state under the name says it
            }
            refresh()
        }

        override fun profileChanged(contact: LinkContact, oldName: String, newName: String) = say(R.string.profile_changed, oldName, newName)

        override fun groupsChanged() = refresh()

        override fun groupUpdated(groupIdHex: String, added: Int) {
            val m = manager ?: return
            scope.launch(inOrder) { m.nameFromGroups() }
            val key = "g$groupIdHex"
            if (visible && openKey == key) m.groups().markRead(groupIdHex)
            val now = m.groups().unread(groupIdHex)
            val before = synchronized(lock) { groupUnread.put(groupIdHex, now) ?: 0 }
            val title = m.groups().title(groupIdHex)
            for (v in votesOf(m, groupIdHex)) {
                if (announcedVotes.add(v.key) && !(visible && openKey == key)) notifier.message(key, title, voteText(v), null)
            }
            if (now > before) {
                m.groups().with(groupIdHex) { it.lastMessage() }?.let {
                    val preview = LinkQuote.preview(it.text)
                    if (preview.isNotEmpty()) notifier.message(key, title, "${it.author}: $preview", null)
                }
            }
            refresh()
        }

        override fun groupJoinOffer(offer: LinkGroups.JoinOffer) {
            if (!visible) notifier.message("g" + offer.groupIdHex, offer.groupName, context.getString(R.string.group_asks_in, offer.request.name()), null)
            refresh()
        }

        override fun serverStatusChanged() = refresh()

        override fun checking(now: Boolean, worked: Boolean) {
            checking = now
            refresh()
        }

        override fun problem(message: String) {
            Log.w(TAG, message)
            // without a network every server round fails: the state of the server is in the settings
            if (visible && network.transport != Transport.NONE && !message.startsWith("Server: ")) notes.tryEmit(Problems.text(context, message))
            refresh()
        }
    }

    // ------------------------------------------------------------------------------------------------ the snapshot

    private fun voteText(v: Vote) = context.getString(if (v.rejoin) R.string.group_vote_rejoin else R.string.group_vote_history, v.who, v.approvals, v.required)

    private fun vote(group: String, d: GroupNode.Decision) = Vote(group, d.id, d.rejoin, d.who, d.approvals, d.required)

    private fun votesOf(m: LinkSessionManager, id: String) =
        m.groups().with(id) { n -> n.decisions().map { vote(id, it) } }.orEmpty().filter { it.key !in givenVotes }

    private fun describe(o: LinkGroups.JoinOffer) =
        Offer(o.groupIdHex + "/" + o.request.safetyCode(), o.groupIdHex, o.groupName, o.request.name(), o.via?.name(), o.request.wantsHistory(), o.request.safetyCode())

    private fun person(m: LinkSessionManager, c: LinkContact, favourites: List<String>): Person {
        val now = System.currentTimeMillis()
        val link = if (c.isHere) Link.ONLINE else Link.valueOf(c.state().name)
        if (link == Link.ONLINE) awaySince.remove(c.id()) else awaySince.putIfAbsent(c.id(), now)
        val behind = inFront[c.id()] == false
        return Person(
            c.id(), c.name(), c.isNameCustom, link, if (behind) leftAt[c.id()] ?: 0 else c.lastSeen(), c.queued(), synchronized(lock) { unread[c.id()] ?: 0 }, c.avatar(), c.isVerified,
            c.isPersistent, c.viaServer(), c.serverHandle().isNotEmpty(), c.addresses(), c.relay(), m.safetyNumber(c),
            (typingUntil[c.id()] ?: 0) > now, awaySince[c.id()]?.let { now - it > AWAY_MILLIS } == true, m.meetsWithoutAddress(c),
            "c" + c.id() in favourites, m.groups().sharedWith(c), if (link == Link.ONLINE && behind) Link.AWAY else link,
            c.postedTexts().size, m.leavesLetters(c), m.whyItWaits(c),
        )
    }

    private fun group(m: LinkSessionManager, id: String, people: Map<String, Person>, favourites: List<String>, asks: Boolean): Group? {
        val groups = m.groups()
        val near = groups.contactsIn(id).mapNotNull { people[it.id()] }
        return groups.with(id) { n ->
            val joining = !n.isMember && !n.isLeft
            val lines = if (joining) emptyList() else n.messages()
            Group(
                id, groups.title(id), joining, n.isLeft, !joining && !n.isLeft && n.canWrite(), n.members().map { Member(it.name, it.me) },
                lines.filter { it.text != null }.map { Msg(it.mine, it.time, it.text, author = it.author, key = it.id.hashCode().toLong() * 31 + it.time, line = it.id, authorId = it.authorId) },
                lines.count { it.text == null }, groups.unread(id), n.myAdmission()?.let { vote(id, it) }, n.myHistoryRequest()?.let { vote(id, it) },
                n.relay(), "g$id" in favourites, asks,
                near.takeIf { it.isNotEmpty() && n.relay().isEmpty() && it.all { p -> p.away } },
            )
        }
    }

    /** Not a reaction taken back */
    private fun says(all: List<Msg>, m: Msg) = m.file != null || LinkQuote.preview(m.text).isNotEmpty() && !LinkQuote.saysNothing(all, Msg.view, m)

    private fun publish() {
        val m = manager ?: return
        val favourites = m.favourites()
        val people = m.contacts().map { person(m, it, favourites) }.associateBy { it.id }
        val offers = m.groups().pendingOffers(null).map(::describe)
        val votes = m.groups().ids().flatMap { votesOf(m, it) }
        val groups = m.groups().ids().mapNotNull { id -> group(m, id, people, favourites, offers.any { it.groupId == id } || votes.any { it.group == id }) }
            .associateBy { it.id }
        val lines = synchronized(lock) { HashMap(chats) }
        val me = context.getString(R.string.me)
        val rows = people.values.map { p ->
            val last = lines[p.id]?.let { all -> all.lastOrNull { says(all, it) } }
            ChatEntry("c" + p.id, p.name, false, last?.let { (if (it.mine) "$me: " else "") + (it.file?.let { f -> "📎 " + f.name } ?: LinkQuote.preview(it.text)) }.orEmpty(),
                last?.time ?: p.lastSeen, p.unread, p.shown, p.avatar, p.favourite, false, p.queued > 0 || lines[p.id].orEmpty().any { it.waiting })
        } + groups.values.map { g ->
            val last = g.lines.lastOrNull { says(g.lines, it) }
            ChatEntry("g" + g.id, g.title, true, last?.let { (if (it.mine) me else it.author.orEmpty()) + ": " + LinkQuote.preview(it.text) }.orEmpty(),
                last?.time ?: 0, g.unread, Link.OFFLINE, null, g.favourite, g.asks, false)
        }
        _state.value = Snapshot(
            rows.sortedWith(compareBy<ChatEntry> { favourites.indexOf(it.key).let { i -> if (i < 0) Int.MAX_VALUE else i } }.thenByDescending { it.time }),
            people, groups, lines, offers, votes.filter { it.key !in laterVotes },
            m.waitingJoins().map { Awaited(it.id(), it.groupName().ifEmpty { null }, it.expiresAtMillis()) }, overInvites.toList(), m.profileName(), m.profileAvatar(), m.listenPort(),
            ServerConfig(m.serverUrl(), m.serverCode(), m.serverUsername(), m.serverShareAddress(), m.serverStatus(), m.serverAllowed()), m.relay(), m.socksProxy(), m.savedPort(), checking, true,
        )
    }

    companion object {
        private const val TAG = "ScreepT"
        const val REQUEST_KEY = "request"
        private const val REQUEST_MILLIS = 115_000L // the engine gives up at 120 s
        private const val HERE = "screept:presence:in-front"
        private const val NOT_HERE = "screept:presence:behind"
        private val HERE_TAG = LinkSessionManager.textTag(HERE)
        private val NOT_HERE_TAG = LinkSessionManager.textTag(NOT_HERE)
        private const val MOST_RECEIPTS = 300
        private const val JUST_GONE_MILLIS = 5 * 60_000L
        private const val AWAY_MILLIS = 15_000L
        private const val SAVED = "save"
        private const val FILE_TRIES = 3
        private const val FILE_LOOK_MILLIS = 60 * 60_000L
        private const val FILE_REST_MILLIS = 15_000L
        private const val FILE_AWAY_MILLIS = 120_000L
        const val MAX_TEXT = 20000
        private const val BOTH = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        /** An attachment that arrived whole and found no space */
        const val FULL = "full"
        const val MAX_GROUP_BYTES = 8000
        private val KNOWN_FILE_ERRORS = setOf(LinkFiles.ERR_TOO_BIG, LinkFiles.ERR_OFFLINE, LinkFiles.ERR_OLD_PEER)

        fun split(text: String) = text.split(',', ' ', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }
        fun isAddress(text: String) = screept.crypter.link.LinkNet.splitAddress(text) != null
    }
}

/** What a pasted or scanned text is */
enum class Pasted {
    NOTHING, CHAT, GROUP, REQUEST, UNKNOWN;

    companion object {
        /** The invite inside a longer message ("Here it is: scpt-link:1:..."); the text as it is when there is none */
        fun find(text: String): String = text.trim().let { t ->
            if (t.startsWith("scpt-")) t else Regex("scpt-(link|group|group-join):1:[A-Za-z0-9_-]{40,}").find(t)?.value ?: t
        }

        fun of(text: String): Pasted {
            val t = text.trim()
            return when {
                t.isEmpty() -> NOTHING
                t.startsWith(LinkInvite.PREFIX) -> CHAT
                t.startsWith(GroupInvite.PREFIX) -> GROUP
                t.startsWith(screept.crypter.group.JoinRequest.PREFIX) -> REQUEST
                else -> UNKNOWN
            }
        }
    }
}
