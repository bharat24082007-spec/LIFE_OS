package app.lifeos

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.lifeos.data.LifeDatabase
import app.lifeos.data.LifeRepository
import app.lifeos.planning.EventDraft
import app.lifeos.planning.EventStore
import java.time.Clock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EventTest {
    @Test fun reportsConflictAndPreservesEventsWhenSourceIsRemoved() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, LifeDatabase::class.java).build()
        val clock = Clock.systemUTC()
        try {
            val events = EventStore(database, clock)
            val repository = LifeRepository(database, clock, context)
            val capture = repository.saveNote(null, "Workshop", "Synthetic source")
            val first = EventDraft("Synthetic workshop", 10, 30, "")
            val other = EventDraft("Synthetic call", 20, 40, "")
            events.save(null, first, capture)
            assertEquals(first.title, events.conflicts(null, other).single().title)
            assertEquals(0, events.conflicts(null, EventDraft("Adjacent", 30, 40, "")).size)
            repository.trash(capture)
            repository.purge(capture)
            assertNull(events.records.first().single().sourceId)
        } finally { database.close() }
    }
}
