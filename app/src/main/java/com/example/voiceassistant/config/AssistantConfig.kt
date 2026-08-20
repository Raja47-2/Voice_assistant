package com.example.voiceassistant.config

import com.example.voiceassistant.repository.AssistantRepository

class AssistantConfig(private val repository: AssistantRepository) {

    suspend fun systemInstruction(): String {
        val name = repository.getAssistantName()
        val persona = repository.getAssistantPersona()
        val base = "You are $name, a premium, fast Android voice assistant. " +
            "Keep your response brief, conversational, and direct (max 2 sentences) because it will be read aloud."
        return if (persona.isBlank()) base else "$base\nAssistant persona: $persona"
    }
}