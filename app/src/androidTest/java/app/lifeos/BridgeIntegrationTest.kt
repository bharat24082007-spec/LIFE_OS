package app.lifeos

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import app.lifeos.bridge.BridgeClient
import app.lifeos.capture.ImportManager
import app.lifeos.data.LifeDatabase
import app.lifeos.data.LifeRepository
import app.lifeos.privacy.AttachmentVault
import androidx.room.Room
import java.time.Clock
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class BridgeIntegrationTest {
    @Test fun pairedWindowsFixtureExchangesFilesAndClipboard() = runBlocking {
        val encoded = InstrumentationRegistry.getArguments().getString("bridgeFixture")
        assumeTrue("Requires the Windows TLS fixture", encoded != null)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vault = AttachmentVault(context)
        val bridge = BridgeClient(context, vault)
        val database = Room.inMemoryDatabaseBuilder(context, LifeDatabase::class.java).build()
        val repository = LifeRepository(database, Clock.systemUTC(), context)
        val staging = ImportManager(context, repository, Clock.systemUTC(), vault)
        val outgoing = staging.file(UUID.randomUUID().toString())
        val incoming = staging.file(UUID.randomUUID().toString())
        try {
            val pairing = Base64.decode(checkNotNull(encoded), Base64.URL_SAFE).decodeToString()
            val profile = bridge.pair(pairing)
            assertTrue(bridge.status(profile).name.isNotBlank())
            bridge.send(profile, "clipboard", "Android synthetic clipboard")
            val items = bridge.items(profile)
            assertEquals("Windows synthetic clipboard", items.first { it.kind == "clipboard" }.value)
            val file = items.first { it.kind == "file" }
            incoming.parentFile?.mkdirs()
            bridge.receive(profile, file, staging.stagingUri(incoming.name))
            assertEquals("Windows synthetic file", incoming.readText())
            outgoing.writeText("Android synthetic file")
            bridge.sendFile(profile, staging.stagingUri(outgoing.name))
            assertTrue(bridge.items(profile).none { it.id == file.id })
        } finally {
            bridge.forget()
            outgoing.delete()
            incoming.delete()
            database.close()
        }
    }
}
