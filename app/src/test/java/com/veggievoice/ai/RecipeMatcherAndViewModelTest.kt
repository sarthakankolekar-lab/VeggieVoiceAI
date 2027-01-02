package com.veggievoice.ai

import com.veggievoice.ai.data.model.Difficulty
import com.veggievoice.ai.data.model.DishVisualType
import com.veggievoice.ai.data.model.Recipe
import com.veggievoice.ai.data.model.RecipeIngredient
import com.veggievoice.ai.data.model.RecipeMatch
import com.veggievoice.ai.data.repository.InMemorySavedRecipesRepository
import com.veggievoice.ai.data.repository.LocalRecipeMatcher
import com.veggievoice.ai.data.repository.LocalRecipeRepository
import com.veggievoice.ai.data.repository.RemoteRecipeRecommendationService
import com.veggievoice.ai.data.repository.RemoteRecipeRecommender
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
        sttService: SpeechToTextService? = null,
        remoteRecommender: RemoteRecipeRecommender? = null
    ): VeggieVoiceViewModel {
        val repo = LocalRecipeRepository()
        val matcher = LocalRecipeMatcher(repo)
        val savedRepo = InMemorySavedRecipesRepository()
        return VeggieVoiceViewModel(repo, matcher, savedRepo, sttService, remoteRecommender, Dispatchers.Unconfined)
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

    @Test
    fun `remote recipe json parses into Android Recipe and RecipeMatch models`() {
        val sampleJson = """
            {
              "model": "gemini-3.5-flash-lite",
              "recommendations": [
                {
                  "id": "rec_001",
                  "name": "Aloo Tamatar Jhol",
                  "description": "Quick potato and tomato curry.",
                  "ingredients": [
                    {"name": "potato", "quantity": "2 medium"},
                    {"name": "tomato", "quantity": "2 medium"}
                  ],
                  "steps": ["Boil potatoes.", "Simmer with tomatoes."],
                  "cooking_time_minutes": 20,
                  "difficulty": "EASY",
                  "servings": 2,
                  "matched_ingredients": ["potato", "tomato"],
                  "missing_ingredients": ["oil"]
                }
              ]
            }
        """.trimIndent()

        val parsed = RemoteRecipeRecommendationService.parseRecommendationsJson(sampleJson)
        assertEquals(1, parsed.size)
        val match = parsed.first()
        assertEquals("rec_001", match.recipe.id)
        assertEquals("Aloo Tamatar Jhol", match.recipe.name)
        assertEquals(20, match.recipe.cookingTimeMinutes)
        assertEquals(Difficulty.EASY, match.recipe.difficulty)
        assertEquals(2, match.recipe.servings)
        assertEquals(listOf("potato", "tomato"), match.matchedIngredients)
        assertEquals(listOf("oil"), match.missingIngredients)
    }

    @Test
    fun `remote recommendation success caches recipe for details and saving`() {
        val remoteMatch = RecipeMatch(
            recipe = Recipe(
                id = "gemini_01",
                name = "Quick Onion Potato Fry",
                description = "Crispy pan-fried potatoes.",
                ingredients = listOf(RecipeIngredient("Potato", "2 medium")),
                steps = listOf("Slice and fry."),
                cookingTimeMinutes = 20,
                difficulty = Difficulty.EASY,
                servings = 2,
                category = "AI Vegetarian",
                visualType = DishVisualType.STIR_FRY
            ),
            matchedIngredients = listOf("Potato", "Onion"),
            missingIngredients = listOf("Oil")
        )
        val fakeRemote = object : RemoteRecipeRecommender {
            override suspend fun recommendRecipes(
                ingredients: List<String>,
                maxCookingTimeMinutes: Int
            ): Result<List<RecipeMatch>> = Result.success(listOf(remoteMatch))
        }

        val vm = createViewModel(remoteRecommender = fakeRemote)
        vm.addQuickIngredient("Potato")
        vm.addQuickIngredient("Onion")
        assertTrue(vm.findRecipes())

        assertFalse(vm.uiState.value.isUsingLocalFallback)
        assertEquals(1, vm.uiState.value.searchResults.size)

        vm.openRecipeDetails("gemini_01")
        assertEquals("Quick Onion Potato Fry", vm.uiState.value.selectedRecipe?.name)

        vm.toggleSaveRecipe("gemini_01")
        assertTrue(vm.uiState.value.savedRecipes.any { it.id == "gemini_01" })
    }

    @Test
    fun `remote failure falls back to LocalRecipeMatcher with fallback indicator`() {
        val failingRemote = object : RemoteRecipeRecommender {
            override suspend fun recommendRecipes(
                ingredients: List<String>,
                maxCookingTimeMinutes: Int
            ): Result<List<RecipeMatch>> = Result.failure(IOException("Render timeout"))
        }

        val vm = createViewModel(remoteRecommender = failingRemote)
        vm.addQuickIngredient("Potato")
        vm.addQuickIngredient("Tomato")
        vm.selectCookingTime(30)
        assertTrue(vm.findRecipes())

        assertTrue(vm.uiState.value.isUsingLocalFallback)
        assertNotNull(vm.uiState.value.fallbackMessage)
        assertTrue(vm.uiState.value.searchResults.isNotEmpty())
    }

    @Test
    fun `discover catalog includes aloo paratha and masala maggi and updates category`() {
        val vm = createViewModel()
        val names = vm.uiState.value.allRecipes.map { it.name }
        assertTrue(names.contains("Aloo Paratha"))
        assertTrue(names.contains("Masala Maggi"))

        assertEquals("All", vm.uiState.value.selectedCategory)
        vm.selectCategory("Breakfast")
        assertEquals("Breakfast", vm.uiState.value.selectedCategory)
    }

    @Test
    fun `submitSearchQuery routes direct dish request to assistant and finds recipe offline`() {
        val vm = createViewModel()
        vm.onIngredientInputChanged("I want to prepare aloo paratha")

        val navigatedDirectly = vm.submitSearchQuery()
        assertFalse(navigatedDirectly)
        assertTrue(vm.uiState.value.searchResults.any { it.recipe.name == "Aloo Paratha" })
        assertTrue((vm.uiState.value.assistantReply ?: "").contains("Aloo Paratha"))
        assertNull(vm.uiState.value.inputError)
    }

    @Test
    fun `remote recipe parser preserves optional image_url field`() {
        val json = """
            {
              "recommendations": [
                {
                  "id": "wiki_poha",
                  "name": "Kanda Poha",
                  "description": "Flattened rice cooked with onions and mustard seeds.",
                  "cooking_time_minutes": 15,
                  "difficulty": "Easy",
                  "servings": 2,
                  "image_url": "https://upload.wikimedia.org/wikipedia/commons/example/poha.jpg",
                  "ingredients": [{"name": "Poha", "quantity": "1 cup"}],
                  "steps": ["Rinse poha and saute with onions."],
                  "matched_ingredients": ["Onion"],
                  "missing_ingredients": ["Poha"]
                }
              ]
            }
        """.trimIndent()

        val parsed = RemoteRecipeRecommendationService.parseRecommendationsJson(json)
        assertEquals(1, parsed.size)
        assertEquals(
            "https://upload.wikimedia.org/wikipedia/commons/example/poha.jpg",
            parsed.first().recipe.imageUrl
        )
    }
}
