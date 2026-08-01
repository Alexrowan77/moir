package com.example.fastfloatingmacro.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.example.fastfloatingmacro.model.MarkerStyle
import com.example.fastfloatingmacro.model.TargetConfig
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Numbered marker that shows where a trigger clicks.
 *
 * The click location is always the centre of the marker graphic, which is the centre of the
 * square top area of this view, never the centre of the coordinate label below it.
 */
class TargetMarkerView(context: Context) : View(context) {

    interface Listener {
        fun onMarkerDragged(view: TargetMarkerView, target: TargetConfig, x: Int, y: Int)
        fun onMarkerDragFinished(view: TargetMarkerView, target: TargetConfig, x: Int, y: Int)
        fun onMarkerTap(view: TargetMarkerView, target: TargetConfig)
        fun onMarkerLongPress(view: TargetMarkerView, target: TargetConfig)
    }

    var target: TargetConfig = TargetConfig()
        private set

    var listener: Listener? = null

    var editMode: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    /** Size of the square marker graphic in pixels. The click point is its centre. */
    var markerSizePx: Int = 0

    var windowX: Int = 0
    var windowY: Int = 0

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.WHITE
    }
    private val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = Color.WHITE
        isFakeBoldText = true
    }
    private val coordinatePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        color = Color.WHITE
        setShadowLayer(4f, 0f, 0f, Color.BLACK)
    }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
    private val handler = Handler(Looper.getMainLooper())

    private var downRawX = 0f
    private var downRawY = 0f
    private var startWindowX = 0
    private var startWindowY = 0
    private var dragging = false
    private var longPressFired = false

    private val longPressRunnable = Runnable {
        if (editMode && !dragging) {
            longPressFired = true
            listener?.onMarkerLongPress(this, target)
        }
    }

    fun bind(config: TargetConfig) {
        target = config
        fillPaint.color = config.color.toInt()
        alpha = config.opacity.coerceIn(0.05f, 1f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val size = if (markerSizePx > 0) markerSizePx else minOf(width, height)
        val centreX = size / 2f
        val centreY = size / 2f
        val radius = size / 2f - strokePaint.strokeWidth

        when (target.markerStyle) {
            MarkerStyle.NUMBERED_CIRCLE -> {
                canvas.drawCircle(centreX, centreY, radius, fillPaint)
                canvas.drawCircle(centreX, centreY, radius, strokePaint)
                numberPaint.textSize = size * 0.45f
                val baseline = centreY - (numberPaint.descent() + numberPaint.ascent()) / 2f
                canvas.drawText(target.number.toString(), centreX, baseline, numberPaint)
            }

            MarkerStyle.CROSSHAIR -> {
                canvas.drawCircle(centreX, centreY, radius, strokePaint)
                strokePaint.color = fillPaint.color
                canvas.drawLine(centreX - radius, centreY, centreX + radius, centreY, strokePaint)
                canvas.drawLine(centreX, centreY - radius, centreX, centreY + radius, strokePaint)
                strokePaint.color = Color.WHITE
                numberPaint.textSize = size * 0.3f
                canvas.drawText(
                    target.number.toString(),
                    centreX + radius * 0.55f,
                    centreY - radius * 0.35f,
                    numberPaint
                )
            }
        }

        if (target.showCoordinates) {
            coordinatePaint.textSize = size * 0.3f
            val text = "${target.absoluteX.roundToInt()}, ${target.absoluteY.roundToInt()}"
            canvas.drawText(text, 0f, size + coordinatePaint.textSize, coordinatePaint)
        }

        if (editMode && !target.locked) {
            canvas.drawCircle(centreX, centreY, radius + 3f, editPaint)
        }
    }

    private val editPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        color = Color.CYAN
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!editMode || target.locked) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                startWindowX = windowX
                startWindowY = windowY
                dragging = false
                longPressFired = false
                handler.postDelayed(longPressRunnable, longPressTimeout)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val deltaX = event.rawX - downRawX
                val deltaY = event.rawY - downRawY
                if (!dragging && hypot(deltaX, deltaY) > touchSlop) {
                    dragging = true
                    handler.removeCallbacks(longPressRunnable)
                }
                if (dragging) {
                    listener?.onMarkerDragged(
                        this,
                        target,
                        startWindowX + deltaX.toInt(),
                        startWindowY + deltaY.toInt()
                    )
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPressRunnable)
                val wasDragging = dragging
                dragging = false
                when {
                    wasDragging -> listener?.onMarkerDragFinished(this, target, windowX, windowY)
                    longPressFired -> Unit
                    else -> listener?.onMarkerTap(this, target)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(longPressRunnable)
        super.onDetachedFromWindow()
    }
}
