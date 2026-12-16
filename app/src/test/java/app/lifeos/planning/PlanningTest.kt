package app.lifeos.planning

import app.lifeos.data.Priority
import app.lifeos.data.Task
import app.lifeos.data.TaskState
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanningTest {
    @Test fun confirmedTasksRankByUrgencyThenPriority() {
        val sample = Task(id = 1, title = "Test", details = "", createdAt = 1, dueDay = 5)
        val low = sample.copy(id = 2, dueDay = 6, priority = Priority.LOW)
        val high = low.copy(id = 3, priority = Priority.HIGH)
        val suggested = sample.copy(id = 4, state = TaskState.SUGGESTED, dueDay = 2)
        assertEquals(listOf(1L, 3L, 2L), Planning.rank(listOf(low, high, sample, suggested), 6).map { it.id })
    }

    @Test fun rejectsDstGapAndReverseSchedule() {
        val zone = ZoneId.of("America/New_York")
        assertTrue(runCatching { eventDraft("Sample", "2027-03-14 02:30", "2027-03-14 03:45", "", zone) }.isFailure)
        assertTrue(runCatching { eventDraft("Sample", "2027-03-14 05:30", "2027-03-14 03:45", "", zone) }.isFailure)
    }
}
