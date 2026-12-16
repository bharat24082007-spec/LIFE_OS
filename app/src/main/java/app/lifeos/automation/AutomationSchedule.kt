package app.lifeos.automation

import android.content.Context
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

class AutomationSchedule @Inject constructor(@param:ApplicationContext private val context: Context) {
    fun enqueue() {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "lifeos-rule-review", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<AutomationWorker>(6, TimeUnit.HOURS).build()
        )
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface AutomationEntry { fun engine(): AutomationEngine }

class AutomationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        return try {
            val engine = EntryPointAccessors.fromApplication(applicationContext, AutomationEntry::class.java).engine()
            if (engine.rules.first().any { it.enabled && it.trigger in setOf(RuleTrigger.DAILY, RuleTrigger.DUE_SOON) }) engine.review()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) { Result.retry() }
    }
}
