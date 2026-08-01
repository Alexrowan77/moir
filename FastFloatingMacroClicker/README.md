# Fast Floating Macro Clicker

Native Android (Kotlin + XML Views) floating macro clicker.

- **Package:** `com.example.fastfloatingmacro`
- **minSdk:** 26
- **compileSdk / targetSdk:** 35
- **No root / no Compose / single app module**

## Important timing note

Android is not a real-time operating system. A requested **2 ms** interval is accepted and attempted, but the app measures and displays the **actual** interval. It never silently rewrites 2 ms to a larger value.

Constants:

```kotlin
object MacroConstants {
    const val MINIMUM_MACRO_INTERVAL_MS = 2L
    const val DEFAULT_MACRO_INTERVAL_MS = 2L
    const val MINIMUM_TAP_DURATION_MS = 1L
}
```

## Build

```bash
cd FastFloatingMacroClicker
# local.properties must contain: sdk.dir=/path/to/Android/Sdk
./gradlew assembleDebug
```

APK:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## Install

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Quick test

1. Grant Overlay permission.
2. Enable Accessibility service for this app.
3. Grant Notification permission (Android 13+).
4. Tap **Start Floating Controls**.
5. Confirm persistent notification + floating STOP button + default trigger/target.
6. Enable Edit Mode from the floating Edit Controller → drag trigger/target → release to save.
7. Create a macro in **Manage Macros** (default interval 2 ms) → assign it in **Manage Triggers**.
8. Tap the floating trigger and open **Execution Report** (menu) for requested vs actual timing.

## Architecture highlights

- `WindowManager` overlays (one small window per trigger/marker)
- `AccessibilityService` + `GestureDescription` for taps/swipes
- Foreground service keeps overlays alive with a persistent notification
- In-memory active profile maps for the fast trigger path (no DataStore reads on press)
- Dedicated `HandlerThread` macro execution queue
- DataStore + Kotlin Serialization for persistence
- Emergency stop from app, floating STOP, controller, and notification

See `docs/` for staged build notes.
