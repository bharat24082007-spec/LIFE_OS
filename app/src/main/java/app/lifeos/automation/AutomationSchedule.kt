package app.lifeos.automation

import android.content.Context
import android.os.BatteryManager
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

private const val ReviewWork = "lifeos-rule-review"

class AutomationSchedule @Inject constructor(@param:ApplicationContext private val context: Context) {
    fun update(minutes: Long) {
        val scheduler = WorkManager.getInstance(context)
        if (minutes == 0L) scheduler.cancelUniqueWork(ReviewWork)
        else scheduler.enqueueUniquePeriodicWork(ReviewWork, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<AutomationWorker>(minutes, TimeUnit.MINUTES).build())
    }

    companion object {
        internal fun cadence(rules: List<AutomationRule>): Long {
            val active = rules.filter { it.enabled }
            if (active.any { it.trigger in setOf(RuleTrigger.BATTERY, RuleTrigger.CHARGING) ||
                    it.trigger == RuleTrigger.DAILY && it.schedule.isNotBlank() }) return 15
            if (active.any { it.trigger in setOf(RuleTrigger.DAILY, RuleTrigger.DUE_SOON) }) return 360
            return 0
        }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface AutomationEntry { fun engine(): AutomationEngine }

class AutomationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        return try {
            val engine = EntryPointAccessors.fromApplication(applicationContext, AutomationEntry::class.java).engine()
            if (engine.rules.first().any { it.enabled && it.trigger in setOf(RuleTrigger.DAILY,
                    RuleTrigger.DUE_SOON, RuleTrigger.BATTERY, RuleTrigger.CHARGING) }) {
                val power = applicationContext.getSystemService(BatteryManager::class.java)
                val battery = power.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }
                engine.review(battery, power.isCharging)
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) { Result.retry() }
    }
}
