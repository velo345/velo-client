//! `data/LauncherSettings.Data`. Written by gate/gen-settings.py from the Java class - edit that, not this.

use serde::{Deserialize, Deserializer, Serialize};
use serde_json::{Map, Value};

#[derive(Clone, Copy, Debug, Default, PartialEq, Serialize)]
#[serde(rename_all = "UPPERCASE")]
pub enum MemoryMode {
    #[default]
    Auto,
    Fixed,
}

// an unknown name falls back to AUTO, as in Java
impl<'de> Deserialize<'de> for MemoryMode {
    fn deserialize<D: Deserializer<'de>>(d: D) -> Result<Self, D::Error> {
        Ok(match String::deserialize(d)?.as_str() {
            "FIXED" => Self::Fixed,
            _ => Self::Auto,
        })
    }
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Serialize)]
#[serde(rename_all = "UPPERCASE")]
pub enum GcMode {
    #[default]
    Auto,
    G1,
    Zgc,
}

// an unknown name falls back to AUTO, as in Java
impl<'de> Deserialize<'de> for GcMode {
    fn deserialize<D: Deserializer<'de>>(d: D) -> Result<Self, D::Error> {
        Ok(match String::deserialize(d)?.as_str() {
            "G1" => Self::G1,
            "ZGC" => Self::Zgc,
            _ => Self::Auto,
        })
    }
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct Settings {
    pub memory_mode: MemoryMode,
    pub fixed_memory_mb: i32,
    pub gc: GcMode,
    pub driver_shader_cache: bool,
    pub memory_guard: bool,
    pub guard_available_mb: i32,
    pub guard_swap_mb: i32,
    pub guard_seconds: f64,
    pub news_seen_at: i64,
    pub handled_crashes: Vec<String>,
    pub crash_telemetry: bool,
    pub performance_mode: bool,
    pub auto_update: bool,
    pub minimize_on_launch: bool,
    pub instant_play: bool,
    pub ai_access: bool,
    pub process_boost: bool,
    /// macOS only, default off: hand queue submit/present to MoltenVK's own queue (an experiment, see `mac_present`).
    pub mac_present_boost: bool,
    /// macOS only, default off: the game writes its render-thread wait per frame to `logs/velo-present-wait.log`.
    pub mac_present_log: bool,
    pub first_started_at: i64,
    pub ai_hidden: bool,
    pub ai_token: String,
    pub party_launch_together: bool,
    pub party_follow_launches: bool,
    pub animate_home_background: bool,
    pub backdrop: String,
    pub backdrop_picked: bool,
    pub glass_darkness: f64,
    pub custom_blur: f64,
    pub custom_dim: f64,
    pub silenced_checks: Vec<String>,
    #[serde(flatten)]
    pub unknown: Map<String, Value>,
}

impl Default for Settings {
    fn default() -> Self {
        Self {
            memory_mode: MemoryMode::Auto,
            fixed_memory_mb: 4096,
            gc: GcMode::Auto,
            driver_shader_cache: true,
            memory_guard: true,
            guard_available_mb: 220,
            guard_swap_mb: 160,
            guard_seconds: 2.0,
            news_seen_at: 0,
            handled_crashes: Vec::new(),
            crash_telemetry: false,
            performance_mode: false,
            auto_update: true,
            minimize_on_launch: true,
            instant_play: false,
            ai_access: false,
            process_boost: true,
            mac_present_boost: false,
            mac_present_log: false,
            first_started_at: 0,
            ai_hidden: false,
            ai_token: String::new(),
            party_launch_together: true,
            party_follow_launches: true,
            animate_home_background: true,
            backdrop: "sunset".to_string(),
            backdrop_picked: false,
            glass_darkness: 0.45,
            custom_blur: 0.3,
            custom_dim: 0.35,
            silenced_checks: Vec::new(),
            unknown: Map::new(),
        }
    }
}
