import { FormEvent, useState } from "react";
import { askRecipeQuestion, explainRecipe } from "../api/client";
import { ConversationMessage, RecommendedRecipe } from "../types/recipe";
import { DishIllustration } from "./DishIllustration";
import {
  ArrowBackIcon,
  BookmarkIcon,
  CheckIcon,
  ClockIcon,
  MicIcon,
  ServingsIcon,
  StopIcon,
} from "./Icons";

interface RecipeDetailsScreenProps {
  recipe: RecommendedRecipe;
  userIngredients: string[];
  isSaved: boolean;
  language?: string;
  ttsLocale?: string;
  speechSupported: boolean;
  onLanguageDetected: (lang: string, locale: string) => void;
  onBack: () => void;
  onToggleSave: () => void;
  onStartLiveCooking: () => void;
}

export function RecipeDetailsScreen({
  recipe,
  userIngredients,
  isSaved,
  language,
  ttsLocale,
  speechSupported,
  onLanguageDetected,
  onBack,
  onToggleSave,
  onStartLiveCooking,
}: RecipeDetailsScreenProps) {
  const [explanation, setExplanation] = useState<string | null>(null);
  const [explaining, setExplaining] = useState(false);
  const [explainError, setExplainError] = useState<string | null>(null);
  const [isSpeaking, setIsSpeaking] = useState(false);

  const [questionInput, setQuestionInput] = useState("");
  const [chatHistory, setChatHistory] = useState<ConversationMessage[]>([]);
  const [asking, setAsking] = useState(false);
  const [chatError, setChatError] = useState<string | null>(null);
  const [listeningQuestion, setListeningQuestion] = useState(false);
  const [voiceNotice, setVoiceNotice] = useState<string | null>(null);

  const normalizedUser = userIngredients.map((i) => i.trim().toLowerCase());

  function speakText(text: string, locale?: string) {
    if (typeof window === "undefined" || !("speechSynthesis" in window)) return;
    window.speechSynthesis.cancel();
    const utterance = new SpeechSynthesisUtterance(text);
    utterance.lang = locale || ttsLocale || "en-IN";
    utterance.onend = () => setIsSpeaking(false);
    utterance.onerror = () => setIsSpeaking(false);
    setIsSpeaking(true);
    window.speechSynthesis.speak(utterance);
  }

  function stopSpeaking() {
    if (typeof window !== "undefined" && "speechSynthesis" in window) {
      window.speechSynthesis.cancel();
    }
    setIsSpeaking(false);
  }

  async function handleExplainRecipe() {
    if (explaining) return;
    setExplaining(true);
    setExplainError(null);
    try {
      const res = await explainRecipe({
        recipe,
        userIngredients,
        conversationHistory: chatHistory,
        language,
      });
      setExplanation(res.explanation);
      onLanguageDetected(res.detected_language, res.tts_locale);
      speakText(res.explanation, res.tts_locale);
    } catch (err) {
      setExplainError(err instanceof Error ? err.message : "Could not explain recipe.");
    } finally {
      setExplaining(false);
    }
  }

  async function submitQuestion(text: string) {
    const trimmed = text.trim();
    if (!trimmed || asking) return;
    setChatError(null);
    setQuestionInput("");
    setAsking(true);
    const nextUserHistory: ConversationMessage[] = [...chatHistory, { role: "user", text: trimmed }];
    setChatHistory(nextUserHistory);

    try {
      const res = await askRecipeQuestion({
        question: trimmed,
        recipe,
        userIngredients,
        currentStepIndex: 0,
        conversationHistory: chatHistory,
        language,
      });
      setChatHistory((prev) => [...prev, { role: "assistant", text: res.answer }]);
      onLanguageDetected(res.detected_language, res.tts_locale);
      speakText(res.answer, res.tts_locale);
    } catch (err) {
      setChatError(err instanceof Error ? err.message : "Failed to get answer.");
    } finally {
      setAsking(false);
    }
  }

  function handleAskForm(e: FormEvent) {
    e.preventDefault();
    void submitQuestion(questionInput);
  }

  function handleVoiceQuestion() {
    if (!speechSupported) {
      setVoiceNotice("Voice input is not supported in this browser. Please type your question below.");
      return;
    }
    const SpeechCtor = window.SpeechRecognition || window.webkitSpeechRecognition;
    if (!SpeechCtor) return;

    const recognition = new SpeechCtor();
    recognition.lang = ttsLocale || "en-IN";
    recognition.interimResults = false;
    recognition.maxAlternatives = 1;
    setListeningQuestion(true);
    setVoiceNotice("Listening for your question...");

    recognition.onresult = (event) => {
      const transcript = event.results?.[0]?.[0]?.transcript?.trim() ?? "";
      if (transcript) {
        setQuestionInput(transcript);
        setVoiceNotice("Heard your question. Review or tap Ask.");
      }
    };
    recognition.onerror = (event) => {
      setListeningQuestion(false);
      setVoiceNotice(`Voice input error (${event.error}). Please type your question.`);
    };
    recognition.onend = () => {
      setListeningQuestion(false);
    };
    recognition.start();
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
                stopSpeaking();
                onBack();
              }}
              aria-label="Back"
            >
              <ArrowBackIcon />
            </button>
            <h1 className="top-app-bar-title">{recipe.name}</h1>
          </div>
          <button
            type="button"
            className="icon-btn"
            onClick={onToggleSave}
            aria-label={isSaved ? "Remove from saved" : "Save recipe"}
          >
            <span style={{ color: isSaved ? "var(--primary)" : "var(--text)" }}>
              <BookmarkIcon filled={isSaved} />
            </span>
          </button>
        </div>
      </header>

      <main className="main-container">
        <DishIllustration recipe={recipe} height={170} />

        <div style={{ marginTop: 16 }}>
          <span className="pill" style={{ background: "var(--secondary-container)", color: "var(--on-secondary-container)" }}>
            AI Vegetarian
          </span>
          <h2 style={{ margin: "10px 0 6px", fontSize: "1.65rem", lineHeight: 1.2 }}>{recipe.name}</h2>
          <p style={{ margin: "0 0 12px", color: "var(--text-muted)" }}>{recipe.description}</p>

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
            <span className="pill">
              <ServingsIcon /> {recipe.servings} servings
            </span>
          </div>
          {recipe.missing_note && (
            <div className="status-banner amber">{recipe.missing_note}</div>
          )}
        </div>

        <div style={{ display: "flex", flexDirection: "column", gap: 10, marginTop: 18 }}>
          <button
            type="button"
            className="primary-btn"
            onClick={() => {
              stopSpeaking();
              onStartLiveCooking();
            }}
          >
            Start Live Cooking
          </button>

          <div style={{ display: "flex", gap: 10, flexWrap: "wrap" }}>
            <button
              type="button"
              className="tonal-btn"
              style={{ flex: 1, height: 46 }}
              onClick={() => void handleExplainRecipe()}
              disabled={explaining}
            >
              {explaining ? "Explaining..." : "Explain Recipe"}
            </button>
            <button
              type="button"
              className="outlined-btn"
              style={{ flex: 1 }}
              onClick={onToggleSave}
            >
              <BookmarkIcon filled={isSaved} />
              {isSaved ? "Saved" : "Save Recipe"}
            </button>
          </div>

          {isSpeaking && (
            <button type="button" className="outlined-btn" onClick={stopSpeaking}>
              <StopIcon /> Stop Voice Readout
            </button>
          )}
        </div>

        {explainError && <div className="status-banner error">{explainError}</div>}

        {explanation && (
          <div className="surface-card" style={{ marginTop: 14 }}>
            <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 8 }}>
              <h3 style={{ margin: 0, fontSize: "1rem" }}>Recipe Walkthrough</h3>
              {"speechSynthesis" in window && !isSpeaking && (
                <button
                  type="button"
                  className="text-btn"
                  onClick={() => speakText(explanation)}
                >
                  Read Aloud
                </button>
              )}
            </div>
            <p style={{ margin: "8px 0 0", whiteSpace: "pre-line", fontSize: "0.94rem" }}>
              {explanation}
            </p>
          </div>
        )}

        <h3 className="section-title">Ingredients</h3>
        <div className="surface-card">
          {recipe.ingredients.map((ing, idx) => {
            const has = normalizedUser.some(
              (u) => u === ing.name.toLowerCase() || ing.name.toLowerCase().includes(u)
            );
            return (
              <div key={idx} className="ingredient-row">
                <span style={{ display: "flex", alignItems: "center", gap: 6 }}>
                  {has && (
                    <span style={{ color: "var(--primary)", display: "inline-flex" }}>
                      <CheckIcon />
                    </span>
                  )}
                  <span>{ing.name}</span>
                </span>
                <span style={{ color: "var(--text-muted)", fontSize: "0.9rem" }}>{ing.quantity}</span>
              </div>
            );
          })}
          {recipe.optional_ingredients.length > 0 && (
            <div style={{ marginTop: 10, paddingTop: 10, borderTop: "1px solid var(--border)" }}>
              <div style={{ fontSize: "0.82rem", fontWeight: 600, color: "var(--text-muted)", marginBottom: 4 }}>
                Optional (if available)
              </div>
              {recipe.optional_ingredients.map((ing, idx) => (
                <div key={idx} className="ingredient-row">
                  <span>{ing.name}</span>
                  <span style={{ color: "var(--text-muted)", fontSize: "0.9rem" }}>{ing.quantity}</span>
                </div>
              ))}
            </div>
          )}
        </div>

        <h3 className="section-title">Preparation Steps</h3>
        {recipe.steps.map((step, idx) => (
          <div key={idx} className="step-card">
            <div className="step-circle">{idx + 1}</div>
            <div>{step}</div>
          </div>
        ))}

        {recipe.serving_suggestions && (
          <div className="status-banner mint">
            <strong>Serving suggestion:</strong> {recipe.serving_suggestions}
          </div>
        )}

        <h3 className="section-title">Ask Follow-up Questions</h3>
        <div className="surface-card">
          {chatHistory.length > 0 && (
            <div className="chat-list">
              {chatHistory.map((msg, idx) => (
                <div key={idx} className={`chat-msg ${msg.role}`}>
                  {msg.text}
                </div>
              ))}
            </div>
          )}

          {voiceNotice && <div className="status-banner mint" style={{ marginTop: 0, marginBottom: 10 }}>{voiceNotice}</div>}
          {chatError && <div className="status-banner error" style={{ marginTop: 0, marginBottom: 10 }}>{chatError}</div>}

          <form onSubmit={handleAskForm} className="input-row">
            <input
              type="text"
              className="outlined-input"
              placeholder="Ask about substitutions or next step..."
              value={questionInput}
              onChange={(e) => setQuestionInput(e.target.value)}
              disabled={asking}
            />
            <button
              type="button"
              className={`tonal-icon-btn ${listeningQuestion ? "recording" : ""}`}
              onClick={handleVoiceQuestion}
              aria-label="Speak question"
              disabled={asking}
            >
              {listeningQuestion ? <StopIcon /> : <MicIcon />}
            </button>
            <button
              type="submit"
              className="tonal-btn"
              disabled={asking || !questionInput.trim()}
            >
              {asking ? "..." : "Ask"}
            </button>
          </form>
        </div>
      </main>
    </div>
  );
}
