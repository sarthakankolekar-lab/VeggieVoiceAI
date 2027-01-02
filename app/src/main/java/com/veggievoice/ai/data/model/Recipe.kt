package com.veggievoice.ai.data.model

/**
 * Visual category used to select the recipe's illustration and accent styling.
 */
enum class DishVisualType {
    CURRY,
    RICE,
    STIR_FRY,
    BREAKFAST,
    PANEER,
    DAL
}

/**
 * Domain model representing a vegetarian recipe.
 */
data class Recipe(
    val id: String,
    val name: String,
    val description: String,
    val ingredients: List<RecipeIngredient>,
    val steps: List<String>,
    val cookingTimeMinutes: Int,
    val difficulty: Difficulty,
    val servings: Int,
    val category: String,
    val visualType: DishVisualType,
    val isPopular: Boolean = false,
    val prepTimeMinutes: Int = 0,
    val servingSuggestions: String = "",
    val optionalIngredients: List<RecipeIngredient> = emptyList(),
    val missingNote: String = "",
    val imageUrl: String? = null
)
