package app.lifeos.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AiViewModel @Inject constructor(
    private val offline: LifeAi,
    private val remote: RemoteAi,
    private val settingsStore: ProviderSettingsStore,
    private val history: ConversationStore,
    private val nano: NanoRuntime
) : ViewModel() {
    private val current = MutableStateFlow<Long?>(null)
    private val configuration = MutableStateFlow(ProviderSettings())
    private val working = MutableStateFlow(false)
    private val approval = MutableStateFlow<RemoteDraft?>(null)
    private val partial = MutableStateFlow("")
    private val notice = MutableStateFlow<String?>(null)
    private val nanoAvailability = MutableStateFlow<NanoStatus?>(null)
    val nanoStatus = nanoAvailability.asStateFlow()
    private val discovered = MutableStateFlow<List<String>>(emptyList())
    private var generation: Job? = null
    private var lastQuestion: String? = null

    val selected = current.asStateFlow()
    val settings = configuration.asStateFlow()
    val busy = working.asStateFlow()
    val pending = approval.asStateFlow()
    val streaming = partial.asStateFlow()
    val status = notice.asStateFlow()
    val availableModels = discovered.asStateFlow()
    val conversations = history.conversations.catch { notice.value = "Couldn’t load conversations." }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val turns = current.flatMapLatest { id -> id?.let(history::turns) ?: flowOf(emptyList()) }
        .catch { notice.value = "Couldn’t load this conversation." }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init { refreshSettings() }

    fun refreshSettings() {
        viewModelScope.launch {
            try {
                configuration.value = settingsStore.get().settings
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice.value = "Saved provider settings are unavailable. Offline answers are available."
            }
        }
    }

    fun save(settings: ProviderSettings, key: String, clear: Boolean) {
        run("Couldn’t save the provider settings.") {
            configuration.value = settingsStore.save(settings, key, clear)
            discovered.value = emptyList()
            notice.value = "Provider settings saved."
        }
    }

    fun testConnection() = run("Couldn’t list models. Check the HTTPS address, credentials, and endpoint compatibility.") {
        if (configuration.value.kind == ProviderKind.NANO) {
            nanoAvailability.value = nano.status()
            notice.value = nanoAvailability.value?.label
        } else {
            discovered.value = remote.discover()
            notice.value = "Connected. Found ${discovered.value.size} models."
        }
    }

    fun downloadNano() = run("Android could not download Gemini Nano.") {
        nano.download()
        nanoAvailability.value = nano.status()
        notice.value = nanoAvailability.value?.label
    }

    fun select(id: Long?) {
        if (working.value || approval.value != null) return
        current.value = id
        lastQuestion = null
        notice.value = null
    }

    fun ask(input: String) {
        val question = input.trim().take(700).takeIf(String::isNotBlank) ?: return
        if (approval.value != null) return
        lastQuestion = question
        run("LifeAI couldn’t answer. You can retry the question.") {
            val draft = try {
                remote.prepare(question)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice.value = "The provider is unavailable. Used the offline assistant."
                null
            }
            if (draft == null) saveAnswer(question, offline.answer(question), offline.providerName)
            else approval.value = draft
        }
    }

    fun retry() { lastQuestion?.let(::ask) }
    fun cancelPreview() { approval.value = null }

    fun answerOffline() {
        val draft = approval.value ?: return
        approval.value = null
        run("The offline assistant couldn’t answer.") {
            saveAnswer(draft.question, offline.answer(draft.question), offline.providerName)
        }
    }

    fun approve() {
        val draft = approval.value ?: return
        approval.value = null
        run("LifeAI couldn’t answer. You can retry the question.") {
            if (!remote.isCurrent(draft)) {
                notice.value = "The provider changed. Ask again to review the new destination."
                return@run
            }
            val answer = try {
                remote.generate(draft) { partial.value = it }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice.value = "The selected provider couldn’t finish. Used the offline assistant."
                saveAnswer(draft.question, offline.answer(draft.question), offline.providerName)
                return@run
            }
            saveAnswer(draft.question, answer, draft.provider)
        }
    }

    fun stop() {
        approval.value = null
        generation?.cancel()
    }

    fun reset() {
        stop()
        configuration.value = ProviderSettings()
        discovered.value = emptyList()
        current.value = null
        lastQuestion = null
    }

    fun rename(title: String) {
        val id = current.value ?: return
        run("Couldn’t rename the conversation.") { history.rename(id, title) }
    }

    fun delete() {
        val id = current.value ?: return
        run("Couldn’t delete the conversation.") {
            history.delete(id)
            current.value = null
            lastQuestion = null
        }
    }

    private suspend fun saveAnswer(question: String, answer: AiResponse, provider: String) {
        current.value = history.append(current.value, question, answer, provider)
    }

    private fun run(error: String, action: suspend () -> Unit): Job? {
        if (!working.compareAndSet(false, true)) return null
        notice.value = null
        return viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice.value = error
            } finally {
                partial.value = ""
                working.value = false
            }
        }.also { generation = it }
    }
}
