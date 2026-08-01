# Stage 1 — Working Base Application

## Folder structure

```text
FastFloatingMacroClicker/
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
├── gradlew
├── gradlew.bat
├── local.properties                 # local SDK path (not committed)
├── gradle/wrapper/
│   ├── gradle-wrapper.jar
│   └── gradle-wrapper.properties
└── app/
    ├── build.gradle.kts
    ├── proguard-rules.pro
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/com/example/fastfloatingmacro/
        │   ├── FastFloatingMacroApp.kt
        │   ├── MainActivity.kt
        │   ├── BootCompletedReceiver.kt
        │   ├── accessibility/
        │   │   ├── ClickAccessibilityService.kt
        │   │   ├── GestureDispatcher.kt
        │   │   └── AccessibilityUtils.kt
        │   ├── overlay/
        │   │   ├── FloatingOverlayService.kt
        │   │   └── OverlayManager.kt
        │   ├── macro/
        │   │   └── MacroConstants.kt
        │   ├── repository/
        │   │   └── AppSettingsRepository.kt
        │   └── utility/
        │       ├── PermissionUtils.kt
        │       ├── CoordinateUtils.kt
        │       ├── JsonUtils.kt
        │       └── TimeUtils.kt
        └── res/
            ├── layout/activity_main.xml
            ├── xml/accessibility_service_config.xml
            ├── values/{strings,colors,themes,dimens}.xml
            ├── drawable/{ic_notification,ic_launcher_foreground}.xml
            └── mipmap-*/ic_launcher*.png
```

## What Stage 1 includes

- Native Kotlin Android app (`minSdk 26`, `targetSdk/compileSdk 35`)
- Main screen with permission and service status
- Overlay settings launcher
- Accessibility settings launcher
- Notification permission request (Android 13+)
- Foreground service with persistent notification
- Start / Stop Floating Controls
- Emergency Stop All action (wired; macro engine arrives later)
- Performance Mode and Show Touch Feedback switches (persisted via DataStore)
- Placeholder non-touchable overlay chip proving WindowManager overlays work
- AccessibilityService skeleton with gesture dispatcher helpers

## Build instructions

```bash
cd FastFloatingMacroClicker
# Ensure Android SDK is installed and local.properties contains:
# sdk.dir=/path/to/Android/Sdk
./gradlew assembleDebug
```

APK output:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## Installation instructions

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Or open the project in Android Studio and use **Run**.

## Test instructions

1. Launch **Fast Floating Macro Clicker**.
2. Confirm permission rows show Denied/Granted correctly.
3. Tap **Open Overlay Settings** → enable “Display over other apps”.
4. Tap **Open Accessibility Settings** → enable the app’s accessibility service.
5. On Android 13+, tap **Request Notification Permission** and allow it.
6. Tap **Start Floating Controls**.
7. Confirm:
   - Foreground service status becomes **Running**
   - Persistent notification appears
   - Small “FFMC” chip appears near the top-right (non-blocking)
8. Tap **Stop Floating Controls** → service stops, notification and chip disappear.
9. Tap **Emergency Stop All** while running → toast confirms request.

## Expected results

- Project compiles without errors.
- APK installs and launches.
- Overlay / Accessibility / Notification statuses update when returning from Settings.
- Floating controls require overlay + accessibility before start.
- Persistent notification remains while controls are active.

## Common errors and fixes

| Error | Fix |
| --- | --- |
| `SDK location not found` | Create `local.properties` with `sdk.dir=...` |
| Overlay start fails silently | Grant SYSTEM_ALERT_WINDOW in Overlay Settings |
| Accessibility always Denied | Enable the exact service entry for this app |
| Notification missing on API 33+ | Grant POST_NOTIFICATIONS |
| `FOREGROUND_SERVICE_SPECIAL_USE` install issue | App already declares special-use FGS subtype in manifest |

## Stage boundaries

Stage 1 intentionally does **not** include movable triggers, target markers, or macro execution. Those begin in Stage 2+.
