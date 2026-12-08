package com.completeprivacy

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.CAMERA
import android.Manifest.permission.RECORD_AUDIO
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku
import java.text.DateFormat

// Meta apps first, then other ad-driven social apps. Every other user app that wants these permissions is listed too.
val SOCIAL = setOf(
    "com.facebook.katana", "com.facebook.lite", "com.facebook.orca", "com.facebook.mlite",
    "com.instagram.android", "com.instagram.lite", "com.instagram.barcelona",
    "com.whatsapp", "com.whatsapp.w4b", "com.facebook.stella",
    "com.facebook.services", "com.facebook.system", "com.facebook.appmanager",
    "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.snapchat.android",
    "com.twitter.android", "com.linkedin.android", "com.pinterest", "com.reddit.frontpage",
    "in.mohalla.sharechat", "in.mohalla.video",
)
val GUARDED = listOf(RECORD_AUDIO, CAMERA, ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)
val TEMP = listOf(RECORD_AUDIO, CAMERA) // what "Allow" hands back for a voice note / call; location stays off
val NAMES = mapOf(RECORD_AUDIO to "Mic", CAMERA to "Camera", ACCESS_FINE_LOCATION to "Location", ACCESS_COARSE_LOCATION to "Location")
const val ALLOW_MIN = 15

// Shell commands run through Shizuku as the shell user (no root). Package names come from PackageManager: [A-Za-z0-9._] only.
// user-fixed = Android auto-denies the app's own "allow mic?" prompt, so it can't nag its way back in.
fun lockCmd(pkg: String, perms: List<String>) =
    perms.joinToString("; ") { "pm revoke $pkg $it; pm set-permission-flags $pkg $it user-fixed" }

// ponytail: relock timer is a detached shell under Shizuku; a reboot loses it, so relockExpired() also runs on every app open
fun allowCmd(pkg: String, perms: List<String>, minutes: Int): String {
    val p = perms.filter { it in TEMP }
    return p.joinToString("; ") { "pm grant $pkg $it" } + "; (sleep ${minutes * 60}; ${lockCmd(pkg, p)}) &"
}

object Shell {
    // ponytail: Shizuku.newProcess went private in API 13; reflection is the common workaround. Move to a UserService if it breaks.
    private val newProcess by lazy {
        Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
            .apply { isAccessible = true }
    }

    fun running() = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    fun ready() = running() && runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
    fun run(cmd: String) {
        if (cmd.isBlank()) return
        (newProcess.invoke(null, arrayOf("sh", "-c", "exec >/dev/null 2>&1; $cmd"), null, null) as Process).waitFor()
    }
}

data class App(val pkg: String, val label: String, val social: Boolean, val wants: List<String>, val has: Set<String>)

fun scan(ctx: Context): List<App> {
    val pm = ctx.packageManager
    @Suppress("DEPRECATION")
    return pm.getInstalledPackages(PackageManager.GET_PERMISSIONS).mapNotNull { p ->
        val ai = p.applicationInfo ?: return@mapNotNull null
        val social = p.packageName in SOCIAL
        val system = ai.flags and ApplicationInfo.FLAG_SYSTEM != 0
        // System apps are skipped so the phone dialer / keyboard voice typing can never be locked out by accident.
        if (p.packageName == ctx.packageName || (system && !social)) return@mapNotNull null
        val req = p.requestedPermissions ?: return@mapNotNull null
        val flags = p.requestedPermissionsFlags ?: return@mapNotNull null
        val wants = GUARDED.filter { it in req }
        if (wants.isEmpty()) return@mapNotNull null
        val has = req.indices.filter { req[it] in GUARDED && flags[it] and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0 }
            .map { req[it] }.toSet()
        App(p.packageName, ai.loadLabel(pm).toString(), social, wants, has)
    }.sortedWith(compareBy<App>({ !it.social }, { it.has.isEmpty() }, { it.label.lowercase() }))
}

fun relockExpired(prefs: SharedPreferences) {
    val now = System.currentTimeMillis()
    val expired = prefs.all.filterValues { (it as Long) < now }.keys
    if (expired.isEmpty()) return
    Shell.run(expired.joinToString("; ") { lockCmd(it, TEMP) })
    prefs.edit().apply { expired.forEach { remove(it) } }.apply()
}

class MainActivity : ComponentActivity() {
    private var tick by mutableIntStateOf(0)
    private val onBinder = Shizuku.OnBinderReceivedListener { tick++ }
    private val onBinderDead = Shizuku.OnBinderDeadListener { tick++ }
    private val onPermission = Shizuku.OnRequestPermissionResultListener { _, _ -> tick++ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Shizuku.addBinderReceivedListenerSticky(onBinder)
        Shizuku.addBinderDeadListener(onBinderDead)
        Shizuku.addRequestPermissionResultListener(onPermission)
        setContent { Theme { Screen(tick) } }
    }

    override fun onResume() {
        super.onResume()
        tick++ // re-scan: the user may have changed permissions in Settings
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Screen(tick: Int) {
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
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = { LargeTopAppBar(title = { Text("Complete Privacy") }, scrollBehavior = scroll) },
    ) { pad ->
        LazyColumn(contentPadding = pad, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { if (apps == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)) else Status(list.count { RECORD_AUDIO in it.has }) }
            if (!ready) item { ShizukuCard(running) }
            else item {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ refresh(list.filter { it.social }.joinToString("; ") { lockCmd(it.pkg, it.wants) }) }, enabled = !busy) {
                        Text("Lock social apps")
                    }
                    OutlinedButton({ refresh(list.joinToString("; ") { lockCmd(it.pkg, it.wants) }) }, enabled = !busy) {
                        Text("Lock all")
                    }
                }
            }
            items(list, key = { it.pkg }) { a ->
                AppRow(
                    a, ready, busy, prefs.getLong(a.pkg, 0),
                    onLock = { prefs.edit().remove(a.pkg).apply(); refresh(lockCmd(a.pkg, a.wants)) },
                    onAllow = {
                        prefs.edit().putLong(a.pkg, System.currentTimeMillis() + ALLOW_MIN * 60_000L).apply()
                        refresh(allowCmd(a.pkg, a.wants, ALLOW_MIN))
                    },
                )
            }
        }
    }
}

@Composable
fun Status(hearing: Int) {
    val warn = hearing > 0
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (warn) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
        ),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (warn) Icons.Default.Warning else Icons.Default.Lock, null, Modifier.size(40.dp))
            Spacer(Modifier.width(16.dp))
            Column {
                Text(
                    when (hearing) { 0 -> "Mic locked"; 1 -> "1 app can use your mic"; else -> "$hearing apps can use your mic" },
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    "Locked apps get no mic, camera or location until you tap Allow. " +
                        "Android shows a green dot in the corner whenever any app is using the mic.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
fun ShizukuCard(running: Boolean) {
    val ctx = LocalContext.current
    OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("One-tap lock needs Shizuku", style = MaterialTheme.typography.titleMedium)
            Text(
                if (running) "Shizuku is running. Let Complete Privacy use it to change app permissions."
                else "Shizuku is a free app that lets Complete Privacy change other apps' permissions without root. " +
                    "Until then, tap any app below to lock it yourself in Android settings.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button({
                if (running) runCatching { Shizuku.requestPermission(0) }
                else ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api")))
            }) { Text(if (running) "Grant access" else "Get Shizuku") }
        }
    }
}

@Composable
fun AppRow(a: App, ready: Boolean, busy: Boolean, until: Long, onLock: () -> Unit, onAllow: () -> Unit) {
    val ctx = LocalContext.current
    val icon = remember(a.pkg) { runCatching { ctx.packageManager.getApplicationIcon(a.pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull() }
    val open = a.has.isNotEmpty()
    ListItem(
        modifier = Modifier.clickable {
            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${a.pkg}")))
        },
        leadingContent = { icon?.let { Image(it, null, Modifier.size(40.dp)) } },
        overlineContent = if (a.social) ({ Text("Social") }) else null,
        headlineContent = { Text(a.label) },
        supportingContent = {
            Text(
                when {
                    !open -> "Locked"
                    until > System.currentTimeMillis() -> "Allowed until " + DateFormat.getTimeInstance(DateFormat.SHORT).format(until)
                    else -> "Can use: " + a.has.map { NAMES.getValue(it) }.distinct().joinToString()
                },
                color = if (open) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
        },
        trailingContent = {
            when {
                !ready -> {}
                open -> FilledTonalButton(onLock, enabled = !busy) { Text("Lock") }
                a.wants.any { it in TEMP } -> TextButton(onAllow, enabled = !busy) { Text("Allow ${ALLOW_MIN}m") }
            }
        },
    )
}
