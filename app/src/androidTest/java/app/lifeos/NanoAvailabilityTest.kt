package app.lifeos

import androidx.test.platform.app.InstrumentationRegistry
import app.lifeos.ai.NanoRuntime
import app.lifeos.ai.AiGrounding
import app.lifeos.ai.MemoryRetriever
import app.lifeos.ai.RemoteAi
import app.lifeos.ai.RuleBasedProvider
import app.lifeos.bridge.BridgeClient
import app.lifeos.privacy.AttachmentVault
import app.lifeos.ai.NanoStatus
import app.lifeos.ai.ProviderKind
import app.lifeos.ai.ProviderSettings
import app.lifeos.ai.ProviderSettingsStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NanoAvailabilityTest {
    @Test fun checksDeviceSupportWithoutDownloadingAnything() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = ProviderSettingsStore(context)
        val previous = store.get()
        try {
            val saved = store.save(ProviderSettings(kind = ProviderKind.NANO), "", false)
            assertEquals(ProviderKind.NANO, saved.kind)
            assertTrue(saved.url.isEmpty() && !saved.hasKey)
            val runtime = NanoRuntime()
            val grounding = AiGrounding(emptyList(), emptyList(), 0)
            val retrieval = object : MemoryRetriever {
                override suspend fun retrieve(question: String) = grounding
            }
            val assistant = RemoteAi(store, retrieval, BridgeClient(context, AttachmentVault(context)), runtime)
            if (runtime.status() == NanoStatus.AVAILABLE) {
                assertTrue(assistant.prepare("What tasks are due today?")?.local == true)
            } else {
                assertTrue(runCatching { assistant.prepare("What tasks are due today?") }.isFailure)
                assertEquals("I found no tasks matching that request.",
                    RuleBasedProvider().answer("What tasks are due today?", grounding).answer)
            }
        } finally {
            store.save(previous.settings, previous.key, !previous.settings.hasKey)
        }
    }
}
