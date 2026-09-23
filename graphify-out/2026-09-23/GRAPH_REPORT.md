# Graph Report - ConnectEd  (2026-09-21)

## Corpus Check
- cluster-only mode — file stats not available

## Summary
- 660 nodes · 1050 edges · 37 communities (31 shown, 6 thin omitted)
- Extraction: 89% EXTRACTED · 10% INFERRED · 1% AMBIGUOUS · INFERRED: 103 edges (avg confidence: 0.72)
- Token cost: 0 input · 0 output

## Community Hubs (Navigation)
- PalmService
- MainScreen.kt
- PalmViewModel.kt
- EnrolledUser
- MainViewModel.cs
- MainViewModel
- PalmRepository
- FluentWindow
- PalmScanner
- CultureInfo
- JXPalmNative
- Theme.kt
- MainScreen
- ConnectEd.Palm.csproj
- MainWindow
- PositionCard
- CueBubble
- gradlew
- HoldCue
- Android
- Positioning thresholds - known unknown
- stdint
- HoldScale
- NameBox
- Running the Android app
- ConnectED — palm-vein capture app
- Windows Build (ConnectEd.Palm)
- Android identify threshold 650 (PalmMatch.IDENTIFY_THRESHOLD)
- SDK-ANDROID.md (com.xinran.device reference)
- Android Build
- JXPalmAPITool.getPalmInstance
- onMatch(code, verifyTemplate, image)
- ANDROID-SETUP.md (running the Android app)
- JXPalm_queryUser

## God Nodes (most connected - your core abstractions)
1. `MainViewModel` - 62 edges
2. `FluentWindow` - 59 edges
3. `PalmService` - 42 edges
4. `PalmScanner` - 22 edges
5. `JXPalmNative` - 21 edges
6. `EnrolledUser` - 12 edges
7. `SDK-ANDROID.md (com.xinran.device reference)` - 12 edges
8. `Windows Build (ConnectEd.Palm)` - 12 edges
9. `PalmDeviceState` - 11 edges
10. `PalmDatabase` - 11 edges

## Surprising Connections (you probably didn't know these)
- `Recognise (continuous, built-in 1:N store)` --references--> `PalmRepository`  [INFERRED]
  docs/SDK-ANDROID.md → android/app/src/main/kotlin/com/connected/palm/data/PalmRepository.kt
- `Interop/JXPalmNative.cs (referenced)` --semantically_similar_to--> `Interop/JXPalmNative.cs (mirror, referenced)`  [INFERRED] [semantically similar]
  README.md → docs/SDK-WINDOWS.md
- `JXPalmAPI.dll (native, x64)` --semantically_similar_to--> `JXPalmAPI.dll`  [INFERRED] [semantically similar]
  README.md → docs/SDK-WINDOWS.md
- `Android match threshold 650` --semantically_similar_to--> `Android identify threshold 650 (PalmMatch.IDENTIFY_THRESHOLD)`  [INFERRED] [semantically similar]
  README.md → docs/SDK-ANDROID.md
- `Windows match threshold 65` --semantically_similar_to--> `Windows match threshold 65 (score 0-100)`  [INFERRED] [semantically similar]
  README.md → docs/SDK-WINDOWS.md

## Import Cycles
- None detected.

## Communities (37 total, 6 thin omitted)

### Community 0 - "PalmService"
Cohesion: 0.05
Nodes (44): PalmPosition, CancellationToken, ConcurrentQueue, Func, IDisposable, IProgress, Job, ManualResetEventSlim (+36 more)

### Community 1 - "MainScreen.kt"
Cohesion: 0.04
Nodes (55): adjust, androidview, animatefloat, arrangement, asimagebitmap, aspectratio, background, border (+47 more)

### Community 2 - "PalmViewModel.kt"
Cohesion: 0.05
Nodes (35): androidviewmodel, date, first, getvalue, launch, launchin, locale, mutablestatelistof (+27 more)

### Community 3 - "EnrolledUser"
Cohesion: 0.07
Nodes (20): microsoft_data_sqlite, ConnectEd.Palm.Data, DateTime, IReadOnlyList, RelayCommand, ResultKind, SqliteConnection, EnrolledUser (+12 more)

### Community 4 - "MainViewModel.cs"
Cohesion: 0.06
Nodes (27): communitytoolkit_mvvm_componentmodel, communitytoolkit_mvvm_input, microsoft_extensions_dependencyinjection, ConnectEd.Palm.Palm, ConnectEd.Palm.Interop, ConnectEd.Palm, ConnectEd.Palm.ViewModels, ConnectEd.Palm.Views (+19 more)

### Community 5 - "MainViewModel"
Cohesion: 0.06
Nodes (31): Action, CancellationTokenSource, ImageSource, ObservableCollection, ObservableObject, MainViewModel, ActivityLog, CanEnrol (+23 more)

### Community 6 - "PalmRepository"
Cohesion: 0.06
Nodes (26): cipher, contentvalues, context, gcmparameterspec, keygenerator, keygenparameterspec, keyproperties, PalmDbHelper (+18 more)

### Community 7 - "FluentWindow"
Cohesion: 0.06
Nodes (32): ActivityLog, ClearAllCommand, ConnectCommand, ContinuousIdentify, BoolVis, DistText, FracLen, PosBrush (+24 more)

### Community 8 - "PalmScanner"
Cohesion: 0.09
Nodes (19): asstateflow, jxpalmapilistener, jxpalmapitool, jxpalmusbmanagerlistener, log, mutablestateflow, EnrollOutcome, ByteArray (+11 more)

### Community 9 - "CultureInfo"
Cohesion: 0.14
Nodes (15): ConnectEd.Palm.Converters, CultureInfo, IValueConverter, SolidColorBrush, BoolToVisibilityConverter, DistanceToTextConverter, EnumToVisibilityConverter, FractionToLengthConverter (+7 more)

### Community 10 - "JXPalmNative"
Cohesion: 0.14
Nodes (11): DllImport, Buffer sizes, Enrol (5‑shot merge), JXPalmAPI.dll — distilled reference, Lifecycle, Match, Model / transport, Preview & positioning (+3 more)

### Community 11 - "Theme.kt"
Cohesion: 0.13
Nodes (15): build, composable, darkcolorscheme, dynamicdarkcolorscheme, dynamiclightcolorscheme, enableedgetoedge, issystemindarktheme, lightcolorscheme (+7 more)

### Community 12 - "MainScreen"
Cohesion: 0.39
Nodes (9): ActivityLogCard(), EnrollRow(), EnrolledUser, MainScreen(), PreviewCard(), ResultBanner(), ScannerStatusCard(), UserRow() (+1 more)

### Community 13 - "ConnectEd.Palm.csproj"
Cohesion: 0.22
Nodes (6): net8.0-windows, CommunityToolkit.Mvvm (8.4.2), Microsoft.Data.Sqlite (8.0.11), Microsoft.Extensions.DependencyInjection (8.0.1), WPF-UI (4.3.0), Microsoft.NET.Sdk

### Community 14 - "MainWindow"
Cohesion: 0.25
Nodes (6): CanEnrol, RoutedEventArgs, EnrollButton, MainWindow, StartupEventArgs, Button

### Community 15 - "PositionCard"
Cohesion: 0.25
Nodes (9): action(), BitmapView(), brush(), DistanceMeter(), guidance(), PositionCard(), Bitmap, Color (+1 more)

### Community 16 - "CueBubble"
Cohesion: 0.40
Nodes (5): Alignment, CueBubble(), HoldStillCue(), PositionCue(), androidx

### Community 17 - "gradlew"
Cohesion: 0.70
Nodes (4): gradlew script, die(), save(), warn()

### Community 18 - "HoldCue"
Cohesion: 0.40
Nodes (5): EnumVis, PalmPosition, PalmPosition, HoldCue, Border

### Community 19 - "Android"
Cohesion: 0.17
Nodes (11): Android, Build, ConnectEd · Palm Vein, Notes / limits, Notes / limits, Prerequisites (one‑time, per PC), Project layout, Project layout (+3 more)

### Community 20 - "Positioning thresholds - known unknown"
Cohesion: 0.50
Nodes (5): Positioning thresholds - known unknown, Rationale: PalmZone thresholds ported from Windows as guess, onDistance(float), JXPalm_GetPalmHeight(handle, &mm), PalmZone distance guidance (ported)

### Community 27 - "Running the Android app"
Cohesion: 0.29
Nodes (6): 1. Build, 2. Get it onto a phone, 3. Connect the scanner, 4. What to check first, Known unknowns to report back, Running the Android app

### Community 28 - "ConnectED — palm-vein capture app"
Cohesion: 0.50
Nodes (3): ConnectED — palm-vein capture app, The knowledge graph, Writing code here

### Community 29 - "Windows Build (ConnectEd.Palm)"
Cohesion: 0.07
Nodes (36): SDK-WINDOWS.md (JXPalmAPI.dll reference), JXPalm_CloseDevice(handle), JXPalm_GetDeviceCount(&n), JXPalm_GetImg(handle, buf, 307200), JXPalm_GetVersion(buf,64), JXPalm_Init(maxUsers, &handle), JXPalm_OpenDevice(index, handle), JXPalm_SetParameter(handle, 3001, …) (+28 more)

### Community 30 - "Android identify threshold 650 (PalmMatch.IDENTIFY_THRESHOLD)"
Cohesion: 0.18
Nodes (13): libPalmDevice.so (native lib, Android), Android identify threshold 650 (PalmMatch.IDENTIFY_THRESHOLD), Rationale: keep Android threshold separate from Windows constant, JXPalm_addUser(handle, userId, reg), JXPalm_CapturePalmImageAndTemplate(...), JXPalm_clearUsers, JXPalm_delUser, JXPalm_identity(handle, ver, &bestId, &score) (+5 more)

### Community 31 - "SDK-ANDROID.md (com.xinran.device reference)"
Cohesion: 0.29
Nodes (7): SDK-ANDROID.md (com.xinran.device reference), Hardware constraints (arm64-v8a/armeabi-v7a only, no emulator), onFeatureInfo(code, imageQuality, templateQuality, rect[8]), PalmActivity.java (vendor palmdemo sample), JXPalmAPITool.renderCroppedGreyScaleBitmap, Palm vein module SDK User Guide.pdf (vendor), JXPalmApi.verify(regFeature, verFeature)

### Community 33 - "Android Build"
Cohesion: 0.22
Nodes (10): Powered OTG hub workaround, Connect the PV915 scanner via USB-OTG, usb_device_filter.xml (permission prompt), usb_device_filter.xml (VID/PID auto-launch), ConnectEd README, Vendor AAR com.xinran.device, Android Build, AES-256-GCM w/ Android Keystore (+2 more)

### Community 35 - "JXPalmAPITool.getPalmInstance"
Cohesion: 0.25
Nodes (7): JXPalmAPITool.getPalmInstance(), JXPalmUSBManager, onEnroll(code, times, verifyTemplate, regTemplate), PalmScanner.kt (mirrored implementation), Rationale (unconfirmed): vendor FSM suspends onMatch during enroll, startEnroll(), palm/PalmScanner.kt (referenced)

### Community 36 - "onMatch(code, verifyTemplate, image)"
Cohesion: 0.25
Nodes (8): dbAdd, dbClear, dbCount, dbDel, dbIdentify(verTemplate, idOut, false), onCapture(code, image), onMatch(code, verifyTemplate, image), startCapture()

### Community 37 - "ANDROID-SETUP.md (running the Android app)"
Cohesion: 0.33
Nodes (6): ANDROID-SETUP.md (running the Android app), Option A: USB debugging / adb install, Build step (gradlew assembleDebug), Enrol/identify interplay - known unknown, Match threshold 650 - known unknown, Option B: sideload APK

### Community 38 - "JXPalm_queryUser"
Cohesion: 0.67
Nodes (3): JXPalm_getUserCount, JXPalm_getUserList, JXPalm_queryUser

## Ambiguous Edges - Review These
- `Interop/JXPalmNative.cs (mirror, referenced)` → `SDK-WINDOWS.md (JXPalmAPI.dll reference)`  [AMBIGUOUS]
  docs/SDK-WINDOWS.md · relation: references
- `Interop/JXPalmNative.cs (mirror, referenced)` → `JXPalmAPI.dll`  [AMBIGUOUS]
  docs/SDK-WINDOWS.md · relation: implements
- `Interop/JXPalmNative.cs (referenced)` → `Enrol quality floor 80`  [AMBIGUOUS]
  README.md · relation: references
- `Interop/JXPalmNative.cs (referenced)` → `JXPalmAPI.dll (native, x64)`  [AMBIGUOUS]
  README.md · relation: references
- `Interop/JXPalmNative.cs (referenced)` → `Windows match threshold 65`  [AMBIGUOUS]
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
- **137 isolated node(s):** `IdentifyOutcome`, `PalmMatch`, `PalmTracking`, `Connecting`, `Disconnected` (+132 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 302 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **6 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **What is the exact relationship between `Interop/JXPalmNative.cs (mirror, referenced)` and `SDK-WINDOWS.md (JXPalmAPI.dll reference)`?**
  _Edge tagged AMBIGUOUS (relation: references) - confidence is low._
- **What is the exact relationship between `Interop/JXPalmNative.cs (mirror, referenced)` and `JXPalmAPI.dll`?**
  _Edge tagged AMBIGUOUS (relation: implements) - confidence is low._
- **What is the exact relationship between `Interop/JXPalmNative.cs (referenced)` and `Enrol quality floor 80`?**
  _Edge tagged AMBIGUOUS (relation: references) - confidence is low._
- **What is the exact relationship between `Interop/JXPalmNative.cs (referenced)` and `JXPalmAPI.dll (native, x64)`?**
  _Edge tagged AMBIGUOUS (relation: references) - confidence is low._
- **What is the exact relationship between `Interop/JXPalmNative.cs (referenced)` and `Windows match threshold 65`?**
  _Edge tagged AMBIGUOUS (relation: references) - confidence is low._
- **What is the exact relationship between `PalmScanner.kt (mirrored implementation)` and `SDK-ANDROID.md (com.xinran.device reference)`?**
  _Edge tagged AMBIGUOUS (relation: references) - confidence is low._
- **What is the exact relationship between `PalmScanner.kt (mirrored implementation)` and `JXPalmAPITool.getPalmInstance()`?**
  _Edge tagged AMBIGUOUS (relation: implements) - confidence is low._