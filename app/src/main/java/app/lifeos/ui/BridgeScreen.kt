package app.lifeos.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.lifeos.bridge.BridgeClient
import app.lifeos.bridge.BridgeItem
import app.lifeos.bridge.BridgeProfile
import app.lifeos.bridge.BridgeStatus
import app.lifeos.bridge.validLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

@Composable
fun BridgeScreen(client: BridgeClient) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = remember { context.getSystemService(ClipboardManager::class.java) }
    var profile by remember { mutableStateOf<BridgeProfile?>(null) }
    var status by remember { mutableStateOf<BridgeStatus?>(null) }
    var items by remember { mutableStateOf(emptyList<BridgeItem>()) }
    var payload by remember { mutableStateOf("") }
    var link by remember { mutableStateOf("") }
    var operation by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<BridgeItem?>(null) }
    var openLink by remember { mutableStateOf<String?>(null) }
    val busy = operation != null

    suspend fun refresh(active: BridgeProfile) {
        status = client.status(active)
        items = client.items(active)
        message = "Connected"
    }

    fun run(action: suspend () -> Unit) {
        if (operation != null) return
        operation = scope.launch(start = CoroutineStart.LAZY) {
            try {
                message = null
                action()
            } catch (e: CancellationException) {
                message = "Transfer cancelled"
                throw e
            } catch (_: Exception) {
                status = null
                message = "Bridge couldn’t complete the request. Check the paired Windows app."
            } finally { operation = null }
        }
        operation?.start()
    }

    LaunchedEffect(client) {
        try { profile = client.paired() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { message = "Couldn’t read the paired device." }
    }

    val sendFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { chosen ->
        val active = profile
        if (active != null && chosen.isNotEmpty()) run {
            val batch = chosen.take(20)
            batch.forEachIndexed { index, file ->
                message = "Sending ${index + 1} of ${batch.size}"
                client.sendFile(active, file)
            }
            message = "Sent ${batch.size} files"
        }
    }
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val active = profile
        val item = selected
        selected = null
        if (uri != null && active != null && item != null) run {
            message = "Downloading ${item.value}"
            client.receive(active, item, uri)
            refresh(active)
            message = "File saved"
        }
    }

    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageTitle("Bridge", "Exchange files, links, and clipboard text with a paired Windows device.") }
        val active = profile
        if (active == null) {
            item {
                OutlinedTextField(payload, { payload = it.take(4096) }, Modifier.fillMaxWidth(),
                    label = { Text("Pairing payload from Windows") }, maxLines = 5)
                Button(enabled = payload.isNotBlank() && !busy, onClick = {
                    val input = payload
                    payload = ""
                    run {
                        val paired = client.pair(input)
                        profile = paired
                        refresh(paired)
                    }
                }) { Text("Pair with Windows") }
            }
        } else {
            item {
                val device = status
                EmptyPanel(device?.name ?: "Paired Windows device", if (device == null) active.url else buildList {
                    add("Online")
                    device.battery?.let { add("Battery $it%") }
                    if (device.charging == true) add("Charging")
                    add("${device.available / 1_048_576} MiB available")
                    if (device.ollama) add("Ollama enabled")
                }.joinToString(" · "))
            }
            item {
                Row {
                    TextButton(onClick = { run { refresh(active) } }, enabled = !busy) { Text("Refresh") }
                    TextButton(onClick = { run {
                        client.forget()
                        profile = null; status = null; items = emptyList()
                        message = "Removed Windows device on Android"
                    } }, enabled = !busy) { Text("Forget device") }
                }
            }
            item {
                Button(onClick = { sendFiles.launch(arrayOf("*/*")) }, enabled = !busy) { Text("Send files") }
                TextButton(onClick = {
                    val text = clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                    if (text.isBlank()) message = "Clipboard has no text"
                    else run { client.send(active, "clipboard", text); message = "Clipboard sent" }
                }, enabled = !busy) { Text("Send clipboard text") }
            }
            item {
                OutlinedTextField(link, { link = it.take(4096) }, Modifier.fillMaxWidth(), label = { Text("Link to send") })
                TextButton(onClick = {
                    val url = link
                    run { client.send(active, "link", url); link = ""; message = "Link sent" }
                }, enabled = validLink(link) && !busy) { Text("Send link") }
            }
            if (items.isEmpty()) item { EmptyPanel("No incoming items", "Queue an item on Windows, then refresh.") }
            items(items, key = { it.id }) { item ->
                Column {
                    Text(item.value.take(150))
                    Row {
                        when (item.kind) {
                            "file" -> TextButton(enabled = !busy, onClick = {
                                selected = item
                                saveFile.launch(item.value.take(120))
                            }) { Text("Save received file") }
                            "clipboard" -> TextButton(enabled = !busy, onClick = {
                                clipboard.setPrimaryClip(ClipData.newPlainText("LifeOS Bridge", item.value))
                                run { client.acknowledge(active, item); refresh(active); message = "Copied to clipboard" }
                            }) { Text("Copy received text") }
                            "link" -> TextButton(enabled = !busy && validLink(item.value), onClick = {
                                openLink = item.value
                            }) { Text("Review link") }
                        }
                        TextButton(enabled = !busy, onClick = { run {
                            client.acknowledge(active, item)
                            refresh(active)
                        } }) { Text("Dismiss item") }
                    }
                }
            }
        }
        if (busy) item { TextButton(onClick = { operation?.cancel() }) { Text("Cancel operation") } }
        message?.let { item { Text(it) } }
    }
    openLink?.let { url ->
        AlertDialog(
            onDismissRequest = { openLink = null },
            title = { Text("Open this link in your browser?") },
            text = { Text(url) },
            confirmButton = { TextButton(onClick = {
                if (validLink(url)) runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
                openLink = null
            }) { Text("Open") } },
            dismissButton = { TextButton(onClick = { openLink = null }) { Text("Cancel") } }
        )
    }
}
