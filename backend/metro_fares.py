"""Official DMRC, NMRC Aqua Line, Airport Express, and Rapid Metro fare calculation."""

from __future__ import annotations

from typing import Any

# Official DMRC distance slabs (August 25, 2025 revision)
_DMRC_SLABS: tuple[tuple[float, int, int], ...] = (
    (2.0, 11, 11),
    (5.0, 21, 11),
    (12.0, 32, 21),
    (21.0, 43, 32),
    (32.0, 54, 43),
    (float("inf"), 64, 54),
)

# Official NMRC Aqua Line station-count slabs
_AQUA_SLABS: tuple[tuple[int, int, int], ...] = (
    (1, 10, 10),
    (2, 15, 10),
    (6, 20, 15),
    (9, 30, 20),
    (16, 40, 30),
    (10**6, 50, 40),
)

# Airport Express (Orange Line) ordered station index for pair fare lookup
_AIRPORT_ORDER: dict[str, int] = {
    "New Delhi": 0,
    "Shivaji Stadium": 1,
    "Dhaula Kuan": 2,
    "Delhi Aerocity": 3,
    "IGI Airport": 4,
    "Dwarka Sector - 21": 5,
}


def _dmrc_slab_fare(distance_km: float) -> tuple[int, int]:
    """Return (mon_sat_fare, sun_holiday_fare) in INR for standard DMRC distance."""
    d = max(0.0, distance_km)
    for max_km, mon_sat, sun_hol in _DMRC_SLABS:
        if d <= max_km:
            return mon_sat, sun_hol
    return 64, 54


def _aqua_slab_fare(stops_count: int) -> tuple[int, int]:
    """Return (mon_sat_fare, sun_holiday_fare) in INR for NMRC Aqua Line."""
    s = max(1, stops_count)
    for max_stops, mon_sat, sun_hol in _AQUA_SLABS:
        if s <= max_stops:
            return mon_sat, sun_hol
    return 50, 40


def _airport_leg_fare(from_name: str, to_name: str, stops_count: int) -> int:
    """Return Airport Express (Orange Line) fare in INR between two stations."""
    i = _AIRPORT_ORDER.get(from_name)
    j = _AIRPORT_ORDER.get(to_name)
    hops = abs(i - j) if (i is not None and j is not None) else max(1, stops_count)
    if hops <= 1:
        return 20
    if hops == 2:
        return 30
    if hops == 3:
        return 40
    if hops == 4:
        return 50
    return 60


def _rapid_leg_fare(stops_count: int) -> int:
    """Return Rapid Metro Gurugram fare tier (₹20 standard / ₹35 cross-phase)."""
    return 20 if stops_count <= 5 else 35


def calculate_metro_journey_fare(legs: list[dict[str, Any]]) -> dict[str, Any]:
    """Compute official token, smart card, and Sunday/holiday fares for a Metro route.

    Handles combined DMRC standard corridors as a single distance-slab fare, and adds
    separate operator fares for Aqua Line (out-of-system transfer at Noida Sec 51/52)
    and Airport Express segments.
    """
    dmrc_dist_km = 0.0
    aqua_stops = 0
    airport_fare = 0
    rapid_only_stops = 0
    has_dmrc = False
    has_rapid = False

    for leg in legs:
        if leg.get("kind") == "WALK":
            continue
        lk = leg.get("line_key", "")
        leg_km = float(leg.get("distance_km", 0.0))
        stops_cnt = int(leg.get("stops_count", 0))
        if lk == "AQUA":
            aqua_stops += max(1, stops_cnt)
        elif lk == "ORANGE/AIRPORT":
            airport_fare += _airport_leg_fare(
                str(leg.get("from_station_name", "")),
                str(leg.get("to_station_name", "")),
                stops_cnt,
            )
        elif lk == "RAPID":
            has_rapid = True
            rapid_only_stops += max(1, stops_cnt)
            dmrc_dist_km += leg_km
        else:
            has_dmrc = True
            dmrc_dist_km += leg_km

    parts: list[str] = []
    mon_sat_total = 0
    sun_hol_total = 0

    if has_dmrc:
        d_ms, d_sh = _dmrc_slab_fare(dmrc_dist_km)
        mon_sat_total += d_ms
        sun_hol_total += d_sh
        parts.append(f"DMRC ₹{d_ms}")
    elif has_rapid:
        r_fare = _rapid_leg_fare(rapid_only_stops)
        mon_sat_total += r_fare
        sun_hol_total += r_fare
        parts.append(f"Rapid Metro ₹{r_fare}")

    if airport_fare > 0:
        mon_sat_total += airport_fare
        sun_hol_total += airport_fare
        parts.append(f"Airport Express ₹{airport_fare}")

    if aqua_stops > 0:
        a_ms, a_sh = _aqua_slab_fare(aqua_stops)
        mon_sat_total += a_ms
        sun_hol_total += a_sh
        parts.append(f"Aqua Line ₹{a_ms} (separate ticket)")

    smart_card_fare = round(mon_sat_total * 0.9, 1)
    smart_card_display = int(smart_card_fare) if smart_card_fare.is_integer() else smart_card_fare

    return {
        "standard_token_inr": mon_sat_total,
        "smart_card_inr": smart_card_display,
        "sunday_holiday_inr": sun_hol_total,
        "breakdown": " + ".join(parts) if parts else f"₹{mon_sat_total}",
        "off_peak_note": "10% Smart Card discount included; extra off-peak discount applies on DMRC",
    }
