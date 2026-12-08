package com.completeprivacy

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.CAMERA
import android.Manifest.permission.RECORD_AUDIO
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

// The optional one-tap lock. It changes other apps' permissions, which Android only
// allows with Shizuku (or root). Everything else in Complete Privacy works without it.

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

data class App(
    val pkg: String, val label: String, val social: Boolean, val wants: List<String>, val has: Set<String>,
    val system: Boolean = false,
)

fun scan(ctx: Context): List<App> {
    val pm = ctx.packageManager
    @Suppress("DEPRECATION")
    return pm.getInstalledPackages(PackageManager.GET_PERMISSIONS).mapNotNull { p ->
        val ai = p.applicationInfo ?: return@mapNotNull null
        val social = p.packageName in SOCIAL
        val system = ai.flags and ApplicationInfo.FLAG_SYSTEM != 0
        // Built-in apps are listed only if they have an icon in the app drawer (like Google or Bixby), and the
        // one-tap lock never touches them, so the phone dialer and keyboard voice typing keep working.
        if (p.packageName == ctx.packageName) return@mapNotNull null
        if (system && !social && pm.getLaunchIntentForPackage(p.packageName) == null) return@mapNotNull null
        val req = p.requestedPermissions ?: return@mapNotNull null
        val flags = p.requestedPermissionsFlags ?: return@mapNotNull null
        val wants = GUARDED.filter { it in req }
        if (wants.isEmpty()) return@mapNotNull null
        val has = req.indices.filter { req[it] in GUARDED && flags[it] and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0 }
            .map { req[it] }.toSet()
        App(p.packageName, ai.loadLabel(pm).toString(), social, wants, has, system && !social)
    }.sortedWith(compareBy<App>({ RECORD_AUDIO !in it.has }, { !it.social }, { it.has.isEmpty() }, { it.label.lowercase() }))
}

fun relockExpired(prefs: SharedPreferences) {
    val now = System.currentTimeMillis()
    val expired = prefs.all.filterValues { (it as Long) < now }.keys
    if (expired.isEmpty()) return
    Shell.run(expired.joinToString("; ") { lockCmd(it, TEMP) })
    prefs.edit().apply { expired.forEach { remove(it) } }.apply()
}
