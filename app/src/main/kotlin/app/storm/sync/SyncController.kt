package app.storm.sync

import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import app.storm.core.ApiException
import app.storm.core.OkHttpPocketBase
import app.storm.core.SyncEngine
import app.storm.core.SyncOutcome
import app.storm.data.RoomLocalStore
import app.storm.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit

data class SyncState(
    val running: Boolean = false,
    val lastSuccess: Instant? = null,
    /** Plain-language status for the Settings screen. */
    val message: String = "Not synced yet",
    val needsSignIn: Boolean = false,
)

/**
 * Decides when to sync (SYNC-SPEC.md "Triggers"): app start, app coming to the front, ~1 s after
 * local edits, every 60 s while open, and every 15 min in the background through WorkManager.
 * Guess: realtime (SSE) pokes are not wired up yet; the 60 s loop covers it while the app is open.
 */
class SyncController(
    private val context: Context,
    store: RoomLocalStore,
    private val settings: Settings,
    private val scope: CoroutineScope,
) : DefaultLifecycleObserver {
    private val _state = MutableStateFlow(SyncState())
    val state: StateFlow<SyncState> = _state

    private var cachedApi: OkHttpPocketBase? = null
    private var cachedUrl: String? = null

    /** The client for the current server, or null when signed out. */
    fun api(): OkHttpPocketBase? {
        val account = settings.account.value
        if (account.serverUrl.isBlank() || account.token == null) return null
        if (cachedUrl != account.serverUrl) {
            cachedApi = OkHttpPocketBase(account.serverUrl, { settings.token })
            cachedUrl = account.serverUrl
        }
        return cachedApi
    }

    val engine = SyncEngine(store, { api() })

    private var debounce: Job? = null
    private var foregroundLoop: Job? = null
    private var lastRefresh: Instant = Instant.EPOCH

    /** Ask for a sync soon; edits in quick succession share one round trip. */
    fun requestSync(delayMs: Long = 1_000) {
        debounce?.cancel()
        debounce = scope.launch {
            delay(delayMs)
            syncNow()
        }
    }

    suspend fun syncNow(): SyncOutcome {
        _state.value = _state.value.copy(running = true)
        refreshTokenIfDue()
        val outcome = engine.sync()
        _state.value = when (outcome) {
            is SyncOutcome.Done -> SyncState(
                lastSuccess = Instant.now(),
                message = when {
                    outcome.dropped.isNotEmpty() -> "Up to date, but the server refused ${outcome.dropped.size} change(s): ${outcome.dropped.first()}"
                    outcome.missing.isNotEmpty() -> "Synced, but your Mac's server needs the timetable update (1765300000_storm_timetable.js) " +
                        "before ${outcome.missing.joinToString(" and ")} can sync. They're kept on the phone until then."
                    else -> "Up to date"
                },
            )
            is SyncOutcome.Offline -> _state.value.copy(
                running = false,
                message = "Can't reach your Mac right now. Changes are saved on the phone and will sync later.",
            )
            SyncOutcome.Unauthorized -> {
                settings.clearToken()
                SyncState(message = "Signed out by the server. Sign in again; nothing on the phone was lost.", needsSignIn = true)
            }
            SyncOutcome.SignedOut -> SyncState(message = "Not signed in", needsSignIn = true)
        }
        return outcome
    }

    /** PocketBase tokens expire (7 days by default), so swap for a fresh one about once a day. */
    private suspend fun refreshTokenIfDue() {
        val api = api() ?: return
        if (Duration.between(lastRefresh, Instant.now()) < Duration.ofHours(20)) return
        try {
            val session = api.refresh()
            settings.save(token = session.token)
            lastRefresh = Instant.now()
        } catch (_: IOException) {
            // Offline: try again next round.
        } catch (_: ApiException) {
            // A refused refresh shows up as Unauthorized in the sync round itself.
        }
    }

    suspend fun signIn(serverUrl: String, email: String, password: String): Result<Unit> = runCatching {
        val url = OkHttpPocketBase.normalizeUrl(serverUrl)
        val session = OkHttpPocketBase(url, { null }).signIn(email.trim(), password)
        settings.save(serverUrl = url, email = email.trim(), token = session.token)
        lastRefresh = Instant.now()
        syncNow()
        Unit
    }

    fun signOut() {
        settings.clearToken()
        _state.value = SyncState(message = "Signed out. Your data stays on this phone.", needsSignIn = true)
    }

    suspend fun downloadEverythingAgain() {
        engine.resetCursors()
        syncNow()
    }

    // ---------- Foreground loop (app visible) ----------

    override fun onStart(owner: LifecycleOwner) {
        foregroundLoop?.cancel()
        foregroundLoop = scope.launch {
            while (isActive) {
                syncNow()
                delay(60_000)
            }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        foregroundLoop?.cancel()
        // Push anything still queued once the network is there, even if the app is closed.
        WorkManager.getInstance(context).enqueueUniqueWork(
            "storm-sync-once", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(networkConstraint).build(),
        )
    }

    // ---------- Background (WorkManager) ----------

    fun schedulePeriodic() {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "storm-sync-periodic", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).setConstraints(networkConstraint).build(),
        )
    }

    private val networkConstraint = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
}
