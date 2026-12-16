package app.lifeos.ui

import app.lifeos.R

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.io.File

private class Recording(
    private val recorder: MediaRecorder,
    val file: File,
    val key: String
) {
    private var stopped = false

    fun finish(keep: Boolean): Boolean {
        if (stopped) return false
        stopped = true
        val valid = runCatching { recorder.stop() }.isSuccess && file.length() > 0
        recorder.release()
        if (!valid || !keep) file.delete()
        return valid && keep
    }
}

@Composable
fun VoiceCapture(model: LifeViewModel, close: () -> Unit) {
    val context = LocalContext.current
    val strings = uiResources()
    var recording by remember { mutableStateOf<Recording?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var asked by remember { mutableStateOf(false) }
    fun finish(keep: Boolean) {
        val active = recording ?: return
        recording = null
        if (active.finish(keep)) model.importVoice(active.key)
        else if (keep) error = strings.getString(R.string.status_recording_was_too_short_try_again)
    }
    fun start() {
        if (recording != null) return
        val (key, file) = try { model.prepareVoice() }
        catch (_: Exception) { error = strings.getString(R.string.status_recording_storage_is_unavailable); return }
        try {
            val recorder = createRecorder(context)
            try {
                recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
                recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                recorder.setAudioEncodingBitRate(64_000)
                recorder.setAudioSamplingRate(44_100)
                recorder.setMaxDuration(10 * 60_000)
                recorder.setOutputFile(file.absolutePath)
                recorder.setOnInfoListener { _, what, _ ->
                    if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) {
                        finish(true)
                        close()
                    }
                }
                recorder.prepare()
                recorder.start()
                recording = Recording(recorder, file, key)
                error = null
            } catch (e: Exception) {
                recorder.release()
                throw e
            }
        } catch (_: Exception) {
            file.delete()
            error = strings.getString(R.string.status_couldn_t_start_recording_check_microphone_access)
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) start() else error = strings.getString(R.string.status_microphone_permission_is_off)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (recording != null) { finish(false); close() }
    }
    DisposableEffect(Unit) {
        onDispose { recording?.finish(false) }
    }
    AlertDialog(
        onDismissRequest = { finish(false); close() },
        title = { Text(uiText(R.string.ui_voice_note)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (recording == null) uiText(R.string.ui_record_up_to_10_minutes_your_audio_is_saved_on_this_device)
                     else uiText(R.string.ui_recording_your_voice_note))
                error?.let { Text(it) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (recording != null) {
                    finish(true)
                    close()
                } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED) start()
                else {
                    asked = true
                    permission.launch(Manifest.permission.RECORD_AUDIO)
                }
            }) { Text(if (recording != null) uiText(R.string.ui_save_recording) else if (asked) uiText(R.string.ui_try_recording) else uiText(R.string.ui_start_recording)) }
        },
        dismissButton = { TextButton(onClick = { finish(false); close() }) { Text(uiText(R.string.ui_cancel)) } }
    )
}

@Suppress("DEPRECATION")
private fun createRecorder(context: Context): MediaRecorder =
    if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
