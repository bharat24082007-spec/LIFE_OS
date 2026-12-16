package app.lifeos.automation

import androidx.lifecycle.ViewModel
import app.lifeos.R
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
class AutomationViewModel @Inject constructor(private val engine: AutomationEngine, private val location: LocationRules) : ViewModel() {
    private val feedback = MutableStateFlow<Int?>(null)
    val status = feedback.asStateFlow()
    val rules = engine.rules.catch { feedback.value = R.string.status_couldn_t_load_automation_rules }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val history = engine.history.catch { feedback.value = R.string.status_couldn_t_load_automation_history }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun create(rule: AutomationRule, saved: () -> Unit) = perform {
        engine.create(rule)
        saved()
    }
    fun enable(id: Long, enabled: Boolean) = perform {
        val rule = engine.rule(id) ?: return@perform
        if (rule.trigger.isLocation && enabled) {
            if (!location.allowed()) {
                feedback.value = R.string.status_allow_precise_location_all_the_time_in_android_settings_to_enable
                return@perform
            }
            location.register(rule)
        }
        engine.enable(id, enabled)
        if (rule.trigger.isLocation && !enabled) location.remove(id)
    }

    fun delete(id: Long) = perform {
        val locationRule = engine.rule(id)?.trigger?.isLocation == true
        engine.delete(id)
        if (locationRule) location.remove(id)
    }
    fun run(id: Long, text: String) = perform {
        engine.manual(id, text)
        feedback.value = R.string.status_manual_event_evaluated_review_execution_history_and_suggested_task
    }
    fun resetStatus() { feedback.value = null }

    private fun perform(action: suspend () -> Unit) = viewModelScope.launch {
        feedback.value = null
        try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (_: IllegalArgumentException) {
            feedback.value = R.string.status_check_the_rule_fields
        } catch (_: Exception) {
            feedback.value = R.string.status_couldn_t_update_the_automation
        }
    }
}
