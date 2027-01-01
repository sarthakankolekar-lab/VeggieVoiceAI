package com.veggievoice.ai.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import com.veggievoice.ai.R
import com.veggievoice.ai.audio.SpeechPlaybackState
import com.veggievoice.ai.ui.components.GlobalStopSpeakingBar
import com.veggievoice.ai.ui.screens.HomeScreen
import com.veggievoice.ai.ui.screens.LiveCookingScreen
import com.veggievoice.ai.ui.screens.RecipeDetailsScreen
import com.veggievoice.ai.ui.screens.RecipeResultsScreen
import com.veggievoice.ai.ui.screens.SavedRecipesScreen
import com.veggievoice.ai.viewmodel.VeggieVoiceViewModel

@Composable
fun VeggieVoiceApp(
    viewModel: VeggieVoiceViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    val backStack = remember { mutableStateListOf<AppScreen>(AppScreen.Home) }
    val currentScreen = backStack.lastOrNull() ?: AppScreen.Home

    fun navigateTo(screen: AppScreen) {
        if (backStack.lastOrNull() != screen) {
            backStack.add(screen)
        }
    }

    fun switchTab(tab: AppScreen) {
        backStack.clear()
        backStack.add(tab)
    }

    fun popBack() {
        if (backStack.size > 1) {
            backStack.removeAt(backStack.lastIndex)
        }
    }

    BackHandler(enabled = backStack.size > 1) {
        popBack()
    }

    val showBottomBar = currentScreen is AppScreen.Home || currentScreen is AppScreen.Saved
    val isSpeaking = uiState.ttsState == SpeechPlaybackState.SPEAKING

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Column {
                AnimatedVisibility(visible = isSpeaking) {
                    GlobalStopSpeakingBar(
                        onStopSpeaking = viewModel::stopSpeech,
                        hasBottomNavBar = showBottomBar
                    )
                }
                if (showBottomBar) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                    NavigationBarItem(
                        selected = currentScreen is AppScreen.Home,
                        onClick = { switchTab(AppScreen.Home) },
                        icon = {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_home),
                                contentDescription = "Home"
                            )
                        },
                        label = { Text("Kitchen") }
                    )

                    NavigationBarItem(
                        selected = currentScreen is AppScreen.Saved,
                        onClick = { switchTab(AppScreen.Saved) },
                        icon = {
                            BadgedBox(
                                badge = {
                                    if (uiState.savedRecipes.isNotEmpty()) {
                                        Badge {
                                            Text(uiState.savedRecipes.size.toString())
                                        }
                                    }
                                }
                            ) {
                                Icon(
                                    painter = painterResource(
                                        id = if (currentScreen is AppScreen.Saved) {
                                            R.drawable.ic_bookmark_filled
                                        } else {
                                            R.drawable.ic_bookmark_outline
                                        }
                                    ),
                                    contentDescription = "Saved Recipes"
                                )
                            }
                        },
                        label = { Text("Saved") }
                    )
                }
            }
            }
        }
    ) { innerPadding ->
        when (currentScreen) {
            is AppScreen.Home -> {
                HomeScreen(
                    uiState = uiState,
                    onIngredientInputChange = viewModel::onIngredientInputChanged,
                    onAddIngredient = viewModel::addIngredientsFromInput,
                    onQuickAddIngredient = viewModel::addQuickIngredient,
                    onRemoveIngredient = viewModel::removeIngredient,
                    onRemovePreference = viewModel::removePreference,
                    onClearIngredients = viewModel::clearAllIngredients,
                    onSelectCookingTime = viewModel::selectCookingTime,
                    onFindRecipes = {
                        if (viewModel.findRecipes()) {
                            navigateTo(AppScreen.Results)
                        }
                    },
                    onOpenRecipeDetails = { recipeId ->
                        viewModel.openRecipeDetails(recipeId)
                        navigateTo(AppScreen.Details(recipeId))
                    },
                    onRecordingStarted = viewModel::onRecordingStarted,
                    onMicrophonePermissionDenied = viewModel::onMicrophonePermissionDenied,
                    onRecordingError = viewModel::onRecordingError,
                    onAudioRecorded = { audioFile ->
                        viewModel.transcribeRecordedAudio(
                            audioFile = audioFile,
                            onRecommendationsReady = { navigateTo(AppScreen.Results) }
                        )
                    },
                    onNewConversation = viewModel::startNewConversation,
                    onPlaySpeech = viewModel::playSpeech,
                    onPauseSpeech = viewModel::pauseSpeech,
                    onResumeSpeech = viewModel::resumeSpeech,
                    onStopSpeech = viewModel::stopSpeech,
                    onRecordingCancelled = viewModel::onRecordingCancelled,
                    onViewAllResults = { navigateTo(AppScreen.Results) },
                    modifier = Modifier.padding(innerPadding)
                )
            }

            is AppScreen.Results -> {
                RecipeResultsScreen(
                    uiState = uiState,
                    onBack = ::popBack,
                    onOpenRecipeDetails = { recipeId ->
                        viewModel.openRecipeDetails(recipeId)
                        navigateTo(AppScreen.Details(recipeId))
                    },
                    onToggleSave = viewModel::toggleSaveRecipe,
                    onRetryWithTimeLimit = viewModel::retrySearchWithTimeLimit,
                    onRecordingStarted = viewModel::onRecordingStarted,
                    onMicrophonePermissionDenied = viewModel::onMicrophonePermissionDenied,
                    onRecordingError = viewModel::onRecordingError,
                    onAudioRecorded = { audioFile ->
                        viewModel.transcribeRecordedAudio(audioFile = audioFile)
                    },
                    onPlaySpeech = viewModel::playSpeech,
                    onPauseSpeech = viewModel::pauseSpeech,
                    onResumeSpeech = viewModel::resumeSpeech,
                    onStopSpeech = viewModel::stopSpeech,
                    onRecordingCancelled = viewModel::onRecordingCancelled,
                    modifier = Modifier.padding(innerPadding)
                )
            }

            is AppScreen.Details -> {
                val recipe = uiState.selectedRecipe
                RecipeDetailsScreen(
                    recipe = recipe,
                    uiState = uiState,
                    isSaved = recipe != null && recipe.id in uiState.savedRecipeIds,
                    onBack = ::popBack,
                    onToggleSave = viewModel::toggleSaveRecipe,
                    onExplainRecipe = viewModel::explainSelectedRecipe,
                    onAskQuestion = viewModel::askRecipeQuestion,
                    onRecipeRecordingStarted = viewModel::onRecipeRecordingStarted,
                    onMicrophonePermissionDenied = viewModel::onMicrophonePermissionDenied,
                    onRecipeRecordingError = viewModel::onRecipeRecordingError,
                    onRecipeAudioRecorded = viewModel::transcribeAndAskRecipeQuestion,
                    onPlaySpeech = viewModel::playSpeech,
                    onPauseSpeech = viewModel::pauseSpeech,
                    onResumeSpeech = viewModel::resumeSpeech,
                    onStopSpeech = viewModel::stopSpeech,
                    onStartLiveCooking = {
                        if (recipe != null) {
                            viewModel.startLiveCooking(recipe)
                            navigateTo(AppScreen.LiveCooking(recipe.id))
                        }
                    },
                    onRecordingCancelled = viewModel::onRecordingCancelled,
                    modifier = Modifier.padding(innerPadding)
                )
            }

            is AppScreen.LiveCooking -> {
                LiveCookingScreen(
                    uiState = uiState,
                    onBack = ::popBack,
                    onPreviousStep = viewModel::previousCookingStep,
                    onRepeatStep = viewModel::repeatCookingStep,
                    onNextStep = viewModel::nextCookingStep,
                    onPauseCooking = viewModel::pauseCooking,
                    onResumeCooking = viewModel::resumeCooking,
                    onStopCooking = viewModel::stopCooking,
                    onPauseTimer = viewModel::pauseTimer,
                    onResumeTimer = viewModel::resumeTimer,
                    onResetTimer = viewModel::resetTimer,
                    onCancelTimer = viewModel::cancelTimer,
                    onAddQuickTimer = { secs, label -> viewModel.startManualTimer(secs, label) },
                    onDismissTimerAlert = viewModel::dismissTimerAlert,
                    onNotificationPermissionGranted = viewModel::onNotificationPermissionGranted,
                    onNotificationPermissionDenied = viewModel::onNotificationPermissionDenied,
                    onRecordingStarted = viewModel::onLiveRecordingStarted,
                    onMicrophonePermissionDenied = viewModel::onMicrophonePermissionDenied,
                    onRecordingError = viewModel::onLiveRecordingError,
                    onAudioRecorded = viewModel::transcribeLiveCookingCommand,
                    onPlaySpeech = viewModel::playSpeech,
                    onPauseSpeech = viewModel::pauseSpeech,
                    onResumeSpeech = viewModel::resumeSpeech,
                    onStopSpeech = viewModel::stopSpeech,
                    onRecordingCancelled = viewModel::onRecordingCancelled,
                    modifier = Modifier.padding(innerPadding)
                )
            }

            is AppScreen.Saved -> {
                SavedRecipesScreen(
                    savedRecipes = uiState.savedRecipes,
                    onOpenRecipeDetails = { recipeId ->
                        viewModel.openRecipeDetails(recipeId)
                        navigateTo(AppScreen.Details(recipeId))
                    },
                    onRemoveSaved = viewModel::removeSavedRecipe,
                    onExploreRecipes = { switchTab(AppScreen.Home) },
                    modifier = Modifier.padding(innerPadding)
                )
            }
        }
    }
}
