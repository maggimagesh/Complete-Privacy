package com.completeprivacy.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import com.completeprivacy.MicGuard
import com.completeprivacy.MicLog
import com.completeprivacy.e2e.Phone.ctx
import com.completeprivacy.e2e.Phone.device
import com.completeprivacy.e2e.Phone.need
import com.completeprivacy.e2e.Phone.shell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/** The mic guard catching another app using the mic, the way it would catch Instagram. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class GuardTest {

    @Test
    fun a_switchOnFromTheScreen() {
        MicGuard.turnOff(ctx)
        Phone.openApp()
        need(By.textContains("Off. Switch it on"))
        need(By.desc("Mic guard switch")).click()
        need(By.textContains("On. You'll get an alert"))
        assertTrue(MicGuard.isOn(ctx))
        Thread.sleep(2_000)
        assertTrue("the guard service should be running", Phone.serviceRunning())
    }

    @Test
    fun b_catchesAnotherAppAndNamesIt() {
        shell("appops set ${Phone.PKG} GET_USAGE_STATS allow")
        assertTrue("usage access should be on for this test", MicGuard.canNameApps(ctx))
        MicLog.clear(ctx)
        device.pressHome()
        val since = System.currentTimeMillis()
        Phone.record(4)
        val e = Phone.waitForEntry(since)
        Phone.log("entry: $e")
        assertEquals("Fake Recorder", e.app)
        assertEquals(Phone.RECORDER, e.pkg)
        assertEquals(1, e.source) // the plain mic
        assertTrue("it recorded for about 4 seconds, not ${e.end - e.start} ms", e.end - e.start in 2_000..15_000)
        Phone.waitForNotification("Fake Recorder used your mic for")
    }

    @Test
    fun c_withoutUsageAccessItSaysAnApp() {
        shell("appops set ${Phone.PKG} GET_USAGE_STATS deny")
        try {
            assertFalse(MicGuard.canNameApps(ctx))
            MicLog.clear(ctx)
            device.pressHome()
            val since = System.currentTimeMillis()
            Phone.record(3)
            val e = Phone.waitForEntry(since)
            assertNull("no name without usage access", e.app)
            Phone.waitForNotification("An app used your mic for")
        } finally {
            shell("appops set ${Phone.PKG} GET_USAGE_STATS allow")
        }
    }

    @Test
    fun d_logTabShowsWhatHappened() {
        MicLog.clear(ctx)
        device.pressHome()
        val since = System.currentTimeMillis()
        Phone.record(3)
        Phone.waitForEntry(since)
        Phone.openApp()
        need(By.text("Log")).click()
        need(By.text("Mic used once"))
        need(By.text("Fake Recorder"))
        need(By.textContains("Recording"))
    }

    @Test
    fun e_appsTabListsAppsThatCanUseTheMic() {
        Phone.openApp()
        need(By.text("Apps")).click()
        need(By.textContains("can use your mic"), 20_000)
        Phone.scrollTo("Fake Recorder")
        need(By.text("Can use: Mic"))
    }

    @Test
    fun f_buttonsOpenAndroidsOwnScreens() {
        for (button in listOf("Open mic switch", "See mic history", "Allow usage access".takeIf { !MicGuard.canNameApps(ctx) }, "Open app info")) {
            if (button == null) continue
            Phone.openApp()
            need(By.text("Guard")).click()
            Phone.scrollTo(button).click()
            Thread.sleep(2_500)
            val now = device.currentPackageName
            Phone.log("$button opened $now")
            assertNotEquals("$button should open an Android screen", Phone.PKG, now)
            device.pressBack()
        }
    }

    @Test
    fun g_quickSettingsTileTurnsTheGuardOffAndOn() {
        val tile = "${Phone.PKG}/.GuardTile"
        shell("cmd statusbar add-tile $tile")
        Thread.sleep(1_000)
        assertTrue(MicGuard.isOn(ctx))
        shell("cmd statusbar click-tile $tile")
        Thread.sleep(2_000)
        assertFalse("tile turns the guard off", MicGuard.isOn(ctx))
        assertFalse(Phone.serviceRunning())
        shell("cmd statusbar click-tile $tile")
        Thread.sleep(4_000)
        shell("cmd statusbar collapse")
        assertTrue("tile turns the guard on", MicGuard.isOn(ctx))
        // If Android refused to start the guard from the tile, the tile opened the app, which starts it.
        val until = System.currentTimeMillis() + 10_000
        while (!Phone.serviceRunning() && System.currentTimeMillis() < until) Thread.sleep(500)
        assertTrue("the guard runs again", Phone.serviceRunning())
    }

    @Test
    fun h_nothingLeavesThePhone() {
        val perms = ctx.packageManager.getPackageInfo(Phone.PKG, android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
        assertFalse("no internet permission", "android.permission.INTERNET" in perms)
        assertFalse("never asks for the mic itself", "android.permission.RECORD_AUDIO" in perms)
    }
}
