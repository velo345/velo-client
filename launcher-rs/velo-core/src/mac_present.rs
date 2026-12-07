//! macOS present experiment (default OFF, Mac only): what the game process gets so a Mac tester can A/B the frame
//! presentation path and send back a small log. Design and evidence: `docs/macos_present_wait.md`.
//!
//! Two switches in the launcher settings:
//! * `mac_present_log`: the game writes `logs/velo-present-wait.log` (render-thread wait per frame, FPS, 1 % / 0.1 % lows).
//!   Changes nothing about how frames are presented. This is arm A and must be on for arm B as well.
//! * `mac_present_boost`: arm B. On the Vulkan backend (MoltenVK) the queue submit and present calls are handed to
//!   MoltenVK's own dispatch queue (`MVK_CONFIG_SYNCHRONOUS_QUEUE_SUBMITS=0`) instead of running on the render thread.
//!   Whether that is faster is not known until a Mac has measured it; it is an experiment, not a promised boost.
//!
//! The decision is a pure function of the system, so a Linux test can ask what a Mac would get (same seam as `os::Os`).

use crate::os::Os;
use std::collections::BTreeMap;

/// The game-process changes for this system and settings; empty everywhere but macOS.
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct MacPresent {
    /// Environment variables, set only where the user hasn't set them already (`Command::env_defaults`).
    pub env: BTreeMap<String, String>,
    /// JVM system properties for the game's frame-wait log.
    pub jvm: Vec<String>,
}

/// `vulkan`: the profile really runs Vulkan (MoltenVK); the environment variables only exist for it.
pub fn plan(os: Os, boost: bool, log: bool, vulkan: bool) -> MacPresent {
    let mut out = MacPresent::default();
    if !os.is_mac() {
        return out;
    }
    if boost && vulkan {
        out.env.insert("MVK_CONFIG_SYNCHRONOUS_QUEUE_SUBMITS".into(), "0".into());
    }
    if log {
        out.jvm.push("-Dvelo.macPresentStats=true".into());
        out.jvm.push(format!("-Dvelo.macPresentArm={}", arm(boost, vulkan)));
    }
    out
}

/// The label written into the log, so two logs can be told apart without asking the tester.
fn arm(boost: bool, vulkan: bool) -> &'static str {
    match (boost, vulkan) {
        (true, true) => "async-submit",
        (true, false) => "async-submit-ignored-opengl",
        (false, _) => "baseline",
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const MAC_ARM: Os = Os::Mac { arm: true };
    const MAC_INTEL: Os = Os::Mac { arm: false };

    #[test]
    fn nothing_off_macos() {
        for os in [Os::Windows, Os::Linux { arm: false }, Os::Linux { arm: true }] {
            assert_eq!(plan(os, true, true, true), MacPresent::default(), "{os:?}");
        }
    }

    #[test]
    fn off_by_default_on_mac() {
        assert_eq!(plan(MAC_ARM, false, false, true), MacPresent::default());
        assert_eq!(plan(MAC_INTEL, false, false, false), MacPresent::default());
    }

    #[test]
    fn baseline_arm_logs_and_changes_nothing_else() {
        let p = plan(MAC_ARM, false, true, true);
        assert!(p.env.is_empty());
        assert_eq!(p.jvm, ["-Dvelo.macPresentStats=true", "-Dvelo.macPresentArm=baseline"]);
    }

    #[test]
    fn boost_arm_on_vulkan_sets_the_async_submit_variable() {
        let p = plan(MAC_ARM, true, true, true);
        assert_eq!(p.env.get("MVK_CONFIG_SYNCHRONOUS_QUEUE_SUBMITS").map(String::as_str), Some("0"));
        assert_eq!(p.env.len(), 1);
        assert_eq!(p.jvm, ["-Dvelo.macPresentStats=true", "-Dvelo.macPresentArm=async-submit"]);
    }

    #[test]
    fn boost_means_nothing_on_opengl_and_the_log_says_so() {
        let p = plan(MAC_INTEL, true, true, false);
        assert!(p.env.is_empty());
        assert_eq!(p.jvm[1], "-Dvelo.macPresentArm=async-submit-ignored-opengl");
        // boost without the log: still nothing to set on OpenGL, nothing to write
        assert_eq!(plan(MAC_INTEL, true, false, false), MacPresent::default());
    }

    #[test]
    fn boost_without_log_still_sets_the_variable() {
        let p = plan(MAC_ARM, true, false, true);
        assert_eq!(p.env.len(), 1);
        assert!(p.jvm.is_empty());
    }
}
