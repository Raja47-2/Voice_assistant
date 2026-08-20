package com.example.voiceassistant.ui

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.widget.EditText
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.voiceassistant.R
import com.example.voiceassistant.databinding.ActivitySettingsBinding
import com.example.voiceassistant.util.ApiKeyCipher
import com.example.voiceassistant.viewmodel.MainViewModel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private val viewModel: MainViewModel by viewModels()
    private var currentWakeWord = "jarvis"
    private var currentAssistantName = "Jarvis"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.settingsToolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.settingsToolbar.setNavigationOnClickListener {
            onBackPressed()
        }

        setupSettingsObservers()
        setupListeners()
    }

    private fun setupSettingsObservers() {
        lifecycleScope.launch {
            viewModel.allSettings.collectLatest { settings ->
                // Apply setting updates to UI
                val wakeWord = settings.find { it.key == "wake_word" }?.value ?: "jarvis"
                currentWakeWord = wakeWord
                binding.tvWakeWordSummary.text = getString(R.string.settings_wake_word_summary, wakeWord)

                val assistantName = settings.find { it.key == "assistant_name" }?.value ?: "Jarvis"
                currentAssistantName = assistantName
                binding.tvAssistantNameSummary.text = getString(R.string.settings_assistant_name_summary, assistantName)

                val voiceFeedback = settings.find { it.key == "voice_feedback" }?.value ?: "true"
                binding.switchVoiceFeedback.isChecked = voiceFeedback.toBoolean()

                val startOnBoot = settings.find { it.key == "start_on_boot" }?.value ?: "false"
                binding.switchStartOnBoot.isChecked = startOnBoot.toBoolean()

                val autoCall = settings.find { it.key == "auto_call" }?.value ?: "true"
                binding.switchAutoCall.isChecked = autoCall.toBoolean()

                val appTheme = settings.find { it.key == "app_theme" }?.value ?: "system"
                when (appTheme) {
                    "light" -> binding.rbThemeLight.isChecked = true
                    "dark" -> binding.rbThemeDark.isChecked = true
                    else -> binding.rbThemeSystem.isChecked = true
                }

                val aiMode = settings.find { it.key == "ai_mode" }?.value ?: "auto"
                when (aiMode) {
                    "offline" -> binding.rbOffline.isChecked = true
                    "online" -> binding.rbOnline.isChecked = true
                    else -> binding.rbAuto.isChecked = true
                }

                val aiProvider = settings.find { it.key == "ai_provider" }?.value ?: "gemini"
                if (aiProvider == "openai") {
                    binding.rbProviderOpenAi.isChecked = true
                } else {
                    binding.rbProviderGemini.isChecked = true
                }

                val aiBaseUrl = settings.find { it.key == "ai_base_url" }?.value
                    ?: if (aiProvider == "openai") "https://api.openai.com/v1/" else "https://generativelanguage.googleapis.com/v1beta/"
                if (binding.etApiBaseUrl.text.isNullOrEmpty()) {
                    binding.etApiBaseUrl.setText(aiBaseUrl)
                }

                val aiApiKey = settings.find { it.key == "ai_api_key" }?.value ?: ""
                if (binding.etApiKey.text.isNullOrEmpty()) {
                    binding.etApiKey.setText(ApiKeyCipher.decrypt(aiApiKey) ?: aiApiKey)
                }

                val aiModel = settings.find { it.key == "ai_model" }?.value
                    ?: if (aiProvider == "openai") "gpt-3.5-turbo" else "gemini-1.5-flash"
                if (binding.etApiModel.text.isNullOrEmpty()) {
                    binding.etApiModel.setText(aiModel)
                }
            }
        }
    }

    private fun setupListeners() {
        // Change Wake Word Dialog
        binding.btnChangeWakeWord.setOnClickListener {
            showWakeWordDialog()
        }

        // Change Assistant Name Dialog
        binding.btnChangeAssistantName.setOnClickListener {
            showAssistantNameDialog()
        }

        // Switches
        binding.switchVoiceFeedback.setOnCheckedChangeListener { _, isChecked ->
            viewModel.saveSetting("voice_feedback", isChecked.toString())
        }

        binding.switchStartOnBoot.setOnCheckedChangeListener { _, isChecked ->
            viewModel.saveSetting("start_on_boot", isChecked.toString())
        }

        binding.switchAutoCall.setOnCheckedChangeListener { _, isChecked ->
            viewModel.saveSetting("auto_call", isChecked.toString())
        }

        // Theme Selector
        binding.rgTheme.setOnCheckedChangeListener { _, checkedId ->
            val theme = when (checkedId) {
                R.id.rbThemeLight -> "light"
                R.id.rbThemeDark -> "dark"
                else -> "system"
            }
            viewModel.saveSetting("app_theme", theme)
            viewModel.applyAppTheme()
            recreate()
        }

        // Radio Group
        binding.rgAiMode.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.rbOffline -> "offline"
                R.id.rbOnline -> "online"
                else -> "auto"
            }
            viewModel.saveSetting("ai_mode", mode)
        }

        // AI Provider Select
        binding.rgAiProvider.setOnCheckedChangeListener { _, checkedId ->
            val provider = if (checkedId == R.id.rbProviderOpenAi) "openai" else "gemini"
            viewModel.saveSetting("ai_provider", provider)
            val defaultUrl = if (provider == "openai") {
                "https://api.openai.com/v1/"
            } else {
                "https://generativelanguage.googleapis.com/v1beta/"
            }
            val defaultModel = if (provider == "openai") "gpt-3.5-turbo" else "gemini-1.5-flash"
            binding.etApiBaseUrl.setText(defaultUrl)
            binding.etApiModel.setText(defaultModel)
        }

        // Save Button for API
        binding.btnSaveApiSettings.setOnClickListener {
            val url = binding.etApiBaseUrl.text.toString().trim()
            val key = binding.etApiKey.text.toString().trim()
            val model = binding.etApiModel.text.toString().trim()

            if (url.isEmpty()) {
                Toast.makeText(this, R.string.settings_api_url_empty, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            viewModel.saveSetting("ai_base_url", url)
            viewModel.saveSetting("ai_api_key", key)
            viewModel.saveSetting("ai_model", model)
            Toast.makeText(this, R.string.settings_api_saved, Toast.LENGTH_SHORT).show()
        }

        // Action Buttons
        binding.btnDefaultAssistant.setOnClickListener {
            startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
        }

        binding.btnIgnoreBattery.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                try {
                    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                        data = Uri.parse("package:$packageName")
                    }
                    startActivity(intent)
                } catch (e: Exception) {
                    Toast.makeText(this, R.string.settings_battery_error, Toast.LENGTH_LONG).show()
                }
            }
        }

        binding.btnRequestOverlay.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                if (!Settings.canDrawOverlays(this)) {
                    val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                        data = Uri.parse("package:$packageName")
                    }
                    startActivity(intent)
                } else {
                    Toast.makeText(this, R.string.settings_overlay_granted, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun showWakeWordDialog() {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_edit_setting, null)
        val editText = dialogView.findViewById<EditText>(R.id.dialogEditText)

        // Pre-fill with current wake word
        editText.setText(currentWakeWord)

        AlertDialog.Builder(this)
            .setView(dialogView)
            .setPositiveButton(R.string.dialog_save) { dialog, _ ->
                val newWord = editText.text.toString().trim().lowercase()
                if (newWord.isNotEmpty()) {
                    viewModel.saveSetting("wake_word", newWord)
                    Toast.makeText(this, getString(R.string.settings_wake_word_changed, newWord), Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, R.string.settings_wake_word_empty, Toast.LENGTH_SHORT).show()
                }
                dialog.dismiss()
            }
            .setNegativeButton(R.string.dialog_cancel) { dialog, _ ->
                dialog.cancel()
            }
            .show()
    }

    private fun showAssistantNameDialog() {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_edit_setting, null)
        val editText = dialogView.findViewById<EditText>(R.id.dialogEditText)

        // Pre-fill with current assistant name
        editText.setText(currentAssistantName)

        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_assistant_name_title)
            .setView(dialogView)
            .setPositiveButton(R.string.dialog_save) { dialog, _ ->
                val newName = editText.text.toString().trim().replaceFirstChar { it.uppercase() }
                if (newName.isNotEmpty()) {
                    viewModel.saveSetting("assistant_name", newName)
                    Toast.makeText(this, getString(R.string.settings_assistant_name_changed, newName), Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, R.string.settings_assistant_name_empty, Toast.LENGTH_SHORT).show()
                }
                dialog.dismiss()
            }
            .setNegativeButton(R.string.dialog_cancel) { dialog, _ ->
                dialog.cancel()
            }
            .show()
    }
}
