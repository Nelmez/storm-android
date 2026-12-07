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
        return when (app.container.sync.syncNow()) {
            is SyncOutcome.Done, is SyncOutcome.Offline, SyncOutcome.SignedOut, SyncOutcome.Unauthorized -> Result.success()
        }
    }
}
