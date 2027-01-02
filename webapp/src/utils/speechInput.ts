export interface SpeechRecognitionAlternativeLike {
  transcript: string;
}

export interface SpeechRecognitionResultLike {
  0: SpeechRecognitionAlternativeLike;
  isFinal?: boolean;
}

export interface SpeechRecognitionEventLike {
  resultIndex?: number;
  results: ArrayLike<SpeechRecognitionResultLike>;
}

export interface SpeechRecognitionInstance {
  lang: string;
  continuous?: boolean;
  interimResults: boolean;
  maxAlternatives: number;
  onresult: ((event: SpeechRecognitionEventLike) => void) | null;
  onerror: ((event: { error: string }) => void) | null;
  onend: (() => void) | null;
  start: () => void;
  stop: () => void;
  abort?: () => void;
}

declare global {
  interface Window {
    SpeechRecognition?: new () => SpeechRecognitionInstance;
    webkitSpeechRecognition?: new () => SpeechRecognitionInstance;
  }
}

export interface SpeechCaptureController {
  stop: () => void;
}

interface StartSpeechCaptureOptions {
  lang: string;
  silenceTimeoutMs?: number;
  onTranscript: (transcript: string, isFinalUpdate: boolean) => void;
  onError: (errorCode: string) => void;
  onEnd: () => void;
}

/**
 * Starts continuous Web Speech recognition that deduplicates cumulative browser results
 * and waits through brief mid-sentence pauses before auto-stopping after silence.
 */
export function startSpeechCapture({
  lang,
  silenceTimeoutMs = 2400,
  onTranscript,
  onError,
  onEnd,
}: StartSpeechCaptureOptions): SpeechCaptureController | null {
  if (typeof window === "undefined") return null;
  const SpeechCtor = window.SpeechRecognition || window.webkitSpeechRecognition;
  if (!SpeechCtor) return null;

  const recognition = new SpeechCtor();
  recognition.lang = lang;
  recognition.continuous = true;
  recognition.interimResults = true;
  recognition.maxAlternatives = 1;

  let stopped = false;
  let silenceTimer: number | null = null;

  const clearSilenceTimer = () => {
    if (silenceTimer !== null) {
      window.clearTimeout(silenceTimer);
      silenceTimer = null;
    }
  };

  const stop = () => {
    if (stopped) return;
    stopped = true;
    clearSilenceTimer();
    try {
      recognition.stop();
    } catch {
      // Ignore if recognition already ended
    }
  };

  recognition.onresult = (event) => {
    if (stopped) return;
    const parts: string[] = [];
    let allFinal = true;

    for (let i = 0; i < event.results.length; i += 1) {
      const result = event.results[i];
      if (!result?.isFinal) {
        allFinal = false;
      }
      const chunk = result?.[0]?.transcript?.trim();
      if (!chunk) continue;

      const prev = parts[parts.length - 1];
      if (prev) {
        const prevLower = prev.toLowerCase();
        const chunkLower = chunk.toLowerCase();
        if (prevLower === chunkLower) {
          continue;
        }
        if (chunkLower.startsWith(prevLower)) {
          parts[parts.length - 1] = chunk;
          continue;
        }
      }
      parts.push(chunk);
    }

    const combined = parts.join(" ").replace(/\s+/g, " ").trim();
    if (combined) {
      onTranscript(combined, allFinal);
      clearSilenceTimer();
      silenceTimer = window.setTimeout(() => {
        stop();
      }, silenceTimeoutMs);
    }
  };

  recognition.onerror = (event) => {
    clearSilenceTimer();
    stopped = true;
    onError(event.error || "unknown");
  };

  recognition.onend = () => {
    clearSilenceTimer();
    stopped = true;
    onEnd();
  };

  recognition.start();
  return { stop };
}
