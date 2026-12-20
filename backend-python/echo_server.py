"""Optional self-hosted Python backend for Echo.

Runs cleanly with the Python 3.11+ standard library (zero required pip installs).
Provides:
  - GET  /health             Health check
  - POST /api/intent         Lightweight server-side intent classification
  - POST /api/voice/verify   Cosine-similarity verification for owner voiceprint vectors
  - POST /api/assistant/ask  Optional LLM proxy reading GEMINI_API_KEY from env vars

Never hardcode API keys. Set GEMINI_API_KEY or ECHO_BACKEND_PORT in your environment.
"""

from __future__ import annotations

import json
import math
import os
import re
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Any, Dict, List, Optional, Tuple

MAX_BODY_BYTES = 64 * 1024  # 64 KiB cap for safety
DEFAULT_PORT = 8080


def normalize_text(text: str) -> str:
    lowered = text.lower()
    cleaned = re.sub(r"[^a-z0-9\s]", " ", lowered)
    return re.sub(r"\s+", " ", cleaned).strip()


def parse_duration_seconds(normalized: str) -> Optional[int]:
    tokens = normalized.split()
    for i in range(len(tokens) - 1):
        if tokens[i].isdigit():
            value = int(tokens[i])
            unit = tokens[i + 1]
            if unit.startswith("hour") or unit in ("hr", "hrs"):
                return value * 3600
            if unit.startswith("min"):
                return value * 60
            if unit.startswith("sec"):
                return value
    return None


def classify_intent(raw_text: str) -> Dict[str, Any]:
    text = raw_text.strip()
    lower = normalize_text(text)

    if not lower:
        return {
            "intent": "empty",
            "target": None,
            "message": None,
            "duration_seconds": None,
            "needs_confirmation": False,
        }

    if lower in {"yes", "yeah", "yep", "sure", "ok", "okay", "confirm", "send", "send it"}:
        return {
            "intent": "confirm_yes",
            "target": None,
            "message": None,
            "duration_seconds": None,
            "needs_confirmation": False,
        }

    if lower in {"no", "nope", "cancel", "never mind", "nevermind"}:
        return {
            "intent": "confirm_no",
            "target": None,
            "message": None,
            "duration_seconds": None,
            "needs_confirmation": False,
        }

    if lower in {"call", "make a call"}:
        return {
            "intent": "call",
            "target": None,
            "message": None,
            "duration_seconds": None,
            "needs_confirmation": False,
        }

    for prefix in ("call ", "dial "):
        if lower.startswith(prefix):
            return {
                "intent": "call",
                "target": lower[len(prefix) :].strip(),
                "message": None,
                "duration_seconds": None,
                "needs_confirmation": False,
            }

    for prefix in ("text ", "sms ", "message "):
        if lower.startswith(prefix):
            rest = lower[len(prefix) :].strip()
            parts = rest.split(" ", 1)
            target = parts[0] if parts else None
            msg = parts[1].strip() if len(parts) > 1 else None
            if msg:
                msg = re.sub(r"^(?:saying|that)\s+", "", msg)
            return {
                "intent": "sms",
                "target": target,
                "message": msg or None,
                "duration_seconds": None,
                "needs_confirmation": True,
            }

    if "timer" in lower:
        return {
            "intent": "timer",
            "target": None,
            "message": None,
            "duration_seconds": parse_duration_seconds(lower),
            "needs_confirmation": False,
        }

    if "flashlight" in lower or "torch" in lower:
        mode = "off" if "off" in lower else "on" if "on" in lower else "toggle"
        return {
            "intent": "torch",
            "target": mode,
            "message": None,
            "duration_seconds": None,
            "needs_confirmation": False,
        }

    if "weather" in lower or "rain tomorrow" in lower:
        match = re.search(r"weather\s+(?:in|for)\s+([a-z0-9\s]+)$", lower)
        return {
            "intent": "weather",
            "target": match.group(1).strip() if match else None,
            "message": None,
            "duration_seconds": None,
            "needs_confirmation": False,
        }

    if lower.startswith("open "):
        rest = lower[len("open ") :].strip()
        if " and play " in rest:
            app_name, media = rest.split(" and play ", 1)
            return {
                "intent": "open_and_play",
                "target": app_name.strip(),
                "message": media.strip(),
                "duration_seconds": None,
                "needs_confirmation": False,
            }
        return {
            "intent": "open_app",
            "target": rest,
            "message": None,
            "duration_seconds": None,
            "needs_confirmation": False,
        }

    return {
        "intent": "unknown",
        "target": None,
        "message": text,
        "duration_seconds": None,
        "needs_confirmation": False,
    }


def _validate_vector(vec: Any) -> Optional[List[float]]:
    if not isinstance(vec, list) or not (1 <= len(vec) <= 256):
        return None
    out: List[float] = []
    for item in vec:
        if isinstance(item, bool) or not isinstance(item, (int, float)):
            return None
        val = float(item)
        if not math.isfinite(val):
            return None
        out.append(val)
    return out


def verify_voice_vectors(
    enrolled: Any, candidate: Any, threshold: float = 0.78
) -> Tuple[Optional[Dict[str, Any]], Optional[str]]:
    vec_a = _validate_vector(enrolled)
    vec_b = _validate_vector(candidate)
    if vec_a is None or vec_b is None:
        return None, "enrolled and candidate must be non-empty numeric lists (max 256 dims)."
    if len(vec_a) != len(vec_b):
        return None, "enrolled and candidate vectors must have identical length."
    if not math.isfinite(threshold) or not (0.0 <= threshold <= 1.0):
        return None, "threshold must be between 0.0 and 1.0."

    dot = sum(x * y for x, y in zip(vec_a, vec_b))
    norm_a = math.sqrt(sum(x * x for x in vec_a))
    norm_b = math.sqrt(sum(y * y for y in vec_b))
    denom = norm_a * norm_b
    score = 0.0 if denom < 1e-12 else max(0.0, min(1.0, dot / denom))

    return {
        "matched": score >= threshold,
        "score": round(score, 6),
        "threshold": threshold,
    }, None


def ask_optional_llm(prompt: str) -> Dict[str, Any]:
    api_key = os.environ.get("GEMINI_API_KEY", "").strip()
    if not api_key:
        return {
            "mode": "local_fallback",
            "reply": f'No server API key configured. Run a local command or search for "{prompt}".',
        }

    model = os.environ.get("ECHO_GEMINI_MODEL", "gemini-2.5-flash").strip()
    url = (
        f"https://generativelanguage.googleapis.com/v1beta/models/"
        f"{model}:generateContent?key={api_key}"
    )
    payload = json.dumps(
        {
            "contents": [
                {
                    "parts": [
                        {
                            "text": (
                                "You are Echo, a concise voice assistant. "
                                f"Answer in 1-2 short sentences: {prompt}"
                            )
                        }
                    ]
                }
            ]
        }
    ).encode("utf-8")

    req = urllib.request.Request(
        url,
        data=payload,
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=12) as resp:
            data = json.loads(resp.read().decode("utf-8"))
            answer = (
                data.get("candidates", [{}])[0]
                .get("content", {})
                .get("parts", [{}])[0]
                .get("text", "")
            )
            if answer:
                return {"mode": "llm", "reply": answer.strip()}
    except (urllib.error.URLError, TimeoutError, ValueError, KeyError, IndexError):
        pass

    return {
        "mode": "fallback_after_error",
        "reply": f'Could not reach the AI endpoint right now. Try searching for "{prompt}".',
    }


class EchoRequestHandler(BaseHTTPRequestHandler):
    def log_message(self, format: str, *args: Any) -> None:
        return  # Quiet logs during normal & test runs

    def _send_json(self, status: int, payload: Dict[str, Any]) -> None:
        body = json.dumps(payload).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("X-Content-Type-Options", "nosniff")
        self.end_headers()
        self.wfile.write(body)

    def _read_json(self) -> Tuple[Optional[Dict[str, Any]], Optional[Tuple[int, str]]]:
        raw_len = self.headers.get("Content-Length", "0")
        try:
            length = int(raw_len)
        except ValueError:
            return None, (400, "Invalid Content-Length header.")
        if length < 0 or length > MAX_BODY_BYTES:
            return None, (413, "Request payload too large.")
        if length == 0:
            return {}, None
        raw = self.rfile.read(length)
        try:
            parsed = json.loads(raw.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError):
            return None, (400, "Malformed JSON payload.")
        if not isinstance(parsed, dict):
            return None, (400, "JSON body must be an object.")
        return parsed, None

    def do_GET(self) -> None:
        if self.path == "/health":
            self._send_json(
                200,
                {
                    "status": "ok",
                    "service": "echo-python-backend",
                    "version": "1.0.0",
                },
            )
            return
        self._send_json(404, {"error": "Not found"})

    def do_POST(self) -> None:
        data, err = self._read_json()
        if err is not None:
            self._send_json(err[0], {"error": err[1]})
            return
        assert data is not None

        if self.path == "/api/intent":
            text = data.get("text")
            if not isinstance(text, str) or not text.strip():
                self._send_json(400, {"error": "Field 'text' must be a non-empty string."})
                return
            self._send_json(200, classify_intent(text))
            return

        if self.path == "/api/voice/verify":
            threshold_raw = data.get("threshold", 0.78)
            if isinstance(threshold_raw, bool) or not isinstance(threshold_raw, (int, float)):
                self._send_json(400, {"error": "Field 'threshold' must be a number."})
                return
            result, verify_err = verify_voice_vectors(
                data.get("enrolled"),
                data.get("candidate"),
                float(threshold_raw),
            )
            if verify_err is not None:
                self._send_json(400, {"error": verify_err})
                return
            assert result is not None
            self._send_json(200, result)
            return

        if self.path == "/api/assistant/ask":
            prompt = data.get("prompt")
            if not isinstance(prompt, str) or not prompt.strip():
                self._send_json(400, {"error": "Field 'prompt' must be a non-empty string."})
                return
            self._send_json(200, ask_optional_llm(prompt.strip()))
            return

        self._send_json(404, {"error": "Not found"})


def create_server(host: str = "127.0.0.1", port: int = DEFAULT_PORT) -> ThreadingHTTPServer:
    return ThreadingHTTPServer((host, port), EchoRequestHandler)


if __name__ == "__main__":
    bind_host = os.environ.get("ECHO_BACKEND_HOST", "127.0.0.1")
    bind_port = int(os.environ.get("ECHO_BACKEND_PORT", str(DEFAULT_PORT)))
    server = create_server(bind_host, bind_port)
    print(f"Echo Python backend listening on http://{bind_host}:{bind_port}")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        server.server_close()
