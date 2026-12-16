package app.lifeos.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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

@Composable
fun AiScreen(
    ai: AiViewModel, life: LifeViewModel, openCapture: (Long) -> Unit, openTask: (Long) -> Unit, openEvent: (Long) -> Unit, configure: () -> Unit
) {
    var question by rememberSaveable { mutableStateOf("") }
    var historyOpen by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var rename by rememberSaveable { mutableStateOf<String?>(null) }
    var taskDraft by rememberSaveable { mutableStateOf<String?>(null) }
    val conversation by ai.conversations.collectAsStateWithLifecycle()
    val selected by ai.selected.collectAsStateWithLifecycle()
    val turns by ai.turns.collectAsStateWithLifecycle()
    val busy by ai.busy.collectAsStateWithLifecycle()
    val pending by ai.pending.collectAsStateWithLifecycle()
    val streaming by ai.streaming.collectAsStateWithLifecycle()
    val status by ai.status.collectAsStateWithLifecycle()
    val settings by ai.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { PageTitle("LifeAI", settings.kind.label + (settings.model.takeIf(String::isNotBlank)?.let { " · $it" } ?: "")) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = configure) { Text("AI settings") }
                TextButton(onClick = { historyOpen = !historyOpen }) { Text(if (historyOpen) "Hide chats" else "Chats") }
                TextButton(onClick = { ai.select(null) }, enabled = !busy && pending == null) { Text("New chat") }
            }
        }
        if (historyOpen) items(conversation, key = { "chat-${it.id}" }) { chat ->
            TextButton(onClick = { ai.select(chat.id); historyOpen = false }, enabled = !busy && pending == null) {
                Text(chat.title)
            }
        }
        item {
            OutlinedTextField(question, { if (it.length <= 700) question = it }, Modifier.fillMaxWidth(),
                label = { Text("Ask about your LifeOS") }, maxLines = 4)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = question.isNotBlank() && !busy && pending == null, onClick = {
                    ai.ask(question)
                    question = ""
                }) { Text("Ask LifeAI") }
                if (busy) TextButton(onClick = ai::stop) { Text("Stop") }
                if (status != null && !busy && pending == null) TextButton(onClick = ai::retry) { Text("Retry question") }
            }
        }
        status?.let { item { Text(it) } }
        if (streaming.isNotBlank()) item { Text(streaming) }
        else if (busy) item { LoadingPanel() }
        if (!busy && turns.isEmpty()) item {
            TextButton(onClick = { question = "What tasks do I have tomorrow?" }) { Text("What tasks do I have tomorrow?") }
        }
        if (selected != null) item {
            Row {
                TextButton(enabled = !busy && pending == null, onClick = {
                    rename = conversation.firstOrNull { it.id == selected }?.title.orEmpty()
                }) { Text("Rename") }
                TextButton(enabled = !busy && pending == null, onClick = { confirmDelete = true }) { Text("Delete chat") }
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        context.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("LifeAI reply", turn.answer))
                    }) { Text("Copy") }
                    TextButton(onClick = {
                        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, turn.answer)
                        context.startActivity(Intent.createChooser(intent, "Share LifeAI reply"))
                    }) { Text("Share") }
                    TextButton(onClick = { taskDraft = turn.answer.lineSequence().first().trimStart('•', '-', ' ').take(120) }) {
                        Text("Draft task")
                    }
                }
            }
        }
    }
    pending?.let { draft ->
        AlertDialog(
            onDismissRequest = ai::cancelPreview,
            title = { Text(if (draft.local) "Process with Gemini Nano?" else "Send to ${draft.provider}?") },
            text = {
                Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (draft.local) "On this device" else draft.destination, style = MaterialTheme.typography.labelLarge)
                    Text(draft.userContent)
                }
            },
            confirmButton = { TextButton(onClick = ai::approve) { Text(if (draft.local) "Process once" else "Send once") } },
            dismissButton = { TextButton(onClick = ai::answerOffline) { Text("Answer offline") } }
        )
    }
    rename?.let { title ->
        AlertDialog(
            onDismissRequest = { rename = null },
            title = { Text("Rename conversation") },
            text = { OutlinedTextField(title, { rename = it.take(80) }, label = { Text("Title") }) },
            confirmButton = { TextButton(onClick = { ai.rename(title); rename = null }, enabled = title.isNotBlank()) { Text("Save") } },
            dismissButton = { TextButton(onClick = { rename = null }) { Text("Cancel") } }
        )
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete this conversation?") },
        confirmButton = { TextButton(onClick = { ai.delete(); confirmDelete = false }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
    )
    taskDraft?.let { title ->
        AlertDialog(
            onDismissRequest = { taskDraft = null },
            title = { Text("Review task draft") },
            text = { OutlinedTextField(title, { taskDraft = it.take(120) }, label = { Text("Task title") }) },
            confirmButton = {
                TextButton(enabled = title.isNotBlank(), onClick = {
                    life.saveTask(null, title, "", "", Priority.NORMAL) { taskDraft = null }
                }) { Text("Create task") }
            },
            dismissButton = { TextButton(onClick = { taskDraft = null }) { Text("Cancel") } }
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
        item { PageTitle("AI provider", "LifeOS shows the exact personal context before every network request.") }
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
                    label = { Text("HTTPS base URL") }, singleLine = true)
            }
            if (kind != ProviderKind.NANO) item {
                OutlinedTextField(model, { model = it.take(180) }, Modifier.fillMaxWidth(),
                    label = { Text("Model ID") }, singleLine = true)
            }
            if (kind !in setOf(ProviderKind.BRIDGE, ProviderKind.NANO)) item {
                OutlinedTextField(key, { key = it.take(512) }, Modifier.fillMaxWidth(), label = {
                    Text(if (kind == saved.kind && saved.hasKey && !clear) "API key saved" else "API key")
                }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                if (saved.hasKey && kind == saved.kind) TextButton(onClick = { key = ""; clear = true }) { Text("Clear saved key") }
            }
            item {
                OutlinedTextField(timeout, { timeout = it.filter(Char::isDigit).take(3) }, Modifier.fillMaxWidth(),
                    label = { Text("Timeout in seconds") }, singleLine = true)
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Allow notification excerpts in previews", Modifier.weight(1f))
                    Switch(shareNotifications, { shareNotifications = it })
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy && (kind == ProviderKind.OFFLINE || (timeout.toIntOrNull() ?: 0) in 5..180), onClick = {
                    ai.save(ProviderSettings(kind, url, model, timeout.toIntOrNull() ?: 35, shareNotifications), key, clear)
                    key = ""
                }) { Text("Save") }
                if (saved.kind != ProviderKind.OFFLINE) FilledTonalButton(enabled = !busy, onClick = { ai.testConnection() }) {
                    Text(if (saved.kind == ProviderKind.NANO) "Check device support" else "Test saved connection")
                }
            }
        }
        if (kind == ProviderKind.NANO && nano == NanoStatus.DOWNLOADABLE) item {
            TextButton(onClick = { ai.downloadNano() }, enabled = !busy) { Text("Download Gemini Nano") }
        }
        status?.let { item { Text(it) } }
        items(models, key = { it }) { id -> TextButton(onClick = { model = id }) { Text(id) } }
    }
}
