package com.example.fastfloatingmacro.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.view.LayoutInflater
import android.view.MotionEvent
import android.widget.FrameLayout
import com.example.fastfloatingmacro.R
import com.example.fastfloatingmacro.databinding.ViewCoordinateCaptureBinding

/**
 * Full screen overlay used only while the user is capturing coordinates.
 *
 * This overlay does receive the touch, which is exactly why it can read the coordinate. A touch
 * that this overlay consumes is not delivered to the application underneath, and the on screen
 * text says so. Capture mode is temporary and is removed as soon as the user finishes.
 */
class CoordinateCaptureView(context: Context) : FrameLayout(context) {

    interface Listener {
        fun onCoordinateCaptured(x: Float, y: Float)
        fun onUndoLastCapture()
        fun onClearCaptures()
        fun onPreviewCaptures()
        fun onFinishCapture()
    }

    private val binding = ViewCoordinateCaptureBinding.inflate(
        LayoutInflater.from(context),
        this,
        true
    )

    var listener: Listener? = null

    init {
        binding.buttonUndo.setOnClickListener { listener?.onUndoLastCapture() }
        binding.buttonClear.setOnClickListener { listener?.onClearCaptures() }
        binding.buttonPreview.setOnClickListener { listener?.onPreviewCaptures() }
        binding.buttonFinish.setOnClickListener { listener?.onFinishCapture() }
        setCapturedCount(0)
    }

    fun setCapturedCount(count: Int) {
        binding.textCaptureCount.text = context.getString(R.string.capture_count, count)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            listener?.onCoordinateCaptured(event.rawX, event.rawY)
            return true
        }
        return super.onTouchEvent(event)
    }
}
