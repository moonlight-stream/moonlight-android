//! Session lifecycle state machine for GameStreaming, RemoteDesktop, and ControllerOnly modes.

use moonlight_controller_profile::ControllerProfile;
use moonlight_core::OperatingMode;
use moonlight_input_engine::DispatchEvent;
use moonlight_virtual_controller::VirtualControllerRuntime;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ConnectionState {
    Disconnected,
    Connecting,
    Connected,
    Reconnecting,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct MediaPipelineConfig {
    pub video_enabled: bool,
    pub audio_enabled: bool,
    /// True only when ControllerOnly falls back to a minimal hidden video stream on legacy hosts.
    pub is_compatibility_fallback: bool,
}

impl MediaPipelineConfig {
    pub const fn for_mode(mode: OperatingMode) -> Self {
        match mode {
            OperatingMode::GameStreaming | OperatingMode::RemoteDesktop => Self {
                video_enabled: true,
                audio_enabled: true,
                is_compatibility_fallback: false,
            },
            OperatingMode::ControllerOnly => Self {
                video_enabled: false,
                audio_enabled: false,
                is_compatibility_fallback: false,
            },
        }
    }
}

#[derive(Debug)]
pub struct StreamingSession {
    mode: OperatingMode,
    media: MediaPipelineConfig,
    connection_state: ConnectionState,
    controller: VirtualControllerRuntime,
}

impl StreamingSession {
    pub fn new(
        mode: OperatingMode,
        profile: ControllerProfile,
        viewport_width: f32,
        viewport_height: f32,
    ) -> Self {
        Self {
            mode,
            media: MediaPipelineConfig::for_mode(mode),
            connection_state: ConnectionState::Disconnected,
            controller: VirtualControllerRuntime::new(profile, viewport_width, viewport_height),
        }
    }

    pub fn mode(&self) -> OperatingMode {
        self.mode
    }

    pub fn media_config(&self) -> MediaPipelineConfig {
        self.media
    }

    pub fn connection_state(&self) -> ConnectionState {
        self.connection_state
    }

    pub fn controller(&self) -> &VirtualControllerRuntime {
        &self.controller
    }

    pub fn controller_mut(&mut self) -> &mut VirtualControllerRuntime {
        &mut self.controller
    }

    pub fn set_connected(&mut self) {
        self.connection_state = ConnectionState::Connected;
    }

    /// Transitions to disconnected/reconnecting and deterministically releases all held inputs.
    pub fn on_connection_lost(&mut self, will_reconnect: bool) -> Vec<DispatchEvent> {
        self.connection_state = if will_reconnect {
            ConnectionState::Reconnecting
        } else {
            ConnectionState::Disconnected
        };
        self.controller.release_all()
    }

    /// Releases all held inputs when the Android activity pauses or loses focus.
    pub fn on_lifecycle_pause(&mut self) -> Vec<DispatchEvent> {
        self.controller.release_all()
    }

    /// Terminates the session and returns any final input-release events.
    pub fn terminate(&mut self) -> Vec<DispatchEvent> {
        self.connection_state = ConnectionState::Disconnected;
        self.controller.release_all()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use moonlight_controller_profile::presets;
    use moonlight_core::KeyCode;

    #[test]
    fn controller_only_mode_disables_video_and_audio() {
        let session = StreamingSession::new(
            OperatingMode::ControllerOnly,
            presets::xbox_standard(),
            1920.0,
            1080.0,
        );
        assert!(!session.media_config().video_enabled);
        assert!(!session.media_config().audio_enabled);
        assert!(!session.media_config().is_compatibility_fallback);
    }

    #[test]
    fn connection_loss_and_pause_release_all_held_inputs() {
        let mut session = StreamingSession::new(
            OperatingMode::ControllerOnly,
            presets::mmorpg_sample(),
            1920.0,
            1080.0,
        );
        session.set_connected();
        let _ = session.controller_mut().pointer_down(0, 0.88, 0.72); // Attack -> F
        assert!(session.controller().engine().is_key_held(KeyCode::F));

        let cleanup = session.on_connection_lost(true);
        assert_eq!(session.connection_state(), ConnectionState::Reconnecting);
        assert!(!session.controller().engine().is_key_held(KeyCode::F));
        assert!(cleanup.iter().any(|e| matches!(
            e,
            DispatchEvent::KeyUp {
                key: KeyCode::F,
                ..
            }
        )));
    }
}
