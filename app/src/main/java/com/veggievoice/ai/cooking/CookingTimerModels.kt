package com.veggievoice.ai.cooking

import java.util.Locale

enum class CookingTimerStatus {
    RUNNING,
    PAUSED,
    COMPLETED,
    CANCELLED
}

data class CookingTimer(
    val id: String,
    val label: String,
    val stepIndex: Int, // -1 for manual voice timers not tied to a specific step
    val totalSeconds: Int,
    val remainingSeconds: Int,
    val endTimeEpochMs: Long,
    val status: CookingTimerStatus,
    val completionMessage: String,
    val isAutoStarted: Boolean = false
) {
    val formattedRemaining: String
        get() = formatSeconds(remainingSeconds.coerceAtLeast(0))

    val progress: Float
        get() = if (totalSeconds <= 0) 0f else (1f - remainingSeconds.toFloat() / totalSeconds.toFloat()).coerceIn(0f, 1f)

    companion object {
        fun formatSeconds(seconds: Int): String {
            val safe = seconds.coerceAtLeast(0)
            val hrs = safe / 3600
            val mins = (safe % 3600) / 60
            val secs = safe % 60
            return if (hrs > 0) {
                String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
            } else {
                String.format(Locale.US, "%02d:%02d", mins, secs)
            }
        }
    }
}

data class ParsedDuration(
    val durationSeconds: Int,
    val label: String
)

sealed interface LiveVoiceCommand {
    data object Done : LiveVoiceCommand
    data object PreviousStep : LiveVoiceCommand
    data object Repeat : LiveVoiceCommand
    data object PauseCooking : LiveVoiceCommand
    data object ResumeCooking : LiveVoiceCommand
    data object StopCooking : LiveVoiceCommand
    data class SetTimer(val durationSeconds: Int, val label: String) : LiveVoiceCommand
    data object TimeRemaining : LiveVoiceCommand
    data class Question(val text: String) : LiveVoiceCommand
}

/**
 * Pure-Kotlin parser for extracting automatic cooking timers from recipe steps
 * and recognizing hands-free live cooking voice commands in English, Hindi, Marathi, and Hinglish.
 */
object CookingStepParser {

    private val hoursRegex = Regex(
        """(\d+)\s*(?:hr|hrs|hour|hours|घंटा|घंटे|तास)(?=$|[\s.,!?।;:)–-])""",
        RegexOption.IGNORE_CASE
    )
    private val minutesRangeRegex = Regex(
        """(\d+)\s*(?:-|–|to|से|ते)\s*(\d+)\s*(?:min|mins|minute|minutes|मिनट|मिनिट|मिनिटे)(?=$|[\s.,!?।;:)–-])""",
        RegexOption.IGNORE_CASE
    )
    private val minutesRegex = Regex(
        """(\d+)\s*(?:min|mins|minute|minutes|मिनट|मिनिट|मिनिटे)(?=$|[\s.,!?।;:)–-])""",
        RegexOption.IGNORE_CASE
    )
    private val secondsRegex = Regex(
        """(\d+)\s*(?:sec|secs|second|seconds|सेकंड|सेकंद)(?=$|[\s.,!?।;:)–-])""",
        RegexOption.IGNORE_CASE
    )

    private val labelHints = listOf(
        "onion" to "Onions",
        "प्याज" to "Onions",
        "कांदा" to "Onions",
        "tomato" to "Tomatoes",
        "टमाटर" to "Tomatoes",
        "टोमॅटो" to "Tomatoes",
        "potato" to "Potatoes",
        "आलू" to "Potatoes",
        "बटाटा" to "Potatoes",
        "simmer" to "Simmering",
        "उबाल" to "Simmering",
        "उकळ" to "Simmering",
        "boil" to "Boiling",
        "sauté" to "Sautéing",
        "saute" to "Sautéing",
        "fry" to "Frying",
        "roast" to "Roasting",
        "steam" to "Steaming",
        "rest" to "Resting",
        "soak" to "Soaking",
        "marinat" to "Marinating",
        "masala" to "Masala",
        "curry" to "Curry",
        "dal" to "Dal",
        "rice" to "Rice"
    )

    /**
     * Builds a deterministic ID for an auto-started step timer so repeating the same step
     * never creates a duplicate timer.
     */
    fun autoTimerId(stepIndex: Int, durationSeconds: Int): String {
        return "auto_step_${stepIndex}_$durationSeconds"
    }

    /**
     * Extracts a cooking duration and human-friendly label from a step instruction.
     * Returns null if the instruction does not specify a timer duration.
     */
    fun extractDuration(stepText: String): ParsedDuration? {
        val cleaned = stepText.trim()
        if (cleaned.isEmpty()) return null
        val lower = cleaned.lowercase(Locale.ROOT)

        val seconds = when {
            "half an hour" in lower || "half hour" in lower || "आधा घंटा" in lower || "अर्धा तास" in lower -> 1800
            minutesRangeRegex.containsMatchIn(lower) -> {
                val match = minutesRangeRegex.find(lower)!!
                // Use the lower bound of a range so the cook checks before food overcooks.
                (match.groupValues[1].toIntOrNull() ?: 0) * 60
            }
            minutesRegex.containsMatchIn(lower) -> {
                val match = minutesRegex.find(lower)!!
                (match.groupValues[1].toIntOrNull() ?: 0) * 60
            }
            hoursRegex.containsMatchIn(lower) -> {
                val match = hoursRegex.find(lower)!!
                (match.groupValues[1].toIntOrNull() ?: 0) * 3600
            }
            secondsRegex.containsMatchIn(lower) -> {
                val match = secondsRegex.find(lower)!!
                match.groupValues[1].toIntOrNull() ?: 0
            }
            else -> 0
        }

        if (seconds < 5 || seconds > 6 * 3600) return null

        val label = labelHints.firstOrNull { (keyword, _) -> keyword in lower }?.second ?: "Cooking"
        return ParsedDuration(durationSeconds = seconds, label = label)
    }

    /**
     * Parses a spoken transcript into a structured live-cooking control command
     * or falls back to [LiveVoiceCommand.Question] for natural Gemini Q&A.
     */
    fun parseVoiceCommand(transcript: String): LiveVoiceCommand {
        val cleaned = transcript.trim()
        if (cleaned.isEmpty()) return LiveVoiceCommand.Question("")
        val lower = cleaned.lowercase(Locale.ROOT)
            .replace(Regex("[.!?।,]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        // Manual timer / extend timer request
        val mentionsTimer = "timer" in lower || "टाइमर" in lower || "टायमर" in lower || "alarm" in lower ||
            "more time" in lower || "increase" in lower || "extend" in lower || "more minute" in lower ||
            "और समय" in lower || "अधिक वेळ" in lower
        if (mentionsTimer && !("left" in lower || "remaining" in lower || "बचा" in lower || "बाकी" in lower)) {
            val parsed = extractDuration(cleaned)
            if (parsed != null) {
                val label = if (parsed.label == "Cooking") "Manual timer" else parsed.label
                return LiveVoiceCommand.SetTimer(parsed.durationSeconds, label)
            }
        }

        // Time remaining query
        if (
            "how much time" in lower || "time left" in lower || "time remaining" in lower ||
            "timer left" in lower || "kitna time" in lower || "kitna samay" in lower ||
            "कितना समय" in lower || "कितना टाइम" in lower || "किती वेळ" in lower
        ) {
            return LiveVoiceCommand.TimeRemaining
        }

        // Stop / End cooking session
        if (
            lower in setOf("stop cooking", "end cooking", "quit cooking", "exit cooking", "finish cooking", "stop session") ||
            "stop cooking" in lower || "end cooking" in lower || "कुकिंग बंद" in lower || "स्वयंपाक थांबवा" in lower
        ) {
            return LiveVoiceCommand.StopCooking
        }

        // Pause cooking
        if (
            lower in setOf("pause cooking", "pause", "hold on", "wait", "रुको", "थांबा") ||
            "pause cooking" in lower
        ) {
            return LiveVoiceCommand.PauseCooking
        }

        // Resume / Continue cooking
        if (
            lower in setOf("continue cooking", "resume cooking", "continue", "resume", "carry on", "चालू करा", "जारी रखो") ||
            "continue cooking" in lower || "resume cooking" in lower
        ) {
            return LiveVoiceCommand.ResumeCooking
        }

        // Previous step / Go back
        if (
            lower in setOf("go back", "previous", "previous step", "last step", "back", "peeche", "मागे", "पिछला स्टेप") ||
            "go back" in lower || "previous step" in lower
        ) {
            return LiveVoiceCommand.PreviousStep
        }

        // Repeat instruction
        if (
            lower in setOf("repeat", "repeat instruction", "repeat step", "say again", "again", "dobara", "फिर से", "पुन्हा सांगा") ||
            "repeat that" in lower || "repeat step" in lower || "repeat instruction" in lower
        ) {
            return LiveVoiceCommand.Repeat
        }

        // Done / Yes / Next step
        if (
            lower in setOf(
                "yes", "yeah", "yep", "yes done", "yes go next", "go next", "move on",
                "done", "next", "next step", "finished", "ready", "okay next", "ok next",
                "ho gaya", "hogaya", "agla", "agla step", "haan", "ha",
                "झाले", "पुढे", "पुढची स्टेप", "हो", "होय", "हो गया", "अगला स्टेप", "हां", "हाँ"
            ) ||
            "next step" in lower || "finished this step" in lower || "completed this step" in lower ||
            "i am done" in lower || "i'm done" in lower || "go next" in lower
        ) {
            return LiveVoiceCommand.Done
        }

        return LiveVoiceCommand.Question(cleaned)
    }

    fun formatDurationSpeech(totalSeconds: Int, languageCode: String): String {
        val mins = totalSeconds / 60
        val secs = totalSeconds % 60
        return when (languageCode) {
            "hi" -> when {
                mins > 0 && secs == 0 -> "$mins मिनट"
                mins > 0 -> "$mins मिनट और $secs सेकंड"
                else -> "$secs सेकंड"
            }
            "mr" -> when {
                mins > 0 && secs == 0 -> "$mins मिनिटे"
                mins > 0 -> "$mins मिनिटे आणि $secs सेकंद"
                else -> "$secs सेकंद"
            }
            else -> when {
                mins > 0 && secs == 0 -> if (mins == 1) "1 minute" else "$mins minutes"
                mins > 0 -> "$mins min $secs sec"
                else -> "$secs seconds"
            }
        }
    }

    fun buildCompletionMessage(
        label: String,
        totalSeconds: Int,
        nextStepText: String?,
        languageCode: String
    ): String {
        val dur = formatDurationSpeech(totalSeconds, languageCode)
        return when (languageCode) {
            "hi" -> {
                if (!nextStepText.isNullOrBlank()) {
                    "आपका $dur का $label टाइमर पूरा हो गया है! क्या यह कदम पूरा हुआ? अगले कदम के लिए हां दबाएं, या और समय जोड़ें।"
                } else {
                    "आपका $dur का $label टाइमर पूरा हो गया है! क्या डिश तैयार है? पूरा करने के लिए हां दबाएं, या और समय जोड़ें।"
                }
            }
            "mr" -> {
                if (!nextStepText.isNullOrBlank()) {
                    "तुमचा $dur चा $label टायमर पूर्ण झाला आहे! ही पायरी पूर्ण झाली का? पुढच्या पायरीसाठी हो दाबा, किंवा अधिक वेळ जोडा."
                } else {
                    "तुमचा $dur चा $label टायमर पूर्ण झाला आहे! पदार्थ तयार आहे का? पूर्ण करण्यासाठी हो दाबा, किंवा अधिक वेळ जोडा."
                }
            }
            else -> {
                if (!nextStepText.isNullOrBlank()) {
                    "Your $dur $label timer is complete! Is this step done? Tap Yes to go to the next step, or add more time."
                } else {
                    "Your $dur $label timer is complete! Is the dish ready? Tap Yes to finish, or add more time."
                }
            }
        }
    }

    fun formatRemainingSpeech(timers: List<CookingTimer>, languageCode: String): String {
        val active = timers.filter { it.status == CookingTimerStatus.RUNNING || it.status == CookingTimerStatus.PAUSED }
        if (active.isEmpty()) {
            return when (languageCode) {
                "hi" -> "अभी कोई टाइमर चालू नहीं है।"
                "mr" -> "सध्या कोणताही टायमर सुरू नाही."
                else -> "There are no active timers right now."
            }
        }
        return active.joinToString(" ") { timer ->
            val left = formatDurationSpeech(timer.remainingSeconds, languageCode)
            val stateHint = if (timer.status == CookingTimerStatus.PAUSED) " (paused)" else ""
            when (languageCode) {
                "hi" -> "आपके ${timer.label} टाइमर में $left बाकी हैं$stateHint।"
                "mr" -> "तुमच्या ${timer.label} टायमरमध्ये $left बाकी आहेत$stateHint."
                else -> "Your ${timer.label} timer has $left remaining$stateHint."
            }
        }
    }
}
