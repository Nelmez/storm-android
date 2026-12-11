package app.storm.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.storm.StormApp
import app.storm.core.SyncOutcome

/** Background round. "Offline" is a success here: the Mac being asleep is normal, the next run retries. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as StormApp
        // Pick up timetable changes from Kreda first, so they go out in this round.
        runCatching { app.container.kreda.importIfDue() }
        val outcome = app.container.sync.syncNow()
        // Keep the next week of reminders topped up even if the app hasn't been opened for days.
        runCatching { app.container.reminders.rescheduleNow() }
        return when (outcome) {
            is SyncOutcome.Done, is SyncOutcome.Offline, SyncOutcome.SignedOut, SyncOutcome.Unauthorized -> Result.success()
        }
    }
}
