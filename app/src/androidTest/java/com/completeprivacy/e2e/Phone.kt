package com.completeprivacy.e2e

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.completeprivacy.Entry
import com.completeprivacy.MainActivity
import com.completeprivacy.MicLog
import org.junit.Assert.fail

/**
 * The emulator, as the tests see it. The tests run inside Complete Privacy's own process, so they can read
 * its log directly, and they drive the phone with the shell (as adb would) and UiAutomator (as a finger would).
 */
object Phone {
    const val PKG = "com.completeprivacy"
    const val RECORDER = "test.fakerecorder"
    private const val TAG = "CompletePrivacyE2E"

    val inst get() = InstrumentationRegistry.getInstrumentation()
    val ctx: Context get() = inst.targetContext
    val device: UiDevice get() = UiDevice.getInstance(inst)
    val nm: NotificationManager get() = ctx.getSystemService(NotificationManager::class.java)

    fun log(msg: String) = Log.i(TAG, msg)

    /** Runs a command as the shell user, like `adb shell`. Words are split on spaces, with no quoting. */
    fun shell(cmd: String): String {
        val pfd = inst.uiAutomation.executeShellCommand(cmd)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }.also {
            log("$ $cmd -> ${it.trim().take(300)}")
        }
    }

    fun awake() {
        device.wakeUp()
        shell("wm dismiss-keyguard")
    }

    /**
     * Opens Complete Privacy. A freshly booted emulator can still be showing a system dialog (for example
     * "app isn't responding") over everything, so if the app doesn't show, close system dialogs and try again.
     */
    fun openApp() {
        repeat(3) { attempt ->
            awake()
            if (attempt > 0) {
                log("App not on screen, closing system dialogs and trying again")
                shell("am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS")
                device.pressBack()
            }
            ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            if (device.wait(Until.hasObject(By.text("Complete Privacy")), 20_000)) return
        }
        need(By.text("Complete Privacy"), 1_000)
    }

    fun need(sel: androidx.test.uiautomator.BySelector, ms: Long = 10_000): UiObject2 =
        device.wait(Until.findObject(sel), ms) ?: run {
            fail("Not on screen: $sel")
            throw AssertionError()
        }

    /** Scrolls the screen's list until [text] shows, then returns it. */
    fun scrollTo(text: String): UiObject2 {
        device.findObject(By.text(text))?.let { return it }
        val list = need(By.scrollable(true))
        repeat(10) {
            list.scroll(Direction.DOWN, 0.8f)
            device.findObject(By.text(text))?.let { return it }
        }
        fail("Could not scroll to: $text")
        throw AssertionError()
    }

    /** The fake recorder app opens the mic for [seconds] seconds, as Instagram would for a voice note. */
    fun record(seconds: Int) {
        shell("am start -W -n $RECORDER/.RecordActivity --ei seconds $seconds")
    }

    /** Waits for a finished log entry newer than [since]. */
    fun waitForEntry(since: Long, ms: Long = 30_000): Entry {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) {
            MicLog.all(ctx).lastOrNull { it.start >= since && it.end != 0L }?.let { return it }
            Thread.sleep(250)
        }
        fail("No finished mic use in the log. Log: ${MicLog.all(ctx)}")
        throw AssertionError()
    }

    /** Titles of Complete Privacy's notifications showing now. */
    fun notificationTitles(): List<String> =
        nm.activeNotifications.mapNotNull { it.notification.extras.getCharSequence("android.title")?.toString() }

    fun waitForNotification(contains: String, ms: Long = 10_000): String {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) {
            notificationTitles().firstOrNull { it.contains(contains) }?.let { return it }
            Thread.sleep(250)
        }
        fail("No notification with '$contains'. Showing: ${notificationTitles()}")
        throw AssertionError()
    }

    fun serviceRunning(): Boolean = shell("dumpsys activity services $PKG").contains("MicWatchService")
}
