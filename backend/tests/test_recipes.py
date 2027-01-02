import json
from unittest.mock import AsyncMock, patch

import httpx
from fastapi.testclient import TestClient

from backend.main import app

client = TestClient(app)


def test_recommend_missing_api_key(monkeypatch):
    monkeypatch.delenv("GEMINI_API_KEY", raising=False)
    response = client.post(
        "/api/recipes/recommend",
        json={"ingredients": ["Potato", "Tomato"], "max_cooking_time_minutes": 30},
    )
    assert response.status_code == 503
    assert "GEMINI_API_KEY" in response.json()["detail"]


def test_recommend_success_forwards_ingredients_and_parses_recipes(monkeypatch):
    monkeypatch.setenv("GEMINI_API_KEY", "test-gemini-key")
    monkeypatch.setenv("GEMINI_MODEL", "gemini-2.5-flash")

    captured = {}

    gemini_payload = {
        "recommendations": [
            {
                "id": "aloo_tamatar",
                "name": "Aloo Tamatar",
                "description": "Homestyle potato and tomato curry.",
                "ingredients": [
                    {"name": "Potato", "quantity": "3 medium"},
                    {"name": "Tomato", "quantity": "2 medium"},
                    {"name": "Cumin Seeds", "quantity": "1 tsp"},
                ],
                "steps": [
                    "Heat oil and crackle cumin seeds.",
                    "Cook chopped tomatoes, then simmer cubed potatoes until tender.",
                ],
                "cooking_time_minutes": 25,
                "difficulty": "EASY",
                "servings": 3,
                "matched_ingredients": ["Potato", "Tomato"],
                "missing_ingredients": ["Cumin Seeds"],
            },
            {
                "id": "aloo_tamatar",
                "name": "Aloo Tamatar",
                "description": "Duplicate entry that should be deduplicated.",
                "ingredients": [{"name": "Potato", "quantity": "2 medium"}],
                "steps": ["Cook potatoes."],
                "cooking_time_minutes": 20,
                "difficulty": "EASY",
                "servings": 2,
                "matched_ingredients": ["Potato"],
                "missing_ingredients": [],
            },
        ]
    }

    async def fake_post(self, url, *, headers=None, json=None):
        captured["url"] = url
        captured["headers"] = headers
        captured["json"] = json
        return httpx.Response(
            status_code=200,
            json={
                "candidates": [
                    {
                        "content": {
                            "parts": [{"text": json_module_dumps(gemini_payload)}]
                        }
                    }
                ]
            },
            request=httpx.Request("POST", url),
        )

    json_module_dumps = json.dumps

    with patch("backend.main.httpx.AsyncClient.post", new=fake_post):
        response = client.post(
            "/api/recipes/recommend",
            json={"ingredients": ["Potato", "Tomato"], "max_cooking_time_minutes": 30},
        )

    assert response.status_code == 200
    body = response.json()
    assert body["model"] == "gemini-2.5-flash"
    assert len(body["recommendations"]) == 1

    recipe = body["recommendations"][0]
    assert recipe["id"] == "aloo_tamatar"
    assert recipe["name"] == "Aloo Tamatar"
    assert recipe["cooking_time_minutes"] == 25
    assert recipe["difficulty"] == "EASY"
    assert recipe["servings"] == 3
    assert recipe["matched_ingredients"] == ["Potato", "Tomato"]
    assert recipe["missing_ingredients"] == ["Cumin Seeds"]

    assert "gemini-2.5-flash:generateContent" in captured["url"]
    assert captured["headers"]["x-goog-api-key"] == "test-gemini-key"
    prompt_text = captured["json"]["contents"][0]["parts"][0]["text"]
    assert "Potato, Tomato" in prompt_text
    assert "30 minutes" in prompt_text


def test_recommend_allows_direct_dish_name_fallback_when_entered_in_ingredients(monkeypatch):
    monkeypatch.setenv("GEMINI_API_KEY", "test-gemini-key")
    gemini_payload = {
        "recommendations": [
            {
                "id": "pav_bhaji",
                "name": "Pav Bhaji",
                "description": "Spiced mashed vegetable curry served with buttered pav.",
                "ingredients": [
                    {"name": "Potato", "quantity": "3 medium"},
                    {"name": "Green Peas", "quantity": "1/2 cup"},
                    {"name": "Pav Buns", "quantity": "4"},
                ],
                "steps": [
                    "Boil and mash potatoes and green peas.",
                    "Simmer with pav bhaji masala and serve with toasted pav.",
                ],
                "cooking_time_minutes": 25,
                "difficulty": "EASY",
                "servings": 2,
                "matched_ingredients": [],
                "missing_ingredients": [],
            }
        ]
    }

    async def fake_post(self, url, *, headers=None, json=None):
        return httpx.Response(
            status_code=200,
            json={"candidates": [{"content": {"parts": [{"text": json_module_dumps(gemini_payload)}]}}] },
            request=httpx.Request("POST", url),
        )

    json_module_dumps = json.dumps

    with patch("backend.main.httpx.AsyncClient.post", new=fake_post):
        response = client.post(
            "/api/recipes/recommend",
            json={"ingredients": ["pav bhaji"], "max_cooking_time_minutes": 30},
        )

    assert response.status_code == 200
    body = response.json()
    assert len(body["recommendations"]) == 1
    assert body["recommendations"][0]["name"] == "Pav Bhaji"
    assert body["recommendations"][0]["ingredients"][0]["quantity"] == "3 medium"


def test_recommend_handles_full_dish_sentence_when_sent_as_single_item(monkeypatch):
    monkeypatch.setenv("GEMINI_API_KEY", "test-gemini-key")
    gemini_payload = {
        "recommendations": [
            {
                "id": "palak_paneer",
                "name": "Palak Paneer",
                "description": "Creamy spinach curry with paneer cubes.",
                "ingredients": [
                    {"name": "Spinach", "quantity": "250 g"},
                    {"name": "Paneer", "quantity": "200 g"},
                ],
                "steps": [
                    "Blanch and blend spinach.",
                    "Simmer with spices and paneer cubes.",
                ],
                "cooking_time_minutes": 25,
                "difficulty": "EASY",
                "servings": 3,
                "matched_ingredients": [],
                "missing_ingredients": [],
            }
        ]
    }

    async def fake_post(self, url, **kwargs):
        return httpx.Response(
            status_code=200,
            json={"candidates": [{"content": {"parts": [{"text": json.dumps(gemini_payload)}]}}] },
            request=httpx.Request("POST", url),
        )

    with patch("backend.main.httpx.AsyncClient.post", new=fake_post):
        response = client.post(
            "/api/recipes/recommend",
            json={
                "ingredients": ["i want to prepare the palak panner tell me how to make it"],
                "max_cooking_time_minutes": 30,
            },
        )

    assert response.status_code == 200
    body = response.json()
    assert len(body["recommendations"]) == 1
    assert body["recommendations"][0]["name"] == "Palak Paneer"


def test_recommend_handles_meal_category_query(monkeypatch):
    monkeypatch.setenv("GEMINI_API_KEY", "test-gemini-key")
    gemini_payload = {
        "recommendations": [
            {
                "id": "kanda_poha",
                "name": "Kanda Poha",
                "description": "Light evening flattened rice snack with onions and peanuts.",
                "ingredients": [
                    {"name": "Poha", "quantity": "1.5 cups"},
                    {"name": "Onion", "quantity": "1 medium"},
                ],
                "steps": [
                    "Rinse poha and drain.",
                    "Saute onions and peanuts, then toss poha with turmeric and salt.",
                ],
                "cooking_time_minutes": 15,
                "difficulty": "EASY",
                "servings": 2,
                "matched_ingredients": [],
                "missing_ingredients": [],
            }
        ]
    }

    async def fake_post(self, url, **kwargs):
        return httpx.Response(
            status_code=200,
            json={"candidates": [{"content": {"parts": [{"text": json.dumps(gemini_payload)}]}}] },
            request=httpx.Request("POST", url),
        )

    with patch("backend.main.httpx.AsyncClient.post", new=fake_post):
        response = client.post(
            "/api/recipes/recommend",
            json={"ingredients": ["Evening reciepes"], "max_cooking_time_minutes": 30},
        )

    assert response.status_code == 200
    body = response.json()
    assert len(body["recommendations"]) == 1
    assert body["recommendations"][0]["name"] == "Kanda Poha"


def test_recommend_invalid_gemini_json(monkeypatch):
    monkeypatch.setenv("GEMINI_API_KEY", "test-gemini-key")

    mock_response = httpx.Response(
        status_code=200,
        json={
            "candidates": [
                {"content": {"parts": [{"text": "not valid json {{"}]}}
            ]
        },
        request=httpx.Request("POST", "https://generativelanguage.googleapis.com"),
    )

    with patch("backend.main.httpx.AsyncClient.post", new=AsyncMock(return_value=mock_response)):
        response = client.post(
            "/api/recipes/recommend",
            json={"ingredients": ["Potato"], "max_cooking_time_minutes": 20},
        )

    assert response.status_code == 502
    assert "invalid recipe response" in response.json()["detail"].lower()


def test_recommend_rate_limit_and_auth_failure_do_not_leak_key(monkeypatch):
    monkeypatch.setenv("GEMINI_API_KEY", "secret-gemini-key-999")

    rate_limit_resp = httpx.Response(
        status_code=429,
        json={"error": {"message": "Quota exceeded"}},
        request=httpx.Request("POST", "https://generativelanguage.googleapis.com"),
    )
    with patch("backend.main.httpx.AsyncClient.post", new=AsyncMock(return_value=rate_limit_resp)):
        resp_429 = client.post(
            "/api/recipes/recommend",
            json={"ingredients": ["Paneer"], "max_cooking_time_minutes": 20},
        )
    assert resp_429.status_code == 429
    assert "rate limit" in resp_429.json()["detail"].lower()

    auth_resp = httpx.Response(
        status_code=403,
        json={"error": {"message": "API key not valid"}},
        request=httpx.Request("POST", "https://generativelanguage.googleapis.com"),
    )
    with patch("backend.main.httpx.AsyncClient.post", new=AsyncMock(return_value=auth_resp)):
        resp_auth = client.post(
            "/api/recipes/recommend",
            json={"ingredients": ["Paneer"], "max_cooking_time_minutes": 20},
        )
    assert resp_auth.status_code == 502
    assert "secret-gemini-key-999" not in resp_auth.text
    assert "authentication failed" in resp_auth.json()["detail"].lower()
