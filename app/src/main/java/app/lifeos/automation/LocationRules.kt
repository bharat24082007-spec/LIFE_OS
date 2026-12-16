package app.lifeos.automation

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.android.EntryPointAccessors
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

internal val RuleTrigger.isLocation get() = this == RuleTrigger.ARRIVAL || this == RuleTrigger.DEPARTURE
private const val TRANSITION = "app.lifeos.LOCATION_RULE_TRANSITION"

internal data class LocationZone(val latitude: Double, val longitude: Double, val radius: Float) {
    companion object {
        fun parse(value: String): LocationZone? {
            val parts = value.split(',')
            if (parts.size != 3) return null
            val latitude = parts[0].toDoubleOrNull() ?: return null
            val longitude = parts[1].toDoubleOrNull() ?: return null
            val radius = parts[2].toFloatOrNull() ?: return null
            if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0 || radius !in 100f..10_000f) return null
            return LocationZone(latitude, longitude, radius)
        }
    }
}

class LocationRules @Inject constructor(@param:ApplicationContext private val context: Context) {
    private val client get() = LocationServices.getGeofencingClient(context)

    fun allowed(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
            (Build.VERSION.SDK_INT < 29 ||
                context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED)

    @SuppressLint("MissingPermission")
    suspend fun register(rule: AutomationRule) {
        check(allowed())
        val zone = requireNotNull(LocationZone.parse(rule.locationSpec))
        val fence = Geofence.Builder().setRequestId(rule.id.toString())
            .setCircularRegion(zone.latitude, zone.longitude, zone.radius)
            .setExpirationDuration(Geofence.NEVER_EXPIRE)
            .setTransitionTypes(if (rule.trigger == RuleTrigger.ARRIVAL) Geofence.GEOFENCE_TRANSITION_ENTER
                else Geofence.GEOFENCE_TRANSITION_EXIT)
            .build()
        val request = GeofencingRequest.Builder().setInitialTrigger(0).addGeofence(fence).build()
        val intent = PendingIntent.getBroadcast(context, 0,
            Intent(context, LocationRuleReceiver::class.java).setAction(TRANSITION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        client.addGeofences(request, intent).await()
    }

    suspend fun remove(id: Long) { if (allowed()) client.removeGeofences(listOf(id.toString())).await() }
}

class LocationRuleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TRANSITION || !LocationRules(context).allowed()) return
        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError()) return
        val trigger = when (event.geofenceTransition) {
            Geofence.GEOFENCE_TRANSITION_ENTER -> RuleTrigger.ARRIVAL
            Geofence.GEOFENCE_TRANSITION_EXIT -> RuleTrigger.DEPARTURE
            else -> return
        }
        val ids = event.triggeringGeofences.orEmpty().mapNotNull { it.requestId.toLongOrNull() }.take(100)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val engine = EntryPointAccessors.fromApplication(context, AutomationEntry::class.java).engine()
                ids.forEach { engine.location(it, trigger) }
            } finally { pending.finish() }
        }
    }
}
