package com.example.fastfloatingmacro.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.example.fastfloatingmacro.model.TriggerConfig
import com.example.fastfloatingmacro.model.TriggerShape
import com.example.fastfloatingmacro.utility.TimeUtils
import kotlin.math.abs
import kotlin.math.hypot

class FloatingTriggerView(
    context: Context,
    initialConfig: TriggerConfig
) : View(context) {

    interface Listener {
        fun onTap(triggerId: String, motionEventTimeNanos: Long)
        fun onLongPress(triggerId: String)
        fun onHoldStart(triggerId: String, motionEventTimeNanos: Long)
        fun onHoldEnd(triggerId: String)
        fun onDragEnd(triggerId: String, rawX: Int, rawY: Int)
        fun onSelected(triggerId: String)
    }

    var config: TriggerConfig = initialConfig
        set(value) {
            field = value
            alpha = value.opacity
            invalidate()
        }

    var editMode: Boolean = false
    var listener: Listener? = null

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var dragging = false
    private var holdStarted = false
    private var downNanos = 0L
    private var pressedVisual = false

    private val longPressRunnable = Runnable {
        if (!dragging) {
            if (editMode) {
                listener?.onLongPress(config.id)
            } else if (isHoldMode()) {
                holdStarted = true
                listener?.onHoldStart(config.id, downNanos)
            } else {
                listener?.onLongPress(config.id)
            }
        }
    }

    fun applyVisualPress(pressed: Boolean) {
        pressedVisual = pressed
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawX = event.rawX
                lastRawY = event.rawY
                dragging = false
                holdStarted = false
                downNanos = TimeUtils.monoNanos()
                if (!config.locked || editMode) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (config.visualPressFeedback) {
                    applyVisualPress(true)
                }
                postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!dragging && hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                    dragging = true
                    removeCallbacks(longPressRunnable)
                }
                if (dragging && editMode && !config.locked) {
                    val paramsDx = (event.rawX - lastRawX).toInt()
                    val paramsDy = (event.rawY - lastRawY).toInt()
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    (tag as? OverlayWindowHandle)?.updatePositionByDelta(paramsDx, paramsDy)
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPressRunnable)
                applyVisualPress(false)
                if (editMode) {
                    if (dragging && !config.locked) {
                        val handle = tag as? OverlayWindowHandle
                        listener?.onDragEnd(
                            config.id,
                            handle?.params?.x ?: event.rawX.toInt(),
                            handle?.params?.y ?: event.rawY.toInt()
                        )
                    } else if (!dragging) {
                        listener?.onSelected(config.id)
                    }
                } else {
                    if (holdStarted) {
                        listener?.onHoldEnd(config.id)
                    } else if (!dragging && abs(event.rawX - downRawX) <= touchSlop &&
                        abs(event.rawY - downRawY) <= touchSlop
                    ) {
                        listener?.onTap(config.id, downNanos)
                    }
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPressRunnable)
                applyVisualPress(false)
                if (holdStarted) {
                    listener?.onHoldEnd(config.id)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        fillPaint.color = (config.backgroundColor.toInt() and 0x00FFFFFF) or
            (((alpha * 255).toInt().coerceIn(0, 255)) shl 24)
        if (pressedVisual) {
            fillPaint.alpha = (fillPaint.alpha * 0.7f).toInt()
        }
        textPaint.color = config.textColor.toInt()
        textPaint.textSize = height * 0.38f
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        when (config.shape) {
            TriggerShape.CIRCLE -> {
                canvas.drawOval(rect, fillPaint)
            }
            TriggerShape.SQUARE -> {
                canvas.drawRect(rect, fillPaint)
            }
            TriggerShape.ROUNDED_SQUARE -> {
                val radius = width * 0.22f
                canvas.drawRoundRect(rect, radius, radius, fillPaint)
            }
        }
        val textY = height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(config.label, width / 2f, textY, textPaint)
    }

    private fun isHoldMode(): Boolean {
        return config.triggerMode == com.example.fastfloatingmacro.model.MacroTriggerMode.HOLD_TO_RUN
    }
}
