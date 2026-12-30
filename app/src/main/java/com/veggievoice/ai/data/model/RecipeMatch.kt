package com.veggievoice.ai.data.model

/**
 * Result of matching a [Recipe] against the user's available ingredients and time limit.
 */
data class RecipeMatch(
    val recipe: Recipe,
    val matchedIngredients: List<String>,
    val missingIngredients: List<String>
) {
    val totalIngredients: Int get() = recipe.ingredients.size
    val matchedCount: Int get() = matchedIngredients.size
    val missingCount: Int get() = missingIngredients.size
}
