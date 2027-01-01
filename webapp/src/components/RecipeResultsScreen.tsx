import { RecommendedRecipe } from "../types/recipe";
import { DishIllustration } from "./DishIllustration";
import { ArrowBackIcon, BookmarkIcon, CheckIcon, ClockIcon } from "./Icons";

interface RecipeResultsScreenProps {
  recipes: RecommendedRecipe[];
  searchedIngredients: string[];
  searchedTime: number;
  assistantReply?: string | null;
  loading: boolean;
  error: string | null;
  savedIds: Set<string>;
  onBack: () => void;
  onOpenDetails: (recipe: RecommendedRecipe) => void;
  onToggleSave: (recipe: RecommendedRecipe) => void;
  onRetryWith60Min: () => void;
}

export function RecipeResultsScreen({
  recipes,
  searchedIngredients,
  searchedTime,
  assistantReply,
  loading,
  error,
  savedIds,
  onBack,
  onOpenDetails,
  onToggleSave,
  onRetryWith60Min,
}: RecipeResultsScreenProps) {
  return (
    <div>
      <header className="top-app-bar">
        <div className="top-app-bar-inner">
          <div className="top-app-bar-left">
            <button type="button" className="icon-btn" onClick={onBack} aria-label="Back to Kitchen">
              <ArrowBackIcon />
            </button>
            <div>
              <h1 className="top-app-bar-title">Matching Recipes</h1>
              <p className="top-app-bar-subtitle">
                {searchedIngredients.length} ingredients • Up to {searchedTime} min
              </p>
            </div>
          </div>
        </div>
      </header>

      <main className="main-container wide">
        {loading ? (
          <div className="surface-card" style={{ textAlign: "center", padding: "36px 20px" }}>
            <p style={{ margin: 0, fontWeight: 600 }}>Finding vegetarian recipes with Gemini...</p>
            <p style={{ margin: "6px 0 0", color: "var(--text-muted)", fontSize: "0.9rem" }}>
              This may take a few seconds if the Render server is waking up.
            </p>
          </div>
        ) : error ? (
          <div className="surface-card" style={{ textAlign: "center", padding: "28px 20px" }}>
            <h2 style={{ margin: "0 0 8px", fontSize: "1.2rem" }}>Unable to load recipes</h2>
            <p className="status-banner error" style={{ marginBottom: 16 }}>{error}</p>
            <button type="button" className="outlined-btn" onClick={onBack}>
              Edit Ingredients
            </button>
          </div>
        ) : recipes.length === 0 ? (
          <div className="surface-card" style={{ textAlign: "center", padding: "28px 20px" }}>
            <h2 style={{ margin: "0 0 8px", fontSize: "1.2rem" }}>No matching recipes found</h2>
            <p style={{ margin: "0 0 16px", color: "var(--text-muted)", fontSize: "0.94rem" }}>
              No recipes matched {searchedIngredients.join(", ")} within {searchedTime} minutes.
            </p>
            <div style={{ display: "flex", flexDirection: "column", gap: 10, maxWidth: 320, margin: "0 auto" }}>
              {searchedTime < 60 && (
                <button type="button" className="primary-btn" onClick={onRetryWith60Min}>
                  Search up to 60 min
                </button>
              )}
              <button type="button" className="outlined-btn" onClick={onBack}>
                Edit Ingredients
              </button>
            </div>
          </div>
        ) : (
          <>
            {assistantReply && (
              <div className="status-banner mint" style={{ marginTop: 0, marginBottom: 14 }}>
                {assistantReply}
              </div>
            )}
            <div className="results-grid">
            {recipes.map((recipe) => {
              const isSaved = savedIds.has(recipe.id);
              const totalIngredients = recipe.ingredients.length;
              const matchedCount = recipe.matched_ingredients.length;

              return (
                <article
                  key={recipe.id}
                  className="surface-card recipe-card"
                  style={{ cursor: "pointer" }}
                  onClick={() => onOpenDetails(recipe)}
                >
                  <div className="recipe-card-top">
                    <DishIllustration recipe={recipe} size={82} />
                    <div style={{ flex: 1, minWidth: 0 }}>
                      <div style={{ display: "flex", justifyContent: "space-between", alignItems: "flex-start", gap: 6 }}>
                        <h2 className="recipe-card-title">{recipe.name}</h2>
                        <button
                          type="button"
                          className="icon-btn"
                          style={{ width: 32, height: 32 }}
                          aria-label={isSaved ? "Remove from saved" : "Save recipe"}
                          onClick={(e) => {
                            e.stopPropagation();
                            onToggleSave(recipe);
                          }}
                        >
                          <span style={{ color: isSaved ? "var(--primary)" : "var(--text-muted)" }}>
                            <BookmarkIcon filled={isSaved} />
                          </span>
                        </button>
                      </div>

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

                  {matchedCount > 0 && (
                    <div className="status-banner mint" style={{ marginTop: 0, display: "flex", alignItems: "center", gap: 6 }}>
                      <CheckIcon />
                      <span>
                        {matchedCount} of {totalIngredients} ingredients matched ({recipe.matched_ingredients.join(", ")})
                      </span>
                    </div>
                  )}

                  <div style={{ fontSize: "0.88rem", color: "var(--text-muted)" }}>
                    Required: {recipe.ingredients.map((i) => i.name).join(", ")}
                  </div>

                  {recipe.missing_ingredients.length > 0 ? (
                    <div className="status-banner amber" style={{ marginTop: 0 }}>
                      Missing ({recipe.missing_ingredients.length}): {recipe.missing_ingredients.join(", ")}
                    </div>
                  ) : recipe.missing_note ? (
                    <div className="status-banner amber" style={{ marginTop: 0 }}>
                      {recipe.missing_note}
                    </div>
                  ) : null}

                  <button
                    type="button"
                    className="tonal-btn"
                    style={{ width: "100%", height: 42 }}
                    onClick={(e) => {
                      e.stopPropagation();
                      onOpenDetails(recipe);
                    }}
                  >
                    View Recipe Details
                  </button>
                </article>
              );
            })}
          </div>
          </>
        )}
      </main>
    </div>
  );
}
