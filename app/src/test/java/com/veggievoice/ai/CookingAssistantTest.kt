package com.veggievoice.ai

import com.veggievoice.ai.audio.AndroidTtsController
import com.veggievoice.ai.audio.LanguageUtils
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

        private val _currentLocaleTag = MutableStateFlow("en-IN")
        override val currentLocaleTag: StateFlow<String> = _currentLocaleTag.asStateFlow()

        private val _languageNotice = MutableStateFlow<String?>(null)
        override val languageNotice: StateFlow<String?> = _languageNotice.asStateFlow()

        val spokenHistory = mutableListOf<String>()
        val spokenLocales = mutableListOf<String?>()
        var pauseCalls = 0
        var resumeCalls = 0
        var stopCalls = 0
        var shutdownCalls = 0

        override fun setLanguage(languageTag: String) {
            _currentLocaleTag.value = languageTag
        }

        override fun speak(text: String, languageTag: String?) {
            spokenHistory.add(text)
            spokenLocales.add(languageTag)
            if (!languageTag.isNullOrBlank()) _currentLocaleTag.value = languageTag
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
                conversationHistory: List<ConversationMessage>,
                currentLanguage: String?,
                sttLanguageCode: String?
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
                conversationHistory: List<ConversationMessage>,
                language: String?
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
                conversationHistory: List<ConversationMessage>,
                language: String?,
                sttLanguageCode: String?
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
                conversationHistory: List<ConversationMessage>,
                currentLanguage: String?,
                sttLanguageCode: String?
            ): Result<AssistantTurnResult> = Result.failure(IOException("Offline"))

            override suspend fun explainRecipe(
                recipe: Recipe,
                userIngredients: List<String>,
                conversationHistory: List<ConversationMessage>,
                language: String?
            ): Result<AssistantExplainResult> = Result.failure(IOException("Offline"))

            override suspend fun answerRecipeQuestion(
                question: String,
                recipe: Recipe,
                userIngredients: List<String>,
                currentStepIndex: Int,
                conversationHistory: List<ConversationMessage>,
                language: String?,
                sttLanguageCode: String?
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

    @Test
    fun `recommendation parser reads prep time, optional ingredients, missing note, and serving suggestions`() {
        val json = """
            {
              "recommendations": [
                {
                  "id": "aloo_tamatar_masala",
                  "name": "Aloo Tamatar Masala",
                  "description": "A simple Indian potato and tomato curry.",
                  "ingredients": [
                    {"name": "Potato", "quantity": "2 medium"},
                    {"name": "Tomato", "quantity": "1 medium"},
                    {"name": "Onion", "quantity": "1 medium"},
                    {"name": "Chilli Powder", "quantity": "1/2 tsp"},
                    {"name": "Salt", "quantity": "to taste"},
                    {"name": "Water", "quantity": "as required"},
                    {"name": "Oil", "quantity": "1 tbsp (optional, only if available)"}
                  ],
                  "optional_ingredients": [
                    {"name": "Oil", "quantity": "1 tbsp (optional, only if available)"}
                  ],
                  "steps": [
                    "Wash, peel and chop the potatoes.",
                    "Cook onion until soft and add tomato, chilli powder and salt."
                  ],
                  "prep_time_minutes": 5,
                  "cooking_time_minutes": 20,
                  "difficulty": "EASY",
                  "servings": 2,
                  "serving_suggestions": "Serve hot with roti or steamed rice.",
                  "missing_note": "Oil was not listed as available, so it is marked optional.",
                  "matched_ingredients": ["Potato", "Tomato", "Onion", "Chilli Powder", "Salt"],
                  "missing_ingredients": ["Oil"]
                }
              ]
            }
        """.trimIndent()

        val parsed = com.veggievoice.ai.data.repository.RemoteRecipeRecommendationService.parseRecommendationsJson(json)
        assertEquals(1, parsed.size)
        val recipe = parsed.first().recipe
        assertEquals(5, recipe.prepTimeMinutes)
        assertEquals(20, recipe.cookingTimeMinutes)
        assertEquals("Serve hot with roti or steamed rice.", recipe.servingSuggestions)
        assertEquals("Oil was not listed as available, so it is marked optional.", recipe.missingNote)
        assertEquals(1, recipe.optionalIngredients.size)
        assertEquals("Oil", recipe.optionalIngredients.first().name)
        assertEquals(listOf("Oil"), parsed.first().missingIngredients)
    }

    @Test
    fun `language utils detect supported languages, hinglish, and devanagari danda chunking`() {
        assertEquals("en", LanguageUtils.detectLanguage("I have potato and tomato.").code)
        assertEquals("hi", LanguageUtils.detectLanguage("मेरे पास आलू, टमाटर और प्याज हैं।").code)
        assertEquals("mr", LanguageUtils.detectLanguage("माझ्याकडे बटाटा आणि कांदा आहे.").code)
        assertEquals("hinglish", LanguageUtils.detectLanguage("Mere paas aloo aur tamatar hai.").code)
        assertEquals("gu", LanguageUtils.detectLanguage("મારી પાસે બટાકા છે.").code)
        assertEquals("bn", LanguageUtils.detectLanguage("আমার কাছে আলু আছে।").code)
        assertEquals("ta", LanguageUtils.detectLanguage("என்னிடம் உருளைக்கிழங்கு உள்ளது.").code)
        assertEquals("te", LanguageUtils.detectLanguage("నా దగ్గర బంగాళాదుంప ఉంది.").code)
        assertEquals("kn", LanguageUtils.detectLanguage("ನನ್ನ ಬಳಿ ಆಲೂಗಡ್ಡೆ ಇದೆ.").code)
        assertEquals("ml", LanguageUtils.detectLanguage("എന്റെ കയ്യിൽ ഉരുളക്കിഴങ്ങുണ്ട്.").code)
        assertEquals("pa", LanguageUtils.detectLanguage("ਮੇਰੇ ਕੋਲ ਆਲੂ ਹਨ।").code)

        // Switching from Hindi back to English works cleanly
        assertEquals("en", LanguageUtils.detectLanguage("How much oil should I add?", fallbackLanguage = "hi").code)

        // TTS fallback ordering for Marathi -> Hindi -> English
        assertEquals(listOf("mr-IN", "mr", "hi-IN", "hi", "en-IN", "en"), LanguageUtils.ttsFallbackLocaleTags("mr"))

        // Devanagari danda splits sentences cleanly for Hindi/Marathi TTS pause/resume
        val hiChunks = AndroidTtsController.splitIntoSentences("आलू काट लें। टमाटर भूनें। फिर परोसें।")
        assertEquals(3, hiChunks.size)
    }

    @Test
    fun `viewmodel passes detected hindi and marathi locales to TTS and switches back to english`() {
        val fakeTts = FakeSpeechController()
        val fakeAssistant = object : CookingAssistantService {
            override suspend fun understandRequest(
                message: String,
                currentIngredients: List<String>,
                currentCookingTimeMinutes: Int,
                currentPreferences: List<String>,
                currentExcludedIngredients: List<String>,
                conversationHistory: List<ConversationMessage>,
                currentLanguage: String?,
                sttLanguageCode: String?
            ): Result<AssistantTurnResult> {
                val reply = if ("बटाटा" in message) {
                    "तुम्ही बटाट्याची भाजी बनवू शकता."
                } else {
                    "आप आलू टमाटर की सब्ज़ी बना सकते हैं।"
                }
                val lang = if ("बटाटा" in message) "mr" else "hi"
                val locale = if (lang == "mr") "mr-IN" else "hi-IN"
                return Result.success(
                    AssistantTurnResult(
                        reply = reply,
                        ingredients = listOf("Potato"),
                        excludedIngredients = emptyList(),
                        preferences = emptyList(),
                        cookingTimeMinutes = 20,
                        shouldRecommend = true,
                        recommendations = listOf(sampleRecipeMatch()),
                        detectedLanguage = lang,
                        languageName = if (lang == "mr") "Marathi" else "Hindi",
                        ttsLocale = locale
                    )
                )
            }

            override suspend fun explainRecipe(
                recipe: Recipe,
                userIngredients: List<String>,
                conversationHistory: List<ConversationMessage>,
                language: String?
            ): Result<AssistantExplainResult> = Result.success(
                AssistantExplainResult(
                    explanation = "चलिए आलू टमाटर की सब्ज़ी बनाते हैं।",
                    detectedLanguage = language,
                    languageName = "Hindi",
                    ttsLocale = "hi-IN"
                )
            )

            override suspend fun answerRecipeQuestion(
                question: String,
                recipe: Recipe,
                userIngredients: List<String>,
                currentStepIndex: Int,
                conversationHistory: List<ConversationMessage>,
                language: String?,
                sttLanguageCode: String?
            ): Result<AssistantChatResult> = Result.success(
                AssistantChatResult(
                    answer = "Add about two tablespoons of oil.",
                    detectedLanguage = "en",
                    languageName = "English",
                    ttsLocale = "en-IN"
                )
            )
        }

        val repo = LocalRecipeRepository()
        val vm = VeggieVoiceViewModel(
            recipeRepository = repo,
            recommendationService = LocalRecipeMatcher(repo),
            savedRecipesRepository = InMemorySavedRecipesRepository(),
            speechToTextService = null,
            remoteRecommendationService = null,
            dispatcher = Dispatchers.Unconfined,
            cookingAssistantService = fakeAssistant,
            speechController = fakeTts
        )

        // Hindi turn
        vm.submitAssistantMessage("मेरे पास आलू, टमाटर और प्याज हैं।")
        assertEquals("hi", vm.uiState.value.currentLanguage)
        assertEquals("hi-IN", fakeTts.spokenLocales.last())

        // Marathi turn
        vm.submitAssistantMessage("माझ्याकडे बटाटा आणि कांदा आहे.")
        assertEquals("mr", vm.uiState.value.currentLanguage)
        assertEquals("mr-IN", fakeTts.spokenLocales.last())

        // Switch to English follow-up
        vm.openRecipeDetails("aloo_tamatar_ai")
        vm.askRecipeQuestion("How much oil should I add?")
        assertEquals("en", vm.uiState.value.currentLanguage)
        assertEquals("en-IN", fakeTts.spokenLocales.last())
    }

    @Test
    fun `fallback parser extracts marathi and hindi ingredients and time from natural speech`() {
        val marathi = LocalCookingAssistantFallback.parseNaturalLanguageRequest(
            message = "माझ्याकडे बटाटे आहेत। काहीतरी खायला बनवायचं आहे, तर 20 मिनिटांमध्ये बनेल अशी dish सांग मला।",
            currentIngredients = emptyList(),
            currentCookingTimeMinutes = 30,
            currentPreferences = emptyList(),
            currentExcludedIngredients = emptyList()
        )
        assertTrue("Potato" in marathi.ingredients)
        assertEquals(20, marathi.cookingTimeMinutes)

        val hindi = LocalCookingAssistantFallback.parseNaturalLanguageRequest(
            message = "मेरे पास आलू, टमाटर और प्याज हैं। 15 मिनट में बिना प्याज के बताओ।",
            currentIngredients = emptyList(),
            currentCookingTimeMinutes = 30,
            currentPreferences = emptyList(),
            currentExcludedIngredients = emptyList()
        )
        assertTrue("Potato" in hindi.ingredients)
        assertTrue("Tomato" in hindi.ingredients)
        assertFalse("Onion" in hindi.ingredients)
        assertTrue("Onion" in hindi.excludedIngredients)
        assertEquals(15, hindi.cookingTimeMinutes)
    }
}
