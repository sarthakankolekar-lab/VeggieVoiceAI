import json
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from backend.main import app, _detect_language

client = TestClient(app)


def _mock_gemini_response(payload: dict):
    return httpx.Response(
        status_code=200,
        json={"candidates": [{"content": {"parts": [{"text": json.dumps(payload)}]}}]},
        request=httpx.Request("POST", "https://generativelanguage.googleapis.com"),
    )


def test_detect_language_covers_all_supported_languages_and_hinglish():
    assert _detect_language("I have potato and tomato.")[0] == "en"
    assert _detect_language("मेरे पास आलू, टमाटर और प्याज हैं।")[0] == "hi"
    assert _detect_language("माझ्याकडे बटाटा आणि कांदा आहे.")[0] == "mr"
    assert _detect_language("Mere paas aloo aur tamatar hai.")[0] == "hinglish"
    assert _detect_language("Majhyakade batata aani kanda aahe.")[0] == "mr"
    assert _detect_language("મારી પાસે બટાકા અને ટામેટા છે.")[0] == "gu"
    assert _detect_language("আমার কাছে আলু এবং টমেটো আছে।")[0] == "bn"
    assert _detect_language("என்னிடம் உருளைக்கிழங்கு மற்றும் தக்காளி உள்ளது.")[0] == "ta"
    assert _detect_language("నా దగ్గర బంగాళాదుంప మరియు టమాటా ఉన్నాయి.")[0] == "te"
    assert _detect_language("ನನ್ನ ಬಳಿ ಆಲೂಗಡ್ಡೆ ಮತ್ತು ಟೊಮೇಟೊ ಇದೆ.")[0] == "kn"
    assert _detect_language("എന്റെ കയ്യിൽ ഉരുളക്കിഴങ്ങും തക്കാളിയും ഉണ്ട്.")[0] == "ml"
    assert _detect_language("ਮੇਰੇ ਕੋਲ ਆਲੂ ਅਤੇ ਟਮਾਟਰ ਹਨ।")[0] == "pa"


def test_language_switch_from_hindi_to_english():
    assert _detect_language("How much oil should I add?", fallback_language="hi")[0] == "en"
    assert _detect_language("15 minutes", fallback_language="hi")[0] == "hi"


def test_understand_hindi_preserves_hindi_recipe_and_tts_locale(monkeypatch):
    monkeypatch.setenv("GEMINI_API_KEY", "test-key")
    payload = {
        "reply": "आप आलू टमाटर की सब्ज़ी बना सकते हैं। इसे बनाने में लगभग 20 मिनट लगेंगे।",
        "ingredients": ["आलू", "टमाटर", "प्याज"],
        "excluded_ingredients": [],
        "preferences": [],
        "cooking_time_minutes": 25,
        "should_recommend": True,
        "recommendations": [
            {
                "id": "aloo_tamatar_hi",
                "name": "आलू टमाटर की सब्ज़ी",
                "description": "एक स्वादिष्ट घरेलू आलू और टमाटर की सब्ज़ी।",
                "ingredients": [
                    {"name": "आलू", "quantity": "2 मध्यम"},
                    {"name": "टमाटर", "quantity": "2 मध्यम"},
                    {"name": "प्याज", "quantity": "1 मध्यम"},
                    {"name": "पानी", "quantity": "आवश्यकतानुसार"},
                    {"name": "तेल", "quantity": "1 बड़ा चम्मच"},
                ],
                "steps": [
                    "आलू, टमाटर और प्याज काट लें।",
                    "तेल उपलब्ध हो तो गरम करें और प्याज भूनें।",
                    "टमाटर, आलू और पानी डालकर नरम होने तक पकाएं।",
                ],
                "prep_time_minutes": 5,
                "cooking_time_minutes": 20,
                "difficulty": "EASY",
                "servings": 2,
                "serving_suggestions": "गरमा-गरम रोटी या चावल के साथ परोसें।",
                "matched_ingredients": ["आलू", "टमाटर", "प्याज"],
                "missing_ingredients": [],
            }
        ],
    }

    captured = {}

    async def fake_post(self, url, *, headers=None, json=None):
        captured["prompt"] = json["contents"][0]["parts"][0]["text"]
        return _mock_gemini_response(payload)

    with patch("backend.main.httpx.AsyncClient.post", new=fake_post):
        resp = client.post(
            "/api/assistant/understand",
            json={"message": "मेरे पास आलू, टमाटर और प्याज हैं।"},
        )

    assert resp.status_code == 200
    body = resp.json()
    assert body["detected_language"] == "hi"
    assert body["language_name"] == "Hindi"
    assert body["tts_locale"] == "hi-IN"
    assert "Hindi" in captured["prompt"]
    assert "Do NOT randomly switch to English" in captured["prompt"]
    assert len(body["recommendations"]) == 1
    rec = body["recommendations"][0]
    assert rec["name"] == "आलू टमाटर की सब्ज़ी"
    assert set(rec["matched_ingredients"]) == {"आलू", "टमाटर", "प्याज"}
    assert rec["missing_ingredients"] == ["तेल"]
    assert "वैकल्पिक" in rec["optional_ingredients"][0]["quantity"]


def test_understand_marathi_and_hinglish_responses(monkeypatch):
    monkeypatch.setenv("GEMINI_API_KEY", "test-key")
    mr_payload = {
        "reply": "तुम्ही बटाट्याची भाजी बनवू शकता. ती बनवायला साधारण २० मिनिटे लागतील.",
        "ingredients": ["बटाटा", "कांदा"],
        "excluded_ingredients": [],
        "preferences": [],
        "cooking_time_minutes": 20,
        "should_recommend": True,
        "recommendations": [
            {
                "id": "batata_bhaji_mr",
                "name": "बटाट्याची भाजी",
                "description": "सोपी आणि चविष्ट घरगुती बटाट्याची भाजी.",
                "ingredients": [
                    {"name": "बटाटा", "quantity": "2 मध्यम"},
                    {"name": "कांदा", "quantity": "1 मध्यम"},
                    {"name": "पाणी", "quantity": "गरजेनुसार"},
                ],
                "steps": ["बटाटा आणि कांदा चिरून घ्या.", "पाणी घालून मऊ शिजवा."],
                "prep_time_minutes": 5,
                "cooking_time_minutes": 15,
                "difficulty": "EASY",
                "servings": 2,
                "matched_ingredients": ["बटाटा", "कांदा"],
                "missing_ingredients": [],
            }
        ],
    }

    async def fake_mr(self, url, *, headers=None, json=None):
        return _mock_gemini_response(mr_payload)

    with patch("backend.main.httpx.AsyncClient.post", new=fake_mr):
        mr_resp = client.post(
            "/api/assistant/understand",
            json={"message": "माझ्याकडे बटाटा आणि कांदा आहे."},
        )

    assert mr_resp.status_code == 200
    assert mr_resp.json()["detected_language"] == "mr"
    assert mr_resp.json()["tts_locale"] == "mr-IN"
    assert mr_resp.json()["recommendations"][0]["name"] == "बटाट्याची भाजी"

    hinglish_payload = {
        "reply": "Aap Aloo Tamatar ki sabzi bana sakte hain. Ise banane mein lagbhag 20 minute lagenge.",
        "ingredients": ["Aloo", "Tamatar"],
        "excluded_ingredients": [],
        "preferences": [],
        "cooking_time_minutes": 20,
        "should_recommend": True,
        "recommendations": [],
    }

    captured = {}

    async def fake_hinglish(self, url, *, headers=None, json=None):
        captured["prompt"] = json["contents"][0]["parts"][0]["text"]
        return _mock_gemini_response(hinglish_payload)

    with patch("backend.main.httpx.AsyncClient.post", new=fake_hinglish):
        hl_resp = client.post(
            "/api/assistant/understand",
            json={"message": "Mere paas aloo aur tamatar hai."},
        )

    assert hl_resp.status_code == 200
    assert hl_resp.json()["detected_language"] == "hinglish"
    assert hl_resp.json()["tts_locale"] == "hi-IN"
    assert "HINGLISH" in captured["prompt"]


def test_explain_and_chat_preserve_language_and_switch_dynamically(monkeypatch):
    monkeypatch.setenv("GEMINI_API_KEY", "test-key")
    sample_recipe = {
        "id": "aloo_tamatar",
        "name": "आलू टमाटर की सब्ज़ी",
        "description": "सरल आलू टमाटर करी।",
        "ingredients": [{"name": "आलू", "quantity": "2 मध्यम"}],
        "steps": ["आलू काटें।", "नरम होने तक पकाएं।"],
        "cooking_time_minutes": 20,
        "difficulty": "EASY",
        "servings": 2,
        "matched_ingredients": ["आलू"],
        "missing_ingredients": [],
    }

    captured = {}

    async def fake_explain(self, url, *, headers=None, json=None):
        captured["explain_prompt"] = json["contents"][0]["parts"][0]["text"]
        return _mock_gemini_response({"explanation": "चलिए आलू टमाटर की सब्ज़ी बनाते हैं।"})

    with patch("backend.main.httpx.AsyncClient.post", new=fake_explain):
        exp = client.post("/api/assistant/explain", json={"recipe": sample_recipe, "language": "hi"})
    assert exp.status_code == 200
    assert exp.json()["detected_language"] == "hi"
    assert exp.json()["tts_locale"] == "hi-IN"
    assert "Hindi" in captured["explain_prompt"]

    # Follow-up switches from Hindi to English
    async def fake_chat(self, url, *, headers=None, json=None):
        captured["chat_prompt"] = json["contents"][0]["parts"][0]["text"]
        return _mock_gemini_response({"answer": "Add about half a cup of water.", "next_step_index": 1})

    with patch("backend.main.httpx.AsyncClient.post", new=fake_chat):
        chat = client.post(
            "/api/assistant/chat",
            json={"question": "How much water should I add?", "recipe": sample_recipe, "language": "hi"},
        )
    assert chat.status_code == 200
    assert chat.json()["detected_language"] == "en"
    assert chat.json()["tts_locale"] == "en-IN"
    assert "natural English" in captured["chat_prompt"]
