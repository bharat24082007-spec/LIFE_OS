package app.lifeos.ui

import android.Manifest
import android.os.Build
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
    val reminder by remember(task.id, model) { model.reminder(task.id) }.collectAsStateWithLifecycle(null)
    var open by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    var cadence by rememberSaveable { mutableIntStateOf(0) }
    val current = reminder?.nextDelivery?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    SectionHeading("Reminder")
    if (current != null) Text("Scheduled for ${displayTime.format(current)}")
    if (!model.canPostNotifications()) {
        Text("Android notification permission is needed to show reminders.")
        if (Build.VERSION.SDK_INT >= 33) TextButton(
            onClick = { permission.launch(Manifest.permission.POST_NOTIFICATIONS) }
        ) { Text("Allow reminder notifications") }
    }
    FilledTonalButton(onClick = {
        val default = LocalDateTime.now().plusHours(1)
        val suggested = task.dueDay?.let { LocalDate.ofEpochDay(it).atTime(9, 0) }
            ?.takeIf { it.isAfter(default) } ?: default
        text = displayTime.format(current ?: suggested)
        cadence = reminder?.everyDays ?: 0
        open = true
    }) { Text(if (current == null) "Schedule reminder" else "Change reminder") }
    if (current != null) TextButton(onClick = { model.cancelReminder(task.id) }) { Text("Cancel reminder") }
    if (open) {
        val at = remember(text) {
            runCatching { LocalDateTime.parse(text, displayTime).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
                .getOrNull()
        }
        val valid = at != null && at > System.currentTimeMillis()
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text("Schedule reminder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(text, { if (it.length <= 16) text = it }, Modifier.fillMaxWidth(),
                        label = { Text("YYYY-MM-DD HH:MM") }, singleLine = true, isError = !valid)
                    ChoiceChips(listOf(0, 1, 7), cadence,
                        { when (it) { 1 -> "Daily"; 7 -> "Weekly"; else -> "Once" } },
                        { cadence = it })
                    Text("Android may delay reminders to conserve battery.")
                }
            },
            confirmButton = {
                TextButton(enabled = valid, onClick = {
                    model.remind(task.id, checkNotNull(at), cadence)
                    open = false
                    if (!model.canPostNotifications() && Build.VERSION.SDK_INT >= 33) {
                        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }) { Text("Schedule") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } }
        )
    }
}
