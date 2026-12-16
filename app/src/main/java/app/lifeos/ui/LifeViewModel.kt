package app.lifeos.ui

import android.net.Uri
import android.app.Application
import app.lifeos.planning.WidgetUpdates
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import app.lifeos.privacy.PrivacyStore
import app.lifeos.privacy.PortableBackup
import app.lifeos.bridge.BridgeClient
import app.lifeos.privacy.RestoreDraft
import app.lifeos.privacy.PrivacyPreferences
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import app.lifeos.notify.BriefPreferences
import app.lifeos.notify.BriefSlot
import app.lifeos.notify.DayBriefScheduler
import app.lifeos.notify.NotificationSettings
import app.lifeos.notify.ReminderScheduler
import app.lifeos.data.LifeDatabase
import app.lifeos.capture.ImportBatch
import app.lifeos.capture.CommitmentKind
import app.lifeos.capture.OcrLanguage
import app.lifeos.capture.OcrSettings
import app.lifeos.planning.FocusStore
import app.lifeos.planning.EventStore
import app.lifeos.planning.EventDraft
import app.lifeos.planning.LifeEvent
import app.lifeos.automation.AutomationSchedule
import app.lifeos.capture.ImportManager
import androidx.lifecycle.viewModelScope
import app.lifeos.data.Appearance
import app.lifeos.data.AppearanceRepository
import app.lifeos.data.InterfaceLanguage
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
    private val ocrSettings: OcrSettings,
    private val focus: FocusStore,
    private val events: EventStore,
    private val automationSchedule: AutomationSchedule,
    private val application: Application,
    private val reminderScheduler: ReminderScheduler,
    private val notificationSettings: NotificationSettings,
    private val briefScheduler: DayBriefScheduler,
    private val database: LifeDatabase,
    private val privacyStore: PrivacyStore,
    private val portableBackup: PortableBackup,
    val bridgeClient: BridgeClient
) : ViewModel() {
    private val noticeChannel = Channel<Notice>(Channel.BUFFERED)
    val notices = noticeChannel.receiveAsFlow()
    private val routeChannel = Channel<String>(Channel.CONFLATED)
    val externalRoutes = routeChannel.receiveAsFlow()

    fun follow(uri: Uri) {
        if (uri.scheme != "lifeos") return
        if (uri.host == "briefing") routeChannel.trySend("briefing")
        if (uri.host == "widget") {
            val route = when (uri.lastPathSegment) {
                "note" -> "note/new"
                "task" -> "task/new"
                "photo" -> "widget-photo"
                "planner", "focus", "briefing", "inbox" -> uri.lastPathSegment
                else -> null
            }
            route?.let { routeChannel.trySend(it) }
        }
        if (uri.host == "reminder") uri.lastPathSegment?.toLongOrNull()?.takeIf { it > 0 }
            ?.let { routeChannel.trySend("task/$it") }
    }

    val captures = repository.captures.asLoad()
    val tasks = repository.tasks.asLoad()
    val display = appearanceRepository.preferences.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), DisplayPreferences()
    )

    val eventList = events.records.asLoad()
    fun event(id: Long) = events.entry(id)
    fun checkEvent(id: Long?, draft: EventDraft, done: (List<LifeEvent>) -> Unit) =
        perform("Couldn’t check the schedule.") { done(events.conflicts(id, draft)) }
    fun saveEvent(id: Long?, draft: EventDraft, source: Long?, done: () -> Unit) =
        perform("Couldn’t save the event.") { events.save(id, draft, source); done() }
    fun deleteEvent(id: Long, done: () -> Unit) =
        perform("Couldn’t delete the event.") { events.delete(id); done() }

    val focusEnd = focus.endsAt.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun startFocus(minutes: Int) = perform("Couldn’t start focus.") { focus.start(minutes) }
    fun endFocus() = perform("Couldn’t end focus.") { focus.end() }

    val ocrLanguage = ocrSettings.language.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OcrLanguage.LATIN)
    fun ocrLanguage(option: OcrLanguage) = perform("Couldn’t update the OCR language.") { ocrSettings.select(option) }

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
        automationSchedule.enqueue()
        viewModelScope.launch {
            combine(repository.tasks, focus.endsAt) { tasks, ends -> tasks to ends }.distinctUntilChanged().collect {
                try { WidgetUpdates.refresh(application) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* Widgets can refresh again on their next update. */ }
            }
        }
        perform("Couldn’t apply your retention settings.") {
            privacyStore.scheduleRetention()
            privacyStore.applyRetention()
        }
        perform("Couldn’t resume pending captures.") { imports.resumePending() }
        perform("Some original attachments could not be upgraded.") { imports.migrateAttachments() }
        perform("Couldn’t restore reminders.") { reminderScheduler.refreshAll() }
    }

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
    private val restoreDraft = MutableStateFlow<RestoreDraft?>(null)
    val restoreCheck = restoreDraft.map { it?.preview }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val backupWorking = MutableStateFlow(false)
    val backupBusy = backupWorking.asStateFlow()

    fun saveBackup(uri: Uri, password: CharArray, attachments: Boolean) =
        backupOperation("Couldn’t write the backup. Check storage space and backup size.", password) {
            portableBackup.write(uri, password, attachments)
            noticeChannel.send(Notice("Encrypted backup saved"))
        }

    fun previewBackup(uri: Uri, password: CharArray) = backupOperation("Couldn’t verify the backup. Check the password and file.", password) {
        restoreDraft.value?.clear()
        restoreDraft.value = portableBackup.preview(uri, password)
    }

    fun restoreBackup() = backupOperation("Couldn’t restore this backup.") {
        val draft = restoreDraft.value ?: return@backupOperation
        val result = portableBackup.restore(draft)
        restoreDraft.value = null
        noticeChannel.send(Notice("Restored ${result.captures} captures, ${result.tasks} tasks, and ${result.events} events · ${result.duplicates} skipped"))
    }

    fun discardRestore() {
        if (!backupWorking.value) {
            restoreDraft.value?.clear()
            restoreDraft.value = null
        }
    }

    private fun backupOperation(error: String, password: CharArray? = null, body: suspend () -> Unit) {
        if (!backupWorking.compareAndSet(false, true)) {
            password?.fill('\u0000')
            return
        }
        perform(error) {
            try { body() }
            finally {
                password?.fill('\u0000')
                backupWorking.value = false
            }
        }
    }

    fun erase() = perform("Couldn’t delete all saved data.") {
        privacyStore.deleteSavedData()
        bridgeClient.forget()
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
    fun preparePhoto() = imports.preparePhoto()
    fun prepareVoice() = imports.prepareVoice()
    fun importVoice(key: String) = import(ImportBatch(files = listOf(imports.stagingUri(key)), origin = "Voice note", stagingKey = key))
    fun stagedPhoto(key: String) = imports.stagingUri(key)
    fun discardPhoto(key: String) { imports.file(key).delete() }
    fun retryImport(id: Long) = perform("Couldn’t retry text extraction.") {
        if (repository.retryImport(id)) imports.enqueue(id)
    }

    fun memoryConnections(id: Long) = repository.related(id)
    fun linkMemory(id: Long, related: Long, connect: Boolean) = perform("Couldn’t update the memory link.") {
        repository.connect(id, related, connect)
    }
    fun markCommitment(id: Long, kind: CommitmentKind?) = perform("Couldn’t update the commitment.") {
        repository.markCommitment(id, kind)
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
    fun language(option: InterfaceLanguage) = perform("Couldn’t update the interface language.") {
        appearanceRepository.setLanguage(option)
    }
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
