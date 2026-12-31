package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin

class VoiceEngine(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false
    private var envelopeTicker: Runnable? = null
    private var envelopePhase = 0f

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private var onTranscript: ((String) -> Unit)? = null
    private var onSpeechError: ((String) -> Unit)? = null
    private var onSpeakFinished: (() -> Unit)? = null

    init {
        mainHandler.post {
            textToSpeech = TextToSpeech(context.applicationContext) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                if (ttsReady) {
                    val latam = Locale.forLanguageTag("es-419")
                    val setRes = textToSpeech?.setLanguage(latam)
                    if (setRes == TextToSpeech.LANG_MISSING_DATA || setRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                        textToSpeech?.setLanguage(Locale.forLanguageTag("es-ES"))
                    }
                    textToSpeech?.setSpeechRate(1.03f)
                    textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            _isSpeaking.value = true
                            startSpeakingEnvelope()
                        }

                        override fun onDone(utteranceId: String?) {
                            stopSpeakingEnvelope()
                            _isSpeaking.value = false
                            _amplitude.value = 0f
                            onSpeakFinished?.invoke()
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            stopSpeakingEnvelope()
                            _isSpeaking.value = false
                            _amplitude.value = 0f
                            onSpeakFinished?.invoke()
                        }
                    })
                }
            }
        }
    }

    fun startListening(
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        onTranscript = onResult
        onSpeechError = onError
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                onError("Reconocimiento de voz no disponible en este dispositivo.")
                return@post
            }
            stopSpeaking()
            destroyRecognizer()
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
            speechRecognizer = recognizer
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _isListening.value = true
                }

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    _amplitude.value = normalized
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    _isListening.value = false
                    _amplitude.value = 0f
                }

                override fun onError(error: Int) {
                    _isListening.value = false
                    _amplitude.value = 0f
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH -> "No se detectó una orden clara."
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Tiempo de escucha agotado."
                        SpeechRecognizer.ERROR_AUDIO -> "Error de entrada de micrófono."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Permiso de micrófono requerido."
                        SpeechRecognizer.ERROR_NETWORK -> "Red no disponible para STT."
                        else -> "Error STT ($error)"
                    }
                    onSpeechError?.invoke(msg)
                }

                override fun onResults(results: Bundle?) {
                    _isListening.value = false
                    _amplitude.value = 0f
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (text.isNotBlank()) {
                        onTranscript?.invoke(stripWakeWord(text))
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-MX")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "es-419")
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            recognizer.startListening(intent)
        }
    }

    fun stopListening() {
        mainHandler.post {
            runCatching { speechRecognizer?.stopListening() }
            destroyRecognizer()
            _isListening.value = false
            _amplitude.value = 0f
        }
    }

    fun speak(text: String, onFinished: () -> Unit = {}) {
        onSpeakFinished = onFinished
        val sanitized = text
            .replace(Regex("https?://\\S+"), "fuente enlazada")
            .replace(Regex("[*_`#>~]+"), "")
            .replace(Regex("^\\s*[-•]\\s+", RegexOption.MULTILINE), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (sanitized.isBlank() || !ttsReady) {
            onFinished()
            return
        }
        mainHandler.post {
            val id = "capitain_${System.currentTimeMillis()}"
            textToSpeech?.speak(sanitized, TextToSpeech.QUEUE_FLUSH, null, id)
        }
    }

    fun stopSpeaking() {
        mainHandler.post {
            runCatching { textToSpeech?.stop() }
            stopSpeakingEnvelope()
            _isSpeaking.value = false
            _amplitude.value = 0f
        }
    }

    fun release() {
        mainHandler.post {
            stopSpeakingEnvelope()
            destroyRecognizer()
            textToSpeech?.shutdown()
            textToSpeech = null
        }
    }

    private fun destroyRecognizer() {
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = null
    }

    private fun startSpeakingEnvelope() {
        stopSpeakingEnvelope()
        val runnable = object : Runnable {
            override fun run() {
                if (!_isSpeaking.value) return
                envelopePhase += 0.34f
                val wave = (
                    0.45f +
                        0.32f * abs(sin(envelopePhase)) +
                        0.23f * abs(sin(envelopePhase * 2.3f))
                    ).coerceIn(0.15f, 1f)
                _amplitude.value = wave
                mainHandler.postDelayed(this, 48L)
            }
        }
        envelopeTicker = runnable
        mainHandler.post(runnable)
    }

    private fun stopSpeakingEnvelope() {
        envelopeTicker?.let { mainHandler.removeCallbacks(it) }
        envelopeTicker = null
    }

    private fun stripWakeWord(raw: String): String {
        val cleaned = raw.trim()
        val prefixes = listOf("oye capitán", "oye capitan", "capitán", "capitan", "capitaine")
        val lower = cleaned.lowercase(Locale.ROOT)
        for (prefix in prefixes) {
            if (lower.startsWith(prefix)) {
                return cleaned.substring(prefix.length).trimStart(',', ' ', ':', '.').ifBlank { cleaned }
            }
        }
        return cleaned
    }
}
