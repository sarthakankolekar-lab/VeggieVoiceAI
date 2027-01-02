package com.veggievoice.ai.data.repository

import com.veggievoice.ai.data.model.Difficulty
import com.veggievoice.ai.data.model.DishVisualType
import com.veggievoice.ai.data.model.Recipe
import com.veggievoice.ai.data.model.RecipeIngredient

/**
 * Local sample dataset of Indian vegetarian recipes for offline prototype use.
 */
class LocalRecipeRepository : RecipeRepository {

    private val recipes: List<Recipe> = listOf(
        Recipe(
            id = "aloo_paratha",
            name = "Aloo Paratha",
            description = "Golden pan-roasted whole wheat flatbread stuffed with spiced mashed potatoes and fresh coriander.",
            ingredients = listOf(
                RecipeIngredient("Whole wheat flour", "2 cups"),
                RecipeIngredient("Potato", "3 medium, boiled & mashed"),
                RecipeIngredient("Green Chilli", "1, finely chopped"),
                RecipeIngredient("Coriander Leaves", "2 tbsp, chopped"),
                RecipeIngredient("Cumin Seeds", "1/2 tsp"),
                RecipeIngredient("Garam Masala", "1/2 tsp"),
                RecipeIngredient("Salt", "to taste")
            ),
            steps = listOf(
                "Knead whole wheat flour with salt and water into a soft dough and rest for 10 minutes.",
                "Mash boiled potatoes with green chilli, coriander, cumin, garam masala, and salt.",
                "Stuff the potato mixture inside dough balls, seal, and roll gently into round parathas.",
                "Roast on a hot tawa on medium heat with ghee or oil until golden crisp on both sides."
            ),
            cookingTimeMinutes = 25,
            difficulty = Difficulty.MEDIUM,
            servings = 3,
            category = "Breakfast",
            visualType = DishVisualType.BREAKFAST,
            isPopular = true,
            prepTimeMinutes = 10,
            servingSuggestions = "Serve hot with melting butter, fresh curd, and mango pickle."
        ),
        Recipe(
            id = "masala_maggi",
            name = "Masala Maggi",
            description = "Steaming street-style vegetable masala noodles tossed with onions, tomatoes, peas, and carrots.",
            ingredients = listOf(
                RecipeIngredient("Maggi noodles", "1 packet (with tastemaker)"),
                RecipeIngredient("Onion", "1 small, finely chopped"),
                RecipeIngredient("Tomato", "1 small, finely chopped"),
                RecipeIngredient("Green Peas", "1/4 cup"),
                RecipeIngredient("Carrot", "2 tbsp, finely diced"),
                RecipeIngredient("Water", "1.5 cups")
            ),
            steps = listOf(
                "Heat oil or butter in a pan on medium heat and saute chopped onions for 1 minute.",
                "Add tomatoes, carrots, and green peas and cook for 2 minutes until lightly tender.",
                "Pour 1.5 cups water and add the Maggi tastemaker masala; bring to a boil.",
                "Add Maggi noodles and cook for 2 to 3 minutes until noodles absorb the masala."
            ),
            cookingTimeMinutes = 10,
            difficulty = Difficulty.EASY,
            servings = 1,
            category = "Snacks",
            visualType = DishVisualType.STIR_FRY,
            isPopular = true,
            prepTimeMinutes = 4,
            servingSuggestions = "Serve piping hot right away."
        ),
        Recipe(
            id = "aloo_tamatar",
            name = "Aloo Tamatar",
            description = "Comforting homestyle potato and tomato curry tempered with cumin and aromatic spices.",
            ingredients = listOf(
                RecipeIngredient("Potato", "3 medium, cubed"),
                RecipeIngredient("Tomato", "3 medium, finely chopped"),
                RecipeIngredient("Onion", "1 medium, finely chopped"),
                RecipeIngredient("Ginger", "1 inch, grated"),
                RecipeIngredient("Green Chilli", "1, slit"),
                RecipeIngredient("Cumin Seeds", "1 tsp"),
                RecipeIngredient("Turmeric Powder", "1/2 tsp"),
                RecipeIngredient("Coriander Powder", "1 tsp"),
                RecipeIngredient("Coriander Leaves", "2 tbsp, chopped")
            ),
            steps = listOf(
                "Heat 2 tbsp oil in a pan or pressure cooker and crackle the cumin seeds.",
                "Add chopped onions, grated ginger, and green chilli. Saute until onions turn golden.",
                "Add chopped tomatoes, turmeric, coriander powder, and salt. Cook until soft and oil separates.",
                "Stir in cubed potatoes and saute for 2 minutes so they absorb the masala.",
                "Add 1.5 cups of water, cover, and simmer for 12-15 minutes until potatoes are tender.",
                "Lightly mash a few potato cubes to thicken the gravy, garnish with fresh coriander, and serve hot."
            ),
            cookingTimeMinutes = 25,
            difficulty = Difficulty.EASY,
            servings = 3,
            category = "North Indian Vegetarian",
            visualType = DishVisualType.CURRY,
            isPopular = true
        ),
        Recipe(
            id = "aloo_gobi",
            name = "Aloo Gobi",
            description = "Classic dry-roasted cauliflower and potato stir-fry tossed with turmeric, ginger, and garam masala.",
            ingredients = listOf(
                RecipeIngredient("Potato", "2 medium, diced"),
                RecipeIngredient("Cauliflower", "1 small head, cut into florets"),
                RecipeIngredient("Onion", "1 medium, sliced"),
                RecipeIngredient("Tomato", "1 medium, chopped"),
                RecipeIngredient("Ginger", "1 tsp, julienned"),
                RecipeIngredient("Cumin Seeds", "1 tsp"),
                RecipeIngredient("Turmeric Powder", "1/2 tsp"),
                RecipeIngredient("Garam Masala", "1/2 tsp")
            ),
            steps = listOf(
                "Wash cauliflower florets and pat them dry thoroughly.",
                "Heat oil in a wide pan, add cumin seeds, and let them splutter.",
                "Saute sliced onions and ginger for 3 minutes until translucent.",
                "Add potatoes, cauliflower, turmeric, and salt. Toss well to coat.",
                "Cover and cook on low-medium heat for 15-18 minutes, stirring gently every 4 minutes.",
                "Stir in chopped tomato and garam masala, cook uncovered for 4 minutes until tender and lightly crisp."
            ),
            cookingTimeMinutes = 30,
            difficulty = Difficulty.EASY,
            servings = 3,
            category = "North Indian Vegetarian",
            visualType = DishVisualType.STIR_FRY,
            isPopular = true
        ),
        Recipe(
            id = "veg_pulao",
            name = "Veg Pulao",
            description = "Fragrant basmati rice cooked with mixed vegetables, whole spices, and fresh herbs.",
            ingredients = listOf(
                RecipeIngredient("Basmati Rice", "1 cup, soaked 20 mins"),
                RecipeIngredient("Potato", "1 medium, cubed"),
                RecipeIngredient("Carrot", "1 medium, diced"),
                RecipeIngredient("Green Peas", "1/2 cup"),
                RecipeIngredient("Capsicum", "1/2 medium, diced"),
                RecipeIngredient("Onion", "1 large, thinly sliced"),
                RecipeIngredient("Tomato", "1 small, chopped"),
                RecipeIngredient("Ginger Garlic Paste", "1 tsp"),
                RecipeIngredient("Whole Spices", "1 bay leaf, 2 cloves, 1 cinnamon stick")
            ),
            steps = listOf(
                "Heat ghee or oil in a heavy-bottomed pot and temper whole spices until fragrant.",
                "Add sliced onions and saute until golden brown, then stir in ginger garlic paste.",
                "Add chopped tomato, potato, carrot, peas, and capsicum. Saute for 3-4 minutes.",
                "Drain soaked basmati rice and gently fold it in with 2 cups of hot water and salt.",
                "Bring to a gentle boil, then cover tightly and simmer on low heat for 12-14 minutes.",
                "Rest for 5 minutes before fluffing with a fork. Serve warm with raita."
            ),
            cookingTimeMinutes = 30,
            difficulty = Difficulty.MEDIUM,
            servings = 4,
            category = "Rice & Pulao",
            visualType = DishVisualType.RICE,
            isPopular = true
        ),
        Recipe(
            id = "masala_bhindi",
            name = "Masala Bhindi",
            description = "Crisp sauteed okra cooked with caramelized onions, tangy tomatoes, and roasted spices.",
            ingredients = listOf(
                RecipeIngredient("Bhindi", "250 g, washed, dried, and chopped"),
                RecipeIngredient("Onion", "2 medium, finely chopped"),
                RecipeIngredient("Tomato", "1 medium, chopped"),
                RecipeIngredient("Green Chilli", "1, chopped"),
                RecipeIngredient("Cumin Seeds", "1/2 tsp"),
                RecipeIngredient("Turmeric Powder", "1/4 tsp"),
                RecipeIngredient("Coriander Powder", "1 tsp"),
                RecipeIngredient("Amchur", "1/2 tsp")
            ),
            steps = listOf(
                "Ensure bhindi (okra) is completely dry before slicing into 1-inch pieces to avoid stickiness.",
                "Heat 1 tbsp oil in a pan and saute bhindi on medium heat for 7-8 minutes until lightly browned; set aside.",
                "In the same pan, add 1 tbsp oil and crackle cumin seeds.",
                "Saute onions and green chilli until golden, then add tomatoes and spices.",
                "Cook until tomatoes soften, then return the bhindi to the pan.",
                "Toss gently with amchur (dry mango powder) and cook uncovered for 4 minutes."
            ),
            cookingTimeMinutes = 25,
            difficulty = Difficulty.EASY,
            servings = 3,
            category = "North Indian Vegetarian",
            visualType = DishVisualType.STIR_FRY,
            isPopular = false
        ),
        Recipe(
            id = "paneer_bhurji",
            name = "Paneer Bhurji",
            description = "Quick spiced scrambled cottage cheese cooked with onions, tomatoes, and capsicum.",
            ingredients = listOf(
                RecipeIngredient("Paneer", "200 g, crumbled"),
                RecipeIngredient("Onion", "1 medium, finely chopped"),
                RecipeIngredient("Tomato", "2 medium, finely chopped"),
                RecipeIngredient("Capsicum", "1/2 medium, finely chopped"),
                RecipeIngredient("Green Chilli", "1, finely chopped"),
                RecipeIngredient("Turmeric Powder", "1/4 tsp"),
                RecipeIngredient("Garam Masala", "1/2 tsp"),
                RecipeIngredient("Coriander Leaves", "2 tbsp, chopped")
            ),
            steps = listOf(
                "Heat 1.5 tbsp butter or oil in a skillet and saute onions and green chilli for 3 minutes.",
                "Add finely chopped capsicum and cook for 2 minutes until slightly tender.",
                "Stir in chopped tomatoes, turmeric, and salt; cook until soft and juicy.",
                "Add crumbled paneer and garam masala, mixing gently on medium-low heat.",
                "Cook for 3-4 minutes without over-drying the paneer, garnish with coriander, and serve with roti or toast."
            ),
            cookingTimeMinutes = 15,
            difficulty = Difficulty.EASY,
            servings = 2,
            category = "Quick Vegetarian",
            visualType = DishVisualType.PANEER,
            isPopular = true
        ),
        Recipe(
            id = "vegetable_upma",
            name = "Vegetable Upma",
            description = "Savory South Indian semolina breakfast cooked with crunchy vegetables, curry leaves, and mustard seeds.",
            ingredients = listOf(
                RecipeIngredient("Rava", "1 cup (sooji / semolina)"),
                RecipeIngredient("Onion", "1 small, finely chopped"),
                RecipeIngredient("Carrot", "1/2 medium, finely diced"),
                RecipeIngredient("Green Peas", "1/4 cup"),
                RecipeIngredient("Capsicum", "1/4 cup, finely chopped"),
                RecipeIngredient("Mustard Seeds", "1 tsp"),
                RecipeIngredient("Curry Leaves", "8-10 leaves"),
                RecipeIngredient("Green Chilli", "1, slit")
            ),
            steps = listOf(
                "Dry-roast rava (semolina) in a pan for 3-4 minutes until fragrant; transfer to a plate.",
                "Heat 1.5 tbsp oil or ghee, add mustard seeds and let them pop, then add curry leaves and green chilli.",
                "Saute onions for 2 minutes, then add carrot, peas, and capsicum; cook for 3 minutes.",
                "Pour in 2.5 cups of water with salt and bring to a rolling boil.",
                "Lower the heat and slowly stir in the roasted rava continuously to prevent lumps.",
                "Cover and steam on low heat for 3 minutes. Fluff and serve warm."
            ),
            cookingTimeMinutes = 20,
            difficulty = Difficulty.EASY,
            servings = 2,
            category = "South Indian Breakfast",
            visualType = DishVisualType.BREAKFAST,
            isPopular = false
        ),
        Recipe(
            id = "poha",
            name = "Poha",
            description = "Light and fluffy flattened rice tempered with mustard seeds, turmeric, onions, and roasted peanuts.",
            ingredients = listOf(
                RecipeIngredient("Poha", "1.5 cups (thick flattened rice)"),
                RecipeIngredient("Potato", "1 small, finely diced"),
                RecipeIngredient("Onion", "1 medium, finely chopped"),
                RecipeIngredient("Peanuts", "2 tbsp"),
                RecipeIngredient("Mustard Seeds", "1 tsp"),
                RecipeIngredient("Curry Leaves", "8 leaves"),
                RecipeIngredient("Turmeric Powder", "1/2 tsp"),
                RecipeIngredient("Lemon", "1/2, juiced")
            ),
            steps = listOf(
                "Rinse poha gently in a strainer under running water and let it drain for 5 minutes.",
                "Heat 1.5 tbsp oil in a pan and roast peanuts until crisp; set aside.",
                "In the same pan, pop mustard seeds, then add curry leaves, onions, and finely diced potatoes.",
                "Cover and cook on low heat for 5 minutes until potatoes are tender.",
                "Add turmeric, salt, and drained poha. Toss gently until evenly golden.",
                "Cover for 2 minutes, turn off heat, squeeze fresh lemon juice, and top with peanuts."
            ),
            cookingTimeMinutes = 15,
            difficulty = Difficulty.EASY,
            servings = 2,
            category = "Quick Vegetarian",
            visualType = DishVisualType.BREAKFAST,
            isPopular = true
        ),
        Recipe(
            id = "mixed_veg_curry",
            name = "Mixed Vegetable Curry",
            description = "Hearty restaurant-style vegetable medley simmered in a spiced onion-tomato gravy.",
            ingredients = listOf(
                RecipeIngredient("Potato", "1 medium, cubed"),
                RecipeIngredient("Carrot", "1 medium, diced"),
                RecipeIngredient("Cauliflower", "1 cup florets"),
                RecipeIngredient("Capsicum", "1 medium, cubed"),
                RecipeIngredient("Green Peas", "1/2 cup"),
                RecipeIngredient("Onion", "2 medium, finely chopped"),
                RecipeIngredient("Tomato", "2 large, pureed or finely chopped"),
                RecipeIngredient("Ginger Garlic Paste", "1 tbsp"),
                RecipeIngredient("Garam Masala", "1 tsp")
            ),
            steps = listOf(
                "Heat 2 tbsp oil in a kadhai and saute onions until deep golden brown.",
                "Add ginger garlic paste and cook for 1 minute until raw aroma disappears.",
                "Add tomatoes, turmeric, coriander powder, and salt; cook until thick and glossy.",
                "Add potato, carrot, cauliflower, and peas. Saute for 4 minutes.",
                "Pour in 1 cup of water, cover, and simmer for 15 minutes until vegetables are tender.",
                "Add capsicum and garam masala, cook 5 more minutes so capsicum stays vibrant, and serve hot."
            ),
            cookingTimeMinutes = 40,
            difficulty = Difficulty.MEDIUM,
            servings = 4,
            category = "North Indian Vegetarian",
            visualType = DishVisualType.CURRY,
            isPopular = false
        ),
        Recipe(
            id = "capsicum_masala",
            name = "Capsicum Masala",
            description = "Vibrant bell peppers cooked in a nutty, spiced onion-tomato masala.",
            ingredients = listOf(
                RecipeIngredient("Capsicum", "3 medium, cut into squares"),
                RecipeIngredient("Onion", "2 medium, finely chopped"),
                RecipeIngredient("Tomato", "2 medium, finely chopped"),
                RecipeIngredient("Potato", "1 small, diced (optional)"),
                RecipeIngredient("Cumin Seeds", "1 tsp"),
                RecipeIngredient("Turmeric Powder", "1/4 tsp"),
                RecipeIngredient("Coriander Powder", "1 tsp"),
                RecipeIngredient("Garam Masala", "1/2 tsp")
            ),
            steps = listOf(
                "Heat 2 tbsp oil in a pan, crackle cumin seeds, and saute onions until golden.",
                "Add tomatoes, turmeric, coriander powder, and salt; cook until soft.",
                "Add diced potato (if using) with a splash of water and cook 5 minutes.",
                "Toss in capsicum squares and stir-fry on medium-high heat for 5-6 minutes.",
                "Sprinkle garam masala, cover for 2 minutes to let flavors meld, and serve with chapati."
            ),
            cookingTimeMinutes = 25,
            difficulty = Difficulty.EASY,
            servings = 3,
            category = "North Indian Vegetarian",
            visualType = DishVisualType.STIR_FRY,
            isPopular = false
        ),
        Recipe(
            id = "tomato_rice",
            name = "Tomato Rice",
            description = "Tangy, spiced South Indian style tomato rice infused with curry leaves and whole spices.",
            ingredients = listOf(
                RecipeIngredient("Cooked Rice", "2.5 cups, cooled"),
                RecipeIngredient("Tomato", "3 ripe, finely chopped"),
                RecipeIngredient("Onion", "1 medium, thinly sliced"),
                RecipeIngredient("Capsicum", "1/2 small, chopped"),
                RecipeIngredient("Mustard Seeds", "1 tsp"),
                RecipeIngredient("Curry Leaves", "8-10 leaves"),
                RecipeIngredient("Ginger Garlic Paste", "1 tsp"),
                RecipeIngredient("Turmeric Powder", "1/2 tsp")
            ),
            steps = listOf(
                "Heat 2 tbsp oil in a wide pan and pop mustard seeds with curry leaves.",
                "Add sliced onions and ginger garlic paste; saute until onions soften.",
                "Stir in chopped tomatoes, capsicum, turmeric, and salt.",
                "Cook for 6-7 minutes until tomatoes break down into a rich, thick masala.",
                "Fold in cooled cooked rice gently so grains stay intact. Warm through for 3 minutes and serve."
            ),
            cookingTimeMinutes = 20,
            difficulty = Difficulty.EASY,
            servings = 3,
            category = "Rice & Pulao",
            visualType = DishVisualType.RICE,
            isPopular = false
        ),
        Recipe(
            id = "palak_paneer",
            name = "Palak Paneer",
            description = "Velvety spinach puree simmered with soft paneer cubes, garlic, and warming spices.",
            ingredients = listOf(
                RecipeIngredient("Spinach", "250 g (palak), washed"),
                RecipeIngredient("Paneer", "200 g, cubed"),
                RecipeIngredient("Onion", "1 medium, finely chopped"),
                RecipeIngredient("Tomato", "1 medium, chopped"),
                RecipeIngredient("Garlic", "4 cloves, minced"),
                RecipeIngredient("Cumin Seeds", "1 tsp"),
                RecipeIngredient("Garam Masala", "1/2 tsp")
            ),
            steps = listOf(
                "Blanch spinach leaves in boiling water for 2 minutes, then transfer to cold water and blend smooth.",
                "Heat 1.5 tbsp oil or ghee, crackle cumin seeds, and saute garlic and onions until golden.",
                "Add chopped tomato and cook until soft.",
                "Pour in the spinach puree, add salt and garam masala, and simmer for 5 minutes.",
                "Gently fold in paneer cubes, simmer for 3 minutes, and serve hot with naan or jeera rice."
            ),
            cookingTimeMinutes = 35,
            difficulty = Difficulty.MEDIUM,
            servings = 3,
            category = "North Indian Vegetarian",
            visualType = DishVisualType.PANEER,
            isPopular = false
        ),
        Recipe(
            id = "dal_tadka",
            name = "Dal Tadka",
            description = "Creamy yellow lentils finished with a sizzling tempering of cumin, garlic, and tomatoes.",
            ingredients = listOf(
                RecipeIngredient("Toor Dal", "1 cup, rinsed"),
                RecipeIngredient("Onion", "1 medium, finely chopped"),
                RecipeIngredient("Tomato", "2 medium, finely chopped"),
                RecipeIngredient("Garlic", "4 cloves, sliced"),
                RecipeIngredient("Cumin Seeds", "1 tsp"),
                RecipeIngredient("Turmeric Powder", "1/2 tsp"),
                RecipeIngredient("Coriander Leaves", "2 tbsp, chopped")
            ),
            steps = listOf(
                "Pressure cook rinsed toor dal with 2.5 cups water, turmeric, and salt for 3 whistles until soft.",
                "Whisk the cooked dal lightly until smooth and creamy.",
                "In a small pan, heat 1.5 tbsp ghee, crackle cumin seeds, and fry sliced garlic until golden.",
                "Add onions and saute until browned, then add tomatoes and cook until soft.",
                "Pour the sizzling tadka over the dal, garnish with fresh coriander, and serve with steamed rice."
            ),
            cookingTimeMinutes = 45,
            difficulty = Difficulty.EASY,
            servings = 4,
            category = "Lentils & Dal",
            visualType = DishVisualType.DAL,
            isPopular = false
        )
    )

    override fun getAllRecipes(): List<Recipe> = recipes

    override fun getPopularRecipes(): List<Recipe> = recipes.filter { it.isPopular }

    override fun getRecipeById(id: String): Recipe? = recipes.find { it.id == id }
}
