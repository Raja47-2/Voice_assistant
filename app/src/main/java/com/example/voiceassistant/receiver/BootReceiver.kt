package com.example.voiceassistant.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.voiceassistant.WakeWordService
import com.example.voiceassistant.repository.AssistantRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    private val TAG = "BootReceiver"

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            Log.i(TAG, "Device booted. Checking if background voice listener service should start...")
            
            val repository = AssistantRepository(context.applicationContext)
            val scope = CoroutineScope(Dispatchers.IO)
            
            scope.launch {
                val startOnBoot = repository.isStartOnBootEnabled()
                if (startOnBoot) {
                    Log.i(TAG, "Start on boot is active. Launching WakeWordService.")
                    val serviceIntent = Intent(context, WakeWordService::class.java)
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            context.startForegroundService(serviceIntent)
                        } else {
                            context.startService(serviceIntent)
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to launch service on boot: ${e.message}")
                    }
                } else {
                    Log.d(TAG, "Start on boot is disabled.")
                }
            }
        }
    }
}
