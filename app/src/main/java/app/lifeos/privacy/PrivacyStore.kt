package app.lifeos.privacy

import android.content.Context
import app.lifeos.ai.ProviderSettingsStore
import android.net.Uri
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.withTransaction
import app.lifeos.capture.ImportManager
import app.lifeos.data.LifeDatabase
import app.lifeos.notify.BriefSlot
import app.lifeos.notify.DayBriefScheduler
import app.lifeos.notify.NotificationSettings
import app.lifeos.notify.ReminderScheduler
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private val Context.privacy by preferencesDataStore("privacy")

data class PrivacyPreferences(val lock: Boolean = false, val retentionDays: Int = 0, val onboarded: Boolean = false)

@Singleton
class PrivacyStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val db: LifeDatabase,
    private val files: ImportManager,
    private val reminders: ReminderScheduler,
    private val briefings: DayBriefScheduler,
    private val notifications: NotificationSettings,
    private val clock: Clock,
    private val providers: ProviderSettingsStore
) {
    private val lock = booleanPreferencesKey("app_lock")
    private val retention = intPreferencesKey("retention_days")
    private val onboarded = booleanPreferencesKey("onboarded")
    val preferences = context.privacy.data.map {
        PrivacyPreferences(it[lock] ?: false, it[retention] ?: 0, it[onboarded] ?: false)
    }
    suspend fun finishOnboarding() { context.privacy.edit { it[onboarded] = true } }

    suspend fun setLock(enabled: Boolean) { context.privacy.edit { it[lock] = enabled } }
    suspend fun setRetention(days: Int) {
        require(days in setOf(0, 30, 90, 365))
        context.privacy.edit { it[retention] = days }
        scheduleRetention()
        applyRetention()
    }

    suspend fun scheduleRetention() {
        val scheduler = androidx.work.WorkManager.getInstance(context)
        if (preferences.first().retentionDays == 0) {
            scheduler.cancelUniqueWork("lifeos-capture-retention")
        } else {
            val request = androidx.work.PeriodicWorkRequestBuilder<RetentionWorker>(24, java.util.concurrent.TimeUnit.HOURS)
                .build()
            scheduler.enqueueUniquePeriodicWork("lifeos-capture-retention",
                androidx.work.ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }

    suspend fun applyRetention() = withContext(Dispatchers.IO) {
        val days = preferences.first().retentionDays
        if (days <= 0) return@withContext
        val cutoff = clock.instant().minus(Duration.ofDays(days.toLong())).toEpochMilli()
        removeFiles(db.withTransaction {
            val expired = db.captures().attachmentsBefore(cutoff)
            db.captures().deleteBefore(cutoff)
            expired
        })
    }

    suspend fun deleteSavedData() = withContext(Dispatchers.IO) {
        notifications.clearAllowlist()
        providers.clear()
        BriefSlot.entries.forEach { briefings.set(it, -1) }
        val (scheduled, attachments) = db.withTransaction {
            val scheduled = db.reminders().all().map { it.taskId }
            val attachments = db.captures().attachmentsBefore(Long.MAX_VALUE)
            db.conversations().deleteAll()
            db.automations().deleteAll()
            db.events().deleteAll()
            db.tasks().deleteAll()
            db.captures().deleteBefore(Long.MAX_VALUE)
            scheduled to attachments
        }
        scheduled.forEach { reminders.cancel(it) }
        removeFiles(attachments)
    }

    suspend fun export(uri: Uri) = withContext(Dispatchers.IO) {
        require(uri.scheme == "content")
        val output = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Export destination unavailable")
        output.use { exportTo(it, includeAttachments = true) }
    }

    suspend fun exportTo(output: java.io.OutputStream, includeAttachments: Boolean) {
        val snapshot = db.withTransaction {
            Triple(db.captures().observeAll().first(), db.tasks().observeAll().first(), db.reminders().all())
        }
        val (captures, tasks, schedules) = snapshot
        val events = db.events().observe().first()
        val records = JSONObject().apply {
            put("formatVersion", 1)
            put("exportedAt", clock.instant().toString())
            put("captures", JSONArray(captures.map { capture ->
                JSONObject().apply {
                    put("id", capture.id)
                    put("title", capture.title)
                    put("body", capture.body)
                    put("extracted", capture.extracted)
                    put("createdAt", capture.createdAt)
                    put("updatedAt", capture.updatedAt)
                    put("source", capture.origin)
                    put("kind", capture.kind.name)
                    put("category", capture.category.name)
                    put("tags", capture.tags)
                    put("favorite", capture.favorite)
                    put("archived", capture.archived)
                    put("deletedAt", capture.deletedAt ?: JSONObject.NULL)
                    put("mime", capture.mime ?: JSONObject.NULL)
                    put("attachment", capture.attachment?.takeIf { includeAttachments }?.let { "attachments/$it" } ?: JSONObject.NULL)
                    put("fingerprint", capture.fingerprint?.takeUnless { !includeAttachments && it.startsWith("file:") } ?: JSONObject.NULL)
                }
            }))
            put("tasks", JSONArray(tasks.map { task ->
                JSONObject().apply {
                    put("id", task.id)
                    put("title", task.title)
                    put("details", task.details)
                    put("sourceId", task.sourceId ?: JSONObject.NULL)
                    put("state", task.state.name)
                    put("createdAt", task.createdAt)
                    put("dueEpochDay", task.dueDay ?: JSONObject.NULL)
                    put("completedAt", task.completedAt ?: JSONObject.NULL)
                    put("priority", task.priority.name)
                    put("commitment", task.commitment?.name ?: JSONObject.NULL)
                }
            }))
            put("events", JSONArray(events.map { event ->
                JSONObject().put("id", event.id).put("title", event.title).put("start", event.start).put("end", event.end)
                    .put("notes", event.notes).put("createdAt", event.createdAt).put("sourceId", event.sourceId ?: JSONObject.NULL)
            }))
            put("reminders", JSONArray(schedules.map { reminder ->
                JSONObject().apply {
                    put("taskId", reminder.taskId)
                    put("nextDelivery", reminder.nextDelivery ?: JSONObject.NULL)
                    put("repeatDays", reminder.everyDays)
                }
            }))
        }
        ZipOutputStream(output.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("lifeos.json"))
            zip.write(records.toString(2).encodeToByteArray())
            zip.closeEntry()
            captures.mapNotNull { it.attachment }.distinct().filter { includeAttachments }.forEach { key ->
                val bytes = files.vault.read(key)
                try {
                    zip.putNextEntry(ZipEntry("attachments/$key"))
                    zip.write(bytes)
                    zip.closeEntry()
                } finally { bytes.fill(0) }
            }
        }
        Unit
    }

    private fun removeFiles(keys: List<String>) {
        keys.forEach { key ->
            if (!files.vault.remove(key)) throw IOException("Couldn't remove an attachment")
        }
    }
}
