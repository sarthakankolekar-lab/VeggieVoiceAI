package com.veggievoice.ai.audio

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class SpeechPlaybackState {
    IDLE,
    SPEAKING,
    PAUSED,
    UNAVAILABLE
}

/**
 * Abstraction for voice output so ViewModel tests can run cleanly on the JVM.
 */
interface SpeechController {
    val playbackState: StateFlow<SpeechPlaybackState>
    val activeText: StateFlow<String?>

    fun speak(text: String)
    fun pause()
    fun resume()
    fun stop()
    fun shutdown()
}

/**
 * Built-in Android TextToSpeech controller supporting Play, Pause, Resume, and Stop
 * by chunking text into natural sentences and tracking the active chunk index.
 */
class AndroidTtsController(context: Context) : SpeechController {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val _playbackState = MutableStateFlow(SpeechPlaybackState.IDLE)
    override val playbackState: StateFlow<SpeechPlaybackState> = _playbackState.asStateFlow()

    private val _activeText = MutableStateFlow<String?>(null)
    override val activeText: StateFlow<String?> = _activeText.asStateFlow()

    private var tts: TextToSpeech? = null
    private var isInitialized = false
    private var isReleased = false
    private var pendingAutoPlay = false

    private var chunks: List<String> = emptyList()
    private var currentChunkIndex = 0
    private var playbackSessionId = 0L

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            mainHandler.post {
                if (isReleased) return@post
                if (status == TextToSpeech.SUCCESS) {
                    val engine = tts ?: return@post
                    val indiaResult = engine.setLanguage(Locale.forLanguageTag("en-IN"))
                    if (indiaResult == TextToSpeech.LANG_MISSING_DATA ||
                        indiaResult == TextToSpeech.LANG_NOT_SUPPORTED
                    ) {
                        engine.setLanguage(Locale.ENGLISH)
                    }
                    engine.setSpeechRate(0.96f)
                    engine.setPitch(1.0f)
                    engine.setOnUtteranceProgressListener(progressListener)
                    isInitialized = true
                    _playbackState.value = SpeechPlaybackState.IDLE
                    if (pendingAutoPlay && chunks.isNotEmpty()) {
                        pendingAutoPlay = false
                        speakCurrentChunk()
                    }
                } else {
                    isInitialized = false
                    _playbackState.value = SpeechPlaybackState.UNAVAILABLE
                }
            }
        }
    }

    private val progressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            mainHandler.post {
                if (!isCurrentSession(utteranceId)) return@post
                _playbackState.value = SpeechPlaybackState.SPEAKING
            }
        }

        override fun onDone(utteranceId: String?) {
            mainHandler.post {
                if (!isCurrentSession(utteranceId)) return@post
                if (_playbackState.value != SpeechPlaybackState.SPEAKING) return@post
                if (currentChunkIndex + 1 < chunks.size) {
                    currentChunkIndex++
                    speakCurrentChunk()
                } else {
                    currentChunkIndex = 0
                    _playbackState.value = SpeechPlaybackState.IDLE
                }
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            mainHandler.post {
                if (!isCurrentSession(utteranceId)) return@post
                _playbackState.value = SpeechPlaybackState.IDLE
            }
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            mainHandler.post {
                if (!isCurrentSession(utteranceId)) return@post
                _playbackState.value = SpeechPlaybackState.IDLE
            }
        }
    }

    private fun isCurrentSession(utteranceId: String?): Boolean {
        val prefix = "vv_${playbackSessionId}_"
        return utteranceId != null && utteranceId.startsWith(prefix)
    }

    override fun speak(text: String) {
        val cleaned = cleanTextForSpeech(text)
        if (cleaned.isEmpty()) return

        mainHandler.post {
            if (isReleased) return@post
            playbackSessionId++
            tts?.stop()
            _activeText.value = cleaned
            chunks = splitIntoSentences(cleaned)
            currentChunkIndex = 0

            if (!isInitialized) {
                if (_playbackState.value == SpeechPlaybackState.UNAVAILABLE) return@post
                pendingAutoPlay = true
                _playbackState.value = SpeechPlaybackState.SPEAKING
                return@post
            }

            speakCurrentChunk()
        }
    }

    override fun pause() {
        mainHandler.post {
            if (isReleased) return@post
            if (_playbackState.value == SpeechPlaybackState.SPEAKING) {
                pendingAutoPlay = false
                playbackSessionId++
                tts?.stop()
                _playbackState.value = SpeechPlaybackState.PAUSED
            }
        }
    }

    override fun resume() {
        mainHandler.post {
            if (isReleased) return@post
            if (_playbackState.value == SpeechPlaybackState.PAUSED && chunks.isNotEmpty()) {
                if (!isInitialized) {
                    pendingAutoPlay = true
                    _playbackState.value = SpeechPlaybackState.SPEAKING
                } else {
                    if (currentChunkIndex >= chunks.size) currentChunkIndex = 0
                    speakCurrentChunk()
                }
            } else if (_playbackState.value == SpeechPlaybackState.IDLE && !_activeText.value.isNullOrBlank()) {
                speak(_activeText.value!!)
            }
        }
    }

    override fun stop() {
        mainHandler.post {
            if (isReleased) return@post
            pendingAutoPlay = false
            playbackSessionId++
            tts?.stop()
            currentChunkIndex = 0
            if (_playbackState.value != SpeechPlaybackState.UNAVAILABLE) {
                _playbackState.value = SpeechPlaybackState.IDLE
            }
        }
    }

    override fun shutdown() {
        mainHandler.post {
            if (isReleased) return@post
            isReleased = true
            pendingAutoPlay = false
            playbackSessionId++
            tts?.stop()
            tts?.shutdown()
            tts = null
            _playbackState.value = SpeechPlaybackState.IDLE
        }
    }

    private fun speakCurrentChunk() {
        val engine = tts ?: return
        val chunk = chunks.getOrNull(currentChunkIndex) ?: run {
            currentChunkIndex = 0
            _playbackState.value = SpeechPlaybackState.IDLE
            return
        }
        val utteranceId = "vv_${playbackSessionId}_$currentChunkIndex"
        _playbackState.value = SpeechPlaybackState.SPEAKING
        val result = engine.speak(chunk, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (result == TextToSpeech.ERROR) {
            _playbackState.value = SpeechPlaybackState.IDLE
        }
    }

    companion object {
        internal fun cleanTextForSpeech(raw: String): String {
            return raw
                .replace(Regex("[*_#`]+"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        internal fun splitIntoSentences(text: String): List<String> {
            val cleaned = cleanTextForSpeech(text)
            if (cleaned.isEmpty()) return emptyList()
            val rawParts = cleaned.split(Regex("(?<=[.!?])\\s+"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (rawParts.isEmpty()) return listOf(cleaned)

            // Keep chunks bounded so pause/resume feels snappy and TTS limits are never hit.
            val result = mutableListOf<String>()
            for (part in rawParts) {
                if (part.length <= 240) {
                    result.add(part)
                } else {
                    part.split(Regex("(?<=,)\\s+"))
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .forEach { result.add(it) }
                }
            }
            return result
        }
    }
}
