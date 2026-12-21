package com.connor.agentmessenger.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Each theme option maps to the applied mode: Follow system follows
 *  the device, Light and Dark pin the app either way. */
class ThemeModeTest {

    @Test
    fun systemFollowsDevice() {
        assertTrue(ThemeMode.SYSTEM.isDark(systemDark = true))
        assertFalse(ThemeMode.SYSTEM.isDark(systemDark = false))
    }

    @Test
    fun lightAndDarkPin() {
        assertFalse(ThemeMode.LIGHT.isDark(systemDark = true))
        assertTrue(ThemeMode.DARK.isDark(systemDark = false))
    }

    @Test
    fun bundleValuesRoundTrip() {
        for (mode in ThemeMode.entries) {
            assertEquals(mode, ThemeMode.fromBundleValue(mode.toBundleValue()))
        }
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromBundleValue("system"))
        assertNull(ThemeMode.fromBundleValue("Purple"))
    }
}
