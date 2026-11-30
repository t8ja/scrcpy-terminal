# Security Policy

## Threat Model & Local-Network Design

`scrcpy-terminal` connects directly from a legacy Android client to a host Android phone over **ADB TCP/IP (`:5555`)** on a private hotspot or trusted LAN:

- **ADB RSA Authentication:** The client generates a 2048-bit RSA keypair stored privately in app `SharedPreferences` (`MODE_PRIVATE`). Connections require explicit user approval on the host (or deliberate pre-authorization via `/data/misc/adb/adb_keys` on rooted hosts).
- **Network Exposure:** ADB TCP/IP (`:5555`) grants shell-level control over the host device. Only enable `adb tcpip 5555` on trusted private hotspots or firewalled local networks—never expose port `5555` on untrusted public Wi-Fi.
- **Untrusted / Malformed Stream Parsing:** The pure-Java ADB framing layer (`AdbConnection`, `AdbProtocol`), `scrcpy` v5.0.1 packet demuxer, and H.264 SPS bitstream patcher (`H264SpsPatcher`) bounds-check header lengths and bit reads to avoid crashes or runaway allocations on corrupted Wi-Fi streams.
- **Bundled Server Binary:** `app/src/main/assets/scrcpy-server.jar` is the unmodified upstream [`Genymobile/scrcpy`](https://github.com/Genymobile/scrcpy) v5.0.1 server JAR (Apache License 2.0).

## Reporting a Vulnerability

If you discover a security vulnerability (such as RSA key leakage, command injection in ADB shell invocations, or a remotely triggerable parser crash):

1. Please **do not** disclose exploit details publicly before a fix is available.
2. Open a [GitHub Security Advisory](https://github.com/t8ja/scrcpy-terminal/security/advisories/new) or contact the maintainers directly with reproduction steps and the `scrcpy-terminal` version.
