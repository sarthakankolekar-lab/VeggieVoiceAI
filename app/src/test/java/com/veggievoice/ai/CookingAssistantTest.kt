package com.veggievoice.ai

import com.veggievoice.ai.audio.AndroidTtsController
import com.veggievoice.ai.audio.SpeechController
import com.veggievoice.ai.audio.SpeechPlaybackState
import com.veggievoice.ai.data.model.Difficulty
import com.veggievoice.ai.data.model.DishVisualType
import com.veggievoice.ai.data.model.Recipe
import com.veggievoice.ai.data.model.RecipeIngredient
import com.veggievoice.ai.data.model.RecipeMatch
import com.veggievoice.ai.data.repository.AssistantChatResult
import com.veggievoice.ai.data.repository.AssistantExplainResult
import com.veggievoice.ai.data.repository.AssistantTurnResult
import com.veggievoice.ai.data.repository.ConversationMessage
import com.veggievoice.ai.data.repository.CookingAssistantService
import com.veggievoice.ai.data.repository.InMemorySavedRecipesRepository
import com.veggievoice.ai.data.repository.LocalCookingAssistantFallback
import com.veggievoice.ai.data.repository.LocalRecipeMatcher
import com.veggievoice.ai.data.repository.LocalRecipeRepository
import com.veggievoice.ai.data.repository.RemoteCookingAssistantService
import com.veggievoice.ai.data.repository.SpeechToTextResult
import com.veggievoice.ai.data.repository.SpeechToTextService
import com.veggievoice.ai.viewmodel.AssistantStatus
import com.veggievoice.ai.viewmodel.VeggieVoiceViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

class CookingAssistantTest {

    private class FakeSpeechController : SpeechController {
        private val _playbackState = MutableStateFlow(SpeechPlaybackState.IDLE)
        override val playbackState: StateFlow<SpeechPlaybackState> = _playbackState.asStateFlow()

        private val _activeText = MutableStateFlow<String?>(null)
        override val activeText: StateFlow<String?> = _activeText.asStateFlow()

        val spokenHistory = mutableListOf<String>()
        var pauseCalls = 0
        var resumeCalls = 0
        var stopCalls = 0
        var shutdownCalls = 0

        override fun speak(text: String) {
            spokenHistory.add(text)
            _activeText.value = text
            _playbackState.value = SpeechPlaybackState.SPEAKING
        }

        override fun pause() {
            pauseCalls++
            if (_playbackState.value == SpeechPlaybackState.SPEAKING) {
                _playbackState.value = SpeechPlaybackState.PAUSED
            }
        }

        override fun resume() {
            resumeCalls++
            if (_playbackState.value == SpeechPlaybackState.PAUSED) {
                _playbackState.value = SpeechPlaybackState.SPEAKING
            }
        }

        override fun stop() {
            stopCalls++
            _playbackState.value = SpeechPlaybackState.IDLE
        }

        override fun shutdown() {
            shutdownCalls++
            _playbackState.value = SpeechPlaybackState.IDLE
        }
    }

    private fun sampleRecipeMatch(): RecipeMatch = RecipeMatch(
        recipe = Recipe(
            id = "aloo_tamatar_ai",
            name = "Aloo Tamatar",
            description = "Quick potato and tomato curry.",
            ingredients = listOf(
                RecipeIngredient("Potato", "3 medium"),
                RecipeIngredient("Tomato", "2 medium"),
                RecipeIngredient("Oil", "2 tbsp")
            ),
            steps = listOf(
                "Heat oil and add cumin.",
                "Cook chopped tomatoes until soft.",
                "Add potatoes and simmer until tender."
            ),
            cookingTimeMinutes = 20,
            difficulty = Difficulty.EASY,
            servings = 3,
            category = "AI Vegetarian",
            visualType = DishVisualType.CURRY
        ),
        matchedIngredients = listOf("Potato", "Tomato"),
        missingIngredients = listOf("Oil")
    )

    @Test
    fun `assistant json parsers decode understand, explain, and chat payloads`() {
        val understandJson = """
            {
              "model": "gemini-2.5-flash",
              "reply": "You can make Aloo Tamatar in 20 minutes.",
              "ingredients": ["Potato", "Tomato"],
              "excluded_ingredients": ["Onion"],
              "preferences": ["Without onion"],
              "cooking_time_minutes": 20,
              "should_recommend": true,
              "recommendations": [
                {
                  "id": "r1",
                  "name": "Aloo Tamatar",
                  "description": "Quick curry.",
                  "ingredients": [{"name": "Potato", "quantity": "2 medium"}],
                  "steps": ["Cook potatoes."],
                  "cooking_time_minutes": 20,
                  "difficulty": "EASY",
                  "servings": 2,
                  "matched_ingredients": ["Potato"],
                  "missing_ingredients": []
                }
              ]
            }
        """.trimIndent()

        val turn = RemoteCookingAssistantService.parseUnderstandJson(understandJson)
        assertEquals(listOf("Potato", "Tomato"), turn.ingredients)
        assertEquals(listOf("Onion"), turn.excludedIngredients)
        assertEquals(listOf("Without onion"), turn.preferences)
        assertEquals(20, turn.cookingTimeMinutes)
        assertTrue(turn.shouldRecommend)
        assertEquals(1, turn.recommendations.size)

        val explain = RemoteCookingAssistantService.parseExplainJson(
            """{"explanation": "Let's make Aloo Tamatar."}"""
        )
        assertEquals("Let's make Aloo Tamatar.", explain.explanation)

        val chat = RemoteCookingAssistantService.parseChatJson(
            """{"answer": "Add two tablespoons of oil.", "next_step_index": 1}"""
        )
        assertEquals("Add two tablespoons of oil.", chat.answer)
        assertEquals(1, chat.nextStepIndex)
    }

    @Test
    fun `local fallback parser understands natural speech, additions, exclusions, and time changes`() {
        val first = LocalCookingAssistantFallback.parseNaturalLanguageRequest(
            message = "I have potatoes, tomatoes and onions. Suggest something I can cook in 20 minutes.",
            currentIngredients = emptyList(),
            currentCookingTimeMinutes = 30,
            currentPreferences = emptyList(),
            currentExcludedIngredients = emptyList()
        )
        assertTrue("Potato" in first.ingredients)
        assertTrue("Tomato" in first.ingredients)
        assertTrue("Onion" in first.ingredients)
        assertEquals(20, first.cookingTimeMinutes)

        val second = LocalCookingAssistantFallback.parseNaturalLanguageRequest(
            message = "I also have capsicum. Suggest something without onion. Actually I have only 15 minutes.",
            currentIngredients = first.ingredients,
            currentCookingTimeMinutes = first.cookingTimeMinutes,
            currentPreferences = first.preferences,
            currentExcludedIngredients = first.excludedIngredients
        )
        assertTrue("Capsicum" in second.ingredients)
        assertFalse("Onion" in second.ingredients)
        assertTrue("Onion" in second.excludedIngredients)
        assertTrue(second.preferences.any { it.contains("Without onion", ignoreCase = true) })
        assertEquals(15, second.cookingTimeMinutes)
    }

    @Test
    fun `local fallback explanation and Q&A cover quantities, garlic skip, and next step`() {
        val recipe = sampleRecipeMatch().recipe
        val explanation = LocalCookingAssistantFallback.buildSpokenExplanation(recipe)
        assertTrue(explanation.contains("Aloo Tamatar"))
        assertTrue(explanation.contains("3 medium Potato"))
        assertTrue(explanation.contains("Heat oil and add cumin"))

        val oilAnswer = LocalCookingAssistantFallback.answerQuestionLocally("How much oil should I add?", recipe, 0)
        assertTrue(oilAnswer.answer.contains("2 tbsp"))

        val garlicAnswer = LocalCookingAssistantFallback.answerQuestionLocally("Can I make it without garlic?", recipe, 0)
        assertTrue(garlicAnswer.answer.contains("skip garlic", ignoreCase = true))

        val nextStep = LocalCookingAssistantFallback.answerQuestionLocally("What should I do next?", recipe, 0)
        assertEquals(1, nextStep.nextStepIndex)
        assertTrue(nextStep.answer.contains("tomatoes", ignoreCase = true))
    }

    @Test
    fun `tts sentence splitter cleans markdown and splits long sentences cleanly`() {
        val chunks = AndroidTtsController.splitIntoSentences(
            "**First**, heat oil. Second, add tomatoes! Finally, serve warm."
        )
        assertEquals(3, chunks.size)
        assertFalse(chunks[0].contains("*"))
        assertEquals("First, heat oil.", chunks[0])
    }

    @Test
    fun `full voice-first session remembers context, explains recipe, answers follow-ups, and controls TTS`() {
        val capturedHistories = mutableListOf<List<ConversationMessage>>()
        var navigatedToResults = false

        val fakeStt = object : SpeechToTextService {
            var nextTranscript = "I have potato, tomato and onion. What can I cook in 20 minutes?"
            override suspend fun transcribeAudio(audioFile: File): Result<SpeechToTextResult> {
                return Result.success(SpeechToTextResult(nextTranscript, "en"))
            }
        }

        val fakeAssistant = object : CookingAssistantService {
            override suspend fun understandRequest(
                message: String,
                currentIngredients: List<String>,
                currentCookingTimeMinutes: Int,
                currentPreferences: List<String>,
                currentExcludedIngredients: List<String>,
                conversationHistory: List<ConversationMessage>
            ): Result<AssistantTurnResult> {
                capturedHistories.add(conversationHistory)
                return Result.success(
                    AssistantTurnResult(
                        reply = "You can make Aloo Tamatar in 20 minutes.",
                        ingredients = listOf("Potato", "Tomato", "Onion"),
                        excludedIngredients = emptyList(),
                        preferences = emptyList(),
                        cookingTimeMinutes = 20,
                        shouldRecommend = true,
                        recommendations = listOf(sampleRecipeMatch())
                    )
                )
            }

            override suspend fun explainRecipe(
                recipe: Recipe,
                userIngredients: List<String>,
                conversationHistory: List<ConversationMessage>
            ): Result<AssistantExplainResult> {
                return Result.success(
                    AssistantExplainResult("Let's make ${recipe.name}. First heat two tablespoons of oil.")
                )
            }

            override suspend fun answerRecipeQuestion(
                question: String,
                recipe: Recipe,
                userIngredients: List<String>,
                currentStepIndex: Int,
                conversationHistory: List<ConversationMessage>
            ): Result<AssistantChatResult> {
                return Result.success(
                    AssistantChatResult(
                        answer = "Now add the chopped tomatoes and cook until soft.",
                        nextStepIndex = 1
                    )
                )
            }
        }

        val fakeTts = FakeSpeechController()
        val repo = LocalRecipeRepository()
        val vm = VeggieVoiceViewModel(
            recipeRepository = repo,
            recommendationService = LocalRecipeMatcher(repo),
            savedRecipesRepository = InMemorySavedRecipesRepository(),
            speechToTextService = fakeStt,
            remoteRecommendationService = null,
            dispatcher = Dispatchers.Unconfined,
            cookingAssistantService = fakeAssistant,
            speechController = fakeTts
        )

        // Step 1: Speak ingredients
        val tempWav = File.createTempFile("vv_test", ".wav").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        vm.transcribeRecordedAudio(tempWav) { navigatedToResults = true }

        assertTrue(navigatedToResults)
        assertEquals(listOf("Potato", "Tomato", "Onion"), vm.uiState.value.ingredients)
        assertEquals(20, vm.uiState.value.selectedCookingTime)
        assertEquals(AssistantStatus.SPEAKING, vm.uiState.value.homeAssistantStatus)
        assertTrue(fakeTts.spokenHistory.last().contains("Aloo Tamatar"))

        // Step 2: Pause, Resume, Stop
        vm.pauseSpeech()
        assertEquals(SpeechPlaybackState.PAUSED, vm.uiState.value.ttsState)
        vm.resumeSpeech()
        assertEquals(SpeechPlaybackState.SPEAKING, vm.uiState.value.ttsState)
        vm.stopSpeech()
        assertEquals(SpeechPlaybackState.IDLE, vm.uiState.value.ttsState)

        // Step 3: Select dish & Explain This Recipe
        vm.openRecipeDetails("aloo_tamatar_ai")
        assertEquals("Aloo Tamatar", vm.uiState.value.selectedRecipe?.name)

        vm.explainSelectedRecipe()
        assertNotNull(vm.uiState.value.currentRecipeExplanation)
        assertTrue(fakeTts.spokenHistory.last().contains("two tablespoons of oil"))

        // Step 4: Follow-up question by voice
        fakeStt.nextTranscript = "What should I do next?"
        val followUpWav = File.createTempFile("vv_q", ".wav").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        vm.transcribeAndAskRecipeQuestion(followUpWav)

        assertEquals("What should I do next?", vm.uiState.value.lastRecipeQuestion)
        assertEquals(1, vm.uiState.value.currentStepIndex)
        assertTrue(vm.uiState.value.recipeConversation.any { it.role == "user" && it.text == "What should I do next?" })
        assertTrue(fakeTts.spokenHistory.last().contains("chopped tomatoes"))
    }

    @Test
    fun `assistant network failure falls back offline seamlessly and still speaks reply`() {
        val failingAssistant = object : CookingAssistantService {
            override suspend fun understandRequest(
                message: String,
                currentIngredients: List<String>,
                currentCookingTimeMinutes: Int,
                currentPreferences: List<String>,
                currentExcludedIngredients: List<String>,
                conversationHistory: List<ConversationMessage>
            ): Result<AssistantTurnResult> = Result.failure(IOException("Offline"))

            override suspend fun explainRecipe(
                recipe: Recipe,
                userIngredients: List<String>,
                conversationHistory: List<ConversationMessage>
            ): Result<AssistantExplainResult> = Result.failure(IOException("Offline"))

            override suspend fun answerRecipeQuestion(
                question: String,
                recipe: Recipe,
                userIngredients: List<String>,
                currentStepIndex: Int,
                conversationHistory: List<ConversationMessage>
            ): Result<AssistantChatResult> = Result.failure(IOException("Offline"))
        }

        val fakeTts = FakeSpeechController()
        val repo = LocalRecipeRepository()
        val vm = VeggieVoiceViewModel(
            recipeRepository = repo,
            recommendationService = LocalRecipeMatcher(repo),
            savedRecipesRepository = InMemorySavedRecipesRepository(),
            speechToTextService = null,
            remoteRecommendationService = null,
            dispatcher = Dispatchers.Unconfined,
            cookingAssistantService = failingAssistant,
            speechController = fakeTts
        )

        vm.submitAssistantMessage("I have potatoes and tomatoes. Cook in 30 minutes.")
        assertTrue(vm.uiState.value.isUsingLocalFallback)
        assertTrue(vm.uiState.value.searchResults.isNotEmpty())
        assertTrue(fakeTts.spokenHistory.isNotEmpty())

        vm.openRecipeDetails(vm.uiState.value.searchResults.first().recipe.id)
        vm.explainSelectedRecipe()
        assertNotNull(vm.uiState.value.currentRecipeExplanation)

        vm.askRecipeQuestion("How much oil should I add?")
        assertTrue(vm.uiState.value.recipeConversation.any { it.role == "assistant" && it.text.contains("oil", ignoreCase = true) })
    }
}
