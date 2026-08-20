package com.example.voiceassistant.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

class OpenAiProvider(private val config: AiConfig) : AiProvider {

    override suspend fun streamChat(
        turns: List<ChatTurn>,
        systemInstruction: String,
        tools: List<FunctionDeclaration>
    ): Flow<AiEvent> = flow {
        try {
            val messages = buildList {
                add(Message(role = "system", content = systemInstruction))
                for (turn in turns) {
                    add(Message(role = if (turn.role == "model") "assistant" else "user", content = turn.text))
                }
            }
            val api = OpenAiClient.create(config.baseUrl)
            val response = api.getChatCompletion(
                authorization = "Bearer ${config.apiKey}",
                request = ChatCompletionRequest(model = config.model, messages = messages)
            )
            val answer = response.choices?.firstOrNull()?.message?.content?.trim()
            if (!answer.isNullOrEmpty()) {
                emit(AiEvent.TextDelta(answer))
            }
        } catch (e: Exception) {
            emit(AiEvent.Error(e.localizedMessage ?: "Network error"))
        } finally {
            emit(AiEvent.Done)
        }
    }.flowOn(Dispatchers.IO)
}