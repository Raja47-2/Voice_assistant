package com.example.voiceassistant.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Settings
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.voiceassistant.R
import com.example.voiceassistant.ai.AiConfig
import com.example.voiceassistant.ai.AiEvent
import com.example.voiceassistant.ai.AiProviderFactory
import com.example.voiceassistant.ai.ChatTurn
import com.example.voiceassistant.config.AssistantConfig
import com.example.voiceassistant.database.ContactEntity
import com.example.voiceassistant.repository.AssistantRepository
import com.example.voiceassistant.tools.ContactToolExecutor
import com.example.voiceassistant.tools.DeviceToolExecutor
import com.example.voiceassistant.tools.ToolRegistry
import com.example.voiceassistant.tools.ToolResult
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.Locale

enum class AssistantState {
    IDLE,
    LISTENING,
    PROCESSING,
    SPEAKING,
    ERROR,
    AMBIGUOUS_CONTACTS
}

class AssistantViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = AssistantRepository(application)
    private val TAG = "AssistantViewModel"
    private val assistantConfig = AssistantConfig(repository)
    private val deviceExecutor = DeviceToolExecutor(repository)
    private val contactExecutor = ContactToolExecutor(repository) { number -> dialPhoneNumber(number) }

    private val _state = MutableStateFlow(AssistantState.IDLE)
    val state: StateFlow<AssistantState> = _state

    private val _statusText = MutableStateFlow(application.getString(R.string.assistant_status_initializing))
    val statusText: StateFlow<String> = _statusText

    private val _spokenText = MutableStateFlow("")
    val spokenText: StateFlow<String> = _spokenText

    private val _contactOptions = MutableStateFlow<List<ContactEntity>>(emptyList())
    val contactOptions: StateFlow<List<ContactEntity>> = _contactOptions

    private val _ttsSpeakTrigger = MutableSharedFlow<String>()
    val ttsSpeakTrigger: SharedFlow<String> = _ttsSpeakTrigger

    private val _dismissTrigger = MutableSharedFlow<Unit>()
    val dismissTrigger: SharedFlow<Unit> = _dismissTrigger

    private val _autoDismissAfterSpeak = MutableStateFlow(false)
    val autoDismissAfterSpeak: StateFlow<Boolean> = _autoDismissAfterSpeak

    fun setListeningState() {
        _autoDismissAfterSpeak.value = false
        _state.value = AssistantState.LISTENING
        _statusText.value = getApplication<Application>().getString(R.string.assistant_status_listening)
        _spokenText.value = ""
    }

    fun setProcessingState(text: String) {
        _state.value = AssistantState.PROCESSING
        _statusText.value = getApplication<Application>().getString(R.string.assistant_status_processing)
        _spokenText.value = text
    }

    fun setErrorState(errorMsg: String) {
        _state.value = AssistantState.ERROR
        _statusText.value = errorMsg
    }

    fun speak(text: String, autoDismiss: Boolean = false) {
        viewModelScope.launch {
            _autoDismissAfterSpeak.value = autoDismiss
            _state.value = AssistantState.SPEAKING
            _statusText.value = getApplication<Application>().getString(R.string.assistant_status_speaking)
            _spokenText.value = text
            if (repository.isVoiceFeedbackEnabled()) {
                _ttsSpeakTrigger.emit(text)
            } else {
                // Voice feedback disabled: show text only and return to listening
                _state.value = AssistantState.LISTENING
                _statusText.value = getApplication<Application>().getString(R.string.assistant_status_listening)
                if (autoDismiss) {
                    _dismissTrigger.emit(Unit)
                }
            }
        }
    }

    fun handleVoiceInput(input: String, networkAvailable: Boolean) {
        setProcessingState(input)
        viewModelScope.launch {
            val command = input.trim().lowercase(Locale.getDefault())

            // 0. Rename command (works even offline)
            if (handleNameCommand(command)) {
                return@launch
            }

            // 1. Device Controls
            if (handleDeviceControls(command)) {
                return@launch
            }

            // 2. Call Command
            if (command.startsWith("call ") || command == "redial" || command == "call last dialed number" || command == "call last") {
                handleCallCommand(command)
                return@launch
            }

            // 3. Conversational AI / General Answer
            handleAIConversation(input, networkAvailable)
        }
    }

    private suspend fun handleNameCommand(command: String): Boolean {
        val patterns = listOf(
            Regex("""set\s+(?:your\s+|assistant\s+)?name\s+to\s+(.+)"""),
            Regex("""rename\s+(?:yourself|your\s+assistant)\s+to\s+(.+)"""),
            Regex("""change\s+your\s+name\s+to\s+(.+)"""),
            Regex("""your\s+name\s+is\s+(.+)"""),
            Regex("""call\s+yourself\s+(.+)""")
        )
        for (pattern in patterns) {
            val match = pattern.find(command) ?: continue
            val newName = match.groupValues[1].trim().replaceFirstChar { it.uppercase() }
            if (newName.isEmpty()) {
                speak(getApplication<Application>().getString(R.string.name_empty))
            } else {
                repository.saveSetting("assistant_name", newName)
                speak(getApplication<Application>().getString(R.string.name_changed, newName))
            }
            return true
        }
        return false
    }

    private suspend fun handleDeviceControls(command: String): Boolean {
        // Toggle Flashlight
        if (command == "flashlight on" || command == "torch on" || command == "turn flashlight on" || command == "turn torch on") {
            val success = repository.toggleFlashlight(true)
            val msg = if (success) "Flashlight turned on." else "I couldn't turn the flashlight on."
            speak(msg)
            return true
        }
        if (command == "flashlight off" || command == "torch off" || command == "turn flashlight off" || command == "turn torch off") {
            val success = repository.toggleFlashlight(false)
            val msg = if (success) "Flashlight turned off." else "I couldn't turn the flashlight off."
            speak(msg)
            return true
        }

        // Adjust Volumes
        if (command == "volume up" || command == "increase volume") {
            val msg = repository.adjustVolume(true)
            speak(msg, autoDismiss = true)
            return true
        }
        if (command == "volume down" || command == "decrease volume") {
            val msg = repository.adjustVolume(false)
            speak(msg, autoDismiss = true)
            return true
        }

        // Adjust Brightness
        if (command == "brightness up" || command == "increase brightness") {
            val msg = repository.adjustBrightness(true)
            speak(msg)
            return true
        }
        if (command == "brightness down" || command == "decrease brightness") {
            val msg = repository.adjustBrightness(false)
            speak(msg)
            return true
        }

        // WiFi and Bluetooth Settings
        if (command == "open wifi" || command == "open wifi settings" || command == "wifi settings") {
            val success = repository.openWifiSettings()
            val msg = if (success) "Opening Wi-Fi settings." else "I couldn't open Wi-Fi settings."
            speak(msg, autoDismiss = true)
            return true
        }
        if (command == "open bluetooth" || command == "open bluetooth settings" || command == "bluetooth settings") {
            val success = repository.openBluetoothSettings()
            val msg = if (success) "Opening Bluetooth settings." else "I couldn't open Bluetooth settings."
            speak(msg, autoDismiss = true)
            return true
        }

        // Apps Launcher shortcuts
        if (command.startsWith("open ")) {
            val appTarget = command.removePrefix("open ").trim()
            if (appTarget.isNotEmpty()) {
                val actionMsg = when (appTarget) {
                    "camera" -> {
                        launchIntent(Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE))
                        "Opening Camera."
                    }
                    "gallery" -> {
                        launchIntent(Intent(Intent.ACTION_VIEW, android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI))
                        "Opening Gallery."
                    }
                    "chrome" -> {
                        launchBrowser("https://www.google.com")
                        "Opening Chrome."
                    }
                    "youtube" -> {
                        launchIntent(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com")))
                        "Opening YouTube."
                    }
                    "settings" -> {
                        launchIntent(Intent(Settings.ACTION_SETTINGS))
                        "Opening Settings."
                    }
                    "calculator" -> {
                        repository.launchInstalledApp("calculator")
                    }
                    "maps" -> {
                        launchIntent(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0")))
                        "Opening Maps."
                    }
                    "contacts" -> {
                        launchIntent(Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI))
                        "Opening Contacts."
                    }
                    "messages" -> {
                        launchIntent(Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_APP_MESSAGING) })
                        "Opening Messages."
                    }
                    else -> repository.launchInstalledApp(appTarget)
                }
                speak(actionMsg, autoDismiss = true)
                return true
            }
        }

        return false
    }

    private suspend fun handleCallCommand(command: String) {
        var targetName = ""
        
        if (command == "redial" || command == "call last dialed number" || command == "call last") {
            // Get last dialed number from call history
            val lastNum = repository.getLastDialedNumber()
            if (lastNum != null) {
                speak("Redialing last number.", autoDismiss = true)
                dialPhoneNumber(lastNum)
            } else {
                speak("I couldn't find any recent dialed numbers.")
            }
            return
        }

        if (command.startsWith("call ")) {
            targetName = command.removePrefix("call ").trim()
        }

        if (targetName.isEmpty()) {
            speak("Who would you like to call?")
            return
        }

        // Verify if numeric
        val cleanNumber = targetName.filter { it.isDigit() || it == '+' }
        if (cleanNumber.isNotEmpty() && cleanNumber.length >= 7) {
            speak("Calling $cleanNumber.", autoDismiss = true)
            dialPhoneNumber(cleanNumber)
            return
        }

        // Perform fuzzy contact search
        val matches = repository.searchContactsFuzzy(targetName)
        when {
            matches.isEmpty() -> {
                speak("I couldn't find contact $targetName in your address book.")
            }
            matches.size == 1 -> {
                val contact = matches.first()
                speak("Calling ${contact.name}.", autoDismiss = true)
                dialPhoneNumber(contact.phoneNumber)
            }
            else -> {
                // Ambiguous matches
                _contactOptions.value = matches
                _state.value = AssistantState.AMBIGUOUS_CONTACTS
                speak("I found ${matches.size} contacts for $targetName. Which one would you like to call?")
            }
        }
    }

    fun selectContactToCall(contact: ContactEntity) {
        speak("Calling ${contact.name}.", autoDismiss = true)
        dialPhoneNumber(contact.phoneNumber)
    }

    private suspend fun handleAIConversation(input: String, networkAvailable: Boolean) {
        val mode = repository.getAiMode() // "offline", "online", "auto"
        val useOnline = when (mode) {
            "online" -> true
            "offline" -> false
            else -> networkAvailable // "auto" selects online if connected
        }

        if (!useOnline) {
            speak(offlineResponse(input))
            return
        }

        val apiKey = repository.getAiApiKey()
        if (apiKey.isEmpty()) {
            speak(getApplication<Application>().getString(R.string.ai_api_key_not_configured))
            return
        }

        val config = AiConfig(
            provider = repository.getAiProvider(),
            apiKey = apiKey,
            model = repository.getAiModel(),
            baseUrl = repository.getAiBaseUrl()
        )
        val systemInstruction = assistantConfig.systemInstruction()

        // Multi-turn memory from Room history
        val history = repository.getRecentChatTurns(limit = 6)
        val turns = history + ChatTurn(role = "user", text = input)

        val provider = AiProviderFactory.create(config)
        val tools = ToolRegistry.declarations()

        _state.value = AssistantState.PROCESSING
        _statusText.value = getApplication<Application>().getString(R.string.assistant_status_thinking)

        val textBuilder = StringBuilder()
        var toolHandled = false
        var lastError: String? = null

        provider.streamChat(turns, systemInstruction, tools).collect { event ->
            when (event) {
                is AiEvent.TextDelta -> {
                    textBuilder.append(event.delta)
                    _spokenText.value = textBuilder.toString()
                }
                is AiEvent.ToolCall -> {
                    toolHandled = true
                    val result = executeTool(event.name, event.args)
                    repository.saveChatMessage("user", input)
                    repository.saveChatMessage("assistant", result.spoken)
                    speak(result.spoken, autoDismiss = result.autoDismiss)
                }
                is AiEvent.Error -> {
                    lastError = event.message
                }
                AiEvent.Done -> {
                    if (toolHandled) return@collect
                    val full = textBuilder.toString().trim()
                    if (full.isNotEmpty()) {
                        repository.saveChatMessage("user", input)
                        repository.saveChatMessage("assistant", full)
                        speak(full)
                    } else {
                        val msg = lastError?.let {
                            getApplication<Application>().getString(R.string.ai_error_message, it)
                        } ?: getApplication<Application>().getString(R.string.ai_empty_response)
                        speak(msg)
                    }
                }
            }
        }
    }

    private suspend fun executeTool(name: String, args: Map<String, Any?>): ToolResult {
        return when (name) {
            "call_contact", "redial" -> contactExecutor.execute(name, args)
            else -> deviceExecutor.execute(name, args)
        }
    }

    private suspend fun offlineResponse(input: String): String {
        val name = repository.getAssistantName()
        val lower = input.lowercase(Locale.getDefault())
        return when {
            lower.contains("hello") || lower.contains("hi ") || lower.contains("hey") ->
                "Hello! I am $name, your offline voice assistant. How can I help you?"
            lower.contains("your name") || lower.contains("who are you") ->
                "I am $name, your personal AI assistant."
            lower.contains("how are you") ->
                "I am doing well, thank you for asking. How can I assist you today?"
            lower.contains("time") -> {
                val timeStr = java.text.SimpleDateFormat("hh:mm a", Locale.getDefault()).format(java.util.Date())
                "The current time is $timeStr."
            }
            lower.contains("date") -> {
                val dateStr = java.text.SimpleDateFormat("EEEE, MMMM dd, yyyy", Locale.getDefault()).format(java.util.Date())
                "Today is $dateStr."
            }
            else -> "I am currently offline, and I don't recognize that command. Please connect to the internet or configure online AI settings for conversational queries."
        }
    }

    private fun dialPhoneNumber(number: String) {
        viewModelScope.launch {
            // Add a small delay so user hears the TTS voice before dialing starts
            kotlinx.coroutines.delay(1500)
            try {
                // Auto call: dial directly. Otherwise: open dialer for user confirmation.
                val action = if (repository.isAutoCallEnabled()) {
                    Intent.ACTION_CALL
                } else {
                    Intent.ACTION_DIAL
                }
                val dialIntent = Intent(action, Uri.parse("tel:$number")).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                getApplication<Application>().startActivity(dialIntent)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to place call: ${e.message}")
            }
        }
    }

    private fun launchIntent(intent: Intent) {
        try {
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
            getApplication<Application>().startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Launch intent failed: ${e.message}")
        }
    }

    private fun launchBrowser(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            getApplication<Application>().startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Launch browser failed: ${e.message}")
        }
    }
}
