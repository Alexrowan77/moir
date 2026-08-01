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
