# scrcpy-terminal

[![License: Apache-2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
[![Android API](https://img.shields.io/badge/Android-5.0%2B%20(API%2021%2B)-brightgreen.svg)](app/build.gradle)
[![scrcpy-server](https://img.shields.io/badge/scrcpy--server-v5.0.1-orange.svg)](https://github.com/Genymobile/scrcpy/releases/tag/v5.0.1)
[![Zero Native Libs](https://img.shields.io/badge/Native%20.so-Zero%20(Pure%20Java)-purple.svg)](#architecture)

**Turn old Android 5.0+ tablets and phones sitting in a drawer into ultra-lean, low-latency wireless display terminals for your modern Android phone.**

Modern smartphones pack fast CPUs, 5G/Wi-Fi, and Android 14–16 apps—but often have small screens (or cracked/partially faulty displays). Meanwhile, millions of older 7"–10" Android 5.0–9.0 tablets and phones still have perfectly good IPS displays and Wi-Fi, yet modern Android scrcpy clients crash on them due to AndroidX bloat, 1 GB RAM limits, or native `libadb.so` Bionic linker incompatibilities.

**`scrcpy-terminal`** solves this with a **~775 KB, zero-AndroidX, zero-native-`.so` pure-Java Android client** bundling official [`scrcpy-server` v5.0.1](https://github.com/Genymobile/scrcpy) and tuned specifically for legacy hardware H.264 decoders and 2.4 GHz Wi-Fi links.

---

## Key Features

- **Runs on Almost Anything (Android 5.0+ / API 21+, 1 GB RAM, 32-bit ARM / ARM64 / x86):** Zero native `.so` libraries and zero AndroidX dependencies. Pure-Java ADB TCP/IP + RSA authentication + pure Android Framework SDK (`Activity`, `SurfaceView`, `MediaCodec`) runs at ~44 MB RAM PSS.
- **Zero-Reorder H.264 SPS Bitstream Patcher ([`H264SpsPatcher.java`](app/src/main/java/com/pixi3/scrcpy/core/H264SpsPatcher.java)):** Legacy MediaTek/ARM/Intel hardware decoders frequently buffer 3–5 frames waiting for potential B-frame reordering (adding 150–300 ms lag). `scrcpy-terminal` parses and patches incoming H.264 SPS NALUs on the fly to signal `max_num_reorder_frames=0` and `max_dec_frame_buffering=1`, forcing immediate single-frame output.
- **Dual-Thread Async `MediaCodec` + ADB Backpressure:** Decouples socket reads from a `THREAD_PRIORITY_URGENT_DISPLAY` render thread and applies ADB receive-window backpressure (`maxBufferedChunks = 2`) so stale frames drop at the host encoder instead of piling up in RAM over 2.4 GHz Wi-Fi.
- **Three Display Modes:**
  - **Mode C — Overlay Display *(Recommended for Android 16)*:** Creates a native secondary display via `settings put global overlay_display_devices`, launches apps natively (working around Android 16 QPR2/3 `--new-display` restrictions), and cleans up automatically on exit.
  - **Mode B — Virtual Display (`new_display`):** Native `scrcpy` virtual display for Android 10–15, plus a built-in **`⋮ → Apps`** launcher (`TYPE_START_APP`) and **`⋮ → Recents`** button.
  - **Mode A — Main Screen Mirror (Full or Cropped):** Mirrors the host's main display with optional crop (ideal for masking damaged OLED regions, e.g. `1440:2304:0:0`), optional **`Host OLED Off`**, and an in-stream **`⋮ → OLED`** toggle.
- **Auto-Fit Legacy Screen Geometry:** Automatically detects the client device's native landscape resolution (aligned to 8 px H.264 macroblocks) and DPI on first launch, with a one-tap **`Auto-Fit`** preset chip.
- **Android 16 Fullscreen Expansion + `⋮ → Full`:** Forces non-resizable and portrait-locked apps to expand full-width across landscape tablet displays, with an in-stream **`⋮ → Full`** button to snap any boxed app to fullscreen.
- **3-Stage `Fix Host` Display Rescue:** Built-in recovery tool for Samsung Exynos / AOSP ROMs if host OLED power-off + physical power button ever leaves the host screen dim or stuck on a duplicate lockscreen (`Quick Display & Backlight Reset`, `Restart SystemUI`, or `Soft Restart Display Stack`).
- **MediaTek Hardware Low-Latency + High-Perf Wi-Fi Lock:** Automatically enables `vdec-lowlatency` when supported, holds `WIFI_MODE_FULL_HIGH_PERF` during streaming, and provides a toggleable live HUD (`WxH | fps d:drop | dec:ms b:buf | gap:ms | kbps q:adbQ`).

---

## Architecture

```text
Legacy Android 5.0+ Client (Terminal)                  Modern Android 10–16 Host (Phone)
┌─────────────────────────────────────────┐            ┌────────────────────────────────────┐
│ Pure-Java ADB TCP/IP (RSA Auth + SYNC)  │──Wi-Fi────▶│ adbd (TCP/IP :5555)                │
│  • Auto-detects Hotspot DHCP gateway    │  Hotspot   │  • Cached scrcpy-server v5.0.1 JAR │
│  • Receive-window backpressure (q <= 2) │  or LAN    │  • Disposable run copy (cleanup=1) │
├─────────────────────────────────────────┤            │  • Mode C Overlay / Mode B Virtual │
│ H264SpsPatcher (max_num_reorder = 0)    │◀──H.264────│    or Mode A Main/Cropped Capture  │
│  ▼                                      │            │                                    │
│ Dual-Thread MediaCodec + SurfaceView    │            │ Hardware H.264 Encoder             │
│  • Input feeder + URGENT_DISPLAY render │            │  • Zero-copy Surface encode        │
│  • MediaTek vdec-lowlatency (auto)      │            │                                    │
├─────────────────────────────────────────┤            ├────────────────────────────────────┤
│ Touch / Nav / Apps / Full / OLED Sender │──Control──▶│ scrcpy Controller + InputManager   │
└─────────────────────────────────────────┘            └────────────────────────────────────┘
```

---

## Device Compatibility

Because `scrcpy-terminal` ships **zero native `.so` binaries** and targets **Android 5.0 (API 21)** using standard Framework APIs, it runs across `armeabi-v7a`, `arm64-v8a`, and `x86` devices alike.

### Reference Tested Pair
| Role | Device | OS / ROM | Notes |
| :--- | :--- | :--- | :--- |
| **Client (Terminal)** | **Alcatel One Touch Pixi 3 (10) LTE** (MT8127, Mali-450 MP4, 1 GB RAM, 1280×800 IPS, 2.4 GHz Wi-Fi) | Android 5.0 Lollipop (API 21) | ~44 MB RAM PSS; verified with `Zero-Reorder SPS Patch` + Mode C & Mode A |
| **Host (Phone)** | **Samsung Galaxy S10 (SM-G973F)** (Exynos 9820, Magisk root, damaged lower OLED) | EvolutionX (Android 16) | Mode C `1280x800/200` + Mode A `1440:2304:0:0` crop + `Fix Host` rescue |

### Compatible Legacy Client Devices (Android 5.0+ / API 21+)
Any Android 5.0–15 device with a hardware H.264 (`video/avc`) `MediaCodec` decoder and Wi-Fi should work, including:

- **MediaTek Tablets & Phones (`MT8127`, `MT8163`, `MT8173`, `MT6735`, `MT6753`):** Alcatel Pixi 3 / Pixi 4, Lenovo Tab 2 / Tab 3 / Tab 4 / Tab E, Amazon Fire 7 / Fire HD 8 / Fire HD 10 (5th–9th gen), Acer Iconia One, ASUS ZenPad. *(Automatically attempts `vdec-lowlatency` + benefits heavily from `Zero-Reorder SPS Patch`.)*
- **Qualcomm Snapdragon Legacy Devices (`MSM8916` / S410, S615, S800/801, S808/810, S820):** Google Nexus 5 / Nexus 6 / Nexus 7 (2013), Samsung Galaxy Tab A / Tab E / Tab S2 (Snapdragon), Moto G (1st–5th gen) / Moto E / Moto X, LG G3 / G4 / V20, Sony Xperia Z2 / Z3 Tablet Compact, OnePlus One / 2 / 3.
- **Samsung Exynos Legacy Tablets & Phones (`Exynos 5420/5433/7420/7870`):** Galaxy Tab S / Tab S2 / Tab A (2016), Galaxy S5 / S6 / S7, Note 4 / Note 5.
- **Intel Atom x86 Tablets (`Z3560/Z3580/Z3735`):** ASUS ZenPad S 8.0 / MeMO Pad, Dell Venue 7 / 8, Lenovo Yoga Tablet 2, Nokia N1. *(Works out of the box because there are no ARM-only `.so` binaries.)*

### Compatible Modern Host Devices (Android 10–16)
- **Android 16 (Pixel, EvolutionX, LineageOS 23+, OneUI 8):** Use **Mode C (Overlay Display)** for reliable app launching (Android 16 QPR2/3 restricts launcher clicks on `--new-display`), or **Mode B** with the built-in **`⋮ → Apps`** launcher.
- **Android 10–15 (Pixel, Samsung OneUI, Xiaomi/MIUI/HyperOS, OnePlus/OxygenOS, Motorola, Nothing, LineageOS):** Both **Mode C (Overlay Display)** and **Mode B (Virtual Display)** work smoothly.
- **Android 5.0–9.0 Hosts:** Use **Mode A (Main Screen Mirror)**.
- **Samsung Exynos Hosts (S9 / S10 / S20 / Note 10 / A-series):** Keep `Codec Options` **blank** (Exynos encoders reject `profile=1` without a matching `level` and perform lowest-latency with default IDR cadence). If using `Host OLED Off (Mode A)`, exit cleanly or use `⋮ → OLED` rather than pressing the physical Power button; if the screen ever sticks dim, use **`Fix Host`**.

---

## Quick Start

### 1. Enable ADB over TCP/IP on the Host Phone
Connect your host phone once to a PC (or use a root terminal / Termux / Magisk boot script on a rooted phone) and enable port `5555`:

```bash
adb tcpip 5555
```

> **Tip for rooted hosts (automatic hotspot terminal setup):** A simple Magisk `service.sh` can set `setprop service.adb.tcp.port 5555 && stop adbd && start adbd` at boot, and you can append the terminal's public key (from **`ADB Key`** inside the app) to `/data/misc/adb/adb_keys` to skip RSA prompts forever.

### 2. Connect the Legacy Client Device
1. Install the latest APK from [`releases/`](releases/) (e.g. [`scrcpy-terminal-v2.5.apk`](releases/scrcpy-terminal-v2.5.apk)).
2. Connect the old tablet/phone to the host phone's **Wi-Fi Hotspot** (or the same local Wi-Fi network).
3. Open **Scrcpy Terminal**:
   - On a hotspot, the host gateway IP (e.g. `192.168.43.1`) is auto-detected; on a LAN, enter the host phone's Wi-Fi IP.
   - Tap **`Auto-Fit`** if you want Mode B/C to match your client device's native screen resolution.
   - Tap **`CONNECT`** (accept the RSA debugging prompt on the host phone on first connection).

### 3. In-Stream Controls (`⋮` Top-Right Menu)
| Button | Action |
| :--- | :--- |
| **`Apps`** | Lists all launchable apps on the host and launches them onto the active display (`TYPE_START_APP`). |
| **`Full`** | Snaps the top app on the secondary display into fullscreen mode if Android opened it in a constrained box. |
| **`Back` / `Home` / `Recents` / `Notif` / `Rotate`** | Standard Android navigation & orientation controls. |
| **`OLED`** *(Mode A only)* | Safely toggles the host screen OFF/ON via scrcpy control without pressing the physical Power button. |
| **`HUD`** | Toggles live telemetry (`WxH \| fps d:drop \| dec:ms b:buf \| gap:ms \| kbps q:adbQ`) and persists the preference. |
| **`Exit`** | Cleanly restores host display power & overlay settings and returns to the launcher. |

---

## Building from Source

### Offline Android SDK Build (Fast, No Gradle Daemon Required)
Requires JDK 17+ and Android SDK (`platforms/android-34`, `build-tools/35.0.0`):

```bash
./build_apk.sh
```

Outputs a v1+v2 signed, zipaligned APK to `releases/scrcpy-terminal-v<VERSION>.apk` and `app/build/outputs/apk/release/scrcpy-terminal-release.apk`.

### Standard Gradle Build
```bash
./gradlew assembleRelease
```

See [CONTRIBUTING.md](CONTRIBUTING.md) and [SECURITY.md](SECURITY.md) for contribution and responsible disclosure guidelines.

---

## Versioning & Design Notes

- **Simplified Versioning:** Starting with **`v2.5`**, releases use a single human-readable version (`scrcpy-terminal-v2.5.apk` / Git tag `v2.5`). Android's required monotonically increasing integer `versionCode` is kept internal inside [`app/build.gradle`](app/build.gradle) and [`build_apk.sh`](build_apk.sh) so sideloaded updates install cleanly over older builds. Earlier Pixi 3 development milestones (`v1.0-pixi3` through `v2.4-pixi3`) remain archived in Git tags and `releases/` (see [`CHANGELOG.md`](CHANGELOG.md)).
- **Note on `sysopt` (from [`t8ja/pdn-recover`](https://github.com/t8ja/pdn-recover)):** `sysopt` is a native Rust crate built for desktop/server hardware introspection (AVX2/AVX-512/NEON, NVMe vs. HDD, GPU VRAM). Because `scrcpy-terminal` deliberately ships **zero native `.so` binaries** to stay lightweight and ABI-independent on Android 5.0 Lollipop, `sysopt` is not linked natively here—instead, `scrcpy-terminal` applies the same adaptive hardware-aware philosophy in pure Java (auto-detecting client display geometry & macroblock alignment via `DisplayMetrics`, probing MediaTek `vdec-lowlatency` with automatic fallback, and adapting ADB backpressure dynamically to the decoder's live drain rate).

---

## Credits & License

Co-authored by **t8ja** & **Neon** — see [AUTHORS.md](AUTHORS.md).

- **Powered by [`Genymobile/scrcpy`](https://github.com/Genymobile/scrcpy) (`scrcpy-server` v5.0.1)** by **Romain Vimont** (`rom1v`) & Genymobile, bundled unmodified under the Apache License 2.0 (see [NOTICE](NOTICE)).
- **Protocol & Standards References:** Android Open Source Project (AOSP) ADB TCP/IP & `SYNC` wire protocol, Android `MediaCodec` / `SurfaceView` APIs, and ITU-T H.264 / AVC SPS VUI specification.

[Apache License 2.0](LICENSE). *Android is a trademark of Google LLC; Samsung Galaxy and Alcatel Pixi are trademarks of their respective owners.*
