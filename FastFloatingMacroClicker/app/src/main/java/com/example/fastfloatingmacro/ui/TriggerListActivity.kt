package com.example.fastfloatingmacro.ui

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.fastfloatingmacro.FastFloatingMacroApp
import com.example.fastfloatingmacro.databinding.ActivityListBinding
import com.example.fastfloatingmacro.macro.MacroConstants
import com.example.fastfloatingmacro.overlay.FloatingOverlayService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TriggerListActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListBinding
    private lateinit var adapter: SimpleListAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityListBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = "Manage Triggers"
        binding.textHint.text = "Supports at least 20 floating triggers. Max ${MacroConstants.MAX_TRIGGERS}."
        adapter = SimpleListAdapter(
            onPrimary = { item ->
                startActivity(
                    Intent(this, TriggerEditorActivity::class.java)
                        .putExtra(TriggerEditorActivity.EXTRA_TRIGGER_ID, item.id)
                )
            },
            onSecondary = { item ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        FastFloatingMacroApp.instance.configRepository.removeTrigger(item.id)
                    }
                    FloatingOverlayService.instance?.refreshOverlays()
                    refresh()
                }
            }
        )
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
        binding.buttonAdd.setOnClickListener {
            lifecycleScope.launch {
                withContext(Dispatchers.IO) {
                    val repo = FastFloatingMacroApp.instance.configRepository
                    val profile = repo.getActiveProfileOrNull() ?: return@withContext
                    if (profile.triggers.size >= MacroConstants.MAX_TRIGGERS) return@withContext
                    val number = (profile.triggers.maxOfOrNull { it.triggerNumber } ?: 0) + 1
                    val trigger = repo.createDefaultTrigger(number)
                    repo.upsertTrigger(trigger)
                }
                refresh()
            }
        }
        binding.buttonRefresh.setOnClickListener { refresh() }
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
            val items = profile?.triggers.orEmpty().map { trigger ->
                SimpleListItem(
                    id = trigger.id,
                    title = "#${trigger.triggerNumber} ${trigger.name}",
                    subtitle = "Mode=${trigger.triggerMode} target=${trigger.targetId ?: "-"} macro=${trigger.macroId ?: "-"}",
                    primaryLabel = "Edit",
                    secondaryLabel = "Delete"
                )
            }
            adapter.submit(items)
        }
    }
}
