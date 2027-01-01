package com.veggievoice.ai.data.repository

import com.veggievoice.ai.data.model.Recipe
import com.veggievoice.ai.data.model.RecipeMatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class ConversationMessage(
    val role: String, // "user" or "assistant"
    val text: String
)

data class AssistantTurnResult(
    val reply: String,
    val ingredients: List<String>,
    val excludedIngredients: List<String>,
    val preferences: List<String>,
    val cookingTimeMinutes: Int,
    val shouldRecommend: Boolean,
    val recommendations: List<RecipeMatch>,
    val usedFallback: Boolean = false,
    val detectedLanguage: String? = null,
    val languageName: String? = null,
    val ttsLocale: String? = null
)

data class AssistantExplainResult(
    val explanation: String,
    val usedFallback: Boolean = false,
    val detectedLanguage: String? = null,
    val languageName: String? = null,
    val ttsLocale: String? = null
)

data class AssistantChatResult(
    val answer: String,
    val nextStepIndex: Int? = null,
    val usedFallback: Boolean = false,
    val detectedLanguage: String? = null,
    val languageName: String? = null,
    val ttsLocale: String? = null
)

/**
 * Contract for the conversational Gemini cooking assistant backed by the FastAPI Render service.
 */
interface CookingAssistantService {
    suspend fun understandRequest(
        message: String,
        currentIngredients: List<String>,
        currentCookingTimeMinutes: Int,
        currentPreferences: List<String>,
        currentExcludedIngredients: List<String>,
        conversationHistory: List<ConversationMessage>,
        currentLanguage: String? = null,
        sttLanguageCode: String? = null
    ): Result<AssistantTurnResult>

    suspend fun explainRecipe(
        recipe: Recipe,
        userIngredients: List<String>,
        conversationHistory: List<ConversationMessage>,
        language: String? = null
    ): Result<AssistantExplainResult>

    suspend fun answerRecipeQuestion(
        question: String,
        recipe: Recipe,
        userIngredients: List<String>,
        currentStepIndex: Int,
        conversationHistory: List<ConversationMessage>,
        language: String? = null,
        sttLanguageCode: String? = null
    ): Result<AssistantChatResult>
}

/**
 * HTTP client calling the additive conversational endpoints on the existing Render backend:
 *  - POST /api/assistant/understand
 *  - POST /api/assistant/explain
 *  - POST /api/assistant/chat
 */
class RemoteCookingAssistantService(
    private val baseUrl: String
) : CookingAssistantService {

    override suspend fun understandRequest(
        message: String,
        currentIngredients: List<String>,
        currentCookingTimeMinutes: Int,
        currentPreferences: List<String>,
        currentExcludedIngredients: List<String>,
        conversationHistory: List<ConversationMessage>,
        currentLanguage: String?,
        sttLanguageCode: String?
    ): Result<AssistantTurnResult> = withContext(Dispatchers.IO) {
        val body = buildString {
            append('{')
            append("\"message\":\"${RemoteRecipeRecommendationService.jsonEscape(message)}\",")
            append("\"current_ingredients\":${RemoteRecipeRecommendationService.jsonStringArray(currentIngredients)},")
            append("\"current_cooking_time_minutes\":$currentCookingTimeMinutes,")
            append("\"current_preferences\":${RemoteRecipeRecommendationService.jsonStringArray(currentPreferences)},")
            append("\"current_excluded_ingredients\":${RemoteRecipeRecommendationService.jsonStringArray(currentExcludedIngredients)},")
            append("\"conversation_history\":${historyToJson(conversationHistory)}")
            if (!currentLanguage.isNullOrBlank()) {
                append(",\"current_language\":\"${RemoteRecipeRecommendationService.jsonEscape(currentLanguage)}\"")
            }
            if (!sttLanguageCode.isNullOrBlank()) {
                append(",\"stt_language_code\":\"${RemoteRecipeRecommendationService.jsonEscape(sttLanguageCode)}\"")
            }
            append('}')
        }

        postJson("/api/assistant/understand", body, readTimeoutMs = 60_000).mapCatching { text ->
            parseUnderstandJson(text)
        }
    }

    override suspend fun explainRecipe(
        recipe: Recipe,
        userIngredients: List<String>,
        conversationHistory: List<ConversationMessage>,
        language: String?
    ): Result<AssistantExplainResult> = withContext(Dispatchers.IO) {
        val body = buildString {
            append('{')
            append("\"recipe\":${recipeToJson(recipe, userIngredients)},")
            append("\"user_ingredients\":${RemoteRecipeRecommendationService.jsonStringArray(userIngredients)},")
            append("\"conversation_history\":${historyToJson(conversationHistory)}")
            if (!language.isNullOrBlank()) {
                append(",\"language\":\"${RemoteRecipeRecommendationService.jsonEscape(language)}\"")
            }
            append('}')
        }

        postJson("/api/assistant/explain", body, readTimeoutMs = 45_000).mapCatching { text ->
            parseExplainJson(text)
        }
    }

    override suspend fun answerRecipeQuestion(
        question: String,
        recipe: Recipe,
        userIngredients: List<String>,
        currentStepIndex: Int,
        conversationHistory: List<ConversationMessage>,
        language: String?,
        sttLanguageCode: String?
    ): Result<AssistantChatResult> = withContext(Dispatchers.IO) {
        val body = buildString {
            append('{')
            append("\"question\":\"${RemoteRecipeRecommendationService.jsonEscape(question)}\",")
            append("\"recipe\":${recipeToJson(recipe, userIngredients)},")
            append("\"user_ingredients\":${RemoteRecipeRecommendationService.jsonStringArray(userIngredients)},")
            append("\"current_step_index\":$currentStepIndex,")
            append("\"conversation_history\":${historyToJson(conversationHistory)}")
            if (!language.isNullOrBlank()) {
                append(",\"language\":\"${RemoteRecipeRecommendationService.jsonEscape(language)}\"")
            }
            if (!sttLanguageCode.isNullOrBlank()) {
                append(",\"stt_language_code\":\"${RemoteRecipeRecommendationService.jsonEscape(sttLanguageCode)}\"")
            }
            append('}')
        }

        postJson("/api/assistant/chat", body, readTimeoutMs = 35_000).mapCatching { text ->
            parseChatJson(text)
        }
    }

    private fun postJson(path: String, requestBody: String, readTimeoutMs: Int): Result<String> {
        val endpoint = "${baseUrl.trimEnd('/')}$path"
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doInput = true
                doOutput = true
                useCaches = false
                connectTimeout = 25_000
                readTimeout = readTimeoutMs
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Accept", "application/json")
            }

            connection.outputStream.use { output ->
                output.write(requestBody.toByteArray(Charsets.UTF_8))
                output.flush()
            }

            val statusCode = connection.responseCode
            val stream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

            if (statusCode in 200..299) {
                Result.success(responseText)
            } else {
                val detail = parseErrorDetail(responseText, statusCode)
                Result.failure(IOException(detail))
            }
        } catch (e: IOException) {
            Result.failure(IOException("Could not reach cooking assistant server.", e))
        } catch (e: Exception) {
            Result.failure(IllegalStateException(e.message ?: "Assistant request failed.", e))
        } finally {
            connection?.disconnect()
        }
    }

    private fun parseErrorDetail(responseText: String, statusCode: Int): String {
        return try {
            val root = SimpleJsonParser(responseText).parse() as? Map<*, *>
            val detail = root?.get("detail") as? String
            detail?.takeIf { it.isNotBlank() } ?: "Assistant request failed (HTTP $statusCode)."
        } catch (_: Exception) {
            "Assistant request failed (HTTP $statusCode)."
        }
    }

    private fun historyToJson(history: List<ConversationMessage>): String {
        val recent = history.takeLast(12)
        return recent.joinToString(prefix = "[", postfix = "]", separator = ",") { msg ->
            val role = if (msg.role == "assistant") "assistant" else "user"
            "{\"role\":\"$role\",\"text\":\"${RemoteRecipeRecommendationService.jsonEscape(msg.text)}\"}"
        }
    }

    private fun recipeToJson(recipe: Recipe, userIngredients: List<String>): String {
        val normalizedUser = userIngredients.map { LocalRecipeMatcher.normalizeIngredient(it) }.toSet()
        val matched = mutableListOf<String>()
        val missing = mutableListOf<String>()
        for (ing in recipe.ingredients) {
            val norm = LocalRecipeMatcher.normalizeIngredient(ing.name)
            if (norm in normalizedUser || normalizedUser.any { it.isNotEmpty() && (norm.contains(it) || it.contains(norm)) }) {
                matched.add(ing.name)
            } else {
                missing.add(ing.name)
            }
        }

        val ingredientsJson = recipe.ingredients.joinToString(prefix = "[", postfix = "]", separator = ",") { ing ->
            "{\"name\":\"${RemoteRecipeRecommendationService.jsonEscape(ing.name)}\",\"quantity\":\"${RemoteRecipeRecommendationService.jsonEscape(ing.quantity)}\"}"
        }
        val optionalIngredientsJson = recipe.optionalIngredients.joinToString(prefix = "[", postfix = "]", separator = ",") { ing ->
            "{\"name\":\"${RemoteRecipeRecommendationService.jsonEscape(ing.name)}\",\"quantity\":\"${RemoteRecipeRecommendationService.jsonEscape(ing.quantity)}\"}"
        }

        return buildString {
            append('{')
            append("\"id\":\"${RemoteRecipeRecommendationService.jsonEscape(recipe.id)}\",")
            append("\"name\":\"${RemoteRecipeRecommendationService.jsonEscape(recipe.name)}\",")
            append("\"description\":\"${RemoteRecipeRecommendationService.jsonEscape(recipe.description)}\",")
            append("\"ingredients\":$ingredientsJson,")
            append("\"optional_ingredients\":$optionalIngredientsJson,")
            append("\"steps\":${RemoteRecipeRecommendationService.jsonStringArray(recipe.steps)},")
            append("\"prep_time_minutes\":${recipe.prepTimeMinutes.coerceIn(0, 120)},")
            append("\"cooking_time_minutes\":${recipe.cookingTimeMinutes.coerceIn(1, 180)},")
            append("\"difficulty\":\"${recipe.difficulty.name}\",")
            append("\"servings\":${recipe.servings.coerceIn(1, 20)},")
            append("\"serving_suggestions\":\"${RemoteRecipeRecommendationService.jsonEscape(recipe.servingSuggestions)}\",")
            append("\"missing_note\":\"${RemoteRecipeRecommendationService.jsonEscape(recipe.missingNote)}\",")
            append("\"matched_ingredients\":${RemoteRecipeRecommendationService.jsonStringArray(matched)},")
            append("\"missing_ingredients\":${RemoteRecipeRecommendationService.jsonStringArray(missing)}")
            append('}')
        }
    }

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun parseUnderstandJson(responseText: String): AssistantTurnResult {
            val root = SimpleJsonParser(responseText).parse() as? Map<String, Any?>
                ?: throw IllegalArgumentException("Invalid assistant response JSON.")
            val reply = (root["reply"] as? String)?.trim().orEmpty()
            if (reply.isEmpty()) throw IllegalArgumentException("Assistant returned an empty reply.")

            val ingredients = RemoteRecipeRecommendationService.toStringList(root["ingredients"])
            val excluded = RemoteRecipeRecommendationService.toStringList(root["excluded_ingredients"])
            val preferences = RemoteRecipeRecommendationService.toStringList(root["preferences"])
            val cookingTime = ((root["cooking_time_minutes"] as? Number)?.toInt() ?: 30).coerceIn(5, 180)
            val shouldRecommend = (root["should_recommend"] as? Boolean) ?: false
            val recommendations = RemoteRecipeRecommendationService.parseRecipeMatchList(root["recommendations"])

            return AssistantTurnResult(
                reply = reply,
                ingredients = ingredients,
                excludedIngredients = excluded,
                preferences = preferences,
                cookingTimeMinutes = cookingTime,
                shouldRecommend = shouldRecommend && recommendations.isNotEmpty(),
                recommendations = recommendations,
                usedFallback = false,
                detectedLanguage = (root["detected_language"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
                languageName = (root["language_name"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
                ttsLocale = (root["tts_locale"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            )
        }

        @Suppress("UNCHECKED_CAST")
        fun parseExplainJson(responseText: String): AssistantExplainResult {
            val root = SimpleJsonParser(responseText).parse() as? Map<String, Any?>
                ?: throw IllegalArgumentException("Invalid explanation response JSON.")
            val explanation = (root["explanation"] as? String)?.trim().orEmpty()
            if (explanation.isEmpty()) throw IllegalArgumentException("Assistant returned an empty explanation.")
            return AssistantExplainResult(
                explanation = explanation,
                usedFallback = false,
                detectedLanguage = (root["detected_language"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
                languageName = (root["language_name"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
                ttsLocale = (root["tts_locale"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            )
        }

        @Suppress("UNCHECKED_CAST")
        fun parseChatJson(responseText: String): AssistantChatResult {
            val root = SimpleJsonParser(responseText).parse() as? Map<String, Any?>
                ?: throw IllegalArgumentException("Invalid chat response JSON.")
            val answer = (root["answer"] as? String)?.trim().orEmpty()
            if (answer.isEmpty()) throw IllegalArgumentException("Assistant returned an empty answer.")
            val nextStep = (root["next_step_index"] as? Number)?.toInt()
            return AssistantChatResult(
                answer = answer,
                nextStepIndex = nextStep,
                usedFallback = false,
                detectedLanguage = (root["detected_language"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
                languageName = (root["language_name"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
                ttsLocale = (root["tts_locale"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            )
        }
    }
}

/**
 * Pure-Kotlin fallback for natural-language parsing, spoken recipe explanations, and follow-up Q&A.
 * Keeps the app fully voice-first even offline or before updated backend routes are deployed on Render.
 */
object LocalCookingAssistantFallback {

    private val knownIngredients = listOf(
        "paneer" to "Paneer",
        "potatoes" to "Potato",
        "potato" to "Potato",
        "aloo" to "Potato",
        "tomatoes" to "Tomato",
        "tomato" to "Tomato",
        "tamatar" to "Tomato",
        "onions" to "Onion",
        "onion" to "Onion",
        "pyaz" to "Onion",
        "capsicum" to "Capsicum",
        "bell pepper" to "Capsicum",
        "bell peppers" to "Capsicum",
        "shimla mirch" to "Capsicum",
        "green peas" to "Green Peas",
        "peas" to "Green Peas",
        "matar" to "Green Peas",
        "cauliflower" to "Cauliflower",
        "gobi" to "Cauliflower",
        "gobhi" to "Cauliflower",
        "spinach" to "Spinach",
        "palak" to "Spinach",
        "okra" to "Bhindi",
        "bhindi" to "Bhindi",
        "ladyfinger" to "Bhindi",
        "carrot" to "Carrot",
        "carrots" to "Carrot",
        "gajar" to "Carrot",
        "beans" to "French Beans",
        "cabbage" to "Cabbage",
        "brinjal" to "Brinjal",
        "eggplant" to "Brinjal",
        "baingan" to "Brinjal",
        "mushroom" to "Mushroom",
        "mushrooms" to "Mushroom",
        "corn" to "Sweet Corn",
        "poha" to "Poha",
        "flattened rice" to "Poha",
        "sooji" to "Rava",
        "suji" to "Rava",
        "semolina" to "Rava",
        "rava" to "Rava",
        "rice" to "Rice",
        "basmati rice" to "Basmati Rice",
        "dal" to "Dal",
        "toor dal" to "Toor Dal",
        "moong dal" to "Moong Dal",
        "chana" to "Chickpeas",
        "chickpeas" to "Chickpeas",
        "rajma" to "Rajma",
        "curd" to "Curd",
        "yogurt" to "Curd",
        "dahi" to "Curd",
        "garlic" to "Garlic",
        "lahsun" to "Garlic",
        "ginger" to "Ginger",
        "adrak" to "Ginger",
        "coriander" to "Coriander Leaves",
        "cilantro" to "Coriander Leaves",
        "green chilli" to "Green Chilli",
        "green chili" to "Green Chilli",
        "chilli" to "Green Chilli",
        "lemon" to "Lemon",
        "peanuts" to "Peanuts",
        "coconut" to "Coconut",
        // Marathi & Hindi (Devanagari)
        "बटाटे" to "Potato",
        "बटाटा" to "Potato",
        "बटाट्या" to "Potato",
        "आलू" to "Potato",
        "आलु" to "Potato",
        "टोमॅटो" to "Tomato",
        "टमाटर" to "Tomato",
        "कांदे" to "Onion",
        "कांदा" to "Onion",
        "कांद्या" to "Onion",
        "प्याज" to "Onion",
        "प्याज़" to "Onion",
        "ढोबळी मिरची" to "Capsicum",
        "शिमला मिरची" to "Capsicum",
        "शिमला मिर्च" to "Capsicum",
        "वाटाणे" to "Green Peas",
        "वाटाणा" to "Green Peas",
        "मटार" to "Green Peas",
        "मटर" to "Green Peas",
        "पनीर" to "Paneer",
        "भेंडी" to "Bhindi",
        "भिंडी" to "Bhindi",
        "पालक" to "Spinach",
        "फ्लॉवर" to "Cauliflower",
        "फुलगोभी" to "Cauliflower",
        "गोभी" to "Cauliflower",
        "गाजर" to "Carrot",
        "कोबी" to "Cabbage",
        "पत्तागोभी" to "Cabbage",
        "वांगी" to "Brinjal",
        "बैंगन" to "Brinjal",
        "मशरूम" to "Mushroom",
        "पोहे" to "Poha",
        "पोहा" to "Poha",
        "रवा" to "Rava",
        "सूजी" to "Rava",
        "तांदूळ" to "Rice",
        "चावल" to "Rice",
        "डाळ" to "Dal",
        "दाल" to "Dal",
        "दही" to "Curd",
        "लसूण" to "Garlic",
        "लहसुन" to "Garlic",
        "आले" to "Ginger",
        "अदरक" to "Ginger",
        "कोथिंबीर" to "Coriander Leaves",
        "धनिया" to "Coriander Leaves",
        "हिरवी मिरची" to "Green Chilli",
        "हरी मिर्च" to "Green Chilli",
        "मिरची" to "Green Chilli",
        "मिर्च" to "Green Chilli",
        "लिंबू" to "Lemon",
        "नींबू" to "Lemon",
        "शेंगदाणे" to "Peanuts",
        "मूंगफली" to "Peanuts",
        "खोबरे" to "Coconut",
        "नारियल" to "Coconut"
    )

    data class ParsedSpeech(
        val ingredients: List<String>,
        val excludedIngredients: List<String>,
        val preferences: List<String>,
        val cookingTimeMinutes: Int
    )

    fun parseNaturalLanguageRequest(
        message: String,
        currentIngredients: List<String>,
        currentCookingTimeMinutes: Int,
        currentPreferences: List<String>,
        currentExcludedIngredients: List<String>
    ): ParsedSpeech {
        val lower = message.lowercase()
        val updatedIngredients = currentIngredients.toMutableList()
        val updatedExcluded = currentExcludedIngredients.toMutableList()
        val updatedPreferences = currentPreferences.toMutableList()
        var updatedTime = currentCookingTimeMinutes

        // Detect cooking time phrases in English, Hindi, and Marathi (e.g., "20 minutes", "20 मिनिटांमध्ये", "15 मिनट में").
        val minuteMatch = Regex("""(\d{1,3})\s*(?:min|mins|minute|minutes|मिनिटे|मिनिटांत|मिनिटांमध्ये|मिनिट|मिनट)""").find(lower)
        val hourMatch = Regex("""(\d)\s*(?:hr|hrs|hour|hours|तास|घंटे|घंटा)""").find(lower)
        when {
            "half an hour" in lower || "half hour" in lower || "अर्धा तास" in lower || "आधा घंटा" in lower -> updatedTime = 30
            minuteMatch != null -> {
                updatedTime = (minuteMatch.groupValues[1].toIntOrNull() ?: updatedTime).coerceIn(5, 180)
            }
            hourMatch != null -> {
                updatedTime = ((hourMatch.groupValues[1].toIntOrNull() ?: 1) * 60).coerceIn(5, 180)
            }
        }

        // Detect exclusions in English ("without onion", "no garlic"), Hindi ("बिना प्याज"), and Marathi ("कांद्याशिवाय").
        val exclusionPattern = Regex("""(?:without|no|avoid|skip|don't use|do not use)\s+([a-z]+(?:\s+[a-z]+)?)""")
        for (match in exclusionPattern.findAll(lower)) {
            val rawTarget = match.groupValues[1].trim()
            val matchedKnown = knownIngredients.firstOrNull { (key, _) ->
                rawTarget == key || rawTarget.startsWith("$key ")
            }?.second
            if (matchedKnown != null) {
                addExclusion(matchedKnown, updatedExcluded, updatedIngredients, updatedPreferences)
            }
        }
        val indicExclusions = listOf(
            "कांद्याशिवाय" to "Onion",
            "कांदा नको" to "Onion",
            "लसूणशिवाय" to "Garlic",
            "लसूण नको" to "Garlic",
            "बिना प्याज" to "Onion",
            "प्याज नहीं" to "Onion",
            "बिना लहसुन" to "Garlic",
            "लहसुन नहीं" to "Garlic"
        )
        for ((phrase, target) in indicExclusions) {
            if (phrase in lower) {
                addExclusion(target, updatedExcluded, updatedIngredients, updatedPreferences)
            }
        }

        // Detect style preferences
        listOf(
            "less spicy" to "Less spicy",
            "mild" to "Mild spice",
            "spicy" to "Spicy",
            "quick" to "Quick",
            "easy" to "Easy",
            "simple" to "Simple",
            "jain" to "Jain",
            "healthy" to "Healthy",
            "less oil" to "Less oil"
        ).forEach { (phrase, label) ->
            if (phrase in lower && updatedPreferences.none { it.equals(label, ignoreCase = true) }) {
                if (phrase == "spicy" && "less spicy" in lower) return@forEach
                updatedPreferences.add(label)
            }
        }

        // Detect available ingredients (Unicode-safe for Marathi & Hindi Devanagari!)
        val excludedNorms = updatedExcluded.map { LocalRecipeMatcher.normalizeIngredient(it) }.toSet()
        for ((keyword, displayName) in knownIngredients) {
            val isAscii = keyword.all { it.code < 128 }
            val matched = if (isAscii) {
                Regex("""\b${Regex.escape(keyword)}\b""").containsMatchIn(lower)
            } else {
                keyword in lower
            }
            if (matched) {
                val norm = LocalRecipeMatcher.normalizeIngredient(displayName)
                val isExcludedPhrase = if (isAscii) {
                    Regex("""(?:without|no|avoid|skip|don't use|do not use)\s+(?:\w+\s+)?${Regex.escape(keyword)}\b""")
                        .containsMatchIn(lower)
                } else {
                    false
                }
                if (!isExcludedPhrase && norm !in excludedNorms) {
                    if (updatedIngredients.none { LocalRecipeMatcher.normalizeIngredient(it) == norm }) {
                        updatedIngredients.add(displayName)
                    }
                }
            }
        }

        return ParsedSpeech(
            ingredients = updatedIngredients,
            excludedIngredients = updatedExcluded,
            preferences = updatedPreferences,
            cookingTimeMinutes = updatedTime
        )
    }

    private fun addExclusion(
        target: String,
        updatedExcluded: MutableList<String>,
        updatedIngredients: MutableList<String>,
        updatedPreferences: MutableList<String>
    ) {
        if (updatedExcluded.none { it.equals(target, ignoreCase = true) }) {
            updatedExcluded.add(target)
        }
        updatedIngredients.removeAll {
            LocalRecipeMatcher.normalizeIngredient(it) == LocalRecipeMatcher.normalizeIngredient(target)
        }
        val prefLabel = "Without ${target.lowercase()}"
        if (updatedPreferences.none { it.equals(prefLabel, ignoreCase = true) }) {
            updatedPreferences.add(prefLabel)
        }
    }

    fun buildSpokenExplanation(recipe: Recipe): String {
        val ingredientsList = recipe.ingredients.joinToString(", ") { "${it.quantity} ${it.name}" }
        val stepsNarration = recipe.steps.mapIndexed { idx, step ->
            val prefix = when (idx) {
                0 -> "First"
                recipe.steps.lastIndex -> "Finally"
                else -> "Step ${idx + 1}"
            }
            "$prefix, ${step.trim().trimEnd('.')}."
        }.joinToString(" ")

        return "Let's make ${recipe.name}. ${recipe.description.trim().trimEnd('.')}. " +
            "It takes about ${recipe.cookingTimeMinutes} minutes and serves ${recipe.servings}. " +
            "For the ingredients, you will need $ingredientsList. " +
            "Here is how to cook it. $stepsNarration " +
            "You can tap the microphone anytime to ask me a follow-up question while cooking."
    }

    fun answerQuestionLocally(
        question: String,
        recipe: Recipe,
        currentStepIndex: Int
    ): AssistantChatResult {
        val lower = question.lowercase()

        // Next step / what to do next
        if ("next" in lower || "after that" in lower || "what should i do" in lower || "continue" in lower) {
            val nextIdx = (currentStepIndex + 1).coerceAtMost(recipe.steps.lastIndex)
            val stepText = if (currentStepIndex == 0 && recipe.steps.isNotEmpty() && "first" in lower) {
                recipe.steps[0]
            } else {
                recipe.steps[nextIdx]
            }
            val label = if (nextIdx == recipe.steps.lastIndex) "Final step" else "Step ${nextIdx + 1}"
            return AssistantChatResult(
                answer = "$label: $stepText",
                nextStepIndex = nextIdx,
                usedFallback = true
            )
        }

        // Repeat current step
        if ("repeat" in lower || "again" in lower || "current step" in lower) {
            val idx = currentStepIndex.coerceIn(0, recipe.steps.lastIndex)
            return AssistantChatResult(
                answer = "Step ${idx + 1}: ${recipe.steps[idx]}",
                nextStepIndex = idx,
                usedFallback = true
            )
        }

        // Common substitution questions
        if (("without" in lower || "skip" in lower || "substitute" in lower || "replace" in lower) && "garlic" in lower) {
            return AssistantChatResult(
                answer = "Yes, you can easily skip garlic in ${recipe.name}. Use a little extra grated ginger or a pinch of hing for warm flavor.",
                usedFallback = true
            )
        }
        if (("without" in lower || "skip" in lower || "substitute" in lower || "replace" in lower) && "onion" in lower) {
            return AssistantChatResult(
                answer = "Yes, you can skip onion in ${recipe.name}. Add a pinch of hing and a bit more tomato or cumin for body and aroma.",
                usedFallback = true
            )
        }

        // Time / servings questions
        if ("how long" in lower || "time" in lower || "minutes" in lower) {
            return AssistantChatResult(
                answer = "${recipe.name} takes about ${recipe.cookingTimeMinutes} minutes in total.",
                usedFallback = true
            )
        }
        if ("how many" in lower && "serv" in lower) {
            return AssistantChatResult(
                answer = "This recipe serves ${recipe.servings}.",
                usedFallback = true
            )
        }

        // Quantity lookup for any ingredient in the recipe
        val matchedIngredient = recipe.ingredients.firstOrNull { ing ->
            val ingNorm = ing.name.lowercase()
            ingNorm in lower || ingNorm.split(" ").any { word -> word.length > 2 && word in lower }
        }
        if (matchedIngredient != null) {
            return AssistantChatResult(
                answer = "For ${recipe.name}, use ${matchedIngredient.quantity} of ${matchedIngredient.name}.",
                usedFallback = true
            )
        }

        // Common pantry items not explicitly listed
        if ("oil" in lower) {
            return AssistantChatResult(
                answer = "Use about two tablespoons of cooking oil for ${recipe.name}, or reduce to one tablespoon if you prefer it lighter.",
                usedFallback = true
            )
        }
        if ("water" in lower) {
            return AssistantChatResult(
                answer = "Start with half a cup of water for ${recipe.name} and adjust a splash at a time to reach your preferred consistency.",
                usedFallback = true
            )
        }
        if ("salt" in lower) {
            return AssistantChatResult(
                answer = "Add about half to one teaspoon of salt to start, then taste and adjust near the end of cooking.",
                usedFallback = true
            )
        }

        return AssistantChatResult(
            answer = "I'm currently offline, so here's what I can share for ${recipe.name}: it uses ${recipe.ingredients.size} ingredients and takes about ${recipe.cookingTimeMinutes} minutes. Ask me about any ingredient quantity or say 'what should I do next?'",
            usedFallback = true
        )
    }
}
