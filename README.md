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

### Sync & Stats and Setup

Teachers see one **Sync now** button. It uploads new learners and attendance (retrying failed marks),
then updates the class lists, only if the cloud service just accepted something, the phone is set up
for the school on screen and no lesson of that school is open (so a press with nothing to upload
leaves class lists alone; Setup has a manual refresh). A server's request to wait is obeyed.
Background sync still runs while the app is open. With nothing configured the screen says sync isn't
set up; with the debug simulator it says **practice mode**.

Debug builds give every demo teacher without a PIN a shared demo PIN on app start, defined in
`android/app/src/debugLoopback/kotlin/com/connected/palm/data/DemoTeacherPins.kt` (release builds set none).

**Setup** holds the cloud service address, key and school, a manual roster refresh, technical details
and the debug simulator controls. To open it, **press and hold the "Sync & Stats" heading for 2
seconds**, then enter your PIN (a teacher with no PIN only confirms). No address or key is built into
the APK.

### Cloud sync (AWS AppSync)

```
phone --markAttendance / upsertStudent--> AppSync --> DynamoDB <-- web server --> web database --> dashboard
      <-- listClasses / listStudents ----
```

The API, its three tables and its resolvers are in `infra/appsync/template.yaml`. There is **one API
key for everything**: whoever holds it can read and overwrite every school's records. Use test data
only, and treat the key as a secret.

#### 1. Deploy or update the stack (AWS CloudShell, eu-north-1)

Upload `infra/appsync/template.yaml` and `infra/appsync/evaluate.sh` to CloudShell. First run the
resolver code on AWS's own runtime (`aws appsync evaluate-code`; nothing is deployed and no data is
touched). Every line must say `ok`:

```bash
sed -i 's/\r$//' evaluate.sh    # in case the upload has Windows line endings
bash evaluate.sh template.yaml
```

For each resolver and pipeline function it extracts the `Code` block into `code.js`, writes a sample
`context.json`, and runs, for `request` and `response`:

```bash
aws appsync evaluate-code --region eu-north-1 --runtime name=APPSYNC_JS,runtimeVersion=1.0.0 \
  --code file://code.js --context file://context.json --function request --output json
```

This proves the runtime accepts and runs the code, not that DynamoDB accepts the requests: that is
what the check after seeding is for. Then look at what the update would change; no existing resource
may show `Replacement: True` or be removed:

```bash
aws cloudformation deploy --region eu-north-1 --stack-name connected-sync \
  --template-file template.yaml --capabilities CAPABILITY_IAM --no-execute-changeset
# then run the "describe-change-set" command it prints; when satisfied, repeat without --no-execute-changeset
```

On an update the existing `ApiKeyExpires` value is kept; do not pass it. For a first deployment, or to
move the expiry, add `--parameter-overrides ApiKeyExpires=$(date -d '+90 days' +%s)`.

#### 2. Load the schools' classes and learners (seed)

Upload `infra/appsync/seed.mjs` and `android/app/src/main/assets/rosters.json` too, then:

```bash
q() { aws cloudformation describe-stacks --region eu-north-1 --stack-name connected-sync \
  --query "Stacks[0].Outputs[?OutputKey=='$1'].OutputValue" --output text; }
export APPSYNC_URL=$(q GraphQLUrl)
export APPSYNC_API_KEY=$(aws appsync list-api-keys --region eu-north-1 --api-id "$(q ApiId)" --query 'apiKeys[0].id' --output text)
node seed.mjs rosters.json
```

Neither line prints the key. Seeding can be repeated: a learner already stored is not changed.

#### Check the live API once

In the AppSync console (connected-sync > Queries) run these one at a time. They use school `CHECK`,
which exists nowhere else, so nothing shows on a dashboard.

```graphql
mutation Class { upsertClass(input: {schoolId: "CHECK", classId: "CHECK-F1", name: "Form 1", form: 1}) { classId } }

mutation Create { upsertStudent(input: {schoolId: "CHECK", studentId: "CHECK-1", name: "First", classId: "CHECK-F1",
  admissionNo: "1", ifAbsent: true}) { name admissionNo version existed } }

mutation Update { upsertStudent(input: {schoolId: "CHECK", studentId: "CHECK-1", name: "Second", classId: "CHECK-F1"}) {
  name admissionNo version existed } }

mutation Mark { markAttendance(input: {schoolId: "CHECK", studentId: "CHECK-1", classId: "CHECK-F1", date: "2026-01-15",
  status: "PRESENT", captureMethod: "QR", capturedAt: "2026-01-15T08:00:00Z", clientMutationId: "check-1",
  syncAttemptCount: 0}) { clientMutationId duplicate superseded } }

mutation Older { markAttendance(input: {schoolId: "CHECK", studentId: "CHECK-1", classId: "CHECK-F1", date: "2026-01-15",
  status: "ABSENT", captureMethod: "QR", capturedAt: "2026-01-15T07:00:00Z", clientMutationId: "check-0",
  syncAttemptCount: 0}) { clientMutationId duplicate superseded } }

mutation Nobody { markAttendance(input: {schoolId: "CHECK", studentId: "CHECK-999", classId: "CHECK-F1", date: "2026-01-15",
  status: "PRESENT", captureMethod: "QR", capturedAt: "2026-01-15T08:00:00Z", clientMutationId: "check-999",
  syncAttemptCount: 0}) { clientMutationId duplicate superseded } }

query Feed { listAttendanceChanges(schoolId: "CHECK") { items { studentId status changeKey syncedAt } } }
```

| Run | Expected, in this order |
|---|---|
| `Class` | the class ID |
| `Create` | `First`, `1`, version 1, `existed: false` |
| `Update` | `Second`, admission number still `1`, version 2, `existed: false` |
| `Create` again | `Second`, version 2, `existed: true` (nothing changed) |
| `Mark` | `duplicate: false`, `superseded: false` |
| `Mark` again | `duplicate: true` |
| `Older` | `superseded: true` |
| `Nobody` | `markAttendance: null` and one error with `errorType` `UnknownStudent` |
| `Feed` | one item: `CHECK-1`, `PRESENT`, a `changeKey` of 13 digits (milliseconds) then `#2026-01-15#CHECK-1` |

Apart from `Nobody`, no reply may contain `errors`. (On a second round, `Create` and `Mark` already
find what the first round stored, and the version numbers are higher.) If anything differs, do not set up phones.

#### 3. Each phone

Build and install the app, sign in, open **Setup**, and under **Cloud sync (AWS AppSync)** enter the
GraphQL URL (`https://<id>.appsync-api.<region>.amazonaws.com/graphql`), the API key and the school,
**Connect** (needs a connection; it checks all three with a real query), check the confirmation and
enter your PIN. The key is stored encrypted with an Android Keystore key.

- A phone that was set up for the earlier sync server or the earlier cloud student upload shows
  "Sync needs to be set up again" and sends nothing until this is confirmed. Queued marks and learners
  are kept; a URL and key saved for the cloud upload are offered again.
- On connecting, marks synced only in simulation or to another server are queued and uploaded,
  **including any test marks still on the phone**; marks since undone or replaced are not.
- With nothing set up, debug builds use an on-device simulator (badged as practice); release builds
  send nothing. **Remove setup** leaves no backend (the simulator is switched on again by hand).
  Release builds use HTTPS only; debug builds also accept `http://localhost:<port>/graphql` for a test
  service reached with `adb reverse`.
- A phone is set up for one school. Other schools' marks wait, unsent.
- Network errors, 5xx and throttling never mark a record failed. After an unreachable service the
  queue waits 30 s before the next automatic try; a Retry-After holds **Sync now** too. A refused or
  expired key pauses automatic sync and says so; replace the key, or tap **Sync now**.
- **Undo** withdraws a mark that no server can have received. One that may have got through, such as
  after a timeout, cannot be withdrawn and is still uploaded: there is no delete.
- For one learner and day the mark **captured last** wins; an older one never replaces it.
- A mark is stored only if the cloud has that learner and class. A teacher-added learner's marks wait
  ("will upload once their new learner has been added") until the learner is accepted by the cloud
  service this phone is set up for. A mark for any other learner or class the cloud lacks is listed
  under **Not accepted** with that reason, stays on the phone, and goes on **Retry** or **Sync now**
  once an administrator has added it (below).
- **Learners a teacher adds** are sent with name, class and admission number under an ID the phone
  makes (`SCH01-N<install token>-<number>`). A learner who already has an ID from the earlier sync
  server keeps it. If the cloud already holds a **different** learner (name or admission number) under
  that ID, nothing is overwritten on either side: Sync & Stats says so and the marks are held. Once an
  administrator has corrected the cloud record to match the phone, **Sync now** releases them. Their
  printed QR cards keep working. Duplicate admission numbers are not checked across phones.
- **Learner changes are last-write-wins**: there is no conflict check, so a later change replaces the
  name, class or admission number whatever was stored.
- **Removing a learner on the phone does not remove them** from the cloud or the web, and a roster
  refresh does not bring them back.
- **Refresh roster** adds and updates learners from the cloud and deletes nothing; it waits while new
  learners are still uploading. A learner the cloud has never changed since first storing them (for
  example only seeded) does not replace the name or class this phone already has; the first change made
  in the cloud does. Consent recorded centrally is not enforced on the phone.
- Never sent: palm data or images, PINs, teacher data, desk. Each mark carries `phone-<first 8
  characters of the install token>` so the dashboard can tell phones apart.

#### What is not carried over from the earlier sync server

**Edits and withdrawals made on the web, consent, and learners added on the web while the sync hub was
in use are not moved to AWS**, and neither is attendance that no phone still holds. Seeding loads the
bundled roster only: such learners appear in the cloud and on the dashboard with their seeded details
(withdrawn ones as active), and web-added ones are missing, so their marks show as **Not accepted** on a
phone that has them. To add one, run in the AppSync console, with their existing ID, then tap
**Sync now** on the phone:

```graphql
mutation { upsertStudent(input: {schoolId: "SCH01", studentId: "SCH01-0000", name: "Name", classId: "SCH01-F1",
  admissionNo: "0000", ifAbsent: true}) { studentId existed } }
```

#### 4. Web server

In the web app's `server/.env` (server-side only) set `APPSYNC_URL` and `APPSYNC_API_KEY`; they take
precedence over `HUB_URL` / `HUB_SERVICE_KEY`. If that database already mirrors rows from the sync
hub, clear them first (see the web README).

#### Local tests

`node --test infra/appsync/test/resolvers.test.mjs` runs the template's resolver code against a local
model of AppSync and DynamoDB (`infra/appsync/test/fake-appsync.mjs`). It is not AWS: passing does not
prove the resolvers run on the real APPSYNC_JS runtime.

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
