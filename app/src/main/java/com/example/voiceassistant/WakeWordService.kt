package com.example.voiceassistant

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.voiceassistant.repository.AssistantRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

class WakeWordService : Service(), RecognitionListener {

    private var speechRecognizer: SpeechRecognizer? = null
    private lateinit var audioManager: AudioManager
    private lateinit var repository: AssistantRepository
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var isListening = false
    private var isProcessingWakeWord = false
    private var consecutiveErrorCount = 0
    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentWakeWord = "jarvis"

    override fun onCreate() {
        super.onCreate()
        repository = AssistantRepository(this)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        
        createNotificationChannel()
        setupSpeechRecognizer()

        // Sync contacts in the background
        serviceScope.launch {
            repository.syncContacts()
        }

        // Fetch current wake word from database
        serviceScope.launch {
            currentWakeWord = repository.getWakeWord()
            startListeningService()
        }
    }

    private fun setupSpeechRecognizer() {
        mainHandler.post {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
                    speechRecognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this).apply {
                        setRecognitionListener(this@WakeWordService)
                    }
                    Log.i(TAG, "Initialized On-Device SpeechRecognizer")
                } else {
                    speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                        setRecognitionListener(this@WakeWordService)
                    }
                    Log.i(TAG, "Initialized Standard SpeechRecognizer")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error setting up recognizer: ${e.message}")
            }
        }
    }

    private fun recreateSpeechRecognizer() {
        mainHandler.post {
            try {
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
            } catch (e: Exception) {
                Log.w(TAG, "Error destroying recognizer: ${e.message}")
            }
            speechRecognizer = null
            setupSpeechRecognizer()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Read wake word settings again in case it changed
        serviceScope.launch {
            currentWakeWord = repository.getWakeWord()
            Log.d(TAG, "Starting wake listener for wake word: '$currentWakeWord'")
            updateNotification(getString(R.string.wake_word_listening_text, currentWakeWord))
        }

        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> startListeningService()
            else -> startListeningService()
        }

        // Show foreground notification depending on Android version
        val notification = buildNotification(getString(R.string.wake_word_listening_text, currentWakeWord))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        return START_STICKY
    }

    private fun startListeningService() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            Log.e(TAG, "Record audio permission revoked. Stopping wake word listener.")
            stopSelf()
            return
        }
        if (isListening) return
        isListening = true
        isProcessingWakeWord = false
        consecutiveErrorCount = 0
        
        muteSystemStream()
        startOfflineSpeechRecognition()
    }

    private fun startOfflineSpeechRecognition() {
        val recognizer = speechRecognizer
        if (recognizer == null) {
            // Recognizer not ready yet; retry shortly (e.g. onStartCommand before setup completes)
            mainHandler.postDelayed({
                if (isListening && !isProcessingWakeWord) {
                    startOfflineSpeechRecognition()
                }
            }, 500)
            return
        }

        if (audioManager.isMusicActive) {
            // Wait and yield if microphone is currently being used for other audio
            if (consecutiveErrorCount >= 10) {
                Log.w(TAG, "Microphone busy for too long. Stopping wake word listener.")
                stopSelf()
                return
            }
            consecutiveErrorCount++
            mainHandler.postDelayed({
                if (isListening && !isProcessingWakeWord) {
                    startOfflineSpeechRecognition()
                }
            }, 3000)
            return
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().language)
        }

        try {
            recognizer.cancel()
            recognizer.startListening(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Error starting recognition: ${e.message}")
            recreateSpeechRecognizer()
            restartListening()
        }
    }

    private fun handleWakeWord(result: String) {
        if (isProcessingWakeWord) return
        
        val normalized = result.trim().lowercase(Locale.getDefault())
        Log.d(TAG, "Recognized background text: $normalized (target: $currentWakeWord)")

        if (!normalized.contains(currentWakeWord)) {
            startOfflineSpeechRecognition()
            return
        }

        isProcessingWakeWord = true
        updateNotification(getString(R.string.wake_word_detected_text))

        // Turn screen on and launch assistant UI overlay
        launchAssistantInterface()
    }

    private fun launchAssistantInterface() {
        Log.i(TAG, "Launching assistant overlay activity")
        showAssistantNotification()

        try {
            val intent = Intent(this, AssistantActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Direct launch failed, relying on fullscreen notification intent: ${e.message}")
        }

        // Resume background listener after launch
        isProcessingWakeWord = false
        restartListening()
    }

    private fun restartListening() {
        mainHandler.postDelayed({
            if (isListening && !isProcessingWakeWord) {
                startOfflineSpeechRecognition()
            }
        }, 2000)
    }

    private fun muteSystemStream() {
        try {
            audioManager.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_MUTE, 0)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to mute stream: ${e.message}")
        }
    }

    private fun unmuteSystemStream() {
        try {
            audioManager.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_UNMUTE, 0)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to unmute stream: ${e.message}")
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            
            // Channel 1: Background listening channel
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.wake_word_service_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.wake_word_service_channel_desc)
                enableVibration(false)
            }
            manager.createNotificationChannel(channel)

            // Channel 2: High priority notification alert
            val alertChannel = NotificationChannel(
                ALERT_CHANNEL_ID,
                getString(R.string.wake_word_alert_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = getString(R.string.wake_word_alert_channel_desc)
                enableVibration(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            manager.createNotificationChannel(alertChannel)
        }
    }

    private fun buildNotification(content: String): android.app.Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.wake_word_notification_title))
            .setContentText(content)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVibrate(longArrayOf(0L))
            .build()
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun showAssistantNotification() {
        val intent = Intent(this, AssistantActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setContentTitle(getString(R.string.wake_word_alert_title))
            .setContentText(getString(R.string.wake_word_alert_text))
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setFullScreenIntent(pendingIntent, true)
            .setAutoCancel(true)
            .setDefaults(NotificationCompat.DEFAULT_ALL)

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID_WAKE, builder.build())
    }

    override fun onDestroy() {
        isListening = false
        serviceScope.cancel()
        mainHandler.removeCallbacksAndMessages(null)
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
            speechRecognizer = null
        } catch (e: Exception) {
            Log.e(TAG, "Error destroying recognizer: ${e.message}")
        }
        unmuteSystemStream()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // --- RecognitionListener Callbacks ---

    override fun onReadyForSpeech(params: Bundle?) {
        consecutiveErrorCount = 0
    }
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}

    override fun onError(error: Int) {
        Log.d(TAG, "Recognizer error: $error")
        isListening = false
        consecutiveErrorCount++

        // Permanent errors: stop rather than retry forever
        if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
            Log.e(TAG, "Record audio permission missing. Stopping wake word listener.")
            stopSelf()
            return
        }
        if (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED) {
            Log.e(TAG, "Speech language not supported. Stopping wake word listener.")
            stopSelf()
            return
        }

        // Recover and restart recognizer
        if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || 
            error == SpeechRecognizer.ERROR_CLIENT ||
            error == SpeechRecognizer.ERROR_SERVER) {
            recreateSpeechRecognizer()
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            Log.e(TAG, "Record audio permission revoked. Stopping wake word listener.")
            stopSelf()
            return
        }

        if (consecutiveErrorCount >= 5) {
            Log.e(TAG, "Too many consecutive recognition errors. Stopping wake word listener.")
            stopSelf()
            return
        }

        val delay = 1000L * (1 shl (consecutiveErrorCount - 1)).coerceAtMost(8)
        mainHandler.postDelayed({
            if (!isProcessingWakeWord) {
                isListening = false
                startListeningService()
            }
        }, delay)
    }

    override fun onResults(results: Bundle) {
        val matches = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        if (!matches.isNullOrEmpty()) {
            handleWakeWord(matches[0])
        } else {
            startOfflineSpeechRecognition()
        }
    }

    override fun onPartialResults(partialResults: Bundle) {
        val matches = partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        if (!matches.isNullOrEmpty()) {
            val partialText = matches[0].lowercase(Locale.getDefault())
            if (partialText.contains(currentWakeWord) && !isProcessingWakeWord) {
                Log.d(TAG, "Partial wake word detected: $partialText")
                handleWakeWord(matches[0])
            }
        }
    }

    override fun onEvent(eventType: Int, params: Bundle?) {}

    companion object {
        private const val TAG = "WakeWordService"
        private const val CHANNEL_ID = "wake_word_service_channel"
        private const val ALERT_CHANNEL_ID = "wake_word_alert_channel"
        private const val NOTIFICATION_ID = 1001
        private const val NOTIFICATION_ID_WAKE = 1002
        const val ACTION_START = "com.example.voiceassistant.ACTION_START_WAKE_SERVICE"
        const val ACTION_STOP = "com.example.voiceassistant.ACTION_STOP_WAKE_SERVICE"
    }
}
