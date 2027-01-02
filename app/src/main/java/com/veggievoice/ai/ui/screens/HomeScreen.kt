package com.veggievoice.ai.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.veggievoice.ai.viewmodel.AssistantStatus
import com.veggievoice.ai.viewmodel.VeggieVoiceUiState
import kotlinx.coroutines.launch
import java.io.File

private val quickIngredientSuggestions = listOf(
    "Potato", "Tomato", "Onion", "Paneer", "Spinach", "Garlic", "Rice", "Dal"
)

private val discoverCategories = listOf(
    "All",
    "Breakfast",
    "Snacks",
    "Curry & Dal",
    "Rice"
)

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
    onSelectCategory: (String) -> Unit,
    onSubmitSearchQuery: () -> Unit,
    onFindRecipes: () -> Unit,
    onOpenRecipeDetails: (String) -> Unit,
    onToggleSave: (String) -> Unit,
    onReopenWelcome: () -> Unit,
    onRecordingStarted: () -> Unit,
    onMicrophonePermissionDenied: () -> Unit,
    onRecordingError: (String) -> Unit,
    onAudioRecorded: (File) -> Unit,
    onNewConversation: () -> Unit,
    onPlaySpeech: (String) -> Unit,
    onPauseSpeech: () -> Unit,
    onResumeSpeech: () -> Unit,
    onStopSpeech: () -> Unit,
    onRecordingCancelled: () -> Unit,
    onViewAllResults: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val recorder = remember(context) { WavAudioRecorder(context) }

    var showPantryFilter by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(recorder) {
        onDispose {
            if (recorder.isRecording) {
                onRecordingCancelled()
            }
            recorder.cancelRecording()
        }
    }

    fun startVoiceRecording() {
        val started = recorder.startRecording()
        if (started) {
            onRecordingStarted()
        } else {
            onRecordingError("Could not start microphone recording.")
        }
    }

    fun stopAndTranscribeRecording() {
        coroutineScope.launch {
            val wavFile = recorder.stopRecording()
            if (wavFile != null) {
                onAudioRecorded(wavFile)
            } else {
                onRecordingError("No audio was captured. Tap the mic and speak clearly.")
            }
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startVoiceRecording()
        } else {
            onMicrophonePermissionDenied()
        }
    }

    fun handleMicClick() {
        if (uiState.isTranscribing || uiState.isUnderstandingRequest || uiState.isSearchingRecipes) return
        if (uiState.isRecording) {
            stopAndTranscribeRecording()
        } else {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                startVoiceRecording()
            } else {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    val catalog = uiState.allRecipes.ifEmpty { uiState.popularRecipes }
    val filteredCatalog = remember(catalog, uiState.selectedCategory) {
        filterRecipesByCategory(catalog, uiState.selectedCategory)
    }
    val featuredRecipes = remember(filteredCatalog, uiState.selectedCategory) {
        if (uiState.selectedCategory == "All") {
            filteredCatalog.filter { it.isPopular }.ifEmpty { filteredCatalog }.take(2)
        } else {
            filteredCatalog.take(2)
        }
    }
    val recommendedRecipes = remember(filteredCatalog, featuredRecipes) {
        val featuredIds = featuredRecipes.map { it.id }.toSet()
        filteredCatalog.filterNot { it.id in featuredIds }.ifEmpty { filteredCatalog }
    }

    val hasVoiceActivity = uiState.isRecording ||
        uiState.isTranscribing ||
        uiState.isUnderstandingRequest ||
        !uiState.lastTranscript.isNullOrBlank() ||
        !uiState.assistantReply.isNullOrBlank() ||
        !uiState.voiceError.isNullOrBlank()

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // 1. Discover Header ("What Do You Wanna Cook Today ?")
        item {
            DiscoverHeader(
                hasActiveSession = uiState.ingredients.isNotEmpty() ||
                    !uiState.assistantReply.isNullOrBlank() ||
                    uiState.searchResults.isNotEmpty(),
                onLogoClick = onReopenWelcome,
                onNewChat = {
                    if (recorder.isRecording) {
                        recorder.cancelRecording()
                        onRecordingCancelled()
                    }
                    onNewConversation()
                }
            )
        }

        // 2. Unified Search & Voice Pill Bar
        item {
            SearchAndVoicePillBar(
                query = uiState.ingredientInput,
                onQueryChange = onIngredientInputChange,
                isRecording = uiState.isRecording,
                isBusy = uiState.isTranscribing || uiState.isUnderstandingRequest || uiState.isSearchingRecipes,
                status = uiState.homeAssistantStatus,
                onMicClick = ::handleMicClick,
                onSubmit = onSubmitSearchQuery
            )
        }

        // 3. Inline Input / Voice Errors
        if (!uiState.inputError.isNullOrBlank() || !uiState.voiceError.isNullOrBlank()) {
            item {
                val message = uiState.voiceError ?: uiState.inputError ?: ""
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }
        }

        // 4. Live Voice Assistant Reply / Listening Card (when active)
        if (hasVoiceActivity) {
            item {
                ActiveVoiceReplyCard(
                    uiState = uiState,
                    onMicClick = ::handleMicClick,
                    onPlaySpeech = onPlaySpeech,
                    onPauseSpeech = onPauseSpeech,
                    onResumeSpeech = onResumeSpeech,
                    onStopSpeech = onStopSpeech
                )
            }
        }

        // 5. Detected Ingredients / Preferences Context Card
        if (uiState.ingredients.isNotEmpty() || uiState.preferences.isNotEmpty()) {
            item {
                DetectedPantryContextCard(
                    ingredients = uiState.ingredients,
                    preferences = uiState.preferences,
                    cookingTimeMinutes = uiState.selectedCookingTime,
                    isSearching = uiState.isSearchingRecipes,
                    onRemoveIngredient = onRemoveIngredient,
                    onRemovePreference = onRemovePreference,
                    onClearAll = onClearIngredients,
                    onFindRecipes = onFindRecipes
                )
            }
        }

        // 6. Collapsible "+ Filter by Ingredients & Time" Pantry Drawer
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = { showPantryFilter = !showPantryFilter },
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                painter = painterResource(
                                    id = if (showPantryFilter) R.drawable.ic_close else R.drawable.ic_add
                                ),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (showPantryFilter) "Hide Ingredient Filter" else "Filter by Ingredients & Time",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    if (uiState.ingredients.isNotEmpty() && !showPantryFilter) {
                        Text(
                            text = "${uiState.ingredients.size} added · ${uiState.selectedCookingTime}m",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                AnimatedVisibility(visible = showPantryFilter) {
                    PantryFilterCard(
                        ingredientInput = uiState.ingredientInput,
                        selectedIngredients = uiState.ingredients,
                        selectedTime = uiState.selectedCookingTime,
                        timeOptions = uiState.cookingTimeOptions,
                        isSearching = uiState.isSearchingRecipes,
                        onIngredientInputChange = onIngredientInputChange,
                        onAddIngredient = onAddIngredient,
                        onQuickAddIngredient = onQuickAddIngredient,
                        onSelectCookingTime = onSelectCookingTime,
                        onFindRecipes = onFindRecipes
                    )
                }
            }
        }

        // 7. Instant Dish Matches (from conversational assistant or recent search)
        if (uiState.searchResults.isNotEmpty()) {
            item {
                InstantSuggestedDishesSection(
                    matches = uiState.searchResults,
                    savedRecipeIds = uiState.savedRecipeIds,
                    onOpenRecipeDetails = onOpenRecipeDetails,
                    onToggleSave = onToggleSave,
                    onViewAllResults = onViewAllResults
                )
            }
        }

        // 8. Category Filter Strip ("Category" + "View All")
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Category",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (uiState.selectedCategory != "All") {
                        TextButton(onClick = { onSelectCategory("All") }) {
                            Text("View All")
                        }
                    }
                }

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(discoverCategories) { category ->
                        val selected = uiState.selectedCategory == category
                        Surface(
                            onClick = { onSelectCategory(category) },
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                }
                            )
                        ) {
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 42.dp)
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = category,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 9. Featured "Let's Cook" 2-Column Photo Cards
        if (featuredRecipes.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    featuredRecipes.chunked(2).forEach { rowRecipes ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            rowRecipes.forEach { recipe ->
                                FeaturedPhotoCard(
                                    recipe = recipe,
                                    onClick = { onOpenRecipeDetails(recipe.id) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (rowRecipes.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // 10. Recommended Horizontal Cards List
        if (recommendedRecipes.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (uiState.selectedCategory == "All") {
                            "Recommended"
                        } else {
                            "${uiState.selectedCategory} Recipes"
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (uiState.searchResults.isNotEmpty()) {
                        TextButton(onClick = onViewAllResults) {
                            Text("See Matches")
                        }
                    }
                }
            }

            items(recommendedRecipes, key = { it.id }) { recipe ->
                RecommendedPhotoRowCard(
                    recipe = recipe,
                    isSaved = recipe.id in uiState.savedRecipeIds,
                    onClick = { onOpenRecipeDetails(recipe.id) },
                    onToggleSave = { onToggleSave(recipe.id) }
                )
            }
        }

        item {
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

private fun filterRecipesByCategory(recipes: List<Recipe>, category: String): List<Recipe> {
    if (category == "All") return recipes
    return when (category) {
        "Breakfast" -> recipes.filter {
            it.category.contains("Breakfast", ignoreCase = true)
        }
        "Snacks" -> recipes.filter {
            it.category.contains("Snack", ignoreCase = true) ||
                it.category.contains("Quick", ignoreCase = true)
        }
        "Curry & Dal" -> recipes.filter {
            it.category.contains("North Indian", ignoreCase = true) ||
                it.category.contains("Dal", ignoreCase = true) ||
                it.category.contains("Curry", ignoreCase = true)
        }
        "Rice" -> recipes.filter {
            it.category.contains("Rice", ignoreCase = true) ||
                it.category.contains("Pulao", ignoreCase = true)
        }
        else -> recipes
    }.ifEmpty { recipes }
}

@Composable
private fun DiscoverHeader(
    hasActiveSession: Boolean,
    onLogoClick: () -> Unit,
    onNewChat: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = onLogoClick,
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_veggie_logo),
                        contentDescription = "Show Welcome Screen",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            Column {
                Text(
                    text = "What Do You Wanna",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 22.sp
                    ),
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Cook Today ?",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 22.sp
                    ),
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        if (hasActiveSession) {
            TextButton(
                onClick = onNewChat,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("New Chat")
            }
        }
    }
}

@Composable
private fun SearchAndVoicePillBar(
    query: String,
    onQueryChange: (String) -> Unit,
    isRecording: Boolean,
    isBusy: Boolean,
    status: AssistantStatus,
    onMicClick: () -> Unit,
    onSubmit: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isRecording) 2.dp else 1.dp,
            color = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant
        ),
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_search),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )

            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        text = when {
                            isRecording -> "Listening... tap mic to stop"
                            status == AssistantStatus.PROCESSING -> "Thinking..."
                            else -> "Search dish, ask AI, or speak..."
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() })
            )

            // 48dp accessible voice button
            Surface(
                onClick = onMicClick,
                enabled = !isBusy,
                shape = CircleShape,
                color = if (isRecording) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Icon(
                            painter = painterResource(
                                id = if (isRecording) R.drawable.ic_stop else R.drawable.ic_mic
                            ),
                            contentDescription = if (isRecording) "Stop recording" else "Speak dish or ingredients",
                            tint = if (isRecording) Color.White else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            if (query.isNotBlank()) {
                Button(
                    onClick = onSubmit,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                    modifier = Modifier.height(44.dp)
                ) {
                    Text("Find", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun ActiveVoiceReplyCard(
    uiState: VeggieVoiceUiState,
    onMicClick: () -> Unit,
    onPlaySpeech: (String) -> Unit,
    onPauseSpeech: () -> Unit,
    onResumeSpeech: () -> Unit,
    onStopSpeech: () -> Unit
) {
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
                        text = "VeggieVoice Assistant",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                AssistantStatusBadge(status = uiState.homeAssistantStatus)
            }

            if (uiState.isRecording) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Listening... tell me a dish or ingredients",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = onMicClick) {
                        Text("Stop")
                    }
                }
            }

            if (!uiState.voiceStatusMessage.isNullOrBlank() && !uiState.isRecording) {
                Text(
                    text = uiState.voiceStatusMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (!uiState.lastTranscript.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "You asked (${uiState.currentLanguageName})",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(2.dp))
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
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "VeggieVoice AI",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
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
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetectedPantryContextCard(
    ingredients: List<String>,
    preferences: List<String>,
    cookingTimeMinutes: Int,
    isSearching: Boolean,
    onRemoveIngredient: (String) -> Unit,
    onRemovePreference: (String) -> Unit,
    onClearAll: () -> Unit,
    onFindRecipes: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Detected Kitchen Items (${cookingTimeMinutes} min)",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                TextButton(onClick = onClearAll) {
                    Text("Clear")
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
                                    modifier = Modifier.size(14.dp)
                                )
                            }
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
                            selected = false,
                            onClick = { onRemovePreference(pref) },
                            label = { Text(pref) },
                            trailingIcon = {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_close),
                                    contentDescription = "Remove $pref",
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        )
                    }
                }
            }

            Button(
                onClick = onFindRecipes,
                enabled = !isSearching && ingredients.isNotEmpty(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(if (isSearching) "Finding Recipes..." else "Find Matching Recipes")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PantryFilterCard(
    ingredientInput: String,
    selectedIngredients: List<String>,
    selectedTime: Int,
    timeOptions: List<Int>,
    isSearching: Boolean,
    onIngredientInputChange: (String) -> Unit,
    onAddIngredient: () -> Unit,
    onQuickAddIngredient: (String) -> Unit,
    onSelectCookingTime: (Int) -> Unit,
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Pantry Ingredients & Cooking Time",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = ingredientInput,
                    onValueChange = onIngredientInputChange,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("potato, tomato, onion...") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onAddIngredient() })
                )
                FilledTonalButton(
                    onClick = onAddIngredient,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.height(52.dp)
                ) {
                    Text("+ Add")
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                quickIngredientSuggestions.forEach { suggestion ->
                    val alreadyAdded = selectedIngredients.any { it.equals(suggestion, ignoreCase = true) }
                    FilterChip(
                        selected = alreadyAdded,
                        onClick = { onQuickAddIngredient(suggestion) },
                        label = { Text(if (alreadyAdded) suggestion else "+ $suggestion") },
                        shape = RoundedCornerShape(10.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Max Cooking Time",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    timeOptions.forEach { minutes ->
                        val selected = selectedTime == minutes
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectCookingTime(minutes) },
                            label = { Text("$minutes min") },
                            shape = CircleShape
                        )
                    }
                }
            }

            Button(
                onClick = onFindRecipes,
                enabled = !isSearching && (selectedIngredients.isNotEmpty() || ingredientInput.isNotBlank()),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(if (isSearching) "Searching..." else "Find Vegetarian Recipes")
            }
        }
    }
}

@Composable
private fun InstantSuggestedDishesSection(
    matches: List<RecipeMatch>,
    savedRecipeIds: Set<String>,
    onOpenRecipeDetails: (String) -> Unit,
    onToggleSave: (String) -> Unit,
    onViewAllResults: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Ready For You",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground
            )
            TextButton(onClick = onViewAllResults) {
                Text("View All (${matches.size})")
            }
        }

        matches.take(3).forEach { match ->
            RecommendedPhotoRowCard(
                recipe = match.recipe,
                isSaved = match.recipe.id in savedRecipeIds,
                onClick = { onOpenRecipeDetails(match.recipe.id) },
                onToggleSave = { onToggleSave(match.recipe.id) },
                subtitle = "${match.matchedCount}/${match.totalIngredients} ingredients matched"
            )
        }
    }
}

@Composable
private fun FeaturedPhotoCard(
    recipe: Recipe,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(220.dp),
        shape = RoundedCornerShape(22.dp),
        shadowElevation = 4.dp
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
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

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.3f to Color.Transparent,
                            0.72f to Color(0x8A08100C),
                            1.0f to Color(0xE008100C)
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = recipe.name,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color(0xFF28B463)
                ) {
                    Text(
                        text = "Let's Cook",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        ),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun RecommendedPhotoRowCard(
    recipe: Recipe,
    isSaved: Boolean,
    onClick: () -> Unit,
    onToggleSave: () -> Unit,
    subtitle: String? = null
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            DishIllustration(
                visualType = recipe.visualType,
                contentDescription = recipe.name,
                recipeId = recipe.id,
                recipeName = recipe.name,
                imageUrl = recipe.imageUrl,
                iconSize = 44.dp,
                cornerRadius = 14.dp,
                modifier = Modifier.size(86.dp)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = recipe.name,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle ?: "${recipe.category} · Vegetarian",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CookingTimeBadge(minutes = recipe.cookingTimeMinutes)
                    DifficultyBadge(difficulty = recipe.difficulty)
                }
            }

            IconButton(
                onClick = onToggleSave,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    painter = painterResource(
                        id = if (isSaved) R.drawable.ic_heart_filled else R.drawable.ic_heart_outline
                    ),
                    contentDescription = if (isSaved) "Remove from saved" else "Save recipe",
                    tint = if (isSaved) Color(0xFFE53935) else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}
