package com.simplejim.tracker.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearanceTest {
    @Test
    fun systemTracksDeviceWhileExplicitChoicesOverrideIt() {
        for (systemDark in listOf(true, false)) {
            assertEquals(systemDark, Appearance.System.isDark(systemDark))
            assertTrue(Appearance.Dark.isDark(systemDark))
            assertFalse(Appearance.Light.isDark(systemDark))
        }
    }
}
