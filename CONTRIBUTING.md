# Contributing to `scrcpy-terminal`

Thank you for your interest in contributing! `scrcpy-terminal` is a pure-Java Android client engineered to turn legacy Android 5.0+ tablets and phones into ultra-lean, low-latency wireless display terminals for modern Android phones.

## Core Design Constraints

Before submitting a pull request, please keep these architectural invariants intact:

- **Pure Java 8, Zero AndroidX, Zero Native `.so` Binaries:** Keep `minSdk 21`, `targetSdk 28`, Java 8 bytecode (`--release 8`), and zero native `.so` libraries so a single lightweight APK runs across `armeabi-v7a`, `arm64-v8a`, and `x86` devices down to Android 5.0 Lollipop with 1 GB RAM.
- **No API 24+ Standard Library Calls:** Avoid APIs missing on Android 5.0 (such as `java.util.Base64` or `java.time.*`); use Android Framework equivalents or lightweight pure-Java helpers (e.g., `Base64Util`).
- **Preserve Package ID & Preferences Compatibility:** Keep `applicationId "com.pixi3.scrcpy"` and `PREFS_NAME = "pixi3_scrcpy_prefs"` so existing devices can sideload updates in place without losing saved ADB RSA keys or display presets.
- **Upstream `scrcpy-server` Integrity:** Keep `app/src/main/assets/scrcpy-server.jar` unmodified from upstream [`Genymobile/scrcpy`](https://github.com/Genymobile/scrcpy) and update [`NOTICE`](NOTICE) if bumping the bundled server version.

## Development & Offline Build Setup

Requires JDK 17+ and Android SDK (`platforms/android-34`, `build-tools/35.0.0`):

```bash
git clone https://github.com/t8ja/scrcpy-terminal.git
cd scrcpy-terminal
./build_apk.sh
```

Or using a local Gradle installation (no wrapper JAR is committed):

```bash
gradle assembleRelease
```

## Real-Hardware Testing

When submitting encoder, decoder, or display-mode fixes, please include:

- **Client device:** Model, SoC, Android version, RAM, and resolution.
- **Host device:** Model, SoC, Android version / ROM, and Display Mode (`Mode A`, `Mode B`, or `Mode C`).
- **Live HUD line:** Enable `Show HUD` (`⋮ → HUD`) and share a representative reading (e.g., `1280x800 | 30fps d:0 | dec:14ms b:1 | gap:33ms | 3800kbps q:0`).
- **Host rescue diagnostics (if relevant):** Paste the Stage 1 `Fix Host` output (`root=... bl=... pwr=... alpm=... | dumpsys display`).
