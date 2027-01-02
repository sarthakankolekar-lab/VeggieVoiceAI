package com.veggievoice.ai.data.repository

import com.veggievoice.ai.data.model.Difficulty
import com.veggievoice.ai.data.model.DishVisualType
import com.veggievoice.ai.data.model.Recipe
import com.veggievoice.ai.data.model.RecipeIngredient
import com.veggievoice.ai.data.model.RecipeMatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Contract for fetching recipe recommendations from a remote backend.
 */
interface RemoteRecipeRecommender {
    suspend fun recommendRecipes(
        ingredients: List<String>,
        maxCookingTimeMinutes: Int
    ): Result<List<RecipeMatch>>
}

/**
 * Calls POST /api/recipes/recommend on the deployed FastAPI backend (Gemini-powered)
 * and maps the JSON response into existing [RecipeMatch] and [Recipe] models.
 */
class RemoteRecipeRecommendationService(
    private val baseUrl: String
) : RemoteRecipeRecommender {

    override suspend fun recommendRecipes(
        ingredients: List<String>,
        maxCookingTimeMinutes: Int
    ): Result<List<RecipeMatch>> = withContext(Dispatchers.IO) {
        val cleaned = ingredients.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Ingredients list is empty."))
        }

        val endpoint = "${baseUrl.trimEnd('/')}/api/recipes/recommend"
        var connection: HttpURLConnection? = null

        try {
            val escapedIngredients = cleaned.joinToString(",") { "\"${escapeJson(it)}\"" }
            val requestBody =
                "{\"ingredients\":[$escapedIngredients],\"max_cooking_time_minutes\":$maxCookingTimeMinutes}"

            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doInput = true
                doOutput = true
                useCaches = false
                connectTimeout = 20_000
                readTimeout = 45_000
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
                val parsed = parseRecommendationsJson(responseText)
                if (parsed.isEmpty()) {
                    Result.failure(IllegalStateException("Backend returned no recipe recommendations."))
                } else {
                    Result.success(parsed)
                }
            } else {
                val detail = parseErrorDetail(responseText, statusCode)
                Result.failure(IOException(detail))
            }
        } catch (e: IOException) {
            Result.failure(IOException("Could not reach recipe server.", e))
        } catch (e: Exception) {
            Result.failure(IllegalStateException(e.message ?: "Failed to parse recipe recommendations.", e))
        } finally {
            connection?.disconnect()
        }
    }

    private fun parseErrorDetail(responseText: String, statusCode: Int): String {
        return try {
            val root = SimpleJsonParser(responseText).parse() as? Map<*, *>
            val detail = root?.get("detail") as? String
            detail?.takeIf { it.isNotBlank() } ?: "Recipe request failed (HTTP $statusCode)."
        } catch (_: Exception) {
            "Recipe request failed (HTTP $statusCode)."
        }
    }

    private fun escapeJson(value: String): String {
        return buildString(value.length) {
            for (ch in value) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(ch)
                }
            }
        }
    }

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun parseRecommendationsJson(responseText: String): List<RecipeMatch> {
            val root = SimpleJsonParser(responseText).parse() as? Map<String, Any?> ?: return emptyList()
            return parseRecipeMatchList(root["recommendations"])
        }

        @Suppress("UNCHECKED_CAST")
        internal fun parseRecipeMatchList(rawRecs: Any?): List<RecipeMatch> {
            val recs = rawRecs as? List<*> ?: return emptyList()
            val results = mutableListOf<RecipeMatch>()

            for (item in recs) {
                val obj = item as? Map<String, Any?> ?: continue
                val id = (obj["id"] as? String)?.trim().orEmpty()
                val name = (obj["name"] as? String)?.trim().orEmpty()
                val description = (obj["description"] as? String)?.trim().orEmpty()
                if (id.isEmpty() || name.isEmpty()) continue

                val rawIngredients = obj["ingredients"] as? List<*> ?: continue
                val ingredients = parseIngredientList(rawIngredients)
                if (ingredients.isEmpty()) continue

                val optionalIngredients = parseIngredientList(obj["optional_ingredients"] as? List<*>)

                val rawSteps = obj["steps"] as? List<*> ?: continue
                val steps = rawSteps.mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }
                if (steps.isEmpty()) continue

                val prepTime = ((obj["prep_time_minutes"] as? Number)?.toInt() ?: 0).coerceAtLeast(0)
                val cookingTime = ((obj["cooking_time_minutes"] as? Number)?.toInt() ?: 30).coerceAtLeast(1)
                val difficulty = when ((obj["difficulty"] as? String)?.trim()?.uppercase()) {
                    "MEDIUM" -> Difficulty.MEDIUM
                    "HARD" -> Difficulty.HARD
                    else -> Difficulty.EASY
                }
                val servings = ((obj["servings"] as? Number)?.toInt() ?: 2).coerceAtLeast(1)
                val servingSuggestions = (obj["serving_suggestions"] as? String)?.trim().orEmpty()
                val missingNote = (obj["missing_note"] as? String)?.trim().orEmpty()
                val imageUrl = (obj["image_url"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                val matched = toStringList(obj["matched_ingredients"])
                val missing = toStringList(obj["missing_ingredients"])

                val recipe = Recipe(
                    id = id,
                    name = name,
                    description = description.ifEmpty { "Indian vegetarian dish recommended for your kitchen." },
                    ingredients = ingredients,
                    steps = steps,
                    cookingTimeMinutes = cookingTime,
                    difficulty = difficulty,
                    servings = servings,
                    category = "AI Vegetarian",
                    visualType = inferVisualType(name),
                    isPopular = false,
                    prepTimeMinutes = prepTime,
                    servingSuggestions = servingSuggestions,
                    optionalIngredients = optionalIngredients,
                    missingNote = missingNote,
                    imageUrl = imageUrl
                )

                results.add(
                    RecipeMatch(
                        recipe = recipe,
                        matchedIngredients = matched,
                        missingIngredients = missing
                    )
                )
            }

            return results
        }

        @Suppress("UNCHECKED_CAST")
        private fun parseIngredientList(rawIngredients: List<*>?): List<RecipeIngredient> {
            if (rawIngredients == null) return emptyList()
            return rawIngredients.mapNotNull { entry ->
                val ingMap = entry as? Map<String, Any?> ?: return@mapNotNull null
                val ingName = (ingMap["name"] as? String)?.trim().orEmpty()
                val ingQty = (ingMap["quantity"] as? String)?.trim().orEmpty()
                if (ingName.isEmpty()) null
                else RecipeIngredient(name = ingName, quantity = ingQty.ifEmpty { "as needed" })
            }
        }

        internal fun toStringList(raw: Any?): List<String> {
            val list = raw as? List<*> ?: return emptyList()
            return list.mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }
        }

        internal fun jsonEscape(value: String): String {
            return buildString(value.length) {
                for (ch in value) {
                    when (ch) {
                        '\\' -> append("\\\\")
                        '"' -> append("\\\"")
                        '\n' -> append("\\n")
                        '\r' -> append("\\r")
                        '\t' -> append("\\t")
                        else -> append(ch)
                    }
                }
            }
        }

        internal fun jsonStringArray(items: List<String>): String {
            return items.joinToString(prefix = "[", postfix = "]", separator = ",") {
                "\"${jsonEscape(it)}\""
            }
        }

        private fun inferVisualType(name: String): DishVisualType {
            val lower = name.lowercase()
            return when {
                "paneer" in lower -> DishVisualType.PANEER
                "rice" in lower || "pulao" in lower || "biryani" in lower -> DishVisualType.RICE
                "dal" in lower || "lentil" in lower -> DishVisualType.DAL
                "poha" in lower || "upma" in lower || "chutney" in lower -> DishVisualType.BREAKFAST
                "fry" in lower || "bhindi" in lower || "gobi" in lower || "masala" in lower -> DishVisualType.STIR_FRY
                else -> DishVisualType.CURRY
            }
        }
    }
}

/**
 * Lightweight pure-Kotlin JSON parser so response parsing works identically on Android and JVM tests.
 */
internal class SimpleJsonParser(private val input: String) {
    private var pos = 0

    fun parse(): Any? {
        skipWhitespace()
        if (pos >= input.length) return null
        return parseValue()
    }

    private fun parseValue(): Any? {
        skipWhitespace()
        if (pos >= input.length) throw IllegalArgumentException("Unexpected end of JSON")
        return when (input[pos]) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't', 'f' -> parseBoolean()
            'n' -> parseNull()
            '-', in '0'..'9' -> parseNumber()
            else -> throw IllegalArgumentException("Unexpected char '${input[pos]}' at $pos")
        }
    }

    private fun parseObject(): Map<String, Any?> {
        pos++ // '{'
        val map = linkedMapOf<String, Any?>()
        skipWhitespace()
        if (pos < input.length && input[pos] == '}') {
            pos++
            return map
        }
        while (pos < input.length) {
            skipWhitespace()
            val key = parseString()
            skipWhitespace()
            if (pos >= input.length || input[pos] != ':') throw IllegalArgumentException("Expected ':'")
            pos++
            val value = parseValue()
            map[key] = value
            skipWhitespace()
            if (pos < input.length && input[pos] == ',') {
                pos++
            } else if (pos < input.length && input[pos] == '}') {
                pos++
                return map
            } else {
                throw IllegalArgumentException("Expected ',' or '}' in object")
            }
        }
        throw IllegalArgumentException("Unterminated JSON object")
    }

    private fun parseArray(): List<Any?> {
        pos++ // '['
        val list = mutableListOf<Any?>()
        skipWhitespace()
        if (pos < input.length && input[pos] == ']') {
            pos++
            return list
        }
        while (pos < input.length) {
            list.add(parseValue())
            skipWhitespace()
            if (pos < input.length && input[pos] == ',') {
                pos++
            } else if (pos < input.length && input[pos] == ']') {
                pos++
                return list
            } else {
                throw IllegalArgumentException("Expected ',' or ']' in array")
            }
        }
        throw IllegalArgumentException("Unterminated JSON array")
    }

    private fun parseString(): String {
        if (input[pos] != '"') throw IllegalArgumentException("Expected '\"'")
        pos++
        val sb = StringBuilder()
        while (pos < input.length) {
            val ch = input[pos++]
            when (ch) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (pos >= input.length) throw IllegalArgumentException("Unterminated escape")
                    when (val esc = input[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            val hex = input.substring(pos, pos + 4)
                            sb.append(hex.toInt(16).toChar())
                            pos += 4
                        }
                        else -> sb.append(esc)
                    }
                }
                else -> sb.append(ch)
            }
        }
        throw IllegalArgumentException("Unterminated JSON string")
    }

    private fun parseBoolean(): Boolean {
        return if (input.startsWith("true", pos)) {
            pos += 4
            true
        } else if (input.startsWith("false", pos)) {
            pos += 5
            false
        } else {
            throw IllegalArgumentException("Invalid boolean")
        }
    }

    private fun parseNull(): Any? {
        if (input.startsWith("null", pos)) {
            pos += 4
            return null
        }
        throw IllegalArgumentException("Invalid null")
    }

    private fun parseNumber(): Number {
        val start = pos
        while (pos < input.length && input[pos] in "-0123456789.eE+") {
            pos++
        }
        val token = input.substring(start, pos)
        return if ('.' in token || 'e' in token || 'E' in token) {
            token.toDouble()
        } else {
            token.toLong()
        }
    }

    private fun skipWhitespace() {
        while (pos < input.length && input[pos].isWhitespace()) {
            pos++
        }
    }
}
