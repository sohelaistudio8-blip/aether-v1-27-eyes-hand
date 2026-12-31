#!/bin/sh
# OMNIDESK backend entrypoint. One uvicorn worker on purpose: the task worker, the desktop
# process controller and SQLite live in this process. The container keeps running when the
# Android app is closed, so queued/approved tasks continue in the background.
set -e

if [ -z "$OMNIDESK_TOKEN" ]; then
  echo "OMNIDESK_TOKEN is not set. Put a long random token in .env (see .env.example)." >&2
  exit 1
fi

mkdir -p "$OMNIDESK_DATA_DIR" "$OMNIDESK_WORKSPACE" 2>/dev/null || true

exec /opt/venv/bin/uvicorn app.main:app --host 0.0.0.0 --port 8000 --workers 1 --proxy-headers --forwarded-allow-ips='*'
