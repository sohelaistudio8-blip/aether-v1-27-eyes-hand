# AETHER Voice Server — model research, measurements, limits

Date of all checks below: 2026-12-29. Labels: **VERIFIED** (ran here), **LIKELY**, **UNVERIFIED**, **BLOCKED**.
Environment: 4 CPU cores, 8 GB RAM, no GPU, no Docker, Python 3.12, internet works, ffmpeg present.

## 1. Model research

Sources were read directly from Hugging Face API / model cards (the web search tool was down).

| Model | Bengali | Licence (from card) | Commercial use | CPU / RAM (measured or card) | Streaming | Verdict |
|---|---|---|---|---|---|---|
| **Indic Tiny TTS Bengali** (`sulabhkatiyar/indic-tiny-tts-bengali`, ONNX) | Yes: female + male, 24 kHz, Bengali script + English words via lookup. Card benchmark: 3.58% CER on held-out Rasa sentences (best of 6 listed open Bengali models). | Weights **CC-BY-4.0** (AI4Bharat Rasa data); runtime code MIT; vocoder MIT | **Allowed** with attribution (CC-BY-4.0) | 22.5M params, 96 MB files, **no torch** (numpy + onnxruntime). Measured: load 0.33 s, 0.30 s for 5.62 s audio, server RSS 305 MB with engine loaded. | Sentence-level chunking in our server; model itself is not a streaming model. | **Selected as primary Bengali engine** (VERIFIED) |
| **Piper** `bn_BD-google-medium` (rhasspy/piper-voices) | Yes: 16 speakers, 22.05 kHz. Card: fine-tuned from English Hi-Fi TTS; data OpenSLR 37 (CC-BY-SA-4.0) + CMU licence. | Repo **MIT**; training data share-alike / CMU notice | LIKELY allowed (keep notices; data CC-BY-SA terms) | 77 MB ONNX, 0.59 s load, 0.34 s for 5.35 s audio in the direct test; server TTFA 833 ms, RSS 455 MB with indic+kokoro? (benchmark shows after both loaded). Published CER 5.48–7.13% (worse than Indic Tiny). | Sentence-level chunking | **Fallback Bengali engine** (VERIFIED) |
| **Kokoro-82M v1.0** (`hexgrad/Kokoro-82M`, ONNX export `thewh1teagle/kokoro-onnx`) | **No Bengali voice** in v1.0 (8 languages: en, es, fr, hi, it, ja, pt, zh). 54 voices. | **Apache-2.0** | **Allowed** | 353 MB files. No-GPU: needed torch? No: onnxruntime. Measured: load ~1.6 s, 1.64 s for 3.35 s audio warm (TTFA 1641 ms), cold first call 3082 ms; RSS rises to **916–1032 MB** with all engines loaded. | Sentence-level chunking | **Selected as English engine** (VERIFIED) |
| **Piper** `en_US-amy-medium` | English only | Repo MIT; MODEL_CARD dataset terms | LIKELY allowed | 63 MB, 0.45 s load, 0.29 s for 5.24 s audio; server TTFA 628 ms | Sentence-level chunking | English fallback (VERIFIED) |
| **F5-TTS Open Bible Bengali** (`multilingual-tts/F5-TTS-OpenBible-Bengali`) | Yes, zero-shot voice clone with 5–10 s reference clip | Model **CC-BY-SA-4.0**; base `SWivid/F5-TTS` is **CC-BY-NC-4.0** | Share-alike + non-commercial base: risky for commercial use | Checkpoint `model_last.pt` is **5,374,081,699 bytes (5.37 GB)** + torch + vocoder, CPU inference | Diffusion model, slow | **BLOCKED here**: 5.37 GB download, needs torch and far more RAM/time than this 8 GB CPU VM or free 512 MB hosting; licence also needs review. Not selected. |
| **MMS-TTS Bengali** (`facebook/mms-tts-ben`) | Yes | **CC-BY-NC-4.0** | **Not allowed for commercial use** | ~30M params VITS | No | Rejected: non-commercial licence, and Indic Tiny TTS card reports lower accuracy (4.86–9.01% CER vs 2.10–3.58%). |
| Other Bengali models seen on HF | `EMTIAZZ/bangladeshi-bangla-tts-chatterbox-888k` (MIT), `bangla-speech-processing/bangla_tts_female` (MIT), `ai4bharat/indic-parler-tts` (Apache-2.0, 938M params, GPU class), `kawshikbuet17/bengali-cosyvoice3-tts` (Apache-2.0, ONNX), `ehzawad/indicf5-bangla-tts` (other) | mixed | mixed | Larger/GPU or not evaluated here | — | **UNVERIFIED**: not tested in this environment; candidates for a later comparison. |

Model files were not committed. `scripts/download_models.py` fetches them again.

## 2. Real measurements (this machine, no GPU)

From `samples/benchmark.json` (run `scripts/benchmark.py`; server boot to health was preloading `indic_bn`):

| Call | Engine / voice | TTFA | HTTP total | WAV bytes | Audio length | Server CPU | Peak RSS |
|---|---|---:|---:|---:|---:|---:|---:|
| Bengali female (warm, cached) | indic_bn / female | 308 ms | 312 ms | 269,900 | 5.622 s (24 kHz) | 0.67 s | 305 MB |
| Same call again | cache | — | 4 ms | 269,900 | 5.622 s | 0.01 s | 305 MB |
| Bengali male | indic_bn / male | 146 ms | 149 ms | 137,292 | 2.859 s | 0.42 s | 305 MB |
| Bengali Piper fallback | piper_bn / default | 833 ms | 837 ms | 231,980 | 5.259 s (22.05 kHz) | 1.10 s | 455 MB |
| English Kokoro cold load | kokoro_en / af_heart | 3,082 ms | 3,086 ms | 191,532 | 3.989 s (24 kHz) | 4.91 s | 916 MB |
| English Kokoro warm | kokoro_en / af_heart | 1,641 ms | 1,644 ms | 160,812 | 3.349 s | 3.20 s | 924 MB |
| English Kokoro cached | cache | — | 6 ms | 191,532 | 3.989 s | 0.02 s | 924 MB |
| English Piper fallback | piper_en / default | 628 ms | 632 ms | 231,980 | 5.259 s (22.05 kHz) | 0.87 s | 1,032 MB |
| Streaming 2 Bengali sentences | indic_bn | first chunk **59 ms** | 175 ms | 170,496 PCM | 3.552 s | — | — |
| 4 concurrent mixed requests | indic_bn ×2 + kokoro_en ×2 | — | 106–1,337 ms | 64–101 kB | 1.3–2.1 s | — | — |

Interpretation:
- **Bengali (Indic Tiny TTS) is fast on CPU**: about 0.3 s for a ~5.6 s sentence (≈18× faster than real time). VERIFIED.
- **English (Kokoro) is slower and memory heavy on 4 CPU cores**: ~1.6 s warm TTFA for a 3.3 s sentence and ~+610 MB RAM. VERIFIED. Piper English is ~2.5× faster and ~1/6 the RAM for English.
- **Quality was not checked by ear.** The agent cannot listen to audio. Pronunciation/naturalness/female-voice quality is **UNVERIFIED**; the CER numbers are from the model cards, not measured here. Real WAV samples are in `samples/` for Yasin to listen.
- **Same companion voice in both languages is not fully achieved**: Bengali uses Indic Tiny female (Rasa speaker), English uses Kokoro `af_heart`; both female, but timbre differs. True one-voice cloning would need F5-TTS/XTTS-class models that do not fit free CPU hosting (F5 Bengali checkpoint is 5.37 GB plus torch). Honest status: **UNVERIFIED/partial**.

## 3. Free hosting check (docs read 2026-12-29)

| Host | Free plan (from docs) | Can run this server? | Limits / blockers |
|---|---|---|---|
| **Hugging Face Spaces (Docker, CPU Basic)** | 2 vCPU, 16 GB RAM, free (pricing page: CPU Basic 2 vCPU / 16 GB / FREE). Docker Spaces supported; port 8080 or 7860; free hardware sleeps after a period of inactivity; no persistent disk on free tier (files lost on restart). https://huggingface.co/pricing , https://huggingface.co/docs/hub/spaces-overview | **LIKELY yes** for this server (needs ~1 GB RAM with all engines, ~0.3–1 GB disk for models). Build downloads models at Docker build. | Needs a Hugging Face account and accepting their terms; sleeps when unused (first request after sleep is slow; server cold start + model download already done at build); data/cache/jobs/workspaces are lost on restart (ephemeral). GPU not needed for these models. Commercial-use terms of HF Spaces were **not verified** here. |
| **Render Free web service** | free: **0.1 CPU / 512 MB RAM**; spins down after 15 min without traffic; 750 instance hours/month; **no persistent disk** on free; files lost on redeploy/restart/spindown; Free Postgres expires after 30 days. https://render.com/docs/free | **UNLIKELY for Kokoro** (peak RSS 916–1032 MB > 512 MB), **tight for Bengali-only** (305 MB RSS, 0.1 CPU → RTF much slower than measured on 4 cores). | RAM 512 MB, 0.1 CPU, sleeps after 15 min, ephemeral disk. Not recommended except as a health/queue service without local TTS. |
| **Fly.io** | Current pricing page lists the smallest Machine at **$2.19/month** (shared-cpu-1x 256MB); no general free always-on allowance shown; card usually required. https://fly.io/docs/about/pricing/ | **BLOCKED / not free** | No verified free plan without payment details. |
| **Freebuff Cloud preview/site** | Static site/Worker only (no long-running Python process, no persistent filesystem, no GPU) | **BLOCKED** for the voice server | Cannot host FastAPI/uvicorn or ONNX models. Only the APK download link is hosted there. |

**Actual deployment attempt (2026-12-30, account `yasinmatubber89`, `isPro=false`): BLOCKED by Hugging Face's API.**

- `POST https://huggingface.co/api/repos/create` with `{"type":"space","name":"aether-voice-server","private":false,"sdk":"docker"}` returned **HTTP 402**: `Static Spaces are free for everyone, but hosting Gradio and Docker Spaces on free cpu-basic requires a PRO subscription. Subscribe at https://huggingface.co/pro`.
- Same 402 with `hardware: cpu-basic`; `hardware: zero-a10g` returned 400 (`ZeroGPU Spaces only work with Gradio SDK`); `hardware: cpu-upgrade` returned 402 (`must purchase pre-paid credits`).
- A `static` Space creates fine (HTTP 200, then deleted), so the token works; the gate is the account plan. Free static Spaces cannot run FastAPI/ONNX.
- Consequence: the earlier "CPU Basic free" note is **outdated for Docker/Gradio Spaces**. No Space exists, nothing was pushed, no `AETHER_VOICE_TOKEN` was set on a host, and the server's online `/health` + `/v1/tts` are **UNVERIFIED** (local only). Options: (a) Hugging Face PRO (~$9/month), or (b) a free web-service host (Render/Koyeb/Railway) account token from Yasin. The server is verified locally with real HTTP, WebSocket, models and WAV files.

## 4. Docker status

`docker` and `podman` are not installed in this VM → image build/run is **BLOCKED** here. The Dockerfile and compose file are written; they use one container, Python 3.12 slim, no GPU, non-root user, one uvicorn worker and a health check. Not built/run here → **UNVERIFIED**.

## 5. Security notes

- Every `/v1` endpoint requires `Authorization: Bearer <AETHER_VOICE_TOKEN>` (constant-time compare). `/health` is open and contains no secrets.
- Server refuses to start without a token unless `AETHER_ALLOW_INSECURE=1` (local tests only).
- Rate limit (default 60/min per client) returns 429 with `Retry-After`.
- Timeouts for TTS (30 s) and jobs (120 s); queue states: queued, running, succeeded, failed, cancelled, timed_out; restart marks running jobs failed and re-queues queued jobs.
- Workspace file names and workspace names are regex-checked and resolved paths must stay inside the data dir (path traversal blocked).
- Audit trail for TTS, jobs, file changes, start/stop; audit and status never contain the token.
- HTTP errors return short codes/messages; tokens are never logged.
- Remaining risk: the server executes no shell commands; it only runs fixed Python inference. Still, do not expose it without TLS (put it behind the host's HTTPS ingress; HF Spaces/Render give HTTPS) and rotate the token if it leaks.
