package app.lifeos.ui

import app.lifeos.R

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lifeos.data.CaptureKind
import app.lifeos.data.CapturedItem
import app.lifeos.notify.NotificationPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun NotificationsScreen(
    captures: Load<List<CapturedItem>>, model: LifeViewModel, open: (Long) -> Unit
) {
    val context = LocalContext.current
    var granted by rememberSaveable { mutableStateOf(model.notificationAccess()) }
    var importantOnly by rememberSaveable { mutableStateOf(false) }
    var manage by rememberSaveable { mutableStateOf(false) }
    val selected by model.allowedPackages.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = model.notificationAccess() }
    val apps by produceState(emptyList<Pair<String, String>>(), context) {
        value = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(launcher, 0).map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
                .filter { it.first != context.packageName }.distinctBy { it.first }.sortedBy { it.second.lowercase() }
        }
    }
    val entries = (captures as? Load.Data)?.value.orEmpty()
        .filter { it.kind == CaptureKind.NOTIFICATION && it.deletedAt == null && !it.archived }
    val visible = entries.filter { !importantOnly || NotificationPolicy.important(it.title + "\n" + it.body) }
    LazyColumn(contentPadding = ScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageTitle("NotifyIQ", uiText(R.string.ui_keep_notifications_from_apps_you_select)) }
        item {
            EmptyPanel(if (granted) uiText(R.string.ui_notification_access_enabled) else uiText(R.string.ui_notification_access_off),
                uiText(R.string.ui_lifeos_reads_new_notifications_from_your_allowlist_sensitive_and))
        }
        item {
            Button(onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) {
                Text(if (granted) uiText(R.string.ui_manage_android_access) else uiText(R.string.ui_enable_notification_access))
            }
        }
        item {
            TextButton(onClick = { manage = !manage }) { Text(if (manage) uiText(R.string.ui_close_allowlist) else uiText(R.string.ui_manage_app_allowlist)) }
        }
        if (manage) {
            val configured = (apps + selected.filter { pkg -> apps.none { it.first == pkg } }.map { it to it })
            items(configured, key = { it.first }) { (pkg, label) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(label, Modifier.weight(1f))
                    Switch(pkg in selected, { model.setAllowedPackage(pkg, it) })
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text(uiText(R.string.ui_important_only), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Switch(importantOnly, { importantOnly = it })
            }
        }
        if (captures is Load.Loading) item { LoadingPanel() }
        if (captures is Load.Error) item { EmptyPanel(uiText(R.string.ui_history_couldn_t_load), uiText(R.string.ui_reopen_lifeos_to_try_again)) }
        if (visible.isEmpty() && captures is Load.Data) item {
            EmptyPanel(uiText(R.string.ui_no_notifications_here), uiText(R.string.ui_new_eligible_notifications_will_appear_here_after_access_is_enabl))
        }
        visible.groupBy { it.origin }.forEach { (pkg, group) ->
            item(key = "source:$pkg") { SectionHeading(apps.firstOrNull { it.first == pkg }?.second ?: pkg) }
            items(group, key = { it.id }) { record -> CaptureRow(record, { open(record.id) }) }
        }
    }
}
