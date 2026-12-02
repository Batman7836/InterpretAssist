# InterpretAssist

An **offline-first consecutive interpreting assistant** for Android built with Kotlin, Jetpack Compose (Material 3), `sherpa-onnx`, `LiteRT-LM`, Room, and optional Bring-Your-Own-Key (BYOK) Gemini Cloud capabilities.

InterpretAssist supports **English (`en`)**, **Persian / فارسی (`fa`, RTL)**, and **Spanish / Español (`es`)** with strict bidirectional (BiDi) text isolation for mixed-script interpreting sessions.

---

## Key Features

### Offline-First Speech-to-Text & Translation
- **Smart On-Device STT Routing (`SmartSttRouter`):**
  - **Persian (`fa`):** Uses **Shenava** NeMo FastConformer CTC models (`Rizeh 32M` for standard RAM devices or `Koochik 114M` for high-accuracy devices) via `sherpa-onnx`.
  - **English (`en`), Spanish (`es`), and Fallback:** Uses **Whisper** multilingual `int8` models (`Tiny`, `Base`, `Small`, or `Large-v3-Turbo`).
  - **Voice Activity Segmentation:** Uses **Silero VAD v4** (`16 kHz`) to segment speech turns cleanly.
- **On-Device LLM Translation (`LiteRT-LM`):**
  - Runs local `.litertlm` models (**Qwen 3 0.6B** and **Gemma 4 E2B**) with hardware capability detection and **Sequential Low-RAM Mode** to prevent out-of-memory pressure on constrained devices.
- **In-App Model Manager:**
  - Downloads, extracts, and verifies VAD, STT, and LLM model packs in the background via WorkManager (`ModelDownloadWorker`)—no large model weights are bundled in the APK.

### Output Modes: Full Translation & Assistant Mode
- **Full Translation:** Complete, natural spoken-register translation after each turn.
- **Assistant Mode:** Generates concise consecutive interpreting memory-aid bullet points with **bolded** numbers, dates, monetary amounts, and proper nouns, rendered with per-bullet RTL/LTR layout isolation (`AssistantNotesText`).

### Online Live Mode & Cloud Polish (BYOK Gemini)
- **Gemini Live Streaming (`GeminiLiveClient`):** Bidirectional WebSocket streaming (`BidiGenerateContent`) for real-time input transcription and translated output, with automatic fallback to Offline Mode on connectivity or authentication errors.
- **One-Tap Cloud Polish (`CloudGeminiTranslator`):** Re-translates or refines the latest turn via `gemini-3.5-flash-lite` (with optional Firebase AI fallback).
- **Encrypted Key Storage (`GeminiApiKeyStore`):** User-supplied Gemini API keys are encrypted locally with **Google Tink (`AES256-GCM`)** backed by Android Keystore, excluded from cloud backups and device transfers, and validated in Settings.

### Audio File Import (Gemini REST & Files API)
- **Multi-Format Audio Picker:** Import recorded audio (`WAV`, `MP3`, `M4A`, `AAC`, `OGG`, `FLAC`, `OPUS`, `AIFF`, and more) via Android's Storage Access Framework.
- **Smart Upload Routing (`GeminiAudioFileClient`):**
  - **≤ 20 MB:** Sent inline as Base64 `inlineData` to `generateContent`.
  - **> 20 MB:** Streamed via the Gemini Files API resumable upload endpoint, polled until `ACTIVE`, and analyzed via `fileData`.
- **Mode Choice & Export:** Select **Full Translation** or **Assistant Mode** prior to upload, track or cancel progress, persist results to the session transcript, and **Copy** or **Export** via Android Share.

### Multi-Glossary Manager & File Importer
- **Multiple Glossary Collections:** Create, rename, delete, and toggle individual glossaries active/inactive in Room (`GlossaryCollectionEntity`). Only **active** glossaries are injected into Offline, Live, Cloud Polish, and Audio File prompts.
- **Lightweight File Import (`GlossaryFileParser`):** Import term pairs from `.txt`, `.csv`, `.docx`, and `.xlsx` files using `ZipInputStream` and `XmlPullParser` (no Apache POI dependency), preview parsed entries before importing, and export glossaries to CSV.

### Audio Capture & Hardware Routing
- **Turn Controls:** Toggle between **Hold-to-Record** and **Tap Start/Stop**.
- **Capture Modes:**
  - **Close-Talk:** Standard handheld / near-mic capture (`VOICE_RECOGNITION`).
  - **Meeting Room:** Far-field table pickup with `CAMCORDER` AGC, noise suppression, and Smart Gain DSP (`AudioDspProcessor`).
- **Microphone Selection:** Choose built-in, wired headset, or Bluetooth input devices (`AudioInputDeviceManager`) with live RMS metering and speech detection feedback.

---

## Architecture & Project Structure

InterpretAssist follows **MVVM** with Jetpack Compose state hoisting, Kotlin Coroutines + `StateFlow`, and manual dependency injection via [`AppContainer`](app/src/main/java/com/example/interpretassist/InterpretAssistApp.kt).

```text
app/src/main/java/com/example/interpretassist/
├── core/
│   ├── model/        # AppLanguage, ExecutionMode, InterpretationOutputMode, AudioCaptureMode
│   └── ui/           # BidiIsolatedText, LanguageIsolatedPanel, AssistantNotesText
├── data/
│   ├── audio/        # PcmAudioRecorder, AudioDspProcessor, AudioInputDeviceManager
│   ├── download/     # ModelDownloadManager, ModelDownloadWorker (WorkManager)
│   ├── glossary/     # GlossaryFileParser (.txt, .csv, .docx, .xlsx)
│   ├── llm/          # LiteRtLmEngineOwner
│   ├── local/        # Room database (v2), DAOs, entities, UserSettingsDataStore
│   ├── memory/       # DeviceMemoryMonitor, DeviceCapabilityChecker
│   ├── models/       # ModelStorageManager & model pack catalog
│   ├── remote/       # GeminiLiveClient, GeminiAudioFileClient, GeminiApiKeyValidator, MiniJson
│   ├── repository/   # HybridTranslationRepository, OfflineLiteRtTranslator, CloudGeminiTranslator, GlossaryRepositoryImpl, InterpreterRepositoryImpl
│   ├── security/     # GeminiApiKeyStore (Google Tink + Android Keystore)
│   └── stt/          # SmartSttRouter, ShenavaPersianSttEngine, WhisperSttEngine, SileroVadSegmenter
├── domain/
│   ├── model/        # GlossaryCollection, GlossaryEntry, InterpreterTurn, ModelPack, Session
│   ├── prompt/       # TranslationPromptBuilder
│   ├── repository/   # Repository interfaces
│   └── stt/          # SpeechToTextEngine contracts
└── ui/
    ├── glossary/     # GlossaryScreen, GlossaryViewModel, GlossaryUiState
    ├── interpreter/  # InterpreterScreen, InterpreterViewModel, InterpreterUiState
    ├── models/       # ModelManagerScreen, ModelManagerViewModel, ModelManagerUiState
    ├── navigation/   # InterpretNavHost
    ├── settings/     # SettingsScreen, SettingsViewModel, SettingsUiState
    └── theme/        # Material 3 theme, colors, typography
```

---

## Tech Stack

| Category | Technology / Library | Version |
| :--- | :--- | :--- |
| **Language & Build** | Kotlin / AGP / KSP | `2.2.10` / `9.5.3` / `2.3.14` |
| **Android SDK** | `minSdk` / `compileSdk` / `targetSdk` | `24` / `37` / `37` |
| **UI** | Jetpack Compose BOM + Material 3 + Navigation | `2026.02.01` / `2.10.2` |
| **Async & Persistence** | Coroutines, Room, DataStore Preferences, WorkManager | `1.11.0`, `2.8.5`, `1.3.0`, `2.12.0` |
| **On-Device AI** | `sherpa-onnx`, `litertlm-android` | `v2.0.1`, `0.20.0` |
| **Networking & Archives** | OkHttp, Apache Commons Compress | `5.5.1`, `1.28.0` |
| **Security & Cloud** | Google Tink, Firebase AI | `1.24.0`, `17.17.0` |

---

## Getting Started

### Prerequisites
- **Android Studio** (supporting AGP `9.5.3` and Android SDK `37`)
- **JDK 11+** (Android Studio's bundled JBR works out of the box)
- An Android device or emulator running **Android 7.0 (API 24)+** (recommended: 6 GB+ RAM for Standard Tier on-device models, 8 GB+ RAM for High-Accuracy models)

### Build & Run

```bash
# Linux / macOS
./gradlew :app:assembleDebug

# Windows (PowerShell)
.\gradlew.bat :app:assembleDebug
```

To install on a connected device/emulator, run the `app` configuration from Android Studio or install the generated debug APK in `app/build/outputs/apk/debug/`.

### Running Unit Tests

```bash
# Linux / macOS
./gradlew :app:testDebugUnitTest

# Windows (PowerShell)
.\gradlew.bat :app:testDebugUnitTest
```

### App Setup After Install
1. **Offline Mode:** Open **Model Manager** and download **Silero VAD v4**, an STT model (**Shenava** for Persian, **Whisper** for English/Spanish), and an on-device **LiteRT-LM** model (`Qwen 3 0.6B` or `Gemma 4 E2B`).
2. **Online Live, Cloud Polish & Audio File Import (Optional):** Open **Audio & Settings** and save your Gemini API key (stored encrypted on-device via Tink).

---

## Privacy & Security

- **Local-First Processing:** Offline speech recognition, VAD segmentation, translation, session history, and glossaries stay on-device.
- **Encrypted Credentials:** BYOK Gemini API keys are encrypted with Tink `AES256-GCM` using Android Keystore master keys and are excluded from Android cloud backups (`backup_rules.xml` & `data_extraction_rules.xml`).
- **No Secret Logging:** API keys are passed in request headers (`x-goog-api-key`) and are never printed to Logcat or error messages.
