package com.chipmullins.tablewhere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class MeetTimesTests {
    private val zone = ZoneId.of("America/New_York")
    private val en = Locale.US

    private fun date(h: Int, m: Int, s: Int = 0, day: Int = 26, month: Int = 10): Instant =
        ZonedDateTime.of(2026, month, day, h, m, s, 0, zone).toInstant()

    private fun clock(d: Instant) = DateTimeFormatter.ofPattern("HH:mm:ss").format(d.atZone(zone))
    private fun t(d: Instant) = MeetTimes.time(d, zone, en)

    @Test fun plansAWeekOutIncludeTheDate() {
        val now = date(12, 0) // Mon, Oct 26
        val nov2 = date(19, 0, day = 2, month = 11)
        val label = MeetTimes.label(nov2, now, zone, en)
        assertTrue(label, label.contains("Nov") && label.contains("2"))
        assertTrue(label, label.endsWith(t(nov2)))
        val phrase = MeetTimes.phrase(nov2, now, zone, en)
        assertTrue(phrase, phrase.endsWith(" at ${t(nov2)}") && phrase.contains("Nov"))
        assertTrue(MeetTimes.label(date(19, 0, day = 31), now, zone, en).startsWith("Sat "))
    }

    @Test fun labelSaysTomorrowOrTheDay() {
        val now = date(23, 10)
        assertEquals(t(date(23, 45)), MeetTimes.label(date(23, 45), now, zone, en))
        assertEquals("Tomorrow ${t(date(19, 0, day = 27))}", MeetTimes.label(date(19, 0, day = 27), now, zone, en))
        assertEquals("tomorrow at ${t(date(19, 0, day = 27))}", MeetTimes.phrase(date(19, 0, day = 27), now, zone, en))
        assertEquals("at ${t(date(23, 45))}", MeetTimes.phrase(date(23, 45), now, zone, en))
        assertEquals("Sat at ${t(date(19, 0, day = 31))}", MeetTimes.phrase(date(19, 0, day = 31), now, zone, en))
    }

    @Test fun roundsUpToQuarterHours() {
        assertEquals("18:45:00", clock(MeetTimes.nextQuarterHour(date(18, 31), zone)))
        assertEquals("18:45:00", clock(MeetTimes.nextQuarterHour(date(18, 45), zone)))
        assertEquals("19:00:00", clock(MeetTimes.nextQuarterHour(date(18, 45, 10), zone)))
        assertEquals("00:00:00", clock(MeetTimes.nextQuarterHour(date(23, 50), zone)))
    }

    @Test fun slotsAreCleanAndAtLeastFifteenMinutesOut() {
        assertEquals(listOf("18:45:00", "19:00:00", "19:15:00", "19:30:00", "19:45:00"),
            MeetTimes.slots(date(18, 16), zone = zone).map(::clock))
        assertEquals(listOf("18:15:00", "18:30:00"), MeetTimes.slots(date(18, 0), count = 2, zone = zone).map(::clock))
    }

    @Test fun customTimeRollsToTomorrowWhenPast() {
        assertEquals(date(19, 30), MeetTimes.resolve(19, 30, date(18, 0), zone))
        assertEquals(date(7, 0, day = 27), MeetTimes.resolve(7, 0, date(18, 0), zone))
    }
}
