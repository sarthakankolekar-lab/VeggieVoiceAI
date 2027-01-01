package com.veggievoice.ai.cooking

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

data class AlarmScheduleResult(
    val scheduled: Boolean,
    val usedExactFallback: Boolean
)

/**
 * Abstraction for scheduling and cancelling cooking timer alarms (injectable for JVM tests).
 */
interface TimerAlarmScheduler {
    fun scheduleTimer(timer: CookingTimer, recipeName: String): AlarmScheduleResult
    fun cancelTimer(timerId: String)
    fun cancelAll(timerIds: Collection<String>)
    fun canScheduleExactAlarms(): Boolean
    fun triggerAlarmNow(timer: CookingTimer, recipeName: String) {}
    fun stopAlarmNow() {}
}

/**
 * Schedules cooking timer completion alarms via Android [AlarmManager].
 * Respects Android 12+ exact-alarm restrictions and falls back cleanly to
 * [AlarmManager.setAndAllowWhileIdle] when exact alarms are unavailable.
 */
class AndroidTimerAlarmScheduler(
    private val context: Context
) : TimerAlarmScheduler {

    private val alarmManager: AlarmManager? =
        context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    override fun canScheduleExactAlarms(): Boolean {
        val manager = alarmManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            manager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    override fun scheduleTimer(timer: CookingTimer, recipeName: String): AlarmScheduleResult {
        CookingTimerAlarmReceiver.clearDismissed(timer.id)
        val manager = alarmManager ?: return AlarmScheduleResult(scheduled = false, usedExactFallback = true)
        val pendingIntent = buildPendingIntent(timer, recipeName)

        return try {
            val triggerAt = maxOf(timer.endTimeEpochMs, System.currentTimeMillis() + 1_000L)
            if (canScheduleExactAlarms()) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
                AlarmScheduleResult(scheduled = true, usedExactFallback = false)
            } else {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
                AlarmScheduleResult(scheduled = true, usedExactFallback = true)
            }
        } catch (_: SecurityException) {
            try {
                val triggerAt = maxOf(timer.endTimeEpochMs, System.currentTimeMillis() + 1_000L)
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
                AlarmScheduleResult(scheduled = true, usedExactFallback = true)
            } catch (_: Exception) {
                AlarmScheduleResult(scheduled = false, usedExactFallback = true)
            }
        } catch (_: Exception) {
            AlarmScheduleResult(scheduled = false, usedExactFallback = true)
        }
    }

    override fun cancelTimer(timerId: String) {
        CookingTimerAlarmReceiver.markDismissed(timerId, context)
        val manager = alarmManager
        val intent = Intent(context, CookingTimerAlarmReceiver::class.java).apply {
            action = CookingTimerAlarmReceiver.ACTION_TIMER_FINISHED
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCodeFor(timerId),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pendingIntent != null) {
            manager?.cancel(pendingIntent)
            pendingIntent.cancel()
        }
        val notifManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        notifManager?.cancel(requestCodeFor(timerId))
    }

    override fun cancelAll(timerIds: Collection<String>) {
        CookingTimerAlarmReceiver.stopActiveAlarmSound(context)
        timerIds.forEach { cancelTimer(it) }
    }

    override fun triggerAlarmNow(timer: CookingTimer, recipeName: String) {
        CookingTimerAlarmReceiver.triggerAlarmAlert(
            context = context,
            timerId = timer.id,
            recipeName = recipeName,
            label = timer.label,
            stepNumber = timer.stepIndex + 1,
            message = timer.completionMessage
        )
    }

    override fun stopAlarmNow() {
        CookingTimerAlarmReceiver.stopActiveAlarmSound(context)
    }

    private fun buildPendingIntent(timer: CookingTimer, recipeName: String): PendingIntent {
        val intent = Intent(context, CookingTimerAlarmReceiver::class.java).apply {
            action = CookingTimerAlarmReceiver.ACTION_TIMER_FINISHED
            putExtra(CookingTimerAlarmReceiver.EXTRA_TIMER_ID, timer.id)
            putExtra(CookingTimerAlarmReceiver.EXTRA_TIMER_LABEL, timer.label)
            putExtra(CookingTimerAlarmReceiver.EXTRA_RECIPE_NAME, recipeName)
            putExtra(CookingTimerAlarmReceiver.EXTRA_STEP_NUMBER, timer.stepIndex + 1)
            putExtra(CookingTimerAlarmReceiver.EXTRA_MESSAGE, timer.completionMessage)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCodeFor(timer.id),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        fun requestCodeFor(timerId: String): Int {
            return (timerId.hashCode() and 0x7FFFFFFF).coerceAtLeast(1001)
        }
    }
}
