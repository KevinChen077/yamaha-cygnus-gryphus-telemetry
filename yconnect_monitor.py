"""Strictly read-only BLE telemetry monitor for Yamaha Cygnus Gryphus 6.5 (Taiwan, SCCU).

Passively subscribes to NUS TX (6E400003) notifications and logs decoded 0x6B/0x6C
telemetry to console and CSV. Performs zero GATT characteristic writes.
"""

from __future__ import annotations

import argparse
import asyncio
import csv
from datetime import datetime
from pathlib import Path

from bleak import BleakClient

from yconnect_proto import NUS_TX_UUID, parse_6b, parse_6c, verify_checksum


async def run_monitor(mac: str, csv_path: Path | None) -> None:
    csv_file = None
    csv_writer = None
    if csv_path:
        csv_file = open(csv_path, "w", newline="", encoding="utf-8")
        csv_writer = csv.writer(csv_file)
        csv_writer.writerow(["ts", "rpm", "speed_kmh", "battery_v", "throttle_pct", "coolant_c", "odo_km", "fuel_ml_s", "cranking"])

    last_fuel = 0.0
    last_crank = False

    def on_notify(_sender: int, data: bytearray) -> None:
        nonlocal last_fuel, last_crank
        raw = bytes(data)
        if not raw or not verify_checksum(raw):
            return
        fid = raw[0]
        if fid == 0x6C:
            c = parse_6c(raw)
            if c:
                last_fuel = c.fuel_ml_per_s
                last_crank = c.cranking
        elif fid == 0x6B:
            t = parse_6b(raw)
            if t:
                ts = datetime.now().isoformat(timespec="milliseconds")
                print(
                    f"[{ts}] RPM={t.rpm:4d}  SPD={t.speed_kmh:3d} km/h  "
                    f"BAT={t.battery_v:5.2f}V  THR={t.throttle_pct:5.1f}%  "
                    f"TEMP={t.coolant_temp_c:3d}°C  ODO={t.odo_km:.1f}km  "
                    f"FUEL={last_fuel:.2f} mL/s"
                )
                if csv_writer:
                    csv_writer.writerow([
                        ts, t.rpm, t.speed_kmh, f"{t.battery_v:.2f}",
                        f"{t.throttle_pct:.1f}", t.coolant_temp_c,
                        f"{t.odo_km:.1f}", f"{last_fuel:.2f}", int(last_crank),
                    ])

    try:
        async with BleakClient(mac) as client:
            print(f"Connected (read-only passive listener) to {mac}. Subscribing to {NUS_TX_UUID}...")
            await client.start_notify(NUS_TX_UUID, on_notify)
            while client.is_connected:
                await asyncio.sleep(0.5)
    finally:
        if csv_file:
            csv_file.close()


def main() -> None:
    parser = argparse.ArgumentParser(description="Cygnus Gryphus 6.5 Strictly Read-Only BLE Telemetry Monitor")
    parser.add_argument("--mac", required=True, help="Bonded BLE MAC address (e.g. XX:XX:XX:XX:XX:XX)")
    parser.add_argument("--csv", type=Path, default=None, help="Optional output CSV path")
    args = parser.parse_args()
    asyncio.run(run_monitor(args.mac, args.csv))


if __name__ == "__main__":
    main()
