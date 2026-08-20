package com.example.voiceassistant.ai

import com.google.gson.annotations.SerializedName

data class GenerateContentRequest(
    @SerializedName("contents") val contents: List<Content>,
    @SerializedName("systemInstruction") val systemInstruction: Content? = null,
    @SerializedName("generationConfig") val generationConfig: GenerationConfig? = null,
    @SerializedName("tools") val tools: List<Tool>? = null
)

data class Content(
    @SerializedName("role") val role: String? = null,
    @SerializedName("parts") val parts: List<Part>
)

data class Part(
    @SerializedName("text") val text: String? = null,
    @SerializedName("functionCall") val functionCall: FunctionCall? = null,
    @SerializedName("functionResponse") val functionResponse: FunctionResponse? = null
)

data class FunctionCall(
    @SerializedName("name") val name: String,
    @SerializedName("args") val args: Map<String, Any?>? = null
)

data class FunctionResponse(
    @SerializedName("name") val name: String,
    @SerializedName("response") val response: Map<String, Any?>
)

data class GenerationConfig(
    @SerializedName("temperature") val temperature: Double = 0.7,
    @SerializedName("maxOutputTokens") val maxOutputTokens: Int = 200
)

data class Tool(
    @SerializedName("functionDeclarations") val functionDeclarations: List<FunctionDeclaration>
)

data class FunctionDeclaration(
    @SerializedName("name") val name: String,
    @SerializedName("description") val description: String,
    @SerializedName("parameters") val parameters: Map<String, Any?>? = null
)

data class GenerateContentResponse(
    @SerializedName("candidates") val candidates: List<Candidate>? = null
)

data class Candidate(
    @SerializedName("content") val content: Content? = null
)