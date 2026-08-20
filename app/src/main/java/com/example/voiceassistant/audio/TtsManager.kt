package com.example.voiceassistant.audio

import android.content.Context
import android.media.AudioManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns the TextToSpeech engine plus transient audio-focus handling and a single
 * init retry. Callers receive callbacks instead of touching the engine directly.
 */
class TtsManager(context: Context) : TextToSpeech.OnInitListener {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var tts: TextToSpeech? = null
    private var readyListener: ((Boolean) -> Unit)? = null
    private var onDoneCallback: ((Boolean) -> Unit)? = null
    private var onErrorCallback: (() -> Unit)? = null
    private var initAttempts = 0

    var isReady = false
        private set

    val isSpeaking: Boolean
        get() = tts?.isSpeaking == true

    fun init(onReady: (Boolean) -> Unit) {
        readyListener = onReady
        tts = TextToSpeech(appContext, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            isReady = true
            tts?.language = Locale.getDefault()
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}

                override fun onDone(utteranceId: String?) {
                    abandonAudioFocus()
                    onDoneCallback?.invoke(bargeInCancelled.getAndSet(false))
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    abandonAudioFocus()
                    onErrorCallback?.invoke()
                }
            })
            readyListener?.invoke(true)
        } else {
            if (initAttempts < 1) {
                // Retry initialization once before giving up
                initAttempts++
                tts = TextToSpeech(appContext, this)
            } else {
                isReady = false
                readyListener?.invoke(false)
            }
        }
    }

    fun speak(
        text: String,
        onDone: (cancelledByBargeIn: Boolean) -> Unit,
        onError: () -> Unit = {},
        onStart: () -> Unit = {}
    ) {
        if (!isReady) return
        bargeInCancelled.set(false)
        onDoneCallback = onDone
        onErrorCallback = onError
        requestAudioFocus()

        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "AssistantUtteranceId")
        }
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, "AssistantUtteranceId")
        onStart()
    }

    /** Stop the current utterance because the user started speaking (barge-in). */
    fun stopForBargeIn() {
        if (tts?.isSpeaking == true) {
            bargeInCancelled.set(true)
            tts?.stop()
            abandonAudioFocus()
        }
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        abandonAudioFocus()
        readyListener = null
        onDoneCallback = null
        onErrorCallback = null
    }

    private val bargeInCancelled = AtomicBoolean(false)

    private fun requestAudioFocus() {
        audioManager.requestAudioFocus(
            null,
            AudioManager.STREAM_MUSIC,
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
        )
    }

    private fun abandonAudioFocus() {
        audioManager.abandonAudioFocus(null)
    }
}