import { FormEvent, useEffect, useMemo, useRef, useState } from "react";
import { recommendRecipes, understandAssistantTurn } from "./api/client";
import { DishIllustration } from "./components/DishIllustration";
import {
  BookmarkIcon,
  CheckIcon,
  ClockIcon,
  HomeIcon,
  MicIcon,
  SearchIcon,
  StopIcon,
} from "./components/Icons";
import { LiveCookingScreen } from "./components/LiveCookingScreen";
import { RecipeDetailsScreen } from "./components/RecipeDetailsScreen";
import { RecipeResultsScreen } from "./components/RecipeResultsScreen";
import { SavedRecipesScreen } from "./components/SavedRecipesScreen";
import { WelcomeHeroScreen } from "./components/WelcomeHeroScreen";
import { DEMO_RECIPES, DemoCategory } from "./data/demoRecipes";
import { ConversationMessage, RecommendedRecipe } from "./types/recipe";
import {
  SpeechCaptureController,
  startSpeechCapture,
} from "./utils/speechInput";

type ScreenRoute =
  | { name: "home" }
  | { name: "saved" }
  | { name: "results" }
  | { name: "details"; recipe: RecommendedRecipe }
  | { name: "liveCooking"; recipe: RecommendedRecipe };

const TIME_OPTIONS = [15, 20, 30, 45, 60];
const CATEGORIES: DemoCategory[] = ["All", "Breakfast", "Snacks", "Curry & Dal", "Rice"];
const QUICK_SUGGESTIONS = ["Potato", "Tomato", "Onion", "Capsicum", "Paneer", "Green Peas"];
const SAVED_STORAGE_KEY = "veggievoice_saved_recipes_v1";

function parseIngredientInput(raw: string): string[] {
  return raw
    .split(/(?:,|\n|\band\b|\baur\b|\bऔर\b|\bआणि\b)/i)
    .map((s) => s.trim())
    .filter(Boolean);
}

function isConversationalQuery(raw: string): boolean {
  const trimmed = raw.trim();
  if (!trimmed) return false;
  const hasConversationalIntent =
    /\b(mere|paas|pas|kya|batao|banao|banau|banana|banani|kaise|without|bina|chahiye|hai|hain|aahe|majhyakade|prepare|want|make|cook|how|recipes?|reciepes?|recipies?|dishes?|snacks?|breakfast|lunch|dinner|brunch|evening|morning|tiffin|ideas?|meal|meals|food|minutes|min)\b/i.test(
      trimmed
    );
  if (hasConversationalIntent) return true;
  if (trimmed.includes(",")) return false;
  const hasDishName =
    /\b(paratha|maggi|maggie|pulao|biryani|bhaji|dosa|idli|poha|upma|curry|sabzi|sabji|tadka|bhurji|chole|bhature|khichdi|pakora|samosa)\b/i.test(
      trimmed
    );
  if (hasDishName) return true;
  return trimmed.split(/\s+/).length >= 4;
}

function loadSavedRecipes(): RecommendedRecipe[] {
  try {
    const raw = localStorage.getItem(SAVED_STORAGE_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

export function App() {
  const [showWelcome, setShowWelcome] = useState(true);
  const [selectedCategory, setSelectedCategory] = useState<DemoCategory>("All");
  const [showIngredientTools, setShowIngredientTools] = useState(false);
  const [backStack, setBackStack] = useState<ScreenRoute[]>([{ name: "home" }]);
  const currentRoute = backStack[backStack.length - 1] ?? { name: "home" };

  const [ingredientInput, setIngredientInput] = useState("");
  const [ingredients, setIngredients] = useState<string[]>([]);
  const [inputError, setInputError] = useState<string | null>(null);
  const [selectedTime, setSelectedTime] = useState(30);

  const [isRecording, setIsRecording] = useState(false);
  const [voiceMessage, setVoiceMessage] = useState<string | null>(null);
  const [voiceError, setVoiceError] = useState<string | null>(null);
  const recognitionRef = useRef<SpeechCaptureController | null>(null);

  const [loadingResults, setLoadingResults] = useState(false);
  const [resultsError, setResultsError] = useState<string | null>(null);
  const [searchResults, setSearchResults] = useState<RecommendedRecipe[]>([]);
  const [lastSearchedIngredients, setLastSearchedIngredients] = useState<string[]>([]);
  const [lastSearchedTime, setLastSearchedTime] = useState(30);
  const [detectedLanguage, setDetectedLanguage] = useState<string | undefined>(undefined);
  const [ttsLocale, setTtsLocale] = useState<string | undefined>(undefined);
  const [assistantReply, setAssistantReply] = useState<string | null>(null);
  const [conversationHistory, setConversationHistory] = useState<ConversationMessage[]>([]);
  const [preferences, setPreferences] = useState<string[]>([]);
  const [excludedIngredients, setExcludedIngredients] = useState<string[]>([]);

  const [savedRecipes, setSavedRecipes] = useState<RecommendedRecipe[]>(loadSavedRecipes);
  const savedIds = new Set(savedRecipes.map((r) => r.id));

  const speechSupported =
    typeof window !== "undefined" &&
    Boolean(window.SpeechRecognition || window.webkitSpeechRecognition);

  useEffect(() => {
    return () => {
      recognitionRef.current?.stop();
    };
  }, []);

  useEffect(() => {
    try {
      localStorage.setItem(SAVED_STORAGE_KEY, JSON.stringify(savedRecipes));
    } catch {
      // Ignore storage quota errors
    }
  }, [savedRecipes]);

  function navigateTo(route: ScreenRoute) {
    setBackStack((prev) => [...prev, route]);
  }

  function switchTab(tab: "home" | "saved") {
    setBackStack([{ name: tab }]);
  }

  function popBack() {
    setBackStack((prev) => (prev.length > 1 ? prev.slice(0, -1) : prev));
  }

  function mergeUnique(existing: string[], additions: string[]): string[] {
    const map = new Map<string, string>();
    for (const item of [...existing, ...additions]) {
      const clean = item.trim();
      if (!clean) continue;
      const key = clean.toLowerCase();
      if (!map.has(key)) map.set(key, clean);
    }
    return Array.from(map.values());
  }

  function handleAddIngredient(e?: FormEvent) {
    if (e) e.preventDefault();
    const raw = ingredientInput.trim();
    if (raw && isConversationalQuery(raw)) {
      setIngredientInput("");
      setInputError(null);
      navigateTo({ name: "results" });
      void runConversationalSearch(raw, selectedTime);
      return;
    }

    const parsed = parseIngredientInput(ingredientInput);
    if (parsed.length === 0) {
      setInputError("Enter an ingredient name first");
      return;
    }
    setIngredients((prev) => mergeUnique(prev, parsed));
    setIngredientInput("");
    setInputError(null);
  }

  function handleMicClick() {
    if (!speechSupported) {
      setVoiceError("Voice input is not supported in this browser. Please type your ingredients.");
      return;
    }

    if (isRecording && recognitionRef.current) {
      recognitionRef.current.stop();
      recognitionRef.current = null;
      setIsRecording(false);
      return;
    }

    const baseText = ingredientInput.trim();
    let capturedAny = false;

    const controller = startSpeechCapture({
      lang: ttsLocale || "en-IN",
      onTranscript: (transcript) => {
        capturedAny = true;
        setIngredientInput(baseText ? `${baseText}, ${transcript}` : transcript);
        setVoiceMessage("Listening... speak naturally or tap Stop when finished.");
        setVoiceError(null);
        setInputError(null);
      },
      onError: (errorCode) => {
        recognitionRef.current = null;
        setIsRecording(false);
        setVoiceMessage(null);
        setVoiceError(
          errorCode === "not-allowed"
            ? "Microphone permission was denied. Please allow it or type ingredients manually."
            : `Voice capture failed (${errorCode}). Please type ingredients manually.`
        );
      },
      onEnd: () => {
        recognitionRef.current = null;
        setIsRecording(false);
        if (capturedAny) {
          setVoiceMessage("Transcribed — edit if needed, then tap Add or Find Recipes.");
        } else {
          setVoiceMessage(null);
        }
      },
    });

    if (!controller) return;
    recognitionRef.current = controller;
    setVoiceError(null);
    setVoiceMessage("Listening... Tap Stop when done");
    setIsRecording(true);
  }

  async function runRecipeSearch(targetIngredients: string[], maxTime: number) {
    setLastSearchedIngredients(targetIngredients);
    setLastSearchedTime(maxTime);
    setLoadingResults(true);
    setResultsError(null);
    setAssistantReply(null);

    try {
      const res = await recommendRecipes({
        ingredients: targetIngredients,
        maxCookingTimeMinutes: maxTime,
      });
      setSearchResults(res.recommendations);
      setDetectedLanguage(res.detected_language);
      setTtsLocale(res.tts_locale);
    } catch (err) {
      setResultsError(err instanceof Error ? err.message : "Failed to load recipes.");
      setSearchResults([]);
    } finally {
      setLoadingResults(false);
    }
  }

  async function runConversationalSearch(rawText: string, maxTime: number) {
    setLastSearchedIngredients(ingredients.length > 0 ? ingredients : [rawText]);
    setLastSearchedTime(maxTime);
    setLoadingResults(true);
    setResultsError(null);
    setAssistantReply(null);

    try {
      const res = await understandAssistantTurn({
        message: rawText,
        currentIngredients: ingredients,
        currentCookingTimeMinutes: maxTime,
        currentPreferences: preferences,
        currentExcludedIngredients: excludedIngredients,
        conversationHistory,
        currentLanguage: detectedLanguage,
      });
      setIngredients(res.ingredients);
      setExcludedIngredients(res.excluded_ingredients);
      setPreferences(res.preferences);
      setSelectedTime(res.cooking_time_minutes);
      setLastSearchedIngredients(res.ingredients);
      setLastSearchedTime(res.cooking_time_minutes);
      setDetectedLanguage(res.detected_language);
      setTtsLocale(res.tts_locale);
      setAssistantReply(res.reply);
      setSearchResults(res.recommendations);
      setConversationHistory((prev) => [
        ...prev,
        { role: "user", text: rawText },
        { role: "assistant", text: res.reply },
      ]);
    } catch (err) {
      setResultsError(err instanceof Error ? err.message : "Failed to load recipes.");
      setSearchResults([]);
    } finally {
      setLoadingResults(false);
    }
  }

  function handleFindRecipes() {
    const rawPending = ingredientInput.trim();
    if (rawPending && isConversationalQuery(rawPending)) {
      setIngredientInput("");
      setInputError(null);
      navigateTo({ name: "results" });
      void runConversationalSearch(rawPending, selectedTime);
      return;
    }

    if (!rawPending && ingredients.length === 1 && isConversationalQuery(ingredients[0])) {
      const sentence = ingredients[0];
      setIngredients([]);
      setInputError(null);
      navigateTo({ name: "results" });
      void runConversationalSearch(sentence, selectedTime);
      return;
    }

    const pending = parseIngredientInput(ingredientInput);
    const combined = mergeUnique(ingredients, pending);

    if (combined.length === 0) {
      setInputError("Add at least one ingredient to find matching recipes");
      return;
    }

    setIngredients(combined);
    setIngredientInput("");
    setInputError(null);
    navigateTo({ name: "results" });
    void runRecipeSearch(combined, selectedTime);
  }

  function toggleSaveRecipe(recipe: RecommendedRecipe) {
    setSavedRecipes((prev) => {
      const exists = prev.some((r) => r.id === recipe.id);
      return exists ? prev.filter((r) => r.id !== recipe.id) : [recipe, ...prev];
    });
  }

  const filteredDemoEntries = useMemo(() => {
    if (selectedCategory === "All") return DEMO_RECIPES;
    return DEMO_RECIPES.filter((entry) => entry.category === selectedCategory);
  }, [selectedCategory]);

  const featuredEntries = useMemo(() => {
    const inCategory = filteredDemoEntries.filter((entry) => entry.featured);
    return (inCategory.length > 0 ? inCategory : filteredDemoEntries).slice(0, 4);
  }, [filteredDemoEntries]);

  const recommendedEntries = useMemo(() => {
    return filteredDemoEntries;
  }, [filteredDemoEntries]);

  const showBottomNav =
    !showWelcome && (currentRoute.name === "home" || currentRoute.name === "saved");

  if (showWelcome) {
    return <WelcomeHeroScreen onGetStarted={() => setShowWelcome(false)} />;
  }

  return (
    <div className="app-shell">
      {currentRoute.name === "liveCooking" ? (
        <LiveCookingScreen
          recipe={currentRoute.recipe}
          userIngredients={ingredients}
          language={detectedLanguage}
          ttsLocale={ttsLocale}
          speechSupported={speechSupported}
          onLanguageDetected={(lang, locale) => {
            setDetectedLanguage(lang);
            setTtsLocale(locale);
          }}
          onBack={popBack}
          onStopCooking={popBack}
        />
      ) : currentRoute.name === "details" ? (
        <RecipeDetailsScreen
          recipe={currentRoute.recipe}
          userIngredients={ingredients}
          isSaved={savedIds.has(currentRoute.recipe.id)}
          language={detectedLanguage}
          ttsLocale={ttsLocale}
          speechSupported={speechSupported}
          onLanguageDetected={(lang, locale) => {
            setDetectedLanguage(lang);
            setTtsLocale(locale);
          }}
          onBack={popBack}
          onToggleSave={() => toggleSaveRecipe(currentRoute.recipe)}
          onStartLiveCooking={() => navigateTo({ name: "liveCooking", recipe: currentRoute.recipe })}
        />
      ) : currentRoute.name === "results" ? (
        <RecipeResultsScreen
          recipes={searchResults}
          searchedIngredients={lastSearchedIngredients}
          searchedTime={lastSearchedTime}
          assistantReply={assistantReply}
          ttsLocale={ttsLocale}
          speechSupported={speechSupported}
          loading={loadingResults}
          error={resultsError}
          savedIds={savedIds}
          onBack={popBack}
          onOpenDetails={(recipe) => navigateTo({ name: "details", recipe })}
          onToggleSave={toggleSaveRecipe}
          onRetryWith60Min={() => {
            setSelectedTime(60);
            void runRecipeSearch(lastSearchedIngredients, 60);
          }}
          onFollowUpReply={(text) => {
            void runConversationalSearch(text, selectedTime);
          }}
        />
      ) : currentRoute.name === "saved" ? (
        <SavedRecipesScreen
          savedRecipes={savedRecipes}
          onOpenDetails={(recipe) => navigateTo({ name: "details", recipe })}
          onRemoveSaved={(id) => setSavedRecipes((prev) => prev.filter((r) => r.id !== id))}
          onExploreRecipes={() => switchTab("home")}
        />
      ) : (
        <main className="main-container">
          <div className="discover-header">
            <h1 className="discover-heading">
              What Do You Wanna
              <br />
              Cook Today ?
            </h1>
            <button
              type="button"
              className="brand-mini-btn"
              onClick={() => setShowWelcome(true)}
              title="Back to Welcome"
            >
              <img src="/favicon.svg" alt="VeggieVoice AI" width={24} height={24} />
            </button>
          </div>

          <form
            onSubmit={(e) => {
              e.preventDefault();
              handleFindRecipes();
            }}
            className="search-pill-bar"
          >
            <span className="search-pill-icon" aria-hidden="true">
              <SearchIcon />
            </span>
            <input
              type="text"
              className="search-pill-input"
              placeholder="Search dish, ask AI, or speak ingredients..."
              value={ingredientInput}
              onChange={(e) => {
                setIngredientInput(e.target.value);
                setInputError(null);
                setVoiceError(null);
              }}
            />
            <button
              type="button"
              className={`search-mic-btn ${isRecording ? "recording" : ""}`}
              onClick={handleMicClick}
              aria-label={isRecording ? "Stop recording" : "Speak"}
            >
              {isRecording ? <StopIcon /> : <MicIcon />}
            </button>
            <button type="submit" className="search-go-btn">
              Find
            </button>
          </form>

          {(isRecording || voiceMessage) && (
            <div className={`status-banner ${isRecording ? "error" : "mint"}`} style={{ display: "flex", justifyContent: "space-between", alignItems: "center" }}>
              <span>{voiceMessage}</span>
              {isRecording && (
                <button type="button" className="text-btn" style={{ color: "var(--error)" }} onClick={handleMicClick}>
                  Stop
                </button>
              )}
            </div>
          )}

          {voiceError && <div className="status-banner error">{voiceError}</div>}
          {inputError && <div className="status-banner error">{inputError}</div>}

          <div className="discover-tools-toggle">
            <button
              type="button"
              className="text-btn"
              onClick={() => setShowIngredientTools((v) => !v)}
            >
              {showIngredientTools || ingredients.length > 0
                ? "Hide Kitchen Pantry & Time"
                : "+ Filter by Ingredients & Time"}
            </button>
          </div>

          {(showIngredientTools || ingredients.length > 0) && (
            <section className="surface-card" style={{ marginBottom: 18 }}>
              <div style={{ display: "flex", gap: 8, alignItems: "center", justifyContent: "space-between" }}>
                <strong style={{ fontSize: "0.9rem" }}>Kitchen Ingredients ({ingredients.length})</strong>
                <div style={{ display: "flex", gap: 8 }}>
                  {ingredientInput.trim() && (
                    <button
                      type="button"
                      className="text-btn"
                      onClick={() => handleAddIngredient()}
                    >
                      + Add &ldquo;{ingredientInput.trim()}&rdquo;
                    </button>
                  )}
                  {ingredients.length > 0 && (
                    <button type="button" className="text-btn" onClick={() => setIngredients([])}>
                      Clear
                    </button>
                  )}
                </div>
              </div>

              {ingredients.length > 0 && (
                <div className="flow-row">
                  {ingredients.map((item) => (
                    <button
                      key={item}
                      type="button"
                      className="chip selected"
                      onClick={() => setIngredients((prev) => prev.filter((x) => x !== item))}
                    >
                      <span>{item}</span>
                      <span aria-hidden="true">×</span>
                    </button>
                  ))}
                </div>
              )}

              {QUICK_SUGGESTIONS.some(
                (q) => !ingredients.some((i) => i.toLowerCase() === q.toLowerCase())
              ) && (
                <div className="flow-row" style={{ marginTop: 10 }}>
                  {QUICK_SUGGESTIONS.filter(
                    (q) => !ingredients.some((i) => i.toLowerCase() === q.toLowerCase())
                  ).map((item) => (
                    <button
                      key={item}
                      type="button"
                      className="chip"
                      onClick={() => {
                        setIngredients((prev) => mergeUnique(prev, [item]));
                        setInputError(null);
                      }}
                    >
                      + {item}
                    </button>
                  ))}
                </div>
              )}

              <div className="flow-row" style={{ marginTop: 12 }}>
                {TIME_OPTIONS.map((mins) => {
                  const selected = mins === selectedTime;
                  return (
                    <button
                      key={mins}
                      type="button"
                      className={`chip ${selected ? "selected" : ""}`}
                      onClick={() => setSelectedTime(mins)}
                    >
                      {selected && <CheckIcon />}
                      {mins} min
                    </button>
                  );
                })}
              </div>

              {ingredients.length > 0 && (
                <div style={{ marginTop: 12 }}>
                  <button type="button" className="primary-btn" onClick={handleFindRecipes}>
                    Find Recipes With These Ingredients
                  </button>
                </div>
              )}
            </section>
          )}

          {/* Category Strip */}
          <div className="section-header-row" style={{ marginTop: 8 }}>
            <h2 className="section-title" style={{ margin: 0 }}>Category</h2>
            <button
              type="button"
              className="text-btn"
              onClick={() => setSelectedCategory("All")}
            >
              View All
            </button>
          </div>
          <div className="category-row">
            {CATEGORIES.map((category) => {
              const active = category === selectedCategory;
              return (
                <button
                  key={category}
                  type="button"
                  className={`category-pill ${active ? "active" : ""}`}
                  onClick={() => setSelectedCategory(category)}
                >
                  {category}
                </button>
              );
            })}
          </div>

          {/* Featured "Let's Cook" Photo Cards */}
          <div className="featured-grid">
            {featuredEntries.map(({ recipe }) => (
              <article
                key={recipe.id}
                className="featured-dish-card"
                onClick={() => navigateTo({ name: "details", recipe })}
              >
                <DishIllustration recipe={recipe} height={240} />
                <div className="featured-dish-scrim" />
                <div className="featured-dish-overlay">
                  <h3 className="featured-dish-title">{recipe.name}</h3>
                  <button
                    type="button"
                    className="lets-cook-pill"
                    onClick={(e) => {
                      e.stopPropagation();
                      navigateTo({ name: "details", recipe });
                    }}
                  >
                    Let&apos;s Cook
                  </button>
                </div>
              </article>
            ))}
          </div>

          {/* Recommended Compact Horizontal List */}
          <div className="section-header-row" style={{ marginTop: 22 }}>
            <h2 className="section-title" style={{ margin: 0 }}>Recommended</h2>
            <button
              type="button"
              className="text-btn"
              onClick={() => setSelectedCategory("All")}
            >
              View All
            </button>
          </div>

          <div className="recommended-list">
            {recommendedEntries.map(({ recipe, category }) => {
              const isSaved = savedIds.has(recipe.id);
              return (
                <article
                  key={recipe.id}
                  className="recommended-row-card"
                  onClick={() => navigateTo({ name: "details", recipe })}
                >
                  <DishIllustration recipe={recipe} size={86} />
                  <div className="recommended-row-info">
                    <h3 className="recommended-row-title">{recipe.name}</h3>
                    <p className="recommended-row-sub">{category} · Vegetarian</p>
                    <div className="recommended-row-meta">
                      <span className="meta-item green">
                        <ClockIcon size={14} /> {recipe.cooking_time_minutes} Min
                      </span>
                      <span className="meta-item">
                        · {recipe.servings} Servings
                      </span>
                    </div>
                  </div>
                  <button
                    type="button"
                    className="icon-btn"
                    aria-label={isSaved ? "Remove from saved" : "Save recipe"}
                    onClick={(e) => {
                      e.stopPropagation();
                      toggleSaveRecipe(recipe);
                    }}
                  >
                    <span style={{ color: isSaved ? "#2e9e5b" : "var(--text-muted)", display: "inline-flex" }}>
                      <BookmarkIcon filled={isSaved} />
                    </span>
                  </button>
                </article>
              );
            })}
          </div>
        </main>
      )}

      {showBottomNav && (
        <nav className="bottom-nav" aria-label="Primary navigation">
          <div className="bottom-nav-inner">
            <button
              type="button"
              className={`nav-item ${currentRoute.name === "home" ? "active" : ""}`}
              onClick={() => switchTab("home")}
            >
              <span className="nav-pill">
                <HomeIcon />
              </span>
              <span>Kitchen</span>
            </button>
            <button
              type="button"
              className={`nav-item ${currentRoute.name === "saved" ? "active" : ""}`}
              onClick={() => switchTab("saved")}
            >
              <span className="nav-pill">
                <BookmarkIcon filled={currentRoute.name === "saved"} />
                {savedRecipes.length > 0 && (
                  <span className="nav-badge">{savedRecipes.length}</span>
                )}
              </span>
              <span>Saved</span>
            </button>
          </div>
        </nav>
      )}
    </div>
  );
}

export default App;
