package com.example.fastfloatingmacro.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.example.fastfloatingmacro.model.TriggerConfig
import com.example.fastfloatingmacro.model.TriggerShape
import com.example.fastfloatingmacro.utility.TimeUtils
import kotlin.math.hypot

/**
 * One floating trigger button.
 *
 * A press in normal mode reports immediately on ACTION_DOWN, before any drawing or vibration,
 * because that is the moment the user expects the action to start.
 */
class FloatingTriggerView(context: Context) : View(context) {

    interface Listener {
        /** Normal mode press. [pressNanos] is the monotonic time the touch was received. */
        fun onTriggerPressed(view: FloatingTriggerView, trigger: TriggerConfig, pressNanos: Long)
        fun onTriggerReleased(view: FloatingTriggerView, trigger: TriggerConfig)
        fun onTriggerEditTap(view: FloatingTriggerView, trigger: TriggerConfig)
        fun onTriggerEditLongPress(view: FloatingTriggerView, trigger: TriggerConfig)
        fun onTriggerDragged(view: FloatingTriggerView, trigger: TriggerConfig, x: Int, y: Int)
        fun onTriggerDragFinished(view: FloatingTriggerView, trigger: TriggerConfig, x: Int, y: Int)
    }

    var trigger: TriggerConfig = TriggerConfig()
        private set

    var listener: Listener? = null
    var editMode: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    var performanceMode: Boolean = false
    var showTouchFeedback: Boolean = true
    var editSelected: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val bounds = RectF()

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
    private val handler = Handler(Looper.getMainLooper())

    private var downRawX = 0f
    private var downRawY = 0f
    private var startWindowX = 0
    private var startWindowY = 0
    private var dragging = false
    private var longPressFired = false
    private var pressed = false

    /** Window position of this overlay, kept in sync by [OverlayManager]. */
    var windowX: Int = 0
    var windowY: Int = 0

    private val longPressRunnable = Runnable {
        if (editMode && !dragging) {
            longPressFired = true
            listener?.onTriggerEditLongPress(this, trigger)
        }
    }

    fun bind(config: TriggerConfig) {
        trigger = config
        backgroundPaint.color = config.backgroundColor.toInt()
        borderPaint.color = if (config.locked) Color.WHITE else Color.argb(200, 255, 255, 255)
        textPaint.color = config.textColor.toInt()
        alpha = config.opacity.coerceIn(0.05f, 1f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val inset = borderPaint.strokeWidth
        bounds.set(inset, inset, width - inset, height - inset)
        when (trigger.shape) {
            TriggerShape.CIRCLE -> {
                val radius = minOf(bounds.width(), bounds.height()) / 2f
                canvas.drawCircle(bounds.centerX(), bounds.centerY(), radius, backgroundPaint)
                canvas.drawCircle(bounds.centerX(), bounds.centerY(), radius, borderPaint)
            }

            TriggerShape.SQUARE -> {
                canvas.drawRect(bounds, backgroundPaint)
                canvas.drawRect(bounds, borderPaint)
            }

            TriggerShape.ROUNDED_SQUARE -> {
                val corner = minOf(bounds.width(), bounds.height()) * 0.28f
                canvas.drawRoundRect(bounds, corner, corner, backgroundPaint)
                canvas.drawRoundRect(bounds, corner, corner, borderPaint)
            }
        }

        textPaint.textSize = minOf(width, height) * 0.42f
        val label = trigger.label.ifBlank { trigger.triggerNumber.toString() }
        val textY = bounds.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(label, bounds.centerX(), textY, textPaint)

        if (editMode) {
            editPaint.color = if (editSelected) Color.YELLOW else Color.CYAN
            canvas.drawRect(bounds, editPaint)
            if (trigger.locked) {
                canvas.drawLine(bounds.left, bounds.top, bounds.right, bounds.bottom, editPaint)
            }
        } else if (pressed && feedbackEnabled()) {
            canvas.drawRect(bounds, pressFeedbackPaint)
        }
    }

    private val editPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }

    private val pressFeedbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        color = Color.WHITE
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val pressNanos = TimeUtils.nowNanos()
                downRawX = event.rawX
                downRawY = event.rawY
                startWindowX = windowX
                startWindowY = windowY
                dragging = false
                longPressFired = false
                if (editMode) {
                    handler.postDelayed(longPressRunnable, longPressTimeout)
                } else {
                    pressed = true
                    listener?.onTriggerPressed(this, trigger, pressNanos)
                    if (feedbackEnabled()) invalidate()
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val deltaX = event.rawX - downRawX
                val deltaY = event.rawY - downRawY
                if (!dragging && canDrag() && hypot(deltaX, deltaY) > touchSlop) {
                    dragging = true
                    handler.removeCallbacks(longPressRunnable)
                }
                if (dragging) {
                    listener?.onTriggerDragged(
                        this,
                        trigger,
                        startWindowX + deltaX.toInt(),
                        startWindowY + deltaY.toInt()
                    )
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(longPressRunnable)
                val wasDragging = dragging
                dragging = false
                if (editMode) {
                    when {
                        wasDragging -> listener?.onTriggerDragFinished(this, trigger, windowX, windowY)
                        longPressFired -> Unit
                        else -> listener?.onTriggerEditTap(this, trigger)
                    }
                } else {
                    pressed = false
                    listener?.onTriggerReleased(this, trigger)
                    if (feedbackEnabled()) invalidate()
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPressRunnable)
                if (dragging) {
                    dragging = false
                    listener?.onTriggerDragFinished(this, trigger, windowX, windowY)
                } else if (!editMode) {
                    pressed = false
                    listener?.onTriggerReleased(this, trigger)
                    invalidate()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun canDrag(): Boolean = editMode && !trigger.locked

    private fun feedbackEnabled(): Boolean =
        trigger.visualPressFeedback && showTouchFeedback && !performanceMode

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(longPressRunnable)
        super.onDetachedFromWindow()
    }
}
