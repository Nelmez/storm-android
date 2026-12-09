package app.storm

import android.app.Application
import androidx.lifecycle.ProcessLifecycleOwner
import app.storm.data.Repository
import app.storm.data.RoomLocalStore
import app.storm.data.Settings
import app.storm.data.StormDatabase
import app.storm.drive.DriveFiles
import app.storm.drive.OfflineFiles
import app.storm.drive.PhotoBackup
import app.storm.drive.Thumbnails
import app.storm.reminders.ReminderScheduler
import app.storm.update.Updater
import app.storm.sync.SyncController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Hand-written dependency container; the app is small enough not to need a DI library. */
class AppContainer(app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = StormDatabase.open(app)
    val settings = Settings(app)
    val sync = SyncController(app, RoomLocalStore(db), settings, scope)
    val repo = Repository(db.dao(), sync, scope)
    val reminders = ReminderScheduler(app, repo, settings)
    val offline = OfflineFiles(app, repo, sync)
    val drive = DriveFiles(app, repo, sync, offline)
    val photoBackup = PhotoBackup(app, repo, sync)
    val thumbs = Thumbnails(app, sync, drive, photoBackup)
    val updater = Updater(app, settings)
}

class StormApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.reminders.start(container.scope)
        ProcessLifecycleOwner.get().lifecycle.addObserver(container.sync)
        container.sync.schedulePeriodic()
        container.offline.start(container.scope)
        container.photoBackup.schedule()
    }
}
