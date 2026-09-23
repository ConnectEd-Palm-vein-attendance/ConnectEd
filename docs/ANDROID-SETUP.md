# Running the Android app

Unlike the Windows build, this PC is only the **build machine** — the app has to run on an
actual Android phone/tablet, and the palm scanner plugs into *that phone* (via a USB‑OTG
adapter), not into this PC.

## 1. Build

```powershell
cd android
./gradlew.bat :app:assembleDebug
```
Output: `android/app/build/outputs/apk/debug/app-debug.apk`.

## 2. Get it onto a phone

**Requirements on the phone:** a real ARM64 or ARMv7 Android device (no emulator — the
vendor's native libs aren't built for x86), Android 8.0+ (minSdk 26), USB‑OTG/USB‑Host support.

**Option A — USB debugging (fastest to iterate on):**
1. On the phone: *Settings ▸ About phone ▸ tap "Build number" 7×* to unlock Developer options,
   then *Settings ▸ Developer options ▸ USB debugging* → on.
2. Plug the phone into this PC with a normal USB cable (not the palm scanner) and accept the
   "Allow USB debugging?" prompt on the phone.
3. From here: `adb devices` should list it, then
   `adb install -r android/app/build/outputs/apk/debug/app-debug.apk`, then
   `adb shell am start -n com.connected.palm/.MainActivity`.

**Option B — sideload the APK directly:** copy `app-debug.apk` to the phone (cloud drive, cable
transfer, etc.), open it there, and allow "install unknown apps" for whatever app opened it.

## 3. Connect the scanner

1. Unplug the debugging USB cable (Option A) — the phone's one USB port is now free.
2. Plug the PV915 module into the phone through a USB‑OTG (USB‑C to USB‑A, or USB‑C to USB‑C)
   adapter/cable.
3. Android should show a permission prompt the first time (declared via
   `usb_device_filter.xml`, VID `0xA7A9` / PID `0x0619`) — allow it. The app should move from
   *Disconnected* to *Ready* and the live preview should start.

If the phone doesn't supply enough power for the module (IR illuminator draws more than some
phones comfortably deliver over OTG), try a **powered OTG hub**.

## 4. What to check first

- **SCANNER** card reaches *Ready* and shows an SDK version string.
- Presenting a palm shows a live image and the on-screen guide (raise/lower/hold still) reacts.
- **Enrol palm** completes 5 captures and adds a row under *Enrolled*.
- Presenting the same palm again shows a green "✔ name · score" banner without pressing
  anything else — recognition is continuous on Android (see `docs/SDK-ANDROID.md`).

## Known unknowns to report back

- **Positioning thresholds**: the raise/lower/hold-still zone is a guess ported from the
  Windows SDK's documented millimetre range — `onDistance()`'s actual unit isn't documented
  for Android. The activity log line `SDK version: …` is followed by ordinary operation logs;
  if the meter feels wrong (e.g. always "too far" or never reaching "hold still"), that's the
  first thing to recalibrate in `PalmZone` (`palm/PalmModels.kt`).
- **Match threshold 650**: taken from the vendor's own Android demo; flag if identification
  feels too strict/loose.
- **Enrol/identify interplay**: assumed (not confirmed) that the SDK internally pauses
  `onMatch` while `startEnroll()` is active. Watch for the two firing at the same time in the
  activity log during an enrol.
