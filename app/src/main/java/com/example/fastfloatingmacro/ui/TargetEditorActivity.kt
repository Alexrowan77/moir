package com.example.fastfloatingmacro.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.fastfloatingmacro.R
import com.example.fastfloatingmacro.databinding.ActivityTargetEditorBinding
import com.example.fastfloatingmacro.model.MarkerStyle
import com.example.fastfloatingmacro.model.TargetConfig
import com.example.fastfloatingmacro.repository.ConfigRepository
import com.example.fastfloatingmacro.utility.CoordinateUtils
import com.example.fastfloatingmacro.utility.Palette
import java.util.Locale

class TargetEditorActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTargetEditorBinding
    private val repository by lazy { ConfigRepository.get(this) }
    private lateinit var targetId: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTargetEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = getString(R.string.title_target_editor)

        targetId = intent.getStringExtra(EXTRA_TARGET_ID).orEmpty()
        val target = repository.activeProfile()?.target(targetId)
        if (target == null) {
            finish()
            return
        }
        binding.seekOpacity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                binding.labelOpacity.text = getString(R.string.field_opacity, progress)
            }

            override fun onStartTrackingTouch(bar: SeekBar?) = Unit
            override fun onStopTrackingTouch(bar: SeekBar?) = Unit
        })
        binding.buttonSave.setOnClickListener { save() }
        binding.buttonDelete.setOnClickListener {
            repository.deleteTarget(targetId)
            Toast.makeText(this, R.string.toast_deleted, Toast.LENGTH_SHORT).show()
            finish()
        }
        bind(target)
    }

    private fun bind(target: TargetConfig) {
        binding.inputName.setText(target.name)
        binding.inputNumber.setText(target.number.toString())
        binding.inputX.setText(String.format(Locale.US, "%.1f", target.absoluteX))
        binding.inputY.setText(String.format(Locale.US, "%.1f", target.absoluteY))
        binding.inputSize.setText(target.markerSizeDp.toString())
        binding.seekOpacity.progress = (target.opacity * 100f).toInt().coerceIn(5, 100)
        binding.labelOpacity.text = getString(R.string.field_opacity, binding.seekOpacity.progress)
        binding.spinnerStyle.setSelection(target.markerStyle.ordinal)
        binding.spinnerColour.setSelection(Palette.indexOf(target.color))
        binding.switchLocked.isChecked = target.locked
        binding.switchVisible.isChecked = target.visible
        binding.switchShowCoordinates.isChecked = target.showCoordinates
        binding.textNormalized.text = getString(
            R.string.marker_normalized_summary,
            target.normalizedX,
            target.normalizedY,
            target.savedScreenWidth,
            target.savedScreenHeight
        )
    }

    private fun save() {
        val current = repository.activeProfile()?.target(targetId) ?: return
        val number = binding.inputNumber.text.toString().toIntOrNull()
        val x = binding.inputX.text.toString().toFloatOrNull()
        val y = binding.inputY.text.toString().toFloatOrNull()
        val size = binding.inputSize.text.toString().toIntOrNull()
        if (number == null || x == null || y == null || size == null) {
            Toast.makeText(this, R.string.toast_invalid_number, Toast.LENGTH_SHORT).show()
            return
        }
        val metrics = CoordinateUtils.screenMetrics(this)
        val clampedX = CoordinateUtils.clamp(x, 0f, metrics.widthPx.toFloat())
        val clampedY = CoordinateUtils.clamp(y, 0f, metrics.heightPx.toFloat())
        repository.upsertTarget(
            current.copy(
                name = binding.inputName.text.toString().ifBlank { current.name },
                number = number.coerceAtLeast(1),
                absoluteX = clampedX,
                absoluteY = clampedY,
                normalizedX = CoordinateUtils.normalize(clampedX, metrics.widthPx),
                normalizedY = CoordinateUtils.normalize(clampedY, metrics.heightPx),
                savedScreenWidth = metrics.widthPx,
                savedScreenHeight = metrics.heightPx,
                savedOrientation = metrics.orientation,
                markerSizeDp = size.coerceIn(16, 200),
                opacity = binding.seekOpacity.progress / 100f,
                markerStyle = MarkerStyle.entries[binding.spinnerStyle.selectedItemPosition],
                color = Palette.colorAt(binding.spinnerColour.selectedItemPosition),
                locked = binding.switchLocked.isChecked,
                visible = binding.switchVisible.isChecked,
                showCoordinates = binding.switchShowCoordinates.isChecked
            )
        )
        Toast.makeText(this, R.string.toast_saved, Toast.LENGTH_SHORT).show()
        finish()
    }

    companion object {
        private const val EXTRA_TARGET_ID = "target_id"

        fun intent(context: Context, targetId: String): Intent =
            Intent(context, TargetEditorActivity::class.java)
                .putExtra(EXTRA_TARGET_ID, targetId)
    }
}
