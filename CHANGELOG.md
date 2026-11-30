# Changelog

All notable releases of **scrcpy-terminal** are archived in Git tags and under `releases/`.
Earlier development milestones (`v1.0-pixi3` through `v2.4-pixi3`) are preserved under their original tags; starting with **`v2.5`**, releases use simplified single-number versioning (`vX.Y`, with Android's required monotonic `versionCode` kept internal in `app/build.gradle` / `build_apk.sh`).

---

## `v2.5` — General-Purpose Public Release (`scrcpy-terminal-v2.5.apk`)
- Rebranded from *Pixi 3 Scrcpy* to **Scrcpy Terminal** for any legacy Android 5.0+ (API 21+) tablet or phone acting as a wireless terminal for a modern Android host.
- **Auto-Fit Client Display Detection:** Automatically detects the legacy client's native landscape resolution (rounded to 8 px H.264 macroblocks, capped at 1920×1200) and DPI on fresh installs, plus a one-tap **`Auto-Fit`** preset chip and **`No Crop`** chip.
- Generalized UI labels (`Fix Host`, `Host OLED Off`, `Select Host H.264 Encoder`, `Launch App on Host Display`) while preserving the `com.pixi3.scrcpy` package ID so existing installs upgrade in place without losing saved ADB keys or preferences.
- Added full public repository documentation (`README.md`, `LICENSE`, `NOTICE`, `AUTHORS.md`, `CHANGELOG.md`) and simplified release filenames.

## `v2.4-pixi3` — Multi-Stage Host Rescue & In-Stream OLED Toggle
- Upgraded `Fix Host` (`Fix S10`) into a 3-stage rescue menu:
  1. Quick Display & Backlight Reset (forced HWC `OFF → ON` cycle, AOD-free 1.5 s `SLEEP → WAKEUP`, brightness nudge, root backlight sysfs + `lights` HAL reset, and diagnostics).
  2. Restart SystemUI / Lockscreen (Root, keeps open apps).
  3. Soft Restart Display Stack (Root, `stop; sleep 1; start`, ~10 s recovery without cold reboot).
- Added **`⋮ → OLED`** in-stream toggle for Mode A so users can safely turn the host screen on/off without pressing the physical Power button.

## `v2.3-pixi3` — Safe Host OLED Power Restoration
- Launched main sessions from a disposable server JAR copy (`/data/local/tmp/pixi3-scrcpy-run.jar`) with `cleanup=true` so `scrcpy-server`'s `CleanUp` watchdog restores `POWER_MODE_NORMAL` even on Wi-Fi drops/crashes while keeping the cached JAR intact.
- Explicitly sent `TYPE_SET_DISPLAY_POWER(true)` on clean exit before closing sockets.
- Changed `Host OLED Off (Mode A)` default to unchecked (`prefsVersion = 3`).

## `v2.2-pixi3` — Zero-Reorder SPS Patcher, Fullscreen App Expansion & Persistent HUD
- Added [`H264SpsPatcher`](app/src/main/java/com/pixi3/scrcpy/core/H264SpsPatcher.java) to inject `bitstream_restriction_flag=1` with `max_num_reorder_frames=0` and `max_dec_frame_buffering=1` directly into H.264 SPS NALUs, eliminating multi-frame decoder queues on legacy MediaTek/ARM decoders.
- Added Android 16 fullscreen expansion settings (`force_resizable_activities`, `enable_non_resizable_multi_window`, optional `enable_freeform_support=0`, `wm set-ignore-orientation-request`) plus in-stream **`⋮ → Full`** task maximizer.
- Added persistent `Show HUD` checkbox synced with in-stream **`⋮ → HUD`**.

## `v2.1-pixi3` — Mode C Reliability, MediaTek Low-Latency & Wi-Fi Lock
- Preserved cached server JAR for `list_displays`, `list_encoders`, and `list_apps`, fixing Mode C startup and `⋮ → Apps`.
- Added orphan server `pkill`, MediaTek `"vdec-lowlatency"=1`, `WIFI_MODE_FULL_HIGH_PERF` `WifiLock`, and extended HUD (`dec:ms b:buf | gap:ms`).

## `v2.0-pixi3` — Dual-Thread MediaCodec, Backpressure & Mode C Overlay Display
- Rewrote decoder into a dual-thread async `MediaCodec` pipeline with `THREAD_PRIORITY_URGENT_DISPLAY` render loop.
- Added ADB receive-window backpressure (`maxBufferedChunks = 2`) to eliminate Wi-Fi bufferbloat.
- Added **Mode C: Overlay Display** (`overlay_display_devices`) to work around Android 16 QPR2/3 `--new-display` app-launch restrictions, plus in-stream **`⋮ → Apps`** launcher (`TYPE_START_APP`).
- Set blank `video_codec_options` and 30 fps as lowest-latency defaults.

## `v1.1-pixi3` — Exynos Encoder Compatibility & Encoder Picker
- Fixed Samsung Exynos `MediaCodec$CodecException` caused by passing `profile=1` without `level`.
- Added codec presets and live **`Encoders`** host query picker.

## `v1.0-pixi3` — Initial Pure-Java Android 5.0 Client
- Initial zero-AndroidX, zero-native-`.so` pure-Java ADB TCP/IP client + RSA auth + `scrcpy` v5.0.1 protocol supporting Mode B (`new_display`) and Mode A (cropped main screen mirror).
