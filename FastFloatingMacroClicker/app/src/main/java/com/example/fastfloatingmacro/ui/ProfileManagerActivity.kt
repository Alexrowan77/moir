package com.example.fastfloatingmacro.ui

import android.os.Bundle
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.fastfloatingmacro.FastFloatingMacroApp
import com.example.fastfloatingmacro.databinding.ActivityListBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ProfileManagerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListBinding
    private lateinit var adapter: SimpleListAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityListBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = "Manage Profiles"
        binding.textHint.text = "Profiles store triggers, targets, macros and controller layout."

        adapter = SimpleListAdapter(
            onPrimary = { item ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        FastFloatingMacroApp.instance.profileRepository.activate(item.id)
                    }
                    Toast.makeText(this@ProfileManagerActivity, "Activated ${item.title}", Toast.LENGTH_SHORT).show()
                    refresh()
                }
            },
            onSecondary = { item ->
                AlertDialog.Builder(this)
                    .setTitle("Delete profile?")
                    .setMessage(item.title)
                    .setPositiveButton("Delete") { _, _ ->
                        lifecycleScope.launch {
                            withContext(Dispatchers.IO) {
                                FastFloatingMacroApp.instance.profileRepository.delete(item.id)
                            }
                            refresh()
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        )
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
        binding.buttonAdd.text = "New Profile"
        binding.buttonAdd.setOnClickListener {
            val input = EditText(this)
            input.hint = "Profile name"
            AlertDialog.Builder(this)
                .setTitle("Create profile")
                .setView(input)
                .setPositiveButton("Create") { _, _ ->
                    lifecycleScope.launch {
                        withContext(Dispatchers.IO) {
                            FastFloatingMacroApp.instance.profileRepository.create(
                                input.text.toString().ifBlank { "Profile" }
                            )
                        }
                        refresh()
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
        binding.buttonRefresh.setOnClickListener { refresh() }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        lifecycleScope.launch {
            val profiles = withContext(Dispatchers.IO) {
                FastFloatingMacroApp.instance.profileRepository.list()
            }
            val activeId = FastFloatingMacroApp.instance.configRepository.getActiveProfileOrNull()?.id
            adapter.submit(
                profiles.map {
                    SimpleListItem(
                        id = it.id,
                        title = it.name + if (it.id == activeId) " (active)" else "",
                        subtitle = "triggers=${it.triggers.size} targets=${it.targets.size} macros=${it.macros.size}",
                        primaryLabel = "Activate",
                        secondaryLabel = "Delete"
                    )
                }
            )
        }
    }
}
