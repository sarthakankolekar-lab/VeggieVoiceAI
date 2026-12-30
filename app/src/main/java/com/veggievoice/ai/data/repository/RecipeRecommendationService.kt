package com.veggievoice.ai.data.repository

import com.veggievoice.ai.data.model.Recipe
import com.veggievoice.ai.data.model.RecipeMatch

/**
 * Contract for recommending recipes from available ingredients and cooking time.
 * Kept separate from UI so it can later be backed by a FastAPI + Ollama service.
 */
interface RecipeRecommendationService {
    fun findMatchingRecipes(
        availableIngredients: List<String>,
        maxCookingTimeMinutes: Int
    ): List<RecipeMatch>
}

/**
 * Deterministic local matching implementation for the offline prototype.
 * Scores recipes by matched ingredient count, fewer missing ingredients, and cooking time.
 */
class LocalRecipeMatcher(
    private val recipeRepository: RecipeRepository
) : RecipeRecommendationService {

    override fun findMatchingRecipes(
        availableIngredients: List<String>,
        maxCookingTimeMinutes: Int
    ): List<RecipeMatch> {
        val normalizedUserIngredients = availableIngredients
            .map(::normalizeIngredient)
            .filter { it.isNotBlank() }
            .distinct()

        if (normalizedUserIngredients.isEmpty()) {
            return emptyList()
        }

        return recipeRepository.getAllRecipes()
            .asSequence()
            .filter { it.cookingTimeMinutes <= maxCookingTimeMinutes }
            .mapNotNull { recipe ->
                val matched = mutableListOf<String>()
                val missing = mutableListOf<String>()

                for (ingredient in recipe.ingredients) {
                    if (isIngredientAvailable(ingredient.name, normalizedUserIngredients)) {
                        matched.add(ingredient.name)
                    } else {
                        missing.add(ingredient.name)
                    }
                }

                if (matched.isEmpty()) {
                    null
                } else {
                    RecipeMatch(
                        recipe = recipe,
                        matchedIngredients = matched,
                        missingIngredients = missing
                    )
                }
            }
            .sortedWith(
                compareByDescending<RecipeMatch> { it.matchedCount }
                    .thenBy { it.missingCount }
                    .thenBy { it.recipe.cookingTimeMinutes }
                    .thenBy { it.recipe.name }
            )
            .toList()
    }

    private fun isIngredientAvailable(
        recipeIngredientName: String,
        normalizedUserIngredients: List<String>
    ): Boolean {
        val normalizedTarget = normalizeIngredient(recipeIngredientName)
        val targetTokens = normalizedTarget.split(" ").filter { it.isNotBlank() }.toSet()

        return normalizedUserIngredients.any { userItem ->
            if (userItem == normalizedTarget) return@any true
            val userTokens = userItem.split(" ").filter { it.isNotBlank() }.toSet()
            // Match if user entered a specific multi-word ingredient or a core single-word vegetable
            // Avoid matching "coriander" to "coriander powder" unless user typed "coriander powder"
            if (targetTokens.contains("powder") && !userTokens.contains("powder")) {
                return@any false
            }
            userTokens.all { it in targetTokens } || targetTokens.all { it in userTokens }
        }
    }

    companion object {
        private val aliases = mapOf(
            "bell pepper" to "capsicum",
            "bell peppers" to "capsicum",
            "okra" to "bhindi",
            "ladyfinger" to "bhindi",
            "lady finger" to "bhindi",
            "palak" to "spinach",
            "sooji" to "rava",
            "suji" to "rava",
            "semolina" to "rava",
            "flattened rice" to "poha",
            "rice" to "basmati rice",
            "cilantro" to "coriander leaves",
            "chilli" to "green chilli",
            "chili" to "green chilli",
            "chilies" to "green chilli",
            "chillies" to "green chilli",
            "peas" to "green peas",
            "aloo" to "potato",
            "tamatar" to "tomato",
            "pyaz" to "onion",
            "gobi" to "cauliflower",
            "gobhi" to "cauliflower",
            "dal" to "toor dal"
        )

        fun normalizeIngredient(raw: String): String {
            val cleaned = raw.trim()
                .lowercase()
                .replace(Regex("[^a-z0-9\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()

            if (cleaned.isEmpty()) return ""

            aliases[cleaned]?.let { return it }

            val singular = when {
                cleaned.endsWith("oes") && cleaned.length > 4 -> cleaned.dropLast(2)
                cleaned.endsWith("ies") && cleaned.length > 4 -> cleaned.dropLast(3) + "y"
                cleaned.endsWith("s") && !cleaned.endsWith("ss") && cleaned.length > 3 -> {
                    val candidate = cleaned.dropLast(1)
                    if (candidate == "pea") "green peas" else candidate
                }
                else -> cleaned
            }

            return aliases[singular] ?: singular
        }

        /**
         * Splits raw user input (e.g. "Potato, tomato, onion and capsicum") into clean display names.
         */
        fun parseIngredientInput(raw: String): List<String> {
            return raw
                .split(Regex("(?:,|\\n|\\band\\b)", RegexOption.IGNORE_CASE))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { token ->
                    token.split(Regex("\\s+")).joinToString(" ") { word ->
                        word.replaceFirstChar { ch ->
                            if (ch.isLowerCase()) ch.titlecase() else ch.toString()
                        }
                    }
                }
        }
    }
}
