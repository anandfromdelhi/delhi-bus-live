FROM python:3.12-slim

# Hugging Face Spaces runs containers as UID 1000
RUN useradd -m -u 1000 user

WORKDIR /app

ENV PYTHONUNBUFFERED=1 \
    PYTHONDONTWRITEBYTECODE=1 \
    HOME=/home/user \
    PATH="/home/user/.local/bin:${PATH}" \
    GTFS_ZIP_PATH=data/delhi_buses_gtfs.zip \
    GTFS_CACHE_PATH=data/gtfs_index.pkl \
    POLL_INTERVAL_SEC=15 \
    MAX_STALE_SEC=360 \
    MAX_OFF_ROUTE_M=1000.0 \
    DEFAULT_SPEED_MPS=5.0

COPY --chown=user:user requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY --chown=user:user backend ./backend
COPY --chown=user:user data/delhi_buses_gtfs.zip ./data/delhi_buses_gtfs.zip
COPY --chown=user:user data/metro ./data/metro
COPY --chown=user:user data/shared_mobility ./data/shared_mobility

# Pre-build the GTFS pickle index into the image for sub-second container startup
RUN chown -R user:user /app
USER user
RUN python -m backend.prebuild

EXPOSE 7860

CMD ["sh", "-c", "uvicorn backend.main:app --host 0.0.0.0 --port ${PORT:-7860}"]
