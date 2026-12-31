# AETHER Voice Server — single container (FastAPI + CPU TTS, no GPU, no paid API)
FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    AETHER_MODELS_DIR=/app/models \
    AETHER_DATA_DIR=/app/data \
    PORT=7860

WORKDIR /app

# curl is used by the container health check only
RUN apt-get update && apt-get install -y --no-install-recommends curl libgomp1 && rm -rf /var/lib/apt/lists/*

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY app ./app
COPY scripts ./scripts

# Download open-weight models at build time (~190 MB without Kokoro, ~540 MB with Kokoro)
ARG WITH_KOKORO=1
RUN python scripts/download_models.py --models-dir /app/models $([ "$WITH_KOKORO" = "1" ] && echo --with-kokoro)

RUN useradd --create-home --uid 10001 aether && mkdir -p /app/data && chown -R aether:aether /app
USER aether

EXPOSE 7860
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
  CMD curl -fsS "http://127.0.0.1:${PORT}/health" || exit 1

# One worker only: the app has its own bounded concurrency and job queue.
CMD ["sh", "-c", "exec uvicorn app.main:app --host 0.0.0.0 --port ${PORT} --workers 1 --timeout-graceful-shutdown 10"]
