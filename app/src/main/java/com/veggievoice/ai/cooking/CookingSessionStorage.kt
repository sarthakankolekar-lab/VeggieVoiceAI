package com.veggievoice.ai.cooking

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class SavedCookingSession(
    val recipeId: String,
    val currentStepIndex: Int,
    val isPaused: Boolean,
    val timers: List<CookingTimer>
)

/**
 * Persists lightweight live cooking progress and active timer deadlines so sessions
 * survive app backgrounding and process recreation cleanly.
 */
interface CookingSessionStorage {
    fun save(session: SavedCookingSession)
    fun load(): SavedCookingSession?
    fun clear()
}

class SharedPreferencesCookingSessionStorage(context: Context) : CookingSessionStorage {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun save(session: SavedCookingSession) {
        try {
            val timersJson = JSONArray()
            session.timers.forEach { timer ->
                timersJson.put(
                    JSONObject().apply {
                        put("id", timer.id)
                        put("label", timer.label)
                        put("stepIndex", timer.stepIndex)
                        put("totalSeconds", timer.totalSeconds)
                        put("remainingSeconds", timer.remainingSeconds)
                        put("endTimeEpochMs", timer.endTimeEpochMs)
                        put("status", timer.status.name)
                        put("completionMessage", timer.completionMessage)
                        put("isAutoStarted", timer.isAutoStarted)
                    }
                )
            }
            val payload = JSONObject().apply {
                put("recipeId", session.recipeId)
                put("currentStepIndex", session.currentStepIndex)
                put("isPaused", session.isPaused)
                put("timers", timersJson)
            }
            prefs.edit().putString(KEY_SESSION, payload.toString()).apply()
        } catch (_: Exception) {
            // Non-fatal persistence failure
        }
    }

    override fun load(): SavedCookingSession? {
        val raw = prefs.getString(KEY_SESSION, null) ?: return null
        return try {
            val obj = JSONObject(raw)
            val recipeId = obj.optString("recipeId").takeIf { it.isNotBlank() } ?: return null
            val stepIndex = obj.optInt("currentStepIndex", 0).coerceAtLeast(0)
            val isPaused = obj.optBoolean("isPaused", false)
            val arr = obj.optJSONArray("timers") ?: JSONArray()
            val timers = mutableListOf<CookingTimer>()
            for (i in 0 until arr.length()) {
                val t = arr.optJSONObject(i) ?: continue
                val status = runCatching {
                    CookingTimerStatus.valueOf(t.optString("status", CookingTimerStatus.PAUSED.name))
                }.getOrDefault(CookingTimerStatus.PAUSED)
                timers.add(
                    CookingTimer(
                        id = t.optString("id"),
                        label = t.optString("label", "Cooking"),
                        stepIndex = t.optInt("stepIndex", -1),
                        totalSeconds = t.optInt("totalSeconds", 60),
                        remainingSeconds = t.optInt("remainingSeconds", 0),
                        endTimeEpochMs = t.optLong("endTimeEpochMs", 0L),
                        status = status,
                        completionMessage = t.optString("completionMessage"),
                        isAutoStarted = t.optBoolean("isAutoStarted", false)
                    )
                )
            }
            SavedCookingSession(recipeId, stepIndex, isPaused, timers)
        } catch (_: Exception) {
            null
        }
    }

    override fun clear() {
        prefs.edit().remove(KEY_SESSION).apply()
    }

    companion object {
        private const val PREFS_NAME = "veggievoice_live_cooking_session"
        private const val KEY_SESSION = "active_session_json"
    }
}
