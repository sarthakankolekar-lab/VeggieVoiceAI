package com.veggievoice.ai

import com.veggievoice.ai.data.repository.InMemorySavedRecipesRepository
import com.veggievoice.ai.data.repository.LocalRecipeMatcher
import com.veggievoice.ai.data.repository.LocalRecipeRepository
import com.veggievoice.ai.data.repository.SpeechToTextResult
import com.veggievoice.ai.data.repository.SpeechToTextService
import com.veggievoice.ai.viewmodel.VeggieVoiceViewModel
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

class RecipeMatcherAndViewModelTest {

    private fun createViewModel(
        sttService: SpeechToTextService? = null
    ): VeggieVoiceViewModel {
        val repo = LocalRecipeRepository()
        val matcher = LocalRecipeMatcher(repo)
        val savedRepo = InMemorySavedRecipesRepository()
        return VeggieVoiceViewModel(repo, matcher, savedRepo, sttService, Dispatchers.Unconfined)
    }

    @Test
    fun `adding and removing ingredients updates state without duplicates`() {
        val vm = createViewModel()
        vm.onIngredientInputChanged("Potato, tomato, onion and capsicum")
        vm.addIngredientsFromInput()

        assertEquals(listOf("Potato", "Tomato", "Onion", "Capsicum"), vm.uiState.value.ingredients)
        assertEquals("", vm.uiState.value.ingredientInput)
        assertNull(vm.uiState.value.inputError)

        // Adding duplicate (plural/lowercase) should not duplicate
        vm.onIngredientInputChanged("potatoes")
        vm.addIngredientsFromInput()
        assertEquals(4, vm.uiState.value.ingredients.size)

        // Removing an ingredient
        vm.removeIngredient("Onion")
        assertEquals(listOf("Potato", "Tomato", "Capsicum"), vm.uiState.value.ingredients)
    }

    @Test
    fun `empty input sets validation error and blocks search`() {
        val vm = createViewModel()

        vm.onIngredientInputChanged("   ")
        vm.addIngredientsFromInput()
        assertNotNull(vm.uiState.value.inputError)

        val navigated = vm.findRecipes()
        assertFalse(navigated)
        assertNotNull(vm.uiState.value.inputError)
    }

    @Test
    fun `matching prioritizes more matched ingredients and respects cooking time`() {
        val repo = LocalRecipeRepository()
        val matcher = LocalRecipeMatcher(repo)

        val matchesUnder30 = matcher.findMatchingRecipes(
            availableIngredients = listOf("Potato", "Tomato", "Onion", "Capsicum"),
            maxCookingTimeMinutes = 30
        )

        assertTrue(matchesUnder30.isNotEmpty())
        assertTrue(matchesUnder30.all { it.recipe.cookingTimeMinutes <= 30 })

        // Top results should have high match count and sorted descending by matchedCount
        for (i in 0 until matchesUnder30.size - 1) {
            val current = matchesUnder30[i]
            val next = matchesUnder30[i + 1]
            assertTrue(
                current.matchedCount > next.matchedCount ||
                    (current.matchedCount == next.matchedCount && current.missingCount <= next.missingCount)
            )
        }

        // Verify missing ingredients are populated accurately
        val first = matchesUnder30.first()
        assertEquals(first.totalIngredients, first.matchedCount + first.missingCount)
    }

    @Test
    fun `selecting cooking time and finding recipes updates results`() {
        val vm = createViewModel()
        vm.addQuickIngredient("Paneer")
        vm.addQuickIngredient("Tomato")
        vm.selectCookingTime(15)

        val ready = vm.findRecipes()
        assertTrue(ready)
        assertEquals(15, vm.uiState.value.lastSearchedTime)
        assertTrue(vm.uiState.value.searchResults.any { it.recipe.id == "paneer_bhurji" })
    }

    @Test
    fun `opening details and saving or removing recipes works`() {
        val vm = createViewModel()
        vm.openRecipeDetails("aloo_tamatar")
        assertEquals("Aloo Tamatar", vm.uiState.value.selectedRecipe?.name)

        vm.toggleSaveRecipe("aloo_tamatar")
        assertTrue("aloo_tamatar" in vm.uiState.value.savedRecipeIds)
        assertEquals(1, vm.uiState.value.savedRecipes.size)

        vm.removeSavedRecipe("aloo_tamatar")
        assertFalse("aloo_tamatar" in vm.uiState.value.savedRecipeIds)
        assertTrue(vm.uiState.value.savedRecipes.isEmpty())
    }

    @Test
    fun `voice transcription populates input for manual editing before recipe search`() {
        val fakeStt = object : SpeechToTextService {
            override suspend fun transcribeAudio(audioFile: File): Result<SpeechToTextResult> {
                return Result.success(
                    SpeechToTextResult(
                        transcript = "Potato, tomato, onion",
                        detectedLanguageCode = "en-IN"
                    )
                )
            }
        }
        val vm = createViewModel(sttService = fakeStt)
        val tempAudio = File.createTempFile("test_voice", ".wav").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4))
        }

        vm.onRecordingStarted()
        assertTrue(vm.uiState.value.isRecording)

        vm.transcribeRecordedAudio(tempAudio)
        assertFalse(vm.uiState.value.isRecording)
        assertFalse(vm.uiState.value.isTranscribing)
        assertEquals("Potato, tomato, onion", vm.uiState.value.ingredientInput)
        assertNull(vm.uiState.value.voiceError)

        // User manually edits transcript before searching
        vm.onIngredientInputChanged("${vm.uiState.value.ingredientInput}, capsicum")
        val ready = vm.findRecipes()
        assertTrue(ready)
        assertEquals(listOf("Potato", "Tomato", "Onion", "Capsicum"), vm.uiState.value.ingredients)
        assertTrue(vm.uiState.value.searchResults.isNotEmpty())
    }

    @Test
    fun `voice permission denial and transcription error show clear messages`() {
        val failingStt = object : SpeechToTextService {
            override suspend fun transcribeAudio(audioFile: File): Result<SpeechToTextResult> {
                return Result.failure(IOException("Could not reach transcription server"))
            }
        }
        val vm = createViewModel(sttService = failingStt)

        vm.onMicrophonePermissionDenied()
        assertNotNull(vm.uiState.value.voiceError)
        assertTrue(vm.uiState.value.voiceError!!.contains("permission", ignoreCase = true))

        val tempAudio = File.createTempFile("test_voice_err", ".wav").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4))
        }
        vm.transcribeRecordedAudio(tempAudio)
        assertFalse(vm.uiState.value.isTranscribing)
        assertEquals("Could not reach transcription server", vm.uiState.value.voiceError)
    }
}
