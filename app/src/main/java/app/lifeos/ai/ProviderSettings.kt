package app.lifeos.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.net.URI
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class ProviderKind(val label: String, val defaultUrl: String, val fixedUrl: Boolean) {
    OFFLINE("Offline", "", true),
    OPENAI("OpenAI", "https://api.openai.com/v1", true),
    GEMINI("Google Gemini", "https://generativelanguage.googleapis.com/v1beta", true),
    COMPATIBLE("OpenAI-compatible", "", false),
    OLLAMA("Ollama", "", false),
    BRIDGE("Paired Ollama", "", true),
    NANO("Gemini Nano", "", true)
}

data class ProviderSettings(
    val kind: ProviderKind = ProviderKind.OFFLINE,
    val url: String = "",
    val model: String = "",
    val timeoutSeconds: Int = 35,
    val shareNotifications: Boolean = false,
    val hasKey: Boolean = false
)

class ProviderConnection(val settings: ProviderSettings, internal val key: String)

internal fun secureEndpoint(value: String): String {
    val cleaned = value.trim().trimEnd('/')
    val uri = runCatching { URI(cleaned) }.getOrNull()
    require(uri != null && uri.scheme.equals("https", ignoreCase = true) &&
        uri.host != null && uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null) {
        "Use an HTTPS base URL without credentials, a query, or a fragment."
    }
    return cleaned
}

@Singleton
class ProviderSettingsStore @Inject constructor(@ApplicationContext context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "ai-provider.v1"))
    private val gate = Mutex()

    suspend fun get(): ProviderConnection = withContext(Dispatchers.IO) { gate.withLock { read() } }

    suspend fun save(candidate: ProviderSettings, suppliedKey: String, clearKey: Boolean) = withContext(Dispatchers.IO) {
        gate.withLock {
            val previous = read()
            val url = if (candidate.kind in setOf(ProviderKind.OFFLINE, ProviderKind.BRIDGE, ProviderKind.NANO)) "" else
                secureEndpoint(if (candidate.kind.fixedUrl) candidate.kind.defaultUrl else candidate.url)
            require(candidate.timeoutSeconds in 5..180) { "Enter a timeout from 5 to 180 seconds." }
            val model = candidate.model.trim()
            require(model.length <= 180 && model.none(Char::isISOControl)) { "Invalid model ID." }
            val sameDestination = previous.settings.kind == candidate.kind && previous.settings.url == url
            val secret = when {
                candidate.kind in setOf(ProviderKind.OFFLINE, ProviderKind.BRIDGE, ProviderKind.NANO) || clearKey -> ""
                suppliedKey.isNotBlank() -> suppliedKey.trim()
                sameDestination -> previous.key
                else -> ""
            }
            require(secret.length <= 512 && secret.all { it in '!'..'~' }) { "Invalid API key." }
            require(candidate.kind !in setOf(ProviderKind.OPENAI, ProviderKind.GEMINI) || secret.isNotEmpty()) {
                "Enter an API key for this provider."
            }
            val settings = candidate.copy(url = url, model = model, hasKey = secret.isNotEmpty())
            write(ProviderConnection(settings, secret))
            settings
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) { gate.withLock { file.delete() } }

    private fun read(): ProviderConnection {
        val raw = try { file.readFully() } catch (e: java.io.FileNotFoundException) {
            if (file.baseFile.exists()) throw e
            return ProviderConnection(ProviderSettings(), "")
        }
        require(raw.size in 29..8192) { "Provider settings are unavailable." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, raw.copyOfRange(0, 12)))
        val json = JSONObject(cipher.doFinal(raw.copyOfRange(12, raw.size)).decodeToString())
        val secret = json.getString("key")
        return ProviderConnection(ProviderSettings(
            ProviderKind.valueOf(json.getString("kind")), json.getString("url"), json.getString("model"),
            json.getInt("timeout"), json.optBoolean("notifications"), secret.isNotEmpty()
        ), secret)
    }

    private fun write(connection: ProviderConnection) {
        val settings = connection.settings
        val json = JSONObject().put("kind", settings.kind.name).put("url", settings.url)
            .put("model", settings.model).put("timeout", settings.timeoutSeconds)
            .put("notifications", settings.shareNotifications).put("key", connection.key)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
        val bytes = cipher.iv + cipher.doFinal(json.toString().encodeToByteArray())
        val output = file.startWrite()
        try {
            output.write(bytes)
            file.finishWrite(output)
        } catch (e: Exception) {
            file.failWrite(output)
            throw e
        }
    }

    private fun key(create: Boolean): SecretKey {
        val alias = "lifeos-ai-provider-v1"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create) { "The provider encryption key is unavailable." }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            generateKey()
        }
    }
}
