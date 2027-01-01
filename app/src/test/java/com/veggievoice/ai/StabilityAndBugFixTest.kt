package com.veggievoice.ai

import com.veggievoice.ai.audio.SpeechController
import com.veggievoice.ai.audio.SpeechPlaybackState
import com.veggievoice.ai.cooking.AlarmScheduleResult
import com.veggievoice.ai.cooking.CookingTimer
import com.veggievoice.ai.cooking.CookingTimerStatus
import com.veggievoice.ai.cooking.TimerAlarmScheduler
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
import com.veggievoice.ai.data.repository.LocalRecipeMatcher
import com.veggievoice.ai.data.repository.LocalRecipeRepository
import com.veggievoice.ai.viewmodel.VeggieVoiceViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext

class StabilityAndBugFixTest {

    /**
     * Minimal queue-backed dispatcher so async race tests run deterministically
     * without adding kotlinx-coroutines-test as a dependency.
     */
    private class ManualDispatcher : CoroutineDispatcher() {
        private val queue = ArrayDeque<Runnable>()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            queue.addLast(block)
        }

        fun runAll() {
            while (queue.isNotEmpty()) {
                queue.removeFirst().run()
            }
        }
    }

    private class FakeTts : SpeechController {
        private val _playbackState = MutableStateFlow(SpeechPlaybackState.IDLE)
        override val playbackState: StateFlow<SpeechPlaybackState> = _playbackState.asStateFlow()
        private val _activeText = MutableStateFlow<String?>(null)
        override val activeText: StateFlow<String?> = _activeText.asStateFlow()
        private val _currentLocaleTag = MutableStateFlow("en-IN")
        override val currentLocaleTag: StateFlow<String> = _currentLocaleTag.asStateFlow()
        private val _languageNotice = MutableStateFlow<String?>(null)
        override val languageNotice: StateFlow<String?> = _languageNotice.asStateFlow()

        val spokenTexts = mutableListOf<String>()

        override fun setLanguage(languageTag: String) {
            _currentLocaleTag.value = languageTag
        }

        override fun speak(text: String, languageTag: String?) {
            spokenTexts.add(text)
            _activeText.value = text
            _playbackState.value = SpeechPlaybackState.SPEAKING
        }

        override fun pause() {
            if (_playbackState.value == SpeechPlaybackState.SPEAKING) {
                _playbackState.value = SpeechPlaybackState.PAUSED
            }
        }

        override fun resume() {
            if (_playbackState.value == SpeechPlaybackState.PAUSED) {
                _playbackState.value = SpeechPlaybackState.SPEAKING
            }
        }

        override fun stop() {
            _playbackState.value = SpeechPlaybackState.IDLE
        }

        override fun shutdown() {
            _playbackState.value = SpeechPlaybackState.IDLE
        }
    }

    private class NoOpAlarmScheduler : TimerAlarmScheduler {
        val scheduled = mutableMapOf<String, CookingTimer>()
        override fun scheduleTimer(timer: CookingTimer, recipeName: String): AlarmScheduleResult {
            scheduled[timer.id] = timer
            return AlarmScheduleResult(scheduled = true, usedExactFallback = false)
        }
        override fun cancelTimer(timerId: String) { scheduled.remove(timerId) }
        override fun cancelAll(timerIds: Collection<String>) { timerIds.forEach { scheduled.remove(it) } }
        override fun canScheduleExactAlarms(): Boolean = true
    }

    private val timedRecipe = Recipe(
        id = "timed_curry",
        name = "Aloo Tamatar",
        description = "Potato tomato curry.",
        ingredients = listOf(RecipeIngredient("Potato", "2 medium")),
        steps = listOf("Cook onions for 5 minutes.", "Simmer for 10 minutes."),
        cookingTimeMinutes = 20,
        difficulty = Difficulty.EASY,
        servings = 2,
        category = "Curry",
        visualType = DishVisualType.CURRY
    )

    @Test
    fun `stop speaking stops speech immediately and does NOT stop running cooking timers`() {
        val tts = FakeTts()
        val alarms = NoOpAlarmScheduler()
        val repo = LocalRecipeRepository()
        val vm = VeggieVoiceViewModel(
            recipeRepository = repo,
            recommendationService = LocalRecipeMatcher(repo),
            savedRecipesRepository = InMemorySavedRecipesRepository(),
            dispatcher = Dispatchers.Unconfined,
            speechController = tts,
            alarmScheduler = alarms,
            enableTicker = false
        )

        vm.startLiveCooking(timedRecipe)
        vm.startSuggestedStepTimer()
        assertEquals(SpeechPlaybackState.SPEAKING, vm.uiState.value.ttsState)
        assertEquals(1, vm.uiState.value.liveCooking.timers.size)
        assertEquals(CookingTimerStatus.RUNNING, vm.uiState.value.liveCooking.timers.first().status)

        // Tap Stop Speaking multiple times rapidly
        vm.stopSpeech()
        vm.stopSpeech()
        assertEquals(SpeechPlaybackState.IDLE, vm.uiState.value.ttsState)
        // Cooking timer must keep running independently
        assertTrue(vm.uiState.value.liveCooking.isActive)
        assertEquals(CookingTimerStatus.RUNNING, vm.uiState.value.liveCooking.timers.first().status)
        assertEquals(1, alarms.scheduled.size)

        // New speech can play normally afterward
        vm.playSpeech("Everything looks great.")
        assertEquals(SpeechPlaybackState.SPEAKING, vm.uiState.value.ttsState)
    }

    @Test
    fun `new chat stops speech, clears all session & recipe context, resets flags, is idempotent, and preserves favourites`() {
        val tts = FakeTts()
        val repo = LocalRecipeRepository()
        val vm = VeggieVoiceViewModel(
            recipeRepository = repo,
            recommendationService = LocalRecipeMatcher(repo),
            savedRecipesRepository = InMemorySavedRecipesRepository(),
            dispatcher = Dispatchers.Unconfined,
            speechController = tts,
            enableTicker = false
        )

        // Save a favourite recipe first
        vm.toggleSaveRecipe("aloo_tamatar")
        assertTrue("aloo_tamatar" in vm.uiState.value.savedRecipeIds)

        // Populate session, recipe context, recording state, and speech
        vm.addQuickIngredient("Potato")
        vm.openRecipeDetails("aloo_tamatar")
        vm.explainSelectedRecipe()
        vm.onRecordingStarted()
        vm.playSpeech("Old reply speaking aloud")

        // Tap New Chat repeatedly
        vm.startNewConversation()
        vm.startNewConversation()
        vm.startNewConversation()

        val state = vm.uiState.value
        assertEquals(SpeechPlaybackState.IDLE, state.ttsState)
        assertTrue(state.ingredients.isEmpty())
        assertTrue(state.conversationHistory.isEmpty())
        assertTrue(state.recipeConversation.isEmpty())
        assertNull(state.selectedRecipe)
        assertNull(state.currentRecipeExplanation)
        assertNull(state.lastTranscript)
        assertNull(state.assistantReply)
        assertFalse(state.isRecording)
        assertFalse(state.isRecordingQuestion)
        assertFalse(state.isTranscribing)
        assertFalse(state.isUnderstandingRequest)
        assertFalse(state.isExplainingRecipe)
        assertFalse(state.isAnsweringFollowUp)
        assertEquals("en", state.currentLanguage)

        // Favourites MUST be preserved!
        assertTrue("aloo_tamatar" in state.savedRecipeIds)
        assertEquals(1, state.savedRecipes.size)
    }

    @Test
    fun `onRecordingCancelled clears stuck listening indicators on all screens`() {
        val repo = LocalRecipeRepository()
        val vm = VeggieVoiceViewModel(
            recipeRepository = repo,
            recommendationService = LocalRecipeMatcher(repo),
            savedRecipesRepository = InMemorySavedRecipesRepository(),
            dispatcher = Dispatchers.Unconfined,
            enableTicker = false
        )

        vm.onRecordingStarted()
        vm.onRecipeRecordingStarted()
        vm.onLiveRecordingStarted()
        assertTrue(vm.uiState.value.isRecording)
        assertTrue(vm.uiState.value.isRecordingQuestion)
        assertTrue(vm.uiState.value.liveCooking.isRecordingCommand)

        vm.onRecordingCancelled()
        assertFalse(vm.uiState.value.isRecording)
        assertFalse(vm.uiState.value.isRecordingQuestion)
        assertFalse(vm.uiState.value.liveCooking.isRecordingCommand)
    }

    @Test
    fun `stale gemini response arriving after new chat cannot overwrite clean conversation or speak`() {
        val dispatcher = ManualDispatcher()
        val deferredTurn = CompletableDeferred<Result<AssistantTurnResult>>()
        val tts = FakeTts()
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
            ): Result<AssistantTurnResult> = deferredTurn.await()

            override suspend fun explainRecipe(
                recipe: Recipe,
                userIngredients: List<String>,
                conversationHistory: List<ConversationMessage>,
                language: String?
            ): Result<AssistantExplainResult> = Result.failure(UnsupportedOperationException())

            override suspend fun answerRecipeQuestion(
                question: String,
                recipe: Recipe,
                userIngredients: List<String>,
                currentStepIndex: Int,
                conversationHistory: List<ConversationMessage>,
                language: String?,
                sttLanguageCode: String?
            ): Result<AssistantChatResult> = Result.failure(UnsupportedOperationException())
        }

        val repo = LocalRecipeRepository()
        val vm = VeggieVoiceViewModel(
            recipeRepository = repo,
            recommendationService = LocalRecipeMatcher(repo),
            savedRecipesRepository = InMemorySavedRecipesRepository(),
            dispatcher = dispatcher,
            cookingAssistantService = fakeAssistant,
            speechController = tts,
            enableTicker = false
        )

        // Launch slow request, then immediately tap New Chat
        vm.submitAssistantMessage("I have potato and onion.")
        dispatcher.runAll()
        assertTrue(vm.uiState.value.isUnderstandingRequest)

        vm.startNewConversation()
        dispatcher.runAll()
        assertFalse(vm.uiState.value.isUnderstandingRequest)

        // Now the stale response resolves from the old chat
        deferredTurn.complete(
            Result.success(
                AssistantTurnResult(
                    reply = "STALE OLD REPLY",
                    ingredients = listOf("Potato", "Onion"),
                    excludedIngredients = emptyList(),
                    preferences = emptyList(),
                    cookingTimeMinutes = 20,
                    shouldRecommend = true,
                    recommendations = listOf(RecipeMatch(timedRecipe, listOf("Potato"), emptyList()))
                )
            )
        )
        dispatcher.runAll()

        // Must NOT leak into the new clean chat or speak aloud!
        assertNull(vm.uiState.value.assistantReply)
        assertTrue(vm.uiState.value.ingredients.isEmpty())
        assertTrue(vm.uiState.value.conversationHistory.isEmpty())
        assertTrue(tts.spokenTexts.none { it.contains("STALE OLD REPLY") })
    }
}
