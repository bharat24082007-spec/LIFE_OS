package app.lifeos.privacy

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ensureActive

private val sharedGate = Any()
private val Magic = "LIFEATT1".encodeToByteArray()
internal const val AttachmentLimit = 25 * 1024 * 1024

@Singleton
class AttachmentVault @Inject constructor(@param:ApplicationContext private val context: Context) {
    private val directory = File(context.filesDir, "captures")
    private val fileGate get() = sharedGate

    suspend fun migrate(keys: List<String>) {
        keys.forEach { name -> kotlinx.coroutines.currentCoroutineContext().ensureActive(); migrate(name) }
    }

    fun read(name: String): ByteArray = synchronized(fileGate) {
        val file = path(name)
        if (!file.isFile || file.length() !in 1L..(AttachmentLimit + 64L)) throw IOException("Attachment unavailable")
        migrate(name)
        decrypt(name, file.readBytes())
    }

    fun write(name: String, bytes: ByteArray) = synchronized(fileGate) {
        require(bytes.size in 1..AttachmentLimit)
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Attachment storage unavailable")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        cipher.updateAAD(name.encodeToByteArray())
        val target = AtomicFile(path(name))
        val output = target.startWrite()
        try {
            output.write(Magic)
            output.write(cipher.iv)
            output.write(cipher.doFinal(bytes))
            target.finishWrite(output)
        } catch (e: Exception) {
            target.failWrite(output)
            throw e
        }
    }

    fun remove(name: String): Boolean = synchronized(fileGate) {
        val target = path(name)
        if (target.exists() && !target.delete()) return@synchronized false
        AtomicFile(target).delete()
        true
    }

    fun open(name: String): ParcelFileDescriptor = descriptor(read(name))

    fun descriptor(bytes: ByteArray): ParcelFileDescriptor {
        val thread = HandlerThread("lifeos-attachment-reader").apply { start() }
        try {
            return context.getSystemService(StorageManager::class.java).openProxyFileDescriptor(
                ParcelFileDescriptor.MODE_READ_ONLY,
                object : ProxyFileDescriptorCallback() {
                    override fun onGetSize(): Long = bytes.size.toLong()

                    override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
                        if (offset < 0 || offset >= bytes.size) return 0
                        val start = offset.toInt()
                        val length = minOf(size, data.size, bytes.size - start)
                        bytes.copyInto(data, 0, start, start + length)
                        return length
                    }

                    override fun onRelease() {
                        bytes.fill(0)
                        thread.quitSafely()
                    }
                },
                Handler(thread.looper)
            )
        } catch (e: Exception) {
            bytes.fill(0)
            thread.quitSafely()
            throw e
        }
    }

    private fun migrate(name: String) = synchronized(fileGate) {
        val file = path(name)
        if (!file.isFile) return@synchronized
        val prefix = ByteArray(Magic.size)
        val encrypted = file.inputStream().use { it.read(prefix) == prefix.size } && prefix.contentEquals(Magic)
        if (!encrypted) {
            require(file.length() in 1L..AttachmentLimit.toLong())
            val plaintext = file.readBytes()
            try { write(name, plaintext) } finally { plaintext.fill(0) }
        }
    }

    private fun decrypt(name: String, bytes: ByteArray): ByteArray {
        require(bytes.size > Magic.size + 28 && bytes.copyOfRange(0, Magic.size).contentEquals(Magic))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes.copyOfRange(Magic.size, Magic.size + 12)))
        cipher.updateAAD(name.encodeToByteArray())
        return cipher.doFinal(bytes, Magic.size + 12, bytes.size - Magic.size - 12)
    }

    private fun path(name: String): File {
        require(name.matches(Regex("[a-f0-9-]{36}")))
        return File(directory, name)
    }

    private fun key(create: Boolean): SecretKey {
        val alias = "lifeos-original-attachments-v1"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create) { "Attachment encryption key is unavailable" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
    }
}
