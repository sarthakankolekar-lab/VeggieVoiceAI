import {
  AssistantChatResponse,
  AssistantExplainResponse,
  AssistantUnderstandResponse,
  ConversationMessage,
  HealthResponse,
  RecommendedRecipe,
  RecommendResponse,
} from "../types/recipe";

export const API_BASE_URL = (
  import.meta.env.VITE_API_BASE_URL || "https://veggievoice-api.onrender.com"
).replace(/\/+$/, "");

async function postJson<T>(path: string, body: unknown, timeoutMs = 45000): Promise<T> {
  const controller = new AbortController();
  const timer = window.setTimeout(() => controller.abort(), timeoutMs);

  try {
    const response = await fetch(`${API_BASE_URL}${path}`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Accept: "application/json",
      },
      body: JSON.stringify(body),
      signal: controller.signal,
    });

    const data = await response.json().catch(() => null);
    if (!response.ok) {
      const detail =
        data && typeof data.detail === "string"
          ? data.detail
          : `Request failed (HTTP ${response.status})`;
      throw new Error(detail);
    }
    return data as T;
  } catch (err) {
    if (err instanceof DOMException && err.name === "AbortError") {
      throw new Error("The server took too long to respond (Render may be waking up). Please try again.");
    }
    if (err instanceof Error) {
      throw err;
    }
    throw new Error("Network error while contacting VeggieVoice AI backend.");
  } finally {
    window.clearTimeout(timer);
  }
}

export async function fetchHealth(): Promise<HealthResponse> {
  const response = await fetch(`${API_BASE_URL}/health`, {
    headers: { Accept: "application/json" },
  });
  if (!response.ok) {
    throw new Error(`Health check failed (HTTP ${response.status})`);
  }
  return (await response.json()) as HealthResponse;
}

export async function recommendRecipes(params: {
  ingredients: string[];
  maxCookingTimeMinutes: number;
  language?: string;
}): Promise<RecommendResponse> {
  return postJson<RecommendResponse>("/api/recipes/recommend", {
    ingredients: params.ingredients,
    max_cooking_time_minutes: params.maxCookingTimeMinutes,
    language: params.language ?? null,
  });
}

export async function understandAssistantTurn(params: {
  message: string;
  currentIngredients: string[];
  currentCookingTimeMinutes: number;
  currentPreferences: string[];
  currentExcludedIngredients: string[];
  conversationHistory: ConversationMessage[];
  currentLanguage?: string;
}): Promise<AssistantUnderstandResponse> {
  return postJson<AssistantUnderstandResponse>("/api/assistant/understand", {
    message: params.message,
    current_ingredients: params.currentIngredients,
    current_cooking_time_minutes: params.currentCookingTimeMinutes,
    current_preferences: params.currentPreferences,
    current_excluded_ingredients: params.currentExcludedIngredients,
    conversation_history: params.conversationHistory,
    current_language: params.currentLanguage ?? null,
  });
}

export async function explainRecipe(params: {
  recipe: RecommendedRecipe;
  userIngredients: string[];
  conversationHistory: ConversationMessage[];
  language?: string;
}): Promise<AssistantExplainResponse> {
  return postJson<AssistantExplainResponse>("/api/assistant/explain", {
    recipe: params.recipe,
    user_ingredients: params.userIngredients,
    conversation_history: params.conversationHistory,
    language: params.language ?? null,
  });
}

export async function askRecipeQuestion(params: {
  question: string;
  recipe: RecommendedRecipe;
  userIngredients: string[];
  currentStepIndex: number;
  conversationHistory: ConversationMessage[];
  language?: string;
}): Promise<AssistantChatResponse> {
  return postJson<AssistantChatResponse>("/api/assistant/chat", {
    question: params.question,
    recipe: params.recipe,
    user_ingredients: params.userIngredients,
    current_step_index: params.currentStepIndex,
    conversation_history: params.conversationHistory,
    language: params.language ?? null,
  });
}
