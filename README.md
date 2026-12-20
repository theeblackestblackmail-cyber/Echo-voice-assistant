# Echo — Open-Source Multi-Language Android Voice Assistant

Echo is a privacy-first, hands-free voice assistant for **any Android phone** (Android 10–15, `minSdk 29`, `targetSdk 35`) — built with a **Rust core engine**, a lightweight **Kotlin + Jetpack Compose** Android shell, and an optional **Python backend**.

- **License:** MIT
- **Accounts / Tracking:** None. Zero analytics, zero ads, zero paid APIs required.

---

## Architecture

| Layer | Language | Location | Responsibility |
| --- | --- | --- | --- |
| **Core Engine** | **Rust** (`cdylib` + `rlib`) | `rust-core/` | Fuzzy contact/app matching, Levenshtein scoring, intent classification, and on-device Owner Voice Lock DSP (Goertzel 8-band spectral signature + cosine similarity) |
| **Android Shell** | **Kotlin** + Jetpack Compose | `app/` | Floating liquid-glass bottom dock, accent colour wheel, dark/light mode, `SpeechRecognizer`, `TextToSpeech`, Quick Settings ON/OFF tile (`TileService`), `BootReceiver`, and cross-device Now Bar overlay |
| **Optional Server** | **Python 3.11+** (stdlib) | `backend-python/` | Optional self-hosted HTTP server (`/health`, `/api/intent`, `/api/voice/verify`, `/api/assistant/ask` proxy reading `GEMINI_API_KEY` from env) |

---

## Build & Download APK via GitHub Actions

Push this repository to GitHub and open the **Actions** tab. The **Build Android APK (Rust + Kotlin)** workflow (`.github/workflows/build-apk.yml`) automatically:

1. Runs the Python backend unit & HTTP tests (`backend-python/test_echo_backend.py`)
2. Runs the Rust core unit tests (`cargo test --manifest-path rust-core/Cargo.toml`)
3. Cross-compiles `libecho_core.so` for `arm64-v8a`, `armeabi-v7a`, and `x86_64` into `app/src/main/jniLibs/`
4. Runs Android unit tests (`gradle testDebugUnitTest`)
5. Builds and uploads **`Echo-debug-apk`** (and **`Echo-release-apk`** on `main` or manual dispatch)

Download **`Echo-debug-apk`** from the workflow run's **Artifacts** section, unzip it on your phone, and install `app-debug.apk`.

---

## Running Tests Locally

- **Rust core tests:**
  ```bash
  cargo test --manifest-path rust-core/Cargo.toml
  ```
- **Python backend tests:**
  ```bash
  python3 -m unittest discover -s backend-python -v
  ```
- **Android unit tests:**
  ```bash
  gradle testDebugUnitTest
  ```

---

## Android Permissions & Honesty

Echo never fakes restricted Android actions:
- **Wi-Fi, Bluetooth, Airplane Mode & Battery Saver:** Android (`API 29+`) blocks silent toggles from third-party apps; Echo opens the exact Settings panel instead.
- **Accessibility (Optional):** Sets `canRetrieveWindowContent="false"` so it can never read passwords or screen text.
