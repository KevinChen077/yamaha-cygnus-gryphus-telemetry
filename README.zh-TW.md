# Cygnus Telemetry — Yamaha 勁戰 6.5 BLE 遙測與儀表板 App

[English README](README.md)

針對 **Yamaha 勁戰 6.5 代（Cygnus Gryphus，台灣版 4.3 吋 TFT + SCCU）** 的 BLE GATT 遙測協定文件、Python `bleak` 唯讀監聽工具，以及 Android Kotlin 原廠風格儀表板 App。

> **免責與車款相容性聲明**
> - 本專案為**非官方獨立開源愛好者專案**，與 Yamaha Motor Co., Ltd. 無任何從屬、授權或合作關係；文中提及之品牌與商標皆歸原權利人所有。
> - **目前僅於台灣版 Yamaha 勁戰 6.5 代（4.3 吋 TFT + SCCU）實車測試通過。**
> - **其他車款（包含其他 Yamaha 車系如 NMAX、XMAX、Force、Augur、R15、MT、Ténéré 等）皆尚未測試**，不同車款與地區的封包長度、位元組偏移量與支援感測器可能不同。
>
> **研究範圍與安全邊界**
> - **100% 嚴格唯讀被動式 BLE 遙測與騎乘記錄**（不含任何藍牙寫入、不含認證流程、不含任何車輛控制）。
> - **不涉及** Smart Key、防盜、啟動授權、儀錶寫入或任何車輛控制與安全機制。
> - **程式碼零寫死帳號密碼、配對碼、金鑰或個人車輛 MAC 位址**，任何車主安裝後皆可直接使用，不需綁定任何帳號。
> - 所有連車測試請於停車狀態進行，切勿於騎乘中操作手機。

---

## 實機截圖（橫向沉浸模式與直式介面）

| Theme 1（240° 轉速弧 · DIN 窄體） | Theme 2（水平分段式轉速條） |
|---|---|
| ![Theme 1 Landscape](docs/screenshots/theme1-landscape.png) | ![Theme 2 Landscape](docs/screenshots/theme2-landscape.png) |

| Theme 3（左右雙圓錶） | Theme 4（中央大圓指針＋雙輔助小圓） |
|---|---|
| ![Theme 3 Landscape](docs/screenshots/theme3-landscape.png) | ![Theme 4 Landscape](docs/screenshots/theme4-landscape.png) |

<details>
<summary>直式介面預覽（點擊展開）</summary>

<p align="center">
  <img src="docs/screenshots/theme1-portrait.png" alt="Theme 1 Portrait" width="320" />
</p>

</details>

---

## 快速開始（使用方式）

1. **環境需求**：Android 12 以上（`minSdk 31`），手機藍牙已配對你的勁戰 6.5（裝置名稱 `YCCU_*`）。
2. **背景保持連線**：先開啟原廠 **Y-Connect** App 並與車輛保持連線，讓手機與車輛維持即時藍牙遙測通道。
3. 從 [Releases](https://github.com/KevinChen077/yamaha-cygnus-gryphus-telemetry/releases) 下載安裝 `cygnus-telemetry-v0.7.0.apk`，開啟藍牙權限後點擊 **「連線」** 即可開始顯示與記錄（不需在本 App 輸入任何帳號或 CCU 密碼）。

---

## 功能特色

### Android 儀表板 App（`android-app/`）
- **免帳號密碼、免配對碼即裝即用**：自動從手機已配對藍牙清單尋找 SCCU（`YCCU_*`），透過 Android 共享 GATT 旁聽模式接收 10 Hz 即時遙測（`6E400003`），不需輸入任何帳號或憑證。
- **4 套儀表風格主題**（於右下角設定內即時切換，不斷線、不中斷記錄）：
  1. **Theme 1** — 深炭灰底 `#101214`、亮藍 `#2E7CF6`、240° 轉速弧、DIN 風格等寬窄體數字（`Barlow Condensed`）。
  2. **Theme 2** — 深藍黑底 `#0B0E13`、水平分段式轉速條、鈷藍 `#0066B1`。
  3. **Theme 3** — 純黑底 `#000000`、左右細密刻度雙圓錶（左轉速／右車速）＋中央水溫與電壓。
  4. **Theme 4** — 純黑底 `#000000`、中央大圓白色指針轉速錶＋左右水溫／電壓輔助小圓。
- **直式與橫向全螢幕沉浸模式**：
  - 旋轉螢幕不斷開 BLE 連線、不中斷 CSV 記錄。
  - 橫向自動隱藏系統狀態列與導航列（邊緣滑動暫時顯示）、鎖定亮度並透過 `DisplayCutout` 自動避開前鏡頭挖孔。
- **120 Hz 高刷新率支援**：主動向系統請求最高刷新率模式，搭配 `Choreographer` 驅動的 Spring 阻尼轉速動畫與怠速穩流。
- **單一 APK 內建繁體中文／英文**：支援跟隨系統語系（海外裝置預設顯示英文），亦可於設定選單內一鍵即時切換。
- **10 Hz CSV 騎乘記錄**：存檔於 `Android/data/com.cygnus.telemetry/files/cygnus_ride_*.csv`。

### Python 唯讀分析工具
- `yconnect_proto.py` / `test_proto.py` — Python 唯讀遙測解碼器與單元測試。
- `yconnect_monitor.py` — Python `bleak` 純唯讀被動監聽工具。
- `analyze_ride.py` — CSV 騎乘數據分析腳本。

---

## 建置與測試

```bash
# 編譯 Android Debug APK（需 JDK 17 + Android SDK 35）
cd android-app
./gradlew assembleDebug

# 執行 Python 單元測試
python -m unittest -v test_proto.py
```

---

## 授權條款

- 本專案程式碼採用 [MIT License](LICENSE) 開源授權。
- 內嵌之 `Barlow Condensed` 字型檔（`android-app/app/src/main/res/font/barlow_condensed_*.ttf`）著作權歸 The Barlow Project Authors 所有，依 [SIL Open Font License 1.1](LICENSES/OFL-Barlow-Condensed.txt) 條款授權使用與散布。
