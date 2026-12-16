package app.lifeos.notify

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.lifeos.MainActivity
import app.lifeos.data.CaptureKind
import app.lifeos.data.CapturedItem
import app.lifeos.data.LifeRepository
import app.lifeos.data.Task
import app.lifeos.data.TaskState
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal const val DAY_BRIEF = "app.lifeos.DAY_BRIEF"
internal const val BRIEF_MODE = "brief_mode"
private const val BRIEF_CHANNEL = "lifeos_briefings"
private val Context.briefData by preferencesDataStore("briefings")

enum class BriefSlot(val label: String) { MORNING("Morning"), EVENING("Evening") }
data class BriefPreferences(val morning: Int = -1, val evening: Int = -1) {
    operator fun get(slot: BriefSlot): Int = if (slot == BriefSlot.MORNING) morning else evening
}

data class BriefSummary(val text: String, val tasks: List<Task>, val captures: List<CapturedItem>)

object BriefComposer {
    fun compose(slot: BriefSlot, tasks: List<Task>, captures: List<CapturedItem>, now: ZonedDateTime): BriefSummary {
        val day = now.toLocalDate().toEpochDay()
        val open = tasks.filter { it.state == TaskState.PENDING || it.state == TaskState.IN_PROGRESS }
        val ready = captures.filter { it.deletedAt == null && !it.archived }
        fun today(time: Long): Boolean =
            Instant.ofEpochMilli(time).atZone(now.zone).toLocalDate() == now.toLocalDate()

        return when (slot) {
            BriefSlot.MORNING -> {
                val due = open.filter { it.dueDay?.let { date -> date <= day } == true }
                val soon = open.filter { it.dueDay?.let { date -> date in (day + 1)..(day + 3) } == true }
                val important = ready.filter { it.kind == CaptureKind.NOTIFICATION &&
                    NotificationPolicy.important(it.title + "\n" + it.body) && today(it.createdAt) }
                BriefSummary("${due.size} due or overdue · ${soon.size} deadlines in the next 3 days · ${important.size} important notifications today",
                    due + soon, important)
            }
            BriefSlot.EVENING -> {
                val done = tasks.filter { it.completedAt?.let(::today) == true }
                val tomorrow = open.filter { it.dueDay == day + 1 }
                val saved = ready.filter { today(it.createdAt) }
                BriefSummary("${done.size} completed · ${open.size} open · ${saved.size} captured · ${tomorrow.size} due tomorrow",
                    tomorrow + done, saved)
            }
        }
    }
}

@Singleton
class DayBriefScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val repository: LifeRepository
) {
    private val gate = Mutex()
    private val morning = intPreferencesKey("morning_minute")
    private val evening = intPreferencesKey("evening_minute")
    private val alarms = context.getSystemService(AlarmManager::class.java)
    val preferences = context.briefData.data.map { BriefPreferences(it[morning] ?: -1, it[evening] ?: -1) }

    suspend fun set(slot: BriefSlot, minute: Int) = gate.withLock {
        require(minute in -1..1439)
        context.briefData.edit { it[if (slot == BriefSlot.MORNING) morning else evening] = minute }
        schedule(slot, minute)
    }

    suspend fun refresh() = gate.withLock {
        val settings = preferences.first()
        BriefSlot.entries.forEach { schedule(it, settings[it]) }
    }

    suspend fun deliver(slot: BriefSlot) = gate.withLock {
        val minute = preferences.first()[slot]
        if (minute < 0) return@withLock
        val now = ZonedDateTime.now()
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.areNotificationsEnabled() &&
            (android.os.Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED)) {
            val brief = BriefComposer.compose(slot, repository.tasks.first(), repository.captures.first(), now)
            manager.createNotificationChannel(NotificationChannel(BRIEF_CHANNEL, "DayBrief", NotificationManager.IMPORTANCE_DEFAULT))
            val content = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java).setData(Uri.parse("lifeos://briefing")),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            manager.notify("briefing", slot.ordinal, Notification.Builder(context, BRIEF_CHANNEL)
                .setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle("${slot.label} briefing")
                .setContentText(brief.text).setStyle(Notification.BigTextStyle().bigText(brief.text))
                .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).setContentIntent(content).build())
        }
        schedule(slot, minute)
    }

    private fun schedule(slot: BriefSlot, minute: Int) {
        val alarm = PendingIntent.getBroadcast(
            context, 0, Intent(context, ReminderReceiver::class.java).setAction(DAY_BRIEF)
                .setData(Uri.parse("lifeos://brief-slot/${slot.name}")).putExtra(BRIEF_MODE, slot.name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        if (minute < 0) {
            alarms.cancel(alarm)
            return
        }
        val zone = ZoneId.systemDefault()
        val now = ZonedDateTime.now(zone)
        val time = LocalTime.of(minute / 60, minute % 60)
        val today = now.toLocalDate().atTime(time).atZone(zone)
        val next = if (today > now) today else LocalDate.now(zone).plusDays(1).atTime(time).atZone(zone)
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(), alarm)
    }
}
