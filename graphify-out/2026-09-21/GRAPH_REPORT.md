# Graph Report - ConnectEd  (2026-09-21)

## Corpus Check
- 40 files · ~14,711 words
- Verdict: corpus is large enough that graph structure adds value.
- Unclassified: 14 file(s) not represented in the graph (top: .xml 4, .properties 2, .dll 2)

## Summary
- 564 nodes · 922 edges · 29 communities (23 shown, 6 thin omitted)
- Extraction: 91% EXTRACTED · 9% INFERRED · 0% AMBIGUOUS · INFERRED: 79 edges (avg confidence: 0.67)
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
- BitmapView
- stdint
- HoldScale
- NameBox
- Running the Android app
- ConnectED — palm-vein capture app

## God Nodes (most connected - your core abstractions)
1. `MainViewModel` - 62 edges
2. `FluentWindow` - 59 edges
3. `PalmService` - 42 edges
4. `PalmScanner` - 22 edges
5. `JXPalmNative` - 21 edges
6. `EnrolledUser` - 12 edges
7. `MainScreen()` - 11 edges
8. `PalmDatabase` - 11 edges
9. `PalmDeviceState` - 11 edges
10. `PalmRepository` - 9 edges

## Surprising Connections (you probably didn't know these)
- `Recognise (continuous, built-in 1:N store)` --references--> `PalmRepository`  [INFERRED]
  docs/SDK-ANDROID.md → android/app/src/main/kotlin/com/connected/palm/data/PalmRepository.kt
- `FluentWindow` --references--> `ClearAllCommand`  [INFERRED]
  src/ConnectEd.Palm/Views/MainWindow.xaml → src/ConnectEd.Palm/ViewModels/MainViewModel.cs
- `FluentWindow` --references--> `ConnectCommand`  [INFERRED]
  src/ConnectEd.Palm/Views/MainWindow.xaml → src/ConnectEd.Palm/ViewModels/MainViewModel.cs
- `FluentWindow` --references--> `ContinuousIdentify`  [INFERRED]
  src/ConnectEd.Palm/Views/MainWindow.xaml → src/ConnectEd.Palm/ViewModels/MainViewModel.cs
- `FluentWindow` --references--> `DeleteSelectedCommand`  [INFERRED]
  src/ConnectEd.Palm/Views/MainWindow.xaml → src/ConnectEd.Palm/ViewModels/MainViewModel.cs

## Import Cycles
- None detected.

## Communities (29 total, 6 thin omitted)

### Community 0 - "PalmService"
Cohesion: 0.05
Nodes (43): PalmPosition, CancellationToken, ConcurrentQueue, Func, IDisposable, IProgress, Job, ManualResetEventSlim (+35 more)

### Community 1 - "MainScreen.kt"
Cohesion: 0.04
Nodes (55): adjust, androidview, animatefloat, arrangement, asimagebitmap, aspectratio, background, border (+47 more)

### Community 2 - "PalmViewModel.kt"
Cohesion: 0.04
Nodes (40): EnrolledUser, IdentifyOutcome, PalmDeviceState, Connecting, Disconnected, Enrolling, Faulted, Ready (+32 more)

### Community 3 - "EnrolledUser"
Cohesion: 0.08
Nodes (17): DateTime, IReadOnlyList, RelayCommand, ResultKind, SqliteConnection, EnrolledUser, AlgoVersion, CreatedLocal (+9 more)

### Community 4 - "MainViewModel.cs"
Cohesion: 0.06
Nodes (27): communitytoolkit_mvvm_componentmodel, communitytoolkit_mvvm_input, ConnectEd.Palm.Palm, ConnectEd.Palm.Data, ConnectEd.Palm.Interop, ConnectEd.Palm, ConnectEd.Palm.ViewModels, ConnectEd.Palm.Views (+19 more)

### Community 5 - "MainViewModel"
Cohesion: 0.06
Nodes (31): Action, CancellationTokenSource, ImageSource, ObservableCollection, ObservableObject, MainViewModel, ActivityLog, CanEnrol (+23 more)

### Community 6 - "PalmRepository"
Cohesion: 0.06
Nodes (26): PalmDbHelper, ByteArray, EnrolledUser, PalmRepository, ByteArray, TemplateCrypto, cipher, contentvalues (+18 more)

### Community 7 - "FluentWindow"
Cohesion: 0.06
Nodes (32): ActivityLog, ClearAllCommand, ConnectCommand, ContinuousIdentify, BoolVis, DistText, FracLen, PosBrush (+24 more)

### Community 8 - "PalmScanner"
Cohesion: 0.09
Nodes (19): EnrollOutcome, ByteArray, PalmDeviceState, PalmTracking, PalmScanner, asstateflow, CancellableContinuation, jxpalmapilistener (+11 more)

### Community 9 - "CultureInfo"
Cohesion: 0.15
Nodes (14): ConnectEd.Palm.Converters, CultureInfo, IValueConverter, SolidColorBrush, BoolToVisibilityConverter, DistanceToTextConverter, EnumToVisibilityConverter, FractionToLengthConverter (+6 more)

### Community 10 - "JXPalmNative"
Cohesion: 0.14
Nodes (11): DllImport, Buffer sizes, Enrol (5‑shot merge), JXPalmAPI.dll — distilled reference, Lifecycle, Match, Model / transport, Preview & positioning (+3 more)

### Community 11 - "Theme.kt"
Cohesion: 0.13
Nodes (15): MainActivity, ConnectEdPalmTheme(), build, Bundle, ComponentActivity, composable, darkcolorscheme, dynamicdarkcolorscheme (+7 more)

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
Cohesion: 0.33
Nodes (6): action(), brush(), DistanceMeter(), guidance(), PositionCard(), Color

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

### Community 20 - "BitmapView"
Cohesion: 0.67
Nodes (3): BitmapView(), Bitmap, Modifier

### Community 27 - "Running the Android app"
Cohesion: 0.29
Nodes (6): 1. Build, 2. Get it onto a phone, 3. Connect the scanner, 4. What to check first, Known unknowns to report back, Running the Android app

### Community 28 - "ConnectED — palm-vein capture app"
Cohesion: 0.50
Nodes (3): ConnectED — palm-vein capture app, The knowledge graph, Writing code here

## Knowledge Gaps
- **114 isolated node(s):** `Disconnected`, `Connecting`, `Ready`, `Enrolling`, `Faulted` (+109 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 275 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **6 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `MainViewModel` connect `MainViewModel` to `PalmService`, `PalmViewModel.kt`, `EnrolledUser`, `MainViewModel.cs`, `FluentWindow`, `MainWindow`, `HoldCue`?**
  _High betweenness centrality (0.383) - this node is a cross-community bridge._
- **Why does `PalmService` connect `PalmService` to `EnrolledUser`, `MainViewModel.cs`, `MainViewModel`, `PalmScanner`, `JXPalmNative`?**
  _High betweenness centrality (0.254) - this node is a cross-community bridge._
- **Why does `PalmScanner` connect `PalmScanner` to `PalmViewModel.kt`?**
  _High betweenness centrality (0.180) - this node is a cross-community bridge._
- **Are the 22 inferred relationships involving `MainViewModel` (e.g. with `ClearAllCommand` and `ConnectCommand`) actually correct?**
  _`MainViewModel` has 22 INFERRED edges - model-reasoned connections that need verification._
- **Are the 21 inferred relationships involving `FluentWindow` (e.g. with `MainViewModel` and `ClearAllCommand`) actually correct?**
  _`FluentWindow` has 21 INFERRED edges - model-reasoned connections that need verification._
- **Are the 2 inferred relationships involving `PalmService` (e.g. with `code-critic.md` and `engineer.md`) actually correct?**
  _`PalmService` has 2 INFERRED edges - model-reasoned connections that need verification._
- **What connects `Disconnected`, `Connecting`, `Ready` to the rest of the system?**
  _114 weakly-connected nodes found - possible documentation gaps or missing edges._