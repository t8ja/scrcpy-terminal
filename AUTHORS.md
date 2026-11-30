# Authors & Credits

`scrcpy-terminal` is co-authored by:

- **t8ja** — Project creator, concept (repurposing legacy Android tablets/phones as wireless terminals for modern phones), real-hardware testing on Alcatel Pixi 3 (10) LTE + Samsung Galaxy S10 (EvolutionX Android 16), latency & UX validation.
- **Neon** (`neon@antigravity.dev`) — Pure-Java ADB TCP/IP client & RSA crypto implementation, `scrcpy` v5.0.1 wire protocol integration, dual-thread `MediaCodec` pipeline, H.264 SPS zero-reorder bitstream patcher, Android 16 Overlay Display & multi-stage display rescue engineering.

## Upstream & Open-Source Credits

- **[Genymobile/scrcpy](https://github.com/Genymobile/scrcpy)** by **Romain Vimont** (`rom1v`) & Genymobile — Provides the bundled `scrcpy-server` v5.0.1 JAR and control/video streaming architecture (Apache License 2.0).
- **Android Open Source Project (AOSP)** — ADB TCP/IP & `SYNC` wire protocol, `MediaCodec`, and `SurfaceView` APIs.
- **ITU-T H.264 / AVC Specification** — Exp-Golomb / VUI bitstream structure used in `H264SpsPatcher.java` to eliminate hardware decoder reorder buffering.
