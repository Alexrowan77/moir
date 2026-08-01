package com.example.fastfloatingmacro.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.hypot

class FloatingControllerView(
    context: Context,
    private val title: String,
    private val buttons: List<Pair<String, () -> Unit>>
) : LinearLayout(context) {

    interface MoveListener {
        fun onMoveEnd(x: Int, y: Int)
    }

    var moveListener: MoveListener? = null
    var locked: Boolean = false
    var collapsed: Boolean = false
        set(value) {
            field = value
            content.visibility = if (value) GONE else VISIBLE
            collapseButton.text = if (value) "Expand" else "Collapse"
        }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var dragging = false

    private val titleView = TextView(context).apply {
        text = title
        setTextColor(Color.WHITE)
        textSize = 14f
        setPadding(dp(8), dp(6), dp(8), dp(4))
    }
    private val collapseButton = Button(context).apply {
        text = "Collapse"
        textSize = 11f
        setOnClickListener { collapsed = !collapsed }
    }
    private val content = LinearLayout(context).apply {
        orientation = VERTICAL
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(0xCC1B4F72.toInt())
        setPadding(dp(6), dp(6), dp(6), dp(6))
        addView(titleView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(
            collapseButton,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        )
        buttons.forEach { (label, action) ->
            val button = Button(context).apply {
                text = label
                textSize = 11f
                setOnClickListener { action.invoke() }
            }
            content.addView(
                button,
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(2)
                }
            )
        }
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        gravity = Gravity.CENTER_HORIZONTAL
    }

    fun setStatusText(text: String) {
        titleView.text = "$title\n$text"
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (locked) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                downRawY = ev.rawY
                lastRawX = ev.rawX
                lastRawY = ev.rawY
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging &&
                    hypot((ev.rawX - downRawX).toDouble(), (ev.rawY - downRawY).toDouble()) > touchSlop
                ) {
                    dragging = true
                    return true
                }
            }
        }
        return super.onInterceptTouchEvent(ev)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (locked) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (dragging) {
                    val dx = (event.rawX - lastRawX).toInt()
                    val dy = (event.rawY - lastRawY).toInt()
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    (tag as? OverlayWindowHandle)?.updatePositionByDelta(dx, dy)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    val handle = tag as? OverlayWindowHandle
                    moveListener?.onMoveEnd(handle?.params?.x ?: 0, handle?.params?.y ?: 0)
                }
                dragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }
}
