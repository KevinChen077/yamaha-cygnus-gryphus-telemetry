"""Mathematically consistent ride telemetry analyzer for Cygnus Gryphus 6.5 CSV logs.

Strictly separates:
  1. Verified telemetry fields (observed on Yamaha Cygnus Gryphus 6.5)
  2. Unverified raw ECU bytes (reported strictly as raw uint8/uint16 ranges — no unverified scaling)
"""

import csv
import statistics
import sys
from pathlib import Path


def tsec(s: str) -> float:
    h, m, rest = s.split(":")
    return int(h) * 3600 + int(m) * 60 + float(rest)


def analyze(path: Path) -> None:
    rows = list(csv.DictReader(open(path, encoding="utf-8")))
    n = len(rows)
    t = [tsec(r["ts"]) for r in rows]
    total_s = t[-1] - t[0]

    # Time-weighted integration (unified distance & moving time)
    moving_s = 0.0
    stopped_s = 0.0
    speed_int_km = 0.0
    fuel_ml = 0.0

    # Regime durations (seconds)
    reg_stopped = 0.0          # speed == 0
    reg_dfco_coast = 0.0       # speed > 0 and throttle == 0 (coasting / DFCO)
    reg_low_accel = 0.0        # speed > 0, throttle > 0, rpm < 4000
    reg_mid_cruise = 0.0       # speed > 0, throttle > 0, 4000 <= rpm < 6000
    reg_vva_high = 0.0         # speed > 0, rpm >= 6000 (VVA high-cam active to redline)

    for i in range(1, n):
        dt = t[i] - t[i - 1]
        if not (0.0 < dt < 5.0):
            continue
        spd = float(rows[i]["speed_kmh"])
        rpm = float(rows[i]["rpm"])
        thr = float(rows[i]["throttle_pct"])
        fuel_ml += float(rows[i]["fuel_ml_s"]) * dt

        if spd > 0:
            moving_s += dt
            speed_int_km += spd * (dt / 3600.0)
            if rpm >= 6000:
                reg_vva_high += dt
            elif thr == 0.0:
                reg_dfco_coast += dt
            elif rpm < 4000:
                reg_low_accel += dt
            else:
                reg_mid_cruise += dt
        else:
            stopped_s += dt
            reg_stopped += dt

    valid_s = moving_s + stopped_s
    odo0, odo1 = float(rows[0]["odo_km"]), float(rows[-1]["odo_km"])
    odo_dist_km = odo1 - odo0

    avg_spd_from_int = speed_int_km / (moving_s / 3600.0) if moving_s > 0 else 0.0
    avg_spd_from_odo = odo_dist_km / (moving_s / 3600.0) if moving_s > 0 else 0.0
    ecu_econ_odo = (odo_dist_km / (fuel_ml / 1000.0)) if fuel_ml > 0 else 0.0
    ecu_econ_int = (speed_int_km / (fuel_ml / 1000.0)) if fuel_ml > 0 else 0.0

    print(f"=== Ride Summary ({path.name}) ===")
    print(f"  Samples:        {n} ({n / total_s:.2f} Hz avg)")
    print(f"  Time window:    {rows[0]['ts']} -> {rows[-1]['ts']} ({total_s / 60:.2f} min)")
    print(f"  Moving time:    {moving_s / 60:.2f} min ({moving_s * 100 / valid_s:.1f}%)")
    print(f"  Stopped time:   {stopped_s / 60:.2f} min ({stopped_s * 100 / valid_s:.1f}%)")
    print(f"  Distance (ODO): {odo_dist_km:.1f} km ({odo0:.1f} -> {odo1:.1f} km, 0.1 km resolution)")
    print(f"  Distance (Int): {speed_int_km:.2f} km (integral of integer speed_kmh * dt)")
    print(f"  Avg moving spd: {avg_spd_from_int:.2f} km/h (speed-integral) | {avg_spd_from_odo:.2f} km/h (ODO / moving_time)")
    print(f"  ECU Est. Fuel:  {fuel_ml:.1f} mL ({fuel_ml / 1000:.3f} L) [uncalibrated ECU estimate]")
    print(f"  ECU Est. Econ:  {ecu_econ_odo:.1f} km/L (by ODO) | {ecu_econ_int:.1f} km/L (by speed-integral)")

    print("\n=== Operating Regimes (Time-Weighted, VVA = all RPM >= 6000) ===")
    for label, sec in [
        ("Stopped / Idle (speed == 0)", reg_stopped),
        ("Coasting / Decel (speed > 0, thr == 0, rpm < 6000)", reg_dfco_coast),
        ("Low-RPM Moving (speed > 0, thr > 0, rpm < 4000)", reg_low_accel),
        ("Mid-RPM Cruise (speed > 0, thr > 0, 4000..5999)", reg_mid_cruise),
        ("VVA High-Cam Active (speed > 0, rpm >= 6000)", reg_vva_high),
    ]:
        print(f"  {label:52s}: {sec / 60:5.2f} min ({sec * 100 / valid_s:5.1f}%)")

    print("\n=== [VERIFIED] Telemetry Fields (Cygnus Gryphus 6.5) ===")
    verified_cols = [
        ("rpm", "RPM", "0x6B[5..6] uint16_be"),
        ("speed_kmh", "km/h", "0x6B[7] uint8"),
        ("battery_v", "V", "0x6B[11] * 18.75 / 256"),
        ("throttle_pct", "%", "0x6B[13] * 125 / 256"),
        ("coolant_c", "°C", "0x6B[19] - 30"),
        ("fuel_ml_s", "mL/s", "0x6C[64..65] * 0.01"),
    ]
    for col, unit, src in verified_cols:
        vals = [float(r[col]) for r in rows]
        print(f"  {col:13s} ({unit:4s}): min={min(vals):7.2f}  avg={statistics.mean(vals):7.2f}  max={max(vals):7.2f}  [{src}]")

    print("\n=== [UNVERIFIED RAW BYTES] Pending Standard OBD-II / Vgate Calibration ===")
    raw_cols = [
        ("tps_adc", "0x6B[12] uint8"),
        ("iat_c", "0x6B[20]-30 (assumed same offset as coolant)"),
        ("ign_adv", "0x6B[9] raw uint8 (unscaled)"),
        ("map_raw", "0x6B[10] raw uint8 (unscaled)"),
        ("inj_pulse", "0x6B[21] raw uint8 (unscaled; DFCO min!=0, key-on==0)"),
        ("o2_fb", "0x6B[27] raw uint8 (unscaled)"),
        ("o2_flow", "0x6B[31..32] raw uint16_be (unscaled)"),
        ("b8", "0x6B[8] raw uint8 (unscaled)"),
        ("b16", "0x6B[16] raw uint8 (unscaled)"),
    ]
    for col, desc in raw_cols:
        vals = [float(r[col]) for r in rows]
        print(f"  {col:13s}: min={min(vals):7.2f}  avg={statistics.mean(vals):7.2f}  max={max(vals):7.2f}  [{desc}]")

    # Report raw stft/ltft back-computed from CSV pct so raw uint8 is visible
    for col, off in [("stft_pct", "0x6B[34]"), ("ltft_pct", "0x6B[35]")]:
        raw_vals = [round(float(r[col]) * 128.0 / 100.0 + 128.0) for r in rows]
        print(f"  {off:13s}: raw min={min(raw_vals):3d}  avg={statistics.mean(raw_vals):5.1f}  max={max(raw_vals):3d}  [unverified scaling; locks to 128 at WOT]")


if __name__ == "__main__":
    if len(sys.argv) < 2:
        print("Usage: python analyze_ride.py <path/to/cygnus_ride.csv>")
        sys.exit(1)
    analyze(Path(sys.argv[1]))
