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
import app.storm.kreda.KredaImporter
import app.storm.reminders.ReminderScheduler
import app.storm.update.Updater
import app.storm.wear.WatchBridge
import app.storm.sync.SyncController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.storm.weather.WeatherStore
import app.storm.widget.updateWidgets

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
    val watch = WatchBridge(app, repo, settings)
    val weather = WeatherStore(app)
    val kreda = KredaImporter(app, repo)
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
        container.watch.start(container.scope)
        container.offline.start(container.scope)
        container.photoBackup.schedule()
        container.kreda.start(container.scope)
        // Fresh weather whenever the app comes to the front (at most every 30 minutes, see WeatherStore).
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { container.scope.launch { container.weather.refresh() } }
        })
        keepWidgetsCurrent()
    }

    /** Home screen widgets redraw shortly after anything they show changes (tasks, events, weather, theme). */
    @OptIn(FlowPreview::class)
    private fun keepWidgetsCurrent() {
        val c = container
        container.scope.launch {
            combine(c.repo.tasks, c.repo.events, c.repo.projects, c.weather.forecast, c.settings.theme) { a, b, p, w, t -> listOf(a, b, p, w, t) }
                .drop(1)
                .debounce(1_500)
                .collect { updateWidgets(this@StormApp) }
        }
    }
}
