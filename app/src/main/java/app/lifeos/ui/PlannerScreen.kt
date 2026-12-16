package app.lifeos.ui

import app.lifeos.R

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
        item { PageTitle(uiText(R.string.ui_plan), uiText(R.string.ui_open_tasks_grouped_by_due_date_and_ordered_by_your_priority)) }
        item { TextButton(onClick = openFocus) { Text(uiText(R.string.ui_focus_session)) } }
        item { TextButton(onClick = openAutomations) { Text(uiText(R.string.ui_automations)) } }
        item { SectionHeading(uiText(R.string.ui_events), uiText(R.string.ui_new_event)) { openEvent(null) } }
        when (val loaded = events) {
            Load.Loading -> item { LoadingPanel() }
            Load.Error -> item { Text(uiText(R.string.ui_couldn_t_load_events)) }
            is Load.Data -> items(loaded.value, key = { "event-${it.id}" }) { event ->
                TextButton(onClick = { openEvent(event.id) }) {
                    Text("${event.title} · ${eventTime(event.start)}")
                }
            }
        }
        when (tasks) {
            Load.Loading -> item { LoadingPanel() }
            Load.Error -> item { EmptyPanel(uiText(R.string.ui_planner_unavailable), uiText(R.string.ui_reopen_lifeos_to_try_again)) }
            is Load.Data -> if (groups.isEmpty()) item { EmptyPanel(uiText(R.string.ui_no_open_tasks), uiText(R.string.ui_add_or_confirm_a_task_in_actions)) }
        }
        groups.forEach { (window, entries) ->
            item(key = window.name) { SectionHeading(uiLabel(window.label)) }
            items(entries, key = Task::id) { task -> TaskRow(task, { openTask(task.id) }) }
        }
    }
}

@Composable
fun FocusScreen(model: LifeViewModel) {
    val strings = uiResources()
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
        item { PageTitle(uiText(R.string.ui_focus), uiText(R.string.ui_choose_time_for_an_uninterrupted_work_session)) }
        if (left > 0) item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(String.format(Locale.getDefault(), "%02d:%02d", left / 60, left % 60), style = MaterialTheme.typography.displaySmall)
                Button(onClick = { model.endFocus() }) { Text(uiText(R.string.ui_end_session)) }
            }
        } else {
            if (deadline != null) item { Text(uiText(R.string.ui_session_ended)) }
            item { ChoiceChips(listOf(15, 25, 45, 60), minutes, { strings.getString(R.string.ui_minutes, it) }, { minutes = it }) }
            item { Button(onClick = { model.startFocus(minutes) }) { Text(uiText(R.string.ui_start_session)) } }
        }
    }
}
