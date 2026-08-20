package com.example.voiceassistant

import android.content.Intent
import android.os.Build
import android.service.voice.VoiceInteractionService
import android.util.Log

class VoiceAssistantService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
        Log.i("VoiceAssistantService", "Assistant service ready. Starting WakeWordService.")
        val intent = Intent(this, WakeWordService::class.java).apply {
            action = WakeWordService.ACTION_START
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        } catch (e: Exception) {
            Log.e("VoiceAssistantService", "Failed to start WakeWordService: ${e.message}")
        }
    }
}
