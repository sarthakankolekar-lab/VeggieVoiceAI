package com.veggievoice.ai.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.veggievoice.ai.cooking.withPrepSteps
import com.veggievoice.ai.audio.LanguageUtils
import com.veggievoice.ai.audio.SpeechController
import com.veggievoice.ai.audio.SpeechPlaybackState
import com.veggievoice.ai.cooking.CookingSessionStorage
import com.veggievoice.ai.cooking.CookingStepParser
import com.veggievoice.ai.cooking.CookingTimer
import com.veggievoice.ai.cooking.CookingTimerEventBus
import com.veggievoice.ai.cooking.CookingTimerStatus
import com.veggievoice.ai.cooking.LiveVoiceCommand
import com.veggievoice.ai.cooking.SavedCookingSession
import com.veggievoice.ai.cooking.TimerAlarmScheduler
import com.veggievoice.ai.data.model.Recipe
import com.veggievoice.ai.data.model.RecipeMatch
import com.veggievoice.ai.data.repository.ConversationMessage
import com.veggievoice.ai.data.repository.CookingAssistantService
import com.veggievoice.ai.data.repository.LocalCookingAssistantFallback
import com.veggievoice.ai.data.repository.LocalRecipeMatcher
import com.veggievoice.ai.data.repository.RecipeRecommendationService
import com.veggievoice.ai.data.repository.RecipeRepository
import com.veggievoice.ai.data.repository.RemoteRecipeRecommender
import com.veggievoice.ai.data.repository.SavedRecipesRepository
import com.veggievoice.ai.data.repository.SpeechToTextService
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

enum class AssistantStatus(val label: String) {
    IDLE("Ready to listen"),
    LISTENING("Listening..."),
    PROCESSING("Processing..."),
    SPEAKING("Speaking...")
}

data class LiveCookingState(
    val isActive: Boolean = false,
    val isPaused: Boolean = false,
    val isCompleted: Boolean = false,
    val recipe: Recipe? = null,
    val currentStepIndex: Int = 0,
    val timers: List<CookingTimer> = emptyList(),
    val isRecordingCommand: Boolean = false,
    val isProcessingCommand: Boolean = false,
    val lastTranscript: String? = null,
    val lastAssistantReply: String? = null,
    val statusMessage: String? = null,
    val error: String? = null,
    val completedAlertMessage: String? = null,
    val awaitingStepConfirmation: Boolean = false,
    val completedTimerId: String? = null,
    val exactAlarmFallbackActive: Boolean = false,
    val notificationPermissionDenied: Boolean = false,
    val conversation: List<ConversationMessage> = emptyList()
) {
    val totalSteps: Int get() = recipe?.steps?.size ?: 0
    val currentStepText: String
        get() = recipe?.steps?.getOrNull(currentStepIndex).orEmpty()
    val activeTimers: List<CookingTimer>
        get() = timers.filter { it.status == CookingTimerStatus.RUNNING || it.status == CookingTimerStatus.PAUSED }
    val currentStepTimer: CookingTimer?
        get() = timers.lastOrNull {
            it.stepIndex == currentStepIndex &&
                (it.status == CookingTimerStatus.RUNNING || it.status == CookingTimerStatus.PAUSED)
        }
    val suggestedStepDuration
        get() = CookingStepParser.inferSuggestedDuration(currentStepText)
}

data class VeggieVoiceUiState(
    val ingredientInput: String = "",
    val ingredients: List<String> = emptyList(),
    val inputError: String? = null,
    val selectedCookingTime: Int = 30,
    val cookingTimeOptions: List<Int> = listOf(15, 20, 30, 45, 60),
    val allRecipes: List<Recipe> = emptyList(),
    val popularRecipes: List<Recipe> = emptyList(),
    val selectedCategory: String = "All",
    val searchResults: List<RecipeMatch> = emptyList(),
    val lastSearchedIngredients: List<String> = emptyList(),
    val lastSearchedTime: Int = 30,
    val selectedRecipe: Recipe? = null,
    val savedRecipeIds: Set<String> = emptySet(),
    val savedRecipes: List<Recipe> = emptyList(),
    val isRecording: Boolean = false,
    val isTranscribing: Boolean = false,
    val voiceStatusMessage: String? = null,
    val voiceError: String? = null,
    val isSearchingRecipes: Boolean = false,
    val isUsingLocalFallback: Boolean = false,
    val fallbackMessage: String? = null,
    // Voice-first conversational assistant state
    val lastTranscript: String? = null,
    val assistantReply: String? = null,
    val excludedIngredients: List<String> = emptyList(),
    val preferences: List<String> = emptyList(),
    val conversationHistory: List<ConversationMessage> = emptyList(),
    val isUnderstandingRequest: Boolean = false,
    // Recipe details voice explanation & Q&A state
    val isRecordingQuestion: Boolean = false,
    val isTranscribingQuestion: Boolean = false,
    val lastRecipeQuestion: String? = null,
    val currentRecipeExplanation: String? = null,
    val isExplainingRecipe: Boolean = false,
    val isAnsweringFollowUp: Boolean = false,
    val recipeConversation: List<ConversationMessage> = emptyList(),
    val currentStepIndex: Int = 0,
    val recipeVoiceError: String? = null,
    val recipeVoiceStatus: String? = null,
    // Android TextToSpeech playback & automatic language state
    val currentLanguage: String = "en",
    val currentLanguageName: String = "English",
    val currentTtsLocale: String = "en-IN",
    val ttsLanguageNotice: String? = null,
    val ttsState: SpeechPlaybackState = SpeechPlaybackState.IDLE,
    val activeSpeechText: String? = null,
    // Dedicated Live Cooking Mode state
    val liveCooking: LiveCookingState = LiveCookingState()
) {
    val homeAssistantStatus: AssistantStatus
        get() = when {
            isRecording -> AssistantStatus.LISTENING
            isTranscribing || isUnderstandingRequest || isSearchingRecipes -> AssistantStatus.PROCESSING
            ttsState == SpeechPlaybackState.SPEAKING -> AssistantStatus.SPEAKING
            else -> AssistantStatus.IDLE
        }

    val recipeAssistantStatus: AssistantStatus
        get() = when {
            isRecordingQuestion -> AssistantStatus.LISTENING
            isTranscribingQuestion || isExplainingRecipe || isAnsweringFollowUp -> AssistantStatus.PROCESSING
            ttsState == SpeechPlaybackState.SPEAKING -> AssistantStatus.SPEAKING
            else -> AssistantStatus.IDLE
        }

    val liveCookingStatus: AssistantStatus
        get() = when {
            liveCooking.isRecordingCommand -> AssistantStatus.LISTENING
            liveCooking.isProcessingCommand -> AssistantStatus.PROCESSING
            ttsState == SpeechPlaybackState.SPEAKING -> AssistantStatus.SPEAKING
            else -> AssistantStatus.IDLE
        }
}

class VeggieVoiceViewModel(
    private val recipeRepository: RecipeRepository,
    private val recommendationService: RecipeRecommendationService,
    private val savedRecipesRepository: SavedRecipesRepository,
    private val speechToTextService: SpeechToTextService? = null,
    private val remoteRecommendationService: RemoteRecipeRecommender? = null,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val cookingAssistantService: CookingAssistantService? = null,
    private val speechController: SpeechController? = null,
    private val alarmScheduler: TimerAlarmScheduler? = null,
    private val sessionStorage: CookingSessionStorage? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val enableTicker: Boolean = true
) : ViewModel() {

    private val remoteRecipesById = mutableMapOf<String, Recipe>()
    private var tickerJob: Job? = null
    private var conversationGeneration: Long = 0L
    private var homeSttJob: Job? = null
    private var assistantJob: Job? = null
    private var recipeSearchJob: Job? = null
    private var explainJob: Job? = null
    private var recipeSttJob: Job? = null
    private var recipeChatJob: Job? = null
    private var liveSttJob: Job? = null
    private var liveChatJob: Job? = null

    private val _uiState = MutableStateFlow(
        VeggieVoiceUiState(
            allRecipes = recipeRepository.getAllRecipes(),
            popularRecipes = recipeRepository.getPopularRecipes()
        )
    )
    val uiState: StateFlow<VeggieVoiceUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch(dispatcher) {
            savedRecipesRepository.savedRecipeIds.collect { ids ->
                val allRecipes = (recipeRepository.getAllRecipes() + remoteRecipesById.values)
                    .distinctBy { it.id }
                val savedList = allRecipes.filter { it.id in ids }
                _uiState.update { state ->
                    state.copy(
                        savedRecipeIds = ids,
                        savedRecipes = savedList
                    )
                }
            }
        }

        val tts = speechController
        if (tts != null) {
            viewModelScope.launch(dispatcher) {
                tts.playbackState.collect { playbackState ->
                    _uiState.update { it.copy(ttsState = playbackState) }
                }
            }
            viewModelScope.launch(dispatcher) {
                tts.activeText.collect { text ->
                    _uiState.update { it.copy(activeSpeechText = text) }
                }
            }
            viewModelScope.launch(dispatcher) {
                tts.languageNotice.collect { notice ->
                    _uiState.update { it.copy(ttsLanguageNotice = notice) }
                }
            }
        }

        // Listen for background AlarmManager timer completion events.
        viewModelScope.launch(dispatcher) {
            CookingTimerEventBus.completedEvents.collect { event ->
                markTimerCompleted(event.timerId, event.message)
            }
        }

        // Restore an active live cooking session if the app was recreated.
        restoreCookingSessionIfAny()
    }

    override fun onCleared() {
        tickerJob?.cancel()
        cancelConversationJobs()
        liveSttJob?.cancel()
        liveChatJob?.cancel()
        speechController?.shutdown()
        super.onCleared()
    }

    private fun cancelConversationJobs() {
        homeSttJob?.cancel()
        homeSttJob = null
        assistantJob?.cancel()
        assistantJob = null
        recipeSearchJob?.cancel()
        recipeSearchJob = null
        explainJob?.cancel()
        explainJob = null
        recipeSttJob?.cancel()
        recipeSttJob = null
        recipeChatJob?.cancel()
        recipeChatJob = null
    }

    fun onIngredientInputChanged(value: String) {
        _uiState.update { state ->
            state.copy(
                ingredientInput = value,
                inputError = null,
                voiceError = null
            )
        }
    }

    fun onRecordingStarted() {
        speechController?.stop()
        _uiState.update { state ->
            state.copy(
                isRecording = true,
                isTranscribing = false,
                voiceStatusMessage = "Listening... Tap Stop when you finish speaking.",
                voiceError = null,
                inputError = null
            )
        }
    }

    /**
     * Resets any active listening indicator safely when a screen is navigated away from
     * or disposed while the microphone was recording.
     */
    fun onRecordingCancelled() {
        _uiState.update { state ->
            if (!state.isRecording && !state.isRecordingQuestion && !state.liveCooking.isRecordingCommand) {
                state
            } else {
                state.copy(
                    isRecording = false,
                    voiceStatusMessage = if (state.isRecording) null else state.voiceStatusMessage,
                    isRecordingQuestion = false,
                    recipeVoiceStatus = if (state.isRecordingQuestion) null else state.recipeVoiceStatus,
                    liveCooking = if (state.liveCooking.isRecordingCommand) {
                        state.liveCooking.copy(isRecordingCommand = false, statusMessage = null)
                    } else state.liveCooking
                )
            }
        }
    }

    fun onMicrophonePermissionDenied() {
        _uiState.update { state ->
            state.copy(
                isRecording = false,
                isTranscribing = false,
                isRecordingQuestion = false,
                isTranscribingQuestion = false,
                voiceStatusMessage = null,
                voiceError = "Microphone permission was denied. Please allow it to speak, or type manually below.",
                recipeVoiceError = "Microphone permission was denied. Please allow it to ask questions by voice."
            )
        }
    }

    fun onRecordingError(message: String) {
        _uiState.update { state ->
            state.copy(
                isRecording = false,
                isTranscribing = false,
                voiceStatusMessage = null,
                voiceError = message
            )
        }
    }

    fun transcribeRecordedAudio(
        audioFile: File?,
        onRecommendationsReady: (() -> Unit)? = null
    ) {
        if (audioFile == null || !audioFile.exists() || audioFile.length() == 0L) {
            _uiState.update { state ->
                state.copy(
                    isRecording = false,
                    isTranscribing = false,
                    voiceStatusMessage = null,
                    voiceError = "No audio was captured. Please tap the mic, speak clearly, and try again."
                )
            }
            return
        }

        val sttService = speechToTextService
        if (sttService == null) {
            audioFile.delete()
            _uiState.update { state ->
                state.copy(
                    isRecording = false,
                    isTranscribing = false,
                    voiceStatusMessage = null,
                    voiceError = "Speech-to-text service is not configured."
                )
            }
            return
        }

        _uiState.update { state ->
            state.copy(
                isRecording = false,
                isTranscribing = true,
                voiceStatusMessage = "Transcribing with Gnani Prisma v3.0...",
                voiceError = null
            )
        }

        homeSttJob?.cancel()
        val generation = conversationGeneration
        homeSttJob = viewModelScope.launch(dispatcher) {
            val result = try {
                sttService.transcribeAudio(audioFile)
            } finally {
                audioFile.delete()
            }
            if (generation != conversationGeneration) return@launch

            result.fold(
                onSuccess = { sttResult ->
                    val transcript = sttResult.transcript.trim()
                    if (transcript.isEmpty()) {
                        _uiState.update { state ->
                            state.copy(
                                isTranscribing = false,
                                voiceStatusMessage = null,
                                voiceError = "I didn't catch any speech. Please try speaking again."
                            )
                        }
                        return@fold
                    }

                    val langSuffix = sttResult.detectedLanguageCode?.let { " ($it)" }.orEmpty()
                    val assistant = cookingAssistantService
                    if (assistant == null && speechController == null) {
                        // Preserve exact legacy behavior when assistant & TTS services are not attached.
                        _uiState.update { state ->
                            val updatedInput = if (state.ingredientInput.isBlank()) {
                                transcript
                            } else {
                                "${state.ingredientInput.trimEnd()}, $transcript"
                            }
                            state.copy(
                                isTranscribing = false,
                                lastTranscript = transcript,
                                ingredientInput = updatedInput,
                                voiceStatusMessage = "Transcribed$langSuffix — edit if needed, then tap Add or Find Recipes.",
                                voiceError = null,
                                inputError = null
                            )
                        }
                    } else {
                        val detectedInfo = LanguageUtils.detectLanguage(
                            text = transcript,
                            sttLanguageCode = sttResult.detectedLanguageCode,
                            fallbackLanguage = _uiState.value.currentLanguage
                        )
                        _uiState.update { state ->
                            state.copy(
                                isTranscribing = false,
                                lastTranscript = transcript,
                                currentLanguage = detectedInfo.code,
                                currentLanguageName = detectedInfo.displayName,
                                currentTtsLocale = detectedInfo.ttsLocaleTag,
                                voiceStatusMessage = "Understood speech (${detectedInfo.displayName}) — thinking...",
                                voiceError = null,
                                inputError = null
                            )
                        }
                        processAssistantTurn(
                            transcript = transcript,
                            sttLanguageCode = sttResult.detectedLanguageCode,
                            onRecommendationsReady = onRecommendationsReady
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update { state ->
                        state.copy(
                            isTranscribing = false,
                            voiceStatusMessage = null,
                            voiceError = error.message ?: "Transcription failed. Please try again."
                        )
                    }
                }
            )
        }
    }

    fun submitAssistantMessage(
        message: String,
        onRecommendationsReady: (() -> Unit)? = null
    ) {
        val cleaned = message.trim()
        if (cleaned.isEmpty()) {
            _uiState.update { it.copy(voiceError = "Please say or enter what ingredients you have.") }
            return
        }
        _uiState.update {
            it.copy(
                lastTranscript = cleaned,
                voiceError = null,
                inputError = null
            )
        }
        assistantJob?.cancel()
        val generation = conversationGeneration
        assistantJob = viewModelScope.launch(dispatcher) {
            processAssistantTurn(
                transcript = cleaned,
                sttLanguageCode = null,
                onRecommendationsReady = onRecommendationsReady,
                expectedGeneration = generation
            )
        }
    }

    private suspend fun processAssistantTurn(
        transcript: String,
        sttLanguageCode: String? = null,
        onRecommendationsReady: (() -> Unit)?,
        expectedGeneration: Long = conversationGeneration
    ) {
        if (expectedGeneration != conversationGeneration) return
        val snapshot = _uiState.value
        val preDetected = LanguageUtils.detectLanguage(
            text = transcript,
            sttLanguageCode = sttLanguageCode,
            fallbackLanguage = snapshot.currentLanguage
        )
        val updatedHistoryWithUser = snapshot.conversationHistory + ConversationMessage("user", transcript)

        _uiState.update {
            it.copy(
                isUnderstandingRequest = true,
                currentLanguage = preDetected.code,
                currentLanguageName = preDetected.displayName,
                currentTtsLocale = preDetected.ttsLocaleTag,
                voiceStatusMessage = "Understanding your request (${preDetected.displayName})...",
                voiceError = null,
                conversationHistory = updatedHistoryWithUser
            )
        }

        val assistant = cookingAssistantService
        val remoteTurnResult = assistant?.understandRequest(
            message = transcript,
            currentIngredients = snapshot.ingredients,
            currentCookingTimeMinutes = snapshot.selectedCookingTime,
            currentPreferences = snapshot.preferences,
            currentExcludedIngredients = snapshot.excludedIngredients,
            conversationHistory = snapshot.conversationHistory,
            currentLanguage = snapshot.currentLanguage,
            sttLanguageCode = sttLanguageCode
        )
        if (expectedGeneration != conversationGeneration) return

        val turn = remoteTurnResult?.getOrNull()
        if (turn != null) {
            if (turn.recommendations.isNotEmpty()) {
                turn.recommendations.forEach { match ->
                    remoteRecipesById[match.recipe.id] = match.recipe
                }
            }
            val finalLangInfo = LanguageUtils.infoFor(turn.detectedLanguage ?: preDetected.code)
            val finalTtsLocale = turn.ttsLocale ?: finalLangInfo.ttsLocaleTag
            val newHistory = (updatedHistoryWithUser + ConversationMessage("assistant", turn.reply)).takeLast(20)
            _uiState.update { state ->
                state.copy(
                    isUnderstandingRequest = false,
                    isSearchingRecipes = false,
                    ingredients = turn.ingredients,
                    excludedIngredients = turn.excludedIngredients,
                    preferences = turn.preferences,
                    selectedCookingTime = turn.cookingTimeMinutes,
                    lastSearchedIngredients = if (turn.recommendations.isNotEmpty()) turn.ingredients else state.lastSearchedIngredients,
                    lastSearchedTime = if (turn.recommendations.isNotEmpty()) turn.cookingTimeMinutes else state.lastSearchedTime,
                    searchResults = if (turn.recommendations.isNotEmpty()) turn.recommendations else state.searchResults,
                    assistantReply = turn.reply,
                    currentLanguage = finalLangInfo.code,
                    currentLanguageName = turn.languageName ?: finalLangInfo.displayName,
                    currentTtsLocale = finalTtsLocale,
                    voiceStatusMessage = null,
                    isUsingLocalFallback = false,
                    fallbackMessage = null,
                    conversationHistory = newHistory,
                    inputError = null
                )
            }
            speechController?.speak(turn.reply, finalTtsLocale)
            if (turn.recommendations.isNotEmpty()) {
                onRecommendationsReady?.invoke()
            }
            return
        }

        // Graceful fallback: parse locally, then use existing Render /api/recipes/recommend or offline matcher.
        val parsed = LocalCookingAssistantFallback.parseNaturalLanguageRequest(
            message = transcript,
            currentIngredients = snapshot.ingredients,
            currentCookingTimeMinutes = snapshot.selectedCookingTime,
            currentPreferences = snapshot.preferences,
            currentExcludedIngredients = snapshot.excludedIngredients
        )

        if (parsed.ingredients.isEmpty()) {
            val lowerTranscript = transcript.lowercase()
            val directDishMatch = recipeRepository.getAllRecipes().firstOrNull { recipe ->
                val recipeNameLower = recipe.name.lowercase()
                lowerTranscript.contains(recipeNameLower) ||
                    recipeNameLower.split(" ").count { it.length >= 4 && lowerTranscript.contains(it) } >= 2
            }
            if (directDishMatch != null) {
                val neededList = directDishMatch.ingredients.joinToString(", ") { it.name }
                val reply = "To make ${directDishMatch.name}, we need: $neededList. What ingredients do you have right now so I can guide you step by step?"
                val match = RecipeMatch(
                    recipe = directDishMatch,
                    matchedIngredients = emptyList(),
                    missingIngredients = directDishMatch.ingredients.map { it.name }
                )
                val newHistory = (updatedHistoryWithUser + ConversationMessage("assistant", reply)).takeLast(20)
                _uiState.update { state ->
                    state.copy(
                        isUnderstandingRequest = false,
                        isSearchingRecipes = false,
                        excludedIngredients = parsed.excludedIngredients,
                        preferences = parsed.preferences,
                        selectedCookingTime = parsed.cookingTimeMinutes,
                        searchResults = listOf(match),
                        assistantReply = reply,
                        voiceStatusMessage = null,
                        conversationHistory = newHistory,
                        inputError = null
                    )
                }
                speechController?.speak(reply, preDetected.ttsLocaleTag)
                return
            }

            val reply = when (preDetected.code) {
                "hi" -> "मुझे आपकी बात सुनाई दी, लेकिन सामग्री स्पष्ट नहीं हुई। कृपया बोलें, जैसे: मेरे पास आलू, टमाटर और प्याज हैं।"
                "mr" -> "तुमचे बोलणे ऐकू आले, पण साहित्य समजले नाही. कृपया म्हणा: माझ्याकडे बटाटा आणि कांदा आहे."
                "hinglish" -> "Mujhe aapki baat sunai di, par ingredients clear nahi hue. Aise bolein: Mere paas aloo, tamatar aur pyaz hai."
                else -> "I heard you, but I didn't catch any ingredients yet. Try saying something like, I have potatoes, tomatoes and onions."
            }
            val newHistory = (updatedHistoryWithUser + ConversationMessage("assistant", reply)).takeLast(20)
            _uiState.update { state ->
                state.copy(
                    isUnderstandingRequest = false,
                    excludedIngredients = parsed.excludedIngredients,
                    preferences = parsed.preferences,
                    selectedCookingTime = parsed.cookingTimeMinutes,
                    assistantReply = reply,
                    voiceStatusMessage = null,
                    conversationHistory = newHistory
                )
            }
            speechController?.speak(reply, preDetected.ttsLocaleTag)
            return
        }

        var usedLocalRecipes = false
        val remote = remoteRecommendationService
        val fetchedMatches = if (remote != null) {
            val res = remote.recommendRecipes(parsed.ingredients, parsed.cookingTimeMinutes)
            val list = res.getOrNull().orEmpty()
            if (res.isSuccess && list.isNotEmpty()) {
                list.forEach { remoteRecipesById[it.recipe.id] = it.recipe }
                filterExcludedRecipes(list, parsed.excludedIngredients)
            } else {
                usedLocalRecipes = true
                filterExcludedRecipes(
                    recommendationService.findMatchingRecipes(parsed.ingredients, parsed.cookingTimeMinutes),
                    parsed.excludedIngredients
                )
            }
        } else {
            usedLocalRecipes = true
            filterExcludedRecipes(
                recommendationService.findMatchingRecipes(parsed.ingredients, parsed.cookingTimeMinutes),
                parsed.excludedIngredients
            )
        }

        val reply = buildFallbackTurnReply(
            ingredients = parsed.ingredients,
            excludedIngredients = parsed.excludedIngredients,
            cookingTimeMinutes = parsed.cookingTimeMinutes,
            matches = fetchedMatches,
            languageCode = preDetected.code
        )
        val newHistory = (updatedHistoryWithUser + ConversationMessage("assistant", reply)).takeLast(20)

        _uiState.update { state ->
            state.copy(
                isUnderstandingRequest = false,
                isSearchingRecipes = false,
                ingredients = parsed.ingredients,
                excludedIngredients = parsed.excludedIngredients,
                preferences = parsed.preferences,
                selectedCookingTime = parsed.cookingTimeMinutes,
                lastSearchedIngredients = parsed.ingredients,
                lastSearchedTime = parsed.cookingTimeMinutes,
                searchResults = fetchedMatches,
                assistantReply = reply,
                voiceStatusMessage = null,
                isUsingLocalFallback = usedLocalRecipes,
                fallbackMessage = if (usedLocalRecipes) "Using offline recipes (cloud assistant unavailable)" else null,
                conversationHistory = newHistory,
                inputError = null
            )
        }
        speechController?.speak(reply, preDetected.ttsLocaleTag)
        if (fetchedMatches.isNotEmpty()) {
            onRecommendationsReady?.invoke()
        }
    }

    private fun filterExcludedRecipes(
        matches: List<RecipeMatch>,
        excludedIngredients: List<String>
    ): List<RecipeMatch> {
        if (excludedIngredients.isEmpty()) return matches
        val excludedNorms = excludedIngredients.map { LocalRecipeMatcher.normalizeIngredient(it) }.toSet()
        val filtered = matches.filter { match ->
            match.recipe.ingredients.none { ing ->
                val norm = LocalRecipeMatcher.normalizeIngredient(ing.name)
                norm in excludedNorms || excludedNorms.any { ex -> ex.isNotEmpty() && ex in norm }
            }
        }
        return filtered.ifEmpty { matches }
    }

    private fun buildFallbackTurnReply(
        ingredients: List<String>,
        excludedIngredients: List<String>,
        cookingTimeMinutes: Int,
        matches: List<RecipeMatch>,
        languageCode: String = "en"
    ): String {
        val ingSummary = ingredients.joinToString(", ")
        val names = matches.take(3).joinToString(", ") { it.recipe.name }
        if (matches.isEmpty()) {
            return when (languageCode) {
                "hi" -> "$ingSummary के साथ $cookingTimeMinutes मिनट में कोई रेसिपी नहीं मिली। कृपया अधिक समय चुनें या और सामग्री जोड़ें।"
                "mr" -> "$ingSummary वापरून $cookingTimeMinutes मिनिटांमध्ये कोणतीही रेसिपी सापडली नाही. कृपया जास्त वेळ निवडा किंवा आणखी साहित्य जोडा."
                "hinglish" -> "$ingSummary se $cookingTimeMinutes minute mein koi dish nahi mili. Thoda zyada time select karein ya aur ingredients add karein."
                else -> "I noted $ingSummary within $cookingTimeMinutes minutes, but I couldn't find a match. Try allowing more cooking time or adding another ingredient."
            }
        }
        val exclusionClause = if (excludedIngredients.isNotEmpty()) {
            " without ${excludedIngredients.joinToString(" or ") { it.lowercase() }}"
        } else {
            ""
        }
        return when (languageCode) {
            "hi" -> "$ingSummary से $cookingTimeMinutes मिनट में आप $names बना सकते हैं। पूरी रेसिपी देखने के लिए किसी डिश पर टैप करें।"
            "mr" -> "$ingSummary वापरून $cookingTimeMinutes मिनिटांमध्ये तुम्ही $names बनवू शकता. पूर्ण रेसिपीसाठी डिशवर टॅप करा."
            "hinglish" -> "$ingSummary se $cookingTimeMinutes minute mein aap $names bana sakte hain. Poori recipe ke liye dish par tap karein."
            else -> "Using $ingSummary$exclusionClause in $cookingTimeMinutes minutes, you can make $names. Tap a dish to hear the full recipe."
        }
    }

    fun startNewConversation() {
        // Invalidate all in-flight STT, Gemini, and search requests so stale responses cannot overwrite the new chat.
        conversationGeneration++
        cancelConversationJobs()
        speechController?.stop()
        speechController?.setLanguage("en-IN")
        _uiState.update { state ->
            state.copy(
                ingredients = emptyList(),
                ingredientInput = "",
                excludedIngredients = emptyList(),
                preferences = emptyList(),
                selectedCookingTime = 30,
                lastSearchedIngredients = emptyList(),
                lastSearchedTime = 30,
                selectedRecipe = null,
                lastTranscript = null,
                assistantReply = null,
                conversationHistory = emptyList(),
                isRecording = false,
                isTranscribing = false,
                isUnderstandingRequest = false,
                isSearchingRecipes = false,
                isRecordingQuestion = false,
                isTranscribingQuestion = false,
                lastRecipeQuestion = null,
                currentRecipeExplanation = null,
                isExplainingRecipe = false,
                isAnsweringFollowUp = false,
                recipeConversation = emptyList(),
                currentStepIndex = 0,
                recipeVoiceError = null,
                recipeVoiceStatus = null,
                currentLanguage = "en",
                currentLanguageName = "English",
                currentTtsLocale = "en-IN",
                ttsLanguageNotice = null,
                voiceStatusMessage = null,
                voiceError = null,
                inputError = null,
                searchResults = emptyList(),
                isUsingLocalFallback = false,
                fallbackMessage = null
                // Intentionally preserves savedRecipeIds, savedRecipes, popularRecipes, and active liveCooking timers!
            )
        }
    }

    fun addIngredientsFromInput() {
        val raw = _uiState.value.ingredientInput
        val parsed = LocalRecipeMatcher.parseIngredientInput(raw)
        if (parsed.isEmpty()) {
            _uiState.update { it.copy(inputError = "Enter an ingredient name first") }
            return
        }

        _uiState.update { state ->
            val merged = mergeUniqueIngredients(state.ingredients, parsed)
            state.copy(
                ingredients = merged,
                ingredientInput = "",
                inputError = null
            )
        }
    }

    fun addQuickIngredient(name: String) {
        _uiState.update { state ->
            val merged = mergeUniqueIngredients(state.ingredients, listOf(name))
            state.copy(
                ingredients = merged,
                inputError = null
            )
        }
    }

    fun removeIngredient(name: String) {
        _uiState.update { state ->
            state.copy(
                ingredients = state.ingredients.filterNot { it.equals(name, ignoreCase = true) }
            )
        }
    }

    fun removePreference(preference: String) {
        _uiState.update { state ->
            val lower = preference.lowercase()
            val updatedExcluded = if (lower.startsWith("without ")) {
                val target = lower.removePrefix("without ").trim()
                state.excludedIngredients.filterNot { it.equals(target, ignoreCase = true) }
            } else {
                state.excludedIngredients
            }
            state.copy(
                preferences = state.preferences.filterNot { it.equals(preference, ignoreCase = true) },
                excludedIngredients = updatedExcluded
            )
        }
    }

    fun clearAllIngredients() {
        _uiState.update { state ->
            state.copy(
                ingredients = emptyList(),
                excludedIngredients = emptyList(),
                preferences = emptyList(),
                inputError = null
            )
        }
    }

    fun selectCookingTime(minutes: Int) {
        _uiState.update { it.copy(selectedCookingTime = minutes) }
    }

    fun selectCategory(category: String) {
        _uiState.update { it.copy(selectedCategory = category) }
    }

    /**
     * Routes the unified Discover search bar: natural-language questions, meal-category prompts,
     * and dish requests ("I want to prepare aloo paratha", "Evening recipes") go through the
     * conversational assistant, while ingredient lists and added pantry chips run recipe matching.
     */
    fun isConversationalOrDishQuery(raw: String): Boolean {
        val cleaned = raw.trim().lowercase()
        if (cleaned.isEmpty()) return false
        if (cleaned.contains(",")) return false
        val keywords = listOf(
            "how", "make", "prepare", "cook", "want", "recipe", "recipes",
            "evening", "breakfast", "lunch", "dinner", "snack", "snacks",
            "quick", "without", "suggest", "idea", "what", "kaise", "banana",
            "banau", "banani", "chahiye", "mere paas", "i have"
        )
        if (keywords.any { kw -> Regex("\\b${Regex.escape(kw)}\\b").containsMatchIn(cleaned) }) {
            return true
        }
        val dishMatch = recipeRepository.getAllRecipes().any { recipe ->
            val dishLower = recipe.name.lowercase()
            cleaned.contains(dishLower) || dishLower.contains(cleaned)
        }
        if (dishMatch) return true
        // Single dish/question phrase with >= 2 space-separated words and no commas
        return cleaned.split(Regex("\\s+")).size >= 2
    }

    fun submitSearchQuery(onRecommendationsReady: (() -> Unit)? = null): Boolean {
        val state = _uiState.value
        val rawInput = state.ingredientInput.trim()

        if (rawInput.isNotEmpty() && isConversationalOrDishQuery(rawInput) && state.ingredients.isEmpty()) {
            _uiState.update { it.copy(ingredientInput = "", inputError = null) }
            submitAssistantMessage(
                message = rawInput,
                onRecommendationsReady = onRecommendationsReady
            )
            return false
        }

        if (rawInput.isEmpty() && state.ingredients.isEmpty()) {
            _uiState.update {
                it.copy(inputError = "Search a dish, ask a question, or add ingredients first")
            }
            return false
        }

        return findRecipes()
    }

    /**
     * Validates ingredients, initiates recipe search (remote Gemini with local fallback),
     * and returns true if ready to navigate to Results.
     */
    fun findRecipes(): Boolean {
        val pendingInput = LocalRecipeMatcher.parseIngredientInput(_uiState.value.ingredientInput)
        val combinedIngredients = mergeUniqueIngredients(_uiState.value.ingredients, pendingInput)

        if (combinedIngredients.isEmpty()) {
            _uiState.update {
                it.copy(inputError = "Speak or add at least one ingredient to find matching recipes")
            }
            return false
        }

        val timeLimit = _uiState.value.selectedCookingTime
        executeRecipeSearch(
            ingredients = combinedIngredients,
            timeLimit = timeLimit,
            clearInput = true
        )
        return true
    }

    fun retrySearchWithTimeLimit(minutes: Int) {
        val ingredients = _uiState.value.lastSearchedIngredients.ifEmpty { _uiState.value.ingredients }
        executeRecipeSearch(
            ingredients = ingredients,
            timeLimit = minutes,
            clearInput = false
        )
    }

    private fun executeRecipeSearch(
        ingredients: List<String>,
        timeLimit: Int,
        clearInput: Boolean
    ) {
        val remote = remoteRecommendationService
        if (remote == null) {
            val matches = filterExcludedRecipes(
                recommendationService.findMatchingRecipes(
                    availableIngredients = ingredients,
                    maxCookingTimeMinutes = timeLimit
                ),
                _uiState.value.excludedIngredients
            )
            _uiState.update { state ->
                state.copy(
                    ingredients = ingredients,
                    ingredientInput = if (clearInput) "" else state.ingredientInput,
                    inputError = null,
                    selectedCookingTime = timeLimit,
                    searchResults = matches,
                    lastSearchedIngredients = ingredients,
                    lastSearchedTime = timeLimit,
                    isSearchingRecipes = false,
                    isUsingLocalFallback = false,
                    fallbackMessage = null
                )
            }
            return
        }

        _uiState.update { state ->
            state.copy(
                ingredients = ingredients,
                ingredientInput = if (clearInput) "" else state.ingredientInput,
                inputError = null,
                selectedCookingTime = timeLimit,
                lastSearchedIngredients = ingredients,
                lastSearchedTime = timeLimit,
                isSearchingRecipes = true,
                isUsingLocalFallback = false,
                fallbackMessage = null
            )
        }

        recipeSearchJob?.cancel()
        val generation = conversationGeneration
        recipeSearchJob = viewModelScope.launch(dispatcher) {
            val remoteResult = remote.recommendRecipes(ingredients, timeLimit)
            if (generation != conversationGeneration) return@launch
            val remoteMatches = remoteResult.getOrNull().orEmpty()

            if (remoteResult.isSuccess && remoteMatches.isNotEmpty()) {
                remoteMatches.forEach { match ->
                    remoteRecipesById[match.recipe.id] = match.recipe
                }
                val filtered = filterExcludedRecipes(remoteMatches, _uiState.value.excludedIngredients)
                _uiState.update { state ->
                    state.copy(
                        searchResults = filtered,
                        isSearchingRecipes = false,
                        isUsingLocalFallback = false,
                        fallbackMessage = null
                    )
                }
            } else {
                val localMatches = filterExcludedRecipes(
                    recommendationService.findMatchingRecipes(
                        availableIngredients = ingredients,
                        maxCookingTimeMinutes = timeLimit
                    ),
                    _uiState.value.excludedIngredients
                )
                _uiState.update { state ->
                    state.copy(
                        searchResults = localMatches,
                        isSearchingRecipes = false,
                        isUsingLocalFallback = true,
                        fallbackMessage = "Using offline recipes (cloud assistant unavailable)"
                    )
                }
            }
        }
    }

    fun openRecipeDetails(recipeId: String) {
        val recipe = remoteRecipesById[recipeId] ?: recipeRepository.getRecipeById(recipeId)
        val previousId = _uiState.value.selectedRecipe?.id
        if (recipe?.id != previousId) {
            explainJob?.cancel()
            explainJob = null
            recipeSttJob?.cancel()
            recipeSttJob = null
            recipeChatJob?.cancel()
            recipeChatJob = null
            speechController?.stop()
            _uiState.update {
                it.copy(
                    selectedRecipe = recipe,
                    currentRecipeExplanation = null,
                    isExplainingRecipe = false,
                    isAnsweringFollowUp = false,
                    isRecordingQuestion = false,
                    isTranscribingQuestion = false,
                    lastRecipeQuestion = null,
                    recipeConversation = emptyList(),
                    currentStepIndex = 0,
                    recipeVoiceError = null,
                    recipeVoiceStatus = null
                )
            }
        } else {
            _uiState.update { it.copy(selectedRecipe = recipe) }
        }
    }

    fun explainSelectedRecipe() {
        val recipe = _uiState.value.selectedRecipe ?: return
        val activeLang = _uiState.value.currentLanguage
        val activeLocale = _uiState.value.currentTtsLocale
        val cached = _uiState.value.currentRecipeExplanation
        if (!cached.isNullOrBlank()) {
            speechController?.speak(cached, activeLocale)
            return
        }

        _uiState.update {
            it.copy(
                isExplainingRecipe = true,
                recipeVoiceError = null,
                recipeVoiceStatus = "Preparing spoken explanation (${_uiState.value.currentLanguageName})..."
            )
        }

        explainJob?.cancel()
        val generation = conversationGeneration
        val targetRecipeId = recipe.id
        explainJob = viewModelScope.launch(dispatcher) {
            val result = cookingAssistantService?.explainRecipe(
                recipe = recipe,
                userIngredients = _uiState.value.ingredients,
                conversationHistory = _uiState.value.recipeConversation,
                language = activeLang
            )
            if (generation != conversationGeneration || _uiState.value.selectedRecipe?.id != targetRecipeId) return@launch

            val explainPayload = result?.getOrNull()
            val explanation = explainPayload?.explanation
                ?: LocalCookingAssistantFallback.buildSpokenExplanation(recipe)
            val resolvedInfo = LanguageUtils.infoFor(explainPayload?.detectedLanguage ?: activeLang)
            val resolvedLocale = explainPayload?.ttsLocale ?: resolvedInfo.ttsLocaleTag

            _uiState.update { state ->
                val updatedChat = (state.recipeConversation + ConversationMessage("assistant", explanation)).takeLast(20)
                state.copy(
                    isExplainingRecipe = false,
                    currentRecipeExplanation = explanation,
                    currentLanguage = resolvedInfo.code,
                    currentLanguageName = explainPayload?.languageName ?: resolvedInfo.displayName,
                    currentTtsLocale = resolvedLocale,
                    recipeConversation = updatedChat,
                    recipeVoiceStatus = if (explainPayload != null) null else "Offline explanation ready",
                    recipeVoiceError = null
                )
            }
            speechController?.speak(explanation, resolvedLocale)
        }
    }

    fun onRecipeRecordingStarted() {
        speechController?.stop()
        _uiState.update {
            it.copy(
                isRecordingQuestion = true,
                isTranscribingQuestion = false,
                recipeVoiceStatus = "Listening to your question... Tap Stop to ask.",
                recipeVoiceError = null
            )
        }
    }

    fun onRecipeRecordingError(message: String) {
        _uiState.update {
            it.copy(
                isRecordingQuestion = false,
                isTranscribingQuestion = false,
                recipeVoiceStatus = null,
                recipeVoiceError = message
            )
        }
    }

    fun transcribeAndAskRecipeQuestion(audioFile: File?) {
        if (audioFile == null || !audioFile.exists() || audioFile.length() == 0L) {
            _uiState.update {
                it.copy(
                    isRecordingQuestion = false,
                    isTranscribingQuestion = false,
                    recipeVoiceStatus = null,
                    recipeVoiceError = "No audio captured. Please tap the mic and ask your question again."
                )
            }
            return
        }

        val sttService = speechToTextService
        if (sttService == null) {
            audioFile.delete()
            _uiState.update {
                it.copy(
                    isRecordingQuestion = false,
                    isTranscribingQuestion = false,
                    recipeVoiceStatus = null,
                    recipeVoiceError = "Speech-to-text service is not configured."
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                isRecordingQuestion = false,
                isTranscribingQuestion = true,
                recipeVoiceStatus = "Transcribing your question...",
                recipeVoiceError = null
            )
        }

        recipeSttJob?.cancel()
        val generation = conversationGeneration
        val targetRecipeId = _uiState.value.selectedRecipe?.id
        recipeSttJob = viewModelScope.launch(dispatcher) {
            val result = try {
                sttService.transcribeAudio(audioFile)
            } finally {
                audioFile.delete()
            }
            if (generation != conversationGeneration || _uiState.value.selectedRecipe?.id != targetRecipeId) return@launch

            result.fold(
                onSuccess = { sttResult ->
                    val question = sttResult.transcript.trim()
                    if (question.isEmpty()) {
                        _uiState.update {
                            it.copy(
                                isTranscribingQuestion = false,
                                recipeVoiceStatus = null,
                                recipeVoiceError = "I didn't catch that question. Please try speaking again."
                            )
                        }
                        return@fold
                    }
                    val detectedInfo = LanguageUtils.detectLanguage(
                        text = question,
                        sttLanguageCode = sttResult.detectedLanguageCode,
                        fallbackLanguage = _uiState.value.currentLanguage
                    )
                    _uiState.update {
                        it.copy(
                            isTranscribingQuestion = false,
                            lastRecipeQuestion = question,
                            currentLanguage = detectedInfo.code,
                            currentLanguageName = detectedInfo.displayName,
                            currentTtsLocale = detectedInfo.ttsLocaleTag,
                            recipeVoiceStatus = "Thinking about your question (${detectedInfo.displayName})..."
                        )
                    }
                    processRecipeQuestion(question, sttResult.detectedLanguageCode)
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isTranscribingQuestion = false,
                            recipeVoiceStatus = null,
                            recipeVoiceError = error.message ?: "Could not transcribe your question. Please try again."
                        )
                    }
                }
            )
        }
    }

    fun askRecipeQuestion(question: String) {
        val cleaned = question.trim()
        if (cleaned.isEmpty()) {
            _uiState.update { it.copy(recipeVoiceError = "Please speak or type a question about this recipe.") }
            return
        }
        val detectedInfo = LanguageUtils.detectLanguage(
            text = cleaned,
            fallbackLanguage = _uiState.value.currentLanguage
        )
        _uiState.update {
            it.copy(
                lastRecipeQuestion = cleaned,
                currentLanguage = detectedInfo.code,
                currentLanguageName = detectedInfo.displayName,
                currentTtsLocale = detectedInfo.ttsLocaleTag,
                recipeVoiceError = null
            )
        }
        recipeChatJob?.cancel()
        val generation = conversationGeneration
        val targetRecipeId = _uiState.value.selectedRecipe?.id
        recipeChatJob = viewModelScope.launch(dispatcher) {
            processRecipeQuestion(cleaned, sttLanguageCode = null, expectedGeneration = generation, expectedRecipeId = targetRecipeId)
        }
    }

    private suspend fun processRecipeQuestion(
        question: String,
        sttLanguageCode: String? = null,
        expectedGeneration: Long = conversationGeneration,
        expectedRecipeId: String? = _uiState.value.selectedRecipe?.id
    ) {
        if (expectedGeneration != conversationGeneration) return
        val stateBefore = _uiState.value
        val recipe = stateBefore.selectedRecipe ?: return
        val preDetected = LanguageUtils.detectLanguage(
            text = question,
            sttLanguageCode = sttLanguageCode,
            fallbackLanguage = stateBefore.currentLanguage
        )
        val historyWithQuestion = stateBefore.recipeConversation + ConversationMessage("user", question)

        _uiState.update {
            it.copy(
                isAnsweringFollowUp = true,
                recipeConversation = historyWithQuestion,
                currentLanguage = preDetected.code,
                currentLanguageName = preDetected.displayName,
                currentTtsLocale = preDetected.ttsLocaleTag,
                recipeVoiceStatus = "Answering (${preDetected.displayName})...",
                recipeVoiceError = null
            )
        }

        val remoteResult = cookingAssistantService?.answerRecipeQuestion(
            question = question,
            recipe = recipe,
            userIngredients = stateBefore.ingredients,
            currentStepIndex = stateBefore.currentStepIndex,
            conversationHistory = stateBefore.recipeConversation,
            language = stateBefore.currentLanguage,
            sttLanguageCode = sttLanguageCode
        )
        if (expectedGeneration != conversationGeneration || _uiState.value.selectedRecipe?.id != expectedRecipeId) return

        val chatResult = remoteResult?.getOrNull()
            ?: LocalCookingAssistantFallback.answerQuestionLocally(
                question = question,
                recipe = recipe,
                currentStepIndex = stateBefore.currentStepIndex
            )

        val resolvedInfo = LanguageUtils.infoFor(chatResult.detectedLanguage ?: preDetected.code)
        val resolvedLocale = chatResult.ttsLocale ?: resolvedInfo.ttsLocaleTag

        _uiState.update { state ->
            val updatedHistory = (historyWithQuestion + ConversationMessage("assistant", chatResult.answer)).takeLast(20)
            state.copy(
                isAnsweringFollowUp = false,
                recipeConversation = updatedHistory,
                currentStepIndex = chatResult.nextStepIndex ?: state.currentStepIndex,
                currentLanguage = resolvedInfo.code,
                currentLanguageName = chatResult.languageName ?: resolvedInfo.displayName,
                currentTtsLocale = resolvedLocale,
                recipeVoiceStatus = if (chatResult.usedFallback) "Answered offline" else null,
                recipeVoiceError = null
            )
        }
        speechController?.speak(chatResult.answer, resolvedLocale)
    }

    // Android TextToSpeech playback controls
    fun playSpeech(text: String) {
        val localeTag = LanguageUtils.detectLanguage(
            text = text,
            fallbackLanguage = _uiState.value.currentLanguage
        ).ttsLocaleTag
        speechController?.speak(text, localeTag)
    }

    fun pauseSpeech() {
        speechController?.pause()
    }

    fun resumeSpeech() {
        speechController?.resume()
    }

    fun stopSpeech() {
        speechController?.stop()
    }

    fun toggleSaveRecipe(recipeId: String) {
        savedRecipesRepository.toggleSaved(recipeId)
    }

    fun removeSavedRecipe(recipeId: String) {
        savedRecipesRepository.removeSaved(recipeId)
    }

    private fun mergeUniqueIngredients(
        existing: List<String>,
        additions: List<String>
    ): List<String> {
        val result = existing.toMutableList()
        for (item in additions) {
            val normalizedNew = LocalRecipeMatcher.normalizeIngredient(item)
            val alreadyExists = result.any {
                LocalRecipeMatcher.normalizeIngredient(it) == normalizedNew
            }
            if (!alreadyExists && item.isNotBlank()) {
                result.add(item)
            }
        }
        return result
    }

    // -------------------------------------------------------------------------
    // LIVE COOKING MODE: Step-by-step voice guidance, automatic timers & alarms
    // -------------------------------------------------------------------------

    fun startLiveCooking(recipeOverride: Recipe? = null) {
        val recipe = withPrepSteps(recipeOverride ?: _uiState.value.selectedRecipe ?: return)
        val currentLive = _uiState.value.liveCooking
        // If resuming the same active recipe, preserve its progress and active timers.
        if (currentLive.isActive && currentLive.recipe?.id == recipe.id && !currentLive.isCompleted) {
            reconcileActiveTimers()
            ensureTickerRunning()
            return
        }

        // Cancel any previous session's alarms before starting a fresh one.
        alarmScheduler?.cancelAll(currentLive.timers.map { it.id })
        tickerJob?.cancel()
        speechController?.stop()

        val exactFallback = alarmScheduler?.let { !it.canScheduleExactAlarms() } ?: false
        val firstStep = recipe.steps.firstOrNull().orEmpty()
        val lang = _uiState.value.currentLanguage

        val initialState = LiveCookingState(
            isActive = true,
            isPaused = false,
            isCompleted = false,
            recipe = recipe,
            currentStepIndex = 0,
            timers = emptyList(),
            exactAlarmFallbackActive = exactFallback,
            lastAssistantReply = null,
            conversation = emptyList()
        )
        _uiState.update { it.copy(selectedRecipe = recipe, liveCooking = initialState) }

        val startedMsg = announceStepAndAutoStartTimer(stepIndex = 0, includeIntro = true, langCode = lang)
        persistCookingSession()
        ensureTickerRunning()
        _uiState.update { state ->
            state.copy(
                liveCooking = state.liveCooking.copy(
                    lastAssistantReply = startedMsg,
                    conversation = (state.liveCooking.conversation + ConversationMessage("assistant", startedMsg)).takeLast(20)
                )
            )
        }
    }

    fun nextCookingStep() {
        val live = _uiState.value.liveCooking
        val recipe = live.recipe ?: return
        if (!live.isActive) return

        val lang = _uiState.value.currentLanguage
        if (live.currentStepIndex + 1 >= recipe.steps.size) {
            val doneMsg = when (lang) {
                "hi" -> "बढ़िया! आपने ${recipe.name} के सभी कदम पूरे कर लिए हैं। आपका खाना तैयार है!"
                "mr" -> "छान! तुम्ही ${recipe.name} च्या सर्व पायऱ्या पूर्ण केल्या आहेत. तुमचे जेवण तयार आहे!"
                else -> "Congratulations! You've completed all steps for ${recipe.name}. Enjoy your meal!"
            }
            _uiState.update { state ->
                state.copy(
                    liveCooking = state.liveCooking.copy(
                        isCompleted = true,
                        isPaused = false,
                        lastAssistantReply = doneMsg,
                        statusMessage = null
                    )
                )
            }
            speechController?.speak(doneMsg, _uiState.value.currentTtsLocale)
            persistCookingSession()
            return
        }

        val nextIdx = live.currentStepIndex + 1
        _uiState.update { state ->
            state.copy(
                currentStepIndex = nextIdx,
                liveCooking = state.liveCooking.copy(
                    currentStepIndex = nextIdx,
                    isPaused = false,
                    isCompleted = false,
                    completedAlertMessage = null
                )
            )
        }
        val spoken = announceStepAndAutoStartTimer(stepIndex = nextIdx, includeIntro = false, langCode = lang)
        appendLiveAssistantReply(spoken)
        persistCookingSession()
        ensureTickerRunning()
    }

    fun previousCookingStep() {
        val live = _uiState.value.liveCooking
        if (!live.isActive || live.recipe == null) return
        val prevIdx = (live.currentStepIndex - 1).coerceAtLeast(0)
        _uiState.update { state ->
            state.copy(
                currentStepIndex = prevIdx,
                liveCooking = state.liveCooking.copy(
                    currentStepIndex = prevIdx,
                    isCompleted = false,
                    isPaused = false
                )
            )
        }
        val lang = _uiState.value.currentLanguage
        val stepText = live.recipe.steps.getOrNull(prevIdx).orEmpty()
        val msg = when (lang) {
            "hi" -> "कदम ${prevIdx + 1}: $stepText"
            "mr" -> "पायरी ${prevIdx + 1}: $stepText"
            else -> "Step ${prevIdx + 1}: $stepText"
        }
        appendLiveAssistantReply(msg)
        speechController?.speak(msg, _uiState.value.currentTtsLocale)
        persistCookingSession()
    }

    fun repeatCookingStep() {
        val live = _uiState.value.liveCooking
        val recipe = live.recipe ?: return
        if (!live.isActive) return
        val idx = live.currentStepIndex.coerceIn(0, (recipe.steps.size - 1).coerceAtLeast(0))
        val stepText = recipe.steps.getOrNull(idx).orEmpty()
        val lang = _uiState.value.currentLanguage
        val msg = when (lang) {
            "hi" -> "कदम ${idx + 1}: $stepText"
            "mr" -> "पायरी ${idx + 1}: $stepText"
            else -> "Step ${idx + 1}: $stepText"
        }
        // NOTE: Do NOT call auto-start timer on repeat to guarantee zero duplicate timers.
        appendLiveAssistantReply(msg)
        speechController?.speak(msg, _uiState.value.currentTtsLocale)
    }

    fun pauseCooking() {
        val live = _uiState.value.liveCooking
        if (!live.isActive || live.isPaused) return
        speechController?.pause()
        val now = clockMs()
        val pausedTimers = live.timers.map { timer ->
            if (timer.status == CookingTimerStatus.RUNNING) {
                alarmScheduler?.cancelTimer(timer.id)
                val rem = ((timer.endTimeEpochMs - now + 999L) / 1000L).toInt().coerceAtLeast(0)
                timer.copy(status = CookingTimerStatus.PAUSED, remainingSeconds = rem)
            } else timer
        }
        tickerJob?.cancel()
        val lang = _uiState.value.currentLanguage
        val msg = when (lang) {
            "hi" -> "कुकिंग रोक दी गई है। जारी रखने के लिए बोलें या रिज्यूम दबाएं।"
            "mr" -> "स्वयंपाक थांबवला आहे. पुन्हा सुरू करण्यासाठी बोला किंवा सुरू करा दाबा."
            else -> "Cooking paused. Say continue cooking or tap Resume when you're ready."
        }
        _uiState.update { state ->
            state.copy(
                liveCooking = state.liveCooking.copy(
                    isPaused = true,
                    timers = pausedTimers,
                    lastAssistantReply = msg
                )
            )
        }
        persistCookingSession()
    }

    fun resumeCooking() {
        val live = _uiState.value.liveCooking
        if (!live.isActive) return
        val now = clockMs()
        val recipeName = live.recipe?.name ?: "VeggieVoice AI"
        var usedFallback = live.exactAlarmFallbackActive
        val resumedTimers = live.timers.map { timer ->
            if (timer.status == CookingTimerStatus.PAUSED && timer.remainingSeconds > 0) {
                val updated = timer.copy(
                    status = CookingTimerStatus.RUNNING,
                    endTimeEpochMs = now + timer.remainingSeconds * 1000L
                )
                val sched = alarmScheduler?.scheduleTimer(updated, recipeName)
                if (sched?.usedExactFallback == true) usedFallback = true
                updated
            } else timer
        }
        _uiState.update { state ->
            state.copy(
                liveCooking = state.liveCooking.copy(
                    isPaused = false,
                    timers = resumedTimers,
                    exactAlarmFallbackActive = usedFallback
                )
            )
        }
        persistCookingSession()
        ensureTickerRunning()
        repeatCookingStep()
    }

    fun stopCooking() {
        val live = _uiState.value.liveCooking
        tickerJob?.cancel()
        speechController?.stop()
        alarmScheduler?.stopAlarmNow()
        alarmScheduler?.cancelAll(live.timers.map { it.id })
        sessionStorage?.clear()
        _uiState.update { state ->
            state.copy(liveCooking = LiveCookingState())
        }
    }

    /**
     * Silences an actively ringing alarm and vibration immediately without advancing the step.
     */
    fun silenceAlarm() {
        val live = _uiState.value.liveCooking
        alarmScheduler?.stopAlarmNow()
        live.completedTimerId?.let { alarmScheduler?.cancelTimer(it) }
        live.timers.filter { it.status == CookingTimerStatus.COMPLETED }.forEach {
            alarmScheduler?.cancelTimer(it.id)
        }
    }

    /**
     * Silences any active alarm ringtone, cancels pending/completed alarm notifications
     * for the finished timer, clears the step-done prompt, and moves to the next step.
     */
    fun confirmStepDone() {
        val live = _uiState.value.liveCooking
        alarmScheduler?.stopAlarmNow()
        live.completedTimerId?.let { alarmScheduler?.cancelTimer(it) }
        live.timers
            .filter { it.stepIndex == live.currentStepIndex || it.status == CookingTimerStatus.COMPLETED }
            .forEach { alarmScheduler?.cancelTimer(it.id) }
        _uiState.update { state ->
            state.copy(
                liveCooking = state.liveCooking.copy(
                    completedAlertMessage = null,
                    awaitingStepConfirmation = false,
                    completedTimerId = null
                )
            )
        }
        nextCookingStep()
    }

    /**
     * Silences any active alarm ringtone and starts/extends a timer for the current step
     * so the assistant stays quiet and rings again when the extra time is up.
     */
    fun extendStepTimer(extraSeconds: Int) {
        if (extraSeconds < 5) return
        alarmScheduler?.stopAlarmNow()
        val live = _uiState.value.liveCooking
        val recipe = live.recipe ?: return
        val lang = _uiState.value.currentLanguage
        val now = clockMs()
        val targetId = live.completedTimerId
        val existing = live.timers.firstOrNull { it.id == targetId }
            ?: live.timers.lastOrNull { it.stepIndex == live.currentStepIndex }
        val label = existing?.label ?: CookingStepParser.inferSuggestedDuration(live.currentStepText).label
        val nextStepText = recipe.steps.getOrNull(live.currentStepIndex + 1)
        val completionMsg = CookingStepParser.buildCompletionMessage(
            label = label,
            totalSeconds = extraSeconds,
            nextStepText = nextStepText,
            languageCode = lang
        )

        val timer = if (existing != null && existing.status != CookingTimerStatus.RUNNING) {
            alarmScheduler?.cancelTimer(existing.id)
            existing.copy(
                totalSeconds = extraSeconds,
                remainingSeconds = extraSeconds,
                endTimeEpochMs = now + extraSeconds * 1000L,
                status = CookingTimerStatus.RUNNING,
                completionMessage = completionMsg
            )
        } else {
            CookingTimer(
                id = "extend_${UUID.randomUUID().toString().take(8)}",
                label = label,
                stepIndex = live.currentStepIndex,
                totalSeconds = extraSeconds,
                remainingSeconds = extraSeconds,
                endTimeEpochMs = now + extraSeconds * 1000L,
                status = CookingTimerStatus.RUNNING,
                completionMessage = completionMsg,
                isAutoStarted = false
            )
        }

        val sched = alarmScheduler?.scheduleTimer(timer, recipe.name)
        val durSpeech = CookingStepParser.formatDurationSpeech(extraSeconds, lang)
        val reply = when (lang) {
            "hi" -> "ठीक है, $durSpeech और जोड़े गए हैं। समय पूरा होने पर मैं बताऊंगा।"
            "mr" -> "ठीक आहे, $durSpeech अधिक जोडले आहेत. वेळ झाल्यावर मी सांगेन."
            else -> "Okay, added $durSpeech. I'll ring again when it's done."
        }

        _uiState.update { state ->
            val updatedTimers = if (state.liveCooking.timers.any { it.id == timer.id }) {
                state.liveCooking.timers.map { if (it.id == timer.id) timer else it }
            } else {
                state.liveCooking.timers + timer
            }
            state.copy(
                liveCooking = state.liveCooking.copy(
                    timers = updatedTimers,
                    completedAlertMessage = null,
                    awaitingStepConfirmation = false,
                    completedTimerId = null,
                    exactAlarmFallbackActive = state.liveCooking.exactAlarmFallbackActive || (sched?.usedExactFallback == true),
                    lastAssistantReply = reply,
                    conversation = (state.liveCooking.conversation + ConversationMessage("assistant", reply)).takeLast(20)
                )
            )
        }
        persistCookingSession()
        ensureTickerRunning()
        speechController?.speak(reply, _uiState.value.currentTtsLocale)
    }

    /**
     * Starts or replaces the current step's timer with an exact user-selected or typed duration.
     */
    fun setStepTimer(durationSeconds: Int) {
        if (durationSeconds < 5 || durationSeconds > 6 * 3600) return
        alarmScheduler?.stopAlarmNow()
        val live = _uiState.value.liveCooking
        val recipe = live.recipe ?: return
        val lang = _uiState.value.currentLanguage
        val now = clockMs()
        val label = CookingStepParser.inferSuggestedDuration(live.currentStepText).label
        val nextStepText = recipe.steps.getOrNull(live.currentStepIndex + 1)
        val completionMsg = CookingStepParser.buildCompletionMessage(
            label = label,
            totalSeconds = durationSeconds,
            nextStepText = nextStepText,
            languageCode = lang
        )

        val previousStepTimers = live.timers.filter { it.stepIndex == live.currentStepIndex }
        previousStepTimers.forEach { alarmScheduler?.cancelTimer(it.id) }

        val timer = CookingTimer(
            id = "step_${live.currentStepIndex}_${UUID.randomUUID().toString().take(8)}",
            label = label,
            stepIndex = live.currentStepIndex,
            totalSeconds = durationSeconds,
            remainingSeconds = durationSeconds,
            endTimeEpochMs = now + durationSeconds * 1000L,
            status = CookingTimerStatus.RUNNING,
            completionMessage = completionMsg,
            isAutoStarted = false
        )

        val sched = alarmScheduler?.scheduleTimer(timer, recipe.name)
        val durSpeech = CookingStepParser.formatDurationSpeech(durationSeconds, lang)
        val reply = when (lang) {
            "hi" -> "$durSpeech का $label टाइमर शुरू हो गया है। समय पूरा होने पर अलार्म बजेगा।"
            "mr" -> "$durSpeech चा $label टायमर सुरू झाला आहे. वेळ झाल्यावर अलार्म वाजेल."
            else -> "Started a $durSpeech $label timer. I'll ring the alarm when it's done."
        }

        _uiState.update { state ->
            val retainedTimers = state.liveCooking.timers.filter { it.stepIndex != live.currentStepIndex }
            state.copy(
                liveCooking = state.liveCooking.copy(
                    timers = retainedTimers + timer,
                    completedAlertMessage = null,
                    awaitingStepConfirmation = false,
                    completedTimerId = null,
                    exactAlarmFallbackActive = state.liveCooking.exactAlarmFallbackActive || (sched?.usedExactFallback == true),
                    lastAssistantReply = reply,
                    conversation = (state.liveCooking.conversation + ConversationMessage("assistant", reply)).takeLast(20)
                )
            )
        }
        persistCookingSession()
        ensureTickerRunning()
        speechController?.speak(reply, _uiState.value.currentTtsLocale)
    }

    /**
     * Starts the current step's suggested duration timer (if present and not already running).
     */
    fun startSuggestedStepTimer() {
        val live = _uiState.value.liveCooking
        if (live.recipe == null) return
        val suggested = live.suggestedStepDuration
        val autoId = CookingStepParser.autoTimerId(live.currentStepIndex, suggested.durationSeconds)
        if (live.timers.any { it.id == autoId && it.status == CookingTimerStatus.RUNNING }) return
        extendStepTimer(suggested.durationSeconds)
    }

    fun startManualTimer(durationSeconds: Int, label: String = "Manual timer"): CookingTimer? {
        if (durationSeconds < 5) return null
        val live = _uiState.value.liveCooking
        val recipe = live.recipe ?: return null
        val lang = _uiState.value.currentLanguage
        val now = clockMs()
        val nextStepText = recipe.steps.getOrNull(live.currentStepIndex + 1)
        val completionMsg = CookingStepParser.buildCompletionMessage(
            label = label,
            totalSeconds = durationSeconds,
            nextStepText = nextStepText,
            languageCode = lang
        )
        val timer = CookingTimer(
            id = "manual_${UUID.randomUUID().toString().take(8)}",
            label = label,
            stepIndex = live.currentStepIndex,
            totalSeconds = durationSeconds,
            remainingSeconds = durationSeconds,
            endTimeEpochMs = now + durationSeconds * 1000L,
            status = CookingTimerStatus.RUNNING,
            completionMessage = completionMsg,
            isAutoStarted = false
        )
        val sched = alarmScheduler?.scheduleTimer(timer, recipe.name)
        _uiState.update { state ->
            state.copy(
                liveCooking = state.liveCooking.copy(
                    timers = state.liveCooking.timers + timer,
                    exactAlarmFallbackActive = state.liveCooking.exactAlarmFallbackActive || (sched?.usedExactFallback == true)
                )
            )
        }
        persistCookingSession()
        ensureTickerRunning()
        return timer
    }

    fun pauseTimer(timerId: String) {
        val now = clockMs()
        var changed = false
        val updated = _uiState.value.liveCooking.timers.map { timer ->
            if (timer.id == timerId && timer.status == CookingTimerStatus.RUNNING) {
                changed = true
                alarmScheduler?.cancelTimer(timer.id)
                val rem = ((timer.endTimeEpochMs - now + 999L) / 1000L).toInt().coerceAtLeast(0)
                timer.copy(status = CookingTimerStatus.PAUSED, remainingSeconds = rem)
            } else timer
        }
        if (changed) {
            _uiState.update { it.copy(liveCooking = it.liveCooking.copy(timers = updated)) }
            persistCookingSession()
        }
    }

    fun resumeTimer(timerId: String) {
        val recipeName = _uiState.value.liveCooking.recipe?.name ?: "VeggieVoice AI"
        val now = clockMs()
        var usedFallback = _uiState.value.liveCooking.exactAlarmFallbackActive
        var changed = false
        val updated = _uiState.value.liveCooking.timers.map { timer ->
            if (timer.id == timerId && timer.status == CookingTimerStatus.PAUSED && timer.remainingSeconds > 0) {
                changed = true
                val resumed = timer.copy(
                    status = CookingTimerStatus.RUNNING,
                    endTimeEpochMs = now + timer.remainingSeconds * 1000L
                )
                val sched = alarmScheduler?.scheduleTimer(resumed, recipeName)
                if (sched?.usedExactFallback == true) usedFallback = true
                resumed
            } else timer
        }
        if (changed) {
            _uiState.update {
                it.copy(
                    liveCooking = it.liveCooking.copy(
                        timers = updated,
                        exactAlarmFallbackActive = usedFallback
                    )
                )
            }
            persistCookingSession()
            ensureTickerRunning()
        }
    }

    fun resetTimer(timerId: String) {
        val recipeName = _uiState.value.liveCooking.recipe?.name ?: "VeggieVoice AI"
        val now = clockMs()
        var changed = false
        val updated = _uiState.value.liveCooking.timers.map { timer ->
            if (timer.id == timerId) {
                changed = true
                alarmScheduler?.cancelTimer(timer.id)
                val reset = timer.copy(
                    status = CookingTimerStatus.RUNNING,
                    remainingSeconds = timer.totalSeconds,
                    endTimeEpochMs = now + timer.totalSeconds * 1000L
                )
                alarmScheduler?.scheduleTimer(reset, recipeName)
                reset
            } else timer
        }
        if (changed) {
            _uiState.update {
                it.copy(
                    liveCooking = it.liveCooking.copy(
                        timers = updated,
                        completedAlertMessage = null
                    )
                )
            }
            persistCookingSession()
            ensureTickerRunning()
        }
    }

    fun cancelTimer(timerId: String) {
        alarmScheduler?.cancelTimer(timerId)
        _uiState.update { state ->
            state.copy(
                liveCooking = state.liveCooking.copy(
                    timers = state.liveCooking.timers.filterNot { it.id == timerId }
                )
            )
        }
        persistCookingSession()
    }

    fun dismissTimerAlert() {
        _uiState.update { it.copy(liveCooking = it.liveCooking.copy(completedAlertMessage = null)) }
    }

    fun onNotificationPermissionDenied() {
        _uiState.update {
            it.copy(liveCooking = it.liveCooking.copy(notificationPermissionDenied = true))
        }
    }

    fun onNotificationPermissionGranted() {
        _uiState.update {
            it.copy(liveCooking = it.liveCooking.copy(notificationPermissionDenied = false))
        }
    }

    fun onLiveRecordingStarted() {
        speechController?.stop()
        _uiState.update { state ->
            state.copy(
                liveCooking = state.liveCooking.copy(
                    isRecordingCommand = true,
                    isProcessingCommand = false,
                    statusMessage = "Listening... Say 'Done', 'Repeat', 'Set timer', or ask a question.",
                    error = null
                )
            )
        }
    }

    fun onLiveRecordingError(message: String) {
        _uiState.update { state ->
            state.copy(
                liveCooking = state.liveCooking.copy(
                    isRecordingCommand = false,
                    isProcessingCommand = false,
                    statusMessage = null,
                    error = message
                )
            )
        }
    }

    fun transcribeLiveCookingCommand(audioFile: File?) {
        if (audioFile == null || !audioFile.exists() || audioFile.length() == 0L) {
            _uiState.update { state ->
                state.copy(
                    liveCooking = state.liveCooking.copy(
                        isRecordingCommand = false,
                        isProcessingCommand = false,
                        statusMessage = null,
                        error = "No speech captured. Please tap the mic and try again."
                    )
                )
            }
            return
        }

        val sttService = speechToTextService
        if (sttService == null) {
            audioFile.delete()
            _uiState.update { state ->
                state.copy(
                    liveCooking = state.liveCooking.copy(
                        isRecordingCommand = false,
                        isProcessingCommand = false,
                        error = "Speech-to-text service is not configured."
                    )
                )
            }
            return
        }

        _uiState.update { state ->
            state.copy(
                liveCooking = state.liveCooking.copy(
                    isRecordingCommand = false,
                    isProcessingCommand = true,
                    statusMessage = "Transcribing command...",
                    error = null
                )
            )
        }

        viewModelScope.launch(dispatcher) {
            val result = try {
                sttService.transcribeAudio(audioFile)
            } finally {
                audioFile.delete()
            }

            result.fold(
                onSuccess = { sttResult ->
                    val transcript = sttResult.transcript.trim()
                    if (transcript.isEmpty()) {
                        _uiState.update { state ->
                            state.copy(
                                liveCooking = state.liveCooking.copy(
                                    isProcessingCommand = false,
                                    statusMessage = null,
                                    error = "I didn't catch that. Please try speaking again."
                                )
                            )
                        }
                        return@fold
                    }
                    handleLiveVoiceCommand(transcript, sttResult.detectedLanguageCode)
                },
                onFailure = { err ->
                    _uiState.update { state ->
                        state.copy(
                            liveCooking = state.liveCooking.copy(
                                isProcessingCommand = false,
                                statusMessage = null,
                                error = err.message ?: "Could not transcribe voice command."
                            )
                        )
                    }
                }
            )
        }
    }

    fun handleLiveVoiceCommand(
        transcript: String,
        sttLanguageCode: String? = null
    ) {
        val cleaned = transcript.trim()
        if (cleaned.isEmpty()) return

        val detected = LanguageUtils.detectLanguage(
            text = cleaned,
            sttLanguageCode = sttLanguageCode,
            fallbackLanguage = _uiState.value.currentLanguage
        )
        _uiState.update { state ->
            state.copy(
                currentLanguage = detected.code,
                currentLanguageName = detected.displayName,
                currentTtsLocale = detected.ttsLocaleTag,
                liveCooking = state.liveCooking.copy(
                    lastTranscript = cleaned,
                    isProcessingCommand = false,
                    statusMessage = null,
                    error = null,
                    conversation = (state.liveCooking.conversation + ConversationMessage("user", cleaned)).takeLast(20)
                )
            )
        }

        when (val cmd = CookingStepParser.parseVoiceCommand(cleaned)) {
            is LiveVoiceCommand.Done -> confirmStepDone()
            is LiveVoiceCommand.PreviousStep -> previousCookingStep()
            is LiveVoiceCommand.Repeat -> repeatCookingStep()
            is LiveVoiceCommand.PauseCooking -> pauseCooking()
            is LiveVoiceCommand.ResumeCooking -> resumeCooking()
            is LiveVoiceCommand.StopCooking -> stopCooking()
            is LiveVoiceCommand.SetTimer -> {
                val created = startManualTimer(cmd.durationSeconds, cmd.label)
                if (created != null) {
                    val dur = CookingStepParser.formatDurationSpeech(cmd.durationSeconds, detected.code)
                    val reply = when (detected.code) {
                        "hi" -> "आपका $dur का टाइमर शुरू हो गया है।"
                        "mr" -> "तुमचा $dur चा टायमर सुरू झाला आहे."
                        else -> "Your $dur timer has started."
                    }
                    appendLiveAssistantReply(reply)
                    speechController?.speak(reply, detected.ttsLocaleTag)
                }
            }
            is LiveVoiceCommand.TimeRemaining -> {
                reconcileActiveTimers()
                val reply = CookingStepParser.formatRemainingSpeech(_uiState.value.liveCooking.timers, detected.code)
                appendLiveAssistantReply(reply)
                speechController?.speak(reply, detected.ttsLocaleTag)
            }
            is LiveVoiceCommand.Question -> {
                viewModelScope.launch(dispatcher) {
                    answerLiveCookingQuestion(cmd.text, detected.code, detected.ttsLocaleTag, sttLanguageCode)
                }
            }
        }
    }

    private suspend fun answerLiveCookingQuestion(
        question: String,
        langCode: String,
        ttsLocale: String,
        sttLanguageCode: String?
    ) {
        val stateBefore = _uiState.value
        val live = stateBefore.liveCooking
        val recipe = live.recipe ?: return

        _uiState.update {
            it.copy(
                liveCooking = it.liveCooking.copy(
                    isProcessingCommand = true,
                    statusMessage = "Thinking..."
                )
            )
        }

        val activeTimersContext = if (live.activeTimers.isNotEmpty()) {
            val summary = live.activeTimers.joinToString(", ") { "${it.label}: ${it.formattedRemaining} left (${it.status})" }
            listOf(ConversationMessage("user", "[Context: currently on Step ${live.currentStepIndex + 1}; active timers: $summary]"))
        } else {
            listOf(ConversationMessage("user", "[Context: currently on Step ${live.currentStepIndex + 1}; no active timers]"))
        }

        val remoteResult = cookingAssistantService?.answerRecipeQuestion(
            question = question,
            recipe = recipe,
            userIngredients = stateBefore.ingredients,
            currentStepIndex = live.currentStepIndex,
            conversationHistory = activeTimersContext + live.conversation,
            language = langCode,
            sttLanguageCode = sttLanguageCode
        )

        val chatResult = remoteResult?.getOrNull()
            ?: LocalCookingAssistantFallback.answerQuestionLocally(
                question = question,
                recipe = recipe,
                currentStepIndex = live.currentStepIndex
            )

        val resolvedInfo = LanguageUtils.infoFor(chatResult.detectedLanguage ?: langCode)
        val resolvedLocale = chatResult.ttsLocale ?: resolvedInfo.ttsLocaleTag

        _uiState.update { state ->
            state.copy(
                currentLanguage = resolvedInfo.code,
                currentLanguageName = chatResult.languageName ?: resolvedInfo.displayName,
                currentTtsLocale = resolvedLocale,
                liveCooking = state.liveCooking.copy(
                    isProcessingCommand = false,
                    statusMessage = null,
                    lastAssistantReply = chatResult.answer,
                    conversation = (state.liveCooking.conversation + ConversationMessage("assistant", chatResult.answer)).takeLast(20)
                )
            )
        }
        speechController?.speak(chatResult.answer, resolvedLocale)
    }

    /**
     * Recomputes remaining time of all RUNNING timers from wall-clock deadlines.
     * Safe to call on app resume / screen rotation; never sends ticks to Gemini.
     */
    fun reconcileActiveTimers() {
        val live = _uiState.value.liveCooking
        if (!live.isActive || live.timers.isEmpty()) return
        val now = clockMs()
        val newlyCompleted = mutableListOf<CookingTimer>()

        val updatedTimers = live.timers.map { timer ->
            if (timer.status == CookingTimerStatus.RUNNING) {
                val rem = ((timer.endTimeEpochMs - now + 999L) / 1000L).toInt()
                if (rem <= 0) {
                    val finished = timer.copy(remainingSeconds = 0, status = CookingTimerStatus.COMPLETED)
                    newlyCompleted.add(finished)
                    finished
                } else {
                    timer.copy(remainingSeconds = rem)
                }
            } else timer
        }

        _uiState.update { state ->
            state.copy(liveCooking = state.liveCooking.copy(timers = updatedTimers))
        }

        if (newlyCompleted.isNotEmpty()) {
            val recipeName = live.recipe?.name ?: "VeggieVoice AI"
            newlyCompleted.forEach { finished ->
                alarmScheduler?.triggerAlarmNow(finished, recipeName)
                handleTimerCompletionAlert(finished.id, finished.completionMessage)
            }
            persistCookingSession()
        }
    }

    private fun announceStepAndAutoStartTimer(
        stepIndex: Int,
        includeIntro: Boolean,
        langCode: String
    ): String {
        val live = _uiState.value.liveCooking
        val recipe = live.recipe ?: return ""
        val stepText = recipe.steps.getOrNull(stepIndex).orEmpty()
        // Timers start only when the user taps Start, after adjusting the suggested time.
        val timerAnnouncement = ""

        val message = when (langCode) {
            "hi" -> {
                val prefix = if (includeIntro) "चलिए ${recipe.name} बनाते हैं। कदम 1: " else "कदम ${stepIndex + 1}: "
                "$prefix$stepText$timerAnnouncement"
            }
            "mr" -> {
                val prefix = if (includeIntro) "चला ${recipe.name} बनवूया. पायरी 1: " else "पायरी ${stepIndex + 1}: "
                "$prefix$stepText$timerAnnouncement"
            }
            else -> {
                val prefix = if (includeIntro) "Let's cook ${recipe.name}. Step 1: " else "Great! Step ${stepIndex + 1}: "
                "$prefix$stepText$timerAnnouncement"
            }
        }

        speechController?.speak(message, _uiState.value.currentTtsLocale)
        return message
    }

    private fun markTimerCompleted(timerId: String, message: String) {
        val live = _uiState.value.liveCooking
        val target = live.timers.firstOrNull { it.id == timerId } ?: return
        if (target.status == CookingTimerStatus.COMPLETED) return

        val updated = live.timers.map { timer ->
            if (timer.id == timerId) timer.copy(remainingSeconds = 0, status = CookingTimerStatus.COMPLETED)
            else timer
        }
        _uiState.update { state ->
            state.copy(liveCooking = state.liveCooking.copy(timers = updated))
        }
        handleTimerCompletionAlert(timerId, message.ifBlank { target.completionMessage })
        persistCookingSession()
    }

    private fun handleTimerCompletionAlert(timerId: String, message: String) {
        _uiState.update { state ->
            state.copy(
                liveCooking = state.liveCooking.copy(
                    completedAlertMessage = message,
                    awaitingStepConfirmation = true,
                    completedTimerId = timerId,
                    lastAssistantReply = message,
                    conversation = (state.liveCooking.conversation + ConversationMessage("assistant", message)).takeLast(20)
                )
            )
        }
        speechController?.speak(message, _uiState.value.currentTtsLocale)
    }

    private fun appendLiveAssistantReply(text: String) {
        _uiState.update { state ->
            state.copy(
                liveCooking = state.liveCooking.copy(
                    lastAssistantReply = text,
                    conversation = (state.liveCooking.conversation + ConversationMessage("assistant", text)).takeLast(20)
                )
            )
        }
    }

    private fun ensureTickerRunning() {
        if (!enableTicker) return
        if (tickerJob?.isActive == true) return
        tickerJob = viewModelScope.launch(dispatcher) {
            while (isActive) {
                delay(1_000L)
                val live = _uiState.value.liveCooking
                if (!live.isActive || live.timers.none { it.status == CookingTimerStatus.RUNNING }) {
                    break
                }
                reconcileActiveTimers()
            }
            tickerJob = null
        }
    }

    private fun persistCookingSession() {
        val live = _uiState.value.liveCooking
        val recipeId = live.recipe?.id ?: return
        if (!live.isActive) {
            sessionStorage?.clear()
            return
        }
        sessionStorage?.save(
            SavedCookingSession(
                recipeId = recipeId,
                currentStepIndex = live.currentStepIndex,
                isPaused = live.isPaused,
                timers = live.timers
            )
        )
    }

    private fun restoreCookingSessionIfAny() {
        val saved = sessionStorage?.load() ?: return
        val baseRecipe = remoteRecipesById[saved.recipeId] ?: recipeRepository.getRecipeById(saved.recipeId) ?: return
        val recipe = withPrepSteps(baseRecipe)
        val safeIdx = saved.currentStepIndex.coerceIn(0, (recipe.steps.size - 1).coerceAtLeast(0))
        val exactFallback = alarmScheduler?.let { !it.canScheduleExactAlarms() } ?: false

        _uiState.update { state ->
            state.copy(
                selectedRecipe = recipe,
                liveCooking = LiveCookingState(
                    isActive = true,
                    isPaused = saved.isPaused,
                    recipe = recipe,
                    currentStepIndex = safeIdx,
                    timers = saved.timers,
                    exactAlarmFallbackActive = exactFallback
                )
            )
        }
        reconcileActiveTimers()
        if (!saved.isPaused && _uiState.value.liveCooking.timers.any { it.status == CookingTimerStatus.RUNNING }) {
            ensureTickerRunning()
        }
    }

    class Factory(
        private val recipeRepository: RecipeRepository,
        private val recommendationService: RecipeRecommendationService,
        private val savedRecipesRepository: SavedRecipesRepository,
        private val speechToTextService: SpeechToTextService? = null,
        private val remoteRecommendationService: RemoteRecipeRecommender? = null,
        private val cookingAssistantService: CookingAssistantService? = null,
        private val speechController: SpeechController? = null,
        private val alarmScheduler: TimerAlarmScheduler? = null,
        private val sessionStorage: CookingSessionStorage? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return VeggieVoiceViewModel(
                recipeRepository = recipeRepository,
                recommendationService = recommendationService,
                savedRecipesRepository = savedRecipesRepository,
                speechToTextService = speechToTextService,
                remoteRecommendationService = remoteRecommendationService,
                cookingAssistantService = cookingAssistantService,
                speechController = speechController,
                alarmScheduler = alarmScheduler,
                sessionStorage = sessionStorage
            ) as T
        }
    }
}
