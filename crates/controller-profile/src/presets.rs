use moonlight_core::{
    ControllerVisualStyle, GamepadButton, GamepadStick, GamepadTrigger, KeyCode, MouseButton,
};
use moonlight_input_engine::{
    CombinationBinding, DirectionalBinding, InputBinding, TouchBehavior,
    bindings::{MouseMoveMode, ScrollAxis},
};

use crate::{
    CURRENT_SCHEMA_VERSION, ComponentShape, ComponentType, ControllerComponent, ControllerProfile,
    ProfileOrientation,
};

/// Standard Xbox touchscreen controller layout.
pub fn xbox_standard() -> ControllerProfile {
    let mut components = vec![
        stick("left_stick", "LS", 0.16, 0.58, GamepadStick::Left),
        stick("right_stick", "RS", 0.72, 0.72, GamepadStick::Right),
        trigger("lt", "LT", 0.10, 0.16, GamepadTrigger::Left),
        trigger("rt", "RT", 0.90, 0.16, GamepadTrigger::Right),
        ControllerComponent::new_button(
            "lb",
            "LB",
            0.10,
            0.30,
            InputBinding::GamepadButton {
                button: GamepadButton::LeftBumper,
            },
        ),
        ControllerComponent::new_button(
            "rb",
            "RB",
            0.90,
            0.30,
            InputBinding::GamepadButton {
                button: GamepadButton::RightBumper,
            },
        ),
        ControllerComponent::new_button(
            "view",
            "View",
            0.42,
            0.16,
            InputBinding::GamepadButton {
                button: GamepadButton::Back,
            },
        ),
        ControllerComponent::new_button(
            "menu",
            "Menu",
            0.58,
            0.16,
            InputBinding::GamepadButton {
                button: GamepadButton::Start,
            },
        ),
        ControllerComponent::new_button(
            "ls_click",
            "L3",
            0.08,
            0.80,
            InputBinding::GamepadButton {
                button: GamepadButton::LeftStickClick,
            },
        ),
        ControllerComponent::new_button(
            "rs_click",
            "R3",
            0.92,
            0.80,
            InputBinding::GamepadButton {
                button: GamepadButton::RightStickClick,
            },
        ),
        // ABXY (Xbox: A bottom, B right, X left, Y top)
        ControllerComponent::new_button(
            "btn_a",
            "A",
            0.84,
            0.62,
            InputBinding::GamepadButton {
                button: GamepadButton::A,
            },
        ),
        ControllerComponent::new_button(
            "btn_b",
            "B",
            0.91,
            0.50,
            InputBinding::GamepadButton {
                button: GamepadButton::B,
            },
        ),
        ControllerComponent::new_button(
            "btn_x",
            "X",
            0.77,
            0.50,
            InputBinding::GamepadButton {
                button: GamepadButton::X,
            },
        ),
        ControllerComponent::new_button(
            "btn_y",
            "Y",
            0.84,
            0.38,
            InputBinding::GamepadButton {
                button: GamepadButton::Y,
            },
        ),
        // D-pad
        ControllerComponent::new_button(
            "dpad_up",
            "↑",
            0.28,
            0.68,
            InputBinding::GamepadButton {
                button: GamepadButton::DpadUp,
            },
        ),
        ControllerComponent::new_button(
            "dpad_down",
            "↓",
            0.28,
            0.86,
            InputBinding::GamepadButton {
                button: GamepadButton::DpadDown,
            },
        ),
        ControllerComponent::new_button(
            "dpad_left",
            "←",
            0.22,
            0.77,
            InputBinding::GamepadButton {
                button: GamepadButton::DpadLeft,
            },
        ),
        ControllerComponent::new_button(
            "dpad_right",
            "→",
            0.34,
            0.77,
            InputBinding::GamepadButton {
                button: GamepadButton::DpadRight,
            },
        ),
    ];
    for c in &mut components {
        if c.id == "lb" || c.id == "rb" || c.id == "view" || c.id == "menu" {
            c.shape = ComponentShape::Capsule;
            c.width = 0.09;
            c.height = 0.08;
        }
    }
    ControllerProfile {
        schema_version: CURRENT_SCHEMA_VERSION,
        id: "preset_xbox_standard".into(),
        name: "Xbox Standard".into(),
        visual_style: Some(ControllerVisualStyle::Xbox),
        orientation: ProfileOrientation::Landscape,
        layers: vec!["default".into()],
        components,
    }
}

/// Nintendo Switch-style visual layout (A right, B bottom, X top, Y left; Plus/Minus/Home/Capture).
///
/// Note: Uses standard GameStream gamepad events under the hood; visual placement is Nintendo-style.
pub fn nintendo_switch_layout() -> ControllerProfile {
    let mut profile = xbox_standard();
    profile.id = "preset_nintendo_switch_layout".into();
    profile.name = "Nintendo Switch Layout".into();
    profile.visual_style = Some(ControllerVisualStyle::NintendoSwitch);
    for comp in &mut profile.components {
        match comp.id.as_str() {
            // Nintendo placement: B bottom, A right, Y left, X top
            "btn_a" => {
                comp.label = "B".into();
                comp.binding = InputBinding::GamepadButton {
                    button: GamepadButton::A,
                };
            }
            "btn_b" => {
                comp.label = "A".into();
                comp.binding = InputBinding::GamepadButton {
                    button: GamepadButton::B,
                };
            }
            "btn_x" => {
                comp.label = "Y".into();
                comp.binding = InputBinding::GamepadButton {
                    button: GamepadButton::X,
                };
            }
            "btn_y" => {
                comp.label = "X".into();
                comp.binding = InputBinding::GamepadButton {
                    button: GamepadButton::Y,
                };
            }
            "view" => comp.label = "−".into(),
            "menu" => comp.label = "+".into(),
            "lb" => comp.label = "L".into(),
            "rb" => comp.label = "R".into(),
            "lt" => comp.label = "ZL".into(),
            "rt" => comp.label = "ZR".into(),
            _ => {}
        }
    }
    profile
}

/// Custom MMORPG / keyboard-driven PC game profile combining WASD stick, mouse camera, and hotkeys.
pub fn mmorpg_sample() -> ControllerProfile {
    let mut wasd = ControllerComponent::new_button(
        "movement",
        "WASD",
        0.16,
        0.65,
        InputBinding::KeyboardDirectional {
            keys: DirectionalBinding {
                up: KeyCode::W,
                down: KeyCode::S,
                left: KeyCode::A,
                right: KeyCode::D,
            },
            threshold: 0.25,
        },
    );
    wasd.component_type = ComponentType::KeyboardJoystick;
    wasd.width = 0.20;
    wasd.height = 0.34;

    let mut sprint = ControllerComponent::new_button(
        "sprint",
        "Sprint",
        0.08,
        0.34,
        InputBinding::Keyboard {
            key: KeyCode::LeftShift,
        },
    );
    sprint.component_type = ComponentType::ToggleButton;
    sprint.touch_behavior = TouchBehavior::Toggle;

    let mut camera = ControllerComponent::new_button(
        "camera_pad",
        "Camera",
        0.68,
        0.48,
        InputBinding::MouseMove {
            mode: MouseMoveMode::Relative,
            sensitivity: 1.2,
        },
    );
    camera.component_type = ComponentType::Touchpad;
    camera.shape = ComponentShape::RoundedRect;
    camera.width = 0.26;
    camera.height = 0.42;

    ControllerProfile {
        schema_version: CURRENT_SCHEMA_VERSION,
        id: "preset_mmorpg_sample".into(),
        name: "MMORPG Custom Controller".into(),
        visual_style: Some(ControllerVisualStyle::Custom),
        orientation: ProfileOrientation::Landscape,
        layers: vec!["default".into()],
        components: vec![
            wasd,
            sprint,
            camera,
            ControllerComponent::new_button(
                "attack",
                "Attack",
                0.88,
                0.72,
                InputBinding::Keyboard { key: KeyCode::F },
            ),
            ControllerComponent::new_button(
                "skill_1",
                "1",
                0.78,
                0.82,
                InputBinding::Keyboard { key: KeyCode::Key1 },
            ),
            ControllerComponent::new_button(
                "combo_ctrl1",
                "Ctrl+1",
                0.88,
                0.52,
                InputBinding::Combination(CombinationBinding {
                    keys: vec![KeyCode::LeftCtrl, KeyCode::Key1],
                }),
            ),
            ControllerComponent::new_button(
                "inventory",
                "Bag",
                0.50,
                0.14,
                InputBinding::Keyboard { key: KeyCode::I },
            ),
            ControllerComponent::new_button(
                "map",
                "Map",
                0.60,
                0.14,
                InputBinding::Keyboard { key: KeyCode::M },
            ),
            ControllerComponent::new_button(
                "cam_hold",
                "RMB",
                0.90,
                0.30,
                InputBinding::MouseButton {
                    button: MouseButton::Right,
                },
            ),
        ],
    }
}

/// Remote Desktop interaction profile with full touchpad, mouse buttons, scroll, and keyboard launcher.
pub fn remote_desktop_default() -> ControllerProfile {
    let mut touchpad = ControllerComponent::new_button(
        "desktop_touchpad",
        "Touchpad",
        0.50,
        0.46,
        InputBinding::MouseMove {
            mode: MouseMoveMode::Relative,
            sensitivity: 1.0,
        },
    );
    touchpad.component_type = ComponentType::Touchpad;
    touchpad.shape = ComponentShape::RoundedRect;
    touchpad.width = 0.64;
    touchpad.height = 0.62;

    let mut lmb = ControllerComponent::new_button(
        "lmb",
        "LMB",
        0.28,
        0.86,
        InputBinding::MouseButton {
            button: MouseButton::Left,
        },
    );
    lmb.component_type = ComponentType::MouseButton;
    lmb.shape = ComponentShape::RoundedRect;
    lmb.width = 0.18;
    lmb.height = 0.12;

    let mut mmb = ControllerComponent::new_button(
        "mmb",
        "MMB",
        0.50,
        0.86,
        InputBinding::MouseButton {
            button: MouseButton::Middle,
        },
    );
    mmb.component_type = ComponentType::MouseButton;
    mmb.shape = ComponentShape::RoundedRect;
    mmb.width = 0.14;
    mmb.height = 0.12;

    let mut rmb = ControllerComponent::new_button(
        "rmb",
        "RMB",
        0.72,
        0.86,
        InputBinding::MouseButton {
            button: MouseButton::Right,
        },
    );
    rmb.component_type = ComponentType::MouseButton;
    rmb.shape = ComponentShape::RoundedRect;
    rmb.width = 0.18;
    rmb.height = 0.12;

    let mut kbd = ControllerComponent::new_button(
        "kbd",
        "KB",
        0.90,
        0.16,
        InputBinding::InvokeSoftwareKeyboard,
    );
    kbd.component_type = ComponentType::KeyboardLauncher;
    kbd.shape = ComponentShape::Capsule;

    let mut scroll_up = ControllerComponent::new_button(
        "scroll_up",
        "▲",
        0.90,
        0.40,
        InputBinding::Scroll {
            axis: ScrollAxis::Vertical,
            delta: 120,
        },
    );
    scroll_up.component_type = ComponentType::ScrollButton;

    let mut scroll_down = ControllerComponent::new_button(
        "scroll_down",
        "▼",
        0.90,
        0.58,
        InputBinding::Scroll {
            axis: ScrollAxis::Vertical,
            delta: -120,
        },
    );
    scroll_down.component_type = ComponentType::ScrollButton;

    ControllerProfile {
        schema_version: CURRENT_SCHEMA_VERSION,
        id: "preset_remote_desktop".into(),
        name: "Remote Desktop".into(),
        visual_style: Some(ControllerVisualStyle::RemoteDesktop),
        orientation: ProfileOrientation::Landscape,
        layers: vec!["default".into()],
        components: vec![touchpad, lmb, mmb, rmb, kbd, scroll_up, scroll_down],
    }
}

fn stick(id: &str, label: &str, x: f32, y: f32, stick: GamepadStick) -> ControllerComponent {
    let mut c = ControllerComponent::new_button(
        id,
        label,
        x,
        y,
        InputBinding::GamepadStick {
            stick,
            dead_zone: 0.12,
            sensitivity: 1.0,
        },
    );
    c.component_type = ComponentType::AnalogJoystick;
    c.width = 0.20;
    c.height = 0.34;
    c
}

fn trigger(id: &str, label: &str, x: f32, y: f32, trigger: GamepadTrigger) -> ControllerComponent {
    let mut c =
        ControllerComponent::new_button(id, label, x, y, InputBinding::GamepadTrigger { trigger });
    c.component_type = ComponentType::AnalogSlider;
    c.shape = ComponentShape::Capsule;
    c.width = 0.09;
    c.height = 0.10;
    c
}
