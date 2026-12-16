package app.lifeos.automation

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.withTransaction
import app.lifeos.data.CaptureKind
import app.lifeos.data.CapturedItem
import app.lifeos.data.LifeDatabase
import app.lifeos.data.Priority
import app.lifeos.data.Task
import app.lifeos.data.TaskState
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

enum class RuleTrigger(val label: String) {
    CAPTURE("New capture"), NOTIFICATION("Approved notification"), TASK_DONE("Task completed"),
    DUE_SOON("Task due soon"), DAILY("Daily check"), MANUAL("Manual run"), ARRIVAL("Enter a location"), DEPARTURE("Leave a location"),
    BATTERY("Battery at or below threshold"), CHARGING("While charging")
}
enum class RuleAction(val label: String) { SUGGEST_TASK("Suggest a task"), RECORD_INSIGHT("Record an insight") }

@Entity(tableName = "automation_rules")
data class AutomationRule(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val trigger: RuleTrigger,
    val keyword: String,
    val source: String,
    val action: RuleAction,
    val enabled: Boolean = true,
    @ColumnInfo(defaultValue = "''") val locationSpec: String = "",
    @ColumnInfo(defaultValue = "''") val schedule: String = "",
    @ColumnInfo(defaultValue = "0") val batteryThreshold: Int = 0
)

@Entity(tableName = "automation_runs",
    foreignKeys = [ForeignKey(entity = AutomationRule::class, parentColumns = ["id"], childColumns = ["ruleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["ruleId", "eventKey"], unique = true)])
data class AutomationRun(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ruleId: Long,
    val eventKey: String,
    val createdAt: Long,
    val summary: String
)

data class RuleEvent(
    val trigger: RuleTrigger,
    val key: String,
    val title: String,
    val text: String = "",
    val source: String = "",
    val captureId: Long? = null,
    val priority: Priority = Priority.NORMAL
)

@Dao
interface AutomationDao {
    @Query("SELECT * FROM automation_runs ORDER BY id")
    suspend fun allRuns(): List<AutomationRun>

    @Query("SELECT * FROM automation_rules ORDER BY id DESC")
    fun observeRules(): Flow<List<AutomationRule>>

    @Query("SELECT * FROM automation_runs ORDER BY id DESC LIMIT 100")
    fun observeRuns(): Flow<List<AutomationRun>>

    @Query("SELECT * FROM automation_rules WHERE trigger = :trigger AND enabled = 1 ORDER BY id LIMIT 100")
    suspend fun active(trigger: RuleTrigger): List<AutomationRule>

    @Query("SELECT * FROM automation_rules WHERE id = :id")
    suspend fun rule(id: Long): AutomationRule?

    @Insert suspend fun add(rule: AutomationRule): Long

    @Query("UPDATE automation_rules SET enabled = :enabled WHERE id = :id")
    suspend fun enable(id: Long, enabled: Boolean)

    @Query("DELETE FROM automation_rules WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM automation_rules")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM automation_runs WHERE ruleId = :id AND createdAt >= :since")
    suspend fun countRecent(id: Long, since: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun record(run: AutomationRun): Long
}

object RuleMatch {
    fun matches(rule: AutomationRule, event: RuleEvent): Boolean =
        rule.enabled && rule.trigger == event.trigger &&
            (rule.keyword.isBlank() || ("${event.title}\n${event.text}").contains(rule.keyword, true)) &&
            (rule.source.isBlank() || event.source.contains(rule.source, true))
}

@Singleton
class AutomationEngine @Inject constructor(private val db: LifeDatabase, private val clock: Clock) {
    private val dao = db.automations()
    val rules = dao.observeRules()
    val history = dao.observeRuns()

    suspend fun create(rule: AutomationRule) {
        require(rule.title.isNotBlank())
        if (rule.trigger.isLocation) require(LocationZone.parse(rule.locationSpec) != null)
        if (rule.schedule.isNotEmpty()) require(RuleSchedule.parse(rule.schedule) != null)
        if (rule.trigger == RuleTrigger.BATTERY) require(rule.batteryThreshold in 1..99)
        require(rule.keyword.isNotBlank() || rule.trigger.isLocation || rule.trigger in setOf(RuleTrigger.DAILY, RuleTrigger.DUE_SOON, RuleTrigger.MANUAL,
            RuleTrigger.BATTERY, RuleTrigger.CHARGING)) {
            "Enter a keyword for this trigger."
        }
        dao.add(rule.copy(title = rule.title.trim().take(90), keyword = rule.keyword.trim().take(100), source = rule.source.trim().take(100)))
    }

    suspend fun rule(id: Long) = dao.rule(id)

    suspend fun reregisterLocation(location: LocationRules) {
        if (!location.allowed()) return
        for (trigger in listOf(RuleTrigger.ARRIVAL, RuleTrigger.DEPARTURE)) {
            for (rule in dao.active(trigger)) {
                try { location.register(rule) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { /* Permission or Play services can change after startup. */ }
            }
        }
    }

    suspend fun location(id: Long, trigger: RuleTrigger) {
        val rule = dao.rule(id)?.takeIf { it.trigger == trigger && trigger.isLocation } ?: return
        apply(rule, RuleEvent(trigger, "location:${trigger.name}:${clock.millis() / 300_000}", rule.title))
    }

    suspend fun enable(id: Long, enabled: Boolean) = dao.enable(id, enabled)
    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun capture(item: CapturedItem) {
        if (item.deletedAt != null) return
        val event = RuleEvent(RuleTrigger.CAPTURE, "capture:${item.id}", item.title,
            item.extracted.ifBlank { item.body }.take(5000), item.origin, item.id)
        dispatch(event)
        if (item.kind == CaptureKind.NOTIFICATION) dispatch(event.copy(trigger = RuleTrigger.NOTIFICATION))
    }

    suspend fun completed(task: Task) = dispatch(RuleEvent(
        RuleTrigger.TASK_DONE, "completed:${task.id}:${task.completedAt}", task.title, task.details, priority = task.priority
    ))

    suspend fun manual(id: Long, sample: String) {
        val rule = dao.rule(id)?.takeIf { it.trigger == RuleTrigger.MANUAL } ?: return
        apply(rule, RuleEvent(RuleTrigger.MANUAL, "manual:${clock.millis() / 60_000}", sample.take(120)))
    }

    suspend fun review(battery: Int? = null, charging: Boolean = false) {
        val today = LocalDate.now(clock.withZone(ZoneId.systemDefault()))
        dispatch(RuleEvent(RuleTrigger.DAILY, "day:$today", "Daily check"))
        if (battery != null) {
            val event = RuleEvent(RuleTrigger.BATTERY, "battery:$today", "Battery $battery%")
            dao.active(RuleTrigger.BATTERY).filter { battery <= it.batteryThreshold }.forEach { apply(it, event) }
        }
        if (charging) dispatch(RuleEvent(RuleTrigger.CHARGING, "charging:$today", "Charging"))
        db.tasks().dueSoon(today.toEpochDay(), today.plusDays(1).toEpochDay()).forEach { task ->
            dispatch(RuleEvent(RuleTrigger.DUE_SOON, "due:${task.id}:${task.dueDay}", task.title, task.details, priority = task.priority))
        }
    }

    private suspend fun dispatch(event: RuleEvent) {
        dao.active(event.trigger).forEach { apply(it, event) }
    }

    private suspend fun apply(candidate: AutomationRule, event: RuleEvent) = db.withTransaction {
        val rule = dao.rule(candidate.id) ?: return@withTransaction
        if (!RuleMatch.matches(rule, event)) return@withTransaction
        val now = clock.millis()
        if (rule.schedule.isNotEmpty() && RuleSchedule.parse(rule.schedule)
                ?.matches(java.time.ZonedDateTime.ofInstant(clock.instant(), ZoneId.systemDefault())) != true) return@withTransaction
        if (dao.countRecent(rule.id, now - 86_400_000) >= 8) return@withTransaction
        val summary = "${rule.title} · ${event.title}".take(200)
        if (dao.record(AutomationRun(ruleId = rule.id, eventKey = event.key, createdAt = now, summary = summary)) < 0) {
            return@withTransaction
        }
        if (rule.action == RuleAction.SUGGEST_TASK) {
            val title = "${rule.title}: ${event.title}".take(120)
            if (db.tasks().candidates(event.captureId ?: -1L, title).none { it.title.equals(title, true) }) {
                db.tasks().insert(Task(title = title, details = "Suggested by an automation rule.",
                    createdAt = now, state = TaskState.SUGGESTED, sourceId = event.captureId))
            }
        }
    }
}
