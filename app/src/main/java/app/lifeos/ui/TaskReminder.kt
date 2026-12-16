package app.lifeos.ui

import app.lifeos.R

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lifeos.data.Task
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

private val displayTime = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withResolverStyle(ResolverStyle.STRICT)

@Composable
fun TaskReminder(task: Task, model: LifeViewModel) {
    if (task.state !in OpenStates) return
    val strings = uiResources()
    val reminder by remember(task.id, model) { model.reminder(task.id) }.collectAsStateWithLifecycle(null)
    var open by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    var cadence by rememberSaveable { mutableIntStateOf(0) }
    val current = reminder?.nextDelivery?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    SectionHeading(uiText(R.string.ui_reminder))
    if (current != null) Text(uiText(R.string.ui_scheduled_for, displayTime.format(current)))
    if (!model.canPostNotifications()) {
        Text(uiText(R.string.ui_android_notification_permission_is_needed_to_show_reminders))
        TextButton(
            onClick = { permission.launch(Manifest.permission.POST_NOTIFICATIONS) }
        ) { Text(uiText(R.string.ui_allow_reminder_notifications)) }
    }
    FilledTonalButton(onClick = {
        val default = LocalDateTime.now().plusHours(1)
        val suggested = task.dueDay?.let { LocalDate.ofEpochDay(it).atTime(9, 0) }
            ?.takeIf { it.isAfter(default) } ?: default
        text = displayTime.format(current ?: suggested)
        cadence = reminder?.everyDays ?: 0
        open = true
    }) { Text(if (current == null) uiText(R.string.ui_schedule_reminder) else uiText(R.string.ui_change_reminder)) }
    if (current != null) TextButton(onClick = { model.cancelReminder(task.id) }) { Text(uiText(R.string.ui_cancel_reminder)) }
    if (open) {
        val at = remember(text) {
            runCatching { LocalDateTime.parse(text, displayTime).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
                .getOrNull()
        }
        val valid = at != null && at > System.currentTimeMillis()
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(uiText(R.string.ui_schedule_reminder)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(text, { if (it.length <= 16) text = it }, Modifier.fillMaxWidth(),
                        label = { Text("YYYY-MM-DD HH:MM") }, singleLine = true, isError = !valid)
                    ChoiceChips(listOf(0, 1, 7), cadence,
                        { strings.getString(when (it) { 1 -> R.string.ui_daily; 7 -> R.string.ui_weekly; else -> R.string.ui_once }) },
                        { cadence = it })
                    Text(uiText(R.string.ui_android_may_delay_reminders_to_conserve_battery))
                }
            },
            confirmButton = {
                TextButton(enabled = valid, onClick = {
                    model.remind(task.id, checkNotNull(at), cadence)
                    open = false
                    if (!model.canPostNotifications()) {
                        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }) { Text(uiText(R.string.ui_schedule)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(uiText(R.string.ui_cancel)) } }
        )
    }
}
