package com.example.voiceassistant

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.view.LayoutInflater
import android.view.View
import android.widget.Button

class AssistantSession(context: Context) : VoiceInteractionSession(context) {
    override fun onCreateContentView(): View {
        return LayoutInflater.from(context).inflate(R.layout.session_layout, null)
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        window?.findViewById<Button>(R.id.openAssistantActivityButton)?.setOnClickListener {
            val intent = Intent(context, AssistantActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            context.startActivity(intent)
        }
    }
}
