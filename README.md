# Fast Floating Macro Clicker

Native Android application with movable floating trigger buttons. Each trigger either taps a saved
screen coordinate or runs a macro. Gestures are dispatched through an AccessibilityService, so no
root and no ADB are needed during normal use.

* Native Android, Kotlin, XML layouts with standard Android Views, one application module.
* `minSdk 26`, `compileSdk 37`, `targetSdk 37`, AGP 9.3.1, Gradle 9.6.1, Kotlin 2.4.10.
* AccessibilityService for gestures, WindowManager for overlays, a `specialUse` foreground service
  to keep the overlays and the macro queue alive.
* Coroutines only for storage and ordinary background work. All macro execution runs on one
  dedicated `HandlerThread`.
* DataStore with kotlinx.serialization for configuration. StateFlow and SharedFlow for execution
  state. No Compose, no WebView, no dependency-injection framework, no Room.

## Honest timing statement

> Android is not a real-time operating system. A requested 2 ms interval will be attempted, but the
> actual interval may be longer depending on gesture completion, system load, device performance and
> Android accessibility processing.

That warning is shown next to every interval field in the app. The app accepts 2 ms exactly as
entered and never silently changes it:

```kotlin
object MacroConstants {
    const val MINIMUM_MACRO_INTERVAL_MS = 2L
    const val DEFAULT_MACRO_INTERVAL_MS = 2L
    const val MINIMUM_TAP_DURATION_MS = 1L
}
```

A value below 2 ms is reported as invalid, in the editors and on import, rather than being rewritten.
Every run stores both the requested interval and the measured interval, taken from
`SystemClock.elapsedRealtimeNanos()`. *Timing Report And History* shows the requested value next to
the measured minimum, average, median and maximum interval, the trigger-to-dispatch latency and the
measured gestures per second, and it can run the built-in test at 2, 5, 10, 20, 50 and 100 ms.

## Project structure

```text
FastFloatingMacroClicker/
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
├── gradle/
│   ├── libs.versions.toml
│   └── wrapper/{gradle-wrapper.jar,gradle-wrapper.properties}
├── gradlew, gradlew.bat
├── docs/STAGES.md                                  build stages and per-stage test steps
└── app/
    ├── build.gradle.kts
    ├── proguard-rules.pro
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── java/com/example/fastfloatingmacro/
        │   │   ├── MainActivity.kt
        │   │   ├── FastFloatingMacroApp.kt
        │   │   ├── BootReceiver.kt
        │   │   ├── accessibility/
        │   │   │   ├── ClickAccessibilityService.kt
        │   │   │   ├── GestureDispatcher.kt
        │   │   │   └── AccessibilityUtils.kt
        │   │   ├── overlay/
        │   │   │   ├── FloatingOverlayService.kt
        │   │   │   ├── FloatingTriggerView.kt
        │   │   │   ├── TargetMarkerView.kt
        │   │   │   ├── FloatingControllerView.kt
        │   │   │   ├── CoordinateCaptureView.kt
        │   │   │   └── OverlayManager.kt
        │   │   ├── macro/
        │   │   │   ├── MacroExecutionEngine.kt
        │   │   │   ├── MacroActionExecutor.kt
        │   │   │   ├── MacroValidator.kt
        │   │   │   ├── MacroTimingController.kt
        │   │   │   ├── MacroExecutionState.kt
        │   │   │   ├── MacroTimingStatistics.kt
        │   │   │   └── MacroConstants.kt
        │   │   ├── model/
        │   │   │   ├── TriggerConfig.kt
        │   │   │   ├── TargetConfig.kt
        │   │   │   ├── MacroConfig.kt
        │   │   │   ├── MacroAction.kt
        │   │   │   ├── ProfileConfig.kt
        │   │   │   ├── AppConfig.kt
        │   │   │   └── ExecutionHistoryEntry.kt
        │   │   ├── repository/
        │   │   │   ├── ConfigRepository.kt
        │   │   │   └── ProfileRepository.kt
        │   │   ├── ui/
        │   │   │   ├── TriggerManagerActivity.kt
        │   │   │   ├── TriggerEditorActivity.kt
        │   │   │   ├── TargetEditorActivity.kt
        │   │   │   ├── MacroManagerActivity.kt
        │   │   │   ├── MacroEditorActivity.kt
        │   │   │   ├── ProfileManagerActivity.kt
        │   │   │   ├── TimingReportActivity.kt
        │   │   │   ├── ActionEditorDialog.kt
        │   │   │   ├── ActionFormatter.kt
        │   │   │   ├── TriggerListAdapter.kt
        │   │   │   ├── MacroListAdapter.kt
        │   │   │   ├── MacroActionListAdapter.kt
        │   │   │   ├── ProfileListAdapter.kt
        │   │   │   └── HistoryListAdapter.kt
        │   │   └── utility/
        │   │       ├── CoordinateUtils.kt
        │   │       ├── PermissionUtils.kt
        │   │       ├── JsonUtils.kt
        │   │       ├── TimeUtils.kt
        │   │       └── Palette.kt
        │   └── res/
        │       ├── layout/            activity_main, activity_list_screen, activity_trigger_editor,
        │       │                      activity_target_editor, activity_macro_editor,
        │       │                      activity_timing_report, dialog_action_editor,
        │       │                      dialog_macro_settings, item_trigger, item_macro,
        │       │                      item_macro_action, item_profile, item_history,
        │       │                      view_floating_controller, view_coordinate_capture
        │       ├── values/            strings, colors, styles, themes, arrays
        │       ├── drawable/          ic_launcher_foreground, ic_notification
        │       ├── mipmap-anydpi-v26/ ic_launcher, ic_launcher_round
        │       └── xml/               accessibility_service_config.xml
        └── test/java/com/example/fastfloatingmacro/
            ├── ConfigSerializationTest.kt
            ├── MacroValidatorTest.kt
            └── TimingStatisticsTest.kt
```

## Build

Android Studio: *File → Open* the repository root and press Run. The project uses the Gradle
wrapper, so no local Gradle installation is needed.

Command line:

```bash
# JDK 17 or newer and an Android SDK with platform 37 and build-tools 37 are required.
echo "sdk.dir=$ANDROID_HOME" > local.properties

./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease        # app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest      # 17 JVM unit tests
./gradlew lintDebug              # no lint errors
```

The release build is signed with the local debug key so that the APK installs directly. Replace the
`signingConfig` in `app/build.gradle.kts` with your own keystore before distributing it.

## Install

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Then, on the device:

1. Open **Fast Floating Macro Clicker**.
2. *Open Overlay Settings* → allow **Display over other apps**.
3. *Open Accessibility Settings* → **Fast Floating Macro Clicker** → turn it on.
   Android does not allow an app to enable its own accessibility service, so this step is manual.
4. On Android 13 and newer, *Request Notification Permission* → allow.
5. *Start Floating Controls*. A persistent notification appears and stays visible for as long as
   the floating automation is active.

## First macro in one minute

1. *Add Trigger* → a numbered round button appears.
2. *Add Target For Next Trigger* → marker `1` appears at the centre of the screen.
3. Turn **Edit mode** on, drag the marker onto the spot you want tapped, drag the button somewhere
   comfortable, then turn edit mode off.
4. Tap the button: one tap is dispatched at the marker centre.
5. For a fast burst, open *Manage Triggers* → edit the trigger → behaviour
   *Repeated taps at target*, count `200`, interval `2` ms → *Save*.
6. Open *Timing Report And History* after the run to see what actually happened.

## Test instructions and expected results

`docs/STAGES.md` contains the per-stage test steps. The short version:

| What to test | How | Expected result |
| --- | --- | --- |
| Permission status | Toggle each permission in Android settings and return | Each row switches between green and red |
| Foreground service | *Start* / *Stop Floating Controls* | Status row shows `Running` / `Stopped`, notification appears and disappears |
| Tap versus drag | Tap a trigger in normal mode, drag it in edit mode | Tap dispatches, drag moves and saves the position once, on release |
| Locked trigger | *Lock All*, then drag | The trigger does not move |
| Marker centre | Move marker 1 over a button in another app, press trigger 1 | That button is pressed |
| Rotation | Rotate the device | Triggers and markers return to the same relative position |
| 2 ms rejection | Enter `1` in any interval field | The value is refused with the 2 ms minimum, not rewritten |
| Macro editor | Add, reorder, duplicate, disable, wrap in a repeat block, undo | The list follows every operation, invalid macros cannot be saved |
| Hold to run | Hold a hold-to-run trigger, then release | Taps run while held and stop on release |
| Toggle | Press twice | First press starts, second press stops |
| Pause and resume | Use the trigger, the controller or the notification | State becomes `PAUSED` then `RUNNING` again |
| Emergency stop | *Emergency Stop All*, notification *Stop macros*, controller *Stop All* | Everything stops at once, state becomes `CANCELLED`, overlays stay |
| Timing | *Run Timing Test* | One measured line per requested interval, larger than the request |
| Import validation | Import a profile whose interval is `1` | Import is rejected and the dialog names the problem |
| Macro export | *Manage Macros* → *More* → *Export Macro*, then *Import Macro* | The macro round trips, and an import that refers to missing markers is rejected |
| Unit tests | `./gradlew testDebugUnitTest` | 17 tests pass |

## How the fast trigger path works

1. The accessibility service keeps a process-wide reference to itself, so the dispatcher is
   reachable without a lookup.
2. `ConfigRepository` keeps the active configuration in memory in a `StateFlow`. Nothing reads
   DataStore during execution.
3. Coordinate triggers are compiled once into small in-memory macros and target coordinates are
   pre-resolved into a map whenever the configuration changes.
4. `ACTION_DOWN` on a floating trigger only posts one message to the macro thread. No activity is
   started, no service is created, nothing is parsed.
5. Performance Mode skips vibration, press feedback and per-action UI updates, and may pack the taps
   of one repeated-tap action into a single `GestureDescription`.
6. The monotonic press time travels with the command, so the report can state the real
   trigger-to-dispatch latency.

Emergency stopping is never disabled, not even in Performance Mode.

## Common errors and fixes

| Symptom | Cause | Fix |
| --- | --- | --- |
| `SDK location not found` | `local.properties` missing | `echo "sdk.dir=$ANDROID_HOME" > local.properties` |
| `Failed to apply plugin 'org.jetbrains.kotlin.android' ... not compatible with AGP's 9.0 new DSL` | AGP 9 ships built-in Kotlin | Do not apply `kotlin-android`; this project already relies on built-in Kotlin |
| `compileSdk 37` unavailable | Platform not installed | `sdkmanager "platforms;android-37.0" "build-tools;37.0.0"` |
| Nothing is tapped when a trigger is pressed | Accessibility service off, or Android switched it off after an update | Re-enable it in Android settings; the main screen row shows the real state |
| Trigger presses do nothing after a long idle period | Battery optimisation killed the service | Exclude the app from battery optimisation, then *Start Floating Controls* again |
| Overlays disappear | The overlay permission was revoked | The service stops itself; grant the permission and start again |
| Taps land in the wrong place after rotation | The target was saved on a different screen size | Rotate once with the floating controls running: positions are recalculated from the normalized coordinates, or fix them in the target editor |
| Measured interval is far larger than 2 ms | Android gesture completion, system load and accessibility processing | Expected. Try High Precision Timing and Performance Mode, and read the measured numbers instead of assuming the requested value |
| Multi-point tap reports a failure | The device refused that many simultaneous strokes | Reduce the number of targets; the app deliberately does not convert the failure into separate taps |
| A macro cannot be saved | Validation found errors | The dialog lists them; every message names the field and the accepted range |
| `Import rejected` | The file contains invalid values | The dialog lists each problem; intervals below 2 ms are invalid by design |

## Safety and privacy

* No root, and no ADB during normal operation.
* The accessibility service declares only gesture dispatch. It never reads window content, and the
  service description says so.
* A persistent notification is visible whenever the floating automation is active. There is no
  hidden background automation.
* The execution history stores timing and counters only. No screenshots, no text from other
  applications, no passwords and no other screen content are ever recorded.
* The coordinate capture overlay states that it receives the touch itself, so it does not claim
  touch pass-through while recording coordinates.
* There is nothing here for defeating CAPTCHAs, capturing PINs or passwords, automating security or
  permission screens, or bypassing another application's protections.
