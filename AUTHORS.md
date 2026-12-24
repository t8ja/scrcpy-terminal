# Authors & Credits

`scrcpy-terminal` is co-authored by:

- **t8ja** — Project creator, concept (repurposing legacy Android tablets and phones as wireless terminals for modern phones), architecture direction, and real-hardware testing.
- **Neon** (`neon@antigravity.dev`) — Pure-Java ADB TCP/IP client & RSA crypto implementation, `scrcpy` v5.0.1 wire protocol integration, dual-thread `MediaCodec` pipeline, H.264 SPS zero-reorder bitstream patcher, Overlay Display mode, and multi-stage display rescue engineering.

## Upstream Sources, Specifications & Dependencies

- **[Genymobile/scrcpy](https://github.com/Genymobile/scrcpy)** (`v5.0.1`, commit [`dc8a55a`](https://github.com/Genymobile/scrcpy/commit/dc8a55a24c27ae78ae202b5a3288da681d0f141a)) by **Romain Vimont** (`rom1v`) & Genymobile — Provides the unmodified bundled `scrcpy-server-v5.0.1` JAR (`SHA-256: 764eb6f79811d5211fe9df341120882ba9994c7a61b897d7bf3fb662e53bc536`) and [`server/`](https://github.com/Genymobile/scrcpy/tree/v5.0.1/server) wire protocol (Apache License 2.0).
- **Android Open Source Project (AOSP)** — [`packages/modules/adb`](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main) ([`protocol.txt`](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/protocol.txt), [`SYNC.TXT`](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/SYNC.TXT)), [`libcrypto_utils/android_pubkey.c`](https://android.googlesource.com/platform/system/core/+/refs/heads/main/libcrypto_utils/android_pubkey.c), and Android Framework APIs (`MediaCodec`, `SurfaceView`, `WifiManager`) (Apache License 2.0).
- **[ITU-T Rec. H.264 / ISO/IEC 14496-10](https://www.itu.int/rec/T-REC-H.264)** — Annex B, Exp-Golomb, and SPS VUI bitstream syntax used in `H264SpsPatcher.java`.
- **[JUnit 4 (`4.13.2`)](https://junit.org/junit4/)** — Test-only dependency used in `ProtocolAndAdbTest.java` (Eclipse Public License 1.0, not bundled in the APK).
