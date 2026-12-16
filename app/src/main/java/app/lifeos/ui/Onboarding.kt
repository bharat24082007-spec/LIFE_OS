package app.lifeos.ui

import app.lifeos.R

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun Onboarding(next: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp, androidx.compose.ui.Alignment.CenterVertically)
        ) {
            LifeMark()
            Text(uiText(R.string.ui_your_life_intelligently_connected), style = MaterialTheme.typography.displaySmall)
            Text(uiText(R.string.ui_save_notes_screenshots_and_links_search_them_on_this_device_and_r))
            Text(uiText(R.string.ui_you_can_enable_notification_capture_and_app_lock_in_settings_when))
            Button(onClick = next) { Text(uiText(R.string.ui_get_started)) }
        }
    }
}
