package app.lifeos.ai

import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

enum class NanoStatus(val label: String) {
    AVAILABLE("Gemini Nano is available on this device."),
    DOWNLOADABLE("Gemini Nano is supported. Download the model to use it."),
    DOWNLOADING("Android is downloading Gemini Nano."),
    UNAVAILABLE("Gemini Nano is unavailable here. Offline rules are available.")
}

@Singleton
class NanoRuntime @Inject constructor() {
    suspend fun status(): NanoStatus = try {
        withTimeoutOrNull(8_000) {
            when (Generation.getClient().checkStatus()) {
                FeatureStatus.AVAILABLE -> NanoStatus.AVAILABLE
                FeatureStatus.DOWNLOADABLE -> NanoStatus.DOWNLOADABLE
                FeatureStatus.DOWNLOADING -> NanoStatus.DOWNLOADING
                else -> NanoStatus.UNAVAILABLE
            }
        } ?: NanoStatus.UNAVAILABLE
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) { NanoStatus.UNAVAILABLE }

    suspend fun download() {
        check(status() == NanoStatus.DOWNLOADABLE)
        Generation.getClient().download().collect { }
        check(status() == NanoStatus.AVAILABLE)
    }

    suspend fun generate(prompt: String, timeoutSeconds: Int, progress: (String) -> Unit): String {
        check(status() == NanoStatus.AVAILABLE)
        return withTimeoutOrNull(timeoutSeconds * 1_000L) {
            val result = StringBuilder()
            Generation.getClient().generateContentStream(prompt.take(7_000)).collect { chunk ->
                val text = chunk.candidates.firstOrNull()?.text.orEmpty()
                val remaining = 24_000 - result.length
                if (remaining > 0 && text.isNotEmpty()) {
                    result.append(text.take(remaining))
                    progress(result.toString())
                }
            }
            result.toString().takeIf(String::isNotBlank) ?: throw IOException("Gemini Nano returned no text")
        } ?: throw IOException("Gemini Nano timed out")
    }
}
