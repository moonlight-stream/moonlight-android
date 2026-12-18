//! Protocol definitions for GameStream/Sunshine input packets and the
//! Controller-Only input-only session protocol.

use moonlight_core::{KeyCode, ModifierFlags, MouseButton};
use moonlight_input_engine::{DispatchEvent, GamepadState};
use serde::{Deserialize, Serialize};
use thiserror::Error;

pub const CONTROLLER_ONLY_PROTOCOL_VERSION: u16 = 1;

#[derive(Debug, Error)]
pub enum ProtocolError {
    #[error("replay or out-of-order sequence {got} (last={last})")]
    ReplayDetected { got: u64, last: u64 },
    #[error("unsupported protocol version {0}")]
    UnsupportedVersion(u16),
}

/// GameStream-compatible keyboard action byte (`KeyboardPacket`).
pub const KEY_ACTION_DOWN: u8 = 0x03;
pub const KEY_ACTION_UP: u8 = 0x04;

/// GameStream-compatible mouse button action byte (`MouseButtonPacket`).
pub const MOUSE_BUTTON_PRESS: u8 = 0x07;
pub const MOUSE_BUTTON_RELEASE: u8 = 0x08;

/// GameStream-normalized input packet ready for `MoonBridge` / ENet dispatch.
#[derive(Debug, Clone, PartialEq)]
pub enum GameStreamInputPacket {
    Keyboard {
        vk_code: i16,
        action: u8,
        modifiers: u8,
        flags: u8,
    },
    MouseMove {
        dx: i16,
        dy: i16,
    },
    MousePosition {
        x: i16,
        y: i16,
        ref_width: i16,
        ref_height: i16,
    },
    MouseButton {
        action: u8,
        button: u8,
    },
    MouseScrollVertical {
        amount: i16,
    },
    MouseScrollHorizontal {
        amount: i16,
    },
    MultiController {
        controller_number: i16,
        active_gamepad_mask: i16,
        button_flags: i32,
        left_trigger: u8,
        right_trigger: u8,
        left_stick_x: i16,
        left_stick_y: i16,
        right_stick_x: i16,
        right_stick_y: i16,
    },
}

impl GameStreamInputPacket {
    pub fn from_dispatch_event(
        event: &DispatchEvent,
        ref_width: i16,
        ref_height: i16,
    ) -> Option<Self> {
        match event {
            DispatchEvent::KeyDown { key, modifiers } => Some(Self::Keyboard {
                vk_code: vk_with_gfe_prefix(*key),
                action: KEY_ACTION_DOWN,
                modifiers: modifiers.bits(),
                flags: 0,
            }),
            DispatchEvent::KeyUp { key, modifiers } => Some(Self::Keyboard {
                vk_code: vk_with_gfe_prefix(*key),
                action: KEY_ACTION_UP,
                modifiers: modifiers.bits(),
                flags: 0,
            }),
            DispatchEvent::MouseMoveRelative { dx, dy } => {
                Some(Self::MouseMove { dx: *dx, dy: *dy })
            }
            DispatchEvent::MouseMoveAbsolute { x, y } => Some(Self::MousePosition {
                x: (*x * ref_width as f32).round() as i16,
                y: (*y * ref_height as f32).round() as i16,
                ref_width,
                ref_height,
            }),
            DispatchEvent::MouseButtonDown { button } => Some(Self::MouseButton {
                action: MOUSE_BUTTON_PRESS,
                button: button.to_protocol_id(),
            }),
            DispatchEvent::MouseButtonUp { button } => Some(Self::MouseButton {
                action: MOUSE_BUTTON_RELEASE,
                button: button.to_protocol_id(),
            }),
            DispatchEvent::MouseScrollVertical { amount } => {
                Some(Self::MouseScrollVertical { amount: *amount })
            }
            DispatchEvent::MouseScrollHorizontal { amount } => {
                Some(Self::MouseScrollHorizontal { amount: *amount })
            }
            DispatchEvent::GamepadState(state) => Some(Self::MultiController {
                controller_number: 0,
                active_gamepad_mask: 1,
                button_flags: state.buttons.bits() as i32,
                left_trigger: state.left_trigger,
                right_trigger: state.right_trigger,
                left_stick_x: state.left_stick_x,
                left_stick_y: state.left_stick_y,
                right_stick_x: state.right_stick_x,
                right_stick_y: state.right_stick_y,
            }),
            DispatchEvent::LayerSwitchRequested { .. } | DispatchEvent::InvokeSoftwareKeyboard => {
                None
            }
        }
    }
}

/// GFE expects `0x8000 | vk` for key codes (`KeyboardTranslator.KEY_PREFIX = 0x80` shifted into high byte).
fn vk_with_gfe_prefix(key: KeyCode) -> i16 {
    (0x8000u16 | key.to_vk()) as i16
}

/// Authenticated, replay-protected frame envelope for genuine Controller-Only sessions.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ControllerOnlyEnvelope {
    pub version: u16,
    pub session_id: u64,
    pub seq: u64,
    pub payload: ControllerOnlyPayload,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "snake_case")]
pub enum ControllerOnlyPayload {
    Heartbeat,
    ReleaseAll,
    Key {
        vk: u16,
        down: bool,
        modifiers: ModifierFlags,
    },
    MouseButton {
        button: MouseButton,
        down: bool,
    },
    MouseMove {
        dx: i16,
        dy: i16,
    },
    Scroll {
        dx: i16,
        dy: i16,
    },
    Gamepad {
        buttons: u32,
        left_trigger: u8,
        right_trigger: u8,
        left_stick_x: i16,
        left_stick_y: i16,
        right_stick_x: i16,
        right_stick_y: i16,
    },
}

/// Monotonic replay-protection window for Controller-Only sessions.
#[derive(Debug, Default)]
pub struct ReplayGuard {
    last_seq: Option<u64>,
}

impl ReplayGuard {
    pub fn check_and_advance(&mut self, seq: u64) -> Result<(), ProtocolError> {
        if let Some(last) = self.last_seq
            && seq <= last
        {
            return Err(ProtocolError::ReplayDetected { got: seq, last });
        }
        self.last_seq = Some(seq);
        Ok(())
    }
}

impl From<GamepadState> for ControllerOnlyPayload {
    fn from(s: GamepadState) -> Self {
        Self::Gamepad {
            buttons: s.buttons.bits(),
            left_trigger: s.left_trigger,
            right_trigger: s.right_trigger,
            left_stick_x: s.left_stick_x,
            left_stick_y: s.left_stick_y,
            right_stick_x: s.right_stick_x,
            right_stick_y: s.right_stick_y,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn replay_guard_rejects_duplicate_and_old_sequences() {
        let mut guard = ReplayGuard::default();
        assert!(guard.check_and_advance(1).is_ok());
        assert!(guard.check_and_advance(2).is_ok());
        assert!(matches!(
            guard.check_and_advance(2),
            Err(ProtocolError::ReplayDetected { got: 2, last: 2 })
        ));
        assert!(matches!(
            guard.check_and_advance(1),
            Err(ProtocolError::ReplayDetected { got: 1, last: 2 })
        ));
    }

    #[test]
    fn translates_dispatch_events_to_gamestream_packets() {
        let ev = DispatchEvent::KeyDown {
            key: KeyCode::F,
            modifiers: ModifierFlags::SHIFT,
        };
        let pkt = GameStreamInputPacket::from_dispatch_event(&ev, 1920, 1080).unwrap();
        assert_eq!(
            pkt,
            GameStreamInputPacket::Keyboard {
                vk_code: (0x8046u16) as i16,
                action: KEY_ACTION_DOWN,
                modifiers: 0x01,
                flags: 0,
            }
        );
    }
}
