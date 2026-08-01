package com.example.fastfloatingmacro.accessibility

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

sealed class AccessibilityServiceEvent {
    data object Connected : AccessibilityServiceEvent()
    data object Disconnected : AccessibilityServiceEvent()
    data class GestureDispatched(val nanos: Long) : AccessibilityServiceEvent()
    data class GestureCompleted(val nanos: Long) : AccessibilityServiceEvent()
    data class GestureCancelled(val nanos: Long) : AccessibilityServiceEvent()
    data class GestureFailed(val reason: String) : AccessibilityServiceEvent()
}

class ClickAccessibilityService : AccessibilityService() {

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _events = MutableSharedFlow<AccessibilityServiceEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<AccessibilityServiceEvent> = _events.asSharedFlow()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _connected.value = true
        _events.tryEmit(AccessibilityServiceEvent.Connected)
        Log.i(TAG, "Accessibility service connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally unused: we only dispatch gestures, we do not scrape UI content.
    }

    override fun onInterrupt() {
        Log.w(TAG, "Accessibility service interrupted")
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        _connected.value = false
        _events.tryEmit(AccessibilityServiceEvent.Disconnected)
        if (instance === this) {
            instance = null
        }
        Log.i(TAG, "Accessibility service disconnected")
        return super.onUnbind(intent)
    }

    fun tap(x: Float, y: Float, durationMs: Long, callback: GestureCallback) {
        GestureDispatcher.performTap(this, x, y, durationMs, wrappingCallback(callback))
    }

    fun longPress(x: Float, y: Float, durationMs: Long, callback: GestureCallback) {
        GestureDispatcher.performLongPress(this, x, y, durationMs, wrappingCallback(callback))
    }

    fun swipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long,
        callback: GestureCallback
    ) {
        GestureDispatcher.performSwipe(
            this,
            startX,
            startY,
            endX,
            endY,
            durationMs,
            wrappingCallback(callback)
        )
    }

    private fun wrappingCallback(delegate: GestureCallback): GestureCallback {
        return object : GestureCallback {
            override fun onDispatched(dispatchNanos: Long) {
                _events.tryEmit(AccessibilityServiceEvent.GestureDispatched(dispatchNanos))
                delegate.onDispatched(dispatchNanos)
            }

            override fun onCompleted(completionNanos: Long) {
                _events.tryEmit(AccessibilityServiceEvent.GestureCompleted(completionNanos))
                delegate.onCompleted(completionNanos)
            }

            override fun onCancelled(completionNanos: Long) {
                _events.tryEmit(AccessibilityServiceEvent.GestureCancelled(completionNanos))
                delegate.onCancelled(completionNanos)
            }

            override fun onFailedToDispatch(reason: String) {
                _events.tryEmit(AccessibilityServiceEvent.GestureFailed(reason))
                delegate.onFailedToDispatch(reason)
            }
        }
    }

    companion object {
        private const val TAG = "ClickA11yService"

        @Volatile
        var instance: ClickAccessibilityService? = null
            private set
    }
}
