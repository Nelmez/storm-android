package app.storm.wear

import app.storm.StormApp
import app.storm.core.WatchSync
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.runBlocking

/** Woken by Google Play services when the watch ticks a task or asks for fresh data, even if Storm is closed. */
class WatchListenerService : WearableListenerService() {
    private val container get() = (application as StormApp).container

    override fun onDataChanged(events: DataEventBuffer) {
        val ticks = events.filter {
            it.type == DataEvent.TYPE_CHANGED && it.dataItem.uri.path?.startsWith(WatchSync.TOGGLE_PREFIX) == true
        }.map { it.freeze() }
        events.release()
        if (ticks.isEmpty()) return
        // Listener callbacks run on a background thread, so blocking here is fine.
        runBlocking { ticks.forEach { container.watch.applyToggle(it) } }
    }

    override fun onMessageReceived(event: MessageEvent) {
        if (event.path != WatchSync.REFRESH_PATH) return
        runBlocking {
            runCatching { container.sync.syncNow() }
            container.watch.publishNow()
        }
    }
}
