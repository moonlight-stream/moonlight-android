//! Core domain types shared across Moonlight Rust crates.

use bitflags::bitflags;
use serde::{Deserialize, Serialize};

/// First-class operating modes supported by Moonlight Rust.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum OperatingMode {
    /// Conventional low-latency game streaming (video + audio + input).
    GameStreaming,
    /// Desktop-oriented interaction with touchpad, pointer, scroll, and keyboard shortcuts.
    RemoteDesktop,
    /// Standalone wireless virtual controller with no video or audio transmission/decoding.
    ControllerOnly,
}

/// Visual controller layout family.
///
/// Visual appearance does not dictate the underlying input protocol.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum ControllerVisualStyle {
    Xbox,
    NintendoSwitch,
    Custom,
    RemoteDesktop,
}

/// Platform-independent key codes mapped to Windows Virtual-Key (VK) / GameStream codes.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum KeyCode {
    // Letters
    A,
    B,
    C,
    D,
    E,
    F,
    G,
    H,
    I,
    J,
    K,
    L,
    M,
    N,
    O,
    P,
    Q,
    R,
    S,
    T,
    U,
    V,
    W,
    X,
    Y,
    Z,
    // Digits
    Key0,
    Key1,
    Key2,
    Key3,
    Key4,
    Key5,
    Key6,
    Key7,
    Key8,
    Key9,
    // Function keys
    F1,
    F2,
    F3,
    F4,
    F5,
    F6,
    F7,
    F8,
    F9,
    F10,
    F11,
    F12,
    // Modifiers
    LeftShift,
    RightShift,
    LeftCtrl,
    RightCtrl,
    LeftAlt,
    RightAlt,
    LeftMeta,
    RightMeta,
    // Navigation & editing
    Escape,
    Tab,
    CapsLock,
    Space,
    Enter,
    Backspace,
    Insert,
    Delete,
    Home,
    End,
    PageUp,
    PageDown,
    Up,
    Down,
    Left,
    Right,
    // Punctuation & symbols
    Minus,
    Equals,
    LeftBracket,
    RightBracket,
    Backslash,
    Semicolon,
    Quote,
    Grave,
    Comma,
    Period,
    Slash,
    PrintScreen,
    ScrollLock,
    Pause,
    /// Escape hatch for arbitrary Windows Virtual-Key codes.
    RawVk(u16),
}

impl KeyCode {
    /// Converts this key code into the Windows Virtual-Key (`VK_*`) code expected by GameStream/Sunshine.
    pub const fn to_vk(self) -> u16 {
        match self {
            Self::A => 0x41,
            Self::B => 0x42,
            Self::C => 0x43,
            Self::D => 0x44,
            Self::E => 0x45,
            Self::F => 0x46,
            Self::G => 0x47,
            Self::H => 0x48,
            Self::I => 0x49,
            Self::J => 0x4A,
            Self::K => 0x4B,
            Self::L => 0x4C,
            Self::M => 0x4D,
            Self::N => 0x4E,
            Self::O => 0x4F,
            Self::P => 0x50,
            Self::Q => 0x51,
            Self::R => 0x52,
            Self::S => 0x53,
            Self::T => 0x54,
            Self::U => 0x55,
            Self::V => 0x56,
            Self::W => 0x57,
            Self::X => 0x58,
            Self::Y => 0x59,
            Self::Z => 0x5A,
            Self::Key0 => 0x30,
            Self::Key1 => 0x31,
            Self::Key2 => 0x32,
            Self::Key3 => 0x33,
            Self::Key4 => 0x34,
            Self::Key5 => 0x35,
            Self::Key6 => 0x36,
            Self::Key7 => 0x37,
            Self::Key8 => 0x38,
            Self::Key9 => 0x39,
            Self::F1 => 0x70,
            Self::F2 => 0x71,
            Self::F3 => 0x72,
            Self::F4 => 0x73,
            Self::F5 => 0x74,
            Self::F6 => 0x75,
            Self::F7 => 0x76,
            Self::F8 => 0x77,
            Self::F9 => 0x78,
            Self::F10 => 0x79,
            Self::F11 => 0x7A,
            Self::F12 => 0x7B,
            Self::LeftShift => 0xA0,
            Self::RightShift => 0xA1,
            Self::LeftCtrl => 0xA2,
            Self::RightCtrl => 0xA3,
            Self::LeftAlt => 0xA4,
            Self::RightAlt => 0xA5,
            Self::LeftMeta => 0x5B,
            Self::RightMeta => 0x5C,
            Self::Escape => 0x1B,
            Self::Tab => 0x09,
            Self::CapsLock => 0x14,
            Self::Space => 0x20,
            Self::Enter => 0x0D,
            Self::Backspace => 0x08,
            Self::Insert => 0x2D,
            Self::Delete => 0x2E,
            Self::Home => 0x24,
            Self::End => 0x23,
            Self::PageUp => 0x21,
            Self::PageDown => 0x22,
            Self::Up => 0x26,
            Self::Down => 0x28,
            Self::Left => 0x25,
            Self::Right => 0x27,
            Self::Minus => 0xBD,
            Self::Equals => 0xBB,
            Self::LeftBracket => 0xDB,
            Self::RightBracket => 0xDD,
            Self::Backslash => 0xDC,
            Self::Semicolon => 0xBA,
            Self::Quote => 0xDE,
            Self::Grave => 0xC0,
            Self::Comma => 0xBC,
            Self::Period => 0xBE,
            Self::Slash => 0xBF,
            Self::PrintScreen => 0x2C,
            Self::ScrollLock => 0x91,
            Self::Pause => 0x13,
            Self::RawVk(vk) => vk,
        }
    }

    /// Returns the GameStream modifier bitmask if this key is a modifier key.
    pub const fn modifier_bit(self) -> ModifierFlags {
        match self {
            Self::LeftShift | Self::RightShift => ModifierFlags::SHIFT,
            Self::LeftCtrl | Self::RightCtrl => ModifierFlags::CTRL,
            Self::LeftAlt | Self::RightAlt => ModifierFlags::ALT,
            Self::LeftMeta | Self::RightMeta => ModifierFlags::META,
            _ => ModifierFlags::empty(),
        }
    }
}

bitflags! {
    /// Keyboard modifier flags matching `KeyboardPacket.MODIFIER_*` and `Limelight.h`.
    #[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default, Serialize, Deserialize)]
    pub struct ModifierFlags: u8 {
        const SHIFT = 0x01;
        const CTRL  = 0x02;
        const ALT   = 0x04;
        const META  = 0x08;
    }
}

/// Mouse buttons matching `MouseButtonPacket` and `Limelight.h`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum MouseButton {
    Left,
    Middle,
    Right,
    X1,
    X2,
}

impl MouseButton {
    pub const fn to_protocol_id(self) -> u8 {
        match self {
            Self::Left => 0x01,
            Self::Middle => 0x02,
            Self::Right => 0x03,
            Self::X1 => 0x04,
            Self::X2 => 0x05,
        }
    }
}

bitflags! {
    /// Gamepad digital button flags matching `ControllerPacket` and `Limelight.h`.
    #[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default, Serialize, Deserialize)]
    pub struct GamepadButtons: u32 {
        const UP           = 0x0001;
        const DOWN         = 0x0002;
        const LEFT         = 0x0004;
        const RIGHT        = 0x0008;
        const START        = 0x0010;
        const BACK         = 0x0020;
        const LEFT_STICK   = 0x0040;
        const RIGHT_STICK  = 0x0080;
        const LEFT_BUMPER  = 0x0100;
        const RIGHT_BUMPER = 0x0200;
        const SPECIAL      = 0x0400;
        const A            = 0x1000;
        const B            = 0x2000;
        const X            = 0x4000;
        const Y            = 0x8000;
        // Extended Sunshine buttons
        const PADDLE1      = 0x01_0000;
        const PADDLE2      = 0x02_0000;
        const PADDLE3      = 0x04_0000;
        const PADDLE4      = 0x08_0000;
        const TOUCHPAD     = 0x10_0000;
        const MISC         = 0x20_0000;
    }
}

/// Named gamepad digital buttons for individual binding definitions.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum GamepadButton {
    A,
    B,
    X,
    Y,
    DpadUp,
    DpadDown,
    DpadLeft,
    DpadRight,
    LeftBumper,
    RightBumper,
    Start,
    Back,
    LeftStickClick,
    RightStickClick,
    Special,
    Paddle1,
    Paddle2,
    Paddle3,
    Paddle4,
    TouchpadClick,
    Misc,
}

impl GamepadButton {
    pub const fn to_flag(self) -> GamepadButtons {
        match self {
            Self::A => GamepadButtons::A,
            Self::B => GamepadButtons::B,
            Self::X => GamepadButtons::X,
            Self::Y => GamepadButtons::Y,
            Self::DpadUp => GamepadButtons::UP,
            Self::DpadDown => GamepadButtons::DOWN,
            Self::DpadLeft => GamepadButtons::LEFT,
            Self::DpadRight => GamepadButtons::RIGHT,
            Self::LeftBumper => GamepadButtons::LEFT_BUMPER,
            Self::RightBumper => GamepadButtons::RIGHT_BUMPER,
            Self::Start => GamepadButtons::START,
            Self::Back => GamepadButtons::BACK,
            Self::LeftStickClick => GamepadButtons::LEFT_STICK,
            Self::RightStickClick => GamepadButtons::RIGHT_STICK,
            Self::Special => GamepadButtons::SPECIAL,
            Self::Paddle1 => GamepadButtons::PADDLE1,
            Self::Paddle2 => GamepadButtons::PADDLE2,
            Self::Paddle3 => GamepadButtons::PADDLE3,
            Self::Paddle4 => GamepadButtons::PADDLE4,
            Self::TouchpadClick => GamepadButtons::TOUCHPAD,
            Self::Misc => GamepadButtons::MISC,
        }
    }
}

/// Analog stick identifier.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum GamepadStick {
    Left,
    Right,
}

/// Analog trigger identifier.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum GamepadTrigger {
    Left,
    Right,
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn keycode_vk_mapping_matches_windows_vk() {
        assert_eq!(KeyCode::A.to_vk(), 0x41);
        assert_eq!(KeyCode::F.to_vk(), 0x46);
        assert_eq!(KeyCode::Key1.to_vk(), 0x31);
        assert_eq!(KeyCode::LeftShift.to_vk(), 0xA0);
        assert_eq!(KeyCode::Space.to_vk(), 0x20);
        assert_eq!(KeyCode::RawVk(0x7C).to_vk(), 0x7C);
    }

    #[test]
    fn gamepad_button_flags_match_controller_packet() {
        assert_eq!(GamepadButton::A.to_flag().bits(), 0x1000);
        assert_eq!(GamepadButton::B.to_flag().bits(), 0x2000);
        assert_eq!(GamepadButton::X.to_flag().bits(), 0x4000);
        assert_eq!(GamepadButton::Y.to_flag().bits(), 0x8000);
    }
}
