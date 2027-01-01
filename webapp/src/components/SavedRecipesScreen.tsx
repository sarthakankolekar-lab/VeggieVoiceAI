import { RecommendedRecipe } from "../types/recipe";
import { DishIllustration } from "./DishIllustration";
import { ClockIcon, DeleteIcon } from "./Icons";

interface SavedRecipesScreenProps {
  savedRecipes: RecommendedRecipe[];
  onOpenDetails: (recipe: RecommendedRecipe) => void;
  onRemoveSaved: (recipeId: string) => void;
  onExploreRecipes: () => void;
}

export function SavedRecipesScreen({
  savedRecipes,
  onOpenDetails,
  onRemoveSaved,
  onExploreRecipes,
}: SavedRecipesScreenProps) {
  return (
    <div>
      <header className="top-app-bar">
        <div className="top-app-bar-inner">
          <div>
            <h1 className="top-app-bar-title">Saved Recipes</h1>
            <p className="top-app-bar-subtitle">
              {savedRecipes.length === 0 ? "Your personal cookbook" : `${savedRecipes.length} saved`}
            </p>
          </div>
        </div>
      </header>

      <main className="main-container wide">
        {savedRecipes.length === 0 ? (
          <div className="surface-card" style={{ textAlign: "center", padding: "28px 20px", maxWidth: 460, margin: "24px auto" }}>
            <h2 style={{ margin: "0 0 8px", fontSize: "1.2rem" }}>No saved recipes yet</h2>
            <p style={{ margin: "0 0 18px", color: "var(--text-muted)", fontSize: "0.94rem" }}>
              Save your favourite vegetarian dishes from search results or recipe details to access them quickly here.
            </p>
            <button type="button" className="primary-btn" onClick={onExploreRecipes}>
              Explore Recipes
            </button>
          </div>
        ) : (
          <div className="results-grid">
            {savedRecipes.map((recipe) => (
              <article
                key={recipe.id}
                className="surface-card recipe-card"
                style={{ cursor: "pointer" }}
                onClick={() => onOpenDetails(recipe)}
              >
                <div className="recipe-card-top">
                  <DishIllustration recipe={recipe} size={76} />
                  <div style={{ flex: 1, minWidth: 0 }}>
                    <h2 className="recipe-card-title">{recipe.name}</h2>
                    <p style={{ margin: "0 0 8px", fontSize: "0.86rem", color: "var(--text-muted)" }}>
                      {recipe.description}
                    </p>
                    <div className="badge-row">
                      <span className="pill">
                        <ClockIcon /> {recipe.cooking_time_minutes} min
                      </span>
                      <span className={`pill ${recipe.difficulty.toLowerCase()}`}>
                        {recipe.difficulty === "EASY"
                          ? "Easy"
                          : recipe.difficulty === "MEDIUM"
                            ? "Medium"
                            : "Hard"}
                      </span>
                    </div>
                  </div>
                </div>

                <div style={{ display: "flex", gap: 10 }}>
                  <button
                    type="button"
                    className="outlined-btn"
                    style={{ flex: 1, height: 42 }}
                    onClick={(e) => {
                      e.stopPropagation();
                      onRemoveSaved(recipe.id);
                    }}
                  >
                    <DeleteIcon /> Remove
                  </button>
                  <button
                    type="button"
                    className="primary-btn"
                    style={{ flex: 1, height: 42 }}
                    onClick={(e) => {
                      e.stopPropagation();
                      onOpenDetails(recipe);
                    }}
                  >
                    Open
                  </button>
                </div>
              </article>
            ))}
          </div>
        )}
      </main>
    </div>
  );
}
