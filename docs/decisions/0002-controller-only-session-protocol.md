# ADR-0002: Controller-Only Mode Protocol Investigation and Design

- **Status:** Proposed / Under Investigation
- **Date:** 2026-12-18

## Context
Moonlight Rust requires a genuine **Controller-Only Mode** where the Android device operates as a standalone wireless virtual controller with:
- No video transmission or decoding
- No audio transmission or decoding
- Low-latency input transmission, connection monitoring, and safe input-state recovery

### Upstream Protocol Findings (`moonlight-common-c`)
Inspection of `moonlight-common-c/src/Limelight.h` and upstream GameStream/Sunshine architecture shows:
1. Standard GameStream/Sunshine sessions (`LiStartConnection`) establish an RTSP session, video RTP/UDP stream (port 47998), audio RTP/UDP stream (port 48000), and ENet control/input stream (port 47999).
2. `LiStartConnection` treats video traffic absence (`ML_ERROR_NO_VIDEO_TRAFFIC = -100`, `ML_ERROR_NO_VIDEO_FRAME = -101`) as a fatal connection error and tears down the session.
3. Sunshine/Apollo currently do not expose a standardized input-only RTSP/ENet session mode without a video pipeline.

## Decision
1. **Protocol Separation:** `crates/session` will model `OperatingMode::ControllerOnly` as a first-class session mode.
2. **Genuine Input-Only Transport (Target):** Design an authenticated, encrypted, replay-protected input-only session protocol (`moonlight-input-protocol` in `crates/protocol`) paired with an optional Rust host companion service (`host/`) using X25519/Ed25519 + ChaCha20-Poly1305 (or Noise/TLS) over UDP/QUIC with explicit session authorization, monotonic sequence numbers, and automatic input-state cleanup on timeout.
3. **Compatibility Fallback (Explicitly Labeled):** When connecting to an unmodified Sunshine/Apollo host without the companion service, any temporary fallback that negotiates minimal video must be explicitly surfaced to the user as a *compatibility fallback* rather than genuine controller-only mode.
