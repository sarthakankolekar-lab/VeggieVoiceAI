import { FormEvent, useEffect, useRef, useState } from "react";
import { recommendRecipes, understandAssistantTurn } from "./api/client";
import {
  BookmarkIcon,
  CheckIcon,
  HomeIcon,
  MicIcon,
  StopIcon,
} from "./components/Icons";
import { LiveCookingScreen } from "./components/LiveCookingScreen";
import { RecipeDetailsScreen } from "./components/RecipeDetailsScreen";
import { RecipeResultsScreen } from "./components/RecipeResultsScreen";
import { SavedRecipesScreen } from "./components/SavedRecipesScreen";
import { ConversationMessage, RecommendedRecipe } from "./types/recipe";

type ScreenRoute =
  | { name: "home" }
  | { name: "saved" }
  | { name: "results" }
  | { name: "details"; recipe: RecommendedRecipe }
  | { name: "liveCooking"; recipe: RecommendedRecipe };

interface SpeechRecognitionAlternativeLike {
  transcript: string;
}

interface SpeechRecognitionResultLike {
  0: SpeechRecognitionAlternativeLike;
}

interface SpeechRecognitionEventLike {
  results: ArrayLike<SpeechRecognitionResultLike>;
}

interface SpeechRecognitionInstance {
  lang: string;
  interimResults: boolean;
  maxAlternatives: number;
  onresult: ((event: SpeechRecognitionEventLike) => void) | null;
  onerror: ((event: { error: string }) => void) | null;
  onend: (() => void) | null;
  start: () => void;
  stop: () => void;
}

declare global {
  interface Window {
    SpeechRecognition?: new () => SpeechRecognitionInstance;
    webkitSpeechRecognition?: new () => SpeechRecognitionInstance;
  }
}

const TIME_OPTIONS = [15, 20, 30, 45, 60];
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
  if (!trimmed || trimmed.includes(",")) return false;
  const words = trimmed.split(/\s+/);
  if (words.length >= 4) return true;
  return /\b(mere|paas|pas|kya|batao|banao|banau|without|bina|chahiye|hai|hain|aahe|majhyakade|make|recipe|minutes|min)\b/i.test(
    trimmed
  );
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
  const [backStack, setBackStack] = useState<ScreenRoute[]>([{ name: "home" }]);
  const currentRoute = backStack[backStack.length - 1] ?? { name: "home" };

  const [ingredientInput, setIngredientInput] = useState("");
  const [ingredients, setIngredients] = useState<string[]>([]);
  const [inputError, setInputError] = useState<string | null>(null);
  const [selectedTime, setSelectedTime] = useState(30);

  const [isRecording, setIsRecording] = useState(false);
  const [voiceMessage, setVoiceMessage] = useState<string | null>(null);
  const [voiceError, setVoiceError] = useState<string | null>(null);
  const recognitionRef = useRef<SpeechRecognitionInstance | null>(null);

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
      setIsRecording(false);
      return;
    }

    const SpeechCtor = window.SpeechRecognition || window.webkitSpeechRecognition;
    if (!SpeechCtor) return;

    const recognition = new SpeechCtor();
    recognition.lang = ttsLocale || "en-IN";
    recognition.interimResults = false;
    recognition.maxAlternatives = 1;

    recognition.onresult = (event) => {
      const transcript = event.results?.[0]?.[0]?.transcript?.trim() ?? "";
      if (transcript) {
        setIngredientInput((prev) => (prev.trim() ? `${prev.trim()}, ${transcript}` : transcript));
        setVoiceMessage("Transcribed — edit if needed, then tap Add or Find Recipes.");
        setVoiceError(null);
        setInputError(null);
      }
    };
    recognition.onerror = (event) => {
      setIsRecording(false);
      setVoiceMessage(null);
      setVoiceError(
        event.error === "not-allowed"
          ? "Microphone permission was denied. Please allow it or type ingredients manually."
          : `Voice capture failed (${event.error}). Please type ingredients manually.`
      );
    };
    recognition.onend = () => {
      setIsRecording(false);
    };

    recognitionRef.current = recognition;
    setVoiceError(null);
    setVoiceMessage("Listening... Tap Stop when done");
    setIsRecording(true);
    recognition.start();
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

  const showBottomNav = currentRoute.name === "home" || currentRoute.name === "saved";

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
          <div className="brand-header">
            <div className="brand-badge">
              <img src="/favicon.svg" alt="VeggieVoice AI logo" width={28} height={28} />
            </div>
            <div>
              <h1 className="brand-name">VeggieVoice AI</h1>
              <p className="brand-tag">Smart Vegetarian Cooking Assistant</p>
            </div>
          </div>

          <h2 className="welcome-heading">What do you have in your kitchen?</h2>
          <p className="welcome-sub">
            Add vegetables and pantry items to discover Indian vegetarian recipes you can cook right now.
          </p>

          <section className="surface-card">
            <form onSubmit={handleAddIngredient} className="input-row">
              <input
                type="text"
                className="outlined-input"
                placeholder="Potato, tomato, onion, capsicum..."
                value={ingredientInput}
                onChange={(e) => {
                  setIngredientInput(e.target.value);
                  setInputError(null);
                  setVoiceError(null);
                }}
              />
              <button
                type="button"
                className={`tonal-icon-btn ${isRecording ? "recording" : ""}`}
                onClick={handleMicClick}
                aria-label={isRecording ? "Stop recording" : "Speak ingredients"}
              >
                {isRecording ? <StopIcon /> : <MicIcon />}
              </button>
              <button type="submit" className="tonal-btn">
                + Add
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

            {ingredients.length > 0 && (
              <>
                <div className="section-header-row">
                  <strong style={{ fontSize: "0.9rem" }}>Your ingredients ({ingredients.length})</strong>
                  <button type="button" className="text-btn" onClick={() => setIngredients([])}>
                    Clear all
                  </button>
                </div>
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
              </>
            )}

            {QUICK_SUGGESTIONS.some(
              (q) => !ingredients.some((i) => i.toLowerCase() === q.toLowerCase())
            ) && (
              <>
                <div style={{ fontSize: "0.78rem", fontWeight: 600, color: "var(--text-muted)", marginTop: 12 }}>
                  Quick add
                </div>
                <div className="flow-row">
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
              </>
            )}
          </section>

          <h3 className="section-title">Cooking time</h3>
          <div className="flow-row">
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

          <div style={{ marginTop: 20 }}>
            <button type="button" className="primary-btn" onClick={handleFindRecipes}>
              Find Recipes
            </button>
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
