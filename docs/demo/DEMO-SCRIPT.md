# ConnectED: demo video script (capstone panel)

Pre-recorded, played during the online session. Target runtime is about 4:40.
Every label below is copied from the Android UI code (`android/app/src/main/kotlin/com/connected/palm/ui`).
The UI is on branch `design-system`, and `MainScreen.kt`/`Theme.kt` still have merge conflicts. This script
follows the **HEAD** side of `MainScreen.kt` (Today/History segment + sync chip). Resolve the conflict and
build that version before you record.

Footage key: **SR** = phone screen recording. **CAM** = physical camera on the phone, PV915 and hand.
**PiP** = CAM inset over SR.

---

## 1. Shot list

| # | On-screen action (exact taps) | Film | Target |
|---|---|---|---|
| 1 | Title card, then a wide shot of the phone with the PV915 on a USB-OTG adapter | CAM | 0:15 |
| 2 | The app opens on the lock screen showing "Scanner not connected". Plug the PV915 in through OTG and tap **Allow** on the Android USB prompt. The prompt changes to "Looking for the palm scanner…" and then the scan panel appears (Target Zone badge, gauge, ring) | CAM (plug) + SR | 0:20 |
| 3 | Teacher holds their palm over the sensor. The pill reads "Lower/Raise your palm a little", then "Just Right!". The ring flashes green with "Welcome, <teacher>" / "Unlocked". The class picker shows "Hello, <teacher>". Tap a **class card** | PiP | 0:25 |
| 4 | Bottom nav: tap **Learners**. Type a name in "Search name, admission no. or desk". On a rostered learner showing **NO PALM**, tap **Enrol palm** | SR | 0:15 |
| 5 | New Enrol opens on step 1, "Learner Details", with the learner summary card. Tick the consent checkbox ("I confirm verbal consent…"), then tap **Start Palm Scan** | SR | 0:15 |
| 6 | Learner places their palm. The gauge and pill react, the 5 dots fill, the ring goes "x% Scanned", the badge counts "n/5 Captures", and the bar reads "Holding Steady • Capturing (n%)". Step 3 shows "Palm enrolled" / "Enrolled <name>." Tap **Go to Attendance** | PiP | 0:35 |
| 7 | The Attendance tab, Today segment, shows "No session started". Tap **Start new session**. The dialog keeps the default name "Session N". Tap **Start**. The card now reads "Session N in progress" | SR | 0:15 |
| 8 | Learner scans their palm. You hear the ding, the ring shows the name and "Present", the row reads "✔ <name> · Present (Palm) · score N", the roster row shows PRESENT (PALM) and the 1 / N counter and Turnout % go up. Same palm again: amber "Already marked present" with a soft tone | PiP | 0:30 |
| 9 | Tap **Switch to QR**, then **Allow camera** (first time only) and the system Allow. Hold a printed QR card up to the back camera. The row reads "✔ <name> · Present (QR)". Tap **Back to palm scanner** | PiP | 0:30 |
| 10 | Roster card: on the **Not Here (n)** tab, tap **Absent** on one learner and **Present** on another (PRESENT (MANUAL)). Tap **Undo** on one. Tap **End session**. The dialog says "n learners not marked will be recorded Absent." Tap **End session** | SR | 0:25 |
| 11 | Tap the **History** segment. The session row shows the Ended chip and "Present x • Absent y • z% turnout". Tap the row to see the day detail with per-learner method and time. Tap **← All sessions** | SR | 0:20 |
| 12 | Tap the sync chip (or the **Sync & Stats** tab). Show the CSG sync card (Pending/Synced/Failed tiles, "Last synced…"), then scroll through Capture to synced, Sync history ("…duplicates reconciled…") and Audit trail | SR | 0:25 |
| 13 | Offline demo (debug build): in **Dev controls**, tap the **Offline** chip. Go back to Attendance, tap **Reopen this session** and mark one learner. The chip reads "Offline - 1 waiting". Return to Sync & Stats, tap **Online**, then **Sync now**. Pending goes to 0 and Synced goes up by 1 | SR | 0:30 |
| 14 | Attendance top bar: tap the **Lock** icon and the app returns to the lock screen. End card | SR + title | 0:20 |
| | **Total** | | **≈4:40** |

---

## 2. Voiceover (about 140 wpm, plain text per scene)

**Scene 1**
This is ConnectED. It lets a teacher take attendance on their own phone, using a palm vein scanner. The scanner is a PV915 module. It plugs straight into the phone through a USB-OTG adapter. No laptop, no wall-mounted terminal.

**Scene 2**
When the app opens, it is honest about the hardware. With no scanner attached, it says so, and tells the teacher how to plug it in. Once the scanner is connected and Android grants USB permission, the live scan panel appears.

**Scene 3**
The phone is locked until a teacher signs in. Here the teacher simply places their palm. The guide says raise or lower your palm until it reads Just Right. Then the ring turns green and welcomes them by name. A PIN is always there as a fallback. Next, the teacher picks the class they are teaching.

**Scene 4**
On the Learners tab the teacher sees the class roster. Each learner shows whether a palm is linked. This learner has no palm yet, so we tap Enrol palm.

**Scene 5**
That opens the enrolment wizard at step one. Before any biometric capture, the teacher must confirm that consent was given. Only then does Start Palm Scan become active.

**Scene 6**
The scanner takes five real captures. The gauge shows the hand's distance, the dots fill one by one, and the ring shows progress. This progress comes straight from the scanner's own events. Nothing is faked. Enrolment is done. The palm template is encrypted and stored on the phone, and the learner can be recognised right away.

**Scene 7**
Attendance runs in sessions, one per lesson. Until the teacher starts a session, scans mark nobody. We start one, and every learner begins as not yet marked.

**Scene 8**
The learner holds out their palm. There is a ding, a green flash with their name, and they move to Present. The counter and turnout update instantly. If the same learner scans again, the app does not double count. It just says they are already marked present.

**Scene 9**
Not every learner can use the scanner every day. So there is a QR card fallback. The teacher switches to QR, and the phone camera reads the learner's printed card. The camera only decodes the code. No photo is stored. The learner is marked present, and the method is recorded as QR.

**Scene 10**
The teacher can also mark someone present or absent by hand, and undo a mistake. When the lesson ends, the teacher ends the session. Anyone still unmarked is recorded as absent, and the app says how many before confirming.

**Scene 11**
History keeps every session for the class. Tapping one shows each learner, their status, how they were marked, palm, QR or manual, and the time.

**Scene 12**
Every mark goes into an offline queue first. The Sync and Stats screen shows what is pending, synced or failed. It also shows the time from capture to sync, a history of sync runs, and a full audit trail. Re-sending is safe. Duplicates are reconciled, not double counted.

**Scene 13**
Schools often have poor connectivity, so we simulate going offline. A new mark simply waits in the queue, and the header shows it waiting. When the connection returns, it syncs. In this build the server is a simulated CSG backend running on the device. The queue and retry logic are the real implementation.

**Scene 14**
Finally, the teacher can lock the phone with one tap. It also locks itself after five idle minutes. Palm first, QR as a fallback, offline by design. That is ConnectED. Thank you.

(About 610 words, roughly 4 minutes 20 seconds of speech. The pauses on the scan shots fill the rest.)

---

## 3. Pre-recording checklist

**Build and data**
- [ ] Resolve the `MainScreen.kt` / `Theme.kt` / `themes.xml` merge conflicts and build a **debug** APK. The Dev controls card in Scene 13 and the "Demo: switch school" chips only exist in debug builds.
- [ ] Do a fresh install, or clear the app data, so History and Sync history start empty. Then run one quiet rehearsal of the teacher palm setup only.
- [ ] Teacher setup on the lock screen: **Set up / link my palm**, pick a seeded teacher (for example "Mrs. Akinyi Ochieng"), **Save PIN**, then **Start palm scan** to link the palm. Write down the PIN.
- [ ] Pick the class for the demo and note its roster size. Choose a **rostered** learner (one with a CSG ID) to enrol on camera. A learner added in-app through **Add learner** has no CSG ID, so their marks show "Local only" and never sync, which would break Scene 12–13.
- [ ] Pre-enrol a second rostered learner beforehand for the "already present" and backup palm shots.
- [ ] Print a QR card for a third rostered learner: Learners, then the QR icon on the row, then print or save the PDF from the share sheet. Use a matte print and test it under your studio lighting.
- [ ] Set the Dev controls network mode to **Online** before you start, and check that "Simulated CSG" is switched on.

**Phone**
- [ ] Turn on Do Not Disturb, turn off notifications, set the alarm volume to 0 and the media volume high (for the ding, reject and already tones).
- [ ] Developer options: turn on **Show taps**. Turn off Pointer location.
- [ ] Battery above 80%. OTG power from the phone can be weak, so keep a powered OTG hub ready (see ANDROID-SETUP.md §3).
- [ ] Set the screen timeout to 10 min. The app auto-locks after 5 idle minutes, so keep takes short or touch the screen between them.
- [ ] Clean status bar: hide the clock if you can, full Wi-Fi bars, airplane mode off.
- [ ] Grant camera permission ahead of time **or** keep the first-run "Camera needed for QR cards" / **Allow camera** prompt in the take on purpose (it is good privacy footage).
- [ ] The phone's USB port is taken by the scanner, so record with the built-in screen recorder (with internal audio) **or** scrcpy over wireless ADB (`adb tcpip`). A USB cable can't be used during capture.

**Studio**
- [ ] Shoot CAM top-down or at 45° so the hand, the PV915 and the phone screen are all in frame. Use even lighting and no direct sunlight on the IR sensor.
- [ ] The learner's hand should be dry, with fingers spread gently, about at the Target Zone distance shown on screen.
- [ ] Use a clap or tap at the start of each take to sync CAM with SR in the edit.
- [ ] Record the voiceover separately, or generate it from §2 with TTS. Cut the picture to the VO.

---

## 4. Verify on device

1. **Merge conflict:** check that the built Attendance tab has the Today/History segment and the sync chip (the HEAD side). The other side of the conflict has the older "SCANNER" card with Connect/Disconnect buttons.
2. **Class picker:** it only appears if the teacher has more than one class. With one class the app goes straight to the tabs. Check how many classes the seeded teacher gets and adjust Scene 3.
3. **Lock screen first state:** check whether it shows "Scanner not connected" (with a Connect button) or "Looking for the palm scanner…" before the OTG plug-in, and whether you need to tap **Connect** after granting USB permission.
4. **Position guidance thresholds** are uncalibrated (ANDROID-SETUP.md "Known unknowns"). Check that "Just Right!" is reachable and that the distance shown in cm looks sane.
5. **Match score** in "· score N", and whether threshold 650 gives a reliable first-try match for the demo hands.
6. **Enrol vs identify interplay:** during enrolment, watch for an attendance or login match firing at the same time.
7. **Teacher palm after unlock:** the teacher's own palm is silently ignored on the Attendance tab. Check that it doesn't also trigger "Teacher palm -- not a learner."
8. **QR card for rostered learners:** check that the printed card scans as Present (QR) for a CSG learner, and how fast the back camera locks on.
9. **Auto-sync timing:** the queue drains about every 20 s while the app is in the foreground. Check whether the chip goes from "1 waiting to sync" to "All synced" before you cut away, or whether you need to tap **Sync now**.
10. **Offline toggle:** check that the Dev controls "Offline" mode makes `sync.isOffline` true, so the chip reads "Offline - n waiting" and not just "n waiting to sync".
11. **Reopen this session** after ending it in Scene 10, for the Scene 13 mark. Check that reopening works and that the new mark creates a fresh queue entry.
12. **"Manual Roll Call"** is a disabled placeholder button. Don't tap it on camera. Manual marking happens on the roster rows.
13. **Sync wording:** the UI says "CSG sync" and "demo sync service", and the backend is `SimulatedCsgTransport`. The VO says so explicitly, so don't present it as a live server.
14. **Template encryption claim** (Scene 6 VO): `TemplateCrypto.kt` exists but this script didn't trace it. Confirm that templates are encrypted at rest, or drop the word "encrypted".
