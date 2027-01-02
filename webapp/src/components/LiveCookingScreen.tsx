import { FormEvent, useEffect, useRef, useState } from "react";
import { askRecipeQuestion } from "../api/client";
import { ConversationMessage, RecommendedRecipe } from "../types/recipe";
import { SpeechCaptureController, startSpeechCapture } from "../utils/speechInput";
import { ArrowBackIcon, MicIcon, StopIcon } from "./Icons";

interface LiveCookingScreenProps {
  recipe: RecommendedRecipe;
  userIngredients: string[];
  language?: string;
  ttsLocale?: string;
  speechSupported: boolean;
  onLanguageDetected: (lang: string, locale: string) => void;
  onBack: () => void;
  onStopCooking: () => void;
}

function formatTime(totalSeconds: number): string {
  const mins = Math.floor(totalSeconds / 60);
  const secs = totalSeconds % 60;
  return `${String(mins).padStart(2, "0")}:${String(secs).padStart(2, "0")}`;
}

export function LiveCookingScreen({
  recipe,
  userIngredients,
  language,
  ttsLocale,
  speechSupported,
  onLanguageDetected,
  onBack,
  onStopCooking,
}: LiveCookingScreenProps) {
  const [stepIndex, setStepIndex] = useState(0);
  const [timerSeconds, setTimerSeconds] = useState(120);
  const [customMinutes, setCustomMinutes] = useState("2");
  const [customSeconds, setCustomSeconds] = useState("00");
  const [timerRunning, setTimerRunning] = useState(false);
  const [timerFinished, setTimerFinished] = useState(false);

  const [question, setQuestion] = useState("");
  const [history, setHistory] = useState<ConversationMessage[]>([]);
  const [asking, setAsking] = useState(false);
  const [chatError, setChatError] = useState<string | null>(null);
  const [listening, setListening] = useState(false);
  const [voiceNote, setVoiceNote] = useState<string | null>(null);
  const speechControllerRef = useRef<SpeechCaptureController | null>(null);

  const totalSteps = recipe.steps.length;
  const currentStep = recipe.steps[stepIndex] ?? "";
  const progressPercent = totalSteps > 0 ? ((stepIndex + 1) / totalSteps) * 100 : 0;

  function speak(text: string, locale?: string) {
    if (typeof window === "undefined" || !("speechSynthesis" in window)) return;
    window.speechSynthesis.cancel();
    const utterance = new SpeechSynthesisUtterance(text);
    utterance.lang = locale || ttsLocale || "en-IN";
    window.speechSynthesis.speak(utterance);
  }

  function stopVoice() {
    if (typeof window !== "undefined" && "speechSynthesis" in window) {
      window.speechSynthesis.cancel();
    }
  }

  useEffect(() => {
    return () => {
      speechControllerRef.current?.stop();
    };
  }, []);

  useEffect(() => {
    speak(`Step ${stepIndex + 1}. ${currentStep}`);
    return () => stopVoice();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [stepIndex]);

  useEffect(() => {
    if (!timerRunning) return;
    const id = window.setInterval(() => {
      setTimerSeconds((prev) => {
        if (prev <= 1) {
          setTimerRunning(false);
          setTimerFinished(true);
          speak("Timer finished! Check your dish.");
          return 0;
        }
        return prev - 1;
      });
    }, 1000);
    return () => window.clearInterval(id);
  }, [timerRunning]);

  function applyPreset(seconds: number) {
    setTimerRunning(false);
    setTimerFinished(false);
    setTimerSeconds(seconds);
    setCustomMinutes(String(Math.floor(seconds / 60)));
    setCustomSeconds(String(seconds % 60).padStart(2, "0"));
  }

  function applyCustomDuration() {
    const mins = parseInt(customMinutes || "0", 10);
    const secs = parseInt(customSeconds || "0", 10);
    if (Number.isNaN(mins) || Number.isNaN(secs) || mins < 0 || secs < 0) return;
    const total = mins * 60 + secs;
    if (total < 1 || total > 6 * 3600) return;
    setTimerRunning(false);
    setTimerFinished(false);
    setTimerSeconds(total);
    setCustomMinutes(String(Math.floor(total / 60)));
    setCustomSeconds(String(total % 60).padStart(2, "0"));
  }

  async function submitQuestion(text: string) {
    const trimmed = text.trim();
    if (!trimmed || asking) return;
    setChatError(null);
    setQuestion("");
    setAsking(true);
    setHistory((prev) => [...prev, { role: "user", text: trimmed }]);

    try {
      const res = await askRecipeQuestion({
        question: trimmed,
        recipe,
        userIngredients,
        currentStepIndex: stepIndex,
        conversationHistory: history,
        language,
      });
      setHistory((prev) => [...prev, { role: "assistant", text: res.answer }]);
      onLanguageDetected(res.detected_language, res.tts_locale);
      if (res.next_step_index !== null && res.next_step_index !== undefined) {
        setStepIndex(Math.min(Math.max(0, res.next_step_index), totalSteps - 1));
      }
      speak(res.answer, res.tts_locale);
    } catch (err) {
      setChatError(err instanceof Error ? err.message : "Could not get AI response.");
    } finally {
      setAsking(false);
    }
  }

  function handleVoiceAsk() {
    if (!speechSupported) {
      setVoiceNote("Voice input is not supported in this browser. Type your question below.");
      return;
    }
    if (listening && speechControllerRef.current) {
      speechControllerRef.current.stop();
      speechControllerRef.current = null;
      setListening(false);
      return;
    }
    let capturedAny = false;
    const controller = startSpeechCapture({
      lang: ttsLocale || "en-IN",
      onTranscript: (transcript) => {
        capturedAny = true;
        setQuestion(transcript);
        setVoiceNote("Listening... speak naturally or tap mic to stop.");
      },
      onError: () => {
        speechControllerRef.current = null;
        setListening(false);
        setVoiceNote("Voice capture failed. Please type your question.");
      },
      onEnd: () => {
        speechControllerRef.current = null;
        setListening(false);
        if (capturedAny) setVoiceNote(null);
      },
    });
    if (!controller) return;
    speechControllerRef.current = controller;
    setListening(true);
    setVoiceNote("Listening...");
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
                stopVoice();
                onBack();
              }}
              aria-label="Back to Recipe"
            >
              <ArrowBackIcon />
            </button>
            <div>
              <h1 className="top-app-bar-title">Live Cooking</h1>
              <p className="top-app-bar-subtitle">
                {recipe.name} • Step {stepIndex + 1} of {totalSteps}
              </p>
            </div>
          </div>
        </div>
      </header>

      <main className="main-container">
        <div className="progress-track">
          <div className="progress-fill" style={{ width: `${progressPercent}%` }} />
        </div>

        <div className="surface-card">
          <span className="pill easy">
            Step {stepIndex + 1} of {totalSteps}
          </span>
          <p className="live-step-text">{currentStep}</p>

          <div style={{ display: "flex", gap: 8, marginTop: 18, flexWrap: "wrap" }}>
            <button
              type="button"
              className="outlined-btn"
              style={{ flex: 1 }}
              disabled={stepIndex === 0}
              onClick={() => setStepIndex((i) => Math.max(0, i - 1))}
            >
              Previous
            </button>
            <button
              type="button"
              className="tonal-btn"
              style={{ flex: 1, height: 46 }}
              onClick={() => speak(`Step ${stepIndex + 1}. ${currentStep}`)}
            >
              Repeat
            </button>
            <button
              type="button"
              className="primary-btn"
              style={{ flex: 1, height: 46 }}
              disabled={stepIndex >= totalSteps - 1}
              onClick={() => setStepIndex((i) => Math.min(totalSteps - 1, i + 1))}
            >
              Next
            </button>
          </div>
        </div>

        <h3 className="section-title">Step Timer</h3>
        <div className="surface-card">
          <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 12, flexWrap: "wrap" }}>
            <div>
              <div className="timer-readout">{formatTime(timerSeconds)}</div>
              {timerFinished && (
                <div style={{ color: "var(--error)", fontWeight: 700, fontSize: "0.9rem" }}>
                  Time&apos;s up!
                </div>
              )}
            </div>

            <div style={{ display: "flex", alignItems: "center", gap: 6, flexWrap: "wrap" }}>
              <input
                type="number"
                min={0}
                max={360}
                className="timer-input"
                value={customMinutes}
                onChange={(e) => setCustomMinutes(e.target.value)}
                aria-label="Timer minutes"
              />
              <span style={{ fontSize: "0.85rem", fontWeight: 600, color: "var(--text-muted)" }}>m</span>
              <input
                type="number"
                min={0}
                max={59}
                className="timer-input"
                value={customSeconds}
                onChange={(e) => setCustomSeconds(e.target.value)}
                aria-label="Timer seconds"
              />
              <span style={{ fontSize: "0.85rem", fontWeight: 600, color: "var(--text-muted)" }}>s</span>
              <button type="button" className="outlined-btn" style={{ height: 44 }} onClick={applyCustomDuration}>
                Set
              </button>
            </div>
          </div>

          <div className="flow-row" style={{ marginTop: 12 }}>
            {[
              { label: "30s", secs: 30 },
              { label: "1 min", secs: 60 },
              { label: "2 min", secs: 120 },
              { label: "5 min", secs: 300 },
              { label: "10 min", secs: 600 },
            ].map((p) => (
              <button key={p.label} type="button" className="chip" onClick={() => applyPreset(p.secs)}>
                {p.label}
              </button>
            ))}
          </div>

          <div style={{ display: "flex", gap: 10, marginTop: 14 }}>
            <button
              type="button"
              className="primary-btn"
              style={{ flex: 1, height: 44 }}
              disabled={timerSeconds === 0}
              onClick={() => {
                setTimerFinished(false);
                setTimerRunning((r) => !r);
              }}
            >
              {timerRunning ? "Pause Timer" : "Start Timer"}
            </button>
            <button
              type="button"
              className="outlined-btn"
              style={{ flex: 1, height: 44 }}
              onClick={() => applyPreset(120)}
            >
              Reset
            </button>
          </div>
        </div>

        <h3 className="section-title">Ask AI While Cooking</h3>
        <div className="surface-card">
          {history.length > 0 && (
            <div className="chat-list">
              {history.map((m, idx) => (
                <div key={idx} className={`chat-msg ${m.role}`}>
                  {m.text}
                </div>
              ))}
            </div>
          )}

          {voiceNote && <div className="status-banner mint" style={{ marginTop: 0, marginBottom: 10 }}>{voiceNote}</div>}
          {chatError && <div className="status-banner error" style={{ marginTop: 0, marginBottom: 10 }}>{chatError}</div>}

          <form
            onSubmit={(e: FormEvent) => {
              e.preventDefault();
              void submitQuestion(question);
            }}
            className="input-row"
          >
            <input
              type="text"
              className="outlined-input"
              placeholder="Ask a cooking question..."
              value={question}
              onChange={(e) => setQuestion(e.target.value)}
              disabled={asking}
            />
            <button
              type="button"
              className={`tonal-icon-btn ${listening ? "recording" : ""}`}
              onClick={handleVoiceAsk}
              aria-label="Speak cooking question"
              disabled={asking}
            >
              {listening ? <StopIcon /> : <MicIcon />}
            </button>
            <button type="submit" className="tonal-btn" disabled={asking || !question.trim()}>
              {asking ? "..." : "Ask"}
            </button>
          </form>
        </div>

        <button
          type="button"
          className="outlined-btn"
          style={{ width: "100%", marginTop: 18, color: "var(--error)", borderColor: "var(--error-container)" }}
          onClick={() => {
            stopVoice();
            setTimerRunning(false);
            onStopCooking();
          }}
        >
          Stop Cooking
        </button>
      </main>
    </div>
  );
}
