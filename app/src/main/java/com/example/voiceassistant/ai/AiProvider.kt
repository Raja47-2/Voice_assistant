package com.example.voiceassistant.ai

import kotlinx.coroutines.flow.Flow

sealed class AiEvent {
    data class TextDelta(val delta: String) : AiEvent()
    data class ToolCall(val name: String, val args: Map<String, Any?>) : AiEvent()
    data class Error(val message: String) : AiEvent()
    object Done : AiEvent()
}

data class ChatTurn(val role: String, val text: String)

data class AiConfig(
    val provider: String,
    val apiKey: String,
    val model: String,
    val baseUrl: String
)

interface AiProvider {
    suspend fun streamChat(
        turns: List<ChatTurn>,
        systemInstruction: String,
        tools: List<FunctionDeclaration>
    ): Flow<AiEvent>
}

object AiProviderFactory {
    fun create(config: AiConfig): AiProvider {
        return when (config.provider.lowercase()) {
            "openai" -> OpenAiProvider(config)
            else -> GeminiAiProvider(config)
        }
    }
}