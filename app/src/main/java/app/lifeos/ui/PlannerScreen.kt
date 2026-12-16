package app.lifeos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lifeos.data.Task
import app.lifeos.planning.Planning
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.delay

@Composable
fun PlannerScreen(model: LifeViewModel, openTask: (Long) -> Unit, openFocus: () -> Unit, openAutomations: () -> Unit, openEvent: (Long?) -> Unit) {
    val tasks by model.tasks.collectAsStateWithLifecycle()
    val events by model.eventList.collectAsStateWithLifecycle()
    val groups = (tasks as? Load.Data)?.value.orEmpty().let { records ->
        val day = LocalDate.now().toEpochDay()
        Planning.rank(records, day).groupBy { Planning.window(it.dueDay, day) }
    }
    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageTitle("Plan", "Open tasks, grouped by due date and ordered by your priority.") }
        item { TextButton(onClick = openFocus) { Text("Focus session") } }
        item { TextButton(onClick = openAutomations) { Text("Automations") } }
        item { SectionHeading("Events", "New event") { openEvent(null) } }
        when (val loaded = events) {
            Load.Loading -> item { LoadingPanel() }
            Load.Error -> item { Text("Couldn’t load events") }
            is Load.Data -> items(loaded.value, key = { "event-${it.id}" }) { event ->
                TextButton(onClick = { openEvent(event.id) }) {
                    Text("${event.title} · ${eventTime(event.start)}")
                }
            }
        }
        when (tasks) {
            Load.Loading -> item { LoadingPanel() }
            Load.Error -> item { EmptyPanel("Planner unavailable", "Reopen LifeOS to try again.") }
            is Load.Data -> if (groups.isEmpty()) item { EmptyPanel("No open tasks", "Add or confirm a task in Actions.") }
        }
        groups.forEach { (window, entries) ->
            item(key = window.name) { SectionHeading(window.label) }
            items(entries, key = Task::id) { task -> TaskRow(task, { openTask(task.id) }) }
        }
    }
}

@Composable
fun FocusScreen(model: LifeViewModel) {
    val deadline by model.focusEnd.collectAsStateWithLifecycle()
    var minutes by rememberSaveable { mutableIntStateOf(25) }
    val now by produceState(System.currentTimeMillis(), deadline) {
        if (deadline != null) {
            do {
                value = System.currentTimeMillis()
                delay(1_000)
            } while (value < (deadline ?: 0))
        }
    }
    val left = (deadline?.minus(now)?.coerceAtLeast(0) ?: 0) / 1_000
    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { PageTitle("Focus", "Choose time for an uninterrupted work session.") }
        if (left > 0) item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(String.format(Locale.getDefault(), "%02d:%02d", left / 60, left % 60), style = MaterialTheme.typography.displaySmall)
                Button(onClick = { model.endFocus() }) { Text("End session") }
            }
        } else {
            if (deadline != null) item { Text("Session ended") }
            item { ChoiceChips(listOf(15, 25, 45, 60), minutes, { "$it min" }, { minutes = it }) }
            item { Button(onClick = { model.startFocus(minutes) }) { Text("Start session") } }
        }
    }
}
