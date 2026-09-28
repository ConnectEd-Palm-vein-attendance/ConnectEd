# Graph Report - ConnectEd  (2026-09-28)

## Corpus Check
- cluster-only mode — file stats not available

## Summary
- 655 nodes · 1033 edges · 39 communities (32 shown, 7 thin omitted)
- Extraction: 90% EXTRACTED · 9% INFERRED · 1% AMBIGUOUS · INFERRED: 89 edges (avg confidence: 0.68)
- Token cost: 87,733 input · 2,484 output

## Graph Freshness
- Built from commit: `94e55d5d`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- Windows Palm Service Core
- Android Main Screen UI
- Android Palm Data Models
- Windows Palm Data Layer
- WPF App Project Structure
- Windows Main ViewModel
- Android SDK Reference Docs
- WPF UI Bindings & Converters
- Android Palm Scanner Wrapper
- Windows Native SDK Interop
- Windows SDK Reference Docs
- Android App Entry & Theme
- Android SQLite Repository
- Palm Position States
- Android Scan UI Components
- Android Screen UI Components
- Windows Project Dependencies
- WPF Enroll Button Handling
- Project README
- Android Positioning Cue UI
- Native SDK Headers
- Gradle Wrapper Script
- Position Visualization Converters
- Palm Match Thresholds
- Android Setup Docs
- Hold Scale Animation
- Android Setup Steps
- Name Input Textbox
- Windows SDK Vendor Reference
- Android Native SDK Calls
- Device Lifecycle Native Calls
- Android Build & Security Config
- Windows App Architecture Overview
- Android Vendor SDK Sample
- User Query Native Calls

## God Nodes (most connected - your core abstractions)
1. `MainViewModel` - 62 edges
2. `FluentWindow` - 59 edges
3. `PalmService` - 40 edges
4. `PalmScanner` - 21 edges
5. `JXPalmNative` - 21 edges
6. `EnrolledUser` - 12 edges
7. `Windows Build (ConnectEd.Palm)` - 12 edges
8. `SDK-ANDROID.md (com.xinran.device reference)` - 12 edges
9. `PalmDeviceState` - 11 edges
10. `PalmDatabase` - 11 edges

## Surprising Connections (you probably didn't know these)
- `PalmZone distance guidance (ported)` --semantically_similar_to--> `Positioning thresholds - known unknown`  [INFERRED] [semantically similar]
  README.md → docs/ANDROID-SETUP.md
- `PV915 scanner module` --semantically_similar_to--> `PV915 (A7A9:0619, index 2)`  [INFERRED] [semantically similar]
  README.md → docs/SDK-WINDOWS.md
- `usb_device_filter.xml` --semantically_similar_to--> `usb_device_filter.xml (VID/PID auto-launch)`  [INFERRED] [semantically similar]
  README.md → docs/SDK-ANDROID.md
- `Android match threshold 650` --semantically_similar_to--> `Android identify threshold 650 (PalmMatch.IDENTIFY_THRESHOLD)`  [INFERRED] [semantically similar]
  README.md → docs/SDK-ANDROID.md
- `Windows match threshold 65` --semantically_similar_to--> `Windows match threshold 65 (score 0-100)`  [INFERRED] [semantically similar]
  README.md → docs/SDK-WINDOWS.md

## Import Cycles
- None detected.

## Communities (39 total, 7 thin omitted)

### Community 0 - "Windows Palm Service Core"
Cohesion: 0.06
Nodes (39): PalmPosition, CancellationToken, ConcurrentQueue, Func, IDisposable, IProgress, Job, ManualResetEventSlim (+31 more)

### Community 1 - "Android Main Screen UI"
Cohesion: 0.04
Nodes (55): adjust, androidview, animatefloat, arrangement, asimagebitmap, aspectratio, background, border (+47 more)

### Community 2 - "Android Palm Data Models"
Cohesion: 0.04
Nodes (40): EnrolledUser, IdentifyOutcome, PalmDeviceState, Connecting, Disconnected, Enrolling, Faulted, Ready (+32 more)

### Community 3 - "Windows Palm Data Layer"
Cohesion: 0.07
Nodes (20): ConnectEd.Palm.Data, DateTime, IReadOnlyList, microsoft_data_sqlite, RelayCommand, ResultKind, SqliteConnection, EnrolledUser (+12 more)

### Community 4 - "WPF App Project Structure"
Cohesion: 0.06
Nodes (37): communitytoolkit_mvvm_componentmodel, communitytoolkit_mvvm_input, ConnectEd.Palm.Palm, ConnectEd.Palm.Converters, ConnectEd.Palm.Interop, ConnectEd.Palm, ConnectEd.Palm.ViewModels, ConnectEd.Palm.Views (+29 more)

### Community 5 - "Windows Main ViewModel"
Cohesion: 0.06
Nodes (30): Action, CancellationTokenSource, ImageSource, ObservableCollection, ObservableObject, MainViewModel, ActivityLog, CanEnrol (+22 more)

### Community 6 - "Android SDK Reference Docs"
Cohesion: 0.22
Nodes (8): Android SDK (`com.xinran.device`) — distilled reference, Callback-driven, not poll-driven, Connect, Distance / positioning guidance — unverified assumption, Enrol (5-shot, done for you by the native layer), Hardware constraints (unchanged from earlier investigation), Other useful calls, Recognise (continuous, built-in 1:N store)

### Community 7 - "WPF UI Bindings & Converters"
Cohesion: 0.06
Nodes (33): ActivityLog, ClearAllCommand, ConnectCommand, ContinuousIdentify, BoolVis, DistText, FracLen, PosBrush (+25 more)

### Community 8 - "Android Palm Scanner Wrapper"
Cohesion: 0.09
Nodes (19): EnrollOutcome, ByteArray, PalmDeviceState, PalmTracking, PalmScanner, asstateflow, CancellableContinuation, jxpalmapilistener (+11 more)

### Community 9 - "Windows Native SDK Interop"
Cohesion: 0.21
Nodes (3): DllImport, JXPalmNative, IntPtr

### Community 10 - "Windows SDK Reference Docs"
Cohesion: 0.22
Nodes (8): Buffer sizes, Enrol (5‑shot merge), JXPalmAPI.dll — distilled reference, Lifecycle, Match, Model / transport, Preview & positioning, Return codes

### Community 11 - "Android App Entry & Theme"
Cohesion: 0.13
Nodes (15): MainActivity, ConnectEdPalmTheme(), build, Bundle, ComponentActivity, composable, darkcolorscheme, dynamicdarkcolorscheme (+7 more)

### Community 12 - "Android SQLite Repository"
Cohesion: 0.09
Nodes (18): PalmDbHelper, ByteArray, EnrolledUser, PalmRepository, ByteArray, TemplateCrypto, cipher, contentvalues (+10 more)

### Community 14 - "Palm Position States"
Cohesion: 0.40
Nodes (5): PalmPosition, Good, None, TooClose, TooFar

### Community 15 - "Android Scan UI Components"
Cohesion: 0.25
Nodes (9): action(), BitmapView(), brush(), DistanceMeter(), guidance(), PositionCard(), Bitmap, Color (+1 more)

### Community 16 - "Android Screen UI Components"
Cohesion: 0.39
Nodes (9): ActivityLogCard(), EnrollRow(), EnrolledUser, MainScreen(), PreviewCard(), ResultBanner(), ScannerStatusCard(), UserRow() (+1 more)

### Community 17 - "Windows Project Dependencies"
Cohesion: 0.22
Nodes (6): net8.0-windows, CommunityToolkit.Mvvm (8.4.2), Microsoft.Data.Sqlite (8.0.11), Microsoft.Extensions.DependencyInjection (8.0.1), WPF-UI (4.3.0), Microsoft.NET.Sdk

### Community 18 - "WPF Enroll Button Handling"
Cohesion: 0.25
Nodes (6): CanEnrol, RoutedEventArgs, EnrollButton, MainWindow, StartupEventArgs, Button

### Community 19 - "Project README"
Cohesion: 0.17
Nodes (11): Android, Build, ConnectEd · Palm Vein, Notes / limits, Notes / limits, Prerequisites (one‑time, per PC), Project layout, Project layout (+3 more)

### Community 20 - "Android Positioning Cue UI"
Cohesion: 0.40
Nodes (5): Alignment, CueBubble(), HoldStillCue(), PositionCue(), androidx

### Community 22 - "Gradle Wrapper Script"
Cohesion: 0.70
Nodes (4): gradlew script, die(), save(), warn()

### Community 23 - "Position Visualization Converters"
Cohesion: 0.40
Nodes (5): EnumVis, PalmPosition, PalmPosition, HoldCue, Border

### Community 24 - "Palm Match Thresholds"
Cohesion: 0.18
Nodes (13): libPalmDevice.so (native lib, Android), Android identify threshold 650 (PalmMatch.IDENTIFY_THRESHOLD), Rationale: keep Android threshold separate from Windows constant, JXPalm_addUser(handle, userId, reg), JXPalm_CapturePalmImageAndTemplate(...), JXPalm_clearUsers, JXPalm_delUser, JXPalm_identity(handle, ver, &bestId, &score) (+5 more)

### Community 25 - "Android Setup Docs"
Cohesion: 0.18
Nodes (11): ANDROID-SETUP.md (running the Android app), Option A: USB debugging / adb install, Build step (gradlew assembleDebug), Enrol/identify interplay - known unknown, Match threshold 650 - known unknown, Positioning thresholds - known unknown, Powered OTG hub workaround, Rationale: PalmZone thresholds ported from Windows as guess (+3 more)

### Community 27 - "Android Setup Steps"
Cohesion: 0.29
Nodes (6): 1. Build, 2. Get it onto a phone, 3. Connect the scanner, 4. What to check first, Known unknowns to report back, Running the Android app

### Community 29 - "Windows SDK Vendor Reference"
Cohesion: 0.15
Nodes (15): onDistance(float), SDK-WINDOWS.md (JXPalmAPI.dll reference), JXPalm_GetImg(handle, buf, 307200), JXPalm_GetPalmHeight(handle, &mm), JXPalmAPI.dll, Interop/JXPalmNative.cs (mirror, referenced), libusb-1.0.dll, Return code table (0, -1..-60) (+7 more)

### Community 33 - "Android Native SDK Calls"
Cohesion: 0.13
Nodes (15): dbAdd, dbClear, dbCount, dbDel, dbIdentify(verTemplate, idOut, false), JXPalmAPITool.getPalmInstance(), JXPalmUSBManager, onCapture(code, image) (+7 more)

### Community 34 - "Device Lifecycle Native Calls"
Cohesion: 0.24
Nodes (10): JXPalm_CloseDevice(handle), JXPalm_GetDeviceCount(&n), JXPalm_GetVersion(buf,64), JXPalm_Init(maxUsers, &handle), JXPalm_OpenDevice(index, handle), JXPalm_SetParameter(handle, 3001, …), JXPalm_Terminate(handle), PV910A (A7A9:0617, index 0) (+2 more)

### Community 35 - "Android Build & Security Config"
Cohesion: 0.20
Nodes (10): ConnectEd README, Vendor AAR com.xinran.device, Android Build, AES-256-GCM w/ Android Keystore, SQLite store (Android, SQLiteOpenHelper), JXPalm_OpenDevice(2, …), PalmZone distance guidance (ported), PV915 scanner module (+2 more)

### Community 36 - "Windows App Architecture Overview"
Cohesion: 0.27
Nodes (10): DPAPI template encryption, Enrol quality floor 80, MagicVein.exe vendor GUI tester, MainViewModel, MainWindow (Fluent 3-pane UI), PalmService (Palm/ owns device thread), Rationale: app is system of record (SDK store is RAM-only), SQLite store (Windows, palm.db) (+2 more)

### Community 37 - "Android Vendor SDK Sample"
Cohesion: 0.25
Nodes (8): SDK-ANDROID.md (com.xinran.device reference), Hardware constraints (arm64-v8a/armeabi-v7a only, no emulator), onFeatureInfo(code, imageQuality, templateQuality, rect[8]), PalmActivity.java (vendor palmdemo sample), JXPalmAPITool.renderCroppedGreyScaleBitmap, Palm vein module SDK User Guide.pdf (vendor), usb_device_filter.xml (VID/PID auto-launch), JXPalmApi.verify(regFeature, verFeature)

### Community 38 - "User Query Native Calls"
Cohesion: 0.67
Nodes (3): JXPalm_getUserCount, JXPalm_getUserList, JXPalm_queryUser

## Ambiguous Edges - Review These
- `Windows match threshold 65` → `Interop/JXPalmNative.cs (referenced)`  [AMBIGUOUS]
  README.md · relation: references
- `Interop/JXPalmNative.cs (mirror, referenced)` → `SDK-WINDOWS.md (JXPalmAPI.dll reference)`  [AMBIGUOUS]
  docs/SDK-WINDOWS.md · relation: references
- `Interop/JXPalmNative.cs (mirror, referenced)` → `JXPalmAPI.dll`  [AMBIGUOUS]
  docs/SDK-WINDOWS.md · relation: implements
- `Interop/JXPalmNative.cs (referenced)` → `Enrol quality floor 80`  [AMBIGUOUS]
  README.md · relation: references
- `Interop/JXPalmNative.cs (referenced)` → `JXPalmAPI.dll (native, x64)`  [AMBIGUOUS]
  README.md · relation: references
- `PalmScanner.kt (mirrored implementation)` → `SDK-ANDROID.md (com.xinran.device reference)`  [AMBIGUOUS]
  docs/SDK-ANDROID.md · relation: references
- `PalmScanner.kt (mirrored implementation)` → `JXPalmAPITool.getPalmInstance()`  [AMBIGUOUS]
  docs/SDK-ANDROID.md · relation: implements
- `palm/PalmScanner.kt (referenced)` → `Vendor AAR com.xinran.device`  [AMBIGUOUS]
  README.md · relation: references
- `onEnroll(code, times, verifyTemplate, regTemplate)` → `onMatch(code, verifyTemplate, image)`  [AMBIGUOUS]
  docs/SDK-ANDROID.md · relation: conceptually_related_to
- `onEnroll(code, times, verifyTemplate, regTemplate)` → `Rationale (unconfirmed): vendor FSM suspends onMatch during enroll`  [AMBIGUOUS]
  docs/SDK-ANDROID.md · relation: rationale_for

## Knowledge Gaps
- **141 isolated node(s):** `IdentifyOutcome`, `PalmMatch`, `PalmTracking`, `Connecting`, `Disconnected` (+136 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 305 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **7 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **What is the exact relationship between `Windows match threshold 65` and `Interop/JXPalmNative.cs (referenced)`?**
  _Edge tagged AMBIGUOUS (relation: references) - confidence is low._
- **What is the exact relationship between `Interop/JXPalmNative.cs (mirror, referenced)` and `SDK-WINDOWS.md (JXPalmAPI.dll reference)`?**
  _Edge tagged AMBIGUOUS (relation: references) - confidence is low._
- **What is the exact relationship between `Interop/JXPalmNative.cs (mirror, referenced)` and `JXPalmAPI.dll`?**
  _Edge tagged AMBIGUOUS (relation: implements) - confidence is low._
- **What is the exact relationship between `Interop/JXPalmNative.cs (referenced)` and `Enrol quality floor 80`?**
  _Edge tagged AMBIGUOUS (relation: references) - confidence is low._
- **What is the exact relationship between `Interop/JXPalmNative.cs (referenced)` and `JXPalmAPI.dll (native, x64)`?**
  _Edge tagged AMBIGUOUS (relation: references) - confidence is low._
- **What is the exact relationship between `PalmScanner.kt (mirrored implementation)` and `SDK-ANDROID.md (com.xinran.device reference)`?**
  _Edge tagged AMBIGUOUS (relation: references) - confidence is low._
- **What is the exact relationship between `PalmScanner.kt (mirrored implementation)` and `JXPalmAPITool.getPalmInstance()`?**
  _Edge tagged AMBIGUOUS (relation: implements) - confidence is low._