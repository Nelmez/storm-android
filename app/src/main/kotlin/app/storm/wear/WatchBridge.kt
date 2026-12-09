package app.storm.wear

import android.content.Context
import android.util.Log
import app.storm.core.Collections
import app.storm.core.WatchSync
import app.storm.core.jsonOf
import app.storm.data.Repository
import app.storm.data.Settings
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.time.Instant
import java.time.ZoneId

/**
 * Phone side of the watch link (Wearable Data Layer, works over Bluetooth or Wi-Fi, no server login on the watch).
 * Publishes a [app.storm.core.WatchSnapshot] whenever the local database changes, and applies the task ticks the
 * watch sends back. On a phone without a paired watch every call here fails quietly.
 */
class WatchBridge(private val context: Context, private val repo: Repository, private val settings: Settings) {
    private val data by lazy { Wearable.getDataClient(context) }
    private var lastSent: ByteArray? = null

    private val version: Int by lazy {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt() }.getOrDefault(0)
    }

    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope) {
        scope.launch {
            combine(repo.tasks, repo.events, repo.projects, settings.account) { t, e, p, a ->
                WatchSync.build(t, e, p, Instant.now(), ZoneId.systemDefault(), version, a.token != null)
            }.debounce(800).collect { publish(WatchSync.encode(it)) }
        }
    }

    /** Builds and sends a fresh snapshot now (the watch asked for one), even if nothing changed. */
    suspend fun publishNow() {
        val s = WatchSync.build(
            repo.tasks.first(), repo.events.first(), repo.projects.first(),
            Instant.now(), ZoneId.systemDefault(), version, settings.token != null,
        )
        lastSent = null
        publish(WatchSync.encode(s))
    }

    private suspend fun publish(bytes: ByteArray) {
        if (lastSent?.contentEquals(bytes) == true) return
        runCatching {
            val req = PutDataRequest.create(WatchSync.SNAPSHOT_PATH).setData(bytes).setUrgent()
            data.putDataItem(req).await()
            lastSent = bytes
        }.onFailure { Log.i(TAG, "Watch not reachable: ${it.message}") }
    }

    /** A tick from the watch: /storm/toggle/<taskId> with "completed". */
    suspend fun applyToggle(event: DataEvent) {
        val item = event.dataItem
        val id = item.uri.path?.removePrefix(WatchSync.TOGGLE_PREFIX)?.takeIf { it.isNotBlank() } ?: return
        val completed = DataMapItem.fromDataItem(item).dataMap.getBoolean("completed", true)
        runCatching { repo.update(Collections.TASKS, id, jsonOf("completed" to completed)) }
            .onFailure { Log.w(TAG, "Could not apply watch tick for $id", it) }
        // Done with it; the next snapshot tells the watch the result.
        runCatching { data.deleteDataItems(item.uri).await() }
    }

    companion object {
        private const val TAG = "StormWatch"
    }
}
