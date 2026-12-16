package app.lifeos.ui

import app.lifeos.R

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lifeos.ai.AiViewModel
import app.lifeos.ai.ProviderKind
import app.lifeos.ai.ProviderSettings
import app.lifeos.ai.NanoStatus
import app.lifeos.data.Priority

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiScreen(
    ai: AiViewModel, life: LifeViewModel, openCapture: (Long) -> Unit, openTask: (Long) -> Unit, openEvent: (Long) -> Unit,
    draftEvent: (String) -> Unit, configure: () -> Unit
) {
    var question by rememberSaveable { mutableStateOf("") }
    var historyOpen by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var rename by rememberSaveable { mutableStateOf<String?>(null) }
    var taskDraft by rememberSaveable { mutableStateOf<String?>(null) }
    var noteTitle by rememberSaveable { mutableStateOf<String?>(null) }
    var noteBody by rememberSaveable { mutableStateOf("") }
    val conversation by ai.conversations.collectAsStateWithLifecycle()
    val selected by ai.selected.collectAsStateWithLifecycle()
    val turns by ai.turns.collectAsStateWithLifecycle()
    val busy by ai.busy.collectAsStateWithLifecycle()
    val pending by ai.pending.collectAsStateWithLifecycle()
    val streaming by ai.streaming.collectAsStateWithLifecycle()
    val status by ai.status.collectAsStateWithLifecycle()
    val settings by ai.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val strings = uiResources()
    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { PageTitle("LifeAI", uiLabel(settings.kind.label) + (settings.model.takeIf(String::isNotBlank)?.let { " · $it" } ?: "")) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = configure) { Text(uiText(R.string.ui_ai_settings)) }
                TextButton(onClick = { historyOpen = !historyOpen }) { Text(if (historyOpen) uiText(R.string.ui_hide_chats) else uiText(R.string.ui_chats)) }
                TextButton(onClick = { ai.select(null) }, enabled = !busy && pending == null) { Text(uiText(R.string.ui_new_chat)) }
            }
        }
        if (historyOpen) items(conversation, key = { "chat-${it.id}" }) { chat ->
            TextButton(onClick = { ai.select(chat.id); historyOpen = false }, enabled = !busy && pending == null) {
                Text(chat.title)
            }
        }
        item {
            OutlinedTextField(question, { if (it.length <= 700) question = it }, Modifier.fillMaxWidth(),
                label = { Text(uiText(R.string.ui_ask_about_your_lifeos)) }, maxLines = 4)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = question.isNotBlank() && !busy && pending == null, onClick = {
                    ai.ask(question)
                    question = ""
                }) { Text(uiText(R.string.ui_ask_lifeai)) }
                if (busy) TextButton(onClick = ai::stop) { Text(uiText(R.string.ui_stop)) }
                if (status != null && !busy && pending == null) TextButton(onClick = ai::retry) { Text(uiText(R.string.ui_retry_question)) }
            }
        }
        status?.let { item { Text(if (it.count == null) uiText(it.resource) else uiText(it.resource, it.count)) } }
        if (streaming.isNotBlank()) item { Text(streaming) }
        else if (busy) item { LoadingPanel() }
        if (!busy && turns.isEmpty()) item {
            TextButton(onClick = { question = strings.getString(R.string.ui_what_tasks_do_i_have_tomorrow) }) { Text(uiText(R.string.ui_what_tasks_do_i_have_tomorrow)) }
        }
        if (selected != null) item {
            Row {
                TextButton(enabled = !busy && pending == null, onClick = {
                    rename = conversation.firstOrNull { it.id == selected }?.title.orEmpty()
                }) { Text(uiText(R.string.ui_rename)) }
                TextButton(enabled = !busy && pending == null, onClick = { confirmDelete = true }) { Text(uiText(R.string.ui_delete_chat)) }
            }
        }
        items(turns, key = { "turn-${it.id}" }) { turn ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(turn.question, style = MaterialTheme.typography.titleMedium)
                Text(turn.provider, style = MaterialTheme.typography.labelMedium)
                Text(turn.answer)
                turn.references().forEach { reference ->
                    TextButton(onClick = {
                        when {
                            reference.event -> openEvent(reference.id)
                            reference.task -> openTask(reference.id)
                            else -> openCapture(reference.id)
                        }
                    }) { Text(reference.title) }
                }
                val title = turn.answer.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trimStart('•', '-', ' ').take(120)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        context.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText(strings.getString(R.string.ui_lifeai_reply), turn.answer))
                    }) { Text(uiText(R.string.ui_copy)) }
                    TextButton(onClick = {
                        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, turn.answer)
                        context.startActivity(Intent.createChooser(intent, strings.getString(R.string.ui_share_ai_reply)))
                    }) { Text(uiText(R.string.ui_share)) }
                    TextButton(onClick = { taskDraft = title }) {
                        Text(uiText(R.string.ui_draft_task))
                    }
                    TextButton(onClick = { noteTitle = title; noteBody = turn.answer.take(5000) }) {
                        Text(uiText(R.string.ai_draft_note))
                    }
                    TextButton(onClick = { draftEvent(title) }) { Text(uiText(R.string.ui_draft_event)) }
                }
            }
        }
    }
    pending?.let { draft ->
        AlertDialog(
            onDismissRequest = ai::cancelPreview,
            title = { Text(if (draft.local) uiText(R.string.ui_process_with_gemini_nano) else uiText(R.string.ui_send_to_provider, draft.provider)) },
            text = {
                Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (draft.local) uiText(R.string.ui_on_this_device) else draft.destination, style = MaterialTheme.typography.labelLarge)
                    Text(draft.userContent)
                }
            },
            confirmButton = { TextButton(onClick = ai::approve) { Text(if (draft.local) uiText(R.string.ui_process_once) else uiText(R.string.ui_send_once)) } },
            dismissButton = { TextButton(onClick = ai::answerOffline) { Text(uiText(R.string.ui_answer_offline)) } }
        )
    }
    rename?.let { title ->
        AlertDialog(
            onDismissRequest = { rename = null },
            title = { Text(uiText(R.string.ui_rename_conversation)) },
            text = { OutlinedTextField(title, { rename = it.take(80) }, label = { Text(uiText(R.string.ui_title)) }) },
            confirmButton = { TextButton(onClick = { ai.rename(title); rename = null }, enabled = title.isNotBlank()) { Text(uiText(R.string.ui_save)) } },
            dismissButton = { TextButton(onClick = { rename = null }) { Text(uiText(R.string.ui_cancel)) } }
        )
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(uiText(R.string.ui_delete_this_conversation)) },
        confirmButton = { TextButton(onClick = { ai.delete(); confirmDelete = false }) { Text(uiText(R.string.ui_delete)) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(uiText(R.string.ui_cancel)) } }
    )
    noteTitle?.let { title ->
        AlertDialog(
            onDismissRequest = { noteTitle = null; noteBody = "" },
            title = { Text(uiText(R.string.ai_review_note)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(title, { noteTitle = it.take(120) }, label = { Text(uiText(R.string.ui_title)) })
                    OutlinedTextField(noteBody, { noteBody = it.take(5000) }, label = { Text(uiText(R.string.ui_note)) }, maxLines = 5)
                }
            },
            confirmButton = {
                TextButton(enabled = title.isNotBlank(), onClick = {
                    life.saveNote(null, title, noteBody) { noteTitle = null; noteBody = "" }
                }) { Text(uiText(R.string.ui_save_note)) }
            },
            dismissButton = { TextButton(onClick = { noteTitle = null; noteBody = "" }) { Text(uiText(R.string.ui_cancel)) } }
        )
    }
    taskDraft?.let { title ->
        AlertDialog(
            onDismissRequest = { taskDraft = null },
            title = { Text(uiText(R.string.ui_review_task_draft)) },
            text = { OutlinedTextField(title, { taskDraft = it.take(120) }, label = { Text(uiText(R.string.ui_task_title)) }) },
            confirmButton = {
                TextButton(enabled = title.isNotBlank(), onClick = {
                    life.saveTask(null, title, "", "", Priority.NORMAL) { taskDraft = null }
                }) { Text(uiText(R.string.ui_create_task)) }
            },
            dismissButton = { TextButton(onClick = { taskDraft = null }) { Text(uiText(R.string.ui_cancel)) } }
        )
    }
}

@Composable
fun AiSettingsScreen(ai: AiViewModel) {
    val saved by ai.settings.collectAsStateWithLifecycle()
    val models by ai.availableModels.collectAsStateWithLifecycle()
    val nano by ai.nanoStatus.collectAsStateWithLifecycle()
    val status by ai.status.collectAsStateWithLifecycle()
    val busy by ai.busy.collectAsStateWithLifecycle()
    var kind by rememberSaveable(saved) { mutableStateOf(saved.kind) }
    var url by rememberSaveable(saved) { mutableStateOf(saved.url) }
    var model by rememberSaveable(saved) { mutableStateOf(saved.model) }
    var timeout by rememberSaveable(saved) { mutableStateOf(saved.timeoutSeconds.toString()) }
    var shareNotifications by rememberSaveable(saved) { mutableStateOf(saved.shareNotifications) }
    var key by remember(saved) { mutableStateOf("") }
    var clear by remember(saved) { mutableStateOf(false) }
    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageTitle(uiText(R.string.ui_ai_provider), uiText(R.string.ui_lifeos_shows_the_exact_personal_context_before_every_network_requ)) }
        item {
            ChoiceChips(ProviderKind.entries, kind, { it.label }) {
                kind = it
                url = it.defaultUrl
                model = ""
                key = ""
                clear = false
            }
        }
        if (kind != ProviderKind.OFFLINE) {
            if (kind !in setOf(ProviderKind.BRIDGE, ProviderKind.NANO)) item {
                OutlinedTextField(url, { url = it.take(280) }, Modifier.fillMaxWidth(), enabled = !kind.fixedUrl && !busy,
                    label = { Text(uiText(R.string.ai_base_url)) }, singleLine = true)
            }
            if (kind != ProviderKind.NANO) item {
                OutlinedTextField(model, { model = it.take(180) }, Modifier.fillMaxWidth(),
                    label = { Text(uiText(R.string.ui_model_id)) }, singleLine = true)
            }
            if (kind !in setOf(ProviderKind.BRIDGE, ProviderKind.NANO)) item {
                OutlinedTextField(key, { key = it.take(512) }, Modifier.fillMaxWidth(), label = {
                    Text(if (kind == saved.kind && saved.hasKey && !clear) uiText(R.string.ui_api_key_saved) else "API key")
                }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                if (saved.hasKey && kind == saved.kind) TextButton(onClick = { key = ""; clear = true }) { Text("Clear saved key") }
            }
            item {
                OutlinedTextField(timeout, { timeout = it.filter(Char::isDigit).take(3) }, Modifier.fillMaxWidth(),
                    label = { Text(uiText(R.string.ui_timeout_in_seconds)) }, singleLine = true)
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(uiText(R.string.ui_allow_notification_excerpts_in_previews), Modifier.weight(1f))
                    Switch(shareNotifications, { shareNotifications = it })
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy && (kind == ProviderKind.OFFLINE || (timeout.toIntOrNull() ?: 0) in 5..180), onClick = {
                    ai.save(ProviderSettings(kind, url, model, timeout.toIntOrNull() ?: 35, shareNotifications), key, clear)
                    key = ""
                }) { Text(uiText(R.string.ui_save)) }
                if (saved.kind != ProviderKind.OFFLINE) FilledTonalButton(enabled = !busy, onClick = { ai.testConnection() }) {
                    Text(if (saved.kind == ProviderKind.NANO) uiText(R.string.ui_check_device_support) else uiText(R.string.ui_test_saved_connection))
                }
            }
        }
        if (kind == ProviderKind.NANO && nano == NanoStatus.DOWNLOADABLE) item {
            TextButton(onClick = { ai.downloadNano() }, enabled = !busy) { Text(uiText(R.string.ui_download_gemini_nano)) }
        }
        status?.let { item { Text(if (it.count == null) uiText(it.resource) else uiText(it.resource, it.count)) } }
        items(models, key = { it }) { id -> TextButton(onClick = { model = id }) { Text(id) } }
    }
}
