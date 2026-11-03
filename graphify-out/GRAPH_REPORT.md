# Graph Report - ConnectEd  (2026-10-12)

## Corpus Check
- 52 files · ~90,709 words
- Verdict: corpus is large enough that graph structure adds value.
- Unclassified: 16 file(s) not represented in the graph (top: .xml 4, (none) 2, .properties 2)

## Summary
- 980 nodes · 1960 edges · 74 communities (48 shown, 26 thin omitted)
- Extraction: 94% EXTRACTED · 6% INFERRED · 1% AMBIGUOUS · INFERRED: 112 edges (avg confidence: 0.71)
- Token cost: 0 input · 0 output

## Graph Freshness
- Built from commit: `cd93a764`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- .PumpPreview
- SessionViewModel.kt
- PalmPosition
- PalmDatabase
- MainViewModel.cs
- MainViewModel
- Android SDK Reference Docs
- FluentWindow
- PalmScanner
- CultureInfo
- Windows SDK Reference Docs
- Theme.kt
- PalmDbHelper
- PlaceholderScreens.kt
- SessionViewModel
- ClassRepository
- Windows Project Dependencies
- MainWindow
- Project README
- EnrolScreen.kt
- Native SDK Headers
- JXPalmNative
- Student
- Palm Match Thresholds
- Android Setup Docs
- PalmService
- Android Setup Steps
- .SetResult
- Windows SDK Vendor Reference
- Android Native SDK Calls
- Device Lifecycle Native Calls
- Android Build & Security Config
- Windows App Architecture Overview
- Android Vendor SDK Sample
- User Query Native Calls
- DetailsStep
- AttendanceMark
- MainScreen.kt
- LockedScreen.kt
- AppShell.kt
- .RunOnWorker
- PalmDeviceState
- .Enroll
- PinHasher.kt
- EnrolledUser
- PinResult
- RosterTab
- palmdevicestate
- palmzone
- asimagebitmap
- LockMode
- darkcolorscheme
- dynamicdarkcolorscheme
- dynamiclightcolorscheme
- ResultKind
- localcontext
- Teacher
- topappbar
- DemoSeeder
- PalmDeviceState
- PalmTracking
- Modifier
- Color
- Modifier
- PalmPosition
- Color
- androidx
- person
- SnapshotStateMap

## God Nodes (most connected - your core abstractions)
1. `MainViewModel` - 62 edges
2. `FluentWindow` - 59 edges
3. `ClassRepository` - 46 edges
4. `PalmService` - 40 edges
5. `PalmScanner` - 25 edges
6. `SessionViewModel` - 21 edges
7. `JXPalmNative` - 21 edges
8. `Student` - 13 edges
9. `PalmDbHelper` - 13 edges
10. `PalmDeviceState` - 13 edges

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

## Communities (74 total, 26 thin omitted)

### Community 0 - ".PumpPreview"
Cohesion: 0.11
Nodes (14): PalmPosition, PalmFrame, PalmPosition, Good, None, TooClose, TooFar, PalmTracking (+6 more)

### Community 1 - "SessionViewModel.kt"
Cohesion: 0.10
Nodes (23): ScanEvent, application, assharedflow, bufferoverflow, cancellationexception, delay, dispatchers, enrolleduser (+15 more)

### Community 2 - "PalmPosition"
Cohesion: 0.14
Nodes (20): PalmPosition, Good, None, TooClose, TooFar, BitmapView(), CaptureDotsRow(), CaptureRing() (+12 more)

### Community 3 - "PalmDatabase"
Cohesion: 0.21
Nodes (5): IReadOnlyList, SqliteConnection, PalmDatabase, FilePath, TemplateProtector

### Community 4 - "MainViewModel.cs"
Cohesion: 0.05
Nodes (32): communitytoolkit_mvvm_componentmodel, communitytoolkit_mvvm_input, ConnectEd.Palm.Palm, ConnectEd.Palm.Data, ConnectEd.Palm.Interop, ConnectEd.Palm, ConnectEd.Palm.ViewModels, ConnectEd.Palm.Views (+24 more)

### Community 5 - "MainViewModel"
Cohesion: 0.06
Nodes (27): Action, CancellationTokenSource, ImageSource, ObservableCollection, ObservableObject, MainViewModel, ActivityLog, CanEnrol (+19 more)

### Community 6 - "Android SDK Reference Docs"
Cohesion: 0.22
Nodes (8): Android SDK (`com.xinran.device`) — distilled reference, Callback-driven, not poll-driven, Connect, Distance / positioning guidance — unverified assumption, Enrol (5-shot, done for you by the native layer), Hardware constraints (unchanged from earlier investigation), Other useful calls, Recognise (continuous, built-in 1:N store)

### Community 7 - "FluentWindow"
Cohesion: 0.05
Nodes (45): ActivityLog, ClearAllCommand, ConnectCommand, ContinuousIdentify, BoolVis, DistText, EnumVis, FracLen (+37 more)

### Community 8 - "PalmScanner"
Cohesion: 0.06
Nodes (35): EnrollOutcome, IdentifyOutcome, PalmDeviceState, Connecting, Disconnected, Enrolling, Faulted, Ready (+27 more)

### Community 9 - "CultureInfo"
Cohesion: 0.15
Nodes (14): ConnectEd.Palm.Converters, CultureInfo, IValueConverter, SolidColorBrush, BoolToVisibilityConverter, DistanceToTextConverter, EnumToVisibilityConverter, FractionToLengthConverter (+6 more)

### Community 10 - "Windows SDK Reference Docs"
Cohesion: 0.22
Nodes (8): Buffer sizes, Enrol (5‑shot merge), JXPalmAPI.dll — distilled reference, Lifecycle, Match, Model / transport, Preview & positioning, Return codes

### Community 11 - "Theme.kt"
Cohesion: 0.07
Nodes (25): MainActivity, AttendanceSounds, ConnectEdPalmTheme(), audioattributes, Bundle, ComponentActivity, concurrenthashmap, connectedpalmtheme (+17 more)

### Community 12 - "PalmDbHelper"
Cohesion: 0.07
Nodes (23): EnrolledUser, PalmDbHelper, ByteArray, EnrolledUser, PalmRepository, ByteArray, TemplateCrypto, cipher (+15 more)

### Community 14 - "PlaceholderScreens.kt"
Cohesion: 0.18
Nodes (14): Alignment, ComingSoonScreen(), placeholderCardBorder(), placeholderCardColors(), SyncStatsScreen(), Color, column, composable (+6 more)

### Community 15 - "SessionViewModel"
Cohesion: 0.06
Nodes (64): ConnectEdApp(), EnrolViewModel, PalmViewModel, MainTabs(), DayDetail(), DetailRow(), formatDay(), formatTime() (+56 more)

### Community 16 - "ClassRepository"
Cohesion: 0.08
Nodes (4): SchoolClass, ClassRepository, ByteArray, PinState

### Community 17 - "Windows Project Dependencies"
Cohesion: 0.22
Nodes (6): net8.0-windows, CommunityToolkit.Mvvm (8.4.2), Microsoft.Data.Sqlite (8.0.11), Microsoft.Extensions.DependencyInjection (8.0.1), WPF-UI (4.3.0), Microsoft.NET.Sdk

### Community 18 - "MainWindow"
Cohesion: 0.25
Nodes (6): CanEnrol, RoutedEventArgs, EnrollButton, MainWindow, StartupEventArgs, Button

### Community 19 - "Project README"
Cohesion: 0.17
Nodes (11): Android, Build, ConnectEd · Palm Vein, Notes / limits, Notes / limits, Prerequisites (one‑time, per PC), Project layout, Project layout (+3 more)

### Community 20 - "EnrolScreen.kt"
Cohesion: 0.13
Nodes (26): adjust, PalmZone, aspectratio, border, canvas, check, checkbox, checkcircle (+18 more)

### Community 22 - "JXPalmNative"
Cohesion: 0.23
Nodes (3): DllImport, JXPalmNative, IntPtr

### Community 23 - "Student"
Cohesion: 0.14
Nodes (10): AttendanceSession, AttendanceStatus, Absent, Present, MarkMethod, Manual, Palm, SessionRosterRow (+2 more)

### Community 24 - "Palm Match Thresholds"
Cohesion: 0.18
Nodes (13): libPalmDevice.so (native lib, Android), Android identify threshold 650 (PalmMatch.IDENTIFY_THRESHOLD), Rationale: keep Android threshold separate from Windows constant, JXPalm_addUser(handle, userId, reg), JXPalm_CapturePalmImageAndTemplate(...), JXPalm_clearUsers, JXPalm_delUser, JXPalm_identity(handle, ver, &bestId, &score) (+5 more)

### Community 25 - "Android Setup Docs"
Cohesion: 0.18
Nodes (11): ANDROID-SETUP.md (running the Android app), Option A: USB debugging / adb install, Build step (gradlew assembleDebug), Enrol/identify interplay - known unknown, Match threshold 650 - known unknown, Positioning thresholds - known unknown, Powered OTG hub workaround, Rationale: PalmZone thresholds ported from Windows as guess (+3 more)

### Community 26 - "PalmService"
Cohesion: 0.21
Nodes (10): ConcurrentQueue, IDisposable, Job, ManualResetEventSlim, DeviceOpenResult, PalmService, SdkVersion, State (+2 more)

### Community 27 - "Android Setup Steps"
Cohesion: 0.29
Nodes (6): 1. Build, 2. Get it onto a phone, 3. Connect the scanner, 4. What to check first, Known unknowns to report back, Running the Android app

### Community 28 - ".SetResult"
Cohesion: 0.28
Nodes (4): RelayCommand, ResultKind, IdentifyResult, Task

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

### Community 39 - "DetailsStep"
Cohesion: 0.13
Nodes (22): ConsentRow(), DetailsStep(), DisabledQrFallbackLink(), enrolCardBorder(), enrolCardColors(), EnrolViewModel, PalmViewModel, LearnerInfoRow() (+14 more)

### Community 40 - "AttendanceMark"
Cohesion: 0.33
Nodes (4): AttendanceMark, RosterAvatar(), RosterRow(), TextButtonUndo()

### Community 41 - "MainScreen.kt"
Cohesion: 0.07
Nodes (34): absentink, absentsurface, alertdialog, androidview, animatefloat, arrangement, arrowforward, boxscope (+26 more)

### Community 42 - "LockedScreen.kt"
Cohesion: 0.11
Nodes (37): background, borderstroke, box, button, card, carddefaults, circularprogressindicator, clickable (+29 more)

### Community 43 - "AppShell.kt"
Cohesion: 0.07
Nodes (28): AppDestination, Attendance, Learners, NewEnrol, SyncStats, disposableeffect, groups, horizontaldivider (+20 more)

### Community 44 - ".RunOnWorker"
Cohesion: 0.26
Nodes (6): CancellationToken, Func, VerifyResult, Job, Task, TaskCompletionSource

### Community 45 - "PalmDeviceState"
Cohesion: 0.25
Nodes (7): PalmDeviceState, Connecting, Disconnected, Enrolling, Faulted, Identifying, Ready

### Community 46 - ".Enroll"
Cohesion: 0.24
Nodes (6): IProgress, msg, ok, PalmCodes, EnrollResult, ver

### Community 47 - "PinHasher.kt"
Cohesion: 0.24
Nodes (6): ByteArray, PinHasher, messagedigest, pbekeyspec, secretkeyfactory, securerandom

### Community 48 - "EnrolledUser"
Cohesion: 0.22
Nodes (8): DateTime, EnrolledUser, AlgoVersion, CreatedLocal, CreatedUtc, Name, Template, UserId

### Community 49 - "PinResult"
Cohesion: 0.25
Nodes (8): describe(), Invalid, LockedOut, NoPin, Ok, PinResult, StudentEdit, Wrong

### Community 50 - "RosterTab"
Cohesion: 0.67
Nodes (3): RosterTab, NotHere, Present

### Community 54 - "LockMode"
Cohesion: 0.29
Nodes (7): LockMode, Home, PinLogin, SetupCreatePin, SetupPalm, SetupPick, SetupVerifyPin

### Community 58 - "ResultKind"
Cohesion: 0.40
Nodes (5): ResultKind, Failure, Info, None, Success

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
- **165 isolated node(s):** `Present`, `Absent`, `Palm`, `Manual`, `Disconnected` (+160 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 358 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **26 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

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