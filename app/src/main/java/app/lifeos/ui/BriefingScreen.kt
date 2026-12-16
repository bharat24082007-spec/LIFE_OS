package app.lifeos.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lifeos.data.CapturedItem
import app.lifeos.data.Task
import app.lifeos.notify.BriefComposer
import app.lifeos.notify.BriefSlot
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

private val BriefTime = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun BriefingScreen(
    captures: Load<List<CapturedItem>>, tasks: Load<List<Task>>, model: LifeViewModel,
    openCapture: (Long) -> Unit, openTask: (Long) -> Unit, openEvent: (Long) -> Unit
) {
    val settings by model.briefPreferences.collectAsStateWithLifecycle()
    val events by model.eventList.collectAsStateWithLifecycle()
    var slot by rememberSaveable { mutableStateOf(BriefSlot.MORNING) }
    var edit by rememberSaveable { mutableStateOf(false) }
    var time by rememberSaveable { mutableStateOf("") }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageTitle("DayBrief", "Your morning plan and evening review.") }
        item { ChoiceChips(BriefSlot.entries, slot, { it.label }, { slot = it }) }
        if (captures is Load.Data && tasks is Load.Data) {
            val brief = BriefComposer.compose(slot, tasks.value, captures.value, ZonedDateTime.now(), (events as? Load.Data)?.value.orEmpty())
            item { EmptyPanel("${slot.label} briefing", brief.text) }
            if (brief.tasks.isNotEmpty()) item { SectionHeading("Tasks") }
            items(brief.tasks.take(10), key = { "task:${it.id}" }) { TaskRow(it, { openTask(it.id) }) }
            if (brief.events.isNotEmpty()) item { SectionHeading("Events") }
            items(brief.events.take(10), key = { "event:${it.id}" }) { event ->
                TextButton(onClick = { openEvent(event.id) }) { Text("${event.title} · ${eventTime(event.start)}") }
            }
            if (brief.captures.isNotEmpty()) item { SectionHeading("Captures") }
            items(brief.captures.take(10), key = { "capture:${it.id}" }) { CaptureRow(it, { openCapture(it.id) }) }
        } else if (captures is Load.Error || tasks is Load.Error) {
            item { EmptyPanel("Briefing unavailable", "Reopen LifeOS to try again.") }
        } else item { LoadingPanel() }
        val scheduled = settings[slot]
        item { SectionHeading("Schedule") }
        item {
            Text(if (scheduled < 0) "Delivery off" else "Around " + LocalTime.of(scheduled / 60, scheduled % 60).format(BriefTime))
            TextButton(onClick = {
                time = if (scheduled >= 0) LocalTime.of(scheduled / 60, scheduled % 60).format(BriefTime)
                else if (slot == BriefSlot.MORNING) "08:00" else "20:00"
                edit = true
            }) { Text(if (scheduled < 0) "Schedule briefing" else "Change delivery time") }
            if (scheduled >= 0) TextButton(onClick = { model.briefingTime(slot, -1) }) { Text("Turn off delivery") }
        }
    }
    if (edit) {
        val parsed = runCatching { LocalTime.parse(time) }.getOrNull()
        AlertDialog(
            onDismissRequest = { edit = false },
            title = { Text("${slot.label} briefing time") },
            text = {
                OutlinedTextField(time, { if (it.length <= 5) time = it },
                    label = { Text("24-hour time · HH:MM") }, singleLine = true)
            },
            confirmButton = {
                TextButton(enabled = parsed != null, onClick = {
                    val at = checkNotNull(parsed)
                    model.briefingTime(slot, at.hour * 60 + at.minute)
                    edit = false
                    if (!model.canPostNotifications()) {
                        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }) { Text("Save time") }
            },
            dismissButton = { TextButton(onClick = { edit = false }) { Text("Cancel") } }
        )
    }
}
