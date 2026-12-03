package com.chipmullins.tablewhere.core

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Meeting-time choices for a decided group pick. Times snap to quarter hours so
 * buttons read "6:45 PM", never "6:31 PM".
 */
object MeetTimes {
    const val STEP = 15

    /** The first quarter hour at least `lead` minutes out, then every 15 minutes after. */
    fun slots(from: Instant = Instant.now(), lead: Int = 15, count: Int = 5, zone: ZoneId = ZoneId.systemDefault()): List<Instant> {
        val first = nextQuarterHour(from.plusSeconds(lead * 60L), zone)
        return (0 until count).map { first.plusSeconds(it * STEP * 60L) }
    }

    /** Rounds up to :00/:15/:30/:45 with zero seconds. A time already on one stays put. */
    fun nextQuarterHour(onOrAfter: Instant, zone: ZoneId = ZoneId.systemDefault()): Instant {
        val z = onOrAfter.atZone(zone)
        val hasSeconds = z.second > 0 || z.nano > 0
        var add = (STEP - z.minute % STEP) % STEP
        if (add == 0 && hasSeconds) add = STEP
        return z.truncatedTo(ChronoUnit.MINUTES).plusMinutes(add.toLong()).toInstant()
    }

    /** A custom clock-face time: today if still ahead of `now`, otherwise tomorrow. */
    fun resolve(hour: Int, minute: Int, after: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): Instant {
        val today = after.atZone(zone).withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        if (today.toInstant().isAfter(after)) return today.toInstant()
        return today.plusDays(1).toInstant()
    }

    fun time(date: Instant, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(date.atZone(zone))

    /** "7:00 PM" today, "Tomorrow 7:00 PM", "Sat 7:00 PM", or "Sat, Nov 14 7:00 PM" a week+ out. */
    fun label(date: Instant, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
        val t = time(date, zone, locale)
        val d = date.atZone(zone)
        val days = ChronoUnit.DAYS.between(now.atZone(zone).toLocalDate(), d.toLocalDate())
        return when {
            days == 0L -> t
            days == 1L -> "Tomorrow $t"
            days in 2..6 -> "${DateTimeFormatter.ofPattern("EEE", locale).format(d)} $t"
            else -> "${DateTimeFormatter.ofPattern("EEE, MMM d", locale).format(d)} $t"
        }
    }

    /** "at 7:00 PM", "tomorrow at 7:00 PM", "Sat at 7:00 PM". */
    fun phrase(date: Instant, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
        val t = time(date, zone, locale)
        val l = label(date, now, zone, locale)
        if (l == t) return "at $t"
        if (l.startsWith("Tomorrow ")) return "tomorrow at $t"
        return "${l.dropLast(t.length + 1)} at $t"
    }

    @Suppress("unused")
    internal fun zoned(date: Instant, zone: ZoneId): ZonedDateTime = date.atZone(zone)
}
