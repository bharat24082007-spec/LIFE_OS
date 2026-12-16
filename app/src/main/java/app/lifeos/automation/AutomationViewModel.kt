package app.lifeos.automation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class AutomationViewModel @Inject constructor(private val engine: AutomationEngine) : ViewModel() {
    private val feedback = MutableStateFlow<String?>(null)
    val status = feedback.asStateFlow()
    val rules = engine.rules.catch { feedback.value = "Couldn’t load automation rules." }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val history = engine.history.catch { feedback.value = "Couldn’t load automation history." }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun create(rule: AutomationRule, saved: () -> Unit) = perform {
        engine.create(rule)
        saved()
    }
    fun enable(id: Long, enabled: Boolean) = perform { engine.enable(id, enabled) }
    fun delete(id: Long) = perform { engine.delete(id) }
    fun run(id: Long, text: String) = perform {
        engine.manual(id, text)
        feedback.value = "Manual event evaluated. Review execution history and suggested tasks."
    }
    fun resetStatus() { feedback.value = null }

    private fun perform(action: suspend () -> Unit) = viewModelScope.launch {
        feedback.value = null
        try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalArgumentException) {
            feedback.value = e.message ?: "Check the rule fields."
        } catch (_: Exception) {
            feedback.value = "Couldn’t update the automation."
        }
    }
}
