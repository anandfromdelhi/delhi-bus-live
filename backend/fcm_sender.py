"""Lightweight async FCM HTTP v1 sender using google-auth + httpx."""

from __future__ import annotations

import asyncio
import json
import logging
from pathlib import Path
import time
from typing import Callable

from google.auth.transport.requests import Request as GoogleAuthRequest
from google.oauth2 import service_account
import httpx

from backend.bus_alerts import AlertDispatchJob

logger = logging.getLogger(__name__)

_FCM_SCOPE = "https://www.googleapis.com/auth/firebase.messaging"


class FcmPushSender:
    """Bounded async queue worker dispatching high-priority data pushes via FCM HTTP v1."""

    def __init__(
        self,
        service_account_path: Path | None,
        on_unregistered_token: Callable[[str], None] | None = None,
    ) -> None:
        self._sa_path = service_account_path
        self._on_unregistered = on_unregistered_token
        self._project_id: str = ""
        self._creds: service_account.Credentials | None = None
        self._token_expires_at: float = 0.0
        self._queue: asyncio.Queue[AlertDispatchJob] = asyncio.Queue(maxsize=2000)
        self._worker_task: asyncio.Task[None] | None = None
        self._http: httpx.AsyncClient | None = None
        self._init_credentials()

    def _init_credentials(self) -> None:
        if self._sa_path is None or not self._sa_path.is_file():
            logger.info("FCM service account file not configured; push sending disabled.")
            return
        try:
            raw = json.loads(self._sa_path.read_text(encoding="utf-8"))
            self._project_id = str(raw.get("project_id") or "").strip()
            self._creds = service_account.Credentials.from_service_account_info(
                raw, scopes=[_FCM_SCOPE]
            )
            logger.info("FCM HTTP v1 sender configured for project '%s'.", self._project_id)
        except Exception as exc:
            logger.exception("Failed to initialize FCM credentials: %s", exc)
            self._creds = None

    @property
    def is_enabled(self) -> bool:
        return self._creds is not None and bool(self._project_id)

    async def start(self) -> None:
        if not self.is_enabled or self._worker_task is not None:
            return
        self._http = httpx.AsyncClient(timeout=10.0)
        self._worker_task = asyncio.create_task(self._worker_loop())

    async def stop(self) -> None:
        if self._worker_task is not None:
            self._worker_task.cancel()
            try:
                await self._worker_task
            except asyncio.CancelledError:
                pass
            self._worker_task = None
        if self._http is not None:
            await self._http.aclose()
            self._http = None

    def enqueue_many(self, jobs: list[AlertDispatchJob]) -> None:
        if not self.is_enabled or not jobs:
            return
        for job in jobs:
            try:
                self._queue.put_nowait(job)
            except asyncio.QueueFull:
                logger.warning("FCM push queue full; dropping alert %s", job.alert_id)
                break

    async def _ensure_access_token(self) -> str | None:
        if self._creds is None:
            return None
        now = time.time()
        if not self._creds.token or now >= self._token_expires_at - 120.0:
            await asyncio.to_thread(self._creds.refresh, GoogleAuthRequest())
            self._token_expires_at = now + 3300.0
        return self._creds.token

    async def _worker_loop(self) -> None:
        while True:
            job = await self._queue.get()
            try:
                await self._send_one(job)
            except asyncio.CancelledError:
                raise
            except Exception as exc:
                logger.warning("FCM send failed for alert %s: %s", job.alert_id, exc)
            finally:
                self._queue.task_done()

    async def _send_one(self, job: AlertDispatchJob) -> None:
        if self._http is None:
            return
        access_token = await self._ensure_access_token()
        if not access_token:
            return
        url = f"https://fcm.googleapis.com/v1/projects/{self._project_id}/messages:send"
        payload = {
            "message": {
                "token": job.fcm_token,
                "data": {
                    "type": "scheduled_bus_alert",
                    "alert_id": str(job.alert_id),
                    "route_id": job.route_id,
                    "route_number": job.route_number,
                    "stop_id": job.stop_id,
                    "stop_name": job.stop_name,
                    "vehicle_id": job.vehicle_id,
                    "stops_away": str(job.stops_away),
                    "eta_minutes": str(job.eta_minutes),
                    "near_stop_name": job.near_stop_name,
                    "stop_after_first": "1" if job.stop_after_first else "0",
                },
                "android": {
                    "priority": "high",
                    "ttl": "120s",
                },
            }
        }
        resp = await self._http.post(
            url,
            headers={"Authorization": f"Bearer {access_token}"},
            json=payload,
        )
        if resp.status_code == 200:
            return
        text = resp.text[:400]
        if resp.status_code in (400, 404) and ("UNREGISTERED" in text or "NOT_FOUND" in text):
            logger.info("Pruning unregistered FCM token for user %s", job.user_id)
            if self._on_unregistered is not None:
                await asyncio.to_thread(self._on_unregistered, job.fcm_token)
            return
        logger.warning("FCM HTTP %s for alert %s: %s", resp.status_code, job.alert_id, text)
