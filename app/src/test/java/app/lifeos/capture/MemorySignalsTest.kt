package app.lifeos.capture

import app.lifeos.data.CapturedItem
import app.lifeos.memory.MemorySignals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemorySignalsTest {
    @Test fun reportsRelatedUpdatesWithoutMergingSources() {
        val source = CapturedItem(id = 1, title = "Robotics workshop registration",
            body = "Register for the robotics workshop by 2027-03-01.", createdAt = 100)
        val update = source.copy(id = 2, body = "Register for the robotics workshop by 2027-03-05.")
        val unrelated = source.copy(id = 3, title = "Orchard work", body = "Prune the fruit trees.")
        val suggestions = MemorySignals.related(source, sequenceOf(source, update, unrelated))
        assertEquals(listOf(2L), suggestions.map { it.item.id })
        assertTrue(suggestions.single().deadlineDiffers)
    }

    @Test fun fuzzyTitleRequiresNearMatchForEveryWord() {
        assertTrue(MemorySignals.closeTitle("robotcs workshop", "Robotics Workshop poster"))
        assertFalse(MemorySignals.closeTitle("robotcs grant", "Robotics workshop poster"))
    }
}
