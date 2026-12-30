package com.veggievoice.ai.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.veggievoice.ai.data.model.Recipe
import com.veggievoice.ai.data.model.RecipeMatch
import com.veggievoice.ai.data.repository.LocalRecipeMatcher
import com.veggievoice.ai.data.repository.RecipeRecommendationService
import com.veggievoice.ai.data.repository.RecipeRepository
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
    val voiceError: String? = null
)

class VeggieVoiceViewModel(
    private val recipeRepository: RecipeRepository,
    private val recommendationService: RecipeRecommendationService,
    private val savedRecipesRepository: SavedRecipesRepository,
    private val speechToTextService: SpeechToTextService? = null,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        VeggieVoiceUiState(
            popularRecipes = recipeRepository.getPopularRecipes()
        )
    )
    val uiState: StateFlow<VeggieVoiceUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch(dispatcher) {
            savedRecipesRepository.savedRecipeIds.collect { ids ->
                val allRecipes = recipeRepository.getAllRecipes()
                val savedList = allRecipes.filter { it.id in ids }
                _uiState.update { state ->
                    state.copy(
                        savedRecipeIds = ids,
                        savedRecipes = savedList
                    )
                }
            }
        }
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
        _uiState.update { state ->
            state.copy(
                isRecording = true,
                isTranscribing = false,
                voiceStatusMessage = "Listening... Tap Stop to transcribe",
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
                voiceStatusMessage = null,
                voiceError = "Microphone permission was denied. Please allow it or type ingredients manually."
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

    fun transcribeRecordedAudio(audioFile: File?) {
        if (audioFile == null || !audioFile.exists() || audioFile.length() == 0L) {
            _uiState.update { state ->
                state.copy(
                    isRecording = false,
                    isTranscribing = false,
                    voiceStatusMessage = null,
                    voiceError = "No audio was captured. Please hold or speak clearly and try again."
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
                    val langSuffix = sttResult.detectedLanguageCode?.let { " ($it)" }.orEmpty()
                    _uiState.update { state ->
                        val updatedInput = if (state.ingredientInput.isBlank()) {
                            sttResult.transcript
                        } else {
                            "${state.ingredientInput.trimEnd()}, ${sttResult.transcript}"
                        }
                        state.copy(
                            isTranscribing = false,
                            ingredientInput = updatedInput,
                            voiceStatusMessage = "Transcribed$langSuffix — edit if needed, then tap Add or Find Recipes.",
                            voiceError = null,
                            inputError = null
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

    fun clearAllIngredients() {
        _uiState.update { state ->
            state.copy(
                ingredients = emptyList(),
                inputError = null
            )
        }
    }

    fun selectCookingTime(minutes: Int) {
        _uiState.update { it.copy(selectedCookingTime = minutes) }
    }

    /**
     * Validates ingredients, runs local recipe matching, and returns true if ready to show results.
     */
    fun findRecipes(): Boolean {
        val pendingInput = LocalRecipeMatcher.parseIngredientInput(_uiState.value.ingredientInput)
        val combinedIngredients = mergeUniqueIngredients(_uiState.value.ingredients, pendingInput)

        if (combinedIngredients.isEmpty()) {
            _uiState.update {
                it.copy(inputError = "Add at least one ingredient to find matching recipes")
            }
            return false
        }

        val timeLimit = _uiState.value.selectedCookingTime
        val matches = recommendationService.findMatchingRecipes(
            availableIngredients = combinedIngredients,
            maxCookingTimeMinutes = timeLimit
        )

        _uiState.update { state ->
            state.copy(
                ingredients = combinedIngredients,
                ingredientInput = "",
                inputError = null,
                searchResults = matches,
                lastSearchedIngredients = combinedIngredients,
                lastSearchedTime = timeLimit
            )
        }
        return true
    }

    fun retrySearchWithTimeLimit(minutes: Int) {
        val ingredients = _uiState.value.lastSearchedIngredients.ifEmpty { _uiState.value.ingredients }
        val matches = recommendationService.findMatchingRecipes(
            availableIngredients = ingredients,
            maxCookingTimeMinutes = minutes
        )
        _uiState.update { state ->
            state.copy(
                selectedCookingTime = minutes,
                lastSearchedTime = minutes,
                searchResults = matches
            )
        }
    }

    fun openRecipeDetails(recipeId: String) {
        val recipe = recipeRepository.getRecipeById(recipeId)
        _uiState.update { it.copy(selectedRecipe = recipe) }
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
        private val speechToTextService: SpeechToTextService? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return VeggieVoiceViewModel(
                recipeRepository = recipeRepository,
                recommendationService = recommendationService,
                savedRecipesRepository = savedRecipesRepository,
                speechToTextService = speechToTextService
            ) as T
        }
    }
}
