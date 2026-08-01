package com.example.fastfloatingmacro.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.fastfloatingmacro.FastFloatingMacroApp
import com.example.fastfloatingmacro.databinding.ActivityListBinding
import com.example.fastfloatingmacro.macro.MacroConstants
import com.example.fastfloatingmacro.macro.MacroRunRequest
import com.example.fastfloatingmacro.model.MacroConfig
import com.example.fastfloatingmacro.model.MacroTriggerMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class MacroManagerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListBinding
    private lateinit var adapter: SimpleListAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityListBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = "Manage Macros"
        binding.textHint.text =
            "Default/min interval ${MacroConstants.DEFAULT_MACRO_INTERVAL_MS} ms. Android does not guarantee exact timing."

        adapter = SimpleListAdapter(
            onPrimary = { item ->
                startActivity(
                    Intent(this, MacroEditorActivity::class.java)
                        .putExtra(MacroEditorActivity.EXTRA_MACRO_ID, item.id)
                )
            },
            onSecondary = { item ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        FastFloatingMacroApp.instance.configRepository.removeMacro(item.id)
                    }
                    refresh()
                }
            }
        )
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter

        binding.buttonAdd.text = "New Macro"
        binding.buttonAdd.setOnClickListener {
            lifecycleScope.launch {
                val now = System.currentTimeMillis()
                val macro = MacroConfig(
                    id = UUID.randomUUID().toString(),
                    name = "Macro ${(FastFloatingMacroApp.instance.configRepository.getActiveProfileOrNull()?.macros?.size ?: 0) + 1}",
                    createdAt = now,
                    updatedAt = now,
                    maximumRuntimeMs = 300_000L
                )
                withContext(Dispatchers.IO) {
                    FastFloatingMacroApp.instance.configRepository.upsertMacro(macro)
                }
                startActivity(
                    Intent(this@MacroManagerActivity, MacroEditorActivity::class.java)
                        .putExtra(MacroEditorActivity.EXTRA_MACRO_ID, macro.id)
                )
            }
        }
        binding.buttonRefresh.setOnClickListener { refresh() }

        binding.root.setOnLongClickListener {
            // Long-press background: test first macro if engine available
            val engine = FastFloatingMacroApp.instance.macroExecutionEngine
            val macro = FastFloatingMacroApp.instance.configRepository.macrosById.values.firstOrNull()
            if (engine != null && macro != null) {
                engine.start(
                    MacroRunRequest(
                        macro = macro,
                        triggerId = null,
                        motionEventNanos = null,
                        mode = MacroTriggerMode.RUN_ONCE
                    )
                )
                Toast.makeText(this, "Testing macro ${macro.name}", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Start floating controls to test macros", Toast.LENGTH_SHORT).show()
            }
            true
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        lifecycleScope.launch {
            val profile = withContext(Dispatchers.IO) {
                FastFloatingMacroApp.instance.configRepository.load()
                FastFloatingMacroApp.instance.configRepository.getActiveProfileOrNull()
            }
            adapter.submit(
                profile?.macros.orEmpty().map { macro ->
                    SimpleListItem(
                        id = macro.id,
                        title = macro.name,
                        subtitle = "actions=${macro.actions.size} interval=${macro.defaultIntervalMs}ms enabled=${macro.enabled}",
                        primaryLabel = "Edit",
                        secondaryLabel = "Delete"
                    )
                }
            )
        }
    }
}
