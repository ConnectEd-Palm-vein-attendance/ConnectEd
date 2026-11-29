# Graph Report - ConnectEd  (2026-11-03)

## Corpus Check
- 62 files · ~107,809 words
- Verdict: corpus is large enough that graph structure adds value.
- Unclassified: 17 file(s) not represented in the graph (top: .xml 5, (none) 2, .properties 2)

## Summary
- 1212 nodes · 2460 edges · 106 communities (68 shown, 38 thin omitted)
- Extraction: 95% EXTRACTED · 5% INFERRED · 0% AMBIGUOUS · INFERRED: 121 edges (avg confidence: 0.72)
- Token cost: 0 input · 0 output

## Graph Freshness
- Built from commit: `8872af45`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- .PumpPreview
- SessionViewModel.kt
- PalmScanPanel.kt
- PalmDatabase
- CultureInfo
- MainViewModel
- Android SDK Reference Docs
- FluentWindow
- PalmScanner.kt
- SyncRepository
- Windows SDK Reference Docs
- Theme.kt
- PalmDbHelper
- SyncStatsScreen
- LockedScreen
- ClassRepository
- Windows Project Dependencies
- App
- Project README
- EnrolScreen.kt
- Native SDK Headers
- JXPalmNative
- ClassModels.kt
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
- PalmViewModel
- Student
- MainScreen.kt
- SyncStatsScreen.kt
- AppShell.kt
- .RunOnWorker
- PalmDeviceState
- .Enroll
- PinHasher.kt
- EnrolledUser
- PinResult
- RosterTab
- SyncRepository.kt
- SimulatedCsgTransport
- asimagebitmap
- LockMode
- darkcolorscheme
- dynamicdarkcolorscheme
- dynamiclightcolorscheme
- ResultKind
- QrScanPanel.kt
- Teacher
- topappbar
- SessionViewModel
- .seedIfNeeded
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
- RosterImporter.kt
- gen_rosters.py
- SyncAck
- QrCards.kt
- AttendanceScreen
- PalmModels.kt
- PalmScanner
- PalmViewModel.kt
- DayDetail
- SchoolClass
- QrCards
- EnrolViewModel.kt
- EnrolCapturePanel
- .addUser
- PalmDeviceState
- QrPayload
- AppDestination
- gradlew
- PalmPosition
- SyncEntry
- .emitLog
- .setPin
- ByteArray
- PalmViewModel
- PalmViewModel
- PalmViewModel
- PalmViewModel
- EnrolledUser
- PalmViewModel
- PalmViewModel
- school

## God Nodes (most connected - your core abstractions)
1. `MainViewModel` - 62 edges
2. `FluentWindow` - 59 edges
3. `ClassRepository` - 52 edges
4. `PalmService` - 40 edges
5. `SyncRepository` - 30 edges
6. `SessionViewModel` - 28 edges
7. `PalmScanner` - 23 edges
8. `PalmViewModel` - 21 edges
9. `JXPalmNative` - 21 edges
10. `Student` - 20 edges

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

## Communities (106 total, 38 thin omitted)

### Community 0 - ".PumpPreview"
Cohesion: 0.17
Nodes (9): PalmPosition, PalmFrame, PalmTracking, InZone, PalmZone, GoodBandBottomFraction, GoodBandHeightFraction, GoodBandTopFraction (+1 more)

### Community 1 - "SessionViewModel.kt"
Cohesion: 0.11
Nodes (20): ScanEvent, SyncProgress, AndroidViewModel, application, calendar, completabledeferred, connectivitymanager, delay (+12 more)

### Community 2 - "PalmScanPanel.kt"
Cohesion: 0.15
Nodes (19): adjust, BitmapView(), CaptureRing(), IdentifyRing(), Modifier, PositionFeedbackPill(), TargetZoneGauge(), Bitmap (+11 more)

### Community 3 - "PalmDatabase"
Cohesion: 0.19
Nodes (5): IReadOnlyList, SqliteConnection, PalmDatabase, FilePath, TemplateProtector

### Community 4 - "CultureInfo"
Cohesion: 0.06
Nodes (37): communitytoolkit_mvvm_componentmodel, communitytoolkit_mvvm_input, ConnectEd.Palm.Palm, ConnectEd.Palm.Converters, ConnectEd.Palm.Interop, ConnectEd.Palm, ConnectEd.Palm.ViewModels, ConnectEd.Palm.Views (+29 more)

### Community 5 - "MainViewModel"
Cohesion: 0.06
Nodes (26): Action, CancellationTokenSource, ImageSource, ObservableCollection, ObservableObject, MainViewModel, ActivityLog, CanEnrol (+18 more)

### Community 6 - "Android SDK Reference Docs"
Cohesion: 0.22
Nodes (8): Android SDK (`com.xinran.device`) — distilled reference, Callback-driven, not poll-driven, Connect, Distance / positioning guidance — unverified assumption, Enrol (5-shot, done for you by the native layer), Hardware constraints (unchanged from earlier investigation), Other useful calls, Recognise (continuous, built-in 1:N store)

### Community 7 - "FluentWindow"
Cohesion: 0.05
Nodes (46): ActivityLog, ClearAllCommand, ConnectCommand, ContinuousIdentify, BoolVis, DistText, EnumVis, FracLen (+38 more)

### Community 8 - "PalmScanner.kt"
Cohesion: 0.15
Nodes (15): NotExportedReceiverContext, asstateflow, BroadcastReceiver, build, contextcompat, ContextWrapper, Intent, IntentFilter (+7 more)

### Community 9 - "SyncRepository"
Cohesion: 0.13
Nodes (9): Completed, NotConfigured, NothingDue, Offline, SyncItem, SyncRepository, SyncRunResult, sent (+1 more)

### Community 10 - "Windows SDK Reference Docs"
Cohesion: 0.22
Nodes (8): Buffer sizes, Enrol (5‑shot merge), JXPalmAPI.dll — distilled reference, Lifecycle, Match, Model / transport, Preview & positioning, Return codes

### Community 11 - "Theme.kt"
Cohesion: 0.07
Nodes (25): MainActivity, AttendanceSounds, ConnectEdPalmTheme(), audioattributes, Bundle, ComponentActivity, concurrenthashmap, connectedpalmtheme (+17 more)

### Community 12 - "PalmDbHelper"
Cohesion: 0.08
Nodes (20): EnrolledUser, Context, SQLiteDatabase, PalmDbHelper, ByteArray, EnrolledUser, PalmRepository, ByteArray (+12 more)

### Community 14 - "SyncStatsScreen"
Cohesion: 0.15
Nodes (23): LatencyStats, AboutSyncFooter(), AuditRow(), DevControlsCard(), DeviceCard(), FailedRow(), formatAgo(), formatDateTime() (+15 more)

### Community 15 - "LockedScreen"
Cohesion: 0.29
Nodes (13): ClassCard(), CreatePinCard(), HomeContent(), lockCardBorder(), lockCardColors(), LockedScreen(), PinEntryCard(), PinField() (+5 more)

### Community 17 - "Windows Project Dependencies"
Cohesion: 0.22
Nodes (6): net8.0-windows, CommunityToolkit.Mvvm (8.4.2), Microsoft.Data.Sqlite (8.0.11), Microsoft.Extensions.DependencyInjection (8.0.1), WPF-UI (4.3.0), Microsoft.NET.Sdk

### Community 18 - "App"
Cohesion: 0.12
Nodes (11): CanEnrol, DispatcherUnhandledExceptionEventArgs, ExitEventArgs, IServiceProvider, RoutedEventArgs, Application, App, EnrollButton (+3 more)

### Community 19 - "Project README"
Cohesion: 0.17
Nodes (11): Android, Build, ConnectEd · Palm Vein, Notes / limits, Notes / limits, Prerequisites (one‑time, per PC), Project layout, Project layout (+3 more)

### Community 20 - "EnrolScreen.kt"
Cohesion: 0.13
Nodes (31): carddefaults, check, checkbox, checkcircle, circleshape, circularprogressindicator, danger, dp (+23 more)

### Community 22 - "JXPalmNative"
Cohesion: 0.21
Nodes (3): DllImport, JXPalmNative, IntPtr

### Community 23 - "ClassModels.kt"
Cohesion: 0.13
Nodes (12): AlreadyMarked, AttendanceMark, AttendanceSession, MarkMethod, Manual, Palm, Qr, MarkOutcome (+4 more)

### Community 24 - "Palm Match Thresholds"
Cohesion: 0.18
Nodes (13): libPalmDevice.so (native lib, Android), Android identify threshold 650 (PalmMatch.IDENTIFY_THRESHOLD), Rationale: keep Android threshold separate from Windows constant, JXPalm_addUser(handle, userId, reg), JXPalm_CapturePalmImageAndTemplate(...), JXPalm_clearUsers, JXPalm_delUser, JXPalm_identity(handle, ver, &bestId, &score) (+5 more)

### Community 25 - "Android Setup Docs"
Cohesion: 0.18
Nodes (11): ANDROID-SETUP.md (running the Android app), Option A: USB debugging / adb install, Build step (gradlew assembleDebug), Enrol/identify interplay - known unknown, Match threshold 650 - known unknown, Positioning thresholds - known unknown, Powered OTG hub workaround, Rationale: PalmZone thresholds ported from Windows as guess (+3 more)

### Community 26 - "PalmService"
Cohesion: 0.18
Nodes (10): ConcurrentQueue, IDisposable, Job, ManualResetEventSlim, DeviceOpenResult, PalmService, SdkVersion, State (+2 more)

### Community 27 - "Android Setup Steps"
Cohesion: 0.29
Nodes (6): 1. Build, 2. Get it onto a phone, 3. Connect the scanner, 4. What to check first, Known unknowns to report back, Running the Android app

### Community 28 - ".SetResult"
Cohesion: 0.35
Nodes (3): RelayCommand, ResultKind, Task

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

### Community 39 - "PalmViewModel"
Cohesion: 0.18
Nodes (17): ConsentRow(), DetailsStep(), enrolCardBorder(), enrolCardColors(), EnrolViewModel, LearnerInfoRow(), LearnerSummary(), NewEnrolScreen() (+9 more)

### Community 40 - "Student"
Cohesion: 0.36
Nodes (4): Student, RosterAvatar(), RosterRow(), TextButtonUndo()

### Community 41 - "MainScreen.kt"
Cohesion: 0.09
Nodes (30): Alignment, ConnectIconChain(), Color, animatefloat, arrangement, arrowforward, border, boxscope (+22 more)

### Community 42 - "SyncStatsScreen.kt"
Cohesion: 0.07
Nodes (43): absentink, absentsurface, alertdialog, AttendanceStatus, Absent, Present, borderstroke, box (+35 more)

### Community 43 - "AppShell.kt"
Cohesion: 0.09
Nodes (22): composable, fillmaxsize, groups, horizontaldivider, howtoreg, ImageVector, lifecycle, lifecycleeventobserver (+14 more)

### Community 44 - ".RunOnWorker"
Cohesion: 0.26
Nodes (5): Func, VerifyResult, Job, Task, TaskCompletionSource

### Community 45 - "PalmDeviceState"
Cohesion: 0.25
Nodes (7): PalmDeviceState, Connecting, Disconnected, Enrolling, Faulted, Identifying, Ready

### Community 46 - ".Enroll"
Cohesion: 0.22
Nodes (8): CancellationToken, IProgress, msg, ok, PalmCodes, EnrollResult, IdentifyResult, ver

### Community 47 - "PinHasher.kt"
Cohesion: 0.24
Nodes (6): ByteArray, PinHasher, messagedigest, pbekeyspec, secretkeyfactory, securerandom

### Community 48 - "EnrolledUser"
Cohesion: 0.12
Nodes (12): ConnectEd.Palm.Data, DateTime, microsoft_data_sqlite, EnrolledUser, AlgoVersion, CreatedLocal, CreatedUtc, Name (+4 more)

### Community 49 - "PinResult"
Cohesion: 0.25
Nodes (8): describe(), Invalid, LockedOut, NoPin, Ok, PinResult, StudentEdit, Wrong

### Community 50 - "RosterTab"
Cohesion: 0.67
Nodes (3): RosterTab, NotHere, Present

### Community 51 - "SyncRepository.kt"
Cohesion: 0.11
Nodes (16): CsgCaptureMethod, AUTHORISED_MANUAL, PALM_VEIN, QR, QueueCounts, SyncRunEntry, SyncState, Failed (+8 more)

### Community 52 - "SimulatedCsgTransport"
Cohesion: 0.13
Nodes (9): android, SimMode, Flaky, Offline, Online, RejectNext, SimulatedCsgTransport, ioexception (+1 more)

### Community 54 - "LockMode"
Cohesion: 0.29
Nodes (7): LockMode, Home, PinLogin, SetupCreatePin, SetupPalm, SetupPick, SetupVerifyPin

### Community 58 - "ResultKind"
Cohesion: 0.33
Nodes (6): ResultKind, Already, Failure, Info, None, Success

### Community 59 - "QrScanPanel.kt"
Cohesion: 0.07
Nodes (34): activityresultcontracts, analyze(), CameraPermission, Denied, Granted, NotAsked, PermissionPrompt(), QrCameraPreview() (+26 more)

### Community 62 - "SessionViewModel"
Cohesion: 0.16
Nodes (19): ConnectEdApp(), EnrolViewModel, SyncViewModel, MainTabs(), admissionLine(), LearnerDialog(), LearnerFormFields(), LearnerRow() (+11 more)

### Community 74 - "RosterImporter.kt"
Cohesion: 0.25
Nodes (9): ImportResult, Context, SQLiteDatabase, RosterAsset, RosterClass, RosterImporter, RosterSchool, RosterStudent (+1 more)

### Community 75 - "gen_rosters.py"
Cohesion: 0.17
Nodes (14): argparse, collections, glob, hashlib, json, openpyxl, os, sys (+6 more)

### Community 76 - "SyncAck"
Cohesion: 0.18
Nodes (9): Acked, Done, Failed, NoBackendTransport, Rejected, Retry, RosterRefreshResult, SyncAck (+1 more)

### Community 77 - "QrCards.kt"
Cohesion: 0.14
Nodes (13): barcodeformat, clipdata, dispatchers, encodehinttype, errorcorrectionlevel, file, fileprovider, paint (+5 more)

### Community 78 - "AttendanceScreen"
Cohesion: 0.21
Nodes (14): AttendanceScreen(), AttendanceSegment, History, Today, AttendanceSummaryCard(), SyncViewModel, RosterSection(), RosterTabChip() (+6 more)

### Community 79 - "PalmModels.kt"
Cohesion: 0.17
Nodes (10): PalmMatch, PalmMatchEvent, PalmPosition, Good, None, TooClose, TooFar, PalmTracking (+2 more)

### Community 80 - "PalmScanner"
Cohesion: 0.23
Nodes (7): EnrollOutcome, PalmScanner, CancellableContinuation, JXPalmUSBManager, score, StateFlow, userId

### Community 81 - "PalmViewModel.kt"
Cohesion: 0.17
Nodes (10): AndroidViewModel, assharedflow, bufferoverflow, cancellationexception, enrolleduser, launchin, mutablesharedflow, oneach (+2 more)

### Community 82 - "DayDetail"
Cohesion: 0.24
Nodes (10): SessionSummary, DayDetail(), DetailRow(), formatDay(), formatTime(), HistoryContent(), Modifier, SessionRow() (+2 more)

### Community 84 - "QrCards"
Cohesion: 0.39
Nodes (4): Context, QrCard, QrCards, toQrCard()

### Community 85 - "EnrolViewModel.kt"
Cohesion: 0.25
Nodes (7): EnrolStep, Details, Result, Scan, first, snapshotflow, viewmodelscope

### Community 86 - "EnrolCapturePanel"
Cohesion: 0.33
Nodes (7): CaptureDotsRow(), CapturesBadge(), EnrolCapturePanel(), IdentifyScanPanel(), TargetZoneBadge(), TipChipsRow(), MatchFlash

### Community 88 - "PalmDeviceState"
Cohesion: 0.33
Nodes (6): PalmDeviceState, Connecting, Disconnected, Enrolling, Faulted, Ready

### Community 89 - "QrPayload"
Cohesion: 0.53
Nodes (3): Csg, Local, QrPayload

### Community 90 - "AppDestination"
Cohesion: 0.40
Nodes (5): AppDestination, Attendance, Learners, NewEnrol, SyncStats

### Community 91 - "gradlew"
Cohesion: 0.70
Nodes (4): gradlew script, die(), save(), warn()

### Community 92 - "PalmPosition"
Cohesion: 0.40
Nodes (5): PalmPosition, Good, None, TooClose, TooFar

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
- **190 isolated node(s):** `Present`, `Absent`, `Palm`, `Manual`, `Qr` (+185 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 446 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **38 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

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