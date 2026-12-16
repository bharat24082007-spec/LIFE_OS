package app.lifeos.planning

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.core.net.toUri
import app.lifeos.MainActivity
import app.lifeos.R
import app.lifeos.data.LifeRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private enum class WidgetKind(val heading: String, val route: String, val action: String) {
    TODAY("Today", "planner", "Open plan"),
    CAPTURE("Quick capture", "inbox", "Open inbox"),
    BRIEF("DayBrief", "briefing", "Open briefing"),
    FOCUS("Focus", "focus", "Open focus")
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntry {
    fun records(): LifeRepository
    fun focus(): FocusStore
    fun events(): EventStore
}

abstract class LifeWidgetProvider : AppWidgetProvider() {
    internal abstract val mode: String

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { updateWidgets(context, manager, ids, WidgetKind.valueOf(mode)) }
            finally { pending.finish() }
        }
    }
}

class TodayWidget : LifeWidgetProvider() { override val mode = "TODAY" }
class CaptureWidget : LifeWidgetProvider() { override val mode = "CAPTURE" }
class BriefWidget : LifeWidgetProvider() { override val mode = "BRIEF" }
class FocusWidget : LifeWidgetProvider() { override val mode = "FOCUS" }

object WidgetUpdates {
    suspend fun refresh(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        mapOf(WidgetKind.TODAY to TodayWidget::class.java, WidgetKind.CAPTURE to CaptureWidget::class.java,
            WidgetKind.BRIEF to BriefWidget::class.java, WidgetKind.FOCUS to FocusWidget::class.java)
            .forEach { (kind, provider) ->
                val ids = manager.getAppWidgetIds(ComponentName(context, provider))
                if (ids.isNotEmpty()) updateWidgets(context, manager, ids, kind)
            }
    }
}

private suspend fun updateWidgets(context: Context, manager: AppWidgetManager, ids: IntArray, kind: WidgetKind) {
    val entry = EntryPointAccessors.fromApplication(context, WidgetEntry::class.java)
    val body = runCatching {
        when (kind) {
            WidgetKind.CAPTURE -> "Notes, screenshots and tasks"
            WidgetKind.FOCUS -> {
                val end = entry.focus().endsAt.first() ?: 0
                if (end > System.currentTimeMillis()) "Session in progress" else "Ready for a session"
            }
            WidgetKind.TODAY, WidgetKind.BRIEF -> {
                val now = LocalDate.now().toEpochDay()
                val open = Planning.rank(entry.records().tasks.first(), now)
                val overdue = open.count { it.dueDay?.let { due -> due < now } == true }
                val due = open.count { it.dueDay == now }
                if (kind == WidgetKind.TODAY) {
                    val upcoming = open.count { it.dueDay?.let { day -> day in (now + 1)..(now + 7) } == true }
                    "$due due today · $overdue overdue\n$upcoming due this week"
                } else {
                    val commitments = open.count { it.commitment != null }
                    val zone = java.time.ZoneId.systemDefault()
                    val eventCount = entry.events().records.first().count {
                        java.time.Instant.ofEpochMilli(it.start).atZone(zone).toLocalDate().toEpochDay() == now
                    }
                    "$due due today · $eventCount events\n$commitments open commitments"
                }
            }
        }
    }.getOrDefault("Open LifeOS to refresh")
    ids.forEach { id ->
        val view = RemoteViews(context.packageName, R.layout.life_widget).apply {
            setTextViewText(R.id.widget_heading, kind.heading)
            setTextViewText(R.id.widget_body, body)
            setTextViewText(R.id.widget_primary, kind.action)
            setOnClickPendingIntent(R.id.widget_primary, link(context, kind.route))
            if (kind == WidgetKind.CAPTURE) {
                setViewVisibility(R.id.widget_secondary, android.view.View.VISIBLE)
                setViewVisibility(R.id.widget_tertiary, android.view.View.VISIBLE)
                setViewVisibility(R.id.widget_quaternary, android.view.View.VISIBLE)
                setTextViewText(R.id.widget_secondary, "Write note")
                setTextViewText(R.id.widget_tertiary, "Import photo")
                setTextViewText(R.id.widget_quaternary, "New task")
                setOnClickPendingIntent(R.id.widget_secondary, link(context, "note"))
                setOnClickPendingIntent(R.id.widget_tertiary, link(context, "photo"))
                setOnClickPendingIntent(R.id.widget_quaternary, link(context, "task"))
            }
        }
        manager.updateAppWidget(id, view)
    }
}

private fun link(context: Context, route: String): PendingIntent = PendingIntent.getActivity(context, 0,
    Intent(context, MainActivity::class.java).setData("lifeos://widget/$route".toUri()),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
