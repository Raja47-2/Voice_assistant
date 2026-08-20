package com.example.voiceassistant.repository

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.voiceassistant.ai.ChatTurn
import com.example.voiceassistant.database.*
import com.example.voiceassistant.util.ApiKeyCipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import java.util.Locale

class AssistantRepository(private val context: Context) {
    private val db = AppDatabase.getDatabase(context)
    private val settingDao = db.settingDao()
    private val contactDao = db.contactDao()
    private val chatDao = db.chatDao()

    private val TAG = "AssistantRepository"

    // --- Settings management ---

    suspend fun getSettingValue(key: String, defaultValue: String): String {
        val value = settingDao.getSettingValue(key) ?: return defaultValue
        if (key == "ai_api_key" && value.isNotEmpty()) {
            // Decrypt if stored encrypted, otherwise fall back to legacy plaintext value
            return ApiKeyCipher.decrypt(value) ?: value
        }
        return value
    }

    suspend fun saveSetting(key: String, value: String) {
        // Encrypt the API key before storing it
        val storedValue = if (key == "ai_api_key") {
            ApiKeyCipher.encrypt(value) ?: value
        } else {
            value
        }
        settingDao.insertSetting(SettingEntity(key, storedValue))
    }

    fun getSettingFlow(key: String, defaultValue: String): Flow<String?> {
        return settingDao.getSettingValueFlow(key)
    }

    fun getAllSettingsFlow(): Flow<List<SettingEntity>> {
        return settingDao.getAllSettingsFlow()
    }

    suspend fun getWakeWord(): String = getSettingValue("wake_word", "jarvis")
    suspend fun isVoiceFeedbackEnabled(): Boolean = getSettingValue("voice_feedback", "true").toBoolean()
    suspend fun getAiMode(): String = getSettingValue("ai_mode", "auto") // "offline", "online", "auto"
    suspend fun getAiProvider(): String = getSettingValue("ai_provider", "gemini") // "gemini", "openai"
    suspend fun getAiApiKey(): String = getSettingValue("ai_api_key", "")

    suspend fun getAiBaseUrl(): String {
        val provider = getAiProvider()
        return getSettingValue(
            "ai_base_url",
            if (provider == "openai") "https://api.openai.com/v1/" else "https://generativelanguage.googleapis.com/v1beta/"
        )
    }

    suspend fun getAiModel(): String {
        val provider = getAiProvider()
        val model = getSettingValue(
            "ai_model",
            if (provider == "openai") "gpt-3.5-turbo" else "gemini-1.5-flash"
        )
        // Guard against a stored OpenAI model while Gemini is selected
        return if (provider != "openai" && !model.startsWith("gemini-")) "gemini-1.5-flash" else model
    }

    suspend fun getAssistantName(): String = getSettingValue("assistant_name", "Jarvis")
    suspend fun getAssistantPersona(): String = getSettingValue("assistant_persona", "")
    suspend fun isAutoCallEnabled(): Boolean = getSettingValue("auto_call", "true").toBoolean()
    suspend fun isStartOnBootEnabled(): Boolean = getSettingValue("start_on_boot", "false").toBoolean()
    suspend fun getAppTheme(): String = getSettingValue("app_theme", "system")

    // --- Chat logs ---

    fun getRecentChats(limit: Int): Flow<List<ChatEntity>> = chatDao.getRecentChatsFlow(limit)
    suspend fun saveChatMessage(sender: String, message: String) {
        chatDao.insertChat(ChatEntity(sender = sender, message = message))
    }
    suspend fun clearChatHistory() = chatDao.clearHistory()

    // History for multi-turn AI context ("user"/"model" roles for Gemini, mapped to user/assistant for OpenAI)
    suspend fun getRecentChatTurns(limit: Int): List<ChatTurn> = withContext(Dispatchers.IO) {
        chatDao.getAllChats().takeLast(limit).map {
            ChatTurn(role = if (it.sender == "assistant") "model" else "user", text = it.message)
        }
    }

    // --- Sync Device Contacts ---

    suspend fun syncContacts() = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_CONTACTS) 
            != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "Read contacts permission not granted. Skipping sync.")
            return@withContext
        }

        try {
            val contactsList = mutableListOf<ContactEntity>()
            val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )

            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                val idIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)

                while (cursor.moveToNext()) {
                    if (idIndex == -1 || nameIndex == -1 || numberIndex == -1) continue
                    val id = cursor.getString(idIndex)
                    val name = cursor.getString(nameIndex) ?: ""
                    val number = cursor.getString(numberIndex) ?: ""
                    
                    if (name.isNotEmpty() && number.isNotEmpty()) {
                        val normalized = name.lowercase(Locale.getDefault())
                            .replace(Regex("[^a-z0-9\\s]"), "") // Alpha-numeric spaces
                            .trim()

                        // Determine nickname hints based on relationships
                        var nickname: String? = null
                        val lowerName = name.lowercase(Locale.getDefault())
                        if (lowerName.contains("mom") || lowerName.contains("mother") || lowerName.contains("mummy")) {
                            nickname = "mom"
                        } else if (lowerName.contains("dad") || lowerName.contains("father") || lowerName.contains("papa")) {
                            nickname = "dad"
                        } else if (lowerName.contains("wife")) {
                            nickname = "wife"
                        } else if (lowerName.contains("brother")) {
                            nickname = "brother"
                        } else if (lowerName.contains("sister")) {
                            nickname = "sister"
                        }

                        contactsList.add(ContactEntity(id + "_" + number.replace(Regex("[^0-9+]"), ""), name, number, normalized, nickname))
                    }
                }
            }

            if (contactsList.isNotEmpty()) {
                contactDao.clearCache()
                contactDao.insertContacts(contactsList)
                Log.d(TAG, "Synced ${contactsList.size} contacts successfully.")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error syncing contacts: ${e.message}")
        }
    }

    // --- Smart Contact Search ---

    suspend fun searchContactsFuzzy(query: String): List<ContactEntity> = withContext(Dispatchers.IO) {
        val searchWord = query.lowercase(Locale.getDefault()).trim()
        if (searchWord.isEmpty()) return@withContext emptyList()

        val allContacts = contactDao.getAllContacts()

        // 1. Check exact match or containing query
        val exactMatches = allContacts.filter {
            it.normalizedName == searchWord || it.nickname == searchWord
        }
        if (exactMatches.isNotEmpty()) return@withContext exactMatches

        // 2. Check contains match
        val containsMatches = allContacts.filter {
            it.normalizedName.contains(searchWord) || (it.nickname != null && it.nickname.contains(searchWord))
        }
        if (containsMatches.isNotEmpty()) return@withContext containsMatches

        // 3. Levenshtein Distance for fuzzy matching
        val fuzzyMatches = mutableListOf<Pair<ContactEntity, Int>>()
        for (contact in allContacts) {
            val words = contact.normalizedName.split(" ")
            var minDistance = 999
            for (word in words) {
                val distance = levenshteinDistance(searchWord, word)
                if (distance < minDistance) {
                    minDistance = distance
                }
            }
            // Allow edit distance of 1 for words <= 4 chars, and 2 for longer words
            val threshold = if (searchWord.length <= 4) 1 else 2
            if (minDistance <= threshold) {
                fuzzyMatches.add(Pair(contact, minDistance))
            }
        }

        return@withContext fuzzyMatches.sortedBy { it.second }.map { it.first }
    }

    private fun levenshteinDistance(s1: String, s2: String): Int {
        val dp = Array(s1.length + 1) { IntArray(s2.length + 1) }
        for (i in 0..s1.length) dp[i][0] = i
        for (j in 0..s2.length) dp[0][j] = j
        for (i in 1..s1.length) {
            for (j in 1..s2.length) {
                val cost = if (s1[i - 1] == s2[j - 1]) 0 else 1
                dp[i][j] = minOf(
                    dp[i - 1][j] + 1,
                    dp[i][j - 1] + 1,
                    dp[i - 1][j - 1] + cost
                )
            }
        }
        return dp[s1.length][s2.length]
    }

    // --- Device Control Execution ---

    fun toggleFlashlight(on: Boolean): Boolean {
        return try {
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cameraManager.cameraIdList.firstOrNull()
            if (cameraId != null) {
                cameraManager.setTorchMode(cameraId, on)
                true
            } else false
        } catch (e: Exception) {
            Log.e(TAG, "Failed to toggle flashlight: ${e.message}")
            false
        }
    }

    fun adjustVolume(increase: Boolean): String {
        return try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val direction = if (increase) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
            audioManager.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                direction,
                AudioManager.FLAG_SHOW_UI
            )
            val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val pct = (currentVol * 100) / maxVol
            "Volume adjusted to $pct percent."
        } catch (e: Exception) {
            Log.e(TAG, "Volume error: ${e.message}")
            "Failed to adjust volume."
        }
    }

    fun adjustBrightness(increase: Boolean): String {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            if (!Settings.System.canWrite(context)) {
                // Request write settings
                val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(intent)
                return "Write Settings permission is required to change system brightness."
            }
        }
        return try {
            val contentResolver = context.contentResolver
            var brightness = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS)
            brightness = if (increase) {
                (brightness + 40).coerceAtMost(255)
            } else {
                (brightness - 40).coerceAtLeast(10)
            }
            Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, brightness)
            val percent = (brightness * 100) / 255
            "Brightness adjusted to $percent percent."
        } catch (e: Exception) {
            Log.e(TAG, "Brightness error: ${e.message}")
            "Failed to adjust brightness."
        }
    }

    fun openWifiSettings(): Boolean {
        return try {
            val intent = Intent(Settings.ACTION_WIFI_SETTINGS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            false
        }
    }

    fun openBluetoothSettings(): Boolean {
        return try {
            val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            false
        }
    }

    suspend fun launchInstalledApp(appName: String): String = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val search = appName.lowercase(Locale.getDefault()).trim()

        try {
            val packages = pm.getInstalledApplications(PackageManager.GET_META_DATA)
            var bestAppPkg: String? = null
            var bestAppName: String? = null

            for (app in packages) {
                // Ignore system updates/packages without launcher intents
                val intent = pm.getLaunchIntentForPackage(app.packageName) ?: continue
                val label = pm.getApplicationLabel(app).toString().lowercase(Locale.getDefault())

                if (label == search) {
                    bestAppPkg = app.packageName
                    bestAppName = pm.getApplicationLabel(app).toString()
                    break
                } else if (label.contains(search)) {
                    bestAppPkg = app.packageName
                    bestAppName = pm.getApplicationLabel(app).toString()
                }
            }

            if (bestAppPkg != null) {
                val launchIntent = pm.getLaunchIntentForPackage(bestAppPkg)
                if (launchIntent != null) {
                    launchIntent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    context.startActivity(launchIntent)
                    return@withContext "Opening $bestAppName."
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "App launch error: ${e.message}")
        }
        "Sorry, I couldn't find an installed application named $appName."
    }

    // --- Call history ---

    suspend fun getLastDialedNumber(): String? = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_CALL_LOG)
            != PackageManager.PERMISSION_GRANTED) {
            return@withContext null
        }
        try {
            val cursor: Cursor? = context.contentResolver.query(
                android.provider.CallLog.Calls.CONTENT_URI,
                arrayOf(android.provider.CallLog.Calls.NUMBER),
                "${android.provider.CallLog.Calls.TYPE} = ?",
                arrayOf(android.provider.CallLog.Calls.OUTGOING_TYPE.toString()),
                "${android.provider.CallLog.Calls.DATE} DESC LIMIT 1"
            )
            var result: String? = null
            cursor?.use { c ->
                if (c.moveToFirst()) {
                    val numIndex = c.getColumnIndex(android.provider.CallLog.Calls.NUMBER)
                    if (numIndex != -1) {
                        result = c.getString(numIndex)
                    }
                }
            }
            result
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching call history: ${e.message}")
            null
        }
    }
}
