package app.lifeos

import androidx.test.platform.app.InstrumentationRegistry
import app.lifeos.data.InterfaceLanguage
import app.lifeos.ui.localizedResources
import org.junit.Assert.assertEquals
import org.junit.Test

class InterfaceLanguageTest {
    @Test fun resolvesSelectedLanguageIndependentlyOfDeviceLocale() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val before = context.resources.configuration.locales
        assertEquals("Today", localizedResources(context, InterfaceLanguage.ENGLISH).getString(R.string.nav_today))
        assertEquals("आज", localizedResources(context, InterfaceLanguage.HINDI).getString(R.string.nav_today))
        assertEquals("ఈ రోజు", localizedResources(context, InterfaceLanguage.TELUGU).getString(R.string.nav_today))
        assertEquals(before, context.resources.configuration.locales)
    }
}
