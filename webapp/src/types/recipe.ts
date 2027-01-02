export type Difficulty = "EASY" | "MEDIUM" | "HARD";

export interface RecipeIngredient {
  name: string;
  quantity: string;
}

export interface RecommendedRecipe {
  id: string;
  name: string;
  description: string;
  ingredients: RecipeIngredient[];
  optional_ingredients: RecipeIngredient[];
  steps: string[];
  prep_time_minutes: number;
  cooking_time_minutes: number;
  difficulty: Difficulty;
  servings: number;
  serving_suggestions: string;
  missing_note: string;
  matched_ingredients: string[];
  missing_ingredients: string[];
  image_url?: string | null;
}

export interface RecommendResponse {
  model: string;
  detected_language?: string;
  language_name?: string;
  tts_locale?: string;
  recommendations: RecommendedRecipe[];
}

export interface ConversationMessage {
  role: "user" | "assistant";
  text: string;
}

export interface AssistantUnderstandResponse {
  model: string;
  detected_language: string;
  language_name: string;
  tts_locale: string;
  reply: string;
  ingredients: string[];
  excluded_ingredients: string[];
  preferences: string[];
  cooking_time_minutes: number;
  should_recommend: boolean;
  recommendations: RecommendedRecipe[];
}

export interface AssistantExplainResponse {
  model: string;
  detected_language: string;
  language_name: string;
  tts_locale: string;
  explanation: string;
}

export interface AssistantChatResponse {
  model: string;
  detected_language: string;
  language_name: string;
  tts_locale: string;
  answer: string;
  next_step_index: number | null;
}

export interface HealthResponse {
  status: string;
  stt_provider: string;
  gnani_api_key_configured: boolean;
  gemini_model: string;
  gemini_api_key_configured: boolean;
}
