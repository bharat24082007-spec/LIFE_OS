package app.lifeos.ui

import app.lifeos.R
import androidx.core.net.toUri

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
    val strings = uiResources()
    val context = LocalContext.current
    val settings by model.privacy.collectAsStateWithLifecycle()
    var confirm by rememberSaveable { mutableStateOf(false) }
    var authError by rememberSaveable { mutableStateOf<String?>(null) }
    val activity = context as FragmentActivity
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        it?.let(model::export)
    }
    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageTitle(uiText(R.string.ui_privacy_centre), uiText(R.string.ui_control_access_and_manage_the_data_saved_on_your_device)) }
        item {
            SectionHeading(uiText(R.string.ui_app_lock))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text(uiText(R.string.ui_require_device_authentication), Modifier.weight(1f))
                Switch(
                    checked = settings?.lock == true, enabled = settings != null,
                    onCheckedChange = { enabled ->
                        authenticate(activity, strings, { model.setLock(enabled) }, { authError = it })
                    }
                )
            }
            authError?.let { Text(it) }
        }
        item {
            SectionHeading(uiText(R.string.ui_permissions))
            Text(if (model.notificationAccess()) uiText(R.string.ui_notification_access_enabled) else uiText(R.string.ui_notification_access_off))
            Text(if (model.canPostNotifications()) uiText(R.string.ui_posting_notifications_allowed) else uiText(R.string.ui_posting_notifications_off))
            TextButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    "package:${context.packageName}".toUri()))
            }) { Text(uiText(R.string.ui_manage_android_permissions)) }
        }
        item {
            SectionHeading(uiText(R.string.ui_capture_retention))
            Text(uiText(R.string.ui_automatically_remove_older_captures_and_their_attachments))
            ChoiceChips(listOf(0, 30, 90, 365), settings?.retentionDays ?: 0,
                { if (it == 0) strings.getString(R.string.ui_keep_all) else strings.getQuantityString(R.plurals.ui_days, it, it) },
                { model.retention(it) }
            )
        }
        item {
            SectionHeading(uiText(R.string.ui_data_export_and_deletion))
            Text(uiText(R.string.ui_the_zip_contains_an_unencrypted_copy_of_your_captures_attachments))
            TextButton(onClick = openBackup) { Text(uiText(R.string.ui_encrypted_backup_and_restore)) }
            TextButton(onClick = { export.launch("LifeOS-export.zip") }) { Text(uiText(R.string.ui_export_zip)) }
            TextButton(onClick = { confirm = true }) { Text(uiText(R.string.ui_delete_saved_data)) }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(uiText(R.string.ui_delete_saved_lifeos_data)) },
        text = { Text(uiText(R.string.ui_this_permanently_deletes_captures_tasks_reminders_and_ai_conversa)) },
        confirmButton = { TextButton(onClick = { confirm = false; stopAi(); model.erase() }) { Text(uiText(R.string.ui_delete_all)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(uiText(R.string.ui_cancel)) } }
    )
}
