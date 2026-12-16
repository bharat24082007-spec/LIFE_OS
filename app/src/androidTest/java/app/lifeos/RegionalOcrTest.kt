package app.lifeos

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.platform.app.InstrumentationRegistry
import app.lifeos.capture.LocalTextRecognition
import app.lifeos.capture.OcrLanguage
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

class RegionalOcrTest {
    @Test fun readsBundledTeluguAndHindiWithoutNetworking() = runBlocking {
        checkScript("తెలుగు భాష తెలుగు", "తెలుగు", OcrLanguage.TELUGU)
        checkScript("नमस्ते हिंदी भाषा", "हिंदी", OcrLanguage.HINDI)
    }

    private suspend fun checkScript(source: String, expected: String, language: OcrLanguage) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val image = File.createTempFile("regional-ocr-", ".png", context.cacheDir)
        val bitmap = Bitmap.createBitmap(1400, 330, Bitmap.Config.ARGB_8888)
        try {
            Canvas(bitmap).apply {
                drawColor(Color.WHITE)
                drawText(source, 65f, 170f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK
                    textSize = 90f
                })
            }
            image.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val output = LocalTextRecognition.image(image, context, language)
            assertTrue("Expected ${language.name} text in synthetic OCR output: $output", output.contains(expected))
        } finally {
            bitmap.recycle()
            image.delete()
        }
    }
}
