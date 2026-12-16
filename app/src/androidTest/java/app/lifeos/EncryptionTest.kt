package app.lifeos

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.lifeos.data.LifeDatabase
import app.lifeos.data.LifeRepository
import app.lifeos.privacy.EncryptedDatabaseFactory
import java.time.Clock
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class EncryptionTest {
    @Test fun migratesPlaintextDatabaseAndPreservesSearchableRecords() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefix = "synthetic-${UUID.randomUUID()}"
        val plaintextName = "$prefix.db"
        val encryptedName = "$prefix-secure.db"
        val clock = Clock.systemUTC()
        try {
            val old = Room.databaseBuilder(context, LifeDatabase::class.java, plaintextName).build()
            try {
                LifeRepository(old, clock, context).saveNote(null, "Robotics workshop", "Synthetic agenda")
            } finally {
                old.close()
            }
            val secure = Room.databaseBuilder(context, LifeDatabase::class.java, encryptedName)
                .openHelperFactory(EncryptedDatabaseFactory(context, plaintextName)).build()
            try {
                val repository = LifeRepository(secure, clock, context)
                assertEquals("Synthetic agenda", repository.searchCaptures("robot work").first().single().body)
            } finally {
                secure.close()
            }
            assertFalse(context.getDatabasePath(plaintextName).exists())
            val header = ByteArray(16)
            context.getDatabasePath(encryptedName).inputStream().use { it.read(header) }
            assertFalse(header.decodeToString().startsWith("SQLite format"))
        } finally {
            context.deleteDatabase(plaintextName)
            context.deleteDatabase(encryptedName)
        }
    }
}
