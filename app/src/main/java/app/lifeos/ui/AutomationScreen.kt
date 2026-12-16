package app.lifeos.ui

import app.lifeos.R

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
import app.lifeos.automation.LocationZone
import app.lifeos.automation.RuleSchedule
import app.lifeos.automation.isLocation
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri

@Composable
fun AutomationScreen(model: AutomationViewModel) {
    val rules by model.rules.collectAsStateWithLifecycle()
    val history by model.history.collectAsStateWithLifecycle()
    val status by model.status.collectAsStateWithLifecycle()
    var add by rememberSaveable { mutableStateOf(false) }
    var test by rememberSaveable { mutableStateOf<Long?>(null) }
    var remove by rememberSaveable { mutableStateOf<Long?>(null) }
    val context = LocalContext.current
    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageTitle("AutoLife", uiText(R.string.ui_turn_matching_events_into_suggestions_or_logged_insights)) }
        item { Button(onClick = { model.resetStatus(); add = true }) { Text(uiText(R.string.ui_create_rule)) } }
        if (rules.any { it.trigger.isLocation }) item {
            TextButton(onClick = {
                locationPermission.launch(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION,
                    android.Manifest.permission.ACCESS_FINE_LOCATION))
            }) { Text(uiText(R.string.ui_allow_precise_location)) }
            TextButton(onClick = {
                context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    "package:${context.packageName}".toUri()))
            }) { Text(uiText(R.string.ui_manage_background_location_in_android)) }
        }
        status?.let { item { Text(uiText(it)) } }
        if (rules.isEmpty()) item {
            EmptyPanel(uiText(R.string.ui_no_automation_rules), uiText(R.string.ui_create_a_rule_for_a_capture_task_or_daily_check))
        }
        items(rules, key = { "rule-${it.id}" }) { rule ->
            Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(rule.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Switch(rule.enabled, { model.enable(rule.id, it) })
                }
                Text(uiLabel(rule.trigger.label) + " · " + uiLabel(rule.action.label))
                if (rule.keyword.isNotBlank()) Text(uiText(R.string.ui_contains_keyword, rule.keyword))
                if (rule.source.isNotBlank()) Text(uiText(R.string.ui_source_includes, rule.source))
                Row {
                    if (!rule.trigger.isLocation && rule.trigger !in setOf(RuleTrigger.BATTERY, RuleTrigger.CHARGING)) TextButton(onClick = { test = rule.id }) { Text(if (rule.trigger == RuleTrigger.MANUAL) uiText(R.string.ui_test_or_run) else uiText(R.string.ui_test_rule)) }
                    TextButton(onClick = { remove = rule.id }) { Text(uiText(R.string.ui_delete)) }
                }
            }
        }
        if (history.isNotEmpty()) item { SectionHeading(uiText(R.string.ui_execution_history)) }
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
            title = { Text(uiText(R.string.ui_delete_this_rule_and_its_history)) },
            confirmButton = { TextButton(onClick = { model.delete(id); remove = null }) { Text(uiText(R.string.ui_delete)) } },
            dismissButton = { TextButton(onClick = { remove = null }) { Text(uiText(R.string.ui_cancel)) } }
        )
    }
}

@Composable
private fun RuleEditor(status: Int?, close: () -> Unit, save: (AutomationRule) -> Unit) {
    var title by rememberSaveable { mutableStateOf("") }
    var keyword by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf("") }
    var trigger by rememberSaveable { mutableStateOf(RuleTrigger.CAPTURE) }
    var action by rememberSaveable { mutableStateOf(RuleAction.SUGGEST_TASK) }
    var zone by rememberSaveable { mutableStateOf("") }
    var schedule by rememberSaveable { mutableStateOf("") }
    var battery by rememberSaveable { mutableStateOf("20") }
    val useKeyword = !trigger.isLocation && trigger !in setOf(RuleTrigger.BATTERY, RuleTrigger.CHARGING)
    AlertDialog(
        onDismissRequest = close,
        title = { Text(uiText(R.string.ui_new_automation)) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it.take(90) }, label = { Text(uiText(R.string.ui_rule_name)) })
                Text(uiText(R.string.ui_trigger))
                ChoiceChips(RuleTrigger.entries, trigger, { it.label }, { trigger = it })
                if (trigger.isLocation) {
                    OutlinedTextField(zone, { zone = it.take(80) }, label = { Text(uiText(R.string.ui_latitude_longitude_radius_in_metres)) })
                    Text(uiText(R.string.ui_enter_coordinates_with_decimal_points_and_a_radius_from_100_to_10))
                } else if (useKeyword) OutlinedTextField(keyword, { keyword = it.take(100) }, label = { Text(uiText(R.string.ui_required_keyword)) })
                if (trigger in setOf(RuleTrigger.CAPTURE, RuleTrigger.NOTIFICATION)) OutlinedTextField(
                    source, { source = it.take(100) }, label = { Text(uiText(R.string.ui_source_name_optional)) })
                if (trigger == RuleTrigger.BATTERY) OutlinedTextField(battery, { battery = it.take(2) },
                    label = { Text(uiText(R.string.ui_battery_threshold)) })
                OutlinedTextField(schedule, { schedule = it.take(45) },
                    label = { Text(uiText(R.string.ui_rule_schedule)) })
                if (schedule.isNotEmpty()) Text(uiText(R.string.ui_rule_schedule_format))
                Text(uiText(R.string.ui_action))
                ChoiceChips(RuleAction.entries, action, { it.label }, { action = it })
                status?.let { Text(uiText(it)) }
            }
        },
        confirmButton = { TextButton(enabled = title.isNotBlank() && (!trigger.isLocation || LocationZone.parse(zone) != null) &&
            (schedule.isBlank() || RuleSchedule.parse(schedule) != null) &&
            (trigger != RuleTrigger.BATTERY || (battery.toIntOrNull() ?: 0) in 1..99), onClick = {
            val scoped = if (trigger in setOf(RuleTrigger.CAPTURE, RuleTrigger.NOTIFICATION)) source else ""
            save(AutomationRule(title = title, trigger = trigger, keyword = if (useKeyword) keyword else "",
                source = scoped, action = action, enabled = !trigger.isLocation, locationSpec = if (trigger.isLocation) zone else "",
                schedule = schedule.trim(), batteryThreshold = if (trigger == RuleTrigger.BATTERY) battery.toInt() else 0))
        }) { Text(uiText(R.string.ui_save_rule)) } },
        dismissButton = { TextButton(onClick = close) { Text(uiText(R.string.ui_cancel)) } }
    )
}

@Composable
private fun RuleTest(rule: AutomationRule, close: () -> Unit, run: (String) -> Unit) {
    var sample by rememberSaveable(rule.id) { mutableStateOf("") }
    var source by rememberSaveable(rule.id) { mutableStateOf("") }
    val matches = RuleMatch.matches(rule, RuleEvent(rule.trigger, "preview", sample, source = source)) &&
        (rule.schedule.isBlank() || RuleSchedule.parse(rule.schedule)?.matches(java.time.ZonedDateTime.now()) == true)
    AlertDialog(
        onDismissRequest = close,
        title = { Text(uiText(R.string.ui_test_automation, rule.title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(sample, { sample = it.take(600) }, label = { Text(uiText(R.string.ui_sample_event_text)) })
                if (rule.source.isNotBlank()) OutlinedTextField(source, { source = it.take(100) },
                    label = { Text(uiText(R.string.ui_sample_source)) })
                if (sample.isNotBlank()) Text(if (matches) uiText(R.string.ui_matches_action, uiLabel(rule.action.label)) else uiText(R.string.ui_doesn_t_match))
            }
        },
        confirmButton = {
            if (rule.trigger == RuleTrigger.MANUAL) TextButton(onClick = { run(sample) }, enabled = matches && sample.isNotBlank()) {
                Text(uiText(R.string.ui_run_rule))
            }
        },
        dismissButton = { TextButton(onClick = close) { Text(uiText(R.string.ui_close)) } }
    )
}
