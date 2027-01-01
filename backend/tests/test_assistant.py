import json
from unittest.mock import AsyncMock, patch

import httpx
from fastapi.testclient import TestClient

from backend.main import app

client = TestClient(app)

SAMPLE_RECIPE = {
    "id": "aloo_tamatar",
    "name": "Aloo Tamatar",
    "description": "Homestyle potato and tomato curry.",
    "ingredients": [
        {"name": "Potato", "quantity": "3 medium"},
        {"name": "Tomato", "quantity": "2 medium"},
        {"name": "Oil", "quantity": "2 tbsp"},
    ],
    "steps": [
        "Heat oil in a pan and crackle cumin seeds.",
        "Add chopped tomatoes and cook until soft.",
        "Add potatoes and water, then simmer until tender.",
    ],
    "cooking_time_minutes": 20,
    "difficulty": "EASY",
    "servings": 3,
    "matched_ingredients": ["Potato", "Tomato"],
    "missing_ingredients": ["Oil"],
}


def test_understand_missing_api_key(monkeypatch):
    monkeypatch.delenv("GEMINI_API_KEY", raising=False)
    response = client.post(
        "/api/assistant/understand",
        json={"message": "I have potatoes and tomatoes"},
    )
    assert response.status_code == 503
    assert "GEMINI_API_KEY" in response.json()["detail"]


def test_understand_success_tracks_context_and_returns_dishes(monkeypatch):
    monkeypatch.setenv("GEMINI_API_KEY", "test-key")
    monkeypatch.setenv("GEMINI_MODEL", "gemini-2.5-flash")

    gemini_payload = {
        "reply": "Got it! Without onion and within 15 minutes, you can try Aloo Tamatar.",
        "ingredients": ["Potato", "Tomato", "Capsicum"],
        "excluded_ingredients": ["Onion"],
        "preferences": ["Without onion"],
        "cooking_time_minutes": 15,
        "should_recommend": True,
        "recommendations": [
            {**SAMPLE_RECIPE, "cooking_time_minutes": 15},
            {**SAMPLE_RECIPE, "cooking_time_minutes": 15, "description": "Duplicate should be removed"},
        ],
    }

    captured = {}

    async def fake_post(self, url, *, headers=None, json=None):
        captured["prompt"] = json["contents"][0]["parts"][0]["text"]
        return httpx.Response(
            status_code=200,
            json={"candidates": [{"content": {"parts": [{"text": __import__("json").dumps(gemini_payload)}]}}]},
            request=httpx.Request("POST", url),
        )

    with patch("backend.main.httpx.AsyncClient.post", new=fake_post):
        response = client.post(
            "/api/assistant/understand",
            json={
                "message": "I also have capsicum, without onion, only 15 minutes.",
                "current_ingredients": ["Potato", "Tomato", "Onion"],
                "current_cooking_time_minutes": 20,
                "conversation_history": [
                    {"role": "user", "text": "I have potato, tomato and onion."}
                ],
            },
        )

    assert response.status_code == 200
    body = response.json()
    assert body["ingredients"] == ["Potato", "Tomato", "Capsicum"]
    assert body["excluded_ingredients"] == ["Onion"]
    assert body["cooking_time_minutes"] == 15
    assert body["should_recommend"] is True
    assert len(body["recommendations"]) == 1
    assert "Potato, Tomato, Onion" in captured["prompt"]
    assert "I also have capsicum" in captured["prompt"]


def test_explain_recipe_success(monkeypatch):
    monkeypatch.setenv("GEMINI_API_KEY", "test-key")
    payload = {"explanation": "Let's make Aloo Tamatar. Heat two tablespoons of oil first."}
    mock_resp = httpx.Response(
        status_code=200,
        json={"candidates": [{"content": {"parts": [{"text": json.dumps(payload)}]}}]},
        request=httpx.Request("POST", "https://generativelanguage.googleapis.com"),
    )

    with patch("backend.main.httpx.AsyncClient.post", new=AsyncMock(return_value=mock_resp)):
        response = client.post(
            "/api/assistant/explain",
            json={"recipe": SAMPLE_RECIPE, "user_ingredients": ["Potato", "Tomato"]},
        )

    assert response.status_code == 200
    assert "Aloo Tamatar" in response.json()["explanation"]


def test_chat_about_recipe_clamps_next_step_index(monkeypatch):
    monkeypatch.setenv("GEMINI_API_KEY", "test-key")
    payload = {
        "answer": "Next, add chopped tomatoes and cook until soft.",
        "next_step_index": 99,
    }
    mock_resp = httpx.Response(
        status_code=200,
        json={"candidates": [{"content": {"parts": [{"text": json.dumps(payload)}]}}]},
        request=httpx.Request("POST", "https://generativelanguage.googleapis.com"),
    )

    with patch("backend.main.httpx.AsyncClient.post", new=AsyncMock(return_value=mock_resp)):
        response = client.post(
            "/api/assistant/chat",
            json={
                "question": "What should I do next?",
                "recipe": SAMPLE_RECIPE,
                "current_step_index": 0,
            },
        )

    assert response.status_code == 200
    body = response.json()
    assert "tomatoes" in body["answer"].lower()
    assert body["next_step_index"] == 2


def test_understand_direct_dish_request_always_returns_recommendations(monkeypatch):
    monkeypatch.setenv("GEMINI_API_KEY", "test-key")
    gemini_payload = {
        "reply": "Here is Maggi Noodles. Tap the card to view steps or start Live Cooking.",
        "ingredients": ["Maggi noodles", "Water"],
        "excluded_ingredients": [],
        "preferences": [],
        "cooking_time_minutes": 10,
        "should_recommend": False,  # even if Gemini forgets to set True
        "recommendations": [
            {
                **SAMPLE_RECIPE,
                "name": "Maggi Noodles",
                "cooking_time_minutes": 6,
                "ingredients": [
                    {"name": "Maggi noodles", "quantity": "1 packet"},
                    {"name": "Water", "quantity": "1.5 cups"},
                ],
                "steps": [
                    "Boil 1.5 cups water in a pan on medium heat for 2 minutes.",
                    "Add Maggi noodles and tastemaker, cook on medium heat for 3 minutes until soft.",
                ],
            }
        ],
    }
    captured = {}

    async def fake_post(url, **kwargs):
        captured["prompt"] = kwargs["json"]["contents"][0]["parts"][0]["text"]
        return httpx.Response(
            status_code=200,
            json={"candidates": [{"content": {"parts": [{"text": json.dumps(gemini_payload)}]}}]},
            request=httpx.Request("POST", url),
        )

    with patch("backend.main.httpx.AsyncClient.post", side_effect=fake_post):
        response = client.post(
            "/api/assistant/understand",
            json={"message": "how to make maggi"},
        )

    assert response.status_code == 200
    body = response.json()
    assert body["should_recommend"] is True
    assert len(body["recommendations"]) == 1
    assert body["recommendations"][0]["name"] == "Maggi Noodles"
    assert "NEVER dump or read out the entire recipe inside `reply`" in captured["prompt"]

