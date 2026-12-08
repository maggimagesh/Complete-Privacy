package com.completeprivacy.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.completeprivacy.MicGuard
import com.completeprivacy.e2e.Phone.ctx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * After a phone restart the guard is still switched on and still catches the mic.
 * That it started by itself is checked by run_tests.sh before this runs, because starting a test run
 * force-stops the app. Opening the app here brings the guard back, as it does for a person.
 */
@RunWith(AndroidJUnit4::class)
class RestartTest {
    @Test
    fun afterRestart() {
        assertTrue("the guard is still switched on", MicGuard.isOn(ctx))
        Phone.openApp()
        val until = System.currentTimeMillis() + 20_000
        while (!Phone.serviceRunning() && System.currentTimeMillis() < until) Thread.sleep(500)
        assertTrue("the guard runs again after the restart", Phone.serviceRunning())
        Phone.awake()
        Phone.device.pressHome()
        val since = System.currentTimeMillis()
        Phone.record(3)
        assertEquals("Fake Recorder", Phone.waitForEntry(since).app)
    }
}
