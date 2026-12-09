package app.storm.watch

import app.storm.core.WatchSync
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.WearableListenerService

/** Google Play services wakes this when the phone publishes new data, even if the app is closed. */
class SnapshotListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        val payloads = events
            .filter { it.type == DataEvent.TYPE_CHANGED && it.dataItem.uri.path == WatchSync.SNAPSHOT_PATH }
            .mapNotNull { it.dataItem.data }
        events.release()
        var changed = false
        payloads.forEach { if (WatchStore.saveSnapshot(this, it)) changed = true }
        if (changed) WearLink.refreshSurfaces(this)
    }
}
