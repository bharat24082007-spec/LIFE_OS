package app.lifeos.ui

import android.net.Uri
import android.app.Application
import app.lifeos.R
import app.lifeos.planning.WidgetUpdates
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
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
        perform(message(R.string.status_couldn_t_check_the_schedule)) { done(events.conflicts(id, draft)) }
    fun saveEvent(id: Long?, draft: EventDraft, source: Long?, done: () -> Unit) =
        perform(message(R.string.status_couldn_t_save_the_event)) { events.save(id, draft, source); done() }
    fun deleteEvent(id: Long, done: () -> Unit) =
        perform(message(R.string.status_couldn_t_delete_the_event)) { events.delete(id); done() }

    val focusEnd = focus.endsAt.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun startFocus(minutes: Int) = perform(message(R.string.status_couldn_t_start_focus)) { focus.start(minutes) }
    fun endFocus() = perform(message(R.string.status_couldn_t_end_focus)) { focus.end() }

    val ocrLanguage = ocrSettings.language.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OcrLanguage.LATIN)
    fun ocrLanguage(option: OcrLanguage) = perform(message(R.string.status_couldn_t_update_the_ocr_language)) { ocrSettings.select(option) }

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
        viewModelScope.launch {
            database.automations().observeRules().map { AutomationSchedule.cadence(it) }.distinctUntilChanged()
                .catch { emit(0L) }.collect { automationSchedule.update(it) }
        }
        viewModelScope.launch {
            combine(repository.tasks, focus.endsAt) { tasks, ends -> tasks to ends }.distinctUntilChanged().collect {
                try { WidgetUpdates.refresh(application) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* Widgets can refresh again on their next update. */ }
            }
        }
        perform(message(R.string.status_couldn_t_apply_your_retention_settings)) {
            privacyStore.scheduleRetention()
            privacyStore.applyRetention()
        }
        perform(message(R.string.status_couldn_t_resume_pending_captures)) {
            portableBackup.recoverInterruptedRestore()
            imports.resumePending()
        }
        perform(message(R.string.status_some_original_attachments_could_not_be_upgraded)) { imports.migrateAttachments() }
        perform(message(R.string.status_couldn_t_restore_reminders)) { reminderScheduler.refreshAll() }
    }

    private val unlockState = MutableStateFlow(false)
    val unlocked = unlockState.asStateFlow()

    fun unlock() { unlockState.value = true }
    fun lock() { unlockState.value = false }

    fun finishOnboarding() = perform(message(R.string.status_couldn_t_finish_setup)) { privacyStore.finishOnboarding() }

    fun setLock(enabled: Boolean) = perform(message(R.string.status_couldn_t_update_app_lock)) {
        if (enabled) unlock()
        privacyStore.setLock(enabled)
    }
    fun retention(days: Int) = perform(message(R.string.status_couldn_t_update_retention)) { privacyStore.setRetention(days) }
    fun export(destination: Uri) = perform(message(R.string.status_export_couldn_t_finish)) {
        privacyStore.export(destination)
        noticeChannel.send(Notice(message(R.string.status_export_saved)))
    }
    private val restoreDraft = MutableStateFlow<RestoreDraft?>(null)
    val restoreCheck = restoreDraft.map { it?.preview }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val backupWorking = MutableStateFlow(false)
    val backupBusy = backupWorking.asStateFlow()

    fun saveBackup(uri: Uri, password: CharArray, attachments: Boolean) =
        backupOperation(message(R.string.status_couldn_t_write_the_backup_check_storage_space_and_backup_size), password) {
            portableBackup.write(uri, password, attachments)
            noticeChannel.send(Notice(message(R.string.status_encrypted_backup_saved)))
        }

    fun previewBackup(uri: Uri, password: CharArray) = backupOperation(message(R.string.status_couldn_t_verify_the_backup_check_the_password_and_file), password) {
        restoreDraft.value?.clear()
        restoreDraft.value = portableBackup.preview(uri, password)
    }

    fun restoreBackup(reminders: Boolean, settings: Boolean) = backupOperation(message(R.string.status_couldn_t_restore_this_backup)) {
        val draft = restoreDraft.value ?: return@backupOperation
        val result = portableBackup.restore(draft, reminders, settings)
        restoreDraft.value = null
        if (settings) briefScheduler.refresh()
        imports.resumePending()
        noticeChannel.send(Notice(message(R.string.status_restore_completed, result.captures, result.tasks, result.events, result.duplicates)))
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

    fun erase() = perform(message(R.string.status_couldn_t_delete_all_saved_data)) {
        privacyStore.deleteSavedData()
        bridgeClient.forget()
        noticeChannel.send(Notice(message(R.string.status_saved_data_deleted)))
    }

    fun notificationAccess() = notificationSettings.permitted()
    fun canPostNotifications() = reminderScheduler.permissionGranted()
    fun setAllowedPackage(pkg: String, enabled: Boolean) = perform(message(R.string.status_couldn_t_save_the_allowlist)) {
        notificationSettings.set(pkg, enabled)
    }
    fun reminder(id: Long) = database.reminders().observe(id)
    fun remind(id: Long, at: Long, repeat: Int) = perform(message(R.string.status_couldn_t_schedule_the_reminder)) {
        reminderScheduler.set(id, at, repeat)
        noticeChannel.send(Notice(message(R.string.status_reminder_scheduled)))
    }
    fun cancelReminder(id: Long) = perform(message(R.string.status_couldn_t_cancel_the_reminder)) { reminderScheduler.cancel(id) }
    fun briefingTime(slot: BriefSlot, time: Int) = perform(message(R.string.status_couldn_t_schedule_the_briefing)) {
        briefScheduler.set(slot, time)
    }

    fun import(batch: ImportBatch) = perform(message(R.string.status_couldn_t_import_the_shared_content)) {
        val report = imports.import(batch)
        val messages = buildList {
            if (report.added > 0) add(message(R.string.status_import_saved, report.added))
            if (report.duplicates > 0) add(message(R.string.status_import_existing, report.duplicates))
            if (report.rejected > 0) add(message(R.string.status_import_rejected, report.rejected))
        }
        noticeChannel.send(Notice(messages.joinToString(" · ").ifBlank { message(R.string.status_nothing_to_import) }))
    }

    fun searchInbox(query: String) = repository.searchCaptures(query, semantic = false)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun findCaptures(query: String) = display.map { it.neuralSearch }.distinctUntilChanged()
        .flatMapLatest { neural -> repository.searchCaptures(query, neural) }

    private val preparingEmbedding = MutableStateFlow(false)
    val embeddingBusy = preparingEmbedding.asStateFlow()
    fun setNeuralSearch(enabled: Boolean) {
        if (preparingEmbedding.value) return
        preparingEmbedding.value = true
        perform(message(R.string.status_couldn_t_update_on_device_embeddings)) {
            try {
                val ready = enabled && app.lifeos.memory.NeuralSearch.prepare()
                appearanceRepository.setNeuralSearch(ready)
                if (enabled && !ready) noticeChannel.send(Notice(message(R.string.status_embeddinggemma_is_unavailable_on_this_device)))
            } finally { preparingEmbedding.value = false }
        }
    }
    fun findTasks(query: String) = repository.searchTasks(query)
    fun tags(id: Long, tags: String) = perform(message(R.string.status_couldn_t_save_tags)) { repository.setTags(id, tags) }
    private val transcribingIds = MutableStateFlow<Set<Long>>(emptySet())
    val transcribing = transcribingIds.asStateFlow()

    fun transcribe(id: Long, locale: java.util.Locale) {
        if (id in transcribingIds.value) return
        transcribingIds.value += id
        perform(message(R.string.status_couldn_t_transcribe_this_recording_on_this_device)) {
            try {
                val item = repository.getCapture(id)
                if (item?.kind != app.lifeos.data.CaptureKind.AUDIO || item.deletedAt != null) return@perform
                val key = item.attachment ?: return@perform
                val text = app.lifeos.capture.AudioTranscription.read(application, original(key), locale)
                if (text == null) noticeChannel.send(Notice(message(R.string.status_no_transcript_check_device_support_language_model_and_audio)))
                else if (repository.getCapture(id)?.deletedAt == null) repository.finishImport(id, text)
            } finally {
                transcribingIds.value -= id
            }
        }
    }

    fun original(key: String): Uri = imports.fileUri(key)
    fun preparePhoto() = imports.preparePhoto()
    fun prepareVoice() = imports.prepareVoice()
    fun importVoice(key: String) = import(ImportBatch(files = listOf(imports.stagingUri(key)), origin = "Voice note", stagingKey = key))
    fun stagedPhoto(key: String) = imports.stagingUri(key)
    fun discardPhoto(key: String) { imports.file(key).delete() }
    fun retryImport(id: Long) = perform(message(R.string.status_couldn_t_retry_text_extraction)) {
        if (repository.retryImport(id)) imports.enqueue(id)
    }

    fun memoryConnections(id: Long) = repository.related(id)
    fun linkMemory(id: Long, related: Long, connect: Boolean) = perform(message(R.string.status_couldn_t_update_the_memory_link)) {
        repository.connect(id, related, connect)
    }
    fun markCommitment(id: Long, kind: CommitmentKind?) = perform(message(R.string.status_couldn_t_update_the_commitment)) {
        repository.markCommitment(id, kind)
    }

    fun capture(id: Long) = repository.capture(id)
    fun task(id: Long) = repository.task(id)

    fun saveNote(id: Long?, title: String, body: String, done: () -> Unit) = perform(message(R.string.status_couldn_t_save_the_note)) {
        repository.saveNote(id, title, body)
        done()
    }

    fun saveTask(id: Long?, title: String, details: String, date: String, priority: Priority, done: () -> Unit) =
        perform(message(R.string.status_couldn_t_save_the_task)) {
            repository.saveTask(id, title, details, date, priority)
            done()
        }

    fun favorite(id: Long) = perform(message(R.string.status_couldn_t_update_favorite)) { repository.toggleFavorite(id) }
    fun archive(id: Long, archived: Boolean) = perform(message(R.string.status_couldn_t_update_archive)) { repository.setArchived(id, archived) }
    fun restore(id: Long) = perform(message(R.string.status_couldn_t_restore_the_item)) { repository.restore(id) }
    fun purge(id: Long, done: () -> Unit) = perform(message(R.string.status_couldn_t_delete_the_item)) { repository.purge(id); done() }

    fun trash(id: Long, done: () -> Unit) = perform(message(R.string.status_couldn_t_move_the_item_to_trash)) {
        repository.trash(id)
        done()
        noticeChannel.send(Notice(message(R.string.status_moved_to_trash), id))
    }

    fun confirmSuggestion(id: Long, title: String, details: String, date: String, priority: Priority) =
        perform(message(R.string.status_couldn_t_confirm_the_task)) { repository.confirmSuggestion(id, title, details, date, priority) }

    fun taskState(id: Long, state: TaskState) = perform(message(R.string.status_couldn_t_update_the_task)) {
        repository.setState(id, state)
        if (state == TaskState.COMPLETED || state == TaskState.DISMISSED) reminderScheduler.cancel(id)
    }
    fun appearance(mode: Appearance) = perform(message(R.string.status_couldn_t_change_appearance)) { appearanceRepository.setAppearance(mode) }
    fun language(option: InterfaceLanguage) = perform(message(R.string.status_couldn_t_update_the_interface_language)) {
        appearanceRepository.setLanguage(option)
        app.lifeos.planning.WidgetUpdates.refresh(application)
    }
    fun resurfacing(enabled: Boolean) = perform(message(R.string.status_couldn_t_update_memory_resurfacing)) { appearanceRepository.setResurfacing(enabled) }
    fun dynamic(enabled: Boolean) = perform(message(R.string.status_couldn_t_change_appearance)) { appearanceRepository.setDynamic(enabled) }

    private fun message(id: Int, vararg args: Any): String =
        localizedResources(application, display.value.language).let { strings ->
            if (args.isEmpty()) strings.getString(id) else strings.getString(id, *args)
        }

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
