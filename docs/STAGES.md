# Build stages

Every stage below compiles on its own and keeps the previous stage working. Each stage has its
own commit on this branch, so `git log --oneline` shows the same order as this document.

---

## Stage 1: working base application

**Delivered**

* Gradle Kotlin DSL project (`settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`,
  `app/build.gradle.kts`), Gradle wrapper 9.6.1, AGP 9.3.1, Kotlin 2.4.10 (AGP built-in Kotlin).
* `minSdk 26`, `compileSdk 37`, `targetSdk 37`.
* `MainActivity` with permission status, service status, and the Start / Stop / Emergency Stop controls.
* `FloatingOverlayService`: `specialUse` foreground service with a persistent notification that
  carries *Stop macros* and *Stop overlays* actions.
* `ClickAccessibilityService` + `GestureDispatcher` with `performTap`, `performLongPress`,
  `performSwipe`, `performMultiPointTap` and global actions, all reporting dispatched / completed /
  cancelled / dispatch-failed / service-unavailable.
* Utilities: `PermissionUtils`, `CoordinateUtils` (WindowMetrics with a pre-API-30 fallback),
  `TimeUtils` (monotonic clock only), `JsonUtils`.

**Test**

1. `./gradlew assembleDebug`, then `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
2. Launch the app. All four status rows are red except notifications on Android 12 and lower.
3. Tap *Open Overlay Settings*, allow the permission, return. The overlay row turns green.
4. Tap *Open Accessibility Settings*, enable **Fast Floating Macro Clicker**, return.
   The accessibility row turns green.
5. Tap *Start Floating Controls*. The service row shows `Running` and a persistent notification appears.
6. Tap *Stop Floating Controls* or the notification's *Stop overlays* action. The row shows `Stopped`.

**Expected result** — a signed debug APK that installs on any Android 8.0+ device, shows correct
permission state, and starts/stops a foreground service with a visible notification.

---

## Stage 2: movable floating trigger

**Delivered**

* Serializable model layer (`TriggerConfig`, `TargetConfig`, `MacroConfig`, `MacroAction`,
  `ProfileConfig`, `AppConfig`, `ExecutionHistoryEntry`) and `MacroConstants`, the single home of
  `MINIMUM_MACRO_INTERVAL_MS = 2L`, `DEFAULT_MACRO_INTERVAL_MS = 2L`, `MINIMUM_TAP_DURATION_MS = 1L`.
* `ConfigRepository`: typed DataStore with kotlinx.serialization, an in-memory `StateFlow`
  snapshot that execution reads from, and asynchronous persistence.
* `FloatingTriggerView`: custom View, circle / square / rounded square, label, opacity, press
  feedback. Raw `MotionEvent` coordinates, `scaledTouchSlop` to separate a tap from a drag,
  edit-mode long press.
* `OverlayManager`: one small `TYPE_APPLICATION_OVERLAY` window per trigger,
  `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL | FLAG_LAYOUT_NO_LIMITS`, no full-screen overlay.
* Main screen gains *Add Trigger*, *Lock All*, *Unlock All*, an edit-mode switch and a trigger count.

**Test**

1. Start the floating controls, then tap *Add Trigger*. A round button labelled `1` appears.
2. With edit mode **off**, tap the button: a toast names the trigger and logcat prints the
   press-to-handler latency (`adb logcat -s FloatingOverlayService`). The button does not move.
3. Turn edit mode **on** and drag the button. It follows your finger; the position is saved once,
   on release.
4. Tap *Lock All*, then drag again. The locked button does not move and shows a diagonal line.
5. Stop and restart the floating controls. The button reappears at its saved position.

**Expected result** — one lightweight overlay window that distinguishes tap from drag, respects
the lock state and persists its position after the drag ends rather than on every move event.

---

## Stage 3: target marker and a working single-trigger APK

**Delivered**

* `TargetMarkerView`: numbered circle or crosshair, live X/Y label, draggable in edit mode,
  lockable, hideable, adjustable size and opacity. The click point is the centre of the square
  marker graphic, never the centre of the label area.
* Markers live in their own overlay windows. A hidden marker is removed from the window manager,
  and a locked marker gets `FLAG_NOT_TOUCHABLE` so it cannot swallow touches.
* Targets store absolute X/Y, normalized X/Y, the screen width, height and orientation that were
  current when they were saved. `OverlayManager.onScreenGeometryChanged` recalculates absolute
  coordinates from the normalized pair after a rotation or display size change.
* A trigger press dispatches a real tap at its target centre through
  `GestureDispatcher.performTap`, and logcat prints the measured trigger-to-dispatch and
  trigger-to-completion times.

**Test**

1. Start the floating controls, *Add Trigger*, then *Add Target For Next Trigger*.
   Marker `1` appears at the centre of the screen showing its coordinate.
2. Turn edit mode on, drag the marker somewhere useful, release. The label updates and the
   coordinate is saved.
3. Turn edit mode off, open any app, and tap trigger `1`. The tap lands at the marker centre.
4. `adb logcat -s FloatingOverlayService` prints `trigger to dispatch 0.xxx ms` and the completion time.
5. Rotate the device. The marker returns to the same relative position.
6. Long press a marker in edit mode to lock it; it stops accepting touches.

**Expected result** — a fully working single-trigger APK: one movable button that taps one movable
coordinate, with honest measured latency in the log.

---

## Stage 4: multiple triggers, trigger editor, overlay manager

**Delivered**

* Up to `MacroConstants.MAXIMUM_TRIGGERS` (64) triggers, well past the required 20. New triggers
  get the next free number and are stacked so they never land on top of each other.
* `TriggerManagerActivity`: RecyclerView list showing number, name, label, size, lock and
  visibility state, resolved target coordinate and assigned macro, with edit, show/hide and delete.
* `TriggerEditorActivity`: name, label, number, width, height, opacity, shape, background and text
  colour, lock, visibility, vibration, press feedback, target assignment, macro assignment,
  behaviour, trigger mode, repeat count and every per-trigger duration and interval.
  Intervals below 2 ms are rejected with a message; they are never silently rewritten.
* Long pressing a trigger in edit mode opens its editor directly from the overlay.

**Test**

1. Tap *Add Trigger* twenty times. Twenty numbered buttons appear in columns without overlapping.
2. Open *Manage Triggers*. All twenty are listed with matching numbers.
3. Edit trigger 7: change the shape to rounded square, the colour to green, size to 72 dp.
   The overlay updates as soon as you save.
4. Type `1` into *Repeated tap interval* and save: the editor refuses the value and keeps 2 ms.
5. Create a target for trigger 7 from inside the editor; marker `7` appears with the number matched.
6. In edit mode, long press trigger 7 on the overlay. Its editor opens.

**Expected result** — many independent triggers, each with its own target and its own overlay
window, editable from both the overlay and the manager list.

---

## Stage 5: macro execution engine

**Delivered**

* `MacroExecutionEngine`: one `HandlerThread` (`THREAD_PRIORITY_URGENT_DISPLAY`) carrying a single
  ordered command stream, unique execution ids, an execution frame stack, start / pause / resume /
  stop, runtime and failure limits, and a stop when the accessibility service disappears.
* `MacroActionExecutor`: dispatches tap, double tap, repeated tap, long press, swipe, multi-point
  tap and Android global actions, with retry support and per-gesture measurements.
* `MacroTimingController`: monotonic target times on the macro thread's message queue, plus an
  optional short active wait for the last fraction of a millisecond when High Precision Timing is on.
  The active wait exists only while a macro runs, never while idle or paused.
* `MacroTimingStatistics` / `TimingReport`: planned start, wake-up, dispatch, completion, requested
  versus actual delay and interval, dispatch-to-dispatch cycle time, measured gestures per second,
  late / failed / cancelled counts, minimum, maximum, average and median actual interval.
* The fast trigger path: coordinate triggers are compiled once into small in-memory macros and
  target coordinates are pre-resolved into a map, so a press does no storage access, no parsing and
  no activity start; it only posts one message to the macro thread.
* Emergency stop invalidates the execution id, bumps the executor generation, clears the queue and
  ends the active spin wait.

**Test**

1. Give a trigger a target, set its behaviour to *Repeated taps at target*, count 200,
   interval 2 ms, and save.
2. Open a notepad or drawing app and press the trigger.
3. `adb logcat -s MacroExecutionEngine` prints the report: requested interval 2 ms next to the
   measured minimum, maximum, average and median interval and the measured gestures per second.
   The measured values will be larger than 2 ms, which is the honest result on Android.
4. Press *Emergency Stop All* in the app or *Stop macros* in the notification during a long run.
   Tapping stops immediately and the report shows the stop reason.

**Expected result** — a working queue that runs tap, long press, double tap and repeated tap
sequences at a requested 2 ms interval and reports the real measured timing.

---

## Stage 6: macro manager and macro editor

**Delivered**

* `MacroValidator`: one validator used by the editor, by the manager list and later by import.
  It rejects negative delays, intervals below 2 ms, gesture durations below 1 ms, invalid or
  missing targets, missing macros, circular macro calls, nesting deeper than five levels and
  excessive counts. A 1 ms interval is reported as invalid, never rewritten.
* `MacroManagerActivity`: create, rename, duplicate, enable or disable, assign to a trigger,
  unassign, test and delete macros, each row showing its validation error count.
* `MacroEditorActivity`: ordered RecyclerView of actions showing number, type, label, target or
  coordinates, delay before, duration, interval, delay after, enabled state and validation
  warnings. Add, edit, delete, duplicate, enable, disable, move up, move down, drag to reorder,
  copy, paste, multi-select, wrap a selection into a repeat block, unwrap a block, undo,
  test one action, test the macro, run from the selected action, stop, and validate before saving.
* `ActionEditorDialog`: one dialog covering all ten action types with the interval presets
  2, 5, 10, 20, 50, 100, 250, 500 and 1000 ms and the Android timing warning next to every
  interval field.
* Macro settings dialog: initial delay, default interval, default tap duration, delay after each
  loop, repeat count, repeat forever with a confirmation, maximum runtime, maximum loop count,
  retry count and interval, stop on failure, timing mode, late action behaviour, trigger mode and
  High Precision Timing with its CPU warning.
* Manual recording: tap your target markers in order inside the editor and the elapsed times
  become the delays. No other application's raw touch input is monitored.

**Test**

1. *Manage Macros* → *New Macro*, name it, then add a tap on marker 1, a wait of 2 ms and a
   repeated tap of 50 taps at 2 ms.
2. Set *Default interval* to `1` in macro settings: it is refused with the minimum of 2 ms.
3. Select two actions, tap *Repeat Block*: they collapse into one block set to two loops.
   Open the block and tap *Unwrap* to get them back.
4. Tap *Validate* with an action that points at a deleted marker: the row shows the error and
   saving is blocked.
5. Assign the macro to a trigger from the manager, then press that trigger on the overlay.

**Expected result** — macros can be built, validated, reordered, tested and assigned entirely
from the UI, and an invalid macro cannot be saved.

---

## Stage 7: execution control

**Delivered**

* Trigger modes wired end to end: run once, fixed repeat, hold to run (release requests an
  immediate stop), toggle, start / pause / resume, and infinite repeat with a confirmation.
* `FloatingControllerView`: movable, resizable, lockable, collapsible, opacity adjustable panel
  with Start, Pause / Resume, Stop, the current macro name, action number, loop number, elapsed
  time and status, plus the edit controls (edit mode, add trigger, add target, show or hide all
  targets, lock or unlock all, save current layout, coordinate capture, stop all macros, close).
* `CoordinateCaptureView`: temporary full-screen capture overlay with add, undo last, clear,
  preview sequence and finish. Its own text states that a touch it consumes is not passed to the
  application underneath.
* Notification controls: *Stop macros*, *Pause* / *Resume* and *Stop overlays*.
* Optional automatic stopping when the screen turns off or the device is locked, and an optional
  boot receiver that only starts the overlays when the user asked for it and the overlay
  permission is still granted.
* Main screen settings: Performance Mode, Show Touch Feedback, High Precision Timing with its CPU
  warning, floating controller, start after reboot, stop on screen off, stop on lock, keep history.

**Test**

1. Set a trigger to *Hold to run* with a repeated-tap macro. Hold it: taps continue.
   Release it: tapping stops immediately.
2. Set another trigger to *Toggle*. One press starts, the next press stops.
3. Set a third to *Start, pause and resume*: press to start, press to pause (the notification
   action changes to *Resume*), press again to continue.
4. Pull down the notification during a run and use *Pause*, then *Stop macros*.
5. Turn the screen off during a run with *Stop macros when the screen turns off* on: the run stops.
6. Drag the controller by its header, resize it with the corner handle, collapse it, lock it and
   change its opacity. Restart the service: it comes back the same way.

**Expected result** — every trigger mode behaves as described, and a run can always be paused or
stopped from the app, the controller or the notification.

---

## Stage 8: timing reports

**Delivered**

* Both timing modes. Completion-based is the default: dispatch, wait for the callback, wait the
  interval, dispatch again. Scheduled-start follows planned monotonic start times and applies the
  chosen late policy: wait and mark late, skip the late action, stop the macro, or continue at the
  next available time.
* `TimingReportActivity`: the last report in full (requested interval next to the measured minimum,
  average, median and maximum interval, average difference, trigger-to-dispatch latency, requested
  versus actual duration, completed, failed, cancelled and late counts, measured gestures per
  second) plus the execution history list and JSON and CSV export.
* Built-in interval test that runs 60 taps at each of 2, 5, 10, 20, 50 and 100 ms and prints the
  measured result for each, so the 2 ms case is answered with a measurement rather than a claim.
* History entries are stored only when history is enabled and contain nothing but timing and
  counters.

**Test**

1. Create at least one target marker, start the floating controls, then open
   *Timing Report And History* → *Run Timing Test*.
2. The screen fills in one line per requested interval, for example
   `requested 2 ms -> min 6.8, avg 9.4, median 9.1, max 22.0, 96.3 gestures/s`.
   The exact numbers depend on the device; the point is that they are measured.
3. Export JSON and CSV through the system file picker and check the files.
4. Set a macro to *Scheduled start* with *Skip late action*, give it a 2 ms interval, and watch the
   late count rise in the report while the run keeps its planned schedule.

**Expected result** — honest, complete timing information for every run, with no claim that a
requested 2 ms interval was physically achieved.

---

## Stage 9: advanced actions

**Delivered**

* Swipe with separate start and end markers, double tap, and multi-point tap dispatched as one
  `GestureDescription`. A refused simultaneous gesture is reported as a failure and is never turned
  into separate taps behind the user's back.
* Repeat blocks execute on the engine's frame stack in all five modes: fixed loops, for a duration,
  until stopped, while the trigger is held and until the trigger is pressed again, each with a
  delay before and after every loop and its own maximum runtime.
* Run another macro pushes the called macro onto the stack. A macro calling itself, a circular
  reference or nesting deeper than five levels is refused with a clear message.
* Android global actions (back, home, recent apps, notifications, quick settings) are labelled as
  global actions, not coordinate taps.
* Performance Mode may pack the taps of one repeated-tap action into a single gesture with planned
  stroke offsets. It only does this where intent cannot change (same point, same duration, same
  interval, interval at most 20 ms), each batch is recorded as a batch, and a device that refuses
  the batch is reported before the action continues one gesture per tap.

**Test**

1. Build a macro with a swipe between marker 1 and marker 2, a double tap at 2 ms and a
   multi-point tap on three markers. Test each action with the *Test This Action* button.
2. Select three actions and wrap them in a repeat block set to *Repeat until stopped*.
   Run it and stop it with the notification action.
3. Create macro B, then add *Run another macro* → B inside macro A. Add *Run another macro* → A
   inside B: saving is refused because it is circular.
4. Add a *Back* global action and confirm it is labelled as an Android global action.

**Expected result** — all ten action types run correctly, nesting is safe, and simultaneous
gestures either happen or are reported as failed.

---

## Stage 10: profiles, import and export

**Delivered**

* `ProfileRepository`: create, rename, duplicate, delete, activate, export one profile as JSON,
  export the whole configuration as JSON, import a profile, import a configuration.
* `ProfileManagerActivity`: profile list with trigger, target and macro counts, the active profile
  marked, activation and the per-profile actions.
* Import validation runs before anything is activated and reports every problem it found:
  negative delays, intervals below 2 ms, gesture durations below 1 ms, invalid or out-of-range
  coordinates, invalid opacity or size, missing target ids, missing macro ids, circular macro
  calls, unsupported nesting depth, excessive repeat counts and duplicate ids.
  An interval below 2 ms is reported as invalid rather than being changed.
* Main screen *Import Configuration* and *Export Configuration* through the system file picker.
  The exported configuration deliberately leaves the execution history out.
* Single macros can be exported and imported from the macro manager. A macro is only imported when
  the markers and macros it refers to already exist in the active profile, so an imported tap can
  never end up without a coordinate.

**Test**

1. *Manage Profiles* → *New Profile*, add triggers and targets, then export it.
2. Edit the exported file and set a `intervalMs` to `1`. Import it: the import is rejected and the
   dialog names the field and the 2 ms minimum.
3. Restore the file and import it again: it appears in the list and can be activated.
   Overlays switch to the imported layout immediately.
4. *Export Configuration*, delete a profile, then *Import Configuration* to get it back.

**Expected result** — layouts, targets, macros and settings move between devices as JSON, and no
invalid configuration can be activated.
