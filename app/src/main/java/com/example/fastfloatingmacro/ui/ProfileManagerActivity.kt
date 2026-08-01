package com.example.fastfloatingmacro.ui

import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.fastfloatingmacro.R
import com.example.fastfloatingmacro.databinding.ActivityListScreenBinding
import com.example.fastfloatingmacro.model.ProfileConfig
import com.example.fastfloatingmacro.repository.ConfigRepository
import com.example.fastfloatingmacro.repository.ProfileRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ProfileManagerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListScreenBinding
    private val config by lazy { ConfigRepository.get(this) }
    private val profiles by lazy { ProfileRepository.get(this) }

    private var exportingProfileId: String? = null

    private val adapter = ProfileListAdapter(
        onActivate = { profile -> profiles.activate(profile.id) },
        onMore = { profile -> showMore(profile) }
    )

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { readProfile(it) } }

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let { writeProfile(it) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityListScreenBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = getString(R.string.title_profile_manager)

        binding.buttonPrimary.setText(R.string.action_new_profile)
        binding.buttonPrimary.setOnClickListener { promptName() }
        binding.buttonSecondary.visibility = View.VISIBLE
        binding.buttonSecondary.setText(R.string.action_import_profile)
        binding.buttonSecondary.setOnClickListener {
            importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }
        binding.textEmpty.setText(R.string.empty_profile_list)
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter

        lifecycleScope.launch {
            config.load()
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                config.config.collect { app ->
                    adapter.submit(app.profiles, app.activeProfile?.id)
                    binding.textEmpty.visibility =
                        if (app.profiles.isEmpty()) View.VISIBLE else View.GONE
                }
            }
        }
    }

    private fun promptName() {
        val input = EditText(this).apply { setText(getString(R.string.default_profile_name)) }
        AlertDialog.Builder(this)
            .setTitle(R.string.action_new_profile)
            .setView(input)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_save) { _, _ ->
                val name = input.text.toString().ifBlank { getString(R.string.default_profile_name) }
                profiles.create(name)
            }
            .show()
    }

    private fun showMore(profile: ProfileConfig) {
        val options = arrayOf(
            getString(R.string.action_rename),
            getString(R.string.action_duplicate),
            getString(R.string.action_export_profile),
            getString(R.string.action_delete)
        )
        AlertDialog.Builder(this)
            .setTitle(profile.name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> rename(profile)
                    1 -> profiles.duplicate(profile.id)
                    2 -> {
                        exportingProfileId = profile.id
                        exportLauncher.launch(profile.name.replace(' ', '_') + ".json")
                    }

                    3 -> confirmDelete(profile)
                }
            }
            .show()
    }

    private fun rename(profile: ProfileConfig) {
        val input = EditText(this).apply { setText(profile.name) }
        AlertDialog.Builder(this)
            .setTitle(R.string.action_rename)
            .setView(input)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_save) { _, _ ->
                profiles.rename(profile.id, input.text.toString().ifBlank { profile.name })
            }
            .show()
    }

    private fun confirmDelete(profile: ProfileConfig) {
        AlertDialog.Builder(this)
            .setTitle(R.string.action_delete)
            .setMessage(getString(R.string.confirm_delete, profile.name))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_delete) { _, _ -> profiles.delete(profile.id) }
            .show()
    }

    private fun writeProfile(uri: Uri) {
        val profileId = exportingProfileId ?: return
        val json = profiles.exportProfile(profileId) ?: return
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openOutputStream(uri)?.use { it.write(json.encodeToByteArray()) }
                        ?: error("Cannot open the selected file")
                }.isSuccess
            }
            toast(getString(if (ok) R.string.toast_exported else R.string.toast_export_failed))
        }
    }

    private fun readProfile(uri: Uri) {
        lifecycleScope.launch {
            val json = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
                }.getOrNull()
            }
            if (json == null) {
                toast(getString(R.string.toast_import_read_failed))
                return@launch
            }
            when (val result = profiles.importProfile(json)) {
                is ProfileRepository.ImportResult.Success ->
                    toast(getString(R.string.toast_imported, result.profileNames.joinToString()))

                is ProfileRepository.ImportResult.Invalid -> AlertDialog.Builder(this@ProfileManagerActivity)
                    .setTitle(R.string.title_import_rejected)
                    .setMessage(result.problems.joinToString("\n"))
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}
