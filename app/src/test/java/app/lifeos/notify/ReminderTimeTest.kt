package app.lifeos.notify

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReminderTimeTest {
    private val zone = ZoneId.of("America/New_York")

    @Test fun dailyRepeatKeepsWallTimeAcrossDaylightSaving() {
        val start = time("2027-03-13T09:00:00-05:00[America/New_York]")
        val expected = time("2027-03-14T09:00:00-04:00[America/New_York]")
        assertEquals(expected, nextOccurrence(start, start, 1, zone))
    }

    @Test fun weeklySchedulesSkipMissedDates() {
        val start = time("2027-03-02T09:00:00-05:00[America/New_York]")
        val now = time("2027-03-12T09:01:00-05:00[America/New_York]")
        val expected = time("2027-03-16T09:00:00-04:00[America/New_York]")
        assertEquals(expected, nextOccurrence(start, now, 7, zone))
        assertNull(nextOccurrence(start, now, 0, zone))
    }

    private fun time(value: String) = ZonedDateTime.parse(value).toInstant().toEpochMilli()
}
