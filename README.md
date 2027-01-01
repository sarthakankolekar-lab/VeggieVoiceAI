# VeggieVoice AI 🎙️🍲

> **A voice-first, multilingual Indian vegetarian cooking assistant for Android** — speak naturally about what's in your kitchen, get authentic ingredient-accurate dish recommendations, hear recipes explained aloud, and cook hands-free step-by-step with smart timers and real phone alarms.

![Platform](https://img.shields.io/badge/Platform-Android%20(API%2026--37)-3DDC84?logo=android&logoColor=white)
![Language](https://img.shields.io/badge/Kotlin-2.2.10-7F52FF?logo=kotlin&logoColor=white)
![UI](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![Backend](https://img.shields.io/badge/FastAPI-Render-009688?logo=fastapi&logoColor=white)
![STT](https://img.shields.io/badge/STT-Gnani%20Prisma%20v3.0-FF6F00)
![LLM](https://img.shields.io/badge/AI-Google%20Gemini-8E75B2?logo=googlegemini&logoColor=white)
![Tests](https://img.shields.io/badge/Tests-55%20Passing-2E7D32)

**Live Backend:** `https://veggievoice-api.onrender.com` · **Health Check:** [`/health`](https://veggievoice-api.onrender.com/health)

---

## 💡 The Problem & Solution

When your hands are wet, oily, or busy over a hot stove, typing ingredients or scrolling through tiny recipe blogs is frustrating — especially for Indian home cooks who naturally switch between English, Hindi, Marathi, Hinglish, and regional languages.

**VeggieVoice AI** turns your Android phone into a calm, hands-free kitchen companion:
1. **Speak naturally** — *"I have potatoes, tomatoes and onions. Suggest something I can cook in 20 minutes."* or *"माझ्याकडे बटाटा आणि कांदा आहे."*
2. **AI understands context** — remembers ingredients, exclusions (*"without onion"*), preferences, and time changes (*"actually only 15 minutes"*).
3. **See & pick authentic dish cards** — 3–5 realistic Indian vegetarian dishes (never inventing unavailable mandatory oil/spices).
4. **Hear the recipe & ask follow-ups** — *"Explain This Recipe"*, *"Can I skip garlic?"*, *"How much water should I add?"*
5. **Cook live, hands-free** — tap-to-confirm prep steps (wash & chop), adjustable/typable cooking timers, and a real looping phone alarm that rings in both foreground and background until you tap **Yes, Go to Next Step** or add more time.

---

## ✨ Key Features

### 1. Voice-First Conversational Assistant
- **Gnani Prisma v3.0 STT** (`indic-auto`) with thread-safe WAV recording (`WavAudioRecorder`).
- Prominent microphone control with clear **Listening**, **Thinking / Processing**, and **Speaking** states.
- Multi-turn session memory for additions (*"I also have capsicum"*), exclusions (*"no garlic"*), and time edits.
- Direct dish requests (*"how to make maggi"*, *"tell me the recipe of poha"*) return structured selectable dish cards with a short spoken reply instead of dumping a long text monologue.
- **Dish Recommender** remains accessible for quick manual ingredient entry and time selection whenever you prefer tapping.

### 2. Ingredient-Accurate Indian Recipes
- Deterministic backend validation (`_sanitize_and_validate_recipes`) guarantees:
  - Uses **only** ingredients you explicitly provided (plus water) as mandatory.
  - Unprovided pantry staples (oil, ghee, turmeric, cumin, ginger, garlic, etc.) are clearly marked **optional / only if available** and listed under `missing_ingredients`.
  - Strict enforcement of maximum cooking time (`prep_time_minutes + cooking_time_minutes <= limit`).
  - Authentic vegetarian dishes only (rejects non-veg items and unrealistic names).
  - Full recipe metadata: description, prep/cook time, difficulty, quantities, numbered steps, serving suggestions, and missing-ingredient notes.

### 3. Automatic Multilingual Detection & Voice Output
- Automatically detects and replies in the user's language — **no manual language picker required** — and adapts dynamically if the user switches languages mid-conversation.
- Supports **Android's built-in TextToSpeech** (free, no paid TTS APIs) with automatic locale switching, Devanagari danda sentence splitting, and graceful fallback notices when a device lacks an installed voice pack.
- Full playback controls (**Play**, **Pause**, **Resume**, and a global **Stop Speaking** bar that immediately stops TTS without interrupting cooking timers).

| Language | Code | TTS Locale |
| :--- | :--- | :--- |
| English | `en` | `en-IN` |
| Hindi | `hi` | `hi-IN` |
| Marathi | `mr` | `mr-IN` |
| Gujarati | `gu` | `gu-IN` |
| Bengali | `bn` | `bn-IN` |
| Tamil | `ta` | `ta-IN` |
| Telugu | `te` | `te-IN` |
| Kannada | `kn` | `kn-IN` |
| Malayalam | `ml` | `ml-IN` |
| Punjabi | `pa` | `pa-IN` |
| Hinglish | `hinglish` | `hi-IN` |

### 4. Live Cooking Mode (Prep Steps + Adjustable Timers + Real Alarms)
- **Auto-generated Prep Steps (`PrepSteps.kt`)**: builds wash & chop steps from the recipe's fresh produce list (skipping processed ingredients and duplicates). Prep steps show a clean **"Prep"** badge and a single **"Yes, done"** button — no unnecessary timer.
- **Smart Cooking Timers (`CookingTimerModels.kt`)**: real cooking/waiting steps (heat/temper, sauté, add spices, simmer, steam, pressure cook, rest, etc.) display a recommended Indian home-cooking duration with **full user control**:
  - Timers **never auto-start**, so you can review or adjust first.
  - **Typable `Min` : `Sec` input boxes** on their own full-width row with **`-1m` / `+1m`** buttons underneath, plus quick chips (`30s`, `1 min`, `2 min`, `3 min`, `5 min`, `10 min`).
  - Inline **`Edit Time`** while a timer is running, and a **`Custom`** extension option when the alarm rings.
  - Supports **pause, resume, cancel**, multiple concurrent timers, and duplicate prevention.
- **Reliable Foreground & Background Alarms**:
  - Scheduled via Android `AlarmManager` with automatic exact-alarm fallback (`setAndAllowWhileIdle`).
  - Plays a controllable looping `USAGE_ALARM` ringtone + repeating vibration + high-priority silent notification (`veggievoice_cooking_timers_v2` channel so Android never plays a second unstoppable notification sound).
  - Tapping **Yes, Go to Next Step**, **Stop Alarm**, **+1/+2/+5 min**, or **Stop Cooking** immediately silences the ringtone, stops vibration, cancels pending broadcasts, and clears notifications (`markDismissed` / `clearDismissed` prevents stale broadcasts from re-ringing).
- **Hands-Free Voice Commands** (English, Hindi, Marathi, Hinglish):
  - *"Yes" / "Done" / "हो" / "हां"*, *"Repeat"*, *"Go back"*, *"Pause cooking"*, *"Continue cooking"*, *"Stop cooking"*, *"Set a timer for 3 minutes"*, *"How much time is left?"*, plus natural recipe Q&A powered by Gemini.
- **Session Persistence**: cooking progress and active timers survive screen rotation and navigation via `CookingSessionStorage`.

### 5. Offline Fallback & Stability
- **12 built-in Indian vegetarian recipes** (`LocalRecipeRepository.kt`) + local ingredient/time/exclusion parsing (`LocalCookingAssistantFallback` with English, Hindi, and Marathi Devanagari support) keep the app working when offline or while Render cold-starts.
- **Favourites** persisted locally via `SavedRecipesRepository`.
- **Race-safe state management** (`conversationGeneration` + job cancellation) prevents stale network/STT responses from overwriting a fresh chat after tapping **New Chat**.

---

## 🏗️ Architecture

```mermaid
flowchart LR
    subgraph Android["Android App (Kotlin + Jetpack Compose)"]
        UI["Screens & Components<br/>Home · Results · Details · Saved · Live Cooking"]
        VM["VeggieVoiceViewModel<br/>State · Session · Generation Guards"]
        TTS["TtsController<br/>Built-in Android TTS (11 locales)"]
        REC["WavAudioRecorder<br/>Thread-safe WAV Capture"]
        TIMER["Live Cooking Engine<br/>PrepSteps · Parser · AlarmManager · Ringtone"]
        LOCAL["Offline Fallback<br/>12 Local Recipes · Saved Favourites"]
    end

    subgraph Backend["FastAPI Gateway (Render)"]
        API["backend/main.py<br/>Validation · Multilingual Detection · Prompting"]
    end

    subgraph Cloud["External AI Services (Keys Server-Side Only)"]
        GNANI["Gnani Prisma v3.0 STT<br/>(api.vachana.ai/stt/v3)"]
        GEMINI["Google Gemini API<br/>(gemini-3.5-flash-lite)"]
    end

    UI <--> VM
    VM --> TTS
    REC --> VM
    VM <--> TIMER
    VM <--> LOCAL
    VM <-->|"HTTPS JSON / Multipart WAV"| API
    API <-->|"GNANI_API_KEY"| GNANI
    API <-->|"GEMINI_API_KEY"| GEMINI
```

---

## 🛠️ Tech Stack

| Layer | Technology |
| :--- | :--- |
| **Android App** | Kotlin `2.2.10`, Jetpack Compose (BOM `2026.02.01`), Material 3, Activity Compose `1.13.0`, Lifecycle `2.11.1`, `minSdk 26`, `targetSdk 37`, `compileSdk 37` |
| **Voice Input** | `AudioRecord` (`WavAudioRecorder`) → Gnani Prisma v3.0 (`indic-auto`) |
| **Voice Output** | Android `TextToSpeech` (free, on-device voices) |
| **Timers & Alarms** | Android `AlarmManager` (`setExactAndAllowWhileIdle` + fallback), `BroadcastReceiver`, `RingtoneManager` (`USAGE_ALARM`), `VibratorManager`, `NotificationCompat` |
| **Backend API** | Python, FastAPI `>=0.115.0`, Uvicorn `>=0.30.0`, HTTPX `>=0.27.0`, Pydantic v2, `python-dotenv`, `python-multipart` |
| **AI Model** | Google Gemini API (configured on Render via `GEMINI_MODEL=gemini-3.5-flash-lite`; local default `gemini-2.5-flash`) |
| **Hosting** | Render (`render.yaml`, free web service tier) |
| **Testing** | JUnit 4 (Android JVM tests) + `pytest` (FastAPI endpoint & quality tests) |

---

## 🔌 Backend API Endpoints

All API keys remain **exclusively on the server** — the Android client only stores `BACKEND_BASE_URL`.

| Method | Endpoint | Purpose |
| :--- | :--- | :--- |
| `GET` | `/health` | Health check, STT provider, active Gemini model, and key-configured booleans (never exposes keys) |
| `POST` | `/api/stt/transcribe` | Forwards WAV audio to Gnani Prisma v3.0 and returns transcript + detected language |
| `POST` | `/api/recipes/recommend` | Ingredient-accurate Indian vegetarian recipe recommendations with strict time limit |
| `POST` | `/api/assistant/understand` | Multi-turn conversational turn: extracts ingredients/exclusions/preferences/time, replies concisely, and returns dish cards |
| `POST` | `/api/assistant/explain` | Generates a detailed, TTS-friendly walkthrough of the selected recipe |
| `POST` | `/api/assistant/chat` | Answers live cooking follow-up questions with recipe, step, and active-timer context |

---

## 📂 Project Structure

```text
VeggieVoiceAI/
├── app/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── java/com/veggievoice/ai/
│       │   │   ├── MainActivity.kt
│       │   │   ├── audio/
│       │   │   │   ├── LanguageUtils.kt
│       │   │   │   ├── TtsController.kt
│       │   │   │   └── WavAudioRecorder.kt
│       │   │   ├── cooking/
│       │   │   │   ├── CookingAlarmScheduler.kt
│       │   │   │   ├── CookingSessionStorage.kt
│       │   │   │   ├── CookingTimerAlarmReceiver.kt
│       │   │   │   ├── CookingTimerModels.kt
│       │   │   │   └── PrepSteps.kt
│       │   │   ├── data/
│       │   │   │   ├── model/
│       │   │   │   └── repository/
│       │   │   ├── navigation/
│       │   │   │   ├── AppScreen.kt
│       │   │   │   └── VeggieVoiceApp.kt
│       │   │   ├── ui/
│       │   │   │   ├── components/
│       │   │   │   ├── screens/
│       │   │   │   │   ├── HomeScreen.kt
│       │   │   │   │   ├── RecipeResultsScreen.kt
│       │   │   │   │   ├── RecipeDetailsScreen.kt
│       │   │   │   │   ├── SavedRecipesScreen.kt
│       │   │   │   │   └── LiveCookingScreen.kt
│       │   │   │   └── theme/
│       │   │   └── viewmodel/
│       │   │       └── VeggieVoiceViewModel.kt
│       │   └── res/
│       └── test/java/com/veggievoice/ai/
│           ├── CookingAssistantTest.kt
│           ├── ExampleUnitTest.kt
│           ├── LiveCookingModeTest.kt
│           ├── RecipeMatcherAndViewModelTest.kt
│           └── StabilityAndBugFixTest.kt
├── backend/
│   ├── main.py
│   ├── requirements.txt
│   ├── .env.example
│   └── tests/
│       ├── test_assistant.py
│       ├── test_multilingual.py
│       ├── test_recipe_quality.py
│       ├── test_recipes.py
│       └── test_stt.py
├── gradle/libs.versions.toml
├── render.yaml
└── README.md
```

---

## 🚀 Setup & Running Locally

### Android App
1. Open the repository root in **Android Studio**.
2. Wait for Gradle Sync (requires JDK 11+ / Android Studio bundled JBR; `compileSdk` & `targetSdk` 37).
3. The app is pre-configured to use the deployed Render backend:
   ```kotlin
   buildConfigField("String", "BACKEND_BASE_URL", "\"https://veggievoice-api.onrender.com\"")
   ```
4. Connect a physical Android device (API 26+) or emulator, grant **Microphone** (and **Notifications** on Android 13+) when prompted, and click **Run** (or run from terminal):
   ```powershell
   .\gradlew.bat :app:assembleDebug
   ```
5. To point at a local backend instead, update `BACKEND_BASE_URL` in `app/build.gradle.kts` (e.g., `http://10.0.2.2:8000` for Android Emulator).

### FastAPI Backend (Local)
```bash
pip install -r backend/requirements.txt
cp backend/.env.example backend/.env
# Fill in GEMINI_API_KEY, GEMINI_MODEL, and GNANI_API_KEY inside backend/.env
uvicorn backend.main:app --host 0.0.0.0 --port 8000 --reload
```

### Deploy Backend on Render
The repository includes [`render.yaml`](render.yaml) ready for Render Blueprint deployment. Set these environment variables in your Render dashboard:
- `GEMINI_API_KEY` — Google Gemini API key (secret)
- `GEMINI_MODEL` — e.g., `gemini-3.5-flash-lite`
- `GNANI_API_KEY` — Gnani Prisma v3.0 API key (secret)
- `GNANI_LANGUAGE_CODE` — `indic-auto`

---

## 🧪 Testing & Verification

All **55 automated tests** pass cleanly (no API keys required — external calls are mocked):

### Backend Tests (`pytest` — 23 passed)
```bash
python -m pytest backend/tests -v
```
Covers:
- `test_stt.py` (5): health check, missing key, empty audio, auth error redaction, Prisma v3.0 forwarding
- `test_recipes.py` (4): missing key, Gemini parsing, invalid JSON, rate-limit/auth error redaction
- `test_recipe_quality.py` (4): optional pantry staples, time limits, non-veg/unrealistic rejection, exclusions
- `test_multilingual.py` (5): 10-language + Hinglish detection, dynamic Hindi ↔ English switching, localized recipes & TTS locales
- `test_assistant.py` (5): multi-turn context, explain walkthrough, step-index clamping, direct recipe requests always returning dish cards

### Android Unit Tests & Build (JUnit 4 — 32 passed)
```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```
Covers:
- `CookingAssistantTest` (10)
- `RecipeMatcherAndViewModelTest` (10)
- `LiveCookingModeTest` (7): prep steps generation, `needsTimer` (including accented `Sauté`), manual timer start, typable custom durations, pause/resume/reconcile, foreground alarm trigger & unconditional stop/cancel on **Yes**, multilingual guidance
- `StabilityAndBugFixTest` (4): **Stop Speaking** independence from timers, idempotent **New Chat** reset preserving favourites, concurrency safety
- `ExampleUnitTest` (1)

---

## 🎤 Quick Hackathon Demo Flow (60 Seconds)

1. **Tap the Mic (English or Marathi/Hindi):** *"I have potatoes, tomatoes and onions. Suggest something in 20 minutes."*
2. **Show Dish Cards:** View authentic Indian veg dishes with time, difficulty, and matched/optional ingredients.
3. **Modify by Voice:** *"Actually, I only have 15 minutes and no garlic."* — watch context & dishes update.
4. **Open Recipe Details → Explain This Recipe:** Hear the assistant speak aloud in the detected language; tap **Stop Speaking** to demonstrate instant control.
5. **Tap Start Live Cooking:**
   - Walk through a **Prep step** (*Wash / Chop*) → tap **Yes, done** (no unnecessary timer).
   - On a **Cooking step**, type a custom time (e.g., `0` min `10` sec) in the **Min : Sec** boxes and tap **Start**.
   - Let the real alarm ring & vibrate → tap **Yes, Go to Next Step** (alarm silences immediately, next step is read aloud).
   - Ask a live follow-up: *"Can I add more chilli?"*

---

## 🔒 Permissions & Security

- **API keys are never bundled in the APK** — all Gnani & Gemini calls go through `backend/main.py`. `.env`, `local.properties`, and keystores are excluded in `.gitignore`.
- **Android Permissions** (`AndroidManifest.xml`):
  - `RECORD_AUDIO` — voice input for Gnani STT
  - `INTERNET` — communicating with the Render backend
  - `POST_NOTIFICATIONS` — cooking timer completion alerts (Android 13+)
  - `SCHEDULE_EXACT_ALARM` — exact timer alarms with graceful fallback when restricted
  - `VIBRATE` — alarm vibration feedback

---

## ⚠️ Known Limitations & Roadmap

- **On-device TTS voice packs:** Regional language speech (Hindi, Marathi, etc.) depends on the voice packs installed in Android's Google TTS settings; if missing, the app notifies the user and falls back gracefully without crashing.
- **Render free tier cold starts:** The first cloud request after inactivity may take 25–60 seconds; the app automatically falls back to its 12 local recipes if the backend is temporarily unreachable.
- **Future ideas:** Voice-driven ingredient inventory tracking, step photos/videos, calorie & nutrition breakdown, and Wear OS timer mirroring.

---

*Built with Kotlin, Jetpack Compose, FastAPI, Google Gemini, and Gnani Prisma v3.0.*
