package com.veggievoice.ai.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.veggievoice.ai.R
import com.veggievoice.ai.audio.SpeechPlaybackState
import com.veggievoice.ai.viewmodel.AssistantStatus

/**
 * Compact pill showing the live voice assistant state: Ready, Listening, Processing, or Speaking.
 */
@Composable
fun AssistantStatusBadge(
    status: AssistantStatus,
    modifier: Modifier = Modifier
) {
    val containerColor = when (status) {
        AssistantStatus.LISTENING -> MaterialTheme.colorScheme.errorContainer
        AssistantStatus.PROCESSING -> MaterialTheme.colorScheme.tertiaryContainer
        AssistantStatus.SPEAKING -> MaterialTheme.colorScheme.primaryContainer
        AssistantStatus.IDLE -> MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = when (status) {
        AssistantStatus.LISTENING -> MaterialTheme.colorScheme.error
        AssistantStatus.PROCESSING -> MaterialTheme.colorScheme.onTertiaryContainer
        AssistantStatus.SPEAKING -> MaterialTheme.colorScheme.onPrimaryContainer
        AssistantStatus.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            when (status) {
                AssistantStatus.PROCESSING -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(13.dp),
                        strokeWidth = 2.dp,
                        color = contentColor
                    )
                }
                AssistantStatus.LISTENING -> {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_mic),
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(14.dp)
                    )
                }
                AssistantStatus.SPEAKING -> {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_volume_up),
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(14.dp)
                    )
                }
                AssistantStatus.IDLE -> {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_mic),
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            Text(
                text = status.label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor
            )
        }
    }
}

/**
 * Play / Pause / Resume / Stop voice playback bar backed by Android's built-in TextToSpeech.
 */
@Composable
fun SpeechPlaybackControls(
    textToSpeak: String,
    ttsState: SpeechPlaybackState,
    activeSpeechText: String?,
    onPlay: (String) -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    languageNotice: String? = null
) {
    val isThisTextActive = !activeSpeechText.isNullOrBlank() &&
        activeSpeechText.trim() == textToSpeak.replace(Regex("[*_#`]+"), "").replace(Regex("\\s+"), " ").trim()

    val isSpeakingThis = isThisTextActive && ttsState == SpeechPlaybackState.SPEAKING
    val isPausedThis = isThisTextActive && ttsState == SpeechPlaybackState.PAUSED
    val isUnavailable = ttsState == SpeechPlaybackState.UNAVAILABLE

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        if (isUnavailable) {
            Text(
                text = "Voice output is unavailable on this device.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
            )
        } else {
            androidx.compose.foundation.layout.Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when {
                    isSpeakingThis -> {
                        FilledTonalButton(
                            onClick = onPause,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_pause),
                                contentDescription = "Pause speech",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Pause")
                        }
                        OutlinedButton(
                            onClick = onStop,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_stop),
                                contentDescription = "Stop speaking",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Stop Speaking", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    isPausedThis -> {
                        FilledTonalButton(
                            onClick = onResume,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_play),
                                contentDescription = "Resume speech",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Resume")
                        }
                        OutlinedButton(
                            onClick = onStop,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_stop),
                                contentDescription = "Stop speech",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Stop")
                        }
                    }
                    else -> {
                        FilledTonalButton(
                            onClick = { onPlay(textToSpeak) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_play),
                                contentDescription = "Play aloud",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Play Aloud")
                        }
                    }
                }
            }
            if (!languageNotice.isNullOrBlank()) {
                Text(
                    text = languageNotice,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
            }
        }
    }
}

/**
 * Always-visible Stop Speaking bar shown whenever Android TextToSpeech is actively speaking.
 * Stops speech immediately without affecting live cooking timers.
 */
@Composable
fun GlobalStopSpeakingBar(
    onStopSpeaking: () -> Unit,
    hasBottomNavBar: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(if (hasBottomNavBar) Modifier else Modifier.navigationBarsPadding())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
        tonalElevation = 4.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_volume_up),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = "Speaking aloud...",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onErrorContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = onStopSpeaking,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_stop),
                    contentDescription = "Stop speaking",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Stop Speaking", maxLines = 1, softWrap = false)
            }
        }
    }
}
