package com.example.voiceassistant.ai

import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

class GeminiAiProvider(private val config: AiConfig) : AiProvider {

    private val gson = Gson()

    override suspend fun streamChat(
        turns: List<ChatTurn>,
        systemInstruction: String,
        tools: List<FunctionDeclaration>
    ): Flow<AiEvent> = flow {
        try {
            val api = GeminiClient.create(config.baseUrl)
            val contents = turns.map { Content(role = it.role, parts = listOf(Part(text = it.text))) }
            val request = GenerateContentRequest(
                contents = contents,
                systemInstruction = Content(parts = listOf(Part(text = systemInstruction))),
                generationConfig = GenerationConfig(),
                tools = if (tools.isNotEmpty()) listOf(Tool(tools)) else null
            )

            val body = api.streamGenerateContent(config.apiKey, config.model, "sse", request)
            val reader = java.io.BufferedReader(body.charStream())
            try {
                var line = reader.readLine()
                while (line != null) {
                    val trimmed = line.trim()
                    if (trimmed.startsWith("data:")) {
                        val json = trimmed.removePrefix("data:").trim()
                        if (json.isNotEmpty() && json != "[DONE]") {
                            try {
                                val response = gson.fromJson(json, GenerateContentResponse::class.java)
                                val part = response.candidates?.firstOrNull()?.content?.parts?.firstOrNull()
                                if (part != null) {
                                    part.text?.let { emit(AiEvent.TextDelta(it)) }
                                    part.functionCall?.let {
                                        emit(AiEvent.ToolCall(it.name, it.args ?: emptyMap()))
                                    }
                                }
                            } catch (e: Exception) {
                                // Skip malformed SSE chunk
                            }
                        }
                    }
                    line = reader.readLine()
                }
            } finally {
                reader.close()
            }
        } catch (e: Exception) {
            emit(AiEvent.Error(e.localizedMessage ?: "Network error"))
        } finally {
            emit(AiEvent.Done)
        }
    }.flowOn(Dispatchers.IO)
}