package app.lifeos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lifeos.planning.EventDateFormat
import app.lifeos.planning.EventDraft
import app.lifeos.planning.LifeEvent
import app.lifeos.planning.eventDraft
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

@Composable
fun EventScreen(id: Long?, source: Long?, model: LifeViewModel, back: () -> Unit, openSource: (Long) -> Unit) {
    if (id == null) {
        val original = if (source == null) null else {
            val capture by remember(source) { model.capture(source) }.collectAsStateWithLifecycle(null)
            capture?.title
        }
        EventEditor(null, source, original.orEmpty(), model, back, openSource)
    } else {
        val event by remember(id) { model.event(id) }.collectAsStateWithLifecycle(null)
        val saved = event
        if (saved == null) EmptyPanel("Event unavailable", "This event may have been removed.")
        else EventEditor(saved, saved.sourceId, saved.title, model, back, openSource)
    }
}

@Composable
private fun EventEditor(event: LifeEvent?, source: Long?, original: String, model: LifeViewModel, back: () -> Unit, openSource: (Long) -> Unit) {
    val initial = remember { LocalDateTime.now().plusHours(1).withMinute(0).withSecond(0) }
    var title by rememberSaveable(event?.id, original) { mutableStateOf(original) }
    var start by rememberSaveable(event?.id) { mutableStateOf(event?.let { eventTime(it.start) } ?: EventDateFormat.format(initial)) }
    var end by rememberSaveable(event?.id) { mutableStateOf(event?.let { eventTime(it.end) } ?: EventDateFormat.format(initial.plusHours(1))) }
    var notes by rememberSaveable(event?.id) { mutableStateOf(event?.notes.orEmpty()) }
    var overlap by remember { mutableStateOf<List<LifeEvent>>(emptyList()) }
    var review by remember { mutableStateOf<EventDraft?>(null) }
    var remove by rememberSaveable { mutableStateOf(false) }
    val draft = runCatching { eventDraft(title, start, end, notes) }.getOrNull()
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PageTitle(if (event == null) "New event" else "Event details", "Enter dates and times in your current time zone.")
        OutlinedTextField(title, { title = it.take(120) }, Modifier.fillMaxWidth(), label = { Text("Event title") })
        OutlinedTextField(start, { start = it.take(16) }, Modifier.fillMaxWidth(), label = { Text("Starts · YYYY-MM-DD HH:MM") })
        OutlinedTextField(end, { end = it.take(16) }, Modifier.fillMaxWidth(), label = { Text("Ends · YYYY-MM-DD HH:MM") })
        OutlinedTextField(notes, { notes = it.take(2000) }, Modifier.fillMaxWidth(), label = { Text("Notes") })
        if (draft == null && title.isNotBlank()) Text("Enter valid times with an end after the start.")
        Button(enabled = draft != null, onClick = {
            val candidate = checkNotNull(draft)
            model.checkEvent(event?.id, candidate) { collisions ->
                if (collisions.isEmpty()) model.saveEvent(event?.id, candidate, source, back)
                else {
                    overlap = collisions
                    review = candidate
                }
            }
        }) { Text("Save event") }
        if (source != null) TextButton(onClick = { openSource(source) }) { Text("Open original capture") }
        if (event != null) TextButton(onClick = { remove = true }) { Text("Delete event") }
    }
    review?.let { candidate ->
        AlertDialog(
            onDismissRequest = { review = null },
            title = { Text("Overlapping events") },
            text = { Text(overlap.take(5).joinToString("\n") { "${it.title} · ${eventTime(it.start)}" }) },
            confirmButton = { TextButton(onClick = {
                model.saveEvent(event?.id, candidate, source, back)
                review = null
            }) { Text("Save anyway") } },
            dismissButton = { TextButton(onClick = { review = null }) { Text("Keep editing") } }
        )
    }
    if (remove && event != null) AlertDialog(
        onDismissRequest = { remove = false },
        title = { Text("Delete this event?") },
        confirmButton = { TextButton(onClick = { model.deleteEvent(event.id, back); remove = false }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { remove = false }) { Text("Cancel") } }
    )
}

internal fun eventTime(at: Long): String = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(EventDateFormat)
