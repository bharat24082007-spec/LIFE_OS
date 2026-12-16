package app.lifeos.ui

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
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        writable = true
        destination = it
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        writable = false
        destination = it
    }
    DisposableEffect(model) { onDispose { model.discardRestore() } }
    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageTitle("Encrypted backup", "Move captures and tasks between devices with a password. Backups can include original attachments.") }
        item {
            Button(enabled = !working, onClick = { save.launch("LifeOS-backup.lifeos") }) { Text("Create encrypted backup") }
        }
        item {
            Button(enabled = !working, onClick = { open.launch(arrayOf("application/octet-stream", "application/*")) }) {
                Text("Open a backup to review")
            }
        }
        if (working) item { LoadingPanel() }
        item { Text("Use a password of at least 12 characters. Restoring imports records into your existing library. Reminders need to be reviewed and scheduled again.") }
    }
    destination?.let { uri ->
        AlertDialog(
            onDismissRequest = { password = ""; destination = null },
            title = { Text(if (writable) "Protect your backup" else "Unlock backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(password, { password = it.take(128) }, label = { Text("Backup password") },
                        singleLine = true, visualTransformation = PasswordVisualTransformation())
                    if (writable) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Switch(attachments, { attachments = it })
                        Text("Include original attachments")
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
                }) { Text(if (writable) "Write backup" else "Verify and preview") }
            },
            dismissButton = { TextButton(onClick = { password = ""; destination = null }) { Text("Cancel") } }
        )
    }
    preview?.let { data ->
        AlertDialog(
            onDismissRequest = model::discardRestore,
            title = { Text("Restore into LifeOS?") },
            text = { Text("${data.captures} captures · ${data.tasks} tasks · ${data.events} events · ${data.attachments} attachments. Duplicates will be skipped.") },
            confirmButton = { TextButton(enabled = !working, onClick = { model.restoreBackup() }) { Text("Restore") } },
            dismissButton = { TextButton(enabled = !working, onClick = model::discardRestore) { Text("Cancel") } }
        )
    }
}
