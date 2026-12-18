use std::collections::{BTreeMap, BTreeSet};

use moonlight_core::{
    GamepadButton, GamepadButtons, GamepadStick, GamepadTrigger, KeyCode, ModifierFlags,
    MouseButton,
};

use crate::bindings::{BindingAction, InputBinding, MouseMoveMode, ScrollAxis, TouchBehavior};

/// Identifies a specific logical input owner (e.g., a virtual controller component ID).
#[derive(Debug, Clone, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct InputSourceId(pub String);

impl InputSourceId {
    pub fn new(id: impl Into<String>) -> Self {
        Self(id.into())
    }
}

/// Snapshot of the aggregated gamepad state (controller 0).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct GamepadState {
    pub buttons: GamepadButtons,
    pub left_trigger: u8,
    pub right_trigger: u8,
    pub left_stick_x: i16,
    pub left_stick_y: i16,
    pub right_stick_x: i16,
    pub right_stick_y: i16,
}

/// Events emitted by [`InputEngine`] toward the transport / MoonBridge layer.
#[derive(Debug, Clone, PartialEq)]
pub enum DispatchEvent {
    KeyDown {
        key: KeyCode,
        modifiers: ModifierFlags,
    },
    KeyUp {
        key: KeyCode,
        modifiers: ModifierFlags,
    },
    MouseMoveRelative {
        dx: i16,
        dy: i16,
    },
    MouseMoveAbsolute {
        /// Normalized `[0.0, 1.0]` X coordinate.
        x: f32,
        /// Normalized `[0.0, 1.0]` Y coordinate.
        y: f32,
    },
    MouseButtonDown {
        button: MouseButton,
    },
    MouseButtonUp {
        button: MouseButton,
    },
    MouseScrollVertical {
        amount: i16,
    },
    MouseScrollHorizontal {
        amount: i16,
    },
    GamepadState(GamepadState),
    LayerSwitchRequested {
        target_layer: String,
    },
    InvokeSoftwareKeyboard,
}

#[derive(Debug, Clone, Default)]
struct SourceHoldState {
    keys: BTreeSet<KeyCode>,
    mouse_buttons: BTreeSet<MouseButton>,
    gamepad_buttons: BTreeSet<GamepadButton>,
    left_stick: Option<(i16, i16)>,
    right_stick: Option<(i16, i16)>,
    left_trigger: Option<u8>,
    right_trigger: Option<u8>,
    toggled_active: bool,
    momentary_layer_return: Option<String>,
}

/// Unified input state machine with reference-counted bindings and deterministic cleanup.
#[derive(Debug, Default)]
pub struct InputEngine {
    sources: BTreeMap<InputSourceId, SourceHoldState>,
    key_refcounts: BTreeMap<KeyCode, usize>,
    mouse_refcounts: BTreeMap<MouseButton, usize>,
    gamepad_refcounts: BTreeMap<GamepadButton, usize>,
    gamepad_state: GamepadState,
    active_layer: String,
}

impl InputEngine {
    pub fn new() -> Self {
        Self {
            active_layer: "default".to_string(),
            ..Self::default()
        }
    }

    pub fn active_layer(&self) -> &str {
        &self.active_layer
    }

    pub fn set_active_layer(&mut self, layer: impl Into<String>) {
        self.active_layer = layer.into();
    }

    pub fn gamepad_state(&self) -> GamepadState {
        self.gamepad_state
    }

    pub fn is_key_held(&self, key: KeyCode) -> bool {
        self.key_refcounts.get(&key).copied().unwrap_or(0) > 0
    }

    pub fn is_mouse_button_held(&self, button: MouseButton) -> bool {
        self.mouse_refcounts.get(&button).copied().unwrap_or(0) > 0
    }

    pub fn current_modifiers(&self) -> ModifierFlags {
        let mut mods = ModifierFlags::empty();
        for (&key, &count) in &self.key_refcounts {
            if count > 0 {
                mods |= key.modifier_bit();
            }
        }
        mods
    }

    /// Processes a component action with its configured [`InputBinding`] and [`TouchBehavior`].
    /// Returns the ordered list of [`DispatchEvent`]s to transmit.
    pub fn apply_binding(
        &mut self,
        source: &InputSourceId,
        binding: &InputBinding,
        behavior: TouchBehavior,
        action: BindingAction,
    ) -> Vec<DispatchEvent> {
        let mut events = Vec::new();

        match (binding, action) {
            (InputBinding::None, _) => {}

            (InputBinding::InvokeSoftwareKeyboard, BindingAction::Press) => {
                events.push(DispatchEvent::InvokeSoftwareKeyboard);
            }
            (InputBinding::InvokeSoftwareKeyboard, _) => {}

            (
                InputBinding::LayerSwitch {
                    target_layer,
                    momentary,
                },
                BindingAction::Press,
            ) => {
                if *momentary {
                    let prev = self.active_layer.clone();
                    let state = self.sources.entry(source.clone()).or_default();
                    if state.momentary_layer_return.is_none() {
                        state.momentary_layer_return = Some(prev);
                    }
                }
                self.active_layer = target_layer.clone();
                events.push(DispatchEvent::LayerSwitchRequested {
                    target_layer: target_layer.clone(),
                });
            }
            (
                InputBinding::LayerSwitch {
                    momentary: true, ..
                },
                BindingAction::Release,
            ) => {
                if let Some(state) = self.sources.get_mut(source)
                    && let Some(prev) = state.momentary_layer_return.take()
                {
                    self.active_layer = prev.clone();
                    events.push(DispatchEvent::LayerSwitchRequested { target_layer: prev });
                }
            }
            (InputBinding::LayerSwitch { .. }, _) => {}

            // Digital press/release bindings (Keyboard, Combination, MouseButton, GamepadButton)
            (
                InputBinding::Keyboard { .. }
                | InputBinding::Combination(_)
                | InputBinding::MouseButton { .. }
                | InputBinding::GamepadButton { .. },
                BindingAction::Press,
            ) => {
                self.handle_digital_press(source, binding, behavior, &mut events);
            }
            (
                InputBinding::Keyboard { .. }
                | InputBinding::Combination(_)
                | InputBinding::MouseButton { .. }
                | InputBinding::GamepadButton { .. },
                BindingAction::Release,
            ) => {
                if behavior != TouchBehavior::Toggle {
                    self.release_source_digital(source, &mut events);
                }
            }

            // Analog stick -> GamepadStick
            (
                InputBinding::GamepadStick {
                    stick,
                    dead_zone,
                    sensitivity,
                },
                BindingAction::Axis2D { x, y },
            ) => {
                let (nx, ny) = apply_radial_deadzone(x, y, *dead_zone, *sensitivity);
                let sx = float_to_i16(nx);
                let sy = float_to_i16(ny);
                self.set_source_stick(source, *stick, Some((sx, sy)), &mut events);
            }
            (InputBinding::GamepadStick { stick, .. }, BindingAction::Release) => {
                self.set_source_stick(source, *stick, None, &mut events);
            }

            // Analog stick / D-pad -> KeyboardDirectional (WASD / Arrows)
            (
                InputBinding::KeyboardDirectional { keys, threshold },
                BindingAction::Axis2D { x, y },
            ) => {
                let mut desired = BTreeSet::new();
                if y > *threshold {
                    desired.insert(keys.up);
                } else if y < -*threshold {
                    desired.insert(keys.down);
                }
                if x < -*threshold {
                    desired.insert(keys.left);
                } else if x > *threshold {
                    desired.insert(keys.right);
                }
                self.sync_source_keys(source, desired, &mut events);
            }
            (InputBinding::KeyboardDirectional { .. }, BindingAction::Release) => {
                self.sync_source_keys(source, BTreeSet::new(), &mut events);
            }

            // Analog trigger -> GamepadTrigger
            (InputBinding::GamepadTrigger { trigger }, BindingAction::Axis1D { value }) => {
                let byte = (value.clamp(0.0, 1.0) * 255.0).round() as u8;
                self.set_source_trigger(source, *trigger, Some(byte), &mut events);
            }
            (InputBinding::GamepadTrigger { trigger }, BindingAction::Press) => {
                self.set_source_trigger(source, *trigger, Some(255), &mut events);
            }
            (InputBinding::GamepadTrigger { trigger }, BindingAction::Release) => {
                self.set_source_trigger(source, *trigger, None, &mut events);
            }

            // Touchpad / Mouse move
            (
                InputBinding::MouseMove {
                    mode: MouseMoveMode::Relative,
                    sensitivity,
                },
                BindingAction::PointerDelta { dx, dy },
            ) => {
                let sx = (dx * sensitivity)
                    .round()
                    .clamp(i16::MIN as f32, i16::MAX as f32) as i16;
                let sy = (dy * sensitivity)
                    .round()
                    .clamp(i16::MIN as f32, i16::MAX as f32) as i16;
                if sx != 0 || sy != 0 {
                    events.push(DispatchEvent::MouseMoveRelative { dx: sx, dy: sy });
                }
            }
            (
                InputBinding::MouseMove {
                    mode: MouseMoveMode::Absolute,
                    ..
                },
                BindingAction::PointerAbsolute { x, y },
            ) => {
                events.push(DispatchEvent::MouseMoveAbsolute {
                    x: x.clamp(0.0, 1.0),
                    y: y.clamp(0.0, 1.0),
                });
            }

            // Scroll
            (InputBinding::Scroll { axis, delta }, BindingAction::Press) => match axis {
                ScrollAxis::Vertical => {
                    events.push(DispatchEvent::MouseScrollVertical { amount: *delta })
                }
                ScrollAxis::Horizontal => {
                    events.push(DispatchEvent::MouseScrollHorizontal { amount: *delta })
                }
            },
            (InputBinding::Scroll { .. }, BindingAction::ScrollDelta { dx, dy }) => {
                if dy != 0 {
                    events.push(DispatchEvent::MouseScrollVertical { amount: dy });
                }
                if dx != 0 {
                    events.push(DispatchEvent::MouseScrollHorizontal { amount: dx });
                }
            }

            _ => {}
        }

        events
    }

    /// Releases all inputs owned by a single source (e.g., finger lifted or component hidden).
    pub fn release_source(&mut self, source: &InputSourceId) -> Vec<DispatchEvent> {
        let mut events = Vec::new();
        self.release_source_digital(source, &mut events);
        self.set_source_stick(source, GamepadStick::Left, None, &mut events);
        self.set_source_stick(source, GamepadStick::Right, None, &mut events);
        self.set_source_trigger(source, GamepadTrigger::Left, None, &mut events);
        self.set_source_trigger(source, GamepadTrigger::Right, None, &mut events);
        self.sources.remove(source);
        events
    }

    /// Deterministically releases EVERY held key, mouse button, gamepad button, stick, trigger,
    /// and toggle state. Must be called on disconnect, profile change, controller hide, or pause.
    pub fn release_all(&mut self) -> Vec<DispatchEvent> {
        let mut events = Vec::new();

        // Release all held keys (non-modifiers first, then modifiers so combos release cleanly)
        let held_keys: Vec<KeyCode> = self
            .key_refcounts
            .iter()
            .filter_map(|(&k, &c)| if c > 0 { Some(k) } else { None })
            .collect();

        let (mods, non_mods): (Vec<KeyCode>, Vec<KeyCode>) = held_keys
            .into_iter()
            .partition(|k| !k.modifier_bit().is_empty());

        for key in non_mods {
            self.key_refcounts.remove(&key);
            events.push(DispatchEvent::KeyUp {
                key,
                modifiers: self.current_modifiers(),
            });
        }
        for key in mods {
            self.key_refcounts.remove(&key);
            events.push(DispatchEvent::KeyUp {
                key,
                modifiers: self.current_modifiers(),
            });
        }

        // Release all held mouse buttons
        let held_mouse: Vec<MouseButton> = self
            .mouse_refcounts
            .iter()
            .filter_map(|(&b, &c)| if c > 0 { Some(b) } else { None })
            .collect();
        for button in held_mouse {
            self.mouse_refcounts.remove(&button);
            events.push(DispatchEvent::MouseButtonUp { button });
        }

        // Reset gamepad state if non-default
        self.gamepad_refcounts.clear();
        if self.gamepad_state != GamepadState::default() {
            self.gamepad_state = GamepadState::default();
            events.push(DispatchEvent::GamepadState(self.gamepad_state));
        }

        self.sources.clear();
        events
    }

    fn handle_digital_press(
        &mut self,
        source: &InputSourceId,
        binding: &InputBinding,
        behavior: TouchBehavior,
        events: &mut Vec<DispatchEvent>,
    ) {
        if behavior == TouchBehavior::Toggle {
            let currently_active = self
                .sources
                .get(source)
                .map(|s| s.toggled_active)
                .unwrap_or(false);
            if currently_active {
                self.release_source_digital(source, events);
                if let Some(s) = self.sources.get_mut(source) {
                    s.toggled_active = false;
                }
                return;
            } else {
                let s = self.sources.entry(source.clone()).or_default();
                s.toggled_active = true;
            }
        }

        match binding {
            InputBinding::Keyboard { key } => {
                self.acquire_key(source, *key, events);
            }
            InputBinding::Combination(combo) => {
                for &key in &combo.keys {
                    self.acquire_key(source, key, events);
                }
            }
            InputBinding::MouseButton { button } => {
                self.acquire_mouse_button(source, *button, events);
            }
            InputBinding::GamepadButton { button } => {
                self.acquire_gamepad_button(source, *button, events);
            }
            _ => {}
        }
    }

    fn release_source_digital(&mut self, source: &InputSourceId, events: &mut Vec<DispatchEvent>) {
        let Some(state) = self.sources.get_mut(source) else {
            return;
        };
        let keys: Vec<KeyCode> = state.keys.iter().copied().collect();
        let mouse: Vec<MouseButton> = state.mouse_buttons.iter().copied().collect();
        let gamepad: Vec<GamepadButton> = state.gamepad_buttons.iter().copied().collect();
        state.keys.clear();
        state.mouse_buttons.clear();
        state.gamepad_buttons.clear();

        for key in keys {
            self.decrement_key(key, events);
        }
        for button in mouse {
            self.decrement_mouse_button(button, events);
        }
        if !gamepad.is_empty() {
            let mut changed = false;
            for btn in gamepad {
                if self.decrement_gamepad_button(btn) {
                    changed = true;
                }
            }
            if changed {
                events.push(DispatchEvent::GamepadState(self.gamepad_state));
            }
        }
    }

    fn sync_source_keys(
        &mut self,
        source: &InputSourceId,
        desired: BTreeSet<KeyCode>,
        events: &mut Vec<DispatchEvent>,
    ) {
        let current = self
            .sources
            .get(source)
            .map(|s| s.keys.clone())
            .unwrap_or_default();

        for &old in current.difference(&desired) {
            if let Some(s) = self.sources.get_mut(source) {
                s.keys.remove(&old);
            }
            self.decrement_key(old, events);
        }
        for &new_key in desired.difference(&current) {
            self.acquire_key(source, new_key, events);
        }
    }

    fn acquire_key(
        &mut self,
        source: &InputSourceId,
        key: KeyCode,
        events: &mut Vec<DispatchEvent>,
    ) {
        let state = self.sources.entry(source.clone()).or_default();
        if state.keys.insert(key) {
            let count = self.key_refcounts.entry(key).or_insert(0);
            *count += 1;
            if *count == 1 {
                events.push(DispatchEvent::KeyDown {
                    key,
                    modifiers: self.current_modifiers(),
                });
            }
        }
    }

    fn decrement_key(&mut self, key: KeyCode, events: &mut Vec<DispatchEvent>) {
        if let Some(count) = self.key_refcounts.get_mut(&key) {
            *count = count.saturating_sub(1);
            if *count == 0 {
                self.key_refcounts.remove(&key);
                events.push(DispatchEvent::KeyUp {
                    key,
                    modifiers: self.current_modifiers(),
                });
            }
        }
    }

    fn acquire_mouse_button(
        &mut self,
        source: &InputSourceId,
        button: MouseButton,
        events: &mut Vec<DispatchEvent>,
    ) {
        let state = self.sources.entry(source.clone()).or_default();
        if state.mouse_buttons.insert(button) {
            let count = self.mouse_refcounts.entry(button).or_insert(0);
            *count += 1;
            if *count == 1 {
                events.push(DispatchEvent::MouseButtonDown { button });
            }
        }
    }

    fn decrement_mouse_button(&mut self, button: MouseButton, events: &mut Vec<DispatchEvent>) {
        if let Some(count) = self.mouse_refcounts.get_mut(&button) {
            *count = count.saturating_sub(1);
            if *count == 0 {
                self.mouse_refcounts.remove(&button);
                events.push(DispatchEvent::MouseButtonUp { button });
            }
        }
    }

    fn acquire_gamepad_button(
        &mut self,
        source: &InputSourceId,
        button: GamepadButton,
        events: &mut Vec<DispatchEvent>,
    ) {
        let state = self.sources.entry(source.clone()).or_default();
        if state.gamepad_buttons.insert(button) {
            let count = self.gamepad_refcounts.entry(button).or_insert(0);
            *count += 1;
            if *count == 1 {
                self.gamepad_state.buttons.insert(button.to_flag());
                events.push(DispatchEvent::GamepadState(self.gamepad_state));
            }
        }
    }

    fn decrement_gamepad_button(&mut self, button: GamepadButton) -> bool {
        if let Some(count) = self.gamepad_refcounts.get_mut(&button) {
            *count = count.saturating_sub(1);
            if *count == 0 {
                self.gamepad_refcounts.remove(&button);
                self.gamepad_state.buttons.remove(button.to_flag());
                return true;
            }
        }
        false
    }

    fn set_source_stick(
        &mut self,
        source: &InputSourceId,
        stick: GamepadStick,
        value: Option<(i16, i16)>,
        events: &mut Vec<DispatchEvent>,
    ) {
        let state = self.sources.entry(source.clone()).or_default();
        match stick {
            GamepadStick::Left => state.left_stick = value,
            GamepadStick::Right => state.right_stick = value,
        }
        let (ax, ay) = self.aggregate_stick(stick);
        let changed = match stick {
            GamepadStick::Left => {
                let c =
                    self.gamepad_state.left_stick_x != ax || self.gamepad_state.left_stick_y != ay;
                self.gamepad_state.left_stick_x = ax;
                self.gamepad_state.left_stick_y = ay;
                c
            }
            GamepadStick::Right => {
                let c = self.gamepad_state.right_stick_x != ax
                    || self.gamepad_state.right_stick_y != ay;
                self.gamepad_state.right_stick_x = ax;
                self.gamepad_state.right_stick_y = ay;
                c
            }
        };
        if changed {
            events.push(DispatchEvent::GamepadState(self.gamepad_state));
        }
    }

    fn aggregate_stick(&self, stick: GamepadStick) -> (i16, i16) {
        let mut sum_x: i32 = 0;
        let mut sum_y: i32 = 0;
        for s in self.sources.values() {
            let val = match stick {
                GamepadStick::Left => s.left_stick,
                GamepadStick::Right => s.right_stick,
            };
            if let Some((x, y)) = val {
                sum_x += x as i32;
                sum_y += y as i32;
            }
        }
        (
            sum_x.clamp(i16::MIN as i32, i16::MAX as i32) as i16,
            sum_y.clamp(i16::MIN as i32, i16::MAX as i32) as i16,
        )
    }

    fn set_source_trigger(
        &mut self,
        source: &InputSourceId,
        trigger: GamepadTrigger,
        value: Option<u8>,
        events: &mut Vec<DispatchEvent>,
    ) {
        let state = self.sources.entry(source.clone()).or_default();
        match trigger {
            GamepadTrigger::Left => state.left_trigger = value,
            GamepadTrigger::Right => state.right_trigger = value,
        }
        let max_val = self
            .sources
            .values()
            .filter_map(|s| match trigger {
                GamepadTrigger::Left => s.left_trigger,
                GamepadTrigger::Right => s.right_trigger,
            })
            .max()
            .unwrap_or(0);
        let changed = match trigger {
            GamepadTrigger::Left => {
                let c = self.gamepad_state.left_trigger != max_val;
                self.gamepad_state.left_trigger = max_val;
                c
            }
            GamepadTrigger::Right => {
                let c = self.gamepad_state.right_trigger != max_val;
                self.gamepad_state.right_trigger = max_val;
                c
            }
        };
        if changed {
            events.push(DispatchEvent::GamepadState(self.gamepad_state));
        }
    }
}

/// Applies radial dead-zone and sensitivity scaling to a normalized `[-1.0, 1.0]` 2D stick.
pub fn apply_radial_deadzone(x: f32, y: f32, dead_zone: f32, sensitivity: f32) -> (f32, f32) {
    let dz = dead_zone.clamp(0.0, 0.95);
    let mag = (x * x + y * y).sqrt();
    if mag <= dz || mag == 0.0 {
        return (0.0, 0.0);
    }
    let rescaled = ((mag - dz) / (1.0 - dz)).min(1.0) * sensitivity;
    let clamped = rescaled.min(1.0);
    let scale = clamped / mag;
    ((x * scale).clamp(-1.0, 1.0), (y * scale).clamp(-1.0, 1.0))
}

fn float_to_i16(v: f32) -> i16 {
    let clamped = v.clamp(-1.0, 1.0);
    if clamped >= 0.0 {
        (clamped * i16::MAX as f32).round() as i16
    } else {
        (clamped * -(i16::MIN as f32)).round() as i16
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::bindings::{CombinationBinding, DirectionalBinding};

    #[test]
    fn shared_key_binding_reference_counting() {
        let mut engine = InputEngine::new();
        let btn1 = InputSourceId::new("btn_1");
        let btn2 = InputSourceId::new("btn_2");
        let binding = InputBinding::Keyboard {
            key: KeyCode::Space,
        };

        let ev1 = engine.apply_binding(
            &btn1,
            &binding,
            TouchBehavior::Momentary,
            BindingAction::Press,
        );
        assert_eq!(ev1.len(), 1);
        assert!(matches!(
            ev1[0],
            DispatchEvent::KeyDown {
                key: KeyCode::Space,
                ..
            }
        ));
        assert!(engine.is_key_held(KeyCode::Space));

        // Second button mapped to the same key should NOT emit duplicate KeyDown
        let ev2 = engine.apply_binding(
            &btn2,
            &binding,
            TouchBehavior::Momentary,
            BindingAction::Press,
        );
        assert!(ev2.is_empty());

        // Releasing btn1 keeps Space held because btn2 still holds it
        let ev3 = engine.apply_binding(
            &btn1,
            &binding,
            TouchBehavior::Momentary,
            BindingAction::Release,
        );
        assert!(ev3.is_empty());
        assert!(engine.is_key_held(KeyCode::Space));

        // Releasing btn2 emits KeyUp
        let ev4 = engine.apply_binding(
            &btn2,
            &binding,
            TouchBehavior::Momentary,
            BindingAction::Release,
        );
        assert_eq!(ev4.len(), 1);
        assert!(matches!(
            ev4[0],
            DispatchEvent::KeyUp {
                key: KeyCode::Space,
                ..
            }
        ));
        assert!(!engine.is_key_held(KeyCode::Space));
    }

    #[test]
    fn toggle_activation_and_deactivation() {
        let mut engine = InputEngine::new();
        let sprint = InputSourceId::new("sprint");
        let binding = InputBinding::Keyboard {
            key: KeyCode::LeftShift,
        };

        // First press activates and holds Shift
        let ev1 = engine.apply_binding(
            &sprint,
            &binding,
            TouchBehavior::Toggle,
            BindingAction::Press,
        );
        assert_eq!(ev1.len(), 1);
        assert!(engine.is_key_held(KeyCode::LeftShift));

        // Finger release does NOT deactivate toggle
        let ev2 = engine.apply_binding(
            &sprint,
            &binding,
            TouchBehavior::Toggle,
            BindingAction::Release,
        );
        assert!(ev2.is_empty());
        assert!(engine.is_key_held(KeyCode::LeftShift));

        // Second press deactivates and releases Shift
        let ev3 = engine.apply_binding(
            &sprint,
            &binding,
            TouchBehavior::Toggle,
            BindingAction::Press,
        );
        assert_eq!(ev3.len(), 1);
        assert!(matches!(
            ev3[0],
            DispatchEvent::KeyUp {
                key: KeyCode::LeftShift,
                ..
            }
        ));
        assert!(!engine.is_key_held(KeyCode::LeftShift));
    }

    #[test]
    fn release_all_clears_keys_mouse_gamepad_and_toggles_on_disconnect() {
        let mut engine = InputEngine::new();

        engine.apply_binding(
            &InputSourceId::new("sprint"),
            &InputBinding::Keyboard {
                key: KeyCode::LeftShift,
            },
            TouchBehavior::Toggle,
            BindingAction::Press,
        );
        engine.apply_binding(
            &InputSourceId::new("cam"),
            &InputBinding::MouseButton {
                button: MouseButton::Right,
            },
            TouchBehavior::Momentary,
            BindingAction::Press,
        );
        engine.apply_binding(
            &InputSourceId::new("stick"),
            &InputBinding::GamepadStick {
                stick: GamepadStick::Left,
                dead_zone: 0.1,
                sensitivity: 1.0,
            },
            TouchBehavior::Momentary,
            BindingAction::Axis2D { x: 0.8, y: -0.6 },
        );

        let cleanup = engine.release_all();
        assert!(!engine.is_key_held(KeyCode::LeftShift));
        assert!(!engine.is_mouse_button_held(MouseButton::Right));
        assert_eq!(engine.gamepad_state(), GamepadState::default());
        assert!(cleanup.iter().any(|e| matches!(
            e,
            DispatchEvent::KeyUp {
                key: KeyCode::LeftShift,
                ..
            }
        )));
        assert!(cleanup.iter().any(|e| matches!(
            e,
            DispatchEvent::MouseButtonUp {
                button: MouseButton::Right
            }
        )));
        assert!(
            cleanup.iter().any(
                |e| matches!(e, DispatchEvent::GamepadState(s) if *s == GamepadState::default())
            )
        );
    }

    #[test]
    fn keyboard_directional_supports_diagonal_wasd_and_release() {
        let mut engine = InputEngine::new();
        let src = InputSourceId::new("move_stick");
        let binding = InputBinding::KeyboardDirectional {
            keys: DirectionalBinding {
                up: KeyCode::W,
                down: KeyCode::S,
                left: KeyCode::A,
                right: KeyCode::D,
            },
            threshold: 0.3,
        };

        // Diagonal up-right
        engine.apply_binding(
            &src,
            &binding,
            TouchBehavior::Momentary,
            BindingAction::Axis2D { x: 0.7, y: 0.7 },
        );
        assert!(engine.is_key_held(KeyCode::W));
        assert!(engine.is_key_held(KeyCode::D));
        assert!(!engine.is_key_held(KeyCode::A));
        assert!(!engine.is_key_held(KeyCode::S));

        // Transition to pure left
        engine.apply_binding(
            &src,
            &binding,
            TouchBehavior::Momentary,
            BindingAction::Axis2D { x: -0.9, y: 0.0 },
        );
        assert!(!engine.is_key_held(KeyCode::W));
        assert!(!engine.is_key_held(KeyCode::D));
        assert!(engine.is_key_held(KeyCode::A));

        // Release clears all
        engine.apply_binding(
            &src,
            &binding,
            TouchBehavior::Momentary,
            BindingAction::Release,
        );
        assert!(!engine.is_key_held(KeyCode::A));
    }

    #[test]
    fn combination_key_press_and_release() {
        let mut engine = InputEngine::new();
        let src = InputSourceId::new("shortcut");
        let binding = InputBinding::Combination(CombinationBinding {
            keys: vec![KeyCode::LeftCtrl, KeyCode::Key1],
        });

        let ev_down = engine.apply_binding(
            &src,
            &binding,
            TouchBehavior::Momentary,
            BindingAction::Press,
        );
        assert_eq!(ev_down.len(), 2);
        assert!(engine.is_key_held(KeyCode::LeftCtrl));
        assert!(engine.is_key_held(KeyCode::Key1));

        let ev_up = engine.apply_binding(
            &src,
            &binding,
            TouchBehavior::Momentary,
            BindingAction::Release,
        );
        assert_eq!(ev_up.len(), 2);
        assert!(!engine.is_key_held(KeyCode::LeftCtrl));
        assert!(!engine.is_key_held(KeyCode::Key1));
    }

    #[test]
    fn momentary_layer_switch_returns_on_release() {
        let mut engine = InputEngine::new();
        assert_eq!(engine.active_layer(), "default");
        let src = InputSourceId::new("fn_layer");
        let binding = InputBinding::LayerSwitch {
            target_layer: "skills".to_string(),
            momentary: true,
        };

        engine.apply_binding(
            &src,
            &binding,
            TouchBehavior::Momentary,
            BindingAction::Press,
        );
        assert_eq!(engine.active_layer(), "skills");

        engine.apply_binding(
            &src,
            &binding,
            TouchBehavior::Momentary,
            BindingAction::Release,
        );
        assert_eq!(engine.active_layer(), "default");
    }

    #[test]
    fn radial_deadzone_zeros_inside_threshold_and_rescales_outside() {
        assert_eq!(apply_radial_deadzone(0.05, 0.05, 0.15, 1.0), (0.0, 0.0));
        let (x, y) = apply_radial_deadzone(1.0, 0.0, 0.2, 1.0);
        assert!((x - 1.0).abs() < 1e-5);
        assert!(y.abs() < 1e-5);
    }
}
