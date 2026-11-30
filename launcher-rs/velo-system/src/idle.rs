//! `LauncherApp.installIdleMode` / `installQuietTrim` without the UI: when to drop the page and the caches, and
//! when to hand memory back.

use std::time::{Duration, Instant};

const QUIET_CHECK: Duration = Duration::from_secs(6);
const NO_INPUT: Duration = Duration::from_secs(12);
const UNUSED_BYTES: u64 = 48 * 1024 * 1024;

/// What the window is doing now.
#[derive(Clone, Copy, Debug)]
pub struct Window {
    pub iconified: bool,
    pub showing: bool,
    pub focused: bool,
    pub games_running: bool,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Action {
    /// Drop the current page, empty the image caches, then [`crate::native_memory::trim`].
    EnterIdle,
    /// Rebuild the page the player was on.
    LeaveIdle,
    /// Only [`crate::native_memory::trim`].
    Trim,
}

pub struct IdleMode {
    idle: bool,
    delay: Duration,
    /// When idle mode starts, if nothing changes.
    due: Option<Instant>,
    last_input: Instant,
    next_check: Instant,
    trim_wanted: bool,
}

impl IdleMode {
    pub fn new(now: Instant) -> IdleMode {
        IdleMode { idle: false, delay: Duration::from_secs(4), due: None, last_input: now, next_check: now + QUIET_CHECK, trim_wanted: true }
    }

    pub fn idle(&self) -> bool {
        self.idle
    }

    pub fn input(&mut self, now: Instant) {
        self.last_input = now;
    }

    /// The focus changed: unfocused with a game waits longer, so alt-tabbing out for a second rebuilds nothing.
    pub fn focus_changed(&mut self, window: Window, now: Instant) -> Option<Action> {
        self.delay = Duration::from_secs(if window.iconified { 4 } else { 45 });
        self.window_changed(window, now)
    }

    /// Iconified / showing / focused changed.
    pub fn window_changed(&mut self, window: Window, now: Instant) -> Option<Action> {
        let background = window.iconified || !window.showing || (!window.focused && window.games_running);
        if background && !self.idle {
            self.due = Some(now + self.delay);
        } else if !background {
            self.due = None;
            if self.idle {
                self.idle = false;
                return Some(Action::LeaveIdle);
            }
        }
        None
    }

    /// Call a few times a second (or at [`IdleMode::next_wake`]). `unused_bytes`: see
    /// [`crate::native_memory::unused_bytes`].
    pub fn tick(&mut self, now: Instant, unused_bytes: u64) -> Option<Action> {
        if self.due.is_some_and(|due| now >= due) {
            self.due = None;
            if !self.idle {
                self.idle = true;
                crate::log::info("Launcher idle - page released, caches cleared");
                return Some(Action::EnterIdle);
            }
        }
        if now >= self.next_check {
            self.next_check = now + QUIET_CHECK;
            if !self.idle && now.duration_since(self.last_input) >= NO_INPUT && (self.trim_wanted || unused_bytes > UNUSED_BYTES) {
                self.trim_wanted = false;
                return Some(Action::Trim);
            }
        }
        None
    }

    pub fn next_wake(&self) -> Instant {
        self.due.map_or(self.next_check, |due| due.min(self.next_check))
    }
}
