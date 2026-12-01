//! Port of `ui/RidgelineView`: the night sky with blocky ridgelines behind the advent calendar. The winter picture
//! (`ui/ChristmasScene`) is not part of the engine: give it with [`RidgelineView::set_winter_scene`].

use std::cell::RefCell;
use std::rc::Rc;

use crate::anim::{AnimationId, Interpolator, KeyFrame, KeyValue, Status, Target, INDEFINITE};
use crate::color::Rgba;
use crate::geom::Insets;
use crate::image::Image;
use crate::node::{Custom, Geometry, NodeId};
use crate::ui::{Ui, WindowProp};
use crate::value::{Paint, Stop};

/// `java.util.SplittableRandom` with a seed, for the same stars and ridges.
pub struct SplittableRandom {
    seed: u64,
}

impl SplittableRandom {
    pub fn new(seed: i64) -> SplittableRandom {
        SplittableRandom { seed: seed as u64 }
    }
    fn next_seed(&mut self) -> u64 {
        self.seed = self.seed.wrapping_add(0x9e37_79b9_7f4a_7c15);
        self.seed
    }
    pub fn next_long(&mut self) -> u64 {
        let mut z = self.next_seed();
        z = (z ^ (z >> 30)).wrapping_mul(0xbf58_476d_1ce4_e5b9);
        z = (z ^ (z >> 27)).wrapping_mul(0x94d0_49bb_1331_11eb);
        z ^ (z >> 31)
    }
    pub fn next_int(&mut self) -> i32 {
        let mut z = self.next_seed();
        z = (z ^ (z >> 33)).wrapping_mul(0x62a9_d9ed_7997_05f5);
        (((z ^ (z >> 28)).wrapping_mul(0xcb24_d0a5_c88c_35b3)) >> 32) as u32 as i32
    }
    pub fn next_double(&mut self) -> f64 {
        (self.next_long() >> 11) as f64 * (1.0 / (1u64 << 53) as f64)
    }
    /// `nextInt(bound)` (`RandomSupport.boundedNextInt`).
    pub fn next_below(&mut self, bound: i32) -> i32 {
        let m = bound - 1;
        let mut r = self.next_int();
        if bound & m == 0 {
            r & m
        } else {
            let mut u = ((r as u32) >> 1) as i32;
            loop {
                r = u % bound;
                if u.wrapping_add(m).wrapping_sub(r) >= 0 {
                    return r;
                }
                u = ((self.next_int() as u32) >> 1) as i32;
            }
        }
    }
}

/// The winter picture: its root, its animation, the player's centre (fraction of the width) and ground line.
pub struct Winter {
    pub node: NodeId,
    pub animations: Vec<AnimationId>,
    pub player_x: f64,
    pub ground_y: f64,
}

type WinterBuilder = Rc<dyn Fn(&mut Ui, f64, f64) -> Winter>;

struct State {
    node: NodeId,
    stage: NodeId,
    animations: Vec<AnimationId>,
    rebuild_later: Option<AnimationId>,
    accent: Rgba,
    background: Rgba,
    player: Option<NodeId>,
    built: (f64, f64),
    running: bool,
    suspended: bool,
    winter: bool,
    winter_builder: Option<WinterBuilder>,
    watching: bool,
}

thread_local! {
    static ANIMATED: std::cell::Cell<bool> = const { std::cell::Cell::new(true) };
}

#[derive(Clone)]
pub struct RidgelineView(Rc<RefCell<State>>);

struct View(RidgelineView);

impl Custom for View {
    fn layout_children(&self, ui: &mut Ui, id: NodeId) {
        let (w, h) = (ui.width(id), ui.height(id));
        if let Some(clip) = ui.clip(id) {
            ui.set_shape_size(clip, w, h);
        }
        if w < 10.0 || h < 10.0 {
            return;
        }
        let view = self.0.clone();
        let (built, later) = {
            let s = view.0.borrow();
            (s.built, s.rebuild_later)
        };
        if built.0 == 0.0 {
            ui.run_later(move |ui| view.rebuild(ui));
        } else if (w - built.0).abs() > 1.0 || (h - built.1).abs() > 1.0 {
            if let Some(a) = later {
                ui.play_from_start(a);
            }
        }
    }
}

fn mix(a: Rgba, b: Rgba, t: f64) -> Rgba {
    Rgba { r: a.r + (b.r - a.r) * t, g: a.g + (b.g - a.g) * t, b: a.b + (b.b - a.b) * t, a: 1.0 }
}

fn vertical(stops: &[(f64, Rgba)]) -> Paint {
    Paint::Linear {
        from: (0.0, 0.0),
        to: (0.0, 1.0),
        proportional: true,
        reflect: false,
        repeat: false,
        stops: stops.iter().map(|s| Stop { offset: s.0, color: s.1 }).collect(),
    }
}

fn faded(c: Rgba, factor: f64) -> Rgba {
    c.with_alpha(c.a * factor)
}

fn rect(ui: &mut Ui, x: f64, y: f64, w: f64, h: f64, fill: Paint) -> NodeId {
    let r = ui.shape(Geometry::Rect { x, y, width: w, height: h, arc_width: 0.0, arc_height: 0.0 });
    ui.set_shape_fill(r, Some(fill));
    r
}

impl RidgelineView {
    pub fn new(ui: &mut Ui) -> RidgelineView {
        let stage = ui.pane(&[]);
        let view = RidgelineView(Rc::new(RefCell::new(State {
            node: NodeId::NONE,
            stage,
            animations: Vec::new(),
            rebuild_later: None,
            accent: Rgba::web("#D7262D"),
            background: Rgba::web("#0C0A0A"),
            player: None,
            built: (0.0, 0.0),
            running: false,
            suspended: false,
            winter: false,
            winter_builder: None,
            watching: false,
        })));
        let node = ui.custom("RidgelineView", View(view.clone()), &[stage]);
        ui.add_class(node, "ridgeline");
        ui.set_min_size(node, 0.0, 0.0);
        let clip = ui.rectangle(0.0, 0.0);
        ui.set_clip(node, Some(clip));
        ui.set_mouse_transparent(node, true);
        view.0.borrow_mut().node = node;
        let later = ui.pause_transition(120.0);
        let v = view.clone();
        ui.set_on_finished(later, move |ui| v.rebuild(ui));
        view.0.borrow_mut().rebuild_later = Some(later);
        let v = view.clone();
        crate::render_gate::on_active(move |ui, _| v.sync_running(ui));
        view
    }

    pub fn node(&self) -> NodeId {
        self.0.borrow().node
    }

    pub fn set_animated_default(animated: bool) {
        ANIMATED.set(animated);
    }

    pub fn set_animated(&self, ui: &mut Ui, animated: bool) {
        ANIMATED.set(animated);
        self.sync_running(ui);
    }

    /// Paused while something covers the view.
    pub fn set_suspended(&self, ui: &mut Ui, suspended: bool) {
        self.0.borrow_mut().suspended = suspended;
        self.sync_running(ui);
    }

    fn invalidate(&self, ui: &mut Ui) {
        let node = {
            let mut s = self.0.borrow_mut();
            s.built = (0.0, 0.0);
            s.node
        };
        ui.request_layout(node);
    }

    pub fn set_theme(&self, ui: &mut Ui, accent: Rgba, background: Rgba) {
        {
            let mut s = self.0.borrow_mut();
            s.accent = accent;
            s.background = background;
        }
        self.invalidate(ui);
    }

    pub fn set_winter(&self, ui: &mut Ui, winter: bool) {
        if std::mem::replace(&mut self.0.borrow_mut().winter, winter) != winter {
            self.invalidate(ui);
        }
    }

    pub fn winter(&self) -> bool {
        self.0.borrow().winter
    }

    pub fn set_winter_scene(&self, builder: impl Fn(&mut Ui, f64, f64) -> Winter + 'static) {
        self.0.borrow_mut().winter_builder = Some(Rc::new(builder));
    }

    pub fn set_player(&self, ui: &mut Ui, player: Option<NodeId>) {
        self.0.borrow_mut().player = player;
        self.invalidate(ui);
    }

    fn should_run(&self, ui: &Ui) -> bool {
        let (node, suspended) = {
            let s = self.0.borrow();
            (s.node, s.suspended)
        };
        if suspended || !ANIMATED.get() || !crate::render_gate::active() {
            return false;
        }
        ui.window_of(node).is_some_and(|w| !ui.window_iconified(w))
    }

    fn sync_running(&self, ui: &mut Ui) {
        let node = self.node();
        if let Some(win) = ui.window_of(node) {
            if !std::mem::replace(&mut self.0.borrow_mut().watching, true) {
                let v = self.clone();
                ui.window_listen(win, WindowProp::Iconified, move |ui| v.sync_running(ui));
            }
        }
        let run = self.should_run(ui);
        if std::mem::replace(&mut self.0.borrow_mut().running, run) == run {
            return;
        }
        let animations = self.0.borrow().animations.clone();
        for a in animations {
            if run {
                ui.play(a);
            } else if ui.animation_status(a) == Status::Running {
                ui.pause(a);
            }
        }
    }

    fn rebuild(&self, ui: &mut Ui) {
        let (node, stage) = {
            let s = self.0.borrow();
            (s.node, s.stage)
        };
        if !ui.exists(node) {
            return;
        }
        let (w, h) = (ui.width(node), ui.height(node));
        if w < 10.0 || h < 10.0 {
            return;
        }
        let (old, player, winter, builder) = {
            let mut s = self.0.borrow_mut();
            s.built = (w, h);
            s.running = false;
            (std::mem::take(&mut s.animations), s.player, s.winter, s.winter_builder.clone())
        };
        for a in old {
            crate::render_gate::ungate(a);
            ui.dispose_animation(a);
        }
        // the player is kept; everything else is made again
        if let Some(p) = player {
            if let Some(parent) = ui.parent(p) {
                ui.remove(parent, p);
            }
        }
        ui.rebuild(stage, &[]);
        ui.resize(stage, w, h);
        let mut animations = Vec::new();
        if winter {
            if let Some(build) = builder {
                let scene = build(ui, w, h);
                ui.add(stage, scene.node);
                animations.extend(scene.animations);
                if let Some(player) = player {
                    let (pw, ph) = (ui.pref_width(player, -1.0), ui.pref_height(player, -1.0));
                    let hat = santa_hat(ui, pw);
                    let standing = ui.group(&[player, hat]);
                    ui.set_layout_x(player, 0.0);
                    ui.set_layout_y(player, 0.0);
                    ui.set_layout_x(standing, crate::geom::jround(w * scene.player_x - pw / 2.0));
                    ui.set_layout_y(standing, crate::geom::jround(scene.ground_y - ph));
                    ui.add(stage, standing);
                    animations.push(bob(ui, standing));
                }
            }
        } else {
            self.build_night(ui, w, h, &mut animations);
        }
        for a in &animations {
            crate::render_gate::decorative(*a);
        }
        self.0.borrow_mut().animations = animations;
        self.sync_running(ui);
    }

    fn build_night(&self, ui: &mut Ui, w: f64, h: f64, animations: &mut Vec<AnimationId>) {
        let (stage, accent, background, player) = {
            let s = self.0.borrow();
            (s.stage, s.accent, s.background, s.player)
        };
        let sky = rect(
            ui,
            0.0,
            0.0,
            w,
            h,
            vertical(&[
                (0.0, mix(background, Rgba::BLACK, 0.15)),
                (0.36, mix(background, accent, 0.03)),
                (0.58, mix(background, accent, 0.26)),
                (0.76, mix(background, accent, 0.07)),
                (1.0, mix(background, Rgba::BLACK, 0.1)),
            ]),
        );
        ui.add(stage, sky);
        let mut random = SplittableRandom::new(3);
        for _ in 0..40 {
            let size = if random.next_double() < 0.25 { 2.0 } else { 1.0 };
            let x = crate::geom::jround(random.next_double() * w);
            let y = crate::geom::jround(random.next_double() * h * 0.46);
            let star = rect(ui, x, y, size, size, Rgba::web("#F4E6E2").into());
            let base = 0.2 + random.next_double() * 0.45;
            ui.set_opacity(star, base);
            ui.add(stage, star);
            if random.next_double() < 0.45 {
                let twinkle = ui.fade((2.5 + random.next_double() * 4.0) * 1000.0, star, Some(0.12), Some(0.8));
                ui.set_auto_reverse(twinkle, true);
                ui.set_cycle_count(twinkle, INDEFINITE);
                ui.set_delay(twinkle, random.next_double() * 6.0 * 1000.0);
                animations.push(twinkle);
            }
        }
        let moon = moon(ui, w, h, accent, animations);
        ui.add(stage, moon);
        let meteor = meteor(ui, w, h, animations);
        ui.add(stage, meteor);
        let clouds = clouds(ui, w, h, animations);
        ui.add(stage, clouds);
        // (base, amplitude, block, seed, colour mix, seconds per width)
        let layers = [(0.527, 0.114, 4.0, 7, 0.36, 260.0), (0.618, 0.10, 6.0, 19, 0.21, 180.0), (0.723, 0.077, 9.0, 31, 0.11, 120.0)];
        for (base, amp, block, seed, tone, seconds) in layers {
            let shape = ridge(ui, w, h, base * h, amp * h, block, seed, 2, None, mix(background, accent, tone));
            let drifting = ui.group(&[shape]);
            ui.add(stage, drifting);
            animations.push(drift(ui, drifting, w, seconds));
        }
        let mist = ui.region();
        ui.resize_relocate(mist, 0.0, h * 0.57, w, h * 0.25);
        let band = vertical(&[(0.0, Rgba::TRANSPARENT), (0.5, faded(mix(background, accent, 0.4), 0.28)), (1.0, Rgba::TRANSPARENT)]);
        ui.set_background(mist, vec![(band, 0.0, Insets::EMPTY)]);
        // as in Java, the managed region is then sized by the Pane to its (empty) preferred size
        ui.add(stage, mist);
        let breathe = ui.fade(16_000.0, mist, Some(0.45), Some(0.9));
        ui.set_auto_reverse(breathe, true);
        ui.set_cycle_count(breathe, INDEFINITE);
        animations.push(breathe);
        let flat_y = crate::geom::jround(h * 0.79 / 12.0) * 12.0;
        let front = ridge(ui, w, h, h * 0.864, h * 0.055, 12.0, 44, 1, Some([0.66, 0.80, flat_y]), mix(background, Rgba::BLACK, 0.12));
        ui.set_stroke(front, Some(faded(mix(background, accent, 0.42), 0.75).into()));
        ui.set_stroke_width(front, 1.0);
        ui.set_stroke_type(front, crate::style::StrokeType::Inside);
        ui.add(stage, front);
        if let Some(player) = player {
            let (pw, ph) = (ui.pref_width(player, -1.0), ui.pref_height(player, -1.0));
            ui.relocate(player, crate::geom::jround(w * 0.735 - pw / 2.0), flat_y - ph);
            ui.add(stage, player);
            animations.push(bob(ui, player));
        }
        let grain = rect(ui, 0.0, 0.0, w, h, Paint::Pattern { image: grain_tile(), x: 0.0, y: 0.0, width: 128.0, height: 128.0 });
        ui.set_opacity(grain, 0.05);
        ui.add(stage, grain);
    }
}

fn bob(ui: &mut Ui, node: NodeId) -> AnimationId {
    let bob = ui.translate(1700.0, node, (None, Some(0.0)), (None, Some(-1.5)));
    ui.set_auto_reverse(bob, true);
    ui.set_cycle_count(bob, INDEFINITE);
    ui.set_interpolator(bob, Interpolator::EaseBoth);
    bob
}

fn santa_hat(ui: &mut Ui, player_width: f64) -> NodeId {
    const ART: [&str; 9] = [
        "..........WW",
        "........RRWW",
        "......RRRR..",
        ".....RRRRr..",
        "....RRRRRr..",
        "...RRRRRRRr.",
        "..RRRRRRRRr.",
        ".WWWWWWWWWW.",
        ".wWWWwWWWwW.",
    ];
    let unit = (crate::geom::jround(player_width / 16.0) as usize).max(1);
    let cols = ART[0].len();
    let (w, h) = (cols * unit, ART.len() * unit);
    let mut pixels = vec![0u32; w * h];
    for (y, row) in ART.iter().enumerate() {
        for (x, c) in row.chars().enumerate() {
            let argb = match c {
                'R' => 0xFFC8202E,
                'r' => 0xFF8E1622,
                'W' => 0xFFF4F6FF,
                'w' => 0xFFC9D2EA,
                _ => 0,
            };
            for dy in 0..unit {
                for dx in 0..unit {
                    pixels[(y * unit + dy) * w + x * unit + dx] = argb;
                }
            }
        }
    }
    let view = ui.image_view(Image::from_argb(w, h, &pixels));
    ui.set_smooth(view, false);
    ui.set_layout_x(view, 2.0 * unit as f64);
    ui.set_layout_y(view, -((ART.len() - 2) as f64) * unit as f64);
    view
}

#[allow(clippy::too_many_arguments)]
fn ridge(ui: &mut Ui, w: f64, h: f64, base: f64, amp: f64, block: f64, seed: i64, reps: usize, flat: Option<[f64; 3]>, fill: Rgba) -> NodeId {
    let mut r = SplittableRandom::new(seed);
    let a = r.next_double() * 6.28;
    let b = r.next_double() * 6.28;
    let c = r.next_double() * 6.28;
    let t2 = std::f64::consts::PI * 2.0;
    let mut steps = Vec::new();
    let mut x = 0.0;
    while x < w {
        let step = (block * (1 + r.next_below(3)) as f64).min(w - x);
        let t = x / w;
        let mut y = base - amp * (0.55 * (t2 * t + a).sin() + 0.3 * (t2 * 3.0 * t + b).sin() + 0.15 * (t2 * 8.0 * t + c).sin());
        if let Some(f) = flat {
            if t >= f[0] && t <= f[1] {
                y = f[2];
            }
        }
        steps.push((x, step, crate::geom::jround(y / block) * block));
        x += step;
    }
    let mut points = vec![-2.0, h + 2.0];
    for k in 0..reps {
        for s in &steps {
            let sx = s.0 + k as f64 * w;
            points.extend([sx, s.2, sx + s.1, s.2]);
        }
    }
    points.extend([w * reps as f64 + 2.0, h + 2.0]);
    let polygon = ui.shape(Geometry::Polygon { points });
    ui.set_shape_fill(polygon, Some(fill.into()));
    polygon
}

fn drift(ui: &mut Ui, node: NodeId, w: f64, seconds: f64) -> AnimationId {
    let a = ui.translate(seconds * (w / 792.0).max(0.6) * 1000.0, node, (Some(0.0), None), (Some(-w), None));
    ui.set_interpolator(a, Interpolator::Linear);
    ui.set_cycle_count(a, INDEFINITE);
    a
}

fn moon(ui: &mut Ui, w: f64, h: f64, accent: Rgba, animations: &mut Vec<AnimationId>) -> NodeId {
    let x = crate::geom::jround(w * 0.81);
    let y = crate::geom::jround(h * 0.12);
    let glow = ui.shape(Geometry::Circle { cx: 12.0, cy: 12.0, radius: 72.0 });
    let halo = Paint::Radial {
        focus_angle: 0.0,
        focus_distance: 0.0,
        center: (0.5, 0.5),
        radius: 0.5,
        proportional_center: true,
        proportional_radius: true,
        stops: vec![Stop { offset: 0.0, color: faded(mix(accent, Rgba::WHITE, 0.3), 0.16) }, Stop { offset: 1.0, color: Rgba::TRANSPARENT }],
    };
    ui.set_shape_fill(glow, Some(halo));
    let disc = rect(ui, 0.0, 0.0, 24.0, 24.0, Rgba::web("#E8D9D2").into());
    ui.set_opacity(disc, 0.88);
    let crater1 = rect(ui, 5.0, 6.0, 5.0, 5.0, Rgba::web("#CDB8AF").into());
    let crater2 = rect(ui, 14.0, 13.0, 4.0, 4.0, Rgba::web("#CDB8AF").into());
    let moon = ui.group(&[glow, disc, crater1, crater2]);
    ui.set_layout_x(moon, x);
    ui.set_layout_y(moon, y);
    let pulse = ui.fade(9000.0, glow, Some(0.55), Some(1.0));
    ui.set_auto_reverse(pulse, true);
    ui.set_cycle_count(pulse, INDEFINITE);
    animations.push(pulse);
    let wander = ui.translate(120_000.0, moon, (None, None), (Some(-140.0), Some(22.0)));
    ui.set_auto_reverse(wander, true);
    ui.set_cycle_count(wander, INDEFINITE);
    ui.set_interpolator(wander, Interpolator::EaseBoth);
    animations.push(wander);
    moon
}

fn meteor(ui: &mut Ui, w: f64, h: f64, animations: &mut Vec<AnimationId>) -> NodeId {
    let streak = ui.line(0.0, 0.0, 70.0, 0.0);
    let light = Paint::Linear {
        from: (0.0, 0.0),
        to: (1.0, 0.0),
        proportional: true,
        reflect: false,
        repeat: false,
        stops: vec![Stop { offset: 0.0, color: Rgba::TRANSPARENT }, Stop { offset: 1.0, color: Rgba::web_a("#FFECE6", 0.85) }],
    };
    ui.set_stroke(streak, Some(light));
    ui.set_rotate(streak, -24.0);
    ui.set_layout_x(streak, w * 0.66);
    ui.set_layout_y(streak, h * 0.09);
    ui.set_opacity(streak, 0.0);
    let at = |t: f64, v: Vec<KeyValue>| KeyFrame::new(t * 1000.0, v);
    let still = || vec![KeyValue::new(Target::Opacity(streak), 0.0), KeyValue::new(Target::TranslateX(streak), 0.0), KeyValue::new(Target::TranslateY(streak), 0.0)];
    let fly = ui.timeline(vec![
        at(0.0, still()),
        at(21.6, still()),
        at(21.9, vec![KeyValue::new(Target::Opacity(streak), 1.0)]),
        at(
            23.0,
            vec![
                KeyValue::new(Target::Opacity(streak), 0.0),
                KeyValue::eased(Target::TranslateX(streak), -180.0, Interpolator::EaseOut),
                KeyValue::eased(Target::TranslateY(streak), 80.0, Interpolator::EaseOut),
            ],
        ),
    ]);
    ui.set_cycle_count(fly, INDEFINITE);
    animations.push(fly);
    streak
}

fn clouds(ui: &mut Ui, w: f64, h: f64, animations: &mut Vec<AnimationId>) -> NodeId {
    let group = ui.group(&[]);
    let mut r = SplittableRandom::new(11);
    for _ in 0..((w / 115.0) as i32).max(5) {
        let cx = crate::geom::jround(r.next_double() * (w - 80.0) / 8.0) * 8.0;
        let cy = crate::geom::jround((h * 0.18 + r.next_double() * h * 0.16) / 8.0) * 8.0;
        let n = (2 + r.next_below(3)) as f64;
        let fill = Rgba::web_a("#FFD6CE", 0.035 + r.next_double() * 0.03);
        for k in 0..2 {
            let body = rect(ui, cx + k as f64 * w, cy, 48.0 + n * 16.0, 8.0, fill.into());
            let top = rect(ui, cx + k as f64 * w + 16.0, cy - 8.0, 16.0 + n * 8.0, 8.0, fill.into());
            ui.add(group, body);
            ui.add(group, top);
        }
    }
    animations.push(drift(ui, group, w, 420.0));
    group
}

fn grain_tile() -> Image {
    thread_local! {
        static TILE: Image = {
            let mut r = SplittableRandom::new(5);
            let pixels: Vec<u32> = (0..128 * 128)
                .map(|_| {
                    let v = r.next_below(256) as u32;
                    0xFF00_0000 | v << 16 | v << 8 | v
                })
                .collect();
            Image::from_argb(128, 128, &pixels).expect("grain tile")
        };
    }
    TILE.with(Image::clone)
}
