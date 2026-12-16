package app.lifeos.ui

import app.lifeos.R

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun BackupScreen(model: LifeViewModel) {
    val preview by model.restoreCheck.collectAsStateWithLifecycle()
    val working by model.backupBusy.collectAsStateWithLifecycle()
    var destination by remember { mutableStateOf<Uri?>(null) }
    var writable by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var attachments by remember { mutableStateOf(true) }
    var reminders by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        writable = true
        destination = it
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        writable = false
        settings = false
        reminders = false
        destination = it
    }
    DisposableEffect(model) { onDispose { model.discardRestore() } }
    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageTitle(uiText(R.string.ui_encrypted_backup), uiText(R.string.ui_move_captures_and_tasks_between_devices_with_a_password_backups_c)) }
        item {
            Button(enabled = !working, onClick = { save.launch("LifeOS-backup.lifeos") }) { Text(uiText(R.string.ui_create_encrypted_backup)) }
        }
        item {
            Button(enabled = !working, onClick = { open.launch(arrayOf("application/octet-stream", "application/*")) }) {
                Text(uiText(R.string.ui_open_a_backup_to_review))
            }
        }
        if (working) item { LoadingPanel() }
        item { Text(uiText(R.string.ui_use_a_password_of_at_least_12_characters_restoring_imports_record)) }
    }
    destination?.let { uri ->
        AlertDialog(
            onDismissRequest = { password = ""; destination = null },
            title = { Text(if (writable) uiText(R.string.ui_protect_your_backup) else uiText(R.string.ui_unlock_backup)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(password, { password = it.take(128) }, label = { Text(uiText(R.string.ui_backup_password)) },
                        singleLine = true, visualTransformation = PasswordVisualTransformation())
                    if (writable) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Switch(attachments, { attachments = it })
                        Text(uiText(R.string.ui_include_original_attachments))
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = password.length >= 12 && !working, onClick = {
                    val input = password.toCharArray()
                    if (writable) model.saveBackup(uri, input, attachments)
                    else model.previewBackup(uri, input)
                    password = ""
                    destination = null
                }) { Text(if (writable) uiText(R.string.ui_write_backup) else uiText(R.string.ui_verify_and_preview)) }
            },
            dismissButton = { TextButton(onClick = { password = ""; destination = null }) { Text("Cancel") } }
        )
    }
    preview?.let { data ->
        AlertDialog(
            onDismissRequest = model::discardRestore,
            title = { Text(uiText(R.string.ui_restore_into_lifeos)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(uiText(R.string.ui_backup_counts, data.captures, data.tasks, data.events, data.attachments))
                    Text(uiText(R.string.ui_backup_extras, data.conversations, data.rules))
                    if (data.reminders > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(reminders, { reminders = it })
                        Text(uiResources().getQuantityString(R.plurals.ui_backup_apply_reminders, data.reminders, data.reminders))
                    }
                    if (data.hasSettings) Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(settings, { settings = it })
                        Text(uiText(R.string.ui_restore_preferences))
                    }
                }
            },
            confirmButton = { TextButton(enabled = !working, onClick = { model.restoreBackup(reminders, settings) }) { Text(uiText(R.string.ui_restore)) } },
            dismissButton = { TextButton(enabled = !working, onClick = model::discardRestore) { Text(uiText(R.string.ui_cancel)) } }
        )
    }
}
