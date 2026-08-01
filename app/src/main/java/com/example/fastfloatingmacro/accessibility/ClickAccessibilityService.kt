package com.example.fastfloatingmacro.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The only component that is allowed to touch the screen.
 *
 * The service keeps a process wide reference to itself so that a floating trigger press can
 * reach the gesture dispatcher without any lookup, storage access or parsing.
 */
class ClickAccessibilityService : AccessibilityService() {

    val gestureDispatcher: GestureDispatcher by lazy {
        GestureDispatcher { if (connectedState.value) this else null }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        connectedState.value = true
        Log.i(TAG, "Accessibility service connected")
        listeners.forEach { it.onAccessibilityServiceConnected(this) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // No window content is inspected. Gestures are the only capability this app uses.
    }

    override fun onInterrupt() {
        Log.i(TAG, "Accessibility service interrupted")
        notifyDisconnected()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        notifyDisconnected()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        notifyDisconnected()
        super.onDestroy()
    }

    private fun notifyDisconnected() {
        if (instance === this) {
            instance = null
        }
        if (connectedState.value) {
            connectedState.value = false
            Log.i(TAG, "Accessibility service disconnected")
            listeners.forEach { it.onAccessibilityServiceDisconnected() }
        }
    }

    interface Listener {
        fun onAccessibilityServiceConnected(service: ClickAccessibilityService) {}
        fun onAccessibilityServiceDisconnected() {}
    }

    companion object {
        private const val TAG = "ClickA11yService"

        @Volatile
        var instance: ClickAccessibilityService? = null
            private set

        private val connectedState = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = connectedState

        private val listeners = CopyOnWriteArrayList<Listener>()

        val isConnected: Boolean get() = connectedState.value

        fun dispatcher(): GestureDispatcher? = instance?.gestureDispatcher

        fun addListener(listener: Listener) {
            listeners.addIfAbsent(listener)
            instance?.let { listener.onAccessibilityServiceConnected(it) }
        }

        fun removeListener(listener: Listener) {
            listeners.remove(listener)
        }
    }
}
