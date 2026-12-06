//! `ui/AdventCalendar`: the Advent calendar over the launcher - 24 pixel-art doors on the animated snowy village. Today's
//! door swings open, a 3D present drops in, shakes and bursts open, and what is inside rises out of the light. The
//! server decides which door is today and what is behind it (`/v1/advent`).

use crate::app::app;
use crate::screens::store::{art, tiles};
use crate::widgets;
use serde_json::Value;
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_core::data::{auras, kill_fx, pets, shields, store_items, wear, wings};
use velo_ui::christmas_scene;
use velo_ui::image::Image;
use velo_ui::present3d::Present3D;
use velo_ui::prelude::*;
use velo_ui::ridgeline_view::RidgelineView;
use velo_ui::ui_motion;
use velo_ui::value::{Paint, Stop};

const PIXEL: &str = "-fx-font-family: 'Monocraft';";
const DISPLAY: &str = "-fx-font-family: 'Archivo SemiExpanded ExtraBold', 'Archivo SemiExpanded', 'Geist';";
const DOOR_COLORS: [u32; 6] = [0xFF9C1F2A, 0xFF1F5A3D, 0xFF213066, 0xFF7E2A5A, 0xFF8A6420, 0xFF1F4F5E];

/// What the calendar may ask of the launcher.
#[derive(Clone)]
pub struct Host {
    /// Opens the Locker (after a cosmetic came out of a door).
    pub open_locker: Rc<dyn Fn(&mut Ui)>,
    /// The wallet / Velo+ changed - refresh what shows them.
    pub rewards_changed: Rc<dyn Fn(&mut Ui)>,
}

struct View {
    layers: NodeId,
    host: Host,
    root: NodeId,
    card: NodeId,
    grid: NodeId,
    subtitle: NodeId,
    calendar: RefCell<Value>,
    running: RefCell<Vec<AnimationId>>,
    busy: Cell<bool>,
    on_closed: RefCell<Option<Box<dyn FnOnce(&mut Ui)>>>,
    /// Screenshot tour hooks: today's door and the present's click.
    tour_door: RefCell<Option<Rc<dyn Fn(&mut Ui)>>>,
    tour_gift: RefCell<Option<Rc<dyn Fn(&mut Ui)>>>,
}

thread_local! {
    static LAST: RefCell<Option<Rc<View>>> = const { RefCell::new(None) };
}

fn bool_of(o: &Value, key: &str) -> bool {
    o.get(key).and_then(Value::as_bool).unwrap_or(false)
}

fn str_of(o: &Value, key: &str) -> String {
    match o.get(key) {
        Some(Value::String(s)) => s.clone(),
        Some(Value::Null) | None => String::new(),
        Some(other) => other.to_string(),
    }
}

fn int_of(o: &Value, key: &str) -> i64 {
    o.get(key).and_then(Value::as_f64).map_or(0, |v| v as i64)
}

/// Whether the calendar wants to show itself on its own: running and today's door still closed.
pub fn wants_attention(calendar: &Value) -> bool {
    bool_of(calendar, "running") && !bool_of(calendar, "openedToday")
}

/// Shows the calendar over the launcher; `on_closed` runs once it is gone.
pub fn show(ui: &mut Ui, calendar: Value, host: Host, on_closed: Option<Box<dyn FnOnce(&mut Ui)>>) {
    let layers = app().shell().layers;
    let root = ui.stack(&[]);
    let card = ui.stack(&[]);
    let grid = ui.grid();
    let subtitle = ui.label("");
    let view = Rc::new(View {
        layers,
        host,
        root,
        card,
        grid,
        subtitle,
        calendar: RefCell::new(calendar),
        running: RefCell::default(),
        busy: Cell::new(false),
        on_closed: RefCell::new(on_closed),
        tour_door: RefCell::default(),
        tour_gift: RefCell::default(),
    });
    LAST.with(|l| *l.borrow_mut() = Some(view.clone()));
    build(ui, &view);
}

/// The screenshot tour's hooks.
pub fn tour_open_today(ui: &mut Ui) {
    let hook = LAST.with(|l| l.borrow().as_ref().and_then(|v| v.tour_door.borrow().clone()));
    if let Some(hook) = hook {
        hook(ui);
    }
}

pub fn tour_click_gift(ui: &mut Ui) {
    let hook = LAST.with(|l| l.borrow().as_ref().and_then(|v| v.tour_gift.borrow().clone()));
    if let Some(hook) = hook {
        hook(ui);
    }
}

// ------------------------------------------------------------------ the window

fn build(ui: &mut Ui, v: &Rc<View>) {
    let cal = v.calendar.borrow().clone();
    let scrim = ui.region();
    ui.set_style(scrim, "-fx-background-color: rgba(3,5,14,0.8);");
    {
        let v = v.clone();
        ui.on_mouse_clicked(scrim, move |ui, _| {
            if !v.busy.get() {
                close(ui, &v);
            }
        });
    }
    ui.set_max_size(v.card, 860.0, 590.0);
    ui.set_pref_size(v.card, 860.0, 590.0);
    ui.set_min_size(v.card, 0.0, 0.0);
    widgets::round_clip(ui, v.card, 860.0, 590.0, 26.0);
    ui.listen(v.card, Prop::Width, move |ui, c| {
        let (w, h) = (ui.width(c), ui.height(c));
        if let Some(clip) = ui.clip(c) {
            ui.set_shape_size(clip, w, h);
        }
    });
    ui.listen(v.card, Prop::Height, move |ui, c| {
        let (w, h) = (ui.width(c), ui.height(c));
        if let Some(clip) = ui.clip(c) {
            ui.set_shape_size(clip, w, h);
        }
    });
    ui.set_style(v.card, "-fx-background-color: #070B1E; -fx-border-color: rgba(255,214,120,0.28); -fx-border-width: 1; -fx-border-radius: 13;");

    let backdrop = RidgelineView::new(ui);
    backdrop.set_winter_scene(christmas_scene::winter);
    backdrop.set_winter(ui, true);
    let shade = ui.region();
    ui.set_mouse_transparent(shade, true);
    ui.set_style(shade, "-fx-background-color: linear-gradient(to bottom, rgba(5,8,22,0.55) 0%, rgba(5,8,22,0.78) 30%, rgba(5,8,22,0.62) 72%, rgba(5,8,22,0.25) 100%);");

    let year = if cal.get("year").is_some() { int_of(&cal, "year") } else { 2026 };
    let over = ui.label(&format!("DECEMBER {year}{}", if bool_of(&cal, "preview") { "  \u{b7}  OWNER PREVIEW" } else { "" }));
    ui.set_style(over, &format!("{PIXEL}-fx-font-size: 12px; -fx-text-fill: #FFD27A;"));
    let title = ui.label("Advent Calendar");
    ui.set_style(title, &format!("{DISPLAY}-fx-font-size: 34px; -fx-text-fill: #FFFFFF; -fx-font-weight: 800;"));
    ui.set_effect(title, Some(Effect::Shadow(Shadow { inner: false, color: Rgba::rgba(0, 0, 0, 0.6), radius: 0.0, spread: 0.0, dx: 3.0, dy: 3.0 })));
    ui.set_style(v.subtitle, "-fx-font-size: 14px; -fx-text-fill: #C9D3F2;");
    update_subtitle(ui, v);
    let head = ui.vbox(4.0, &[over, title, v.subtitle]);

    let close_button = ui.button("");
    let glyph = icons::icon_width(ui, "close", 15.0, Rgba::web("#F4EFEE"), 2.2);
    ui.set_graphic(close_button, Some(glyph));
    ui.add_classes(close_button, &["icon-button", "update-close"]);
    {
        let v = v.clone();
        ui.on_action(close_button, move |ui, _| {
            if !v.busy.get() {
                close(ui, &v);
            }
        });
    }
    let push = ui.region();
    ui.set_hgrow(push, Priority::Always);
    let top = ui.hbox(0.0, &[head, push, close_button]);
    ui.set_alignment(top, Pos::TopLeft);

    ui.set_hgap(v.grid, 12.0);
    ui.set_vgap(v.grid, 14.0);
    ui.set_alignment(v.grid, Pos::Center);
    fill_grid(ui, v, true);

    let foot = ui.label(if bool_of(&cal, "preview") {
        "Test calendar - nothing is granted. Doors close again with Reset."
    } else {
        "One door a day until Christmas Eve. Open every door for a bonus behind the last one."
    });
    ui.set_style(foot, "-fx-font-size: 12px; -fx-text-fill: #8E9AC4;");
    let footer = ui.hbox(10.0, &[foot]);
    ui.set_alignment(footer, Pos::CenterLeft);
    if bool_of(&cal, "preview") {
        let foot_push = ui.region();
        ui.set_hgrow(foot_push, Priority::Always);
        let reset = widgets::button(ui, "Reset test doors", &["ghost-button"]);
        let v = v.clone();
        ui.on_action(reset, move |ui, _| {
            let store = app().net.store.clone();
            let v = v.clone();
            widgets::background(
                ui,
                move || store.reset_advent().ok(),
                move |ui, fresh| {
                    if let Some(fresh) = fresh.filter(|_| ui.exists(v.grid)) {
                        *v.calendar.borrow_mut() = fresh;
                        update_subtitle(ui, &v);
                        fill_grid(ui, &v, false);
                    }
                },
            );
        });
        ui.add_all(footer, &[foot_push, reset]);
    }

    let content = ui.vbox(22.0, &[top, v.grid, footer]);
    ui.set_padding(content, (28.0, 32.0, 24.0, 34.0));
    ui.set_vgrow(v.grid, Priority::Always);
    ui.add_all(v.card, &[backdrop.node(), shade, content]);

    // smaller windows scale the whole calendar down instead of cutting doors off
    let fit = {
        let (layers, card) = (v.layers, v.card);
        move |ui: &mut Ui| {
            let s = ((ui.width(layers) - 40.0) / 860.0).min((ui.height(layers) - 40.0) / 590.0).min(1.0);
            ui.set_scale(card, s.max(0.5));
        }
    };
    let f = fit.clone();
    ui.listen(v.layers, Prop::Width, move |ui, _| f(ui));
    let f = fit.clone();
    ui.listen(v.layers, Prop::Height, move |ui, _| f(ui));
    fit(ui);

    ui.add_all(v.root, &[scrim, v.card]);
    {
        let v = v.clone();
        ui.on_key_pressed(v.root, move |ui, e| {
            if e.key == KeyCode::Escape && !v.busy.get() {
                close(ui, &v);
            }
        });
    }
    ui.add(v.layers, v.root);
    ui.request_focus(v.root);

    ui.set_opacity(scrim, 0.0);
    let scrim_in = ui.fade(260.0, scrim, None, Some(1.0));
    ui.set_opacity(v.card, 0.0);
    ui.set_translate_y(v.card, -26.0);
    let card_fade = ui.fade(360.0, v.card, None, Some(1.0));
    let card_drop = ui.translate(520.0, v.card, (None, None), (None, Some(0.0)));
    ui.set_interpolator(card_drop, ui_motion::back_out_soft());
    let all = ui.parallel(vec![scrim_in, card_fade, card_drop]);
    ui.play(all);
}

fn update_subtitle(ui: &mut Ui, v: &View) {
    let cal = v.calendar.borrow();
    let today = int_of(&cal, "today");
    let opened = bool_of(&cal, "openedToday");
    let days = 24 - today;
    let text = if opened {
        if days > 0 {
            format!("Door {today} is open. The next one waits for you tomorrow.")
        } else {
            "Merry Christmas!".to_string()
        }
    } else {
        format!(
            "Door {today} is ready. {}",
            if days == 0 { "It's Christmas Eve!".to_string() } else { format!("{days}{} until Christmas Eve.", if days == 1 { " day" } else { " days" }) }
        )
    };
    ui.set_text(v.subtitle, &text);
}

/// `java.util.Collections.shuffle(list, new Random(24))`.
fn shuffle<T>(list: &mut [T], seed: i64) {
    let mut random = res_random(seed);
    for i in (1..list.len()).rev() {
        let j = random.next_below((i + 1) as i32) as usize;
        list.swap(i, j);
    }
}

/// `java.util.Random` (48-bit LCG).
struct JavaRandom(i64);

fn res_random(seed: i64) -> JavaRandom {
    JavaRandom((seed ^ 0x5DEECE66D) & ((1 << 48) - 1))
}

impl JavaRandom {
    fn next(&mut self, bits: u32) -> i32 {
        self.0 = (self.0.wrapping_mul(0x5DEECE66D).wrapping_add(0xB)) & ((1 << 48) - 1);
        (self.0 >> (48 - bits)) as i32
    }

    fn next_below(&mut self, bound: i32) -> i32 {
        if bound & -bound == bound {
            return ((i64::from(bound) * i64::from(self.next(31))) >> 31) as i32;
        }
        loop {
            let bits = self.next(31);
            let val = bits % bound;
            if bits - val + (bound - 1) >= 0 {
                return val;
            }
        }
    }
}

fn fill_grid(ui: &mut Ui, v: &Rc<View>, animate: bool) {
    for old in ui.children(v.grid) {
        ui.dispose(old);
    }
    let cal = v.calendar.borrow().clone();
    let mut order: Vec<Value> = cal.get("days").and_then(Value::as_array).cloned().unwrap_or_default();
    // doors in a shuffled order, like a real calendar (the same every year: seeded)
    shuffle(&mut order, 24);
    for (i, day) in order.iter().enumerate() {
        let door = door(ui, v, day);
        ui.grid_add(v.grid, door, i % 8, i / 8, 1, 1);
        if animate {
            ui.set_opacity(door, 0.0);
            ui.set_translate_y(door, -18.0);
            let fade = ui.fade(260.0, door, None, Some(1.0));
            let drop = ui.translate(420.0, door, (None, None), (None, Some(0.0)));
            ui.set_interpolator(drop, Interpolator::Curve(Rc::new(|t| {
                let u = t - 1.0;
                1.0 + u * u * (2.70158 * u + 1.70158)
            })));
            let both = ui.parallel(vec![fade, drop]);
            ui.set_delay(both, 180.0 + i as f64 * 28.0);
            ui.play(both);
        }
    }
}

// ------------------------------------------------------------------ doors

const DW: f64 = 84.0;
const DH: f64 = 96.0;

fn door(ui: &mut Ui, v: &Rc<View>, day: &Value) -> NodeId {
    let number = int_of(day, "day");
    let state = if day.get("state").is_some() { str_of(day, "state") } else { "locked".to_string() };
    let holder = ui.stack(&[]);
    widgets::fixed(ui, holder, DW, DH);

    // behind the door: a dark little room, with the reward once it's open
    let inside = ui.stack(&[]);
    ui.set_style(inside, "-fx-background-color: linear-gradient(to bottom, #04060F, #0E1430); -fx-border-color: #2A3260; -fx-border-width: 2;");
    if state == "opened" {
        if let Some(reward) = day.get("reward").filter(|r| r.is_object()) {
            let art = reward_art(ui, reward, 46.0);
            let name = ui.label(&short_name(reward));
            ui.set_style(name, &format!("{PIXEL}-fx-font-size: 9px; -fx-text-fill: #E9EDFF;"));
            ui.set_max_width(name, DW - 10.0);
            let boxed = ui.vbox(4.0, &[art, name]);
            ui.set_alignment(boxed, Pos::Center);
            // clear of the swung-open door
            ui.set_padding(boxed, (0.0, 0.0, 0.0, 10.0));
            ui.add(inside, boxed);
            widgets::tooltip(ui, holder, &format!("Door {number}: {}", str_of(reward, "name")));
        }
    }
    let front = door_front(ui, v, number, &state);
    ui.add_all(holder, &[inside, front]);
    match state.as_str() {
        "opened" => {
            swing(ui, front, 1.0);
            ui.set_mouse_transparent(front, true);
        }
        "today" => {
            ui.set_cursor(holder, Cursor::Hand);
            ui.on_mouse_entered(holder, move |ui, _| lift(ui, holder, true));
            ui.on_mouse_exited(holder, move |ui, _| lift(ui, holder, false));
            let already = bool_of(&v.calendar.borrow(), "openedToday");
            let open: Rc<dyn Fn(&mut Ui)> = {
                let v = v.clone();
                Rc::new(move |ui| open_today(ui, &v, holder, front))
            };
            *v.tour_door.borrow_mut() = Some(open.clone());
            if !already {
                ui.on_mouse_clicked(holder, move |ui, _| open(ui));
            }
        }
        "missed" => widgets::tooltip(ui, holder, &format!("Door {number} stayed closed")),
        _ => widgets::tooltip(ui, holder, &format!("Opens on December {number}")),
    }
    holder
}

fn hex(argb: u32) -> String {
    format!("#{:06X}", argb & 0xFF_FFFF)
}

/// `ChristmasScene.mix(a, b, t)` for opaque colours.
fn mix(a: u32, b: u32, t: f64) -> u32 {
    let channel = |shift: u32| {
        let (x, y) = (f64::from((a >> shift) & 0xFF), f64::from((b >> shift) & 0xFF));
        ((x + (y - x) * t) as u32 & 0xFF) << shift
    };
    0xFF00_0000 | channel(16) | channel(8) | channel(0)
}

fn door_front(ui: &mut Ui, v: &Rc<View>, number: i64, state: &str) -> NodeId {
    let today = state == "today";
    let missed = state == "missed";
    let base = DOOR_COLORS[((number * 7) as usize) % DOOR_COLORS.len()];
    let front = ui.pane(&[]);
    widgets::fixed(ui, front, DW, DH);
    let (fill, dark, light) = (hex(base), hex(mix(0xFF00_0000, base, 0.62)), hex(mix(base, 0xFFFF_FFFF, 0.18)));
    let style = format!("-fx-background-color: {dark}, {fill}, linear-gradient(to bottom, {light}, {fill});-fx-background-insets: 0, 3, 7;");
    ui.set_style(front, &style);

    // snow lying on the door's top edge, a little uneven
    let snow = pixel_art(
        ui,
        &["WWWWWWWWWWWWWWWWWWWWWWWWWWWW", "WWWWWWWWWWWWWWWWWWWWWWWWWWWW", "wWWWW.WWWWWWw.WWWWWW.wWWWWWw", ".wWw...wWWw....wWw....wWWw..", "..w.....ww......w......ww..."],
        3,
    );
    ui.add(front, snow);

    let num = ui.label(&number.to_string());
    let colour = if missed { "#8E93A8" } else if today { "#FFE6A0" } else { "#FFFFFF" };
    ui.set_style(num, &format!("{PIXEL}-fx-font-size: 30px; -fx-font-weight: bold; -fx-text-fill: {colour};"));
    ui.set_effect(num, Some(Effect::Shadow(Shadow { inner: false, color: Rgba::rgba(0, 0, 0, 0.55), radius: 0.0, spread: 0.0, dx: 3.0, dy: 3.0 })));
    ui.set_min_width(num, DW);
    ui.set_alignment(num, Pos::Center);
    ui.relocate(num, 0.0, 28.0);
    ui.add(front, num);

    // a tiny ornament under the number and a brass knob
    let ornaments: [&[&str]; 4] = [
        &["..y..", ".yYy.", "yYYYy", ".yYy.", "..y.."],
        &[".g.g.", "ggggg", ".grg.", "..r.."],
        &["..b..", ".bWb.", "bWbWb", ".bWb.", "..b.."],
        &[".rr.", "rWWr", "rrrr", ".rr."],
    ];
    let ornament = pixel_art(ui, ornaments[(number as usize) % ornaments.len()], 3);
    let ow = ornament_width(ornaments[(number as usize) % ornaments.len()], 3);
    ui.relocate(ornament, ((DW - ow) / 2.0).round(), 70.0);
    ui.add(front, ornament);
    let knob = ui.rectangle(4.0, 4.0);
    ui.set_shape_fill(knob, Some(Rgba::web("#E8C060").into()));
    ui.relocate(knob, DW - 14.0, DH / 2.0 + 2.0);
    ui.add(front, knob);

    let opened_today = bool_of(&v.calendar.borrow(), "openedToday");
    if today && !opened_today {
        ui.set_style(front, &format!("{style}-fx-border-color: #FFD24A; -fx-border-width: 3;"));
        // a sheen that sweeps across the door now and then (no pulsing)
        let sheen = ui.rectangle(26.0, DH);
        ui.set_shape_fill(
            sheen,
            Some(Paint::Linear {
                from: (0.0, 0.0),
                to: (1.0, 0.0),
                proportional: true,
                reflect: false,
                repeat: false,
                stops: vec![
                    Stop { offset: 0.0, color: Rgba::TRANSPARENT },
                    Stop { offset: 0.5, color: Rgba::rgba(255, 245, 210, 0.35) },
                    Stop { offset: 1.0, color: Rgba::TRANSPARENT },
                ],
            }),
        );
        ui.relocate(sheen, -40.0, 0.0);
        ui.set_rotate(sheen, 14.0);
        ui.set_mouse_transparent(sheen, true);
        let sheen_clip = ui.rectangle(DW, DH);
        ui.set_clip(front, Some(sheen_clip));
        ui.add(front, sheen);
        let sweep = ui.timeline(vec![
            KeyFrame::new(0.0, vec![KeyValue::new(Target::TranslateX(sheen), 0.0)]),
            KeyFrame::new(900.0, vec![KeyValue::eased(Target::TranslateX(sheen), DW + 60.0, Interpolator::EaseBoth)]),
            KeyFrame::new(2700.0, vec![]),
        ]);
        ui.set_cycle_count(sweep, INDEFINITE);
        ui.play(sweep);
        v.running.borrow_mut().push(sweep);
        let open = ui.label("OPEN");
        ui.set_style(open, &format!("{PIXEL}-fx-font-size: 9px; -fx-text-fill: #FFE6A0;"));
        ui.set_min_width(open, DW);
        ui.set_alignment(open, Pos::Center);
        ui.relocate(open, 0.0, 17.0);
        ui.add(front, open);
    } else if missed {
        ui.set_opacity(front, 0.5);
        let gone = ui.label("MISSED");
        ui.set_style(gone, &format!("{PIXEL}-fx-font-size: 9px; -fx-text-fill: #C9CEE0;"));
        ui.set_min_width(gone, DW);
        ui.set_alignment(gone, Pos::Center);
        ui.relocate(gone, 0.0, 17.0);
        ui.add(front, gone);
    } else if !today {
        ui.set_opacity(front, 0.92);
    }
    front
}

fn lift(ui: &mut Ui, door: NodeId, up: bool) {
    let scale = ui.scale_transition(160.0, door, (None, None), (Some(if up { 1.06 } else { 1.0 }), Some(if up { 1.06 } else { 1.0 })));
    ui.play(scale);
}

/// Swings `front` open around its left edge: 0 = closed, 1 = open (a real perspective, not a squash).
fn swing(ui: &mut Ui, front: NodeId, amount: f64) {
    if amount <= 0.0 {
        return ui.set_effect(front, None);
    }
    let angle = (amount * 83.0).to_radians();
    let grow = angle.sin() * DW * 0.2;
    let quad = [0.0, 0.0, DW * angle.cos(), -grow, DW * angle.cos(), DH + grow, 0.0, DH];
    let dim = Effect::ColorAdjust { hue: 0.0, saturation: 0.0, brightness: -0.45 * amount, contrast: 0.0 };
    ui.set_effect(front, Some(Effect::Perspective { quad, input: Some(Box::new(dim)) }));
}

/// A `DoubleProperty` kept in a cell: the timeline writes it, `apply` shows it.
fn property(cell: Rc<Cell<f64>>, apply: impl Fn(&mut Ui, f64) + 'static) -> Target {
    let c = cell.clone();
    Target::Double(
        Rc::new(move |ui, v| {
            cell.set(v);
            apply(ui, v);
        }),
        Rc::new(move |_| c.get()),
    )
}

fn open_today(ui: &mut Ui, v: &Rc<View>, holder: NodeId, front: NodeId) {
    if v.busy.get() {
        return;
    }
    v.busy.set(true);
    ui.clear_on_mouse_clicked(holder);
    velo_ui::ui_sounds::tab();
    // the claim runs while the door swings
    let claim: Rc<RefCell<Option<Result<Value, String>>>> = Rc::default();
    let waiting: Rc<RefCell<Option<Box<dyn FnOnce(&mut Ui, Result<Value, String>)>>>> = Rc::default();
    {
        let store = app().net.store.clone();
        let (claim, waiting) = (claim.clone(), waiting.clone());
        widgets::background(
            ui,
            move || store.open_advent().map_err(|e| e.message),
            move |ui, result| match waiting.borrow_mut().take() {
                Some(done) => done(ui, result),
                None => *claim.borrow_mut() = Some(result),
            },
        );
    }
    let open = Rc::new(Cell::new(0.0));
    let target = property(open.clone(), move |ui, a| swing(ui, front, a));
    let swing_open = ui.timeline(vec![KeyFrame::new(620.0, vec![KeyValue::eased(target, 1.0, Interpolator::EaseOut)])]);
    let v2 = v.clone();
    ui.set_on_finished(swing_open, move |ui| {
        let v = v2.clone();
        let open2 = open.clone();
        let handle = move |ui: &mut Ui, result: Result<Value, String>| {
            match result {
                Ok(done) if done.get("reward").is_some() => {
                    *v.calendar.borrow_mut() = done.clone();
                    (v.host.rewards_changed)(ui);
                    reveal(ui, &v, &done["reward"]);
                }
                other => {
                    v.busy.set(false);
                    let back = property(open2.clone(), move |ui, a| swing(ui, front, a));
                    let t = ui.timeline(vec![KeyFrame::new(380.0, vec![KeyValue::eased(back, 0.0, Interpolator::EaseIn)])]);
                    ui.play(t);
                    let v3 = v.clone();
                    ui.on_mouse_clicked(holder, move |ui, _| open_today(ui, &v3, holder, front));
                    let message = match other {
                        Err(m) if !m.is_empty() => m,
                        _ => "Couldn't open the door".to_string(),
                    };
                    ui.set_text(v.subtitle, &message);
                }
            }
        };
        match claim.borrow_mut().take() {
            Some(result) => handle(ui, result),
            None => *waiting.borrow_mut() = Some(Box::new(handle)),
        }
    });
    ui.play(swing_open);
}

// ------------------------------------------------------------------ the present

fn reward_color(reward: &Value) -> Rgba {
    if let Some(accent) = reward.get("accent").and_then(Value::as_str) {
        return Rgba::web(accent);
    }
    match str_of(reward, "type").as_str() {
        "coins" => Rgba::web("#FFC83A"),
        "plus" => Rgba::web("#FF5A5F"),
        _ => Rgba::web("#7AB8FF"),
    }
}

/// `Color.deriveColor(0, saturation, brightness, opacity)`.
fn derive(c: Rgba, saturation: f64, brightness: f64, opacity: f64) -> Rgba {
    let (h, s, b) = crate::screens::velo_color_picker::to_hsb(c);
    Rgba::hsb(h, (s * saturation).clamp(0.0, 1.0), (b * brightness).clamp(0.0, 1.0), (f64::from(c.a) * opacity).clamp(0.0, 1.0))
}

fn web(c: Rgba) -> String {
    let [r, g, b, _] = c.bytes();
    format!("#{r:02X}{g:02X}{b:02X}")
}

fn reveal(ui: &mut Ui, v: &Rc<View>, reward: &Value) {
    let glow = reward_color(reward);
    let stage = ui.stack(&[]);
    ui.set_style(stage, "-fx-background-color: rgba(4,6,16,0.9);");
    ui.set_opacity(stage, 0.0);
    ui.add(v.card, stage);
    let fade_in = ui.fade(260.0, stage, None, Some(1.0));
    ui.play(fade_in);

    let spotlight = ui.region();
    ui.set_mouse_transparent(spotlight, true);
    ui.set_style(
        spotlight,
        &format!(
            "-fx-background-color: radial-gradient(center 50% 46%, radius 50%, rgba({},{},{},0.42) 0%, rgba({},{},{},0.12) 45%, transparent 100%);",
            (derive(glow, 1.0, 1.0, 1.0).r * 255.0).round(),
            (derive(glow, 1.0, 1.0, 1.0).g * 255.0).round(),
            (derive(glow, 1.0, 1.0, 1.0).b * 255.0).round(),
            (derive(glow, 1.0, 0.6, 1.0).r * 255.0).round(),
            (derive(glow, 1.0, 0.6, 1.0).g * 255.0).round(),
            (derive(glow, 1.0, 0.6, 1.0).b * 255.0).round()
        ),
    );
    ui.set_opacity(spotlight, 0.35);

    let rays = rays(ui, glow);
    ui.set_opacity(rays, 0.0);
    let spin = ui.rotate_transition(28_000.0, rays, None, None, Some(360.0));
    ui.set_interpolator(spin, Interpolator::Linear);
    ui.set_cycle_count(spin, INDEFINITE);
    ui.play(spin);
    v.running.borrow_mut().push(spin);
    let rays_holder = ui.stack(&[rays]);
    ui.set_mouse_transparent(rays_holder, true);
    ui.set_translate_y(rays_holder, -26.0);

    let particles = ui.pane(&[]);
    ui.set_mouse_transparent(particles, true);
    let flash = ui.circle(12.0);
    ui.set_shape_fill(flash, Some(Rgba::WHITE.into()));
    ui.set_opacity(flash, 0.0);
    ui.set_mouse_transparent(flash, true);
    ui.set_translate_y(flash, -20.0);

    let hint = ui.label("CLICK THE PRESENT");
    ui.set_style(hint, &format!("{PIXEL}-fx-font-size: 12px; -fx-text-fill: #FFD27A;"));
    ui.set_opacity(hint, 0.0);
    ui.set_child_alignment(hint, Pos::BottomCenter);
    ui.set_margin(hint, (0.0, 0.0, 70.0, 0.0));

    let present = Present3D::new(ui);
    let gift = present.node();
    ui.set_cursor(gift, Cursor::Hand);
    ui.add_all(stage, &[spotlight, rays_holder, particles, gift, flash, hint]);
    let state = PresentState::new(&present);

    // drops in and lands
    {
        let p = present.clone();
        let st = state.clone();
        let v2 = v.clone();
        let fall = st.fall(ui, &p);
        ui.set_on_finished(fall, move |ui| {
            let idle = st.idle(ui, &p);
            ui.play(idle);
            v2.running.borrow_mut().push(idle);
            let show_hint = ui.fade(400.0, hint, None, Some(1.0));
            ui.play(show_hint);
        });
        ui.play(fall);
    }
    let opened = Rc::new(Cell::new(false));
    let open: Rc<dyn Fn(&mut Ui)> = {
        let (v, reward, present, state, opened) = (v.clone(), reward.clone(), present.clone(), state.clone(), opened.clone());
        Rc::new(move |ui| {
            if opened.replace(true) {
                return;
            }
            ui.set_visible(hint, false);
            let burst = state.burst(ui, &present);
            let (v, reward, present) = (v.clone(), reward.clone(), present.clone());
            ui.set_on_finished(burst, move |ui| {
                // the flash, the rays and confetti - then the reward rises out of the light
                ui.set_opacity(flash, 1.0);
                let grow = ui.scale_transition(520.0, flash, (None, None), (Some(42.0), Some(42.0)));
                let fade_flash = ui.fade(620.0, flash, None, Some(0.0));
                let both = ui.parallel(vec![grow, fade_flash]);
                ui.play(both);
                let rays_in = ui.fade(700.0, rays, None, Some(1.0));
                ui.play(rays_in);
                let light_up = ui.fade(700.0, spotlight, None, Some(1.0));
                ui.play(light_up);
                confetti(ui, particles, ui.width(stage) / 2.0, ui.height(stage) / 2.0 - 20.0);
                ui.remove(stage, gift);
                let _ = &present;
                ui.dispose(gift);
                let panel = reward_panel(ui, &v, &reward, stage);
                ui.add(stage, panel);
                ui.set_opacity(panel, 0.0);
                ui.set_translate_y(panel, 40.0);
                ui.set_scale(panel, 0.86);
                let fade = ui.fade(420.0, panel, None, Some(1.0));
                let rise = ui.translate(620.0, panel, (None, None), (None, Some(0.0)));
                ui.set_interpolator(rise, ui_motion::back_out_soft());
                let pop = ui.scale_transition(620.0, panel, (None, None), (Some(1.0), Some(1.0)));
                ui.set_interpolator(pop, ui_motion::back_out());
                let up = ui.parallel(vec![fade, rise, pop]);
                ui.set_delay(up, 140.0);
                ui.play(up);
            });
            ui.play(burst);
        })
    };
    {
        let open = open.clone();
        ui.on_mouse_clicked(gift, move |ui, _| open(ui));
    }
    *v.tour_gift.borrow_mut() = Some(open.clone());
    // nobody clicks? It opens on its own after a while
    widgets::later(ui, 7000.0, move |ui| open(ui));
}

/// The present's animation state: what the timelines write and the scene shows.
#[derive(Clone)]
struct PresentState {
    gift_y: Rc<Cell<f64>>,
    scale: Rc<Cell<(f64, f64, f64)>>,
    tilt: Rc<Cell<f64>>,
    lid: Rc<Cell<(f64, f64, f64)>>,
    spin: Rc<Cell<f64>>,
}

impl PresentState {
    fn new(_: &Present3D) -> PresentState {
        PresentState {
            gift_y: Rc::new(Cell::new(-5.0)),
            scale: Rc::new(Cell::new((1.0, 1.0, 1.0))),
            tilt: Rc::new(Cell::new(0.0)),
            lid: Rc::new(Cell::new((0.0, 0.0, 0.0))),
            spin: Rc::new(Cell::new(-28.0)),
        }
    }

    fn y(&self, p: &Present3D) -> Target {
        let p = p.clone();
        property(self.gift_y.clone(), move |ui, v| p.set_gift_y(ui, v))
    }

    fn axis(&self, p: &Present3D, which: usize) -> Target {
        let (p, scale) = (p.clone(), self.scale.clone());
        let c = scale.clone();
        Target::Double(
            Rc::new(move |ui, v| {
                let mut s = scale.get();
                match which {
                    0 => s.0 = v,
                    1 => s.1 = v,
                    _ => s.2 = v,
                }
                scale.set(s);
                p.set_gift_scale(ui, s.0, s.1, s.2);
            }),
            Rc::new(move |_| {
                let s = c.get();
                [s.0, s.1, s.2][which]
            }),
        )
    }

    fn tilt(&self, p: &Present3D) -> Target {
        let p = p.clone();
        property(self.tilt.clone(), move |ui, v| p.set_tilt(ui, v))
    }

    fn lid_part(&self, p: &Present3D, which: usize) -> Target {
        let (p, lid) = (p.clone(), self.lid.clone());
        let c = lid.clone();
        Target::Double(
            Rc::new(move |ui, v| {
                let mut l = lid.get();
                match which {
                    0 => l.0 = v,
                    1 => l.1 = v,
                    _ => l.2 = v,
                }
                lid.set(l);
                p.set_lid(ui, l.0, l.1, l.2);
            }),
            Rc::new(move |_| {
                let l = c.get();
                [l.0, l.1, l.2][which]
            }),
        )
    }

    fn spin(&self, p: &Present3D) -> Target {
        let p = p.clone();
        property(self.spin.clone(), move |ui, v| p.set_spin(ui, v))
    }

    /// The box falling in: a heavy drop, a squash on landing, a bounce back to size.
    fn fall(&self, ui: &mut Ui, p: &Present3D) -> AnimationId {
        p.set_gift_y(ui, -5.0);
        let back = ui_motion::back_out();
        ui.timeline(vec![
            KeyFrame::new(560.0, vec![KeyValue::eased(self.y(p), 0.0, Interpolator::Spline(0.55, 0.0, 0.9, 0.6)), KeyValue::new(self.axis(p, 1), 1.0)]),
            KeyFrame::new(
                660.0,
                vec![
                    KeyValue::eased(self.axis(p, 1), 0.82, Interpolator::EaseOut),
                    KeyValue::eased(self.axis(p, 0), 1.1, Interpolator::EaseOut),
                    KeyValue::eased(self.axis(p, 2), 1.1, Interpolator::EaseOut),
                ],
            ),
            KeyFrame::new(
                900.0,
                vec![KeyValue::eased(self.axis(p, 1), 1.0, back.clone()), KeyValue::eased(self.axis(p, 0), 1.0, back.clone()), KeyValue::eased(self.axis(p, 2), 1.0, back)],
            ),
        ])
    }

    fn idle(&self, ui: &mut Ui, p: &Present3D) -> AnimationId {
        let t = ui.timeline(vec![KeyFrame::new(9000.0, vec![KeyValue::new(self.spin(p), 332.0)])]);
        ui.set_cycle_count(t, INDEFINITE);
        t
    }

    /// Shakes, harder and faster, swelling a little - then the lid shoots up and tumbles away and the box sinks into the
    /// light; finishes a beat after the pop.
    fn burst(&self, ui: &mut Ui, p: &Present3D) -> AnimationId {
        let mut frames = Vec::new();
        let mut t = 0.0;
        for i in 0..9 {
            t += 120.0 - f64::from(i) * 9.0;
            let angle = (if i % 2 == 0 { 1.0 } else { -1.0 }) * (5.0 + f64::from(i) * 1.6);
            frames.push(KeyFrame::new(t, vec![KeyValue::eased(self.tilt(p), angle, Interpolator::EaseBoth)]));
        }
        t += 70.0;
        frames.push(KeyFrame::new(t, vec![KeyValue::new(self.tilt(p), 0.0)]));
        frames.push(KeyFrame::new(t, vec![KeyValue::new(self.axis(p, 0), 1.12), KeyValue::new(self.axis(p, 1), 1.12), KeyValue::new(self.axis(p, 2), 1.12)]));
        let shake = ui.timeline(frames);
        let pop = ui.timeline(vec![
            KeyFrame::new(
                460.0,
                vec![KeyValue::new(self.y(p), 0.2)],
            ),
            KeyFrame::new(
                520.0,
                vec![
                    KeyValue::eased(self.lid_part(p, 0), -4.6, Interpolator::Spline(0.1, 0.7, 0.3, 1.0)),
                    KeyValue::eased(self.lid_part(p, 2), -70.0, Interpolator::EaseOut),
                    KeyValue::eased(self.lid_part(p, 1), 1.4, Interpolator::EaseOut),
                ],
            ),
            KeyFrame::new(
                700.0,
                vec![
                    KeyValue::eased(self.y(p), 2.6, Interpolator::EaseIn),
                    KeyValue::eased(self.axis(p, 0), 0.2, Interpolator::EaseIn),
                    KeyValue::eased(self.axis(p, 1), 0.2, Interpolator::EaseIn),
                    KeyValue::eased(self.axis(p, 2), 0.2, Interpolator::EaseIn),
                ],
            ),
        ]);
        let beat = ui.pause_transition(180.0);
        let together = ui.parallel(vec![pop, beat]);
        ui.sequential(vec![shake, together])
    }
}

fn reward_panel(ui: &mut Ui, v: &Rc<View>, reward: &Value, stage: NodeId) -> NodeId {
    let kind = str_of(reward, "type");
    let amount = if reward.get("amount").is_some() { int_of(reward, "amount") } else { 1 };
    let day = int_of(reward, "day");
    let glow = reward_color(reward);

    let over = ui.label(&format!("DOOR {day}  \u{b7}  {}", kind_label(reward)).to_uppercase());
    ui.set_style(over, &format!("{PIXEL}-fx-font-size: 12px; -fx-text-fill: {};", web(derive(glow, 0.7, 1.4, 1.0))));
    let big = reward_art(ui, reward, 168.0);
    let plate = ui.stack(&[big]);
    widgets::fixed(ui, plate, 230.0, 210.0);
    let name = ui.label(&str_of(reward, "name"));
    ui.set_style(name, &format!("{DISPLAY}-fx-font-size: 32px; -fx-text-fill: white; -fx-font-weight: 800;"));
    let halo = derive(glow, 1.0, 1.0, 0.55);
    ui.set_effect(name, Some(Effect::Shadow(Shadow { inner: false, color: halo, radius: 22.0, spread: 0.2, dx: 0.0, dy: 0.0 })));
    let amount_text = match kind.as_str() {
        "coins" => format!("+{} COINS", tiles::format(amount)),
        "plus" => format!("+{amount}{} OF VELO+", if amount == 1 { " DAY" } else { " DAYS" }),
        _ => "\u{d7}1  \u{b7}  YOURS FOREVER".to_string(),
    };
    let amount_label = ui.label(&amount_text);
    ui.set_style(amount_label, &format!("{PIXEL}-fx-font-size: 15px; -fx-text-fill: #FFE6A0;"));
    let info = ui.vbox(8.0, &[over, plate, name, amount_label]);
    ui.set_alignment(info, Pos::Center);
    let note = |ui: &mut Ui, text: &str, style: &str| {
        let l = ui.label(text);
        ui.set_style(l, style);
        ui.add(info, l);
    };
    if reward.get("instead").is_some() {
        note(ui, &format!("You already own {} - so it's coins instead.", str_of(reward, "instead")), "-fx-font-size: 13px; -fx-text-fill: #AEB8DE;");
    }
    if bool_of(reward, "mystery") {
        note(ui, "Mystery door - everyone gets a different amount.", "-fx-font-size: 13px; -fx-text-fill: #AEB8DE;");
    }
    if let Some(bonus) = reward.get("bonus").filter(|b| b.is_object()) {
        note(ui, &format!("PERFECT CALENDAR!  +  {}", str_of(bonus, "name")), &format!("{PIXEL}-fx-font-size: 13px; -fx-text-fill: #7DFFB4;"));
    }
    let preview = bool_of(&v.calendar.borrow(), "preview");
    if preview {
        note(ui, "Owner preview - nothing was granted.", "-fx-font-size: 12px; -fx-text-fill: #8E9AC4;");
    }

    let done = widgets::button(ui, "Awesome!", &["primary-button", "button-lg"]);
    {
        let v = v.clone();
        ui.on_action(done, move |ui, _| {
            let out = ui.fade(240.0, stage, None, Some(0.0));
            let v = v.clone();
            ui.set_on_finished(out, move |ui| {
                if ui.exists(stage) {
                    ui.dispose(stage);
                }
                v.busy.set(false);
                update_subtitle(ui, &v);
                fill_grid(ui, &v, false);
            });
            ui.play(out);
        });
    }
    let buttons = ui.hbox(10.0, &[]);
    ui.set_alignment(buttons, Pos::Center);
    if kind == "item" && !preview {
        let locker = widgets::button(ui, "Open Locker", &["button-lg"]);
        let v = v.clone();
        ui.on_action(locker, move |ui, _| {
            v.busy.set(false);
            close(ui, &v);
            (v.host.open_locker)(ui);
        });
        ui.add(buttons, locker);
    }
    ui.add(buttons, done);
    let panel = ui.vbox(18.0, &[info, buttons]);
    ui.set_alignment(panel, Pos::Center);
    ui.set_max_size(panel, USE_PREF_SIZE, USE_PREF_SIZE);
    panel
}

/// Light rays fanning out from the centre (they turn slowly behind the reward).
fn rays(ui: &mut Ui, glow: Rgba) -> NodeId {
    let group = ui.group(&[]);
    let (count, length) = (16, 520.0);
    for i in 0..count {
        let a = f64::from(i) * std::f64::consts::PI * 2.0 / f64::from(count);
        let spread = std::f64::consts::PI / f64::from(count) * 0.55;
        let ray = ui.shape(Geometry::Polygon { points: vec![0.0, 0.0, (a - spread).cos() * length, (a - spread).sin() * length, (a + spread).cos() * length, (a + spread).sin() * length] });
        let start = derive(glow, 0.8, 1.3, 0.34);
        ui.set_shape_fill(
            ray,
            Some(Paint::Radial {
                focus_angle: 0.0,
                focus_distance: 0.0,
                center: (0.0, 0.0),
                radius: length,
                proportional_center: false,
                proportional_radius: false,
                stops: vec![Stop { offset: 0.0, color: start }, Stop { offset: 1.0, color: Rgba::TRANSPARENT }],
            }),
        );
        ui.add(group, ray);
    }
    group
}

/// Pixel confetti and sparkles bursting out of the present, falling with gravity.
fn confetti(ui: &mut Ui, layer: NodeId, cx: f64, cy: f64) {
    let colors = ["#FF4A4A", "#46F08A", "#FFD24A", "#55B8FF", "#FFFFFF", "#FF7AD9"];
    let mut seed = 0x9E37_79B9_7F4A_7C15u64 ^ (cx.to_bits());
    let mut next = move || {
        seed = seed.wrapping_add(0x9E37_79B9_7F4A_7C15);
        let mut z = seed;
        z = (z ^ (z >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
        z = (z ^ (z >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
        ((z ^ (z >> 31)) >> 11) as f64 / (1u64 << 53) as f64
    };
    let mut bits: Vec<(NodeId, [f64; 4])> = Vec::new();
    for _ in 0..90 {
        let size = if next() < 0.3 { 6.0 } else { 3.0 + (next() * 2.0).floor() };
        let bit = ui.rectangle(size, size);
        ui.set_shape_fill(bit, Some(Rgba::web(colors[(next() * 6.0) as usize % 6]).into()));
        ui.set_managed(bit, false);
        let angle = next() * std::f64::consts::PI * 2.0;
        let speed = 180.0 + next() * 420.0;
        bits.push((bit, [cx, cy, angle.cos() * speed, angle.sin() * speed - 160.0]));
        ui.add(layer, bit);
    }
    let state = Rc::new(RefCell::new((bits, 0u64, 0.0f64)));
    let timer: Rc<Cell<Option<TimerId>>> = Rc::default();
    let t = timer.clone();
    let id = ui.animation_timer(move |ui, now| {
        let mut st = state.borrow_mut();
        if st.1 == 0 {
            st.1 = now;
            st.2 = 0.0;
        }
        let age = (now - st.1) as f64 / 1e9;
        let dt = (age - st.2).clamp(0.0, 0.05);
        st.2 = age;
        for (bit, s) in st.0.iter_mut() {
            s[2] *= 0.985;
            s[3] = s[3] * 0.985 + 420.0 * dt;
            s[0] += s[2] * dt;
            s[1] += s[3] * dt;
            if ui.exists(*bit) {
                ui.relocate(*bit, (s[0] / 3.0).round() * 3.0, (s[1] / 3.0).round() * 3.0);
                ui.set_opacity(*bit, (1.0 - age / 2.6).max(0.0));
            }
        }
        if age > 2.7 {
            for (bit, _) in st.0.drain(..) {
                if ui.exists(bit) {
                    ui.dispose(bit);
                }
            }
            if let Some(id) = t.take() {
                ui.stop_timer(id);
            }
        }
    });
    timer.set(Some(id));
    ui.start_timer(id);
}

// ------------------------------------------------------------------ reward art

/// The reward's picture: the real cosmetic where the launcher knows it, a pixel coin pile, or the Velo+ crown.
pub fn reward_art(ui: &mut Ui, reward: &Value, size: f64) -> NodeId {
    let kind = str_of(reward, "type");
    if kind == "coins" {
        let unit = ((size / 16.0).round() as i32).max(2);
        return pixel_art(
            ui,
            &[
                ".....oooooo.....",
                "...ooYYYYYYoo...",
                "..oYYyyyyyyYYo..",
                ".oYyyYYYYYYyyYo.",
                ".oYyYYyyyyYYyYo.",
                "oYyYYy.oo.yYYyYo",
                "oYyYy..YY..yYyYo",
                "oYyYy..YY..yYyYo",
                "oYyYy..YY..yYyYo",
                "oYyYYy.YY.yYYyYo",
                ".oYyYYyyyyYYyYo.",
                ".oYyyYYYYYYyyYo.",
                "..oYYyyyyyyYYo..",
                "...ooYYYYYYoo...",
                ".....oooooo.....",
            ],
            unit,
        );
    }
    if kind == "plus" {
        let unit = ((size / 18.0).round() as i32).max(2);
        let crown = pixel_art(
            ui,
            &[
                "..y.....y.....y..",
                ".yYy...yYy...yYy.",
                ".yYYy.yYYYy.yYYy.",
                ".yYYYyYYYYYyYYYy.",
                ".yYYYYYYrYYYYYYy.",
                ".yYYYYYrRrYYYYYy.",
                ".yYYYYYYrYYYYYYy.",
                ".yyyyyyyyyyyyyyy.",
                ".oooooooooooooooo",
            ],
            unit,
        );
        let plus = ui.label("VELO+");
        ui.set_style(plus, &format!("{PIXEL}-fx-font-size: {}px; -fx-font-weight: bold; -fx-text-fill: #FFD24A;", ((size / 6.0).round()).max(9.0)));
        let boxed = ui.vbox(size / 14.0, &[crown, plus]);
        ui.set_alignment(boxed, Pos::Center);
        return boxed;
    }
    let env = app().env.clone();
    let id = str_of(reward, "id");
    let item_type = str_of(reward, "itemType");
    match item_type.as_str() {
        "cape" => {
            if let Some(item) = store_items::by_id(&env, &id) {
                return art::cape_art(ui, &item, None, size);
            }
        }
        "wings" => {
            if let Some(w) = wings::all(&env).iter().find(|w| w.item_id() == id) {
                return art::wings_art(ui, w, size);
            }
        }
        "aura" => {
            if let Some(a) = auras::all(&env).iter().find(|a| a.item_id() == id) {
                return art::aura_art(ui, a, size, size);
            }
        }
        "killfx" => {
            if let Some(k) = kill_fx::all(&env).iter().find(|k| k.item_id() == id) {
                return art::kill_fx_art(ui, k, size, size);
            }
        }
        "wear" => {
            if let Some(w) = wear::all(&env).iter().find(|w| w.item_id() == id) {
                return art::wear_art(ui, w, size);
            }
        }
        "pet" => {
            if let Some(p) = pets::store_pets(&env).iter().find(|p| p.item_id == id) {
                return art::PetSheet::new(ui, p, size, true).view;
            }
        }
        "shield" => {
            if let Some(s) = shields::all(&env).iter().find(|s| s.item_id() == id) {
                return art::shield_art(ui, s, size);
            }
        }
        _ => {}
    }
    let icon = match item_type.as_str() {
        "cape" => "cape",
        "wings" => "wings",
        "aura" => "aura",
        "killfx" => "skull",
        "wear" => "hat",
        "pet" => "heart",
        "shield" => "shield",
        _ => "gift",
    };
    icons::icon_width(ui, icon, size * 0.62, derive(reward_color(reward), 0.8, 1.4, 1.0), 1.6)
}

fn kind_label(reward: &Value) -> &'static str {
    match str_of(reward, "type").as_str() {
        "coins" => {
            if bool_of(reward, "mystery") {
                "Mystery coins"
            } else {
                "Coins"
            }
        }
        "plus" => "Velo+",
        _ => match str_of(reward, "itemType").as_str() {
            "cape" => "Cloak",
            "wings" => "Wings",
            "aura" => "Aura",
            "killfx" => "Kill effect",
            "wear" => "Bodywear",
            "pet" => "Pet",
            "shield" => "Shield",
            "emote" => "Emote",
            _ => "Cosmetic",
        },
    }
}

fn short_name(reward: &Value) -> String {
    match str_of(reward, "type").as_str() {
        "coins" => format!("+{}", int_of(reward, "amount")),
        "plus" => format!("{}D VELO+", int_of(reward, "amount")),
        _ => {
            let name = str_of(reward, "name");
            if name.chars().count() > 11 {
                format!("{}.", name.chars().take(10).collect::<String>())
            } else {
                name
            }
        }
    }
}

fn palette(c: char) -> Option<u32> {
    Some(match c {
        'W' => 0xFFF4F7FF,
        'w' => 0xFFC6D2F0,
        'y' => 0xFFE8A82A,
        'Y' => 0xFFFFD84A,
        'o' => 0xFF9A6418,
        'r' => 0xFFC8202E,
        'R' => 0xFFE0303E,
        'g' => 0xFF2F9A5A,
        'b' => 0xFF55B8FF,
        _ => return None,
    })
}

fn ornament_width(rows: &[&str], unit: i32) -> f64 {
    f64::from(rows.iter().map(|r| r.len()).max().unwrap_or(0) as i32 * unit)
}

/// A tiny sprite from text rows (palette letters, '.' = clear), each pixel `unit` screen pixels.
fn pixel_art(ui: &mut Ui, rows: &[&str], unit: i32) -> NodeId {
    let cols = rows.iter().map(|r| r.len()).max().unwrap_or(0);
    let (w, h) = (cols * unit as usize, rows.len() * unit as usize);
    let mut pixels = vec![0u32; w * h];
    for (r, row) in rows.iter().enumerate() {
        for (c, ch) in row.chars().enumerate() {
            if let Some(argb) = palette(ch) {
                for dy in 0..unit as usize {
                    for dx in 0..unit as usize {
                        pixels[(r * unit as usize + dy) * w + c * unit as usize + dx] = argb;
                    }
                }
            }
        }
    }
    let view = ui.image_view(Image::from_argb(w, h, &pixels));
    ui.set_smooth(view, false);
    view
}

// ------------------------------------------------------------------ helpers

fn close(ui: &mut Ui, v: &Rc<View>) {
    for animation in v.running.borrow_mut().drain(..) {
        ui.stop_animation(animation);
    }
    let out = ui.fade(220.0, v.root, None, Some(0.0));
    let v = v.clone();
    ui.set_on_finished(out, move |ui| {
        if ui.exists(v.root) {
            ui.dispose(v.root);
        }
        let done = v.on_closed.borrow_mut().take();
        if let Some(done) = done {
            done(ui);
        }
    });
    ui.play(out);
}

/// `Home`'s calendar button: shows the calendar when it runs, else says when it opens.
pub fn show_from_home(ui: &mut Ui, always: bool) {
    thread_local! {
        static OPEN: Cell<bool> = const { Cell::new(false) };
    }
    if OPEN.with(|o| o.replace(true)) {
        return;
    }
    let store = app().net.store.clone();
    widgets::background(
        ui,
        move || store.advent().ok(),
        move |ui, calendar| {
            let wanted = calendar.as_ref().is_some_and(|c| if always { bool_of(c, "running") } else { wants_attention(c) });
            let Some(calendar) = calendar.filter(|_| wanted) else {
                OPEN.with(|o| o.set(false));
                if always {
                    if let Some(home) = app().home() {
                        if ui.exists(home.hero) {
                            crate::shell::toasts::show(ui, home.hero, "clock", "#9AA3B8", "The Advent calendar opens on December 1");
                        }
                    }
                }
                return;
            };
            let host = Host {
                open_locker: Rc::new(|ui| app().navigate(ui, "locker")),
                rewards_changed: Rc::new(|ui| {
                    let _ = ui;
                    let (env, store) = (app().env.clone(), app().net.store.clone());
                    std::thread::spawn(move || {
                        let _ = store.wallet();
                        velo_core::data::store_items::restore_missing(&env);
                    });
                }),
            };
            show(ui, calendar, host, Some(Box::new(|_| OPEN.with(|o| o.set(false)))));
        },
    );
}

/// `LauncherApp.christmasHome`: December until the 26th (Berlin's date; dev builds always).
pub fn christmas_home() -> bool {
    use chrono::Datelike;
    if app().env.dev {
        return true;
    }
    let today = (chrono::Utc::now() + chrono::Duration::hours(1)).date_naive();
    today.month() == 12 && today.day() <= 26
}

thread_local! {
    static CHECKED_FOR: RefCell<String> = const { RefCell::new(String::new()) };
}

/// After every sign-in / account switch: the calendar opens on its own when today's door is still closed - once per
/// account and launcher start, and only when nothing else (onboarding, the update pop-up, a dialog) is on top.
pub fn maybe_show(ui: &mut Ui, attempt: u32) {
    let a = app();
    let Some(session) = a.session() else { return };
    if crate::app::FIRST_SESSION.load(std::sync::atomic::Ordering::Relaxed) {
        return;
    }
    if !christmas_home() || velo_system::flags::get("velo.launcherTour").is_some() || a.tour {
        return;
    }
    if session.uuid.is_empty() || CHECKED_FOR.with(|c| *c.borrow() == session.uuid) {
        return;
    }
    // something else is on top (splash, a dialog, the update pop-up, setup, a toast...): look again in a few seconds.
    // Java asks for "more than 1" layer, but the window always has two (backdrop + the launcher), so its calendar never
    // opened by itself; here it is "more than those two".
    if a.covered(ui) {
        if attempt < 40 {
            widgets::later(ui, 3000.0, move |ui| maybe_show(ui, attempt + 1));
        }
        return;
    }
    CHECKED_FOR.with(|c| *c.borrow_mut() = session.uuid.clone());
    show_from_home(ui, false);
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The door order is Java's `Collections.shuffle(list, new Random(24))` (printed by a JVM).
    #[test]
    fn doors_in_javas_order() {
        let mut days: Vec<i32> = (1..=24).collect();
        shuffle(&mut days, 24);
        assert_eq!(days, [8, 14, 10, 23, 4, 1, 2, 13, 12, 5, 6, 9, 18, 21, 17, 24, 7, 22, 3, 11, 16, 19, 15, 20]);
    }
}
