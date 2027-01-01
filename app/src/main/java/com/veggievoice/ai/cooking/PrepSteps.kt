package com.veggievoice.ai.cooking

import com.veggievoice.ai.data.model.Recipe

private val produce = listOf(
    "onion", "tomato", "potato", "chilli", "chili", "ginger", "garlic", "capsicum", "carrot",
    "bean", "peas", "cauliflower", "spinach", "mushroom", "cabbage", "cucumber", "coriander",
    "mint", "curry lea", "lemon"
)
private val processed = listOf("powder", "paste", "sauce", "seed", "flour", "puree", "oil", "flakes", "dried")
private val prepStart = Regex("^(wash|chop|cut|peel|grate|slice)\\b", RegexOption.IGNORE_CASE)
private val cookVerbs = Regex(
    "(?<![a-zA-Z])(heat|saute|sauté|cook|simmer|boil|fry|roast|steam|pressure|bake|toast|temper|crackle|whistles?|rest|soak|marinate)(?![a-zA-Z])",
    RegexOption.IGNORE_CASE
)

/** True only for real cooking or waiting steps; washing and cutting never get a timer. */
fun needsTimer(step: String): Boolean =
    !prepStart.containsMatchIn(step) && cookVerbs.containsMatchIn(step)

/** Adds wash and cut steps, built from the ingredient list, before the cooking steps. */
fun withPrepSteps(recipe: Recipe): Recipe {
    if (recipe.steps.firstOrNull()?.startsWith("Wash", ignoreCase = true) == true) return recipe
    val fresh = recipe.ingredients.filter { item ->
        val name = item.name.lowercase()
        produce.any { it in name } && processed.none { it in name }
    }
    if (fresh.isEmpty()) return recipe
    val wash = "Wash " + fresh.joinToString(", ") { it.name.lowercase() } + "."
    val cuts = fresh
        .filterNot { item -> listOf("peas", "lemon", "curry lea", "mint").any { it in item.name.lowercase() } }
        .map { "Chop ${it.name.lowercase()} (${it.quantity})." }
    return recipe.copy(steps = listOf(wash) + cuts + recipe.steps)
}
