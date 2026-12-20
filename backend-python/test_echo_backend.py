import json
import os
import threading
import unittest
import urllib.error
import urllib.request

from echo_server import (
    classify_intent,
    create_server,
    normalize_text,
    verify_voice_vectors,
)


class EchoBackendUnitTests(unittest.TestCase):
    def test_normalize_text(self) -> None:
        self.assertEqual(normalize_text("  Hey, Echo! Call Mom... "), "hey echo call mom")

    def test_classify_intents(self) -> None:
        call = classify_intent("Call Mom")
        self.assertEqual(call["intent"], "call")
        self.assertEqual(call["target"], "mom")

        sms = classify_intent("Text Sarah I'm on my way")
        self.assertEqual(sms["intent"], "sms")
        self.assertTrue(sms["needs_confirmation"])
        self.assertEqual(sms["target"], "sarah")

        timer = classify_intent("Set a timer for 5 minutes")
        self.assertEqual(timer["intent"], "timer")
        self.assertEqual(timer["duration_seconds"], 300)

        open_play = classify_intent("Open Spotify and play jazz")
        self.assertEqual(open_play["intent"], "open_and_play")
        self.assertEqual(open_play["target"], "spotify")
        self.assertEqual(open_play["message"], "jazz")

        weather = classify_intent("What's the weather in Tokyo?")
        self.assertEqual(weather["intent"], "weather")
        self.assertEqual(weather["target"], "tokyo")

        torch = classify_intent("Turn off torch")
        self.assertEqual(torch["intent"], "torch")
        self.assertEqual(torch["target"], "off")

        self.assertEqual(classify_intent("yes")["intent"], "confirm_yes")
        self.assertEqual(classify_intent("cancel")["intent"], "confirm_no")
        self.assertEqual(classify_intent("tell me about nebulae")["intent"], "unknown")

    def test_voice_verification(self) -> None:
        matched, err = verify_voice_vectors([0.8, 0.2, 0.1], [0.81, 0.19, 0.11], 0.9)
        self.assertIsNone(err)
        assert matched is not None
        self.assertTrue(matched["matched"])
        self.assertGreater(matched["score"], 0.99)

        rejected, err = verify_voice_vectors([1.0, 0.0, 0.0], [0.0, 1.0, 0.0], 0.78)
        self.assertIsNone(err)
        assert rejected is not None
        self.assertFalse(rejected["matched"])

        _, bad_len = verify_voice_vectors([1.0, 0.0], [1.0], 0.78)
        self.assertIsNotNone(bad_len)

        _, bad_type = verify_voice_vectors(["a", "b"], [1.0, 2.0], 0.78)
        self.assertIsNotNone(bad_type)


class EchoBackendHttpTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        os.environ.pop("GEMINI_API_KEY", None)
        cls.server = create_server("127.0.0.1", 0)
        cls.port = cls.server.server_address[1]
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()

    @classmethod
    def tearDownClass(cls) -> None:
        cls.server.shutdown()
        cls.server.server_close()
        cls.thread.join(timeout=2)

    def _request(self, method: str, path: str, body: object = None):
        data = json.dumps(body).encode("utf-8") if body is not None else None
        headers = {"Content-Type": "application/json"} if data is not None else {}
        req = urllib.request.Request(
            f"http://127.0.0.1:{self.port}{path}",
            data=data,
            headers=headers,
            method=method,
        )
        try:
            with urllib.request.urlopen(req, timeout=5) as resp:
                return resp.status, json.loads(resp.read().decode("utf-8"))
        except urllib.error.HTTPError as err:
            return err.code, json.loads(err.read().decode("utf-8"))

    def test_health_endpoint(self) -> None:
        status, payload = self._request("GET", "/health")
        self.assertEqual(status, 200)
        self.assertEqual(payload["status"], "ok")

    def test_intent_endpoint(self) -> None:
        status, payload = self._request("POST", "/api/intent", {"text": "Call Mom"})
        self.assertEqual(status, 200)
        self.assertEqual(payload["intent"], "call")
        self.assertEqual(payload["target"], "mom")

    def test_intent_validation_rejects_empty(self) -> None:
        status, payload = self._request("POST", "/api/intent", {"text": "   "})
        self.assertEqual(status, 400)
        self.assertIn("error", payload)

    def test_voice_verify_endpoint(self) -> None:
        status, payload = self._request(
            "POST",
            "/api/voice/verify",
            {"enrolled": [0.5, 0.5, 0.5], "candidate": [0.5, 0.5, 0.5]},
        )
        self.assertEqual(status, 200)
        self.assertTrue(payload["matched"])

    def test_ask_endpoint_fallback_without_key(self) -> None:
        status, payload = self._request(
            "POST", "/api/assistant/ask", {"prompt": "What is quantum computing?"}
        )
        self.assertEqual(status, 200)
        self.assertEqual(payload["mode"], "local_fallback")

    def test_unknown_route_returns_404(self) -> None:
        status, _ = self._request("GET", "/does-not-exist")
        self.assertEqual(status, 404)


if __name__ == "__main__":
    unittest.main()
