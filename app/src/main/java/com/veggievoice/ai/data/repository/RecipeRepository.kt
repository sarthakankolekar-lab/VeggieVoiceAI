package com.veggievoice.ai.data.repository

import com.veggievoice.ai.data.model.Recipe

/**
 * Abstraction for accessing recipe data.
 * Designed so local sample data can be swapped for a FastAPI/Ollama-backed remote source later.
 */
interface RecipeRepository {
    fun getAllRecipes(): List<Recipe>
    fun getPopularRecipes(): List<Recipe>
    fun getRecipeById(id: String): Recipe?
}
