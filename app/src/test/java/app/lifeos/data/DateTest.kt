package app.lifeos.data

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class DateTest {
    @Test fun acceptsIsoCalendarDates() {
        assertEquals(LocalDate.of(2028, 2, 29).toEpochDay(), parseDueDay(" 2028-02-29 "))
        assertNull(parseDueDay(" "))
    }

    @Test fun rejectsAmbiguousAndInvalidDates() {
        listOf("01/02/2027", "tomorrow", "2027-02-29", "0000-01-01").forEach { input ->
            assertThrows(IllegalArgumentException::class.java) { parseDueDay(input) }
        }
    }
}
