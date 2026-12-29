package com.amdesigndevelopment.screept

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import screept.crypter.engine.Identity
import screept.crypter.link.LinkBackup
import screept.crypter.link.LinkHistory
import screept.crypter.link.LinkSessionManager
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.random.Random

class BackupTest {

    @get:Rule val tmp = TemporaryFolder()
    private val password = "Four-Words-And-7-Cats".toCharArray()
    private val contact = "ab".repeat(32)
    private val picture = Random(1).nextBytes(700_000)

    private fun exported(dir: File, key: File, chats: (LinkBackup.Lines) -> Unit) =
        ByteArrayOutputStream().also { LinkBackup.export(state(dir, key), key, password, it, chats) }.toByteArray()

    private fun state(dir: File, key: File) =
        LinkSessionManager(Identity.load(key, password), File(dir, "link_chat.state"), "127.0.0.1", 0, object : LinkSessionManager.Events {}).use { m ->
            if (m.profileName().isEmpty()) m.setProfile("Ale", null)
            assertEquals("Ale", m.profileName())
            m.savedFiles()
        }

    /** The two keep their conversations in different ways: nothing must get lost on the way */
    @Test
    fun aBackupGoesFromThePcToThePhoneAndBack() {
        val pc = tmp.newFolder("pc")
        val key = File(pc, "pc.key")
        val me = Identity.generate().also { it.save(key, password) }
        LinkHistory(pc, me).append(contact, listOf(LinkHistory.Entry(true, 1, "ciao | è", null, null), LinkHistory.Entry(false, 2, "", "cat.png", picture),
            LinkHistory.Entry(false, 3, "", "gone.zip", null)), null)
        val fromPc = exported(pc, key) { out -> LinkHistory(pc, me).load(contact).forEach { out.line(contact, it) } }

        val phone = File(tmp.root, "phone")
        val here = LinkBackup.restore(fromPc.inputStream(), password, phone, "phone.key") { id -> Archive(phone, id).let { a -> LinkBackup.Lines(a::restore) } }
        assertEquals(me.publicKeyText(), here.publicKeyText())
        val archive = Archive(phone, here)
        val lines = archive.load(contact)
        archive.sweep(lines.mapNotNull { it.file?.blob }.toSet()) // as at every start
        assertEquals(listOf("ciao | è", "", ""), lines.map { it.text })
        assertTrue(lines[0].mine)
        assertEquals("cat.png", lines[1].file!!.name)
        assertEquals(picture.size.toLong(), lines[1].file!!.size)
        assertArrayEquals(picture, ByteArrayOutputStream().also { archive.copyTo(lines[1].file!!.blob!!, it) }.toByteArray())
        assertNull(lines[2].file!!.blob)

        archive.append(contact, listOf(Msg(true, 4, "from the phone")))
        val fromPhone = exported(phone, File(phone, "phone.key")) { archive.backup(contact, it) }
        val again = File(tmp.root, "again")
        val back = LinkBackup.restore(fromPhone.inputStream(), password, again, "pc.key") { id -> LinkBackup.history(again, id) }
        val there = LinkHistory(again, back).load(contact)
        assertEquals(listOf("ciao | è", "", "", "from the phone"), there.map { it.text })
        assertArrayEquals(picture, there[1].data)
        assertEquals("gone.zip", there[2].fileName)
        assertNull(there[2].data)
    }

    /** The numbers of SecurityBadge.estimateBits on the desktop */
    @Test
    fun theMeterIsTheOneOfTheDesktop() {
        for ((text, bits) in listOf("" to 0, "asdasdasd" to 16, "asdf" to 0, "Password1234!" to 5, "Four-words" to 51, "Four-Words-And-7-Cats" to 110)) assertEquals(text, bits, PasswordMeter.bits(text))
        assertEquals(R.string.strength_0, PasswordMeter.words(0))
        assertEquals(R.string.strength_6, PasswordMeter.words(200))
    }
}
