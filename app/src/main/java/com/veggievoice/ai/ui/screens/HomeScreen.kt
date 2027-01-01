package com.veggievoice.ai.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.veggievoice.ai.R
import com.veggievoice.ai.audio.WavAudioRecorder
import com.veggievoice.ai.data.model.Recipe
import com.veggievoice.ai.ui.components.AssistantStatusBadge
import com.veggievoice.ai.ui.components.CookingTimeBadge
import com.veggievoice.ai.ui.components.DifficultyBadge
import com.veggievoice.ai.ui.components.DishIllustration
import com.veggievoice.ai.ui.components.SpeechPlaybackControls
import com.veggievoice.ai.viewmodel.AssistantStatus
import com.veggievoice.ai.viewmodel.VeggieVoiceUiState
import kotlinx.coroutines.launch
import java.io.File

private val quickSuggestions = listOf("Potato", "Tomato", "Onion", "Capsicum", "Paneer", "Green Peas")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    uiState: VeggieVoiceUiState,
    onIngredientInputChange: (String) -> Unit,
    onAddIngredient: () -> Unit,
    onQuickAddIngredient: (String) -> Unit,
    onRemoveIngredient: (String) -> Unit,
    onRemovePreference: (String) -> Unit,
    onClearIngredients: () -> Unit,
    onSelectCookingTime: (Int) -> Unit,
    onFindRecipes: () -> Unit,
    onOpenRecipeDetails: (String) -> Unit,
    onRecordingStarted: () -> Unit,
    onMicrophonePermissionDenied: () -> Unit,
    onRecordingError: (String) -> Unit,
    onAudioRecorded: (File?) -> Unit,
    onNewConversation: () -> Unit,
    onPlaySpeech: (String) -> Unit,
    onPauseSpeech: () -> Unit,
    onResumeSpeech: () -> Unit,
    onStopSpeech: () -> Unit,
    onRecordingCancelled: () -> Unit = {},
    onViewAllResults: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val audioRecorder = remember(context) { WavAudioRecorder(context) }
    var showManualEntry by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(audioRecorder) {
        onDispose {
            audioRecorder.cancelRecording()
            onRecordingCancelled()
        }
    }

    fun beginRecording() {
        val started = audioRecorder.startRecording()
        if (started) {
            onRecordingStarted()
        } else {
            onRecordingError("Could not initialize microphone recording on this device.")
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            beginRecording()
        } else {
            onMicrophonePermissionDenied()
        }
    }

    fun onMicButtonClick() {
        if (uiState.isTranscribing || uiState.isUnderstandingRequest) return
        if (uiState.isRecording) {
            coroutineScope.launch {
                val recordedFile = audioRecorder.stopRecording()
                onAudioRecorded(recordedFile)
            }
        } else {
            val hasPermission = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (hasPermission) {
                beginRecording()
            } else {
                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item {
                val hasActiveChatOrState = uiState.conversationHistory.isNotEmpty() ||
                    uiState.ingredients.isNotEmpty() ||
                    uiState.preferences.isNotEmpty() ||
                    !uiState.lastTranscript.isNullOrBlank() ||
                    !uiState.assistantReply.isNullOrBlank() ||
                    uiState.isRecording ||
                    uiState.isTranscribing ||
                    uiState.isUnderstandingRequest
                BrandHeader(
                    showReset = hasActiveChatOrState,
                    onNewConversation = {
                        audioRecorder.cancelRecording()
                        onNewConversation()
                    }
                )
            }

            item {
                VoiceAssistantHeroCard(
                    uiState = uiState,
                    onMicClick = ::onMicButtonClick,
                    onPlaySpeech = onPlaySpeech,
                    onPauseSpeech = onPauseSpeech,
                    onResumeSpeech = onResumeSpeech,
                    onStopSpeech = onStopSpeech
                )
            }

            if (uiState.ingredients.isNotEmpty() || uiState.preferences.isNotEmpty()) {
                item {
                    DetectedContextCard(
                        ingredients = uiState.ingredients,
                        preferences = uiState.preferences,
                        selectedCookingTime = uiState.selectedCookingTime,
                        onRemoveIngredient = onRemoveIngredient,
                        onRemovePreference = onRemovePreference,
                        onClearAll = onClearIngredients,
                        onFindRecipes = onFindRecipes
                    )
                }
            }

            if (uiState.searchResults.isNotEmpty()) {
                item {
                    SuggestedDishesSection(
                        matches = uiState.searchResults,
                        onOpenRecipeDetails = onOpenRecipeDetails,
                        onViewAll = onViewAllResults
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Dish Recommender",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { showManualEntry = !showManualEntry }) {
                            Text(if (showManualEntry) "Show" else "Hide")
                        }
                    }

                    AnimatedVisibility(visible = !showManualEntry || uiState.inputError != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            ManualIngredientEntryCard(
                                uiState = uiState,
                                onIngredientInputChange = onIngredientInputChange,
                                onAddIngredient = onAddIngredient,
                                onQuickAddIngredient = onQuickAddIngredient
                            )

                            CookingTimeSection(
                                options = uiState.cookingTimeOptions,
                                selectedMinutes = uiState.selectedCookingTime,
                                onSelectCookingTime = onSelectCookingTime
                            )

                            Button(
                                onClick = onFindRecipes,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp),
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary
                                )
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_search),
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Find Recipes",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }
                    }
                }
            }

            item {
                PopularRecipesSection(
                    recipes = uiState.popularRecipes,
                    onOpenRecipeDetails = onOpenRecipeDetails
                )
            }

            item {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun BrandHeader(
    showReset: Boolean,
    onNewConversation: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_veggie_logo),
                        contentDescription = "VeggieVoice AI logo",
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "VeggieVoice AI",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Voice-First Cooking Assistant",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (showReset) {
            OutlinedButton(
                onClick = onNewConversation,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "New Chat",
                    maxLines = 1,
                    softWrap = false,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun VoiceAssistantHeroCard(
    uiState: VeggieVoiceUiState,
    onMicClick: () -> Unit,
    onPlaySpeech: (String) -> Unit,
    onPauseSpeech: () -> Unit,
    onResumeSpeech: () -> Unit,
    onStopSpeech: () -> Unit
) {
    val status = uiState.homeAssistantStatus
    val isBusy = uiState.isTranscribing || uiState.isUnderstandingRequest

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (uiState.isRecording) 2.dp else 1.dp,
            color = if (uiState.isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            AssistantStatusBadge(status = status)

            Text(
                text = when (status) {
                    AssistantStatus.LISTENING -> "I'm listening. Tell me what you have."
                    AssistantStatus.PROCESSING -> uiState.voiceStatusMessage ?: "Understanding your kitchen..."
                    AssistantStatus.SPEAKING -> "Speaking suggestion aloud"
                    AssistantStatus.IDLE -> "Tap the mic and speak naturally"
                },
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )

            Text(
                text = "Try: \"I have potatoes, tomatoes and onions. Suggest something I can cook in 20 minutes.\"",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(2.dp))

            Surface(
                onClick = onMicClick,
                enabled = !isBusy,
                shape = CircleShape,
                color = when {
                    uiState.isRecording -> MaterialTheme.colorScheme.errorContainer
                    isBusy -> MaterialTheme.colorScheme.surfaceVariant
                    else -> MaterialTheme.colorScheme.primary
                },
                tonalElevation = 4.dp,
                modifier = Modifier.size(92.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(34.dp),
                            strokeWidth = 3.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Icon(
                            painter = painterResource(
                                id = if (uiState.isRecording) R.drawable.ic_stop else R.drawable.ic_mic
                            ),
                            contentDescription = if (uiState.isRecording) "Stop recording" else "Speak to VeggieVoice AI",
                            tint = if (uiState.isRecording) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onPrimary
                            },
                            modifier = Modifier.size(40.dp)
                        )
                    }
                }
            }

            Text(
                text = when {
                    uiState.isRecording -> "Tap to stop & ask"
                    isBusy -> "Please wait..."
                    else -> "Tap to speak"
                },
                style = MaterialTheme.typography.labelLarge,
                color = if (uiState.isRecording) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                }
            )

            if (!uiState.lastTranscript.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "You said",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "\"${uiState.lastTranscript}\"",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            if (!uiState.assistantReply.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_sparkles),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "VeggieVoice AI",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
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
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Text(
                        text = uiState.voiceError,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetectedContextCard(
    ingredients: List<String>,
    preferences: List<String>,
    selectedCookingTime: Int,
    onRemoveIngredient: (String) -> Unit,
    onRemovePreference: (String) -> Unit,
    onClearAll: () -> Unit,
    onFindRecipes: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Understood from your kitchen • $selectedCookingTime min",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                TextButton(onClick = onClearAll) {
                    Text("Clear", maxLines = 1, softWrap = false)
                }
            }

            if (ingredients.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ingredients.forEach { item ->
                        InputChip(
                            selected = true,
                            onClick = { onRemoveIngredient(item) },
                            label = { Text(item) },
                            trailingIcon = {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_close),
                                    contentDescription = "Remove $item",
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = InputChipDefaults.inputChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTrailingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        )
                    }
                }
            }

            if (preferences.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    preferences.forEach { pref ->
                        InputChip(
                            selected = true,
                            onClick = { onRemovePreference(pref) },
                            label = { Text(pref) },
                            trailingIcon = {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_close),
                                    contentDescription = "Remove $pref",
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = InputChipDefaults.inputChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                selectedTrailingIconColor = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        )
                    }
                }
            }

            if (ingredients.isNotEmpty()) {
                FilledTonalButton(
                    onClick = onFindRecipes,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_search),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("See Matching Dishes")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManualIngredientEntryCard(
    uiState: VeggieVoiceUiState,
    onIngredientInputChange: (String) -> Unit,
    onAddIngredient: () -> Unit,
    onQuickAddIngredient: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = uiState.ingredientInput,
                    onValueChange = onIngredientInputChange,
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text(
                            text = "Potato, tomato, onion...",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    isError = uiState.inputError != null,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onAddIngredient() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    )
                )

                FilledTonalButton(
                    onClick = onAddIngredient,
                    modifier = Modifier.height(54.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_add),
                        contentDescription = "Add ingredient",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add")
                }
            }

            if (uiState.inputError != null) {
                Text(
                    text = uiState.inputError,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            val remainingSuggestions = quickSuggestions.filterNot { suggestion ->
                uiState.ingredients.any { it.equals(suggestion, ignoreCase = true) }
            }
            if (remainingSuggestions.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Quick add",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        remainingSuggestions.forEach { item ->
                            SuggestionChip(
                                onClick = { onQuickAddIngredient(item) },
                                label = { Text("+ $item") },
                                shape = RoundedCornerShape(12.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CookingTimeSection(
    options: List<Int>,
    selectedMinutes: Int,
    onSelectCookingTime: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Cooking time",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { minutes ->
                val isSelected = minutes == selectedMinutes
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectCookingTime(minutes) },
                    label = { Text("$minutes min") },
                    leadingIcon = if (isSelected) {
                        {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_check),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    } else null,
                    shape = RoundedCornerShape(12.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                )
            }
        }
    }
}

@Composable
private fun SuggestedDishesSection(
    matches: List<com.veggievoice.ai.data.model.RecipeMatch>,
    onOpenRecipeDetails: (String) -> Unit,
    onViewAll: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Suggested Dishes (${matches.size})",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onViewAll) {
                Text("See all", maxLines = 1, softWrap = false)
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(matches, key = { it.recipe.id }) { match ->
                PopularRecipeCard(
                    recipe = match.recipe,
                    onClick = { onOpenRecipeDetails(match.recipe.id) }
                )
            }
        }
    }
}

@Composable
private fun PopularRecipesSection(
    recipes: List<Recipe>,
    onOpenRecipeDetails: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = "Popular recipes",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(recipes, key = { it.id }) { recipe ->
                PopularRecipeCard(
                    recipe = recipe,
                    onClick = { onOpenRecipeDetails(recipe.id) }
                )
            }
        }
    }
}

@Composable
private fun PopularRecipeCard(
    recipe: Recipe,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .width(220.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DishIllustration(
                visualType = recipe.visualType,
                contentDescription = recipe.name,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp),
                iconSize = 72.dp,
                cornerRadius = 14.dp
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = recipe.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = recipe.category,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CookingTimeBadge(minutes = recipe.cookingTimeMinutes)
                DifficultyBadge(difficulty = recipe.difficulty)
            }
        }
    }
}
