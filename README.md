# ConnectEd · Palm Vein

Apps for the **HFSecurity / JX PV915** USB palm‑vein scanner: live preview, palm enrolment,
and 1:N identification against a local, encrypted template store. Two builds, one device:

- **`src/ConnectEd.Palm/`** — Windows desktop (WPF/Fluent). The PC hosts the scanner directly.
- **`android/`** — Android (Compose/Material 3). The scanner plugs into the *phone* via USB‑OTG;
  this repo just builds the APK. See `docs/ANDROID-SETUP.md`.

## Windows

| | |
|---|---|
| UI | WPF on .NET 8, [WPF‑UI](https://github.com/lepoco/wpfui) Fluent theme, MVVM (`CommunityToolkit.Mvvm`) |
| Device | native `JXPalmAPI.dll` (x64) + `libusb-1.0.dll`, P/Invoke — see `Interop/JXPalmNative.cs` |
| Storage | SQLite (`%LOCALAPPDATA%\ConnectEd.Palm\palm.db`), templates DPAPI‑encrypted |
| Target module | PV915 OTG, USB `VID 0xA7A9 / PID 0x0619` (`JXPalm_OpenDevice(2, …)`) |

| | |
|---|---|
| UI | WPF on .NET 8, [WPF‑UI](https://github.com/lepoco/wpfui) Fluent theme, MVVM (`CommunityToolkit.Mvvm`) |
| Device | native `JXPalmAPI.dll` (x64) + `libusb-1.0.dll`, P/Invoke — see `Interop/JXPalmNative.cs` |
| Storage | SQLite (`%LOCALAPPDATA%\ConnectEd.Palm\palm.db`), templates DPAPI‑encrypted |
| Target module | PV915 OTG, USB `VID 0xA7A9 / PID 0x0619` (`JXPalm_OpenDevice(2, …)`) |

### Prerequisites (one‑time, per PC)

1. **.NET 8 SDK** — already installed here (`global.json` pins `8.0.301`).
2. **Visual C++ 2015‑2022 Redistributable (x64)** — `Downloads\windows software demo (test ).zip\driver\VC_redist.x64.exe`.
3. **WinUSB driver for the scanner** — plug the PV915 in, run `docs/vendor/zadig-2.9.exe`,
   `Options ▸ List All Devices`, select the palm‑vein device (`VID A7A9`), target driver
   **WinUSB**, `Replace/Install Driver`. Without this the SDK returns `-41 USB permission`.

### Run

```powershell
dotnet run --project src/ConnectEd.Palm     # or open ConnectEd.Palm.sln in Visual Studio 2022 (F5)
```

The app auto‑connects on launch. With no device it shows *"No palm‑vein device detected"* in
the activity log — that is expected until the scanner + driver are in place.

Smoke‑test the hardware without this app: install the driver, then run the vendor GUI tester
`Downloads\windows software demo (test ).zip\MagicVein_EN.zip → release\MagicVein.exe`.

### Project layout

```
src/ConnectEd.Palm/
  Interop/        P/Invoke surface + return-code text
  Palm/           PalmService — owns the device on one worker thread; enroll/identify/verify
  Data/           SQLite store + DPAPI template encryption
  ViewModels/     MainViewModel (all app state + commands)
  Views/          MainWindow — Fluent 3-pane UI
  runtime/        native JXPalmAPI.dll + libusb-1.0.dll (copied next to the exe on build)
```

### Notes / limits

- **x64 only** — the native DLLs ship x64; the project is pinned to `win-x64`.
- The SDK's built‑in 1:N store is **in memory**; this app is the system of record and
  re‑loads every template into the matcher on startup (`MainViewModel.InitialiseAsync`).
- Match threshold `65` and enrol quality floor `80` come from `JXPalmAPI.h`
  (`Interop/JXPalmNative.cs`).
- Templates: raw feature 100 KB (×5 per enrol), verify feature 40 KB, registration
  template 10 KB (the one persisted).

## Android

| | |
|---|---|
| UI | Jetpack Compose, Material 3 (dynamic color, dark mode) |
| Device | vendor AAR `com.xinran.device` (`android/app/libs/JXPalm_915_android_OTG_2050220.aar`) — see `palm/PalmScanner.kt` |
| Storage | SQLite (`SQLiteOpenHelper`), templates AES‑256‑GCM encrypted with an Android Keystore key |
| Target module | PV915 OTG over USB‑Host, VID `0xA7A9` / PID `0x0619` (`android/app/src/main/res/xml/usb_device_filter.xml`) |

### Build

```powershell
cd android
./gradlew.bat :app:assembleDebug
```
APK: `android/app/build/outputs/apk/debug/app-debug.apk`. Gradle 8.7 + AGP 8.5.2 + Kotlin 2.0
(pinned in `build.gradle.kts` / `gradle/wrapper`); first build downloads the Gradle
distribution and dependencies.

### Run — see `docs/ANDROID-SETUP.md`

This PC only **builds** the app. It has to run on a real ARM Android phone/tablet (no
emulator — the vendor's native libs aren't built for x86) with USB‑OTG support; the scanner
plugs into *that phone*, not this PC. `docs/ANDROID-SETUP.md` covers installing the APK
(`adb install` or sideload) and connecting the scanner.

### Project layout

```
android/app/src/main/kotlin/com/connected/palm/
  palm/       PalmScanner (owns the SDK's callback-driven lifecycle) + PalmModels (states, PalmZone)
  data/       SQLite store (PalmRepository/PalmDbHelper) + Keystore template encryption
  ui/         PalmViewModel + MainScreen (Compose) + Material 3 theme
  MainActivity.kt
android/app/src/main/res/xml/usb_device_filter.xml   USB auto-launch/permission filter
android/app/libs/                                     vendor AAR
```

### Notes / limits

- **Callback-driven SDK, unlike Windows**: once streaming, the device continuously attempts
  1:N recognition on its own (`onMatch`) — there's no explicit "identify" action in the UI,
  recognition just happens live whenever a database is loaded. See `docs/SDK-ANDROID.md`.
- Match threshold `650` and the enrol flow come from the vendor's own Android demo — a
  **different native library from Windows**, with its own score scale; don't mix the two up.
- The distance‑guidance thresholds (`PalmZone` in `palm/PalmModels.kt`) are carried over from
  the Windows SDK's documented millimetre range as a starting assumption — the Android guide
  doesn't document `onDistance()`'s unit, so this needs recalibrating against real hardware.
- Biometric templates are excluded from Android auto backup (`android:allowBackup="false"`).
