package app.lifeos.ui

import android.net.Uri
import app.lifeos.privacy.PrivacyStore
import app.lifeos.privacy.PrivacyPreferences
import androidx.lifecycle.ViewModel
import app.lifeos.ai.LifeAi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import app.lifeos.notify.BriefPreferences
import app.lifeos.notify.BriefSlot
import app.lifeos.notify.DayBriefScheduler
import app.lifeos.notify.NotificationSettings
import app.lifeos.notify.ReminderScheduler
import app.lifeos.data.LifeDatabase
import app.lifeos.capture.ImportBatch
import app.lifeos.capture.ImportManager
import androidx.lifecycle.viewModelScope
import app.lifeos.data.Appearance
import app.lifeos.data.AppearanceRepository
import app.lifeos.data.DisplayPreferences
import app.lifeos.data.LifeRepository
import app.lifeos.data.Priority
import app.lifeos.data.TaskState
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data object Error : Load<Nothing>
    data class Data<T>(val value: T) : Load<T>
}

data class Notice(val text: String, val undoId: Long? = null)

@HiltViewModel
class LifeViewModel @Inject constructor(
    private val repository: LifeRepository,
    private val appearanceRepository: AppearanceRepository,
    private val imports: ImportManager,
    private val reminderScheduler: ReminderScheduler,
    private val notificationSettings: NotificationSettings,
    private val briefScheduler: DayBriefScheduler,
    private val database: LifeDatabase,
    private val lifeAi: LifeAi,
    private val privacyStore: PrivacyStore
) : ViewModel() {
    private val noticeChannel = Channel<Notice>(Channel.BUFFERED)
    val notices = noticeChannel.receiveAsFlow()
    private val routeChannel = Channel<String>(Channel.CONFLATED)
    val externalRoutes = routeChannel.receiveAsFlow()

    fun follow(uri: Uri) {
        if (uri.scheme != "lifeos") return
        if (uri.host == "briefing") routeChannel.trySend("briefing")
        if (uri.host == "reminder") uri.lastPathSegment?.toLongOrNull()?.takeIf { it > 0 }
            ?.let { routeChannel.trySend("task/$it") }
    }

    val captures = repository.captures.asLoad()
    val tasks = repository.tasks.asLoad()
    val display = appearanceRepository.preferences.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), DisplayPreferences()
    )

    val allowedPackages = notificationSettings.allowed.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet()
    )
    val briefPreferences = briefScheduler.preferences.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), BriefPreferences()
    )

    val privacy = privacyStore.preferences.map<PrivacyPreferences, PrivacyPreferences?> { it }
        .catch { emit(PrivacyPreferences(lock = true, onboarded = true)) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        perform("Couldn’t apply your retention settings.") {
            privacyStore.scheduleRetention()
            privacyStore.applyRetention()
        }
        perform("Couldn’t resume pending captures.") { imports.resumePending() }
        perform("Couldn’t restore reminders.") { reminderScheduler.refreshAll() }
    }

    private val turns = MutableStateFlow<List<ConversationTurn>>(emptyList())
    private val answeringState = MutableStateFlow(false)
    val conversation = turns.asStateFlow()
    val answering = answeringState.asStateFlow()

    fun ask(question: String) {
        if (!answeringState.compareAndSet(false, true)) return
        perform("LifeAI couldn’t answer. Try again.") {
            try {
                val answer = lifeAi.answer(question)
                turns.value = (turns.value + ConversationTurn(question, answer)).takeLast(30)
            } finally {
                answeringState.value = false
            }
        }
    }

    fun clearConversation() { turns.value = emptyList() }

    private val unlockState = MutableStateFlow(false)
    val unlocked = unlockState.asStateFlow()

    fun unlock() { unlockState.value = true }
    fun lock() { unlockState.value = false }

    fun finishOnboarding() = perform("Couldn’t finish setup.") { privacyStore.finishOnboarding() }

    fun setLock(enabled: Boolean) = perform("Couldn’t update app lock.") {
        if (enabled) unlock()
        privacyStore.setLock(enabled)
    }
    fun retention(days: Int) = perform("Couldn’t update retention.") { privacyStore.setRetention(days) }
    fun export(destination: Uri) = perform("Export couldn’t finish.") {
        privacyStore.export(destination)
        noticeChannel.send(Notice("Export saved"))
    }
    fun erase() = perform("Couldn’t delete all saved data.") {
        privacyStore.deleteSavedData()
        clearConversation()
        noticeChannel.send(Notice("Saved data deleted"))
    }

    fun notificationAccess() = notificationSettings.permitted()
    fun canPostNotifications() = reminderScheduler.permissionGranted()
    fun setAllowedPackage(pkg: String, enabled: Boolean) = perform("Couldn’t save the allowlist.") {
        notificationSettings.set(pkg, enabled)
    }
    fun reminder(id: Long) = database.reminders().observe(id)
    fun remind(id: Long, at: Long, repeat: Int) = perform("Couldn’t schedule the reminder.") {
        reminderScheduler.set(id, at, repeat)
        noticeChannel.send(Notice("Reminder scheduled"))
    }
    fun cancelReminder(id: Long) = perform("Couldn’t cancel the reminder.") { reminderScheduler.cancel(id) }
    fun briefingTime(slot: BriefSlot, time: Int) = perform("Couldn’t schedule the briefing.") {
        briefScheduler.set(slot, time)
    }

    fun import(batch: ImportBatch) = perform("Couldn’t import the shared content.") {
        val report = imports.import(batch)
        val messages = buildList {
            if (report.added > 0) add("Saved ${report.added}")
            if (report.duplicates > 0) add("${report.duplicates} already saved")
            if (report.rejected > 0) add("${report.rejected} unsupported or unreadable")
        }
        noticeChannel.send(Notice(messages.joinToString(" · ").ifBlank { "Nothing to import" }))
    }

    fun findCaptures(query: String) = repository.searchCaptures(query)
    fun findTasks(query: String) = repository.searchTasks(query)
    fun tags(id: Long, tags: String) = perform("Couldn’t save tags.") { repository.setTags(id, tags) }
    fun original(key: String): Uri = imports.fileUri(key)
    fun retryImport(id: Long) = perform("Couldn’t retry text extraction.") {
        if (repository.retryImport(id)) imports.enqueue(id)
    }

    fun capture(id: Long) = repository.capture(id)
    fun task(id: Long) = repository.task(id)

    fun saveNote(id: Long?, title: String, body: String, done: () -> Unit) = perform("Couldn’t save the note.") {
        repository.saveNote(id, title, body)
        done()
    }

    fun saveTask(id: Long?, title: String, details: String, date: String, priority: Priority, done: () -> Unit) =
        perform("Couldn’t save the task.") {
            repository.saveTask(id, title, details, date, priority)
            done()
        }

    fun favorite(id: Long) = perform("Couldn’t update favorite.") { repository.toggleFavorite(id) }
    fun archive(id: Long, archived: Boolean) = perform("Couldn’t update archive.") { repository.setArchived(id, archived) }
    fun restore(id: Long) = perform("Couldn’t restore the item.") { repository.restore(id) }
    fun purge(id: Long, done: () -> Unit) = perform("Couldn’t delete the item.") { repository.purge(id); done() }

    fun trash(id: Long, done: () -> Unit) = perform("Couldn’t move the item to Trash.") {
        repository.trash(id)
        done()
        noticeChannel.send(Notice("Moved to Trash", id))
    }

    fun confirmSuggestion(id: Long, title: String, details: String, date: String, priority: Priority) =
        perform("Couldn’t confirm the task.") { repository.confirmSuggestion(id, title, details, date, priority) }

    fun taskState(id: Long, state: TaskState) = perform("Couldn’t update the task.") {
        repository.setState(id, state)
        if (state == TaskState.COMPLETED || state == TaskState.DISMISSED) reminderScheduler.cancel(id)
    }
    fun appearance(mode: Appearance) = perform("Couldn’t change appearance.") { appearanceRepository.setAppearance(mode) }
    fun dynamic(enabled: Boolean) = perform("Couldn’t change appearance.") { appearanceRepository.setDynamic(enabled) }

    private fun perform(error: String, operation: suspend () -> Unit) = viewModelScope.launch {
        try {
            operation()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            noticeChannel.send(Notice(error))
        }
    }

    private fun <T> kotlinx.coroutines.flow.Flow<T>.asLoad() =
        map<T, Load<T>> { Load.Data(it) }
            .catch { emit(Load.Error) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Load.Loading)
}
