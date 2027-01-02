import { FormEvent, useEffect, useRef, useState } from "react";
import { RecommendedRecipe } from "../types/recipe";
import { SpeechCaptureController, startSpeechCapture } from "../utils/speechInput";
import { DishIllustration } from "./DishIllustration";
import { ArrowBackIcon, BookmarkIcon, CheckIcon, ClockIcon, MicIcon, StopIcon } from "./Icons";

interface RecipeResultsScreenProps {
  recipes: RecommendedRecipe[];
  searchedIngredients: string[];
  searchedTime: number;
  assistantReply?: string | null;
  ttsLocale?: string;
  speechSupported: boolean;
  loading: boolean;
  error: string | null;
  savedIds: Set<string>;
  onBack: () => void;
  onOpenDetails: (recipe: RecommendedRecipe) => void;
  onToggleSave: (recipe: RecommendedRecipe) => void;
  onRetryWith60Min: () => void;
  onFollowUpReply: (text: string) => void;
}

export function RecipeResultsScreen({
  recipes,
  searchedIngredients,
  searchedTime,
  assistantReply,
  ttsLocale,
  speechSupported,
  loading,
  error,
  savedIds,
  onBack,
  onOpenDetails,
  onToggleSave,
  onRetryWith60Min,
  onFollowUpReply,
}: RecipeResultsScreenProps) {
  const [isSpeaking, setIsSpeaking] = useState(false);
  const [followUpInput, setFollowUpInput] = useState("");
  const [isListeningFollowUp, setIsListeningFollowUp] = useState(false);
  const [followUpVoiceNote, setFollowUpVoiceNote] = useState<string | null>(null);
  const speechCaptureRef = useRef<SpeechCaptureController | null>(null);

  function stopSpeaking() {
    if (typeof window !== "undefined" && "speechSynthesis" in window) {
      window.speechSynthesis.cancel();
    }
    setIsSpeaking(false);
  }

  function speakReply(text: string) {
    if (typeof window === "undefined" || !("speechSynthesis" in window) || !text.trim()) return;
    window.speechSynthesis.cancel();
    const utterance = new SpeechSynthesisUtterance(text);
    utterance.lang = ttsLocale || "en-IN";
    utterance.onend = () => setIsSpeaking(false);
    utterance.onerror = () => setIsSpeaking(false);
    setIsSpeaking(true);
    window.speechSynthesis.speak(utterance);
  }

  useEffect(() => {
    if (!loading && assistantReply) {
      speakReply(assistantReply);
    }
    return () => {
      stopSpeaking();
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [assistantReply, loading]);

  useEffect(() => {
    return () => {
      speechCaptureRef.current?.stop();
      stopSpeaking();
    };
  }, []);

  function handleFollowUpSubmit(e: FormEvent) {
    e.preventDefault();
    const trimmed = followUpInput.trim();
    if (!trimmed || loading) return;
    speechCaptureRef.current?.stop();
    stopSpeaking();
    setFollowUpInput("");
    setFollowUpVoiceNote(null);
    onFollowUpReply(trimmed);
  }

  function handleFollowUpMic() {
    if (!speechSupported) {
      setFollowUpVoiceNote("Voice input is not supported in this browser. Please type your reply.");
      return;
    }
    if (isListeningFollowUp && speechCaptureRef.current) {
      speechCaptureRef.current.stop();
      speechCaptureRef.current = null;
      setIsListeningFollowUp(false);
      return;
    }
    stopSpeaking();
    let capturedAny = false;
    const controller = startSpeechCapture({
      lang: ttsLocale || "en-IN",
      onTranscript: (transcript) => {
        capturedAny = true;
        setFollowUpInput(transcript);
        setFollowUpVoiceNote("Listening... speak naturally or tap Stop when finished.");
      },
      onError: (code) => {
        speechCaptureRef.current = null;
        setIsListeningFollowUp(false);
        setFollowUpVoiceNote(`Voice capture failed (${code}). Please type your reply.`);
      },
      onEnd: () => {
        speechCaptureRef.current = null;
        setIsListeningFollowUp(false);
        setFollowUpVoiceNote(capturedAny ? "Heard your reply. Tap Send to continue." : null);
      },
    });
    if (!controller) return;
    speechCaptureRef.current = controller;
    setIsListeningFollowUp(true);
    setFollowUpVoiceNote("Listening...");
  }
  return (
    <div>
      <header className="top-app-bar">
        <div className="top-app-bar-inner">
          <div className="top-app-bar-left">
            <button
              type="button"
              className="icon-btn"
              onClick={() => {
                speechCaptureRef.current?.stop();
                stopSpeaking();
                onBack();
              }}
              aria-label="Back to Kitchen"
            >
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
        ) : recipes.length === 0 && !assistantReply ? (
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
              <section className="surface-card" style={{ marginBottom: 16 }}>
                <div
                  className="status-banner mint"
                  style={{
                    marginTop: 0,
                    display: "flex",
                    justifyContent: "space-between",
                    alignItems: "flex-start",
                    gap: 10,
                  }}
                >
                  <span style={{ flex: 1 }}>{assistantReply}</span>
                  <button
                    type="button"
                    className="text-btn"
                    onClick={() => (isSpeaking ? stopSpeaking() : speakReply(assistantReply))}
                  >
                    {isSpeaking ? "Stop" : "Listen"}
                  </button>
                </div>

                <form onSubmit={handleFollowUpSubmit} className="input-row" style={{ marginTop: 10 }}>
                  <input
                    type="text"
                    className="outlined-input"
                    placeholder="Reply (e.g. I have potato, flour, salt — no coriander)"
                    value={followUpInput}
                    onChange={(e) => setFollowUpInput(e.target.value)}
                  />
                  <button
                    type="button"
                    className={`tonal-icon-btn ${isListeningFollowUp ? "recording" : ""}`}
                    onClick={handleFollowUpMic}
                    aria-label={isListeningFollowUp ? "Stop recording reply" : "Speak reply"}
                  >
                    {isListeningFollowUp ? <StopIcon /> : <MicIcon />}
                  </button>
                  <button type="submit" className="tonal-btn" disabled={!followUpInput.trim() || loading}>
                    Send
                  </button>
                </form>
                {followUpVoiceNote && (
                  <p style={{ margin: "6px 0 0", fontSize: "0.84rem", color: "var(--text-muted)" }}>
                    {followUpVoiceNote}
                  </p>
                )}
              </section>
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
                  onClick={() => {
                    speechCaptureRef.current?.stop();
                    stopSpeaking();
                    onOpenDetails(recipe);
                  }}
                >
                  <DishIllustration recipe={recipe} height={210} />
                  <div style={{ display: "flex", justifyContent: "space-between", alignItems: "flex-start", gap: 8 }}>
                    <div style={{ flex: 1, minWidth: 0 }}>
                      <h2 className="recipe-card-title">{recipe.name}</h2>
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
                    <button
                      type="button"
                      className="icon-btn"
                      style={{ width: 34, height: 34 }}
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
                      speechCaptureRef.current?.stop();
                      stopSpeaking();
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
