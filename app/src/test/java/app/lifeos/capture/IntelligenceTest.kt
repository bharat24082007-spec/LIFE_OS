package app.lifeos.capture

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntelligenceTest {
    @Test fun extractsExplicitCalendarDate() {
        val insights = CaptureIntelligence.inspect("Robotics workshop\nRegister by December 21, 2027\nhttps://example.org/robotics")
        assertEquals(CaptureCategory.EVENTS, insights.category)
        assertEquals(LocalDate.of(2027, 12, 21).toEpochDay(), insights.action?.dueDay)
        assertTrue("https://example.org/robotics" in insights.details)
    }

    @Test fun leavesAmbiguousAndConflictingDatesUndated() {
        listOf("Submit by 7/8", "Submit tomorrow", "Submit by 2027-02-29", "Submit 2027-02-06 or 2027-02-07").forEach {
            val action = checkNotNull(CaptureIntelligence.inspect(it).action)
            assertNull(action.dueDay)
            assertTrue(action.reviewDate)
        }
    }

    @Test fun reservesFtsOperatorsForCode() {
        assertEquals("\"alpha*\" \"OR*\" \"beta*\"", ftsPrefixQuery("alpha\" OR :beta"))
    }
}
