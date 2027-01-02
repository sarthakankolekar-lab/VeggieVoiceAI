import asyncio
import json
import logging
import os
import re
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
    language: Optional[str] = Field(default=None)
    stt_language_code: Optional[str] = Field(default=None)


class RecipeIngredientItem(BaseModel):
    name: str = Field(min_length=1)
    quantity: str = Field(min_length=1)


class RecommendedRecipeItem(BaseModel):
    id: str = Field(min_length=1)
    name: str = Field(min_length=1)
    description: str = Field(min_length=1)
    ingredients: list[RecipeIngredientItem] = Field(min_length=1)
    optional_ingredients: list[RecipeIngredientItem] = Field(default_factory=list)
    steps: list[str] = Field(min_length=1)
    prep_time_minutes: int = Field(default=0, ge=0, le=120)
    cooking_time_minutes: int = Field(ge=1, le=180)
    difficulty: Literal["EASY", "MEDIUM", "HARD"]
    servings: int = Field(ge=1, le=20)
    serving_suggestions: str = Field(default="")
    missing_note: str = Field(default="")
    matched_ingredients: list[str] = Field(default_factory=list)
    missing_ingredients: list[str] = Field(default_factory=list)
    image_url: Optional[str] = Field(default=None)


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


_NON_VEG_TERMS = (
    "chicken",
    "mutton",
    "beef",
    "pork",
    "fish",
    "prawn",
    "shrimp",
    "egg",
    "lamb",
    "duck",
    "turkey",
    "goat",
    "goose",
    "bacon",
    "ham",
    "sausage",
    "pepperoni",
    "tuna",
    "salmon",
    "crab",
    "lobster",
    "squid",
    "meat",
    "keema",
    "gelatin",
)

_INGREDIENT_ALIASES = {
    "aloo": "potato",
    "tamatar": "tomato",
    "pyaz": "onion",
    "pyaaz": "onion",
    "mirch": "chilli",
    "chili": "chilli",
    "chilies": "chilli",
    "chillies": "chilli",
    "chilli powder": "chilli powder",
    "red chilli powder": "chilli powder",
    "red chili powder": "chilli powder",
    "lal mirch": "chilli powder",
    "lal mirch powder": "chilli powder",
    "jeera": "cumin",
    "cumin seeds": "cumin",
    "haldi": "turmeric",
    "turmeric powder": "turmeric",
    "adrak": "ginger",
    "lahsun": "garlic",
    "dhaniya": "coriander",
    "cilantro": "coriander",
    "coriander leaves": "coriander",
    "palak": "spinach",
    "gobi": "cauliflower",
    "gobhi": "cauliflower",
    "bhindi": "okra",
    "ladyfinger": "okra",
    "lady finger": "okra",
    "bell pepper": "capsicum",
    "bell peppers": "capsicum",
    "shimla mirch": "capsicum",
    "matar": "green peas",
    "peas": "green peas",
    "dahi": "curd",
    "yogurt": "curd",
    "namak": "salt",
    "paani": "water",
    "pani": "water",
    "cooking oil": "oil",
    "vegetable oil": "oil",
    "mustard oil": "oil",
    "sooji": "rava",
    "suji": "rava",
    "semolina": "rava",
    "atta": "wheat flour",
    "whole wheat flour": "wheat flour",
    "gehun ka atta": "wheat flour",
    "maida": "all purpose flour",
    "besan": "gram flour",
    "chawal": "rice",
    "basmati rice": "rice",
    "poha": "flattened rice",
    "gajar": "carrot",
    "baingan": "brinjal",
    "eggplant": "brinjal",
    "chole": "chickpeas",
    "chana": "chickpeas",
    "rajma": "kidney beans",
    "pav": "bread roll",
    "pav buns": "bread roll",
    "maggi": "noodles",
    "maggi noodles": "noodles",
    # Hindi (Devanagari)
    "आलू": "potato",
    "आलु": "potato",
    "टमाटर": "tomato",
    "प्याज": "onion",
    "प्याज़": "onion",
    "कांदा": "onion",
    "हरी मिर्च": "green chilli",
    "मिर्च": "chilli",
    "लाल मिर्च": "chilli powder",
    "मिर्च पाउडर": "chilli powder",
    "लाल मिर्च पाउडर": "chilli powder",
    "नमक": "salt",
    "पानी": "water",
    "तेल": "oil",
    "हल्दी": "turmeric",
    "जीरा": "cumin",
    "अदरक": "ginger",
    "लहसुन": "garlic",
    "धनिया": "coriander",
    "शिमला मिर्च": "capsicum",
    "मटर": "green peas",
    "पनीर": "paneer",
    "गोभी": "cauliflower",
    "भिंडी": "okra",
    "पालक": "spinach",
    "दही": "curd",
    # Marathi (Devanagari)
    "बटाटा": "potato",
    "बटाटे": "potato",
    "टोमॅटो": "tomato",
    "मिरची": "chilli",
    "मिरची पावडर": "chilli powder",
    "तिखट": "chilli powder",
    "लाल तिखट": "chilli powder",
    "मीठ": "salt",
    "पाणी": "water",
    "हळद": "turmeric",
    "जिरे": "cumin",
    "आले": "ginger",
    "लसूण": "garlic",
    "कोथिंबीर": "coriander",
    "ढोबळी मिरची": "capsicum",
    "वाटाणे": "green peas",
    "वाटाणा": "green peas",
    "भेंडी": "okra",
    "फ्लॉवर": "cauliflower",
}

SUPPORTED_LANGUAGES: dict[str, tuple[str, str]] = {
    "en": ("English", "en-IN"),
    "hi": ("Hindi", "hi-IN"),
    "mr": ("Marathi", "mr-IN"),
    "gu": ("Gujarati", "gu-IN"),
    "bn": ("Bengali", "bn-IN"),
    "ta": ("Tamil", "ta-IN"),
    "te": ("Telugu", "te-IN"),
    "kn": ("Kannada", "kn-IN"),
    "ml": ("Malayalam", "ml-IN"),
    "pa": ("Punjabi", "pa-IN"),
    "hinglish": ("Hinglish", "hi-IN"),
}

_SCRIPT_RANGES: list[tuple[str, re.Pattern[str]]] = [
    ("gu", re.compile(r"[\u0A80-\u0AFF]")),
    ("bn", re.compile(r"[\u0980-\u09FF]")),
    ("pa", re.compile(r"[\u0A00-\u0A7F]")),
    ("ta", re.compile(r"[\u0B80-\u0BFF]")),
    ("te", re.compile(r"[\u0C00-\u0C7F]")),
    ("kn", re.compile(r"[\u0C80-\u0CFF]")),
    ("ml", re.compile(r"[\u0D00-\u0D7F]")),
]
_DEVANAGARI_RE = re.compile(r"[\u0900-\u097F]")

_MARATHI_DEVANAGARI_WORDS = {
    "माझ्याकडे", "आहे", "आहेत", "मला", "बनवा", "बनवू", "करा", "सांगा", "कसे", "किती",
    "मध्ये", "आणि", "बटाटा", "बटाटे", "कांदा", "भाजी", "लसूण", "मीठ", "मिरची", "हळद",
    "तुम्ही", "पाणी", "शिजवा", "शकता", "लागतील", "घाला", "वापरा", "बिना", "शिवाय", "किंवा",
    "काय", "पुढे", "करू", "कोथिंबीर", "तिखट", "घेऊ",
}

_HINDI_DEVANAGARI_WORDS = {
    "मेरे", "पास", "है", "हैं", "मुझे", "बनाएं", "बनाओ", "बनाने", "सकता", "सकते",
    "बताओ", "बताइए", "कैसे", "कितना", "कितने", "और", "आलू", "प्याज", "प्याज़", "टमाटर",
    "सब्ज़ी", "सब्जी", "आप", "थोड़ा", "डालें", "डालना", "चाहिए", "बिना", "नहीं", "आगे",
    "क्या", "करें", "मिनट", "लगेंगे", "धनिया", "नमक", "लहसुन", "अदरक",
}

_ROMAN_HINGLISH_MARKERS = {
    "mere", "paas", "pas", "hai", "hain", "aur", "aloo", "tamatar", "pyaz", "pyaaz",
    "kya", "banao", "bana", "banane", "banaye", "batao", "bataiye", "kaise", "kitna",
    "kitne", "bina", "nahi", "mujhe", "chahiye", "sabzi", "sabji", "karna", "karo",
    "karen", "daal", "mirch", "namak", "tel", "paani", "pani", "lehsun", "lahsun",
    "adrak", "aage", "thoda", "lagbhag", "banate", "mein", "liye", "wala", "aap",
    "sakte", "hoon", "hu", "wala", "wali",
}

_ROMAN_MARATHI_MARKERS = {
    "majhyakade", "majhya", "mazya", "aahe", "ahe", "aahet", "mala", "batata", "kanda",
    "bhaji", "kase", "kiti", "banva", "banvu", "banvaychi", "sanga", "aani", "lasun",
    "mith", "mirchi", "halad", "tumhi", "shijva", "shakta", "lagtil", "ghala",
}

_CLEAR_ENGLISH_MARKERS = {
    "i", "have", "suggest", "something", "what", "can", "cook", "make", "how", "much",
    "should", "add", "without", "next", "recipe", "explain", "minutes", "minute",
    "only", "actually", "please", "dish", "dishes", "skip", "garlic", "onion", "oil",
    "potato", "potatoes", "tomato", "tomatoes", "water", "salt", "pepper", "need",
    "want", "give", "me", "the", "with", "in", "my", "also", "is", "are", "for",
}


def _normalize_lang_code(raw: Optional[str]) -> Optional[str]:
    if not raw:
        return None
    cleaned = raw.strip().lower().replace("_", "-")
    if not cleaned:
        return None
    if cleaned == "hinglish":
        return "hinglish"
    base = cleaned.split("-")[0]
    if base in SUPPORTED_LANGUAGES:
        return base
    return None


def _language_info(code: Optional[str]) -> tuple[str, str, str]:
    norm = _normalize_lang_code(code) or "en"
    name, locale = SUPPORTED_LANGUAGES[norm]
    return norm, name, locale


def _detect_language(
    text: str,
    stt_language_code: Optional[str] = None,
    fallback_language: Optional[str] = None,
) -> tuple[str, str, str]:
    """
    Automatically detects user language from text script/keywords, Gnani STT hint,
    and prior conversation language. Returns (code, display_name, bcp47_tts_locale).
    """
    cleaned = (text or "").strip()
    stt_code = _normalize_lang_code(stt_language_code)
    fallback_code = _normalize_lang_code(fallback_language) or "en"

    if not cleaned:
        return _language_info(stt_code or fallback_code)

    # 1. Non-Devanagari Indian scripts are unambiguous.
    for code, pattern in _SCRIPT_RANGES:
        if pattern.search(cleaned):
            return _language_info(code)

    # 2. Devanagari: disambiguate Marathi vs Hindi using vocabulary + ळ/ऱ + STT hint.
    if _DEVANAGARI_RE.search(cleaned):
        tokens = set(re.findall(r"[\u0900-\u097F]+", cleaned))
        mr_score = len(tokens & _MARATHI_DEVANAGARI_WORDS)
        hi_score = len(tokens & _HINDI_DEVANAGARI_WORDS)
        if "ळ" in cleaned or "ऱ" in cleaned:
            mr_score += 2
        if mr_score > hi_score:
            return _language_info("mr")
        if hi_score > mr_score:
            return _language_info("hi")
        if stt_code in ("mr", "hi"):
            return _language_info(stt_code)
        if fallback_code in ("mr", "hi"):
            return _language_info(fallback_code)
        return _language_info("hi")

    # 3. Latin script: distinguish Romanized Marathi, Hinglish, and English.
    lower = cleaned.lower()
    latin_words = re.findall(r"[a-z']+", lower)
    word_set = set(latin_words)

    mr_roman_score = len(word_set & _ROMAN_MARATHI_MARKERS)
    hinglish_score = len(word_set & _ROMAN_HINGLISH_MARKERS)
    english_score = len(word_set & _CLEAR_ENGLISH_MARKERS)

    if mr_roman_score >= 2 or (mr_roman_score >= 1 and "aahe" in word_set or "majhyakade" in word_set):
        return _language_info("mr")

    strong_hinglish_phrase = any(
        phrase in lower
        for phrase in ("mere paas", "mere pas", "kya bana", "kya banau", "aage kya", "kitna tel", "kitna paani", "bina pya", "bina lehsun")
    )
    if hinglish_score >= 2 or strong_hinglish_phrase:
        return _language_info("hinglish")

    # If the user speaks clear English (even if prior conversation was Hindi/Marathi), switch to English.
    if english_score >= 2 and hinglish_score == 0 and mr_roman_score == 0:
        return _language_info("en")

    # 4. Short/ambiguous utterance: respect STT hint, then current conversation language.
    if stt_code and stt_code != "en":
        return _language_info(stt_code)
    if stt_code == "en" and english_score >= 1:
        return _language_info("en")
    return _language_info(fallback_code)


def _language_instruction_block(lang_code: str, lang_name: str) -> str:
    if lang_code == "hinglish":
        return (
            "LANGUAGE REQUIREMENT (CRITICAL):\n"
            "- The user is speaking Hinglish (Hindi written in Roman script mixed with English).\n"
            "- Respond in warm, natural conversational HINGLISH (Roman script only — e.g., "
            "'Aap Aloo Tamatar ki sabzi bana sakte hain. Ise banane mein lagbhag 20 minute lagenge.').\n"
            "- Use Hinglish for dish names, descriptions, ingredient quantities, cooking steps, "
            "serving suggestions, missing notes, spoken replies, explanations, and follow-up answers.\n"
            "- Keep JSON keys, `id`, and `difficulty` (`EASY`, `MEDIUM`, `HARD`) in English/ASCII."
        )
    if lang_code == "en":
        return (
            "LANGUAGE REQUIREMENT (CRITICAL):\n"
            "- Respond entirely in clear, warm, natural English suitable for Indian home cooking.\n"
            "- Keep JSON keys, `id`, and `difficulty` (`EASY`, `MEDIUM`, `HARD`) in English."
        )
    return (
        "LANGUAGE REQUIREMENT (CRITICAL):\n"
        f"- The user is speaking {lang_name}.\n"
        f"- Respond ENTIRELY in natural, conversational {lang_name} using native {lang_name} script "
        f"(recipe names, descriptions, ingredient names and quantities, cooking instructions, "
        f"serving suggestions, missing notes, spoken replies, explanations, and follow-up answers).\n"
        f"- Do NOT randomly switch to English.\n"
        "- Keep JSON keys, `id` (ASCII snake_case), and `difficulty` (`EASY`, `MEDIUM`, `HARD`) in English/ASCII."
    )

_UNREALISTIC_NAME_PATTERNS = (
    re.compile(r"^\s*(?:recipe|dish|meal|item|untitled|test|sample)\s*\d*\s*$", re.IGNORECASE),
    re.compile(r"\b(?:fusion|surprise|mystery|experimental|random)\b", re.IGNORECASE),
)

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
        "optional_ingredients": {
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
        "prep_time_minutes": {"type": "INTEGER"},
        "cooking_time_minutes": {"type": "INTEGER"},
        "difficulty": {"type": "STRING", "enum": ["EASY", "MEDIUM", "HARD"]},
        "servings": {"type": "INTEGER"},
        "serving_suggestions": {"type": "STRING"},
        "missing_note": {"type": "STRING"},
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


def _normalize_ingredient_token(raw: str) -> str:
    # Strip parenthetical notes like "(optional, only if available)" before comparing.
    without_parens = re.sub(r"\([^)]*\)", " ", raw)
    # Preserve letters/numbers across Latin AND Indic Unicode scripts.
    cleaned = re.sub(r"[^\w\s\u0900-\u0DFF]", " ", without_parens.lower())
    cleaned = re.sub(r"\s+", " ", cleaned).strip()
    if not cleaned:
        return ""
    if cleaned in _INGREDIENT_ALIASES:
        return _INGREDIENT_ALIASES[cleaned]

    if cleaned.isascii():
        if cleaned.endswith("oes") and len(cleaned) > 4:
            singular = cleaned[:-2]
        elif cleaned.endswith("ies") and len(cleaned) > 4:
            singular = cleaned[:-3] + "y"
        elif cleaned.endswith("s") and not cleaned.endswith("ss") and len(cleaned) > 3:
            singular = cleaned[:-1]
        else:
            singular = cleaned
        return _INGREDIENT_ALIASES.get(singular, singular)

    return _INGREDIENT_ALIASES.get(cleaned, cleaned)


def _is_water_ingredient(norm_name: str) -> bool:
    return norm_name == "water" or norm_name.startswith("warm water") or norm_name.startswith("hot water")


def _matches_any_normalized(target_norm: str, candidate_norms: set[str]) -> bool:
    if not target_norm:
        return False
    if target_norm in candidate_norms:
        return True
    target_tokens = set(target_norm.split())
    for cand in candidate_norms:
        if not cand:
            continue
        cand_tokens = set(cand.split())
        # Prevent "coriander" from falsely matching "coriander powder" and vice versa.
        if ("powder" in target_tokens) != ("powder" in cand_tokens):
            continue
        if ("oil" in target_tokens) and ("oil" not in cand_tokens):
            continue
        if cand_tokens.issubset(target_tokens) or target_tokens.issubset(cand_tokens):
            return True
    return False


def _is_already_marked_optional(ing: RecipeIngredientItem) -> bool:
    combined = f"{ing.name} {ing.quantity}".lower()
    return any(
        token in combined
        for token in ("optional", "if available", "वैकल्पिक", "उपलब्ध हो तो", "ऐच्छिक", "उपलब्ध असल्यास")
    )


def _contains_non_veg_term(text: str) -> bool:
    lower = text.lower()
    for term in _NON_VEG_TERMS:
        pattern = re.compile(rf"\b{re.escape(term)}s?\b")
        for match in pattern.finditer(lower):
            prefix = lower[max(0, match.start() - 18):match.start()]
            # Ignore explicit vegetarian disclaimers like "no meat", "without egg", "meat-free".
            if re.search(r"\b(?:no|without|free|avoid|not)\s*$", prefix):
                continue
            return True
    return False


def _is_unrealistic_dish_name(name: str) -> bool:
    cleaned = name.strip()
    if len(cleaned) < 2 or len(cleaned) > 80:
        return True
    return any(pattern.search(cleaned) for pattern in _UNREALISTIC_NAME_PATTERNS)


def _format_optional_quantity(quantity: str, lang_code: str = "en") -> str:
    cleaned = quantity.strip()
    lower = cleaned.lower()
    if any(tok in lower for tok in ("optional", "if available", "वैकल्पिक", "ऐच्छिक")):
        return cleaned
    suffix = {
        "hi": "(वैकल्पिक, उपलब्ध हो तो)",
        "mr": "(ऐच्छिक, उपलब्ध असल्यास)",
        "hinglish": "(optional, agar available ho)",
    }.get(lang_code, "(optional, only if available)")
    if not cleaned:
        return suffix.strip("()")
    return f"{cleaned} {suffix}"


def _default_missing_note(missing_names: list[str], lang_code: str = "en") -> str:
    joined_missing = ", ".join(missing_names[:4])
    if lang_code == "hi":
        return f"{joined_missing} उपलब्ध सूची में नहीं है, इसलिए इसे वैकल्पिक रखा गया है। आप इसके बिना भी यह सब्ज़ी बना सकते हैं।"
    if lang_code == "mr":
        return f"{joined_missing} उपलब्ध यादीत नाही, म्हणून ते ऐच्छिक ठेवले आहे. तुम्ही त्याशिवायही ही भाजी बनवू शकता."
    if lang_code == "hinglish":
        return f"{joined_missing} aapki list mein nahi hai, isliye ise optional rakha gaya hai. Aap iske bina bhi bana sakte hain."
    if len(missing_names) == 1:
        return (
            f"{joined_missing} was not listed as available, so it is marked optional. "
            "You can still cook this dish without it."
        )
    return (
        f"{joined_missing} were not listed as available, so they are marked optional. "
        "You can still cook this dish without them."
    )


def _default_serving_suggestion(lang_code: str = "en") -> str:
    return {
        "hi": "गरमा-गरम रोटी, चपाती, पराठे या सादे चावल के साथ परोसें।",
        "mr": "गरमागरम पोळी, भाकरी, पराठा किंवा भातासोबत सर्व्ह करा.",
        "hinglish": "Garma-garam roti, chapati, paratha ya chawal ke saath serve karein.",
    }.get(lang_code, "Serve hot with roti, chapati, paratha, or steamed rice.")


def _sanitize_and_validate_recipes(
    recipes: list[RecommendedRecipeItem],
    provided_ingredients: list[str],
    max_time_minutes: int,
    excluded_ingredients: Optional[list[str]] = None,
    lang_code: str = "en",
    require_ingredient_match: bool = True,
    mark_unprovided_as_optional: bool = True,
) -> list[RecommendedRecipeItem]:
    """
    Deterministically enforces:
    - authentic vegetarian dishes with realistic names and clear steps
    - strict max cooking time limit
    - excluded ingredients respected
    - NEVER claims unprovided pantry staples (oil, turmeric, cumin, ginger, garlic, etc.)
      are available; moves/marks unprovided extras as optional and lists them in missing_ingredients
      when recommending from user-provided ingredients.
    """
    provided_norms = {
        norm
        for item in provided_ingredients
        if (norm := _normalize_ingredient_token(item))
    }
    excluded_norms = {
        norm
        for item in (excluded_ingredients or [])
        if (norm := _normalize_ingredient_token(item))
    }

    deduped = _deduplicate_recipes(recipes)
    validated: list[RecommendedRecipeItem] = []

    for recipe in deduped:
        if _is_unrealistic_dish_name(recipe.name):
            continue

        combined_text = " ".join([
            recipe.name,
            recipe.description,
            " ".join(ing.name for ing in recipe.ingredients),
            " ".join(recipe.steps),
        ])
        if _contains_non_veg_term(combined_text):
            continue

        if recipe.cooking_time_minutes > max_time_minutes:
            continue

        cleaned_steps = [step.strip() for step in recipe.steps if step.strip()]
        if len(cleaned_steps) < 2:
            continue

        # Ensure prep + cook is coherent when prep time is provided.
        prep_time = max(0, recipe.prep_time_minutes)
        if prep_time + recipe.cooking_time_minutes > max_time_minutes:
            prep_time = max(0, max_time_minutes - recipe.cooking_time_minutes)

        # Reject if an excluded ingredient is listed as a mandatory ingredient.
        violates_exclusion = any(
            not _is_already_marked_optional(ing)
            and _matches_any_normalized(_normalize_ingredient_token(ing.name), excluded_norms)
            for ing in recipe.ingredients
        )
        if violates_exclusion:
            continue

        sanitized_ingredients: list[RecipeIngredientItem] = []
        optional_items: list[RecipeIngredientItem] = []
        optional_seen_norms: set[str] = set()
        matched_names: list[str] = []
        missing_names: list[str] = []
        matched_seen: set[str] = set()
        missing_seen: set[str] = set()

        should_mark_unprovided_optional = mark_unprovided_as_optional and (
            require_ingredient_match
            or any(
                _matches_any_normalized(_normalize_ingredient_token(ing.name), provided_norms)
                for ing in recipe.ingredients
            )
        )

        for ing in recipe.ingredients:
            ing_name = re.sub(r"\s*\(optional[^)]*\)", "", ing.name, flags=re.IGNORECASE).strip()
            ing_qty = ing.quantity.strip()
            if not ing_name:
                continue
            ing_norm = _normalize_ingredient_token(ing_name)

            # Skip excluded ingredients cleanly if Gemini marked them optional.
            if excluded_norms and _matches_any_normalized(ing_norm, excluded_norms):
                continue

            if _is_water_ingredient(ing_norm):
                sanitized_ingredients.append(RecipeIngredientItem(name=ing_name, quantity=ing_qty or "as required"))
                continue

            is_provided = _matches_any_normalized(ing_norm, provided_norms)
            if is_provided and not _is_already_marked_optional(ing):
                sanitized_ingredients.append(RecipeIngredientItem(name=ing_name, quantity=ing_qty))
                if ing_norm not in matched_seen:
                    matched_seen.add(ing_norm)
                    matched_names.append(ing_name)
            elif not should_mark_unprovided_optional and not _is_already_marked_optional(ing):
                # For direct dish requests where the user hasn't listed matching ingredients yet,
                # preserve standard recipe ingredients cleanly instead of marking everything optional.
                sanitized_ingredients.append(RecipeIngredientItem(name=ing_name, quantity=ing_qty))
            else:
                opt_qty = _format_optional_quantity(ing_qty, lang_code)
                opt_item = RecipeIngredientItem(name=ing_name, quantity=opt_qty)
                sanitized_ingredients.append(opt_item)
                if ing_norm not in optional_seen_norms:
                    optional_seen_norms.add(ing_norm)
                    optional_items.append(opt_item)
                if not is_provided and ing_norm not in missing_seen:
                    missing_seen.add(ing_norm)
                    missing_names.append(ing_name)

        # Preserve explicit optional_ingredients returned by Gemini (excluding forbidden/non-veg items).
        for opt in recipe.optional_ingredients:
            opt_name = re.sub(r"\s*\((?:optional|वैकल्पिक|ऐच्छिक)[^)]*\)", "", opt.name, flags=re.IGNORECASE).strip()
            if not opt_name:
                continue
            opt_norm = _normalize_ingredient_token(opt_name)
            if excluded_norms and _matches_any_normalized(opt_norm, excluded_norms):
                continue
            if _is_water_ingredient(opt_norm):
                continue
            if opt_norm not in optional_seen_norms:
                optional_seen_norms.add(opt_norm)
                optional_items.append(
                    RecipeIngredientItem(name=opt_name, quantity=_format_optional_quantity(opt.quantity, lang_code))
                )
            if not _matches_any_normalized(opt_norm, provided_norms) and opt_norm not in missing_seen:
                missing_seen.add(opt_norm)
                missing_names.append(opt_name)

        # Drop dishes that don't actually use any ingredient the user provided
        # (unless this is a direct dish request like "how to make aloo paratha").
        if require_ingredient_match and provided_norms and not matched_names:
            continue

        if not sanitized_ingredients:
            continue

        missing_note = recipe.missing_note.strip()
        if missing_names and not missing_note:
            missing_note = _default_missing_note(missing_names, lang_code)

        serving_suggestions = recipe.serving_suggestions.strip() or _default_serving_suggestion(lang_code)

        validated.append(
            recipe.model_copy(
                update={
                    "name": recipe.name.strip(),
                    "description": recipe.description.strip(),
                    "ingredients": sanitized_ingredients,
                    "optional_ingredients": optional_items,
                    "steps": cleaned_steps,
                    "prep_time_minutes": prep_time,
                    "serving_suggestions": serving_suggestions,
                    "missing_note": missing_note,
                    "matched_ingredients": matched_names,
                    "missing_ingredients": missing_names,
                }
            )
        )

    return validated


def _ingredient_accuracy_rules_block(max_time_minutes: int) -> str:
    return (
        "CRITICAL INGREDIENT & AUTHENTICITY RULES:\n"
        "1. ONLY treat the user's explicitly listed ingredients (plus plain household water) as available.\n"
        "2. NEVER assume oil, ghee, butter, turmeric, cumin, coriander powder, garam masala, ginger, garlic, "
        "green chilli, curry leaves, mustard seeds, hing, or any spice/herb is available unless the user listed it.\n"
        "3. Do NOT invent mandatory unprovided ingredients. If a dish is even better with an extra ingredient "
        "(such as Oil), include its quantity with '(optional, only if available)' and also place it in "
        "`optional_ingredients` and `missing_ingredients` — NEVER in `matched_ingredients`.\n"
        "4. Put ONLY ingredients actually provided by the user in `matched_ingredients`.\n"
        "5. Recommend ONLY authentic, recognizable, everyday Indian VEGETARIAN dishes "
        "(e.g., Aloo Tamatar Masala, Aloo Pyaz Fry, Aloo Matar, Dal Tadka, Jeera Aloo, Poha, Upma, Paneer Bhurji). "
        "NEVER invent strange or made-up dish names, and NEVER include meat, fish, poultry, or eggs.\n"
        "6. Use realistic Indian home-cooking techniques (e.g., chopping, sautéing if oil is available, simmering with water, "
        "mashing a few potato pieces to thicken gravy). Cooking steps must say 'if available' whenever referring to optional oil or spices.\n"
        f"7. STRICT TIME LIMIT: Every recipe MUST have `cooking_time_minutes` <= {max_time_minutes} and "
        f"`prep_time_minutes` + `cooking_time_minutes` <= {max_time_minutes}. Never suggest dishes exceeding the limit.\n"
        "8. Include clear `prep_time_minutes`, `cooking_time_minutes`, `difficulty` (EASY, MEDIUM, or HARD), "
        "short `description`, realistic quantities for every ingredient, clear numbered-order `steps` (plain strings without leading numbers), "
        "`serving_suggestions`, `optional_ingredients`, and `missing_note` (explaining briefly if an important ingredient is missing, or empty string if none).\n"
        "9. Avoid duplicate dishes. Return valid JSON matching the schema with no markdown or code fences."
    )


_WIKIPEDIA_API_URL = "https://en.wikipedia.org/w/api.php"
_COMMONS_API_URL = "https://commons.wikimedia.org/w/api.php"
_WIKIMEDIA_HEADERS = {
    "User-Agent": "VeggieVoiceAI/1.0 (https://github.com/sarthakankolekar-lab/VeggieVoiceAI)",
}
_WIKIPEDIA_IMAGE_CACHE: dict[str, Optional[str]] = {}


def _clean_dish_query(raw_name: str) -> str:
    without_parens = re.sub(r"\([^)]*\)", " ", raw_name or "")
    return re.sub(r"\s+", " ", without_parens).strip()


def _is_valid_veg_dish_image(title: str, source_url: str) -> bool:
    if not source_url:
        return False
    lower_url = source_url.lower()
    if lower_url.endswith(".svg") or any(tok in lower_url for tok in ("flag_of", "locator_map", "logo")):
        return False
    filename = source_url.rsplit("/", 1)[-1].split("?", 1)[0]
    stem = os.path.splitext(filename)[0].replace("_", " ").replace("-", " ")
    combined = f"{title} {stem}"
    return not _contains_non_veg_term(combined)


async def _query_wikipedia_thumbnail(query: str, client: httpx.AsyncClient) -> Optional[str]:
    if not query:
        return None
    cache_key = query.lower()
    if cache_key in _WIKIPEDIA_IMAGE_CACHE:
        return _WIKIPEDIA_IMAGE_CACHE[cache_key]

    image_url: Optional[str] = None
    try:
        response = await client.get(
            _WIKIPEDIA_API_URL,
            params={
                "action": "query",
                "generator": "search",
                "gsrsearch": query,
                "gsrlimit": 3,
                "prop": "pageimages",
                "piprop": "thumbnail",
                "pithumbsize": 600,
                "format": "json",
            },
            headers=_WIKIMEDIA_HEADERS,
        )
        if response.status_code == 200:
            payload = response.json()
            pages = (payload.get("query") or {}).get("pages") or {}
            sorted_pages = sorted(pages.values(), key=lambda item: item.get("index", 999))
            for page in sorted_pages:
                title = (page.get("title") or "").strip()
                source = ((page.get("thumbnail") or {}).get("source") or "").strip()
                if _is_valid_veg_dish_image(title, source):
                    image_url = source
                    break

        if not image_url:
            commons_resp = await client.get(
                _COMMONS_API_URL,
                params={
                    "action": "query",
                    "generator": "search",
                    "gsrnamespace": 6,
                    "gsrsearch": f"{query} food",
                    "gsrlimit": 3,
                    "prop": "imageinfo",
                    "iiprop": "url",
                    "iiurlwidth": 600,
                    "format": "json",
                },
                headers=_WIKIMEDIA_HEADERS,
            )
            if commons_resp.status_code == 200:
                payload = commons_resp.json()
                pages = (payload.get("query") or {}).get("pages") or {}
                sorted_pages = sorted(pages.values(), key=lambda item: item.get("index", 999))
                for page in sorted_pages:
                    title = (page.get("title") or "").strip()
                    info = (page.get("imageinfo") or [{}])[0]
                    source = (info.get("thumburl") or info.get("url") or "").strip()
                    if _is_valid_veg_dish_image(title, source):
                        image_url = source
                        break
    except Exception:
        image_url = None

    if len(_WIKIPEDIA_IMAGE_CACHE) < 300:
        _WIKIPEDIA_IMAGE_CACHE[cache_key] = image_url
    return image_url


async def _fetch_wikipedia_dish_image(
    dish_name: str,
    recipe_id: str,
    client: httpx.AsyncClient,
) -> Optional[str]:
    primary_query = _clean_dish_query(dish_name)
    image_url = await _query_wikipedia_thumbnail(primary_query, client)
    if image_url:
        return image_url

    id_query = re.sub(r"[_-]+", " ", recipe_id or "").strip()
    if id_query and id_query.lower() != primary_query.lower():
        return await _query_wikipedia_thumbnail(id_query, client)
    return None


async def _enrich_recipes_with_images(
    recipes: list[RecommendedRecipeItem],
) -> list[RecommendedRecipeItem]:
    if not recipes:
        return recipes
    try:
        async with httpx.AsyncClient(timeout=3.0) as client:
            urls = await asyncio.gather(
                *(
                    _fetch_wikipedia_dish_image(recipe.name, recipe.id, client)
                    for recipe in recipes
                ),
                return_exceptions=True,
            )
    except Exception:
        return recipes

    enriched: list[RecommendedRecipeItem] = []
    for recipe, resolved in zip(recipes, urls):
        url = resolved if isinstance(resolved, str) and resolved else recipe.image_url
        enriched.append(recipe.model_copy(update={"image_url": url}))
    return enriched


@app.post("/api/recipes/recommend")
async def recommend_recipes_gemini(request: RecipeRecommendRequest) -> dict[str, Any]:
    """
    Uses Google Gemini API to generate accurate, authentic Indian vegetarian recipe recommendations.
    """
    api_key = get_gemini_api_key()
    model = get_gemini_model()

    cleaned_ingredients = [item.strip() for item in request.ingredients if item.strip()]
    if not cleaned_ingredients:
        raise HTTPException(status_code=400, detail="At least one non-empty ingredient is required.")

    lang_code, lang_name, tts_locale = _detect_language(
        text=" ".join(cleaned_ingredients),
        stt_language_code=request.stt_language_code,
        fallback_language=request.language or "en",
    )

    prompt = (
        "You are VeggieVoice AI, an honest, practical Indian vegetarian home-cooking assistant.\n"
        f"User's available ingredients: {', '.join(cleaned_ingredients)}\n"
        f"Maximum total time: {request.max_cooking_time_minutes} minutes.\n\n"
        "Recommend 3 distinct, authentic Indian vegetarian dishes that can realistically be cooked "
        "with ONLY the user's available ingredients (plus water).\n\n"
        "Example style when user has 'potato, tomato, onion, chilli powder, salt':\n"
        "- Name: Aloo Tamatar Masala\n"
        "- Description: A simple Indian potato and tomato curry.\n"
        "- Mandatory ingredients: 2 potatoes, 1 tomato, 1 onion, 1/2 teaspoon chilli powder, salt to taste, water as required.\n"
        "- Optional ingredient: Oil (1 tbsp (optional, only if available)).\n"
        "- Steps mention 'Heat oil if available.' and 'Mash a few potato pieces to thicken the gravy.'\n\n"
        f"{_language_instruction_block(lang_code, lang_name)}\n\n"
        f"{_ingredient_accuracy_rules_block(request.max_cooking_time_minutes)}"
    )

    gemini_url = f"{GEMINI_API_BASE_URL}/{model}:generateContent"
    request_body = {
        "contents": [{"parts": [{"text": prompt}]}],
        "generationConfig": {
            "temperature": 0.2,
            "responseMimeType": "application/json",
            "responseSchema": {
                "type": "OBJECT",
                "properties": {
                    "recommendations": {
                        "type": "ARRAY",
                        "items": _RECIPE_ITEM_SCHEMA,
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

    is_single_dish_or_meal_query = len(cleaned_ingredients) == 1 and (
        _is_direct_dish_request(cleaned_ingredients[0])
        or _is_meal_or_category_request(cleaned_ingredients[0])
    )
    sanitized = _sanitize_and_validate_recipes(
        recipes=validated.recommendations,
        provided_ingredients=cleaned_ingredients,
        max_time_minutes=request.max_cooking_time_minutes,
        lang_code=lang_code,
        require_ingredient_match=not is_single_dish_or_meal_query,
        mark_unprovided_as_optional=not is_single_dish_or_meal_query,
    )
    if not sanitized and len(cleaned_ingredients) == 1:
        single_norm = _normalize_ingredient_token(cleaned_ingredients[0])
        if single_norm:
            dish_matched = [
                rec
                for rec in validated.recommendations
                if single_norm in _normalize_ingredient_token(rec.name)
            ]
            if dish_matched:
                sanitized = _sanitize_and_validate_recipes(
                    recipes=dish_matched,
                    provided_ingredients=cleaned_ingredients,
                    max_time_minutes=request.max_cooking_time_minutes,
                    lang_code=lang_code,
                    require_ingredient_match=False,
                    mark_unprovided_as_optional=False,
                )

    if not sanitized:
        logger.info(
            "All %d recipes dropped for ingredients=%s max_time=%s",
            len(validated.recommendations),
            cleaned_ingredients,
            request.max_cooking_time_minutes,
        )
        raise HTTPException(
            status_code=502,
            detail="Gemini did not return valid vegetarian recipes matching your ingredients and time limit.",
        )

    enriched = await _enrich_recipes_with_images(sanitized)

    return {
        "model": model,
        "detected_language": lang_code,
        "language_name": lang_name,
        "tts_locale": tts_locale,
        "recommendations": [item.model_dump() for item in enriched],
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
    current_language: Optional[str] = Field(default=None)
    stt_language_code: Optional[str] = Field(default=None)


class GeminiUnderstandPayload(BaseModel):
    reply: str = Field(min_length=1)
    is_direct_dish_request: bool = False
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
    language: Optional[str] = Field(default=None)


class GeminiExplainPayload(BaseModel):
    explanation: str = Field(min_length=1)


class AssistantChatRequest(BaseModel):
    question: str = Field(min_length=1)
    recipe: RecommendedRecipeItem
    user_ingredients: list[str] = Field(default_factory=list)
    current_step_index: int = Field(default=0, ge=0)
    conversation_history: list[ConversationMessageItem] = Field(default_factory=list)
    language: Optional[str] = Field(default=None)
    stt_language_code: Optional[str] = Field(default=None)


class GeminiChatPayload(BaseModel):
    answer: str = Field(min_length=1)
    next_step_index: Optional[int] = Field(default=None, ge=0)


# (Schema moved above recommend_recipes_gemini for reuse across endpoints.)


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


_DIRECT_DISH_PATTERNS = (
    re.compile(r"\b(?:how\s+(?:to|can\s+i|do\s+i)\s+(?:make|cook|prepare)|recipes?\s+(?:of|for))\b", re.IGNORECASE),
    re.compile(r"\b(?:want\s+to|wanna|would\s+like\s+to|going\s+to)\s+(?:make|cook|prepare)\b", re.IGNORECASE),
    re.compile(r"\b(?:kaise\s+banay(?:e|ein)|kaise\s+banate|banan[aei]\s+(?:hai|ka\s+tarika)|banvaych[ae])\b", re.IGNORECASE),
    re.compile(r"(?:बनाना\s+है|बनानी\s+है|कैसे\s+बना|बनाने\s+का\s+तरीका|रेसिपी|बनवायच[ाे]|कसे\s+बनवायचे)"),
)

_MEAL_CATEGORY_RE = re.compile(
    r"\b(?:recipes?|reciepes?|recipies?|dishes?|snacks?|breakfast|lunch|dinner|brunch|evening|morning|tiffin|ideas?|meals?|street\s+food)\b",
    re.IGNORECASE,
)


def _is_direct_dish_request(message: str) -> bool:
    text = (message or "").strip()
    if not text:
        return False
    return any(pattern.search(text) for pattern in _DIRECT_DISH_PATTERNS)


def _is_meal_or_category_request(message: str) -> bool:
    text = (message or "").strip()
    if not text:
        return False
    return bool(_MEAL_CATEGORY_RE.search(text))


@app.post("/api/assistant/understand")
async def understand_user_request(request: AssistantUnderstandRequest) -> dict[str, Any]:
    """
    Conversational turn: understands natural speech (ingredients, additions, exclusions,
    preferences, time changes, or direct dish requests), maintains session state, replies
    naturally for voice output, and recommends 3-5 Indian vegetarian dishes.
    """
    user_message = request.message.strip()
    if not user_message:
        raise HTTPException(status_code=400, detail="Message cannot be empty.")

    lang_code, lang_name, tts_locale = _detect_language(
        text=user_message,
        stt_language_code=request.stt_language_code,
        fallback_language=request.current_language or "en",
    )
    direct_dish_hint = _is_direct_dish_request(user_message) or _is_meal_or_category_request(user_message)

    prompt = (
        "You are VeggieVoice AI, a friendly, honest, concise voice-first Indian vegetarian home-cooking assistant.\n"
        "The user speaks naturally. You must understand ingredients, additions, removals, dietary exclusions, "
        "preferences, cooking time corrections, AND direct dish requests using the current session context and history.\n\n"
        f"Current ingredients: {', '.join(request.current_ingredients) or 'None'}\n"
        f"Current excluded ingredients: {', '.join(request.current_excluded_ingredients) or 'None'}\n"
        f"Current preferences: {', '.join(request.current_preferences) or 'None'}\n"
        f"Current max cooking time: {request.current_cooking_time_minutes} minutes\n\n"
        f"Recent conversation:\n{_format_history(request.conversation_history)}\n\n"
        f"Latest user message: \"{user_message}\"\n\n"
        "Conversation rules:\n"
        "1. Merge newly mentioned available ingredients into `ingredients` (clean, singular, no duplicates). "
        "Keep previous ingredients unless the user removes or excludes them.\n"
        "2. If the user says 'without onion', 'no garlic', 'बिना प्याज', 'कांद्याशिवाय', etc., add that ingredient to "
        "`excluded_ingredients` (removing it from `ingredients` if present) and add a short label in the user's language to `preferences`.\n"
        "3. If the user mentions a new cooking time (e.g., 'in 20 minutes', 'actually only 15 minutes', '20 मिनट में'), "
        "update `cooking_time_minutes` (clamped 5..180). Otherwise keep the current cooking time.\n"
        "4. If the user lists available ingredients (and there is at least one ingredient in `ingredients`), set `is_direct_dish_request` to false, "
        "set `should_recommend` to true, and return 3 to 5 distinct, authentic Indian vegetarian dishes respecting all exclusions, preferences, and `cooking_time_minutes`. "
        "Follow the ingredient accuracy rules below strictly so unprovided items are never assumed available.\n"
        f"5. For ingredient-based turns, write `reply` as warm, natural spoken {lang_name} (1 to 3 short sentences, no markdown, no bullet symbols) "
        "that briefly confirms what you understood, names the suggested dishes, and notes if an important ingredient is missing.\n"
        "6. DIRECT DISH REQUESTS (CRITICAL): If the user asks how to make or wants to prepare a specific dish "
        "(for example 'I want to prepare aloo paratha', 'how to make masala maggie', 'tell me the recipe of poha', 'aloo paratha banana hai'):\n"
        "   - Set `is_direct_dish_request` to true and ALWAYS set `should_recommend` to true — NEVER refuse or ask 'what ingredients do you have?' without returning the dish first.\n"
        "   - Return that requested dish first in `recommendations` (plus 1 simple variation if helpful) as complete structured recipe object(s) "
        "with authentic `ingredients` (standard ingredients and realistic quantities needed for that dish, not restricted to `Current ingredients`), "
        "clear `steps` (washing/prep first, then cooking with heat level and minutes), accurate `prep_time_minutes`, `cooking_time_minutes`, "
        "`difficulty`, and `serving_suggestions`.\n"
        f"   - Write `reply` in warm, plain spoken {lang_name} (no markdown, no bullets) that: "
        "(a) confirms the dish and clearly names the key ingredients needed for it first, and "
        "(b) asks which of those ingredients the user currently has (or if anything is missing so you can adapt) and invites them to open the dish to start Live Cooking step-by-step. "
        "Keep `reply` concise (2 to 4 short spoken sentences) — NEVER dump or read out the entire recipe inside `reply`.\n"
        "7. FOLLOW-UP TO A DIRECT DISH: If the recent conversation shows you asked what ingredients the user has for a specific dish and they reply "
        "with what they have or don't have, keep that dish first in `recommendations`, adapt any missing ingredients as optional, and invite them to start step-by-step Live Cooking.\n\n"
        f"{_language_instruction_block(lang_code, lang_name)}\n\n"
        f"{_ingredient_accuracy_rules_block(180)}\n"
        "NOTE: Apply the strict time limit using the final updated `cooking_time_minutes` value you return. "
        "When `is_direct_dish_request` is true, Rule 6 overrides ingredient-restriction Rules 1-4 so the dish's authentic ingredients are included."
    )

    schema = {
        "type": "OBJECT",
        "properties": {
            "reply": {"type": "STRING"},
            "is_direct_dish_request": {"type": "BOOLEAN"},
            "ingredients": {"type": "ARRAY", "items": {"type": "STRING"}},
            "excluded_ingredients": {"type": "ARRAY", "items": {"type": "STRING"}},
            "preferences": {"type": "ARRAY", "items": {"type": "STRING"}},
            "cooking_time_minutes": {"type": "INTEGER"},
            "should_recommend": {"type": "BOOLEAN"},
            "recommendations": {"type": "ARRAY", "items": _RECIPE_ITEM_SCHEMA},
        },
        "required": [
            "reply",
            "is_direct_dish_request",
            "ingredients",
            "excluded_ingredients",
            "preferences",
            "cooking_time_minutes",
            "should_recommend",
            "recommendations",
        ],
    }

    model, parsed_json = await _call_gemini_structured(prompt, schema, temperature=0.2, timeout_seconds=45.0)
    try:
        validated = GeminiUnderstandPayload.model_validate(parsed_json)
    except ValidationError:
        raise HTTPException(status_code=502, detail="Received an invalid understanding response from Gemini.")

    final_ingredients = [item.strip() for item in validated.ingredients if item.strip()]
    final_excluded = [item.strip() for item in validated.excluded_ingredients if item.strip()]
    final_preferences = [item.strip() for item in validated.preferences if item.strip()]
    is_direct_dish = validated.is_direct_dish_request or direct_dish_hint
    sanitized = _sanitize_and_validate_recipes(
        recipes=validated.recommendations,
        provided_ingredients=final_ingredients,
        max_time_minutes=validated.cooking_time_minutes,
        excluded_ingredients=final_excluded,
        lang_code=lang_code,
        require_ingredient_match=not is_direct_dish,
        mark_unprovided_as_optional=True,
    )
    enriched = await _enrich_recipes_with_images(sanitized)
    return {
        "model": model,
        "detected_language": lang_code,
        "language_name": lang_name,
        "tts_locale": tts_locale,
        "reply": validated.reply.strip(),
        "ingredients": final_ingredients,
        "excluded_ingredients": final_excluded,
        "preferences": final_preferences,
        "cooking_time_minutes": validated.cooking_time_minutes,
        "should_recommend": bool(enriched),
        "recommendations": [item.model_dump() for item in enriched],
    }


@app.post("/api/assistant/explain")
async def explain_recipe(request: AssistantExplainRequest) -> dict[str, Any]:
    """
    Generates a detailed, warm, voice-friendly spoken walkthrough of the selected recipe.
    """
    lang_code, lang_name, tts_locale = _detect_language(
        text=f"{request.recipe.name} {request.recipe.description}",
        fallback_language=request.language or "en",
    )
    if request.language:
        explicit_code = _normalize_lang_code(request.language)
        if explicit_code:
            lang_code, lang_name, tts_locale = _language_info(explicit_code)

    ingredients_text = "; ".join(
        f"{ing.name} ({ing.quantity})" for ing in request.recipe.ingredients
    )
    optional_text = "; ".join(
        f"{ing.name} ({ing.quantity})" for ing in request.recipe.optional_ingredients
    ) or "None"
    steps_text = "\n".join(f"{idx + 1}. {step}" for idx, step in enumerate(request.recipe.steps))

    prompt = (
        "You are VeggieVoice AI, a warm and helpful Indian vegetarian cooking assistant speaking aloud to someone in the kitchen.\n"
        "Give a clear, detailed, easy-to-follow spoken explanation of this recipe so they can cook just by listening.\n\n"
        f"Dish: {request.recipe.name}\n"
        f"Description: {request.recipe.description}\n"
        f"Preparation time: {request.recipe.prep_time_minutes} minutes\n"
        f"Cooking time: {request.recipe.cooking_time_minutes} minutes\n"
        f"Difficulty: {request.recipe.difficulty}\n"
        f"Servings: {request.recipe.servings}\n"
        f"Ingredients: {ingredients_text}\n"
        f"Optional ingredients (only if available): {optional_text}\n"
        f"Missing note: {request.recipe.missing_note or 'None'}\n"
        f"Serving suggestions: {request.recipe.serving_suggestions or 'Serve hot.'}\n"
        f"Steps:\n{steps_text}\n"
        f"User's available ingredients: {', '.join(request.user_ingredients) or 'Not specified'}\n\n"
        f"{_language_instruction_block(lang_code, lang_name)}\n\n"
        "Rules:\n"
        "1. Start warmly, mention prep/cooking time and servings.\n"
        "2. Clearly explain the ingredients and quantities needed. Never assume unprovided oil, turmeric, cumin, ginger, or garlic are available; clearly call them optional if missing.\n"
        "3. Explain preparation and each cooking step in a smooth, conversational order with helpful heat/timing cues.\n"
        "4. Include the serving suggestions briefly near the end.\n"
        f"5. Write plain spoken {lang_name} only — NO markdown, NO asterisks, NO bullet symbols, NO emojis — so Android TextToSpeech reads it naturally.\n"
        "6. End by inviting the user to tap the mic and ask any follow-up questions while cooking.\n"
        "7. Return valid JSON matching the schema."
    )

    schema = {
        "type": "OBJECT",
        "properties": {"explanation": {"type": "STRING"}},
        "required": ["explanation"],
    }

    model, parsed_json = await _call_gemini_structured(prompt, schema, temperature=0.25, timeout_seconds=40.0)
    try:
        validated = GeminiExplainPayload.model_validate(parsed_json)
    except ValidationError:
        raise HTTPException(status_code=502, detail="Received an invalid explanation response from Gemini.")

    return {
        "model": model,
        "detected_language": lang_code,
        "language_name": lang_name,
        "tts_locale": tts_locale,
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

    lang_code, lang_name, tts_locale = _detect_language(
        text=question,
        stt_language_code=request.stt_language_code,
        fallback_language=request.language or "en",
    )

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
        f"{_language_instruction_block(lang_code, lang_name)}\n\n"
        "Rules:\n"
        "1. Answer directly, accurately, and concisely (1 to 3 short sentences) using the recipe and conversation context.\n"
        "2. For substitution questions (e.g. without garlic/onion), give practical vegetarian swaps.\n"
        "3. For 'what should I do next?' (or equivalent in the user's language), give the next logical step and set `next_step_index` to that 0-based step index (clamped to valid steps). Otherwise set `next_step_index` to null or keep current.\n"
        f"4. Write plain spoken {lang_name} only — NO markdown, NO asterisks, NO bullet symbols — ideal for TextToSpeech.\n"
        "5. Return valid JSON matching the schema.\n"
        "6. If the user asks how to make a dish (for example 'how to make maggi'), this overrides the sentence limit: "
        "put a full recipe in `answer` as plain text on separate lines: dish name, 'Ingredients' with one quantity-and-item per line, "
        "'Steps' numbered 1, 2, 3 (washing and cutting first, then cooking with heat level and minutes), then 'Variations' with 1 or 2 short lines. "
        "List only ingredients the steps actually use, keep quantities and times realistic for a home kitchen, and use no markdown symbols.\n"
    )

    schema = {
        "type": "OBJECT",
        "properties": {
            "answer": {"type": "STRING"},
            "next_step_index": {"type": "INTEGER"},
        },
        "required": ["answer"],
    }

    model, parsed_json = await _call_gemini_structured(prompt, schema, temperature=0.3, timeout_seconds=30.0)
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
        "detected_language": lang_code,
        "language_name": lang_name,
        "tts_locale": tts_locale,
        "answer": validated.answer.strip(),
        "next_step_index": next_idx,
    }
