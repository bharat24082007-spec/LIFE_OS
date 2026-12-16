package app.lifeos

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.lifeos.ai.ProviderSettingsStore
import app.lifeos.capture.ImportManager
import app.lifeos.data.LifeDatabase
import app.lifeos.data.LifeRepository
import app.lifeos.data.Priority
import app.lifeos.notify.DayBriefScheduler
import app.lifeos.notify.NotificationSettings
import app.lifeos.notify.ReminderScheduler
import app.lifeos.privacy.AttachmentVault
import app.lifeos.privacy.PortableBackup
import app.lifeos.privacy.PrivacyStore
import app.lifeos.privacy.protect
import app.lifeos.privacy.unprotect
import java.io.File
import java.time.Clock
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultTest {
    @Test fun migratesOriginalAndRejectsTampering() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vault = AttachmentVault(context)
        val name = UUID.randomUUID().toString()
        val legacy = File(File(context.filesDir, "captures"), name)
        legacy.parentFile?.mkdirs()
        val bytes = "Synthetic legacy note attachment".encodeToByteArray()
        legacy.writeBytes(bytes)
        try {
            assertArrayEquals(bytes, vault.read(name))
            assertFalse(legacy.readBytes().decodeToString().contains("Synthetic"))
            val tampered = legacy.readBytes().also { it[it.lastIndex] = (it.last().toInt() xor 4).toByte() }
            legacy.writeBytes(tampered)
            assertTrue(runCatching { vault.read(name) }.isFailure)
        } finally { vault.remove(name) }
    }

    @Test fun restoresEncryptedRecordsToAnotherDatabaseAndSkipsDuplicates() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val origin = Room.inMemoryDatabaseBuilder(context, LifeDatabase::class.java).build()
        val destination = Room.inMemoryDatabaseBuilder(context, LifeDatabase::class.java).build()
        val clock = Clock.systemUTC()
        val vault = AttachmentVault(context)
        val repository = LifeRepository(origin, clock, context)
        val files = ImportManager(context, repository, clock, vault)
        val store = PrivacyStore(context, origin, files, ReminderScheduler(context, origin),
            DayBriefScheduler(context, repository, app.lifeos.planning.EventStore(origin, clock)), NotificationSettings(context), clock, ProviderSettingsStore(context))
        val output = files.file(UUID.randomUUID().toString())
        val uri = files.stagingUri(output.name)
        val password = "synthetic backup only".toCharArray()
        try {
            output.parentFile?.mkdirs()
            repository.saveNote(null, "Blue planet", "Synthetic sky observation")
            repository.saveTask(null, "Bring a telescope", "", "2027-05-10", Priority.HIGH)
            PortableBackup(context, store, vault, origin).write(uri, password, false)
            val backup = PortableBackup(context, store, vault, destination)
            assertTrue(runCatching { backup.preview(uri, "wrong password string".toCharArray()) }.isFailure)
            val draft = backup.preview(uri, password)
            assertEquals(1, draft.preview.captures)
            assertEquals(1, backup.restore(draft).tasks)
            assertEquals("Blue planet", destination.captures().observeAll().first().single().title)
            assertEquals(2, backup.restore(backup.preview(uri, password)).duplicates)
        } finally {
            password.fill('\u0000')
            output.delete()
            origin.close()
            destination.close()
        }
    }

    @Test fun backupHeaderAndPayloadAreAuthenticated() {
        val password = "synthetic backup key".toCharArray()
        val payload = "synthetic content".encodeToByteArray()
        val body = protect(payload, password)
        assertArrayEquals(payload, unprotect(body, password))
        body[13] = (body[13].toInt() xor 4).toByte()
        assertTrue(runCatching { unprotect(body, password) }.isFailure)
    }
}
