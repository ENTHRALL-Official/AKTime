package ru.aktime.core.data

import android.content.Context
import androidx.work.*
import kotlinx.coroutines.flow.first
import ru.aktime.core.common.MoscowClock
import ru.aktime.core.model.*
import ru.aktime.core.preferences.Personalization
import java.util.concurrent.TimeUnit

interface SyncHost {
    val repository: ScheduleRepository
    val preferences: Personalization
}

class SyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val host = applicationContext as SyncHost
        val success = if (inputData.getBoolean("catalog", false)) host.repository.refreshCatalog() else {
            val group = host.preferences.flow.first().group
            val monday = MoscowClock.now().toLocalDate().monday()
            group.isEmpty() || host.repository.refresh(group, listOf(monday, monday.plusWeeks(1)), true)
        }
        return if (success) Result.success() else Result.retry()
    }

    companion object {
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        fun schedule(context: Context) {
            listOf("catalog" to 24L, "weeks" to 6L).forEach { (name, hours) ->
                val request = PeriodicWorkRequestBuilder<SyncWorker>(hours, TimeUnit.HOURS)
                    .setInputData(workDataOf("catalog" to (name == "catalog")))
                    .setConstraints(online).build()
                WorkManager.getInstance(context).enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.KEEP, request)
            }
        }
        fun onSelection(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork("selected", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(online).build())
        }
    }
}
