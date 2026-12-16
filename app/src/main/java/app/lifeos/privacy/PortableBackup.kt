package app.lifeos.privacy

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import androidx.room.withTransaction
import app.lifeos.capture.CaptureCategory
import app.lifeos.capture.CommitmentKind
import app.lifeos.data.CaptureKind
import app.lifeos.data.CapturedItem
import app.lifeos.data.LifeDatabase
import app.lifeos.data.Priority
import app.lifeos.data.ProcessingStage
import app.lifeos.data.Task
import app.lifeos.data.TaskState
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.zip.ZipInputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal const val PortableBackupLimit = 36 * 1024 * 1024
internal const val PortableBackupEntryLimit = 1000
private const val ITERATIONS = 600_000
private val Signature = "LIFEOSB1".encodeToByteArray()

data class RestorePreview(
    val captures: Int, val tasks: Int, val attachments: Int, val events: Int,
    val reminders: Int, val conversations: Int, val rules: Int, val hasSettings: Boolean
)
data class RestoreResult(val captures: Int, val tasks: Int, val duplicates: Int, val events: Int)

class RestoreDraft internal constructor(internal val records: JSONObject, internal val files: Map<String, ByteArray>) {
    val preview get() = RestorePreview(records.getJSONArray("captures").length(), records.getJSONArray("tasks").length(), files.size,
        records.optJSONArray("events")?.length() ?: 0, records.optJSONArray("reminders")?.length() ?: 0,
        records.optJSONObject("extras")?.optJSONArray("conversations")?.length() ?: 0,
        records.optJSONObject("extras")?.optJSONArray("rules")?.length() ?: 0, records.has("settings"))
    internal fun clear() { files.values.forEach { it.fill(0) } }
}

@Singleton
class PortableBackup @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val privacy: PrivacyStore,
    private val vault: AttachmentVault,
    private val db: LifeDatabase
) {
    private val gate = Mutex()
    private val journal = AtomicFile(File(context.noBackupFilesDir, "portable-restore.pending"))

    suspend fun write(uri: Uri, password: CharArray, includeAttachments: Boolean) = withContext(Dispatchers.IO) {
        require(uri.scheme == "content")
        val data = BoundedBuffer(PortableBackupLimit)
        try {
            privacy.exportTo(data, includeAttachments, portable = true)
            val plaintext = data.toByteArray()
            try {
                val encrypted = protect(plaintext, password)
                context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(encrypted) }
                    ?: throw IOException("Could not open backup destination")
            } finally { plaintext.fill(0) }
        } finally { data.wipe() }
        Unit
    }

    suspend fun preview(uri: Uri, password: CharArray): RestoreDraft = withContext(Dispatchers.IO) {
        require(uri.scheme == "content")
        val data = context.contentResolver.openInputStream(uri)?.use { it.readBounded(PortableBackupLimit + 64) }
            ?: throw IOException("Could not open backup")
        val plaintext = unprotect(data, password)
        try { inspect(plaintext) } finally { plaintext.fill(0) }
    }

    suspend fun recoverInterruptedRestore() = withContext(Dispatchers.IO) { gate.withLock { recoverOriginals() } }

    suspend fun restore(draft: RestoreDraft, reminders: Boolean = false, settings: Boolean = false): RestoreResult =
        withContext(Dispatchers.IO) { gate.withLock {
            withContext(NonCancellable) { restoreLocked(draft, reminders, settings) }
        } }

    private suspend fun restoreLocked(draft: RestoreDraft, reminders: Boolean, settings: Boolean): RestoreResult {
        recoverOriginals()
        val written = mutableListOf<String>()
        return try {
            val restored = db.withTransaction {
                var captures = 0
                var tasks = 0
                var duplicates = 0
                val links = mutableMapOf<Long, Long>()
                val existing = db.captures().observeAll().firstSnapshot()
                val fingerprints = existing.mapNotNull { c -> c.fingerprint?.let { it to c.id } }.toMap().toMutableMap()
                val identities = existing.associate { Triple(it.kind, it.title, it.body) to it.id }.toMutableMap()
                for (row in objects(draft.records.getJSONArray("captures"))) {
                    val kind = CaptureKind.valueOf(row.getString("kind"))
                    if (kind == CaptureKind.NOTIFICATION && app.lifeos.notify.NotificationPolicy.sensitive(row.getString("title") + "\n" + row.getString("body"))) continue
                    val oldId = row.getLong("id")
                    val title = row.getString("title").take(120)
                    val body = row.getString("body").take(60_000)
                    val mime = row.valueOrNull("mime")?.take(120)
                    val bytes = row.valueOrNull("attachment")?.let(draft.files::get)
                    val hash = bytes?.let {
                        "file:" + MessageDigest.getInstance("SHA-256").digest(it).joinToString("") { "%02x".format(it) }
                    } ?: row.valueOrNull("fingerprint")?.takeIf { it.matches(Regex("(?:text|notification):[a-f0-9]{64}")) }
                    if (hash != null && hash in fingerprints) {
                        links[oldId] = fingerprints.getValue(hash)
                        duplicates++
                        continue
                    }
                    val identity = Triple(kind, title, body)
                    val existingId = identities[identity]
                    if (hash == null && existingId != null) {
                        links[oldId] = existingId
                        duplicates++
                        continue
                    }
                    val file = bytes?.let {
                        val name = UUID.randomUUID().toString()
                        written += name
                        recordOriginals(written)
                        vault.write(name, it)
                        name
                    }
                    val id = db.captures().insert(CapturedItem(
                        title = title, body = body, createdAt = row.getLong("createdAt"), updatedAt = row.optLong("updatedAt"),
                        favorite = row.optBoolean("favorite"), archived = row.optBoolean("archived"),
                        deletedAt = row.longOrNull("deletedAt"), kind = kind,
                        category = CaptureCategory.valueOf(row.getString("category")),
                        origin = row.getString("source").take(160), attachment = file, mime = mime, fingerprint = hash,
                        stage = row.valueOrNull("stage")?.let(ProcessingStage::valueOf)
                            ?.takeUnless { it == ProcessingStage.WAITING && file == null } ?: ProcessingStage.READY, extracted = row.getString("extracted").take(60_000), tags = row.getString("tags").take(420)
                    ))
                    check(id > 0)
                    links[oldId] = id
                    hash?.let { fingerprints[it] = id }
                    identities[identity] = id
                    captures++
                }
                val known = db.tasks().observeAll().first().associate { Triple(it.title, it.details, it.dueDay) to it.id }.toMutableMap()
                val taskIds = mutableMapOf<Long, Long>()
                for (row in objects(draft.records.getJSONArray("tasks"))) {
                    val title = row.getString("title").take(120)
                    val detail = row.getString("details").take(5000)
                    val due = row.longOrNull("dueEpochDay")?.takeIf { it in -719162..2932896 }
                    val identity = Triple(title, detail, due)
                    val key = row.getLong("id")
                    known[identity]?.let { taskIds[key] = it }
                    if (key in taskIds) {
                        duplicates++
                        continue
                    }
                    val id = db.tasks().insert(Task(
                        title = title, details = detail, createdAt = row.getLong("createdAt"),
                        state = TaskState.valueOf(row.getString("state")), priority = Priority.valueOf(row.getString("priority")),
                        dueDay = due, sourceId = row.longOrNull("sourceId")?.let(links::get),
                        completedAt = row.longOrNull("completedAt"),
                        commitment = row.valueOrNull("commitment")?.let(CommitmentKind::valueOf)
                    ))
                    known[identity] = id
                    taskIds[key] = id
                    tasks++
                }
                val eventKeys = db.events().observe().first().associate { Triple(it.title, it.start, it.end) to it.id }.toMutableMap()
                val eventIds = mutableMapOf<Long, Long>()
                var events = 0
                for (row in objects(draft.records.optJSONArray("events") ?: JSONArray())) {
                    val title = row.getString("title").take(120)
                    val start = row.getLong("start")
                    val end = row.getLong("end")
                    require(title.isNotBlank() && end > start)
                    val identity = Triple(title, start, end)
                    val key = row.optLong("id")
                    eventKeys[identity]?.let { eventIds[key] = it }
                    if (key in eventIds) {
                        duplicates++
                        continue
                    }
                    val id = db.events().add(app.lifeos.planning.LifeEvent(title = title, start = start, end = end,
                        notes = row.getString("notes").take(2000), createdAt = row.getLong("createdAt"),
                        sourceId = row.longOrNull("sourceId")?.let(links::get)))
                    eventKeys[identity] = id
                    eventIds[key] = id
                    events++
                }
                BackupRecords.restore(db, draft.records, links, taskIds, eventIds, reminders)
                RestoreResult(captures, tasks, duplicates, events)
            }
            restored
        } catch (e: Exception) {
            if (written.all(vault::remove)) journal.delete()
            throw e
        }.also {
            journal.delete()
            draft.clear()
            if (reminders) app.lifeos.notify.ReminderScheduler(context, db).refreshAll()
            if (settings) draft.records.optJSONObject("settings")?.let { BackupPreferences.restore(context, it) }
        }
    }

    private fun recordOriginals(names: List<String>) {
        val file = journal.startWrite()
        try {
            file.write(names.joinToString("\n").encodeToByteArray())
            journal.finishWrite(file)
        } catch (e: Exception) {
            journal.failWrite(file)
            throw e
        }
    }

    private suspend fun recoverOriginals() {
        val names = try { journal.openRead().use { it.readBounded(40_000).decodeToString().lines() } }
        catch (_: FileNotFoundException) { return }
        val attached = db.captures().attachmentsBefore(Long.MAX_VALUE).toHashSet()
        names.filter { it.isNotEmpty() && it !in attached }.forEach { name ->
            if (!vault.remove(name)) throw IOException("Could not clean up an interrupted restore")
        }
        journal.delete()
    }

    private suspend fun <T> kotlinx.coroutines.flow.Flow<T>.firstSnapshot(): T = this.first()
}

internal fun protect(plaintext: ByteArray, password: CharArray): ByteArray {
    require(plaintext.size in 1..PortableBackupLimit && password.size in 12..128)
    val random = SecureRandom()
    val salt = ByteArray(16).also(random::nextBytes)
    val iv = ByteArray(12).also(random::nextBytes)
    val header = Signature + salt + iv
    val cipher = cipher(password, salt, iv, Cipher.ENCRYPT_MODE)
    cipher.updateAAD(header)
    return header + cipher.doFinal(plaintext)
}

internal fun unprotect(bytes: ByteArray, password: CharArray): ByteArray {
    require(bytes.size in 53..(PortableBackupLimit + 52) && password.size in 12..128)
    require(bytes.copyOfRange(0, 8).contentEquals(Signature)) { "Backup format is unsupported" }
    val cipher = cipher(password, bytes.copyOfRange(8, 24), bytes.copyOfRange(24, 36), Cipher.DECRYPT_MODE)
    cipher.updateAAD(bytes, 0, 36)
    return cipher.doFinal(bytes, 36, bytes.size - 36)
}

private fun cipher(password: CharArray, salt: ByteArray, iv: ByteArray, mode: Int): Cipher {
    val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
    val bytes = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
    finally { spec.clearPassword() }
    return try { Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, SecretKeySpec(bytes, "AES"), GCMParameterSpec(128, iv))
    } } finally { bytes.fill(0) }
}

private fun inspect(plaintext: ByteArray): RestoreDraft {
    val entries = mutableMapOf<String, ByteArray>()
    try {
        var total = 0
        ZipInputStream(ByteArrayInputStream(plaintext)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                require(!e.isDirectory && entries.size < PortableBackupEntryLimit)
                val name = e.name
                require(name == "lifeos.json" || name.matches(Regex("attachments/[a-f0-9-]{36}")))
                require(name !in entries) { "Duplicate backup entries" }
                val entryLimit = if (name == "lifeos.json") PortableBackupLimit else AttachmentLimit
                val bytes = zip.readBounded(minOf(entryLimit, PortableBackupLimit - total))
                total += bytes.size
                entries[name] = bytes
                zip.closeEntry()
            }
        }
        val raw = entries.remove("lifeos.json") ?: throw IOException("Backup index missing")
        val root = try { JSONObject(raw.decodeToString()) } finally { raw.fill(0) }
        require(root.getInt("formatVersion") in 1..2) { "Backup schema is unsupported" }
        val captures = objects(root.getJSONArray("captures"))
        val tasks = objects(root.getJSONArray("tasks"))
        require(captures.size <= 20_000 && tasks.size <= 20_000 && (root.optJSONArray("events")?.length() ?: 0) <= 20_000)
        require(captures.map { it.getLong("id") }.toSet().size == captures.size)
        require(tasks.map { it.getLong("id") }.toSet().size == tasks.size)
        require(captures.all { row ->
            CaptureKind.valueOf(row.getString("kind"))
            CaptureCategory.valueOf(row.getString("category"))
            row.getString("title").isNotBlank() && row.valueOrNull("attachment")?.let(entries::containsKey) != false
        })
        tasks.forEach {
            TaskState.valueOf(it.getString("state"))
            Priority.valueOf(it.getString("priority"))
            it.valueOrNull("commitment")?.let(CommitmentKind::valueOf)
            require(it.getString("title").isNotBlank())
        }
        return RestoreDraft(root, entries)
    } catch (e: Exception) {
        entries.values.forEach { it.fill(0) }
        throw e
    }
}

private fun objects(array: JSONArray) = (0 until array.length()).map(array::getJSONObject)
private fun JSONObject.valueOrNull(name: String): String? = if (isNull(name)) null else getString(name)

private fun InputStream.readBounded(limit: Int): ByteArray {
    val output = BoundedBuffer(limit)
    return try { copyTo(output); output.toByteArray() }
    finally { output.wipe() }
}

private class BoundedBuffer(private val limit: Int) : ByteArrayOutputStream() {
    override fun write(b: Int) {
        if (count >= limit) throw IOException("Backup exceeds the size limit")
        super.write(b)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        if (len > limit - count) throw IOException("Backup exceeds the size limit")
        super.write(b, off, len)
    }

    fun wipe() { buf.fill(0); reset() }
}
