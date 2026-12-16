package app.lifeos

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.lifeos.ai.ProviderSettingsStore
import app.lifeos.ai.AiConversation
import app.lifeos.ai.AiTurn
import app.lifeos.automation.AutomationRule
import app.lifeos.automation.AutomationRun
import app.lifeos.automation.RuleAction
import app.lifeos.automation.RuleTrigger
import app.lifeos.data.MemoryLink
import app.lifeos.data.CapturedItem
import app.lifeos.data.Reminder
import app.lifeos.planning.LifeEvent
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
        val attachment = UUID.randomUUID().toString()
        val original = "Synthetic attachment content".encodeToByteArray()
        try {
            output.parentFile?.mkdirs()
            vault.write(attachment, original)
            val source = origin.captures().insert(CapturedItem(title = "Blue planet", body = "Synthetic sky observation",
                createdAt = 10, attachment = attachment, mime = "text/plain"))
            repository.saveNote(null, "Red planet", "Another synthetic observation")
            val other = origin.captures().observeAll().first().single { it.id != source }.id
            origin.memoryLinks().connect(MemoryLink(source, other))
            repository.saveTask(null, "Bring a telescope", "", "2027-05-10", Priority.HIGH)
            val task = origin.tasks().observeAll().first().single().id
            origin.reminders().save(Reminder(task, null, 7, lastFired = 10))
            val event = origin.events().add(LifeEvent(title = "Night sky", start = 50, end = 70,
                notes = "", createdAt = 20, sourceId = source))
            val chat = origin.conversations().create(AiConversation(title = "Synthetic chat", updatedAt = 30))
            origin.conversations().add(AiTurn(conversationId = chat, question = "What is planned?", answer = "See the event.",
                citations = """[{"id":$event,"title":"Night sky","task":false,"event":true}]""", provider = "Offline"))
            val rule = origin.automations().add(AutomationRule(title = "Fixture", trigger = RuleTrigger.MANUAL,
                keyword = "", source = "", action = RuleAction.RECORD_INSIGHT))
            origin.automations().record(AutomationRun(ruleId = rule, eventKey = "fixture", createdAt = 40, summary = "Ran once"))
            val unrelated = LifeRepository(destination, clock, context)
            unrelated.saveNote(null, "Existing", "Keep me")
            destination.events().add(LifeEvent(title = "Existing", start = 10, end = 20, notes = "", createdAt = 5))
            PortableBackup(context, store, vault, origin).write(uri, password, true)
            val backup = PortableBackup(context, store, vault, destination)
            assertTrue(runCatching { backup.preview(uri, "wrong password string".toCharArray()) }.isFailure)
            val draft = backup.preview(uri, password)
            assertEquals(2, draft.preview.captures)
            assertEquals(1, draft.preview.attachments)
            assertEquals(1, draft.preview.conversations)
            assertEquals(1, draft.preview.rules)
            assertEquals(1, backup.restore(draft, reminders = true).tasks)
            val captures = destination.captures().observeAll().first().associateBy { it.title }
            assertEquals(setOf("Existing", "Blue planet", "Red planet"), captures.keys)
            assertArrayEquals(original, vault.read(checkNotNull(captures.getValue("Blue planet").attachment)))
            val restoredEvent = destination.events().observe().first().single { it.title == "Night sky" }
            assertEquals(captures.getValue("Blue planet").id, restoredEvent.sourceId)
            assertEquals(restoredEvent.id, destination.conversations().allTurns().single().references().single().id)
            assertEquals(1, destination.memoryLinks().all().size)
            assertEquals(7, destination.reminders().all().single().everyDays)
            assertFalse(destination.automations().observeRules().first().single().enabled)
            assertEquals("Ran once", destination.automations().allRuns().single().summary)
            assertEquals(4, backup.restore(backup.preview(uri, password)).duplicates)
            assertEquals(1, destination.conversations().allTurns().size)
            assertEquals(1, destination.automations().allRuns().size)
        } finally {
            password.fill('\u0000')
            output.delete()
            destination.captures().attachmentsBefore(Long.MAX_VALUE).forEach(vault::remove)
            vault.remove(attachment)
            origin.close()
            destination.close()
        }
    }

    @Test fun restoresVersionOneEncryptedArchive() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LifeDatabase::class.java).build()
        val clock = Clock.systemUTC()
        val vault = AttachmentVault(context)
        val repository = LifeRepository(db, clock, context)
        val files = ImportManager(context, repository, clock, vault)
        val store = PrivacyStore(context, db, files, ReminderScheduler(context, db),
            DayBriefScheduler(context, repository, app.lifeos.planning.EventStore(db, clock)),
            NotificationSettings(context), clock, ProviderSettingsStore(context))
        val file = files.file(UUID.randomUUID().toString())
        val password = "synthetic legacy fixture".toCharArray()
        try {
            val archive = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(archive).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("lifeos.json"))
                zip.write("""{"formatVersion":1,"captures":[{"id":7,"title":"Old note","body":"Fixture","createdAt":3,
                    "updatedAt":3,"source":"Manual note","kind":"NOTE","category":"OTHER","extracted":"","tags":""}],"tasks":[]}"""
                    .encodeToByteArray())
                zip.closeEntry()
            }
            file.parentFile?.mkdirs()
            file.writeBytes(protect(archive.toByteArray(), password))
            val backup = PortableBackup(context, store, vault, db)
            assertEquals(1, backup.restore(backup.preview(files.stagingUri(file.name), password)).captures)
            assertEquals("Old note", db.captures().observeAll().first().single().title)
        } finally {
            password.fill('\u0000')
            file.delete()
            db.close()
        }
    }

    @Test fun interruptedRestoreReclaimsOnlyUnreferencedOriginals() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LifeDatabase::class.java).build()
        val clock = Clock.systemUTC()
        val vault = AttachmentVault(context)
        val repository = LifeRepository(db, clock, context)
        val files = ImportManager(context, repository, clock, vault)
        val store = PrivacyStore(context, db, files, ReminderScheduler(context, db),
            DayBriefScheduler(context, repository, app.lifeos.planning.EventStore(db, clock)),
            NotificationSettings(context), clock, ProviderSettingsStore(context))
        val referenced = UUID.randomUUID().toString()
        val orphan = UUID.randomUUID().toString()
        val pending = File(context.noBackupFilesDir, "portable-restore.pending")
        try {
            val fixture = "Synthetic original".encodeToByteArray()
            vault.write(referenced, fixture)
            vault.write(orphan, fixture)
            db.captures().insert(CapturedItem(title = "Linked original", body = "", createdAt = 1, attachment = referenced))
            pending.writeText("$referenced\n$orphan")
            PortableBackup(context, store, vault, db).recoverInterruptedRestore()
            assertArrayEquals(fixture, vault.read(referenced))
            assertTrue(runCatching { vault.read(orphan) }.isFailure)
            assertFalse(pending.exists())
        } finally {
            pending.delete()
            vault.remove(referenced)
            vault.remove(orphan)
            db.close()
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
