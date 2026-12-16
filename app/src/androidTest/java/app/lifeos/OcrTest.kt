package app.lifeos

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.platform.app.InstrumentationRegistry
import app.lifeos.capture.LocalTextRecognition
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrTest {
    @Test fun bundledOcrReadsSyntheticScreenshot() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val image = File.createTempFile("ocr-test-", ".png", context.cacheDir)
        val bitmap = Bitmap.createBitmap(1200, 300, Bitmap.Config.ARGB_8888)
        try {
            Canvas(bitmap).apply {
                drawColor(Color.WHITE)
                drawText("ROBOTICS WORKSHOP", 52f, 126f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK
                    textSize = 62f
                })
            }
            image.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            assertTrue(LocalTextRecognition.image(image).contains("ROBOTICS WORKSHOP", ignoreCase = true))
        } finally {
            bitmap.recycle()
            image.delete()
        }
    }
}
