package com.veggievoice.ai

import com.veggievoice.ai.audio.SpeechController
import com.veggievoice.ai.audio.SpeechPlaybackState
import com.veggievoice.ai.cooking.AlarmScheduleResult
import com.veggievoice.ai.cooking.CookingSessionStorage
import com.veggievoice.ai.cooking.CookingStepParser
import com.veggievoice.ai.cooking.CookingTimer
import com.veggievoice.ai.cooking.CookingTimerEventBus
import com.veggievoice.ai.cooking.CookingTimerStatus
import com.veggievoice.ai.cooking.LiveVoiceCommand
import com.veggievoice.ai.cooking.SavedCookingSession
import com.veggievoice.ai.cooking.TimerAlarmScheduler
import com.veggievoice.ai.cooking.needsTimer
import com.veggievoice.ai.cooking.withPrepSteps
import com.veggievoice.ai.data.model.Difficulty
import com.veggievoice.ai.data.model.DishVisualType
import com.veggievoice.ai.data.model.Recipe
import com.veggievoice.ai.data.model.RecipeIngredient
import com.veggievoice.ai.data.repository.AssistantChatResult
import com.veggievoice.ai.data.repository.AssistantExplainResult
import com.veggievoice.ai.data.repository.AssistantTurnResult
import com.veggievoice.ai.data.repository.ConversationMessage
import com.veggievoice.ai.data.repository.CookingAssistantService
import com.veggievoice.ai.data.repository.InMemorySavedRecipesRepository
import com.veggievoice.ai.data.repository.LocalRecipeMatcher
import com.veggievoice.ai.data.repository.LocalRecipeRepository
import com.veggievoice.ai.viewmodel.VeggieVoiceViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveCookingModeTest {

    private class FakeTts : SpeechController {
        private val _playbackState = MutableStateFlow(SpeechPlaybackState.IDLE)
        override val playbackState: StateFlow<SpeechPlaybackState> = _playbackState.asStateFlow()
        private val _activeText = MutableStateFlow<String?>(null)
        override val activeText: StateFlow<String?> = _activeText.asStateFlow()
        private val _currentLocaleTag = MutableStateFlow("en-IN")
        override val currentLocaleTag: StateFlow<String> = _currentLocaleTag.asStateFlow()
        private val _languageNotice = MutableStateFlow<String?>(null)
        override val languageNotice: StateFlow<String?> = _languageNotice.asStateFlow()

        val spoken = mutableListOf<Pair<String, String?>>()

        override fun setLanguage(languageTag: String) {
            _currentLocaleTag.value = languageTag
        }

        override fun speak(text: String, languageTag: String?) {
            spoken.add(text to languageTag)
            _activeText.value = text
            _playbackState.value = SpeechPlaybackState.SPEAKING
        }

        override fun pause() {
            _playbackState.value = SpeechPlaybackState.PAUSED
        }

        override fun resume() {
            _playbackState.value = SpeechPlaybackState.SPEAKING
        }

        override fun stop() {
            _playbackState.value = SpeechPlaybackState.IDLE
        }

        override fun shutdown() {
            _playbackState.value = SpeechPlaybackState.IDLE
        }
    }

    private class FakeAlarmScheduler(private val exactAllowed: Boolean = true) : TimerAlarmScheduler {
        val scheduled = mutableMapOf<String, CookingTimer>()
        val cancelled = mutableListOf<String>()
        var alarmTriggeredCount = 0
        var alarmStoppedCount = 0

        override fun scheduleTimer(timer: CookingTimer, recipeName: String): AlarmScheduleResult {
            scheduled[timer.id] = timer
            return AlarmScheduleResult(scheduled = true, usedExactFallback = !exactAllowed)
        }

        override fun cancelTimer(timerId: String) {
            scheduled.remove(timerId)
            cancelled.add(timerId)
        }

        override fun cancelAll(timerIds: Collection<String>) {
            timerIds.forEach { cancelTimer(it) }
        }

        override fun canScheduleExactAlarms(): Boolean = exactAllowed

        override fun triggerAlarmNow(timer: CookingTimer, recipeName: String) {
            alarmTriggeredCount++
        }

        override fun stopAlarmNow() {
            alarmStoppedCount++
        }
    }

    private class InMemorySessionStorage : CookingSessionStorage {
        var saved: SavedCookingSession? = null
        override fun save(session: SavedCookingSession) { saved = session }
        override fun load(): SavedCookingSession? = saved
        override fun clear() { saved = null }
    }

    private val testRecipe = Recipe(
        id = "aloo_tamatar_live",
        name = "Aloo Tamatar Masala",
        description = "Simple potato and tomato curry.",
        ingredients = listOf(
            RecipeIngredient("Potato", "2 medium"),
            RecipeIngredient("Tomato", "1 medium"),
            RecipeIngredient("Onion", "1 medium")
        ),
        steps = listOf(
            "Wash and peel the potatoes. Cut them into small pieces.",
            "Cook the onions for 5 minutes until soft.",
            "Simmer the curry for 10 minutes until potatoes are tender."
        ),
        cookingTimeMinutes = 20,
        difficulty = Difficulty.EASY,
        servings = 2,
        category = "Curry",
        visualType = DishVisualType.CURRY
    )

    @Test
    fun `step parser extracts durations and labels and recognizes multilingual commands`() {
        val onion = CookingStepParser.extractDuration("Cook the onions for 5 minutes until soft.")
        assertNotNull(onion)
        assertEquals(300, onion!!.durationSeconds)
        assertEquals("Onions", onion.label)

        val simmer = CookingStepParser.extractDuration("Simmer the curry for 10 minutes.")
        assertEquals(600, simmer!!.durationSeconds)
        assertEquals("Simmering", simmer.label)

        val range = CookingStepParser.extractDuration("Sauté for 5-7 minutes.")
        assertEquals(300, range!!.durationSeconds)

        val hindi = CookingStepParser.extractDuration("प्याज को 5 मिनट तक भूनें।")
        assertEquals(300, hindi!!.durationSeconds)
        assertEquals("Onions", hindi.label)

        assertNull(CookingStepParser.extractDuration("Wash and peel the potatoes."))

        // Voice commands
        assertEquals(LiveVoiceCommand.Done, CookingStepParser.parseVoiceCommand("Done."))
        assertEquals(LiveVoiceCommand.Done, CookingStepParser.parseVoiceCommand("I have finished this step"))
        assertEquals(LiveVoiceCommand.Done, CookingStepParser.parseVoiceCommand("झाले"))
        assertEquals(LiveVoiceCommand.Repeat, CookingStepParser.parseVoiceCommand("Repeat instruction"))
        assertEquals(LiveVoiceCommand.PreviousStep, CookingStepParser.parseVoiceCommand("Go back"))
        assertEquals(LiveVoiceCommand.PauseCooking, CookingStepParser.parseVoiceCommand("Pause cooking"))
        assertEquals(LiveVoiceCommand.ResumeCooking, CookingStepParser.parseVoiceCommand("Continue cooking"))
        assertEquals(LiveVoiceCommand.StopCooking, CookingStepParser.parseVoiceCommand("Stop cooking"))
        assertEquals(LiveVoiceCommand.TimeRemaining, CookingStepParser.parseVoiceCommand("How much time is left?"))
        val manual = CookingStepParser.parseVoiceCommand("Set a timer for 3 minutes.")
        assertTrue(manual is LiveVoiceCommand.SetTimer && manual.durationSeconds == 180)
        val q = CookingStepParser.parseVoiceCommand("How much water should I add?")
        assertTrue(q is LiveVoiceCommand.Question)
    }

    @Test
    fun `full live cooking flow covers auto timer, no duplicates, pause-resume, background reconcile, completion, and stop`() {
        var nowMs = 1_000_000L
        val fakeTts = FakeTts()
        val fakeAlarms = FakeAlarmScheduler(exactAllowed = false) // tests exact-alarm fallback too!
        val storage = InMemorySessionStorage()
        val repo = LocalRecipeRepository()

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
            ): Result<AssistantTurnResult> = Result.failure(UnsupportedOperationException())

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
            ): Result<AssistantChatResult> {
                return Result.success(
                    AssistantChatResult("Add about half a cup of water.", detectedLanguage = "en", ttsLocale = "en-IN")
                )
            }
        }

        val vm = VeggieVoiceViewModel(
            recipeRepository = repo,
            recommendationService = LocalRecipeMatcher(repo),
            savedRecipesRepository = InMemorySavedRecipesRepository(),
            speechToTextService = null,
            remoteRecommendationService = null,
            dispatcher = Dispatchers.Unconfined,
            cookingAssistantService = fakeAssistant,
            speechController = fakeTts,
            alarmScheduler = fakeAlarms,
            sessionStorage = storage,
            clockMs = { nowMs },
            enableTicker = false
        )

        // 1. Start Live Cooking -> reads Step 1 aloud, exact alarm fallback flag captured
        vm.startLiveCooking(testRecipe)
        assertTrue(vm.uiState.value.liveCooking.isActive)
        assertEquals(0, vm.uiState.value.liveCooking.currentStepIndex)
        assertTrue(vm.uiState.value.liveCooking.exactAlarmFallbackActive)
        assertTrue(fakeTts.spoken.last().first.contains("Wash and peel the potatoes"))

        // 2. Say Done -> moves to Step 2; timer waits for user to adjust & tap Start (no auto-start)
        vm.handleLiveVoiceCommand("Done")
        assertEquals(1, vm.uiState.value.liveCooking.currentStepIndex)
        assertTrue(vm.uiState.value.liveCooking.timers.isEmpty())
        assertEquals(300, vm.uiState.value.liveCooking.suggestedStepDuration.durationSeconds)
        assertEquals("Onions", vm.uiState.value.liveCooking.suggestedStepDuration.label)

        // User taps Start -> 5-minute onion timer starts
        vm.startSuggestedStepTimer()
        assertEquals(1, vm.uiState.value.liveCooking.timers.size)
        val onionTimer = vm.uiState.value.liveCooking.timers.first()
        assertEquals(300, onionTimer.totalSeconds)
        assertEquals("Onions", onionTimer.label)
        assertTrue(fakeAlarms.scheduled.containsKey(onionTimer.id))

        // 3. Repeat step -> MUST NOT create duplicate timer
        vm.handleLiveVoiceCommand("Repeat")
        assertEquals(1, vm.uiState.value.liveCooking.timers.size)

        // 4. Advance time by 3 minutes (simulates app in background) & ask remaining time
        nowMs += 180_000L
        vm.handleLiveVoiceCommand("How much time is left?")
        assertEquals(120, vm.uiState.value.liveCooking.timers.first().remainingSeconds)
        assertTrue(fakeTts.spoken.last().first.contains("2 minutes"))

        // 5. Pause & resume timer
        vm.pauseTimer(onionTimer.id)
        assertEquals(CookingTimerStatus.PAUSED, vm.uiState.value.liveCooking.timers.first().status)
        assertFalse(fakeAlarms.scheduled.containsKey(onionTimer.id))

        nowMs += 60_000L // time passes while paused -> remaining must NOT decrease
        vm.reconcileActiveTimers()
        assertEquals(120, vm.uiState.value.liveCooking.timers.first().remainingSeconds)

        vm.resumeTimer(onionTimer.id)
        assertEquals(CookingTimerStatus.RUNNING, vm.uiState.value.liveCooking.timers.first().status)
        assertTrue(fakeAlarms.scheduled.containsKey(onionTimer.id))

        // 6. Ask a live cooking question (uses Gemini with step & timer context)
        vm.handleLiveVoiceCommand("How much water should I add?")
        assertTrue(fakeTts.spoken.last().first.contains("half a cup of water"))

        // 7. Manual voice timer ("Set a timer for 3 minutes") supports multiple timers
        vm.handleLiveVoiceCommand("Set a timer for 3 minutes")
        assertEquals(2, vm.uiState.value.liveCooking.timers.size)

        // 8. Timer completion alarm event triggers spoken alert ONCE
        val spokenBefore = fakeTts.spoken.size
        CookingTimerEventBus.emit(onionTimer.id, onionTimer.completionMessage)
        assertEquals(CookingTimerStatus.COMPLETED, vm.uiState.value.liveCooking.timers.first { it.id == onionTimer.id }.status)
        assertNotNull(vm.uiState.value.liveCooking.completedAlertMessage)
        assertEquals(spokenBefore + 1, fakeTts.spoken.size)

        // Re-emitting same completion must not speak twice
        CookingTimerEventBus.emit(onionTimer.id, onionTimer.completionMessage)
        assertEquals(spokenBefore + 1, fakeTts.spoken.size)

        // 9. Stop cooking cancels all alarms and clears saved session
        vm.stopCooking()
        assertFalse(vm.uiState.value.liveCooking.isActive)
        assertTrue(fakeAlarms.scheduled.isEmpty())
        assertNull(storage.saved)
    }

    @Test
    fun `multilingual live cooking speaks instructions in hindi and marathi locales`() {
        val fakeTts = FakeTts()
        val repo = LocalRecipeRepository()
        val vm = VeggieVoiceViewModel(
            recipeRepository = repo,
            recommendationService = LocalRecipeMatcher(repo),
            savedRecipesRepository = InMemorySavedRecipesRepository(),
            dispatcher = Dispatchers.Unconfined,
            speechController = fakeTts,
            enableTicker = false
        )

        // Switch language to Hindi via natural speech, then start live cooking
        vm.handleLiveVoiceCommand("मेरे पास आलू हैं।")
        vm.startLiveCooking(testRecipe)
        assertEquals("hi-IN", fakeTts.spoken.last().second)
        assertTrue(fakeTts.spoken.last().first.contains("कदम 1"))

        // Switch to Marathi
        vm.handleLiveVoiceCommand("माझ्याकडे बटाटा आहे.")
        vm.repeatCookingStep()
        assertEquals("mr-IN", fakeTts.spoken.last().second)
        assertTrue(fakeTts.spoken.last().first.contains("पायरी 1"))
    }

    @Test
    fun `hands-free check-in lets user extend timer or tap Yes to speak next step automatically`() {
        var nowMs = 2_000_000L
        val fakeTts = FakeTts()
        val fakeAlarms = FakeAlarmScheduler(exactAllowed = true)
        val repo = LocalRecipeRepository()
        val vm = VeggieVoiceViewModel(
            recipeRepository = repo,
            recommendationService = LocalRecipeMatcher(repo),
            savedRecipesRepository = InMemorySavedRecipesRepository(),
            dispatcher = Dispatchers.Unconfined,
            speechController = fakeTts,
            alarmScheduler = fakeAlarms,
            clockMs = { nowMs },
            enableTicker = false
        )

        // Start -> Step 1 spoken (untimed)
        vm.startLiveCooking(testRecipe)
        assertFalse(vm.uiState.value.liveCooking.awaitingStepConfirmation)

        // User taps Yes, Done -> Step 2 spoken; timer does NOT auto-start until user taps Start
        vm.confirmStepDone()
        assertEquals(1, vm.uiState.value.liveCooking.currentStepIndex)
        assertNull(vm.uiState.value.liveCooking.currentStepTimer)
        assertEquals(300, vm.uiState.value.liveCooking.suggestedStepDuration.durationSeconds)

        // User starts the suggested 5-min timer
        vm.startSuggestedStepTimer()
        val onionTimer = vm.uiState.value.liveCooking.currentStepTimer!!
        assertEquals(300, onionTimer.totalSeconds)

        // Timer rings -> check-in prompt shown
        nowMs += 300_000L
        vm.reconcileActiveTimers()
        assertTrue(vm.uiState.value.liveCooking.awaitingStepConfirmation)
        assertTrue(vm.uiState.value.liveCooking.completedAlertMessage!!.contains("Tap Yes"))

        // User taps +2 min -> alarm rescheduled for 120s, check-in cleared
        vm.extendStepTimer(120)
        assertFalse(vm.uiState.value.liveCooking.awaitingStepConfirmation)
        assertEquals(120, vm.uiState.value.liveCooking.currentStepTimer!!.remainingSeconds)
        assertEquals(CookingTimerStatus.RUNNING, vm.uiState.value.liveCooking.currentStepTimer!!.status)

        // Extended timer rings again -> user says "Yes" -> moves to Step 3, speaks it, awaits manual timer Start
        nowMs += 120_000L
        vm.reconcileActiveTimers()
        assertTrue(vm.uiState.value.liveCooking.awaitingStepConfirmation)

        val stopsBeforeConfirm = fakeAlarms.alarmStoppedCount
        vm.handleLiveVoiceCommand("Yes")
        assertFalse(vm.uiState.value.liveCooking.awaitingStepConfirmation)
        assertTrue(fakeAlarms.alarmStoppedCount > stopsBeforeConfirm)
        assertFalse(fakeAlarms.scheduled.containsKey(onionTimer.id))
        assertEquals(2, vm.uiState.value.liveCooking.currentStepIndex)
        assertNull(vm.uiState.value.liveCooking.currentStepTimer)
        assertEquals(600, vm.uiState.value.liveCooking.suggestedStepDuration.durationSeconds)
        assertTrue(fakeTts.spoken.last().first.contains("Simmer the curry for 10 minutes"))
    }

    @Test
    fun `every untimed step gets a realistic suggested duration and timer completion rings alarm immediately`() {
        assertEquals(60, CookingStepParser.inferSuggestedDuration("Heat 2 tbsp oil and crackle the cumin seeds.").durationSeconds)
        assertEquals(240, CookingStepParser.inferSuggestedDuration("Saute until onions turn golden.").durationSeconds)
        assertEquals(240, CookingStepParser.inferSuggestedDuration("Cook tomatoes until soft and oil separates.").durationSeconds)
        assertEquals(180, CookingStepParser.inferSuggestedDuration("Wash, peel and chop the potatoes.").durationSeconds)
        assertEquals(720, CookingStepParser.inferSuggestedDuration("Cover and simmer for 12-15 minutes.").durationSeconds)

        var nowMs = 5_000_000L
        val fakeTts = FakeTts()
        val fakeAlarms = FakeAlarmScheduler(exactAllowed = true)
        val repo = LocalRecipeRepository()
        val vm = VeggieVoiceViewModel(
            recipeRepository = repo,
            recommendationService = LocalRecipeMatcher(repo),
            savedRecipesRepository = InMemorySavedRecipesRepository(),
            dispatcher = Dispatchers.Unconfined,
            speechController = fakeTts,
            alarmScheduler = fakeAlarms,
            clockMs = { nowMs },
            enableTicker = false
        )

        vm.startLiveCooking(testRecipe)
        // Start manual 2-minute timer on Step 1
        vm.extendStepTimer(120)
        assertEquals(120, vm.uiState.value.liveCooking.currentStepTimer!!.totalSeconds)
        assertEquals(0, fakeAlarms.alarmTriggeredCount)

        // When countdown reaches 00:00 in foreground, alarm ringtone + vibration MUST trigger!
        nowMs += 120_000L
        vm.reconcileActiveTimers()
        assertEquals(1, fakeAlarms.alarmTriggeredCount)
        assertTrue(vm.uiState.value.liveCooking.awaitingStepConfirmation)

        // Silence alarm stops ringtone immediately
        val stopsBefore = fakeAlarms.alarmStoppedCount
        vm.silenceAlarm()
        assertEquals(stopsBefore + 1, fakeAlarms.alarmStoppedCount)
    }

    @Test
    fun `smart suggestions cover chop and masala steps and custom typed timer replaces running step timer`() {
        assertEquals(180, CookingStepParser.inferSuggestedDuration("Chop onions and put in the pan.").durationSeconds)
        assertEquals("Prep & chop", CookingStepParser.inferSuggestedDuration("Chop onions and put in the pan.").label)
        assertEquals(60, CookingStepParser.inferSuggestedDuration("Add masalas and salt.").durationSeconds)
        assertEquals("Add spices", CookingStepParser.inferSuggestedDuration("Add masalas and salt.").label)
        assertEquals(180, CookingStepParser.inferSuggestedDuration("Cook the masala until oil separates.").durationSeconds)
        assertEquals(60, CookingStepParser.inferSuggestedDuration("Add water as required.").durationSeconds)

        // Custom typed duration parsing
        assertEquals(45, CookingStepParser.parseCustomDuration("0", "45"))
        assertEquals(210, CookingStepParser.parseCustomDuration("3", "30"))
        assertEquals(90, CookingStepParser.parseCustomDuration("", "90"))
        assertEquals(900, CookingStepParser.parseCustomDuration("15", ""))
        assertNull(CookingStepParser.parseCustomDuration("", ""))
        assertNull(CookingStepParser.parseCustomDuration("0", "3"))
        assertNull(CookingStepParser.parseCustomDuration("400", "0"))

        val nowMs = 6_000_000L
        val fakeTts = FakeTts()
        val fakeAlarms = FakeAlarmScheduler(exactAllowed = true)
        val repo = LocalRecipeRepository()
        val vm = VeggieVoiceViewModel(
            recipeRepository = repo,
            recommendationService = LocalRecipeMatcher(repo),
            savedRecipesRepository = InMemorySavedRecipesRepository(),
            dispatcher = Dispatchers.Unconfined,
            speechController = fakeTts,
            alarmScheduler = fakeAlarms,
            clockMs = { nowMs },
            enableTicker = false
        )

        vm.startLiveCooking(testRecipe)
        vm.setStepTimer(95) // custom typed 1m 35s
        assertEquals(95, vm.uiState.value.liveCooking.currentStepTimer!!.totalSeconds)
        assertEquals(1, vm.uiState.value.liveCooking.timers.size)

        // Editing running timer to custom typed 4m 00s replaces the existing step timer cleanly
        vm.setStepTimer(240)
        assertEquals(1, vm.uiState.value.liveCooking.timers.size)
        assertEquals(240, vm.uiState.value.liveCooking.currentStepTimer!!.totalSeconds)
        assertEquals(CookingTimerStatus.RUNNING, vm.uiState.value.liveCooking.currentStepTimer!!.status)
    }

    @Test
    fun `prep steps are prepended from fresh ingredients and never get timers`() {
        val rawRecipe = testRecipe.copy(
            ingredients = listOf(
                RecipeIngredient("Potatoes", "2 medium"),
                RecipeIngredient("Onion", "1 medium"),
                RecipeIngredient("Green peas", "1/2 cup"),
                RecipeIngredient("Turmeric powder", "1/2 tsp"),
                RecipeIngredient("Oil", "2 tbsp")
            ),
            steps = listOf("Heat oil and crackle cumin.", "Sauté onions for 4 minutes.")
        )
        val prepared = withPrepSteps(rawRecipe)
        assertEquals("Wash potatoes, onion, green peas.", prepared.steps[0])
        assertEquals("Chop potatoes (2 medium).", prepared.steps[1])
        assertEquals("Chop onion (1 medium).", prepared.steps[2])
        assertEquals("Heat oil and crackle cumin.", prepared.steps[3])
        assertEquals(5, prepared.steps.size)

        // Calling twice is idempotent and does not duplicate prep steps
        assertEquals(prepared.steps, withPrepSteps(prepared).steps)

        // Recipes that already start with Wash are left untouched
        assertEquals(testRecipe.steps, withPrepSteps(testRecipe).steps)

        // Only real cooking/waiting steps get timers
        assertFalse(needsTimer("Wash potatoes, onion."))
        assertFalse(needsTimer("Chop onion (1 medium)."))
        assertFalse(needsTimer("Add salt and mix well."))
        assertTrue(needsTimer("Heat oil and crackle cumin."))
        assertTrue(needsTimer("Sauté onions for 4 minutes."))
        assertTrue(needsTimer("Simmer the curry for 10 minutes."))
    }
}
