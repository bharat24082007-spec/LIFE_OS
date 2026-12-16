package app.lifeos.planning

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import app.lifeos.data.CapturedItem
import app.lifeos.data.LifeDatabase
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "events",
    foreignKeys = [ForeignKey(entity = CapturedItem::class, parentColumns = ["id"], childColumns = ["sourceId"],
        onDelete = ForeignKey.SET_NULL)], indices = [Index("sourceId"), Index(value = ["start", "end"])])
data class LifeEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val start: Long,
    val end: Long,
    val notes: String,
    val createdAt: Long,
    val sourceId: Long? = null
)

@Dao
interface EventDao {
    @Query("SELECT * FROM events ORDER BY start, id")
    fun observe(): Flow<List<LifeEvent>>
    @Query("SELECT * FROM events WHERE id = :id")
    fun entry(id: Long): Flow<LifeEvent?>
    @Query("SELECT * FROM events WHERE start < :end AND end > :start AND id != :skip ORDER BY start")
    suspend fun overlaps(start: Long, end: Long, skip: Long): List<LifeEvent>
    @Insert suspend fun add(event: LifeEvent): Long
    @Query("UPDATE events SET title = :title, start = :start, end = :end, notes = :notes WHERE id = :id")
    suspend fun update(id: Long, title: String, start: Long, end: Long, notes: String)
    @Query("DELETE FROM events WHERE id = :id")
    suspend fun delete(id: Long)
    @Query("DELETE FROM events")
    suspend fun deleteAll()
}

data class EventDraft(val title: String, val start: Long, val end: Long, val notes: String)

val EventDateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withResolverStyle(ResolverStyle.STRICT)

fun eventDraft(title: String, start: String, end: String, notes: String, zone: ZoneId = ZoneId.systemDefault()): EventDraft {
    val label = title.trim().take(120)
    require(label.isNotEmpty())
    fun instant(value: String): Long {
        val local = LocalDateTime.parse(value, EventDateFormat)
        val offset = zone.rules.getValidOffsets(local).singleOrNull()
            ?: throw IllegalArgumentException("Choose a local time outside the daylight-saving transition.")
        return local.toInstant(offset).toEpochMilli()
    }
    val a = instant(start)
    val b = instant(end)
    require(a < b)
    return EventDraft(label, a, b, notes.trim().take(2000))
}

@Singleton
class EventStore @Inject constructor(db: LifeDatabase, private val clock: Clock) {
    private val dao = db.events()
    val records = dao.observe()
    fun entry(id: Long) = dao.entry(id)
    suspend fun conflicts(id: Long?, draft: EventDraft) = dao.overlaps(draft.start, draft.end, id ?: -1L)

    suspend fun save(id: Long?, draft: EventDraft, sourceId: Long? = null) {
        require(draft.start < draft.end && draft.title.isNotBlank())
        if (id == null) dao.add(LifeEvent(title = draft.title, start = draft.start, end = draft.end,
            notes = draft.notes, sourceId = sourceId, createdAt = clock.millis()))
        else dao.update(id, draft.title, draft.start, draft.end, draft.notes)
    }

    suspend fun delete(id: Long) = dao.delete(id)
}
