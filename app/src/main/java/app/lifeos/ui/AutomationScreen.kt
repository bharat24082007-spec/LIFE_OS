package app.lifeos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lifeos.automation.AutomationRule
import app.lifeos.automation.AutomationViewModel
import app.lifeos.automation.RuleAction
import app.lifeos.automation.RuleEvent
import app.lifeos.automation.RuleMatch
import app.lifeos.automation.RuleTrigger

@Composable
fun AutomationScreen(model: AutomationViewModel) {
    val rules by model.rules.collectAsStateWithLifecycle()
    val history by model.history.collectAsStateWithLifecycle()
    val status by model.status.collectAsStateWithLifecycle()
    var add by rememberSaveable { mutableStateOf(false) }
    var test by rememberSaveable { mutableStateOf<Long?>(null) }
    var remove by rememberSaveable { mutableStateOf<Long?>(null) }
    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageTitle("AutoLife", "Turn matching events into suggestions or logged insights.") }
        item { Button(onClick = { model.resetStatus(); add = true }) { Text("Create rule") } }
        status?.let { item { Text(it) } }
        if (rules.isEmpty()) item {
            EmptyPanel("No automation rules", "Create a rule for a capture, task, or daily check.")
        }
        items(rules, key = { "rule-${it.id}" }) { rule ->
            Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(rule.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Switch(rule.enabled, { model.enable(rule.id, it) })
                }
                Text("${rule.trigger.label} · ${rule.action.label}")
                if (rule.keyword.isNotBlank()) Text("Contains “${rule.keyword}”")
                if (rule.source.isNotBlank()) Text("Source includes ${rule.source}")
                Row {
                    TextButton(onClick = { test = rule.id }) { Text(if (rule.trigger == RuleTrigger.MANUAL) "Test or run" else "Test rule") }
                    TextButton(onClick = { remove = rule.id }) { Text("Delete") }
                }
            }
        }
        if (history.isNotEmpty()) item { SectionHeading("Execution history") }
        items(history, key = { "run-${it.id}" }) { run ->
            EmptyPanel(run.summary, displayInstant(run.createdAt))
        }
    }
    if (add) RuleEditor(status, { add = false }) { rule -> model.create(rule) { add = false } }
    val sampleRule = rules.firstOrNull { it.id == test }
    if (sampleRule != null) RuleTest(sampleRule, { test = null }) { sample ->
        model.run(sampleRule.id, sample)
        test = null
    }
    remove?.let { id ->
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text("Delete this rule and its history?") },
            confirmButton = { TextButton(onClick = { model.delete(id); remove = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun RuleEditor(status: String?, close: () -> Unit, save: (AutomationRule) -> Unit) {
    var title by rememberSaveable { mutableStateOf("") }
    var keyword by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf("") }
    var trigger by rememberSaveable { mutableStateOf(RuleTrigger.CAPTURE) }
    var action by rememberSaveable { mutableStateOf(RuleAction.SUGGEST_TASK) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("New automation") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it.take(90) }, label = { Text("Rule name") })
                Text("Trigger")
                ChoiceChips(RuleTrigger.entries, trigger, { it.label }, { trigger = it })
                OutlinedTextField(keyword, { keyword = it.take(100) }, label = { Text("Required keyword") })
                if (trigger in setOf(RuleTrigger.CAPTURE, RuleTrigger.NOTIFICATION)) OutlinedTextField(
                    source, { source = it.take(100) }, label = { Text("Source name (optional)") })
                Text("Action")
                ChoiceChips(RuleAction.entries, action, { it.label }, { action = it })
                status?.let { Text(it) }
            }
        },
        confirmButton = { TextButton(enabled = title.isNotBlank(), onClick = {
            val scoped = if (trigger in setOf(RuleTrigger.CAPTURE, RuleTrigger.NOTIFICATION)) source else ""
            save(AutomationRule(title = title, trigger = trigger, keyword = keyword, source = scoped, action = action))
        }) { Text("Save rule") } },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } }
    )
}

@Composable
private fun RuleTest(rule: AutomationRule, close: () -> Unit, run: (String) -> Unit) {
    var sample by rememberSaveable(rule.id) { mutableStateOf("") }
    var source by rememberSaveable(rule.id) { mutableStateOf("") }
    val matches = RuleMatch.matches(rule, RuleEvent(rule.trigger, "preview", sample, source = source))
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Test ${rule.title}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(sample, { sample = it.take(600) }, label = { Text("Sample event text") })
                if (rule.source.isNotBlank()) OutlinedTextField(source, { source = it.take(100) },
                    label = { Text("Sample source") })
                if (sample.isNotBlank()) Text(if (matches) "Matches · ${rule.action.label}" else "Doesn’t match")
            }
        },
        confirmButton = {
            if (rule.trigger == RuleTrigger.MANUAL) TextButton(onClick = { run(sample) }, enabled = matches && sample.isNotBlank()) {
                Text("Run rule")
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("Close") } }
    )
}
