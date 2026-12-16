package app.lifeos.data

import androidx.room.ColumnInfo
import app.lifeos.ai.AiConversation
import app.lifeos.automation.AutomationDao
import app.lifeos.automation.AutomationRule
import app.lifeos.automation.AutomationRun
import app.lifeos.planning.EventDao
import app.lifeos.planning.LifeEvent
import app.lifeos.ai.AiTurn
import app.lifeos.ai.ConversationDao
import androidx.room.Dao
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.OnConflictStrategy
import app.lifeos.capture.CaptureCategory
import app.lifeos.capture.CommitmentKind
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "captures", indices = [Index("createdAt"), Index(value = ["deletedAt", "archived"]), Index(value = ["fingerprint"], unique = true)])
data class CapturedItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val body: String,
    val createdAt: Long,
    val updatedAt: Long = createdAt,
    val favorite: Boolean = false,
    val archived: Boolean = false,
    val deletedAt: Long? = null,
    @ColumnInfo(defaultValue = "NOTE") val kind: CaptureKind = CaptureKind.NOTE,
    @ColumnInfo(defaultValue = "OTHER") val category: CaptureCategory = CaptureCategory.OTHER,
    @ColumnInfo(defaultValue = "Manual note") val origin: String = "Manual note",
    val attachment: String? = null,
    val mime: String? = null,
    val fingerprint: String? = null,
    @ColumnInfo(defaultValue = "READY") val stage: ProcessingStage = ProcessingStage.READY,
    @ColumnInfo(defaultValue = "''") val extracted: String = "",
    @ColumnInfo(defaultValue = "''") val tags: String = ""
)

@Entity(
    tableName = "tasks",
    foreignKeys = [ForeignKey(
        entity = CapturedItem::class,
        parentColumns = ["id"],
        childColumns = ["sourceId"],
        onDelete = ForeignKey.SET_NULL
    )],
    indices = [Index("sourceId"), Index(value = ["state", "dueDay"])]
)
data class Task(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val details: String,
    val createdAt: Long,
    val state: TaskState = TaskState.PENDING,
    val priority: Priority = Priority.NORMAL,
    val dueDay: Long? = null,
    val sourceId: Long? = null,
    val completedAt: Long? = null,
    val commitment: CommitmentKind? = null
)

enum class CaptureKind(val label: String) {
    NOTE("Note"), TEXT("Shared text"), LINK("Link"), SCREENSHOT("Screenshot"),
    DOCUMENT("Document"), AUDIO("Audio"), NOTIFICATION("Notification")
}

enum class ProcessingStage(val label: String) {
    WAITING("Processing"), READY("Ready"), FAILED("Text extraction failed")
}

@Fts4(contentEntity = CapturedItem::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "capture_search")
data class CaptureSearch(val title: String, val body: String, val extracted: String, val tags: String)

@Fts4(contentEntity = Task::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "task_search")
data class TaskSearch(val title: String, val details: String)

enum class TaskState(val label: String) {
    SUGGESTED("Suggested"),
    PENDING("Pending"),
    IN_PROGRESS("In progress"),
    COMPLETED("Completed"),
    DISMISSED("Dismissed")
}

enum class Priority(val label: String) { LOW("Low"), NORMAL("Normal"), HIGH("High") }

@Dao
interface CaptureDao {
    @Query("SELECT * FROM captures ORDER BY createdAt DESC, id DESC")
    fun observeAll(): Flow<List<CapturedItem>>

    @Query("SELECT * FROM captures WHERE deletedAt IS NULL ORDER BY createdAt DESC, id DESC LIMIT 500")
    fun semanticCandidates(): Flow<List<CapturedItem>>

    @Query("SELECT * FROM captures WHERE id = :id")
    fun observe(id: Long): Flow<CapturedItem?>

    @Query("SELECT * FROM captures WHERE id = :id")
    suspend fun get(id: Long): CapturedItem?

    @Query("SELECT id FROM captures WHERE stage = 'WAITING'")
    suspend fun pendingImports(): List<Long>

    @Query("SELECT c.* FROM captures c JOIN capture_search f ON f.rowid = c.id WHERE capture_search MATCH :query ORDER BY c.createdAt DESC, c.id DESC")
    fun search(query: String): Flow<List<CapturedItem>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: CapturedItem): Long

    @Query("UPDATE captures SET stage = :stage, extracted = :text, category = :category WHERE id = :id")
    suspend fun finish(id: Long, stage: ProcessingStage, text: String, category: CaptureCategory)

    @Query("UPDATE captures SET stage = 'WAITING' WHERE id = :id AND stage = 'FAILED' AND deletedAt IS NULL")
    suspend fun retry(id: Long): Int

    @Query("UPDATE captures SET tags = :tags WHERE id = :id AND deletedAt IS NULL")
    suspend fun setTags(id: Long, tags: String)

    @Query("UPDATE captures SET title = :title, body = :body, updatedAt = :at WHERE id = :id AND deletedAt IS NULL")
    suspend fun edit(id: Long, title: String, body: String, at: Long)

    @Query("UPDATE captures SET favorite = NOT favorite WHERE id = :id AND deletedAt IS NULL")
    suspend fun toggleFavorite(id: Long)

    @Query("UPDATE captures SET archived = :archived WHERE id = :id AND deletedAt IS NULL")
    suspend fun setArchived(id: Long, archived: Boolean)

    @Query("UPDATE captures SET deletedAt = :at WHERE id = :id")
    suspend fun setDeleted(id: Long, at: Long?)

    @Query("SELECT attachment FROM captures WHERE createdAt < :cutoff AND attachment IS NOT NULL")
    suspend fun attachmentsBefore(cutoff: Long): List<String>

    @Query("DELETE FROM captures WHERE createdAt < :cutoff")
    suspend fun deleteBefore(cutoff: Long)

    @Query("DELETE FROM captures WHERE id = :id AND deletedAt IS NOT NULL")
    suspend fun purge(id: Long)
}

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY dueDay IS NULL, dueDay, createdAt DESC, id DESC")
    fun observeAll(): Flow<List<Task>>

    @Query("SELECT * FROM tasks WHERE state IN ('PENDING','IN_PROGRESS') AND dueDay BETWEEN :first AND :last ORDER BY dueDay LIMIT 100")
    suspend fun dueSoon(first: Long, last: Long): List<Task>

    @Query("SELECT * FROM tasks WHERE state != 'DISMISSED' ORDER BY createdAt DESC, id DESC LIMIT 500")
    fun semanticCandidates(): Flow<List<Task>>

    @Query("SELECT * FROM tasks WHERE id = :id")
    fun observe(id: Long): Flow<Task?>

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun get(id: Long): Task?

    @Query("SELECT t.* FROM tasks t JOIN task_search f ON f.rowid = t.id WHERE task_search MATCH :query ORDER BY t.createdAt DESC")
    fun search(query: String): Flow<List<Task>>

    @Query("SELECT * FROM tasks WHERE state IN ('SUGGESTED', 'PENDING', 'IN_PROGRESS') AND (sourceId = :source OR LOWER(title) = LOWER(:title)) ORDER BY sourceId = :source DESC")
    suspend fun candidates(source: Long, title: String): List<Task>

    @Insert
    suspend fun insert(task: Task): Long

    @Query("UPDATE tasks SET title = :title, details = :details, dueDay = :dueDay, priority = :priority WHERE id = :id")
    suspend fun edit(id: Long, title: String, details: String, dueDay: Long?, priority: Priority)

    @Query("UPDATE tasks SET commitment = :kind WHERE id = :id")
    suspend fun setCommitment(id: Long, kind: CommitmentKind?)

    @Query("DELETE FROM tasks")
    suspend fun deleteAll()

    @Query("UPDATE tasks SET state = :state, completedAt = :completion WHERE id = :id")
    suspend fun setState(id: Long, state: TaskState, completion: Long?)
}

@Entity(
    tableName = "reminders",
    foreignKeys = [ForeignKey(entity = Task::class, parentColumns = ["id"],
        childColumns = ["taskId"], onDelete = ForeignKey.CASCADE)]
)
data class Reminder(
    @PrimaryKey val taskId: Long,
    val nextAt: Long?,
    val everyDays: Int,
    val lastFired: Long? = null,
    val snoozeAt: Long? = null
) {
    val nextDelivery: Long? get() = snoozeAt ?: nextAt
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders")
    suspend fun all(): List<Reminder>

    @Query("SELECT * FROM reminders WHERE taskId = :id")
    fun observe(id: Long): Flow<Reminder?>

    @Query("SELECT * FROM reminders WHERE taskId = :id")
    suspend fun get(id: Long): Reminder?

    @androidx.room.Upsert
    suspend fun save(reminder: Reminder)

    @Query("DELETE FROM reminders WHERE taskId = :id")
    suspend fun delete(id: Long)
}

@Entity(
    tableName = "memory_links", primaryKeys = ["leftId", "rightId"],
    foreignKeys = [
        ForeignKey(entity = CapturedItem::class, parentColumns = ["id"], childColumns = ["leftId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = CapturedItem::class, parentColumns = ["id"], childColumns = ["rightId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index("rightId")]
)
data class MemoryLink(val leftId: Long, val rightId: Long)

@Dao
interface MemoryLinkDao {
    @Query("SELECT * FROM memory_links ORDER BY leftId, rightId")
    suspend fun all(): List<MemoryLink>

    @Query("SELECT * FROM memory_links WHERE leftId = :id OR rightId = :id")
    fun observe(id: Long): Flow<List<MemoryLink>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun connect(item: MemoryLink): Long

    @Query("DELETE FROM memory_links WHERE leftId = :left AND rightId = :right")
    suspend fun disconnect(left: Long, right: Long)
}

@Database(entities = [CapturedItem::class, Task::class, CaptureSearch::class, TaskSearch::class, Reminder::class,
    AiConversation::class, AiTurn::class, MemoryLink::class, AutomationRule::class, AutomationRun::class, LifeEvent::class], version = 8, exportSchema = true)
abstract class LifeDatabase : RoomDatabase() {
    abstract fun captures(): CaptureDao
    abstract fun tasks(): TaskDao
    abstract fun reminders(): ReminderDao
    abstract fun conversations(): ConversationDao
    abstract fun memoryLinks(): MemoryLinkDao
    abstract fun automations(): AutomationDao
    abstract fun events(): EventDao
}
