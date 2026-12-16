package app.lifeos

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lifeos.data.LifeDatabase
import app.lifeos.data.LifeRepository
import app.lifeos.data.Priority
import app.lifeos.data.Task
import app.lifeos.data.TaskState
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RepositoryTest {
    private lateinit var db: LifeDatabase
    private lateinit var repository: LifeRepository
    private val clock = Clock.fixed(Instant.parse("2026-04-03T09:00:00Z"), ZoneOffset.UTC)

    @Before fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, LifeDatabase::class.java).build()
        repository = LifeRepository(db, clock, context)
    }

    @After fun close() = db.close()

    @Test fun noteArchiveTrashAndUndo() = runBlocking {
        val id = repository.saveNote(null, "", "Robotics meetup\nRoom 5")
        assertEquals("Robotics meetup", repository.capture(id).first()?.title)
        repository.toggleFavorite(id)
        repository.setArchived(id, true)
        repository.trash(id)
        assertEquals(clock.millis(), repository.capture(id).first()?.deletedAt)
        repository.restore(id)
        repository.capture(id).first()?.let {
            assertTrue(it.archived)
            assertTrue(it.favorite)
            assertNull(it.deletedAt)
        } ?: error("Expected restored capture")
        repository.saveNote(id, "Robotics meeting", "Room 7")
        assertEquals("Room 7", repository.capture(id).first()?.body)
    }

    @Test fun indexedSearchFindsNotesAndSuggestionsDeduplicate() = runBlocking {
        val source = repository.saveNote(null, "Observatory", "Submit registration by 2027-10-21")
        repository.saveNote(null, "Robotics", "Submit registration by 2027-10-21")
        assertEquals(source, repository.searchCaptures("observ 2027 reg").first().single().id)
        assertEquals(source, repository.searchTasks("regis").first().single().sourceId)
        assertEquals(TaskState.SUGGESTED, repository.tasks.first().single().state)
    }

    @Test fun searchesHindiAndTeluguOriginalText() = runBlocking {
        val hindi = repository.saveNote(null, "भाषा अभ्यास", "हिंदी जानकारी")
        val telugu = repository.saveNote(null, "తెలుగు భాష", "చదువు సమాచారం")
        assertEquals(hindi, repository.searchCaptures("हिंदी जानकारी").first().single().id)
        assertEquals(telugu, repository.searchCaptures("చదువు సమాచారం").first().single().id)
    }

    @Test fun tasksKeepHistoryAndSurvivePermanentSourceDeletion() = runBlocking {
        val source = repository.saveNote(null, "Plant swap", "")
        val id = db.tasks().insert(Task(title = "Pack seeds", details = "", createdAt = clock.millis(), sourceId = source))
        repository.saveTask(id, "Pack seeds", "", "2026-04-10", Priority.HIGH)
        repository.setState(id, TaskState.COMPLETED)
        assertEquals(clock.millis(), repository.task(id).first()?.completedAt)
        assertEquals(source, repository.task(id).first()?.sourceId)
        repository.trash(source)
        repository.purge(source)
        val task = checkNotNull(repository.task(id).first())
        assertNull(task.sourceId)
        assertEquals(TaskState.COMPLETED, task.state)
        assertFalse(repository.captures.first().any { it.id == source })
    }
}
