package com.veggievoice.ai.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.veggievoice.ai.audio.LanguageUtils
import com.veggievoice.ai.audio.SpeechController
import com.veggievoice.ai.audio.SpeechPlaybackState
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

enum class AssistantStatus(val label: String) {
    IDLE("Ready to listen"),
    LISTENING("Listening..."),
    PROCESSING("Processing..."),
    SPEAKING("Speaking...")
}

data class VeggieVoiceUiState(
    val ingredientInput: String = "",
    val ingredients: List<String> = emptyList(),
    val inputError: String? = null,
    val selectedCookingTime: Int = 30,
    val cookingTimeOptions: List<Int> = listOf(15, 20, 30, 45, 60),
    val popularRecipes: List<Recipe> = emptyList(),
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
    val activeSpeechText: String? = null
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
}

class VeggieVoiceViewModel(
    private val recipeRepository: RecipeRepository,
    private val recommendationService: RecipeRecommendationService,
    private val savedRecipesRepository: SavedRecipesRepository,
    private val speechToTextService: SpeechToTextService? = null,
    private val remoteRecommendationService: RemoteRecipeRecommender? = null,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val cookingAssistantService: CookingAssistantService? = null,
    private val speechController: SpeechController? = null
) : ViewModel() {

    private val remoteRecipesById = mutableMapOf<String, Recipe>()

    private val _uiState = MutableStateFlow(
        VeggieVoiceUiState(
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
    }

    override fun onCleared() {
        speechController?.shutdown()
        super.onCleared()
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
        viewModelScope.launch(dispatcher) {
            processAssistantTurn(cleaned, sttLanguageCode = null, onRecommendationsReady = onRecommendationsReady)
        }
    }

    private suspend fun processAssistantTurn(
        transcript: String,
        sttLanguageCode: String? = null,
        onRecommendationsReady: (() -> Unit)?
    ) {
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
            if (turn.shouldRecommend && turn.recommendations.isNotEmpty()) {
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
            matches = fetchedMatches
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
        matches: List<RecipeMatch>
    ): String {
        val ingSummary = ingredients.joinToString(", ")
        val exclusionClause = if (excludedIngredients.isNotEmpty()) {
            " without ${excludedIngredients.joinToString(" or ") { it.lowercase() }}"
        } else {
            ""
        }
        if (matches.isEmpty()) {
            return "I noted $ingSummary$exclusionClause within $cookingTimeMinutes minutes, but I couldn't find a match. Try allowing more cooking time or adding another ingredient."
        }
        val names = matches.take(3).joinToString(", ") { it.recipe.name }
        return "Using $ingSummary$exclusionClause in $cookingTimeMinutes minutes, you can make $names. Tap a dish to hear the full recipe."
    }

    fun startNewConversation() {
        speechController?.stop()
        speechController?.setLanguage("en-IN")
        _uiState.update { state ->
            state.copy(
                ingredients = emptyList(),
                ingredientInput = "",
                excludedIngredients = emptyList(),
                preferences = emptyList(),
                selectedCookingTime = 30,
                lastTranscript = null,
                assistantReply = null,
                conversationHistory = emptyList(),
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

        viewModelScope.launch(dispatcher) {
            val remoteResult = remote.recommendRecipes(ingredients, timeLimit)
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

        viewModelScope.launch(dispatcher) {
            val result = cookingAssistantService?.explainRecipe(
                recipe = recipe,
                userIngredients = _uiState.value.ingredients,
                conversationHistory = _uiState.value.recipeConversation,
                language = activeLang
            )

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

        viewModelScope.launch(dispatcher) {
            val result = try {
                sttService.transcribeAudio(audioFile)
            } finally {
                audioFile.delete()
            }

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
        viewModelScope.launch(dispatcher) {
            processRecipeQuestion(cleaned, sttLanguageCode = null)
        }
    }

    private suspend fun processRecipeQuestion(
        question: String,
        sttLanguageCode: String? = null
    ) {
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

    class Factory(
        private val recipeRepository: RecipeRepository,
        private val recommendationService: RecipeRecommendationService,
        private val savedRecipesRepository: SavedRecipesRepository,
        private val speechToTextService: SpeechToTextService? = null,
        private val remoteRecommendationService: RemoteRecipeRecommender? = null,
        private val cookingAssistantService: CookingAssistantService? = null,
        private val speechController: SpeechController? = null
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
                speechController = speechController
            ) as T
        }
    }
}
