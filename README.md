# Cygnus Telemetry — Yamaha Cygnus Gryphus 6.5 BLE Telemetry & Cluster App

[繁體中文版 README](README.zh-TW.md)

BLE GATT telemetry notes, Python `bleak` read-only monitor, and an Android Kotlin instrument cluster app for the **Yamaha Cygnus Gryphus 6.5** (Taiwan 4.3" TFT + SCCU).

> **Disclaimer**
> - This is an **unofficial, independent hobbyist project** and is not affiliated with, endorsed by, or sponsored by Yamaha Motor Co., Ltd. All product names and trademarks belong to their respective owners.
> - **Tested ONLY on Yamaha Cygnus Gryphus 6.5 (Taiwan, 4.3" TFT + SCCU).**
> - **Other Yamaha models (e.g., NMAX, XMAX, Aerox, R15, MT, Ténéré, Force, Augur, etc.) have NOT been tested.** Packet layouts, byte offsets, and available sensors may differ across models and regions.
>
> **Scope & Safety**
> - **Strictly 100% read-only passive BLE telemetry** (zero BLE writes, zero authentication routines, zero vehicle control).
> - Does **not** touch Smart Key, immobilizer, ignition authorization, instrument display writing, or any vehicle control/safety systems.
> - **Zero hardcoded credentials, accounts, or vehicle MAC addresses.** Works out of the box on any Android phone already bonded to a compatible CCU.
> - All vehicle testing should be performed while parked. Never operate your phone while riding.

---

## Screenshots (Real Device — Landscape Immersive & Portrait)

| Theme 1 (240° Arc · DIN Narrow) | Theme 2 (Horizontal Segmented Bar) |
|---|---|
| ![Theme 1 Landscape](docs/screenshots/theme1-landscape.png) | ![Theme 2 Landscape](docs/screenshots/theme2-landscape.png) |

| Theme 3 (Dual Round Dials) | Theme 4 (Center Pointer + Aux Dials) |
|---|---|
| ![Theme 3 Landscape](docs/screenshots/theme3-landscape.png) | ![Theme 4 Landscape](docs/screenshots/theme4-landscape.png) |

<details>
<summary>Portrait Mode (Click to expand)</summary>

<p align="center">
  <img src="docs/screenshots/theme1-portrait.png" alt="Theme 1 Portrait" width="320" />
</p>

</details>

---

## Quick Start

1. **Requirements**: Android 12+ (`minSdk 31`) with your Yamaha Cygnus Gryphus 6.5 already paired in Android Bluetooth (`YCCU_*`).
2. **Keep the official companion app (Y-Connect) connected in the background** so the phone maintains an active Bluetooth telemetry session with your motorcycle.
3. Install `cygnus-telemetry-v0.7.0.apk` from [Releases](https://github.com/KevinChen077/yamaha-cygnus-gryphus-telemetry/releases), grant Bluetooth permission, and tap **Connect**. No account login or CCU passkey is required in this app.

---

## Features

### Android App (`android-app/`)
- **Zero-Credential Setup**: Auto-discovers your already-bonded SCCU (`YCCU_*`) and shares the live 10 Hz BLE GATT notification stream (`6E400003`) while the motorcycle's BLE telemetry session is active — no account login, passkey, or pairing code required.
- **4 Cluster Themes** (instant live switching without dropping BLE or recording):
  1. **Theme 1** — Dark charcoal `#101214`, bright blue `#2E7CF6`, 240° RPM arc, DIN-style tabular numerals (`Barlow Condensed`).
  2. **Theme 2** — Deep blue-black `#0B0E13`, horizontal segmented RPM bar, cobalt blue `#0066B1`.
  3. **Theme 3** — Pure OLED black `#000000`, dual round dials (RPM + Speed) with fine ticks, center coolant & battery readout.
  4. **Theme 4** — Pure black `#000000`, center large RPM dial with crisp white pointer needle, flanked by coolant & voltage mini dials.
- **Portrait & Landscape Immersive Mode**:
  - Seamless rotation without dropping BLE or stopping CSV recording.
  - Landscape fullscreen immersive mode (`WindowInsetsControllerCompat`), punch-hole camera cutout avoidance (`DisplayCutout`), keep-screen-on, and locked brightness.
- **120 Hz High Refresh Rate**: Requests the highest supported display refresh mode with `Choreographer`-driven critically-damped spring animation and idle stabilization.
- **Bilingual UI (English + Traditional Chinese)** inside a single APK (`res/values/strings.xml` + `res/values-zh-rTW/strings.xml`) with an in-app language switcher.
- **10 Hz CSV Ride Logger**: Saves timestamped telemetry to `Android/data/com.cygnus.telemetry/files/cygnus_ride_*.csv`.

### Python Read-Only Tools
- `yconnect_proto.py` & `test_proto.py` — Pure Python read-only telemetry decoder and unit tests.
- `yconnect_monitor.py` — Python `bleak` strictly read-only passive CLI telemetry monitor.
- `analyze_ride.py` — Time-weighted ride summary & operating regime analyzer for recorded CSV logs.

---

## Building the Android App

```bash
cd android-app
./gradlew assembleDebug
```

Requires JDK 17 and Android SDK 35 (`minSdk 31`, `targetSdk 35`).

## Running Python Unit Tests

```bash
python -m unittest -v test_proto.py
```

---

## License

- Source code is licensed under the [MIT License](LICENSE).
- Bundled `Barlow Condensed` font files (`android-app/app/src/main/res/font/barlow_condensed_*.ttf`) are copyright 2017 The Barlow Project Authors and licensed under the [SIL Open Font License 1.1](LICENSES/OFL-Barlow-Condensed.txt).
