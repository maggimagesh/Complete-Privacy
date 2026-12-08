package com.completeprivacy

import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.RECORD_AUDIO
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CmdTest {
    @Test
    fun lockRevokesEverythingAndAllowOnlyHandsBackMicCameraThenRelocks() {
        val lock = lockCmd("com.whatsapp", GUARDED)
        GUARDED.forEach { assertTrue(lock.contains("pm revoke com.whatsapp $it; pm set-permission-flags com.whatsapp $it user-fixed")) }

        val allow = allowCmd("com.whatsapp", GUARDED, 15)
        assertTrue(allow.startsWith("pm grant com.whatsapp $RECORD_AUDIO"))
        assertFalse(allow.contains("pm grant com.whatsapp $ACCESS_FINE_LOCATION"))
        assertTrue(allow.contains("(sleep 900; pm revoke com.whatsapp $RECORD_AUDIO"))
        assertTrue(allow.trimEnd().endsWith(") &"))
    }
}
