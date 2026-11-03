package com.connected.palm.ui

import android.app.Application
import android.database.sqlite.SQLiteException
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.connected.palm.BuildConfig
import com.connected.palm.data.LatencyStats
import com.connected.palm.data.NoBackendTransport
import com.connected.palm.data.QueueCounts
import com.connected.palm.data.RosterRefreshResult
import com.connected.palm.data.SimMode
import com.connected.palm.data.SimulatedCsgTransport
import com.connected.palm.data.SyncEntry
import com.connected.palm.data.SyncRepository
import com.connected.palm.data.SyncRunEntry
import com.connected.palm.data.SyncRunResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.util.Calendar

// Implements: FR-05 (automatic + manual sync, real connectivity), FR-06 (duplicates reconciled in the run
// history), FR-10, NFR-02 (state for the Sync & Stats tab); capture-to-synced latency per
// CSG-Alignment/Evaluation-and-Performance-Targets.

/** "Syncing [sent] of [total]" while a drain is in flight. */
data class SyncProgress(val sent: Int, val total: Int)

/**
 * State for the Sync & Stats tab and the foreground auto-sync loop. SQLite work runs on
 * Dispatchers.IO; Compose state is only written on the main thread (same split SessionViewModel uses).
 * Construction touches no database (the VM is created during composition): the first DB access --
 * including the persisted backend choice and sim mode -- happens in the init coroutine on IO, and the
 * auto-sync loop waits for it ([ready]) so an early tick can't run against the wrong transport.
 *
 * Locking: [syncMutex] only stops two DRAINS overlapping. It is held across the (possibly slow)
 * network send, but nothing else waits on it: [refresh] takes no lock, so the screen stays
 * responsive during a sync. Undo / supersede never conflict with an in-flight batch because
 * SyncRepository claims rows ('sending') before sending and retraction only touches never-sent rows
 * (see SyncRepository), so no lock is shared with SessionViewModel.
 *
 * Auto-sync (FR-05) is a timer while the app is foregrounded ([setForeground], driven by the
 * activity lifecycle in ConnectEdApp), plus an immediate attempt on each resume. The phone's REAL
 * connectivity is observed with a ConnectivityManager default-network callback, registered and
 * unregistered together with the foreground state: with no network nothing is sent and no attempt is
 * burned ([online]); when a network returns an immediate drain runs. The 20 s timer stays as the
 * fallback (it also honours retry backoff). The backend itself is still the on-device
 * SimulatedCsgTransport, whose own Offline dev mode works on top of this. WorkManager is not a
 * dependency and background delivery isn't needed for a classroom phone that is open during lessons.
 */
class SyncViewModel(application: Application) : AndroidViewModel(application) {
    private val sim = SimulatedCsgTransport(application)
    private val repo = SyncRepository(application, sim)
    private val syncMutex = Mutex()

    var counts by mutableStateOf(QueueCounts(0, 0, 0)); private set
    var lastAttemptAt by mutableStateOf<Long?>(null); private set
    var lastOutcome by mutableStateOf<String?>(null); private set
    var syncing by mutableStateOf(false); private set
    /** Batch progress of the drain in flight, else null. */
    var progress by mutableStateOf<SyncProgress?>(null); private set
    /** The phone's real network (ConnectivityManager). Assumed true until/unless the callback says otherwise. */
    var online by mutableStateOf(true); private set
    /** The last drain could not reach the (simulated) service -- distinct from the phone having no network. */
    private var serviceUnreachable by mutableStateOf(false)
    val isOffline: Boolean get() = !online || serviceUnreachable
    var lastSyncedAt by mutableStateOf<Long?>(null); private set
    /** Capture-to-synced latency for rows captured today / in the last 7 days; null = none synced yet. */
    var latencyToday by mutableStateOf<LatencyStats?>(null); private set
    var latencyWeek by mutableStateOf<LatencyStats?>(null); private set
    val runs = mutableStateListOf<SyncRunEntry>()
    /** One-line feedback for the last button press (sync, retry, roster refresh). */
    var message by mutableStateOf<String?>(null); private set
    val failed = mutableStateListOf<SyncEntry>()
    val audit = mutableStateListOf<SyncEntry>()

    /** True = the SIMULATED CSG transport; false = the honest "no backend" stub. Persisted. */
    var useSimulated by mutableStateOf(true); private set
    var simMode by mutableStateOf(SimMode.Online); private set
    /** Records held by the simulated server (its own table, not a cloud count). */
    var serverRecords by mutableIntStateOf(0); private set
    var serverMutations by mutableIntStateOf(0); private set

    val backendDescription: String get() = if (useSimulated) sim.description else NoBackendTransport.description

    private var lastClassId: Long? = null
    private var foreground = false
    private var autoJob: Job? = null
    /** Whether the last drain changed queue/history (full refresh) or not (counts only). */
    private var lastDrainHeavy = true

    /** Completed once the persisted backend choice + sim mode are loaded (success or not). */
    private val ready = CompletableDeferred<Unit>()

    init {
        viewModelScope.launch {
            try {
                val (choice, mode) = withContext(Dispatchers.IO) {
                    runCatching { repo.metaValue(META_BACKEND) }.getOrNull() to runCatching { sim.mode }.getOrNull()
                }
                // The "no backend" stub is a debug-only dev switch; a release build always syncs.
                useSimulated = !BuildConfig.DEBUG || choice != BACKEND_STUB
                mode?.let { simMode = it }
                repo.transport = if (useSimulated) sim else NoBackendTransport
            } finally {
                ready.complete(Unit)
            }
        }
    }

    /** Reloads counts + lists. [classId] scopes the audit list (null = all classes). No lock. */
    fun refresh(classId: Long?) {
        lastClassId = classId
        viewModelScope.launch {
            val snap = try {
                withContext(Dispatchers.IO) {
                    val now = System.currentTimeMillis()
                    Snapshot(
                        repo.counts(), repo.lastAttemptAt(), repo.lastOutcome(), repo.failedEntries(), repo.auditEntries(classId),
                        sim.serverRecordCount(), sim.serverMutationCount(),
                        repo.lastSyncedAt(), repo.latency(startOfToday(now)), repo.latency(now - WEEK_MS), repo.recentRuns(RUNS_SHOWN),
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                message = "Couldn't read the sync queue."
                return@launch
            }
            applyCounts(snap.counts)
            lastAttemptAt = snap.lastAttemptAt
            // "No backend (stub)" can only have been persisted by a debug build; never show it in release.
            lastOutcome = snap.lastOutcome?.takeUnless { !BuildConfig.DEBUG && (it.contains("stub") || it.contains("No backend")) }
            serverRecords = snap.serverRecords; serverMutations = snap.serverMutations
            lastSyncedAt = snap.lastSyncedAt; latencyToday = snap.latencyToday; latencyWeek = snap.latencyWeek
            runs.clear(); runs.addAll(snap.runs)
            failed.clear(); failed.addAll(snap.failed)
            audit.clear(); audit.addAll(snap.audit)
        }
    }

    /** Cheap refresh of just the queue counts (the Attendance sync chip): one grouped COUNT on IO. */
    fun refreshCounts() {
        viewModelScope.launch {
            val c = try {
                withContext(Dispatchers.IO) { repo.counts() }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                return@launch
            }
            applyCounts(c)
        }
    }

    /** Stores fresh counts; with nothing waiting there is nothing "unreachable" to report, so the
     *  offline flag from an earlier failed round is cleared (it is re-set by the next real failure). */
    private fun applyCounts(c: QueueCounts) {
        counts = c
        if (c.pending == 0) serviceUnreachable = false
    }

    /** Foreground on/off from the activity lifecycle: starts/stops the auto-sync timer and the
     *  network callback. */
    fun setForeground(on: Boolean) {
        if (on == foreground) return
        foreground = on
        autoJob?.cancel()
        autoJob = null
        if (on) {
            registerNetworkCallback()
            autoJob = viewModelScope.launch {
                ready.await() // persisted stub/sim choice is applied before the first tick
                while (true) {
                    // A failure in one tick (DB, mapping, refresh) must never end or crash the loop.
                    try {
                        // Stub backend: nothing to drain. runDrain(auto = true) also leaves "last attempt"
                        // untouched when nothing was due.
                        autoDrainAndRefresh()
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                    }
                    delay(AUTO_SYNC_MS)
                }
            }
        } else {
            unregisterNetworkCallback()
        }
    }

    /** Auto tick: a tick that found nothing due (or the phone has no network) refreshes just the counts;
     *  anything that actually touched the queue refreshes the lists, latency and history too. */
    private suspend fun autoDrainAndRefresh() {
        if (!repo.backendConfigured) return
        if (runDrain(wait = false, auto = true) == null) return
        if (lastDrainHeavy) refresh(lastClassId) else refreshCounts()
    }

    // --- real connectivity (FR-05) --------------------------------------------------------------

    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    /** The current default network (callback threads write it, hence volatile). */
    @Volatile private var currentNetwork: Network? = null

    private fun registerNetworkCallback() {
        if (networkCallback != null) return
        val cm = getApplication<Application>().getSystemService(ConnectivityManager::class.java) ?: return
        try {
            // Initial state, so the first tick after a cold start doesn't assume "online" on an airplane-mode phone.
            val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
            currentNetwork = cm.activeNetwork
            online = caps?.hasUsableInternet() ?: false
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { currentNetwork = network }
                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                    currentNetwork = network
                    postOnline(networkCapabilities.hasUsableInternet())
                }
                // A previous default network can be reported lost AFTER its replacement became default;
                // only the current one going away means "no network".
                override fun onLost(network: Network) {
                    if (network == currentNetwork) { currentNetwork = null; postOnline(false) }
                }
            }
            cm.registerDefaultNetworkCallback(callback)
            networkCallback = callback
        } catch (e: RuntimeException) {
            // Missing permission / too many callbacks: fall back to the timer and assume online.
            online = true
        }
    }

    private fun unregisterNetworkCallback() {
        val cb = networkCallback ?: return
        networkCallback = null
        try {
            getApplication<Application>().getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb)
        } catch (e: RuntimeException) {
            // Already unregistered.
        }
    }

    // INTERNET only (not VALIDATED): a LAN / captive Wi-Fi must not read as permanently offline; a real
    // send failure already comes back as SyncRunResult.Offline.
    private fun NetworkCapabilities.hasUsableInternet() =
        hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)

    /** Callback threads are not the main thread: hop over before touching Compose state. */
    private fun postOnline(nowOnline: Boolean) {
        viewModelScope.launch {
            val wasOnline = online
            online = nowOnline
            if (nowOnline && !wasOnline && foreground) {
                // A network just came back: drain immediately instead of waiting for the next tick.
                ready.await()
                try {
                    autoDrainAndRefresh()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                }
            } else if (wasOnline != nowOnline) {
                refreshCounts()
            }
        }
    }

    override fun onCleared() {
        unregisterNetworkCallback()
        super.onCleared()
    }

    /** Manual "Sync now". */
    fun syncNow(classId: Long?) {
        viewModelScope.launch {
            val outcome = runDrain(wait = false)
            message = outcome ?: "A sync is already running."
            refresh(classId)
        }
    }

    /** Re-queues one failed item, or all when [queueId] is null, then drains (waiting for a drain
     *  already in progress rather than silently doing nothing). Always refreshes. */
    fun retryFailed(queueId: Long?, classId: Long?) {
        viewModelScope.launch {
            val n = try {
                withContext(Dispatchers.IO) { repo.retryFailed(queueId) }
            } catch (e: SQLiteException) {
                message = "Couldn't re-queue the failed items."
                refresh(classId)
                return@launch
            }
            message = if (n == 0) "Nothing to retry." else "Re-queued $n item${if (n == 1) "" else "s"}."
            refresh(classId)
            if (n > 0) {
                val outcome = runDrain(wait = true)
                message = "Re-queued $n item${if (n == 1) "" else "s"}. $outcome"
                refresh(classId)
            }
        }
    }

    /** Roster refresh (CSG getClassRoster) for [schoolId]; [onDone] runs on the main thread. */
    fun refreshRoster(schoolId: String?, onDone: () -> Unit) {
        if (schoolId == null) { message = "No school selected."; return }
        viewModelScope.launch {
            message = "Refreshing roster..."
            val result = try {
                withContext(Dispatchers.IO) { repo.refreshRoster(schoolId) }
            } catch (e: SQLiteException) {
                RosterRefreshResult.Failed("Couldn't update the local roster.")
            }
            message = when (result) {
                is RosterRefreshResult.Done ->
                    "Roster refreshed: ${result.classes} classes, ${result.studentsAdded} added, ${result.studentsUpdated} updated."
                is RosterRefreshResult.Failed -> "Roster refresh failed: ${result.message}"
            }
            onDone()
        }
    }

    // --- dev controls (debug builds only; the screen hides them in release) --------------------

    fun chooseSimMode(mode: SimMode) {
        simMode = mode
        viewModelScope.launch { withContext(Dispatchers.IO) { sim.mode = mode } }
    }

    fun chooseSimulated(on: Boolean) {
        useSimulated = on
        repo.transport = if (on) sim else NoBackendTransport
        viewModelScope.launch { withContext(Dispatchers.IO) { repo.setMetaValue(META_BACKEND, if (on) BACKEND_SIM else BACKEND_STUB) } }
    }

    fun resetSimServer() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { sim.resetServer() }
            message = "Simulated server cleared (the local queue is unchanged)."
            refresh(lastClassId)
        }
    }

    /**
     * One drain, serialised by [syncMutex]. [wait] false = skip (null) if one is already running.
     * Returns a one-line outcome. Main-thread entry; the send itself runs on IO with no other lock.
     */
    private suspend fun runDrain(wait: Boolean, auto: Boolean = false): String? {
        ready.await()
        if (wait) syncMutex.lock() else if (!syncMutex.tryLock()) return null
        syncing = true
        val networkOnline = online // read once, on the main thread, before hopping to IO
        try {
            val result = try {
                withContext(Dispatchers.IO) {
                    repo.syncNow(auto = auto, networkAvailable = networkOnline) { sent, total ->
                        viewModelScope.launch { progress = SyncProgress(sent, total) }
                    }
                }
            } catch (e: Exception) {
                // Never let a failure (DB, mapping, transport) escape: this runs inside the
                // viewModelScope auto-sync loop, where an uncaught exception would crash the app.
                if (e is CancellationException) throw e
                return "Sync stopped: ${e.javaClass.simpleName}. Rows stay queued."
            }
            // NothingDue says nothing about reachability, so it leaves the flag alone.
            lastDrainHeavy = when (result) {
                SyncRunResult.NothingDue -> false
                is SyncRunResult.Offline -> networkOnline // phone offline: nothing changed
                else -> true
            }
            when (result) {
                is SyncRunResult.Offline -> serviceUnreachable = networkOnline
                is SyncRunResult.Completed -> serviceUnreachable = false
                else -> Unit
            }
            return when (result) {
                is SyncRunResult.NotConfigured -> "Sync is paused: nothing was sent."
                is SyncRunResult.Offline -> "Offline - ${result.waiting} waiting. Will retry when the connection returns."
                SyncRunResult.NothingDue -> "Nothing due to send."
                is SyncRunResult.Completed -> "Synced ${result.synced}, retrying ${result.retrying}, failed ${result.failed}."
            }
        } finally {
            progress = null
            syncing = false
            syncMutex.unlock()
        }
    }

    private class Snapshot(
        val counts: QueueCounts, val lastAttemptAt: Long?, val lastOutcome: String?,
        val failed: List<SyncEntry>, val audit: List<SyncEntry>,
        val serverRecords: Int, val serverMutations: Int,
        val lastSyncedAt: Long?, val latencyToday: LatencyStats?, val latencyWeek: LatencyStats?, val runs: List<SyncRunEntry>,
    )

    private fun startOfToday(now: Long): Long = Calendar.getInstance().apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private companion object {
        const val AUTO_SYNC_MS = 20_000L
        const val WEEK_MS = 7 * 24 * 60 * 60_000L
        const val RUNS_SHOWN = 10
        const val META_BACKEND = "backend_choice"
        const val BACKEND_SIM = "sim"
        const val BACKEND_STUB = "stub"
    }
}
