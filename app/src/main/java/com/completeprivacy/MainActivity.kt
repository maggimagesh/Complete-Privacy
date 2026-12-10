package com.completeprivacy

import android.Manifest
import android.Manifest.permission.RECORD_AUDIO
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku
import java.text.DateFormat
import java.util.Date

class MainActivity : ComponentActivity() {
    private var tick by mutableIntStateOf(0)
    private var tab by mutableIntStateOf(MicWatchService.TAB_GUARD)
    private val onBinder = Shizuku.OnBinderReceivedListener { tick++ }
    private val onBinderDead = Shizuku.OnBinderDeadListener { tick++ }
    private val onPermission = Shizuku.OnRequestPermissionResultListener { _, _ -> tick++ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        MicWatchService.channels(this)
        tab = intent.getIntExtra(MicWatchService.EXTRA_TAB, tab)
        Shizuku.addBinderReceivedListenerSticky(onBinder)
        Shizuku.addBinderDeadListener(onBinderDead)
        Shizuku.addRequestPermissionResultListener(onPermission)
        setContent { Theme { Screen(tick, tab) { tab = it } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        tab = intent.getIntExtra(MicWatchService.EXTRA_TAB, tab)
    }

    override fun onResume() {
        super.onResume()
        // The guard may have been stopped (or refused to start from the tile): start it again if it should be on.
        if (MicGuard.isOn(this) && !MicWatchService.running.value) runCatching { MicGuard.turnOn(this) }
        tick++ // re-check: the user may have changed permissions in Settings
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(onBinder)
        Shizuku.removeBinderDeadListener(onBinderDead)
        Shizuku.removeRequestPermissionResultListener(onPermission)
        super.onDestroy()
    }
}

@Composable
fun Theme(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val dark = isSystemInDarkTheme()
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/** Opens the first of these screens that the phone has. */
fun open(ctx: Context, vararg intents: Intent) {
    for (i in intents) {
        if (runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }
}

fun appSettings(pkg: String) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))

/** Android's privacy page, with the "Microphone access" switch that cuts the mic for every app. */
fun openMicSwitch(ctx: Context) = open(ctx, Intent(Settings.ACTION_PRIVACY_SETTINGS), Intent(Settings.ACTION_SETTINGS))

/**
 * Android's privacy dashboard: which app used the mic, and when. The dashboard's own action isn't public, so
 * this tries it and falls back to the privacy page, where the dashboard is the first entry.
 */
fun openMicHistory(ctx: Context) = open(
    ctx,
    Intent("android.intent.action.REVIEW_PERMISSION_HISTORY")
        .putExtra("android.intent.extra.PERMISSION_GROUP_NAME", Manifest.permission_group.MICROPHONE),
    Intent("android.intent.action.REVIEW_PERMISSION_USAGE"),
    Intent(Settings.ACTION_PRIVACY_SETTINGS),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Screen(tick: Int, tab: Int, onTab: (Int) -> Unit) {
    Scaffold(
        topBar = { TopAppBar(title = { Text("Complete Privacy") }) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, { onTab(0) }, { Icon(Icons.Default.Lock, null) }, label = { Text("Guard") })
                NavigationBarItem(tab == 1, { onTab(1) }, { Icon(Icons.Default.List, null) }, label = { Text("Log") })
                NavigationBarItem(tab == 2, { onTab(2) }, { Icon(Icons.Default.Info, null) }, label = { Text("Apps") })
            }
        },
    ) { pad ->
        when (tab) {
            0 -> GuardTab(pad, tick)
            1 -> LogTab(pad)
            else -> AppsTab(pad, tick)
        }
    }
}

// ---------- Guard ----------

@Composable
fun GuardTab(pad: PaddingValues, tick: Int) {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(MicGuard.isOn(ctx)) }
    var canName by remember { mutableStateOf(MicGuard.canNameApps(ctx)) }
    var canNotify by remember { mutableStateOf(notificationsAllowed(ctx)) }
    LaunchedEffect(tick) {
        on = MicGuard.isOn(ctx)
        canName = MicGuard.canNameApps(ctx)
        canNotify = notificationsAllowed(ctx)
    }
    val live by MicWatchService.live.collectAsState()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        canNotify = it
        MicGuard.turnOn(ctx)
        on = true
    }
    fun switch(want: Boolean) {
        when {
            !want -> { MicGuard.turnOff(ctx); on = false }
            !notificationsAllowed(ctx) -> ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            else -> { MicGuard.turnOn(ctx); on = true }
        }
    }

    LazyColumn(contentPadding = pad, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            val warn = live.isNotEmpty()
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = when {
                        warn -> MaterialTheme.colorScheme.errorContainer
                        on -> MaterialTheme.colorScheme.primaryContainer
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    },
                ),
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (warn) Icons.Default.Warning else Icons.Default.Lock, null, Modifier.size(36.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("Mic guard", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        Switch(on, { switch(it) }, Modifier.semantics { contentDescription = "Mic guard switch" })
                    }
                    Text(
                        when {
                            warn -> "Mic in use right now: " + live.distinct().joinToString()
                            on -> "On. You'll get an alert the moment any app turns on the mic, and every time is saved in the Log."
                            else -> "Off. Switch it on to get an alert whenever any app turns on your mic, even for a second."
                        },
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
        if (on && !canNotify) item {
            Tip(
                "Alerts are blocked",
                "Android isn't letting Complete Privacy show notifications, so you won't see alerts. The Log still records everything.",
                "Allow notifications",
            ) { open(ctx, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)) }
        }
        item {
            if (canName) {
                Tip("Naming apps: on", "When the mic turns on, the alert names the app that was on screen.", null) {}
            } else {
                Tip(
                    "Let it name the app",
                    "Android hides which app opened the mic. If you allow Usage access, Complete Privacy names the app that was on " +
                        "screen at that moment, which is the app using the mic almost every time. Find Complete Privacy in the list and switch it on.",
                    "Allow usage access",
                ) {
                    open(
                        ctx,
                        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${ctx.packageName}")),
                        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
                    )
                }
            }
        }
        item {
            Tip(
                "Turn the mic off for every app",
                "Android has one switch that cuts the mic for all apps at once: Microphone access. Turn it off and every app, " +
                    "Instagram included, gets only silence until you turn it back on. Tip: add the Microphone access tile to " +
                    "Quick Settings (swipe down twice, tap the pencil) to flip it in one tap.",
                "Open mic switch",
            ) { openMicSwitch(ctx) }
        }
        item {
            Tip(
                "Who used the mic",
                "Android's Privacy dashboard lists every app that used the mic, with times, including uses from before you " +
                    "switched the guard on.",
                "See mic history",
            ) { openMicHistory(ctx) }
        }
        item {
            Tip(
                "Keep the guard running",
                "Samsung phones can stop apps to save battery. If alerts stop, open App info, then Battery, and choose Unrestricted.",
                "Open app info",
            ) { open(ctx, appSettings(ctx.packageName)) }
        }
        item {
            Text(
                "What Android allows: since Android 9 no app can record while it's in the background, and Android shows a green " +
                    "dot at the top whenever any app uses the mic. Complete Privacy has no internet permission, so nothing it " +
                    "sees ever leaves your phone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
    }
}

fun notificationsAllowed(ctx: Context) =
    ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

@Composable
fun Tip(title: String, body: String, action: String?, onAction: () -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium)
            if (action != null) FilledTonalButton(onAction) { Text(action) }
        }
    }
}

// ---------- Log ----------

@Composable
fun LogTab(pad: PaddingValues) {
    val ctx = LocalContext.current
    val changes by MicLog.changes.collectAsState()
    var entries by remember { mutableStateOf<List<Entry>>(emptyList()) }
    LaunchedEffect(changes) { entries = MicLog.all(ctx).reversed() }
    val time = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

    LazyColumn(contentPadding = pad) {
        item {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when (entries.size) { 0 -> "No mic use seen yet"; 1 -> "Mic used once"; else -> "Mic used ${entries.size} times" },
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                if (entries.isNotEmpty()) TextButton({ MicLog.clear(ctx) }) { Text("Clear") }
            }
        }
        if (entries.isEmpty()) item {
            Text(
                if (MicGuard.isOn(ctx)) "Every time an app turns on the mic, it shows up here with the time."
                else "Switch on the Mic guard to start the log.",
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        items(entries, key = { "${it.start}-${it.source}-${it.pkg}" }) { e ->
            ListItem(
                modifier = if (e.pkg != null) Modifier.clickable { open(ctx, appSettings(e.pkg)) } else Modifier,
                headlineContent = { Text(e.app ?: "An app (Android hid the name)") },
                supportingContent = {
                    Text(
                        sourceLabel(e.source) + (if (e.silenced) " · blocked, got silence" else "") + "\n" +
                            time.format(Date(e.start)) + " · " +
                            if (e.end == 0L) "still on" else duration(e.end - e.start),
                    )
                },
            )
            HorizontalDivider()
        }
    }
}

// ---------- Apps ----------

@Composable
fun AppsTab(pad: PaddingValues, tick: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { ctx.getSharedPreferences("allow", Context.MODE_PRIVATE) }
    var apps by remember { mutableStateOf<List<App>?>(null) }
    var running by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    fun refresh(cmd: String = "") = scope.launch(Dispatchers.IO) {
        busy = true
        running = Shell.running()
        ready = Shell.ready()
        if (ready) runCatching { Shell.run(cmd); relockExpired(prefs) }
        apps = scan(ctx)
        busy = false
    }
    LaunchedEffect(tick) { refresh() }

    val list = apps.orEmpty()
    val user = list.filter { !it.system }
    LazyColumn(contentPadding = pad, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            if (apps == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
            else MicCount(list.count { RECORD_AUDIO in it.has })
        }
        if (ready) item {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ refresh(user.filter { it.social }.joinToString("; ") { lockCmd(it.pkg, it.wants) }) }, enabled = !busy) {
                    Text("Lock social apps")
                }
                OutlinedButton({ refresh(user.joinToString("; ") { lockCmd(it.pkg, it.wants) }) }, enabled = !busy) {
                    Text("Lock all")
                }
            }
        }
        items(list, key = { it.pkg }) { a ->
            AppRow(
                a, ready && !a.system, busy, prefs.getLong(a.pkg, 0),
                onLock = { prefs.edit().remove(a.pkg).apply(); refresh(lockCmd(a.pkg, a.wants)) },
                onAllow = {
                    prefs.edit().putLong(a.pkg, System.currentTimeMillis() + ALLOW_MIN * 60_000L).apply()
                    refresh(allowCmd(a.pkg, a.wants, ALLOW_MIN))
                },
            )
        }
        item { ShizukuCard(running, ready) }
    }
}

@Composable
fun MicCount(hearing: Int) {
    val warn = hearing > 0
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (warn) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
        ),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                when (hearing) { 0 -> "No app can use your mic"; 1 -> "1 app can use your mic"; else -> "$hearing apps can use your mic" },
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                "Tap an app, then Permissions, then Microphone, and pick \"Ask every time\" or \"Don't allow\". " +
                    "With \"Ask every time\", the app can use the mic only after you say yes, like when you tap its voice note button or call.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
fun ShizukuCard(running: Boolean, ready: Boolean) {
    OutlinedCard(Modifier.fillMaxWidth().padding(16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Optional: one-tap lock", style = MaterialTheme.typography.titleMedium)
            Text(
                when {
                    ready -> "Shizuku is connected. The Lock and Allow buttons above change permissions for you."
                    running -> "Shizuku is running. Let Complete Privacy use it to lock apps in one tap."
                    else -> "You don't need this. If you ever install the free Shizuku app, Complete Privacy can also lock " +
                        "apps for you in one tap instead of you changing each one in Settings."
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            if (running && !ready) Button({ runCatching { Shizuku.requestPermission(0) } }) { Text("Grant access") }
        }
    }
}

@Composable
fun AppRow(a: App, canLock: Boolean, busy: Boolean, until: Long, onLock: () -> Unit, onAllow: () -> Unit) {
    val ctx = LocalContext.current
    val icon = remember(a.pkg) { runCatching { ctx.packageManager.getApplicationIcon(a.pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull() }
    val mic = RECORD_AUDIO in a.has
    ListItem(
        modifier = Modifier.clickable { open(ctx, appSettings(a.pkg)) },
        leadingContent = { icon?.let { Image(it, null, Modifier.size(40.dp)) } },
        overlineContent = when {
            a.social -> ({ Text("Social") })
            a.system -> ({ Text("Built-in") })
            else -> null
        },
        headlineContent = { Text(a.label) },
        supportingContent = {
            Text(
                when {
                    a.has.isEmpty() -> "Locked"
                    until > System.currentTimeMillis() -> "Allowed until " + DateFormat.getTimeInstance(DateFormat.SHORT).format(until)
                    else -> "Can use: " + a.has.map { NAMES.getValue(it) }.distinct().joinToString()
                },
                color = if (mic) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
        },
        trailingContent = {
            when {
                !canLock -> {}
                a.has.isNotEmpty() -> FilledTonalButton(onLock, enabled = !busy) { Text("Lock") }
                a.wants.any { it in TEMP } -> TextButton(onAllow, enabled = !busy) { Text("Allow ${ALLOW_MIN}m") }
            }
        },
    )
}
