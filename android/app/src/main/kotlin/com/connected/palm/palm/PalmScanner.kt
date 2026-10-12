package com.connected.palm.palm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.xinran.device.JXPalmAPITool
import com.xinran.device.JXPalmApiListener
import com.xinran.device.JXPalmUSBManager
import com.xinran.device.JXPalmUSBManagerListener
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * On Android 13+ the framework requires every dynamically-registered [BroadcastReceiver] to
 * specify [ContextCompat.RECEIVER_EXPORTED] or [ContextCompat.RECEIVER_NOT_EXPORTED] -- calling
 * the old 2-arg `Context.registerReceiver(receiver, filter)` now throws `SecurityException`
 * instead of just logging a lint warning. The vendor AAR's `JXPalmUSBManager.
 * registerUSBPermissionReceiver()` (closed-source, cannot be edited) still calls that deprecated
 * 2-arg overload, so this wraps the [Context] passed into it and redirects that exact overload
 * to the flagged 3-arg version. Only the 2-arg overload is overridden -- nothing else about the
 * wrapped context's behaviour changes.
 *
 * NOT_EXPORTED, not EXPORTED: the single receiver the vendor registers listens for three
 * actions -- `android.hardware.usb.action.USB_DEVICE_ATTACHED`/`_DETACHED`, which are
 * OS-protected broadcasts the framework only lets `system_server` send and delivers to a
 * receiver regardless of its exported flag either way, and a private per-instance random-string
 * action used solely as the target of a `PendingIntent` the vendor code builds from *this app's
 * own* context and hands to `UsbManager.requestPermission()`. Firing a `PendingIntent` carries
 * the identity of the app that created it, not whichever process calls `.send()` on it -- so
 * even though `system_server` is what actually triggers that permission-result broadcast, it is
 * delivered as this app's own broadcast, which `RECEIVER_NOT_EXPORTED` ("system or same app")
 * already covers. `RECEIVER_EXPORTED` would also technically receive it, but would additionally
 * let any other installed app that observes the random action string send a spoofed
 * permission-granted broadcast to this receiver -- unnecessary exposure on hardware-facing code
 * with no corresponding benefit here.
 */
private class NotExportedReceiverContext(base: Context) : ContextWrapper(base) {
    override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?): Intent? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        } else {
            super.registerReceiver(receiver, filter)
        }
    }
}

/**
 * Owns the palm-vein device for the lifetime it's connected. Every call into the vendor SDK
 * (`com.xinran.device.*`, from the bundled AAR) happens through this class; the rest of the app
 * only sees Kotlin flows / suspend functions.
 *
 * Unlike the Windows build (poll-driven), this SDK is callback-driven: once `startCapture()`
 * is running, the native layer continuously delivers preview frames (`onCapture`) and, whenever
 * a database is loaded, continuously attempts 1:N recognition (`onMatch`) on its own -- there is
 * no separate "start identify" call. Enrolment (`startEnroll`) temporarily takes over that same
 * stream until it finishes or is cancelled.
 */
class PalmScanner(private val appContext: Context) {

    companion object {
        /** Matches the `api.setEnrollTimes(5)` call in [openDevice] -- the vendor SDK always
         *  drives exactly this many raw captures per enrolment, reported one at a time via
         *  [JXPalmApiListener.onEnroll]'s `times` argument. */
        const val ENROLL_CAPTURES_TOTAL = 5
        private const val TAG = "PalmScanner"
    }

    private val _state = MutableStateFlow(PalmDeviceState.Disconnected)
    val state: StateFlow<PalmDeviceState> = _state.asStateFlow()

    private val _tracking = MutableStateFlow(PalmTracking(0f, PalmPosition.None))
    val tracking: StateFlow<PalmTracking> = _tracking.asStateFlow()

    private val _frame = MutableStateFlow(PalmUiFrame(null, null))
    val frame: StateFlow<PalmUiFrame> = _frame.asStateFlow()

    private val _sdkVersion = MutableStateFlow("")
    val sdkVersion: StateFlow<String> = _sdkVersion.asStateFlow()

    private val _log = MutableStateFlow<String?>(null)
    val log: StateFlow<String?> = _log.asStateFlow()

    /** Real raw-capture count (0..[ENROLL_CAPTURES_TOTAL]) for the enrolment currently -- or
     *  most recently -- in flight, straight from [JXPalmApiListener.onEnroll]'s `times`
     *  argument. This is genuine per-capture SDK telemetry (not a UI-side guess): the vendor
     *  library already reports one callback per raw capture during `startEnroll()`, this class
     *  previously only logged it as free text. Reset to 0 each time [enroll] starts. */
    private val _enrollCaptures = MutableStateFlow(0)
    val enrollCaptures: StateFlow<Int> = _enrollCaptures.asStateFlow()

    /** Fired for every successful live-recognition hit once templates are loaded via [addUser]. */
    var onIdentify: ((userId: String, score: Int) -> Unit)? = null

    private var usbManager: JXPalmUSBManager? = null
    private var enrollContinuation: CancellableContinuation<EnrollOutcome>? = null
    private val api get() = JXPalmAPITool.getPalmInstance()

    private val usbListener = object : JXPalmUSBManagerListener {
        override fun onCheckPermission(result: Int, device: UsbDevice) {
            if (result == 0) {
                openDevice(device)
            } else {
                emitLog("USB permission denied (code $result).")
                _state.value = PalmDeviceState.Faulted
            }
        }

        override fun onUSBArrived(device: UsbDevice) {
            emitLog("USB device arrived: ${device.deviceName}")
            closeDevice()
            usbManager?.initUSBPermission()
        }

        override fun onUSBRemoved(device: UsbDevice) {
            emitLog("USB device removed.")
            closeDevice()
            _state.value = PalmDeviceState.Disconnected
        }
    }

    private val apiListener = object : JXPalmApiListener {
        override fun onCapture(actionResult: Int, image: ByteArray?) {
            if (actionResult == 0 && image != null) {
                val bmp = runCatching {
                    JXPalmAPITool.renderCroppedGreyScaleBitmap(image, api.getImageWidth(), api.getImageHeight())
                }.getOrNull()
                if (bmp != null) _frame.value = _frame.value.copy(bitmap = bmp)
            }
        }

        override fun onException() {
            emitLog("Device exception.")
            _state.value = PalmDeviceState.Faulted
        }

        override fun onMatch(actionResult: Int, verTemplate: ByteArray?, image: ByteArray?) {
            if (actionResult != 0 || verTemplate == null) return
            val idOut = arrayOf("")
            val score = runCatching { api.dbIdentify(verTemplate, idOut, false) }.getOrElse {
                Log.w(TAG, "onMatch: dbIdentify threw", it)
                return
            }
            val id = idOut[0]
            val accepted = score >= PalmMatch.IDENTIFY_THRESHOLD && id.isNotEmpty()
            // Every attempt is logged (not just hits): a score stuck below the threshold for a
            // known palm is the signature of a threshold/template problem.
            Log.i(TAG, "onMatch: score=$score id='$id' matcherCount=${matcherCount()} threshold=${PalmMatch.IDENTIFY_THRESHOLD} accepted=$accepted")
            if (accepted) onIdentify?.invoke(id, score)
        }

        override fun onEnroll(actionResult: Int, times: Int, verTemplate: ByteArray?, regTemplate: ByteArray?) {
            when (actionResult) {
                0 -> {
                    // Guard against a stale progress callback landing after cancelEnroll()
                    // fired but before the hardware actually stopped -- once the continuation
                    // is no longer active there's no live enrolment to report progress for.
                    if (enrollContinuation?.isActive == true) {
                        _enrollCaptures.value = times
                        emitLog("Enrol capture $times/$ENROLL_CAPTURES_TOTAL")
                    }
                }
                1 -> {
                    // The SDK hands us ITS OWN reusable buffers (JXPalmApiWorkThread.regTemplate is a
                    // single 10240-byte field), so copy before anything async touches them.
                    Log.i(TAG, "onEnroll: done regLen=${regTemplate?.size} verLen=${verTemplate?.size}")
                    resumeEnroll(
                        if (regTemplate != null) EnrollOutcome(true, regTemplate.copyOf(), "Enrolled.", verTemplate?.copyOf())
                        else EnrollOutcome(false, null, "SDK returned no template.")
                    )
                }
                else -> resumeEnroll(EnrollOutcome(false, null, "Enrol failed (code $actionResult)."))
            }
        }

        override fun onImageRegistered(code: Int, index: Int, image: ByteArray?, rect: IntArray?) {
            /* unused, matches vendor demo */
        }

        override fun onFeatureInfo(actionResult: Int, imageQuality: Int, templateQuality: Int, rect: IntArray?) {
            _frame.value = _frame.value.copy(palmRect = if (actionResult == 0) rect else null)
        }

        override fun onDistance(distance: Float) {
            _tracking.value = PalmTracking(distance, PalmZone.classify(distance))
        }
    }

    fun start() {
        _state.value = PalmDeviceState.Connecting
        _sdkVersion.value = runCatching { api.getSDKVersion() }.getOrDefault("")
        emitLog("SDK version: ${_sdkVersion.value.ifBlank { "?" }}")

        usbManager = JXPalmUSBManager(NotExportedReceiverContext(appContext), usbListener).also {
            it.registerUSBPermissionReceiver()
            it.initUSBPermission()
        }
    }

    fun stop() {
        closeDevice()
        usbManager?.unRegisterUSBPermissionReceiver()
        usbManager = null
        _state.value = PalmDeviceState.Disconnected
    }

    private fun openDevice(device: UsbDevice) {
        val ret = api.initialize(appContext, device)
        if (ret != 0) {
            emitLog("initialize() failed, code=$ret")
            _state.value = PalmDeviceState.Faulted
            return
        }
        api.setEnrollTimes(ENROLL_CAPTURES_TOTAL)
        api.setPalmApiListener(apiListener)
        api.startCapture()
        _state.value = PalmDeviceState.Ready
        emitLog("Device open, streaming.")
    }

    private fun closeDevice() {
        resumeEnroll(EnrollOutcome(false, null, "Device disconnected."))
        _enrollCaptures.value = 0
        runCatching {
            api.stopCapture()
            api.unInitialize()
        }
        _frame.value = PalmUiFrame(null, null)
    }

    suspend fun enroll(): EnrollOutcome {
        _state.value = PalmDeviceState.Enrolling
        _enrollCaptures.value = 0
        try {
            return suspendCancellableCoroutine { cont ->
                enrollContinuation = cont
                cont.invokeOnCancellation { runCatching { api.cancelEnroll() } }
                api.startEnroll()
            }
        } finally {
            // Runs whether enroll() finishes normally or the coroutine is cancelled (cancelling
            // suspendCancellableCoroutine throws at the call site above, skipping any code that
            // would otherwise follow it) -- without this, cancelEnroll() leaves deviceState
            // stuck on Enrolling and "Start Palm Scan" disabled until the device is replugged.
            if (_state.value == PalmDeviceState.Enrolling) _state.value = PalmDeviceState.Ready
            // Don't leave the last run's count behind for the next panel to display.
            _enrollCaptures.value = 0
        }
    }

    private fun resumeEnroll(outcome: EnrollOutcome) {
        val cont = enrollContinuation ?: return
        enrollContinuation = null
        // cont.isActive and cont.resume() aren't atomic: cancelEnroll() can cancel this same
        // continuation between the check and the resume (vendor callback thread vs. the
        // ViewModel's job.cancel()), which would otherwise throw IllegalStateException here.
        if (cont.isActive) runCatching { cont.resume(outcome) }
    }

    /** `dbAdd` is `void` in the vendor AAR (checked with javap): no result to read, and the store
     *  is serialised by the SDK (all db* methods are `synchronized` on the api object), so this is
     *  safe from any thread. Failures are logged, never thrown into UI code. */
    fun addUser(userId: String, template: ByteArray) {
        runCatching { api.dbAdd(userId, 0, template) }
            .onSuccess { Log.i(TAG, "dbAdd id=$userId len=${template.size} -> count=${matcherCount()}") }
            .onFailure { Log.w(TAG, "dbAdd failed for $userId", it) }
    }

    /** Templates currently held by the matcher, or -1 if the SDK can't say (device not open). */
    fun matcherCount(): Int = runCatching { api.dbCount() }.getOrDefault(-1)

    private val deviceUp: Boolean get() = _state.value == PalmDeviceState.Ready || _state.value == PalmDeviceState.Enrolling

    /**
     * 1:N identify of a verification template against the current matcher, exactly as live
     * recognition does. Used to (a) refuse a palm that is already enrolled and (b) confirm a
     * freshly added template identifies as its own id.
     */
    fun identify(template: ByteArray): IdentifyOutcome {
        val idOut = arrayOf("")
        return runCatching {
            val score = api.dbIdentify(template, idOut, false)
            val id = idOut[0]
            val matched = score >= PalmMatch.IDENTIFY_THRESHOLD && id.isNotEmpty()
            Log.i(TAG, "identify: score=$score id='$id' matched=$matched")
            IdentifyOutcome(matched, id.takeIf { it.isNotEmpty() }, score, "")
        }.getOrElse {
            Log.w(TAG, "identify threw", it)
            IdentifyOutcome(false, null, -1, it.message.orEmpty())
        }
    }

    /** Skipped (-1) while the device is down: there is nothing live to delete from, and the store
     *  is rebuilt from the DB on the next connect anyway. */
    fun removeUser(userId: String): Int {
        if (!deviceUp) {
            Log.i(TAG, "dbDel skipped for $userId (device down)")
            return -1
        }
        return runCatching { api.dbDel(userId, 0) }.getOrElse { Log.w(TAG, "dbDel failed for $userId", it); -1 }
            .also { Log.i(TAG, "dbDel id=$userId -> $it count=${matcherCount()}") }
    }

    fun clearUsers(): Int {
        if (!deviceUp) return -1
        return runCatching { api.dbClear() }.getOrElse { Log.w(TAG, "dbClear failed", it); -1 }
    }

    private fun emitLog(message: String) {
        Log.i("PalmScanner", message)
        _log.value = message
    }
}
