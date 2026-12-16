package app.lifeos.ui

import android.os.Build
import androidx.compose.foundation.horizontalScroll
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
    val results = captureResults(query, captures, model)
    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageTitle("Smart Inbox", "Capture and organize what you want to keep.") }
        item { SearchInput(query, { query = it }, "Search inbox") }
        item { ChoiceChips(InboxFilter.entries, filter, { it.label }, { filter = it }) }
        when (results) {
            Load.Loading -> item { LoadingPanel() }
            Load.Error -> item { EmptyPanel("Inbox couldn’t load", "Reopen LifeOS to try again.") }
            is Load.Data -> {
                val visible = results.value.filter(filter::matches)
                if (visible.isEmpty()) item {
                    if (query.isNotBlank()) EmptyPanel("No matches", "Try a different search.")
                    else EmptyPanel("Nothing here yet", when (filter) {
                        InboxFilter.ACTIVE -> "Tap Capture to save a note."
                        InboxFilter.FAVORITES -> "Favorite an item from its details."
                        InboxFilter.ARCHIVE -> "Archived captures will appear here."
                        InboxFilter.TRASH -> "Deleted captures will appear here until you restore or remove them."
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
    val hits = captureResults(query, captures, model)
    val taskResults = taskResults(query, tasks, model)
    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!searchOnly) item { PageTitle("Memory", "Find your notes and tasks in one place.") }
        item { SearchInput(query, { query = it }, "Search saved information") }
        if (hits is Load.Loading || taskResults is Load.Loading) item { LoadingPanel() }
        if (hits is Load.Error || taskResults is Load.Error) item {
            EmptyPanel("Some results couldn’t load", "Reopen LifeOS to try again.")
        }

        val saved = (hits as? Load.Data)?.value.orEmpty().filter { it.deletedAt == null }
        val matchedTasks = (taskResults as? Load.Data)?.value.orEmpty()
        val timeline = (saved.map { TimelineEntry(it.createdAt, capture = it) } +
            matchedTasks.map { TimelineEntry(it.createdAt, task = it) }).sortedByDescending { it.at }
        if (timeline.isEmpty() && hits is Load.Data && taskResults is Load.Data) item {
            if (query.isBlank()) EmptyPanel("Your memory is empty", "Notes and tasks will appear as you save them.")
            else EmptyPanel("No results", "Try searching for a phrase from a note or task.")
        }
        items(timeline, key = { if (it.capture != null) "capture:${it.capture.id}" else "task:${it.task?.id}" }) { entry ->
            entry.capture?.let { CaptureRow(it, { openCapture(it.id) }) }
            entry.task?.let { TaskRow(it, { openTask(it.id) }) }
        }
    }
}

private data class TimelineEntry(val at: Long, val capture: CapturedItem? = null, val task: Task? = null)

@Composable
private fun captureResults(query: String, captures: Load<List<CapturedItem>>, model: LifeViewModel): Load<List<CapturedItem>> {
    if (query.isBlank()) return captures
    val stream = remember(query, model) {
        model.findCaptures(query).map<List<CapturedItem>, Load<List<CapturedItem>>> { Load.Data(it) }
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
    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageTitle("Action Centre", "Manage what you need to do.") }
        item { ChoiceChips(TaskFilter.entries, filter, { it.label }, { filter = it }) }
        when (tasks) {
            Load.Loading -> item { LoadingPanel() }
            Load.Error -> item { EmptyPanel("Tasks couldn’t load", "Reopen LifeOS to try again.") }
            is Load.Data -> {
                val filtered = tasks.value.filter {
                    when (filter) {
                        TaskFilter.OPEN -> it.state in OpenStates || it.state == TaskState.SUGGESTED
                        TaskFilter.COMPLETED -> it.state == TaskState.COMPLETED
                        TaskFilter.DISMISSED -> it.state == TaskState.DISMISSED
                    }
                }
                if (filtered.isEmpty()) item {
                    EmptyPanel("No ${filter.label.lowercase()} tasks",
                        if (filter == TaskFilter.OPEN) "Create a task to get started." else "Tasks will appear here as you update them.")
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
        add(task.state.label)
        task.dueDay?.let { add(if (it < today && task.state in OpenStates) "Overdue · ${displayDay(it)}" else displayDay(it)) }
        if (task.priority != Priority.NORMAL) add(task.priority.label + " priority")
    }.joinToString(" · ")
    RecordCard(task.title, metadata, task.details,
        icon = { Icon(Icons.Outlined.Check, null) },
        trailing = {
            if (complete != null) IconButton(onClick = complete) {
                Icon(Icons.Outlined.Check, "Complete ${task.title}", tint = MaterialTheme.colorScheme.primary)
            }
        },
        onClick = open
    )
}

@Composable
fun SettingsScreen(display: DisplayPreferences, model: LifeViewModel, notifications: () -> Unit, brief: () -> Unit, privacy: () -> Unit) {
    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageTitle("Make it yours", "Appearance and local storage.") }
        item { SectionHeading("Appearance") }
        item { ChoiceChips(Appearance.entries, display.appearance, { it.label }, { model.appearance(it) }) }
        if (Build.VERSION.SDK_INT >= 31) item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Use device colors", modifier = Modifier.weight(1f))
                Switch(display.dynamic, { model.dynamic(it) })
            }
        }
        item { SectionHeading("Notifications & briefings") }
        item { androidx.compose.material3.TextButton(onClick = notifications) { Text("NotifyIQ and app allowlist") } }
        item { androidx.compose.material3.TextButton(onClick = brief) { Text("DayBrief schedule") } }
        item { SectionHeading("Privacy") }
        item { androidx.compose.material3.TextButton(onClick = privacy) { Text("Open Privacy Centre") } }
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
        options.forEach { option -> FilterChip(option == selected, { choose(option) }, { Text(label(option)) }) }
    }
}
