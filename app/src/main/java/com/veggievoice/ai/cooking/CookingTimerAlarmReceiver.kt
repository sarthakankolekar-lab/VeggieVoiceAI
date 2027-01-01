package com.veggievoice.ai.cooking

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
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
 * posts a high-priority notification with alarm sound (working even in the background),
 * plays a brief audible alarm ringtone, and notifies the foreground UI/TTS if active.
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

        ensureNotificationChannel(context)
        postNotification(context, timerId, recipeName, label, stepNumber, message)
        playBriefAlarmSound(context)

        if (timerId.isNotBlank()) {
            CookingTimerEventBus.emit(timerId, message)
        }
    }

    private fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return

        val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val channel = NotificationChannel(
            CHANNEL_ID,
            "Live Cooking Timers",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Alerts when a VeggieVoice AI cooking step timer finishes."
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 400, 200, 400, 200, 400)
            setSound(alarmUri, audioAttributes)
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
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .build()

        val notifId = AndroidTimerAlarmScheduler.requestCodeFor(timerId.ifBlank { label })
        try {
            manager.notify(notifId, notification)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS denied on Android 13+; foreground TTS/UI alert still runs.
        }
    }

    private fun playBriefAlarmSound(context: Context) {
        stopActiveAlarmSound()
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: return
            val ringtone = RingtoneManager.getRingtone(context.applicationContext, uri) ?: return
            activeRingtone = ringtone
            ringtone.play()
            Handler(Looper.getMainLooper()).postDelayed({
                if (activeRingtone === ringtone) {
                    stopActiveAlarmSound()
                }
            }, 15_000L)
        } catch (_: Exception) {
            // Fail gracefully on devices without ringtone playback
        }
    }

    companion object {
        const val CHANNEL_ID = "veggievoice_cooking_timers"
        const val ACTION_TIMER_FINISHED = "com.veggievoice.ai.ACTION_TIMER_FINISHED"
        const val EXTRA_TIMER_ID = "extra_timer_id"
        const val EXTRA_TIMER_LABEL = "extra_timer_label"
        const val EXTRA_RECIPE_NAME = "extra_recipe_name"
        const val EXTRA_STEP_NUMBER = "extra_step_number"
        const val EXTRA_MESSAGE = "extra_message"

        @Volatile
        private var activeRingtone: android.media.Ringtone? = null

        fun stopActiveAlarmSound() {
            val ringtone = activeRingtone ?: return
            activeRingtone = null
            try {
                if (ringtone.isPlaying) {
                    ringtone.stop()
                }
            } catch (_: Exception) {
                // Ignore cleanup errors
            }
        }
    }
}
