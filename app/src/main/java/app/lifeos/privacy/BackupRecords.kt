package app.lifeos.privacy

import app.lifeos.ai.AiConversation
import app.lifeos.ai.AiTurn
import app.lifeos.automation.AutomationRule
import app.lifeos.automation.AutomationRun
import app.lifeos.automation.RuleAction
import app.lifeos.automation.RuleTrigger
import app.lifeos.data.LifeDatabase
import app.lifeos.data.MemoryLink
import app.lifeos.data.Reminder
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

internal object BackupRecords {
    suspend fun snapshot(db: LifeDatabase) = JSONObject()
        .put("links", JSONArray(db.memoryLinks().all().map {
            JSONObject().put("left", it.leftId).put("right", it.rightId)
        }))
        .put("conversations", JSONArray(db.conversations().observe().first().map {
            JSONObject().put("id", it.id).put("title", it.title).put("updatedAt", it.updatedAt)
        }))
        .put("turns", JSONArray(db.conversations().allTurns().map {
            JSONObject().put("conversation", it.conversationId).put("question", it.question)
                .put("answer", it.answer).put("citations", JSONArray(it.citations)).put("provider", it.provider)
        }))
        .put("rules", JSONArray(db.automations().observeRules().first().map {
            JSONObject().put("id", it.id).put("title", it.title).put("trigger", it.trigger.name)
                .put("keyword", it.keyword).put("source", it.source).put("action", it.action.name)
                .put("enabled", it.enabled).put("locationSpec", it.locationSpec)
                .put("schedule", it.schedule).put("batteryThreshold", it.batteryThreshold)
        }))
        .put("runs", JSONArray(db.automations().allRuns().map {
            JSONObject().put("ruleId", it.ruleId).put("eventKey", it.eventKey)
                .put("createdAt", it.createdAt).put("summary", it.summary)
        }))

    suspend fun restore(
        db: LifeDatabase,
        records: JSONObject,
        captures: Map<Long, Long>,
        tasks: Map<Long, Long>,
        events: Map<Long, Long>,
        restoreReminders: Boolean
    ) {
        if (restoreReminders) {
            val reminders = db.reminders().all().map { it.taskId }.toHashSet()
            val modern = records.getInt("formatVersion") >= 2
            for (row in records.rows("reminders")) {
                val id = tasks[row.getLong("taskId")] ?: continue
                if (!reminders.add(id)) continue
                val repeat = row.getInt("repeatDays")
                require(repeat in setOf(0, 1, 7))
                db.reminders().save(Reminder(id, row.longOrNull(if (modern) "nextAt" else "nextDelivery"),
                    repeat, row.longOrNull("lastFired"), row.longOrNull("snoozeAt")))
            }
        }
        val extras = records.optJSONObject("extras") ?: return
        for (row in extras.rows("links")) {
            val left = captures[row.getLong("left")] ?: continue
            val right = captures[row.getLong("right")] ?: continue
            if (left != right) db.memoryLinks().connect(MemoryLink(minOf(left, right), maxOf(left, right)))
        }
        restoreConversations(db, extras, captures, tasks, events)
        restoreRules(db, extras)
    }

    private suspend fun restoreConversations(
        db: LifeDatabase,
        extras: JSONObject,
        captures: Map<Long, Long>,
        tasks: Map<Long, Long>,
        events: Map<Long, Long>
    ) {
        val dao = db.conversations()
        val incoming = extras.rows("turns").groupBy { it.getLong("conversation") }
        val existingTurns = dao.allTurns().groupBy { it.conversationId }
        val identities = dao.observe().first().map { entry ->
            entry.copy(id = 0) to existingTurns[entry.id].orEmpty().map { it.copy(id = 0, conversationId = 0) }
        }.toHashSet()
        for (row in extras.rows("conversations")) {
            val conversation = AiConversation(title = row.getString("title"), updatedAt = row.getLong("updatedAt"))
            val turns = incoming[row.getLong("id")].orEmpty().map { turn ->
                val citations = JSONArray(turn.rows("citations").mapNotNull { citation ->
                    val ids = when {
                        citation.optBoolean("event") -> events
                        citation.getBoolean("task") -> tasks
                        else -> captures
                    }
                    ids[citation.getLong("id")]?.let { JSONObject(citation.toString()).put("id", it) }
                })
                AiTurn(conversationId = 0, question = turn.getString("question"), answer = turn.getString("answer"),
                    citations = citations.toString(), provider = turn.getString("provider"))
            }
            if (identities.add(conversation to turns)) {
                val id = dao.create(conversation)
                turns.forEach { dao.add(it.copy(conversationId = id)) }
            }
        }
    }

    private suspend fun restoreRules(db: LifeDatabase, extras: JSONObject) {
        val dao = db.automations()
        val identities = dao.observeRules().first().associateBy { it.copy(id = 0, enabled = false) }.toMutableMap()
        val ids = mutableMapOf<Long, Long>()
        for (row in extras.rows("rules")) {
            val rule = AutomationRule(title = row.getString("title"), trigger = RuleTrigger.valueOf(row.getString("trigger")),
                keyword = row.getString("keyword"), source = row.getString("source"),
                action = RuleAction.valueOf(row.getString("action")), enabled = false, locationSpec = row.optString("locationSpec"),
                schedule = row.optString("schedule"), batteryThreshold = row.optInt("batteryThreshold"))
            val existing = identities[rule] ?: rule.copy(id = dao.add(rule)).also { identities[rule] = it }
            ids[row.getLong("id")] = existing.id
        }
        for (row in extras.rows("runs")) {
            val ruleId = ids[row.getLong("ruleId")] ?: continue
            dao.record(AutomationRun(ruleId = ruleId, eventKey = row.getString("eventKey"),
                createdAt = row.getLong("createdAt"), summary = row.getString("summary")))
        }
    }
}

internal fun JSONObject.rows(name: String): List<JSONObject> =
    (optJSONArray(name) ?: JSONArray()).let { array ->
        require(array.length() <= 20_000)
        (0 until array.length()).map(array::getJSONObject)
    }

internal fun JSONObject.longOrNull(name: String): Long? = if (isNull(name)) null else getLong(name)
