package app.lifeos.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun PrivacyScreen(model: LifeViewModel, stopAi: () -> Unit, openBackup: () -> Unit) {
    val context = LocalContext.current
    val settings by model.privacy.collectAsStateWithLifecycle()
    var confirm by rememberSaveable { mutableStateOf(false) }
    var authError by rememberSaveable { mutableStateOf<String?>(null) }
    val activity = context as FragmentActivity
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        it?.let(model::export)
    }
    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageTitle("Privacy Centre", "Control access and manage the data saved on your device.") }
        item {
            SectionHeading("App lock")
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Require device authentication", Modifier.weight(1f))
                Switch(
                    checked = settings?.lock == true, enabled = settings != null,
                    onCheckedChange = { enabled ->
                        authenticate(activity, { model.setLock(enabled) }, { authError = it })
                    }
                )
            }
            authError?.let { Text(it) }
        }
        item {
            SectionHeading("Permissions")
            Text(if (model.notificationAccess()) "Notification access enabled" else "Notification access off")
            Text(if (model.canPostNotifications()) "Posting notifications allowed" else "Posting notifications off")
            TextButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:${context.packageName}")))
            }) { Text("Manage Android permissions") }
        }
        item {
            SectionHeading("Capture retention")
            Text("Automatically remove older captures and their attachments.")
            ChoiceChips(listOf(0, 30, 90, 365), settings?.retentionDays ?: 0,
                { if (it == 0) "Keep all" else "$it days" },
                { model.retention(it) }
            )
        }
        item {
            SectionHeading("Data export and deletion")
            Text("The ZIP contains an unencrypted copy of your captures, attachments, tasks and reminders.")
            TextButton(onClick = openBackup) { Text("Encrypted backup and restore") }
            TextButton(onClick = { export.launch("LifeOS-export.zip") }) { Text("Export ZIP") }
            TextButton(onClick = { confirm = true }) { Text("Delete saved data") }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Delete saved LifeOS data?") },
        text = { Text("This permanently deletes captures, tasks, reminders, and AI conversations. It also removes the saved AI provider key, turns off briefings, and clears the notification allowlist.") },
        confirmButton = { TextButton(onClick = { confirm = false; stopAi(); model.erase() }) { Text("Delete all") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
    )
}
