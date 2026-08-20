package com.example.voiceassistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.voiceassistant.audio.TtsManager
import com.example.voiceassistant.database.ContactEntity
import com.example.voiceassistant.databinding.ActivityAssistantBinding
import com.example.voiceassistant.viewmodel.AssistantState
import com.example.voiceassistant.viewmodel.AssistantViewModel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.Locale

class AssistantActivity : AppCompatActivity(), RecognitionListener {

    private lateinit var binding: ActivityAssistantBinding
    private val viewModel: AssistantViewModel by viewModels()

    private var speechRecognizer: SpeechRecognizer? = null
    private lateinit var ttsManager: TtsManager

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAssistantBinding.inflate(layoutInflater)
        
        // Configure overlay layout sizing and positioning programmatically (Glassmorphic look)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.setDimAmount(0.4f)
        setContentView(binding.root)

        window.setLayout(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT
        )
        window.setGravity(Gravity.BOTTOM)

        // Wake screen and bypass keyguard if requested
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
        )

        ttsManager = TtsManager(this)
        ttsManager.init { ready ->
            if (ready) {
                // Greet the user
                viewModel.speak("Yes?")
            } else {
                viewModel.setListeningState()
            }
        }
        setupSpeechRecognizer()

        setupObservers()
        setupListeners()
    }

    private fun setupSpeechRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            viewModel.setErrorState(getString(R.string.assistant_error_recognition_unavailable))
            return
        }

        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(this@AssistantActivity)
        }
    }

    private fun setupObservers() {
        // Observe States
        lifecycleScope.launch {
            viewModel.state.collectLatest { state ->
                binding.siriWaveformView.setPaused(state == AssistantState.IDLE || state == AssistantState.ERROR)
                when (state) {
                    AssistantState.LISTENING -> {
                        binding.contactOptionsContainer.visibility = View.GONE
                        startSpeechListening()
                    }
                    AssistantState.PROCESSING -> {
                        speechRecognizer?.cancel()
                    }
                    AssistantState.SPEAKING -> {
                        speechRecognizer?.cancel()
                    }
                    AssistantState.AMBIGUOUS_CONTACTS -> {
                        speechRecognizer?.cancel()
                        binding.contactOptionsContainer.visibility = View.VISIBLE
                    }
                    else -> {}
                }
            }
        }

        // Observe Status Text
        lifecycleScope.launch {
            viewModel.statusText.collectLatest { status ->
                binding.assistantStatusText.text = status
            }
        }

        // Observe Transcript Text
        lifecycleScope.launch {
            viewModel.spokenText.collectLatest { text ->
                binding.assistantResultText.text = text
            }
        }

        // Observe Contact Ambiguous Choices
        lifecycleScope.launch {
            viewModel.contactOptions.collectLatest { contacts ->
                binding.contactOptionsContainer.removeAllViews()
                if (contacts.isEmpty()) return@collectLatest

                for (contact in contacts) {
                    val itemView = LayoutInflater.from(this@AssistantActivity)
                        .inflate(R.layout.item_contact_option, binding.contactOptionsContainer, false)

                    itemView.findViewById<TextView>(R.id.tvOptionContactName).text = contact.name
                    itemView.findViewById<TextView>(R.id.tvOptionContactPhone).text = contact.phoneNumber

                    itemView.setOnClickListener {
                        viewModel.selectContactToCall(contact)
                    }
                    binding.contactOptionsContainer.addView(itemView)
                }
            }
        }

        // Observe TTS speak requests
        lifecycleScope.launch {
            viewModel.ttsSpeakTrigger.collectLatest { text ->
                speakOutLoud(text)
            }
        }

        // Observe dismiss requests (used when voice feedback is disabled)
        lifecycleScope.launch {
            viewModel.dismissTrigger.collectLatest {
                finish()
            }
        }
    }

    private fun setupListeners() {
        binding.assistantStopButton.setOnClickListener {
            finish()
        }
    }

    private fun startSpeechListening() {
        val recognizer = speechRecognizer
        if (recognizer == null) return

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) 
            != PackageManager.PERMISSION_GRANTED) {
            viewModel.setErrorState(getString(R.string.assistant_error_record_permission))
            return
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }

        try {
            recognizer.startListening(intent)
        } catch (e: Exception) {
            viewModel.setErrorState(getString(R.string.assistant_error_recognition_start, e.message))
        }
    }

    private fun speakOutLoud(text: String) {
        // Cancel recognizer before speaking to prevent echo-feedback loops
        speechRecognizer?.cancel()

        ttsManager.speak(
            text,
            onDone = { cancelledByBargeIn ->
                mainHandler.post {
                    if (cancelledByBargeIn) {
                        // Utterance was stopped so the user could interrupt; resume listening
                        viewModel.setListeningState()
                        return@post
                    }
                    val currentState = viewModel.state.value
                    // Auto-close if call is initiated or general dismiss has started
                    if (viewModel.autoDismissAfterSpeak.value) {
                        finish()
                    } else if (currentState == AssistantState.AMBIGUOUS_CONTACTS) {
                        // Keep choices open, turn listening back on to allow selection speech commands
                        viewModel.setListeningState()
                    } else if (currentState == AssistantState.SPEAKING) {
                        // Go back to idle/listening flow
                        viewModel.setListeningState()
                    }
                }
            },
            onStart = {
                mainHandler.post {
                    // Pause waveform dynamic movement
                    binding.siriWaveformView.setAmplitude(-2.0f)
                }
            }
        )
    }

    private fun isNetworkAvailable(): Boolean {
        val connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val nw = connectivityManager.activeNetwork ?: return false
            val actCw = connectivityManager.getNetworkCapabilities(nw) ?: return false
            return when {
                actCw.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> true
                actCw.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> true
                actCw.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> true
                else -> false
            }
        } else {
            @Suppress("DEPRECATION")
            val nwInfo = connectivityManager.activeNetworkInfo ?: return false
            @Suppress("DEPRECATION")
            return nwInfo.isConnected
        }
    }

    // --- SpeechRecognizer Listener Overrides ---

    override fun onReadyForSpeech(params: Bundle?) {
        consecutiveRecognitionErrors = 0
        viewModel.setListeningState()
    }

    override fun onBeginningOfSpeech() {
        // Barge-in: stop any ongoing speech so the user can interrupt
        ttsManager.stopForBargeIn()
    }

    override fun onRmsChanged(rmsdB: Float) {
        // Animate Siri waveform according to mic input volume
        binding.siriWaveformView.setAmplitude(rmsdB)
    }

    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}

    private var consecutiveRecognitionErrors = 0
    private val MAX_CONSECUTIVE_ERRORS = 3

    override fun onError(error: Int) {
        consecutiveRecognitionErrors++

        // Permission issues or language problems: do not retry endlessly
        if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
            viewModel.setErrorState(getString(R.string.assistant_error_record_permission))
            return
        }
        if (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED) {
            viewModel.setErrorState(getString(R.string.assistant_error_language_not_supported))
            return
        }

        // Avoid error logs for timeouts if user just finished speaking or assistant is answering
        if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
            // Restart listening with backoff if we are in listening mode still
            if (viewModel.state.value == AssistantState.LISTENING && consecutiveRecognitionErrors <= MAX_CONSECUTIVE_ERRORS) {
                val delay = 1000L * consecutiveRecognitionErrors
                mainHandler.postDelayed({
                    if (viewModel.state.value == AssistantState.LISTENING) {
                        startSpeechListening()
                    }
                }, delay)
            } else {
                viewModel.setErrorState(getString(R.string.assistant_error_no_speech))
            }
            return
        }

        viewModel.setErrorState(getString(R.string.assistant_error_recognition, error))
        if (consecutiveRecognitionErrors < MAX_CONSECUTIVE_ERRORS) {
            val delay = 1000L * consecutiveRecognitionErrors
            mainHandler.postDelayed({
                viewModel.setListeningState()
            }, delay)
        } else {
            viewModel.setErrorState(getString(R.string.assistant_error_repeated))
        }
    }

    override fun onResults(results: Bundle) {
        val matches = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        if (!matches.isNullOrEmpty()) {
            viewModel.handleVoiceInput(matches[0], isNetworkAvailable())
        } else {
            viewModel.setListeningState()
        }
    }

    override fun onPartialResults(partialResults: Bundle) {
        val matches = partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        if (!matches.isNullOrEmpty()) {
            binding.assistantResultText.text = matches[0]
        }
    }

    override fun onEvent(eventType: Int, params: Bundle?) {}

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        ttsManager.shutdown()
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
            speechRecognizer = null
        } catch (e: Exception) {}
        
        super.onDestroy()
    }
}
