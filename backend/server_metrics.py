"""Lightweight server resource usage, traffic latency, and capacity-limit forecaster."""

from __future__ import annotations

from collections import defaultdict, deque
from dataclasses import dataclass
from datetime import datetime
import os
from pathlib import Path
import platform
import resource
import shutil
import threading
import time
from typing import Any
from zoneinfo import ZoneInfo

_IST = ZoneInfo("Asia/Kolkata")
_WARN_PCT = 75.0
_CRIT_PCT = 90.0
_MAX_REQ_SAMPLES = 10_000
_MAX_SYS_HISTORY = 120
_MIN_SAMPLE_GAP_SEC = 10.0


def _read_int_file(path: Path) -> int | None:
    try:
        raw = path.read_text(encoding="utf-8").strip()
        if not raw or raw == "max":
            return None
        return int(raw)
    except Exception:
        return None


def _read_proc_cpu_ticks() -> tuple[int, int] | None:
    """Return (active_ticks, total_ticks) from /proc/stat."""
    try:
        line = Path("/proc/stat").read_text(encoding="utf-8").splitlines()[0]
        parts = line.split()
        if not parts or parts[0] != "cpu":
            return None
        vals = [int(x) for x in parts[1:]]
        idle = vals[3] + (vals[4] if len(vals) > 4 else 0)
        total = sum(vals)
        return (total - idle), total
    except Exception:
        return None


def _read_meminfo_kb() -> dict[str, int]:
    out: dict[str, int] = {}
    try:
        for line in Path("/proc/meminfo").read_text(encoding="utf-8").splitlines():
            if ":" not in line:
                continue
            k, v = line.split(":", 1)
            nums = v.strip().split()
            if nums and nums[0].isdigit():
                out[k.strip()] = int(nums[0])
    except Exception:
        pass
    return out


def _read_process_rss_mb() -> float:
    try:
        for line in Path("/proc/self/status").read_text(encoding="utf-8").splitlines():
            if line.startswith("VmRSS:"):
                kb = int(line.split()[1])
                return round(kb / 1024.0, 1)
    except Exception:
        pass
    try:
        ru = resource.getrusage(resource.RUSAGE_SELF).ru_maxrss
        return round(ru / 1024.0, 1)
    except Exception:
        return 0.0


def _read_cgroup_memory_bytes() -> tuple[int | None, int | None]:
    """Return (used_bytes, limit_bytes) from cgroup v2 or v1 if capped below host RAM."""
    # cgroups v2
    v2_limit = _read_int_file(Path("/sys/fs/cgroup/memory.max"))
    v2_used = _read_int_file(Path("/sys/fs/cgroup/memory.current"))
    if v2_limit is not None and 0 < v2_limit < (1 << 50):
        return v2_used, v2_limit
    # cgroups v1
    v1_limit = _read_int_file(Path("/sys/fs/cgroup/memory/memory.limit_in_bytes"))
    v1_used = _read_int_file(Path("/sys/fs/cgroup/memory/memory.usage_in_bytes"))
    if v1_limit is not None and 0 < v1_limit < (1 << 50):
        return v1_used, v1_limit
    return None, None


def _format_eta(hours: float) -> str:
    if hours <= 0.05:
        return "Now (<3m)"
    if hours < 1.0:
        return f"~{max(1, round(hours * 60))}m"
    if hours < 48.0:
        return f"~{hours:.1f}h"
    days = hours / 24.0
    if days <= 90.0:
        return f"~{days:.1f}d"
    return "> 90d (healthy)"


def _format_uptime(seconds: float) -> str:
    sec = max(0, int(seconds))
    days, rem = divmod(sec, 86400)
    hrs, rem = divmod(rem, 3600)
    mins, _ = divmod(rem, 60)
    if days > 0:
        return f"{days}d {hrs}h {mins}m"
    if hrs > 0:
        return f"{hrs}h {mins}m"
    return f"{mins}m"


@dataclass(frozen=True)
class _ReqSample:
    ts: float
    endpoint: str
    status_code: int
    duration_ms: float


@dataclass(frozen=True)
class _SysSnapshot:
    ts: float
    label_ist: str
    cpu_pct: float
    ram_pct: float
    disk_pct: float
    db_pct: float
    rpm: float
    p95_ms: float


class ServerMetricsCollector:
    """Thread-safe collector for server CPU, RAM, Disk, DB, API traffic, and limit forecasts."""

    def __init__(self, base_dir: Path) -> None:
        self._base_dir = base_dir
        self._started_at = time.time()
        self._lock = threading.Lock()
        self._req_samples: deque[_ReqSample] = deque(maxlen=_MAX_REQ_SAMPLES)
        self._sys_history: deque[_SysSnapshot] = deque(maxlen=_MAX_SYS_HISTORY)
        self._total_requests = 0
        self._total_5xx = 0
        self._total_4xx = 0
        self._in_flight = 0
        self._peak_in_flight = 0
        self._last_cpu_ticks = _read_proc_cpu_ticks()
        self._last_cpu_pct = 0.0
        self._last_ram_pct = 0.0
        self._last_ram_check_ts = 0.0
        self._last_sample_ts = 0.0

    def begin_request(self) -> None:
        with self._lock:
            self._in_flight += 1
            if self._in_flight > self._peak_in_flight:
                self._peak_in_flight = self._in_flight

    def end_request(self, endpoint: str, status_code: int, duration_ms: float) -> None:
        now = time.time()
        with self._lock:
            self._in_flight = max(0, self._in_flight - 1)
            self._total_requests += 1
            if status_code >= 500:
                self._total_5xx += 1
            elif status_code >= 400:
                self._total_4xx += 1
            self._req_samples.append(
                _ReqSample(
                    ts=now,
                    endpoint=endpoint,
                    status_code=status_code,
                    duration_ms=duration_ms,
                )
            )

    def _compute_cpu_pct(self) -> float:
        cur = _read_proc_cpu_ticks()
        if cur is not None and self._last_cpu_ticks is not None:
            d_act = cur[0] - self._last_cpu_ticks[0]
            d_tot = cur[1] - self._last_cpu_ticks[1]
            if d_tot > 0:
                self._last_cpu_ticks = cur
                self._last_cpu_pct = round(max(0.0, min(100.0, (d_act / d_tot) * 100.0)), 1)
                return self._last_cpu_pct
        try:
            load1 = os.getloadavg()[0]
            cores = max(1, os.cpu_count() or 1)
            return round(min(100.0, (load1 / cores) * 100.0), 1)
        except Exception:
            return self._last_cpu_pct

    def _estimate_limit_forecast(
        self,
        metric_name: str,
        current_pct: float,
        values_with_ts: list[tuple[float, float]],
        warn_pct: float = _WARN_PCT,
        crit_pct: float = _CRIT_PCT,
    ) -> dict[str, Any]:
        status = "critical" if current_pct >= crit_pct else ("warning" if current_pct >= warn_pct else "healthy")
        slope_per_hr = 0.0
        if len(values_with_ts) >= 2:
            t0, v0 = values_with_ts[0]
            t1, v1 = values_with_ts[-1]
            dt_hr = (t1 - t0) / 3600.0
            if dt_hr >= (30.0 / 3600.0):
                slope_per_hr = round((v1 - v0) / dt_hr, 2)

        if current_pct >= 98.0:
            eta_str = "At limit now!"
            hours_left: float | None = 0.0
        elif current_pct >= crit_pct:
            hours_left = ((100.0 - current_pct) / slope_per_hr) if slope_per_hr > 0.05 else None
            eta_str = f"Near limit ({_format_eta(hours_left)})" if hours_left is not None else "Above 90% critical limit"
        elif slope_per_hr > 0.05:
            hours_left = max(0.0, (100.0 - current_pct) / slope_per_hr)
            eta_str = _format_eta(hours_left)
        else:
            hours_left = None
            eta_str = "Stable (not growing)"

        return {
            "name": metric_name,
            "pct": round(current_pct, 1),
            "status": status,
            "slope_pct_per_hr": slope_per_hr,
            "eta_to_limit": eta_str,
            "hours_to_limit": round(hours_left, 2) if hours_left is not None else None,
        }

    def _quick_ram_pct(self) -> float:
        now = time.time()
        if (now - self._last_ram_check_ts) < 5.0 and self._last_ram_check_ts > 0.0:
            return self._last_ram_pct
        mem = _read_meminfo_kb()
        host_total = mem.get("MemTotal", 0) * 1024
        host_avail = mem.get("MemAvailable", mem.get("MemFree", 0)) * 1024
        host_used = max(0, host_total - host_avail)
        cg_used, cg_limit = _read_cgroup_memory_bytes()
        if cg_limit is not None and (host_total == 0 or cg_limit < host_total):
            limit_b = cg_limit
            used_b = cg_used if cg_used is not None else min(host_used, cg_limit)
        else:
            limit_b = host_total
            used_b = host_used
        pct = round((used_b / limit_b) * 100.0, 1) if limit_b > 0 else 0.0
        self._last_ram_pct = pct
        self._last_ram_check_ts = now
        return pct

    def _current_load_snapshot(self) -> tuple[int, float, float, float]:
        now = time.time()
        cutoff_1m = now - 60.0
        with self._lock:
            in_flight = self._in_flight
            rpm_1m = float(sum(1 for s in self._req_samples if s.ts >= cutoff_1m))
            cpu_pct = self._last_cpu_pct
        ram_pct = self._quick_ram_pct()
        return in_flight, rpm_1m, cpu_pct, ram_pct

    def recommended_poll_ms(self) -> int:
        """Return adaptive Android polling interval (8s normal -> 12s/16s under load)."""
        in_flight, rpm_1m, cpu_pct, ram_pct = self._current_load_snapshot()
        if rpm_1m >= 400 or in_flight >= 20 or cpu_pct >= 75.0 or ram_pct >= 80.0:
            return 16_000
        if rpm_1m >= 150 or in_flight >= 8 or cpu_pct >= 55.0:
            return 12_000
        return 8_000

    def adaptive_cache_ttl_sec(self) -> float:
        """Return 0s normally; activates 5s/10s TTL caching automatically during spikes."""
        in_flight, rpm_1m, cpu_pct, ram_pct = self._current_load_snapshot()
        if ram_pct >= 85.0:
            return 0.0
        if rpm_1m >= 400 or in_flight >= 20 or cpu_pct >= 75.0:
            return 10.0
        if rpm_1m >= 120 or in_flight >= 6 or cpu_pct >= 50.0:
            return 5.0
        return 0.0

    def is_ram_pressure(self) -> bool:
        return self._quick_ram_pct() >= 80.0

    def adaptive_mode_label(self) -> str:
        poll_ms = self.recommended_poll_ms()
        if poll_ms >= 16_000:
            return "spike"
        if poll_ms >= 12_000 or self.adaptive_cache_ttl_sec() > 0:
            return "elevated"
        return "normal"

    def snapshot(
        self,
        *,
        db_backend: str = "sqlite",
        db_used_bytes: int | None = None,
        realtime_stats: dict[str, Any] | None = None,
    ) -> dict[str, Any]:
        now = time.time()
        cores = max(1, os.cpu_count() or 1)
        try:
            load1, load5, load15 = os.getloadavg()
        except Exception:
            load1, load5, load15 = 0.0, 0.0, 0.0

        mem = _read_meminfo_kb()
        host_total_bytes = mem.get("MemTotal", 0) * 1024
        host_avail_bytes = mem.get("MemAvailable", mem.get("MemFree", 0)) * 1024
        host_used_bytes = max(0, host_total_bytes - host_avail_bytes)
        swap_total_mb = round(mem.get("SwapTotal", 0) / 1024.0, 1)
        swap_used_mb = round(max(0, mem.get("SwapTotal", 0) - mem.get("SwapFree", 0)) / 1024.0, 1)

        cg_used, cg_limit = _read_cgroup_memory_bytes()
        if cg_limit is not None and (host_total_bytes == 0 or cg_limit < host_total_bytes):
            ram_limit_bytes = cg_limit
            ram_used_bytes = cg_used if cg_used is not None else min(host_used_bytes, cg_limit)
            ram_scope = "container"
        else:
            ram_limit_bytes = host_total_bytes
            ram_used_bytes = host_used_bytes
            ram_scope = "host"

        ram_used_mb = round(ram_used_bytes / (1024.0 * 1024.0), 1)
        ram_limit_mb = round(ram_limit_bytes / (1024.0 * 1024.0), 1)
        ram_pct = round((ram_used_bytes / ram_limit_bytes) * 100.0, 1) if ram_limit_bytes > 0 else 0.0
        self._last_ram_pct = ram_pct
        self._last_ram_check_ts = now
        proc_rss_mb = _read_process_rss_mb()

        disk = shutil.disk_usage(self._base_dir)
        disk_total_gb = round(disk.total / (1024.0 ** 3), 2)
        disk_used_gb = round(disk.used / (1024.0 ** 3), 2)
        disk_free_gb = round(disk.free / (1024.0 ** 3), 2)
        disk_pct = round((disk.used / disk.total) * 100.0, 1) if disk.total > 0 else 0.0

        # Data directory & DB size breakdown
        data_dir = self._base_dir / "data"
        sqlite_files_bytes = 0
        for fname in ("telemetry.db", "telemetry.db-wal", "cell_towers.db", "cell_towers.db-wal", "metro_observations.db", "metro_observations.db-wal"):
            fpath = data_dir / fname
            if fpath.is_file():
                sqlite_files_bytes += fpath.stat().st_size

        effective_db_bytes = db_used_bytes if db_used_bytes is not None else sqlite_files_bytes
        db_used_mb = round(effective_db_bytes / (1024.0 * 1024.0), 2)
        default_limit_mb = 512.0 if db_backend == "postgres" else max(512.0, round(disk_free_gb * 1024.0 + db_used_mb, 1))
        try:
            env_limit_mb = float(os.getenv("DB_STORAGE_LIMIT_MB", "0").strip() or "0")
        except ValueError:
            env_limit_mb = 0.0
        db_limit_mb = env_limit_mb if env_limit_mb > 0 else default_limit_mb
        db_pct = round(min(100.0, (db_used_mb / db_limit_mb) * 100.0), 1) if db_limit_mb > 0 else 0.0

        with self._lock:
            cpu_pct = self._compute_cpu_pct()
            cutoff_5m = now - 300.0
            cutoff_1m = now - 60.0
            recent_5m = [s for s in self._req_samples if s.ts >= cutoff_5m]
            recent_1m = [s for s in recent_5m if s.ts >= cutoff_1m]

            rpm_1m = round(float(len(recent_1m)), 1)
            rpm_5m = round(len(recent_5m) / 5.0, 1)
            durations = sorted(s.duration_ms for s in recent_5m)
            avg_ms = round(sum(durations) / len(durations), 1) if durations else 0.0
            p95_idx = min(len(durations) - 1, int(len(durations) * 0.95)) if durations else 0
            p95_ms = round(durations[p95_idx], 1) if durations else 0.0
            err_5xx_5m = sum(1 for s in recent_5m if s.status_code >= 500)
            err_rate_5m_pct = round((err_5xx_5m / len(recent_5m)) * 100.0, 2) if recent_5m else 0.0

            ep_buckets: dict[str, list[_ReqSample]] = defaultdict(list)
            for s in recent_5m:
                ep_buckets[s.endpoint].append(s)
            top_endpoints = []
            for ep, list_s in sorted(ep_buckets.items(), key=lambda kv: -len(kv[1]))[:8]:
                ep_durs = sorted(x.duration_ms for x in list_s)
                ep_avg = round(sum(ep_durs) / len(ep_durs), 1)
                ep_p95 = round(ep_durs[min(len(ep_durs) - 1, int(len(ep_durs) * 0.95))], 1)
                ep_err = sum(1 for x in list_s if x.status_code >= 500)
                top_endpoints.append(
                    {
                        "endpoint": ep,
                        "requests_5m": len(list_s),
                        "errors_5m": ep_err,
                        "avg_ms": ep_avg,
                        "p95_ms": ep_p95,
                    }
                )

            if not self._sys_history or (now - self._last_sample_ts) >= _MIN_SAMPLE_GAP_SEC:
                self._last_sample_ts = now
                self._sys_history.append(
                    _SysSnapshot(
                        ts=now,
                        label_ist=datetime.fromtimestamp(now, tz=_IST).strftime("%H:%M:%S"),
                        cpu_pct=cpu_pct,
                        ram_pct=ram_pct,
                        disk_pct=disk_pct,
                        db_pct=db_pct,
                        rpm=rpm_1m,
                        p95_ms=p95_ms,
                    )
                )
            history_list = list(self._sys_history)
            in_flight = self._in_flight
            peak_in_flight = self._peak_in_flight
            total_requests = self._total_requests
            total_5xx = self._total_5xx
            total_4xx = self._total_4xx

        cpu_forecast = self._estimate_limit_forecast(
            "CPU",
            cpu_pct,
            [(h.ts, h.cpu_pct) for h in history_list],
        )
        ram_forecast = self._estimate_limit_forecast(
            "Memory (RAM)",
            ram_pct,
            [(h.ts, h.ram_pct) for h in history_list],
        )
        disk_forecast = self._estimate_limit_forecast(
            "Disk Storage",
            disk_pct,
            [(h.ts, h.disk_pct) for h in history_list],
        )
        db_forecast = self._estimate_limit_forecast(
            "Database Storage",
            db_pct,
            [(h.ts, h.db_pct) for h in history_list],
        )

        forecasts = [ram_forecast, cpu_forecast, disk_forecast, db_forecast]
        if any(f["status"] == "critical" for f in forecasts):
            overall_status = "critical"
            overall_label = "Critical — Reaching Limit"
        elif any(f["status"] == "warning" for f in forecasts):
            overall_status = "warning"
            overall_label = "Elevated — Watch Usage"
        else:
            overall_status = "healthy"
            overall_label = "Healthy — Ample Headroom"

        highest_used = max(forecasts, key=lambda f: f["pct"])
        growing_candidates = [f for f in forecasts if f["hours_to_limit"] is not None]
        soonest = min(growing_candidates, key=lambda f: f["hours_to_limit"]) if growing_candidates else highest_used

        return {
            "uptime_sec": round(now - self._started_at),
            "uptime_human": _format_uptime(now - self._started_at),
            "python_version": platform.python_version(),
            "platform": f"{platform.system()} {platform.machine()}",
            "adaptive": {
                "mode": self.adaptive_mode_label(),
                "recommended_poll_ms": self.recommended_poll_ms(),
                "cache_ttl_sec": self.adaptive_cache_ttl_sec(),
            },
            "overall": {
                "status": overall_status,
                "label": overall_label,
                "bottleneck_name": soonest["name"],
                "bottleneck_pct": soonest["pct"],
                "bottleneck_eta": soonest["eta_to_limit"],
                "highest_pct_name": highest_used["name"],
                "highest_pct": highest_used["pct"],
            },
            "cpu": {
                "pct": cpu_pct,
                "cores": cores,
                "load_1m": round(load1, 2),
                "load_5m": round(load5, 2),
                "load_15m": round(load15, 2),
                "forecast": cpu_forecast,
            },
            "memory": {
                "scope": ram_scope,
                "used_mb": ram_used_mb,
                "limit_mb": ram_limit_mb,
                "pct": ram_pct,
                "process_rss_mb": proc_rss_mb,
                "swap_used_mb": swap_used_mb,
                "swap_total_mb": swap_total_mb,
                "forecast": ram_forecast,
            },
            "disk": {
                "used_gb": disk_used_gb,
                "total_gb": disk_total_gb,
                "free_gb": disk_free_gb,
                "pct": disk_pct,
                "forecast": disk_forecast,
            },
            "database": {
                "backend": db_backend,
                "used_mb": db_used_mb,
                "limit_mb": db_limit_mb,
                "pct": db_pct,
                "forecast": db_forecast,
            },
            "traffic": {
                "total_requests": total_requests,
                "total_4xx": total_4xx,
                "total_5xx": total_5xx,
                "in_flight": in_flight,
                "peak_in_flight": peak_in_flight,
                "rpm_1m": rpm_1m,
                "rpm_5m": rpm_5m,
                "avg_ms_5m": avg_ms,
                "p95_ms_5m": p95_ms,
                "err_rate_5m_pct": err_rate_5m_pct,
                "top_endpoints": top_endpoints,
            },
            "realtime": realtime_stats or {},
            "history": {
                "labels": [h.label_ist for h in history_list],
                "cpu_pct": [h.cpu_pct for h in history_list],
                "ram_pct": [h.ram_pct for h in history_list],
                "rpm": [h.rpm for h in history_list],
                "p95_ms": [h.p95_ms for h in history_list],
            },
        }
