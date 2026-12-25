//! Port of `ui/RenderGate`: decorative animations pause while the window is unfocused, minimized or untouched for
//! 30 s, so an idle launcher costs nothing.

use std::cell::RefCell;
use std::rc::Rc;
use std::time::Instant;

use crate::anim::{AnimationId, KeyFrame, Status, INDEFINITE};
use crate::event::EventType;
use crate::node::{Kind, NodeId};
use crate::ui::{Ui, WindowId, WindowProp};

const IDLE_MILLIS: u128 = 30_000;

#[derive(Default)]
struct State {
    window: Option<WindowId>,
    last_input: Option<Instant>,
    recent: bool,
    active: bool,
    gated: Vec<AnimationId>,
    /// slow decorations that are not paused by the gate (the ridgeline) but need no more than 30 frames a second
    decorative: Vec<AnimationId>,
    paused: Vec<AnimationId>,
    last_scroll: Option<Instant>,
    listeners: Vec<Rc<dyn Fn(&mut Ui, bool)>>,
    /// the once-a-second look at the clock; paused while nobody has touched the window for 30 s (nothing to expire)
    check: Option<AnimationId>,
}

thread_local! {
    static STATE: RefCell<State> = RefCell::new(State { active: true, recent: true, ..State::default() });
}

fn with<R>(f: impl FnOnce(&mut State) -> R) -> R {
    STATE.with(|s| f(&mut s.borrow_mut()))
}

pub fn install(ui: &mut Ui, win: WindowId) {
    with(|s| {
        s.window = Some(win);
        s.last_input = Some(Instant::now());
    });
    let root = ui.window_root(win);
    for ty in [EventType::MousePressed, EventType::MouseReleased, EventType::MouseMoved, EventType::MouseDragged, EventType::Scroll, EventType::KeyPressed, EventType::KeyReleased] {
        ui.add_event_filter(root, ty, move |ui, _| {
            let wake = with(|s| {
                s.last_input = Some(Instant::now());
                if ty == EventType::Scroll {
                    s.last_scroll = Some(Instant::now());
                }
                !std::mem::replace(&mut s.recent, true)
            });
            if wake {
                resume_check(ui);
                update(ui);
            }
        });
    }
    let check = ui.timeline(vec![KeyFrame::new(1000.0, vec![]).with_action(|ui| {
        let changed = with(|s| {
            let recent = s.last_input.is_some_and(|t| t.elapsed().as_millis() < IDLE_MILLIS);
            std::mem::replace(&mut s.recent, recent) != recent
        });
        if changed {
            update(ui);
        }
        if !with(|s| s.recent) {
            if let Some(check) = with(|s| s.check) {
                ui.pause(check);
            }
        }
    })]);
    ui.set_cycle_count(check, INDEFINITE);
    ui.play(check);
    with(|s| s.check = Some(check));
    ui.window_listen(win, WindowProp::Focused, move |ui| {
        if ui.window_focused(win) {
            with(|s| {
                s.last_input = Some(Instant::now());
                s.recent = true;
            });
            resume_check(ui);
        }
        update(ui);
    });
    ui.window_listen(win, WindowProp::Iconified, update);
}

/// Counts as user input (the perf tour's stand-in for a click on a page tab).
pub fn touch(ui: &mut Ui) {
    let wake = with(|s| {
        s.last_input = Some(Instant::now());
        !std::mem::replace(&mut s.recent, true)
    });
    if wake {
        resume_check(ui);
        update(ui);
    }
}

fn resume_check(ui: &mut Ui) {
    if let Some(check) = with(|s| s.check) {
        if ui.animation_status(check) == Status::Paused {
            ui.play(check);
        }
    }
}

fn update(ui: &mut Ui) {
    let Some(win) = with(|s| s.window) else { return };
    let now = ui.window_focused(win) && !ui.window_iconified(win) && with(|s| s.recent);
    let changed = with(|s| std::mem::replace(&mut s.active, now) != now);
    if !changed {
        return;
    }
    crate::perf::mark(format!("render_gate active={now}"));
    if now {
        for a in with(|s| std::mem::take(&mut s.paused)) {
            if ui.animation_status(a) == Status::Paused {
                ui.play(a);
            }
        }
    } else {
        for a in with(|s| s.gated.clone()) {
            pause_if_running(ui, a);
        }
    }
    for l in with(|s| s.listeners.clone()) {
        l(ui, now);
    }
}

/// Whether `a` is one of the decorative animations the gate pauses.
pub(crate) fn is_gated(a: AnimationId) -> bool {
    with(|s| s.gated.contains(&a) || s.decorative.contains(&a))
}

/// `animation` is a slow decoration: while it is all that moves, the window is drawn at 30 frames a second.
pub fn decorative(animation: AnimationId) {
    with(|s| {
        if !s.decorative.contains(&animation) {
            s.decorative.push(animation);
        }
    });
}

pub fn active() -> bool {
    with(|s| s.active)
}

/// `activeProperty().addListener`
pub fn on_active(f: impl Fn(&mut Ui, bool) + 'static) {
    with(|s| s.listeners.push(Rc::new(f)));
}

pub fn scrolling() -> bool {
    with(|s| s.last_scroll.is_some_and(|t| t.elapsed().as_millis() < 150))
}

/// `gate(animation)`: call again after `play()` if it may be started while the window is inactive.
pub fn gate(ui: &mut Ui, animation: AnimationId) -> AnimationId {
    with(|s| {
        if !s.gated.contains(&animation) {
            s.gated.push(animation);
        }
    });
    if !active() {
        pause_if_running(ui, animation);
    }
    animation
}

/// Drops an animation that is being disposed.
pub fn ungate(animation: AnimationId) {
    with(|s| {
        s.gated.retain(|a| *a != animation);
        s.decorative.retain(|a| *a != animation);
        s.paused.retain(|a| *a != animation);
    });
}

fn pause_if_running(ui: &mut Ui, a: AnimationId) {
    if ui.animation_status(a) == Status::Running {
        ui.pause(a);
        with(|s| s.paused.push(a));
    }
}

/// Whether `node` can be seen right now (for views that animate themselves).
pub fn visible(ui: &Ui, node: NodeId) -> bool {
    if !active() {
        return false;
    }
    let Some(win) = ui.window_of(node) else { return false };
    let (w, h) = ui.window_size(win);
    let b = ui.bounds_in_scene(node);
    if b.max_x() < 0.0 || b.max_y() < 0.0 || b.x > w || b.y > h {
        return false;
    }
    let mut at = Some(node);
    while let Some(n) = at {
        if !ui.is_visible(n) || ui.opacity(n) <= 0.01 {
            return false;
        }
        if n != node && matches!(ui.get(n).map(|x| &x.kind), Some(Kind::Scroll(_))) {
            let view = ui.lookup(n, ".viewport").unwrap_or(n);
            if !ui.bounds_in_scene(view).intersects(&b) {
                return false;
            }
        }
        at = ui.parent(n);
    }
    true
}
