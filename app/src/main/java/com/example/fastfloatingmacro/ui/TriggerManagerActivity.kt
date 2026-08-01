package com.example.fastfloatingmacro.ui

import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.fastfloatingmacro.R
import com.example.fastfloatingmacro.databinding.ActivityListScreenBinding
import com.example.fastfloatingmacro.repository.ConfigRepository
import kotlinx.coroutines.launch

class TriggerManagerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListScreenBinding
    private val repository by lazy { ConfigRepository.get(this) }

    private val adapter = TriggerListAdapter(
        onEdit = { startActivity(TriggerEditorActivity.intent(this, it.id)) },
        onToggleVisible = { trigger ->
            ConfigRepository.get(this).upsertTrigger(trigger.copy(visible = !trigger.visible))
        },
        onDelete = { trigger -> confirmDelete(trigger.id, trigger.name) }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityListScreenBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = getString(R.string.title_trigger_manager)

        binding.buttonPrimary.setText(R.string.action_add_trigger)
        binding.buttonPrimary.setOnClickListener {
            val created = repository.addNewTrigger()
            if (created == null) {
                Toast.makeText(this, R.string.toast_trigger_limit, Toast.LENGTH_SHORT).show()
            } else {
                startActivity(TriggerEditorActivity.intent(this, created.id))
            }
        }
        binding.textEmpty.setText(R.string.empty_trigger_list)
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter

        lifecycleScope.launch {
            repository.load()
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                repository.config.collect { config ->
                    val profile = config.activeProfile
                    adapter.submit(profile)
                    binding.textEmpty.visibility =
                        if (profile?.triggers.isNullOrEmpty()) View.VISIBLE else View.GONE
                }
            }
        }
    }

    private fun confirmDelete(triggerId: String, name: String) {
        AlertDialog.Builder(this)
            .setTitle(R.string.action_delete)
            .setMessage(getString(R.string.confirm_delete, name))
            .setPositiveButton(R.string.action_delete) { _, _ ->
                repository.deleteTrigger(triggerId)
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }
}
