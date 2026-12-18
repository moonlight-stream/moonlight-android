//! Versioned, portable virtual controller profile schema, validation, and presets.

pub mod presets;

use std::collections::HashSet;

use moonlight_core::ControllerVisualStyle;
use moonlight_input_engine::{InputBinding, TouchBehavior};
use serde::{Deserialize, Serialize};
use thiserror::Error;

pub const CURRENT_SCHEMA_VERSION: u32 = 1;

#[derive(Debug, Error)]
pub enum ProfileError {
    #[error("unsupported schema_version {0} (supported: 1..={CURRENT_SCHEMA_VERSION})")]
    UnsupportedSchemaVersion(u32),
    #[error("profile name must not be empty")]
    EmptyName,
    #[error("duplicate component id '{0}'")]
    DuplicateComponentId(String),
    #[error("component '{0}' has invalid geometry (width={1}, height={2})")]
    InvalidGeometry(String, f32, f32),
    #[error("component '{0}' has invalid opacity {1} (expected 0.0..=1.0)")]
    InvalidOpacity(String, f32),
    #[error("component '{0}' has invalid binding: {1}")]
    InvalidBinding(String, String),
    #[error("json serialization/deserialization error: {0}")]
    Json(#[from] serde_json::Error),
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum ProfileOrientation {
    #[default]
    Landscape,
    Portrait,
    Both,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum ComponentType {
    #[default]
    MomentaryButton,
    ToggleButton,
    HoldButton,
    AnalogJoystick,
    KeyboardJoystick,
    DirectionalPad,
    Touchpad,
    MouseButton,
    ScrollButton,
    KeyboardLauncher,
    ModifierKey,
    CombinationButton,
    AnalogSlider,
    LayerSwitchButton,
    RadialMenu,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum ComponentShape {
    #[default]
    Circle,
    RoundedRect,
    Capsule,
    Diamond,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct RadialMenuItem {
    pub label: String,
    pub binding: InputBinding,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ControllerComponent {
    pub id: String,
    #[serde(rename = "type")]
    pub component_type: ComponentType,
    /// Normalized center X in `[0.0, 1.0]` within safe area.
    pub x: f32,
    /// Normalized center Y in `[0.0, 1.0]` within safe area.
    pub y: f32,
    /// Normalized width in `(0.0, 1.0]`.
    pub width: f32,
    /// Normalized height in `(0.0, 1.0]`.
    pub height: f32,
    #[serde(default)]
    pub shape: ComponentShape,
    #[serde(default = "default_color")]
    pub color: String,
    #[serde(default = "default_opacity")]
    pub opacity: f32,
    #[serde(default)]
    pub label: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub icon: Option<String>,
    pub binding: InputBinding,
    #[serde(default)]
    pub touch_behavior: TouchBehavior,
    #[serde(default = "default_sensitivity")]
    pub sensitivity: f32,
    #[serde(default = "default_deadzone")]
    pub dead_zone: f32,
    #[serde(default = "default_activation_threshold")]
    pub activation_threshold: f32,
    #[serde(default = "default_visible")]
    pub visible: bool,
    #[serde(default = "default_layer")]
    pub layer: String,
    #[serde(default = "default_haptic")]
    pub haptic_feedback: bool,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub radial_items: Vec<RadialMenuItem>,
}

impl ControllerComponent {
    pub fn new_button(
        id: impl Into<String>,
        label: impl Into<String>,
        x: f32,
        y: f32,
        binding: InputBinding,
    ) -> Self {
        Self {
            id: id.into(),
            component_type: ComponentType::MomentaryButton,
            x,
            y,
            width: 0.08,
            height: 0.14,
            shape: ComponentShape::Circle,
            color: default_color(),
            opacity: default_opacity(),
            label: label.into(),
            icon: None,
            binding,
            touch_behavior: TouchBehavior::Momentary,
            sensitivity: 1.0,
            dead_zone: 0.12,
            activation_threshold: 0.30,
            visible: true,
            layer: default_layer(),
            haptic_feedback: true,
            radial_items: Vec::new(),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ControllerProfile {
    pub schema_version: u32,
    pub id: String,
    pub name: String,
    #[serde(default)]
    pub visual_style: Option<ControllerVisualStyle>,
    #[serde(default)]
    pub orientation: ProfileOrientation,
    #[serde(default = "default_layers")]
    pub layers: Vec<String>,
    pub components: Vec<ControllerComponent>,
}

impl ControllerProfile {
    pub fn from_json_str(json: &str) -> Result<Self, ProfileError> {
        let profile: Self = serde_json::from_str(json)?;
        profile.validate()?;
        Ok(profile)
    }

    pub fn to_json_pretty(&self) -> Result<String, ProfileError> {
        self.validate()?;
        Ok(serde_json::to_string_pretty(self)?)
    }

    pub fn validate(&self) -> Result<(), ProfileError> {
        if self.schema_version == 0 || self.schema_version > CURRENT_SCHEMA_VERSION {
            return Err(ProfileError::UnsupportedSchemaVersion(self.schema_version));
        }
        if self.name.trim().is_empty() {
            return Err(ProfileError::EmptyName);
        }

        let mut seen_ids = HashSet::new();
        for comp in &self.components {
            if comp.id.trim().is_empty() || !seen_ids.insert(comp.id.clone()) {
                return Err(ProfileError::DuplicateComponentId(comp.id.clone()));
            }
            if !comp.width.is_finite()
                || !comp.height.is_finite()
                || comp.width <= 0.0
                || comp.height <= 0.0
                || comp.width > 1.0
                || comp.height > 1.0
            {
                return Err(ProfileError::InvalidGeometry(
                    comp.id.clone(),
                    comp.width,
                    comp.height,
                ));
            }
            if !comp.opacity.is_finite() || !(0.0..=1.0).contains(&comp.opacity) {
                return Err(ProfileError::InvalidOpacity(comp.id.clone(), comp.opacity));
            }
            match &comp.binding {
                InputBinding::Combination(combo) if combo.keys.is_empty() => {
                    return Err(ProfileError::InvalidBinding(
                        comp.id.clone(),
                        "combination keys cannot be empty".into(),
                    ));
                }
                InputBinding::LayerSwitch { target_layer, .. }
                    if target_layer.trim().is_empty() =>
                {
                    return Err(ProfileError::InvalidBinding(
                        comp.id.clone(),
                        "target_layer cannot be empty".into(),
                    ));
                }
                _ => {}
            }
        }
        Ok(())
    }
}

fn default_color() -> String {
    "#2A3142CC".to_string()
}
const fn default_opacity() -> f32 {
    0.85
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
const fn default_visible() -> bool {
    true
}
fn default_layer() -> String {
    "default".to_string()
}
const fn default_haptic() -> bool {
    true
}
fn default_layers() -> Vec<String> {
    vec!["default".to_string()]
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::presets;

    #[test]
    fn presets_serialize_and_validate() {
        for profile in [
            presets::xbox_standard(),
            presets::nintendo_switch_layout(),
            presets::mmorpg_sample(),
            presets::remote_desktop_default(),
        ] {
            let json = profile.to_json_pretty().expect("serialize preset");
            let parsed = ControllerProfile::from_json_str(&json).expect("roundtrip parse");
            assert_eq!(profile, parsed);
        }
    }

    #[test]
    fn rejects_malformed_and_unsupported_profiles() {
        let bad_ver = r#"{"schema_version": 99, "id": "x", "name": "Bad", "components": []}"#;
        assert!(matches!(
            ControllerProfile::from_json_str(bad_ver),
            Err(ProfileError::UnsupportedSchemaVersion(99))
        ));

        let dup_id = r#"{
            "schema_version": 1,
            "id": "dup",
            "name": "Dup",
            "components": [
                {"id": "a", "type": "momentary_button", "x": 0.5, "y": 0.5, "width": 0.1, "height": 0.1, "binding": {"type": "none"}},
                {"id": "a", "type": "momentary_button", "x": 0.6, "y": 0.5, "width": 0.1, "height": 0.1, "binding": {"type": "none"}}
            ]
        }"#;
        assert!(matches!(
            ControllerProfile::from_json_str(dup_id),
            Err(ProfileError::DuplicateComponentId(_))
        ));
    }
}
