package com.veggievoice.ai.data.model

/**
 * A single ingredient entry for a recipe, pairing a normalized name with its quantity.
 */
data class RecipeIngredient(
    val name: String,
    val quantity: String
)
