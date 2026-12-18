# Architecture — Moonlight Rust

## 1. Current Baseline (Upstream Moonlight Android)

The repository was forked from `moonlight-stream/moonlight-android` at commit `c1836b55` (`v12.2`, `versionCode 315`).

### Existing Components
- **Android UI & Lifecycle (`app/src/main/java/com/limelight/`):**
  - `PcView.java`, `AppView.java`, `Game.java` (streaming activity, input dispatch, lifecycle)
  - `binding/video/MediaCodecDecoderRenderer.java` (hardware video decoding)
  - `binding/audio/AndroidAudioRenderer.java` (Android audio playback)
  - `binding/input/virtual_controller/` (legacy Xbox-only touchscreen overlay: `VirtualController`, `AnalogStick`, `DigitalButton`, `DigitalPad`, `LeftTrigger`, `RightTrigger`)
  - `binding/input/KeyboardTranslator.java`, `ControllerHandler.java`
- **Native C / JNI (`app/src/main/jni/`):**
  - `moonlight-core/simplejni.c`, `callbacks.c`, `minisdl.c`
  - `moonlight-core/moonlight-common-c/` (git submodule: GameStream/Sunshine protocol, ENet UDP input/control, RTSP, video/audio depacketization)
  - `evdev_reader/evdev_reader.c`

## 2. Target Modular Rust Architecture

```text
moonlight-rust/
├── Cargo.toml                        # Workspace root
├── crates/
│   ├── core/                         # Shared IDs, modes, errors, telemetry types
│   ├── protocol/                     # Moonlight/GameStream & controller-only protocol types + wire framing
│   ├── session/                      # Session lifecycle state machine (GameStream / RemoteDesktop / ControllerOnly)
│   ├── input-engine/                 # Unified Rust input engine (ref-counted keys, toggles, multi-touch, deadzones, reset)
│   ├── controller-profile/           # Versioned JSON profile schema (v1), validation, migration, presets
│   ├── virtual-controller/           # Runtime touchscreen controller evaluator (Xbox, Switch, Custom)
│   ├── controller-editor-core/       # Visual editor state machine (undo/redo, grid snap, alignment, layers)
│   └── android-bridge/               # JNI/C FFI bridge to Android Kotlin/Java & MediaCodec/Audio
├── app/                              # Android application (Gradle + Kotlin/Java + NDK)
├── profiles/                         # Built-in portable controller profiles (Xbox, Switch, MMORPG, RTS, Desktop)
└── docs/                             # Architecture, Roadmap, Progress, ADRs
```

## 3. Architectural Separation of Concerns

1. **Visual Layout vs. Input Protocol:**
   A virtual controller's appearance (e.g., Nintendo Switch ABXY placement, Xbox layout, or custom MMORPG grid) is decoupled from its underlying `InputBinding` (Keyboard, Mouse, Gamepad, Combination, LayerSwitch, etc.).
2. **Deterministic Input Engine:**
   All virtual and physical inputs flow through `input_engine::InputEngine`. Every physical/touch source (`InputSourceId`) owns its active bindings. Reference counting (`BTreeMap<KeyCode, usize>`, `BTreeMap<MouseButton, usize>`, etc.) ensures that if two buttons map to the same key (e.g., `Space`), releasing one does not prematurely release the key while the other is held.
3. **Fail-Safe Input Cleanup:**
   `InputEngine::release_all()` deterministically emits key-up, mouse-up, and zeroed gamepad/axis events on disconnect, profile switch, hide, or Android `onPause`.
4. **Three First-Class Operating Modes:**
   - `OperatingMode::GameStreaming`
   - `OperatingMode::RemoteDesktop`
   - `OperatingMode::ControllerOnly` (see ADR-0002)
