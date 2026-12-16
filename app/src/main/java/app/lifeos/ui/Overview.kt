package app.lifeos.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.automirrored.outlined.List
import app.lifeos.data.ProcessingStage
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.sp
import app.lifeos.data.CapturedItem
import app.lifeos.R
import app.lifeos.data.Priority
import app.lifeos.data.Task
import app.lifeos.data.TaskState
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.delay

internal val ScreenPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 102.dp)
internal val OpenStates = setOf(TaskState.PENDING, TaskState.IN_PROGRESS)

@Composable
fun TodayScreen(
    captures: Load<List<CapturedItem>>,
    tasks: Load<List<Task>>,
    events: List<app.lifeos.planning.LifeEvent>,
    resurface: Boolean,
    openCapture: (Long) -> Unit,
    openTask: (Long) -> Unit,
    actions: () -> Unit,
    inbox: () -> Unit,
    complete: (Long) -> Unit,
    briefing: () -> Unit,
    planner: () -> Unit
) {
    val time by produceState(ZonedDateTime.now()) {
        while (true) {
            delay(15_000)
            value = ZonedDateTime.now()
        }
    }
    val day = time.toLocalDate().toEpochDay()
    val openTasks = (tasks as? Load.Data)?.value.orEmpty().filter { it.state in OpenStates }
    val due = openTasks.filter { it.dueDay?.let { date -> date <= day } == true }
    val upcoming = openTasks.filter { it.dueDay?.let { date -> date > day } == true }
    val recent = (captures as? Load.Data)?.value.orEmpty().filter { it.deletedAt == null && !it.archived }

    val sourceIds = if (resurface) {
        val now = time.toInstant().toEpochMilli()
        val until = time.plusDays(7).toInstant().toEpochMilli()
        (openTasks.filter { task -> task.commitment != null || task.dueDay?.let { it <= day + 7 } == true }
            .mapNotNull { it.sourceId } + events.filter { it.end > now && it.start <= until }.mapNotNull { it.sourceId }).toSet()
    } else emptySet()
    val resurfaced = recent.filter { it.id in sourceIds }.take(3)

    LazyColumn(
        contentPadding = ScreenPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(time.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", uiLocale())), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
                Text(uiText(greeting(time.hour)), style = MaterialTheme.typography.displaySmall)
            }
        }
        item {
            val summary = when {
                tasks is Load.Error -> uiText(R.string.ui_your_task_list_is_unavailable)
                tasks !is Load.Data -> uiText(R.string.ui_loading_your_tasks)
                due.isEmpty() && upcoming.isEmpty() -> uiText(R.string.ui_nothing_on_your_schedule_today)
                due.isEmpty() -> uiText(R.string.ui_n_upcoming, upcoming.size)
                due.size == 1 -> uiText(R.string.ui_one_task_needs_your_attention)
                else -> uiResources().getQuantityString(R.plurals.ui_n_tasks_need_attention, due.size, due.size)
            }
            BriefingCard(summary, briefing)
        }
        item { SectionHeading(uiText(R.string.today_deadlines_label), uiText(R.string.ui_plan), planner) }
        when (tasks) {
            Load.Loading -> item { LoadingPanel() }
            Load.Error -> item { EmptyPanel(uiText(R.string.ui_tasks_couldn_t_load), uiText(R.string.ui_reopen_lifeos_to_try_again)) }
            is Load.Data -> if (due.isEmpty()) {
                item { EmptyPanel(uiText(R.string.ui_you_re_caught_up), uiText(R.string.ui_tasks_with_a_due_date_will_appear_here)) }
            } else items(due.take(3), key = { "due:${it.id}" }) { task ->
                TaskRow(task, { openTask(task.id) }, { complete(task.id) })
            }
        }
        if (upcoming.isNotEmpty()) {
            item { SectionHeading(uiText(R.string.ui_upcoming_deadlines)) }
            items(upcoming.take(3), key = { "future:${it.id}" }) { task ->
                TaskRow(task, { openTask(task.id) }, { complete(task.id) })
            }
        }
        val suggestions = (tasks as? Load.Data)?.value.orEmpty().filter { it.state == TaskState.SUGGESTED }
        if (suggestions.isNotEmpty()) {
            item { SectionHeading(uiText(R.string.ui_suggested_actions)) }
            items(suggestions.take(3), key = { "suggestion:${it.id}" }) { task ->
                TaskRow(task, { openTask(task.id) })
            }
        }
        if (resurfaced.isNotEmpty()) {
            item { SectionHeading(uiText(R.string.ui_memories_to_revisit)) }
            items(resurfaced, key = { "resurfaced:${it.id}" }) { item ->
                CaptureRow(item, { openCapture(item.id) })
            }
        }
        item { SectionHeading(uiText(R.string.recent_captures_label), uiText(R.string.nav_inbox), inbox) }
        when (captures) {
            Load.Loading -> item { LoadingPanel() }
            Load.Error -> item { EmptyPanel(uiText(R.string.ui_captures_couldn_t_load), uiText(R.string.ui_reopen_lifeos_to_try_again)) }
            is Load.Data -> if (recent.isEmpty()) {
                item { EmptyPanel(uiText(R.string.ui_your_inbox_is_clear), uiText(R.string.ui_capture_a_note_to_start_building_your_memory)) }
            } else items(recent.take(3), key = { "capture:${it.id}" }) { item ->
                CaptureRow(item, { openCapture(item.id) })
            }
        }
    }
}

internal fun greeting(hour: Int) = when (hour) {
    in 0..11 -> R.string.greeting_morning
    in 12..16 -> R.string.greeting_afternoon
    else -> R.string.greeting_evening
}

@Composable
private fun BriefingCard(summary: String, openTasks: () -> Unit) {
    val palette = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(25.dp), color = palette.primaryContainer, contentColor = palette.onPrimaryContainer) {
        Box(Modifier.fillMaxWidth()) {
            val ink = palette.onPrimaryContainer.copy(alpha = .19f)
            val dot = palette.onPrimaryContainer.copy(alpha = .5f)
            Canvas(Modifier.align(Alignment.CenterEnd).size(82.dp).padding(end = 18.dp)) {
                val center = Offset(size.width * .55f, size.height * .50f)
                drawCircle(ink, size.width * .44f, center, style = Stroke(1.dp.toPx()))
                drawCircle(ink, size.width * .31f, center, style = Stroke(1.dp.toPx()))
                drawCircle(ink, size.width * .17f, center, style = Stroke(1.dp.toPx()))
                drawCircle(dot, 3.dp.toPx(), center)
                drawCircle(dot, 3.dp.toPx(), Offset(center.x - size.width * .32f, center.y - size.width * .30f))
            }
            Column(Modifier.padding(start = 20.dp, end = 88.dp, top = 18.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(uiText(R.string.ui_day_at_a_glance), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Text(summary, style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = openTasks, contentPadding = PaddingValues(horizontal = 0.dp)) {
                    Text(uiText(R.string.open_brief_label))
                }
            }
        }
    }
}

@Composable
internal fun SectionHeading(title: String, action: String? = null, click: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        action?.let { TextButton(onClick = click) { Text(it) } }
    }
}

@Composable
internal fun EmptyPanel(title: String, details: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(19.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(details, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun LoadingPanel() {
    Box(Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(28.dp))
    }
}

@Composable
internal fun CaptureRow(item: CapturedItem, onClick: () -> Unit) {
    RecordCard(
        title = item.title,
        modifier = Modifier.testTag("capture-item-${item.id}"),
        metadata = listOf(uiLabel(item.kind.label), uiLabel(item.category.label), displayInstant(item.createdAt))
            .joinToString(" · ") + if (item.stage != ProcessingStage.READY) " · " + uiLabel(item.stage.label) else "",
        preview = item.extracted.ifBlank { item.body },
        icon = { Icon(Icons.AutoMirrored.Outlined.List, null, modifier = Modifier.size(20.dp)) },
        trailing = {
            if (item.favorite) Icon(Icons.Outlined.Favorite, uiText(R.string.ui_favorite), tint = MaterialTheme.colorScheme.primary)
        },
        onClick = onClick
    )
}

@Composable
internal fun RecordCard(
    title: String, metadata: String, preview: String, icon: @Composable () -> Unit,
    trailing: @Composable () -> Unit, onClick: () -> Unit, modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = CircleShape,
                contentColor = MaterialTheme.colorScheme.primary) {
                Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) { icon() }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (preview.isNotBlank()) Text(preview, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(metadata, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            trailing()
        }
    }
}

internal fun displayInstant(epoch: Long): String = Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

internal fun displayDay(day: Long): String = LocalDate.ofEpochDay(day)
    .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
