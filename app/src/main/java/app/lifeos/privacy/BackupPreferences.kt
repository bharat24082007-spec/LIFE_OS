package app.lifeos.privacy

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.lifeos.capture.OcrLanguage
import app.lifeos.capture.ocrPrefs
import app.lifeos.data.Appearance
import app.lifeos.data.InterfaceLanguage
import app.lifeos.data.settings
import app.lifeos.notify.briefData
import app.lifeos.notify.notificationPreferences
import app.lifeos.planning.focusPrefs
import org.json.JSONArray
import kotlinx.coroutines.flow.first
import org.json.JSONObject

internal object BackupPreferences {
    private val appearance = stringPreferencesKey("appearance")
    private val dynamic = booleanPreferencesKey("dynamic_color")
    private val language = stringPreferencesKey("interface_language")
    private val resurfacing = booleanPreferencesKey("memory_resurfacing")
    private val ocr = stringPreferencesKey("language")
    private val morning = intPreferencesKey("morning_minute")
    private val evening = intPreferencesKey("evening_minute")
    private val focus = longPreferencesKey("endsAt")
    private val allowedPackages = stringSetPreferencesKey("allowed_packages")

    suspend fun snapshot(context: Context): JSONObject {
        val display = context.settings.data.first()
        val brief = context.briefData.data.first()
        return JSONObject()
            .put("appearance", display[appearance])
            .put("dynamic", display[dynamic])
            .put("resurfacing", display[resurfacing])
            .put("interfaceLanguage", display[language])
            .put("ocrLanguage", context.ocrPrefs.data.first()[ocr])
            .put("morning", brief[morning])
            .put("evening", brief[evening])
            .put("focusEndsAt", context.focusPrefs.data.first()[focus])
            .put("notificationPackages", JSONArray(context.notificationPreferences.data.first()[allowedPackages].orEmpty().sorted()))
    }

    suspend fun restore(context: Context, settings: JSONObject) {
        context.settings.edit { target ->
            settings.optString("appearance").takeIf { option -> Appearance.entries.any { it.name == option } }
                ?.let { target[appearance] = it }
            if (settings.has("dynamic")) target[dynamic] = settings.getBoolean("dynamic")
            if (settings.has("resurfacing")) target[resurfacing] = settings.getBoolean("resurfacing")
            settings.optString("interfaceLanguage").takeIf { option -> InterfaceLanguage.entries.any { it.name == option } }
                ?.let { target[language] = it }
        }
        settings.optString("ocrLanguage").takeIf { option -> OcrLanguage.entries.any { it.name == option } }
            ?.let { value -> context.ocrPrefs.edit { it[ocr] = value } }
        val now = System.currentTimeMillis()
        settings.optLong("focusEndsAt").takeIf { it in (now + 1)..(now + 3_600_000) }?.let { end ->
            context.focusPrefs.edit { target -> if ((target[focus] ?: 0L) <= now) target[focus] = end }
        }
        val packages = settings.optJSONArray("notificationPackages")
        if (packages != null) {
            val valid = (0 until minOf(packages.length(), 1000)).map(packages::getString)
                .filter { it.matches(Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")) }.toSet()
            context.notificationPreferences.edit { target -> target[allowedPackages] = target[allowedPackages].orEmpty() + valid }
        }
        context.briefData.edit { target ->
            settings.optInt("morning", -2).takeIf { it in -1..1439 }?.let { target[morning] = it }
            settings.optInt("evening", -2).takeIf { it in -1..1439 }?.let { target[evening] = it }
        }
    }
}
