package com.example.voiceassistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.voiceassistant.databinding.ActivityMainBinding
import com.example.voiceassistant.ui.SettingsActivity
import com.example.voiceassistant.viewmodel.MainViewModel

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: MainViewModel by viewModels()

    private val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.POST_NOTIFICATIONS
        )
    } else {
        arrayOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_CALL_LOG
        )
    }

    private var pendingWakeServiceStart = false

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val allGranted = results.values.all { it }
        if (allGranted) {
            viewModel.syncContacts() // Sync contacts once read permission is granted
            if (pendingWakeServiceStart) {
                pendingWakeServiceStart = false
                startWakeWordService()
            } else {
                launchAssistant()
            }
        } else {
            Toast.makeText(this, R.string.main_permissions_required, Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupListeners()
        viewModel.applyAppTheme()
        checkPermissionsAndSync()
    }

    private fun setupListeners() {
        binding.launchAssistantButton.setOnClickListener {
            checkPermissionsAndLaunch(startService = false)
        }

        binding.startWakeServiceButton.setOnClickListener {
            checkPermissionsAndLaunch(startService = true)
        }

        binding.stopWakeServiceButton.setOnClickListener {
            stopWakeWordService()
            Toast.makeText(this, R.string.main_wake_service_stopped, Toast.LENGTH_SHORT).show()
        }

        binding.openJarvisSettingsButton.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        binding.openSettingsButton.setOnClickListener {
            startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
        }
    }

    private fun checkPermissionsAndSync() {
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            viewModel.syncContacts()
        } else {
            requestPermissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun checkPermissionsAndLaunch(startService: Boolean) {
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (missing.isEmpty()) {
            if (startService) {
                startWakeWordService()
            } else {
                launchAssistant()
            }
        } else {
            pendingWakeServiceStart = startService
            requestPermissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun launchAssistant() {
        val intent = Intent(this, AssistantActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        startActivity(intent)
    }

    private fun startWakeWordService() {
        val intent = Intent(this, WakeWordService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(this, intent)
            } else {
                startService(intent)
            }
            Toast.makeText(this, R.string.main_wake_service_started, Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.main_wake_service_failed, e.message), Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopWakeWordService() {
        val intent = Intent(this, WakeWordService::class.java)
        stopService(intent)
    }
}
