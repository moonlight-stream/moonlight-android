# Changelog

All notable changes to Moonlight Rust will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added
- Multi-agent collaboration standards (`AGENTS.md`), architecture (`docs/ARCHITECTURE.md`), roadmap (`docs/ROADMAP.md`), progress log (`docs/PROGRESS.md`), and ADRs (`0001`, `0002`).
- Modular Cargo workspace (`Cargo.toml`) with 8 crates: `moonlight-core`, `moonlight-input-engine`, `moonlight-controller-profile`, `moonlight-virtual-controller`, `moonlight-controller-editor-core`, `moonlight-protocol`, `moonlight-session`, and `moonlight-android-bridge`.
- Unified Rust input engine with reference-counted bindings, toggle/momentary/hold/combo support, 8-way WASD directional mapping, radial dead zones, momentary layer switching, and deterministic `release_all()`.
- Versioned (`schema_version: 1`) controller profile schema with validation and presets (`xbox_standard`, `nintendo_switch_layout`, `mmorpg_sample`, `remote_desktop_default`).
- Visual controller editor core with undo/redo, grid snapping, safe-area clamping, alignment, and JSON import/export.
- GameStream input packet translation, Controller-Only replay-protected envelope, `StreamingSession` lifecycle cleanup, and C-ABI `android-bridge` FFI.
- GitHub Actions CI workflow (`.github/workflows/rust.yml`) for `cargo fmt`, `cargo clippy`, and `cargo test`.
