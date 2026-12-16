package app.lifeos.ui

import app.lifeos.R
import androidx.core.net.toUri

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
        Load.Error -> EmptyPanel(uiText(R.string.ui_couldn_t_load_details), uiText(R.string.ui_reopen_lifeos_to_try_again))
        is Load.Data -> current.value?.let { content(it) } ?: EmptyPanel(missing, uiText(R.string.ui_it_may_have_been_removed))
    }
}

@Composable
fun NoteRoute(id: Long?, model: LifeViewModel, back: () -> Unit) {
    if (id == null) NoteEditor(null, model, back)
    else ObserveRecord(remember(id, model) { model.capture(id) }, uiText(R.string.ui_note_unavailable)) { NoteEditor(it, model, back) }
}

@Composable
private fun NoteEditor(note: CapturedItem?, model: LifeViewModel, back: () -> Unit) {
    var title by rememberSaveable(note?.id) { mutableStateOf(note?.title.orEmpty()) }
    var body by rememberSaveable(note?.id) { mutableStateOf(note?.body.orEmpty()) }
    EditorColumn {
        PageTitle(if (note == null) uiText(R.string.ui_new_note) else uiText(R.string.ui_edit_note), uiText(R.string.ui_saved_to_your_inbox))
        Entry(title, { if (it.length <= 120) title = it }, uiText(R.string.ui_title), single = true)
        Entry(body, { if (it.length <= 20_000) body = it }, uiText(R.string.ui_note), minLines = 5)
        Button(
            onClick = { model.saveNote(note?.id, title, body, back) },
            enabled = title.isNotBlank() || body.isNotBlank()
        ) { Text(uiText(R.string.ui_save_note)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CaptureDetails(id: Long, model: LifeViewModel, back: () -> Unit, openCapture: (Long) -> Unit, newEvent: () -> Unit, edit: () -> Unit) {
    val related by remember(id, model) { model.memoryConnections(id) }.collectAsStateWithLifecycle(MemoryConnections())
    var approveLink by rememberSaveable { mutableStateOf<Long?>(null) }
    ObserveRecord(remember(id, model) { model.capture(id) }, uiText(R.string.ui_capture_unavailable)) { note ->
        var confirm by rememberSaveable { mutableStateOf(false) }
        val strings = uiResources()
        val transcribing by model.transcribing.collectAsStateWithLifecycle()
        var chooseSpeech by remember { mutableStateOf(false) }
        var editTags by rememberSaveable { mutableStateOf(false) }
        var tags by rememberSaveable(note.id, note.tags) { mutableStateOf(note.tags) }
        val context = LocalContext.current
        EditorColumn {
            PageTitle(note.title, "${note.origin} · ${uiLabel(note.category.label)} · ${displayInstant(note.createdAt)}")
            if (note.body.isNotBlank()) Text(note.body, style = MaterialTheme.typography.bodyLarge)
            if (note.tags.isNotBlank()) Text(uiText(R.string.ui_record_tags, note.tags), color = MaterialTheme.colorScheme.primary)
            if (note.kind == CaptureKind.LINK && note.deletedAt == null) {
                FilledTonalButton(onClick = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, note.body.toUri()))
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, strings.getString(R.string.ui_no_browser), Toast.LENGTH_SHORT).show()
                    }
                }) { Text(uiText(R.string.ui_open_link)) }
            }
            if (note.attachment != null && note.deletedAt == null) {
                FilledTonalButton(onClick = {
                    val original = Intent(Intent.ACTION_VIEW).setDataAndType(model.original(note.attachment), note.mime)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    try {
                        context.startActivity(original)
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, strings.getString(R.string.ui_no_file_viewer), Toast.LENGTH_SHORT).show()
                    }
                }) { Text(uiText(R.string.ui_open_original)) }
            }
            when (note.stage) {
                ProcessingStage.WAITING -> Text(uiText(R.string.ui_extracting_text_on_this_device))
                ProcessingStage.FAILED -> {
                    Text(uiText(R.string.ui_text_extraction_failed))
                    if (note.deletedAt == null) TextButton(onClick = { model.retryImport(id) }) { Text(uiText(R.string.ui_retry)) }
                }
                ProcessingStage.READY -> if (note.kind == CaptureKind.SCREENSHOT || note.kind == CaptureKind.DOCUMENT) {
                    SectionHeading(uiText(R.string.ui_extracted_text))
                    Text(note.extracted.ifBlank { uiText(R.string.ui_no_readable_text_found) })
                }
            }
            if (note.kind == CaptureKind.AUDIO) {
                if (note.extracted.isNotBlank()) {
                    SectionHeading(uiText(R.string.ui_transcript))
                    Text(note.extracted)
                }
                if (note.deletedAt == null && note.attachment != null && android.os.Build.VERSION.SDK_INT >= 31) {
                    TextButton(enabled = id !in transcribing, onClick = { chooseSpeech = true }) {
                        Text(if (id in transcribing) uiText(R.string.ui_transcribing) else uiText(R.string.ui_transcribe_on_this_device))
                    }
                }
                if (chooseSpeech) AlertDialog(
                    onDismissRequest = { chooseSpeech = false },
                    title = { Text(uiText(R.string.ui_transcribe_audio)) },
                    text = { Text(uiText(R.string.ui_choose_the_spoken_language_android_may_download_a_speech_model_au)) },
                    confirmButton = {
                        TextButton(onClick = { chooseSpeech = false; model.transcribe(id, java.util.Locale.US) }) { Text(uiText(R.string.ui_english)) }
                        TextButton(onClick = { chooseSpeech = false; model.transcribe(id, java.util.Locale.forLanguageTag("hi-IN")) }) { Text(uiText(R.string.ui_hindi)) }
                    },
                    dismissButton = { TextButton(onClick = { chooseSpeech = false }) { Text(uiText(R.string.ui_cancel)) } }
                )
            }
            val details = remember(note.body, note.extracted) {
                CaptureIntelligence.inspect(note.extracted.ifBlank { note.body }).details
            }
            if (details.isNotEmpty()) {
                SectionHeading(uiText(R.string.ui_found_in_the_source))
                Text(details.joinToString("\n"))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (note.deletedAt != null) {
                    Button(onClick = { model.restore(id) }) { Text(uiText(R.string.ui_restore)) }
                    TextButton(onClick = { confirm = true }) { Text(uiText(R.string.ui_delete_permanently)) }
                } else {
                    if (note.kind == CaptureKind.NOTE) Button(onClick = edit) { Text(uiText(R.string.ui_edit_note)) }
                    TextButton(onClick = newEvent) { Text(uiText(R.string.ui_draft_event)) }
                    FilledTonalButton(onClick = { editTags = true }) { Text(uiText(R.string.ui_edit_tags)) }
                    FilledTonalButton(onClick = { model.favorite(id) }) {
                        Text(if (note.favorite) uiText(R.string.ui_remove_favorite) else uiText(R.string.ui_favorite))
                    }
                    FilledTonalButton(onClick = { model.archive(id, !note.archived) }) {
                        Text(if (note.archived) uiText(R.string.ui_unarchive) else uiText(R.string.ui_archive))
                    }
                    TextButton(onClick = { model.trash(id, back) }, modifier = Modifier.testTag("trash-capture")) { Text("Move to Trash") }
                }
            }
            if (related.linked.isNotEmpty()) SectionHeading(uiText(R.string.ui_connected_memories))
            related.linked.forEach { record ->
                CaptureRow(record) { openCapture(record.id) }
                TextButton(onClick = { model.linkMemory(id, record.id, false) }) { Text(uiText(R.string.ui_remove_connection)) }
            }
            if (related.suggested.isNotEmpty()) SectionHeading(uiText(R.string.ui_related_suggestions))
            related.suggested.forEach { match ->
                CaptureRow(match.item) { openCapture(match.item.id) }
                Text(uiText(R.string.ui_relevance, match.confidence) +
                    if (match.deadlineDiffers) " · " + uiText(R.string.ui_deadline_conflict) else "")
                TextButton(onClick = { approveLink = match.item.id }) { Text(uiText(R.string.ui_review_connection)) }
            }
        }
        approveLink?.let { candidate ->
            AlertDialog(
                onDismissRequest = { approveLink = null },
                title = { Text(uiText(R.string.ui_connect_these_memories)) },
                text = { Text(uiText(R.string.ui_both_original_records_and_any_confirmed_deadlines_will_be_kept)) },
                confirmButton = { TextButton(onClick = {
                    model.linkMemory(id, candidate, true)
                    approveLink = null
                }) { Text(uiText(R.string.ui_connect)) } },
                dismissButton = { TextButton(onClick = { approveLink = null }) { Text(uiText(R.string.ui_cancel)) } }
            )
        }
        if (editTags) AlertDialog(
            onDismissRequest = { editTags = false },
            title = { Text(uiText(R.string.ui_tags)) },
            text = { Entry(tags, { if (it.length <= 420) tags = it }, uiText(R.string.ui_separate_tags_with_commas)) },
            confirmButton = { TextButton(onClick = { model.tags(id, tags); editTags = false }) { Text(uiText(R.string.ui_save_tags)) } },
            dismissButton = { TextButton(onClick = { editTags = false }) { Text(uiText(R.string.ui_cancel)) } }
        )
        if (confirm) AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(uiText(R.string.ui_permanently_delete_this_capture)) },
            text = { Text(uiText(R.string.ui_the_saved_note_will_be_removed_from_lifeos)) },
            confirmButton = { TextButton(onClick = { confirm = false; model.purge(id, back) }) { Text(uiText(R.string.ui_delete)) } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(uiText(R.string.ui_cancel)) } }
        )
    }
}

@Composable
fun TaskRoute(id: Long?, model: LifeViewModel, back: () -> Unit, openCapture: (Long) -> Unit) {
    if (id == null) TaskEditor(null, model, back, openCapture)
    else ObserveRecord(remember(id, model) { model.task(id) }, uiText(R.string.ui_task_unavailable)) {
        TaskEditor(it, model, back, openCapture)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskEditor(task: Task?, model: LifeViewModel, back: () -> Unit, openCapture: (Long) -> Unit) {
    val strings = uiResources()
    var title by rememberSaveable(task?.id) { mutableStateOf(task?.title.orEmpty()) }
    var details by rememberSaveable(task?.id) { mutableStateOf(task?.details.orEmpty()) }
    var date by rememberSaveable(task?.id) { mutableStateOf(task?.dueDay?.let { LocalDate.ofEpochDay(it).toString() }.orEmpty()) }
    var priority by rememberSaveable(task?.id) { mutableStateOf(task?.priority ?: Priority.NORMAL) }
    val invalidDate = runCatching { parseDueDay(date) }.isFailure
    var commitmentOpen by rememberSaveable { mutableStateOf(false) }
    EditorColumn {
        PageTitle(if (task == null) uiText(R.string.ui_new_task) else uiText(R.string.ui_task_details),
            task?.let {
                uiLabel(it.state.label) + (it.completedAt?.let { at -> " · ${displayInstant(at)}" } ?: "")
            } ?: uiText(R.string.ui_give_it_a_title_and_an_optional_due_date))
        Entry(title, { if (it.length <= 120) title = it }, uiText(R.string.ui_task_title), single = true)
        Entry(details, { if (it.length <= 5_000) details = it }, uiText(R.string.ui_details), minLines = 2)
        OutlinedTextField(date, { if (it.length <= 10) date = it }, Modifier.fillMaxWidth(),
            singleLine = true, isError = invalidDate, label = { Text(uiText(R.string.ui_due_date)) },
            supportingText = { Text(if (invalidDate) uiText(R.string.ui_enter_a_valid_date_as_yyyy_mm_dd) else uiText(R.string.ui_optional_yyyy_mm_dd)) })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { date = LocalDate.now().toString() }) { Text(uiText(R.string.ui_today)) }
            TextButton(onClick = { date = LocalDate.now().plusDays(1).toString() }) { Text(uiText(R.string.ui_tomorrow)) }
            if (date.isNotEmpty()) TextButton(onClick = { date = "" }) { Text("Clear date") }
        }
        Text(uiText(R.string.ui_priority), style = MaterialTheme.typography.titleMedium)
        ChoiceChips(Priority.entries, priority, { it.label }, { priority = it })
        Button(onClick = { model.saveTask(task?.id, title, details, date, priority, back) },
            enabled = title.isNotBlank() && !invalidDate) { Text(uiText(R.string.ui_save_task)) }
        if (task != null) {
            TextButton(onClick = { commitmentOpen = true }) {
                Text(task.commitment?.let { uiText(R.string.ui_commitment_kind, uiLabel(it.label)) } ?: uiText(R.string.ui_track_as_commitment))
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
                    Toast.makeText(context, strings.getString(R.string.ui_no_calendar), Toast.LENGTH_SHORT).show()
                }
            }) { Text(uiText(R.string.ui_review_in_calendar)) }
        }
        task?.sourceId?.let { TextButton(onClick = { openCapture(it) }) { Text(uiText(R.string.ui_view_original_capture)) } }
        if (task != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (task.state) {
                TaskState.SUGGESTED -> FilledTonalButton(
                    enabled = title.isNotBlank() && !invalidDate,
                    onClick = { model.confirmSuggestion(task.id, title, details, date, priority) }
                ) {
                    Text(uiText(R.string.ui_confirm_task))
                }
                TaskState.PENDING -> FilledTonalButton(onClick = { model.taskState(task.id, TaskState.IN_PROGRESS) }) {
                    Text(uiText(R.string.ui_start_task))
                }
                TaskState.COMPLETED, TaskState.DISMISSED -> FilledTonalButton(
                    onClick = { model.taskState(task.id, TaskState.PENDING) }) { Text(uiText(R.string.ui_reopen)) }
                TaskState.IN_PROGRESS -> Unit
            }
            if (task.state in OpenStates) FilledTonalButton(
                onClick = { model.taskState(task.id, TaskState.COMPLETED) }) { Text(uiText(R.string.ui_complete)) }
            if (task.state in OpenStates || task.state == TaskState.SUGGESTED) TextButton(
                onClick = { model.taskState(task.id, TaskState.DISMISSED) }) { Text(uiText(R.string.ui_dismiss)) }
        }
    }
    if (task != null && commitmentOpen) AlertDialog(
        onDismissRequest = { commitmentOpen = false },
        title = { Text(uiText(R.string.ui_commitment_category)) },
        text = {
            Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                CommitmentKind.entries.forEach { kind ->
                    TextButton(onClick = { model.markCommitment(task.id, kind); commitmentOpen = false }) {
                        Text(uiLabel(kind.label))
                    }
                }
                if (task.commitment != null) TextButton(onClick = {
                    model.markCommitment(task.id, null)
                    commitmentOpen = false
                }) { Text(uiText(R.string.ui_remove_commitment_category)) }
            }
        },
        confirmButton = { TextButton(onClick = { commitmentOpen = false }) { Text(uiText(R.string.ui_cancel)) } }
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
