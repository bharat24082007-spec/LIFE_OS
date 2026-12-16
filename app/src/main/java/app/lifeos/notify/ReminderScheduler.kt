package app.lifeos.notify

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.net.toUri
import android.os.Build
import androidx.room.withTransaction
import app.lifeos.MainActivity
import app.lifeos.R
import app.lifeos.ui.savedUiResources
import app.lifeos.data.LifeDatabase
import app.lifeos.data.Reminder
import app.lifeos.data.TaskState
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val REMINDER = "app.lifeos.REMINDER"
private const val SNOOZE = "app.lifeos.SNOOZE"
private const val TASK_ID = "task_id"
private const val TIME = "expected_time"
private const val CHANNEL = "lifeos_tasks"
private val active = setOf(TaskState.PENDING, TaskState.IN_PROGRESS)

@Singleton
class ReminderScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val db: LifeDatabase
) {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    suspend fun set(id: Long, whenAt: Long, everyDays: Int) {
        require(whenAt > System.currentTimeMillis() && everyDays in setOf(0, 1, 7))
        db.withTransaction {
            require(db.tasks().get(id)?.state in active)
            db.reminders().save(Reminder(id, whenAt, everyDays))
            schedule(Reminder(id, whenAt, everyDays))
        }
    }

    suspend fun cancel(id: Long) {
        db.withTransaction {
            db.reminders().delete(id)
            alarms.cancel(intent(id, REMINDER, 0))
            notifications.cancel(id.toString(), 1)
        }
    }

    suspend fun refreshAll() {
        db.withTransaction {
            db.reminders().all().forEach {
                if (db.tasks().get(it.taskId)?.state in active) schedule(it)
            }
        }
    }

    suspend fun snooze(id: Long, expected: Long) = db.withTransaction {
        val reminder = db.reminders().get(id) ?: return@withTransaction
        if (reminder.lastFired != expected || db.tasks().get(id)?.state !in active) return@withTransaction
        val snoozed = reminder.copy(snoozeAt = System.currentTimeMillis() + 600_000, lastFired = null)
        db.reminders().save(snoozed)
        notifications.cancel(id.toString(), 1)
        schedule(snoozed)
    }

    fun permissionGranted() = Build.VERSION.SDK_INT < 33 ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun schedule(reminder: Reminder) {
        val whenAt = reminder.nextDelivery ?: return
        alarms.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP, maxOf(System.currentTimeMillis() + 800, whenAt),
            intent(reminder.taskId, REMINDER, whenAt)
        )
    }

    suspend fun fire(id: Long, expected: Long) {
        db.withTransaction {
            val reminder = db.reminders().get(id) ?: return@withTransaction
            val task = db.tasks().get(id) ?: return@withTransaction
            if (reminder.nextDelivery != expected || task.state !in active) return@withTransaction
            val now = System.currentTimeMillis()
            val snoozedDelivery = reminder.snoozeAt == expected
            val next = if (snoozedDelivery) reminder.nextAt else
                nextOccurrence(expected, now, reminder.everyDays, ZoneId.systemDefault())
            val updated = reminder.copy(nextAt = next, lastFired = expected, snoozeAt = null)
            db.reminders().save(updated)
            if (permissionGranted()) {
                val strings = savedUiResources(context)
                notifications.createNotificationChannel(NotificationChannel(CHANNEL, strings.getString(R.string.ui_reminder_channel), NotificationManager.IMPORTANCE_DEFAULT))
                val openTask = PendingIntent.getActivity(
                    context, 0, Intent(context, MainActivity::class.java)
                        .setData("lifeos://reminder/$id".toUri()),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                val message = Notification.Builder(context, CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_popup_reminder)
                    .setContentTitle(strings.getString(R.string.ui_reminder_channel))
                    .setContentText(task.title)
                    .setVisibility(Notification.VISIBILITY_PRIVATE)
                    .setShowWhen(true)
                    .setAutoCancel(true)
                    .setContentIntent(openTask)
                    .addAction(Notification.Action.Builder(
                        null, strings.getString(R.string.ui_snooze), intent(id, SNOOZE, expected)
                    ).build())
                    .build()
                notifications.notify(id.toString(), 1, message)
            }
            schedule(updated)
        }
    }

    private fun intent(id: Long, action: String, expected: Long): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, ReminderReceiver::class.java).setAction(action)
            .setData("lifeos://alarm/$id".toUri()).putExtra(TASK_ID, id).putExtra(TIME, expected),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )
}

internal fun nextOccurrence(expected: Long, now: Long, everyDays: Int, zone: ZoneId): Long? {
    if (everyDays == 0) return null
    val original = ZonedDateTime.ofInstant(Instant.ofEpochMilli(expected), zone)
    val today = ZonedDateTime.ofInstant(Instant.ofEpochMilli(now), zone)
    val days = ChronoUnit.DAYS.between(original.toLocalDate(), today.toLocalDate()).coerceAtLeast(0)
    val estimate = maxOf(1, days / everyDays)
    val slot = original.plusDays(estimate * everyDays)
    val next = if (slot.toInstant().toEpochMilli() > now) slot else slot.plusDays(everyDays.toLong())
    return next.toInstant().toEpochMilli()
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ReminderEntryPoint {
    fun reminders(): ReminderScheduler
    fun dayBrief(): DayBriefScheduler
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val entry = EntryPointAccessors.fromApplication(context, ReminderEntryPoint::class.java)
                val scheduler = entry.reminders()
                val id = intent.getLongExtra(TASK_ID, -1)
                val time = intent.getLongExtra(TIME, -1)
                when (intent.action) {
                    REMINDER -> scheduler.fire(id, time)
                    SNOOZE -> scheduler.snooze(id, time)
                    DAY_BRIEF -> BriefSlot.entries.firstOrNull { it.name == intent.getStringExtra(BRIEF_MODE) }
                        ?.let { entry.dayBrief().deliver(it) }
                    Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                    Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED -> {
                        scheduler.refreshAll()
                        entry.dayBrief().refresh()
                        if (intent.action in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) {
                            val local = app.lifeos.automation.LocationRules(context)
                            if (local.allowed()) {
                                val engine = EntryPointAccessors.fromApplication(context,
                                    app.lifeos.automation.AutomationEntry::class.java).engine()
                                engine.reregisterLocation(local)
                            }
                        }
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
