//! C-ABI / JNI bridge exposing the Rust virtual controller and input engine to Android.
//!
//! All `unsafe` pointer dereferences are isolated in this crate and documented with
//! explicit null-pointer and UTF-8 validation checks.

use std::ffi::{CStr, CString};
use std::os::raw::c_char;

use moonlight_controller_editor_core::EditorSession;
use moonlight_controller_profile::{ControllerProfile, presets};
use moonlight_input_engine::DispatchEvent;
use moonlight_protocol::GameStreamInputPacket;
use moonlight_virtual_controller::VirtualControllerRuntime;
use serde::Serialize;

#[derive(Serialize)]
#[serde(tag = "kind", rename_all = "snake_case")]
enum BridgePacketDto {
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
    LayerSwitch {
        target_layer: String,
    },
    InvokeSoftwareKeyboard,
}

fn events_to_json(events: &[DispatchEvent], ref_width: i16, ref_height: i16) -> *mut c_char {
    let dtos: Vec<BridgePacketDto> = events
        .iter()
        .filter_map(|ev| match ev {
            DispatchEvent::LayerSwitchRequested { target_layer } => {
                Some(BridgePacketDto::LayerSwitch {
                    target_layer: target_layer.clone(),
                })
            }
            DispatchEvent::InvokeSoftwareKeyboard => Some(BridgePacketDto::InvokeSoftwareKeyboard),
            _ => GameStreamInputPacket::from_dispatch_event(ev, ref_width, ref_height).map(|p| {
                match p {
                    GameStreamInputPacket::Keyboard {
                        vk_code,
                        action,
                        modifiers,
                        flags,
                    } => BridgePacketDto::Keyboard {
                        vk_code,
                        action,
                        modifiers,
                        flags,
                    },
                    GameStreamInputPacket::MouseMove { dx, dy } => {
                        BridgePacketDto::MouseMove { dx, dy }
                    }
                    GameStreamInputPacket::MousePosition {
                        x,
                        y,
                        ref_width,
                        ref_height,
                    } => BridgePacketDto::MousePosition {
                        x,
                        y,
                        ref_width,
                        ref_height,
                    },
                    GameStreamInputPacket::MouseButton { action, button } => {
                        BridgePacketDto::MouseButton { action, button }
                    }
                    GameStreamInputPacket::MouseScrollVertical { amount } => {
                        BridgePacketDto::MouseScrollVertical { amount }
                    }
                    GameStreamInputPacket::MouseScrollHorizontal { amount } => {
                        BridgePacketDto::MouseScrollHorizontal { amount }
                    }
                    GameStreamInputPacket::MultiController {
                        controller_number,
                        active_gamepad_mask,
                        button_flags,
                        left_trigger,
                        right_trigger,
                        left_stick_x,
                        left_stick_y,
                        right_stick_x,
                        right_stick_y,
                    } => BridgePacketDto::MultiController {
                        controller_number,
                        active_gamepad_mask,
                        button_flags,
                        left_trigger,
                        right_trigger,
                        left_stick_x,
                        left_stick_y,
                        right_stick_x,
                        right_stick_y,
                    },
                }
            }),
        })
        .collect();

    let json = serde_json::to_string(&dtos).unwrap_or_else(|_| "[]".to_string());
    CString::new(json)
        .map(CString::into_raw)
        .unwrap_or(std::ptr::null_mut())
}

/// Creates a new [`VirtualControllerRuntime`] from a UTF-8 JSON profile string.
/// Returns null if `profile_json` is null, invalid UTF-8, or fails profile validation.
///
/// # Safety
/// `profile_json` must be a valid, null-terminated C string.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn moonlight_vc_create(
    profile_json: *const c_char,
    viewport_width: f32,
    viewport_height: f32,
) -> *mut VirtualControllerRuntime {
    if profile_json.is_null() {
        return std::ptr::null_mut();
    }
    // SAFETY: Caller guarantees `profile_json` is a valid null-terminated C string.
    let Ok(str_slice) = (unsafe { CStr::from_ptr(profile_json) }).to_str() else {
        return std::ptr::null_mut();
    };
    let Ok(profile) = ControllerProfile::from_json_str(str_slice) else {
        return std::ptr::null_mut();
    };
    Box::into_raw(Box::new(VirtualControllerRuntime::new(
        profile,
        viewport_width,
        viewport_height,
    )))
}

/// Destroys a [`VirtualControllerRuntime`] previously created by [`moonlight_vc_create`].
///
/// # Safety
/// `handle` must be null or a pointer returned by `moonlight_vc_create` not yet freed.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn moonlight_vc_destroy(handle: *mut VirtualControllerRuntime) {
    if !handle.is_null() {
        // SAFETY: `handle` was allocated via `Box::into_raw` in `moonlight_vc_create`.
        drop(unsafe { Box::from_raw(handle) });
    }
}

/// Frees a C string returned by `moonlight_vc_*` functions.
///
/// # Safety
/// `ptr` must be null or a pointer returned by `CString::into_raw`.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn moonlight_string_free(ptr: *mut c_char) {
    if !ptr.is_null() {
        // SAFETY: `ptr` was created with `CString::into_raw`.
        drop(unsafe { CString::from_raw(ptr) });
    }
}

/// Dispatches a pointer-down event and returns a JSON array of packets (must be freed with `moonlight_string_free`).
///
/// # Safety
/// `handle` must be a valid pointer returned by `moonlight_vc_create`.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn moonlight_vc_pointer_down(
    handle: *mut VirtualControllerRuntime,
    pointer_id: i32,
    x: f32,
    y: f32,
    ref_width: i16,
    ref_height: i16,
) -> *mut c_char {
    if handle.is_null() {
        return std::ptr::null_mut();
    }
    // SAFETY: Caller guarantees `handle` is valid and exclusively accessed on the UI/input thread.
    let rt = unsafe { &mut *handle };
    let events = rt.pointer_down(pointer_id, x, y);
    events_to_json(&events, ref_width, ref_height)
}

/// Dispatches a pointer-move event and returns a JSON array of packets.
///
/// # Safety
/// `handle` must be a valid pointer returned by `moonlight_vc_create`.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn moonlight_vc_pointer_move(
    handle: *mut VirtualControllerRuntime,
    pointer_id: i32,
    x: f32,
    y: f32,
    ref_width: i16,
    ref_height: i16,
) -> *mut c_char {
    if handle.is_null() {
        return std::ptr::null_mut();
    }
    // SAFETY: Caller guarantees `handle` is valid.
    let rt = unsafe { &mut *handle };
    let events = rt.pointer_move(pointer_id, x, y);
    events_to_json(&events, ref_width, ref_height)
}

/// Dispatches a pointer-up event and returns a JSON array of packets.
///
/// # Safety
/// `handle` must be a valid pointer returned by `moonlight_vc_create`.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn moonlight_vc_pointer_up(
    handle: *mut VirtualControllerRuntime,
    pointer_id: i32,
    x: f32,
    y: f32,
    ref_width: i16,
    ref_height: i16,
) -> *mut c_char {
    if handle.is_null() {
        return std::ptr::null_mut();
    }
    // SAFETY: Caller guarantees `handle` is valid.
    let rt = unsafe { &mut *handle };
    let events = rt.pointer_up(pointer_id, x, y);
    events_to_json(&events, ref_width, ref_height)
}

/// Releases all held inputs and returns the cleanup JSON packet array.
///
/// # Safety
/// `handle` must be a valid pointer returned by `moonlight_vc_create`.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn moonlight_vc_release_all(
    handle: *mut VirtualControllerRuntime,
    ref_width: i16,
    ref_height: i16,
) -> *mut c_char {
    if handle.is_null() {
        return std::ptr::null_mut();
    }
    // SAFETY: Caller guarantees `handle` is valid.
    let rt = unsafe { &mut *handle };
    let events = rt.release_all();
    events_to_json(&events, ref_width, ref_height)
}

/// Returns a built-in preset profile as a JSON string (`xbox`, `switch`, `mmorpg`, `remote_desktop`).
/// Must be freed with `moonlight_string_free`.
///
/// # Safety
/// `preset_id` must be a valid null-terminated C string.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn moonlight_preset_profile_json(preset_id: *const c_char) -> *mut c_char {
    if preset_id.is_null() {
        return std::ptr::null_mut();
    }
    // SAFETY: Caller guarantees `preset_id` is a valid null-terminated C string.
    let Ok(id) = (unsafe { CStr::from_ptr(preset_id) }).to_str() else {
        return std::ptr::null_mut();
    };
    let profile = match id {
        "xbox" => presets::xbox_standard(),
        "switch" => presets::nintendo_switch_layout(),
        "mmorpg" => presets::mmorpg_sample(),
        "remote_desktop" => presets::remote_desktop_default(),
        _ => return std::ptr::null_mut(),
    };
    let Ok(json) = profile.to_json_pretty() else {
        return std::ptr::null_mut();
    };
    CString::new(json)
        .map(CString::into_raw)
        .unwrap_or(std::ptr::null_mut())
}

/// Creates a new [`EditorSession`] from a JSON profile string.
///
/// # Safety
/// `profile_json` must be a valid null-terminated C string.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn moonlight_editor_create(
    profile_json: *const c_char,
) -> *mut EditorSession {
    if profile_json.is_null() {
        return std::ptr::null_mut();
    }
    // SAFETY: Caller guarantees `profile_json` is a valid null-terminated C string.
    let Ok(s) = (unsafe { CStr::from_ptr(profile_json) }).to_str() else {
        return std::ptr::null_mut();
    };
    let Ok(profile) = ControllerProfile::from_json_str(s) else {
        return std::ptr::null_mut();
    };
    Box::into_raw(Box::new(EditorSession::new(profile)))
}

/// Destroys an [`EditorSession`] created by `moonlight_editor_create`.
///
/// # Safety
/// `handle` must be null or a valid pointer returned by `moonlight_editor_create`.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn moonlight_editor_destroy(handle: *mut EditorSession) {
    if !handle.is_null() {
        // SAFETY: `handle` was allocated via `Box::into_raw` in `moonlight_editor_create`.
        drop(unsafe { Box::from_raw(handle) });
    }
}

/// Moves a component in the editor and returns the updated profile JSON.
///
/// # Safety
/// `handle` and `component_id` must be valid pointers.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn moonlight_editor_move(
    handle: *mut EditorSession,
    component_id: *const c_char,
    x: f32,
    y: f32,
) -> *mut c_char {
    if handle.is_null() || component_id.is_null() {
        return std::ptr::null_mut();
    }
    // SAFETY: Caller guarantees valid pointers.
    let editor = unsafe { &mut *handle };
    let Ok(id) = (unsafe { CStr::from_ptr(component_id) }).to_str() else {
        return std::ptr::null_mut();
    };
    if editor.move_component(id, x, y).is_err() {
        return std::ptr::null_mut();
    }
    let Ok(json) = editor.export_json() else {
        return std::ptr::null_mut();
    };
    CString::new(json)
        .map(CString::into_raw)
        .unwrap_or(std::ptr::null_mut())
}

/// Undoes the last editor action and returns the updated profile JSON, or null if nothing to undo.
///
/// # Safety
/// `handle` must be a valid pointer returned by `moonlight_editor_create`.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn moonlight_editor_undo(handle: *mut EditorSession) -> *mut c_char {
    if handle.is_null() {
        return std::ptr::null_mut();
    }
    // SAFETY: Caller guarantees `handle` is valid.
    let editor = unsafe { &mut *handle };
    if !editor.undo() {
        return std::ptr::null_mut();
    }
    let Ok(json) = editor.export_json() else {
        return std::ptr::null_mut();
    };
    CString::new(json)
        .map(CString::into_raw)
        .unwrap_or(std::ptr::null_mut())
}

/// Redoes the last undone editor action and returns the updated profile JSON, or null if nothing to redo.
///
/// # Safety
/// `handle` must be a valid pointer returned by `moonlight_editor_create`.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn moonlight_editor_redo(handle: *mut EditorSession) -> *mut c_char {
    if handle.is_null() {
        return std::ptr::null_mut();
    }
    // SAFETY: Caller guarantees `handle` is valid.
    let editor = unsafe { &mut *handle };
    if !editor.redo() {
        return std::ptr::null_mut();
    }
    let Ok(json) = editor.export_json() else {
        return std::ptr::null_mut();
    };
    CString::new(json)
        .map(CString::into_raw)
        .unwrap_or(std::ptr::null_mut())
}

#[cfg(test)]
mod tests {
    use super::*;
    use moonlight_controller_profile::presets;

    #[test]
    fn ffi_create_press_release_and_destroy() {
        let json = presets::mmorpg_sample().to_json_pretty().unwrap();
        let c_json = CString::new(json).unwrap();
        unsafe {
            let handle = moonlight_vc_create(c_json.as_ptr(), 1920.0, 1080.0);
            assert!(!handle.is_null());

            let down_ptr = moonlight_vc_pointer_down(handle, 0, 0.88, 0.72, 1920, 1080);
            let down_str = CStr::from_ptr(down_ptr).to_str().unwrap();
            assert!(down_str.contains("\"kind\":\"keyboard\""));
            moonlight_string_free(down_ptr);

            let rel_ptr = moonlight_vc_release_all(handle, 1920, 1080);
            let rel_str = CStr::from_ptr(rel_ptr).to_str().unwrap();
            assert!(rel_str.contains("\"kind\":\"keyboard\""));
            moonlight_string_free(rel_ptr);

            moonlight_vc_destroy(handle);
        }
    }
}
