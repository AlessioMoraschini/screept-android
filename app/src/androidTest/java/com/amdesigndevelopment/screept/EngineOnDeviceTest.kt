package com.amdesigndevelopment.screept

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import screept.crypter.engine.Identity
import screept.crypter.link.LinkContact
import screept.crypter.link.LinkGroups
import screept.crypter.link.LinkSessionManager
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** The engine of ScreepT, unchanged, on the Android runtime: two people on the loopback of the phone. */
@RunWith(AndroidJUnit4::class)
class EngineOnDeviceTest {

    private class Person(val dir: File, val id: Identity) : LinkSessionManager.Events {
        val texts = CopyOnWriteArrayList<String>()
        val files = CopyOnWriteArrayList<ByteArray>()
        val offers = CopyOnWriteArrayList<LinkGroups.JoinOffer>()
        val problems = CopyOnWriteArrayList<String>()
        lateinit var manager: LinkSessionManager
        fun open(port: Int = 0) = apply { manager = LinkSessionManager(id, File(dir, "link_chat.state"), "127.0.0.1", port, this) }
        val contact: LinkContact get() = manager.contacts().single()
        override fun messageReceived(contact: LinkContact, text: String, timeMillis: Long) { texts += text }
        override fun contactRequest(request: LinkSessionManager.ContactRequest) = request.accept("friend")
        override fun groupJoinOffer(offer: LinkGroups.JoinOffer) { offers += offer }
        override fun problem(message: String) { problems += message }
        override fun fileFinished(c: LinkContact, id: Int, incoming: Boolean, name: String, data: ByteArray?, error: String?, t: Long) {
            if (incoming && data != null) files += data
        }
    }

    private fun until(what: String, seconds: Int = 40, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000
        while (!ok()) {
            if (System.currentTimeMillis() > end) fail("Timeout: $what")
            Thread.sleep(50)
        }
    }

    private fun dir(name: String) = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "engine/$name")
        .apply { deleteRecursively(); mkdirs() }

    @Test fun identityFileOpensOnlyWithItsPassword() {
        val file = File(dir("key"), "id.key")
        val id = Identity.generate()
        val t0 = System.nanoTime()
        id.save(file, "correct horse".toCharArray())
        val t1 = System.nanoTime()
        assertEquals(id.publicKeyText(), Identity.load(file, "correct horse".toCharArray()).publicKeyText())
        Log.i("EngineTest", "save ${(t1 - t0) / 1000000} ms, load ${(System.nanoTime() - t1) / 1000000} ms")
        assertThrows(Exception::class.java) { Identity.load(file, "wrong".toCharArray()) }
    }

    @Test fun chatFileGroupAndReconnection() {
        val a = Person(dir("a"), Identity.generate()).open()
        val b = Person(dir("b"), Identity.generate()).open()
        val invite = a.manager.createInvite(false, listOf("127.0.0.1:${a.manager.listenPort()}"), 10)
        b.manager.acceptInvite(invite.toText())
        until("online") { a.manager.contacts().any { it.state() == LinkContact.State.ONLINE } && b.contact.state() == LinkContact.State.ONLINE }
        assertEquals(a.manager.safetyNumber(a.contact), b.manager.safetyNumber(b.contact))

        a.manager.send(a.contact, "ciao **mondo** 🎸")
        b.manager.send(b.contact, "eccomi")
        until("texts") { b.texts.contains("ciao **mondo** 🎸") && a.texts.contains("eccomi") }

        val data = ByteArray(20 * 1024 * 1024) { (it * 31).toByte() }
        val t0 = System.nanoTime()
        a.manager.sendFile(a.contact, "big.bin", data, null)
        until("file") { b.files.isNotEmpty() }
        Log.i("EngineTest", "20 MB in ${(System.nanoTime() - t0) / 1000000} ms")
        assertArrayEquals(data, b.files.single())

        // closed and opened again: same chat, no invite, and what was written meanwhile arrives
        val port = a.manager.listenPort()
        a.manager.close()
        until("offline") { b.contact.state() != LinkContact.State.ONLINE }
        b.manager.send(b.contact, "written while away")
        a.open(port)
        b.manager.connectNow(b.contact)
        until("queued text", 60) { a.texts.contains("written while away") }

        val group = a.manager.groups().create("Band", "Ale")
        val gi = a.manager.groups().invite(group, false, listOf("127.0.0.1:$port"), 10)
        b.manager.groups().join(gi.toText(), "Bob", true)
        until("offer") { a.offers.isNotEmpty() }
        a.manager.groups().acceptJoin(a.offers.first())
        until("member") { b.manager.groups().with(group) { it.isMember && it.canWrite() } == true }
        b.manager.groups().send(group, "dal gruppo")
        until("group text") { a.manager.groups().with(group) { n -> n.messages().any { it.text == "dal gruppo" } } == true }
        assertEquals(emptyList<String>(), a.problems + b.problems)
        a.manager.close(); b.manager.close()
    }
}
