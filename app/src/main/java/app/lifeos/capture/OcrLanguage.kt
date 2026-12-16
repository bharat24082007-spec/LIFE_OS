package app.lifeos.capture

import android.content.Context
import android.graphics.Bitmap
import android.util.AtomicFile
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.googlecode.tesseract.android.TessBaseAPI
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

enum class OcrLanguage(val label: String) { LATIN("English · Latin"), HINDI("हिन्दी · Hindi"), TELUGU("తెలుగు · Telugu") }

internal val Context.ocrPrefs by preferencesDataStore("ocr_language")

@Singleton
class OcrSettings @Inject constructor(@param:ApplicationContext private val context: Context) {
    private val key = stringPreferencesKey("language")
    val language = context.ocrPrefs.data.map { prefs -> OcrLanguage.entries.firstOrNull { it.name == prefs[key] } ?: OcrLanguage.LATIN }
    suspend fun select(option: OcrLanguage) { context.ocrPrefs.edit { it[key] = option.name } }
}

object TeluguRecognition {
    private val gate = Mutex()
    private const val MODEL_LENGTH = 2_769_654L

    suspend fun recognize(context: Context, bitmap: Bitmap): String = withContext(Dispatchers.IO) {
        val data = gate.withLock {
            val home = File(context.filesDir, "tesseract-4.1")
            val folder = File(home, "tessdata")
            if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Couldn’t prepare Telugu OCR")
            val model = File(folder, "tel.traineddata")
            if (model.length() != MODEL_LENGTH) {
                val atomic = AtomicFile(model)
                val out = atomic.startWrite()
                try {
                    context.assets.open("tesseract/tel.traineddata").use { input ->
                        if (input.copyTo(out) != MODEL_LENGTH) throw IOException("OCR asset has the wrong size")
                    }
                    atomic.finishWrite(out)
                } catch (e: Exception) {
                    atomic.failWrite(out)
                    throw e
                }
            }
            home
        }
        val engine = TessBaseAPI()
        try {
            if (!engine.init(data.absolutePath, "tel")) throw IOException("Telugu OCR model could not be loaded")
            engine.setImage(bitmap)
            engine.getUTF8Text().orEmpty()
        } finally {
            engine.recycle()
        }
    }
}
