package com.veggievoice.ai.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.veggievoice.ai.R
import com.veggievoice.ai.audio.WavAudioRecorder
import com.veggievoice.ai.data.model.Recipe
import com.veggievoice.ai.data.model.RecipeMatch
import com.veggievoice.ai.ui.components.AssistantStatusBadge
import com.veggievoice.ai.ui.components.CookingTimeBadge
import com.veggievoice.ai.ui.components.DifficultyBadge
import com.veggievoice.ai.ui.components.DishIllustration
import com.veggievoice.ai.ui.components.SpeechPlaybackControls
import com.veggievoice.ai.viewmodel.VeggieVoiceUiState
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RecipeResultsScreen(
    uiState: VeggieVoiceUiState,
    onBack: () -> Unit,
    onOpenRecipeDetails: (String) -> Unit,
    onToggleSave: (String) -> Unit,
    onRetryWithTimeLimit: (Int) -> Unit,
    onRecordingStarted: () -> Unit,
    onMicrophonePermissionDenied: () -> Unit,
    onRecordingError: (String) -> Unit,
    onAudioRecorded: (File) -> Unit,
    onSubmitFollowUp: (String) -> Unit,
    onPlaySpeech: (String) -> Unit,
    onPauseSpeech: () -> Unit,
    onResumeSpeech: () -> Unit,
    onStopSpeech: () -> Unit,
    onRecordingCancelled: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val recorder = remember(context) { WavAudioRecorder(context) }
    var followUpText by rememberSaveable { mutableStateOf("") }

    DisposableEffect(recorder) {
        onDispose {
            if (recorder.isRecording) {
                onRecordingCancelled()
            }
            recorder.cancelRecording()
        }
    }

    fun startRecording() {
        val started = recorder.startRecording()
        if (started) {
            onRecordingStarted()
        } else {
            onRecordingError("Could not start microphone recording.")
        }
    }

    fun stopRecording() {
        coroutineScope.launch {
            val wavFile = recorder.stopRecording()
            if (wavFile != null) {
                onAudioRecorded(wavFile)
            } else {
                onRecordingError("No audio captured. Tap the mic and speak clearly.")
            }
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startRecording() else onMicrophonePermissionDenied()
    }

    fun handleFollowUpMicClick() {
        if (uiState.isTranscribing || uiState.isUnderstandingRequest || uiState.isSearchingRecipes) return
        if (uiState.isRecording) {
            stopRecording()
        } else {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) startRecording() else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Matching Recipes",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = if (uiState.isSearchingRecipes) {
                                "Finding vegetarian matches..."
                            } else {
                                "${uiState.searchResults.size} recipes · under ${uiState.lastSearchedTime} min"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_arrow_back),
                            contentDescription = "Back"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Summary of searched pantry & active conversational assistant bar
            if (uiState.lastSearchedIngredients.isNotEmpty() || uiState.preferences.isNotEmpty()) {
                item {
                    SearchSummaryBanner(
                        ingredients = uiState.lastSearchedIngredients,
                        preferences = uiState.preferences,
                        maxTimeMinutes = uiState.lastSearchedTime
                    )
                }
            }

            if (uiState.isUsingLocalFallback && !uiState.fallbackMessage.isNullOrBlank()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = uiState.fallbackMessage,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }
            }

            item {
                ResultsVoiceFollowUpCard(
                    uiState = uiState,
                    followUpText = followUpText,
                    onFollowUpTextChange = { followUpText = it },
                    onSendFollowUp = {
                        val cleaned = followUpText.trim()
                        if (cleaned.isNotEmpty()) {
                            followUpText = ""
                            onSubmitFollowUp(cleaned)
                        }
                    },
                    onMicClick = ::handleFollowUpMicClick,
                    onPlaySpeech = onPlaySpeech,
                    onPauseSpeech = onPauseSpeech,
                    onResumeSpeech = onResumeSpeech,
                    onStopSpeech = onStopSpeech
                )
            }

            if (uiState.isSearchingRecipes) {
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator()
                            Text(
                                text = "Finding delicious vegetarian recipes...",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            } else if (uiState.searchResults.isEmpty() && uiState.assistantReply.isNullOrBlank()) {
                item {
                    EmptyResultsState(
                        selectedTime = uiState.lastSearchedTime,
                        onEditIngredients = onBack,
                        onTryMoreTime = { onRetryWithTimeLimit(60) }
                    )
                }
            } else {
                items(uiState.searchResults, key = { it.recipe.id }) { match ->
                    RecipeResultCard(
                        match = match,
                        isSaved = match.recipe.id in uiState.savedRecipeIds,
                        onClick = { onOpenRecipeDetails(match.recipe.id) },
                        onToggleSave = { onToggleSave(match.recipe.id) }
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchSummaryBanner(
    ingredients: List<String>,
    preferences: List<String>,
    maxTimeMinutes: Int
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (ingredients.isNotEmpty()) {
                Text(
                    text = "Ingredients: ${ingredients.joinToString(", ")}",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (preferences.isNotEmpty()) {
                Text(
                    text = "Preferences: ${preferences.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = "Time preference: up to $maxTimeMinutes min",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun ResultsVoiceFollowUpCard(
    uiState: VeggieVoiceUiState,
    followUpText: String,
    onFollowUpTextChange: (String) -> Unit,
    onSendFollowUp: () -> Unit,
    onMicClick: () -> Unit,
    onPlaySpeech: (String) -> Unit,
    onPauseSpeech: () -> Unit,
    onResumeSpeech: () -> Unit,
    onStopSpeech: () -> Unit
) {
    val isBusy = uiState.isTranscribing || uiState.isUnderstandingRequest || uiState.isSearchingRecipes

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (uiState.isRecording) 2.dp else 1.dp,
            color = if (uiState.isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_sparkles),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Voice Follow-Up",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                AssistantStatusBadge(status = uiState.homeAssistantStatus)
            }

            if (!uiState.assistantReply.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = uiState.assistantReply,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        SpeechPlaybackControls(
                            textToSpeak = uiState.assistantReply,
                            ttsState = uiState.ttsState,
                            activeSpeechText = uiState.activeSpeechText,
                            onPlay = onPlaySpeech,
                            onPause = onPauseSpeech,
                            onResume = onResumeSpeech,
                            onStop = onStopSpeech,
                            languageNotice = uiState.ttsLanguageNotice
                        )
                    }
                }
            }

            if (!uiState.voiceError.isNullOrBlank()) {
                Text(
                    text = uiState.voiceError,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = onMicClick,
                    enabled = !isBusy,
                    shape = CircleShape,
                    color = if (uiState.isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(
                                painter = painterResource(
                                    id = if (uiState.isRecording) R.drawable.ic_stop else R.drawable.ic_mic
                                ),
                                contentDescription = if (uiState.isRecording) "Stop recording" else "Speak follow-up",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = followUpText,
                    onValueChange = onFollowUpTextChange,
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text(
                            text = "Answer what you have, e.g. \"make it 20 min, I have tomato\"",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { onSendFollowUp() })
                )

                FilledTonalButton(
                    onClick = onSendFollowUp,
                    enabled = !isBusy && followUpText.isNotBlank(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.height(52.dp)
                ) {
                    Text("Send")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecipeResultCard(
    match: RecipeMatch,
    isSaved: Boolean,
    onClick: () -> Unit,
    onToggleSave: () -> Unit
) {
    val recipe = match.recipe

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 2.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Appetizing full-width cover dish photo
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
            ) {
                DishIllustration(
                    visualType = recipe.visualType,
                    contentDescription = recipe.name,
                    recipeId = recipe.id,
                    recipeName = recipe.name,
                    imageUrl = recipe.imageUrl,
                    iconSize = 72.dp,
                    cornerRadius = 0.dp,
                    modifier = Modifier.fillMaxSize()
                )

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .size(48.dp)
                ) {
                    IconButton(onClick = onToggleSave, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            painter = painterResource(
                                id = if (isSaved) R.drawable.ic_heart_filled else R.drawable.ic_heart_outline
                            ),
                            contentDescription = if (isSaved) "Remove from saved" else "Save recipe",
                            tint = if (isSaved) Color(0xFFE53935) else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = recipe.name,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )

                Text(
                    text = recipe.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CookingTimeBadge(minutes = recipe.cookingTimeMinutes)
                    DifficultyBadge(difficulty = recipe.difficulty)
                    if (match.totalIngredients > 0) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "${match.matchedCount}/${match.totalIngredients} matched",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                if (match.matchedIngredients.isNotEmpty() || match.missingIngredients.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        match.matchedIngredients.take(4).forEach { ing ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                            ) {
                                Text(
                                    text = ing,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        if (match.missingIngredients.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.75f)
                            ) {
                                Text(
                                    text = "Missing: ${match.missingIngredients.take(3).joinToString(", ")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = onClick,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("View & Explain Recipe")
                }
            }
        }
    }
}

@Composable
private fun EmptyResultsState(
    selectedTime: Int,
    onEditIngredients: () -> Unit,
    onTryMoreTime: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "No Vegetarian Matches Yet",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "No recipes matched under $selectedTime min. Try adding one more pantry ingredient or extending the cooking time.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onEditIngredients,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Edit Ingredients")
                }
                if (selectedTime < 60) {
                    Button(
                        onClick = onTryMoreTime,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Try 60 min")
                    }
                }
            }
        }
    }
}
