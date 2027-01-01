package com.veggievoice.ai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.veggievoice.ai.audio.AndroidTtsController
import com.veggievoice.ai.cooking.AndroidTimerAlarmScheduler
import com.veggievoice.ai.cooking.SharedPreferencesCookingSessionStorage
import com.veggievoice.ai.data.repository.FastApiGnaniSttService
import com.veggievoice.ai.data.repository.LocalRecipeMatcher
import com.veggievoice.ai.data.repository.LocalRecipeRepository
import com.veggievoice.ai.data.repository.RemoteCookingAssistantService
import com.veggievoice.ai.data.repository.RemoteRecipeRecommendationService
import com.veggievoice.ai.data.repository.SharedPreferencesSavedRecipesRepository
import com.veggievoice.ai.navigation.VeggieVoiceApp
import com.veggievoice.ai.ui.theme.VeggieVoiceAITheme
import com.veggievoice.ai.viewmodel.VeggieVoiceViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: VeggieVoiceViewModel by viewModels {
        val recipeRepository = LocalRecipeRepository()
        val matcher = LocalRecipeMatcher(recipeRepository)
        val savedRepository = SharedPreferencesSavedRecipesRepository(applicationContext)
        val sttService = FastApiGnaniSttService(BuildConfig.BACKEND_BASE_URL)
        val remoteRecommender = RemoteRecipeRecommendationService(BuildConfig.BACKEND_BASE_URL)
        val cookingAssistantService = RemoteCookingAssistantService(BuildConfig.BACKEND_BASE_URL)
        val ttsController = AndroidTtsController(applicationContext)
        val alarmScheduler = AndroidTimerAlarmScheduler(applicationContext)
        val sessionStorage = SharedPreferencesCookingSessionStorage(applicationContext)
        VeggieVoiceViewModel.Factory(
            recipeRepository = recipeRepository,
            recommendationService = matcher,
            savedRecipesRepository = savedRepository,
            speechToTextService = sttService,
            remoteRecommendationService = remoteRecommender,
            cookingAssistantService = cookingAssistantService,
            speechController = ttsController,
            alarmScheduler = alarmScheduler,
            sessionStorage = sessionStorage
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VeggieVoiceAITheme {
                VeggieVoiceApp(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.reconcileActiveTimers()
    }
}
