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
import java.util.concurrent.atomic.AtomicLong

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
 * - Immediate Stop (clears queue & chunks, updates UI state synchronously, blocks stale callbacks)
 * - Reliable Play, Pause, and Resume via sentence-level chunking (including Devanagari '।')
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
    @Volatile
    private var isInitialized = false
    @Volatile
    private var isReleased = false
    @Volatile
    private var pendingAutoPlay = false
    @Volatile
    private var requestedLanguageTag = "en-IN"

    private var chunks: List<String> = emptyList()
    private var currentChunkIndex = 0
    private val playbackSessionId = AtomicLong(0L)

    init {
        tts = try {
            TextToSpeech(context.applicationContext) { status ->
                runOnMain {
                    if (isReleased) return@runOnMain
                    if (status == TextToSpeech.SUCCESS) {
                        val engine = tts ?: return@runOnMain
                        engine.setSpeechRate(0.96f)
                        engine.setPitch(1.0f)
                        engine.setOnUtteranceProgressListener(progressListener)
                        isInitialized = true
                        applyBestAvailableLocale(engine, requestedLanguageTag)
                        if (pendingAutoPlay && chunks.isNotEmpty()) {
                            pendingAutoPlay = false
                            speakCurrentChunk()
                        } else {
                            _playbackState.value = SpeechPlaybackState.IDLE
                        }
                    } else {
                        isInitialized = false
                        pendingAutoPlay = false
                        chunks = emptyList()
                        _playbackState.value = SpeechPlaybackState.UNAVAILABLE
                        _languageNotice.value = "Text-to-Speech is unavailable on this device."
                    }
                }
            }
        } catch (_: Exception) {
            isInitialized = false
            _playbackState.value = SpeechPlaybackState.UNAVAILABLE
            _languageNotice.value = "Text-to-Speech is unavailable on this device."
            null
        }
    }

    private val progressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            runOnMain {
                if (isReleased || !isCurrentSession(utteranceId)) return@runOnMain
                if (_playbackState.value == SpeechPlaybackState.SPEAKING) return@runOnMain
                _playbackState.value = SpeechPlaybackState.SPEAKING
            }
        }

        override fun onDone(utteranceId: String?) {
            runOnMain {
                if (isReleased || !isCurrentSession(utteranceId)) return@runOnMain
                if (_playbackState.value != SpeechPlaybackState.SPEAKING) return@runOnMain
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
            runOnMain {
                if (isReleased || !isCurrentSession(utteranceId)) return@runOnMain
                currentChunkIndex = 0
                _playbackState.value = SpeechPlaybackState.IDLE
            }
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            runOnMain {
                if (isReleased || !isCurrentSession(utteranceId)) return@runOnMain
                currentChunkIndex = 0
                _playbackState.value = SpeechPlaybackState.IDLE
            }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun isCurrentSession(utteranceId: String?): Boolean {
        val prefix = "vv_${playbackSessionId.get()}_"
        return utteranceId != null && utteranceId.startsWith(prefix)
    }

    override fun setLanguage(languageTag: String) {
        runOnMain {
            if (isReleased) return@runOnMain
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

        runOnMain {
            if (isReleased) return@runOnMain
            if (_playbackState.value == SpeechPlaybackState.UNAVAILABLE) return@runOnMain

            // Invalidate any previous queued/in-flight utterance callbacks immediately.
            playbackSessionId.incrementAndGet()
            stopEngineSafely()

            requestedLanguageTag = resolvedTag
            _activeText.value = cleaned
            chunks = splitIntoSentences(cleaned)
            currentChunkIndex = 0

            if (chunks.isEmpty()) {
                _playbackState.value = SpeechPlaybackState.IDLE
                return@runOnMain
            }

            if (!isInitialized) {
                pendingAutoPlay = true
                _playbackState.value = SpeechPlaybackState.SPEAKING
                return@runOnMain
            }

            tts?.let { applyBestAvailableLocale(it, resolvedTag) }
            speakCurrentChunk()
        }
    }

    override fun pause() {
        runOnMain {
            if (isReleased) return@runOnMain
            if (_playbackState.value == SpeechPlaybackState.SPEAKING) {
                pendingAutoPlay = false
                playbackSessionId.incrementAndGet()
                stopEngineSafely()
                _playbackState.value = SpeechPlaybackState.PAUSED
            }
        }
    }

    override fun resume() {
        runOnMain {
            if (isReleased) return@runOnMain
            when {
                _playbackState.value == SpeechPlaybackState.PAUSED && chunks.isNotEmpty() -> {
                    playbackSessionId.incrementAndGet()
                    if (!isInitialized) {
                        pendingAutoPlay = true
                        _playbackState.value = SpeechPlaybackState.SPEAKING
                    } else {
                        if (currentChunkIndex !in chunks.indices) currentChunkIndex = 0
                        tts?.let { applyBestAvailableLocale(it, requestedLanguageTag) }
                        speakCurrentChunk()
                    }
                }
                _playbackState.value == SpeechPlaybackState.IDLE && !_activeText.value.isNullOrBlank() -> {
                    speak(_activeText.value!!, requestedLanguageTag)
                }
            }
        }
    }

    override fun stop() {
        // Bump session ID immediately on caller thread so no background callback can advance chunks.
        playbackSessionId.incrementAndGet()
        pendingAutoPlay = false
        runOnMain {
            if (isReleased) return@runOnMain
            stopEngineSafely()
            chunks = emptyList()
            currentChunkIndex = 0
            if (_playbackState.value != SpeechPlaybackState.UNAVAILABLE) {
                _playbackState.value = SpeechPlaybackState.IDLE
            }
        }
    }

    override fun shutdown() {
        playbackSessionId.incrementAndGet()
        pendingAutoPlay = false
        isReleased = true
        runOnMain {
            stopEngineSafely()
            chunks = emptyList()
            currentChunkIndex = 0
            try {
                tts?.shutdown()
            } catch (_: Exception) {
                // Ignore shutdown errors on vendor TTS engines.
            }
            tts = null
            if (_playbackState.value != SpeechPlaybackState.UNAVAILABLE) {
                _playbackState.value = SpeechPlaybackState.IDLE
            }
        }
    }

    private fun stopEngineSafely() {
        try {
            tts?.stop()
        } catch (_: Exception) {
            // Ignore stop errors if engine is already dead or uninitialized.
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
        val engine = tts ?: run {
            _playbackState.value = SpeechPlaybackState.IDLE
            return
        }
        val chunk = chunks.getOrNull(currentChunkIndex) ?: run {
            currentChunkIndex = 0
            _playbackState.value = SpeechPlaybackState.IDLE
            return
        }
        val utteranceId = "vv_${playbackSessionId.get()}_$currentChunkIndex"
        _playbackState.value = SpeechPlaybackState.SPEAKING
        val result = try {
            engine.speak(chunk, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        } catch (_: Exception) {
            TextToSpeech.ERROR
        }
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
