package app.lifeos.capture

import android.content.Context
import android.net.Uri
import android.os.Build
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.audio.AudioSource
import com.google.mlkit.genai.speechrecognition.SpeechRecognition
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerResponse
import com.google.mlkit.genai.speechrecognition.speechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.speechRecognizerRequest
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withTimeoutOrNull

internal object AudioTranscription {
    suspend fun read(context: Context, uri: Uri, locale: Locale): String? {
        if (Build.VERSION.SDK_INT < 31) return null
        return withTimeoutOrNull(180_000) {
            val recognizer = SpeechRecognition.getClient(speechRecognizerOptions {
                this.locale = locale
                preferredMode = SpeechRecognizerOptions.Mode.MODE_BASIC
            })
            try {
                when (recognizer.checkStatus()) {
                    FeatureStatus.AVAILABLE -> Unit
                    FeatureStatus.DOWNLOADABLE, FeatureStatus.DOWNLOADING -> {
                        val result = recognizer.download().first {
                            it is DownloadStatus.DownloadCompleted || it is DownloadStatus.DownloadFailed
                        }
                        if (result is DownloadStatus.DownloadFailed) return@withTimeoutOrNull null
                    }
                    else -> return@withTimeoutOrNull null
                }
                val audio = AudioSource.fromUri(context, uri)
                try {
                    val transcript = StringBuilder()
                    recognizer.startRecognition(speechRecognizerRequest { audioSource = audio })
                        .onEach { result ->
                            when (result) {
                                is SpeechRecognizerResponse.FinalTextResponse -> {
                                    if (transcript.isNotEmpty()) transcript.append(' ')
                                    transcript.append(result.text.take((60_000 - transcript.length).coerceAtLeast(0)))
                                }
                                is SpeechRecognizerResponse.ErrorResponse -> throw IOException("Speech recognition failed")
                                else -> Unit
                            }
                        }.first { it is SpeechRecognizerResponse.CompletedResponse || transcript.length >= 60_000 }
                    transcript.toString().trim().ifEmpty { null }
                } finally { audio.close() }
            } finally { recognizer.close() }
        }
    }
}
