package com.completeprivacy

// Plain Kotlin with no Android calls, so the JUnit tests in app/src/test can check it directly.

/** One open mic recording, as Android reports it to an app without special access. */
data class Rec(val session: Int, val source: Int, val silenced: Boolean)

/** What changed between two reports: recordings that started and ones that stopped. */
data class Change(val started: List<Rec>, val ended: List<Rec>)

fun diff(before: Collection<Rec>, now: Collection<Rec>): Change {
    val was = before.map { it.session }.toSet()
    val isNow = now.map { it.session }.toSet()
    return Change(now.filter { it.session !in was }, before.filter { it.session !in isNow })
}

// MediaRecorder.AudioSource values. 8, 1997 and 1998 are internal audio or the radio, not the mic.
private const val REMOTE_SUBMIX = 8
private const val ECHO_REFERENCE = 1997
private const val RADIO_TUNER = 1998
const val HOTWORD_SOURCE = 1999

fun isMic(source: Int) = source != REMOTE_SUBMIX && source != ECHO_REFERENCE && source != RADIO_TUNER

/** What kind of mic use this is, in plain words, from the audio source the app asked for. */
fun sourceLabel(source: Int): String = when (source) {
    2, 3, 4 -> "Phone call"
    5 -> "Video recording"
    6 -> "Voice typing or voice search"
    7 -> "Call or voice chat"
    10 -> "Live audio"
    HOTWORD_SOURCE -> "Wake word listening (like \"Hey Google\" or \"Hi Bixby\")"
    else -> "Recording"
}

/** A UsageStatsManager event, reduced to what the guess needs. */
data class UsageEvent(val time: Long, val pkg: String, val resumed: Boolean)

/**
 * The app that was on screen at [at]: the newest app whose last screen event
 * before [at] was "resumed". Android stops apps in the background from
 * recording (since Android 9), so this is almost always the app using the mic.
 * Returns null when the top app is in [ignore] (home screen, this app, the
 * status bar) or nothing is known.
 */
fun onScreenApp(events: List<UsageEvent>, at: Long, ignore: Set<String>): String? {
    val last = HashMap<String, UsageEvent>()
    for (e in events.sortedBy { it.time }) if (e.time <= at) last[e.pkg] = e
    val top = last.values.filter { it.resumed }.maxByOrNull { it.time } ?: return null
    return top.pkg.takeIf { it !in ignore }
}

/** One line of the mic log. end = 0 while the mic is still on. */
data class Entry(
    val start: Long,
    val end: Long,
    val source: Int,
    val silenced: Boolean,
    val pkg: String?,
    val app: String?,
) {
    fun encode(): String =
        listOf(start, end, source, if (silenced) 1 else 0, pkg.orEmpty(), clean(app.orEmpty())).joinToString("\t")

    companion object {
        fun decode(line: String): Entry? {
            val p = line.split('\t')
            if (p.size != 6) return null
            return Entry(
                p[0].toLongOrNull() ?: return null,
                p[1].toLongOrNull() ?: return null,
                p[2].toIntOrNull() ?: return null,
                p[3] == "1",
                p[4].ifEmpty { null },
                p[5].ifEmpty { null },
            )
        }

        private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
    }
}

fun duration(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(1)
    return when {
        s < 60 -> "${s}s"
        s < 3600 -> "${s / 60}m ${s % 60}s"
        else -> "${s / 3600}h ${(s % 3600) / 60}m"
    }
}

/** The alert's title and text for a recording, named or not. */
fun alertText(app: String?, source: Int, silenced: Boolean): Pair<String, String> {
    val who = app ?: "An app"
    val title = if (silenced) "$who tried to use your mic" else "$who is using your mic"
    val body = buildString {
        append(sourceLabel(source))
        if (silenced) append(". Android blocked it, so the app only got silence.")
        else if (app == null) append(". Android hides the app's name. Tap the green dot at the top to see it.")
        else append(". It was on screen when the mic turned on.")
    }
    return title to body
}
