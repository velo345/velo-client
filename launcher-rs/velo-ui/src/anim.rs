//! javafx.animation: Timeline / KeyFrame / KeyValue, the transitions, AnimationTimer and the interpolators.
//! Time advances only when something runs, so an idle window costs nothing.

use std::rc::Rc;

use crate::color::Rgba;
use crate::node::NodeId;
use crate::ui::Ui;

/// `javafx.animation.Interpolator`.
#[derive(Clone)]
pub enum Interpolator {
    Linear,
    Discrete,
    EaseIn,
    EaseOut,
    EaseBoth,
    /// `Interpolator.SPLINE(x1, y1, x2, y2)`
    Spline(f64, f64, f64, f64),
    /// A subclass overriding `curve(t)`.
    Curve(Rc<dyn Fn(f64) -> f64>),
}

impl Interpolator {
    pub fn spline(x1: f64, y1: f64, x2: f64, y2: f64) -> Interpolator {
        Interpolator::Spline(x1, y1, x2, y2)
    }

    pub fn curve(&self, t: f64) -> f64 {
        let t = t.clamp(0.0, 1.0);
        match self {
            Interpolator::Linear => t,
            Interpolator::Discrete => {
                if t >= 1.0 {
                    1.0
                } else {
                    0.0
                }
            }
            Interpolator::EaseIn => (if t < 0.2 { 25.0 / 9.0 * t * t } else { 10.0 / 9.0 * t - 1.0 / 9.0 }).clamp(0.0, 1.0),
            Interpolator::EaseOut => (if t > 0.8 { -25.0 / 9.0 * t * t + 50.0 / 9.0 * t - 16.0 / 9.0 } else { 10.0 / 9.0 * t }).clamp(0.0, 1.0),
            Interpolator::EaseBoth => (if t < 0.2 {
                3.125 * t * t
            } else if t > 0.8 {
                -3.125 * t * t + 6.25 * t - 2.125
            } else {
                1.25 * t - 0.125
            })
            .clamp(0.0, 1.0),
            Interpolator::Spline(x1, y1, x2, y2) => spline(t, *x1, *y1, *x2, *y2),
            Interpolator::Curve(f) => f(t),
        }
    }

    /// `interpolate(from, to, fraction)`
    pub fn interpolate(&self, from: f64, to: f64, fraction: f64) -> f64 {
        from + (to - from) * self.curve(fraction)
    }
}

/// `SplineInterpolator`: a cubic Bezier through (0,0), (x1,y1), (x2,y2), (1,1), solved for x = t.
fn spline(t: f64, x1: f64, y1: f64, x2: f64, y2: f64) -> f64 {
    if t <= 0.0 {
        return 0.0;
    }
    if t >= 1.0 {
        return 1.0;
    }
    let bez = |a: f64, b: f64, u: f64| 3.0 * a * u * (1.0 - u) * (1.0 - u) + 3.0 * b * u * u * (1.0 - u) + u * u * u;
    let (mut lo, mut hi) = (0.0, 1.0);
    let mut u = t;
    for _ in 0..60 {
        let x = bez(x1, x2, u);
        if (x - t).abs() < 1e-9 {
            break;
        }
        if x < t {
            lo = u;
        } else {
            hi = u;
        }
        u = (lo + hi) / 2.0;
    }
    bez(y1, y2, u)
}

pub const EASE_OUT_VELO: Interpolator = Interpolator::Spline(0.2, 0.8, 0.25, 1.0);

/// What a key value or transition changes.
#[derive(Clone)]
pub enum Target {
    Opacity(NodeId),
    TranslateX(NodeId),
    TranslateY(NodeId),
    ScaleX(NodeId),
    ScaleY(NodeId),
    Rotate(NodeId),
    LayoutX(NodeId),
    LayoutY(NodeId),
    PrefWidth(NodeId),
    PrefHeight(NodeId),
    MinHeight(NodeId),
    MaxHeight(NodeId),
    /// A `DoubleProperty` of the screen's own: given the interpolated value.
    Double(Rc<dyn Fn(&mut Ui, f64)>, Rc<dyn Fn(&Ui) -> f64>),
    /// An `ObjectProperty<Color>` (a stroke colour...): setter and getter.
    Color(Rc<dyn Fn(&mut Ui, Rgba)>, Rc<dyn Fn(&Ui) -> Rgba>),
}

impl Target {
    pub fn get(&self, ui: &Ui) -> f64 {
        match self {
            Target::Opacity(n) => ui.opacity(*n),
            Target::TranslateX(n) => ui.translate_x(*n),
            Target::TranslateY(n) => ui.translate_y(*n),
            Target::ScaleX(n) => ui.scale_x(*n),
            Target::ScaleY(n) => ui.scale_y(*n),
            Target::Rotate(n) => ui.rotate(*n),
            Target::LayoutX(n) => ui.layout_x(*n),
            Target::LayoutY(n) => ui.layout_y(*n),
            Target::PrefWidth(n) => ui.get(*n).map_or(0.0, |x| x.pref_w),
            Target::PrefHeight(n) => ui.get(*n).map_or(0.0, |x| x.pref_h),
            Target::MinHeight(n) => ui.get(*n).map_or(0.0, |x| x.min_h),
            Target::MaxHeight(n) => ui.get(*n).map_or(0.0, |x| x.max_h),
            Target::Double(_, get) => get(ui),
            Target::Color(..) => 0.0,
        }
    }

    pub fn get_color(&self, ui: &Ui) -> Rgba {
        match self {
            Target::Color(_, get) => get(ui),
            _ => Rgba::TRANSPARENT,
        }
    }

    pub fn set_color(&self, ui: &mut Ui, c: Rgba) {
        if let Target::Color(set, _) = self {
            set(ui, c);
        }
    }

    pub fn set(&self, ui: &mut Ui, v: f64) {
        match self {
            Target::Opacity(n) => ui.set_opacity(*n, v),
            Target::TranslateX(n) => ui.set_translate_x(*n, v),
            Target::TranslateY(n) => ui.set_translate_y(*n, v),
            Target::ScaleX(n) => ui.set_scale_x(*n, v),
            Target::ScaleY(n) => ui.set_scale_y(*n, v),
            Target::Rotate(n) => ui.set_rotate(*n, v),
            Target::LayoutX(n) => ui.set_layout_x(*n, v),
            Target::LayoutY(n) => ui.set_layout_y(*n, v),
            Target::PrefWidth(n) => ui.set_pref_width(*n, v),
            Target::PrefHeight(n) => ui.set_pref_height(*n, v),
            Target::MinHeight(n) => ui.set_min_height(*n, v),
            Target::MaxHeight(n) => ui.set_max_height(*n, v),
            Target::Double(set, _) => set(ui, v),
            Target::Color(..) => {}
        }
    }

    fn alive(&self, ui: &Ui) -> bool {
        match self {
            Target::Opacity(n)
            | Target::TranslateX(n)
            | Target::TranslateY(n)
            | Target::ScaleX(n)
            | Target::ScaleY(n)
            | Target::Rotate(n)
            | Target::LayoutX(n)
            | Target::LayoutY(n)
            | Target::PrefWidth(n)
            | Target::PrefHeight(n)
            | Target::MinHeight(n)
            | Target::MaxHeight(n) => ui.exists(*n),
            _ => true,
        }
    }
}

#[derive(Clone)]
pub enum Value {
    Number(f64),
    Color(Rgba),
}

/// `new KeyValue(target, value, interpolator)`
#[derive(Clone)]
pub struct KeyValue {
    pub target: Target,
    pub end: Value,
    pub interpolator: Interpolator,
}

impl KeyValue {
    pub fn new(target: Target, end: f64) -> KeyValue {
        KeyValue { target, end: Value::Number(end), interpolator: Interpolator::Linear }
    }
    pub fn eased(target: Target, end: f64, interpolator: Interpolator) -> KeyValue {
        KeyValue { target, end: Value::Number(end), interpolator }
    }
    pub fn color(target: Target, end: Rgba) -> KeyValue {
        KeyValue { target, end: Value::Color(end), interpolator: Interpolator::Linear }
    }
}

/// `new KeyFrame(time, onFinished, values...)`
#[derive(Clone)]
pub struct KeyFrame {
    pub time_ms: f64,
    pub values: Vec<KeyValue>,
    pub on_finished: Option<Rc<dyn Fn(&mut Ui)>>,
}

impl KeyFrame {
    pub fn new(time_ms: f64, values: Vec<KeyValue>) -> KeyFrame {
        KeyFrame { time_ms, values, on_finished: None }
    }
    pub fn with_action(mut self, f: impl Fn(&mut Ui) + 'static) -> KeyFrame {
        self.on_finished = Some(Rc::new(f));
        self
    }
}

pub const INDEFINITE: i32 = -1;

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Status {
    Stopped,
    Running,
    Paused,
}

/// The shape of an animation.
#[derive(Clone)]
pub enum Kind {
    Timeline,
    /// Children run together / one after another.
    Parallel(Vec<AnimationId>),
    Sequential(Vec<AnimationId>),
    Pause,
}

struct Running {
    /// Timeline frames as given; empty for transitions (see `lazy`).
    given: Vec<KeyFrame>,
    kind: Kind,
    cycle_ms: f64,
    delay_ms: f64,
    rate: f64,
    cycles: i32,
    auto_reverse: bool,
    elapsed: f64,
    status: Status,
    on_finished: Option<Rc<dyn Fn(&mut Ui)>>,
    parent: Option<AnimationId>,
    /// A transition's frames, built when it starts running (so they read the node's values then).
    lazy: Option<Rc<dyn Fn(&Ui) -> Vec<KeyFrame>>>,
    resolved: Option<Vec<KeyFrame>>,
    begin: Vec<(u64, Value)>,
    /// Key frames (by index) whose action has run in the current cycle.
    fired: Vec<usize>,
    /// The cycle the last pulse ended in (a pulse may cross several).
    cycle_index: u64,
    /// Bumped by `stop()`: actions of this animation still waiting to run are dropped then, as JavaFX stops calling.
    stops: Rc<std::cell::Cell<u32>>,
    /// Played since the last pulse: its first pulse advances it by nothing (it starts when the pulse comes).
    fresh: bool,
}

#[derive(Clone, Copy, PartialEq, Eq, Hash, Debug)]
pub struct AnimationId(pub(crate) usize);

/// Paces at or above this (ms) are a slow beat the window loop keeps (30 pictures a second), see `App::about_to_wait`.
pub const SLOW_BEAT_MS: f64 = 30.0;

#[derive(Default)]
pub struct Animator {
    anims: Vec<Option<Running>>,
    timers: Vec<Option<Timer>>,
    last_tick: Option<std::time::Instant>,
    /// How long the loop was told to sleep after the last pulse: a pulse that comes after it is not a stall, so its
    /// time is not cut to 250 ms.
    planned_ms: std::cell::Cell<f64>,
    epoch: Option<std::time::Instant>,
    pub(crate) frame: u64,
}

struct Timer {
    f: Rc<dyn Fn(&mut Ui, u64)>,
    name: &'static str,
    running: bool,
    /// Does nothing while the render gate is closed ([`Ui::set_timer_gated`]): no wake-ups for it then.
    gated: bool,
    /// How often it wants to run while the gate is open (ms; default every frame): the quiet 3D player 30 fps.
    pace: Option<Rc<std::cell::Cell<f64>>>,
}

#[derive(Clone, Copy, PartialEq, Eq, Hash)]
pub struct TimerId(usize);

impl Animator {
    /// For `VELO_PERF`: what keeps the loop awake (running animations with their cycle, running timers).
    pub(crate) fn describe_running(&self) -> String {
        let mut out = String::new();
        for (i, a) in self.anims.iter().enumerate() {
            if let Some(a) = a.as_ref().filter(|a| a.status == Status::Running && a.parent.is_none()) {
                let moving = a.lazy.is_some() || a.given.iter().any(|k| !k.values.is_empty());
                out += &format!(" anim#{i}(cycle {} ms, cycles {}, {})", a.cycle_ms, a.cycles, if moving { "values" } else { "actions only" });
            }
        }
        for (i, t) in self.timers.iter().enumerate() {
            if t.as_ref().is_some_and(|t| t.running) {
                out += &format!(" timer#{i}");
            }
        }
        out
    }

    /// How long the loop may sleep before the next pulse matters: a frame (16 ms) while anything moves a value, until
    /// the next key frame action (or the end of a pause) for running timelines that only have actions (the once-a-second
    /// checks), at most a minute. Animation timers that do nothing while the render gate is closed don't count then,
    /// the others wake every 200 ms. `None`: nothing runs.
    pub fn wake_interval(&self, gate_active: bool, decorative: &dyn Fn(AnimationId) -> bool) -> Option<std::time::Duration> {
        use std::time::Duration;
        // three kinds of wishes: every frame (something moves), a slow beat (30 fps decorations, the quiet 3D player) and
        // planned stops (key frame actions, ends of pauses)
        let (mut frame, mut beat, mut stop): (Option<f64>, Option<f64>, Option<f64>) = (None, None, None);
        let min = |slot: &mut Option<f64>, ms: f64| *slot = Some(slot.map_or(ms, |w: f64| w.min(ms)));
        for (i, a) in self.anims.iter().enumerate().filter_map(|(i, a)| a.as_ref().map(|a| (i, a))).filter(|(_, a)| a.status == Status::Running && a.parent.is_none()) {
            match a.next_stop_ms() {
                Some(ms) => min(&mut stop, ms.clamp(4.0, 60_000.0)),
                // slow decorations (the ridgeline, twinkles) need no more than 30 pictures a second
                None if decorative(AnimationId(i)) => min(&mut beat, 33.0),
                None => min(&mut frame, 16.0),
            }
        }
        for t in self.timers.iter().flatten().filter(|t| t.running) {
            if gate_active {
                let pace = t.pace.as_ref().map_or(16.0, |p| p.get());
                if pace >= SLOW_BEAT_MS { min(&mut beat, pace) } else { min(&mut frame, pace) }
            } else if !t.gated {
                min(&mut stop, 200.0);
            }
        }
        // While only slow decorations move, a key frame action that falls between two beats waits for the next beat (at
        // most 33 ms late). Woken for it on its own, the loop lost the beat: every pulse until the action (up to 30 ms)
        // moved the decorations again and drew a frame - the two once-a-second checks on Home made bursts of 3-6 frames
        // at 60 fps twice a second (37 instead of 30 frames a second).
        let wait = match (frame, beat, stop) {
            (Some(f), b, s) => Some([Some(f), b, s].into_iter().flatten().fold(f, f64::min)),
            (None, Some(b), _) => Some(b),
            (None, None, s) => s,
        };
        self.planned_ms.set(wait.map_or(0.0, |w| if w > 16.0 { w } else { 0.0 }));
        wait.map(|ms| Duration::from_secs_f64(ms / 1000.0))
    }

    pub fn is_active(&self) -> bool {
        self.anims.iter().flatten().any(|a| a.status == Status::Running && a.parent.is_none()) || self.timers.iter().flatten().any(|t| t.running)
    }
}

impl Running {
    /// Real milliseconds until this animation next does something visible or runs an action; `None`: it moves values
    /// and needs a pulse every frame.
    fn next_stop_ms(&self) -> Option<f64> {
        if self.lazy.is_some() || self.given.iter().any(|k| !k.values.is_empty()) || self.cycle_ms <= 0.0 || self.auto_reverse {
            return None;
        }
        let into = self.elapsed - self.delay_ms;
        let left = match self.kind {
            Kind::Pause => self.cycle_ms * self.cycles.max(1) as f64 - into,
            Kind::Timeline if into < 0.0 => -into,
            Kind::Timeline => {
                let at = into % self.cycle_ms;
                self.given.iter().map(|k| k.time_ms).filter(|t| *t > at + 1e-6).fold(self.cycle_ms, f64::min) - at
            }
            _ => return None,
        };
        Some(left / self.rate.abs().max(0.01))
    }

    fn reset(&mut self) {
        self.elapsed = 0.0;
        self.begin.clear();
        self.fired.clear();
        self.cycle_index = 0;
        self.resolved = None;
    }
}

type Finished = Vec<Rc<dyn Fn(&mut Ui)>>;

impl Ui {
    fn add_animation(&mut self, kind: Kind, cycle_ms: f64, given: Vec<KeyFrame>) -> AnimationId {
        let r = Running {
            given,
            kind,
            cycle_ms,
            delay_ms: 0.0,
            rate: 1.0,
            cycles: 1,
            auto_reverse: false,
            elapsed: 0.0,
            status: Status::Stopped,
            on_finished: None,
            parent: None,
            lazy: None,
            resolved: None,
            begin: Vec::new(),
            fired: Vec::new(),
            cycle_index: 0,
            stops: Default::default(),
            fresh: false,
        };
        if let Some(i) = self.anim.anims.iter().position(|a| a.is_none()) {
            self.anim.anims[i] = Some(r);
            AnimationId(i)
        } else {
            self.anim.anims.push(Some(r));
            AnimationId(self.anim.anims.len() - 1)
        }
    }

    fn anim_mut(&mut self, id: AnimationId) -> &mut Running {
        self.anim.anims[id.0].as_mut().expect("animation")
    }

    fn anim_ref(&self, id: AnimationId) -> Option<&Running> {
        self.anim.anims.get(id.0).and_then(|a| a.as_ref())
    }

    /// `new Timeline(frames...)`
    pub fn timeline(&mut self, frames: Vec<KeyFrame>) -> AnimationId {
        let len = frames.iter().map(|f| f.time_ms).fold(0.0, f64::max);
        self.add_animation(Kind::Timeline, len, frames)
    }

    /// `new PauseTransition(duration)`
    pub fn pause_transition(&mut self, ms: f64) -> AnimationId {
        self.add_animation(Kind::Pause, ms, Vec::new())
    }

    fn total_length(&self, id: AnimationId) -> f64 {
        self.anim_ref(id).map_or(0.0, |a| a.delay_ms + a.cycle_ms * if a.cycles < 0 { 1 } else { a.cycles.max(1) } as f64)
    }

    /// `new ParallelTransition(children...)`; the children belong to it from now on.
    pub fn parallel(&mut self, children: Vec<AnimationId>) -> AnimationId {
        let len = children.iter().map(|c| self.total_length(*c)).fold(0.0, f64::max);
        let id = self.add_animation(Kind::Parallel(children.clone()), len, Vec::new());
        for c in children {
            self.anim_mut(c).parent = Some(id);
        }
        id
    }

    /// `new SequentialTransition(children...)`
    pub fn sequential(&mut self, children: Vec<AnimationId>) -> AnimationId {
        let len = children.iter().map(|c| self.total_length(*c)).sum();
        let id = self.add_animation(Kind::Sequential(children.clone()), len, Vec::new());
        for c in children {
            self.anim_mut(c).parent = Some(id);
        }
        id
    }

    fn transition(&mut self, ms: f64, make: impl Fn(&Ui) -> Vec<KeyFrame> + 'static) -> AnimationId {
        let id = self.add_animation(Kind::Timeline, ms, Vec::new());
        self.anim_mut(id).lazy = Some(Rc::new(make));
        id
    }

    fn pairs(ms: f64, from: Vec<(Target, f64)>, to: Vec<(Target, f64)>, ease: Interpolator) -> Vec<KeyFrame> {
        let mut frames = Vec::new();
        if !from.is_empty() {
            frames.push(KeyFrame::new(0.0, from.into_iter().map(|(t, v)| KeyValue::new(t, v)).collect()));
        }
        frames.push(KeyFrame::new(ms, to.into_iter().map(|(t, v)| KeyValue::eased(t, v, ease.clone())).collect()));
        frames
    }

    /// `new FadeTransition(duration, node)` with from/to (None = not set; it starts from the current value).
    pub fn fade(&mut self, ms: f64, node: NodeId, from: Option<f64>, to: Option<f64>) -> AnimationId {
        self.transition(ms, move |_| {
            Ui::pairs(ms, from.map(|f| (Target::Opacity(node), f)).into_iter().collect(), to.map(|t| (Target::Opacity(node), t)).into_iter().collect(), Interpolator::EaseBoth)
        })
    }

    /// `TranslateTransition`: from and to are (x, y), None = not set.
    pub fn translate(&mut self, ms: f64, node: NodeId, from: (Option<f64>, Option<f64>), to: (Option<f64>, Option<f64>)) -> AnimationId {
        self.transition(ms, move |_| {
            let mut f = Vec::new();
            let mut t = Vec::new();
            if let Some(x) = from.0 {
                f.push((Target::TranslateX(node), x));
            }
            if let Some(y) = from.1 {
                f.push((Target::TranslateY(node), y));
            }
            if let Some(x) = to.0 {
                t.push((Target::TranslateX(node), x));
            }
            if let Some(y) = to.1 {
                t.push((Target::TranslateY(node), y));
            }
            Ui::pairs(ms, f, t, Interpolator::EaseBoth)
        })
    }

    /// `ScaleTransition`
    pub fn scale_transition(&mut self, ms: f64, node: NodeId, from: (Option<f64>, Option<f64>), to: (Option<f64>, Option<f64>)) -> AnimationId {
        self.transition(ms, move |_| {
            let mut f = Vec::new();
            let mut t = Vec::new();
            if let Some(x) = from.0 {
                f.push((Target::ScaleX(node), x));
            }
            if let Some(y) = from.1 {
                f.push((Target::ScaleY(node), y));
            }
            if let Some(x) = to.0 {
                t.push((Target::ScaleX(node), x));
            }
            if let Some(y) = to.1 {
                t.push((Target::ScaleY(node), y));
            }
            Ui::pairs(ms, f, t, Interpolator::EaseBoth)
        })
    }

    /// `RotateTransition` (degrees): to, or by.
    pub fn rotate_transition(&mut self, ms: f64, node: NodeId, from: Option<f64>, to: Option<f64>, by: Option<f64>) -> AnimationId {
        self.transition(ms, move |ui| {
            let end = match (to, by) {
                (Some(t), _) => Some(t),
                (None, Some(b)) => Some(from.unwrap_or_else(|| ui.rotate(node)) + b),
                _ => None,
            };
            Ui::pairs(ms, from.map(|f| (Target::Rotate(node), f)).into_iter().collect(), end.map(|e| (Target::Rotate(node), e)).into_iter().collect(), Interpolator::EaseBoth)
        })
    }

    /// `setInterpolator` of a transition.
    pub fn set_interpolator(&mut self, id: AnimationId, interpolator: Interpolator) {
        let a = self.anim_mut(id);
        if let Some(lazy) = a.lazy.take() {
            a.lazy = Some(Rc::new(move |ui| {
                let mut frames = lazy(ui);
                for f in frames.iter_mut().filter(|f| f.time_ms > 0.0) {
                    for v in &mut f.values {
                        v.interpolator = interpolator.clone();
                    }
                }
                frames
            }));
        }
    }

    pub fn set_delay(&mut self, id: AnimationId, ms: f64) {
        self.anim_mut(id).delay_ms = ms;
    }
    pub fn set_rate(&mut self, id: AnimationId, rate: f64) {
        self.anim_mut(id).rate = rate;
    }
    pub fn set_cycle_count(&mut self, id: AnimationId, cycles: i32) {
        self.anim_mut(id).cycles = cycles;
    }
    pub fn set_auto_reverse(&mut self, id: AnimationId, on: bool) {
        self.anim_mut(id).auto_reverse = on;
    }
    pub fn set_on_finished(&mut self, id: AnimationId, f: impl Fn(&mut Ui) + 'static) {
        self.anim_mut(id).on_finished = Some(Rc::new(f));
    }
    pub fn animation_status(&self, id: AnimationId) -> Status {
        self.anim_ref(id).map_or(Status::Stopped, |a| a.status)
    }

    fn children_of(&self, id: AnimationId) -> Vec<AnimationId> {
        match self.anim_ref(id).map(|a| &a.kind) {
            Some(Kind::Parallel(c)) | Some(Kind::Sequential(c)) => c.clone(),
            _ => Vec::new(),
        }
    }

    /// `play()`: continues when paused, else starts from the beginning.
    pub fn play(&mut self, id: AnimationId) {
        if self.anim_ref(id).is_none() {
            return;
        }
        let fresh = self.animation_status(id) != Status::Paused;
        if fresh {
            self.reset_tree(id);
        }
        self.anim_mut(id).status = Status::Running;
        if fresh {
            // like JavaFX, start values are taken at play(), not when a delay ends
            self.sync_tree(id);
            self.show_start(id);
        }
        self.anim_mut(id).fresh = true;
        self.request_frame();
    }

    /// Builds a timeline's frames and remembers the values it starts from. Children of a sequence wait for their turn.
    fn sync_tree(&mut self, id: AnimationId) {
        match self.anim_ref(id).map(|a| a.kind.clone()) {
            Some(Kind::Timeline) => {
                let frames = self.resolve(id);
                for f in &frames {
                    for v in &f.values {
                        self.begin_of(id, &v.target, &v.end);
                    }
                }
            }
            Some(Kind::Parallel(children)) => {
                for c in children {
                    self.sync_tree(c);
                }
            }
            _ => {}
        }
    }

    /// Puts the `from` values in place at once. A play from a timer or a finished callback is painted before the
    /// next pulse, and a delayed one before its delay ends: without this the node shows where it ends up for those
    /// frames and then jumps back to start.
    fn show_start(&mut self, id: AnimationId) {
        let mut starts = Vec::new();
        self.starts_of(id, 0.0, &mut starts);
        // of several parts on one value the earliest decides
        starts.sort_by(|a, b| a.0.total_cmp(&b.0));
        let mut seen = Vec::new();
        for (delay, target, value) in starts {
            let key = target_key(&target);
            if seen.contains(&key) {
                continue;
            }
            seen.push(key);
            // a delayed start waits while another animation still moves the value (fade in, then out later)
            if !target.alive(self) || (delay > 0.0 && self.driven_by_other(id, key)) {
                continue;
            }
            match value {
                Value::Number(v) => target.set(self, v),
                Value::Color(c) => target.set_color(self, c),
            }
        }
    }

    fn starts_of(&mut self, id: AnimationId, after: f64, out: &mut Vec<(f64, Target, Value)>) {
        let Some((kind, delay)) = self.anim_ref(id).map(|a| (a.kind.clone(), a.delay_ms)) else { return };
        let delay = after + delay;
        match kind {
            Kind::Pause => {}
            Kind::Timeline => {
                for f in self.resolve(id).into_iter().filter(|f| f.time_ms <= 0.0) {
                    out.extend(f.values.into_iter().map(|v| (delay, v.target, v.end)));
                }
            }
            Kind::Parallel(list) => {
                for c in list {
                    self.starts_of(c, delay, out);
                }
            }
            Kind::Sequential(list) => {
                if let Some(c) = list.first() {
                    self.starts_of(*c, delay, out);
                }
            }
        }
    }

    fn driven_by_other(&self, id: AnimationId, key: u64) -> bool {
        let others = self.anim.anims.iter().enumerate().filter(|(i, a)| *i != id.0 && a.as_ref().is_some_and(|a| a.status == Status::Running && a.parent.is_none()));
        let mut open: Vec<AnimationId> = others.map(|(i, _)| AnimationId(i)).collect();
        while let Some(next) = open.pop() {
            let frames = self.anim_ref(next).and_then(|a| a.resolved.as_ref());
            if frames.is_some_and(|f| f.iter().any(|f| f.values.iter().any(|v| target_key(&v.target) == key))) {
                return true;
            }
            open.extend(self.children_of(next));
        }
        false
    }

    fn resolve(&mut self, id: AnimationId) -> Vec<KeyFrame> {
        if self.anim_ref(id).is_some_and(|a| a.resolved.is_none()) {
            let lazy = self.anim_ref(id).and_then(|a| a.lazy.clone());
            let frames = match lazy {
                Some(l) => l(self),
                None => self.anim_ref(id).map(|a| a.given.clone()).unwrap_or_default(),
            };
            self.anim_mut(id).resolved = Some(frames);
        }
        self.anim_ref(id).and_then(|a| a.resolved.clone()).unwrap_or_default()
    }

    fn begin_of(&mut self, id: AnimationId, target: &Target, end: &Value) -> Value {
        let key = target_key(target);
        if let Some(b) = self.anim_ref(id).and_then(|a| a.begin.iter().find(|b| b.0 == key).map(|b| b.1.clone())) {
            return b;
        }
        let b = match end {
            Value::Number(_) => Value::Number(target.get(self)),
            Value::Color(_) => Value::Color(target.get_color(self)),
        };
        self.anim_mut(id).begin.push((key, b.clone()));
        b
    }

    fn reset_tree(&mut self, id: AnimationId) {
        // a child may be disposed before its parent (`UiMotion`'s play-once frees the parts, then the whole)
        if self.anim_ref(id).is_none() {
            return;
        }
        self.anim_mut(id).reset();
        for c in self.children_of(id) {
            self.reset_tree(c);
        }
    }

    pub fn play_from_start(&mut self, id: AnimationId) {
        self.stop_animation(id);
        self.play(id);
    }

    pub fn pause(&mut self, id: AnimationId) {
        if let Some(Some(a)) = self.anim.anims.get_mut(id.0) {
            if a.status == Status::Running {
                a.status = Status::Paused;
            }
        }
    }

    /// `stop()`: values stay where they are, `onFinished` does not fire.
    pub fn stop_animation(&mut self, id: AnimationId) {
        if self.anim_ref(id).is_none() {
            return;
        }
        let a = self.anim_mut(id);
        a.status = Status::Stopped;
        a.stops.set(a.stops.get().wrapping_add(1));
        self.reset_tree(id);
    }

    pub fn dispose_animation(&mut self, id: AnimationId) {
        self.stop_animation(id);
        if let Some(slot) = self.anim.anims.get_mut(id.0) {
            *slot = None;
        }
    }

    pub(crate) fn request_frame(&mut self) {
        for w in &mut self.windows {
            w.needs_paint = true;
        }
        self.wake_loop();
    }

    // ---- AnimationTimer ----

    /// `new AnimationTimer() { handle(now) }` (`now` in nanoseconds); run it with [`Ui::start_timer`].
    pub fn animation_timer<F: Fn(&mut Ui, u64) + 'static>(&mut self, handle: F) -> TimerId {
        let t = Timer { f: Rc::new(handle), name: std::any::type_name::<F>(), running: false, gated: false, pace: None };
        if let Some(i) = self.anim.timers.iter().position(|t| t.is_none()) {
            self.anim.timers[i] = Some(t);
            TimerId(i)
        } else {
            self.anim.timers.push(Some(t));
            TimerId(self.anim.timers.len() - 1)
        }
    }
    /// The timer does nothing while the render gate is closed: the loop need not wake for it then.
    pub fn set_timer_gated(&mut self, id: TimerId) {
        if let Some(Some(t)) = self.anim.timers.get_mut(id.0) {
            t.gated = true;
        }
    }
    /// The timer asks for a pulse every `pace` ms (the cell is read on every pulse) instead of every frame.
    pub fn set_timer_pace(&mut self, id: TimerId, pace: Rc<std::cell::Cell<f64>>) {
        if let Some(Some(t)) = self.anim.timers.get_mut(id.0) {
            t.pace = Some(pace);
        }
    }
    pub fn start_timer(&mut self, id: TimerId) {
        if let Some(Some(t)) = self.anim.timers.get_mut(id.0) {
            t.running = true;
        }
        self.request_frame();
    }
    pub fn stop_timer(&mut self, id: TimerId) {
        if let Some(Some(t)) = self.anim.timers.get_mut(id.0) {
            t.running = false;
        }
    }
    pub fn dispose_timer(&mut self, id: TimerId) {
        if let Some(slot) = self.anim.timers.get_mut(id.0) {
            *slot = None;
        }
    }

    /// `UiMotion.afterFirstFrame`: runs `action` at the start of the frame after the next one.
    pub fn after_first_frame(&mut self, action: impl FnOnce(&mut Ui) + 'static) {
        let action = std::cell::RefCell::new(Some(action));
        let frames = std::cell::Cell::new(0);
        let me = Rc::new(std::cell::Cell::new(None::<TimerId>));
        let me2 = me.clone();
        let t = self.animation_timer(move |ui, _| {
            frames.set(frames.get() + 1);
            if frames.get() >= 2 {
                if let Some(t) = me2.get() {
                    ui.dispose_timer(t);
                }
                if let Some(a) = action.borrow_mut().take() {
                    a(ui);
                }
            }
        });
        me.set(Some(t));
        self.start_timer(t);
    }

    /// One pulse: advances running animations by the real time since the last pulse (`dt_ms` overrides it for tests)
    /// and calls the timers. Returns true while something still runs.
    pub fn tick(&mut self, now: std::time::Instant, dt_ms: Option<f64>) -> bool {
        let epoch = *self.anim.epoch.get_or_insert(now);
        let cap = 250.0 + self.anim.planned_ms.get();
        let dt = dt_ms.unwrap_or_else(|| self.anim.last_tick.map_or(0.0, |l| (now.duration_since(l).as_secs_f64() * 1000.0).min(cap)));
        self.anim.last_tick = Some(now);
        self.anim.frame += 1;
        let mut finished: Finished = Vec::new();
        for i in 0..self.anim.anims.len() {
            if matches!(self.anim.anims.get(i), Some(Some(a)) if a.status == Status::Running && a.parent.is_none()) {
                let fresh = std::mem::take(&mut self.anim_mut(AnimationId(i)).fresh);
                self.advance(AnimationId(i), if fresh && dt_ms.is_none() { 0.0 } else { dt }, &mut finished);
            }
        }
        if crate::perf::enabled() && self.anim.frame % 300 == 0 {
            crate::perf::mark(format!("running gate={} {}", crate::render_gate::active(), self.anim.describe_running().chars().take(300).collect::<String>()));
            crate::perf::report_counts();
        }
        let timers: Vec<(Rc<dyn Fn(&mut Ui, u64)>, &'static str)> = self.anim.timers.iter().flatten().filter(|t| t.running).map(|t| (t.f.clone(), t.name)).collect();
        let nanos = now.duration_since(epoch).as_nanos() as u64;
        for (f, name) in timers {
            let began = std::time::Instant::now();
            f(self, nanos);
            if crate::perf::enabled() && began.elapsed().as_micros() > 3000 {
                crate::perf::mark(format!("slow_timer {} {name}", began.elapsed().as_micros()));
            }
        }
        for f in finished {
            let began = std::time::Instant::now();
            f(self);
            if crate::perf::enabled() && began.elapsed().as_micros() > 3000 {
                crate::perf::mark(format!("slow_anim_action {}", began.elapsed().as_micros()));
            }
        }

        // nodes whose values changed have asked for a repaint themselves
        self.anim.is_active()
    }

    fn advance(&mut self, id: AnimationId, dt: f64, finished: &mut Finished) {
        let (kind, delay, cycle, cycles, reverse, elapsed) = {
            let a = self.anim_mut(id);
            a.elapsed += dt * a.rate.abs();
            (a.kind.clone(), a.delay_ms, a.cycle_ms, a.cycles, a.auto_reverse, a.elapsed)
        };
        let time = elapsed - delay;
        if time < 0.0 {
            return;
        }
        let total = if cycles < 0 { f64::INFINITY } else { cycle * cycles.max(1) as f64 };
        let done = time >= total;
        // which cycle this pulse ends in, and where in it
        let index = if cycle <= 0.0 {
            0
        } else if done {
            cycles.max(1) as u64 - 1
        } else {
            (time / cycle).floor() as u64
        };
        let backwards = |index: u64| reverse && index % 2 == 1;
        let at = if cycle <= 0.0 {
            0.0
        } else {
            let t = if done { cycle } else { time - index as f64 * cycle };
            if backwards(index) {
                cycle - t
            } else {
                t
            }
        };
        let mut actions: Finished = Vec::new();
        // like JavaFX, every cycle crossed is played to its end (its key frame actions run), also several in one pulse
        let mut passed = self.anim_ref(id).map_or(0, |a| a.cycle_index);
        while passed < index {
            let end = if backwards(passed) { 0.0 } else { cycle };
            self.apply_at(id, &kind, end, backwards(passed), &mut actions);
            self.forget_fired(id);
            passed += 1;
            if reverse {
                // turning round: what sits at the turning point has just run, it does not run again
                let start = if backwards(passed) { cycle } else { 0.0 };
                self.apply_at(id, &kind, start, backwards(passed), &mut Vec::new());
            }
        }
        if let Some(Some(a)) = self.anim.anims.get_mut(id.0) {
            a.cycle_index = index;
        }
        self.apply_at(id, &kind, at, backwards(index), &mut actions);
        if let Some(a) = self.anim_ref(id) {
            let (stops, as_of) = (a.stops.clone(), a.stops.get());
            for action in actions {
                let stops = stops.clone();
                finished.push(Rc::new(move |ui: &mut Ui| {
                    if stops.get() == as_of {
                        action(ui);
                    }
                }));
            }
        }
        if done {
            self.finish_tree(id, finished);
        }
    }

    fn forget_fired(&mut self, id: AnimationId) {
        if let Some(Some(a)) = self.anim.anims.get_mut(id.0) {
            a.fired.clear();
        }
        for c in self.children_of(id) {
            self.forget_fired(c);
        }
    }

    fn finish_tree(&mut self, id: AnimationId, finished: &mut Finished) {
        if self.anim_ref(id).is_none() {
            return;
        }
        let a = self.anim_mut(id);
        a.status = Status::Stopped;
        if let Some(f) = a.on_finished.clone() {
            finished.push(f);
        }
        for c in self.children_of(id) {
            self.finish_tree(c, finished);
        }
        self.anim_mut(id).reset();
    }

    fn apply_at(&mut self, id: AnimationId, kind: &Kind, t: f64, backwards: bool, finished: &mut Finished) {
        match kind {
            Kind::Pause => {}
            Kind::Timeline => self.apply_timeline(id, t, backwards, finished),
            Kind::Parallel(list) => {
                for c in list {
                    let Some(a) = self.anim_ref(*c) else { continue };
                    let (cycle, delay, ck) = (a.cycle_ms, a.delay_ms, a.kind.clone());
                    if t >= delay {
                        self.apply_at(*c, &ck, (t - delay).min(cycle), backwards, finished);
                    }
                }
            }
            Kind::Sequential(list) => {
                let mut at = 0.0;
                for c in list {
                    let Some(a) = self.anim_ref(*c) else { continue };
                    let (cycle, delay, ck) = (a.cycle_ms, a.delay_ms, a.kind.clone());
                    let start = at + delay;
                    if t >= start {
                        self.apply_at(*c, &ck, (t - start).min(cycle), backwards, finished);
                    }
                    at = start + cycle;
                }
            }
        }
    }

    fn apply_timeline(&mut self, id: AnimationId, t: f64, backwards: bool, finished: &mut Finished) {
        let frames = self.resolve(id);
        // per target: the points in time order
        let mut targets: Vec<(u64, Target, Vec<(f64, Value, Interpolator)>)> = Vec::new();
        for f in &frames {
            for v in &f.values {
                let key = target_key(&v.target);
                match targets.iter_mut().find(|x| x.0 == key) {
                    Some(x) => x.2.push((f.time_ms, v.end.clone(), v.interpolator.clone())),
                    None => targets.push((key, v.target.clone(), vec![(f.time_ms, v.end.clone(), v.interpolator.clone())])),
                }
            }
        }
        for (_, target, mut points) in targets {
            if !target.alive(self) {
                continue;
            }
            points.sort_by(|a, b| a.0.total_cmp(&b.0));
            let begin = self.begin_of(id, &target, &points[0].1);
            let (mut prev_t, mut prev_v) = (0.0, begin);
            let mut now = prev_v.clone();
            for (pt, pv, pi) in points {
                if t >= pt {
                    prev_t = pt;
                    prev_v = pv.clone();
                    now = pv;
                    continue;
                }
                let span = pt - prev_t;
                let f = if span <= 0.0 { 1.0 } else { (t - prev_t) / span };
                now = match (&prev_v, &pv) {
                    (Value::Number(a), Value::Number(b)) => Value::Number(pi.interpolate(*a, *b, f)),
                    (Value::Color(a), Value::Color(b)) => Value::Color(a.interpolate(*b, pi.curve(f))),
                    (_, b) => b.clone(),
                };
                break;
            }
            match now {
                Value::Number(v) => target.set(self, v),
                Value::Color(c) => target.set_color(self, c),
            }
        }
        // the actions passed on the way to `t`, in the order they were passed
        let mut order: Vec<usize> = (0..frames.len()).filter(|i| frames[*i].on_finished.is_some()).collect();
        order.sort_by(|a, b| frames[*a].time_ms.total_cmp(&frames[*b].time_ms));
        if backwards {
            order.reverse();
        }
        for index in order {
            let f = &frames[index];
            let reached = if backwards { t <= f.time_ms } else { t >= f.time_ms };
            let fired = self.anim_ref(id).is_some_and(|a| a.fired.contains(&index));
            if let Some(action) = f.on_finished.as_ref().filter(|_| reached && !fired) {
                self.anim_mut(id).fired.push(index);
                finished.push(action.clone());
            }
        }
    }
}

fn target_key(t: &Target) -> u64 {
    use std::hash::{Hash, Hasher};
    let mut h = std::collections::hash_map::DefaultHasher::new();
    match t {
        Target::Opacity(n) => (0, n).hash(&mut h),
        Target::TranslateX(n) => (1, n).hash(&mut h),
        Target::TranslateY(n) => (2, n).hash(&mut h),
        Target::ScaleX(n) => (3, n).hash(&mut h),
        Target::ScaleY(n) => (4, n).hash(&mut h),
        Target::Rotate(n) => (5, n).hash(&mut h),
        Target::LayoutX(n) => (6, n).hash(&mut h),
        Target::LayoutY(n) => (7, n).hash(&mut h),
        Target::PrefWidth(n) => (8, n).hash(&mut h),
        Target::PrefHeight(n) => (9, n).hash(&mut h),
        Target::MinHeight(n) => (10, n).hash(&mut h),
        Target::MaxHeight(n) => (11, n).hash(&mut h),
        Target::Double(f, _) => (12, Rc::as_ptr(f) as *const () as usize).hash(&mut h),
        Target::Color(f, _) => (13, Rc::as_ptr(f) as *const () as usize).hash(&mut h),
    }
    h.finish()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn run(ui: &mut Ui, ms: u32) {
        for _ in 0..ms / 16 {
            ui.pulse(Some(16.0));
        }
    }

    /// The loop sleeps until the next key frame action, not in 200 ms steps; anything that moves a value asks for frames,
    /// a gated timer for none while the gate is closed.
    #[test]
    fn the_loop_sleeps_until_something_is_due() {
        let mut ui = Ui::new();
        let ms = |ui: &Ui, gate: bool| ui.anim.wake_interval(gate, &|_| false).map(|d| d.as_millis());
        assert_eq!(ms(&ui, true), None);
        let tick = ui.timeline(vec![KeyFrame::new(6000.0, vec![]).with_action(|_| {})]);
        ui.set_cycle_count(tick, INDEFINITE);
        ui.play(tick);
        assert_eq!(ms(&ui, true), Some(6000));
        ui.pulse(Some(2500.0));
        assert_eq!(ms(&ui, true), Some(3500));
        let pause = ui.pause_transition(25_000.0);
        ui.play(pause);
        assert_eq!(ms(&ui, true), Some(3500));
        let node = ui.region();
        let fade = ui.fade(1000.0, node, None, Some(0.5));
        ui.play(fade);
        assert_eq!(ms(&ui, true), Some(16));
        ui.stop_animation(fade);
        let timer = ui.animation_timer(|_, _| {});
        ui.set_timer_gated(timer);
        ui.start_timer(timer);
        assert_eq!(ms(&ui, true), Some(16), "open gate: every frame");
        assert_eq!(ms(&ui, false), Some(3500), "closed gate: the timer does not count");
    }

    /// The windowed launcher panicked here on the first page change: `UiMotion`'s play-once frees the parts of a
    /// parallel transition and then the transition itself. The real entrances run with motion on.
    #[test]
    fn disposing_the_parts_before_the_whole() {
        let mut ui = Ui::new();
        let children: Vec<_> = (0..3).map(|_| ui.region()).collect();
        let list = ui.vbox(0.0, &children);
        let root = ui.stack(&[list]);
        ui.offscreen(root, 200.0, 200.0);
        crate::ui_motion::enter_from(&mut ui, list, 1);
        crate::ui_motion::stagger_children(&mut ui, list, 8);
        crate::ui_motion::enter(&mut ui, root);
        run(&mut ui, 2000);
        assert_eq!(ui.opacity(list), 1.0);
        assert!(children.iter().all(|c| ui.opacity(*c) == 1.0));
    }

    /// A start value is on the node as soon as the animation is played, also while it waits for its delay; a delayed
    /// one leaves alone what another animation is still moving.
    #[test]
    fn from_values_show_before_the_first_pulse() {
        let mut ui = Ui::new();
        let node = ui.region();
        let slide = ui.translate(100.0, node, (Some(40.0), None), (Some(0.0), None));
        ui.set_delay(slide, 200.0);
        ui.play(slide);
        assert_eq!(ui.translate_x(node), 40.0);
        let fade_in = ui.fade(100.0, node, Some(0.0), Some(1.0));
        let fade_out = ui.fade(100.0, node, Some(1.0), Some(0.0));
        ui.set_delay(fade_out, 500.0);
        ui.play(fade_in);
        ui.play(fade_out);
        assert_eq!(ui.opacity(node), 0.0);
        run(&mut ui, 1000);
        assert_eq!(ui.translate_x(node), 0.0);
        assert_eq!(ui.opacity(node), 0.0);
    }

    /// What JavaFX 21 does, measured with `gate/app/TimelineProbe.java`: actions run once per cycle (also at the ends),
    /// every cycle crossed by a single late pulse runs them, and a turning point of `autoReverse` runs once.
    #[test]
    fn actions_of_repeating_timelines() {
        use std::cell::RefCell;
        use std::rc::Rc;
        let mut ui = Ui::new();
        let log: Rc<RefCell<Vec<String>>> = Default::default();
        let mut make = |ui: &mut Ui, name: &'static str, cycles: i32, reverse: bool, at: &[u32]| {
            let mut frames: Vec<KeyFrame> = at
                .iter()
                .map(|ms| {
                    let (log, ms) = (log.clone(), *ms);
                    KeyFrame::new(ms as f64, vec![]).with_action(move |_| log.borrow_mut().push(format!("{name} {ms}")))
                })
                .collect();
            if !at.contains(&1000) {
                frames.push(KeyFrame::new(1000.0, vec![]));
            }
            let t = ui.timeline(frames);
            ui.set_cycle_count(t, cycles);
            ui.set_auto_reverse(t, reverse);
            let log = log.clone();
            ui.set_on_finished(t, move |_| log.borrow_mut().push(format!("{name} finished")));
            ui.play(t);
        };
        make(&mut ui, "finite", 3, false, &[0, 500, 1000]);
        make(&mut ui, "auto", 4, true, &[0, 300, 1000]);
        make(&mut ui, "loop", INDEFINITE, false, &[0, 500, 1000]);
        make(&mut ui, "end", INDEFINITE, false, &[1000]);
        make(&mut ui, "autoloop", INDEFINITE, true, &[0, 300, 1000]);
        let seen = |name: &str| -> Vec<String> {
            let prefix = format!("{name} ");
            log.borrow().iter().filter_map(|l| l.strip_prefix(&prefix).map(str::to_string)).collect()
        };
        let take = |ui: &mut Ui, ms: f64| {
            ui.pulse(Some(ms));
        };
        let words = |s: &str| s.split(' ').filter(|w| !w.is_empty()).map(str::to_string).collect::<Vec<_>>();
        let check = |expect: &[(&str, &str)]| {
            for (name, list) in expect {
                assert_eq!(seen(name), words(list), "{name}");
            }
            log.borrow_mut().clear();
        };
        take(&mut ui, 0.0);
        check(&[("finite", "0"), ("auto", "0"), ("loop", "0"), ("end", ""), ("autoloop", "0")]);
        take(&mut ui, 300.0);
        take(&mut ui, 200.0);
        check(&[("finite", "500"), ("auto", "300"), ("loop", "500"), ("end", ""), ("autoloop", "300")]);
        take(&mut ui, 500.0);
        check(&[("finite", "1000 0"), ("auto", "1000"), ("loop", "1000 0"), ("end", "1000"), ("autoloop", "1000")]);
        take(&mut ui, 200.0);
        check(&[("finite", ""), ("auto", ""), ("loop", ""), ("end", ""), ("autoloop", "")]);
        // one late pulse over three and a half cycles
        take(&mut ui, 3500.0);
        check(&[
            ("finite", "500 1000 0 500 1000 finished"),
            ("auto", "300 0 300 1000 300 0 finished"),
            ("loop", "500 1000 0 500 1000 0 500 1000 0 500"),
            ("end", "1000 1000 1000"),
            ("autoloop", "300 0 300 1000 300 0 300"),
        ]);
    }

    /// A repeating timeline stopped by its own action runs no further actions, also within one late pulse.
    #[test]
    fn stop_inside_an_action() {
        use std::cell::Cell;
        use std::rc::Rc;
        let mut ui = Ui::new();
        let runs = Rc::new(Cell::new(0));
        let me: Rc<Cell<Option<AnimationId>>> = Default::default();
        let (r, m) = (runs.clone(), me.clone());
        let t = ui.timeline(vec![KeyFrame::new(100.0, vec![]).with_action(move |ui| {
            r.set(r.get() + 1);
            if let Some(t) = m.get() {
                ui.stop_animation(t);
            }
        })]);
        me.set(Some(t));
        ui.set_cycle_count(t, INDEFINITE);
        ui.play(t);
        ui.pulse(Some(450.0));
        ui.pulse(Some(450.0));
        assert_eq!(runs.get(), 1);
    }

    /// A parent that is still running when one of its children is disposed finishes without it.
    #[test]
    fn disposing_a_child_of_a_running_parent() {
        let mut ui = Ui::new();
        let node = ui.region();
        let a = ui.fade(100.0, node, Some(0.0), Some(1.0));
        let b = ui.translate(200.0, node, (None, None), (Some(10.0), None));
        let all = ui.parallel(vec![a, b]);
        ui.play(all);
        run(&mut ui, 32);
        ui.dispose_animation(a);
        run(&mut ui, 400);
        assert_eq!(ui.animation_status(all), Status::Stopped);
        ui.dispose_animation(all);
    }
}
