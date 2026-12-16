package app.lifeos.ui

import app.lifeos.R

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
    val strings = uiResources()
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
        message = strings.getString(R.string.bridge_connected)
    }

    fun run(action: suspend () -> Unit) {
        if (operation != null) return
        operation = scope.launch(start = CoroutineStart.LAZY) {
            try {
                message = null
                action()
            } catch (e: CancellationException) {
                message = strings.getString(R.string.bridge_cancelled)
                throw e
            } catch (_: Exception) {
                status = null
                message = strings.getString(R.string.bridge_failed)
            } finally { operation = null }
        }
        operation?.start()
    }

    LaunchedEffect(client) {
        try { profile = client.paired() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { message = strings.getString(R.string.bridge_could_not_read) }
    }

    val sendFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { chosen ->
        val active = profile
        if (active != null && chosen.isNotEmpty()) run {
            val batch = chosen.take(20)
            batch.forEachIndexed { index, file ->
                message = strings.getString(R.string.bridge_sending, index + 1, batch.size)
                client.sendFile(active, file)
            }
            message = strings.getQuantityString(R.plurals.bridge_sent, batch.size, batch.size)
        }
    }
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val active = profile
        val item = selected
        selected = null
        if (uri != null && active != null && item != null) run {
            message = strings.getString(R.string.bridge_downloading, item.value)
            client.receive(active, item, uri)
            refresh(active)
            message = strings.getString(R.string.bridge_file_saved)
        }
    }

    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageTitle(uiText(R.string.ui_bridge), uiText(R.string.ui_exchange_files_links_and_clipboard_text_with_a_paired_windows_dev)) }
        val active = profile
        if (active == null) {
            item {
                OutlinedTextField(payload, { payload = it.take(4096) }, Modifier.fillMaxWidth(),
                    label = { Text(uiText(R.string.ui_pairing_payload_from_windows)) }, maxLines = 5)
                Button(enabled = payload.isNotBlank() && !busy, onClick = {
                    val input = payload
                    payload = ""
                    run {
                        val paired = client.pair(input)
                        profile = paired
                        refresh(paired)
                    }
                }) { Text(uiText(R.string.ui_pair_with_windows)) }
            }
        } else {
            item {
                val device = status
                EmptyPanel(device?.name ?: uiText(R.string.ui_paired_windows_device), if (device == null) active.url else buildList {
                    add(uiText(R.string.ui_online))
                    device.battery?.let { add(uiText(R.string.ui_battery_percent, it)) }
                    if (device.charging == true) add(uiText(R.string.ui_charging))
                    add(uiText(R.string.ui_available_mib, device.available / 1_048_576))
                    device.connectedAt?.let { add(uiText(R.string.ui_bridge_connected_since, displayInstant(it))) }
                    if (device.ollama) add(uiText(R.string.ui_ollama_enabled))
                }.joinToString(" · "))
            }
            item {
                Row {
                    TextButton(onClick = { run { refresh(active) } }, enabled = !busy) { Text(uiText(R.string.ui_refresh)) }
                    TextButton(onClick = { run {
                        client.forget()
                        profile = null; status = null; items = emptyList()
                        message = strings.getString(R.string.bridge_removed)
                    } }, enabled = !busy) { Text(uiText(R.string.ui_forget_device)) }
                }
            }
            item {
                Button(onClick = { sendFiles.launch(arrayOf("*/*")) }, enabled = !busy) { Text(uiText(R.string.ui_send_files)) }
                TextButton(onClick = {
                    val text = clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                    if (text.isBlank()) message = strings.getString(R.string.bridge_empty_clipboard)
                    else run { client.send(active, "clipboard", text); message = strings.getString(R.string.bridge_clipboard_sent) }
                }, enabled = !busy) { Text(uiText(R.string.ui_send_clipboard_text)) }
            }
            item {
                OutlinedTextField(link, { link = it.take(4096) }, Modifier.fillMaxWidth(), label = { Text(uiText(R.string.ui_link_to_send)) })
                TextButton(onClick = {
                    val url = link
                    run { client.send(active, "link", url); link = ""; message = strings.getString(R.string.bridge_link_sent) }
                }, enabled = validLink(link) && !busy) { Text(uiText(R.string.ui_send_link)) }
            }
            if (items.isEmpty()) item { EmptyPanel(uiText(R.string.ui_no_incoming_items), uiText(R.string.ui_queue_an_item_on_windows_then_refresh)) }
            items(items, key = { it.id }) { item ->
                Column {
                    Text(item.value.take(150))
                    Row {
                        when (item.kind) {
                            "file" -> TextButton(enabled = !busy, onClick = {
                                selected = item
                                saveFile.launch(item.value.take(120))
                            }) { Text(uiText(R.string.ui_save_received_file)) }
                            "clipboard" -> TextButton(enabled = !busy, onClick = {
                                clipboard.setPrimaryClip(ClipData.newPlainText("LifeOS Bridge", item.value))
                                run { client.acknowledge(active, item); refresh(active); message = strings.getString(R.string.bridge_copied) }
                            }) { Text(uiText(R.string.ui_copy_received_text)) }
                            "link" -> TextButton(enabled = !busy && validLink(item.value), onClick = {
                                openLink = item.value
                            }) { Text(uiText(R.string.ui_review_link)) }
                        }
                        TextButton(enabled = !busy, onClick = { run {
                            client.acknowledge(active, item)
                            refresh(active)
                        } }) { Text(uiText(R.string.ui_dismiss_item)) }
                    }
                }
            }
        }
        if (busy) item { TextButton(onClick = { operation?.cancel() }) { Text(uiText(R.string.ui_cancel_operation)) } }
        message?.let { item { Text(it) } }
    }
    openLink?.let { url ->
        AlertDialog(
            onDismissRequest = { openLink = null },
            title = { Text(uiText(R.string.ui_open_this_link_in_your_browser)) },
            text = { Text(url) },
            confirmButton = { TextButton(onClick = {
                if (validLink(url)) runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
                openLink = null
            }) { Text(uiText(R.string.ui_open)) } },
            dismissButton = { TextButton(onClick = { openLink = null }) { Text(uiText(R.string.ui_cancel)) } }
        )
    }
}
