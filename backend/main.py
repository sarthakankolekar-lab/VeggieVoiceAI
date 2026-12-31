import json
import logging
import os
from typing import Any, Literal, Optional

import httpx
from dotenv import load_dotenv
from fastapi import FastAPI, File, Form, HTTPException, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field, ValidationError

load_dotenv()

logging.basicConfig(level=logging.INFO)
logger = logging.getLogger("veggievoice.backend")

GNANI_STT_ENDPOINT = "https://api.vachana.ai/stt/v3"
GNANI_MODEL = "prisma-v3.0"
GNANI_DEFAULT_FORMAT = "transcribe"
GNANI_DEFAULT_LANGUAGE_CODE = os.getenv("GNANI_LANGUAGE_CODE", "indic-auto")
GNANI_DEFAULT_PREFERRED_LANGUAGE = os.getenv("GNANI_PREFERRED_LANGUAGE", "").strip()

GEMINI_API_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
DEFAULT_GEMINI_MODEL = "gemini-2.5-flash"

app = FastAPI(
    title="VeggieVoice AI Backend",
    description="FastAPI gateway for Gnani Prisma v3.0 STT and Gemini recipe recommendations.",
    version="1.0.0",
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["*"],
    allow_headers=["*"],
)


class RecipeRecommendRequest(BaseModel):
    ingredients: list[str] = Field(min_length=1)
    max_cooking_time_minutes: int = Field(default=30, ge=5, le=180)


class RecipeIngredientItem(BaseModel):
    name: str = Field(min_length=1)
    quantity: str = Field(min_length=1)


class RecommendedRecipeItem(BaseModel):
    id: str = Field(min_length=1)
    name: str = Field(min_length=1)
    description: str = Field(min_length=1)
    ingredients: list[RecipeIngredientItem] = Field(min_length=1)
    steps: list[str] = Field(min_length=1)
    cooking_time_minutes: int = Field(ge=1, le=180)
    difficulty: Literal["EASY", "MEDIUM", "HARD"]
    servings: int = Field(ge=1, le=20)
    matched_ingredients: list[str] = Field(default_factory=list)
    missing_ingredients: list[str] = Field(default_factory=list)


class GeminiRecommendationPayload(BaseModel):
    recommendations: list[RecommendedRecipeItem] = Field(min_length=1)


def get_gnani_api_key() -> str:
    api_key = os.getenv("GNANI_API_KEY", "").strip()
    if not api_key:
        raise HTTPException(
            status_code=503,
            detail="Speech-to-text service is not configured. Set GNANI_API_KEY in the backend environment.",
        )
    return api_key


def get_gemini_api_key() -> str:
    api_key = os.getenv("GEMINI_API_KEY", "").strip()
    if not api_key:
        raise HTTPException(
            status_code=503,
            detail="Recipe recommendation service is not configured. Set GEMINI_API_KEY in the backend environment.",
        )
    return api_key


def get_gemini_model() -> str:
    return os.getenv("GEMINI_MODEL", DEFAULT_GEMINI_MODEL).strip() or DEFAULT_GEMINI_MODEL


@app.get("/health")
async def health_check() -> dict[str, Any]:
    return {
        "status": "ok",
        "stt_provider": "gnani-prisma-v3.0",
        "gnani_api_key_configured": bool(os.getenv("GNANI_API_KEY", "").strip()),
        "gemini_model": get_gemini_model(),
        "gemini_api_key_configured": bool(os.getenv("GEMINI_API_KEY", "").strip()),
    }


@app.post("/api/stt/transcribe")
async def transcribe_audio(
    audio_file: UploadFile = File(...),
    language_code: Optional[str] = Form(default=None),
    preferred_language: Optional[str] = Form(default=None),
) -> dict[str, Any]:
    """
    Forwards recorded audio to Gnani AI Prisma v3.0 STT endpoint and returns the transcript.
    """
    api_key = get_gnani_api_key()

    audio_bytes = await audio_file.read()
    if not audio_bytes:
        raise HTTPException(status_code=400, detail="Uploaded audio_file is empty.")

    effective_language = (language_code or GNANI_DEFAULT_LANGUAGE_CODE).strip() or "indic-auto"
    effective_preferred = (
        preferred_language.strip()
        if preferred_language and preferred_language.strip()
        else GNANI_DEFAULT_PREFERRED_LANGUAGE
    )

    form_data: dict[str, str] = {
        "model": GNANI_MODEL,
        "format": GNANI_DEFAULT_FORMAT,
        "language_code": effective_language,
    }
    if effective_preferred:
        form_data["preferred_language"] = effective_preferred

    files = {
        "audio_file": (
            audio_file.filename or "recording.wav",
            audio_bytes,
            audio_file.content_type or "audio/wav",
        )
    }
    headers = {
        "X-API-Key-ID": api_key,
    }

    try:
        async with httpx.AsyncClient(timeout=30.0) as client:
            response = await client.post(
                GNANI_STT_ENDPOINT,
                headers=headers,
                data=form_data,
                files=files,
            )
    except httpx.TimeoutException:
        raise HTTPException(status_code=504, detail="Gnani STT request timed out.")
    except httpx.RequestError as exc:
        logger.warning("Network error calling Gnani STT: %s", type(exc).__name__)
        raise HTTPException(status_code=502, detail="Unable to reach Gnani STT service.")

    try:
        payload = response.json()
    except ValueError:
        if response.status_code in (401, 403):
            raise HTTPException(status_code=502, detail="Gnani API authentication failed. Check GNANI_API_KEY.")
        raise HTTPException(
            status_code=502,
            detail=f"Unexpected response from Gnani STT (status {response.status_code}).",
        )

    if response.status_code in (401, 403):
        raise HTTPException(status_code=502, detail="Gnani API authentication failed. Check GNANI_API_KEY.")

    if response.status_code >= 400 or payload.get("success") is False:
        err = payload.get("error") if isinstance(payload, dict) else None
        err_msg = (
            err.get("message")
            if isinstance(err, dict) and err.get("message")
            else "Gnani transcription failed."
        )
        raise HTTPException(status_code=502, detail=err_msg)

    transcript = (payload.get("transcript") or "").strip()
    if not transcript:
        raise HTTPException(status_code=422, detail="No speech detected in the audio.")

    return {
        "transcript": transcript,
        "detected_language_code": payload.get("detected_language_code"),
        "request_id": payload.get("request_id"),
    }


def _strip_code_fences(raw_text: str) -> str:
    cleaned = raw_text.strip()
    if cleaned.startswith("```"):
        lines = cleaned.splitlines()
        if lines and lines[0].startswith("```"):
            lines = lines[1:]
        if lines and lines[-1].strip() == "```":
            lines = lines[:-1]
        cleaned = "\n".join(lines).strip()
    return cleaned


def _deduplicate_recipes(recipes: list[RecommendedRecipeItem]) -> list[RecommendedRecipeItem]:
    seen_ids: set[str] = set()
    seen_names: set[str] = set()
    unique: list[RecommendedRecipeItem] = []
    for item in recipes:
        norm_id = item.id.strip().lower()
        norm_name = item.name.strip().lower()
        if norm_id in seen_ids or norm_name in seen_names:
            continue
        seen_ids.add(norm_id)
        seen_names.add(norm_name)
        unique.append(item)
    return unique


@app.post("/api/recipes/recommend")
async def recommend_recipes_gemini(request: RecipeRecommendRequest) -> dict[str, Any]:
    """
    Uses Google Gemini API to generate structured Indian vegetarian recipe recommendations.
    """
    api_key = get_gemini_api_key()
    model = get_gemini_model()

    cleaned_ingredients = [item.strip() for item in request.ingredients if item.strip()]
    if not cleaned_ingredients:
        raise HTTPException(status_code=400, detail="At least one non-empty ingredient is required.")

    prompt = (
        "You are VeggieVoice AI, an Indian vegetarian cooking assistant.\n"
        f"User's available ingredients: {', '.join(cleaned_ingredients)}\n"
        f"Maximum cooking time: {request.max_cooking_time_minutes} minutes.\n\n"
        "Rules:\n"
        "1. Recommend 3 distinct, authentic Indian VEGETARIAN dishes only (no meat, fish, or eggs).\n"
        "2. Prefer dishes that maximize use of the user's available ingredients.\n"
        f"3. Every recipe's cooking_time_minutes MUST be <= {request.max_cooking_time_minutes}.\n"
        "4. Do NOT claim the user has ingredients they did not list. "
        "Put ingredients the user provided in matched_ingredients, and any additional required ingredients in missing_ingredients.\n"
        "5. Return practical, clear step-by-step cooking instructions.\n"
        "6. Avoid duplicate dishes.\n"
        "7. difficulty must be one of EASY, MEDIUM, or HARD.\n"
        "8. Return valid JSON matching the schema with no markdown or code fences."
    )

    gemini_url = f"{GEMINI_API_BASE_URL}/{model}:generateContent"
    request_body = {
        "contents": [{"parts": [{"text": prompt}]}],
        "generationConfig": {
            "temperature": 0.4,
            "responseMimeType": "application/json",
            "responseSchema": {
                "type": "OBJECT",
                "properties": {
                    "recommendations": {
                        "type": "ARRAY",
                        "items": {
                            "type": "OBJECT",
                            "properties": {
                                "id": {"type": "STRING"},
                                "name": {"type": "STRING"},
                                "description": {"type": "STRING"},
                                "ingredients": {
                                    "type": "ARRAY",
                                    "items": {
                                        "type": "OBJECT",
                                        "properties": {
                                            "name": {"type": "STRING"},
                                            "quantity": {"type": "STRING"},
                                        },
                                        "required": ["name", "quantity"],
                                    },
                                },
                                "steps": {"type": "ARRAY", "items": {"type": "STRING"}},
                                "cooking_time_minutes": {"type": "INTEGER"},
                                "difficulty": {"type": "STRING", "enum": ["EASY", "MEDIUM", "HARD"]},
                                "servings": {"type": "INTEGER"},
                                "matched_ingredients": {"type": "ARRAY", "items": {"type": "STRING"}},
                                "missing_ingredients": {"type": "ARRAY", "items": {"type": "STRING"}},
                            },
                            "required": [
                                "id",
                                "name",
                                "description",
                                "ingredients",
                                "steps",
                                "cooking_time_minutes",
                                "difficulty",
                                "servings",
                                "matched_ingredients",
                                "missing_ingredients",
                            ],
                        },
                    }
                },
                "required": ["recommendations"],
            },
        },
    }

    try:
        async with httpx.AsyncClient(timeout=30.0) as client:
            response = await client.post(
                gemini_url,
                headers={"x-goog-api-key": api_key, "Content-Type": "application/json"},
                json=request_body,
            )
    except httpx.TimeoutException:
        raise HTTPException(status_code=504, detail="Gemini recipe recommendation request timed out.")
    except httpx.RequestError as exc:
        logger.warning("Network error calling Gemini API: %s", type(exc).__name__)
        raise HTTPException(status_code=502, detail="Unable to reach Gemini API.")

    if response.status_code == 429:
        raise HTTPException(status_code=429, detail="Gemini API rate limit exceeded. Please try again shortly.")
    if response.status_code in (401, 403):
        raise HTTPException(status_code=502, detail="Gemini API authentication failed. Check GEMINI_API_KEY.")
    if response.status_code >= 400:
        raise HTTPException(
            status_code=502,
            detail=f"Gemini API request failed (status {response.status_code}).",
        )

    try:
        raw_payload = response.json()
        candidate_text = raw_payload["candidates"][0]["content"]["parts"][0]["text"]
        parsed_json = json.loads(_strip_code_fences(candidate_text))
        validated = GeminiRecommendationPayload.model_validate(parsed_json)
    except (ValueError, KeyError, IndexError, TypeError, ValidationError):
        raise HTTPException(status_code=502, detail="Received an invalid recipe response from Gemini.")

    deduped = _deduplicate_recipes(validated.recommendations)
    if not deduped:
        raise HTTPException(status_code=502, detail="Gemini returned no valid recipe recommendations.")

    return {
        "model": model,
        "recommendations": [item.model_dump() for item in deduped],
    }


class ConversationMessageItem(BaseModel):
    role: Literal["user", "assistant"]
    text: str = Field(min_length=1)


class AssistantUnderstandRequest(BaseModel):
    message: str = Field(min_length=1)
    current_ingredients: list[str] = Field(default_factory=list)
    current_cooking_time_minutes: int = Field(default=30, ge=5, le=180)
    current_preferences: list[str] = Field(default_factory=list)
    current_excluded_ingredients: list[str] = Field(default_factory=list)
    conversation_history: list[ConversationMessageItem] = Field(default_factory=list)


class GeminiUnderstandPayload(BaseModel):
    reply: str = Field(min_length=1)
    ingredients: list[str] = Field(default_factory=list)
    excluded_ingredients: list[str] = Field(default_factory=list)
    preferences: list[str] = Field(default_factory=list)
    cooking_time_minutes: int = Field(default=30, ge=5, le=180)
    should_recommend: bool = True
    recommendations: list[RecommendedRecipeItem] = Field(default_factory=list)


class AssistantExplainRequest(BaseModel):
    recipe: RecommendedRecipeItem
    user_ingredients: list[str] = Field(default_factory=list)
    conversation_history: list[ConversationMessageItem] = Field(default_factory=list)


class GeminiExplainPayload(BaseModel):
    explanation: str = Field(min_length=1)


class AssistantChatRequest(BaseModel):
    question: str = Field(min_length=1)
    recipe: RecommendedRecipeItem
    user_ingredients: list[str] = Field(default_factory=list)
    current_step_index: int = Field(default=0, ge=0)
    conversation_history: list[ConversationMessageItem] = Field(default_factory=list)


class GeminiChatPayload(BaseModel):
    answer: str = Field(min_length=1)
    next_step_index: Optional[int] = Field(default=None, ge=0)


_RECIPE_ITEM_SCHEMA: dict[str, Any] = {
    "type": "OBJECT",
    "properties": {
        "id": {"type": "STRING"},
        "name": {"type": "STRING"},
        "description": {"type": "STRING"},
        "ingredients": {
            "type": "ARRAY",
            "items": {
                "type": "OBJECT",
                "properties": {
                    "name": {"type": "STRING"},
                    "quantity": {"type": "STRING"},
                },
                "required": ["name", "quantity"],
            },
        },
        "steps": {"type": "ARRAY", "items": {"type": "STRING"}},
        "cooking_time_minutes": {"type": "INTEGER"},
        "difficulty": {"type": "STRING", "enum": ["EASY", "MEDIUM", "HARD"]},
        "servings": {"type": "INTEGER"},
        "matched_ingredients": {"type": "ARRAY", "items": {"type": "STRING"}},
        "missing_ingredients": {"type": "ARRAY", "items": {"type": "STRING"}},
    },
    "required": [
        "id",
        "name",
        "description",
        "ingredients",
        "steps",
        "cooking_time_minutes",
        "difficulty",
        "servings",
        "matched_ingredients",
        "missing_ingredients",
    ],
}


def _format_history(history: list[ConversationMessageItem], max_turns: int = 12) -> str:
    trimmed = history[-max_turns:]
    if not trimmed:
        return "None yet."
    return "\n".join(f"{item.role.capitalize()}: {item.text.strip()}" for item in trimmed if item.text.strip())


async def _call_gemini_structured(
    prompt: str,
    response_schema: dict[str, Any],
    temperature: float = 0.4,
    timeout_seconds: float = 40.0,
) -> tuple[str, dict[str, Any]]:
    api_key = get_gemini_api_key()
    model = get_gemini_model()
    gemini_url = f"{GEMINI_API_BASE_URL}/{model}:generateContent"
    request_body = {
        "contents": [{"parts": [{"text": prompt}]}],
        "generationConfig": {
            "temperature": temperature,
            "responseMimeType": "application/json",
            "responseSchema": response_schema,
        },
    }

    try:
        async with httpx.AsyncClient(timeout=timeout_seconds) as client:
            response = await client.post(
                gemini_url,
                headers={"x-goog-api-key": api_key, "Content-Type": "application/json"},
                json=request_body,
            )
    except httpx.TimeoutException:
        raise HTTPException(status_code=504, detail="Gemini assistant request timed out.")
    except httpx.RequestError as exc:
        logger.warning("Network error calling Gemini API: %s", type(exc).__name__)
        raise HTTPException(status_code=502, detail="Unable to reach Gemini API.")

    if response.status_code == 429:
        raise HTTPException(status_code=429, detail="Gemini API rate limit exceeded. Please try again shortly.")
    if response.status_code in (401, 403):
        raise HTTPException(status_code=502, detail="Gemini API authentication failed. Check GEMINI_API_KEY.")
    if response.status_code >= 400:
        raise HTTPException(
            status_code=502,
            detail=f"Gemini API request failed (status {response.status_code}).",
        )

    try:
        raw_payload = response.json()
        candidate_text = raw_payload["candidates"][0]["content"]["parts"][0]["text"]
        parsed_json = json.loads(_strip_code_fences(candidate_text))
    except (ValueError, KeyError, IndexError, TypeError):
        raise HTTPException(status_code=502, detail="Received an invalid assistant response from Gemini.")

    if not isinstance(parsed_json, dict):
        raise HTTPException(status_code=502, detail="Received an invalid assistant payload from Gemini.")
    return model, parsed_json


@app.post("/api/assistant/understand")
async def understand_user_request(request: AssistantUnderstandRequest) -> dict[str, Any]:
    """
    Conversational turn: understands natural speech (ingredients, additions, exclusions,
    preferences, time changes), maintains session state, replies naturally for voice output,
    and recommends 3-5 Indian vegetarian dishes.
    """
    user_message = request.message.strip()
    if not user_message:
        raise HTTPException(status_code=400, detail="Message cannot be empty.")

    prompt = (
        "You are VeggieVoice AI, a friendly, concise voice-first Indian vegetarian cooking assistant.\n"
        "The user speaks naturally. You must understand ingredients, additions, removals, dietary exclusions, "
        "preferences, and cooking time corrections using the current session context and history.\n\n"
        f"Current ingredients: {', '.join(request.current_ingredients) or 'None'}\n"
        f"Current excluded ingredients: {', '.join(request.current_excluded_ingredients) or 'None'}\n"
        f"Current preferences: {', '.join(request.current_preferences) or 'None'}\n"
        f"Current max cooking time: {request.current_cooking_time_minutes} minutes\n\n"
        f"Recent conversation:\n{_format_history(request.conversation_history)}\n\n"
        f"Latest user message: \"{user_message}\"\n\n"
        "Rules:\n"
        "1. Merge newly mentioned available ingredients into `ingredients` (Title Case, singular/clean, no duplicates). "
        "Keep previous ingredients unless the user removes or excludes them.\n"
        "2. If the user says 'without onion', 'no garlic', etc., add that ingredient to `excluded_ingredients` "
        "(removing it from `ingredients` if present) and add a short label like 'Without onion' to `preferences`.\n"
        "3. If the user mentions a new cooking time (e.g., 'in 20 minutes', 'actually only 15 minutes'), "
        "update `cooking_time_minutes` (clamped 5..180). Otherwise keep the current cooking time.\n"
        "4. If there is at least one ingredient in `ingredients`, set `should_recommend` to true and return "
        "3 to 5 distinct, authentic Indian VEGETARIAN dishes (no meat, fish, or eggs) that respect all "
        "`excluded_ingredients`, `preferences`, and `cooking_time_minutes`.\n"
        "5. Do NOT claim the user has ingredients they did not provide. Put provided ones in `matched_ingredients` "
        "and extras needed in `missing_ingredients`. Avoid duplicate dishes.\n"
        "6. Write `reply` as warm, natural spoken English (1 to 3 short sentences, no markdown, no bullet symbols) "
        "that briefly confirms what you understood and names the suggested dishes. Ideal for Text-To-Speech.\n"
        "7. difficulty must be EASY, MEDIUM, or HARD. Return valid JSON matching the schema."
    )

    schema = {
        "type": "OBJECT",
        "properties": {
            "reply": {"type": "STRING"},
            "ingredients": {"type": "ARRAY", "items": {"type": "STRING"}},
            "excluded_ingredients": {"type": "ARRAY", "items": {"type": "STRING"}},
            "preferences": {"type": "ARRAY", "items": {"type": "STRING"}},
            "cooking_time_minutes": {"type": "INTEGER"},
            "should_recommend": {"type": "BOOLEAN"},
            "recommendations": {"type": "ARRAY", "items": _RECIPE_ITEM_SCHEMA},
        },
        "required": [
            "reply",
            "ingredients",
            "excluded_ingredients",
            "preferences",
            "cooking_time_minutes",
            "should_recommend",
            "recommendations",
        ],
    }

    model, parsed_json = await _call_gemini_structured(prompt, schema, temperature=0.4, timeout_seconds=45.0)
    try:
        validated = GeminiUnderstandPayload.model_validate(parsed_json)
    except ValidationError:
        raise HTTPException(status_code=502, detail="Received an invalid understanding response from Gemini.")

    deduped = _deduplicate_recipes(validated.recommendations)
    return {
        "model": model,
        "reply": validated.reply.strip(),
        "ingredients": [item.strip() for item in validated.ingredients if item.strip()],
        "excluded_ingredients": [item.strip() for item in validated.excluded_ingredients if item.strip()],
        "preferences": [item.strip() for item in validated.preferences if item.strip()],
        "cooking_time_minutes": validated.cooking_time_minutes,
        "should_recommend": validated.should_recommend and bool(deduped),
        "recommendations": [item.model_dump() for item in deduped],
    }


@app.post("/api/assistant/explain")
async def explain_recipe(request: AssistantExplainRequest) -> dict[str, Any]:
    """
    Generates a detailed, warm, voice-friendly spoken walkthrough of the selected recipe.
    """
    ingredients_text = "; ".join(
        f"{ing.name} ({ing.quantity})" for ing in request.recipe.ingredients
    )
    steps_text = "\n".join(f"{idx + 1}. {step}" for idx, step in enumerate(request.recipe.steps))

    prompt = (
        "You are VeggieVoice AI, a warm and helpful Indian vegetarian cooking assistant speaking aloud to someone in the kitchen.\n"
        "Give a clear, detailed, easy-to-follow spoken explanation of this recipe so they can cook just by listening.\n\n"
        f"Dish: {request.recipe.name}\n"
        f"Description: {request.recipe.description}\n"
        f"Cooking time: {request.recipe.cooking_time_minutes} minutes\n"
        f"Difficulty: {request.recipe.difficulty}\n"
        f"Servings: {request.recipe.servings}\n"
        f"Ingredients: {ingredients_text}\n"
        f"Steps:\n{steps_text}\n"
        f"User's available ingredients: {', '.join(request.user_ingredients) or 'Not specified'}\n\n"
        "Rules:\n"
        "1. Start warmly (e.g., \"Let's make ...\"), mention cooking time and servings.\n"
        "2. Clearly explain the ingredients and quantities needed.\n"
        "3. Explain preparation and each cooking step in a smooth, conversational order with helpful heat/timing cues.\n"
        "4. Write plain spoken English only — NO markdown, NO asterisks, NO bullet symbols, NO emojis — so Android TextToSpeech reads it naturally.\n"
        "5. End by inviting the user to tap the mic and ask any follow-up questions while cooking.\n"
        "6. Return valid JSON matching the schema."
    )

    schema = {
        "type": "OBJECT",
        "properties": {"explanation": {"type": "STRING"}},
        "required": ["explanation"],
    }

    model, parsed_json = await _call_gemini_structured(prompt, schema, temperature=0.4, timeout_seconds=40.0)
    try:
        validated = GeminiExplainPayload.model_validate(parsed_json)
    except ValidationError:
        raise HTTPException(status_code=502, detail="Received an invalid explanation response from Gemini.")

    return {
        "model": model,
        "explanation": validated.explanation.strip(),
    }


@app.post("/api/assistant/chat")
async def chat_about_recipe(request: AssistantChatRequest) -> dict[str, Any]:
    """
    Answers natural voice follow-up questions about the currently selected recipe,
    remembering recipe details and prior conversation turns.
    """
    question = request.question.strip()
    if not question:
        raise HTTPException(status_code=400, detail="Question cannot be empty.")

    ingredients_text = "; ".join(
        f"{ing.name} ({ing.quantity})" for ing in request.recipe.ingredients
    )
    steps_text = "\n".join(f"Step {idx + 1}: {step}" for idx, step in enumerate(request.recipe.steps))

    prompt = (
        "You are VeggieVoice AI, a hands-free Indian vegetarian cooking assistant answering a cook's live question.\n"
        f"Selected dish: {request.recipe.name}\n"
        f"Description: {request.recipe.description}\n"
        f"Cooking time: {request.recipe.cooking_time_minutes} minutes, Servings: {request.recipe.servings}\n"
        f"Ingredients: {ingredients_text}\n"
        f"Steps:\n{steps_text}\n"
        f"User's available ingredients: {', '.join(request.user_ingredients) or 'Not specified'}\n"
        f"Current step index (0-based): {request.current_step_index}\n\n"
        f"Recent conversation:\n{_format_history(request.conversation_history)}\n\n"
        f"User question: \"{question}\"\n\n"
        "Rules:\n"
        "1. Answer directly, accurately, and concisely (1 to 3 short sentences) using the recipe and conversation context.\n"
        "2. For substitution questions (e.g. without garlic/onion), give practical vegetarian swaps.\n"
        "3. For 'what should I do next?', give the next logical step and set `next_step_index` to that 0-based step index (clamped to valid steps). Otherwise set `next_step_index` to null or keep current.\n"
        "4. Write plain spoken English only — NO markdown, NO asterisks, NO bullet symbols — ideal for TextToSpeech.\n"
        "5. Return valid JSON matching the schema."
    )

    schema = {
        "type": "OBJECT",
        "properties": {
            "answer": {"type": "STRING"},
            "next_step_index": {"type": "INTEGER"},
        },
        "required": ["answer"],
    }

    model, parsed_json = await _call_gemini_structured(prompt, schema, temperature=0.35, timeout_seconds=30.0)
    try:
        validated = GeminiChatPayload.model_validate(parsed_json)
    except ValidationError:
        raise HTTPException(status_code=502, detail="Received an invalid chat response from Gemini.")

    max_step_idx = max(0, len(request.recipe.steps) - 1)
    next_idx = (
        min(max(0, validated.next_step_index), max_step_idx)
        if validated.next_step_index is not None
        else None
    )

    return {
        "model": model,
        "answer": validated.answer.strip(),
        "next_step_index": next_idx,
    }
