# TinyASR Studio Mobile (Android)

[![License: Apache-2.0](https://img.shields.io/badge/License-Apache--2.0-blue.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/Platform-Android%207.0%2B%20(arm64--v8a%20%7C%20armeabi--v7a%20%7C%20x86__64)-22c55e.svg)](#installation)
[![Rust](https://img.shields.io/badge/Core-Rust%20%2B%20JNI-orange.svg)](rust/)
[![UI](https://img.shields.io/badge/UI-Jetpack%20Compose%20%2B%20Media3-38bdf8.svg)](android/)

Native Android companion to [**TinyASR Studio**](https://github.com/b1mabrouk/tinyasr-studio) — offline speech-to-text, 3 built-in translation engines, `.srt`/`.vtt` import, and an embedded **Media3 ExoPlayer** with live fullscreen Arabic/bilingual subtitles.

---

## Features

- **Offline Speech-to-Text (`tinyasr` + Rust JNI)** — 75 languages + `tinylid` auto-detection (~30–38 MB INT4 models cached on device), Beam 4/1, thread control, hotwords, and Smart Subtitle Merge.
- **Native Audio Decoding** — Uses Android `MediaExtractor` + `MediaCodec` to decode MP4, MKV, WEBM, M4A, MP3, WAV, AAC, OGG, OPUS, and FLAC directly from storage.
- **Video URL Downloads (`youtubedl-android`)** — Paste or share any YouTube/video link directly to the app (auto-updates `yt-dlp` on startup and retry, optional 720p MP4 download for in-app playback).
- **3 Translation Engines**:
  1. **Google Translate Direct (Free, Zero API Key)** — Sentence-grouped direct pairs (e.g. `tr → ar` without English pivot).
  2. **AI / LLM (Context-Aware)** — Presets for **Google Gemini**, **OpenAI**, **DeepSeek**, **Groq**, **Ollama (Local)**, **LM Studio (Local)**, and **Custom** with Context & Glossary support.
  3. **Offline `fxtranslate` (Portable Rust)** — Pure-Rust Mozilla/Firefox Translations engine with sentence grouping (zero `i8mm` / `SIGILL` crashes on older ARM64 devices).
- **Upload / Import `.srt` & `.vtt`** — Load existing subtitle files with auto language detection and basic tag cleanup.
- **Embedded Video Player & Landscape Fullscreen** — Media3 `ExoPlayer` with live subtitle overlay (`Both` / `Translated` / `Original` / `Off`), auto-RTL, outline/shadow, `A-`/`A+` font size, playback speed (`0.75×`–`2×`), tap cue timestamp to seek, and true immersive landscape fullscreen.
- **Inline Editing, Export & Share** — Tap any cue to edit Original & Translation, export UTF-8 BOM `SRT` / `VTT` / `TXT`, or share directly to other apps.
- **Bilingual UI** — Instant **EN (LTR) ↔ عربي (RTL)** switching.

---

## Installation

Download from [**Releases**](https://github.com/b1mabrouk/tinyasr-studio-android/releases):
- **Phones / Tablets (64-bit ARM)**: `TinyASR-Studio-Android-arm64-v8a.apk`
- **Phones / Tablets (32-bit ARM)**: `TinyASR-Studio-Android-armeabi-v7a.apk`
- **WSA-Next / Emulators (`x86_64`)**: `TinyASR-Studio-Android-x86_64.apk`

Minimum Android version: **Android 7.0 (API 24)** (properly V1+V2 release-signed).

---

## العربية (نظرة سريعة)

تطبيق أندرويد أصلي (**Kotlin + Jetpack Compose + Rust JNI**) يوفّر نفس قدرات **TinyASR Studio** على الهاتف:
- **تفريغ صوتي أوفلاين** عبر `tinyasr` لأكثر من 70 لغة مع كشف تلقائي للغة.
- **رفع روابط يوتيوب** (أو مشاركة الرابط مباشرةً إلى التطبيق) أو اختيار فيديو/صوت من الهاتف.
- **رفع ملفات ترجمة `.srt` و`.vtt`** لعرضها فوق الفيديو وتعديلها وترجمتها وإعادة تصديرها.
- **3 محركات ترجمة**: `Google مباشر (مجاني)`، `ذكاء اصطناعي AI (Gemini / OpenAI / DeepSeek / Groq / Ollama / LM Studio)`، و`fxtranslate` أوفلاين.
- **مشغّل فيديو Media3 ExoPlayer** مع ترجمة عربية تلقائية الاتجاه فوق الفيديو حتى في وضع **ملء الشاشة الأفقي**.

---

## Credits & Licenses

- Speech recognition engine & models: [**dkaraush/tinyasr**](https://github.com/dkaraush/tinyasr) (Apache-2.0)
- Offline translation engine: [**fxtranslate**](https://github.com/gregtatum/translations) / Firefox Translations (MPL-2.0)
- Android URL extractor: [**youtubedl-android**](https://github.com/yausername/youtubedl-android) (GPL-3.0)
- Video playback: **AndroidX Media3 / ExoPlayer** (Apache-2.0)

Licensed under the [**Apache License 2.0**](LICENSE).
