package app.lifeos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lifeos.ai.AiResponse

data class ConversationTurn(val question: String, val response: AiResponse)

@Composable
fun AiScreen(model: LifeViewModel, openCapture: (Long) -> Unit, openTask: (Long) -> Unit) {
    var question by rememberSaveable { mutableStateOf("") }
    val conversation by model.conversation.collectAsStateWithLifecycle()
    val busy by model.answering.collectAsStateWithLifecycle()
    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { PageTitle("LifeAI", "Ask about information saved on this device.") }
        item {
            OutlinedTextField(question, { if (it.length <= 400) question = it }, Modifier.fillMaxWidth(),
                label = { Text("Ask about your LifeOS") }, maxLines = 4)
        }
        item {
            Button(enabled = question.isNotBlank() && !busy, onClick = {
                model.ask(question.trim())
                question = ""
            }) { Text("Ask LifeAI") }
        }
        if (busy) item { LoadingPanel() }
        if (!busy && conversation.isEmpty()) item {
            TextButton(onClick = { question = "What tasks do I have tomorrow?" }) { Text("What tasks do I have tomorrow?") }
        }
        items(conversation.asReversed()) { turn ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(turn.question, style = MaterialTheme.typography.titleMedium)
                Text(turn.response.answer)
                turn.response.references.forEachIndexed { index, reference ->
                    TextButton(onClick = {
                        if (reference.task) openTask(reference.id) else openCapture(reference.id)
                    }) { Text("${index + 1}. ${reference.title}") }
                }
            }
        }
        if (conversation.isNotEmpty()) item {
            TextButton(onClick = { model.clearConversation() }, enabled = !busy) { Text("Clear conversation") }
        }
    }
}
