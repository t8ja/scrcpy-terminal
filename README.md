# Pixi 3 Scrcpy Client (Android 5.0 / API 21)

Ultra-lean, low-latency `scrcpy` v5.0.1 Android client tailored for the **Alcatel One Touch Pixi 3 (10) LTE** (Android 5.0 Lollipop, API 21, MediaTek MT8127 `armeabi-v7a`, 1 GB RAM, 1280×800 IPS, 2.4 GHz Wi-Fi) connecting to a **Samsung Galaxy S10 (SM-G973F)** running **EvolutionX (Android 16)** over its 2.4 GHz mobile hotspot.

## Highlights (`v2.1-pixi3`)

- **Zero native `.so` binaries / zero AndroidX bloat:** Pure-Java ADB TCP/IP client + pure Android Framework SDK (`Activity`, `SurfaceView`, `MediaCodec`), avoiding API 24+/30+ `libadb.so` Bionic linker crashes on Lollipop.
- **Bundled official `scrcpy-server` v5.0.1** (persisted with `cleanup=false` at `/data/local/tmp/pixi3-scrcpy-server-5.0.1.jar` for instant reconnects & live `list_apps=true`):
  - **Mode C (Overlay Display — Recommended for Android 16):** Creates a native `1280x800/200` system secondary display via `settings put global overlay_display_devices`, discovers its `display_id`, streams it natively (fixing Android 16 QPR2/3 `--new-display` app-launch failures), and deletes the setting automatically on exit.
  - **Mode B (Virtual Display `new_display=1280x800/200`):** Includes built-in **`⋮ → Apps`** launcher (`list_apps=true` + `TYPE_START_APP`) and **`⋮ → Recents`** focus button.
  - **Mode A (Cropped Main Screen `crop=1440:2304:0:0`):** Configurable `max_size` (`960`/`1024`/`1280`) + optional S10 OLED power-off.
- **Low-latency tuning for MT8127 + 2.4 GHz Wi-Fi:**
  - **MediaTek hardware low-latency mode:** Configures `MediaCodec` with `"vdec-lowlatency" = 1` (`OMX.MTK.index.param.video.LowLatencyDecode`) with automatic fallback.
  - **Dual-thread asynchronous `MediaCodec` pipeline:** Dedicated `THREAD_PRIORITY_URGENT_DISPLAY` output render thread wakes the microsecond decoding completes, drops stale frames, and renders directly onto `SurfaceView`.
  - **ADB receive-window backpressure (`maxBufferedChunks = 2`):** Defers ADB `OKAY` when 2 chunks are queued so stale frames drop at the S10 encoder instead of piling up in RAM.
  - **High-performance Wi-Fi lock (`WIFI_MODE_FULL_HIGH_PERF`):** Prevents MediaTek 802.11 DTIM power-save sleep spikes across reconnects.
  - **Live diagnostic HUD:** `WxH | fps d:drop | dec:ms b:buf | gap:ms | kbps q:adbQ`.

## Build

```bash
./build_apk.sh
```

Signed APK output: `app/build/outputs/apk/release/pixi3-scrcpy-release.apk`.
