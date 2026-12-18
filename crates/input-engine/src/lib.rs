//! Unified, deterministic Rust input engine for Moonlight Rust.
//!
//! Guarantees:
//! - Independent per-source input ownership (`InputSourceId`).
//! - Reference-counted shared bindings (two controls mapped to the same key/button).
//! - Toggle, momentary, hold, and combination-key bindings.
//! - Radial analog dead-zone processing and 8-way keyboard-directional (WASD) mapping.
//! - Deterministic `release_all()` on disconnect, profile switch, hide, or lifecycle pause.

pub mod bindings;
pub mod engine;

pub use bindings::{
    BindingAction, CombinationBinding, DirectionalBinding, InputBinding, TouchBehavior,
};
pub use engine::{DispatchEvent, GamepadState, InputEngine, InputSourceId};
