package com.completeprivacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    @Test
    fun diffFindsStartedAndEndedRecordings() {
        val a = Rec(1, 1, false)
        val b = Rec(2, 7, false)
        val c = Rec(3, 6, false)
        val change = diff(listOf(a, b), listOf(b, c))
        assertEquals(listOf(c), change.started)
        assertEquals(listOf(a), change.ended)
        assertEquals(Change(emptyList(), emptyList()), diff(listOf(a), listOf(a.copy(silenced = true))))
    }

    @Test
    fun internalAudioIsNotTheMic() {
        assertTrue(isMic(1))
        assertTrue(isMic(1999))
        assertFalse(isMic(8))
        assertFalse(isMic(1998))
    }

    @Test
    fun sourcesHavePlainNames() {
        assertEquals("Call or voice chat", sourceLabel(7))
        assertEquals("Voice typing or voice search", sourceLabel(6))
        assertEquals("Recording", sourceLabel(1))
        assertTrue(sourceLabel(1999).startsWith("Wake word"))
    }

    @Test
    fun onScreenAppIsTheNewestResumedApp() {
        val ev = listOf(
            UsageEvent(100, "com.whatsapp", true),
            UsageEvent(200, "com.whatsapp", false),
            UsageEvent(210, "com.instagram.android", true),
            UsageEvent(900, "com.later", true), // after the mic turned on: ignored
        )
        assertEquals("com.instagram.android", onScreenApp(ev, 500, emptySet()))
        assertEquals("com.whatsapp", onScreenApp(ev, 150, emptySet()))
        assertNull(onScreenApp(ev, 50, emptySet()))
    }

    @Test
    fun homeScreenOrThisAppOnTopMeansUnknown() {
        val ev = listOf(UsageEvent(100, "com.instagram.android", true), UsageEvent(150, "com.instagram.android", false), UsageEvent(160, "launcher", true))
        assertNull(onScreenApp(ev, 200, setOf("launcher")))
        assertEquals("launcher", onScreenApp(ev, 200, emptySet()))
    }

    @Test
    fun logLinesSurviveARoundTripAndRejectJunk() {
        val e = Entry(1000, 5000, 7, true, "com.whatsapp", "What\tsApp\nBusiness")
        val back = Entry.decode(e.encode())!!
        assertEquals("What sApp Business", back.app)
        assertEquals(e.copy(app = "What sApp Business"), back)
        val unknown = Entry(1, 0, 1, false, null, null)
        assertEquals(unknown, Entry.decode(unknown.encode()))
        assertNull(Entry.decode("junk"))
        assertNull(Entry.decode("a\tb\tc\td\te\tf"))
    }

    @Test
    fun durationsReadWell() {
        assertEquals("1s", duration(200))
        assertEquals("12s", duration(12_400))
        assertEquals("2m 5s", duration(125_000))
        assertEquals("1h 1m", duration(3_660_000))
    }

    @Test
    fun alertsSayWhoAndBeHonestWhenUnknown() {
        val (t1, b1) = alertText("Instagram", 6, false)
        assertEquals("Instagram is using your mic", t1)
        assertTrue(b1.contains("on screen"))
        val (t2, b2) = alertText(null, 1, false)
        assertEquals("An app is using your mic", t2)
        assertTrue(b2.contains("hides"))
        val (t3, b3) = alertText("Instagram", 1, true)
        assertEquals("Instagram tried to use your mic", t3)
        assertTrue(b3.contains("silence"))
    }
}
