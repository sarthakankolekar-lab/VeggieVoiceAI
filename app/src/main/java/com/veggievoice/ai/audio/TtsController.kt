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
    val currentLocaleTag: StateFlow<String>
    val languageNotice: StateFlow<String?>

    fun setLanguage(languageTag: String)
    fun speak(text: String, languageTag: String? = null)
    fun pause()
    fun resume()
    fun stop()
    fun shutdown()
}

/**
 * Built-in Android TextToSpeech controller supporting:
 * - Play, Pause, Resume, and Stop via sentence-level chunking (including Devanagari '।')
 * - Dynamic language/voice selection for English, Hindi, Marathi, and other Indian languages
 * - Graceful fallback with a user-facing notice when a voice pack is not installed
 */
class AndroidTtsController(context: Context) : SpeechController {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val _playbackState = MutableStateFlow(SpeechPlaybackState.IDLE)
    override val playbackState: StateFlow<SpeechPlaybackState> = _playbackState.asStateFlow()

    private val _activeText = MutableStateFlow<String?>(null)
    override val activeText: StateFlow<String?> = _activeText.asStateFlow()

    private val _currentLocaleTag = MutableStateFlow("en-IN")
    override val currentLocaleTag: StateFlow<String> = _currentLocaleTag.asStateFlow()

    private val _languageNotice = MutableStateFlow<String?>(null)
    override val languageNotice: StateFlow<String?> = _languageNotice.asStateFlow()

    private var tts: TextToSpeech? = null
    private var isInitialized = false
    private var isReleased = false
    private var pendingAutoPlay = false
    private var requestedLanguageTag = "en-IN"

    private var chunks: List<String> = emptyList()
    private var currentChunkIndex = 0
    private var playbackSessionId = 0L

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            mainHandler.post {
                if (isReleased) return@post
                if (status == TextToSpeech.SUCCESS) {
                    val engine = tts ?: return@post
                    engine.setSpeechRate(0.96f)
                    engine.setPitch(1.0f)
                    engine.setOnUtteranceProgressListener(progressListener)
                    isInitialized = true
                    applyBestAvailableLocale(engine, requestedLanguageTag)
                    _playbackState.value = SpeechPlaybackState.IDLE
                    if (pendingAutoPlay && chunks.isNotEmpty()) {
                        pendingAutoPlay = false
                        speakCurrentChunk()
                    }
                } else {
                    isInitialized = false
                    _playbackState.value = SpeechPlaybackState.UNAVAILABLE
                    _languageNotice.value = "Text-to-Speech is unavailable on this device."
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

    override fun setLanguage(languageTag: String) {
        mainHandler.post {
            if (isReleased) return@post
            requestedLanguageTag = languageTag
            val engine = tts
            if (isInitialized && engine != null) {
                applyBestAvailableLocale(engine, languageTag)
            }
        }
    }

    override fun speak(text: String, languageTag: String?) {
        val cleaned = cleanTextForSpeech(text)
        if (cleaned.isEmpty()) return

        val resolvedTag = languageTag
            ?.takeIf { it.isNotBlank() }
            ?: LanguageUtils.detectLanguage(cleaned).ttsLocaleTag

        mainHandler.post {
            if (isReleased) return@post
            requestedLanguageTag = resolvedTag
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

            tts?.let { applyBestAvailableLocale(it, resolvedTag) }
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
                    tts?.let { applyBestAvailableLocale(it, requestedLanguageTag) }
                    speakCurrentChunk()
                }
            } else if (_playbackState.value == SpeechPlaybackState.IDLE && !_activeText.value.isNullOrBlank()) {
                speak(_activeText.value!!, requestedLanguageTag)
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

    private fun applyBestAvailableLocale(engine: TextToSpeech, targetTag: String) {
        val targetInfo = LanguageUtils.infoFor(targetTag)
        val candidates = LanguageUtils.ttsFallbackLocaleTags(targetTag)

        for ((index, tag) in candidates.withIndex()) {
            try {
                val locale = Locale.forLanguageTag(tag)
                val result = engine.setLanguage(locale)
                if (result != TextToSpeech.LANG_MISSING_DATA &&
                    result != TextToSpeech.LANG_NOT_SUPPORTED
                ) {
                    // Prefer an installed offline voice for the chosen language when available.
                    val matchingVoice = try {
                        engine.voices
                            ?.filter { voice ->
                                voice.locale.language.equals(locale.language, ignoreCase = true)
                            }
                            ?.minByOrNull { voice ->
                                when {
                                    voice.locale.country.equals(locale.country, ignoreCase = true) && !voice.isNetworkConnectionRequired -> 0
                                    !voice.isNetworkConnectionRequired -> 1
                                    voice.locale.country.equals(locale.country, ignoreCase = true) -> 2
                                    else -> 3
                                }
                            }
                    } catch (_: Exception) {
                        null
                    }
                    if (matchingVoice != null) {
                        try {
                            engine.voice = matchingVoice
                        } catch (_: Exception) {
                            // Keep engine.setLanguage(locale) if voice assignment fails on OEM ROMs.
                        }
                    }

                    _currentLocaleTag.value = locale.toLanguageTag()
                    val matchedBase = LanguageUtils.normalizeCode(tag)
                    val targetBase = if (targetInfo.code == "hinglish") "hi" else targetInfo.code
                    _languageNotice.value = if (index > 0 && matchedBase != targetBase) {
                        val fallbackName = LanguageUtils.infoFor(tag).displayName
                        "${targetInfo.displayName} voice isn't installed on this phone. Speaking with $fallbackName voice instead. You can install ${targetInfo.displayName} in Android Settings > Text-to-speech."
                    } else {
                        null
                    }
                    return
                }
            } catch (_: Exception) {
                // Try the next fallback locale safely without crashing.
            }
        }

        _languageNotice.value = "${targetInfo.displayName} voice is not installed on this device."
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
            // Split on Latin punctuation (. ! ?) AND Devanagari danda (। ॥).
            val rawParts = cleaned.split(Regex("(?<=[.!?।॥])\\s+"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (rawParts.isEmpty()) return listOf(cleaned)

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
