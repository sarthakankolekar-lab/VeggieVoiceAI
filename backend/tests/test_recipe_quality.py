import json
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from backend.main import app

client = TestClient(app)


def _mock_gemini_response(payload: dict):
    return httpx.Response(
        status_code=200,
        json={"candidates": [{"content": {"parts": [{"text": json.dumps(payload)}]}}]},
        request=httpx.Request("POST", "https://generativelanguage.googleapis.com"),
    )


def test_ingredient_accuracy_marks_unprovided_oil_and_spices_optional(monkeypatch):
    """
    When Gemini mistakenly includes unprovided oil/turmeric/cumin/garlic in matched_ingredients
    or as mandatory ingredients, the backend must NOT claim the user has them: they must be
    marked optional, moved to optional_ingredients and missing_ingredients, and explained via missing_note.
    """
    monkeypatch.setenv("GEMINI_API_KEY", "test-key")
    payload = {
        "recommendations": [
            {
                "id": "aloo_tamatar_masala",
                "name": "Aloo Tamatar Masala",
                "description": "A simple Indian potato and tomato curry.",
                "ingredients": [
                    {"name": "Potato", "quantity": "2 medium"},
                    {"name": "Tomato", "quantity": "1 medium"},
                    {"name": "Onion", "quantity": "1 medium"},
                    {"name": "Chilli Powder", "quantity": "1/2 tsp"},
                    {"name": "Salt", "quantity": "to taste"},
                    {"name": "Water", "quantity": "as required"},
                    {"name": "Oil", "quantity": "1 tbsp"},
                    {"name": "Turmeric", "quantity": "1/4 tsp"},
                    {"name": "Cumin", "quantity": "1/2 tsp"},
                ],
                "steps": [
                    "Wash, peel and chop the potatoes.",
                    "Chop the onion and tomato.",
                    "Heat oil if available.",
                    "Cook onion until soft.",
                    "Add tomato, chilli powder and salt.",
                    "Add potatoes and water.",
                    "Cover and cook until potatoes are soft.",
                    "Mash a few potato pieces to thicken the gravy.",
                ],
                "prep_time_minutes": 5,
                "cooking_time_minutes": 20,
                "difficulty": "EASY",
                "servings": 2,
                "serving_suggestions": "Serve hot with roti or steamed rice.",
                "matched_ingredients": ["Potato", "Tomato", "Onion", "Oil", "Turmeric", "Cumin"],
                "missing_ingredients": [],
            }
        ]
    }

    captured = {}

    async def fake_post(self, url, *, headers=None, json=None):
        captured["prompt"] = json["contents"][0]["parts"][0]["text"]
        captured["temperature"] = json["generationConfig"]["temperature"]
        return _mock_gemini_response(payload)

    with patch("backend.main.httpx.AsyncClient.post", new=fake_post):
        response = client.post(
            "/api/recipes/recommend",
            json={
                "ingredients": ["potato", "tomato", "onion", "chilli powder", "salt"],
                "max_cooking_time_minutes": 30,
            },
        )

    assert response.status_code == 200
    assert captured["temperature"] <= 0.25
    assert "NEVER assume oil, ghee, butter, turmeric, cumin" in captured["prompt"]

    recipe = response.json()["recommendations"][0]
    assert recipe["name"] == "Aloo Tamatar Masala"
    assert recipe["prep_time_minutes"] == 5
    assert recipe["cooking_time_minutes"] == 20
    assert recipe["serving_suggestions"] == "Serve hot with roti or steamed rice."

    # Only actually provided ingredients are in matched_ingredients.
    assert set(recipe["matched_ingredients"]) == {"Potato", "Tomato", "Onion", "Chilli Powder", "Salt"}
    # Unprovided oil, turmeric, cumin must be in missing_ingredients AND optional_ingredients.
    assert set(recipe["missing_ingredients"]) == {"Oil", "Turmeric", "Cumin"}
    opt_names = {item["name"] for item in recipe["optional_ingredients"]}
    assert opt_names == {"Oil", "Turmeric", "Cumin"}
    for ing in recipe["ingredients"]:
        if ing["name"] in {"Oil", "Turmeric", "Cumin"}:
            assert "optional" in ing["quantity"].lower()
    # Water is household water, not flagged as missing or invented.
    assert "Water" not in recipe["missing_ingredients"]
    assert recipe["missing_note"] != ""


def test_cooking_time_limit_filters_out_slow_recipes(monkeypatch):
    monkeypatch.setenv("GEMINI_API_KEY", "test-key")
    payload = {
        "recommendations": [
            {
                "id": "slow_curry",
                "name": "Slow Potato Curry",
                "description": "Takes too long.",
                "ingredients": [{"name": "Potato", "quantity": "2 medium"}],
                "steps": ["Boil potatoes.", "Simmer slowly for a long time."],
                "cooking_time_minutes": 45,
                "difficulty": "MEDIUM",
                "servings": 2,
                "matched_ingredients": ["Potato"],
                "missing_ingredients": [],
            },
            {
                "id": "quick_aloo_fry",
                "name": "Aloo Fry",
                "description": "Quick pan-cooked spiced potatoes.",
                "ingredients": [
                    {"name": "Potato", "quantity": "2 medium"},
                    {"name": "Salt", "quantity": "to taste"},
                ],
                "steps": ["Slice potatoes thinly.", "Cook covered with salt until tender."],
                "prep_time_minutes": 5,
                "cooking_time_minutes": 15,
                "difficulty": "EASY",
                "servings": 2,
                "matched_ingredients": ["Potato", "Salt"],
                "missing_ingredients": [],
            },
        ]
    }

    async def fake_post(self, url, *, headers=None, json=None):
        return _mock_gemini_response(payload)

    with patch("backend.main.httpx.AsyncClient.post", new=fake_post):
        response = client.post(
            "/api/recipes/recommend",
            json={"ingredients": ["potato", "salt"], "max_cooking_time_minutes": 20},
        )

    assert response.status_code == 200
    recs = response.json()["recommendations"]
    assert len(recs) == 1
    assert recs[0]["id"] == "quick_aloo_fry"
    assert recs[0]["cooking_time_minutes"] <= 20


def test_invalid_non_veg_and_unrealistic_recipes_are_rejected(monkeypatch):
    monkeypatch.setenv("GEMINI_API_KEY", "test-key")
    payload = {
        "recommendations": [
            {
                "id": "nonveg_dish",
                "name": "Chicken Potato Curry",
                "description": "Non-vegetarian dish.",
                "ingredients": [
                    {"name": "Chicken", "quantity": "200g"},
                    {"name": "Potato", "quantity": "2 medium"},
                ],
                "steps": ["Cook chicken.", "Add potatoes."],
                "cooking_time_minutes": 20,
                "difficulty": "EASY",
                "servings": 2,
                "matched_ingredients": ["Potato"],
                "missing_ingredients": ["Chicken"],
            },
            {
                "id": "fake_dish",
                "name": "Random Fusion Surprise",
                "description": "Invented dish name.",
                "ingredients": [{"name": "Potato", "quantity": "2 medium"}],
                "steps": ["Chop potatoes.", "Cook potatoes."],
                "cooking_time_minutes": 15,
                "difficulty": "EASY",
                "servings": 2,
                "matched_ingredients": ["Potato"],
                "missing_ingredients": [],
            },
            {
                "id": "no_overlap_dish",
                "name": "Paneer Butter Masala",
                "description": "Uses zero user ingredients.",
                "ingredients": [{"name": "Paneer", "quantity": "200g"}],
                "steps": ["Cube paneer.", "Simmer in gravy."],
                "cooking_time_minutes": 20,
                "difficulty": "MEDIUM",
                "servings": 2,
                "matched_ingredients": [],
                "missing_ingredients": ["Paneer"],
            },
            {
                "id": "too_few_steps",
                "name": "Aloo Tamatar",
                "description": "Incomplete instructions.",
                "ingredients": [{"name": "Potato", "quantity": "2 medium"}],
                "steps": ["Cook everything."],
                "cooking_time_minutes": 15,
                "difficulty": "EASY",
                "servings": 2,
                "matched_ingredients": ["Potato"],
                "missing_ingredients": [],
            },
        ]
    }

    async def fake_post(self, url, *, headers=None, json=None):
        return _mock_gemini_response(payload)

    with patch("backend.main.httpx.AsyncClient.post", new=fake_post):
        response = client.post(
            "/api/recipes/recommend",
            json={"ingredients": ["potato", "tomato"], "max_cooking_time_minutes": 25},
        )

    assert response.status_code == 502
    assert "valid vegetarian recipes" in response.json()["detail"].lower()


def test_excluded_ingredient_blocks_dish_in_understand_endpoint(monkeypatch):
    monkeypatch.setenv("GEMINI_API_KEY", "test-key")
    payload = {
        "reply": "Without onion, you can make Aloo Tamatar.",
        "ingredients": ["Potato", "Tomato"],
        "excluded_ingredients": ["Onion"],
        "preferences": ["Without onion"],
        "cooking_time_minutes": 20,
        "should_recommend": True,
        "recommendations": [
            {
                "id": "aloo_pyaz",
                "name": "Aloo Pyaz Fry",
                "description": "Contains mandatory onion.",
                "ingredients": [
                    {"name": "Potato", "quantity": "2 medium"},
                    {"name": "Onion", "quantity": "1 medium"},
                ],
                "steps": ["Chop potato and onion.", "Cook until tender."],
                "cooking_time_minutes": 15,
                "difficulty": "EASY",
                "servings": 2,
                "matched_ingredients": ["Potato"],
                "missing_ingredients": ["Onion"],
            },
            {
                "id": "aloo_tamatar",
                "name": "Aloo Tamatar",
                "description": "Simple potato and tomato curry without onion.",
                "ingredients": [
                    {"name": "Potato", "quantity": "2 medium"},
                    {"name": "Tomato", "quantity": "2 medium"},
                ],
                "steps": ["Chop potato and tomato.", "Simmer with water until soft."],
                "prep_time_minutes": 5,
                "cooking_time_minutes": 15,
                "difficulty": "EASY",
                "servings": 2,
                "matched_ingredients": ["Potato", "Tomato"],
                "missing_ingredients": [],
            },
        ],
    }

    async def fake_post(self, url, *, headers=None, json=None):
        return _mock_gemini_response(payload)

    with patch("backend.main.httpx.AsyncClient.post", new=fake_post):
        response = client.post(
            "/api/assistant/understand",
            json={"message": "I have potato and tomato, suggest without onion in 20 minutes."},
        )

    assert response.status_code == 200
    recs = response.json()["recommendations"]
    assert len(recs) == 1
    assert recs[0]["id"] == "aloo_tamatar"
