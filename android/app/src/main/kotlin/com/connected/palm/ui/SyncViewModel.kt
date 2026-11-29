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
import com.connected.palm.data.AppSyncClient
import com.connected.palm.data.AppSyncTransport
import com.connected.palm.data.ClassRepository
import com.connected.palm.data.CloudConfig
import com.connected.palm.data.CloudConfigStore
import com.connected.palm.data.CloudSettings
import com.connected.palm.data.LatencyStats
import com.connected.palm.data.LearnerProblem
import com.connected.palm.data.NoBackendTransport
import com.connected.palm.data.QueueCounts
import com.connected.palm.data.RosterRefreshResult
import com.connected.palm.data.ServerSwitchPreview
import com.connected.palm.data.SimMode
import com.connected.palm.data.SimulatedCsgTransport
import com.connected.palm.data.SyncEntry
import com.connected.palm.data.SyncRepository
import com.connected.palm.data.SyncRunEntry
import com.connected.palm.data.SyncRunResult
import com.connected.palm.data.SyncWording
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Calendar

// Implements: FR-05 (automatic + manual sync, real connectivity), FR-06 (duplicates reconciled in the run
// history), FR-10, NFR-02 (state for the Sync & Stats tab); capture-to-synced latency per
// CSG-Alignment/Evaluation-and-Performance-Targets.

/** "Syncing [sent] of [total]" while a drain is in flight. */
data class SyncProgress(val sent: Int, val total: Int)

/** A setup change waiting for the teacher to confirm it. [host] is the new cloud service, or the one
 *  being removed ([remove] true: nothing is re-sent, and [preview] only counts what stops being sent). */
data class ServerChange(val remove: Boolean, val host: String, val school: String, val preview: ServerSwitchPreview)

/**
 * State for the Sync & Stats tab and the foreground auto-sync loop. SQLite work runs on
 * Dispatchers.IO; Compose state is only written on the main thread (same split SessionViewModel uses).
 * Construction touches no database (the VM is created during composition): the first DB access --
 * including the persisted server settings, backend choice and sim mode -- happens in the init coroutine
 * on IO, and the auto-sync loop waits for it ([ready]) so an early tick can't run against the wrong
 * transport.
 *
 * Backend: the cloud service (AWS AppSync) entered on Setup ([requestConnect], HTTPS) when there is one.
 * Otherwise debug builds use the on-device SimulatedCsgTransport (badged as such) and release builds have
 * none. Settings left by an earlier version send nothing until they are confirmed again. Removing the
 * setup leaves no backend; the simulator then has to be switched on again by hand. Setting, changing or
 * removing it only takes effect through [confirmServerChange].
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
 * fallback (it also honours retry backoff). The simulator's own Offline dev mode works on top of
 * this. WorkManager is not a dependency and background delivery isn't needed for a classroom phone
 * that is open during lessons.
 */
class SyncViewModel(application: Application) : AndroidViewModel(application) {
    private val sim = SimulatedCsgTransport(application)
    private val repo = SyncRepository(application) // NoBackendTransport until init has read the settings
    private val configStore = CloudConfigStore(application)
    private val classRepo = ClassRepository(application)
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
    var serviceUnreachable by mutableStateOf(false); private set
    var lastSyncedAt by mutableStateOf<Long?>(null); private set
    /** Capture-to-synced latency for rows captured today / in the last 7 days; null = none synced yet. */
    var latencyToday by mutableStateOf<LatencyStats?>(null); private set
    var latencyWeek by mutableStateOf<LatencyStats?>(null); private set
    val runs = mutableStateListOf<SyncRunEntry>()
    /** Teacher-facing feedback for retrying one record. */
    var message by mutableStateOf<String?>(null); private set
    /** Feedback for Setup-screen buttons (may carry technical detail, so never shown to teachers). */
    var setupMessage by mutableStateOf<String?>(null); private set
    val failed = mutableStateListOf<SyncEntry>()
    /** Teacher-added learners the server refused. */
    val learnerProblems = mutableStateListOf<LearnerProblem>()
    /** Bumped when a sync gives learners an ID or alters them, so screens reload the roster. */
    var learnersChanged by mutableIntStateOf(0); private set
    val audit = mutableStateListOf<SyncEntry>()

    /** The saved cloud setup; null = none (or only an earlier version's). */
    var cloud by mutableStateOf<CloudSettings?>(null); private set
    /** Settings an earlier version left, to be confirmed on Setup; nothing is sent until then. */
    var outdated by mutableStateOf<CloudConfig.Outdated?>(null); private set
    /** True when a setup is saved but its API key can't be read back, so nothing is sent. */
    var keyUnreadable by mutableStateOf(false); private set
    var connecting by mutableStateOf(false); private set
    /** Feedback for the cloud form. */
    var cloudMessage by mutableStateOf<String?>(null); private set
    /** The change awaiting confirmation, if any. */
    var serverChange by mutableStateOf<ServerChange?>(null); private set
    /** Bumped each time a change takes effect, so the form resets (and drops the typed key). */
    var serverRevision by mutableIntStateOf(0); private set
    /** Settings and key behind [serverChange]: memory only, dropped on confirm or cancel. */
    private var pendingConnect: Pair<CloudSettings, String>? = null
    /** Bumped by [cancelServerChange], so a check that finishes after it raises nothing. */
    private var changeGeneration = 0
    /** Why the server refused this phone; cleared by a successful send or new settings. */
    var blocked by mutableStateOf<String?>(null); private set

    /** True = the SIMULATED CSG transport (debug builds with no server set up only). Persisted. */
    var useSimulated by mutableStateOf(false); private set
    /** The saved settings couldn't be read, or the queue couldn't be prepared for the saved server. */
    private var setupFailed by mutableStateOf(false)
    /** Sync is (or may be) set up but nothing can be sent: a person has to act. */
    val needsAttention: Boolean get() = keyUnreadable || setupFailed || outdated != null
    /** Marks have somewhere to go: a usable cloud setup, or the debug simulator. */
    val backendActive: Boolean get() = useSimulated || (cloud != null && !needsAttention)
    /** A class-list refresh from Setup is running. */
    var refreshingRoster by mutableStateOf(false); private set
    var simMode by mutableStateOf(SimMode.Online); private set
    /** Records held by the simulated server (its own table, not a cloud count). */
    var serverRecords by mutableIntStateOf(0); private set
    var serverMutations by mutableIntStateOf(0); private set

    val backendDescription: String get() = if (useSimulated) sim.description else NoBackendTransport.description

    /** A "Sync now" press is running. */
    var syncingAll by mutableStateOf(false); private set
    /** Plain-language outcome of the last "Sync now" press, one line per thing it did. */
    val report = mutableStateListOf<String>()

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
                val loaded = withContext(Dispatchers.IO) {
                    // An unreadable store means "no backend", never a silent fall back to the simulator.
                    val config = runCatching { configStore.load() }.getOrNull()
                    val activated = config !is CloudConfig.Ready || runCatching { activate(config.settings, config.apiKey) }.isSuccess
                    // A refusal or wait recorded against the earlier server says nothing about this one.
                    if (config is CloudConfig.Outdated) runCatching { repo.clearPauses() }
                    Loaded(
                        config, activated,
                        runCatching { repo.metaValue(META_BACKEND) }.getOrNull(),
                        runCatching { sim.mode }.getOrNull(),
                        runCatching { repo.blockedMessage() }.getOrNull(),
                    )
                }
                loaded.mode?.let { simMode = it }
                blocked = loaded.blocked
                when (val config = loaded.config) {
                    is CloudConfig.Ready -> {
                        cloud = config.settings
                        if (!loaded.activated) {
                            setupFailed = true
                            cloudMessage = "Couldn't prepare the sync queue. Restart the app to try again."
                        }
                    }
                    is CloudConfig.KeyUnreadable -> {
                        cloud = config.settings
                        keyUnreadable = true
                        cloudMessage = "The saved API key can't be read. Enter it again."
                    }
                    is CloudConfig.Outdated -> {
                        outdated = config
                        cloudMessage = "This version syncs through AWS AppSync. Confirm the setup to continue; " +
                            "records waiting on this phone are kept."
                    }
                    CloudConfig.NotConfigured -> useFallback(loaded.choice)
                    null -> {
                        setupFailed = true
                        cloudMessage = "Couldn't read the sync settings."
                    }
                }
            } finally {
                ready.complete(Unit)
            }
        }
    }

    /** Re-queues marks the service never received, then switches to it. If the re-queue fails it is not
     *  used (undone marks could otherwise be uploaded); the next app start tries again.
     *  Blocking: IO thread, and no drain may be running. Returns the number of marks re-queued. */
    private fun activate(settings: CloudSettings, apiKey: String): Int {
        val transport = transportFor(settings, apiKey)
        repo.transport = NoBackendTransport
        val requeued = repo.activateBackend(transport.backendId, settings.schoolId)
        repo.transport = transport
        return requeued
    }

    /** Blocking (database). */
    private fun transportFor(settings: CloudSettings, apiKey: String) =
        AppSyncTransport(settings.url, apiKey, settings.schoolId, classRepo.installToken())

    /** Nothing set up: the badged simulator in debug builds (unless switched off), else nothing. */
    private fun useFallback(choice: String?) {
        useSimulated = BuildConfig.DEBUG && choice != BACKEND_STUB
        repo.transport = if (useSimulated) sim else NoBackendTransport
    }

    /**
     * Checks [address], [apiKey] and [schoolId] with a real query (needs a connection) and raises
     * [serverChange] with what would be uploaded. Nothing is saved or sent yet. A blank key stands for the
     * one an earlier version saved for the same address.
     */
    fun requestConnect(address: String, apiKey: String, schoolId: String?, schoolName: String?) {
        if (connecting) return
        val url = AppSyncClient.normaliseUrl(address)
        if (url == null) {
            cloudMessage = "Enter the GraphQL URL: https://<id>.appsync-api.<region>.amazonaws.com/graphql" +
                if (BuildConfig.DEBUG) " This debug build also accepts http://localhost:<port>/graphql." else ""
            return
        }
        val saved = outdated?.takeIf { it.url?.let(AppSyncClient::normaliseUrl) == url }?.apiKey
        val key = apiKey.trim().ifEmpty { saved.orEmpty() }
        if (!AppSyncClient.isPlausibleKey(key)) { cloudMessage = "Enter the API key exactly as it was given."; return }
        if (schoolId == null) { cloudMessage = "Choose the school this phone is for."; return }
        connecting = true
        cloudMessage = "Checking the cloud service..."
        val generation = changeGeneration
        val settings = CloudSettings(url, schoolId, schoolName)
        viewModelScope.launch {
            try {
                ready.await()
                val preview = try {
                    withContext(Dispatchers.IO) {
                        val transport = transportFor(settings, key)
                        transport.verify()
                        repo.previewActivation(transport.backendId, settings.schoolId)
                    }
                } catch (e: IOException) {
                    cloudMessage = "Not saved. ${e.message}"
                    return@launch
                } catch (e: SQLiteException) {
                    cloudMessage = "Not saved. Couldn't read the sync queue."
                    return@launch
                }
                if (generation != changeGeneration) { cloudMessage = null; return@launch } // the screen was left
                pendingConnect = settings to key
                serverChange = ServerChange(false, hostOf(url), schoolLabel(settings.schoolId, settings.schoolName), preview)
                cloudMessage = null
            } finally {
                connecting = false
            }
        }
    }

    /** Raises [serverChange] for removing the saved setup. */
    fun requestRemove() {
        val current = cloud
        val old = outdated
        if (connecting || (current == null && old == null)) return
        pendingConnect = null
        val unsent = ServerSwitchPreview(0, counts.pending, 0)
        serverChange = ServerChange(
            true, hostOf(current?.url ?: old?.url ?: "Earlier sync server"),
            current?.let { schoolLabel(it.schoolId, it.schoolName) } ?: old?.schoolId.orEmpty(), unsent,
        )
    }

    fun cancelServerChange() {
        changeGeneration++
        serverChange = null
        pendingConnect = null
    }

    /** Applies [serverChange]. The screen calls this only after the teacher confirmed (and re-entered
     *  their PIN, when they have one). */
    fun confirmServerChange(classId: Long?) {
        val change = serverChange ?: return
        val connect = pendingConnect
        cancelServerChange()
        if (change.remove) removeCloud(classId)
        else if (connect != null) connectCloud(connect.first, connect.second, classId)
    }

    private fun hostOf(url: String) = url.substringAfter("://").removeSuffix("/graphql")

    private fun schoolLabel(id: String, name: String?) = "${name?.takeIf { it.isNotBlank() } ?: id} ($id)"

    /** Saves the settings (key encrypted) and starts syncing. */
    private fun connectCloud(settings: CloudSettings, key: String, classId: Long?) {
        connecting = true
        viewModelScope.launch {
            try {
                ready.await()
                syncMutex.lock() // never swap the backend under a running drain
                val requeued = try {
                    withContext(Dispatchers.IO) {
                        configStore.save(settings, key)
                        repo.clearPauses()
                        activate(settings, key)
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    cloudMessage = "Couldn't save the settings on this phone."
                    return@launch
                } finally {
                    syncMutex.unlock()
                }
                cloud = settings
                outdated = null
                keyUnreadable = false
                setupFailed = false
                useSimulated = false
                blocked = null
                serviceUnreachable = false
                message = null
                serverRevision++
                cloudMessage = "Connected for ${schoolLabel(settings.schoolId, settings.schoolName)}." +
                    if (requeued > 0) " $requeued earlier mark${if (requeued == 1) "" else "s"} queued for upload." else ""
                refresh(classId)
                runDrain(wait = false)
                refresh(classId)
            } finally {
                connecting = false
            }
        }
    }

    /** Forgets the setup and its key, leaving no backend: the debug simulator stays off until it is
     *  switched on again, so nothing gets marked synced behind the teacher's back. Queued marks stay. */
    private fun removeCloud(classId: Long?) {
        viewModelScope.launch {
            ready.await()
            syncMutex.lock()
            try {
                withContext(Dispatchers.IO) {
                    repo.setMetaValue(META_BACKEND, BACKEND_STUB) // first, so a later failure can't enable the simulator
                    configStore.clear()
                    repo.clearPauses()
                }
                useFallback(BACKEND_STUB)
                cloud = null
                outdated = null
                keyUnreadable = false
                setupFailed = false
                blocked = null
                serviceUnreachable = false
                message = null
                serverRevision++
                cloudMessage = "Setup removed. Queued marks stay on this phone and are not sent."
            } catch (e: SQLiteException) {
                cloudMessage = "Couldn't remove the settings."
            } finally {
                syncMutex.unlock()
            }
            refresh(classId)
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
                        repo.blockedMessage(), repo.learnerProblems(),
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                message = "Couldn't read the sync queue."
                return@launch
            }
            applyCounts(snap.counts)
            blocked = snap.blocked
            lastAttemptAt = snap.lastAttemptAt
            // "No backend (stub)" can only have been persisted by a debug build; never show it in release.
            lastOutcome = snap.lastOutcome?.takeUnless { !BuildConfig.DEBUG && (it.contains("stub") || it.contains("No backend")) }
            serverRecords = snap.serverRecords; serverMutations = snap.serverMutations
            lastSyncedAt = snap.lastSyncedAt; latencyToday = snap.latencyToday; latencyWeek = snap.latencyWeek
            runs.clear(); runs.addAll(snap.runs)
            failed.clear(); failed.addAll(snap.failed)
            learnerProblems.clear(); learnerProblems.addAll(snap.learnerProblems)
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

    /**
     * The one "Sync now" button: new learners and attendance (failed marks retried too), then the class
     * lists, only if the cloud service for the school on screen has just accepted something (the
     * repository also refuses while any lesson is open). A service's Retry-After is still obeyed.
     */
    fun syncEverything(classId: Long?, activeSchoolId: String?, onClassListsChanged: () -> Unit) {
        if (syncingAll) return
        syncingAll = true
        report.clear()
        message = null
        viewModelScope.launch {
            try {
                ready.await()
                val result = manualDrain()
                val refused = withContext(Dispatchers.IO) { runCatching { repo.blockedMessage() }.getOrNull() != null }
                report.add(SyncWording.attendance(result, useSimulated, online, waitingNow(), refused, needsAttention))
                val real = cloud
                // Only an accepted upload shows the service is there and letting this phone in.
                if (real != null && result is SyncRunResult.Completed && result.synced + result.learnersAdded > 0) {
                    report.add(
                        if (real.schoolId != activeSchoolId) "Class lists: not updated, this phone is set up for another school."
                        else pullRoster(real.schoolId).let {
                            if (it is RosterRefreshResult.Done) onClassListsChanged()
                            SyncWording.classLists(it)
                        }
                    )
                }
            } finally {
                syncingAll = false
                refresh(classId)
            }
        }
    }

    private suspend fun manualDrain(): SyncRunResult {
        syncMutex.withLock {
            // If this fails the drain below reports the database problem.
            withContext(Dispatchers.IO) { runCatching { repo.prepareManualSync() } }
        }
        return runDrain(wait = true) ?: SyncRunResult.LocalFailure
    }

    private suspend fun waitingNow(): Int =
        withContext(Dispatchers.IO) { runCatching { repo.counts().pending }.getOrDefault(0) }

    private suspend fun pullRoster(schoolId: String): RosterRefreshResult = syncMutex.withLock {
        try {
            withContext(Dispatchers.IO) { repo.refreshRoster(schoolId) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            RosterRefreshResult.Failed("Couldn't update the local roster.")
        }
    }

    /** A learner was added or edited: send them (and their marks) without waiting for the timer. */
    fun kick() {
        viewModelScope.launch {
            ready.await()
            try {
                autoDrainAndRefresh()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
        }
    }

    /** Re-queues one failed item, then drains (waiting for a drain already in progress rather than
     *  silently doing nothing). Always refreshes. */
    fun retryFailed(queueId: Long, classId: Long?) {
        viewModelScope.launch {
            val n = try {
                withContext(Dispatchers.IO) { repo.retryFailed(queueId) }
            } catch (e: SQLiteException) {
                message = "Couldn't retry that record."
                refresh(classId)
                return@launch
            }
            message = if (n == 0) "Nothing to retry." else "Trying again..."
            refresh(classId)
            if (n > 0) {
                val result = runDrain(wait = true)
                if (result != null) message = SyncWording.attendance(result, useSimulated, online, counts.pending)
                refresh(classId)
            }
        }
    }

    /** The Setup screen's roster refresh (CSG getClassRoster) for [schoolId]; same guards as the one
     *  in [syncEverything]. [onDone] runs on the main thread. */
    fun refreshRoster(schoolId: String?, onDone: () -> Unit) {
        if (schoolId == null) { setupMessage = "No school selected."; return }
        if (refreshingRoster) return
        refreshingRoster = true
        setupMessage = "Refreshing roster..."
        viewModelScope.launch {
            try {
                ready.await()
                val result = pullRoster(schoolId)
                setupMessage = when (result) {
                    is RosterRefreshResult.Done ->
                        "Roster refreshed: ${result.classes} classes, ${result.studentsAdded} added, ${result.studentsUpdated} updated." +
                            if (result.classesUnknown > 0) " ${result.classesUnknown} not known to the cloud service (left as they are)." else ""
                    RosterRefreshResult.LessonOpen -> "Roster not refreshed: end the open lesson first."
                    RosterRefreshResult.LearnersPending -> "Roster not refreshed: new learners are still uploading. Sync first."
                    is RosterRefreshResult.Waiting -> "Roster not refreshed: ${result.message}"
                    is RosterRefreshResult.Refused -> "Roster not refreshed: ${result.message}"
                    is RosterRefreshResult.Failed -> "Roster refresh failed: ${result.message}"
                }
                onDone()
                refresh(lastClassId)
            } finally {
                refreshingRoster = false
            }
        }
    }

    // --- dev controls (debug builds only; the screen hides them in release) --------------------

    fun chooseSimMode(mode: SimMode) {
        simMode = mode
        viewModelScope.launch { withContext(Dispatchers.IO) { sim.mode = mode } }
    }

    fun chooseSimulated(on: Boolean) {
        if (cloud != null || outdated != null) return // a real service is or was set up: the simulator stays off
        useSimulated = on
        repo.transport = if (on) sim else NoBackendTransport
        viewModelScope.launch { withContext(Dispatchers.IO) { repo.setMetaValue(META_BACKEND, if (on) BACKEND_SIM else BACKEND_STUB) } }
    }

    fun resetSimServer() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { sim.resetServer() }
            setupMessage = "Simulated server cleared (the local queue is unchanged)."
            refresh(lastClassId)
        }
    }

    /**
     * One drain, serialised by [syncMutex]. [wait] false = skip (null) if one is already running.
     * Main-thread entry; the send itself runs on IO with no other lock.
     */
    private suspend fun runDrain(wait: Boolean, auto: Boolean = false): SyncRunResult? {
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
                return SyncRunResult.LocalFailure
            }
            // NothingDue says nothing about reachability, so it leaves the flag alone.
            lastDrainHeavy = when (result) {
                SyncRunResult.NothingDue -> false
                is SyncRunResult.Offline -> networkOnline && result.attempted // otherwise nothing changed
                is SyncRunResult.Blocked -> result.attempted // paused: nothing changed
                else -> true
            }
            // Learners can get an ID even in a run that then fails: reload the roster either way.
            if (result.learnersAdded + result.learnersChanged > 0) {
                learnersChanged++
                lastDrainHeavy = true
            }
            when (result) {
                // Waiting out an earlier failure tells nothing new; a server asking us to wait was reached.
                is SyncRunResult.Offline -> if (result.attempted) serviceUnreachable = networkOnline && !result.busy
                is SyncRunResult.Completed -> { serviceUnreachable = false; blocked = null }
                is SyncRunResult.Blocked -> { serviceUnreachable = false; blocked = result.message }
                else -> Unit
            }
            return result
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
        val blocked: String?, val learnerProblems: List<LearnerProblem>,
    )

    private class Loaded(val config: CloudConfig?, val activated: Boolean, val choice: String?, val mode: SimMode?, val blocked: String?)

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
