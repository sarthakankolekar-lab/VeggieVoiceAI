package com.veggievoice.ai.cooking

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import com.veggievoice.ai.MainActivity
import com.veggievoice.ai.R
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class TimerCompletedEvent(
    val timerId: String,
    val message: String
)

/**
 * In-process bridge notifying the active ViewModel when a scheduled timer fires.
 */
object CookingTimerEventBus {
    private val _completedEvents = MutableSharedFlow<TimerCompletedEvent>(extraBufferCapacity = 16)
    val completedEvents: SharedFlow<TimerCompletedEvent> = _completedEvents.asSharedFlow()

    fun emit(timerId: String, message: String) {
        _completedEvents.tryEmit(TimerCompletedEvent(timerId = timerId, message = message))
    }
}

/**
 * Receives cooking timer completion broadcasts from [android.app.AlarmManager],
 * posts a high-priority alarm notification, plays a reliable looping USAGE_ALARM ringtone
 * with vibration, and notifies the foreground UI/TTS if active.
 */
class CookingTimerAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_TIMER_FINISHED) return

        val timerId = intent.getStringExtra(EXTRA_TIMER_ID).orEmpty()
        val label = intent.getStringExtra(EXTRA_TIMER_LABEL).orEmpty().ifBlank { "Cooking timer" }
        val recipeName = intent.getStringExtra(EXTRA_RECIPE_NAME).orEmpty().ifBlank { "VeggieVoice AI" }
        val stepNumber = intent.getIntExtra(EXTRA_STEP_NUMBER, 0)
        val message = intent.getStringExtra(EXTRA_MESSAGE).orEmpty()
            .ifBlank { "Your $label timer is complete. Please check your dish." }

        triggerAlarmAlert(context, timerId, recipeName, label, stepNumber, message)

        if (timerId.isNotBlank()) {
            CookingTimerEventBus.emit(timerId, message)
        }
    }

    companion object {
        const val CHANNEL_ID = "veggievoice_cooking_timers_v2"
        private const val LEGACY_CHANNEL_ID = "veggievoice_cooking_timers"
        const val ACTION_TIMER_FINISHED = "com.veggievoice.ai.ACTION_TIMER_FINISHED"
        const val EXTRA_TIMER_ID = "extra_timer_id"
        const val EXTRA_TIMER_LABEL = "extra_timer_label"
        const val EXTRA_RECIPE_NAME = "extra_recipe_name"
        const val EXTRA_STEP_NUMBER = "extra_step_number"
        const val EXTRA_MESSAGE = "extra_message"

        private const val MAX_RING_DURATION_MS = 60_000L

        private val alarmLock = Any()
        private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
        private val activeRingtones = mutableListOf<Ringtone>()
        private var activeVibrator: Vibrator? = null
        private val activeNotificationIds = mutableSetOf<Int>()
        private val dismissedTimerIds = mutableSetOf<String>()
        private var activeAlertTimerId: String? = null
        private var lastAlertTimerId: String? = null
        private var lastAlertTimestampMs: Long = 0L

        private val autoStopRunnable = Runnable { stopActiveAlarmSound() }

        /**
         * Allows a re-scheduled / extended timer ID to ring again when its new deadline fires.
         */
        fun clearDismissed(timerId: String) {
            if (timerId.isBlank()) return
            synchronized(alarmLock) {
                dismissedTimerIds.remove(timerId)
                if (lastAlertTimerId == timerId) {
                    lastAlertTimerId = null
                    lastAlertTimestampMs = 0L
                }
            }
        }

        /**
         * Marks a timer ID as dismissed so late AlarmManager broadcasts cannot restart the alarm.
         */
        fun markDismissed(timerId: String, context: Context? = null) {
            if (timerId.isBlank()) return
            synchronized(alarmLock) {
                dismissedTimerIds.add(timerId)
                if (activeAlertTimerId == timerId) {
                    stopActiveAlarmSoundLocked(context)
                }
            }
        }

        /**
         * Posts a high-priority silent alarm notification (so NotificationManager never plays a
         * second unstoppable sound) and plays our single controllable looping USAGE_ALARM
         * ringtone + vibration. Thread-safe and deduplicated per timer ID.
         */
        fun triggerAlarmAlert(
            context: Context,
            timerId: String,
            recipeName: String,
            label: String,
            stepNumber: Int,
            message: String
        ) {
            val now = System.currentTimeMillis()
            synchronized(alarmLock) {
                if (timerId.isNotBlank() && timerId in dismissedTimerIds) {
                    return
                }
                if (timerId.isNotBlank() && timerId == lastAlertTimerId && (now - lastAlertTimestampMs) < 5_000L) {
                    return
                }
                lastAlertTimerId = timerId
                lastAlertTimestampMs = now
                activeAlertTimerId = timerId.ifBlank { null }

                ensureNotificationChannel(context)
                postNotification(context, timerId, recipeName, label, stepNumber, message)
                startAlarmRingtoneAndVibrationLocked(context)
            }
        }

        /**
         * Unconditionally stops all active alarm ringtones, cancels vibration, marks the
         * currently ringing timer as dismissed, and clears posted timer notifications.
         */
        fun stopActiveAlarmSound(context: Context? = null) {
            synchronized(alarmLock) {
                activeAlertTimerId?.let { dismissedTimerIds.add(it) }
                stopActiveAlarmSoundLocked(context)
            }
        }

        private fun stopActiveAlarmSoundLocked(context: Context?) {
            activeAlertTimerId = null
            try {
                mainHandler.removeCallbacks(autoStopRunnable)
            } catch (_: Exception) {
                // Ignore if handler not initialized
            }

            // Always call isLooping = false and stop() unconditionally (do NOT gate on isPlaying,
            // because isPlaying can return false while a looping Ringtone is still starting on OEM ROMs).
            val toStop = activeRingtones.toList()
            activeRingtones.clear()
            for (ringtone in toStop) {
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        ringtone.isLooping = false
                    }
                    ringtone.stop()
                } catch (_: Exception) {
                    // Ignore cleanup errors
                }
            }

            val vibrator = activeVibrator
            activeVibrator = null
            try {
                vibrator?.cancel()
            } catch (_: Exception) {
                // Ignore cleanup errors
            }

            val notifIds = activeNotificationIds.toList()
            if (context != null && notifIds.isNotEmpty()) {
                val manager = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                notifIds.forEach { id ->
                    try {
                        manager?.cancel(id)
                    } catch (_: Exception) {
                        // Ignore cleanup errors
                    }
                }
                activeNotificationIds.clear()
            }
        }

        private fun startAlarmRingtoneAndVibrationLocked(context: Context) {
            stopActiveAlarmSoundLocked(context)
            val appCtx = context.applicationContext

            try {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                if (uri != null) {
                    val ringtone = RingtoneManager.getRingtone(appCtx, uri)
                    if (ringtone != null) {
                        ringtone.audioAttributes = AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            ringtone.isLooping = true
                        }
                        activeRingtones.add(ringtone)
                        ringtone.play()
                    }
                }
            } catch (_: Exception) {
                // Fail gracefully on devices without ringtone playback
            }

            try {
                val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vm = appCtx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                    vm?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    appCtx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
                if (vibrator != null && vibrator.hasVibrator()) {
                    activeVibrator = vibrator
                    val pattern = longArrayOf(0, 500, 300, 500, 300)
                    vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0))
                }
            } catch (_: Exception) {
                // Fail gracefully if vibrator is unavailable
            }

            try {
                mainHandler.postDelayed(autoStopRunnable, MAX_RING_DURATION_MS)
            } catch (_: Exception) {
                // Ignore if main looper unavailable
            }
        }

        private fun ensureNotificationChannel(context: Context) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            // Remove the old sound-playing channel so Android never plays a separate unstoppable alarm.
            try {
                if (manager.getNotificationChannel(LEGACY_CHANNEL_ID) != null) {
                    manager.deleteNotificationChannel(LEGACY_CHANNEL_ID)
                }
            } catch (_: Exception) {
                // Ignore cleanup errors
            }
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return

            val channel = NotificationChannel(
                CHANNEL_ID,
                "Live Cooking Timers",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts when a VeggieVoice AI cooking step timer finishes."
                // Sound and vibration are controlled directly by activeRingtones/activeVibrator
                // so tapping Yes or Stop Alarm silences everything immediately.
                enableVibration(false)
                setSound(null, null)
            }
            manager.createNotificationChannel(channel)
        }

        private fun postNotification(
            context: Context,
            timerId: String,
            recipeName: String,
            label: String,
            stepNumber: Int,
            message: String
        ) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val contentPendingIntent = PendingIntent.getActivity(
                context,
                0,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val title = if (stepNumber > 0) {
                "$label done • $recipeName (Step $stepNumber)"
            } else {
                "$label done • $recipeName"
            }

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_clock)
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setSilent(true)
                .setAutoCancel(true)
                .setContentIntent(contentPendingIntent)
                .build()

            val notifId = AndroidTimerAlarmScheduler.requestCodeFor(timerId.ifBlank { label })
            activeNotificationIds.add(notifId)
            try {
                manager.notify(notifId, notification)
            } catch (_: SecurityException) {
                // POST_NOTIFICATIONS denied on Android 13+; foreground alarm & TTS still run.
            }
        }
    }
}
