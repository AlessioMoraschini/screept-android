package com.amdesigndevelopment.screept

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    @Test fun versionsAreComparedAsNumbers() {
        assertTrue(Updater.isNewer("0.10.0", "0.9.1"))
        assertTrue(Updater.isNewer("0.6.10", "0.6.9"))
        assertTrue(Updater.isNewer("1.0", "0.9.9"))
        assertTrue(Updater.isNewer("0.3.0.1", "0.3.0"))
        assertFalse(Updater.isNewer("0.3", "0.3.0"))
        assertFalse(Updater.isNewer("0.2.9", "0.3.0"))
        assertFalse(Updater.isNewer("0.4.0-beta", "0.3.0"))
        assertFalse(Updater.isNewer("", "0.3.0"))
    }
}
