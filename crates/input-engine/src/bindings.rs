use moonlight_core::{GamepadButton, GamepadStick, GamepadTrigger, KeyCode, MouseButton};
use serde::{Deserialize, Serialize};

/// How a button or control responds to touch press/release.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum TouchBehavior {
    /// Active while pressed, released when finger lifts or leaves.
    #[default]
    Momentary,
    /// First press activates and holds; second press deactivates and releases.
    Toggle,
    /// Explicit hold mode (semantically identical to momentary press-and-hold,
    /// often rendered with hold indicator).
    Hold,
}

/// A combination of modifier/base keys pressed together (e.g. `Ctrl + 1` or `Alt + Tab`).
#[derive(Debug, Clone, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub struct CombinationBinding {
    pub keys: Vec<KeyCode>,
}

/// Directional 4-key binding (e.g. WASD or Arrow keys) for joysticks or D-pads.
#[derive(Debug, Clone, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub struct DirectionalBinding {
    pub up: KeyCode,
    pub down: KeyCode,
    pub left: KeyCode,
    pub right: KeyCode,
}

/// What a virtual control or physical input maps to.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum InputBinding {
    /// Single keyboard key (e.g. `F`, `1`, `LEFT_SHIFT`).
    Keyboard { key: KeyCode },
    /// Simultaneous key combination (e.g. `Ctrl + 1`).
    Combination(CombinationBinding),
    /// Mouse button (Left, Right, Middle, X1, X2).
    MouseButton { button: MouseButton },
    /// Relative or absolute mouse pointer movement.
    MouseMove {
        mode: MouseMoveMode,
        #[serde(default = "default_sensitivity")]
        sensitivity: f32,
    },
    /// Mouse wheel scroll (vertical or horizontal).
    Scroll {
        axis: ScrollAxis,
        /// Positive for up/right, negative for down/left; magnitude in wheel notches * 120.
        delta: i16,
    },
    /// Gamepad digital button (A, B, X, Y, bumpers, D-pad, etc.).
    GamepadButton { button: GamepadButton },
    /// Gamepad analog stick (Left or Right).
    GamepadStick {
        stick: GamepadStick,
        #[serde(default = "default_deadzone")]
        dead_zone: f32,
        #[serde(default = "default_sensitivity")]
        sensitivity: f32,
    },
    /// Gamepad analog trigger (Left or Right).
    GamepadTrigger { trigger: GamepadTrigger },
    /// Maps a 2D stick/D-pad onto 4 keyboard keys (supports 8-way diagonals).
    KeyboardDirectional {
        #[serde(flatten)]
        keys: DirectionalBinding,
        #[serde(default = "default_activation_threshold")]
        threshold: f32,
    },
    /// Switches the active virtual controller layer.
    LayerSwitch {
        target_layer: String,
        #[serde(default)]
        momentary: bool,
    },
    /// Requests the host/Android UI to show or toggle the software keyboard.
    InvokeSoftwareKeyboard,
    /// Unbound / visual-only placeholder.
    None,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum MouseMoveMode {
    #[default]
    Relative,
    Absolute,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum ScrollAxis {
    #[default]
    Vertical,
    Horizontal,
}

const fn default_sensitivity() -> f32 {
    1.0
}

const fn default_deadzone() -> f32 {
    0.12
}

const fn default_activation_threshold() -> f32 {
    0.30
}

/// High-level action produced by a component for the input engine.
#[derive(Debug, Clone, PartialEq)]
pub enum BindingAction {
    Press,
    Release,
    /// Normalized 2D axis in `[-1.0, 1.0]`.
    Axis2D {
        x: f32,
        y: f32,
    },
    /// Normalized 1D axis in `[0.0, 1.0]`.
    Axis1D {
        value: f32,
    },
    /// Pointer delta in logical pixels.
    PointerDelta {
        dx: f32,
        dy: f32,
    },
    /// Normalized absolute pointer position in `[0.0, 1.0]`.
    PointerAbsolute {
        x: f32,
        y: f32,
    },
    /// Scroll delta in high-res units (120 = 1 notch).
    ScrollDelta {
        dx: i16,
        dy: i16,
    },
}
