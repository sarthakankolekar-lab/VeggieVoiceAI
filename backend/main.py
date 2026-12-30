import logging
import os
from typing import Any, Optional

import httpx
from dotenv import load_dotenv
from fastapi import FastAPI, File, Form, HTTPException, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field

load_dotenv()

logging.basicConfig(level=logging.INFO)
logger = logging.getLogger("veggievoice.backend")

GNANI_STT_ENDPOINT = "https://api.vachana.ai/stt/v3"
GNANI_MODEL = "prisma-v3.0"
GNANI_DEFAULT_FORMAT = "transcribe"
GNANI_DEFAULT_LANGUAGE_CODE = os.getenv("GNANI_LANGUAGE_CODE", "indic-auto")
GNANI_DEFAULT_PREFERRED_LANGUAGE = os.getenv("GNANI_PREFERRED_LANGUAGE", "").strip()

OLLAMA_BASE_URL = os.getenv("OLLAMA_BASE_URL", "http://localhost:11434")
OLLAMA_MODEL = os.getenv("OLLAMA_MODEL", "qwen2.5:1.5b")

app = FastAPI(
    title="VeggieVoice AI Backend",
    description="FastAPI gateway for Gnani Prisma v3.0 STT and Ollama qwen2.5:1.5b recipe recommendations.",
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


def get_gnani_api_key() -> str:
    api_key = os.getenv("GNANI_API_KEY", "").strip()
    if not api_key:
        raise HTTPException(
            status_code=503,
            detail="Speech-to-text service is not configured. Set GNANI_API_KEY in the backend environment.",
        )
    return api_key


@app.get("/health")
async def health_check() -> dict[str, Any]:
    return {
        "status": "ok",
        "stt_provider": "gnani-prisma-v3.0",
        "gnani_api_key_configured": bool(os.getenv("GNANI_API_KEY", "").strip()),
        "ollama_model": OLLAMA_MODEL,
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


@app.post("/api/recipes/recommend")
async def recommend_recipes_ollama(request: RecipeRecommendRequest) -> dict[str, Any]:
    """
    Uses local Ollama (qwen2.5:1.5b) to suggest Indian vegetarian recipes from ingredients.
    """
    prompt = (
        "You are VeggieVoice AI, a concise Indian vegetarian cooking assistant. "
        f"Available ingredients: {', '.join(request.ingredients)}. "
        f"Maximum cooking time: {request.max_cooking_time_minutes} minutes. "
        "Return JSON with key 'recommendations' containing up to 3 vegetarian dish objects "
        "with fields: name, cooking_time_minutes, difficulty, missing_ingredients (list), steps (list)."
    )

    try:
        async with httpx.AsyncClient(timeout=45.0) as client:
            response = await client.post(
                f"{OLLAMA_BASE_URL}/api/generate",
                json={
                    "model": OLLAMA_MODEL,
                    "prompt": prompt,
                    "format": "json",
                    "stream": False,
                },
            )
            response.raise_for_status()
            data = response.json()
    except httpx.RequestError:
        raise HTTPException(status_code=503, detail="Ollama service is not reachable.")
    except httpx.HTTPStatusError as exc:
        raise HTTPException(status_code=502, detail=f"Ollama error: {exc.response.status_code}")

    return {
        "model": OLLAMA_MODEL,
        "response": data.get("response", ""),
    }
