package com.veggievoice.ai.navigation

/**
 * Type-safe destinations for VeggieVoice AI.
 */
sealed interface AppScreen {
    data object Home : AppScreen
    data object Results : AppScreen
    data class Details(val recipeId: String) : AppScreen
    data class LiveCooking(val recipeId: String) : AppScreen
    data object Saved : AppScreen
}
