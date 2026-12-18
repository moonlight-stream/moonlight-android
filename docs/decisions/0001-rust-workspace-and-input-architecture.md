# ADR-0001: Modular Cargo Workspace and Rust-Owned Input Architecture

- **Status:** Accepted
- **Date:** 2026-12-18

## Context
Upstream Moonlight Android implements virtual controllers (`VirtualController.java`), keyboard translation (`KeyboardTranslator.java`), and session management in Java, delegating network transport to `moonlight-common-c` via `simplejni.c`. This couples visual Android `View` widgets directly to GameStream packet calls and lacks unified state management for mixed keyboard/mouse/gamepad inputs, multi-touch shared bindings, or custom layouts.

## Decision
We adopt a modular Cargo workspace under `crates/` where Rust owns:
1. Core domain types (`moonlight-core`)
2. Input state machine and reference-counted binding dispatch (`moonlight-input-engine`)
3. Versioned portable controller profiles (`moonlight-controller-profile`)
4. Touchscreen virtual controller runtime (`moonlight-virtual-controller`)
5. Visual editor command/layout engine (`moonlight-controller-editor-core`)
6. Protocol & session state machine (`moonlight-protocol`, `moonlight-session`)
7. JNI FFI boundary (`moonlight-android-bridge`)

Android remains responsible for `MediaCodec` video decoding, `AudioTrack` output, `Surface` rendering, IME software keyboard invocation, haptics, and UI rendering, consuming the Rust engine via JNI.

## Consequences
- All input-state logic, profile validation, and editor math can be tested deterministically on the host with `cargo test` without requiring an Android emulator.
- Temporary FFI bridges to `moonlight-common-c` / `MoonBridge` are permitted during migration until `crates/protocol` and `crates/streaming` replace them.
