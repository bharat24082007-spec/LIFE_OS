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
                tasks is Load.Error -> "Your task list is unavailable."
                tasks !is Load.Data -> "Loading your tasks…"
                due.isEmpty() && upcoming.isEmpty() -> "Nothing on your schedule today."
                due.isEmpty() -> "You’re clear for today. ${upcoming.size} upcoming."
                due.size == 1 -> "One task needs your attention."
                else -> "${due.size} tasks need your attention."
            }
            BriefingCard(summary, briefing)
        }
        item { SectionHeading(uiText(R.string.today_deadlines_label), "Plan", planner) }
        when (tasks) {
            Load.Loading -> item { LoadingPanel() }
            Load.Error -> item { EmptyPanel("Tasks couldn’t load", "Reopen LifeOS to try again.") }
            is Load.Data -> if (due.isEmpty()) {
                item { EmptyPanel("You’re caught up", "Tasks with a due date will appear here.") }
            } else items(due.take(3), key = { "due:${it.id}" }) { task ->
                TaskRow(task, { openTask(task.id) }, { complete(task.id) })
            }
        }
        if (upcoming.isNotEmpty()) {
            item { SectionHeading("Upcoming deadlines") }
            items(upcoming.take(3), key = { "future:${it.id}" }) { task ->
                TaskRow(task, { openTask(task.id) }, { complete(task.id) })
            }
        }
        val suggestions = (tasks as? Load.Data)?.value.orEmpty().filter { it.state == TaskState.SUGGESTED }
        if (suggestions.isNotEmpty()) {
            item { SectionHeading("Suggested actions") }
            items(suggestions.take(3), key = { "suggestion:${it.id}" }) { task ->
                TaskRow(task, { openTask(task.id) })
            }
        }
        item { SectionHeading(uiText(R.string.recent_captures_label), uiText(R.string.nav_inbox), inbox) }
        when (captures) {
            Load.Loading -> item { LoadingPanel() }
            Load.Error -> item { EmptyPanel("Captures couldn’t load", "Reopen LifeOS to try again.") }
            is Load.Data -> if (recent.isEmpty()) {
                item { EmptyPanel("Your inbox is clear", "Capture a note to start building your memory.") }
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
                Text("Day at a glance", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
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
        metadata = listOf(item.kind.label, item.category.label, displayInstant(item.createdAt))
            .joinToString(" · ") + if (item.stage != ProcessingStage.READY) " · ${item.stage.label}" else "",
        preview = item.extracted.ifBlank { item.body },
        icon = { Icon(Icons.AutoMirrored.Outlined.List, null, modifier = Modifier.size(20.dp)) },
        trailing = {
            if (item.favorite) Icon(Icons.Outlined.Favorite, "Favorite", tint = MaterialTheme.colorScheme.primary)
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
