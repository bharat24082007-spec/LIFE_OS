package app.lifeos.planning

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.lifeos.data.Task
import app.lifeos.data.TaskState
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.map

enum class PlanningWindow(val label: String) {
    OVERDUE("Overdue"), TODAY("Today"), TOMORROW("Tomorrow"), WEEK_AHEAD("Next seven days"),
    LATER("Later"), UNSCHEDULED("No due date")
}

object Planning {
    fun rank(tasks: List<Task>, day: Long): List<Task> =
        tasks.filter { it.state in setOf(TaskState.PENDING, TaskState.IN_PROGRESS) }
            .sortedWith(compareBy<Task> { window(it.dueDay, day).ordinal }
                .thenByDescending { it.priority.ordinal }
                .thenBy { it.dueDay ?: Long.MAX_VALUE }.thenBy { it.createdAt }.thenBy { it.id })

    fun window(due: Long?, day: Long): PlanningWindow = when {
        due == null -> PlanningWindow.UNSCHEDULED
        due < day -> PlanningWindow.OVERDUE
        due == day -> PlanningWindow.TODAY
        due == day + 1 -> PlanningWindow.TOMORROW
        due <= day + 7 -> PlanningWindow.WEEK_AHEAD
        else -> PlanningWindow.LATER
    }
}

internal val Context.focusPrefs by preferencesDataStore("focus")

@Singleton
class FocusStore @Inject constructor(
    @param:ApplicationContext private val context: Context, private val clock: Clock
) {
    private val deadline = longPreferencesKey("endsAt")
    val endsAt = context.focusPrefs.data.map { it[deadline] }
    suspend fun start(minutes: Int) {
        require(minutes in 5..120)
        context.focusPrefs.edit { it[deadline] = clock.millis() + minutes * 60_000L }
    }
    suspend fun end() { context.focusPrefs.edit { it.remove(deadline) } }
}
