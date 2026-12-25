# scrcpy-terminal

[![License: Apache-2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
[![Latest Release](https://img.shields.io/github/v/release/t8ja/scrcpy-terminal)](https://github.com/t8ja/scrcpy-terminal/releases/latest)
[![Website](https://img.shields.io/badge/Website-t8ja.github.io-1E88E5.svg)](https://t8ja.github.io/scrcpy-terminal/)
[![Obtainium](https://img.shields.io/badge/Obtainium-1--Click%20Install-2B3547.svg)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22com.pixi3.scrcpy%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Ft8ja%2Fscrcpy-terminal%22%2C%22author%22%3A%22t8ja%22%2C%22name%22%3A%22Scrcpy%20Terminal%22%7D)
[![F-Droid Repo](https://img.shields.io/badge/F--Droid-Self--Hosted%20Repo-A4C639.svg)](https://t8ja.github.io/scrcpy-terminal/#fdroid-repo)
[![Android API](https://img.shields.io/badge/Android-5.0%2B%20(API%2021%2B)-brightgreen.svg)](app/build.gradle)
[![scrcpy-server](https://img.shields.io/badge/scrcpy--server-v5.0.1-orange.svg)](https://github.com/Genymobile/scrcpy/releases/tag/v5.0.1)
[![Pure Java](https://img.shields.io/badge/Native%20.so-Zero%20(Pure%20Java)-purple.svg)](#architecture)

**Turn old Android 5.0+ tablets and phones sitting in a drawer into ultra-lean, low-latency wireless display terminals for your modern Android phone.**

Modern smartphones pack fast CPUs, 5G/Wi-Fi, and Android 14–16 apps—but often have small or damaged screens. Meanwhile, older 7"–10" Android 5.0–9.0 tablets and phones still have crisp IPS displays and Wi-Fi, yet modern scrcpy clients struggle on them due to AndroidX bloat, 1 GB RAM limits, or native `libadb.so` incompatibilities.

**`scrcpy-terminal`** is a **~775 KB, zero-AndroidX, zero-native-`.so` pure-Java Android client** bundling the unmodified official [`Genymobile/scrcpy`](https://github.com/Genymobile/scrcpy/releases/tag/v5.0.1) **`scrcpy-server-v5.0.1`**, tuned for legacy hardware H.264 decoders and 2.4 GHz Wi-Fi links.

---

## Interface

### Launcher & Tuning UI (`MainActivity`)
![Scrcpy Terminal Launcher & Tuning UI](docs/images/launcher-ui.png)
*Dark, zero-AndroidX launcher with automatic hotspot gateway detection, `Auto-Fit` client display matching, Mode C/B/A selector, H.264 tuning presets, encoder picker, ADB key viewer, and 3-stage `Fix Host` rescue.*

### Streaming View with Live HUD & Control Bar (`StreamActivity`)
![Scrcpy Terminal Streaming View with Live HUD and Toolbar](docs/images/stream-hud-ui.png)
*Full-screen immersive `SurfaceView` session showing an example secondary display with the toggleable top-left live HUD and the collapsible top-right `⋮` control bar (`Apps`, `Full`, `Back`, `Home`, `Recents`, `Notif`, `Rotate`, `HUD`, `Exit`).*

---

## Key Features

- **Runs on Almost Anything (Android 5.0+ / API 21+, 1 GB RAM, ARMv7 / ARM64 / x86):** Zero native `.so` libraries and zero AndroidX dependencies. Pure-Java ADB TCP/IP + RSA authentication + Android Framework SDK (`Activity`, `SurfaceView`, `MediaCodec`) runs at ~44 MB RAM PSS.
- **Zero-Reorder H.264 SPS Bitstream Patcher ([`H264SpsPatcher.java`](app/src/main/java/com/pixi3/scrcpy/core/H264SpsPatcher.java)):** Legacy MediaTek/ARM/Intel hardware decoders frequently buffer 3–5 frames waiting for B-frame reordering (adding 150–300 ms lag). `scrcpy-terminal` patches incoming H.264 SPS NALUs on the fly to signal `max_num_reorder_frames=0` and `max_dec_frame_buffering=1`, forcing immediate single-frame output.
- **Dual-Thread Async `MediaCodec` + ADB Backpressure:** Decouples socket reads from a `THREAD_PRIORITY_URGENT_DISPLAY` render thread and applies ADB receive-window backpressure (`maxBufferedChunks = 2`) so stale frames drop at the host encoder instead of piling up in RAM over 2.4 GHz Wi-Fi.
- **Three Display Modes:**
  - **Mode C — Overlay Display *(Recommended for Android 16)*:** Creates a native secondary display via `settings put global overlay_display_devices`, supports native app launches (working around Android 16 QPR2/3 `--new-display` restrictions), and cleans up automatically on exit.
  - **Mode B — Virtual Display (`new_display`):** Native `scrcpy` virtual display for Android 10–15, plus a built-in **`⋮ → Apps`** launcher (`TYPE_START_APP`) and **`⋮ → Recents`** button.
  - **Mode A — Main Screen Mirror (Full or Cropped):** Mirrors the host's main display with optional crop (for masking damaged screen regions), optional **`Host OLED Off`**, and an in-stream **`⋮ → OLED`** toggle.
- **Auto-Fit Client Screen Geometry:** Automatically detects the client device's native landscape resolution (aligned to 8 px H.264 macroblocks) and DPI on first launch, with a one-tap **`Auto-Fit`** preset chip.
- **Android 16 Fullscreen Expansion + `⋮ → Full`:** Forces non-resizable and portrait-locked apps to expand full-width across landscape tablet displays, with an in-stream **`⋮ → Full`** button to snap boxed apps fullscreen.
- **3-Stage `Fix Host` Display Rescue:** Built-in recovery tool for Samsung Exynos / AOSP ROMs if host OLED power-off + physical power button leaves the host screen dim or stuck on a duplicate lockscreen (`Quick Display & Backlight Reset`, `Restart SystemUI`, or `Soft Restart Display Stack`).
- **MediaTek Hardware Low-Latency + High-Perf Wi-Fi Lock:** Automatically probes `vdec-lowlatency` when supported, holds `WIFI_MODE_FULL_HIGH_PERF` during streaming, and provides a toggleable live HUD (`WxH | fps d:drop | dec:ms b:buf | gap:ms | kbps q:adbQ`).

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
| **Client (Terminal)** | **Alcatel One Touch Pixi 3 (10) LTE** (MT8127, Mali-450 MP4, 1 GB RAM, 1280×800 IPS) | Android 5.0 Lollipop (API 21) | ~44 MB RAM PSS; verified with `Zero-Reorder SPS Patch` in Mode C & Mode A |
| **Host (Phone)** | **Samsung Galaxy S10 (SM-G973F)** (Exynos 9820, Magisk root) | EvolutionX (Android 16) | Verified with Mode C `1280x800/200`, Mode A cropping, and `Fix Host` rescue |

### Compatible Legacy Client Devices (Android 5.0+ / API 21+)
Any Android 5.0–15 device with a hardware H.264 (`video/avc`) `MediaCodec` decoder and Wi-Fi should work, including:
- **MediaTek (`MT8127`, `MT8163`, `MT8173`, `MT6735`, `MT6753`):** Alcatel Pixi 3/4, Lenovo Tab 2/3/4/E, Amazon Fire 7/HD 8/HD 10 (5th–9th gen), Acer Iconia One, ASUS ZenPad. *(Automatically attempts `vdec-lowlatency` + `Zero-Reorder SPS Patch`.)*
- **Qualcomm Snapdragon (`MSM8916` / S410, S615, S800/801, S808/810, S820):** Nexus 5/6/7 (2013), Galaxy Tab A/E/S2, Moto G/E/X, LG G3/G4/V20, Xperia Z2/Z3 Tablet Compact, OnePlus One/2/3.
- **Samsung Exynos (`5420/5433/7420/7870`):** Galaxy Tab S/S2/A (2016), Galaxy S5/S6/S7, Note 4/5.
- **Intel Atom x86 (`Z3560/Z3580/Z3735`):** ASUS ZenPad S 8.0 / MeMO Pad, Dell Venue 7/8, Lenovo Yoga Tablet 2, Nokia N1.

### Compatible Modern Host Devices (Android 10–16)
- **Android 16 (Pixel, EvolutionX, LineageOS 23+, OneUI 8):** Use **Mode C (Overlay Display)** for reliable app launching, or **Mode B** with the built-in **`⋮ → Apps`** launcher.
- **Android 10–15:** Both **Mode C (Overlay Display)** and **Mode B (Virtual Display)** work smoothly.
- **Android 5.0–9.0:** Use **Mode A (Main Screen Mirror)**.
- **Samsung Exynos Hosts:** Keep `Codec Options` **blank** for lowest latency and to avoid `profile=1` without `level` encoder rejections. If using `Host OLED Off (Mode A)`, exit cleanly or use **`⋮ → OLED`** rather than pressing the physical Power button; if the screen sticks dim, use **`Fix Host`**.

---

## Quick Start

### 1. Enable ADB over TCP/IP on the Host Phone
Connect your host phone once to a PC (or use a root terminal / Termux / Magisk boot script) and enable port `5555`:

```bash
adb tcpip 5555
```

> **Tip for rooted hosts:** A Magisk `service.sh` can set `setprop service.adb.tcp.port 5555 && stop adbd && start adbd` at boot, and appending the terminal's public key (from **`ADB Key`** in the app) to `/data/misc/adb/adb_keys` skips RSA prompts permanently.

### 2. Install & Connect the Legacy Client Device
1. Install **`scrcpy-terminal-v2.6.apk`** via any of:
   - [**GitHub Releases**](https://github.com/t8ja/scrcpy-terminal/releases/latest) or the [**project website**](https://t8ja.github.io/scrcpy-terminal/) (direct APK download)
   - [**Obtainium**](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22com.pixi3.scrcpy%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Ft8ja%2Fscrcpy-terminal%22%2C%22author%22%3A%22t8ja%22%2C%22name%22%3A%22Scrcpy%20Terminal%22%7D) (1-click install & automatic GitHub updates)
   - **Self-Hosted F-Droid Repo** (F-Droid / Droid-ify / Neo Store): `https://t8ja.github.io/scrcpy-terminal/fdroid/repo` (`SHA-256: 932AEB7110154DE913D957E82FD0CD0EBDC6F3B9D7859BE184D76952ACE138A8`, QR code on the [website](https://t8ja.github.io/scrcpy-terminal/#fdroid-repo))
2. Connect the client device to the host phone's **Wi-Fi Hotspot** (or the same local Wi-Fi network).
3. Open **Scrcpy Terminal**:
   - On a hotspot, the host gateway IP (e.g. `192.168.43.1`) is auto-detected; on a LAN, enter the host phone's Wi-Fi IP.
   - Tap **`Auto-Fit`** to match the client device's native screen resolution and DPI.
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

To build completely from source (compiling `scrcpy-server` from the pinned `third_party/scrcpy` submodule and producing an unsigned APK for F-Droid):

```bash
git submodule update --init
./build_apk.sh --build-server-from-source --unsigned
```

### Gradle Build
If you have Gradle installed locally (no wrapper JAR is committed in this repository):

```bash
gradle assembleRelease
```

See [CONTRIBUTING.md](CONTRIBUTING.md), [SECURITY.md](SECURITY.md), and [`packaging/fdroid/com.pixi3.scrcpy.yml`](packaging/fdroid/com.pixi3.scrcpy.yml) for contribution, security, and F-Droid packaging details.

---

## Sources, Specifications & Dependencies

| Component | Source & Version | Role in `scrcpy-terminal` | License |
| :--- | :--- | :--- | :--- |
| **Bundled server JAR** | [`Genymobile/scrcpy` `v5.0.1`](https://github.com/Genymobile/scrcpy/releases/tag/v5.0.1) (commit [`dc8a55a`](https://github.com/Genymobile/scrcpy/commit/dc8a55a24c27ae78ae202b5a3288da681d0f141a)) | Unmodified [`scrcpy-server-v5.0.1`](https://github.com/Genymobile/scrcpy/releases/download/v5.0.1/scrcpy-server-v5.0.1) bundled at [`app/src/main/assets/scrcpy-server.jar`](app/src/main/assets/scrcpy-server.jar) (`SHA-256: 764eb6f79811d5211fe9df341120882ba9994c7a61b897d7bf3fb662e53bc536`), and [`server/`](https://github.com/Genymobile/scrcpy/tree/v5.0.1/server) video/control wire protocol reference | Apache-2.0 |
| **ADB wire & SYNC protocol** | AOSP [`packages/modules/adb`](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main) ([`protocol.txt`](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/protocol.txt), [`SYNC.TXT`](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/SYNC.TXT)) | Clean-room pure-Java TCP/IP transport & `SYNC` file-push implementation in `com.pixi3.scrcpy.adb` | Apache-2.0 |
| **ADB RSA public key format** | AOSP [`libcrypto_utils/android_pubkey.c`](https://android.googlesource.com/platform/system/core/+/refs/heads/main/libcrypto_utils/android_pubkey.c) | 524-byte little-endian Montgomery `RSAPublicKey` serialization in `AdbKeyPair.java` | Apache-2.0 |
| **H.264 / AVC specification** | [ITU-T Rec. H.264 / ISO/IEC 14496-10](https://www.itu.int/rec/T-REC-H.264) | Annex B NAL framing, Exp-Golomb coding, and SPS VUI bitstream restriction parameters in `H264SpsPatcher.java` | Specification |
| **Android Framework SDK (API 21+)** | [`MediaCodec`](https://developer.android.com/reference/android/media/MediaCodec), [`SurfaceView`](https://developer.android.com/reference/android/view/SurfaceView), [`WifiManager`](https://developer.android.com/reference/android/net/wifi/WifiManager) | Hardware AVC decode, zero-copy rendering, high-perf Wi-Fi lock, and optional MediaTek `vdec-lowlatency` OMX parameter fallback | Apache-2.0 |
| **Unit testing *(test-only)*** | [JUnit 4 (`junit:junit:4.13.2`)](https://junit.org/junit4/) | Host-side protocol & parser tests in `ProtocolAndAdbTest.java` (not bundled in the APK) | EPL-1.0 |

---

## Credits & License

Co-authored by **t8ja** & **Neon** — see [AUTHORS.md](AUTHORS.md).

[Apache License 2.0](LICENSE) (see [NOTICE](NOTICE) for third-party attributions). *Android is a trademark of Google LLC; Samsung Galaxy and Alcatel Pixi are trademarks of their respective owners.*
