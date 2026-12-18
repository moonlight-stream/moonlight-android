# Progress Log — Moonlight Rust

Last updated: 2026-12-18

## Status Legend
- **Implemented**: Code written, compiled, and unit-tested.
- **Partially Implemented**: Core types/logic present; integration or edge cases pending.
- **Experimental**: Prototype or protocol design not yet verified end-to-end against a host.
- **Planned**: Designed in roadmap; not yet written.

## Current Status

| Component | Status | Notes |
|---|---|---|
| Upstream Android Baseline | Implemented (Upstream) | Forked from `moonlight-stream/moonlight-android` (`c1836b55`, v12.2); submodules initialized (`moonlight-common-c`). |
| Multi-Agent Docs (`AGENTS.md`, `docs/`) | Implemented | Architecture, Roadmap, Progress, and ADRs 0001 & 0002 created. |
| `crates/core` | Implemented | Operating modes, `KeyCode` VK mapping, `ModifierFlags`, `MouseButton`, `GamepadButtons`, unit-tested. |
| `crates/input-engine` | Implemented | Ref-counted shared bindings, toggles, 8-way `KeyboardDirectional`, radial deadzone, momentary layers, deterministic `release_all()`, 7 unit tests passing. |
| `crates/controller-profile` | Implemented | Schema v1 JSON serialization, strict validation, presets (`xbox_standard`, `nintendo_switch_layout`, `mmorpg_sample`, `remote_desktop_default`), unit-tested. |
| `crates/virtual-controller` | Implemented | Multi-touch pointer routing, hit-testing, radial menus, profile switching cleanup, unit-tested. |
| `crates/controller-editor-core` | Implemented | Undo/redo, grid snap, safe-area clamping, duplicate/delete/align, JSON import/export, unit-tested. |
| `crates/protocol` | Partially Implemented | GameStream input packet translation + Controller-Only envelope & `ReplayGuard` implemented and tested; encrypted UDP/QUIC transport & host companion pending. |
| `crates/session` | Partially Implemented | Mode & `MediaPipelineConfig` state machine (`ControllerOnly` disables video/audio) + lifecycle input cleanup implemented and tested; live ENet/RTSP wiring pending. |
| `crates/android-bridge` | Partially Implemented | C-ABI FFI (`moonlight_vc_*`, `moonlight_editor_*`, `moonlight_preset_profile_json`) implemented and unit-tested; Android NDK (`cargo-ndk`) build pending. |
| Compose UI, AGSL & Custom Canvas | Partially Implemented | Lunar Design System (Dark/OLED/Light), AGSL glass shaders (API 33+ with fallback), `VirtualControllerCanvas`, and all 7 Compose screens (`MoonlightRootApp`) implemented; local Gradle/APK build not yet run (no Android SDK/NDK locally). |
| Android APK / Gradle Build | Not yet run locally | Requires Android SDK/NDK setup; CI workflow present in `.github/workflows/ci.yml`. |
