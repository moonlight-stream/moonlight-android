//! Runtime touchscreen virtual controller evaluator.
//!
//! Routes multi-touch Android pointer events (`pointer_id`, normalized `(x, y)` in `[0.0, 1.0]`)
//! to active-layer components in a [`ControllerProfile`] and drives [`InputEngine`].

use std::collections::HashMap;

use moonlight_controller_profile::{ComponentType, ControllerComponent, ControllerProfile};
use moonlight_input_engine::{BindingAction, DispatchEvent, InputEngine, InputSourceId};

#[derive(Debug, Clone, Copy)]
struct ActivePointer {
    component_index: usize,
    last_x: f32,
    last_y: f32,
}

#[derive(Debug)]
pub struct VirtualControllerRuntime {
    profile: ControllerProfile,
    engine: InputEngine,
    active_pointers: HashMap<i32, ActivePointer>,
    viewport_width: f32,
    viewport_height: f32,
}

impl VirtualControllerRuntime {
    pub fn new(profile: ControllerProfile, viewport_width: f32, viewport_height: f32) -> Self {
        Self {
            profile,
            engine: InputEngine::new(),
            active_pointers: HashMap::new(),
            viewport_width: viewport_width.max(1.0),
            viewport_height: viewport_height.max(1.0),
        }
    }

    pub fn profile(&self) -> &ControllerProfile {
        &self.profile
    }

    pub fn engine(&self) -> &InputEngine {
        &self.engine
    }

    pub fn engine_mut(&mut self) -> &mut InputEngine {
        &mut self.engine
    }

    pub fn set_viewport(&mut self, width: f32, height: f32) {
        self.viewport_width = width.max(1.0);
        self.viewport_height = height.max(1.0);
    }

    /// Switches to a new profile, deterministically releasing all held inputs first.
    pub fn switch_profile(&mut self, new_profile: ControllerProfile) -> Vec<DispatchEvent> {
        let events = self.engine.release_all();
        self.active_pointers.clear();
        self.profile = new_profile;
        self.engine.set_active_layer("default");
        events
    }

    /// Releases all held inputs (call on hide, pause, or disconnect).
    pub fn release_all(&mut self) -> Vec<DispatchEvent> {
        self.active_pointers.clear();
        self.engine.release_all()
    }

    /// Handles a touch-down event with normalized coordinates `(x, y)` in `[0.0, 1.0]`.
    pub fn pointer_down(&mut self, pointer_id: i32, x: f32, y: f32) -> Vec<DispatchEvent> {
        let Some(idx) = self.hit_test(x, y) else {
            return Vec::new();
        };

        self.active_pointers.insert(
            pointer_id,
            ActivePointer {
                component_index: idx,
                last_x: x,
                last_y: y,
            },
        );

        let comp = self.profile.components[idx].clone();
        let source = InputSourceId::new(&comp.id);

        match comp.component_type {
            ComponentType::AnalogJoystick | ComponentType::KeyboardJoystick => {
                let (ax, ay) = compute_stick_axes(&comp, x, y);
                self.engine.apply_binding(
                    &source,
                    &comp.binding,
                    comp.touch_behavior,
                    BindingAction::Axis2D { x: ax, y: ay },
                )
            }
            ComponentType::AnalogSlider => {
                let val = compute_slider_value(&comp, y);
                self.engine.apply_binding(
                    &source,
                    &comp.binding,
                    comp.touch_behavior,
                    BindingAction::Axis1D { value: val },
                )
            }
            ComponentType::Touchpad => self.engine.apply_binding(
                &source,
                &comp.binding,
                comp.touch_behavior,
                BindingAction::PointerAbsolute { x, y },
            ),
            ComponentType::RadialMenu => Vec::new(),
            _ => self.engine.apply_binding(
                &source,
                &comp.binding,
                comp.touch_behavior,
                BindingAction::Press,
            ),
        }
    }

    /// Handles a touch-move event for an active pointer.
    pub fn pointer_move(&mut self, pointer_id: i32, x: f32, y: f32) -> Vec<DispatchEvent> {
        let Some(ptr) = self.active_pointers.get_mut(&pointer_id) else {
            return Vec::new();
        };
        let idx = ptr.component_index;
        let dx_norm = x - ptr.last_x;
        let dy_norm = y - ptr.last_y;
        ptr.last_x = x;
        ptr.last_y = y;

        let comp = self.profile.components[idx].clone();
        let source = InputSourceId::new(&comp.id);

        match comp.component_type {
            ComponentType::AnalogJoystick | ComponentType::KeyboardJoystick => {
                let (ax, ay) = compute_stick_axes(&comp, x, y);
                self.engine.apply_binding(
                    &source,
                    &comp.binding,
                    comp.touch_behavior,
                    BindingAction::Axis2D { x: ax, y: ay },
                )
            }
            ComponentType::AnalogSlider => {
                let val = compute_slider_value(&comp, y);
                self.engine.apply_binding(
                    &source,
                    &comp.binding,
                    comp.touch_behavior,
                    BindingAction::Axis1D { value: val },
                )
            }
            ComponentType::Touchpad => {
                let dx_px = dx_norm * self.viewport_width;
                let dy_px = dy_norm * self.viewport_height;
                let mut ev = self.engine.apply_binding(
                    &source,
                    &comp.binding,
                    comp.touch_behavior,
                    BindingAction::PointerDelta {
                        dx: dx_px,
                        dy: dy_px,
                    },
                );
                let abs_ev = self.engine.apply_binding(
                    &source,
                    &comp.binding,
                    comp.touch_behavior,
                    BindingAction::PointerAbsolute { x, y },
                );
                ev.extend(abs_ev);
                ev
            }
            _ => Vec::new(),
        }
    }

    /// Handles a touch-up or touch-cancel event for a pointer.
    pub fn pointer_up(&mut self, pointer_id: i32, x: f32, y: f32) -> Vec<DispatchEvent> {
        let Some(ptr) = self.active_pointers.remove(&pointer_id) else {
            return Vec::new();
        };
        let comp = self.profile.components[ptr.component_index].clone();
        let source = InputSourceId::new(&comp.id);

        if comp.component_type == ComponentType::RadialMenu && !comp.radial_items.is_empty() {
            if let Some(item) = select_radial_item(&comp, x, y) {
                let mut events = self.engine.apply_binding(
                    &source,
                    &item.binding,
                    comp.touch_behavior,
                    BindingAction::Press,
                );
                events.extend(self.engine.apply_binding(
                    &source,
                    &item.binding,
                    comp.touch_behavior,
                    BindingAction::Release,
                ));
                return events;
            }
            return Vec::new();
        }

        self.engine.apply_binding(
            &source,
            &comp.binding,
            comp.touch_behavior,
            BindingAction::Release,
        )
    }

    fn hit_test(&self, x: f32, y: f32) -> Option<usize> {
        let active_layer = self.engine.active_layer();
        // Iterate in reverse so top-most (last) components win overlapping hit-tests.
        self.profile
            .components
            .iter()
            .enumerate()
            .rev()
            .find(|(_, c)| {
                c.visible
                    && c.layer == active_layer
                    && (x - c.x).abs() <= c.width * 0.5
                    && (y - c.y).abs() <= c.height * 0.5
            })
            .map(|(i, _)| i)
    }
}

fn compute_stick_axes(comp: &ControllerComponent, x: f32, y: f32) -> (f32, f32) {
    let rx = (comp.width * 0.5).max(0.001);
    let ry = (comp.height * 0.5).max(0.001);
    let nx = ((x - comp.x) / rx).clamp(-1.0, 1.0);
    // Screen Y grows downward; Gamepad/WASD +Y is UP.
    let ny = (-((y - comp.y) / ry)).clamp(-1.0, 1.0);
    (nx, ny)
}

fn compute_slider_value(comp: &ControllerComponent, y: f32) -> f32 {
    let top = comp.y - comp.height * 0.5;
    let bottom = comp.y + comp.height * 0.5;
    if (bottom - top).abs() < 1e-5 {
        return 1.0;
    }
    (1.0 - (y - top) / (bottom - top)).clamp(0.0, 1.0)
}

fn select_radial_item(
    comp: &ControllerComponent,
    x: f32,
    y: f32,
) -> Option<&moonlight_controller_profile::RadialMenuItem> {
    let dx = x - comp.x;
    let dy = y - comp.y;
    if (dx * dx + dy * dy).sqrt() < 0.015 || comp.radial_items.is_empty() {
        return None;
    }
    let mut angle = dy.atan2(dx);
    if angle < 0.0 {
        angle += std::f32::consts::TAU;
    }
    let sector = (angle / std::f32::consts::TAU * comp.radial_items.len() as f32).floor() as usize;
    comp.radial_items.get(sector % comp.radial_items.len())
}

#[cfg(test)]
mod tests {
    use super::*;
    use moonlight_controller_profile::presets;
    use moonlight_core::KeyCode;

    #[test]
    fn multi_touch_mmorpg_wasd_and_attack_simultaneously() {
        let profile = presets::mmorpg_sample();
        let mut rt = VirtualControllerRuntime::new(profile, 1920.0, 1080.0);

        // Pointer 0 touches top of WASD stick -> W pressed
        let _ = rt.pointer_down(0, 0.16, 0.50);
        assert!(rt.engine().is_key_held(KeyCode::W));

        // Pointer 1 presses Attack (F) simultaneously
        let _ = rt.pointer_down(1, 0.88, 0.72);
        assert!(rt.engine().is_key_held(KeyCode::W));
        assert!(rt.engine().is_key_held(KeyCode::F));

        // Release Attack, W stays held
        let _ = rt.pointer_up(1, 0.88, 0.72);
        assert!(rt.engine().is_key_held(KeyCode::W));
        assert!(!rt.engine().is_key_held(KeyCode::F));

        // Profile switch while W is held releases W cleanly
        let cleanup = rt.switch_profile(presets::xbox_standard());
        assert!(!rt.engine().is_key_held(KeyCode::W));
        assert!(cleanup.iter().any(|e| matches!(
            e,
            DispatchEvent::KeyUp {
                key: KeyCode::W,
                ..
            }
        )));
    }
}
