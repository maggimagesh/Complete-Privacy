package com.completeprivacy

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.util.Log
import android.service.quicksettings.TileService
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

/** Turning the mic guard on and off, and whether Android lets it name apps. */
object MicGuard {
    private const val PREFS = "guard"
    private const val KEY_ON = "on"

    fun isOn(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ON, false)

    fun turnOn(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, true).apply()
        ctx.startForegroundService(Intent(ctx, MicWatchService::class.java))
        refreshTile(ctx)
    }

    fun turnOff(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, false).apply()
        ctx.stopService(Intent(ctx, MicWatchService::class.java))
        refreshTile(ctx)
    }

    /** Usage access lets the guard see which app was on screen. The user switches it on in Settings. */
    fun canNameApps(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName) ==
            AppOpsManager.MODE_ALLOWED
    }

    fun refreshTile(ctx: Context) {
        runCatching { TileService.requestListeningState(ctx, ComponentName(ctx, GuardTile::class.java)) }
    }

    /** Apps whose being on top says nothing about who uses the mic: the home screen, this app, the status bar. */
    fun ignoredApps(ctx: Context): Set<String> {
        val home = ctx.packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY,
        ).map { it.activityInfo.packageName }
        return home.toSet() + ctx.packageName + "com.android.systemui"
    }

    /** The app that was on screen when the mic turned on, or null if Android won't say. */
    fun guessApp(ctx: Context, at: Long): Pair<String, String>? {
        if (!canNameApps(ctx)) return null
        val usm = ctx.getSystemService(UsageStatsManager::class.java)
        val list = ArrayList<UsageEvent>()
        val events = usm.queryEvents(at - 30 * 60_000L, at + 1L)
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> list += UsageEvent(e.timeStamp, e.packageName, true)
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED ->
                    list += UsageEvent(e.timeStamp, e.packageName, false)
            }
        }
        val pkg = onScreenApp(list, at, ignoredApps(ctx)) ?: return null
        val label = runCatching {
            ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
        return pkg to label
    }
}

/** The mic log, kept in the app's private storage. Nothing leaves the phone. */
object MicLog {
    private const val MAX = 300
    private val lock = Any()
    val changes = MutableStateFlow(0)

    private fun file(ctx: Context) = File(ctx.filesDir, "miclog.tsv")

    fun all(ctx: Context): List<Entry> = synchronized(lock) {
        val f = file(ctx)
        if (!f.exists()) emptyList() else f.readLines().mapNotNull { Entry.decode(it) }
    }

    private fun write(ctx: Context, entries: List<Entry>) {
        file(ctx).writeText(entries.takeLast(MAX).joinToString("") { it.encode() + "\n" })
        changes.value++
    }

    fun add(ctx: Context, e: Entry) = synchronized(lock) { write(ctx, all(ctx) + e) }

    fun end(ctx: Context, start: Long, source: Int, at: Long) = synchronized(lock) {
        val list = all(ctx).toMutableList()
        val i = list.indexOfLast { it.start == start && it.source == source && it.end == 0L }
        if (i >= 0) {
            list[i] = list[i].copy(end = at)
            write(ctx, list)
        }
    }

    fun name(ctx: Context, start: Long, source: Int, pkg: String, app: String) = synchronized(lock) {
        val list = all(ctx).toMutableList()
        val i = list.indexOfLast { it.start == start && it.source == source && it.pkg == null }
        if (i >= 0) {
            list[i] = list[i].copy(pkg = pkg, app = app)
            write(ctx, list)
        }
    }

    fun clear(ctx: Context) = synchronized(lock) { write(ctx, emptyList()) }
}

/**
 * Runs while the mic guard is on. Android tells every app when any recording
 * starts or stops (AudioManager's recording callback), but hides who is
 * recording from apps without system access. So this service names the app
 * that was on screen, when the user allows Usage access, and says "An app"
 * when it can't tell.
 */
class MicWatchService : Service() {
    private class Open(val rec: Rec, val start: Long) {
        var pkg: String? = null
        var app: String? = null
        var named = false
        var quiet = false
        var end = 0L
    }

    private val handler = Handler(Looper.getMainLooper())
    private val open = HashMap<Int, Open>()
    private var lastWakeWordAlert = 0L
    private lateinit var audio: AudioManager
    private lateinit var nm: NotificationManager

    private val callback = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
            update(configs.orEmpty())
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audio = getSystemService(AudioManager::class.java)
        nm = getSystemService(NotificationManager::class.java)
        channels(this)
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            startForeground(ONGOING_ID, ongoing(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(ONGOING_ID, ongoing())
        }
        audio.registerAudioRecordingCallback(callback, handler)
        update(audio.activeRecordingConfigurations)
        running.value = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!MicGuard.isOn(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        audio.unregisterAudioRecordingCallback(callback)
        handler.removeCallbacksAndMessages(null)
        val now = System.currentTimeMillis()
        open.values.forEach { MicLog.end(this, it.start, it.rec.source, now) }
        open.clear()
        live.value = emptyList()
        running.value = false
        super.onDestroy()
    }

    private fun update(configs: List<AudioRecordingConfiguration>) {
        val now = System.currentTimeMillis()
        val recs = configs.filter { isMic(it.clientAudioSource) }
            .map { Rec(it.clientAudioSessionId, it.clientAudioSource, it.isClientSilenced) }
            .distinctBy { it.session }
        val change = diff(open.values.map { it.rec }, recs)
        for (r in change.started) {
            val o = Open(r, now)
            open[r.session] = o
            MicLog.add(this, Entry(now, 0, r.source, r.silenced, null, null))
            // Android writes down which app came on screen a moment after the app starts, and an app often
            // opens the mic while it is still starting. So the guard waits a moment before it names the app.
            handler.postDelayed({ name(o) }, NAME_DELAY_MS)
        }
        for (r in change.ended) {
            val o = open.remove(r.session) ?: continue
            o.end = now
            MicLog.end(this, o.start, r.source, now)
            if (o.named && !o.quiet) alert(o)
        }
        showLive()
    }

    private fun name(o: Open) {
        val who = runCatching { MicGuard.guessApp(this, o.start + NAME_DELAY_MS) }.getOrNull()
        o.pkg = who?.first
        o.app = who?.second
        o.named = true
        if (who != null) MicLog.name(this, o.start, o.rec.source, who.first, who.second)
        // "Hey Google" style listening can switch on and off often: alert once per 10 minutes, log every time.
        if (o.rec.source == HOTWORD_SOURCE) {
            if (o.start - lastWakeWordAlert < WAKE_WORD_QUIET_MS) o.quiet = true else lastWakeWordAlert = o.start
        }
        if (!o.quiet) alert(o)
        showLive()
    }

    private fun showLive() {
        live.value = open.values.sortedBy { it.start }.map { it.app ?: "An app" }
    }

    private fun alert(o: Open) {
        val (title, body) = alertText(o.app, o.rec.source, o.rec.silenced)
        val n = Notification.Builder(this, ALERT_CHANNEL)
            .setSmallIcon(R.drawable.ic_mic_alert)
            .setContentTitle(if (o.end == 0L) title else "${o.app ?: "An app"} used your mic for ${duration(o.end - o.start)}")
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setCategory(Notification.CATEGORY_STATUS)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setWhen(o.start)
            .setShowWhen(true)
            .setContentIntent(openApp(this, TAB_LOG))
            .build()
        runCatching { nm.notify(ALERT_BASE + (o.rec.session and 0xffff), n) }
    }

    private fun ongoing(): Notification =
        Notification.Builder(this, GUARD_CHANNEL)
            .setSmallIcon(R.drawable.ic_mic_guard)
            .setContentTitle("Mic guard is on")
            .setContentText("You'll get an alert whenever any app turns on the mic.")
            .setOngoing(true)
            .setContentIntent(openApp(this, TAB_GUARD))
            .build()

    companion object {
        const val GUARD_CHANNEL = "guard"
        const val ALERT_CHANNEL = "mic_alerts"
        const val ONGOING_ID = 1
        const val ALERT_BASE = 1000
        const val EXTRA_TAB = "tab"
        const val TAB_GUARD = 0
        const val TAB_LOG = 1

        /** Who is using the mic right now ("An app" when Android hides the name). */
        val live = MutableStateFlow<List<String>>(emptyList())
        val running = MutableStateFlow(false)
        const val WAKE_WORD_QUIET_MS = 10 * 60_000L
        const val NAME_DELAY_MS = 1_500L

        fun channels(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(GUARD_CHANNEL, "Mic guard running", NotificationManager.IMPORTANCE_MIN).apply {
                    description = "The quiet notice Android needs while the guard watches the mic."
                },
            )
            nm.createNotificationChannel(
                NotificationChannel(ALERT_CHANNEL, "Mic alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "An alert each time any app turns on the mic."
                },
            )
        }

        fun openApp(ctx: Context, tab: Int): PendingIntent = PendingIntent.getActivity(
            ctx, tab,
            Intent(ctx, MainActivity::class.java).putExtra(EXTRA_TAB, tab).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

/** Starts the guard again after a restart or an app update, if it was on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (!MicGuard.isOn(ctx)) return
        runCatching { MicGuard.turnOn(ctx) }
            .onSuccess { Log.i("MicGuard", "Guard started after ${intent.action}") }
            .onFailure { Log.w("MicGuard", "Could not start the guard after ${intent.action}", it) }
    }
}

/** A Quick Settings tile that turns the mic guard on and off. */
class GuardTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        val on = MicGuard.isOn(this)
        tile.state = if (on) android.service.quicksettings.Tile.STATE_ACTIVE else android.service.quicksettings.Tile.STATE_INACTIVE
        tile.subtitle = if (on) "On" else "Off"
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (MicGuard.isOn(this)) {
            MicGuard.turnOff(this)
        } else {
            val started = runCatching { MicGuard.turnOn(this) }.isSuccess
            // Android can refuse to start the guard from the tile; open the app, which starts it.
            if (!started) openAppFromTile()
        }
        onStartListening()
    }

    private fun openAppFromTile() {
        val pi = MicWatchService.openApp(this, MicWatchService.TAB_GUARD)
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
