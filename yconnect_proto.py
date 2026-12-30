"""Yamaha Cygnus Gryphus 6.5 (Taiwan, SCCU) strictly read-only BLE telemetry decoder.

Decodes incoming 0x6B (47-byte) and 0x6C (138-byte) notification frames only.
Contains no authentication, pairing, or vehicle-write routines.
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Optional

NUS_SERVICE_UUID = "6e400001-b5a3-f393-e0a9-e50e24dcca9e"
NUS_TX_UUID = "6e400003-b5a3-f393-e0a9-e50e24dcca9e"


def compute_checksum(data: bytes) -> int:
    """Return modular 8-bit checksum such that (sum(data) + checksum) % 256 == 0."""
    return (256 - (sum(data) & 0xFF)) & 0xFF


def verify_checksum(frame: bytes) -> bool:
    """Verify trailing modular 8-bit checksum on an incoming frame."""
    return len(frame) >= 2 and (sum(frame) & 0xFF) == 0


@dataclass
class Telemetry6B:
    """Decoded 0x6B (47-byte) engine & vehicle telemetry notification frame."""
    rpm: int
    speed_kmh: int
    battery_v: float
    throttle_pct: float
    coolant_temp_c: int
    odo_tenths_km: int
    raw: bytes

    @property
    def odo_km(self) -> float:
        return self.odo_tenths_km / 10.0


@dataclass
class Can6C:
    """Decoded 0x6C (138-byte) fuel rate & status notification frame."""
    cranking: bool
    fuel_raw_u16: int
    fuel_ml_per_s: float
    raw: bytes

    @property
    def fuel_l_per_h(self) -> float:
        return self.fuel_ml_per_s * 3.6


def parse_6b(frame: bytes) -> Optional[Telemetry6B]:
    """Decode a 0x6B telemetry frame (verified Cygnus Gryphus 6.5 offsets)."""
    if len(frame) < 45 or frame[0] != 0x6B:
        return None
    rpm = (frame[5] << 8) | frame[6]
    speed_kmh = frame[7]
    battery_v = frame[11] * 18.75 / 256.0
    throttle_pct = frame[13] * 125.0 / 256.0
    coolant_temp_c = frame[19] - 30
    odo_tenths_km = int.from_bytes(frame[41:45], "big")
    return Telemetry6B(
        rpm=rpm,
        speed_kmh=speed_kmh,
        battery_v=battery_v,
        throttle_pct=throttle_pct,
        coolant_temp_c=coolant_temp_c,
        odo_tenths_km=odo_tenths_km,
        raw=frame,
    )


def parse_6c(frame: bytes) -> Optional[Can6C]:
    """Decode a 0x6C telemetry frame (verified Cygnus Gryphus 6.5 offsets)."""
    if len(frame) < 66 or frame[0] != 0x6C:
        return None
    cranking = bool(frame[44] & 0x80)
    fuel_raw_u16 = (frame[64] << 8) | frame[65]
    return Can6C(
        cranking=cranking,
        fuel_raw_u16=fuel_raw_u16,
        fuel_ml_per_s=fuel_raw_u16 * 0.01,
        raw=frame,
    )
