package app.lifeos.notify

import android.app.Notification
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.lifeos.data.CaptureKind
import app.lifeos.data.CapturedItem
import app.lifeos.data.LifeRepository
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal val Context.notificationPreferences by preferencesDataStore("notifications")
private val packages = stringSetPreferencesKey("allowed_packages")

@Singleton
class NotificationSettings @Inject constructor(@param:ApplicationContext private val context: Context) {
    val allowed = context.notificationPreferences.data.map { it[packages].orEmpty() }
    suspend fun set(packageName: String, enabled: Boolean) {
        context.notificationPreferences.edit {
            val current = it[packages].orEmpty()
            it[packages] = if (enabled) current + packageName else current - packageName
        }
    }

    suspend fun clearAllowlist() { context.notificationPreferences.edit { it.remove(packages) } }

    fun permitted(): Boolean {
        if (Build.VERSION.SDK_INT < 27) {
            return context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
        }
        return context.getSystemService(android.app.NotificationManager::class.java)
            .isNotificationListenerAccessGranted(android.content.ComponentName(context, NotifyService::class.java))
    }
}

@AndroidEntryPoint
class NotifyService : NotificationListenerService() {
    @Inject lateinit var repository: LifeRepository
    @Inject lateinit var settings: NotificationSettings
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var connected = false

    override fun onListenerConnected() { connected = true }
    override fun onListenerDisconnected() { connected = false }

    override fun onNotificationPosted(event: StatusBarNotification) {
        if (!connected || event.packageName == packageName) return
        val notification = event.notification
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 ||
            notification.flags and Notification.FLAG_ONGOING_EVENT != 0) return
        scope.launch {
            try {
                if (!connected || !settings.permitted()) return@launch
                val allowed = settings.allowed.first()
                if (event.packageName !in allowed) return@launch
                val extras = notification.extras
                val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                val body = (
                    extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                        ?: extras.getCharSequence(Notification.EXTRA_TEXT)
                        ?: extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n")
                    )?.toString().orEmpty()
                if (title.isBlank() && body.isBlank()) return@launch
                val content = title + "\n" + body
                val safetyText = buildList {
                    add(content)
                    listOf(Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT, Notification.EXTRA_SUB_TEXT,
                        Notification.EXTRA_INFO_TEXT, Notification.EXTRA_SUMMARY_TEXT).forEach { key ->
                        extras.getCharSequence(key)?.let { add(it.toString()) }
                    }
                    extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { add(it.toString()) }
                }.joinToString("\n")
                if (!NotificationPolicy.accepts(event.packageName, safetyText, allowed,
                        notification.visibility == Notification.VISIBILITY_SECRET)) return@launch
                val sha = MessageDigest.getInstance("SHA-256").digest(
                    (event.packageName + "\n" + content.trim()).encodeToByteArray()
                ).joinToString("") { "%02x".format(it) }
                if (!connected || !settings.permitted() || event.packageName !in settings.allowed.first()) return@launch
                repository.importCapture(CapturedItem(
                    title = title.ifBlank { event.packageName }.take(120), body = body.take(12_000),
                    kind = CaptureKind.NOTIFICATION, createdAt = event.postTime,
                    origin = event.packageName, fingerprint = "notification:$sha"
                ))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // A failed or revoked notification capture is discarded.
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
