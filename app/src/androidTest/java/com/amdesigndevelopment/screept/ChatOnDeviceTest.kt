package com.amdesigndevelopment.screept

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** What is written never goes away without a word. A chat of its own, apart from the one of the app, with nobody in it */
@RunWith(AndroidJUnit4::class)
class ChatOnDeviceTest {

    private val app: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val home = File(app.cacheDir, "apart")
    private val context = object : ContextWrapper(app) {
        override fun getNoBackupFilesDir() = File(home, "kept").apply { mkdirs() }
        override fun getSharedPreferences(name: String, mode: Int) = app.getSharedPreferences("apart_$name", mode)
    }
    private val opened = ArrayList<Chat>()
    private fun chat() = Chat(context, Vault(context), Prefs(context)).also { opened += it }
    private val password get() = "correct horse battery".toCharArray()
    /** Nobody knows this group: the engine refuses what is written there */
    private val refused = "g00112233445566778899aabbccddeeff"

    @Before @After fun clean() {
        opened.forEach(Chat::close)
        home.deleteRecursively()
        for (n in listOf("apart_unlock", "apart_settings")) app.getSharedPreferences(n, 0).edit().clear().commit()
    }

    private fun until(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!ok()) { if (System.currentTimeMillis() > end) fail("Timeout: $what"); Thread.sleep(50) }
    }

    private fun Chat.make(remember: Boolean = true) = runBlocking { create("me", password, remember) }

    @Test fun whatIsRefusedComesBackButAReactionDoesNot() {
        val c = chat().apply { make() }
        c.draft(refused, Draft("being written"))
        c.send(refused, "a reaction", null)
        c.send(refused, "first", Draft("first"))
        until("given back") { c.givenBack.value == 1 }
        assertEquals("first\nbeing written", c.draft(refused).text)
    }

    @Test fun whatIsSentWhileItIsClosedComesBackAndOpensWithIt() {
        val c = chat().apply { make() }
        c.close()
        c.send(refused, "late", Draft("late"))
        until("given back") { c.givenBack.value == 1 }
        assertTrue(c.openIfPossible())
        assertEquals("late", c.draft(refused).text)
        runBlocking { c.restart() } // and once more, from the disk: not twice
        assertEquals("late", c.draft(refused).text)
    }

    @Test fun anAnswerTooLongForAGroupStaysInTheBox() {
        val c = chat().apply { make() }
        c.draft(refused, Draft("mine"))
        val long = "è".repeat(Chat.MAX_GROUP_BYTES)
        c.fromNotification(refused, long)
        assertEquals("mine\n$long", c.draft(refused).text)
        assertEquals(1, c.givenBack.value) // the page left open has to read it again
    }

    @Test fun anAnswerToALockedChatWaitsForThePassword() {
        val c = chat().apply { make() }
        runBlocking { c.lockNow() }
        c.fromNotification(refused, "answer")
        assertTrue(c.stuck.value)
        assertEquals("answer", c.draft(refused).text)
        runBlocking { c.unlock(password, false) }
        assertEquals("answer", c.draft(refused).text)
        c.close()
        val later = chat()
        runBlocking { later.unlock(password, false) }
        assertEquals("answer", later.draft(refused).text) // sealed on the disk now
    }

    @Test fun twoTouchesMakeOneKey() {
        val c = chat()
        runBlocking { listOf(async { c.create("one", password, true) }, async { c.create("two", password, true) }).awaitAll() }
        c.close()
        assertEquals(Vault(context).open(password).publicKeyText(), Vault(context).openAlone()!!.publicKeyText())
        assertTrue(c.openIfPossible())
    }

    @Test fun aDamagedStateOpensTheDoorAndSaysWhy() {
        chat().apply { make() }.close()
        File(home, "kept/chat/link_chat.state").writeBytes(ByteArray(300) { (it * 7).toByte() })
        val c = chat()
        assertFalse(c.openIfPossible())
        assertTrue(c.stuck.value)
        assertEquals(context.getString(R.string.err_state_damaged), c.closedBecause.value)
    }

    @Test fun theBackupIsWholeAndOpens() {
        val c = chat().apply { make() }
        val to = File(home, "x.scptbackup").apply { createNewFile() }
        c.backUp(Uri.fromFile(to), password)
        until("backup") { c.backup.value == Chat.Backup.NONE }
        c.close()
        val id = to.inputStream().use { Vault(context).restore(it, password) }
        assertEquals(id.publicKeyText(), Vault(context).open(password).publicKeyText())
    }

    @Test fun theSamePageIsNotOpenedTwice() {
        val ui = Ui(chat())
        ui.go(Screen.Settings); ui.go(Screen.Settings)
        assertEquals(listOf(Screen.Chats, Screen.Settings), ui.stack.toList())
        ui.back()
        assertEquals(listOf<Screen>(Screen.Chats), ui.stack.toList())
    }
}
