package com.connected.palm.palm

import android.content.Context
import android.hardware.usb.UsbDevice
import android.util.Log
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
            val score = api.dbIdentify(verTemplate, idOut, false)
            if (score >= PalmMatch.IDENTIFY_THRESHOLD && idOut[0].isNotEmpty()) {
                onIdentify?.invoke(idOut[0], score)
            }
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
                1 -> resumeEnroll(
                    if (regTemplate != null) EnrollOutcome(true, regTemplate, "Enrolled.")
                    else EnrollOutcome(false, null, "SDK returned no template.")
                )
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

        usbManager = JXPalmUSBManager(appContext, usbListener).also {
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

    fun addUser(userId: String, template: ByteArray) = api.dbAdd(userId, 0, template)
    fun removeUser(userId: String): Int = api.dbDel(userId, 0)
    fun clearUsers(): Int = api.dbClear()

    private fun emitLog(message: String) {
        Log.i("PalmScanner", message)
        _log.value = message
    }
}
