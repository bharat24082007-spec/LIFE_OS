package app.lifeos.ui

import android.content.Intent
import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.getValue
import app.lifeos.capture.CaptureIntelligence
import app.lifeos.capture.CommitmentKind
import app.lifeos.data.MemoryConnections
import app.lifeos.data.CaptureKind
import app.lifeos.data.ProcessingStage
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lifeos.data.CapturedItem
import app.lifeos.data.Priority
import app.lifeos.data.Task
import app.lifeos.data.TaskState
import app.lifeos.data.parseDueDay
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

@Composable
private fun <T> ObserveRecord(flow: Flow<T?>, missing: String, content: @Composable (T) -> Unit) {
    val loading = remember(flow) {
        flow.map<T?, Load<T?>> { Load.Data(it) }.catch { emit(Load.Error) }
    }
    val result by loading.collectAsStateWithLifecycle(Load.Loading)
    when (val current = result) {
        Load.Loading -> LoadingPanel()
        Load.Error -> EmptyPanel("Couldn’t load details", "Reopen LifeOS to try again.")
        is Load.Data -> current.value?.let { content(it) } ?: EmptyPanel(missing, "It may have been removed.")
    }
}

@Composable
fun NoteRoute(id: Long?, model: LifeViewModel, back: () -> Unit) {
    if (id == null) NoteEditor(null, model, back)
    else ObserveRecord(remember(id, model) { model.capture(id) }, "Note unavailable") { NoteEditor(it, model, back) }
}

@Composable
private fun NoteEditor(note: CapturedItem?, model: LifeViewModel, back: () -> Unit) {
    var title by rememberSaveable(note?.id) { mutableStateOf(note?.title.orEmpty()) }
    var body by rememberSaveable(note?.id) { mutableStateOf(note?.body.orEmpty()) }
    EditorColumn {
        PageTitle(if (note == null) "New note" else "Edit note", "Saved to your inbox.")
        Entry(title, { if (it.length <= 120) title = it }, "Title", single = true)
        Entry(body, { if (it.length <= 20_000) body = it }, "Note", minLines = 5)
        Button(
            onClick = { model.saveNote(note?.id, title, body, back) },
            enabled = title.isNotBlank() || body.isNotBlank()
        ) { Text("Save note") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CaptureDetails(id: Long, model: LifeViewModel, back: () -> Unit, openCapture: (Long) -> Unit, newEvent: () -> Unit, edit: () -> Unit) {
    val related by remember(id, model) { model.memoryConnections(id) }.collectAsStateWithLifecycle(MemoryConnections())
    var approveLink by rememberSaveable { mutableStateOf<Long?>(null) }
    ObserveRecord(remember(id, model) { model.capture(id) }, "Capture unavailable") { note ->
        var confirm by rememberSaveable { mutableStateOf(false) }
        var editTags by rememberSaveable { mutableStateOf(false) }
        var tags by rememberSaveable(note.id, note.tags) { mutableStateOf(note.tags) }
        val context = LocalContext.current
        EditorColumn {
            PageTitle(note.title, "${note.origin} · ${note.category.label} · ${displayInstant(note.createdAt)}")
            if (note.body.isNotBlank()) Text(note.body, style = MaterialTheme.typography.bodyLarge)
            if (note.tags.isNotBlank()) Text("Tags · ${note.tags}", color = MaterialTheme.colorScheme.primary)
            if (note.kind == CaptureKind.LINK && note.deletedAt == null) {
                FilledTonalButton(onClick = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(note.body)))
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, "No browser is installed.", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Open link") }
            }
            if (note.attachment != null && note.deletedAt == null) {
                FilledTonalButton(onClick = {
                    val original = Intent(Intent.ACTION_VIEW).setDataAndType(model.original(note.attachment), note.mime)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    try {
                        context.startActivity(original)
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, "No installed app can open this file.", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Open original") }
            }
            when (note.stage) {
                ProcessingStage.WAITING -> Text("Extracting text on this device…")
                ProcessingStage.FAILED -> {
                    Text("Text extraction failed.")
                    if (note.deletedAt == null) TextButton(onClick = { model.retryImport(id) }) { Text("Retry") }
                }
                ProcessingStage.READY -> if (note.kind == CaptureKind.SCREENSHOT || note.kind == CaptureKind.DOCUMENT) {
                    SectionHeading("Extracted text")
                    Text(note.extracted.ifBlank { "No readable text found." })
                }
            }
            val details = remember(note.body, note.extracted) {
                CaptureIntelligence.inspect(note.extracted.ifBlank { note.body }).details
            }
            if (details.isNotEmpty()) {
                SectionHeading("Found in the source")
                Text(details.joinToString("\n"))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (note.deletedAt != null) {
                    Button(onClick = { model.restore(id) }) { Text("Restore") }
                    TextButton(onClick = { confirm = true }) { Text("Delete permanently") }
                } else {
                    if (note.kind == CaptureKind.NOTE) Button(onClick = edit) { Text("Edit note") }
                    TextButton(onClick = newEvent) { Text("Draft event") }
                    FilledTonalButton(onClick = { editTags = true }) { Text("Edit tags") }
                    FilledTonalButton(onClick = { model.favorite(id) }) {
                        Text(if (note.favorite) "Remove favorite" else "Favorite")
                    }
                    FilledTonalButton(onClick = { model.archive(id, !note.archived) }) {
                        Text(if (note.archived) "Unarchive" else "Archive")
                    }
                    TextButton(onClick = { model.trash(id, back) }, modifier = Modifier.testTag("trash-capture")) { Text("Move to Trash") }
                }
            }
            if (related.linked.isNotEmpty()) SectionHeading("Connected memories")
            related.linked.forEach { record ->
                CaptureRow(record) { openCapture(record.id) }
                TextButton(onClick = { model.linkMemory(id, record.id, false) }) { Text("Remove connection") }
            }
            if (related.suggested.isNotEmpty()) SectionHeading("Related suggestions")
            related.suggested.forEach { match ->
                CaptureRow(match.item) { openCapture(match.item.id) }
                Text("${match.confidence}% relevance" +
                    if (match.deadlineDiffers) " · Sources mention different deadlines" else "")
                TextButton(onClick = { approveLink = match.item.id }) { Text("Review connection") }
            }
        }
        approveLink?.let { candidate ->
            AlertDialog(
                onDismissRequest = { approveLink = null },
                title = { Text("Connect these memories?") },
                text = { Text("Both original records and any confirmed deadlines will be kept.") },
                confirmButton = { TextButton(onClick = {
                    model.linkMemory(id, candidate, true)
                    approveLink = null
                }) { Text("Connect") } },
                dismissButton = { TextButton(onClick = { approveLink = null }) { Text("Cancel") } }
            )
        }
        if (editTags) AlertDialog(
            onDismissRequest = { editTags = false },
            title = { Text("Tags") },
            text = { Entry(tags, { if (it.length <= 420) tags = it }, "Separate tags with commas") },
            confirmButton = { TextButton(onClick = { model.tags(id, tags); editTags = false }) { Text("Save tags") } },
            dismissButton = { TextButton(onClick = { editTags = false }) { Text("Cancel") } }
        )
        if (confirm) AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Permanently delete this capture?") },
            text = { Text("The saved note will be removed from LifeOS.") },
            confirmButton = { TextButton(onClick = { confirm = false; model.purge(id, back) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun TaskRoute(id: Long?, model: LifeViewModel, back: () -> Unit, openCapture: (Long) -> Unit) {
    if (id == null) TaskEditor(null, model, back, openCapture)
    else ObserveRecord(remember(id, model) { model.task(id) }, "Task unavailable") {
        TaskEditor(it, model, back, openCapture)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskEditor(task: Task?, model: LifeViewModel, back: () -> Unit, openCapture: (Long) -> Unit) {
    var title by rememberSaveable(task?.id) { mutableStateOf(task?.title.orEmpty()) }
    var details by rememberSaveable(task?.id) { mutableStateOf(task?.details.orEmpty()) }
    var date by rememberSaveable(task?.id) { mutableStateOf(task?.dueDay?.let { LocalDate.ofEpochDay(it).toString() }.orEmpty()) }
    var priority by rememberSaveable(task?.id) { mutableStateOf(task?.priority ?: Priority.NORMAL) }
    val invalidDate = runCatching { parseDueDay(date) }.isFailure
    var commitmentOpen by rememberSaveable { mutableStateOf(false) }
    EditorColumn {
        PageTitle(if (task == null) "New task" else "Task details",
            task?.let {
                it.state.label + (it.completedAt?.let { at -> " · ${displayInstant(at)}" } ?: "")
            } ?: "Give it a title and an optional due date.")
        Entry(title, { if (it.length <= 120) title = it }, "Task title", single = true)
        Entry(details, { if (it.length <= 5_000) details = it }, "Details", minLines = 2)
        OutlinedTextField(date, { if (it.length <= 10) date = it }, Modifier.fillMaxWidth(),
            singleLine = true, isError = invalidDate, label = { Text("Due date") },
            supportingText = { Text(if (invalidDate) "Enter a valid date as YYYY-MM-DD" else "Optional · YYYY-MM-DD") })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { date = LocalDate.now().toString() }) { Text("Today") }
            TextButton(onClick = { date = LocalDate.now().plusDays(1).toString() }) { Text("Tomorrow") }
            if (date.isNotEmpty()) TextButton(onClick = { date = "" }) { Text("Clear date") }
        }
        Text("Priority", style = MaterialTheme.typography.titleMedium)
        ChoiceChips(Priority.entries, priority, { it.label }, { priority = it })
        Button(onClick = { model.saveTask(task?.id, title, details, date, priority, back) },
            enabled = title.isNotBlank() && !invalidDate) { Text("Save task") }
        if (task != null) {
            TextButton(onClick = { commitmentOpen = true }) {
                Text(task.commitment?.let { "Commitment · ${it.label}" } ?: "Track as commitment")
            }
            TaskReminder(task, model)
            val context = LocalContext.current
            val day = task.dueDay
            if (day != null && task.state in OpenStates) TextButton(onClick = {
                val date = LocalDate.ofEpochDay(day)
                val time = date.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
                val calendar = Intent(Intent.ACTION_INSERT).setData(android.provider.CalendarContract.Events.CONTENT_URI)
                    .putExtra(android.provider.CalendarContract.Events.TITLE, task.title)
                    .putExtra(android.provider.CalendarContract.EXTRA_EVENT_ALL_DAY, true)
                    .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, time)
                    .putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, time + 86_400_000)
                try {
                    context.startActivity(calendar)
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, "No calendar app is installed.", Toast.LENGTH_SHORT).show()
                }
            }) { Text("Review in calendar") }
        }
        task?.sourceId?.let { TextButton(onClick = { openCapture(it) }) { Text("View original capture") } }
        if (task != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (task.state) {
                TaskState.SUGGESTED -> FilledTonalButton(
                    enabled = title.isNotBlank() && !invalidDate,
                    onClick = { model.confirmSuggestion(task.id, title, details, date, priority) }
                ) {
                    Text("Confirm task")
                }
                TaskState.PENDING -> FilledTonalButton(onClick = { model.taskState(task.id, TaskState.IN_PROGRESS) }) {
                    Text("Start task")
                }
                TaskState.COMPLETED, TaskState.DISMISSED -> FilledTonalButton(
                    onClick = { model.taskState(task.id, TaskState.PENDING) }) { Text("Reopen") }
                TaskState.IN_PROGRESS -> Unit
            }
            if (task.state in OpenStates) FilledTonalButton(
                onClick = { model.taskState(task.id, TaskState.COMPLETED) }) { Text("Complete") }
            if (task.state in OpenStates || task.state == TaskState.SUGGESTED) TextButton(
                onClick = { model.taskState(task.id, TaskState.DISMISSED) }) { Text("Dismiss") }
        }
    }
    if (task != null && commitmentOpen) AlertDialog(
        onDismissRequest = { commitmentOpen = false },
        title = { Text("Commitment category") },
        text = {
            Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                CommitmentKind.entries.forEach { kind ->
                    TextButton(onClick = { model.markCommitment(task.id, kind); commitmentOpen = false }) {
                        Text(kind.label)
                    }
                }
                if (task.commitment != null) TextButton(onClick = {
                    model.markCommitment(task.id, null)
                    commitmentOpen = false
                }) { Text("Remove commitment category") }
            }
        },
        confirmButton = { TextButton(onClick = { commitmentOpen = false }) { Text("Cancel") } }
    )
}

@Composable
private fun Entry(value: String, change: (String) -> Unit, label: String, single: Boolean = false, minLines: Int = 1) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth().testTag(label), label = { Text(label) },
        singleLine = single, minLines = minLines, shape = MaterialTheme.shapes.large,
        keyboardOptions = if (single) KeyboardOptions(imeAction = ImeAction.Next) else KeyboardOptions.Default)
}

@Composable
private fun EditorColumn(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
}
