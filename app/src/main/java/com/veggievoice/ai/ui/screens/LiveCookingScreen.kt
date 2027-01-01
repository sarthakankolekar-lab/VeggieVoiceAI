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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.veggievoice.ai.R
import com.veggievoice.ai.audio.WavAudioRecorder
import com.veggievoice.ai.cooking.CookingStepParser
import com.veggievoice.ai.cooking.CookingTimer
import com.veggievoice.ai.cooking.CookingTimerStatus
import com.veggievoice.ai.cooking.needsTimer
import com.veggievoice.ai.ui.components.AssistantStatusBadge
import com.veggievoice.ai.viewmodel.VeggieVoiceUiState
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

private val quickTimerPresetsSeconds = listOf(30, 60, 120, 180, 300, 600)

private fun formatPresetLabel(seconds: Int): String =
    if (seconds < 60) "${seconds}s" else "${seconds / 60} min"

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LiveCookingScreen(
    uiState: VeggieVoiceUiState,
    onBack: () -> Unit,
    onRepeatStep: () -> Unit,
    onConfirmStepDone: () -> Unit,
    onStartTimerSeconds: (Int) -> Unit,
    onExtendTimer: (Int) -> Unit,
    onSilenceAlarm: () -> Unit,
    onPauseCooking: () -> Unit,
    onResumeCooking: () -> Unit,
    onStopCooking: () -> Unit,
    onPauseTimer: (String) -> Unit,
    onResumeTimer: (String) -> Unit,
    onCancelTimer: (String) -> Unit,
    onNotificationPermissionGranted: () -> Unit,
    onNotificationPermissionDenied: () -> Unit,
    onRecordingStarted: () -> Unit,
    onMicrophonePermissionDenied: () -> Unit,
    onRecordingError: (String) -> Unit,
    onAudioRecorded: (File?) -> Unit,
    onRecordingCancelled: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val live = uiState.liveCooking
    val recipe = live.recipe ?: uiState.selectedRecipe
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val audioRecorder = remember(context) { WavAudioRecorder(context) }

    // Every step always has a realistic default timer duration ready to adjust or type!
    val suggested = live.suggestedStepDuration
    val focusManager = LocalFocusManager.current
    var minutesText by remember(live.currentStepIndex, recipe?.id) {
        mutableStateOf((suggested.durationSeconds / 60).toString())
    }
    var secondsText by remember(live.currentStepIndex, recipe?.id) {
        mutableStateOf(String.format(Locale.US, "%02d", suggested.durationSeconds % 60))
    }
    val parsedReadySeconds = CookingStepParser.parseCustomDuration(minutesText, secondsText)

    var showEditRunningTimer by remember(live.currentStepIndex, recipe?.id) { mutableStateOf(false) }
    var editMinutesText by remember(live.currentStepIndex, recipe?.id) { mutableStateOf("2") }
    var editSecondsText by remember(live.currentStepIndex, recipe?.id) { mutableStateOf("00") }
    val parsedEditSeconds = CookingStepParser.parseCustomDuration(editMinutesText, editSecondsText)

    var showCustomExtend by remember(live.currentStepIndex, live.completedTimerId) { mutableStateOf(false) }
    var extendMinutesText by remember(live.currentStepIndex, live.completedTimerId) { mutableStateOf("2") }
    var extendSecondsText by remember(live.currentStepIndex, live.completedTimerId) { mutableStateOf("00") }
    val parsedExtendSeconds = CookingStepParser.parseCustomDuration(extendMinutesText, extendSecondsText)

    fun applyReadySeconds(secs: Int) {
        val clamped = secs.coerceIn(5, 6 * 3600)
        minutesText = (clamped / 60).toString()
        secondsText = String.format(Locale.US, "%02d", clamped % 60)
    }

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
    val progress = if (live.isCompleted) 1f else displayStepNumber.toFloat() / totalSteps.toFloat()
    val stepTimer = live.currentStepTimer
    val timedStep = needsTimer(live.currentStepText)
    val otherActiveTimers = live.activeTimers.filter { it.id != stepTimer?.id }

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
                            text = if (live.isCompleted) "Dish complete" else "Step $displayStepNumber of $totalSteps",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_arrow_back),
                            contentDescription = "Back (keeps timer running)"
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
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Step progress bar & live status pill
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                }

                // Current Step Card with ALWAYS-VISIBLE Timer & Alarm Check-In
                item {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            width = if (live.awaitingStepConfirmation) 2.dp else 1.5.dp,
                            color = if (live.awaitingStepConfirmation) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                            }
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = when {
                                        live.awaitingStepConfirmation -> MaterialTheme.colorScheme.errorContainer
                                        else -> MaterialTheme.colorScheme.primaryContainer
                                    }
                                ) {
                                    Text(
                                        text = when {
                                            live.isCompleted -> "All done!"
                                            live.awaitingStepConfirmation -> "Alarm ringing!"
                                            live.isPaused -> "Paused"
                                            stepTimer != null -> "Timer running..."
                                            else -> if (timedStep) suggested.label else "Prep"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (live.awaitingStepConfirmation) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        },
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                    )
                                }

                                if (!live.isCompleted) {
                                    IconButton(onClick = onRepeatStep) {
                                        Icon(
                                            painter = painterResource(id = R.drawable.ic_volume_up),
                                            contentDescription = "Repeat step aloud",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }

                            Text(
                                text = if (live.isCompleted) {
                                    "You finished ${recipe?.name ?: "this dish"}. Enjoy your meal!"
                                } else {
                                    live.currentStepText.ifBlank { "No instruction available." }
                                },
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            // 1) ALARM RINGING CHECK-IN STATE
                            if (live.awaitingStepConfirmation && !live.isCompleted) {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Text(
                                            text = "00:00",
                                            style = MaterialTheme.typography.displaySmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 42.sp
                                            ),
                                            color = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.align(Alignment.CenterHorizontally)
                                        )
                                        Text(
                                            text = live.completedAlertMessage
                                                ?: "Timer finished! Is this step done?",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            textAlign = TextAlign.Center
                                        )

                                        Button(
                                            onClick = onConfirmStepDone,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(54.dp),
                                            shape = RoundedCornerShape(14.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = MaterialTheme.colorScheme.primary
                                            )
                                        ) {
                                            Icon(
                                                painter = painterResource(id = R.drawable.ic_check),
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = if (displayStepNumber >= totalSteps) {
                                                    "Yes, Dish Is Ready"
                                                } else {
                                                    "Yes, Go to Next Step"
                                                },
                                                style = MaterialTheme.typography.titleMedium
                                            )
                                        }

                                        Text(
                                            text = "Add more time:",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            OutlinedButton(
                                                onClick = { onExtendTimer(60) },
                                                shape = RoundedCornerShape(12.dp)
                                            ) { Text("+1 min") }
                                            OutlinedButton(
                                                onClick = { onExtendTimer(120) },
                                                shape = RoundedCornerShape(12.dp)
                                            ) { Text("+2 min") }
                                            OutlinedButton(
                                                onClick = { onExtendTimer(300) },
                                                shape = RoundedCornerShape(12.dp)
                                            ) { Text("+5 min") }
                                            FilterChip(
                                                selected = showCustomExtend,
                                                onClick = { showCustomExtend = !showCustomExtend },
                                                label = { Text("Custom") }
                                            )
                                            OutlinedButton(
                                                onClick = onSilenceAlarm,
                                                shape = RoundedCornerShape(12.dp)
                                            ) { Text("Stop Alarm") }
                                        }

                                        if (showCustomExtend) {
                                            CustomTimerInputRow(
                                                minutesText = extendMinutesText,
                                                secondsText = extendSecondsText,
                                                onMinutesChange = { extendMinutesText = it },
                                                onSecondsChange = { extendSecondsText = it },
                                                onStepDelta = { delta ->
                                                    val base = parsedExtendSeconds ?: 60
                                                    val next = (base + delta).coerceIn(10, 6 * 3600)
                                                    extendMinutesText = (next / 60).toString()
                                                    extendSecondsText = String.format(Locale.US, "%02d", next % 60)
                                                },
                                                onDone = {
                                                    focusManager.clearFocus()
                                                    parsedExtendSeconds?.let {
                                                        showCustomExtend = false
                                                        onExtendTimer(it)
                                                    }
                                                }
                                            )
                                            Button(
                                                onClick = {
                                                    focusManager.clearFocus()
                                                    parsedExtendSeconds?.let {
                                                        showCustomExtend = false
                                                        onExtendTimer(it)
                                                    }
                                                },
                                                enabled = parsedExtendSeconds != null,
                                                modifier = Modifier.fillMaxWidth(),
                                                shape = RoundedCornerShape(12.dp)
                                            ) {
                                                Text(
                                                    if (parsedExtendSeconds != null) {
                                                        "Add ${CookingStepParser.formatDurationSpeech(parsedExtendSeconds, uiState.currentLanguage)}"
                                                    } else {
                                                        "Enter at least 5 seconds"
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            // 2) TIMER ACTIVELY RUNNING / PAUSED STATE
                            else if (stepTimer != null && !live.isCompleted) {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(18.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text(
                                            text = stepTimer.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        Text(
                                            text = stepTimer.formattedRemaining,
                                            style = MaterialTheme.typography.displaySmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 48.sp
                                            ),
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        LinearProgressIndicator(
                                            progress = { stepTimer.progress },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(8.dp),
                                            color = MaterialTheme.colorScheme.primary,
                                            trackColor = MaterialTheme.colorScheme.surface
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            FilledTonalButton(
                                                onClick = {
                                                    if (stepTimer.status == CookingTimerStatus.RUNNING) {
                                                        onPauseTimer(stepTimer.id)
                                                    } else {
                                                        onResumeTimer(stepTimer.id)
                                                    }
                                                },
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(12.dp)
                                            ) {
                                                Icon(
                                                    painter = painterResource(
                                                        id = if (stepTimer.status == CookingTimerStatus.RUNNING) {
                                                            R.drawable.ic_pause
                                                        } else {
                                                            R.drawable.ic_play
                                                        }
                                                    ),
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    if (stepTimer.status == CookingTimerStatus.RUNNING) "Pause" else "Resume",
                                                    maxLines = 1
                                                )
                                            }
                                            OutlinedButton(
                                                onClick = { onCancelTimer(stepTimer.id) },
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(12.dp)
                                            ) {
                                                Text("Cancel", maxLines = 1)
                                            }
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            OutlinedButton(
                                                onClick = { onExtendTimer(120) },
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(12.dp),
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                                            ) { Text("+2 min", maxLines = 1) }
                                            OutlinedButton(
                                                onClick = {
                                                    if (!showEditRunningTimer) {
                                                        val seed = stepTimer.remainingSeconds.coerceAtLeast(30)
                                                        editMinutesText = (seed / 60).toString()
                                                        editSecondsText = String.format(Locale.US, "%02d", seed % 60)
                                                    }
                                                    showEditRunningTimer = !showEditRunningTimer
                                                },
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(12.dp),
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                                            ) { Text(if (showEditRunningTimer) "Close" else "Edit Time", maxLines = 1) }
                                            OutlinedButton(
                                                onClick = onConfirmStepDone,
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(12.dp),
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                                            ) { Text("Done", maxLines = 1) }
                                        }

                                        if (showEditRunningTimer) {
                                            CustomTimerInputRow(
                                                minutesText = editMinutesText,
                                                secondsText = editSecondsText,
                                                onMinutesChange = { editMinutesText = it },
                                                onSecondsChange = { editSecondsText = it },
                                                onStepDelta = { delta ->
                                                    val base = parsedEditSeconds ?: stepTimer.remainingSeconds.coerceAtLeast(30)
                                                    val next = (base + delta).coerceIn(10, 6 * 3600)
                                                    editMinutesText = (next / 60).toString()
                                                    editSecondsText = String.format(Locale.US, "%02d", next % 60)
                                                },
                                                onDone = {
                                                    focusManager.clearFocus()
                                                    parsedEditSeconds?.let {
                                                        showEditRunningTimer = false
                                                        onStartTimerSeconds(it)
                                                    }
                                                }
                                            )
                                            Button(
                                                onClick = {
                                                    focusManager.clearFocus()
                                                    parsedEditSeconds?.let {
                                                        showEditRunningTimer = false
                                                        onStartTimerSeconds(it)
                                                    }
                                                },
                                                enabled = parsedEditSeconds != null,
                                                modifier = Modifier.fillMaxWidth(),
                                                shape = RoundedCornerShape(12.dp)
                                            ) {
                                                Text(
                                                    if (parsedEditSeconds != null) {
                                                        "Set Timer to ${CookingStepParser.formatDurationSpeech(parsedEditSeconds, uiState.currentLanguage)}"
                                                    } else {
                                                        "Enter at least 5 seconds"
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            // 3) PREP STEP (tap-to-confirm, no timer) OR COOKING STEP (adjustable timer)
                            else if (!live.isCompleted && !timedStep) {
                                Button(
                                    onClick = onConfirmStepDone,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 54.dp),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Yes, done", style = MaterialTheme.typography.titleMedium)
                                }
                            }
                            else if (!live.isCompleted) {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Text(
                                            text = "Suggested: ${CookingStepParser.formatDurationSpeech(suggested.durationSeconds, uiState.currentLanguage)} · ${suggested.label}",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary,
                                            textAlign = TextAlign.Center
                                        )

                                        Text(
                                            text = "Tap a preset or type your own time (alarm rings when done)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center
                                        )

                                        CustomTimerInputRow(
                                            minutesText = minutesText,
                                            secondsText = secondsText,
                                            onMinutesChange = { minutesText = it },
                                            onSecondsChange = { secondsText = it },
                                            onStepDelta = { delta ->
                                                val base = parsedReadySeconds ?: suggested.durationSeconds
                                                applyReadySeconds(base + delta)
                                            },
                                            onDone = {
                                                focusManager.clearFocus()
                                                parsedReadySeconds?.let { onStartTimerSeconds(it) }
                                            }
                                        )

                                        if (parsedReadySeconds == null) {
                                            Text(
                                                text = "Please enter between 5 seconds and 6 hours.",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.error,
                                                textAlign = TextAlign.Center
                                            )
                                        } else if (parsedReadySeconds != suggested.durationSeconds) {
                                            TextButton(
                                                onClick = { applyReadySeconds(suggested.durationSeconds) },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    "Use suggested (${CookingStepParser.formatDurationSpeech(suggested.durationSeconds, uiState.currentLanguage)})",
                                                    style = MaterialTheme.typography.labelMedium
                                                )
                                            }
                                        }

                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            quickTimerPresetsSeconds.forEach { secs ->
                                                FilterChip(
                                                    selected = parsedReadySeconds == secs,
                                                    onClick = {
                                                        focusManager.clearFocus()
                                                        applyReadySeconds(secs)
                                                    },
                                                    label = { Text(formatPresetLabel(secs)) }
                                                )
                                            }
                                        }

                                        Button(
                                            onClick = {
                                                focusManager.clearFocus()
                                                parsedReadySeconds?.let { onStartTimerSeconds(it) }
                                            },
                                            enabled = parsedReadySeconds != null,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(54.dp),
                                            shape = RoundedCornerShape(14.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = MaterialTheme.colorScheme.primary
                                            )
                                        ) {
                                            Icon(
                                                painter = painterResource(id = R.drawable.ic_clock),
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = if (parsedReadySeconds != null) {
                                                    "Start ${CookingStepParser.formatDurationSpeech(parsedReadySeconds, uiState.currentLanguage)} Timer"
                                                } else {
                                                    "Enter a Valid Time"
                                                },
                                                style = MaterialTheme.typography.titleMedium
                                            )
                                        }
                                    }
                                }

                                FilledTonalButton(
                                    onClick = onConfirmStepDone,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_check),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        if (displayStepNumber >= totalSteps) "Skip Timer & Finish" else "Done Without Timer"
                                    )
                                }
                            }
                        }
                    }
                }

                // Other background timers (if any)
                if (otherActiveTimers.isNotEmpty()) {
                    item {
                        Text(
                            text = "Other Running Timers",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    items(items = otherActiveTimers, key = { it.id }) { timer ->
                        CompactTimerRow(
                            timer = timer,
                            onPause = { onPauseTimer(timer.id) },
                            onResume = { onResumeTimer(timer.id) },
                            onCancel = { onCancelTimer(timer.id) }
                        )
                    }
                }

                // Compact permission / fallback notice
                if (live.notificationPermissionDenied || live.exactAlarmFallbackActive) {
                    item {
                        val noticeText = buildString {
                            if (live.notificationPermissionDenied) {
                                append("Turn on notifications to see background timer alerts. ")
                            }
                            if (live.exactAlarmFallbackActive) {
                                append("Using standard Android alarms (exact alarm permission not enabled).")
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

                // Voice Q&A mic
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            width = if (live.isRecordingCommand) 2.dp else 1.dp,
                            color = if (live.isRecordingCommand) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                modifier = Modifier.fillMaxWidth()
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
                                    modifier = Modifier.size(60.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        if (live.isProcessingCommand) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(24.dp),
                                                strokeWidth = 2.5.dp,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        } else {
                                            Icon(
                                                painter = painterResource(
                                                    id = if (live.isRecordingCommand) R.drawable.ic_stop else R.drawable.ic_mic
                                                ),
                                                contentDescription = if (live.isRecordingCommand) "Stop recording" else "Speak to assistant",
                                                tint = if (live.isRecordingCommand) {
                                                    MaterialTheme.colorScheme.error
                                                } else {
                                                    MaterialTheme.colorScheme.onPrimary
                                                },
                                                modifier = Modifier.size(28.dp)
                                            )
                                        }
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = when {
                                            live.isRecordingCommand -> "Listening... tap stop to send"
                                            live.isProcessingCommand -> live.statusMessage ?: "Thinking..."
                                            else -> "Ask a question or say \"Set timer for 3 minutes\""
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (!live.lastTranscript.isNullOrBlank()) {
                                        Text(
                                            text = "You: \"${live.lastTranscript}\"",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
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

                // Clean bottom primary controls: Pause/Resume & Stop Cooking
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (!live.isCompleted) {
                            OutlinedButton(
                                onClick = if (live.isPaused) onResumeCooking else onPauseCooking,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp),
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
                                Text(if (live.isPaused) "Resume" else "Pause", maxLines = 1, softWrap = false)
                            }
                        }

                        Button(
                            onClick = {
                                onStopCooking()
                                onBack()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            )
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_stop),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Stop Cooking", maxLines = 1, softWrap = false)
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(12.dp)) }
            }
        }
    }
}

@Composable
private fun CustomTimerInputRow(
    minutesText: String,
    secondsText: String,
    onMinutesChange: (String) -> Unit,
    onSecondsChange: (String) -> Unit,
    onStepDelta: (Int) -> Unit,
    onDone: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = minutesText,
                onValueChange = { raw ->
                    val digits = raw.filter { it.isDigit() }.take(3)
                    onMinutesChange(digits)
                },
                label = { Text("Min") },
                singleLine = true,
                textStyle = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                ),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Next
                ),
                keyboardActions = KeyboardActions(
                    onNext = { focusManager.moveFocus(FocusDirection.Right) }
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f)
            )

            Text(
                text = ":",
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary
            )

            OutlinedTextField(
                value = secondsText,
                onValueChange = { raw ->
                    val digits = raw.filter { it.isDigit() }.take(2)
                    onSecondsChange(digits)
                },
                label = { Text("Sec") },
                singleLine = true,
                textStyle = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                ),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = { onDone() }
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f)
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(
                onClick = {
                    focusManager.clearFocus()
                    onStepDelta(-60)
                },
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
            ) { Text("-1m", maxLines = 1) }

            OutlinedButton(
                onClick = {
                    focusManager.clearFocus()
                    onStepDelta(60)
                },
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
            ) { Text("+1m", maxLines = 1) }
        }
    }
}

@Composable
private fun CompactTimerRow(
    timer: CookingTimer,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(timer.label, style = MaterialTheme.typography.titleMedium)
                Text(timer.formattedRemaining, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            if (timer.status == CookingTimerStatus.RUNNING) {
                IconButton(onClick = onPause) {
                    Icon(painter = painterResource(id = R.drawable.ic_pause), contentDescription = "Pause timer")
                }
            } else {
                IconButton(onClick = onResume) {
                    Icon(painter = painterResource(id = R.drawable.ic_play), contentDescription = "Resume timer")
                }
            }
            IconButton(onClick = onCancel) {
                Icon(painter = painterResource(id = R.drawable.ic_close), contentDescription = "Cancel timer")
            }
        }
    }
}
