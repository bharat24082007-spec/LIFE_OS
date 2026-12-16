package app.lifeos

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import app.lifeos.ai.AiResponse
import app.lifeos.ai.ConversationStore
import app.lifeos.ai.ProviderKind
import app.lifeos.ai.Reference
import app.lifeos.ai.parseChunk
import app.lifeos.ai.secureEndpoint
import app.lifeos.data.ConversationMigration
import app.lifeos.data.IntelligenceMigration
import app.lifeos.data.AutomationMigration
import app.lifeos.data.EventMigration
import app.lifeos.data.LocationRuleMigration
import app.lifeos.data.LifeDatabase
import app.lifeos.privacy.EncryptedDatabaseFactory
import java.time.Clock
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiUpgradeTest {
    @Test fun migratesVersionThreeRecordsAndPersistsConversation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "lifeos-v3-${UUID.randomUUID()}"
        val legacy = "$name.db"
        val encrypted = "$name-secure.db"
        val schema = InstrumentationRegistry.getInstrumentation().context.assets
            .open("app.lifeos.data.LifeDatabase/3.json").bufferedReader()
            .use { JSONObject(it.readText()).getJSONObject("database") }
        val original = context.getDatabasePath(legacy)
        original.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(original, null).use { db ->
            objects(schema.getJSONArray("entities")).forEach { entity ->
                val table = entity.getString("tableName")
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                objects(entity.optJSONArray("indices") ?: JSONArray()).forEach { index ->
                    db.execSQL(index.getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            (0 until setup.length()).forEach { db.execSQL(setup.getString(it)) }
            db.version = 3
            db.execSQL("INSERT INTO captures (id,title,body,createdAt,updatedAt,favorite,archived) VALUES (1,'Migration fixture','planetarium',20,20,0,0)")
            db.execSQL("INSERT INTO capture_search(capture_search) VALUES ('rebuild')")
        }
        val database = Room.databaseBuilder(context, LifeDatabase::class.java, encrypted)
            .openHelperFactory(EncryptedDatabaseFactory(context, legacy)).addMigrations(ConversationMigration, IntelligenceMigration, AutomationMigration, EventMigration, LocationRuleMigration).build()
        try {
            assertEquals("Migration fixture", database.captures().get(1)?.title)
            val store = ConversationStore(database, Clock.systemUTC())
            val ref = Reference(1, "Migration fixture", false)
            val id = store.append(null, "Find the fixture", AiResponse("Found [1]", listOf(ref)), "Offline")
            store.rename(id, "Planetarium notes")
            assertEquals("Planetarium notes", store.conversations.first().single().title)
            assertEquals(listOf(ref), store.turns(id).first().single().references())
            store.delete(id)
            assertTrue(store.turns(id).first().isEmpty())
        } finally {
            database.close()
            context.deleteDatabase(legacy)
            context.deleteDatabase(encrypted)
        }
    }

    @Test fun readsProviderStreamsAndRejectsUnsafeDestinations() {
        val openAi = JSONObject("""{"choices":[{"delta":{"content":"Hello"}}]}""")
        val gemini = JSONObject("""{"candidates":[{"content":{"parts":[{"text":"thinking","thought":true},{"text":"Hello"}]}}]}""")
        val ollama = JSONObject("""{"message":{"content":"Hello"},"done":false}""")
        assertEquals("Hello", parseChunk(ProviderKind.OPENAI, openAi))
        assertEquals("Hello", parseChunk(ProviderKind.GEMINI, gemini))
        assertEquals("Hello", parseChunk(ProviderKind.OLLAMA, ollama))
        listOf("http://example.org", "https://user:token@example.org", "https://example.org?v=secret").forEach {
            assertTrue(runCatching { secureEndpoint(it) }.isFailure)
        }
    }

    private fun objects(array: JSONArray) = (0 until array.length()).map(array::getJSONObject)
}
