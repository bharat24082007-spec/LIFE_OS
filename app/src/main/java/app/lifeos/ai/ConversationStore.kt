package app.lifeos.ai

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.withTransaction
import app.lifeos.data.LifeDatabase
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

@Entity(tableName = "ai_conversations")
data class AiConversation(@PrimaryKey(autoGenerate = true) val id: Long = 0, val title: String, val updatedAt: Long)

@Entity(tableName = "ai_turns", foreignKeys = [ForeignKey(
    entity = AiConversation::class, parentColumns = ["id"], childColumns = ["conversationId"],
    onDelete = ForeignKey.CASCADE
)], indices = [Index("conversationId")])
data class AiTurn(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: Long,
    val question: String,
    val answer: String,
    val citations: String,
    val provider: String
) {
    fun references(): List<Reference> = runCatching {
        val list = JSONArray(citations)
        (0 until minOf(list.length(), 24)).map { index ->
            val item = list.getJSONObject(index)
            Reference(item.getLong("id"), item.getString("title"), item.getBoolean("task"), item.optBoolean("event"))
        }
    }.getOrDefault(emptyList())
}

@Dao
interface ConversationDao {
    @Query("SELECT * FROM ai_turns ORDER BY id")
    suspend fun allTurns(): List<AiTurn>

    @Query("SELECT * FROM ai_conversations ORDER BY updatedAt DESC, id DESC")
    fun observe(): Flow<List<AiConversation>>

    @Query("SELECT * FROM ai_turns WHERE conversationId = :id ORDER BY id DESC LIMIT 100")
    fun observeTurns(id: Long): Flow<List<AiTurn>>

    @Query("SELECT * FROM ai_conversations WHERE id = :id")
    suspend fun get(id: Long): AiConversation?

    @Insert suspend fun create(conversation: AiConversation): Long
    @Insert suspend fun add(turn: AiTurn)

    @Query("UPDATE ai_conversations SET updatedAt = :at WHERE id = :id")
    suspend fun touch(id: Long, at: Long)

    @Query("UPDATE ai_conversations SET title = :title WHERE id = :id")
    suspend fun rename(id: Long, title: String)

    @Query("DELETE FROM ai_conversations WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM ai_conversations")
    suspend fun deleteAll()
}

@Singleton
class ConversationStore @Inject constructor(private val database: LifeDatabase, private val clock: Clock) {
    private val dao = database.conversations()
    val conversations = dao.observe()
    fun turns(id: Long) = dao.observeTurns(id)

    suspend fun append(id: Long?, question: String, response: AiResponse, provider: String): Long =
        database.withTransaction {
            val at = clock.millis()
            val target = id?.takeIf { dao.get(it) != null } ?: dao.create(AiConversation(
                title = question.lineSequence().first().take(80), updatedAt = at
            ))
            val references = JSONArray(response.references.map {
                JSONObject().put("id", it.id).put("title", it.title).put("task", it.task).put("event", it.event)
            })
            dao.add(AiTurn(conversationId = target, question = question, answer = response.answer, citations = references.toString(), provider = provider))
            dao.touch(target, at)
            target
        }

    suspend fun rename(id: Long, title: String) { if (title.isNotBlank()) dao.rename(id, title.trim().take(80)) }
    suspend fun delete(id: Long) = dao.delete(id)
    suspend fun deleteAll() = dao.deleteAll()
}
