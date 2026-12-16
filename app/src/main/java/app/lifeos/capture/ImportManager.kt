package app.lifeos.capture

import android.content.Context
import app.lifeos.privacy.AttachmentVault
import app.lifeos.privacy.AttachmentProvider
import app.lifeos.privacy.AttachmentLimit
import java.io.ByteArrayOutputStream
import android.content.Intent
import android.os.Build
import com.google.mlkit.vision.barcode.BarcodeScanning
import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.core.content.IntentCompat
import androidx.core.content.FileProvider
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.lifeos.data.CaptureKind
import app.lifeos.data.CapturedItem
import app.lifeos.data.LifeRepository
import app.lifeos.data.ProcessingStage
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import kotlinx.coroutines.flow.first
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Clock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private const val MAX_BATCH = 20
private const val MAX_TEXT = 60_000
private const val WORK_ID = "captureId"

data class ImportBatch(
    val text: String? = null, val files: List<Uri> = emptyList(), val origin: String, val stagingKey: String? = null
) {
    companion object {
        fun read(intent: Intent): ImportBatch? {
            if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return null
            val streams = if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            } else listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            val clip = intent.clipData
            val clipFiles = if (clip == null) emptyList() else
                (0 until clip.itemCount.coerceAtMost(MAX_BATCH)).mapNotNull { clip.getItemAt(it).uri }
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.take(MAX_TEXT)?.toString()?.trim()
            return ImportBatch(text, (streams.take(MAX_BATCH) + clipFiles).distinct().take(MAX_BATCH), "Android Sharesheet")
        }
    }
}

data class ImportReport(val added: Int, val duplicates: Int, val rejected: Int)

@Singleton
class ImportManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val repository: LifeRepository,
    private val clock: Clock,
    val vault: AttachmentVault
) {
    private val folder get() = File(context.cacheDir, "capture-staging")
    private val resolver get() = context.contentResolver
    private val work get() = WorkManager.getInstance(context)

    suspend fun import(batch: ImportBatch): ImportReport = withContext(Dispatchers.IO) {
        var added = 0
        var duplicate = 0
        var rejected = 0

        suspend fun store(capture: () -> CapturedItem) {
            try {
                val item = capture()
                val id = try {
                    repository.importCapture(item)
                } catch (e: Exception) {
                    item.attachment?.let(vault::remove)
                    throw e
                }
                if (id == -1L) {
                    item.attachment?.let(vault::remove)
                    duplicate++
                } else {
                    if (item.stage == ProcessingStage.WAITING) enqueue(id)
                    added++
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                rejected++
            }
        }

        batch.text?.takeIf(String::isNotBlank)?.let { text ->
            store {
                val link = CaptureIntelligence.link.matchEntire(text) != null
                CapturedItem(
                    title = text.lineSequence().first().take(120), body = text, createdAt = clock.millis(),
                    origin = batch.origin, kind = if (link) CaptureKind.LINK else CaptureKind.TEXT,
                    fingerprint = "text:" + digest(text.encodeToByteArray())
                )
            }
        }
        try { batch.files.take(MAX_BATCH).forEach { uri -> store { stageFile(uri, batch.origin) } } }
        finally { batch.stagingKey?.let { file(it).delete() } }
        ImportReport(added, duplicate, rejected)
    }

    suspend fun resumePending() {
        repository.pendingImports().forEach(::enqueue)
    }

    suspend fun migrateAttachments() = withContext(Dispatchers.IO) {
        val cutoff = clock.millis() - 86_400_000
        folder.listFiles()?.filter { it.isFile && it.lastModified() < cutoff }?.forEach { it.delete() }
        vault.migrate(repository.attachmentKeys())
    }
    fun enqueue(id: Long) {
        val request = OneTimeWorkRequestBuilder<TextWorker>().setInputData(workDataOf(WORK_ID to id)).build()
        work.enqueueUniqueWork("capture-text-$id", ExistingWorkPolicy.KEEP, request)
    }

    fun file(key: String): File {
        require(key.matches(Regex("[a-f0-9-]{36}(?:\\.(?:jpg|m4a))?")))
        return File(folder, key)
    }

    fun prepareVoice(): Pair<String, File> {
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Staging is unavailable")
        val key = UUID.randomUUID().toString() + ".m4a"
        return key to file(key)
    }

    fun preparePhoto(): Pair<String, Uri> {
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Staging is unavailable")
        val key = UUID.randomUUID().toString() + ".jpg"
        return key to stagingUri(key)
    }

    fun stagingUri(key: String): Uri = FileProvider.getUriForFile(context, "${context.packageName}.captures", file(key))
    fun fileUri(key: String): Uri = AttachmentProvider.uri(context, key)

    private fun stageFile(uri: Uri, origin: String): CapturedItem {
        require(uri.scheme == "content" && uri.authority != "${context.packageName}.originals")
        val mime = resolver.getType(uri)?.lowercase().orEmpty()
        val kind = when {
            mime in setOf("image/png", "image/jpeg", "image/webp", "image/heic", "image/heif") -> CaptureKind.SCREENSHOT
            mime in setOf("application/pdf", "text/plain", "text/markdown", "text/csv") -> CaptureKind.DOCUMENT
            mime.startsWith("audio/") -> CaptureKind.AUDIO
            else -> throw IOException("Unsupported file")
        }
        val filename = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?.substringAfterLast('/')?.substringAfterLast('\\')
            ?.filterNot { it.isISOControl() }?.take(120)?.takeIf(String::isNotBlank) ?: kind.label
        val name = UUID.randomUUID().toString()
        val input = resolver.openInputStream(uri) ?: throw IOException("Couldn't open file")
        val bytes = input.use { source ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = source.read(buffer)
                if (count == -1) break
                if (output.size() + count > AttachmentLimit) throw IOException("File too large")
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        try {
            validateContent(bytes, kind, mime)
            val fingerprint = "file:" + digest(bytes)
            vault.write(name, bytes)
            return CapturedItem(
                title = filename, body = "", createdAt = clock.millis(), origin = origin,
                kind = kind, mime = mime, attachment = name, fingerprint = fingerprint,
                stage = if (kind == CaptureKind.AUDIO) ProcessingStage.READY else ProcessingStage.WAITING
            )
        } finally {
            bytes.fill(0)
        }
    }

    private fun validateContent(bytes: ByteArray, kind: CaptureKind, mime: String) {
        when {
            kind == CaptureKind.SCREENSHOT -> {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Invalid image")
            }
            mime == "application/pdf" -> {
                val header = bytes.take(5).toByteArray()
                if (!header.contentEquals("%PDF-".encodeToByteArray())) throw IOException("Invalid PDF")
            }
        }
    }

    private fun digest(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))
    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ImportEntryPoint {
    fun repository(): LifeRepository
    fun imports(): ImportManager
    fun ocr(): OcrSettings
}

class TextWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val id = inputData.getLong(WORK_ID, -1)
        val entry = EntryPointAccessors.fromApplication(applicationContext, ImportEntryPoint::class.java)
        val repository = entry.repository()
        val item = repository.getCapture(id) ?: return@withContext Result.success()
        if (item.stage != ProcessingStage.WAITING) return@withContext Result.success()
        try {
            val vault = entry.imports().vault
            val attachment = checkNotNull(item.attachment)
            val language = entry.ocr().language.first()
            val text = if (item.mime == "application/pdf") {
                LocalTextRecognition.pdf(vault.open(attachment), applicationContext, language)
            } else {
                val bytes = vault.read(attachment)
                try {
                    if (item.kind == CaptureKind.SCREENSHOT) LocalTextRecognition.image(bytes, applicationContext, language, includeCodes = true)
                    else bytes.decodeToString(endIndex = minOf(bytes.size, MAX_TEXT))
                } finally { bytes.fill(0) }
            }
            repository.finishImport(id, text.take(MAX_TEXT))
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            repository.failImport(id)
            Result.failure()
        }
    }
}

object LocalTextRecognition {
    suspend fun image(file: File, context: Context? = null, language: OcrLanguage = OcrLanguage.LATIN): String =
        image(file.readBytes(), context, language)

    suspend fun image(bytes: ByteArray, context: Context? = null, language: OcrLanguage = OcrLanguage.LATIN,
        includeCodes: Boolean = false): String {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2600) sample *= 2
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IOException("Invalid image")
        val codes = if (includeCodes) {
            val scanner = BarcodeScanning.getClient()
            try {
                scanner.process(InputImage.fromBitmap(bitmap, 0)).await()
                    .mapNotNull { it.rawValue?.take(700) }.distinct().take(12)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { emptyList() }
            finally { scanner.close() }
        } else emptyList()
        return (listOf(recognize(bitmap, context, language)) + codes.map { "Barcode: $it" })
            .filter(String::isNotBlank).joinToString("\n")
    }

    suspend fun pdf(descriptor: ParcelFileDescriptor, context: Context, language: OcrLanguage): String {
        val renderer = try {
            PdfRenderer(descriptor)
        } catch (e: Exception) {
            descriptor.close()
            throw e
        }
        return renderer.use { pdf ->
            buildString {
                for (index in 0 until minOf(pdf.pageCount, 8)) {
                    val textLayer = if (Build.VERSION.SDK_INT >= 35) {
                        pdf.openPage(index).use { page -> page.textContents.joinToString("\n") { it.text } }
                    } else ""
                    if (textLayer.isNotBlank()) {
                        appendLine(textLayer.take(MAX_TEXT - length))
                        if (length >= MAX_TEXT) break
                        continue
                    }
                    val bitmap = pdf.openPage(index).use { page ->
                        val scale = 1650f / maxOf(page.width, page.height)
                        createBitmap((page.width * scale).toInt().coerceAtLeast(1),
                            (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).apply {
                            eraseColor(Color.WHITE)
                            page.render(this, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                    appendLine(recognize(bitmap, context, language))
                    if (length >= MAX_TEXT) break
                }
            }
        }
    }

    private suspend fun recognize(bitmap: Bitmap, context: Context?, language: OcrLanguage): String {
        if (language == OcrLanguage.TELUGU) {
            return try { TeluguRecognition.recognize(checkNotNull(context), bitmap) } finally { bitmap.recycle() }
        }
        val client = when (language) {
            OcrLanguage.HINDI -> TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
            else -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        }
        try {
            return client.process(InputImage.fromBitmap(bitmap, 0)).addOnCompleteListener { bitmap.recycle() }.await().text
        } finally {
            client.close()
        }
    }
}
