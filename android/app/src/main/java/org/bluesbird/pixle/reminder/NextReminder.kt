package org.bluesbird.pixle.reminder

import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * The next time after `now` that the clock shows `time` in the zone of `now`. A time that the clock skips in spring
 * moves on by the length of the gap. One that it shows twice in autumn counts only the first time.
 */
fun nextReminder(now: ZonedDateTime, time: LocalTime): ZonedDateTime {
    val today = now.toLocalDate()
    val reminderToday = today.atTime(time).atZone(now.zone)
    return if (reminderToday.isAfter(now)) reminderToday else today.plusDays(1).atTime(time).atZone(now.zone)
}
