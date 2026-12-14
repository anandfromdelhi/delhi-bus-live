"""Private admin authentication helpers for /dashboard and /admin/telemetry/*."""

from __future__ import annotations

import base64
from collections import defaultdict
import hashlib
import hmac
import secrets
import threading
import time

from fastapi import HTTPException, Request

ADMIN_SESSION_COOKIE = "cityzip_admin_session"
_SESSION_TTL_SEC = 7 * 24 * 60 * 60
_MAX_FAILS = 5
_WINDOW_SEC = 300.0

ADMIN_SECURITY_HEADERS: dict[str, str] = {
    "Cache-Control": "no-store, no-cache, must-revalidate, max-age=0",
    "Pragma": "no-cache",
    "X-Robots-Tag": "noindex, nofollow",
    "X-Frame-Options": "DENY",
    "X-Content-Type-Options": "nosniff",
    "Referrer-Policy": "no-referrer",
    "Content-Security-Policy": (
        "default-src 'self'; "
        "script-src 'self' 'unsafe-inline' https://cdn.jsdelivr.net https://unpkg.com; "
        "style-src 'self' 'unsafe-inline' https://unpkg.com; "
        "img-src 'self' data: https://*.basemaps.cartocdn.com https://*.tile.openstreetmap.org; "
        "connect-src 'self'; "
        "frame-ancestors 'none'; "
        "base-uri 'self'; "
        "form-action 'self'"
    ),
}


class LoginRateLimiter:
    """In-memory per-IP sliding-window brute-force guard for admin login."""

    def __init__(
        self,
        max_fails: int = _MAX_FAILS,
        window_sec: float = _WINDOW_SEC,
        max_tracked_ips: int = 2000,
    ) -> None:
        self._max_fails = max_fails
        self._window_sec = window_sec
        self._max_tracked_ips = max(64, max_tracked_ips)
        self._fails: dict[str, list[float]] = defaultdict(list)
        self._lock = threading.Lock()

    def _prune_locked(self, cutoff: float) -> None:
        stale = [ip for ip, times in self._fails.items() if not times or times[-1] < cutoff]
        for ip in stale:
            self._fails.pop(ip, None)
        if len(self._fails) >= self._max_tracked_ips:
            # Evict oldest entries by most recent failure timestamp to keep memory bounded
            overflow = len(self._fails) - self._max_tracked_ips + 1
            oldest = sorted(self._fails.items(), key=lambda kv: kv[1][-1] if kv[1] else 0.0)[:overflow]
            for ip, _ in oldest:
                self._fails.pop(ip, None)

    def is_blocked(self, client_ip: str) -> bool:
        now = time.monotonic()
        cutoff = now - self._window_sec
        with self._lock:
            recent = [ts for ts in self._fails.get(client_ip, []) if ts >= cutoff]
            if recent:
                self._fails[client_ip] = recent
            else:
                self._fails.pop(client_ip, None)
            return len(recent) >= self._max_fails

    def record_failure(self, client_ip: str) -> None:
        now = time.monotonic()
        cutoff = now - self._window_sec
        with self._lock:
            if client_ip not in self._fails and len(self._fails) >= self._max_tracked_ips:
                self._prune_locked(cutoff)
            recent = [ts for ts in self._fails.get(client_ip, []) if ts >= cutoff]
            recent.append(now)
            self._fails[client_ip] = recent

    def clear(self, client_ip: str) -> None:
        with self._lock:
            self._fails.pop(client_ip, None)


def _derive_signing_key(admin_key: str) -> bytes:
    return hashlib.sha256(f"cityzip-admin-cookie:{admin_key}".encode("utf-8")).digest()


def sign_admin_token(admin_key: str, ttl_sec: int = _SESSION_TTL_SEC) -> str:
    """Create an HMAC-SHA256 signed session token bound to an expiration timestamp."""
    exp = int(time.time()) + ttl_sec
    nonce = secrets.token_urlsafe(12)
    payload_raw = f"{exp}.{nonce}".encode("ascii")
    payload_b64 = base64.urlsafe_b64encode(payload_raw).decode("ascii").rstrip("=")
    sig = hmac.new(_derive_signing_key(admin_key), payload_b64.encode("ascii"), hashlib.sha256).digest()
    sig_b64 = base64.urlsafe_b64encode(sig).decode("ascii").rstrip("=")
    return f"{payload_b64}.{sig_b64}"


def verify_admin_token(admin_key: str, token: str) -> bool:
    """Verify HMAC signature and expiry of an admin session cookie."""
    if not admin_key or not token or "." not in token:
        return False
    try:
        payload_b64, sig_b64 = token.split(".", 1)
        expected_sig = hmac.new(
            _derive_signing_key(admin_key), payload_b64.encode("ascii"), hashlib.sha256
        ).digest()
        expected_b64 = base64.urlsafe_b64encode(expected_sig).decode("ascii").rstrip("=")
        if not hmac.compare_digest(sig_b64, expected_b64):
            return False
        padded = payload_b64 + "=" * (-len(payload_b64) % 4)
        payload = base64.urlsafe_b64decode(padded.encode("ascii")).decode("ascii")
        exp_str, _ = payload.split(".", 1)
        return int(exp_str) >= int(time.time())
    except Exception:
        return False


def is_https_request(request: Request) -> bool:
    proto = request.headers.get("x-forwarded-proto", "").split(",")[0].strip().lower()
    return proto == "https" or request.url.scheme == "https"


_TRUSTED_PROXY_HOSTS = frozenset({"127.0.0.1", "::1", "localhost"})


def client_ip_from_request(request: Request) -> str:
    peer = request.client.host if request.client else "unknown"
    if peer in _TRUSTED_PROXY_HOSTS:
        real_ip = request.headers.get("x-real-ip", "").strip()
        if real_ip:
            return real_ip
        forwarded_parts = [p.strip() for p in request.headers.get("x-forwarded-for", "").split(",") if p.strip()]
        if forwarded_parts:
            return forwarded_parts[-1]
    return peer


def is_admin_authenticated(request: Request, admin_key: str) -> bool:
    if not admin_key:
        return False
    auth_header = request.headers.get("authorization", "").strip()
    if auth_header.lower().startswith("bearer "):
        candidate = auth_header[7:].strip()
        if candidate and hmac.compare_digest(candidate, admin_key):
            return True
    cookie_token = request.cookies.get(ADMIN_SESSION_COOKIE, "")
    return verify_admin_token(admin_key, cookie_token)


def require_admin_access(request: Request, admin_key: str) -> None:
    if not admin_key:
        raise HTTPException(status_code=404, detail="Not found")
    if not is_admin_authenticated(request, admin_key):
        raise HTTPException(status_code=401, detail="Unauthorized")


LOGIN_PAGE_HTML = """<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <meta name="robots" content="noindex,nofollow">
  <title>Private Access</title>
  <style>
    body {
      margin: 0;
      min-height: 100vh;
      display: grid;
      place-items: center;
      background: #0b1220;
      color: #e6eefc;
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
    }
    .box {
      width: min(380px, 92vw);
      background: #121c2f;
      border: 1px solid #253655;
      border-radius: 14px;
      padding: 24px;
    }
    h1 { margin: 0 0 6px; font-size: 1.15rem; }
    p { margin: 0 0 18px; color: #8ea3c7; font-size: 0.86rem; }
    input {
      width: 100%;
      box-sizing: border-box;
      padding: 11px 12px;
      border-radius: 8px;
      border: 1px solid #2b3f63;
      background: #080e1a;
      color: #e6eefc;
      font-size: 0.95rem;
      margin-bottom: 12px;
    }
    button {
      width: 100%;
      padding: 11px;
      border: none;
      border-radius: 8px;
      background: #38bdf8;
      color: #071324;
      font-weight: 700;
      font-size: 0.95rem;
      cursor: pointer;
    }
    .err {
      margin-top: 10px;
      color: #fca5a5;
      font-size: 0.84rem;
      min-height: 18px;
    }
  </style>
</head>
<body>
  <form class="box" id="loginForm">
    <h1>Owner Console</h1>
    <p>Enter your admin dashboard key to continue.</p>
    <input type="password" id="keyInput" placeholder="Admin key" autocomplete="current-password" required autofocus>
    <button type="submit">Unlock Dashboard</button>
    <div class="err" id="errMsg"></div>
  </form>
  <script>
    document.getElementById('loginForm').addEventListener('submit', async (e) => {
      e.preventDefault();
      const err = document.getElementById('errMsg');
      err.textContent = '';
      const key = document.getElementById('keyInput').value;
      const res = await fetch('/admin/telemetry/login', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ key })
      });
      if (res.ok) {
        window.location.reload();
      } else {
        const body = await res.json().catch(() => ({}));
        err.textContent = body.detail || 'Invalid key';
      }
    });
  </script>
</body>
</html>
"""
