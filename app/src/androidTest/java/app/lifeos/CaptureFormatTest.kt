package app.lifeos

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.test.platform.app.InstrumentationRegistry
import app.lifeos.capture.LocalTextRecognition
import app.lifeos.capture.OcrLanguage
import app.lifeos.privacy.AttachmentVault
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureFormatTest {
    @Test fun readsBarcodeWithoutOpeningItsUrl() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bytes = instrumentation.context.assets.open("capture-fixture.png").use { it.readBytes() }
        val text = LocalTextRecognition.image(bytes, instrumentation.targetContext, includeCodes = true)
        assertTrue(text.contains("Barcode: https://example.org/lifeos-synthetic"))
    }

    @Test fun readsPdfTextThroughEncryptedAttachmentDescriptor() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val vault = AttachmentVault(context)
        val output = ByteArrayOutputStream()
        val doc = PdfDocument()
        try {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(540, 300, 1).create())
            page.canvas.drawText("LifeOS synthetic PDF", 38f, 85f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 28f
            })
            doc.finishPage(page)
            doc.writeTo(output)
        } finally { doc.close() }
        val name = UUID.randomUUID().toString()
        try {
            vault.write(name, output.toByteArray())
            val text = LocalTextRecognition.pdf(vault.open(name), context, OcrLanguage.LATIN)
            assertTrue(text.contains("LifeOS synthetic PDF", ignoreCase = true))
        } finally { vault.remove(name) }
    }
}
