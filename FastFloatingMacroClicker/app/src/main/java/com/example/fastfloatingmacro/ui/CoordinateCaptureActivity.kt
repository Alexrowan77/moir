package com.example.fastfloatingmacro.ui

import android.graphics.Color
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.fastfloatingmacro.FastFloatingMacroApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Manual coordinate capture using a temporary full-screen overlay Activity.
 * Touches are consumed for capture and are not claimed to be passed through.
 */
class CoordinateCaptureActivity : AppCompatActivity() {

    private val captured = mutableListOf<Pair<Float, Float>>()
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0x66000000)
            setPadding(32, 48, 32, 32)
        }
        status = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            text = "Tap to capture coordinates. Captured touches are not passed to the app underneath."
        }
        val captureSurface = View(this).apply {
            setBackgroundColor(0x22FFFFFF)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    captured += event.rawX to event.rawY
                    status.text = "Captured ${captured.size}: " +
                        captured.joinToString { "(${it.first.toInt()},${it.second.toInt()})" }
                    true
                } else {
                    false
                }
            }
        }
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        buttons.addView(Button(this).apply {
            text = "Undo last target"
            setOnClickListener {
                if (captured.isNotEmpty()) {
                    captured.removeAt(captured.lastIndex)
                    status.text = "Captured ${captured.size}"
                }
            }
        })
        buttons.addView(Button(this).apply {
            text = "Clear targets"
            setOnClickListener {
                captured.clear()
                status.text = "Cleared"
            }
        })
        buttons.addView(Button(this).apply {
            text = "Finish and save"
            setOnClickListener { saveAndFinish() }
        })
        root.addView(status)
        root.addView(captureSurface)
        root.addView(buttons)
        setContentView(root)
    }

    private fun saveAndFinish() {
        if (captured.isEmpty()) {
            Toast.makeText(this, "No targets captured", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                val repo = FastFloatingMacroApp.instance.configRepository
                repo.load()
                val startNumber =
                    (repo.getActiveProfileOrNull()?.targets?.maxOfOrNull { it.number } ?: 0) + 1
                captured.forEachIndexed { index, (x, y) ->
                    val target = repo.createDefaultTarget(startNumber + index, x, y)
                    repo.upsertTarget(target)
                }
            }
            Toast.makeText(
                this@CoordinateCaptureActivity,
                "Saved ${captured.size} targets",
                Toast.LENGTH_SHORT
            ).show()
            finish()
        }
    }
}
