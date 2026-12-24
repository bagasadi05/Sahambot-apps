FROM python:3.11-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PORT=8000 \
    CACHE_BACKEND=sqlite \
    CACHE_SQLITE_PATH=/app/data/cache.db \
    TRACKER_SQLITE_PATH=/app/data/tracker.db \
    ALPHA_DB_PATH=/app/data/alpha.db \
    OHLCV_BACKUP_SQLITE_PATH=/app/data/ohlcv_backup.db

WORKDIR /app

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY cache.py idx_universe.py providers.py ohlcv_backup.py schemas.py main.py ./
COPY fcm.py firebase_auth.py webpush.py cron_runner.py ./
COPY gemini_ai.py stockbit_parsers.py stockbit_session.py stockbit_provider.py ./
COPY alpha/ ./alpha/
COPY routers/ ./routers/
COPY static_lite/ ./static_lite/
RUN mkdir -p /app/data && adduser --disabled-password --gecos "" appuser && chown -R appuser:appuser /app

EXPOSE 8000

HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
    CMD python3 -c "import os, urllib.request; urllib.request.urlopen(f'http://127.0.0.1:{os.getenv(\"PORT\", \"8000\")}/health', timeout=3)"

CMD ["sh", "-c", "mkdir -p /app/data && chown -R appuser:appuser /app/data && exec setpriv --reuid=appuser --regid=appuser --init-groups uvicorn main:app --host 0.0.0.0 --port ${PORT:-8000}"]
