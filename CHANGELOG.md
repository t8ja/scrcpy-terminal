# Changelog

All releases of **scrcpy-terminal** are published on [GitHub Releases](https://github.com/t8ja/scrcpy-terminal/releases).

## `v2.6` — Launcher Icon, Store Metadata & Website
- Added custom **Droid Behind Window / Quantum Echo** launcher icon (`ic_launcher`) across all Android mipmap densities (`mdpi` through `xxxhdpi`) and wired `aapt2 compile` resource packaging into `build_apk.sh`.
- Added standardized Fastlane store metadata under `fastlane/metadata/android/en-US/` (descriptions, feature graphic, unframed screenshots, and per-version changelogs) ready for IzzyOnDroid / F-Droid / Zapstore.
- Added **Obtainium** 1-click install link and live landing/download site at [t8ja.github.io/scrcpy-terminal](https://t8ja.github.io/scrcpy-terminal/).
- Preserves `com.pixi3.scrcpy` and the existing signing key for clean in-place upgrades over `v2.5`.

## `v2.5` — Public Release
- **Pure-Java, Zero-Native-Lib Client:** ~775 KB Android 5.0+ (API 21+) APK with zero AndroidX and zero native `.so` binaries across `armeabi-v7a`, `arm64-v8a`, and `x86`, bundling unmodified `Genymobile/scrcpy` `scrcpy-server-v5.0.1`.
- **Auto-Fit Client Display Detection:** Detects the client's native landscape resolution (aligned to 8 px H.264 macroblocks) and DPI on fresh installs, with one-tap **`Auto-Fit`** and **`No Crop`** preset chips.
- **Three Display Modes:** **Mode C** (Overlay Display for Android 16), **Mode B** (Virtual Display / `new_display` with in-stream **`⋮ → Apps`**), and **Mode A** (Main Screen Mirror with optional crop, **`Host OLED Off`**, and **`⋮ → OLED`**).
- **Low-Latency Decoding & Transport:** Dual-thread asynchronous `MediaCodec`, ADB receive-window backpressure, MediaTek `vdec-lowlatency` probing, `WIFI_MODE_FULL_HIGH_PERF` `WifiLock`, and on-the-fly **Zero-Reorder H.264 SPS Patcher**.
- **Android 16 Fullscreen Expansion & HUD:** Forces non-resizable apps to fill landscape displays (plus **`⋮ → Full`**) and adds a persistent live telemetry overlay (**`⋮ → HUD`**).
- **3-Stage `Fix Host` Display Rescue:** Built-in recovery menu (`Quick Display & Backlight Reset`, `Restart SystemUI`, `Soft Restart Display Stack`) with safe `cleanup=true` exit power restoration.
- Preserves the `com.pixi3.scrcpy` package ID so existing installs upgrade in place without losing saved ADB keys or preferences.

*Earlier prototype pre-releases are archived on [GitHub Releases](https://github.com/t8ja/scrcpy-terminal/releases).*
