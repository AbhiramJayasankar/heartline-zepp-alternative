# Heartline audit, December 2026

An audit of the whole repository at 0.25.0 (main, `df4fc78`), done on branch `claude/heartline-cleanup-e9m3vg`. The
goal: less bloat, less dead code, and fixes for real bugs, without changing how the app looks or behaves.

## Summary

| | Before | After |
|---|---|---|
| App `res/` + `assets/` | 10.13 MB | 5.31 MB (−4.82 MB, −48%) |
| Debug APK (Screenshots workflow artifact, zipped) | 26.07 MB | 22.08 MB (−3.99 MB, −15%) |
| Kotlin unit tests (core/analytics + core/protocol, run locally) | 403 passing | 407 passing |
| Diff | | about +360 / −930 lines across ~120 files |

**Biggest win, APK size.** Six `assets/faces/vortex-*.bin` files (4.14 MB) could no longer be loaded: the only code
that sent them (`WatchFaces.sendBuiltIn`, called by `sendWatchFace`) had no caller after the faces moved to designs
built on the phone. The nine flat face previews (`assets/faces/*.png`, 618 KB) and two watch studio renders (57 KB)
were also unreachable. `watchfaces/build.py` now copies only the Telemetry faces (the ones the app still sends) and no
previews into the app, so a rebuild won't bring them back. The faces' moving layers in `assets/faces/live/` stay.

**Bugs fixed in the first round (18, 24 with the six in the second round below):**
- Watch link: a short heart-rate packet threw and dropped the connection; a reconnect could race the old connection's
  cleanup and close the new one; `replies` and connection flags were shared between threads without protection; quick
  sync told Health Connect to export even when nothing synced; `pauseLink(null)` connected from the main thread.
- Protocol: a garbled event-log time failed the statistics sync; a long app name crashed the notification payload.
- Analytics: `nightLike` used midnight + 8 h instead of 8:00 on the clock, so it was off by an hour on DST days.
- Service: phone GPS kept running after the service was destroyed; `startForeground` could crash after a sticky
  restart without the Bluetooth permission (Android 14+); AI calls kept retrying fallbacks after the caller had given
  up; `MetaRepository.matching` built invalid SQL on empty filters.
- App and UI: treadmill speed and incline couldn't be saved on comma-decimal phones; the treadmill "no VO2max" note
  never matched walks started between midnight and 6 am; the Body day page and the Watch tab kept asking the watch
  every minute with the app in the background; 10 day flows kept recomputing in the background; the controller kept
  the time zone it started in.

Each new bug fix in the pure-Kotlin modules and the AI router has a unit test.

**Dead code removed:** unused composables left from the redesign (`SessionChart`, `MotionStrip`, `SegmentBar`,
`SeriesChart`, `ActivityBand`, `Hypnogram`, `DayTimeline` and more), three controller methods, unused Ui fields, the
`GeminiText` client, four unused repository observers, the never-read auto-sync setting, six private copies of
little-endian byte helpers, and 88 unused imports. Duplicated formatters and chart tick code merged into one each.

**Build check:** the Screenshots workflow passed on this branch (it compiles every module, draws every page in each theme and builds the debug APK). Its screenshot bundle is within 2 KB of main's, a sign the pages draw the same; the pictures themselves couldn't be compared from here. `./gradlew verify` (all app unit tests and lint) runs only on a pull request or on main.

**Not verified here:** the Android modules can't build in this environment, so `core/ble`, `core/data` and `app`
changes were checked by reading every call site. CI (`./gradlew verify`) and the Screenshots workflow are the build
check. The most likely compile risk is the first use of `LifecycleResumeEffect` and
`collectAsStateWithLifecycle(initialValue = …)` in the UI.

## Worth doing next

- Route `RealController`'s watch-face and A-GPS calls through `WatchService.command`, so every watch command runs on
  the service's serial dispatcher (the thread-safety changes in `WatchConnection` cover it until then).
- `parseRestingHeartRate` throws on a payload that isn't a multiple of 6 bytes and `syncHealthType` doesn't catch it.
- Split the largest files along their natural seams: `RealController.kt` (AI/Alexa block, Health Connect block),
  `DemoController.kt` (demo data into `DemoData.kt`), `AiModelsScreens.kt`.
- Per-day flows cached in `RealController` are never evicted, and pages keep `today` past midnight.
- Move `keys.load()` (encrypted prefs) off the main dispatcher.
- `res/drawable/ic_stat_heartline.xml` is unused; notifications use Android's built-in icons (a look change, so left).
- The three README screenshots (3.3 MB) would be 61% smaller as lossless WebP.
- Git history is 41 MB, mostly old renders; only a history rewrite would shrink it, which is your call.

## Second round (same day)

After the first round passed `./gradlew verify` on the pull request:

- **Watch commands all go through the service.** Watch-face sends, the current-face read and A-GPS uploads now run
  through `WatchService.command` on the service's serial dispatcher, like every other command. The thread-safety
  changes in `WatchConnection` stay as a safety net.
- **Resting heart rate sync no longer jams.** A transfer that ended in a cut-off record made the parser throw, and since
  the sync window never moved past it, that type failed on every sync. Whole records are kept; the next sync asks
  again from the newest one.
- **Watch key checks off the main thread.** Checking for a saved key decrypts it through the Android keystore; that now
  happens on the IO dispatcher and the copy is wiped.
- **Yesterday's page no longer shows today's live distance.** Day flows are cached for the process's life, so one made
  while its day was today kept adding the watch's live distance the next day.
- **Alexa:** a stale stop flag could end the next question on its first voice packet.
- **Long replies:** a watch reply limit under 31 bytes made the reply split throw (test:
  `WatchAssistantTest.aTinyReplyLimitCutsInsteadOfThrowing`).
- **Watch face drawing:** the digit and hand caches are locked like the always-on cache (the page and a face send draw
  from two threads), and non-ASCII digits (dates in an Arabic locale) no longer crash a complication.
- **Smaller files:** the AI providers, insights and Alexa block moved from `RealController` into `AiController.kt`
  (RealController 1008 to 835 lines), and the demo capture builders moved into `DemoData.kt`. Pure moves; the
  controller interface is unchanged.

All three pushes passed `./gradlew verify` (every module's unit tests and lint) on the pull request.

Still open: splitting `AiModelsScreens.kt`, `WatchScreens.kt` and `Hub.kt`; `startFromActivity` still decrypts the key on
the main thread once at launch; per-day flows are never evicted; `HealthTools.r()` would throw on NaN (no source found);
`ic_stat_heartline.xml` unused; README screenshots as WebP; git history size.

The four area reports from the first round follow, as written during the audit.

---

## Resources, assets and repository bloat audit

### Measured

| | Before | After |
|---|---|---|
| `android/app/src/main/res` | 3,883,266 B (48 files) | 3,826,348 B |
| `android/app/src/main/assets` | 6,244,897 B (98 files) | 5,626,633 B |
| Total | 10,128,163 B | 9,452,981 B (−675,182 B, −6.7%) |

Biggest items: 9 face `.bin` files (4.75 MB, already QuickLZ-compressed; all reachable), 27 rendered scenes in
`drawable-nodpi` (1280×1190 lossy WebP, 31–248 KB each, ~3.3 MB), 7 font TTFs (~575 KB), `faces/live/` (573 KB).

### Removed

| File | Bytes | Why it is unreachable |
|---|---|---|
| `assets/faces/{vortex-rose,vortex-fern,vortex-iris,vortex-tide,vortex-rose-digital,vortex-ember-digital,telemetry-cyborg,telemetry-lime,telemetry-coral}.png` | 618,264 | 240 px flat previews. The only loader (`assets.open("faces/${face.file}.png")`) was removed in 7e61799 when the Watch page switched to live layers (`LiveWatchFace.loadFaceLayers` reads only `faces/live/<file>/`). Every `assets.open` call in the app checked: `faces/<file>.bin`, `faces/telemetry-<palette>.bin`, `faces/live/…`, `faces/custom/…` (gitignored, local), `watch/gtr2e.png` (gitignored, local). |
| `res/drawable-nodpi/watch_studio_metal.webp` | 32,346 | Scene pictures are resolved by name via `getIdentifier` from `Pictures` (`TodayHeartScenes.kt`); `Pictures.watch()` returns only `watch_studio_fabric`. The metal/stone alternatives were rendered for 0.25.0 and never wired. `tools/render/watch.py` can re-render them. |
| `res/drawable-nodpi/watch_studio_stone.webp` | 24,572 | Same. |

All 18 `sea_{calm,medium,rough}_{night_late,sunrise,morning,afternoon,sunset,night_early}`, 3 `heart_*`, 3 `activity_*`,
3 `sleep_*` names that `Pictures` can build exist and are kept; every `faces/live/*` file matches what
`loadFaceLayers` opens (dial.jpg + hour/minute/second or 0–9, face.json).

### Changed

- `watchfaces/build.py`: no longer writes the 240 px preview PNG into the app's assets (so a rebuild doesn't bring the
  dead files back). `watchfaces/previews/*.png` are still written (used by `tools/face-align.html` and the README).
- `watchfaces/README.md`: build comment says what is copied into the app now.
- `docs/design-assets.md`: added the missing row for the Blender-rendered scenes (it claimed the pages use no image
  files besides grain.png).

### Checked and kept

- `res/values`: only `app_name` (manifest) and `Theme.Heartline` (both themes); no colors/dimens files. All 7 fonts
  referenced from `Theme.kt`; `grain.png`, launcher drawables, `xml/recording_paths` (FileProvider, `raw/` and
  `alexa/` both used) all referenced.
- `watchfaces/fonts/GoogleSansFlex.ttf` (3.9 MB): used by `watchfaces/pixel.py` (the Ripple digital faces).
  `watchfaces/previews/`: used by `tools/face-align.html` and the README.
- `android/app/proguard-rules.pro`: one comment line, no rules, nothing stale.
- `AndroidManifest.xml`: every component class exists; every permission has a matching use (BLE, FGS types,
  boot, companion presence, phone state/answer calls, location incl. background for weather, vibrate, DND policy,
  calendar, battery-optimisation request, each Health Connect write type). Nothing to remove.
- `server/`, `web/`, `tests/`: every server module is imported, every web script loaded by `index.html`, both
  fixtures used (and mirrored in `core/protocol` test resources).

### Suggested, not done

- `res/drawable/ic_stat_heartline.xml` (617 B) is referenced nowhere: notifications use `android.R.drawable`
  icons (`WatchService.kt:334`, `FindPhone.kt:47`). It was drawn as the status-bar icon; better to wire it in than
  delete it, but that changes how notifications look, so left to the owner.
- `WatchFaces.kt:20` doc comment still says each built-in face has "`<file>.png` to show it" — now stale (not my area).
- `docs/images/{activity,heart,today,trends,watch}.png` (310 KB) are referenced by nothing, ever (README history only
  uses screens/workouts/around). Kept because docs/images was out of scope for deletion; safe to remove.
- `docs/images/{screens,workouts,around}.png` (3.26 MB) are already optimally compressed PNG; lossless WebP would be
  1.27 MB (−61%), but needs README edits and only helps checkouts (git history keeps the PNGs).
- `grain.png` → lossless WebP is pixel-identical (verified with Pillow) and 21,742 B vs 36,525 B, but AAPT2 crunches
  PNGs anyway and `Scenery.kt`/`design-assets.md` name the file, so not worth it.
- Scenes are 1280 px wide lossy WebP: sensible for phones; no change. `faces/live` PNGs re-saved with optimize gain
  nothing.
- Fonts: dropping a weight (e.g. `display_500`) would change Compose's nearest-weight matching; not touched.
- `research/*.py` and `research/zepp-start-workout.md` are referenced individually by nothing, but `research/README.md`
  keeps them on purpose as protocol reference; `tools/workout_report.py` is a standalone helper. Kept.

---

## Audit: android/core/analytics and android/core/protocol

Scope: main and test sources of the two pure-Kotlin modules. Tests: `:protocol:test :analytics:test` went from 403 to
407 passing (4 new regression tests), 0 failures. The goldens in `core/analytics/src/test/resources/goldens` are
unchanged and still match.

Method: a script listed every top-level/member declaration and counted references across
all of `android/**/*.kt(s)` (production only, and production + tests). Each candidate was then checked by hand with grep
over the whole repo, the app and `core/ble` / `core/data` included. Unused imports were checked by script (none found).
A forced recompile gave the compiler warnings (unneeded `!!`).

Lines: main sources +100 / -122 (net -22); tests +32 / -0.

### Removed (dead code, proven unused repo-wide)

| What | Where | Why |
|---|---|---|
| `Alexa.replyRich(...)` | protocol/Chunked2021.kt | Never called anywhere, no test. The 08/6 card layout is still described in the `Alexa` KDoc. |
| `Alexa.showText(...)` | protocol/Chunked2021.kt | Never called. The `SHOW_TEXT` constant and its KDoc stay as protocol documentation. |
| `Agps.u32` (internal), private `u32` in `Alexa`, `WatchFaceFile`, `QuickLz`, `FaceContainer` (read and stream-write versions), local `u16` in `FaceContainer.imageLength` | protocol | Six copies of the same little-endian helpers; replaced by `Bytes.kt` (see below). |
| `RideSummary.gaitPerSecond(n)` | analytics/Cycling.kt | Public extension with no caller (the lap finder doesn't use it any more). |
| `LiveCheckSamples.ppgCount` | analytics/LiveCheck.kt | No caller. |
| `Daily.kt` private `average(List<Double>)` | analytics/Daily.kt | Same thing as the standard library's `List<Double>.average()` (same order of addition, NaN when empty); 12 call sites switched. |
| `bandScore` parameter of `period()` | analytics/CaptureMotion.kt | Its one caller always passed `true`; the `false` branch was dead. |
| Unneeded `!!` on `input.vo2max` | analytics/HealthAge.kt | Compiler warning; it is smart-cast already. |

### Consolidated (behaviour-identical)

- **Little-endian bytes (protocol)**: added `internal fun le32(v: Long)` to `Bytes.kt` next to the existing `u8/u16/u32/i32`
  readers. Used in `Agps.bundle`, `FirmwareTransfer.info`, `WatchFaceFile.sizeCommand`, `FaceContainer.pack`, the Alexa
  weather/alarm/reminder/complex builders, `userInfo2021` and `stepGoal2021`. The hand-rolled readers in
  `FirmwareTransfer.chunkLength/progress`, `WatchFaceFile.faceId/deviceId`, `QuickLz`, `FaceContainer.unpack/imageLength`,
  `FaceParams.decode` (float bits), the raw timestamp packet and `Alexa.voicePackets` now use `u16/u32/i32`. Each one
  reads the same bytes and gives the same result.
- **Hex strings**: `workoutStatusName` and `FirmwareTransfer.refusal` use `ByteArray.hex()`. Before, each formatted the
  bytes itself (`"%02x".format`), which gives the same string.
- **Alexa zero-terminated strings**: `replySimple`, `setLanguage` and `error` use the object's own `z()`.
- **`ACCEL_ONE_G`**: `parseRaw` used the bare literal 4100 and the constant was unused; the parser now uses the constant.
- **Workout detail records**: `parseWorkoutDetails`, `parseWorkoutRoute` and `parseWorkoutDetailsExt` each had their own copy
  of the 8-byte record loop with the wrapping one-byte offset. They now share `internal inline fun forEachDetailRecord`
  (Workouts.kt). The loop bounds are the same: `0 until size/8` and `0 until size-7 step 8` visit the same records.
- **Keytel calories**: the formula was written out in `keytelKcal` (DailyLoad.kt, daily figures) and in `captureCalories`
  (WorkoutCapture.kt). Both now call `keytelKjPerMin(h, male, weightKg, age)`. The expression and its order are unchanged,
  and each caller keeps its own sex rule and per-minute or per-second scaling.
- **`HealthAgeModel.typicalVo2`**: it was a hand-written copy of the class's own `interp()` over `MIDS`. It now calls
  `interp(age, MIDS, table(sex))`.
- **Docs**: an orphaned KDoc in Health.kt moved back onto `rawHealth`. The `gapS` comment said "Minutes"; it returns
  seconds.

### Bugs fixed (each with a regression test)

1. **A short heart-rate notification dropped the watch connection.** `parseHeartRate` read `data[0]`/`data[1]` without a
   length check. In `WatchConnection.receive` an exception from it ends the notification collector, which logs
   "Notification processing failed" and closes the GATT client. It now returns 0 for packets under 2 bytes (the caller
   already ignores `bpm <= 0`). Valid packets give the same result, the 1-byte u16 tail included.
   Test: `DeviceTest.heartRateTooShortIsZeroNotACrash`.
2. **A garbled event-log time failed the whole statistics sync.** `watchWorkoutMarks` passed a protobuf varint (up to
   2^63) to `LocalDateTime.ofEpochSecond`, which throws `DateTimeException` past year 999,999,999. This was outside the
   `runCatching` that guards frame parsing, and `syncHealthType` doesn't catch it. Session times outside 1..9999-12-31
   are now skipped. Test: `WatchStatisticsTest.garbledSessionTimeIsSkippedNotThrown`.
3. **A long app name crashed notification building.** In `notificationPayload` the room left for the text was
   `max - prefix - suffix`, and the suffix held the whole app name. A name over ~1 KB made that room negative, and `fit()`
   threw `NegativeArraySizeException`. The app name is now cut, at a UTF-8 boundary, to `max / 4` (256 bytes by default),
   and the room is floored at 0. Names under 256 bytes give the same bytes as before (the Python vectors still match).
   Test: `ControlsTest.overlongAppNameIsCutInsteadOfThrowing`.
4. **DST: "before 8:00" in `nightLike` was midnight + 8 h.** On the day the clocks change, that is 7:00 or 9:00 local. So
   a nap at 8:20 counted as night-like on spring-forward day, and sleep at 7:20 on fall-back day didn't. It now uses 8:00
   on the local clock. No effect in zones without DST, and no effect on the goldens, which use a fixed offset.
   Test: `NapTest.nightLikeUsesEightOnTheClockWhenClocksChange`.

### Found but left (with reason)

- **`parseFetchStart(reply, zone)`**: `zone` is unused (`@Suppress("UNUSED_PARAMETER")`). Removing it needs a change in
  `core/ble/HistoryTransfer.kt` (another agent's area) and in the tests. Worth doing together.
- **`parseRestingHeartRate` throws (`require`) when the payload isn't a multiple of 6.** `HealthConnectExporter` wraps it
  in `runCatching`, but `WatchConnection.syncHealthType` doesn't, so a ragged resting-HR fetch fails that type's sync. The
  throw is asserted in `RestingHeartRateTest` (on purpose), so I didn't change it. Suggest catching it in ble, or ignoring
  the tail as the other parsers do.
- **`parseWatchTime` throws on a time-zone byte of 24 h or more.** `parseBattery`/`parseFetchStart` throw with it. This
  matches Python `timezone()` and is asserted in `DeviceTest` (parity), so I left it. The battery notification path
  catches it; the fetch header path fails that fetch.
- **`parseBattery` on a 0–1 byte read throws** (`data[1]`). Same as Python. It is caught on the notification path but not
  in `WatchConnection.readBattery()`. Left: there is no sensible level to return.
- **Three accelerometer resamplers** (`CaptureLog.captureWindowReps`, `CaptureMotion.resampleVectors`,
  `CaptureRhythm.captureRhythm`) look alike, but they differ in the arithmetic: epoch-sized steps, the 0.5 s gap rule, and
  Float→Double order. Merging them would move near-threshold results in the rhythm/set tests, so I left them.
- **`restingHrFrom`** computes its median by hand (`(a+b)/2`) instead of calling `median()` (`a + (b-a)*0.5`). The two can
  differ by an ulp, and the goldens cover this, so I left it.
- **`captureZone` vs `zoneOf`** have different zone numbering (0..5 vs -1..4) and use integer vs float comparison. Different
  contracts; left.
- **`SleepPositions.angle` vs `vectorAngle`**: `Math.toDegrees` vs `*180/PI`, and unit vs any-length input; left.
- **`napsOf.nightDay`** uses local 18:00, while `nightFor` uses midnight + 18 h with a fixed 86,400 s window (kept to
  match Python, per its comment). On DST days the two can pick different nights for a block that ends near 18:00. Left,
  because `nightFor` must stay as the reference has it.
- **`HealthAgeModel.fitnessAge(NaN)`** would throw `NoSuchElementException` from `first {}`. No caller passes NaN today.
- **Output fields nothing reads yet**: `RideSummary.coveredS`, `GaitSummary.runPeakHr`, `StepLengths.walkMin/runMin`,
  `WatchStatEvent.wallTs`, `SleepMovement.restlessMin` (test only), `WatchFaceFile.deviceId` (test only),
  `ALARM_SMART_WAKE_SUPPORTED` (a parity fact asserted in a test), and the unused Alexa/UUID/icon constants. These are
  cheap, documented outputs or protocol facts, and several are built positionally in tests. Left; remove them if the UI
  will never show them.
- **`Alexa.voicePackets`**: a length with the top bit set reads as a negative Int, and the method then returns no packets
  (no crash). Fine for real lengths.

---

## Audit: core/ble, core/data, app/service (incl. service/ai)

Branch `claude/heartline-cleanup-e9m3vg`. I couldn't build anything here (dl.google.com is blocked), so each change is
small and was checked by reading every call site, import and type. Paths are relative to `android/`.

### Bugs fixed

1. **Data race on the BLE reply routing and connection fields.** `core/ble/.../WatchConnection.kt:65-77`
   The class doc said every command runs on the service's serial dispatcher. That isn't true.
   `RealController` (scope `Dispatchers.Main.immediate`) calls `WatchFaceSender.sendFile/sendDesign/refreshCurrent`
   and `AgpsUpdater.update` directly, and those call `installWatchFace`, `currentWatchFace`/`queryConfig` and
   `uploadAgps`. So `route()` changed `replies` (a plain `LinkedHashMap`) on the main thread while `receive()` read it
   on the IO dispatcher, and `client`/`recording`/`want*` were read across threads with no memory barrier.
   **Fix:** `replies` is now a `ConcurrentHashMap`. The membership check uses `containsKey` on purpose: Kotlin's `in`
   on a `ConcurrentHashMap` can bind to the legacy `contains(value)`. `client`, `recording`, `wantConnected`,
   `wantHr` and `wantRaw` are now `@Volatile`, and the class doc says what is actually true.
   The real cure is in the controllers: `RealController` should send these calls through `WatchService.command`.
   That file belongs to the controller area, so I left it.

2. **Reconnect race: an old runner's cleanup closed the new connection.** `WatchConnection.kt:92-99`, `:195-210`
   `connect()` checked only `runner?.isActive`. A runner that had been cancelled but hadn't finished yet counts as not
   active, so a second runner started next to it. The old runner's `finally` then ran
   `client?.close(); client = null; ...; link.value = ConnectionStatus()`, which closed the new runner's GATT
   connection. Here is how it happens. `pauseLink(null)` cancels `pauseJob` while that job is inside
   `watch.disconnect()` → `runner.cancelAndJoin()`. That leaves `runner` cancelled but not null, and then
   `connect(mac)` runs. `disconnect()` also set `runner = null` without checking, which could forget a runner that
   `connect()` had just started. A later `connect()` would then start a second one.
   **Fix:** a new runner first `join()`s the one that is stopping. `disconnect()` clears `runner` (and the status)
   only if it is still the one it cancelled.

3. **`pauseLink(null)` called `watch.connect` on the main thread.** `service/WatchService.kt:309-316`
   Every other `connect` goes through `scope.launch`. This one changed `runner`/`wantConnected`/`mac` from the main
   thread while the service dispatcher used them. **Fix:** it now runs as `scope.launch { watch.connect(mac) }`.

4. **The quick sync told Health Connect to export even when nothing synced.** `WatchConnection.kt:742-751`
   `onSuccessfulSync` is documented as "Successful transfers only". But `syncQuick` called it after every pass, even
   when every type failed or the watch refused all of them (every 5 minutes during a workout). **Fix:** it counts the
   types that synced and calls the export only when at least one did.

5. **A caller's timeout or cancellation was treated as a model failure.** `service/ai/AiChat.kt:143,168,220,247`,
   `service/ai/AiRouter.kt:102`, `service/GeminiSpeech.kt:40`
   - `AiChat` wrapped every transport call in `catch (e: Exception) { throw AiErrors.of(e) }`. That turned a
     `CancellationException` (the caller cancelled, or a caller's `withTimeout` fired) into
     `AiError(TIMEOUT/NETWORK)`.
   - `AiRouter` caught every `TimeoutCancellationException` as "no answer within N s", including one from a caller's
     timeout.
   - Result: after the caller had given up, the router kept going. It ran the retry, then the fallback models, in a
     cancelled coroutine, wrote failed attempts to the activity log, and ended in `AiFailed`, a non-cancellation
     exception thrown from a cancelled job.
   - `GeminiSpeech.transcribe` also turned the router's own timeout (VOICE section) into an
     `IllegalStateException`.
   **Fix:** `rethrowIfCancelled(e)` runs before the error is sorted. The router's own timeout still reads as
   `TIMEOUT`, because only the timed-out inner scope is cancelled, not the caller. New test:
   `AiRouterTest.aCallersTimeoutEndsTheRunInsteadOfTryingTheFallbacks`.

6. **The phone's GPS listener leaked when the service was destroyed.** `WatchService.kt:361`
   `onDestroy` never stopped `PhoneTrackRecorder`. A capture recording the phone's GPS left the `LocationManager`
   listener and its `HandlerThread` running after the service had gone. **Fix:** the service keeps the recorder and
   calls `stop()` in `onDestroy`. `CaptureRunner` already restarts the phone's GPS for an unfinished capture when the
   service starts again.

7. **The sticky restart could crash in `startForeground`.** `WatchService.kt:289-297`
   On Android 14+, `startForeground(connectedDevice)` throws `SecurityException` without `BLUETOOTH_CONNECT`. A
   START_STICKY restart after the permission was taken away reaches `onStartCommand` with no check. Android 12+ can
   also throw `ForegroundServiceStartNotAllowedException`. **Fix:** catch the exception, log it, `stopSelf()` and
   return `START_NOT_STICKY`. This is never worse than the crash: on the `startForegroundService` path Android may still
   flag the missing `startForeground`.

8. **`MetaRepository.matching(emptyList(), emptySet())` built invalid SQL** (`... FROM meta WHERE  ORDER BY`).
   `core/data/.../MetaRepository.kt:42-44`. No caller passes that today, but `observeMatching` is public and would
   pass it. **Fix:** empty (not null) filters return an empty map.

### Dead code removed (whole repo grepped first, debug/test source sets included)

- `WatchConnection.workoutStatus` and its `workoutEvents` flow: nothing subscribed. The log line stays.
- `GeminiText` class: never instantiated outside a test. `generate`, `listModels`, `Reply`, `httpGet`, `httpPost`
  and `BASE` duplicated what `AiClients`/`GeminiApi` do. It is now `object GeminiText { DEFAULT_MODEL }`, which
  `InsightsSettings` and an import in `InsightsScreen` still use. The `InsightsTest.geminiRequestAndAnswer` test that
  only covered it is removed.
- `WatchFaceSender.sendBuiltIn`: its only caller (`RealController.sendWatchFace`) was removed by the controller
  agent on this branch. The KDoc on `BuiltInFace`/`WatchFaceSender` is updated (`BUILT_IN`/`builtIn` stay: `Hub.kt`
  uses them).
- `AiRouter.restingUntil`, `WatchAssistant.LISTEN_TAG` (its doc moved onto the `LISTEN` regex),
  `WatchAssistant.wallClock` (and its `ZoneOffset` import), `AssistantAi.systemPrompt`, `OvernightHrv.lastDaySample`.
- `HeartRateRepository.observeStats`, `ActivityRepository.observeSummary`, `InsightRepository.observeHrvByDay` and
  `observeLatestRhythm`. The suspend versions stay (the Python-parity androidTests use them). `API.md` is updated.
- `AppSettings.autoSyncIntervalMinutes` / `setAutoSyncIntervalMinutes` (`sync_minutes`): never read by the app. The
  androidTest lines are removed and `API.md` is updated.
- Unused imports: `CancellationException` in `AiRouter`, `AiStore`, `OvernightHrv`, `AssistantSetup`, `WebSearch`;
  `LocalDateTime`/`ZoneOffset` in `WatchAssistantTest`; the HTTP/coroutine imports in `WebSearch`.
- Misplaced KDoc in `WatchService` (the `userInfo` doc sat above `backfillWatchWorkouts`) moved back onto `userInfo`.

### Duplication consolidated

- `WebSearch.httpPost` reimplemented the `HttpURLConnection` POST. It now uses the shared `ai.Http.default`
  transport: same timeouts (10 s connect, 20 s read), same `Content-Type` default, same error text.
- `NotificationForwarder` worked out the MessagingStyle "Sender · Group" heading twice. The copy in `senderAndText`
  could never run, because its only caller calls it only when there is no MessagingStyle, and it parsed the style a
  second time. It is now one `messageHeading()` plus `titleAndText()`, with the same behaviour.

### Found but left, with reasons

- `WatchPersistence.meta(key): String?` (the getter) is never called by `core/ble`. Removing it means editing
  `app/.../WatchStore.kt`, which is in the controller area.
- `RealController` calls watch-face, A-GPS and `refreshCurrent` work directly instead of through
  `WatchService.command` (see bug 1). That belongs to the controller owner.
- About 4 MB of assets are now unused: `app/src/main/assets/faces/vortex-*.bin` (6 files). Only `sendBuiltIn` loaded
  them. The `telemetry-*.bin` files are still used by `WatchFaceSender.build`. The assets aren't in my area, so I
  left them for the owner to delete.
- `runCatching { watch.syncActivity() }` in `OvernightHrv`, plus other `runCatching` around suspend calls in
  service/, also swallows `CancellationException`. The next suspension point throws again, so the effect is small.
- `AgpsUpdater.update`: `finally { save() }` suspends in a cancelled coroutine. If cancelled, the status isn't saved.
- `KeyStore.load()` (an Android Keystore call) runs on the main thread in `WatchService.onStartCommand`,
  `BootReceiver` and `RealController`. It's usually fast, but it is IPC.
- `MetaRepository.observeMatching` registers a matcher every time it is called and never removes it. It is only
  called a fixed number of times today, so it doesn't grow.
- `WatchConnection.scan()`: `onScanResult` and `onScanFailed` can race to resume the continuation (both check
  `isActive`, but not atomically). It is very unlikely.
- `PhoneTrackRecorder.publish` reads `fixes` outside its lock. `fixes` only grows during recording, so this is safe in
  practice.
- `AlexaBridge.understand` catches `TimeoutCancellationException` on purpose. A cancelled turn still stops at its next
  database write.

### Risky areas for the owner to look at

- **Commands from several threads.** `WatchConnection` now works when called from more than one thread, but `ping`,
  `watchdog`, `callEnd` and `runner` are still set without synchronisation. They are touched only from the service
  dispatcher and from paths that hold the `actions` lock. Keep it that way, or route every controller call through
  `WatchService.command`.
- **`OperationQueue` closes the link on any cancelled GATT operation.** That includes a user-cancelled command
  (`command` cancels its task). This is by design, but it means leaving a screen mid-command drops the connection.
- **Foreground-service types.** `CaptureRunner` calls `startForeground` with `FOREGROUND_SERVICE_TYPE_LOCATION`
  while the app may be in the background. On Android 14 that throws. The exception is caught and the capture goes on
  without the phone's GPS, so watch workouts that start automatically from the background never get phone GPS.
- **`assets/faces/custom/`** is gitignored and built locally. A CI-built APK can't build the Ripple designs ("This
  build has no ... template").

### Files changed

- `core/ble/src/main/java/dev/heartline/ble/WatchConnection.kt`
- `core/data/src/main/java/dev/heartline/data/{ActivityRepository,AppSettings,HeartRateRepository,InsightRepository,MetaRepository}.kt`
- `core/data/API.md`, `core/data/src/androidTest/java/dev/heartline/data/SettingsAndKeyStoreTest.kt`
- `app/src/main/java/dev/heartline/service/{WatchService,GeminiText,GeminiSpeech,WebSearch,NotificationForwarder,WatchFaces,WatchAssistant,AssistantAi,AssistantSetup,OvernightHrv}.kt`
- `app/src/main/java/dev/heartline/service/ai/{AiRouter,AiChat,AiStore}.kt`
- `app/src/test/java/dev/heartline/service/{InsightsTest,WatchAssistantTest}.kt`, `app/src/test/java/dev/heartline/service/ai/AiRouterTest.kt`

---

## Heartline app + UI audit (app/, ui/, MainActivity etc., app tests outside service/)

Branch `claude/heartline-cleanup-e9m3vg`. No build possible here; every change below was checked by reading all call
sites (scripts: declaration/reference counter with comments, strings and import lines handled, unused
parameter finder, unused import finder, data-class field reader). Net: 52 files, +128 / −589 lines. No visual output
changed except where noted under bugs.

### 1. Dead code removed

Composables / helpers with no caller left after the 0.25.0 redesign:

| What | Where |
|---|---|
| `SessionChart`, `MotionStrip`, `SegmentBar`, `SeriesChart`, `fmtSeries` | ui/components/WorkoutCharts.kt (~95 lines) |
| `ActivityBand` | ui/components/CaptureCharts.kt |
| `Hypnogram` (old step-chart night view; SleepStagesChart replaced it) | ui/components/Kit.kt (~65 lines) |
| `DayTimeline` (only ever imported, never called, in ActivityPage/ActivityTrends/Overview) | ui/components/Charts.kt |
| private `clock(ts)` + `hhmm` | ui/components/Charts.kt |
| private `DrawScope.fall` | ui/components/Scenery.kt |
| `Modifier.scrollY()` | ui/screens/TodayHeart.kt |
| private `TextSetting` | ui/screens/AlexaScreens.kt |
| private `nightFmt` / `dayFmt` / `dayFmt` | SleepScreen.kt, DayScreens.kt, GymLogScreens.kt |
| `object Space` (spacing scale, never referenced) | ui/theme/Theme.kt |
| `PhoneLocation.inBackground()` | app/PhoneLocation.kt |

Controller (removed from `HeartlineController`, `RealController` and `DemoController` together):

- `sendWatchFace(file)`, `sendWatchFaceFile(uri)`, `forgetWatchFace(id)`: no screen calls them since faces are sent as
  designs (`sendFaceDesign`).
- `testSpeech()`: only RealController itself calls it (from `aiTrySection` for the voice section); now a private member
  of RealController, dropped from the interface and the demo.

Ui model fields written but never read anywhere (main, debug, tests):

- `ConnectionUi.rssi` (only the demo set it), `DeviceUi.hardware`, `DeviceUi.serial`, `OvernightSampleUi.lengthS`.
- `PrefsUi.hasKey`. Side benefit: RealController no longer calls `keys.load()` (encrypted-prefs read) on the main
  dispatcher every time any setting emits.

Unused parameters removed (all internal/private, every call site updated): `drawHeartLines(bpm)` and the now-unused
`beats` local in `Modifier.scenery`, `drawWatchLines(t)`, `CardioCompare(a)`, `TwoWeeks(nav)`.

Unused imports: 88 dead imports removed across 30 files (WatchFacesScreen.kt alone had 32, ActivityTrends.kt 25),
plus a duplicated `getValue` import in Common.kt. Only names that appear nowhere else in the file were removed;
operator/delegate imports (`getValue`, `setValue`, ...) were always kept.

Misplaced/orphan KDoc fixed (comment-only): stray docs above `BeatsPlot` and `Tachogram` (Charts.kt), the `ScrollPage`
doc separated from its function by `leftAt` (Common.kt), an old `CheckExplained` doc stacked on `CheckGlance` (merged
its parameter notes into CheckGlance's doc), and `withWatchTracks`'s doc sitting above `withWatchActivities`
(WorkoutDetailMapping.kt). The `scenery` KDoc said `[bpm] paces the heart monitor's beats`; it now says what bpm does.

### Resources that became unused
None. None of the removed code referenced `R.*`, drawables or assets.

### Code outside my area that is now unused (for the service/core owners)
- `WatchFaces.sendBuiltIn(file)` (service/WatchFaces.kt) has no caller now. `sendFile` and `forget` are still used by
  the debug `FaceProbeReceiver`.
- `WatchFaceList.removed()` (core/protocol) is now only used by `WatchFaces.forget` and its test.

### 2. Duplication merged (identical output)

- `one(v)` (WorkoutScreens.kt) and `kmh(v)` (RideSections.kt) were byte-for-byte `fmtOne` (Components.kt). Both
  removed; callers use `fmtOne`.
- `kg(v)` in SessionInsights.kt, `kg(v)` in SessionInsightSections.kt and `num(v)` in CaptureCoach.kt were the same
  function. One `internal fun wholeOrOne(v)` in SessionInsights.kt now serves all three.
- The `Code` composable (monospace, selectable, tinted panel) existed twice (AlexaScreens.kt, AiModelsScreens.kt) with
  the same style (Monospace 12 sp / 17 sp, ink, 8 dp corners, raised, 10 dp padding). One `internal fun Code` in
  Common.kt.
- Chart tick steps: `niceStep` (Charts.kt) and `roundStep` (LiveCheckChart.kt) were identical, and `dayTicks` (Kit.kt)
  and `niceTicks` (InteractiveChart.kt) inlined the same 1/2/2.5/5 × 10ⁿ computation. One `internal fun roundStep`
  in Charts.kt now used by all four.
- `clockAt` (SleepStagesChart.kt) and `timeOf` (Common.kt) now delegate to `epochClock` (same "HH:mm" in the phone's
  zone; also stops allocating a formatter per call in `timeOf`).

### 3. Bugs fixed

1. **Treadmill fields unsaveable in comma-decimal locales** (ui/screens/GymLogScreens.kt). The speed/incline fields
   were seeded with `"%.1f".format(v)` (default locale, so "5,5" in German/French/Indonesian...) and read back with
   `toDoubleOrNull()` after a digits-and-'.' filter: an untouched value parsed as null, so Save stayed disabled. Seeds
   now use `fieldNum` (same text, `Locale.ROOT`). Identical display on English phones.
2. **Treadmill "No VO2max from this one" note never matched for walks started 00:00–06:00** (GymLogScreens.kt). The
   UI looked for the trends text dated by `w.start - 6 h` (the log's session day) while RealController writes it with
   the calendar day of the start. The UI now uses the same date as the writer.
3. **Body day page kept asking the watch every minute in the background** (DayScreens.kt `BodyDay`). A
   `LaunchedEffect` loop called `refreshTemperature()` every 60 s for as long as the page stayed composed, including
   with the app in the background. Now runs only while resumed (`LifecycleResumeEffect` + job cancelled on pause).
4. **Watch tab kept polling the watch face every minute in the background** (Hub.kt `WatchFace`): same pattern with
   `refreshWatchFace()` while connected. Same fix. On returning to the app both refresh once straight away.
5. **Day flows collected without lifecycle**: 10 `collectAsState` calls on `healthDay`/`activityDay`/`trends`
   (HeartPage, SleepScreen, ActivityPage, WatchWorkoutScreen, DayScreens, Overview). Every other screen already used
   `collectAsStateWithLifecycle`; these kept the shared day flows (DB observers, heart-rate observer, recomputation of
   daily figures) running while the app was in the background. Switched to
   `collectAsStateWithLifecycle(initialValue = null)`. The flows are `shareIn(WhileSubscribed(15 s), replay 1)`, so the
   last value shows at once on return.
6. **Fixed time zone for the controller's life** (RealController.kt). `private val zone = ZoneId.systemDefault()`
   was captured at process start, so after a time-zone change "today", day boundaries and the 5-minute day tick stayed
   in the old zone until the process died. Now a getter (as Common.kt already does).

### 4. Found and left, with reasons

- **Oversized files, not split** (no compiler here; splitting moves many private helpers): RealController.kt (1000
  lines), AiModelsScreens.kt (662), DemoController.kt (616), WatchScreens.kt (590), Controller.kt (565), Hub.kt (562),
  InteractiveChart.kt (514), PhoneScreens.kt (516), WatchFaceEdit.kt (523), AlexaScreens.kt (477). Natural seams:
  RealController's AI/Alexa block (lines ~600-830) and Health Connect/background block; AiModelsScreens' provider and
  model pages; DemoController's `demo*` data builders (lines ~340-616) into a DemoData.kt.
- `RealController.healthDays` / `activityDays` maps keep one shared flow per date ever opened for the process's life
  (stopped when unused, but never removed), and `isToday` is fixed when the flow is created, so after midnight
  yesterday's cached flow still follows live step distance until restart. Fixing needs an eviction policy; left.
- Pages hold `val today = remember { LocalDate.now() }` (HeartPage, SleepScreen, ActivityPage, ...), so a page left open
  over midnight keeps the old "today". Low impact; changing it touches every tab.
- `HeartPage` collects `healthDay(LocalDate.now())` without a key (line ~106) in addition to the picked day; same
  midnight staleness, and a duplicate subscription when the picked day is today (cheap: the flow is shared).
- Date formatting is inconsistent: some `ofPattern` calls pass `Locale.ENGLISH`, others use the phone's locale (month
  names would mix languages on a non-English phone), and many formatters are built inside composition. Not changed:
  it is visible text and the choice is the owner's.
- RealController's scope runs on `Dispatchers.Main.immediate` (HeartlineApp), and `keys.load()` is still called on it
  in `startFromActivity`, `connect` and the reconnect loop. Worth moving to IO; not a clear bug.
- `InteractiveChart`/`roundStep` would throw (`first {}` on NaN) or hang if handed NaN or an inverted y range
  (`yMin` above every value with no `yMax`). Every current caller guards against it, so I left it; a guard in
  `roundStep` returning 0 would need every tick loop to handle a 0 step.
- `Charts.rrRange` indexes `v[(v.size * 0.02).toInt()]` and would crash on an empty list; its only caller (`Tachogram`)
  returns early below 2 points, so safe today.
- `GymLogScreens.num` uses `roundToInt()` and would throw on NaN; logged values come from parsed numbers, so left.
- `RealController.autoInsightsJob` is a named `val` that is never read (the launch is the point); harmless.
- Some public UI helpers are used only from one file and could be private; not worth the churn.
- `TodayHeart.CheckRunScreen` ticks `now` every 250 ms; fine while a check runs.
