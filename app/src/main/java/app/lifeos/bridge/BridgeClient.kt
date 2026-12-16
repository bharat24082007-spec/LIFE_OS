package app.lifeos.bridge

import android.content.Context
import android.net.Uri
import android.util.Base64
import app.lifeos.ai.secureEndpoint
import app.lifeos.privacy.AttachmentVault
import app.lifeos.privacy.AttachmentLimit
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.net.URI
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

private const val ProfileFile = "6a419377-3d93-4e60-a37a-b0c45052cb69"
private val Json = "application/json".toMediaType()
private val Binary = "application/octet-stream".toMediaType()

data class BridgeProfile(val url: String, val pin: String, internal val token: String)
data class BridgeStatus(val name: String, val battery: Int?, val charging: Boolean?, val available: Long, val ollama: Boolean, val connectedAt: Long?)
data class BridgeItem(val id: String, val kind: String, val value: String, val checksum: String, val size: Long)

@Singleton
class BridgeClient @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val vault: AttachmentVault
) {
    suspend fun paired(): BridgeProfile? = withContext(Dispatchers.IO) {
        val value = try { vault.read(ProfileFile) } catch (_: IOException) { return@withContext null }
        try {
            val json = JSONObject(value.decodeToString())
            BridgeProfile(bridgeUrl(json.getString("url")), validPin(json.getString("pin")), json.getString("token"))
        } finally { value.fill(0) }
    }

    suspend fun pair(payload: String): BridgeProfile {
        require(payload.length <= 4096)
        val json = JSONObject(payload)
        val url = bridgeUrl(json.getString("url"))
        val pin = validPin(json.getString("sha256"))
        val code = json.getString("code")
        require(code.matches(Regex("[A-Za-z0-9_-]{24,64}")))
        val draft = BridgeProfile(url, pin, "")
        val body = JSONObject().put("code", code).put("name", android.os.Build.MODEL.take(80))
        val result = request(draft, "pair", body).let { JSONObject(it.decodeToString()) }
        val token = result.getString("token")
        require(token.matches(Regex("[A-Za-z0-9_-]{32,80}")))
        val profile = BridgeProfile(url, pin, token)
        withContext(Dispatchers.IO) {
            val bytes = JSONObject().put("url", url).put("pin", pin).put("token", token).toString().encodeToByteArray()
            try { vault.write(ProfileFile, bytes) } finally { bytes.fill(0) }
        }
        return profile
    }

    suspend fun forget() = withContext(Dispatchers.IO) { vault.remove(ProfileFile) }

    suspend fun status(profile: BridgeProfile): BridgeStatus {
        val json = JSONObject(request(profile, "status").decodeToString())
        return BridgeStatus(json.getString("name").take(120), json.optInt("battery", -1).takeIf { it in 0..100 },
            json.optBoolean("charging").takeUnless { json.isNull("charging") },
            json.getLong("available"), json.optBoolean("ollama"),
            json.optLong("connectedAt").takeIf { it in 1..253_402_300_799L }?.times(1000))
    }

    suspend fun items(profile: BridgeProfile): List<BridgeItem> {
        val entries = JSONArray(request(profile, "items").decodeToString())
        return (0 until minOf(32, entries.length())).mapNotNull {
            val item = entries.getJSONObject(it)
            val id = item.getString("id")
            if (!id.matches(Regex("[a-f0-9]{32}"))) return@mapNotNull null
            BridgeItem(id, item.getString("kind"), item.getString("value").take(65_536),
                item.optString("sha256"), item.optLong("size"))
        }
    }

    suspend fun send(profile: BridgeProfile, kind: String, text: String) {
        require(kind in setOf("clipboard", "link") && text.encodeToByteArray().size <= 16_384)
        if (kind == "link") require(validLink(text))
        request(profile, "text", JSONObject().put("kind", kind).put("value", text))
    }

    suspend fun sendFile(profile: BridgeProfile, uri: Uri) {
        val (name, bytes) = withContext(Dispatchers.IO) {
            require(uri.scheme == "content")
            val filename = context.contentResolver.query(uri,
                arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Attachment"
            val stream = context.contentResolver.openInputStream(uri) ?: throw IOException("File unavailable")
            filename to stream.use { bounded(it, AttachmentLimit) }
        }
        try {
            val encoded = Base64.encodeToString(name.take(120).encodeToByteArray(), Base64.NO_WRAP)
            val req = builder(profile, "file").header("X-Name", encoded).header("X-Sha256", hash(bytes))
                .post(bytes.toRequestBody(Binary)).build()
            execute(profile, req, 8192)
        } finally { bytes.fill(0) }
    }

    suspend fun receive(profile: BridgeProfile, item: BridgeItem, destination: Uri) {
        require(item.kind == "file" && item.size in 0..AttachmentLimit.toLong())
        require(destination.scheme == "content" && item.id.matches(Regex("[a-f0-9]{32}")))
        val data = execute(profile, builder(profile, "files/${item.id}").build(), AttachmentLimit)
        try {
            require(data.size.toLong() == item.size && MessageDigest.isEqual(hash(data).encodeToByteArray(), item.checksum.encodeToByteArray()))
            withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(destination, "wt")?.use { it.write(data) }
                    ?: throw IOException("Destination unavailable")
            }
            acknowledge(profile, item)
        } finally { data.fill(0) }
    }

    suspend fun acknowledge(profile: BridgeProfile, item: BridgeItem) {
        require(item.id.matches(Regex("[a-f0-9]{32}")))
        request(profile, "ack/${item.id}", JSONObject())
    }

    private suspend fun request(profile: BridgeProfile, path: String, payload: JSONObject? = null): ByteArray {
        val req = builder(profile, path)
        payload?.let { req.post(it.toString().toRequestBody(Json)) }
        return execute(profile, req.build(), 256 * 1024)
    }

    private fun builder(profile: BridgeProfile, path: String): Request.Builder =
        Request.Builder().url(profile.url.toHttpUrl().newBuilder().addPathSegments(path).build()).apply {
            if (profile.token.isNotEmpty()) header("Authorization", "Bearer ${profile.token}")
        }

    private suspend fun execute(profile: BridgeProfile, request: Request, bound: Int): ByteArray =
        suspendCancellableCoroutine { continuation ->
            val call = pinnedBridgeHttp(profile.pin).newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(IOException("Bridge connection failed"))
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = response.use {
                        runCatching {
                            if (!response.isSuccessful) throw IOException("Bridge returned HTTP ${response.code}")
                            bounded(response.body.byteStream(), bound)
                        }
                    }
                    if (continuation.isActive) continuation.resumeWith(result)
                }
            })
        }
}

// Pairing authenticates an exact leaf certificate fingerprint inside a user-reviewed payload.
@android.annotation.SuppressLint("CustomX509TrustManager")
internal fun pinnedBridgeHttp(pin: String): OkHttpClient {
    val expected = validPin(pin)
    val trust = object : X509TrustManager {
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
            throw CertificateException("Client certificate not expected")
        }
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            val certificate = chain.firstOrNull() ?: throw CertificateException("Missing certificate")
            certificate.checkValidity()
            if (!MessageDigest.isEqual(hash(certificate.encoded).encodeToByteArray(), expected.encodeToByteArray())) {
                throw CertificateException("Bridge certificate does not match the pairing payload")
            }
        }
    }
    val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
    return OkHttpClient.Builder().sslSocketFactory(tls.socketFactory, trust)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .callTimeout(90, TimeUnit.SECONDS).build()
}

internal fun bridgeUrl(url: String): String {
    val clean = secureEndpoint(url)
    val uri = URI(clean)
    val host = requireNotNull(uri.host)
    val segments = host.split('.').mapNotNull(String::toIntOrNull)
    require(uri.path.isNullOrEmpty() && uri.port in 1024..65535 &&
        segments.size == 4 && segments.all { it in 0..255 } &&
        host == segments.joinToString(".") &&
        (segments[0] in setOf(10, 127) || segments[0] == 172 && segments[1] in 16..31 ||
            segments[0] == 192 && segments[1] == 168 || segments[0] == 169 && segments[1] == 254))
    return clean
}

internal fun validLink(value: String): Boolean = runCatching {
    val uri = URI(value)
    uri.scheme.lowercase() in setOf("https", "http") && uri.host != null && uri.rawUserInfo == null
}.getOrDefault(false)

private fun validPin(pin: String): String = pin.lowercase().also { require(it.matches(Regex("[a-f0-9]{64}"))) }
private fun hash(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

private fun bounded(stream: java.io.InputStream, max: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val size = stream.read(buffer)
        if (size == -1) break
        if (output.size() + size > max) throw IOException("Transfer exceeded its limit")
        output.write(buffer, 0, size)
    }
    return output.toByteArray()
}
