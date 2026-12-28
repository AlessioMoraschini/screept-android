package com.amdesigndevelopment.screept

import android.app.ApplicationExitInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundTest {
    private val minute = 60_000L
    private val now = 1_000 * minute

    private fun gap(reason: Int = ApplicationExitInfo.REASON_USER_REQUESTED, from: Long = now - 30 * minute, boot: Long = 0, updated: Long = 0, seen: Long = 0) =
        Background.isGap(reason, from, now, boot, updated, seen)

    @Test fun closedFromOutsideIsTold() {
        assertTrue(gap())
        assertTrue(gap(ApplicationExitInfo.REASON_LOW_MEMORY))
        assertTrue(gap(ApplicationExitInfo.REASON_OTHER))
    }

    @Test fun whatIsNotThePhoneIsNotTold() {
        assertFalse(gap(ApplicationExitInfo.REASON_CRASH))
        assertFalse(gap(ApplicationExitInfo.REASON_EXIT_SELF))
        assertFalse("it started again at once", gap(from = now - minute))
        assertFalse("the phone was restarted", gap(boot = now - 10 * minute))
        assertFalse("the app was updated", gap(updated = now - 10 * minute))
        assertFalse("already read", gap(seen = now - 10 * minute))
    }
}
