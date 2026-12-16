package app.lifeos

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import app.lifeos.capture.ImportManager
import app.lifeos.ai.ProviderSettingsStore
import app.lifeos.capture.ImportEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import app.lifeos.data.LifeDatabase
import app.lifeos.data.LifeRepository
import app.lifeos.data.Priority
import app.lifeos.notify.DayBriefScheduler
import app.lifeos.notify.NotificationSettings
import app.lifeos.notify.ReminderScheduler
import app.lifeos.privacy.PrivacyStore
import app.lifeos.privacy.AttachmentVault
import java.time.Clock
import java.util.UUID
import java.util.zip.ZipFile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformTest {
    @Test fun capturesAllowlistedNotificationsAndStopsAfterRevocation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = NotificationSettings(context)
        val repository = EntryPointAccessors.fromApplication(context, ImportEntryPoint::class.java).repository()
        val component = "${context.packageName}/.notify.NotifyService"
        val shellPackage = "com.android.shell"
        val wasAllowed = shellPackage in settings.allowed.first()
        val originallyGranted = settings.permitted()
        val title = "SyntheticScience${System.nanoTime()}"
        try {
            settings.set(shellPackage, true)
            shell("cmd notification allow_listener $component")
            withTimeout(8_000) {
                while (!settings.permitted()) delay(100)
            }
            withTimeout(12_000) {
                while (repository.captures.first().none { it.title == title }) {
                    shell("cmd notification post --title $title lifeos-synthetic AstronomyAgenda")
                    delay(700)
                }
            }
            shell("cmd notification post --title ${title}Sensitive lifeos-synthetic OTP")
            delay(650)
            assertTrue(repository.captures.first().none { it.title == "${title}Sensitive" })
            shell("cmd notification disallow_listener $component")
            withTimeout(8_000) {
                while (settings.permitted()) delay(100)
            }
            shell("cmd notification post --title ${title}Revoked lifeos-synthetic AstronomyReminder")
            delay(650)
            assertTrue(repository.captures.first().none { it.title == "${title}Revoked" })
        } finally {
            shell("cmd notification " + if (originallyGranted) "allow_listener $component" else "disallow_listener $component")
            settings.set(shellPackage, wasAllowed)
            repository.captures.first().filter { it.title.startsWith(title) }.forEach {
                repository.trash(it.id)
                repository.purge(it.id)
            }
        }
    }

    private fun shell(command: String): String {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        return ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use {
            it.bufferedReader().readText()
        }
    }

    @Test fun schedulesPublishesAndSnoozesATaskReminder() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        if (Build.VERSION.SDK_INT >= 33) {
            val shell = InstrumentationRegistry.getInstrumentation().uiAutomation
            ParcelFileDescriptor.AutoCloseInputStream(
                shell.executeShellCommand("pm grant ${context.packageName} ${Manifest.permission.POST_NOTIFICATIONS}")
            ).use { it.readBytes() }
        }
        val db = Room.inMemoryDatabaseBuilder(context, LifeDatabase::class.java).build()
        val scheduler = ReminderScheduler(context, db)
        val repository = LifeRepository(db, Clock.systemUTC(), context)
        val id = repository.saveTask(null, "Synthetic planetarium reminder", "", "", Priority.NORMAL)
        try {
            val time = System.currentTimeMillis() + 60_000
            scheduler.set(id, time, 0)
            assertEquals(time, db.reminders().get(id)?.nextDelivery)
            scheduler.fire(id, time)
            val notificationManager = context.getSystemService(NotificationManager::class.java)
            assertTrue(scheduler.permissionGranted())
            withTimeout(5_000) {
                while (notificationManager.activeNotifications.none { it.tag == id.toString() }) delay(75)
            }
            scheduler.snooze(id, time)
            assertTrue(checkNotNull(db.reminders().get(id)?.snoozeAt) > time)
        } finally {
            scheduler.cancel(id)
            db.close()
        }
    }

    @Test fun exportsNotesAndTasksWithSourceData() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LifeDatabase::class.java).build()
        val clock = Clock.systemUTC()
        val repository = LifeRepository(db, clock, context)
        val manager = ImportManager(context, repository, clock, AttachmentVault(context))
        val file = manager.file(UUID.randomUUID().toString())
        val store = PrivacyStore(context, db, manager, ReminderScheduler(context, db),
            DayBriefScheduler(context, repository, app.lifeos.planning.EventStore(db, clock)), NotificationSettings(context), clock, ProviderSettingsStore(context))
        try {
            repository.saveNote(null, "Synthetic observatory note", "The west entrance opens at dusk.")
            repository.saveTask(null, "Pack a red flashlight", "", "2027-02-22", Priority.HIGH)
            file.parentFile?.mkdirs()
            store.export(manager.stagingUri(file.name))
            ZipFile(file).use { archive ->
                val json = archive.getInputStream(archive.getEntry("lifeos.json")).bufferedReader().use { JSONObject(it.readText()) }
                assertEquals("Synthetic observatory note", json.getJSONArray("captures").getJSONObject(0).getString("title"))
                assertEquals("Pack a red flashlight", json.getJSONArray("tasks").getJSONObject(0).getString("title"))
            }
        } finally {
            file.delete()
            db.close()
        }
    }
}
