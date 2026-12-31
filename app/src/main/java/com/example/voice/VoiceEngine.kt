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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.sin

data class VoiceOption(
    val name: String,
    val label: String,
    val localeTag: String,
    val isOffline: Boolean
)

class VoiceEngine(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false
    private var envelopeTicker: Runnable? = null
    private var envelopePhase = 0f

    @Volatile private var preferredVoiceName = ""
    @Volatile private var speechRate = 1.04f
    @Volatile private var speechPitch = 1.0f
    @Volatile private var moodRateOffset = 0f
    @Volatile private var moodPitchOffset = 0f
    @Volatile private var preferOfflineStt = false

    private val sessionSeq = AtomicInteger(0)
    @Volatile private var activeSessionId = 0
    @Volatile private var activeLastUtteranceId = ""
    private val utteranceTextMap = ConcurrentHashMap<String, String>()

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _activeSpokenSegment = MutableStateFlow("")
    val activeSpokenSegment: StateFlow<String> = _activeSpokenSegment.asStateFlow()

    private val _availableVoices = MutableStateFlow<List<VoiceOption>>(emptyList())
    val availableVoices: StateFlow<List<VoiceOption>> = _availableVoices.asStateFlow()

    private var onTranscript: ((String) -> Unit)? = null
    private var onSpeechError: ((String) -> Unit)? = null
    private var onSpeakFinished: (() -> Unit)? = null

    init {
        mainHandler.post {
            runCatching {
                textToSpeech = TextToSpeech(context.applicationContext) { status ->
                    ttsReady = status == TextToSpeech.SUCCESS
                    if (ttsReady) {
                        val latam = Locale.forLanguageTag("es-419")
                        val setRes = runCatching { textToSpeech?.setLanguage(latam) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
                        if (setRes == TextToSpeech.LANG_MISSING_DATA || setRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                            runCatching { textToSpeech?.setLanguage(Locale.forLanguageTag("es-ES")) }
                        }
                        refreshVoices()
                        applyCurrentTtsSettings()
                        textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {
                                val id = utteranceId ?: return
                                if (!id.startsWith("cap_${activeSessionId}_")) return
                                val segment = utteranceTextMap[id].orEmpty()
                                _isSpeaking.value = true
                                if (segment.isNotBlank()) {
                                    _activeSpokenSegment.value = segment
                                }
                                startSpeakingEnvelope()
                            }

                            override fun onDone(utteranceId: String?) {
                                handleUtteranceEnd(utteranceId)
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                handleUtteranceEnd(utteranceId)
                            }
                        })
                    }
                }
            }
        }
    }

    fun applyPreferences(voiceName: String, rate: Float, pitch: Float, preferOfflineStt: Boolean) {
        preferredVoiceName = voiceName.trim()
        speechRate = rate.coerceIn(0.65f, 1.6f)
        speechPitch = pitch.coerceIn(0.7f, 1.35f)
        this.preferOfflineStt = preferOfflineStt
        mainHandler.post { applyCurrentTtsSettings() }
    }

    fun setMoodOffsets(rateOffset: Float, pitchOffset: Float) {
        moodRateOffset = rateOffset.coerceIn(-0.18f, 0.18f)
        moodPitchOffset = pitchOffset.coerceIn(-0.12f, 0.12f)
        mainHandler.post { applyCurrentTtsSettings() }
    }

    fun refreshVoices() {
        val voices = runCatching { textToSpeech?.voices }.getOrNull() ?: return
        val spanish = voices.filter { it.locale.language.equals("es", ignoreCase = true) }
        val chosen = if (spanish.isNotEmpty()) spanish else voices.toList()
        _availableVoices.value = chosen
            .sortedWith(compareByDescending<android.speech.tts.Voice> { !it.isNetworkConnectionRequired }.thenBy { it.name })
            .take(18)
            .map { v ->
                val offline = !v.isNetworkConnectionRequired
                VoiceOption(
                    name = v.name,
                    label = "${v.locale.displayLanguage} (${v.locale.country.ifBlank { v.locale.language }}) · ${if (offline) "Offline" else "Red"}",
                    localeTag = v.locale.toLanguageTag(),
                    isOffline = offline
                )
            }
    }

    private fun applyCurrentTtsSettings() {
        val tts = textToSpeech ?: return
        runCatching { tts.setSpeechRate((speechRate + moodRateOffset).coerceIn(0.65f, 1.65f)) }
        runCatching { tts.setPitch((speechPitch + moodPitchOffset).coerceIn(0.7f, 1.35f)) }
        if (preferredVoiceName.isNotBlank()) {
            runCatching {
                tts.voices?.firstOrNull { it.name == preferredVoiceName }?.let { v ->
                    tts.voice = v
                }
            }
        }
    }

    private fun handleUtteranceEnd(utteranceId: String?) {
        val id = utteranceId ?: return
        utteranceTextMap.remove(id)
        if (!id.startsWith("cap_${activeSessionId}_")) return
        if (id == activeLastUtteranceId) {
            stopSpeakingEnvelope()
            _isSpeaking.value = false
            _amplitude.value = 0f
            _activeSpokenSegment.value = ""
            val callback = onSpeakFinished
            onSpeakFinished = null
            callback?.let { cb -> mainHandler.post { cb() } }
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
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOfflineStt)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            runCatching { recognizer.startListening(intent) }.onFailure { err ->
                _isListening.value = false
                _amplitude.value = 0f
                destroyRecognizer()
                onSpeechError?.invoke(err.message ?: "No se pudo iniciar el micrófono.")
            }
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
        val segments = splitIntoSegments(sanitizeForSpeech(text))
        if (segments.isEmpty() || !ttsReady) {
            _activeSpokenSegment.value = ""
            onFinished()
            return
        }
        val sessionId = sessionSeq.incrementAndGet()
        activeSessionId = sessionId
        onSpeakFinished = onFinished
        utteranceTextMap.clear()

        mainHandler.post {
            val lastIdx = segments.lastIndex
            activeLastUtteranceId = "cap_${sessionId}_$lastIdx"
            _activeSpokenSegment.value = segments.first()
            segments.forEachIndexed { idx, segment ->
                val uttId = "cap_${sessionId}_$idx"
                utteranceTextMap[uttId] = segment
                val mode = if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                runCatching { textToSpeech?.speak(segment, mode, null, uttId) }
            }
        }
    }

    fun speakQuickStatus(phrase: String) {
        if (_isListening.value) return
        val clean = sanitizeForSpeech(phrase)
        if (clean.isBlank() || !ttsReady) return
        val sessionId = sessionSeq.incrementAndGet()
        activeSessionId = sessionId
        onSpeakFinished = null
        utteranceTextMap.clear()
        val uttId = "cap_${sessionId}_0"
        activeLastUtteranceId = uttId
        utteranceTextMap[uttId] = clean
        mainHandler.post {
            _activeSpokenSegment.value = clean
            runCatching { textToSpeech?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, uttId) }
        }
    }

    fun stopSpeaking() {
        activeSessionId = sessionSeq.incrementAndGet()
        activeLastUtteranceId = ""
        onSpeakFinished = null
        utteranceTextMap.clear()
        mainHandler.post {
            runCatching { textToSpeech?.stop() }
            stopSpeakingEnvelope()
            _isSpeaking.value = false
            _amplitude.value = 0f
            _activeSpokenSegment.value = ""
        }
    }

    fun release() {
        activeSessionId = sessionSeq.incrementAndGet()
        onSpeakFinished = null
        utteranceTextMap.clear()
        mainHandler.post {
            stopSpeakingEnvelope()
            destroyRecognizer()
            textToSpeech?.shutdown()
            textToSpeech = null
        }
    }

    private fun sanitizeForSpeech(raw: String): String {
        return raw
            .replace(Regex("https?://\\S+"), "fuente enlazada")
            .replace(Regex("[*_`#>~]+"), "")
            .replace(Regex("^\\s*[-•]\\s+", RegexOption.MULTILINE), "")
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\n{2,}"), "\n")
            .trim()
    }

    private fun splitIntoSegments(clean: String): List<String> {
        if (clean.isBlank()) return emptyList()
        val out = mutableListOf<String>()
        val paragraphs = clean.split(Regex("\\n+")).map { it.trim() }.filter { it.isNotBlank() }
        for (paragraph in paragraphs) {
            if (paragraph.length <= 145) {
                out.add(paragraph)
                continue
            }
            val sentences = paragraph.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.isNotBlank() }
            val buffer = StringBuilder()
            for (sentence in sentences) {
                if (buffer.isEmpty()) {
                    if (sentence.length <= 170) buffer.append(sentence) else chunkLongSentence(sentence, 150, out)
                } else if (buffer.length + 1 + sentence.length <= 165) {
                    buffer.append(' ').append(sentence)
                } else {
                    out.add(buffer.toString())
                    buffer.setLength(0)
                    if (sentence.length <= 170) buffer.append(sentence) else chunkLongSentence(sentence, 150, out)
                }
            }
            if (buffer.isNotEmpty()) out.add(buffer.toString())
        }
        return out
    }

    private fun chunkLongSentence(sentence: String, maxChars: Int, out: MutableList<String>) {
        var remaining = sentence
        while (remaining.length > maxChars) {
            val splitAt = remaining.lastIndexOf(' ', maxChars).takeIf { it > 40 } ?: maxChars
            out.add(remaining.substring(0, splitAt).trim())
            remaining = remaining.substring(splitAt).trim()
        }
        if (remaining.isNotBlank()) out.add(remaining)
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
