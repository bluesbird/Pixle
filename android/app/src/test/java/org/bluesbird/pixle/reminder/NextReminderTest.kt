package org.bluesbird.pixle.reminder

import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class NextReminderTest {
    @Test
    fun `is later today while the time is still to come`() =
        assertNext("2026-10-28T09:00+01:00[Europe/Berlin]", "09:00", now = "2026-10-28T08:59:59+01:00[Europe/Berlin]")

    @Test
    fun `is tomorrow from the moment the time is reached`() {
        assertNext("2026-10-29T09:00+01:00[Europe/Berlin]", "09:00", now = "2026-10-28T09:00+01:00[Europe/Berlin]")
        assertNext("2026-10-29T09:00+01:00[Europe/Berlin]", "09:00", now = "2026-10-28T21:30+01:00[Europe/Berlin]")
    }

    @Test
    fun `crosses midnight and the end of the year`() {
        assertNext("2026-10-29T00:05+01:00[Europe/Berlin]", "00:05", now = "2026-10-28T23:55+01:00[Europe/Berlin]")
        assertNext("2027-01-01T09:00+01:00[Europe/Berlin]", "09:00", now = "2026-12-31T09:00+01:00[Europe/Berlin]")
    }

    @Test
    fun `follows the phone into another time zone`() {
        // The same moment in both places.
        assertNext("2026-10-29T09:00+01:00[Europe/Berlin]", "09:00", now = "2026-10-28T13:00+01:00[Europe/Berlin]")
        assertNext("2026-10-28T09:00-05:00[America/Lima]", "09:00", now = "2026-10-28T07:00-05:00[America/Lima]")
    }

    @Test
    fun `keeps its time when daylight saving starts and ends`() {
        assertNext("2026-03-29T09:00+02:00[Europe/Berlin]", "09:00", now = "2026-03-28T09:00+01:00[Europe/Berlin]")
        assertNext("2026-10-25T09:00+01:00[Europe/Berlin]", "09:00", now = "2026-10-24T09:00+02:00[Europe/Berlin]")
    }

    @Test
    fun `moves a time that the clock skips, only for that day`() {
        assertNext("2026-03-29T03:30+02:00[Europe/Berlin]", "02:30", now = "2026-03-28T02:30+01:00[Europe/Berlin]")
        assertNext("2026-03-30T02:30+02:00[Europe/Berlin]", "02:30", now = "2026-03-29T03:30+02:00[Europe/Berlin]")
    }

    @Test
    fun `reminds once when the clock shows the time twice`() {
        assertNext("2026-10-25T02:30+02:00[Europe/Berlin]", "02:30", now = "2026-10-24T02:30+02:00[Europe/Berlin]")
        assertNext("2026-10-26T02:30+01:00[Europe/Berlin]", "02:30", now = "2026-10-25T02:30+02:00[Europe/Berlin]")
        assertNext("2026-10-26T02:30+01:00[Europe/Berlin]", "02:30", now = "2026-10-25T02:10+01:00[Europe/Berlin]")
    }

    private fun assertNext(expected: String, time: String, now: String) =
        assertEquals(ZonedDateTime.parse(expected), nextReminder(ZonedDateTime.parse(now), LocalTime.parse(time)))
}
