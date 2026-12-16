package app.lifeos.privacy

import android.content.Context
import android.database.sqlite.SQLiteDatabase as FrameworkDatabase
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import net.zetetic.database.Logger
import net.zetetic.database.NoopTarget
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

private const val KEY_ALIAS = "lifeos-database-wrapper-v1"
private const val WRAPPED_KEY = "lifeos-database-key.v1"
private const val IV_BYTES = 12
private val databaseInit = Any()

class EncryptedDatabaseFactory(
    private val context: Context,
    private val oldName: String = "lifeos.db"
) : SupportSQLiteOpenHelper.Factory {
    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper =
        object : SupportSQLiteOpenHelper {
            private var opened: SupportSQLiteOpenHelper? = null
            private var wal = false
            override val databaseName get() = configuration.name
            override val writableDatabase: SupportSQLiteDatabase get() = helper().writableDatabase
            override val readableDatabase: SupportSQLiteDatabase get() = helper().readableDatabase

            override fun setWriteAheadLoggingEnabled(enabled: Boolean) = synchronized(databaseInit) {
                wal = enabled
                opened?.setWriteAheadLoggingEnabled(enabled)
                Unit
            }

            override fun close() = synchronized(databaseInit) {
                opened?.close()
                opened = null
            }

            private fun helper(): SupportSQLiteOpenHelper = synchronized(databaseInit) {
                opened?.let { return@synchronized it }
                System.loadLibrary("sqlcipher")
                Logger.setTarget(NoopTarget())
                val target = context.getDatabasePath(checkNotNull(configuration.name))
                val legacy = context.getDatabasePath(oldName)
                val key = databasePassphrase(context, target.exists())
                if (legacy.isFile && !target.isFile) migrateLegacy(legacy, target, key)
                val delegate = SupportOpenHelperFactory(key).create(configuration)
                try {
                    delegate.setWriteAheadLoggingEnabled(wal)
                    delegate.writableDatabase
                } catch (failure: Exception) {
                    delegate.close()
                    throw failure
                }
                if (legacy.isFile) check(FrameworkDatabase.deleteDatabase(legacy)) { "Could not remove the old database" }
                opened = delegate
                delegate
            }
        }
}

private fun migrateLegacy(legacy: File, target: File, password: ByteArray) {
    val temporary = File(target.parentFile, target.name + ".import")
    FrameworkDatabase.deleteDatabase(temporary)
    val flags = SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS
    SQLiteDatabase.openDatabase(legacy.path, null, flags or SQLiteDatabase.CREATE_IF_NECESSARY).use { original ->
        original.execSQL(
            "ATTACH DATABASE ? AS encrypted KEY ?",
            arrayOf(temporary.absolutePath, password.decodeToString())
        )
        original.rawQuery("SELECT sqlcipher_export('encrypted')", emptyArray<String>()).use {
            check(it.moveToFirst()) { "Could not copy the database" }
        }
        original.execSQL("PRAGMA encrypted.user_version = ${original.version}")
        original.execSQL("DETACH DATABASE encrypted")
    }
    SQLiteDatabase.openDatabase(temporary.path, password, null, flags, null).use { copied ->
        copied.rawQuery("PRAGMA integrity_check", emptyArray<String>()).use {
            check(it.moveToFirst() && it.getString(0) == "ok") { "Could not verify the converted database" }
        }
    }
    Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
}

private fun databasePassphrase(context: Context, existingDatabase: Boolean): ByteArray {
    val storage = AtomicFile(File(context.noBackupFilesDir, WRAPPED_KEY))
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    val wrapped = storage.baseFile.isFile
    if (existingDatabase && !wrapped) error("Database key is missing")
    val aliasKey = store.getKey(KEY_ALIAS, null) as? SecretKey
    if (wrapped && aliasKey == null) error("Database wrapping key is unavailable")
    val key = aliasKey ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
        init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        generateKey()
    }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    if (wrapped) {
        val bytes = storage.readFully()
        require(bytes.size > IV_BYTES + 16)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes.copyOfRange(0, IV_BYTES)))
        return cipher.doFinal(bytes.copyOfRange(IV_BYTES, bytes.size))
    }
    val random = ByteArray(32).also(SecureRandom()::nextBytes)
    val passphrase = Base64.encode(random, Base64.NO_WRAP)
    random.fill(0)
    cipher.init(Cipher.ENCRYPT_MODE, key)
    check(cipher.iv.size == IV_BYTES)
    val stream = storage.startWrite()
    try {
        stream.write(cipher.iv)
        stream.write(cipher.doFinal(passphrase))
        storage.finishWrite(stream)
    } catch (e: Exception) {
        storage.failWrite(stream)
        passphrase.fill(0)
        throw e
    }
    return passphrase
}
