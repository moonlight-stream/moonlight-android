# AGENTS.md — Multi-Agent Collaboration & Engineering Standards

This repository (`zesakain/moonlight-rust`) is an independent, Rust-powered evolution of Moonlight Android into a next-generation game streaming client, remote desktop client, and universal programmable virtual controller platform.

## 1. Repository Rules for All Agents (Antigravity, Codex, etc.)

1. **Read before modifying:** Always read `AGENTS.md`, `docs/ARCHITECTURE.md`, `docs/ROADMAP.md`, `docs/PROGRESS.md`, and relevant `docs/decisions/*.md` before making architectural or cross-crate changes.
2. **Preserve existing work:** Do not overwrite another agent's implementation or silently remove existing functionality without a documented ADR in `docs/decisions/`.
3. **Branching & commits:**
   - Use focused, descriptive commits.
   - Avoid destructive Git operations (`reset --hard`, force-push to shared branches).
4. **Honesty & verification:**
   - Never claim a feature is complete unless implemented and verified by tests or builds.
   - Clearly distinguish between **implemented**, **partially implemented**, **experimental**, and **planned** functionality in `docs/PROGRESS.md`.
5. **Licensing:**
   - Upstream Moonlight Android and `moonlight-common-c` are licensed under **GPL-3.0** (`LICENSE.txt`).
   - All Rust crates and new code in this repository must remain license-compatible (GPL-3.0-or-later or compatible permissive crates such as MIT/Apache-2.0).

## 2. Build & Verification Commands

### Rust Workspace
```powershell
cargo fmt --all --check
cargo clippy --workspace --all-targets -- -D warnings
cargo test --workspace
```

### Android App (requires Android SDK + NDK 29.0.14206865 + Java 25)
```powershell
./gradlew build
```

## 3. Coding Standards

- **Safe Rust first:** Isolate and document any `unsafe` code (primarily in `crates/android-bridge` for JNI FFI).
- **Input safety:** Never allow stuck keys, stuck mouse buttons, or permanently held analog states on disconnect, profile switch, layer change, or lifecycle pause.
- **No allocations in hot paths:** Input event dispatch and state transitions must avoid unnecessary heap allocations.
