package com.example.fastfloatingmacro.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.SeekBar
import com.example.fastfloatingmacro.R
import com.example.fastfloatingmacro.databinding.ViewFloatingControllerBinding
import com.example.fastfloatingmacro.macro.MacroExecutionState
import com.example.fastfloatingmacro.macro.MacroExecutionStatus
import com.example.fastfloatingmacro.utility.TimeUtils
import kotlin.math.hypot

/**
 * Small floating panel that combines the macro controls and the layout edit controls.
 * It is movable, resizable, lockable, collapsible and its opacity can be changed.
 */
class FloatingControllerView(context: Context) : FrameLayout(context) {

    interface Listener {
        fun onControllerMoved(x: Int, y: Int)
        fun onControllerMoveFinished(x: Int, y: Int)
        fun onControllerResized(width: Int, height: Int)
        fun onControllerResizeFinished(width: Int, height: Int)
        fun onControllerLockChanged(locked: Boolean)
        fun onControllerCollapsedChanged(collapsed: Boolean)
        fun onControllerOpacityChanged(opacity: Float)
        fun onControllerClosed()
        fun onEditModeChanged(enabled: Boolean)
        fun onAddTrigger()
        fun onAddTarget()
        fun onShowAllTargets()
        fun onHideAllTargets()
        fun onLockAll()
        fun onUnlockAll()
        fun onSaveLayout()
        fun onStartCaptureMode()
        fun onStartMacro()
        fun onTogglePause()
        fun onStopMacro()
        fun onStopAllMacros()
    }

    private val binding = ViewFloatingControllerBinding.inflate(
        LayoutInflater.from(context),
        this,
        true
    )

    var listener: Listener? = null

    var windowX: Int = 0
    var windowY: Int = 0
    var windowWidth: Int = 0
    var windowHeight: Int = 0

    var locked: Boolean = false
        private set

    var collapsed: Boolean = false
        private set

    private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop

    init {
        binding.buttonLock.setOnClickListener {
            setLocked(!locked)
            listener?.onControllerLockChanged(locked)
        }
        binding.buttonCollapse.setOnClickListener {
            setCollapsed(!collapsed)
            listener?.onControllerCollapsedChanged(collapsed)
        }
        binding.buttonClose.setOnClickListener { listener?.onControllerClosed() }
        binding.buttonStart.setOnClickListener { listener?.onStartMacro() }
        binding.buttonPause.setOnClickListener { listener?.onTogglePause() }
        binding.buttonStopMacro.setOnClickListener { listener?.onStopMacro() }
        binding.buttonStopAll.setOnClickListener { listener?.onStopAllMacros() }
        binding.buttonAddTrigger.setOnClickListener { listener?.onAddTrigger() }
        binding.buttonAddTarget.setOnClickListener { listener?.onAddTarget() }
        binding.buttonShowTargets.setOnClickListener { listener?.onShowAllTargets() }
        binding.buttonHideTargets.setOnClickListener { listener?.onHideAllTargets() }
        binding.buttonLockAll.setOnClickListener { listener?.onLockAll() }
        binding.buttonUnlockAll.setOnClickListener { listener?.onUnlockAll() }
        binding.buttonSaveLayout.setOnClickListener { listener?.onSaveLayout() }
        binding.buttonCaptureCoordinate.setOnClickListener { listener?.onStartCaptureMode() }
        binding.switchEditMode.setOnCheckedChangeListener { view, checked ->
            if (view.isPressed) listener?.onEditModeChanged(checked)
        }
        binding.seekOpacity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                binding.labelOpacity.text = context.getString(R.string.field_opacity, progress)
                if (fromUser) listener?.onControllerOpacityChanged(progress / 100f)
            }

            override fun onStartTrackingTouch(bar: SeekBar?) = Unit
            override fun onStopTrackingTouch(bar: SeekBar?) = Unit
        })
        installDragHandler()
        installResizeHandler()
    }

    fun setEditMode(enabled: Boolean) {
        if (binding.switchEditMode.isChecked != enabled) {
            binding.switchEditMode.isChecked = enabled
        }
    }

    fun setLocked(value: Boolean) {
        locked = value
        binding.buttonLock.setText(
            if (value) R.string.controller_locked_symbol else R.string.controller_unlocked_symbol
        )
    }

    fun setCollapsed(value: Boolean) {
        collapsed = value
        binding.bodyGroup.visibility = if (value) View.GONE else View.VISIBLE
        binding.buttonCollapse.setText(
            if (value) R.string.controller_expand_symbol else R.string.controller_collapse_symbol
        )
    }

    fun setOpacityProgress(opacity: Float) {
        val progress = (opacity * 100f).toInt().coerceIn(10, 100)
        if (binding.seekOpacity.progress != progress) binding.seekOpacity.progress = progress
        binding.labelOpacity.text = context.getString(R.string.field_opacity, progress)
        alpha = progress / 100f
    }

    fun bindStatus(status: MacroExecutionStatus) {
        binding.textStatus.text = context.getString(
            R.string.controller_status,
            status.state.name,
            status.macroName.ifBlank { context.getString(R.string.none) },
            status.actionNumber,
            status.actionCount,
            if (status.loopCount == 0) status.loopNumber else status.loopNumber,
            TimeUtils.formatDuration(status.elapsedMs)
        )
        binding.buttonPause.setText(
            if (status.state == MacroExecutionState.PAUSED) {
                R.string.controller_resume
            } else {
                R.string.controller_pause
            }
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun installDragHandler() {
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        binding.headerRow.setOnTouchListener { _, event ->
            if (locked) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = windowX
                    startY = windowY
                    dragging = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && hypot(dx, dy) > touchSlop) dragging = true
                    if (dragging) {
                        listener?.onControllerMoved(startX + dx.toInt(), startY + dy.toInt())
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) listener?.onControllerMoveFinished(windowX, windowY)
                    dragging = false
                    true
                }

                else -> false
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun installResizeHandler() {
        var downRawX = 0f
        var downRawY = 0f
        var startWidth = 0
        var startHeight = 0
        binding.resizeHandle.setOnTouchListener { _, event ->
            if (locked) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startWidth = windowWidth
                    startHeight = windowHeight
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val width = startWidth + (event.rawX - downRawX).toInt()
                    val height = startHeight + (event.rawY - downRawY).toInt()
                    listener?.onControllerResized(width, height)
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    listener?.onControllerResizeFinished(windowWidth, windowHeight)
                    true
                }

                else -> false
            }
        }
    }
}
