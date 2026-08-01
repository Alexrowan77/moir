package com.example.fastfloatingmacro.ui

import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.fastfloatingmacro.FastFloatingMacroApp
import com.example.fastfloatingmacro.utility.TimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ExecutionReportActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Execution Report"
        val scroll = ScrollView(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        val text = TextView(this)
        container.addView(text)
        scroll.addView(container)
        setContentView(scroll)

        lifecycleScope.launch {
            val report = FastFloatingMacroApp.instance.macroExecutionEngine?.lastReport
            val history = withContext(Dispatchers.IO) {
                FastFloatingMacroApp.instance.historyRepository.list().take(10)
            }
            text.text = buildString {
                appendLine("Android is not a real-time OS. Values below are measured.")
                appendLine()
                if (report == null) {
                    appendLine("No in-memory report yet. Run a macro with floating controls active.")
                } else {
                    appendLine("Macro: ${report.macroName}")
                    appendLine("Stop reason: ${report.stopReason}")
                    appendLine("Requested duration: ${TimeUtils.formatMs(report.requestedDurationMs)}")
                    appendLine("Actual duration: ${TimeUtils.formatMs(report.actualDurationMs)}")
                    appendLine(
                        "Trigger-to-dispatch: ${
                            report.triggerToDispatchLatencyMs?.let { TimeUtils.formatMs(it) } ?: "n/a"
                        }"
                    )
                    appendLine("Completed: ${report.completedActionCount}")
                    appendLine("Failed: ${report.failedActionCount}")
                    appendLine("Cancelled: ${report.cancelledActionCount}")
                    appendLine("Late: ${report.lateActionCount}")
                    appendLine(
                        "Actual interval min/avg/max: ${report.minActualIntervalMs} / ${report.averageActualIntervalMs} / ${report.maxActualIntervalMs}"
                    )
                    appendLine("Median actual interval: ${report.medianActualIntervalMs}")
                }
                appendLine()
                appendLine("Recent history:")
                history.forEach {
                    appendLine(
                        "- ${it.macroName}: actual=${"%.1f".format(it.actualDurationMs)}ms requested=${"%.1f".format(it.requestedDurationMs)}ms (${it.stopReason})"
                    )
                }
            }
        }
    }
}
