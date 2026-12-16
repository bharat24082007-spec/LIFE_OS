package app.lifeos.ai

import app.lifeos.data.CaptureKind
import app.lifeos.planning.EventStore
import app.lifeos.planning.LifeEvent
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import app.lifeos.data.CapturedItem
import app.lifeos.data.LifeRepository
import app.lifeos.data.Task
import app.lifeos.data.TaskState
import app.lifeos.notify.NotificationPolicy
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

data class Reference(val id: Long, val title: String, val task: Boolean, val event: Boolean = false)
data class AiResponse(val answer: String, val references: List<Reference> = emptyList())
data class AiGrounding(val captures: List<CapturedItem>, val tasks: List<Task>, val today: Long, val events: List<LifeEvent> = emptyList())

interface AiProvider {
    val name: String
    suspend fun answer(question: String, grounding: AiGrounding): AiResponse
}

interface MemoryRetriever {
    suspend fun retrieve(question: String): AiGrounding
}

@Singleton
class LocalMemoryRetriever @Inject constructor(
    private val repository: LifeRepository,
    private val clock: Clock,
    private val eventStore: EventStore
) : MemoryRetriever {
    override suspend fun retrieve(question: String): AiGrounding {
        val lower = question.lowercase()
        val today = clock.instant().atZone(ZoneId.systemDefault()).toLocalDate()
        val tasks = repository.tasks.first()
        val saved = repository.captures.first().filter { it.deletedAt == null }
        val captures = when {
            "notification" in lower -> saved.filter { it.kind == CaptureKind.NOTIFICATION }
            "deadline" in lower || "commitment" in lower || "task" in lower -> emptyList()
            else -> {
                val words = Words.findAll(lower).map { it.value }.filterNot(StopWords::contains).take(8).toList()
                words.flatMap { word -> repository.searchCaptures(word).first().take(40) }
                    .filter { it.deletedAt == null }.groupBy { it.id }.values
                    .sortedWith(compareByDescending<List<CapturedItem>> { it.size }.thenByDescending { it.first().createdAt })
                    .map { it.first() }.let { results ->
                        if ("last week" in lower) results.filter {
                            val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
                            val date = Instant.ofEpochMilli(it.createdAt).atZone(ZoneId.systemDefault()).toLocalDate()
                            date >= monday.minusWeeks(1) && date < monday
                        } else results
                    }
            }
        }
        val events = if ("event" in lower || "schedule" in lower) {
            val lowerBound = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val upperBound = today.plusDays(if ("today" in lower) 1 else if ("tomorrow" in lower) 2 else 14)
                .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val from = if ("tomorrow" in lower) today.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() else lowerBound
            eventStore.records.first().filter { it.end > from && it.start < upperBound }.take(10)
        } else emptyList()
        return AiGrounding(captures.take(12), tasks, today.toEpochDay(), events)
    }

    private companion object {
        val Words = Regex("""[\p{L}\p{N}]{2,}""")
        val StopWords = setOf(
            "what", "which", "who", "when", "where", "that", "have", "has", "how", "the", "on", "for",
            "about", "my", "me", "do", "did", "can", "is", "in", "it", "and", "of", "please", "show",
            "find", "saved", "save", "information", "last", "week", "captured", "tell", "with"
        )
    }
}

@Singleton
class RuleBasedProvider @Inject constructor() : AiProvider {
    override val name = "On-device rules"

    override suspend fun answer(question: String, grounding: AiGrounding): AiResponse {
        val query = question.lowercase()
        if ("event" in query || ("schedule" in query && "task" !in query)) {
            val events = grounding.events
            if (events.isEmpty()) return AiResponse("I found no matching events in your schedule.")
            val answer = events.joinToString("\n") {
                val whenAt = Instant.ofEpochMilli(it.start).atZone(ZoneId.systemDefault())
                    .format(app.lifeos.planning.EventDateFormat)
                "• ${it.title} · $whenAt"
            }
            return AiResponse(answer, events.map { Reference(it.id, it.title, false, event = true) })
        }
        val open = grounding.tasks.filter { it.state == TaskState.PENDING || it.state == TaskState.IN_PROGRESS }
        if ("deadline" in query || "commitment" in query || "task" in query || "prioritize" in query) {
            val relevant = if ("commitment" in query) open.filter { it.commitment != null } else open
            val tomorrow = grounding.today + 1
            val thisWeek = java.time.LocalDate.ofEpochDay(grounding.today)
                .with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.SUNDAY)).toEpochDay()
            val matches = when {
                "tomorrow" in query -> relevant.filter { it.dueDay == tomorrow }
                "this week" in query -> relevant.filter { it.dueDay?.let { day -> day in grounding.today..thisWeek } == true }
                "today" in query -> relevant.filter { it.dueDay == grounding.today }
                "overdue" in query -> relevant.filter { it.dueDay?.let { date -> date < grounding.today } == true }
                "deadline" in query -> relevant.filter { it.dueDay?.let { date -> date >= grounding.today } == true }
                "completed" in query -> grounding.tasks.filter { it.state == TaskState.COMPLETED }
                else -> relevant
            }.take(10)
            if (matches.isEmpty()) return AiResponse("I found no tasks matching that request.")
            val answer = matches.joinToString("\n") {
                val date = it.dueDay?.let(java.time.LocalDate::ofEpochDay)?.toString()?.let { due -> " · $due" }.orEmpty()
                "• ${it.title}$date"
            }
            return AiResponse(answer, matches.map { Reference(it.id, it.title, task = true) })
        }

        val matches = grounding.captures.filter {
            "important" !in query || "notification" !in query || NotificationPolicy.important(it.title + "\n" + it.body)
        }.take(6)
        if (matches.isEmpty()) return AiResponse("I couldn’t find a matching capture. Try a title, an app name, or a few words from the source.")
        val answer = matches.mapIndexed { index, item ->
            val snippet = item.extracted.ifBlank { item.body }.replace(Regex("""\s+"""), " ").trim().take(180)
            "[${index + 1}] ${item.title}" + if (snippet.isBlank()) "" else "\n$snippet"
        }.joinToString("\n\n")
        return AiResponse(answer, matches.map { Reference(it.id, it.title, task = false) })
    }
}

@Singleton
class LifeAi @Inject constructor(private val retriever: MemoryRetriever, private val provider: AiProvider) {
    val providerName get() = provider.name
    suspend fun answer(question: String): AiResponse = provider.answer(question, retriever.retrieve(question))
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AiModule {
    @Binds abstract fun retrieval(implementation: LocalMemoryRetriever): MemoryRetriever
    @Binds abstract fun provider(implementation: RuleBasedProvider): AiProvider
}
