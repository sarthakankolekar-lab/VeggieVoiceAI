import os
from unittest.mock import AsyncMock, patch

import httpx
from fastapi.testclient import TestClient

from backend.main import GNANI_STT_ENDPOINT, app

client = TestClient(app)


def test_health_endpoint():
    response = client.get("/health")
    assert response.status_code == 200
    body = response.json()
    assert body["status"] == "ok"
    assert body["stt_provider"] == "gnani-prisma-v3.0"
    assert "gemini_model" in body
    assert "gemini_api_key_configured" in body


def test_transcribe_missing_api_key(monkeypatch):
    monkeypatch.delenv("GNANI_API_KEY", raising=False)
    response = client.post(
        "/api/stt/transcribe",
        files={"audio_file": ("test.wav", b"RIFFfakewav", "audio/wav")},
    )
    assert response.status_code == 503
    assert "GNANI_API_KEY" in response.json()["detail"]


def test_transcribe_empty_audio(monkeypatch):
    monkeypatch.setenv("GNANI_API_KEY", "secret-test-key")
    response = client.post(
        "/api/stt/transcribe",
        files={"audio_file": ("empty.wav", b"", "audio/wav")},
    )
    assert response.status_code == 400


def test_transcribe_gnani_auth_error_does_not_leak_key(monkeypatch):
    monkeypatch.setenv("GNANI_API_KEY", "super-secret-key-123")

    mock_response = httpx.Response(
        status_code=401,
        json={"success": False, "error": {"type": "unauthorized_error", "message": "Invalid X-API-Key-ID"}},
        request=httpx.Request("POST", GNANI_STT_ENDPOINT),
    )

    with patch("backend.main.httpx.AsyncClient.post", new=AsyncMock(return_value=mock_response)):
        response = client.post(
            "/api/stt/transcribe",
            files={"audio_file": ("clip.wav", b"RIFFtestbytes", "audio/wav")},
        )

    assert response.status_code == 502
    assert "super-secret-key-123" not in response.text
    assert "authentication failed" in response.json()["detail"].lower()


def test_transcribe_success_forwards_prisma_v3_params(monkeypatch):
    monkeypatch.setenv("GNANI_API_KEY", "valid-test-key")

    captured = {}

    async def fake_post(self, url, *, headers=None, data=None, files=None):
        captured["url"] = url
        captured["headers"] = headers
        captured["data"] = data
        captured["files"] = files
        return httpx.Response(
            status_code=200,
            json={
                "success": True,
                "transcript": "Potato, tomato, onion and capsicum",
                "detected_language_code": "en-IN",
                "request_id": "req_test_001",
            },
            request=httpx.Request("POST", url),
        )

    with patch("backend.main.httpx.AsyncClient.post", new=fake_post):
        response = client.post(
            "/api/stt/transcribe",
            files={"audio_file": ("clip.wav", b"RIFFtestbytes", "audio/wav")},
            data={"preferred_language": "en-IN"},
        )

    assert response.status_code == 200
    body = response.json()
    assert body["transcript"] == "Potato, tomato, onion and capsicum"
    assert body["detected_language_code"] == "en-IN"
    assert body["request_id"] == "req_test_001"

    assert captured["url"] == GNANI_STT_ENDPOINT
    assert captured["headers"]["X-API-Key-ID"] == "valid-test-key"
    assert captured["data"]["model"] == "prisma-v3.0"
    assert captured["data"]["format"] == "transcribe"
    assert captured["data"]["language_code"] == "indic-auto"
    assert captured["data"]["preferred_language"] == "en-IN"
    assert "audio_file" in captured["files"]
