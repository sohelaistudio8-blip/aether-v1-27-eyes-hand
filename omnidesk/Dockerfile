# AETHER OMNIDESK — single virtual computer (Jarvis) with backend API inside the same image.
# Ubuntu-like desktop stack on Debian bookworm: Xvfb + XFCE + x11vnc + noVNC + Chromium (Playwright).
FROM debian:bookworm-slim

ENV DEBIAN_FRONTEND=noninteractive \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    PLAYWRIGHT_BROWSERS_PATH=/ms-playwright \
    OMNIDESK_DATA_DIR=/data \
    OMNIDESK_WORKSPACE=/workspace \
    OMNIDESK_DISPLAY=:1

RUN apt-get update && apt-get install -y --no-install-recommends \
      xvfb xfce4 xfce4-terminal dbus-x11 x11vnc novnc websockify \
      imagemagick xdotool wmctrl \
      python3 python3-venv python3-pip \
      curl ca-certificates \
      fonts-noto-core fonts-noto-color-emoji fonts-noto-bengali \
      libnss3 libatk1.0-0 libatk-bridge2.0-0 libcups2 libdrm2 libgbm1 libasound2 \
      libxss1 libxtst6 libxdamage1 libxrandr2 libxkbcommon0 libpango-1.0-0 libcairo2 \
    && rm -rf /var/lib/apt/lists/*

RUN useradd --create-home --shell /bin/bash omnidesk \
    && mkdir -p /data /workspace /app/backend /ms-playwright /novnc \
    && chown -R omnidesk:omnidesk /data /workspace

COPY backend/requirements.txt /app/backend/requirements.txt
RUN python3 -m venv /opt/venv \
    && /opt/venv/bin/pip install --upgrade pip \
    && /opt/venv/bin/pip install -r /app/backend/requirements.txt \
    && /opt/venv/bin/playwright install --with-deps chromium \
    && chmod -R a+rX /ms-playwright

COPY backend/app /app/backend/app
COPY docker/entrypoint.sh /usr/local/bin/omnidesk-entrypoint.sh
RUN sed -i 's/\r$//' /usr/local/bin/omnidesk-entrypoint.sh && chmod +x /usr/local/bin/omnidesk-entrypoint.sh

# Keep the app readable for the desktop user.
RUN chmod -R a+rX /app/backend

USER omnidesk
WORKDIR /app/backend

EXPOSE 8000 6080
VOLUME ["/data", "/workspace"]

HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
  CMD curl -fsS http://127.0.0.1:8000/health || exit 1

ENTRYPOINT ["/usr/local/bin/omnidesk-entrypoint.sh"]
