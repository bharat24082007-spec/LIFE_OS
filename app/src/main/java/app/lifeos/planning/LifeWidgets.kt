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
import app.lifeos.ui.savedUiResources
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private enum class WidgetKind(val heading: Int, val route: String, val action: Int) {
    TODAY(R.string.ui_today, "planner", R.string.ui_open_plan),
    CAPTURE(R.string.ui_quick_capture, "inbox", R.string.ui_open_inbox),
    BRIEF(R.string.ui_day_brief, "briefing", R.string.ui_open_briefing),
    FOCUS(R.string.ui_focus, "focus", R.string.ui_open_focus)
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
    val strings = savedUiResources(context)
    val body = runCatching {
        when (kind) {
            WidgetKind.CAPTURE -> strings.getString(R.string.ui_widget_capture)
            WidgetKind.FOCUS -> {
                val end = entry.focus().endsAt.first() ?: 0
                strings.getString(if (end > System.currentTimeMillis()) R.string.ui_focus_active else R.string.ui_focus_ready)
            }
            WidgetKind.TODAY, WidgetKind.BRIEF -> {
                val now = LocalDate.now().toEpochDay()
                val open = Planning.rank(entry.records().tasks.first(), now)
                val overdue = open.count { it.dueDay?.let { due -> due < now } == true }
                val due = open.count { it.dueDay == now }
                if (kind == WidgetKind.TODAY) {
                    val upcoming = open.count { it.dueDay?.let { day -> day in (now + 1)..(now + 7) } == true }
                    strings.getString(R.string.ui_widget_plan, due, overdue, upcoming)
                } else {
                    val commitments = open.count { it.commitment != null }
                    val zone = java.time.ZoneId.systemDefault()
                    val eventCount = entry.events().records.first().count {
                        java.time.Instant.ofEpochMilli(it.start).atZone(zone).toLocalDate().toEpochDay() == now
                    }
                    strings.getString(R.string.ui_widget_brief, due, eventCount, commitments)
                }
            }
        }
    }.getOrDefault(strings.getString(R.string.ui_widget_refresh))
    ids.forEach { id ->
        val view = RemoteViews(context.packageName, R.layout.life_widget).apply {
            setTextViewText(R.id.widget_heading, strings.getString(kind.heading))
            setTextViewText(R.id.widget_body, body)
            setTextViewText(R.id.widget_primary, strings.getString(kind.action))
            setOnClickPendingIntent(R.id.widget_primary, link(context, kind.route))
            if (kind == WidgetKind.CAPTURE) {
                setViewVisibility(R.id.widget_secondary, android.view.View.VISIBLE)
                setViewVisibility(R.id.widget_tertiary, android.view.View.VISIBLE)
                setViewVisibility(R.id.widget_quaternary, android.view.View.VISIBLE)
                setTextViewText(R.id.widget_secondary, strings.getString(R.string.ui_write_a_note))
                setTextViewText(R.id.widget_tertiary, strings.getString(R.string.ui_import_photo))
                setTextViewText(R.id.widget_quaternary, strings.getString(R.string.ui_new_task))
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
