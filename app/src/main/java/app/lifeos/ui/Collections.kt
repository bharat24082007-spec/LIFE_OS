package app.lifeos.ui

import android.os.Build
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import app.lifeos.data.Appearance
import app.lifeos.data.InterfaceLanguage
import app.lifeos.R
import app.lifeos.capture.CaptureCategory
import app.lifeos.capture.OcrLanguage
import app.lifeos.data.CaptureKind
import app.lifeos.memory.MemorySignals
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import java.time.Instant
import java.time.ZoneId
import app.lifeos.data.CapturedItem
import app.lifeos.data.DisplayPreferences
import app.lifeos.data.Priority
import app.lifeos.data.Task
import app.lifeos.data.TaskState
import java.time.LocalDate

private enum class InboxFilter(val label: String) {
    ACTIVE("All"), FAVORITES("Favorites"), ARCHIVE("Archive"), TRASH("Trash");
    fun matches(item: CapturedItem) = when (this) {
        ACTIVE -> item.deletedAt == null && !item.archived
        FAVORITES -> item.deletedAt == null && item.favorite
        ARCHIVE -> item.deletedAt == null && item.archived
        TRASH -> item.deletedAt != null
    }
}

@Composable
fun InboxScreen(captures: Load<List<CapturedItem>>, open: (Long) -> Unit, model: LifeViewModel) {
    var filter by rememberSaveable { mutableStateOf(InboxFilter.ACTIVE) }
    var query by rememberSaveable { mutableStateOf("") }
    val results = captureResults(query, captures, model, inbox = true)
    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageTitle(uiText(R.string.inbox_title), uiText(R.string.ui_capture_and_organize_what_you_want_to_keep)) }
        item { SearchInput(query, { query = it }, uiText(R.string.ui_search_inbox)) }
        item { ChoiceChips(InboxFilter.entries, filter, { it.label }, { filter = it }) }
        when (results) {
            Load.Loading -> item { LoadingPanel() }
            Load.Error -> item { EmptyPanel(uiText(R.string.ui_inbox_couldn_t_load), uiText(R.string.ui_reopen_lifeos_to_try_again)) }
            is Load.Data -> {
                val visible = results.value.filter(filter::matches)
                if (visible.isEmpty()) item {
                    if (query.isNotBlank()) EmptyPanel(uiText(R.string.ui_no_matches), uiText(R.string.ui_try_a_different_search))
                    else EmptyPanel(uiText(R.string.ui_nothing_here_yet), when (filter) {
                        InboxFilter.ACTIVE -> uiText(R.string.ui_tap_capture_to_save_a_note)
                        InboxFilter.FAVORITES -> uiText(R.string.ui_favorite_an_item_from_its_details)
                        InboxFilter.ARCHIVE -> uiText(R.string.ui_archived_captures_will_appear_here)
                        InboxFilter.TRASH -> uiText(R.string.ui_deleted_captures_will_appear_here_until_you_restore_or_remove_the)
                    })
                }
                items(visible, key = { it.id }) { CaptureRow(it, { open(it.id) }) }
            }
        }
    }
}

@Composable
fun MemoryScreen(
    captures: Load<List<CapturedItem>>, tasks: Load<List<Task>>,
    openCapture: (Long) -> Unit, openTask: (Long) -> Unit, model: LifeViewModel, searchOnly: Boolean = false
) {
    var query by rememberSaveable { mutableStateOf("") }
    var showFilters by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf(MemoryFilter.ALL) }
    var kind by rememberSaveable { mutableStateOf<CaptureKind?>(null) }
    var category by rememberSaveable { mutableStateOf<CaptureCategory?>(null) }
    var tag by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf("") }
    var recent by rememberSaveable { mutableStateOf(0) }
    val strings = uiResources()
    val threshold = if (recent > 0) LocalDate.now().minusDays((recent - 1).toLong()).atStartOfDay(ZoneId.systemDefault())
        .toInstant().toEpochMilli() else Long.MIN_VALUE
    val hits = captureResults(query, captures, model)
    val taskResults = taskResults(query, tasks, model)
    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!searchOnly) item { PageTitle(uiText(R.string.memory_title), uiText(R.string.ui_find_your_notes_and_tasks_in_one_place)) }
        item { SearchInput(query, { query = it }, uiText(R.string.ui_search_saved_information)) }
        item {
            TextButton(onClick = { showFilters = true }) { Text(uiText(R.string.ui_filters)) }
        }
        if (hits is Load.Loading || taskResults is Load.Loading) item { LoadingPanel() }
        if (hits is Load.Error || taskResults is Load.Error) item {
            EmptyPanel(uiText(R.string.ui_some_results_couldn_t_load), uiText(R.string.ui_reopen_lifeos_to_try_again))
        }

        val indexed = (hits as? Load.Data)?.value.orEmpty()
        val candidates = if (query.isNotBlank() && hits is Load.Data && indexed.isEmpty()) {
            (captures as? Load.Data)?.value.orEmpty().asSequence().take(500)
                .filter { MemorySignals.closeTitle(query, it.title) }.take(30).toList()
        } else indexed
        val saved = candidates.filter { item ->
            item.deletedAt == null && item.createdAt >= threshold && filter.accepts(item) &&
                (kind == null || kind == item.kind) && (category == null || category == item.category) &&
                (tag.isBlank() || item.tags.split(',').any { it.trim().equals(tag.trim(), true) }) &&
                (source.isBlank() || item.origin.contains(source.trim(), true))
        }
        val matchedTasks = if (filter == MemoryFilter.ALL && kind == null && category == null &&
            tag.isBlank() && source.isBlank()) (taskResults as? Load.Data)?.value.orEmpty()
                .filter { it.createdAt >= threshold } else emptyList()
        val results = saved.map { TimelineEntry(it.createdAt, capture = it) } +
            matchedTasks.map { TimelineEntry(it.createdAt, task = it) }
        if (results.isEmpty() && hits is Load.Data && taskResults is Load.Data) item {
            if (query.isBlank()) EmptyPanel(uiText(R.string.ui_your_memory_is_empty), uiText(R.string.ui_notes_and_tasks_will_appear_as_you_save_them))
            else EmptyPanel(uiText(R.string.ui_no_results), uiText(R.string.ui_try_searching_for_a_phrase_from_a_note_or_task))
        }
        val groups = if (query.isBlank()) results.sortedByDescending { it.at }
            .groupBy { Instant.ofEpochMilli(it.at).atZone(ZoneId.systemDefault()).toLocalDate() }
        else mapOf(null to results)
        groups.forEach { (day, entries) ->
            if (day != null) item(key = "day:$day") {
                Text(displayDay(day.toEpochDay()), style = MaterialTheme.typography.labelLarge)
            }
            items(entries, key = { if (it.capture != null) "capture:${it.capture.id}" else "task:${it.task?.id}" }) { entry ->
                entry.capture?.let { CaptureRow(it, { openCapture(it.id) }) }
                entry.task?.let { TaskRow(it, { openTask(it.id) }) }
            }
        }
    }
    if (showFilters) AlertDialog(
        onDismissRequest = { showFilters = false },
        title = { Text(uiText(R.string.ui_memory_filters)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ChoiceChips(MemoryFilter.entries, filter, { it.label }, { filter = it })
                ChoiceChips(listOf(0, 7, 30, 90), recent, { if (it == 0) strings.getString(R.string.ui_any_date) else strings.getQuantityString(R.plurals.ui_recent_days, it, it) }, { recent = it })
                ChoiceChips(listOf(null) + CaptureKind.entries, kind, { it?.label ?: strings.getString(R.string.ui_any_type) }, { kind = it })
                ChoiceChips(listOf(null) + CaptureCategory.entries, category, { it?.label ?: strings.getString(R.string.ui_any_category) }, { category = it })
                OutlinedTextField(tag, { tag = it.take(35) }, label = { Text(uiText(R.string.ui_exact_tag)) }, singleLine = true)
                OutlinedTextField(source, { source = it.take(100) }, label = { Text(uiText(R.string.ui_source_name)) }, singleLine = true)
            }
        },
        confirmButton = { TextButton(onClick = { showFilters = false }) { Text(uiText(R.string.ui_apply)) } },
        dismissButton = { TextButton(onClick = {
            filter = MemoryFilter.ALL; recent = 0; kind = null; category = null; source = ""; tag = ""
        }) { Text(uiText(R.string.ui_reset)) } }
    )
}

private enum class MemoryFilter(val label: String) {
    ALL("All"), FAVORITES("Favorites"), ARCHIVED("Archived");
    fun accepts(item: CapturedItem) = when (this) {
        ALL -> true
        FAVORITES -> item.favorite
        ARCHIVED -> item.archived
    }
}

private data class TimelineEntry(val at: Long, val capture: CapturedItem? = null, val task: Task? = null)

@Composable
private fun captureResults(query: String, captures: Load<List<CapturedItem>>, model: LifeViewModel, inbox: Boolean = false): Load<List<CapturedItem>> {
    if (query.isBlank()) return captures
    val stream = remember(query, model, inbox) {
        (if (inbox) model.searchInbox(query) else model.findCaptures(query)).map<List<CapturedItem>, Load<List<CapturedItem>>> { Load.Data(it) }
            .catch { emit(Load.Error) }
    }
    val results by stream.collectAsStateWithLifecycle(Load.Loading)
    return results
}

@Composable
private fun taskResults(query: String, tasks: Load<List<Task>>, model: LifeViewModel): Load<List<Task>> {
    if (query.isBlank()) return tasks
    val stream = remember(query, model) {
        model.findTasks(query).map<List<Task>, Load<List<Task>>> { Load.Data(it) }
            .catch { emit(Load.Error) }
    }
    val results by stream.collectAsStateWithLifecycle(Load.Loading)
    return results
}

private enum class TaskFilter(val label: String) { OPEN("Open"), COMPLETED("Completed"), DISMISSED("Dismissed") }

@Composable
fun ActionsScreen(tasks: Load<List<Task>>, open: (Long) -> Unit, state: (Long, TaskState) -> Unit) {
    var filter by rememberSaveable { mutableStateOf(TaskFilter.OPEN) }
    var commitments by rememberSaveable { mutableStateOf(false) }
    val strings = uiResources()
    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageTitle(uiText(R.string.actions_title), uiText(R.string.ui_manage_what_you_need_to_do)) }
        item {
            ChoiceChips(listOf(false, true), commitments, { strings.getString(if (it) R.string.ui_commitments else R.string.ui_all_actions) }, { commitments = it })
        }
        item { ChoiceChips(TaskFilter.entries, filter, { it.label }, { filter = it }) }
        when (tasks) {
            Load.Loading -> item { LoadingPanel() }
            Load.Error -> item { EmptyPanel(uiText(R.string.ui_tasks_couldn_t_load), uiText(R.string.ui_reopen_lifeos_to_try_again)) }
            is Load.Data -> {
                val filtered = tasks.value.filter { !commitments || it.commitment != null }.filter {
                    when (filter) {
                        TaskFilter.OPEN -> it.state in OpenStates || it.state == TaskState.SUGGESTED
                        TaskFilter.COMPLETED -> it.state == TaskState.COMPLETED
                        TaskFilter.DISMISSED -> it.state == TaskState.DISMISSED
                    }
                }
                if (filtered.isEmpty()) item {
                    EmptyPanel(uiText(when (filter) {
                        TaskFilter.OPEN -> R.string.ui_no_open_tasks
                        TaskFilter.COMPLETED -> R.string.ui_no_completed
                        TaskFilter.DISMISSED -> R.string.ui_no_dismissed
                    }),
                        if (filter == TaskFilter.OPEN) uiText(R.string.ui_create_a_task_to_get_started) else uiText(R.string.ui_tasks_will_appear_here_as_you_update_them))
                }
                items(filtered, key = { it.id }) { task ->
                    TaskRow(task, { open(task.id) }, if (task.state in OpenStates) {
                        { state(task.id, TaskState.COMPLETED) }
                    } else null)
                }
            }
        }
    }
}

@Composable
internal fun TaskRow(task: Task, open: () -> Unit, complete: (() -> Unit)? = null) {
    val today = LocalDate.now().toEpochDay()
    val metadata = buildList {
        add(uiLabel(task.state.label))
        task.commitment?.let { add(uiLabel(it.label)) }
        task.dueDay?.let { add(if (it < today && task.state in OpenStates) uiText(R.string.ui_overdue_on, displayDay(it)) else displayDay(it)) }
        if (task.priority != Priority.NORMAL) add(uiText(R.string.ui_task_priority, uiLabel(task.priority.label)))
    }.joinToString(" · ")
    RecordCard(task.title, metadata, task.details,
        icon = { Icon(Icons.Outlined.Check, null) },
        trailing = {
            if (complete != null) IconButton(onClick = complete) {
                Icon(Icons.Outlined.Check, uiText(R.string.ui_complete_task, task.title), tint = MaterialTheme.colorScheme.primary)
            }
        },
        onClick = open
    )
}

@Composable
fun SettingsScreen(display: DisplayPreferences, model: LifeViewModel, plan: () -> Unit, notifications: () -> Unit, brief: () -> Unit, privacy: () -> Unit, bridge: () -> Unit) {
    val ocr by model.ocrLanguage.collectAsStateWithLifecycle()
    val embeddingBusy by model.embeddingBusy.collectAsStateWithLifecycle()
    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageTitle(uiText(R.string.ui_make_it_yours), uiText(R.string.ui_appearance_and_local_storage)) }
        item { SectionHeading(uiText(R.string.ui_appearance)) }
        item { ChoiceChips(Appearance.entries, display.appearance, { it.label }, { model.appearance(it) }) }
        if (Build.VERSION.SDK_INT >= 31) item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text(uiText(R.string.ui_use_device_colors), modifier = Modifier.weight(1f))
                Switch(display.dynamic, { model.dynamic(it) })
            }
        }
        item { SectionHeading(uiText(R.string.language_title)) }
        item { ChoiceChips(InterfaceLanguage.entries, display.language, { it.label }, { model.language(it) }) }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text(uiText(R.string.ui_resurface_related_memories_on_today), modifier = Modifier.weight(1f))
                Switch(display.resurfacing, { model.resurfacing(it) })
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text(uiText(R.string.ui_neural_search), modifier = Modifier.weight(1f))
                Switch(display.neuralSearch, { model.setNeuralSearch(it) }, enabled = !embeddingBusy)
            }
            if (embeddingBusy) LoadingPanel()
        }
        item { SectionHeading(uiText(R.string.ui_screenshot_and_pdf_ocr)) }
        item { ChoiceChips(OcrLanguage.entries, ocr, { it.label }, { model.ocrLanguage(it) }) }
        item { TextButton(onClick = plan) { Text(uiText(R.string.ui_planner_focus_and_automations)) } }
        item { SectionHeading(uiText(R.string.ui_notifications_briefings)) }
        item { androidx.compose.material3.TextButton(onClick = notifications) { Text(uiText(R.string.ui_notifyiq_and_app_allowlist)) } }
        item { androidx.compose.material3.TextButton(onClick = brief) { Text(uiText(R.string.ui_daybrief_schedule)) } }
        item { TextButton(onClick = bridge) { Text(uiText(R.string.ui_windows_bridge)) } }
        item { SectionHeading(uiText(R.string.ui_privacy)) }
        item { androidx.compose.material3.TextButton(onClick = privacy) { Text(uiText(R.string.ui_open_privacy_centre)) } }
    }
}

@Composable
internal fun PageTitle(title: String, description: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 6.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun SearchInput(value: String, change: (String) -> Unit, hint: String) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth().testTag(hint), label = { Text(hint) }, singleLine = true,
        leadingIcon = { Icon(Icons.Outlined.Search, null) }, shape = MaterialTheme.shapes.large)
}

@Composable
internal fun <T> ChoiceChips(options: List<T>, selected: T, label: (T) -> String, choose: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option -> FilterChip(option == selected, { choose(option) }, { Text(uiLabel(label(option))) }) }
    }
}
