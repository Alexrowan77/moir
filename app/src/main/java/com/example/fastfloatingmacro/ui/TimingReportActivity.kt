package com.example.fastfloatingmacro.ui

import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.fastfloatingmacro.R
import com.example.fastfloatingmacro.databinding.ActivityTimingReportBinding
import com.example.fastfloatingmacro.macro.MacroConstants
import com.example.fastfloatingmacro.macro.StopReason
import com.example.fastfloatingmacro.macro.TimingReport
import com.example.fastfloatingmacro.model.ActionTarget
import com.example.fastfloatingmacro.model.ExecutionHistoryEntry
import com.example.fastfloatingmacro.model.MacroAction
import com.example.fastfloatingmacro.model.MacroConfig
import com.example.fastfloatingmacro.overlay.FloatingOverlayService
import com.example.fastfloatingmacro.repository.ConfigRepository
import com.example.fastfloatingmacro.utility.JsonUtils
import com.example.fastfloatingmacro.utility.TimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import java.util.Locale

/**
 * Shows the measured result of the last execution and runs the interval test at
 * 2, 5, 10, 20, 50 and 100 ms so the real numbers are visible instead of assumed.
 */
class TimingReportActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTimingReportBinding
    private val repository by lazy { ConfigRepository.get(this) }
    private val adapter = HistoryListAdapter()

    private val pendingIntervals = ArrayDeque<Long>()
    private val testLines = ArrayList<String>()
    private var testRunning = false

    private val exportJsonLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let { writeHistory(it, asCsv = false) } }

    private val exportCsvLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri -> uri?.let { writeHistory(it, asCsv = true) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTimingReportBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = getString(R.string.title_timing_report)

        binding.recyclerHistory.layoutManager = LinearLayoutManager(this)
        binding.recyclerHistory.adapter = adapter
        binding.buttonRunTest.setOnClickListener { startTimingTest() }
        binding.buttonStopTest.setOnClickListener {
            testRunning = false
            pendingIntervals.clear()
            FloatingOverlayService.engineReference?.stopAll(StopReason.USER_STOP)
        }
        binding.buttonExportJson.setOnClickListener {
            exportJsonLauncher.launch("execution_history.json")
        }
        binding.buttonExportCsv.setOnClickListener {
            exportCsvLauncher.launch("execution_history.csv")
        }
        binding.buttonClearHistory.setOnClickListener { repository.clearHistory() }

        binding.textLastReport.setText(R.string.no_report_yet)

        lifecycleScope.launch {
            repository.load()
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                repository.config.collect { adapter.submit(it.history) }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                FloatingOverlayService.running.collectLatest { running ->
                    if (!running) return@collectLatest
                    FloatingOverlayService.engineReference?.reports?.collect { report ->
                        onReport(report)
                    }
                }
            }
        }
    }

    private fun onReport(report: TimingReport) {
        binding.textLastReport.text = report.toReadableText()
        if (!testRunning || !report.macroId.startsWith(TEST_MACRO_PREFIX)) return
        testLines += String.format(
            Locale.US,
            "requested %4d ms -> min %.3f, avg %.3f, median %.3f, max %.3f, %.1f gestures/s, " +
                "%d done, %d failed",
            report.requestedIntervalMs,
            report.minimumActualIntervalMs,
            report.averageActualIntervalMs,
            report.medianActualIntervalMs,
            report.maximumActualIntervalMs,
            report.measuredGesturesPerSecond,
            report.completedActions,
            report.failedActions
        )
        binding.textTestResults.text = buildString {
            appendLine(getString(R.string.timing_test_header))
            testLines.forEach { appendLine(it) }
        }
        runNextTest()
    }

    private fun startTimingTest() {
        val engine = FloatingOverlayService.engineReference
        if (engine == null) {
            toast(getString(R.string.toast_start_service_first))
            return
        }
        val target = repository.activeProfile()?.targets?.minByOrNull { it.number }
        if (target == null) {
            toast(getString(R.string.toast_no_targets_for_recording))
            return
        }
        testLines.clear()
        pendingIntervals.clear()
        MacroConstants.TIMING_TEST_INTERVALS_MS.forEach { pendingIntervals.addLast(it) }
        testRunning = true
        binding.textTestResults.setText(R.string.timing_test_running)
        runNextTest()
    }

    private fun runNextTest() {
        val engine = FloatingOverlayService.engineReference ?: return
        val interval = pendingIntervals.removeFirstOrNull()
        if (interval == null) {
            testRunning = false
            return
        }
        val target = repository.activeProfile()?.targets?.minByOrNull { it.number } ?: return
        val macro = MacroConfig(
            id = TEST_MACRO_PREFIX + interval,
            name = getString(R.string.timing_test_macro_name, interval),
            actions = listOf(
                MacroAction.RepeatedTapAction(
                    target = ActionTarget(targetId = target.id),
                    tapCount = TEST_TAP_COUNT,
                    tapDurationMs = MacroConstants.MINIMUM_TAP_DURATION_MS,
                    intervalMs = interval,
                    delayAfterMs = interval,
                    stopOnFailure = false,
                    maximumExecutionTimeMs = MacroConstants.DEFAULT_MAXIMUM_RUNTIME_MS
                )
            ),
            defaultIntervalMs = interval,
            repeatCount = 1
        )
        engine.startMacro(
            macro = macro,
            triggerId = null,
            repeatCount = 1,
            repeatForever = false,
            pressNanos = TimeUtils.nowNanos()
        )
    }

    private fun writeHistory(uri: Uri, asCsv: Boolean) {
        val entries = repository.snapshot.history
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openOutputStream(uri)?.use { stream ->
                        val text = if (asCsv) toCsv(entries) else toJson(entries)
                        stream.write(text.encodeToByteArray())
                    } ?: error("Cannot open the selected file")
                }.isSuccess
            }
            toast(getString(if (ok) R.string.toast_exported else R.string.toast_export_failed))
        }
    }

    private fun toJson(entries: List<ExecutionHistoryEntry>): String =
        JsonUtils.export.encodeToString(
            ListSerializer(ExecutionHistoryEntry.serializer()),
            entries
        )

    private fun toCsv(entries: List<ExecutionHistoryEntry>): String = buildString {
        appendLine(
            "macroName,startTime,endTime,stopReason,requestedIntervalMs,requestedDurationMs," +
                "actualDurationMs,triggerToDispatchMs,completed,failed,cancelled,late," +
                "minIntervalMs,avgIntervalMs,medianIntervalMs,maxIntervalMs,avgDifferenceMs"
        )
        entries.forEach { entry ->
            appendLine(
                listOf(
                    "\"" + entry.macroName.replace("\"", "'") + "\"",
                    TimeUtils.formatWallClock(entry.startWallClockMs),
                    TimeUtils.formatWallClock(entry.endWallClockMs),
                    entry.stopReason,
                    entry.requestedIntervalMs.toString(),
                    format(entry.requestedDurationMs),
                    format(entry.actualDurationMs),
                    format(entry.triggerToDispatchMs),
                    entry.completedActions.toString(),
                    entry.failedActions.toString(),
                    entry.cancelledActions.toString(),
                    entry.lateActions.toString(),
                    format(entry.minimumActualIntervalMs),
                    format(entry.averageActualIntervalMs),
                    format(entry.medianActualIntervalMs),
                    format(entry.maximumActualIntervalMs),
                    format(entry.averageIntervalDifferenceMs)
                ).joinToString(",")
            )
        }
    }

    private fun format(value: Double): String = String.format(Locale.US, "%.3f", value)

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val TEST_MACRO_PREFIX = "timingtest:"
        private const val TEST_TAP_COUNT = 60
    }
}
