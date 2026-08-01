package com.example.fastfloatingmacro.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.example.fastfloatingmacro.model.TargetConfig
import kotlin.math.hypot

class TargetMarkerView(
    context: Context,
    initialConfig: TargetConfig
) : View(context) {

    interface Listener {
        fun onDragEnd(targetId: String, centerX: Float, centerY: Float)
        fun onSelected(targetId: String)
    }

    var config: TargetConfig = initialConfig
        set(value) {
            field = value
            alpha = value.opacity
            invalidate()
        }

    var editMode: Boolean = false
    var listener: Listener? = null

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        color = 0xFFE74C3C.toInt()
    }
    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = 0xFFE74C3C.toInt()
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF1A1A1A.toInt()
        textAlign = Paint.Align.CENTER
        textSize = 28f
    }
    private val coordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF1A1A1A.toInt()
        textAlign = Paint.Align.CENTER
        textSize = 18f
    }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var dragging = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!editMode || config.locked) {
            return false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawX = event.rawX
                lastRawY = event.rawY
                dragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!dragging && hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                    dragging = true
                }
                if (dragging) {
                    val paramsDx = (event.rawX - lastRawX).toInt()
                    val paramsDy = (event.rawY - lastRawY).toInt()
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    (tag as? OverlayWindowHandle)?.updatePositionByDelta(paramsDx, paramsDy)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val handle = tag as? OverlayWindowHandle
                if (dragging) {
                    val centerX = (handle?.params?.x ?: 0) + width / 2f
                    val centerY = (handle?.params?.y ?: 0) + height / 2f
                    listener?.onDragEnd(config.id, centerX, centerY)
                } else {
                    listener?.onSelected(config.id)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = width * 0.35f
        canvas.drawCircle(cx, cy, radius, ringPaint)
        canvas.drawLine(cx - radius, cy, cx + radius, cy, crossPaint)
        canvas.drawLine(cx, cy - radius, cx, cy + radius, crossPaint)
        canvas.drawText(config.number.toString(), cx, cy - radius - 8f, textPaint)
        canvas.drawText(
            "X:${config.absoluteX.toInt()} Y:${config.absoluteY.toInt()}",
            cx,
            cy + radius + 22f,
            coordPaint
        )
    }
}
