package com.example.fastfloatingmacro.repository

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.fastfloatingmacro.macro.MacroTimingStatistics
import com.example.fastfloatingmacro.utility.JsonUtils
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

private val Context.historyDataStore by preferencesDataStore(name = "execution_history")

@Serializable
data class ExecutionHistoryEntry(
    val macroName: String,
    val startEpochMs: Long,
    val endEpochMs: Long,
    val stopReason: String,
    val requestedDurationMs: Double,
    val actualDurationMs: Double,
    val triggerToDispatchLatencyMs: Double?,
    val completedActionCount: Int,
    val failedActionCount: Int,
    val cancelledActionCount: Int,
    val averageIntervalDifferenceMs: Double?,
    val minActualIntervalMs: Double?,
    val maxActualIntervalMs: Double?
)

class ExecutionHistoryRepository(private val context: Context) {

    private val enabledKey = booleanPreferencesKey("history_enabled")
    private val entriesKey = stringPreferencesKey("history_entries_json")

    val enabled: Flow<Boolean> = context.historyDataStore.data.map { prefs ->
        prefs[enabledKey] ?: true
    }

    suspend fun isEnabled(): Boolean = enabled.first()

    suspend fun setEnabled(value: Boolean) {
        context.historyDataStore.edit { it[enabledKey] = value }
    }

    suspend fun add(stats: MacroTimingStatistics) {
        if (!isEnabled()) return
        val entry = ExecutionHistoryEntry(
            macroName = stats.macroName,
            startEpochMs = System.currentTimeMillis(),
            endEpochMs = System.currentTimeMillis(),
            stopReason = stats.stopReason,
            requestedDurationMs = stats.requestedDurationMs,
            actualDurationMs = stats.actualDurationMs,
            triggerToDispatchLatencyMs = stats.triggerToDispatchLatencyMs,
            completedActionCount = stats.completedActionCount,
            failedActionCount = stats.failedActionCount,
            cancelledActionCount = stats.cancelledActionCount,
            averageIntervalDifferenceMs = stats.averageActualIntervalMs?.let { avg ->
                stats.records.map { it.differenceMs }.average().takeIf { stats.records.isNotEmpty() }
            },
            minActualIntervalMs = stats.minActualIntervalMs,
            maxActualIntervalMs = stats.maxActualIntervalMs
        )
        val current = list().toMutableList()
        current.add(0, entry)
        while (current.size > 200) {
            current.removeAt(current.lastIndex)
        }
        save(current)
    }

    suspend fun list(): List<ExecutionHistoryEntry> {
        val raw = context.historyDataStore.data.first()[entriesKey] ?: return emptyList()
        return runCatching {
            JsonUtils.json.decodeFromString(
                ListSerializer(ExecutionHistoryEntry.serializer()),
                raw
            )
        }.getOrDefault(emptyList())
    }

    suspend fun clear() {
        save(emptyList())
    }

    suspend fun exportJson(): String {
        return JsonUtils.json.encodeToString(
            ListSerializer(ExecutionHistoryEntry.serializer()),
            list()
        )
    }

    suspend fun exportCsv(): String {
        val header = listOf(
            "macroName",
            "startEpochMs",
            "endEpochMs",
            "stopReason",
            "requestedDurationMs",
            "actualDurationMs",
            "triggerToDispatchLatencyMs",
            "completedActionCount",
            "failedActionCount",
            "cancelledActionCount",
            "averageIntervalDifferenceMs",
            "minActualIntervalMs",
            "maxActualIntervalMs"
        ).joinToString(",")
        val rows = list().joinToString("\n") { e ->
            listOf(
                e.macroName,
                e.startEpochMs,
                e.endEpochMs,
                e.stopReason,
                e.requestedDurationMs,
                e.actualDurationMs,
                e.triggerToDispatchLatencyMs,
                e.completedActionCount,
                e.failedActionCount,
                e.cancelledActionCount,
                e.averageIntervalDifferenceMs,
                e.minActualIntervalMs,
                e.maxActualIntervalMs
            ).joinToString(",")
        }
        return header + "\n" + rows
    }

    private suspend fun save(entries: List<ExecutionHistoryEntry>) {
        val raw = JsonUtils.json.encodeToString(
            ListSerializer(ExecutionHistoryEntry.serializer()),
            entries
        )
        context.historyDataStore.edit { it[entriesKey] = raw }
    }
}
