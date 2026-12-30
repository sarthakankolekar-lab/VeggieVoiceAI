package com.veggievoice.ai.data.repository

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Abstraction for persisting and observing saved recipe IDs.
 */
interface SavedRecipesRepository {
    val savedRecipeIds: StateFlow<Set<String>>
    fun toggleSaved(recipeId: String)
    fun removeSaved(recipeId: String)
    fun isSaved(recipeId: String): Boolean
}

/**
 * Lightweight SharedPreferences-backed implementation so saved recipes persist across app launches.
 */
class SharedPreferencesSavedRecipesRepository(context: Context) : SavedRecipesRepository {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _savedRecipeIds = MutableStateFlow(loadSavedIds())
    override val savedRecipeIds: StateFlow<Set<String>> = _savedRecipeIds.asStateFlow()

    override fun toggleSaved(recipeId: String) {
        val updated = _savedRecipeIds.value.toMutableSet()
        if (!updated.add(recipeId)) {
            updated.remove(recipeId)
        }
        persist(updated)
    }

    override fun removeSaved(recipeId: String) {
        val updated = _savedRecipeIds.value.toMutableSet()
        if (updated.remove(recipeId)) {
            persist(updated)
        }
    }

    override fun isSaved(recipeId: String): Boolean = recipeId in _savedRecipeIds.value

    private fun loadSavedIds(): Set<String> {
        return prefs.getStringSet(KEY_SAVED_IDS, emptySet())?.toSet() ?: emptySet()
    }

    private fun persist(ids: Set<String>) {
        prefs.edit().putStringSet(KEY_SAVED_IDS, ids).apply()
        _savedRecipeIds.value = ids
    }

    companion object {
        private const val PREFS_NAME = "veggievoice_saved_recipes"
        private const val KEY_SAVED_IDS = "saved_recipe_ids"
    }
}

/**
 * In-memory implementation useful for unit tests and Compose previews.
 */
class InMemorySavedRecipesRepository(initialIds: Set<String> = emptySet()) : SavedRecipesRepository {
    private val _savedRecipeIds = MutableStateFlow(initialIds)
    override val savedRecipeIds: StateFlow<Set<String>> = _savedRecipeIds.asStateFlow()

    override fun toggleSaved(recipeId: String) {
        val updated = _savedRecipeIds.value.toMutableSet()
        if (!updated.add(recipeId)) {
            updated.remove(recipeId)
        }
        _savedRecipeIds.value = updated
    }

    override fun removeSaved(recipeId: String) {
        _savedRecipeIds.value = _savedRecipeIds.value - recipeId
    }

    override fun isSaved(recipeId: String): Boolean = recipeId in _savedRecipeIds.value
}
