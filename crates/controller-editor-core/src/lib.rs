//! Visual controller editor core: undo/redo, grid snapping, alignment,
//! safe-area clamping, component duplication, and validated profile import/export.

use moonlight_controller_profile::{ControllerComponent, ControllerProfile, ProfileError};
use thiserror::Error;

#[derive(Debug, Error)]
pub enum EditorError {
    #[error("component '{0}' not found")]
    ComponentNotFound(String),
    #[error("profile error: {0}")]
    Profile(#[from] ProfileError),
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct SafeAreaInsets {
    pub left: f32,
    pub top: f32,
    pub right: f32,
    pub bottom: f32,
}

impl Default for SafeAreaInsets {
    fn default() -> Self {
        Self {
            left: 0.0,
            top: 0.0,
            right: 0.0,
            bottom: 0.0,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum AlignAxis {
    Left,
    CenterX,
    Right,
    Top,
    CenterY,
    Bottom,
}

#[derive(Debug)]
pub struct EditorSession {
    profile: ControllerProfile,
    undo_stack: Vec<ControllerProfile>,
    redo_stack: Vec<ControllerProfile>,
    grid_size: Option<f32>,
    safe_area: SafeAreaInsets,
    active_layer: String,
    next_id_seq: usize,
}

impl EditorSession {
    pub fn new(profile: ControllerProfile) -> Self {
        let next_id_seq = profile.components.len() + 1;
        Self {
            profile,
            undo_stack: Vec::new(),
            redo_stack: Vec::new(),
            grid_size: Some(0.02),
            safe_area: SafeAreaInsets::default(),
            active_layer: "default".to_string(),
            next_id_seq,
        }
    }

    pub fn profile(&self) -> &ControllerProfile {
        &self.profile
    }

    pub fn active_layer(&self) -> &str {
        &self.active_layer
    }

    pub fn set_active_layer(&mut self, layer: impl Into<String>) {
        let layer = layer.into();
        if !self.profile.layers.contains(&layer) {
            self.push_undo();
            self.profile.layers.push(layer.clone());
        }
        self.active_layer = layer;
    }

    pub fn set_grid_size(&mut self, grid_size: Option<f32>) {
        self.grid_size = grid_size.map(|g| g.clamp(0.005, 0.25));
    }

    pub fn set_safe_area(&mut self, safe_area: SafeAreaInsets) {
        self.safe_area = safe_area;
    }

    pub fn can_undo(&self) -> bool {
        !self.undo_stack.is_empty()
    }

    pub fn can_redo(&self) -> bool {
        !self.redo_stack.is_empty()
    }

    pub fn undo(&mut self) -> bool {
        if let Some(prev) = self.undo_stack.pop() {
            self.redo_stack.push(self.profile.clone());
            self.profile = prev;
            true
        } else {
            false
        }
    }

    pub fn redo(&mut self) -> bool {
        if let Some(next) = self.redo_stack.pop() {
            self.undo_stack.push(self.profile.clone());
            self.profile = next;
            true
        } else {
            false
        }
    }

    pub fn add_component(&mut self, mut component: ControllerComponent) -> String {
        self.push_undo();
        if component.id.trim().is_empty()
            || self.profile.components.iter().any(|c| c.id == component.id)
        {
            component.id = self.allocate_unique_id("comp");
        }
        component.layer = self.active_layer.clone();
        self.clamp_component(&mut component);
        let id = component.id.clone();
        self.profile.components.push(component);
        id
    }

    pub fn duplicate_component(&mut self, id: &str) -> Result<String, EditorError> {
        let orig = self
            .profile
            .components
            .iter()
            .find(|c| c.id == id)
            .cloned()
            .ok_or_else(|| EditorError::ComponentNotFound(id.to_string()))?;

        self.push_undo();
        let mut copy = orig;
        copy.id = self.allocate_unique_id(id);
        copy.x = self.snap(copy.x + 0.04);
        copy.y = self.snap(copy.y + 0.04);
        self.clamp_component(&mut copy);
        let new_id = copy.id.clone();
        self.profile.components.push(copy);
        Ok(new_id)
    }

    pub fn delete_component(&mut self, id: &str) -> Result<(), EditorError> {
        let idx = self
            .profile
            .components
            .iter()
            .position(|c| c.id == id)
            .ok_or_else(|| EditorError::ComponentNotFound(id.to_string()))?;
        self.push_undo();
        self.profile.components.remove(idx);
        Ok(())
    }

    pub fn move_component(&mut self, id: &str, x: f32, y: f32) -> Result<(), EditorError> {
        let idx = self
            .profile
            .components
            .iter()
            .position(|c| c.id == id)
            .ok_or_else(|| EditorError::ComponentNotFound(id.to_string()))?;
        self.push_undo();
        let sx = self.snap(x);
        let sy = self.snap(y);
        let comp = &mut self.profile.components[idx];
        comp.x = sx;
        comp.y = sy;
        self.clamp_idx(idx);
        Ok(())
    }

    pub fn resize_component(
        &mut self,
        id: &str,
        width: f32,
        height: f32,
    ) -> Result<(), EditorError> {
        let idx = self
            .profile
            .components
            .iter()
            .position(|c| c.id == id)
            .ok_or_else(|| EditorError::ComponentNotFound(id.to_string()))?;
        self.push_undo();
        let comp = &mut self.profile.components[idx];
        comp.width = width.clamp(0.03, 0.95);
        comp.height = height.clamp(0.03, 0.95);
        self.clamp_idx(idx);
        Ok(())
    }

    pub fn align_components(&mut self, ids: &[&str], axis: AlignAxis) -> Result<(), EditorError> {
        if ids.len() < 2 {
            return Ok(());
        }
        let indices: Vec<usize> = ids
            .iter()
            .map(|id| {
                self.profile
                    .components
                    .iter()
                    .position(|c| c.id == *id)
                    .ok_or_else(|| EditorError::ComponentNotFound((*id).to_string()))
            })
            .collect::<Result<_, _>>()?;

        self.push_undo();
        let target = match axis {
            AlignAxis::Left => indices
                .iter()
                .map(|&i| self.profile.components[i].x)
                .fold(f32::INFINITY, f32::min),
            AlignAxis::Right => indices
                .iter()
                .map(|&i| self.profile.components[i].x)
                .fold(f32::NEG_INFINITY, f32::max),
            AlignAxis::CenterX => {
                let sum: f32 = indices.iter().map(|&i| self.profile.components[i].x).sum();
                sum / indices.len() as f32
            }
            AlignAxis::Top => indices
                .iter()
                .map(|&i| self.profile.components[i].y)
                .fold(f32::INFINITY, f32::min),
            AlignAxis::Bottom => indices
                .iter()
                .map(|&i| self.profile.components[i].y)
                .fold(f32::NEG_INFINITY, f32::max),
            AlignAxis::CenterY => {
                let sum: f32 = indices.iter().map(|&i| self.profile.components[i].y).sum();
                sum / indices.len() as f32
            }
        };

        for idx in indices {
            match axis {
                AlignAxis::Left | AlignAxis::CenterX | AlignAxis::Right => {
                    self.profile.components[idx].x = target;
                }
                AlignAxis::Top | AlignAxis::CenterY | AlignAxis::Bottom => {
                    self.profile.components[idx].y = target;
                }
            }
            self.clamp_idx(idx);
        }
        Ok(())
    }

    pub fn export_json(&self) -> Result<String, EditorError> {
        Ok(self.profile.to_json_pretty()?)
    }

    pub fn import_json(&mut self, json: &str) -> Result<(), EditorError> {
        let imported = ControllerProfile::from_json_str(json)?;
        self.push_undo();
        self.profile = imported;
        Ok(())
    }

    fn push_undo(&mut self) {
        self.undo_stack.push(self.profile.clone());
        self.redo_stack.clear();
    }

    fn snap(&self, v: f32) -> f32 {
        match self.grid_size {
            Some(g) => (v / g).round() * g,
            None => v,
        }
    }

    fn clamp_idx(&mut self, idx: usize) {
        let safe = self.safe_area;
        let comp = &mut self.profile.components[idx];
        clamp_with_safe_area(comp, safe);
    }

    fn clamp_component(&self, comp: &mut ControllerComponent) {
        clamp_with_safe_area(comp, self.safe_area);
    }

    fn allocate_unique_id(&mut self, prefix: &str) -> String {
        loop {
            let candidate = format!("{prefix}_{}", self.next_id_seq);
            self.next_id_seq += 1;
            if !self.profile.components.iter().any(|c| c.id == candidate) {
                return candidate;
            }
        }
    }
}

fn clamp_with_safe_area(comp: &mut ControllerComponent, safe: SafeAreaInsets) {
    let min_x = safe.left + comp.width * 0.5;
    let max_x = (1.0 - safe.right - comp.width * 0.5).max(min_x);
    let min_y = safe.top + comp.height * 0.5;
    let max_y = (1.0 - safe.bottom - comp.height * 0.5).max(min_y);
    comp.x = comp.x.clamp(min_x, max_x);
    comp.y = comp.y.clamp(min_y, max_y);
}

#[cfg(test)]
mod tests {
    use super::*;
    use moonlight_controller_profile::presets;
    use moonlight_core::KeyCode;
    use moonlight_input_engine::InputBinding;

    #[test]
    fn undo_redo_and_grid_snap() {
        let mut editor = EditorSession::new(presets::mmorpg_sample());
        editor.set_grid_size(Some(0.05));
        let orig_x = editor
            .profile()
            .components
            .iter()
            .find(|c| c.id == "attack")
            .unwrap()
            .x;

        editor.move_component("attack", 0.512, 0.503).unwrap();
        let moved = editor
            .profile()
            .components
            .iter()
            .find(|c| c.id == "attack")
            .unwrap();
        assert!((moved.x - 0.50).abs() < 1e-5);
        assert!((moved.y - 0.50).abs() < 1e-5);

        assert!(editor.undo());
        assert!(
            (editor
                .profile()
                .components
                .iter()
                .find(|c| c.id == "attack")
                .unwrap()
                .x
                - orig_x)
                .abs()
                < 1e-5
        );
        assert!(editor.redo());
    }

    #[test]
    fn duplicate_delete_and_safe_area_clamp() {
        let mut editor = EditorSession::new(presets::xbox_standard());
        editor.set_safe_area(SafeAreaInsets {
            left: 0.05,
            top: 0.05,
            right: 0.05,
            bottom: 0.05,
        });

        let id = editor.add_component(ControllerComponent::new_button(
            "custom_f",
            "F",
            0.0,
            0.0,
            InputBinding::Keyboard { key: KeyCode::F },
        ));
        let added = editor
            .profile()
            .components
            .iter()
            .find(|c| c.id == id)
            .unwrap();
        assert!(added.x >= 0.05 + added.width * 0.5 - 1e-5);

        let dup_id = editor.duplicate_component(&id).unwrap();
        assert_ne!(id, dup_id);
        editor.delete_component(&dup_id).unwrap();
    }
}
