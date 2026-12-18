# Roadmap — Moonlight Rust

## Phase 0: Repository Audit & Engineering Foundation [Done]
- Clone and audit `zesakain/moonlight-rust` and submodules (`moonlight-common-c`).
- Establish `AGENTS.md`, `docs/ARCHITECTURE.md`, `docs/ROADMAP.md`, `docs/PROGRESS.md`, and ADRs.
- Set up Rust toolchain and Cargo workspace.

## Phase 1: Rust Input Foundation [In Progress]
- `crates/core`: Operating modes, key codes, mouse buttons, gamepad flags, error types.
- `crates/input-engine`:
  - Platform-independent `InputEvent` / `DispatchEvent` types.
  - Reference-counted keyboard, mouse button, and gamepad button ownership.
  - Independent multi-touch source tracking (`TouchSourceId`).
  - Toggle, momentary, hold, and combo-key state machines.
  - Analog dead-zone & diagonal/keyboard-directional (WASD) mapping.
  - Deterministic `release_all()` on disconnect, profile change, hide, or lifecycle pause.
  - Comprehensive unit and regression tests.

## Phase 2: Virtual Controller Framework & Profile Format [In Progress]
- `crates/controller-profile`:
  - Versioned JSON schema (`schema_version: 1`) with strict validation and safe error reporting.
  - Built-in preset generators: Xbox 360/One, Nintendo Switch (visual layout), Remote Desktop touchpad, Custom MMORPG/RTS.
- `crates/virtual-controller`:
  - Runtime hit-testing, multi-touch routing, radial menu evaluation, layer switching, touchpad relative/absolute delta calculation, scroll wheel/button dispatch.

## Phase 3: Custom Controller Editor Core [In Progress]
- `crates/controller-editor-core`:
  - Drag, resize, duplicate, delete, undo/redo command stack.
  - Grid snapping, alignment guides, safe-area clamping, landscape/portrait layout support.
  - Profile import/export validation.

## Phase 4: Remote Desktop & Controller-Only Session Architecture
- `crates/protocol` & `crates/session`:
  - GameStream / Sunshine / Apollo capability negotiation.
  - Genuine Controller-Only session protocol (encrypted authenticated input-only transport + host companion specification, clearly separated from hidden-video fallback).
  - Reconnection and safe input-state recovery.

## Phase 5: Android Bridge & UI Integration
- `crates/android-bridge`: JNI exports (`cdylib`) for `InputEngine`, `VirtualControllerRuntime`, `EditorSession`, and `SessionManager`.
- Android Gradle/NDK integration (`cargo-ndk` / CMake) and Kotlin/Java UI for Mode Selector, Custom Controller Editor, and Remote Desktop Touchpad.

## Phase 6: Streaming Core Migration & Stabilization
- Migrate RTSP/ENet/control stream into Rust (`crates/protocol`, `crates/transport`, `crates/streaming`).
- Performance benchmarking, security audit, and reproducible APK builds.
