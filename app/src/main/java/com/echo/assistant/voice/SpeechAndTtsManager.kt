package com.echo.assistant.voice

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SpeechAndTtsManager @Inject constructor(
    @ApplicationContext private val context: Context
) : TextToSpeech.OnInitListener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = runCatching { TextToSpeech(context, this) }.getOrNull()
    private var speechRecognizer: SpeechRecognizer? = null
    private var ttsReady = false

    private val _partialText = MutableStateFlow("")
    val partialText: StateFlow<String> = _partialText.asStateFlow()

    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _isDictating = MutableStateFlow(false)
    val isDictating: StateFlow<Boolean> = _isDictating.asStateFlow()

    private val _availableVoices = MutableStateFlow<List<Voice>>(emptyList())
    val availableVoices: StateFlow<List<Voice>> = _availableVoices.asStateFlow()

    private var dictationActive = false
    private var dictationLangTag = "en-US"
    private var dictationOnChunk: ((String) -> Unit)? = null
    private var dictationOnPartial: ((String) -> Unit)? = null
    private var dictationOnError: ((String) -> Unit)? = null
    private var restartRunnable: Runnable? = null

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
            runCatching {
                tts?.language = Locale.getDefault()
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _isSpeaking.value = true
                    }

                    override fun onDone(utteranceId: String?) {
                        _isSpeaking.value = false
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _isSpeaking.value = false
                    }
                })
                _availableVoices.value = tts?.voices
                    ?.filter { it.locale.language == Locale.getDefault().language }
                    ?.sortedBy { it.name }
                    .orEmpty()
            }
        }
    }

    fun speak(
        text: String,
        speed: Float = 1.0f,
        pitch: Float = 1.0f,
        voiceName: String = "",
        languageTag: String = "en-US"
    ) {
        if (!ttsReady || text.isBlank()) return
        runCatching {
            tts?.language = Locale.forLanguageTag(languageTag)
            tts?.setSpeechRate(speed.coerceIn(0.6f, 1.8f))
            tts?.setPitch(pitch.coerceIn(0.7f, 1.4f))
            if (voiceName.isNotBlank()) {
                tts?.voices?.firstOrNull { it.name == voiceName }?.let { v ->
                    tts?.voice = v
                }
            }
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
        }
    }

    fun stopSpeaking() {
        runCatching { tts?.stop() }
        _isSpeaking.value = false
    }

    fun playTone(start: Boolean) {
        runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 45)
            tg.startTone(
                if (start) ToneGenerator.TONE_PROP_BEEP else ToneGenerator.TONE_PROP_ACK,
                90
            )
            mainHandler.postDelayed({ runCatching { tg.release() } }, 180L)
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block()
        else mainHandler.post(block)
    }

    fun startListening(
        languageTag: String = "en-US",
        preferOffline: Boolean = false,
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        runOnMain {
            stopDictation()
            stopListeningInternal()
            if (!runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)) {
                onError("No speech recognition service is installed on this phone.")
                return@runOnMain
            }
            _partialText.value = ""
            val created = runCatching {
                SpeechRecognizer.createSpeechRecognizer(context).apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {}
                        override fun onBeginningOfSpeech() {}
                        override fun onRmsChanged(rmsdB: Float) {
                            _audioLevel.value = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                        }

                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {
                            _audioLevel.value = 0f
                        }

                        override fun onError(error: Int) {
                            _audioLevel.value = 0f
                            val msg = when (error) {
                                SpeechRecognizer.ERROR_NO_MATCH -> "I didn't hear a clear command."
                                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening timed out."
                                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
                                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                                    "Speech service network error. Download the offline language pack in Android Settings."
                                else -> "Speech recognition couldn't complete (code $error)."
                            }
                            onError(msg)
                        }

                        override fun onResults(results: Bundle?) {
                            _audioLevel.value = 0f
                            val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            val best = list?.firstOrNull().orEmpty()
                            if (best.isNotBlank()) {
                                _partialText.value = best
                                onFinalResult(best)
                            } else {
                                onError("I didn't catch that.")
                            }
                        }

                        override fun onPartialResults(partialResults: Bundle?) {
                            val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            val partial = list?.firstOrNull().orEmpty()
                            if (partial.isNotBlank()) {
                                _partialText.value = partial
                            }
                        }

                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                }
            }.getOrNull()

            if (created == null) {
                onError("Could not start speech recognizer on this device.")
                return@runOnMain
            }
            speechRecognizer = created

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                if (preferOffline) {
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                }
            }
            runCatching { speechRecognizer?.startListening(intent) }.onFailure {
                stopListeningInternal()
                onError("Could not start listening on this device.")
            }
        }
    }

    /**
     * Continuous live dictation mode (streams words as you speak and keeps going across pauses
     * until stopDictation() is called).
     */
    fun startDictation(
        languageTag: String = "en-US",
        onPartial: (String) -> Unit,
        onFinalChunk: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        runOnMain {
            stopSpeaking()
            stopListeningInternal()
            if (!runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)) {
                onError("No speech recognition service is installed on this phone.")
                return@runOnMain
            }
            dictationActive = true
            dictationLangTag = languageTag
            dictationOnPartial = onPartial
            dictationOnChunk = onFinalChunk
            dictationOnError = onError
            _isDictating.value = true
            startDictationSession()
        }
    }

    private fun scheduleNextDictationSession() {
        restartRunnable?.let { mainHandler.removeCallbacks(it) }
        if (!dictationActive) return
        val next = Runnable {
            if (dictationActive) startDictationSession()
        }
        restartRunnable = next
        mainHandler.postDelayed(next, 250L)
    }

    private fun startDictationSession() {
        if (!dictationActive) return
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = null

        val created = runCatching {
            SpeechRecognizer.createSpeechRecognizer(context).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {
                        _audioLevel.value = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    }
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {
                        _audioLevel.value = 0f
                    }

                    override fun onError(error: Int) {
                        _audioLevel.value = 0f
                        if (!dictationActive) return
                        when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH,
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                                scheduleNextDictationSession()
                            }
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                                val cb = dictationOnError
                                stopDictation()
                                cb?.invoke("Microphone permission is required for dictation.")
                            }
                            else -> {
                                val cb = dictationOnError
                                stopDictation()
                                cb?.invoke("Dictation paused (code $error). Tap Dictate to resume.")
                            }
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        _audioLevel.value = 0f
                        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val best = list?.firstOrNull().orEmpty().trim()
                        if (best.isNotBlank()) {
                            dictationOnChunk?.invoke(best)
                        }
                        dictationOnPartial?.invoke("")
                        if (dictationActive) {
                            scheduleNextDictationSession()
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val partial = list?.firstOrNull().orEmpty()
                        if (dictationActive) {
                            dictationOnPartial?.invoke(partial)
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }
        }.getOrNull()

        if (created == null) {
            val cb = dictationOnError
            stopDictation()
            cb?.invoke("Could not start dictation on this device.")
            return
        }
        speechRecognizer = created

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, dictationLangTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        runCatching { speechRecognizer?.startListening(intent) }.onFailure {
            val cb = dictationOnError
            stopDictation()
            cb?.invoke("Could not start dictation on this device.")
        }
    }

    fun stopDictation() {
        dictationActive = false
        restartRunnable?.let { mainHandler.removeCallbacks(it) }
        restartRunnable = null
        _isDictating.value = false
        dictationOnPartial?.invoke("")
        dictationOnPartial = null
        dictationOnChunk = null
        dictationOnError = null
        runOnMain { stopListeningInternal() }
    }

    fun stopListening() {
        runOnMain { stopListeningInternal() }
    }

    private fun stopListeningInternal() {
        runCatching {
            speechRecognizer?.stopListening()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
        _audioLevel.value = 0f
    }

    fun release() {
        stopDictation()
        runCatching { tts?.shutdown() }
        tts = null
    }
}
