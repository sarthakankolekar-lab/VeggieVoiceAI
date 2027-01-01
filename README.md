# VeggieVoice AI 🎙️🍲

> **A voice-first, multilingual Indian vegetarian cooking assistant for Android and Web** — speak or type what's in your kitchen, get authentic ingredient-accurate dish recommendations powered by Google Gemini, hear recipes explained aloud, and cook hands-free step-by-step with smart timers.

![Android](https://img.shields.io/badge/Android-API%2026--37-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2.10-7F52FF?logo=kotlin&logoColor=white)
![Web](https://img.shields.io/badge/Web-React%20%2B%20Vite%20%2B%20TS-61DAFB?logo=react&logoColor=black)
![Backend](https://img.shields.io/badge/FastAPI-Render-009688?logo=fastapi&logoColor=white)
![STT](https://img.shields.io/badge/STT-Gnani%20Prisma%20v3.0-FF6F00)
![LLM](https://img.shields.io/badge/AI-Google%20Gemini-8E75B2?logo=googlegemini&logoColor=white)

- **Live Web App (Vercel):** https://veggievoice-ai.vercel.app/
- **Live Backend (Render):** https://veggievoice-api.onrender.com
- **Backend Health Check:** [`/health`](https://veggievoice-api.onrender.com/health)

---

## 1. Project Overview

**VeggieVoice AI** is a cross-platform Indian vegetarian cooking assistant consisting of three coordinated components:
1. **Native Android Application (`app/`)** — Built with Kotlin, Jetpack Compose, and Material 3, featuring Gnani Prisma v3.0 speech-to-text, on-device Android `TextToSpeech`, `AlarmManager`-backed cooking timers, and offline recipe fallback.
2. **Self-Contained Web Application (`webapp/`)** — Built with React, Vite, and TypeScript, matching the Android app's design and workflow, with browser `SpeechRecognition` / `SpeechSynthesis`, Live Cooking mode with custom minute/second timers, and `localStorage` saved recipes.
3. **FastAPI AI Gateway (`backend/`)** — Hosted on Render, securely holding API keys server-side and orchestrating **Gnani Prisma v3.0** (STT) and **Google Gemini** (multilingual NLU, recipe recommendations, step-by-step explanations, and cooking Q&A).

---

## 2. Problem Statement

When cooking in a home kitchen with wet or oily hands, typing ingredients or scrolling through cluttered recipe blogs is inconvenient. Furthermore, Indian home cooks frequently speak in English, Hindi, Marathi, Hinglish, or regional Indian languages, and traditional recipe apps often assume pantry staples (oil, ghee, spices) are already available.

---

## 3. Proposed Solution

VeggieVoice AI provides a clean, calm, voice-first assistant across Android and Web that:
- Accepts natural-language speech or typed ingredients in English, Hindi, Marathi, Hinglish, and other Indian languages.
- Never invents unavailable mandatory oil, butter, or spices — unprovided staples are marked optional and separated into `missing_ingredients`.
- Explains recipes aloud and answers live follow-up cooking questions with conversation memory.
- Guides the cook step-by-step with prep steps, adjustable minute/second timers, and reliable alarms.

---

## 4. Main Features

- **Ingredient Input & Voice Capture:** Enter comma-separated ingredients, quick-add staples, or speak naturally (Gnani Prisma v3.0 on Android; Web Speech API on Web).
- **Cooking Time Selection:** Filter recipes within `15`, `20`, `30`, `45`, or `60` minutes.
- **Ingredient-Accurate Gemini Recipes:** 3–5 authentic Indian vegetarian dishes with matched/missing ingredient breakdown, prep/cook times, difficulty, servings, and serving suggestions.
- **Automatic Multilingual Support:** Detects language from user input and responds in the same language across recipe names, descriptions, ingredients, steps, explanations, and Q&A.
- **Recipe Walkthrough & Follow-Up Chat:** Full spoken/text recipe explanation (`/api/assistant/explain`) and context-aware follow-up Q&A (`/api/assistant/chat`).
- **Live Cooking Mode:** Step-by-step navigation (**Previous**, **Repeat**, **Next**), custom minute/second timers (`Min : Sec` + presets), and **Stop Cooking** control.
- **Saved Recipes:** Persistent bookmarks via `SharedPreferences` on Android and `localStorage` on Web.
- **Offline Fallback (Android):** 12 built-in Indian vegetarian recipes (`LocalRecipeRepository` + `LocalRecipeMatcher`) if the cloud backend is unreachable.

---

## 5. Technology Stack

| Layer | Technologies |
| :--- | :--- |
| **Android** | Kotlin `2.2.10`, Jetpack Compose (BOM `2026.02.01`), Material 3, `Activity Compose`, `AudioRecord`, Android `TextToSpeech`, `AlarmManager` |
| **Web (`webapp/`)** | React `19`, Vite `6`, TypeScript `5.7`, Web Speech API (`SpeechRecognition` & `speechSynthesis`) |
| **Backend (`backend/`)** | Python, FastAPI, Uvicorn, HTTPX, Pydantic v2, `python-dotenv`, `python-multipart` |
| **AI & Speech** | Google Gemini API (`gemini-3.5-flash-lite` on Render), Gnani AI Prisma v3.0 (`https://api.vachana.ai/stt/v3`) |
| **Deployment** | Render (`render.yaml`) for FastAPI backend; Vercel (`webapp/vercel.json`) for React web app |

---

## 6. System Architecture

```mermaid
flowchart LR
    subgraph Clients["Client Applications"]
        ANDROID["Android App (Kotlin + Compose)<br/>Gnani WAV Recorder · Android TTS · AlarmManager · Local Fallback"]
        WEB["Web App (React + Vite + TS)<br/>Web Speech API · Live Cooking Timer · localStorage"]
    end

    subgraph Backend["FastAPI Gateway (Render)"]
        API["backend/main.py<br/>Language Detection · Recipe Sanitization · Prompting"]
    end

    subgraph Cloud["External AI Services (Server-Side Keys Only)"]
        GNANI["Gnani Prisma v3.0 STT<br/>(api.vachana.ai/stt/v3)"]
        GEMINI["Google Gemini API<br/>(gemini-3.5-flash-lite)"]
    end

    ANDROID <-->|"HTTPS JSON / Multipart WAV"| API
    WEB <-->|"HTTPS JSON"| API
    API <-->|"X-API-Key-ID"| GNANI
    API <-->|"x-goog-api-key"| GEMINI
```

---

## 7. How the Application Works

1. **Input**: The user enters or speaks ingredients (e.g., `"Potato, tomato, onion"` or `"मेरे पास आलू और टमाटर है"`).
2. **Backend Processing**:
   - On Android voice input, `.wav` audio is uploaded to `POST /api/stt/transcribe` (Gnani Prisma v3.0) and returned as an editable transcript.
   - Ingredient lists call `POST /api/recipes/recommend`; conversational queries call `POST /api/assistant/understand`.
3. **Validation**: `backend/main.py` validates Gemini's structured JSON, enforces the cooking-time limit, blocks non-vegetarian items, and moves unprovided pantry staples into `optional_ingredients` / `missing_ingredients`.
4. **Details & Live Cooking**: Opening a dish shows ingredients and steps, allows requesting an AI walkthrough (`/api/assistant/explain`), asking follow-up questions (`/api/assistant/chat`), and launching **Live Cooking** with step navigation and custom timers.

---

## 8. Android Application Setup

1. Open `D:\Github_Projects\VeggieVoiceAI` in **Android Studio**.
2. Wait for Gradle Sync (`compileSdk 37`, `targetSdk 37`, `minSdk 26`, JDK 11+).
3. `app/build.gradle.kts` is pre-configured with:
   ```kotlin
   buildConfigField("String", "BACKEND_BASE_URL", "\"https://veggievoice-api.onrender.com\"")
   ```
4. Run on an emulator or physical Android device (API 26+), or build from terminal:
   ```powershell
   .\gradlew.bat :app:assembleDebug
   ```

---

## 9. Web Application Setup & Vercel Deployment

The `webapp/` folder is **completely self-contained** and can be deployed independently to Vercel without connecting GitHub.

### Local Development
```bash
cd webapp
npm install
cp .env.example .env
npm run dev
```

### Production Build
```bash
cd webapp
npm run build
```

### Deploy Directly to Vercel (Without GitHub)
```bash
cd webapp
npx vercel --prod
```
- **Required Environment Variable in Vercel:**
  - `VITE_API_BASE_URL` = `https://veggievoice-api.onrender.com`
- **SPA Routing:** Configured in `webapp/vercel.json` (`/(.*) -> /index.html`).
- **CORS:** `backend/main.py` already configures `CORSMiddleware` with `allow_origins=["*"]`, `allow_methods=["*"]`, and `allow_headers=["*"]`, allowing requests from `https://veggievoice-ai.vercel.app/`.

---

## 10. Backend Setup

```bash
pip install -r backend/requirements.txt
cp backend/.env.example backend/.env
# Add GEMINI_API_KEY, GEMINI_MODEL, and GNANI_API_KEY in backend/.env
uvicorn backend.main:app --host 0.0.0.0 --port 8000 --reload
```

---

## 11. API Endpoints & Request/Response Formats

### `GET /health`
Returns service status, active STT provider, Gemini model, and boolean key flags (never keys):
```json
{
  "status": "ok",
  "stt_provider": "gnani-prisma-v3.0",
  "gnani_api_key_configured": true,
  "gemini_model": "gemini-3.5-flash-lite",
  "gemini_api_key_configured": true
}
```

### `POST /api/stt/transcribe`
- **Request (`multipart/form-data`):** `audio_file` (WAV), optional `language_code` (default `indic-auto`), optional `preferred_language`.
- **Response:** `{ "transcript": "...", "detected_language_code": "en-IN", "request_id": "..." }`

### `POST /api/recipes/recommend`
- **Request (`application/json`):**
  ```json
  {
    "ingredients": ["Potato", "Tomato", "Onion"],
    "max_cooking_time_minutes": 30,
    "language": null
  }
  ```
- **Response:** `{ "model": "...", "detected_language": "en", "language_name": "English", "tts_locale": "en-IN", "recommendations": [ ... ] }`
  Each recipe includes: `id`, `name`, `description`, `ingredients` (`[{name, quantity}]`), `optional_ingredients`, `steps`, `prep_time_minutes`, `cooking_time_minutes`, `difficulty` (`EASY` | `MEDIUM` | `HARD`), `servings`, `serving_suggestions`, `missing_note`, `matched_ingredients`, `missing_ingredients`.

### `POST /api/assistant/understand`
- **Request (`application/json`):** `message`, `current_ingredients`, `current_cooking_time_minutes`, `current_preferences`, `current_excluded_ingredients`, `conversation_history`, `current_language`, `stt_language_code`.
- **Response:** `reply`, `ingredients`, `excluded_ingredients`, `preferences`, `cooking_time_minutes`, `should_recommend`, `recommendations`, `detected_language`, `language_name`, `tts_locale`.

### `POST /api/assistant/explain`
- **Request (`application/json`):** `recipe`, `user_ingredients`, `conversation_history`, `language`.
- **Response:** `{ "model": "...", "detected_language": "...", "language_name": "...", "tts_locale": "...", "explanation": "..." }`

### `POST /api/assistant/chat`
- **Request (`application/json`):** `question`, `recipe`, `user_ingredients`, `current_step_index`, `conversation_history`, `language`, `stt_language_code`.
- **Response:** `{ "model": "...", "detected_language": "...", "language_name": "...", "tts_locale": "...", "answer": "...", "next_step_index": 1 }`

---

## 12. Gemini Integration

- Implemented in `backend/main.py` using `httpx` against `https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent` with `x-goog-api-key` header and `responseMimeType: "application/json"` + `responseSchema`.
- Enforces vegetarian-only dishes, strict cooking-time ceilings, and separation of matched vs. optional/missing ingredients.

---

## 13. Gnani Speech Recognition Integration

- `POST /api/stt/transcribe` forwards multipart `audio_file` to `https://api.vachana.ai/stt/v3` with header `X-API-Key-ID`, `model="prisma-v3.0"`, `format="transcribe"`, and `language_code="indic-auto"`.
- Android records 16 kHz mono WAV audio via `WavAudioRecorder.kt` and uploads via `FastApiGnaniSttService`.
- The web app uses the browser's native `SpeechRecognition` / `webkitSpeechRecognition` with graceful text fallback when unsupported.

---

## 14. Multilingual Support & Conversation Context

- `_detect_language()` in `backend/main.py` detects English, Hindi, Marathi, Gujarati, Bengali, Tamil, Telugu, Kannada, Malayalam, Punjabi, and Hinglish from script ranges, Romanized markers, and STT hints.
- Both Android and Web pass `conversation_history` and update `detected_language` / `tts_locale` dynamically when the user switches languages mid-session.

---

## 15. Live Cooking Mode & Local Recipe Fallback

- **Live Cooking Mode:** Step-by-step view with **Previous**, **Repeat**, **Next**, custom minute/second timer (`Min : Sec` + presets + `Start`/`Pause`/`Reset`), live AI Q&A, and **Stop Cooking** (plus `AlarmManager` + looping `USAGE_ALARM` ringtone on Android).
- **Local Recipe Fallback (Android):** `LocalRecipeRepository` (12 Indian vegetarian recipes) and `LocalRecipeMatcher` activate automatically if the Render backend is unavailable or times out.

---

## 16. Testing Instructions

### Backend (`pytest`)
```bash
python -m pytest backend/tests -v
```

### Web (`webapp/`)
```bash
cd webapp
npm run build
```

### Android (Gradle)
```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

---

## 17. Render Deployment Instructions

`render.yaml` defines the `veggievoice-api` Python web service:
- **Build Command:** `pip install -r backend/requirements.txt`
- **Start Command:** `uvicorn backend.main:app --host 0.0.0.0 --port $PORT`
- **Health Check:** `/health`

---

## 18. Environment Variables

### Backend (`backend/.env` / Render)
| Variable | Required | Description |
| :--- | :--- | :--- |
| `GEMINI_API_KEY` | Yes | Google Gemini API key (server-side only) |
| `GEMINI_MODEL` | Yes | e.g. `gemini-3.5-flash-lite` |
| `GNANI_API_KEY` | Yes | Gnani Prisma v3.0 API key (server-side only) |
| `GNANI_LANGUAGE_CODE` | No | Default `indic-auto` |
| `GNANI_PREFERRED_LANGUAGE` | No | Optional preferred language hint |

### Web (`webapp/.env` / Vercel)
| Variable | Required | Description |
| :--- | :--- | :--- |
| `VITE_API_BASE_URL` | Yes | `https://veggievoice-api.onrender.com` |

---

## 19. Project Folder Structure

```text
VeggieVoiceAI/
├── app/                   # Native Android app (Kotlin + Jetpack Compose)
├── backend/               # FastAPI backend (Gnani Prisma v3.0 + Gemini)
│   ├── main.py
│   ├── requirements.txt
│   ├── .env.example
│   └── tests/
├── webapp/                # Self-contained React + Vite + TypeScript web app
│   ├── public/
│   ├── src/
│   ├── index.html
│   ├── package.json
│   ├── package-lock.json
│   ├── tsconfig.json
│   ├── vite.config.ts
│   ├── vercel.json
│   ├── .env.example
│   └── README.md
├── render.yaml            # Render deployment blueprint
└── README.md
```

---

## 20. Future Improvements

- Cloud-synced user recipe collections across Android and Web.
- Direct Gnani audio upload option in the Web app for browsers without Web Speech API support.
- Nutritional and calorie estimates per serving.

---

## 21. Contributors

- **Sarthak Ankolekar** (`sarthakankolekar-lab`) — Project author & maintainer.
