package com.amdesigndevelopment.screept

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import screept.crypter.engine.Identity
import java.io.File

/** What must still be there after Android ended the app, or after a phone without space */
class KeptTest {

    @get:Rule val tmp = TemporaryFolder()
    private val contact = "ab".repeat(32)
    private val me = Identity.generate()

    @Test fun theDraftsComeBackSealed() {
        val drafts = mapOf("c$contact" to Draft("half a sentence è 😀\nsecond | line", Answered(1234, true, 7)), "g0123456789" to Draft("group"), "c01" to Draft("", Answered(0, false)))
        Archive(tmp.root, me).saveDrafts(drafts)
        assertEquals(drafts.mapValues { (_, d) -> d.copy(answers = d.answers?.copy(key = 0)) }, Archive(tmp.root, me).loadDrafts())
        assertFalse(tmp.root.walk().filter { it.isFile }.any { String(it.readBytes()).contains("half a sentence") })
        assertEquals(emptyMap<String, Draft>(), Archive(tmp.root, Identity.generate()).loadDrafts()) // of another key
        Archive(tmp.root, me).saveDrafts(emptyMap())
        assertEquals(emptyMap<String, Draft>(), Archive(tmp.root, me).loadDrafts())
    }

    @Test fun whatIsSharedDoesNotTakeThePlaceOfWhatWasWritten() {
        assertEquals("shared", Draft().plus("shared").text)
        assertEquals("mine\nshared", Draft("mine ").plus("shared").text)
        assertEquals(Answered(1, false), Draft("mine", Answered(1, false)).plus("shared").answers)
        assertTrue(Draft().empty)
        assertFalse(Draft("", Answered(1, true)).empty)
    }

    /** The keys of the lines are given again at every start: the answered one is found by what does not change */
    @Test fun theAnsweredMessageIsTheSameAfterAStart() {
        val before = Msg(false, 50, "this one")
        val answered = Answered(before)
        val others = listOf(Msg(true, 50, "mine, same moment"), Msg(false, 49, "another"))
        assertEquals("this one", answered.find(others + Msg(false, 50, "this one"))!!.text)
        val twin = Msg(false, 50, "its twin")
        assertEquals(before, answered.find(listOf(before, twin)))
        assertNull(answered.find(others))
    }

    /** What a rewrite interrupted half way left behind stopped every other one */
    @Test fun theLeftoversOfARewriteDoNotStopTheNext() {
        val other = "cd".repeat(32)
        Archive(File(tmp.root, "rewrite"), me).append(other, listOf(Msg(true, 1, "left there")))
        val archive = Archive(tmp.root, me)
        archive.append(contact, listOf(Msg(true, 1, "one"), Msg(false, 2, "two")))
        archive.rewrite(contact, listOf(Msg(false, 2, "two")))
        assertEquals(listOf("two"), Archive(tmp.root, me).load(contact).map { it.text })
        archive.rewrite(contact, emptyList())
        assertEquals(emptyList<Msg>(), Archive(tmp.root, me).load(contact))
    }

    /** With a log that does not open the memory has only what came after: writing it again from there would erase the rest for ever */
    @Test fun aChatThatCannotBeReadIsNeverWrittenAgain() {
        val other = Archive(tmp.root, Identity.generate())
        other.append(contact, listOf(Msg(true, 1, "years of messages")))
        fun log() = tmp.root.walk().first { it.name.endsWith(".hist") }.readBytes()
        val before = log()
        val archive = Archive(tmp.root, me)
        try { archive.load(contact); fail() } catch (e: Exception) { assertFalse(e is AssertionError) }
        assertFalse(archive.isWhole(contact))
        try { archive.rewrite(contact, listOf(Msg(false, 2, "new"))); fail() } catch (e: java.io.IOException) { assertEquals(R.string.err_chat_unread, Problems.textOf(e.message!!)) }
        assertArrayEquals(before, log())
        // unless the user wants it away: then nothing of it stays, and the chat goes on
        archive.delete(contact)
        archive.rewrite(contact, listOf(Msg(false, 2, "new")))
        assertEquals(listOf("new"), Archive(tmp.root, me).load(contact).map { it.text })
        // garbage gives no line and no error: writing nothing takes it away too
        val log = tmp.root.listFiles()!!.single { it.name.endsWith(".hist") }
        log.writeBytes(ByteArray(5000) { (it * 31).toByte() })
        Archive(tmp.root, me).apply { assertEquals(emptyList<Msg>(), load(contact)) }.rewrite(contact, emptyList())
        assertEquals(false, log.exists())
    }

    /** One that exists and was not read yet (a message arrives while the app opens) is not written again either; a new one is */
    @Test fun onlyWhatTheMemoryHasWholeIsWrittenAgain() {
        Archive(tmp.root, me).append(contact, listOf(Msg(true, 1, "old")))
        val archive = Archive(tmp.root, me)
        archive.append(contact, listOf(Msg(false, 2, "new")))
        try { archive.rewrite(contact, listOf(Msg(false, 2, "new"))); fail() } catch (e: java.io.IOException) { }
        assertEquals(listOf("old", "new"), archive.load(contact).map { it.text })
        archive.rewrite(contact, listOf(Msg(true, 1, "old")))
        val fresh = "ef".repeat(32)
        archive.append(fresh, listOf(Msg(true, 1, "a")))
        archive.rewrite(fresh, listOf(Msg(true, 1, "a"), Msg(true, 2, "b")))
        assertEquals(listOf("a", "b"), Archive(tmp.root, me).load(fresh).map { it.text })
    }

    @Test fun aPageOfAChatThatIsGoneIsKnown() {
        @Suppress("UNCHECKED_CAST") // only the names matter
        fun <T> names(vararg n: String) = n.associateWith { null } as Map<String, T>
        val s = Snapshot(people = names("ab"), groups = names("cd"))
        for (there in listOf(Screen.Talk("cab"), Screen.Talk("gcd"), Screen.Details("cab"), Screen.Safety("ab"), Screen.Ticket("cd"), Screen.Settings, Screen.Chats)) assertFalse("$there", s.lacks(there))
        for (gone in listOf(Screen.Talk("ccd"), Screen.Talk("gab"), Screen.Details("gab"), Screen.Safety("cd"), Screen.Ticket("ab"))) assertTrue("$gone", s.lacks(gone))
    }

    @Test fun whatCouldNotLeaveComesBackBeforeWhatWasWrittenAfter() {
        val back = Draft("first", Answered(1, true))
        assertEquals(back, Draft().after(back))
        assertEquals(Draft("first\nsecond", Answered(1, true)), Draft("second").after(back))
        assertEquals(Answered(2, false), Draft("second", Answered(2, false)).after(back).answers)
    }

    @Test fun aFullPhoneIsToldInWords() {
        assertEquals(R.string.err_full, Problems.textOf("write failed: ENOSPC (No space left on device)"))
        assertEquals(R.string.err_state_damaged, Problems.textOf("Not a link state file"))
        assertEquals(R.string.err_read, Problems.textOf("Cannot read content://x/1"))
        assertEquals(R.string.err_site, Problems.textOf("The site answered 404"))
        assertEquals(R.string.err_closed, Problems.textOf(Problems.CLOSED))
        assertEquals(R.string.err_full, Problems.textOf("/data/x: open failed: ENOSPC (No space left on device)"))
    }

    @Test fun eachVideoHasTheSizeItNeeds() {
        val limit = 50_000_000L
        val small = VideoInfo(1920, 1080, 10_000, 20_000_000, 30)
        val big = VideoInfo(3840, 2160, 180_000, 900_000_000, 30)
        assertEquals(0, VideoMaker.fit(small, Edit(), 0, limit))
        assertEquals(1280, VideoMaker.fit(small, Edit(), 1280, limit)) // the one chosen
        val side = VideoMaker.fit(big, Edit(), 0, limit)
        assertTrue(side in 1..1280)
        assertTrue(VideoMaker.estimate(big, Edit(), side) <= limit)
        assertEquals(0, VideoMaker.fit(big, Edit(to = 5_000), 0, limit)) // shortened it fits as it is
        assertTrue(VideoMaker.fit(big, Edit(), 1920, limit) < 1920)
        assertEquals(640, VideoMaker.fit(VideoInfo(3840, 2160, 36_000_000, 9_000_000_000, 30), Edit(), 0, limit)) // ten hours: nothing is enough
    }
}
