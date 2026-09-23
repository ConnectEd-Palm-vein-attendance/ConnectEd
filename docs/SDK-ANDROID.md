# Android SDK (`com.xinran.device`) — distilled reference

Source: `JXPalm_915_android_OTG_2050220.aar` (Feb 2025), the vendor's `palmdemo` sample
(`PalmActivity.java`), and `docs/vendor/android/Palm vein module ... SDK User Guide.pdf`.
Mirrored in `android/app/src/main/kotlin/com/connected/palm/palm/PalmScanner.kt`.

## Callback-driven, not poll-driven

Unlike the Windows DLL (`JXPalm_CapturePalmImageAndTemplate` called in a loop), this SDK
streams continuously once `startCapture()` is running:

- `onCapture(code, image)` fires repeatedly with preview frames.
- `onMatch(code, verifyTemplate, image)` fires repeatedly too — **1:N recognition is always
  on** once a database is loaded via `dbAdd`. There is no separate "start identify" call.
- `onEnroll(code, times, verifyTemplate, regTemplate)` only fires after `startEnroll()`,
  and presumably suspends `onMatch` internally until it finishes or `cancelEnroll()` is called
  (assumed vendor FSM behaviour, not explicitly documented — confirm on device).

## Connect

```
JXPalmUSBManager(context, usbListener).apply { registerUSBPermissionReceiver(); initUSBPermission() }
// -> usbListener.onCheckPermission(0, device)
JXPalmAPITool.getPalmInstance().initialize(context, device)   // 0 = ok
JXPalmAPITool.getPalmInstance().setEnrollTimes(5)
JXPalmAPITool.getPalmInstance().setPalmApiListener(listener)
JXPalmAPITool.getPalmInstance().startCapture()
```

The manifest's `usb_device_filter.xml` (VID `0xA7A9` / PID `0x0619`, PV915) lets Android
auto-launch/foreground the app and grant USB permission when the module is plugged in —
`initUSBPermission()` is then effectively a formality, matching the demo's own flow.

## Enrol (5-shot, done for you by the native layer)

```
startEnroll()
// onEnroll(0, times, ver, null)   -- progress, times = captures so far
// onEnroll(1, 5, ver, reg)        -- success, reg = final ~registration template
// onEnroll(<0, ...)               -- failed; or cancelEnroll() to abort
```
No manual `MergeTemplates` step on Android — the SDK returns the finished template directly.

## Recognise (continuous, built-in 1:N store)

```
// whenever onMatch(0, verTemplate, _) fires:
val idOut = arrayOf("")
val score = api.dbIdentify(verTemplate, idOut, false)
// score >= 650 (vendor demo's own threshold) && idOut[0].isNotEmpty() -> match
```

`dbIdentify` / `dbAdd` / `dbDel` / `dbClear` / `dbCount` operate on an **in-memory** store —
same caveat as Windows: persist templates yourself (`PalmRepository`) and re-`dbAdd` them on
every connect (`PalmViewModel.connect()`).

**Score scale is not the Windows scale.** The Android native library (`libPalmDevice.so`) is a
different build from the Windows DLL. Windows uses 0-100 with threshold 65; the vendor's own
Android demo compares `dbIdentify`'s raw return against **650**. Kept separately as
`PalmMatch.IDENTIFY_THRESHOLD` — don't reuse the Windows constant here.

## Distance / positioning guidance — unverified assumption

`onDistance(float)` is presumably the same physical measurement as the Windows SDK's
`JXPalm_GetPalmHeight` (same PV915 module), which is documented there as millimetres,
usable band ~60-150mm. The Android guide does **not** state onDistance's unit or range.
`PalmZone` in `PalmModels.kt` reuses the Windows thresholds as a starting point; the app logs
raw values so they can be recalibrated once tested against real hardware.

## Other useful calls

- `JXPalmAPITool.renderCroppedGreyScaleBitmap(image, width, height)` — turns a raw `onCapture`
  buffer into an Android `Bitmap` for the preview.
- `onFeatureInfo(code, imageQuality, templateQuality, rect[8])` — `rect` is a quadrilateral
  (x1,y1..x4,y4) around the detected palm, used by the vendor demo to draw a bounding overlay.
- `verify(regFeature, verFeature): Int` exists on `JXPalmApi` for 1:1 comparison but isn't used
  by the vendor demo or this app's v1 (1:N via `dbIdentify` covers the walk-up-kiosk case).

## Hardware constraints (unchanged from earlier investigation)

- Native libs: `arm64-v8a` / `armeabi-v7a` only — real ARM phone/tablet, no emulator.
- USB OTG (USB-Host) support required on the phone.
- Android-only; no iOS SDK exists in the vendor package.
