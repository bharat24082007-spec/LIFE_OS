package app.lifeos.data

import android.content.Context
import app.lifeos.privacy.EncryptedDatabaseFactory
import app.lifeos.privacy.AttachmentVault
import app.lifeos.capture.CaptureIntelligence
import app.lifeos.capture.CommitmentDetector
import app.lifeos.capture.CommitmentKind
import app.lifeos.memory.MemorySignals
import java.time.Instant
import java.text.Normalizer
import java.time.ZoneId
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import app.lifeos.capture.ftsPrefixQuery
import app.lifeos.memory.SemanticSearch
import app.lifeos.memory.NeuralSearch
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.first
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import androidx.room.withTransaction
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.IOException
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeParseException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): LifeDatabase =
        Room.databaseBuilder(context, LifeDatabase::class.java, "lifeos-secure.db")
            .openHelperFactory(EncryptedDatabaseFactory(context))
            .addMigrations(CaptureMigration, ReminderMigration, ConversationMigration, IntelligenceMigration, AutomationMigration, EventMigration, LocationRuleMigration)
            .build()

    @Provides
    fun clock(): Clock = Clock.systemUTC()
}

@Singleton
class LifeRepository @Inject constructor(
    private val database: LifeDatabase,
    private val clock: Clock,
    @param:ApplicationContext private val context: Context
) {
    private val captureDao = database.captures()
    private val taskDao = database.tasks()
    private val automation = app.lifeos.automation.AutomationEngine(database, clock)

    val captures = captureDao.observeAll()
    val tasks = taskDao.observeAll()

    fun capture(id: Long) = captureDao.observe(id)
    fun task(id: Long) = taskDao.observe(id)

    fun related(id: Long) = combine(captureDao.observe(id), captures, database.memoryLinks().observe(id)) { anchor, items, links ->
        val linked = links.map { if (it.leftId == id) it.rightId else it.leftId }.toSet()
        val connections = items.filter { it.id in linked && it.deletedAt == null }
        MemoryConnections(connections,
            anchor?.takeIf { it.deletedAt == null }?.let {
                MemorySignals.related(it, items.asSequence().filterNot { entry -> entry.id in linked })
            }.orEmpty())
    }.flowOn(Dispatchers.Default)

    suspend fun connect(source: Long, target: Long, connect: Boolean) = database.withTransaction {
        require(source != target)
        val left = minOf(source, target)
        val right = maxOf(source, target)
        if (connect) {
            require(listOf(left, right).all { captureDao.get(it)?.let { item -> item.deletedAt == null } == true })
            database.memoryLinks().connect(MemoryLink(left, right))
        } else database.memoryLinks().disconnect(left, right)
        Unit
    }

    suspend fun markCommitment(id: Long, kind: CommitmentKind?) = taskDao.setCommitment(id, kind)

    suspend fun saveNote(id: Long?, title: String, body: String): Long {
        val cleanBody = body.trim()
        val cleanTitle = title.trim().ifEmpty { cleanBody.lineSequence().first().take(120) }
        require(cleanTitle.isNotBlank() && cleanTitle.length <= 120 && cleanBody.length <= 20_000)
        val now = clock.millis()
        return database.withTransaction {
            val saved = if (id == null) {
                val info = CaptureIntelligence.inspect(cleanTitle + "\n" + cleanBody)
                captureDao.insert(CapturedItem(title = cleanTitle, body = cleanBody, createdAt = now, category = info.category))
            } else {
                captureDao.edit(id, cleanTitle, cleanBody, now)
                id
            }
            createSuggestion(saved, cleanTitle + "\n" + cleanBody)
            if (id == null) captureDao.get(saved)?.let { automation.capture(it) }
            saved
        }
    }

    suspend fun toggleFavorite(id: Long) = captureDao.toggleFavorite(id)
    suspend fun setArchived(id: Long, archived: Boolean) = captureDao.setArchived(id, archived)
    suspend fun trash(id: Long) = captureDao.setDeleted(id, clock.millis())
    suspend fun restore(id: Long) = captureDao.setDeleted(id, null)
    suspend fun purge(id: Long) = withContext(Dispatchers.IO) {
        val key = database.withTransaction {
            val item = captureDao.get(id)?.takeIf { it.deletedAt != null } ?: return@withTransaction null
            captureDao.purge(id)
            item.attachment
        }
        key?.let { AttachmentVault(context).remove(it) }
        Unit
    }

    suspend fun getCapture(id: Long) = captureDao.get(id)
    suspend fun pendingImports() = captureDao.pendingImports()
    suspend fun attachmentKeys() = captureDao.attachmentsBefore(Long.MAX_VALUE)
    suspend fun retryImport(id: Long) = captureDao.retry(id) > 0

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun searchCaptures(query: String, neural: Boolean = false, anyWord: Boolean = false, semantic: Boolean = true): kotlinx.coroutines.flow.Flow<List<CapturedItem>> {
        val phrase = ftsPrefixQuery(query, anyWord)
        if (phrase.isEmpty()) return flowOf(emptyList())
        val indexed = captureDao.search(phrase)
        if (!neural && !regional(query) && (!semantic || SemanticSearch.embed(query).all { it == 0f })) return indexed
        val candidates = captureDao.semanticCandidates()
        val hybrid = combine(indexed, candidates) { hits, items ->
            val regionalHits = if (regional(query)) items.filter {
                regionalMatch(query, it.title, it.body, it.extracted, it.tags)
            }.take(100) else emptyList()
            val lexical = (hits + regionalHits).distinctBy { it.id }
            if (!semantic) lexical else SemanticSearch.rank(query, lexical, items, CapturedItem::id) {
                SemanticSearch.embed(it.title, it.body, it.extracted, it.tags)
            }
        }.flowOn(Dispatchers.Default)
        return if (neural) hybrid.transformLatest { base ->
            emit(base)
            NeuralSearch.rank(query, base, candidates.first())?.let { emit(it) }
        }.flowOn(Dispatchers.Default) else hybrid
    }

    fun searchTasks(query: String): kotlinx.coroutines.flow.Flow<List<Task>> {
        val phrase = ftsPrefixQuery(query)
        if (phrase.isEmpty()) return flowOf(emptyList())
        val indexed = taskDao.search(phrase)
        if (!regional(query) && SemanticSearch.embed(query).all { it == 0f }) return indexed
        return combine(indexed, taskDao.semanticCandidates()) { hits, items ->
            val regionalHits = if (regional(query)) items.filter {
                regionalMatch(query, it.title, it.details)
            }.take(100) else emptyList()
            SemanticSearch.rank(query, (hits + regionalHits).distinctBy { it.id }, items, Task::id) {
                SemanticSearch.embed(it.title, it.details)
            }
        }.flowOn(Dispatchers.Default)
    }

    private fun regional(query: String): Boolean = query.any { it in '\u0900'..'\u097f' || it in '\u0c00'..'\u0c7f' }

    private fun regionalMatch(query: String, vararg values: String): Boolean {
        val needle = Normalizer.normalize(query.trim().take(300), Normalizer.Form.NFC)
        return values.any { Normalizer.normalize(it, Normalizer.Form.NFC).contains(needle, ignoreCase = true) }
    }

    suspend fun setTags(id: Long, input: String) {
        val tags = input.split(',').map { it.trim().take(35) }.filter(String::isNotBlank)
            .distinctBy { it.lowercase() }.take(12).joinToString(", ")
        captureDao.setTags(id, tags)
    }

    suspend fun importCapture(item: CapturedItem): Long = database.withTransaction {
        val info = CaptureIntelligence.inspect(item.body)
        val id = captureDao.insert(item.copy(category = info.category))
        if (id > 0 && item.stage == ProcessingStage.READY) {
            createSuggestion(id, item.body)
            captureDao.get(id)?.let { automation.capture(it) }
        }
        id
    }

    suspend fun finishImport(id: Long, text: String) = database.withTransaction {
        val item = captureDao.get(id) ?: return@withTransaction
        val info = CaptureIntelligence.inspect(text)
        captureDao.finish(id, ProcessingStage.READY, text, info.category)
        if (item.deletedAt == null) {
            createSuggestion(id, text)
            captureDao.get(id)?.let { automation.capture(it) }
        }
    }

    suspend fun failImport(id: Long) {
        val item = captureDao.get(id) ?: return
        captureDao.finish(id, ProcessingStage.FAILED, "", item.category)
    }

    private suspend fun createSuggestion(id: Long, text: String) {
        val source = captureDao.get(id) ?: return
        val anchor = source.createdAt.takeIf { source.kind in setOf(CaptureKind.NOTE, CaptureKind.NOTIFICATION) }
            ?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() }
        val commitment = CommitmentDetector.detect(text, anchor)
        val action = CaptureIntelligence.inspect(text).action
        val statement = commitment?.statement ?: action?.statement ?: return
        val due = commitment?.dueDay ?: action?.dueDay
        if (taskDao.candidates(id, statement).isNotEmpty()) return
        val review = when {
            commitment != null -> "Review the source and confirm this ${commitment.kind.label.lowercase()}."
            action?.reviewDate == true -> "Check the source for the deadline."
            else -> ""
        }
        taskDao.insert(Task(
            title = statement, details = review, createdAt = clock.millis(), sourceId = id, dueDay = due,
            state = TaskState.SUGGESTED, commitment = commitment?.kind
        ))
    }

    suspend fun saveTask(id: Long?, title: String, details: String, dueDate: String, priority: Priority): Long {
        val cleanTitle = title.trim()
        val cleanDetails = details.trim()
        require(cleanTitle.isNotBlank() && cleanTitle.length <= 120 && cleanDetails.length <= 5_000)
        val dueDay = parseDueDay(dueDate)
        if (id == null) {
            return taskDao.insert(Task(
                title = cleanTitle, details = cleanDetails, createdAt = clock.millis(),
                dueDay = dueDay, priority = priority
            ))
        }
        taskDao.edit(id, cleanTitle, cleanDetails, dueDay, priority)
        return id
    }

    suspend fun confirmSuggestion(id: Long, title: String, details: String, date: String, priority: Priority) =
        database.withTransaction {
            val current = taskDao.get(id)
            if (current?.state == TaskState.SUGGESTED) {
                saveTask(id, title, details, date, priority)
                taskDao.setState(id, TaskState.PENDING, null)
            }
        }

    suspend fun setState(id: Long, state: TaskState) = database.withTransaction {
        val prior = taskDao.get(id) ?: return@withTransaction
        if (prior.state == state) return@withTransaction
        taskDao.setState(id, state, clock.millis().takeIf { state == TaskState.COMPLETED })
        if (state == TaskState.COMPLETED) taskDao.get(id)?.let { automation.completed(it) }
    }
}

data class MemoryConnections(
    val linked: List<CapturedItem> = emptyList(),
    val suggested: List<app.lifeos.memory.RelatedMemory> = emptyList()
)

internal fun parseDueDay(value: String): Long? {
    val clean = value.trim()
    if (clean.isEmpty()) return null
    return try {
        LocalDate.parse(clean).takeIf { it.year in 1..9999 }?.toEpochDay()
            ?: throw IllegalArgumentException("Enter a date as YYYY-MM-DD.")
    } catch (_: DateTimeParseException) {
        throw IllegalArgumentException("Enter a date as YYYY-MM-DD.")
    }
}

enum class Appearance(val label: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }

enum class InterfaceLanguage(val tag: String?, val label: String) {
    SYSTEM(null, "System"), ENGLISH("en", "English"), HINDI("hi", "हिन्दी"), TELUGU("te", "తెలుగు")
}

internal val Context.settings by preferencesDataStore(name = "appearance")

@Singleton
class AppearanceRepository @Inject constructor(@ApplicationContext context: Context) {
    private val settings = context.settings
    private val appearance = stringPreferencesKey("appearance")
    private val dynamic = booleanPreferencesKey("dynamic_color")
    private val language = stringPreferencesKey("interface_language")
    private val resurfacing = booleanPreferencesKey("memory_resurfacing")
    private val neuralSearch = booleanPreferencesKey("neural_search")

    val preferences = settings.data.catch {
        if (it is IOException) emit(emptyPreferences()) else throw it
    }.map {
        DisplayPreferences(
            Appearance.entries.firstOrNull { mode -> mode.name == it[appearance] } ?: Appearance.SYSTEM,
            it[dynamic] ?: false,
            InterfaceLanguage.entries.firstOrNull { option -> option.name == it[language] } ?: InterfaceLanguage.SYSTEM,
            it[resurfacing] ?: true, it[neuralSearch] ?: false
        )
    }

    suspend fun setAppearance(mode: Appearance) { settings.edit { it[appearance] = mode.name } }
    suspend fun setDynamic(enabled: Boolean) { settings.edit { it[dynamic] = enabled } }
    suspend fun setLanguage(option: InterfaceLanguage) { settings.edit { it[language] = option.name } }
    suspend fun setResurfacing(enabled: Boolean) { settings.edit { it[resurfacing] = enabled } }
    suspend fun setNeuralSearch(enabled: Boolean) { settings.edit { it[neuralSearch] = enabled } }
}

data class DisplayPreferences(val appearance: Appearance = Appearance.SYSTEM, val dynamic: Boolean = false,
    val language: InterfaceLanguage = InterfaceLanguage.SYSTEM, val resurfacing: Boolean = true, val neuralSearch: Boolean = false)
