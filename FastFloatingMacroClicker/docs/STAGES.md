# Staged delivery notes

## Stage 1 — Base APK

Main screen, permission status, overlay + accessibility settings launchers, foreground service start/stop, emergency stop hook, accessibility service skeleton.  
Docs: `STAGE1.md`  
Verified: `./gradlew assembleDebug` succeeds.

## Stage 2 — Floating trigger

`FloatingTriggerView` with tap/drag threshold, lock/unlock, edit mode, position save on drag end.

## Stage 3 — Target marker + tap

`TargetMarkerView` with numbered crosshair, coordinate display, normalized/absolute storage, trigger taps marker centre via AccessibilityService.

## Stage 4 — Multiple triggers

OverlayManager supports many independent trigger/target windows (max 64), trigger list/editor UI, edit controller (add/show/hide/lock).

## Stage 5 — Basic macro engine

`MacroExecutionEngine` on a dedicated HandlerThread. Actions: Tap, Wait, Repeated Tap, Long Press. Modes: run once, fixed repeat, stop. Default interval 2 ms.

## Stage 6 — Macro editor

RecyclerView action list with add/reorder/enable/delete/validate/save, interval presets including 2 ms, assignment from trigger editor.

## Stage 7 — Execution control

Hold-to-run, toggle, pause/resume, infinite-repeat confirmation, emergency stop from app/controller/notification/floating STOP, screen-off stop.

## Stage 8 — Timing reports

Monotonic `elapsedRealtimeNanos` metrics, trigger-to-dispatch latency, requested vs actual intervals, Performance Mode, Execution Report screen + history store.

## Stage 9 — Advanced actions

Double tap, swipe, multi-point tap, global actions, run-another-macro with nesting/cycle validation, repeat blocks.

## Stage 10 — Profiles + import/export

Profile create/activate/delete, full config JSON import/export, history JSON/CSV export helpers, validation rejects intervals below 2 ms without rewriting them.
