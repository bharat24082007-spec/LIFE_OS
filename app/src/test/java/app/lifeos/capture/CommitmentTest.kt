package app.lifeos.capture

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommitmentTest {
    private val monday = LocalDate.of(2026, 12, 14)

    @Test fun anchorsConfirmedLanguageWithoutInventingDates() {
        assertEquals(monday.plusDays(1).toEpochDay(), CommitmentDetector.detect("I will send the document tomorrow", monday)?.dueDay)
        assertEquals(monday.plusDays(11).toEpochDay(), CommitmentDetector.detect("Please send the agenda next Friday", monday)?.dueDay)
        assertNull(CommitmentDetector.detect("Please send the notes next week", monday)?.dueDay)
        assertNull(CommitmentDetector.detect("I will send the document tomorrow", null)?.dueDay)
        assertNull(CommitmentDetector.detect("Do not send the document", monday))
    }

    @Test fun recognizesHindiAndTeluguRequests() {
        assertEquals(monday.plusDays(1).toEpochDay(), CommitmentDetector.detect("कृपया फ़ाइल कल तक भेजें", monday)?.dueDay)
        assertEquals(CommitmentKind.REQUEST, CommitmentDetector.detect("దయచేసి ఫైల్ రేపు పంపండి", monday)?.kind)
        assertEquals(monday.plusDays(1).toEpochDay(), CommitmentDetector.detect("దయచేసి ఫైల్ రేపు పంపండి", monday)?.dueDay)
    }
}
