package app.storm.watch

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import app.storm.core.WatchSync
import app.storm.core.WatchTask
import app.storm.watch.complication.StormComplicationService
import app.storm.watch.tile.StormTileService
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.tasks.await

/** Watch side of the phone link. */
object WearLink {
    private const val TAG = "StormWatch"

    /**
     * Ticks a task: updates the watch at once, then writes a data item the phone picks up.
     * Data items are queued by Google Play services, so a tick made out of Bluetooth range arrives later.
     */
    suspend fun setCompleted(context: Context, task: WatchTask, completed: Boolean) {
        WatchStore.tick(context, task, completed)
        refreshSurfaces(context)
        runCatching {
            val req = PutDataMapRequest.create(WatchSync.TOGGLE_PREFIX + task.id).apply {
                dataMap.putBoolean("completed", completed)
                dataMap.putLong("at", System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(context).putDataItem(req).await()
        }.onFailure { Log.w(TAG, "Could not queue tick", it) }
    }

    /** Asks the phone to sync with the server and send fresh data. False when no phone is connected. */
    suspend fun requestRefresh(context: Context): Boolean = runCatching {
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        nodes.forEach { Wearable.getMessageClient(context).sendMessage(it.id, WatchSync.REFRESH_PATH, ByteArray(0)).await() }
        nodes.isNotEmpty()
    }.getOrDefault(false)

    /** Reads the latest snapshot straight from the Data Layer (covers updates that arrived while nothing listened). */
    suspend fun loadLatest(context: Context) {
        runCatching {
            val uri = Uri.Builder().scheme(PutDataRequest.WEAR_URI_SCHEME).path(WatchSync.SNAPSHOT_PATH).build()
            val buffer = Wearable.getDataClient(context).getDataItems(uri).await()
            val all = buffer.mapNotNull { it.data }
            buffer.release()
            var changed = false
            all.forEach { if (WatchStore.saveSnapshot(context, it)) changed = true }
            if (changed) refreshSurfaces(context)
        }.onFailure { Log.i(TAG, "No snapshot yet: ${it.message}") }
    }

    /** Redraws the tile and complications with the current data. */
    fun refreshSurfaces(context: Context) {
        runCatching { TileService.getUpdater(context).requestUpdate(StormTileService::class.java) }
        runCatching {
            ComplicationDataSourceUpdateRequester
                .create(context, ComponentName(context, StormComplicationService::class.java))
                .requestUpdateAll()
        }
    }
}
