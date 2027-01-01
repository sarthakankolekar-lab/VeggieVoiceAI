package com.veggievoice.ai.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.veggievoice.ai.R
import com.veggievoice.ai.audio.WavAudioRecorder
import com.veggievoice.ai.cooking.CookingTimer
import com.veggievoice.ai.cooking.CookingTimerStatus
import com.veggievoice.ai.ui.components.AssistantStatusBadge
import com.veggievoice.ai.ui.components.SpeechPlaybackControls
import com.veggievoice.ai.viewmodel.VeggieVoiceUiState
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LiveCookingScreen(
    uiState: VeggieVoiceUiState,
    onBack: () -> Unit,
    onPreviousStep: () -> Unit,
    onRepeatStep: () -> Unit,
    onNextStep: () -> Unit,
    onPauseCooking: () -> Unit,
    onResumeCooking: () -> Unit,
    onStopCooking: () -> Unit,
    onPauseTimer: (String) -> Unit,
    onResumeTimer: (String) -> Unit,
    onResetTimer: (String) -> Unit,
    onCancelTimer: (String) -> Unit,
    onAddQuickTimer: (Int, String) -> Unit,
    onDismissTimerAlert: () -> Unit,
    onNotificationPermissionGranted: () -> Unit,
    onNotificationPermissionDenied: () -> Unit,
    onRecordingStarted: () -> Unit,
    onMicrophonePermissionDenied: () -> Unit,
    onRecordingError: (String) -> Unit,
    onAudioRecorded: (File?) -> Unit,
    onPlaySpeech: (String) -> Unit,
    onPauseSpeech: () -> Unit,
    onResumeSpeech: () -> Unit,
    onStopSpeech: () -> Unit,
    onRecordingCancelled: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val live = uiState.liveCooking
    val recipe = live.recipe ?: uiState.selectedRecipe
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val audioRecorder = remember(context) { WavAudioRecorder(context) }

    DisposableEffect(audioRecorder) {
        onDispose {
            audioRecorder.cancelRecording()
            onRecordingCancelled()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onNotificationPermissionGranted() else onNotificationPermissionDenied()
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasNotif = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (hasNotif) {
                onNotificationPermissionGranted()
            } else {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    fun beginRecording() {
        val started = audioRecorder.startRecording()
        if (started) onRecordingStarted()
        else onRecordingError("Could not initialize microphone recording on this device.")
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) beginRecording() else onMicrophonePermissionDenied()
    }

    fun onMicClick() {
        if (live.isProcessingCommand) return
        if (live.isRecordingCommand) {
            coroutineScope.launch {
                onAudioRecorded(audioRecorder.stopRecording())
            }
        } else {
            val hasPermission = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (hasPermission) beginRecording()
            else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val totalSteps = live.totalSteps.coerceAtLeast(1)
    val displayStepNumber = (live.currentStepIndex + 1).coerceAtMost(totalSteps)
    val progress = displayStepNumber.toFloat() / totalSteps.toFloat()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = recipe?.name ?: "Live Cooking",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (live.isCompleted) "Completed" else "Step $displayStepNumber of $totalSteps",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_arrow_back),
                            contentDescription = "Back (keeps timers running)"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Step progress indicator
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Step $displayStepNumber of $totalSteps",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            AssistantStatusBadge(status = uiState.liveCookingStatus)
                        }
                        LinearProgressIndicator(
                            progress = { if (live.isCompleted) 1f else progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                }

                // Timer completed alert banner
                if (!live.completedAlertMessage.isNullOrBlank()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.tertiary)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_clock),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.size(22.dp)
                                )
                                Text(
                                    text = live.completedAlertMessage,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onDismissTimerAlert) {
                                    Text("OK")
                                }
                            }
                        }
                    }
                }

                // Permission / fallback notices (only when relevant)
                if (live.notificationPermissionDenied || live.exactAlarmFallbackActive) {
                    item {
                        val noticeText = buildString {
                            if (live.notificationPermissionDenied) {
                                append("Notifications are turned off — background timer alerts won't appear as banners. ")
                            }
                            if (live.exactAlarmFallbackActive) {
                                append("Using standard Android alarms (exact alarm permission not enabled). Alarms still fire safely.")
                            }
                        }.trim()
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = noticeText,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                // Current cooking instruction card
                item {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = when {
                                        live.isCompleted -> "All done!"
                                        live.isPaused -> "Paused • Step $displayStepNumber"
                                        else -> "Current Step $displayStepNumber"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                )
                            }

                            Text(
                                text = if (live.isCompleted) {
                                    "You've finished ${recipe?.name ?: "this recipe"}. Enjoy your meal!"
                                } else {
                                    live.currentStepText.ifBlank { "No instruction available." }
                                },
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onPreviousStep,
                                    enabled = live.currentStepIndex > 0,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Previous")
                                }
                                FilledTonalButton(
                                    onClick = onRepeatStep,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Repeat")
                                }
                                Button(
                                    onClick = onNextStep,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(if (displayStepNumber >= totalSteps) "Finish" else "Next")
                                }
                            }
                        }
                    }
                }

                // Active countdown timers
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = if (live.timers.isEmpty()) "Timers" else "Active Timers (${live.timers.size})",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SuggestionChip(
                                onClick = { onAddQuickTimer(60, "Quick timer") },
                                label = { Text("+ 1 min") }
                            )
                            SuggestionChip(
                                onClick = { onAddQuickTimer(180, "Quick timer") },
                                label = { Text("+ 3 min") }
                            )
                            SuggestionChip(
                                onClick = { onAddQuickTimer(300, "Quick timer") },
                                label = { Text("+ 5 min") }
                            )
                        }
                    }
                }

                items(items = live.timers, key = { it.id }) { timer ->
                    CookingTimerCard(
                        timer = timer,
                        onPause = { onPauseTimer(timer.id) },
                        onResume = { onResumeTimer(timer.id) },
                        onReset = { onResetTimer(timer.id) },
                        onCancel = { onCancelTimer(timer.id) }
                    )
                }

                // Prominent voice command card
                item {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            width = if (live.isRecordingCommand) 2.dp else 1.dp,
                            color = if (live.isRecordingCommand) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                onClick = ::onMicClick,
                                enabled = !live.isProcessingCommand,
                                shape = CircleShape,
                                color = when {
                                    live.isRecordingCommand -> MaterialTheme.colorScheme.errorContainer
                                    live.isProcessingCommand -> MaterialTheme.colorScheme.surfaceVariant
                                    else -> MaterialTheme.colorScheme.primary
                                },
                                modifier = Modifier.size(84.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (live.isProcessingCommand) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(32.dp),
                                            strokeWidth = 3.dp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    } else {
                                        Icon(
                                            painter = painterResource(
                                                id = if (live.isRecordingCommand) R.drawable.ic_stop else R.drawable.ic_mic
                                            ),
                                            contentDescription = if (live.isRecordingCommand) "Stop recording" else "Speak command",
                                            tint = if (live.isRecordingCommand) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.onPrimary
                                            },
                                            modifier = Modifier.size(36.dp)
                                        )
                                    }
                                }
                            }

                            Text(
                                text = when {
                                    live.isRecordingCommand -> "Listening... tap stop to send"
                                    live.isProcessingCommand -> live.statusMessage ?: "Processing..."
                                    else -> "Say \"Done\", \"Repeat\", \"Set a timer for 3 minutes\", or ask a question"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )

                            if (!live.lastTranscript.isNullOrBlank()) {
                                Text(
                                    text = "You: \"${live.lastTranscript}\"",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            if (!live.lastAssistantReply.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = live.lastAssistantReply,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        SpeechPlaybackControls(
                                            textToSpeak = live.lastAssistantReply,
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

                            if (!live.error.isNullOrBlank()) {
                                Text(
                                    text = live.error,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.error,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                // Session control buttons: Pause/Resume & Stop Cooking
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = if (live.isPaused) onResumeCooking else onPauseCooking,
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                painter = painterResource(
                                    id = if (live.isPaused) R.drawable.ic_play else R.drawable.ic_pause
                                ),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (live.isPaused) "Resume Cooking" else "Pause Cooking")
                        }

                        OutlinedButton(
                            onClick = {
                                onStopCooking()
                                onBack()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_stop),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Stop Cooking")
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(12.dp)) }
            }
        }
    }
}

@Composable
private fun CookingTimerCard(
    timer: CookingTimer,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onReset: () -> Unit,
    onCancel: () -> Unit
) {
    val borderColor = when (timer.status) {
        CookingTimerStatus.COMPLETED -> MaterialTheme.colorScheme.tertiary
        CookingTimerStatus.RUNNING -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.2.dp, borderColor)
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = timer.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val meta = buildString {
                        if (timer.stepIndex >= 0) append("Step ${timer.stepIndex + 1} • ")
                        append(
                            when (timer.status) {
                                CookingTimerStatus.RUNNING -> "Running"
                                CookingTimerStatus.PAUSED -> "Paused"
                                CookingTimerStatus.COMPLETED -> "Complete!"
                                CookingTimerStatus.CANCELLED -> "Cancelled"
                            }
                        )
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Text(
                    text = timer.formattedRemaining,
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = when (timer.status) {
                        CookingTimerStatus.COMPLETED -> MaterialTheme.colorScheme.tertiary
                        CookingTimerStatus.RUNNING -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                )
            }

            LinearProgressIndicator(
                progress = { timer.progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
                color = if (timer.status == CookingTimerStatus.COMPLETED) {
                    MaterialTheme.colorScheme.tertiary
                } else {
                    MaterialTheme.colorScheme.primary
                },
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (timer.status) {
                    CookingTimerStatus.RUNNING -> {
                        FilledTonalButton(
                            onClick = onPause,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("Pause") }
                    }
                    CookingTimerStatus.PAUSED -> {
                        FilledTonalButton(
                            onClick = onResume,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("Resume") }
                    }
                    else -> {}
                }
                OutlinedButton(
                    onClick = onReset,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) { Text("Reset") }
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) { Text("Cancel") }
            }
        }
    }
}
