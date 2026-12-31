---
title: AETHER Voice Server
emoji: "🔊"
colorFrom: indigo
colorTo: purple
sdk: docker
app_port: 7860
pinned: false
short_description: "Self-hosted open-weight TTS for AETHER (Bengali + English)"
---

# AETHER Voice Server

AETHER-এর নিজের ভয়েস সার্ভার: open-weight TTS (কোনো paid API বাধ্যতামূলক নয়), FastAPI + Docker, একটি container, কোনো বাড়তি microservice নয়।

একই সার্ভার একসাথে সার্ভিস দেয়:
- **AETHER Android app** → `POST /v1/tts`, `POST /v1/tts/stream` (sentence PCM16), `WS /v1/ws/tts`
- **Virtual Computer (OMNIDESK) ও এজেন্টদের computer** → jobs queue (`/v1/jobs`), shared workspace files (`/v1/workspaces`), health (`/health`), service status (`/v1/service/status`), audit (`/v1/audit`)
- **যেকোনো ক্লায়েন্ট** → voice profiles, cache, rate limit, token auth

> Status: কোড ও টেস্ট লোকালি **VERIFIED**। অনলাইন deploy **BLOCKED**: 2026-12-30-এ Hugging Face API দেখাল Docker Space-এর জন্য PRO লাগে (HTTP 402)। বিস্তারিত: [docs/RESEARCH-AND-LIMITS.md](docs/RESEARCH-AND-LIMITS.md)। আসল WAV নমুনা: `samples/`।

## Engines (CPU, GPU ছাড়া)

| Language | Primary | Fallback | Licence |
|---|---|---|---|
| Bengali (`bn`) | **Indic Tiny TTS Bengali** (ONNX, female/male, 24 kHz, 96 MB) | Piper `bn_BD-google-medium` (22.05 kHz, 77 MB) | CC-BY-4.0 / MIT code (primary) |
| English (`en`) | **Kokoro-82M v1.0** (ONNX, 54 voices, `af_heart` default, 353 MB) | Piper `en_US-amy-medium` (63 MB) | Apache-2.0 (primary) |

মডেল ফাইল repo-তে নেই; `scripts/download_models.py` ডাউনলোড করে (কোনো account/card লাগে না)।

## Quick start (local)

```bash
cd aether-voice-server
python3 -m venv .venv && . .venv/bin/activate
pip install -r requirements.txt
python scripts/download_models.py --with-kokoro      # Bengali + Piper English + Kokoro English
cp .env.example .env                                  # তারপর .env-এ AETHER_VOICE_TOKEN বদলান
set -a; . ./.env; set +a
uvicorn app.main:app --host 0.0.0.0 --port 8000
```

টেস্ট ও বেঞ্চমার্ক (real model + real HTTP + real WAV):

```bash
AETHER_TEST_MODELS_DIR=$PWD/models python -m pytest -q -s tests/test_server.py
AETHER_TEST_MODELS_DIR=$PWD/models python scripts/benchmark.py     # samples/ আপডেট করে
```

## API (সব `/v1` endpoint-এ `Authorization: Bearer <token>` লাগে)

| Method | Path | কাজ |
|---|---|---|
| GET | `/health` | token ছাড়া খোলা: status, available/loaded engines, queue counts |
| GET | `/v1/voices` | voice profiles + engine licence/availability |
| POST | `/v1/tts` | `{text, language(auto/bn/en), profile, voice, engine, speed}` → `audio/wav` + `X-Aether-Engine/Voice/Sample-Rate/Cache/Ttfa-Ms` |
| POST | `/v1/tts/stream` | sentence-level streaming, body = raw PCM16 mono, sample rate headers-এ |
| WS | `/v1/ws/tts?token=...` | JSON request → `{type:"start"}` → binary PCM16 frames → `{type:"done"}` |
| POST | `/v1/jobs` | TTS job queue-তে দেয় (202), persistent SQLite |
| GET | `/v1/jobs/{id}` | state: `queued / running / succeeded / failed / cancelled / timed_out` + error/result |
| DELETE | `/v1/jobs/{id}` | queued job cancel করে; running job-এ cancel flag দেয় |
| GET | `/v1/jobs/{id}/audio` | succeeded job-এর WAV |
| GET/PUT/DELETE | `/v1/workspaces/{ws}/files[/{name}]` | এজেন্টদের shared files (name regex + path traversal block, max 5 MB) |
| GET | `/v1/service/status` | health + queue + cache + workspaces + storage note |
| GET | `/v1/audit` | audit trail (token কখনো থাকে না) |

উদাহরণ:

```bash
curl -s http://127.0.0.1:8000/health
curl -s -X POST http://127.0.0.1:8000/v1/tts \
  -H "Authorization: Bearer $AETHER_VOICE_TOKEN" -H "Content-Type: application/json" \
  -d '{"text":"আমি এথার, তোমার ব্যক্তিগত সহকারী।","profile":"companion_female"}' -o bn.wav
```

Voice profiles: `companion_female` (auto bn/en), `aether_bengali_female`, `aether_bengali_male`, `aether_english_female`, `aether_english_male`, `piper_bengali`, `piper_english`।

## Docker

```bash
cp .env.example .env    # AETHER_VOICE_TOKEN সেট করুন
docker compose up --build
```

একটি container, non-root user, `PORT` env (default 7860; `docker-compose.yml` 8000 সেট করে), `/health` health check, model ডাউনলোড build-time-এ (build arg `WITH_KOKORO=1`)।

## Free hosting — কোনটা চলে, কোনটা চলে না

- **Hugging Face Spaces (Docker, CPU Basic: 2 vCPU / 16 GB RAM) — 2026-12-30-এ পরীক্ষা করে দেখা গেছে ফ্রি নয়।** `POST /api/repos/create` (`sdk: docker`) → **HTTP 402**: "hosting Gradio and Docker Spaces on free cpu-basic requires a PRO subscription"। শুধু Static Space ফ্রি, তাতে FastAPI/ONNX চলে না। PRO নিলে বা অন্য হোস্টে (Render/Koyeb ইত্যাদি) account token দিলে এই folder push করুন, `AETHER_VOICE_TOKEN` secret-এ রাখুন, port `7860`। Space sleeps when idle; free disk ephemeral — restart-এ jobs/cache/files মুছে যায়।
- **Render Free — UNLIKELY:** free instance মাত্র **0.1 CPU / 512 MB RAM**, 15 মিনিট idle-এ sleeps, 750 hours/month, **persistent disk নেই**। Bengali-only engine-এর RSS ~305 MB (RAM-এ খুব টাইট, CPU ধীর); Kokoro-সহ ~916–1032 MB → **চলবে না**।
- **Fly.io — BLOCKED as free:** smallest machine ~$2.19/month, card লাগে; ফ্রি always-on নেই।
- **Freebuff Cloud preview/site — BLOCKED:** শুধু static/Worker; FastAPI/ONNX চলবে না। এখানে শুধু APK লিংক থাকে।

Deployment এখানে **BLOCKED**: Hugging Face অ্যাকাউন্ট ফ্রি প্ল্যানে Docker Space দেয় না (HTTP 402, PRO দরকার); অন্য হোস্টের token নেই।

## Yasin-কে কী করতে হবে (কম ধাপ)

1. হয় Hugging Face **PRO** নিন (https://huggingface.co/pro) → New Space → SDK: **Docker** → visibility: Public → CPU Basic; নয়তো Render/Koyeb-এ ফ্রি account খুলে token দিন।
2. এই `aether-voice-server/` ফোল্ডারের ফাইলগুলো Space repo-তে আপলোড/পুশ করুন (Dockerfile, app/, scripts/, requirements.txt)।
3. Space → Settings → **Variables and secrets** → `AETHER_VOICE_TOKEN` নামে একটি লম্বা র‍্যান্ডম টোকেন secret হিসেবে যোগ করুন (কমপক্ষে ৮ অক্ষর; `python -c "import secrets; print(secrets.token_urlsafe(32))"` দিয়ে বানান)।
4. (Space-এ port 7860 দরকার হলে) Space settings-এ `PORT=7860` env দিন; Dockerfile `${PORT:-8000}` ব্যবহার করে।
5. Space চালু হলে ব্রাউজারে `https://<user>-<space>.hf.space/health` খুলে `"status":"ok"` দেখুন।
6. ভবিষ্যতে অ্যাপে hook চালু করতে: Settings/কোডে server URL + token দিন (Android hook `SelfHostedVoice.kt` তৈরি আছে, ডিফল্টে বন্ধ)।

## Android hook (1.26.0 অপরিবর্তিত)

`app/src/main/java/com/yasin/assistant/net/SelfHostedVoice.kt` + `Prefs`-এ `aetherVoiceServerEnabled` (default `false`), `aetherVoiceServerUrl`, `aetherVoiceServerToken`, `aetherVoiceServerProfile` যোগ করা হয়েছে। এটি **ডিফল্টে বন্ধ** এবং 1.26.0-এর live path-এ যুক্ত নয়; তাই বর্তমান ক্রম (Gemini Live → streaming Gemini TTS → ElevenLabs → শুধু switch থাকলে Android TTS) হুবহু আগের মতো। Hook-এর নিজের HTTP/parse/error-code টেস্ট আছে (`SelfHostedVoiceTest.kt`)।

## Storage ও recovery

- `AETHER_DATA_DIR/voice.db`: jobs, audit, cache index (SQLite WAL)।
- `data/cache/`: WAV cache (LRU, `AETHER_CACHE_MAX_MB`, default 200 MB)।
- `data/jobs/`: job-এর WAV ফলাফল।
- `data/workspaces/<ws>/`: এজেন্টদের shared files।
- Restart: graceful shutdown-এ worker থামে ও audit লেখে; পরের start-এ `running` job → `failed` ("interrupted by server restart"), `queued` job আবার queue-তে যায়; succeeded job, cache, files, audit থেকে যায় (local disk/volume থাকলে)।
