//! The arcade's controls (HUD buttons, pause menu, inventory and crafting, the trader's window, tooltips, the item on
//! the cursor), which `Arcade.java` builds from JavaFX nodes styled by launcher.css. Sizes, colours and text
//! baselines are the ones JavaFX computes for those nodes (see gate/world/LayoutDump.java).

use super::{Arcade, BLOCKS, SNAKE, WORLD};
use crate::backdrop::mix;
use crate::items::{self, Station};
use crate::shared::{MouseButton, MouseEvent, MouseKind};
use crate::skin_rig::SkinRig;
use crate::world_game::{WorldGame, SLOTS};
use std::rc::Rc;
use velo_canvas::skia_safe::{self as sk, utils::parse_path};
use velo_canvas::{Color, Font, GState, GraphicsContext, Image};

type SkCanvas = sk::Canvas;

#[derive(Debug, Clone, Copy, Default, PartialEq)]
pub struct Rect {
    pub x: f64,
    pub y: f64,
    pub w: f64,
    pub h: f64,
}

impl Rect {
    fn new(x: f64, y: f64, w: f64, h: f64) -> Rect {
        Rect { x, y, w, h }
    }

    fn contains(&self, x: f64, y: f64) -> bool {
        x >= self.x && x < self.x + self.w && y >= self.y && y < self.y + self.h
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Layer {
    Menu,
    Inventory,
    Trade,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Id {
    HudFullscreen,
    HudMenu,
    Scrim(Layer),
    Card(Layer),
    Tile(usize),
    Resume,
    Full,
    Reset,
    Settings,
    Back,
    Friendly,
    Music,
    Sound,
    Slot(usize),
    Recipe(usize),
    ScrollThumb,
    ScrollTrack,
    Buy(usize),
    Leave,
}

/// Where a pointer event goes.
pub enum Route {
    Canvas,
    LeftCanvas,
    Handled,
}

#[derive(Debug, Clone)]
pub struct MenuContent {
    pub fullscreen: bool,
    pub world: bool,
    pub game: usize,
    pub confirm_reset: bool,
    /// (on, whether you may change it) while in a party game.
    pub friendly_fire: Option<(bool, bool)>,
}

#[derive(Debug, Clone)]
struct Need {
    id: i32,
    count: i32,
    ok: bool,
}

#[derive(Debug, Clone)]
struct RecipeRow {
    result: i32,
    name: String,
    needs: Vec<Need>,
    /// (icon, ready)
    station: Option<(i32, bool)>,
    can: bool,
}

#[derive(Debug, Clone, Default)]
struct InventoryView {
    slots: Vec<(i32, i32)>,
    selected: usize,
    note: &'static str,
    recipes: Vec<RecipeRow>,
}

#[derive(Debug, Clone)]
struct TradeRow {
    result: i32,
    name: String,
    locked: Option<&'static str>,
    cost: Vec<Need>,
    can: bool,
}

#[derive(Debug, Clone, Default)]
struct TradeView {
    title: String,
    quote: String,
    rows: Vec<TradeRow>,
}

#[derive(Debug, Clone, Copy)]
struct Fade {
    from: f64,
    to: f64,
    start: i64,
    millis: f64,
}

pub struct Ui {
    accent: Color,
    on_accent: Color,
    now: i64,
    hud_visible: bool,
    hud_fade: Fade,
    menu_created: bool,
    menu_visible: bool,
    menu: MenuContent,
    inventory_visible: bool,
    inventory: InventoryView,
    recipe_scroll: f64,
    trade_visible: bool,
    trade: TradeView,
    /// Layers in the order they were first made (later ones are on top).
    order: Vec<Layer>,
    pop: Option<(Layer, i64)>,
    cursor: (i32, i32),
    mouse: (f64, f64),
    hover: Option<Id>,
    hover_since: i64,
    pressed: Option<Id>,
    over_canvas: bool,
    /// Dragging the recipe scroll bar: the grab offset inside the thumb.
    scroll_grab: Option<f64>,
    /// A volume slider being dragged: on its thumb (pointer x and value at the press) or on its track.
    slider_drag: Option<SliderDrag>,
    dragging_canvas: bool,
}

const TEXT: &str = "#F4EFEE";
const SUB: &str = "#9C8C89";

/// JavaFX `Interpolator.EASE_BOTH`.
fn ease_both(t: f64) -> f64 {
    if t < 0.2 {
        3.125 * t * t
    } else if t > 0.8 {
        -3.125 * t * t + 6.25 * t - 2.125
    } else {
        1.25 * t - 0.125
    }
}

/// `UiMotion.BACK_OUT_SOFT`
fn back_out_soft(t: f64) -> f64 {
    let s = 0.9;
    let u = t - 1.0;
    1.0 + u * u * ((s + 1.0) * u + s)
}

fn blend(a: Color, b: Color, t: f64) -> Color {
    mix(a, b, t).derive_color(0.0, 1.0, 1.0, 1.0)
}

fn white_line(a: f64) -> Color {
    Color::rgba(255, 236, 236, a)
}

fn geist(size: f64) -> Font {
    Font::new("Geist", size)
}

fn geist_semi(size: f64) -> Font {
    Font::new("Geist SemiBold", size)
}

fn geist_bold(size: f64) -> Font {
    Font::weighted("Geist", true, size)
}

fn mono(size: f64) -> Font {
    Font::new("Monocraft", size)
}

fn mono_bold(size: f64) -> Font {
    Font::weighted("Monocraft", true, size)
}

pub fn register_fonts() {
    static ONCE: std::sync::Once = std::sync::Once::new();
    ONCE.call_once(|| {
        use velo_canvas::font::register;
        register("Geist", false, include_bytes!("../../assets/Geist-Regular.ttf"));
        register("Geist", true, include_bytes!("../../assets/Geist-Bold.ttf"));
        register("Geist SemiBold", false, include_bytes!("../../assets/Geist-SemiBold.ttf"));
        register("Geist Medium", false, include_bytes!("../../assets/Geist-Medium.ttf"));
    });
}

// ------------------------------------------------------------------ painting helpers

fn paint(c: Color) -> sk::Paint {
    let mut p = sk::Paint::new(sk::Color4f::new(c.get_red() as f32, c.get_green() as f32, c.get_blue() as f32, c.get_opacity() as f32), None);
    p.set_anti_alias(true);
    p
}

fn sk_rect(r: Rect) -> sk::Rect {
    sk::Rect::from_xywh(r.x as f32, r.y as f32, r.w as f32, r.h as f32)
}

fn fill(canvas: &SkCanvas, r: Rect, radius: f64, c: Color) {
    let radius = radius.min(r.w / 2.0).min(r.h / 2.0).max(0.0) as f32;
    canvas.draw_rrect(sk::RRect::new_rect_xy(sk_rect(r), radius, radius), &paint(c));
}

/// A JavaFX border: a stroke just inside the bounds.
fn border(canvas: &SkCanvas, r: Rect, radius: f64, c: Color, width: f64) {
    let inner = Rect::new(r.x + width / 2.0, r.y + width / 2.0, r.w - width, r.h - width);
    let radius = (radius - width / 2.0).min(inner.w / 2.0).min(inner.h / 2.0).max(0.0) as f32;
    let mut p = paint(c);
    p.set_style(sk::paint::Style::Stroke);
    p.set_stroke_width(width as f32);
    canvas.draw_rrect(sk::RRect::new_rect_xy(sk_rect(inner), radius, radius), &p);
}

/// `dropshadow(gaussian, color, radius, spread, 0, offset_y)` behind a rounded rectangle.
fn shadow(canvas: &SkCanvas, r: Rect, corner: f64, color: Color, radius: f64, spread: f64, offset_y: f64) {
    let grow = radius * spread;
    let shape = Rect::new(r.x - grow, r.y - grow + offset_y, r.w + grow * 2.0, r.h + grow * 2.0);
    let mut p = paint(color);
    let sigma = (radius * (1.0 - spread) / 3.0).max(0.1) as f32;
    p.set_mask_filter(sk::MaskFilter::blur(sk::BlurStyle::Normal, sigma, false));
    let corner = (corner + grow) as f32;
    canvas.draw_rrect(sk::RRect::new_rect_xy(sk_rect(shape), corner, corner), &p);
}

fn text(g: &mut GraphicsContext, s: &str, x: f64, baseline: f64, font: Font, color: Color) {
    g.set_font(font);
    g.set_fill(color);
    g.fill_text(s, x, baseline);
}

/// An `ImageView`. JavaFX filters those linearly even with `setSmooth(false)` (it has no nearest filter for them),
/// so the 16 px icons look soft in the menus; only the canvas drawings are pixel sharp.
fn image(g: &mut GraphicsContext, img: &Image, x: f64, y: f64, size: f64) {
    g.set_image_smoothing(true);
    g.draw_image_sized(img, x, y, size, size);
}

fn wrap(s: &str, font: &Font, width: f64) -> Vec<String> {
    let mut lines = Vec::new();
    let mut line = String::new();
    for word in s.split(' ') {
        let candidate = if line.is_empty() { word.to_string() } else { format!("{line} {word}") };
        if font.measure(&candidate) > width && !line.is_empty() {
            lines.push(std::mem::replace(&mut line, word.to_string()));
        } else {
            line = candidate;
        }
    }
    lines.push(line);
    lines
}

// ------------------------------------------------------------------ layouts (card-local coordinates)

struct MenuLayout {
    w: f64,
    h: f64,
    content_w: f64,
    tiles: [Rect; 3],
    buttons: Vec<(Id, Rect)>,
    /// (the row, name width, the slider)
    volumes: [(Rect, f64, Rect); 2],
}

const TILE_NAMES: [(&str, &str); 3] = [("World", "Mine, build, craft"), ("Snake", "Your skin, but long"), ("Blockfall", "Clear the rows")];

fn menu_layout(content: &MenuContent) -> MenuLayout {
    let label = mono(12.0);
    let names = ["Music", "Sounds"];
    let widths: Vec<f64> = names.iter().map(|n| label.measure(n).ceil()).collect();
    let row_w: Vec<f64> = widths.iter().map(|w| 1.0 + 10.0 + w + 10.0 + 140.0 + 10.0 + 38.0 + 10.0 + 1.0).collect();
    let volumes_w = row_w[0] + 14.0 + row_w[1];
    let content_w = f64::max(472.0, volumes_w);
    let x = 25.0;
    let tiles_x = x + ((content_w - 472.0) / 2.0).floor();
    let tiles = [0, 1, 2].map(|i| Rect::new(tiles_x + i as f64 * 160.0, 92.0, 152.0, 127.0));
    let cw = (content_w - 16.0) / 3.0;
    let c1 = x + (cw + 8.0).round();
    let c2 = x + (2.0 * (cw + 8.0)).round();
    let end = x + content_w;
    let (y0, y1, y2) = (233.0, 278.0, 323.0);
    let mut buttons = vec![
        (Id::Resume, Rect::new(x, y0, c2 - 8.0 - x, 37.0)),
        (Id::Full, Rect::new(c2, y0, end - c2, 37.0)),
        (Id::Reset, Rect::new(x, y1, c1 - 8.0 - x, 37.0)),
        (Id::Settings, Rect::new(c1, y1, c2 - 8.0 - c1, 37.0)),
        (Id::Back, Rect::new(c2, y1, end - c2, 37.0)),
    ];
    let extra = (content_w - volumes_w) / 2.0;
    let first = row_w[0] + extra;
    let volumes = [0, 1].map(|i| {
        let rx = if i == 0 { x } else { x + first + 14.0 };
        let rw = row_w[i] + extra;
        let slider = Rect::new(rx + 11.0 + widths[i] + 10.0, y2 + 10.0, 140.0 + extra, 12.0);
        (Rect::new(rx, y2, rw, 32.0), widths[i], slider)
    });
    let mut grid_h = 122.0;
    if content.friendly_fire.is_some() {
        buttons.push((Id::Friendly, Rect::new(x, y2 + 40.0, content_w, 37.0)));
        grid_h += 45.0;
    }
    MenuLayout { w: content_w + 50.0, h: 46.0 + 55.0 + 14.0 + 127.0 + 14.0 + grid_h, content_w, tiles, buttons, volumes }
}

struct InventoryLayout {
    w: f64,
    h: f64,
    hint: Vec<String>,
    note: Vec<String>,
    right_x: f64,
    scroll: Rect,
}

const HINT: &str = "Click to pick up and place \u{b7} right click splits a stack \u{b7} click outside to drop \u{b7} Q drops in game";

fn inventory_layout(view: &InventoryView) -> InventoryLayout {
    let font = geist(12.0);
    let hint = wrap(HINT, &font, 441.0);
    let note = wrap(view.note, &font, 260.0);
    let left = 21.0 + 10.0 + 191.0 + 10.0 + hint.len() as f64 * 17.0;
    let right = 21.0 + 10.0 + note.len() as f64 * 17.0 + 10.0 + 252.0;
    let right_x = 25.0 + 441.0 + 22.0;
    let scroll = Rect::new(right_x, 23.0 + 31.0 + note.len() as f64 * 17.0 + 10.0, 270.0, 252.0);
    InventoryLayout { w: 441.0 + 22.0 + 270.0 + 50.0, h: f64::max(left, right) + 46.0, hint, note, right_x, scroll }
}

fn slot_rect(i: usize) -> Rect {
    Rect::new(25.0 + (i % 9) as f64 * 49.0, 54.0 + (i / 9) as f64 * 49.0, 44.0, 44.0)
}

const RECIPE_PITCH: f64 = 54.0;

fn content_height(view: &InventoryView) -> f64 {
    let n = view.recipes.len() as f64;
    if n == 0.0 {
        0.0
    } else {
        n * RECIPE_PITCH - 6.0
    }
}

/// The scroll bar's thumb: (rect, free track length).
fn thumb(layout: &InventoryLayout, view: &InventoryView, scroll: f64) -> Option<(Rect, f64)> {
    let total = content_height(view);
    if total <= 250.0 {
        return None;
    }
    let track = 248.0;
    let len = f64::max(8.0, track * 250.0 / total);
    let free = track - len;
    let at = free * scroll / (total - 250.0);
    Some((Rect::new(layout.scroll.x + 261.0, layout.scroll.y + 2.0 + at, 6.0, len), free))
}

struct TradeLayout {
    w: f64,
    h: f64,
    quote: Vec<String>,
    rows: Vec<Rect>,
    buy: Vec<Rect>,
    leave: Rect,
}

fn trade_layout(view: &TradeView) -> TradeLayout {
    let quote = wrap(&view.quote, &geist(12.0), 400.0);
    let head = 27.0 + 4.0 + quote.len() as f64 * 17.0;
    let mut y = 23.0 + head + 12.0;
    let mut rows = Vec::new();
    let mut buy = Vec::new();
    for row in &view.rows {
        let r = Rect::new(25.0, y, 400.0, 49.0);
        let font = if row.can { geist_bold(13.0) } else { geist_semi(13.0) };
        let bw = (font.measure("Buy") + 34.0).ceil();
        buy.push(Rect::new(r.x + r.w - 10.0 - bw, r.y + 6.0, bw, 37.0));
        rows.push(r);
        y += 55.0;
    }
    if !rows.is_empty() {
        y -= 6.0;
    }
    y += 12.0;
    let leave = Rect::new(25.0, y, 400.0, 37.0);
    TradeLayout { w: 450.0, h: y + 37.0 + 23.0, quote, rows, buy, leave }
}

// ------------------------------------------------------------------ state

impl Ui {
    pub fn new(accent: Color, on_accent: Color) -> Ui {
        register_fonts();
        Ui {
            accent,
            on_accent,
            now: 0,
            hud_visible: true,
            hud_fade: Fade { from: 0.0, to: 0.0, start: 0, millis: 1.0 },
            menu_created: false,
            menu_visible: false,
            menu: MenuContent { fullscreen: false, world: true, game: WORLD, confirm_reset: false, friendly_fire: None },
            inventory_visible: false,
            inventory: InventoryView::default(),
            recipe_scroll: 0.0,
            trade_visible: false,
            trade: TradeView::default(),
            order: Vec::new(),
            pop: None,
            cursor: (0, 0),
            mouse: (-100.0, -100.0),
            hover: None,
            hover_since: 0,
            pressed: None,
            over_canvas: false,
            scroll_grab: None,
            slider_drag: None,
            dragging_canvas: false,
        }
    }

    pub fn advance(&mut self, now: i64) {
        self.now = now;
    }

    pub fn animating(&self) -> bool {
        let since = |t: i64| (self.now.wrapping_sub(t)) as f64 / 1e6;
        since(self.hud_fade.start) < self.hud_fade.millis
            || self.pop.map_or(false, |(_, t)| since(t) < 260.0)
            || (self.hover.is_some() && since(self.hover_since) < 6000.0)
    }

    fn hud_opacity(&self) -> f64 {
        let f = self.hud_fade;
        let t = ((self.now.wrapping_sub(f.start)) as f64 / 1e6 / f.millis).clamp(0.0, 1.0);
        f.from + (f.to - f.from) * ease_both(t)
    }

    pub fn fade_hud(&mut self, to: f64, millis: f64) {
        self.hud_fade = Fade { from: self.hud_opacity(), to, start: self.now, millis };
    }

    pub fn set_hud_visible(&mut self, visible: bool) {
        self.hud_visible = visible;
    }

    fn create(&mut self, layer: Layer) {
        if !self.order.contains(&layer) {
            self.order.push(layer);
        }
    }

    pub fn create_menu_layer(&mut self) {
        self.create(Layer::Menu);
        self.menu_created = true;
    }

    pub fn create_inventory_layer(&mut self) {
        self.create(Layer::Inventory);
    }

    pub fn menu_open(&self) -> bool {
        self.menu_visible
    }

    pub fn inventory_open(&self) -> bool {
        self.inventory_visible
    }

    pub fn trade_open(&self) -> bool {
        self.trade_visible
    }

    pub fn overlay_open(&self) -> bool {
        self.menu_visible || self.inventory_visible || self.trade_visible
    }

    pub fn build_menu(&mut self, content: MenuContent) {
        self.menu = content;
    }

    pub fn show_menu(&mut self) {
        self.menu_visible = true;
        self.pop = Some((Layer::Menu, self.now));
    }

    pub fn hide_menu(&mut self) {
        self.menu_visible = false;
    }

    pub fn confirm_reset(&self) -> bool {
        self.menu.confirm_reset
    }

    pub fn ask_confirm_reset(&mut self) {
        self.menu.confirm_reset = true;
    }

    pub fn show_inventory(&mut self) {
        self.inventory_visible = true;
        self.pop = Some((Layer::Inventory, self.now));
    }

    pub fn hide_inventory(&mut self) {
        self.inventory_visible = false;
    }

    pub fn refresh_inventory(&mut self, world: &WorldGame) {
        if !self.order.contains(&Layer::Inventory) {
            return;
        }
        let bench = world.station_ready(Station::Bench);
        let anvil = world.station_ready(Station::Anvil);
        let recipes = items::recipes()
            .iter()
            .map(|r| RecipeRow {
                result: r.result.id,
                name: format!("{}{}", items::name(r.result.id), if r.result.count > 1 { format!("  x{}", r.result.count) } else { String::new() }),
                needs: r.needs.iter().map(|n| Need { id: n.id, count: n.count, ok: world.count(n.id) >= n.count }).collect(),
                station: (r.station != Station::Hand)
                    .then(|| (if r.station == Station::Anvil { items::ANVIL } else { items::BENCH }, world.station_ready(r.station))),
                can: world.can_craft(r),
            })
            .collect();
        self.inventory = InventoryView {
            slots: (0..SLOTS).map(|i| (world.ids[i], world.counts[i])).collect(),
            selected: world.selected,
            note: if anvil {
                "Anvil nearby - everything can be forged"
            } else if bench {
                "Workbench nearby \u{b7} metal gear needs an anvil (5 iron)"
            } else {
                "Tools need a workbench nearby (6 planks)"
            },
            recipes,
        };
    }

    pub fn open_trade(&mut self, world: &WorldGame) {
        self.create(Layer::Trade);
        self.fill_trade(world);
        self.trade_visible = true;
        self.pop = Some((Layer::Trade, self.now));
    }

    pub fn fill_trade(&mut self, world: &WorldGame) {
        self.trade = TradeView {
            title: world.shop_title.clone(),
            quote: world.shop_quote.clone(),
            rows: world
                .shop
                .iter()
                .map(|t| TradeRow {
                    result: t.result,
                    name: format!("{}{}", items::name(t.result), if t.count > 1 { format!("  x{}", t.count) } else { String::new() }),
                    locked: t.locked,
                    cost: t.cost.chunks_exact(2).map(|c| Need { id: c[0], count: c[1], ok: world.count(c[0]) >= c[1] }).collect(),
                    can: world.can_buy(t),
                })
                .collect(),
        };
    }

    pub fn hide_trade(&mut self) {
        self.trade_visible = false;
    }

    pub fn cursor(&self) -> (i32, i32) {
        self.cursor
    }

    pub fn set_cursor(&mut self, id: i32, count: i32) {
        self.cursor = (id, count);
    }

    pub fn move_cursor(&mut self, x: f64, y: f64) {
        self.mouse = (x, y);
    }

    pub fn scroll(&mut self, w: f64, h: f64, x: f64, y: f64, delta_y: f64) {
        if !self.inventory_visible || self.top() != Some(Layer::Inventory) {
            return;
        }
        let layout = inventory_layout(&self.inventory);
        let (lx, ly) = self.local(Layer::Inventory, w, h, layout.w, layout.h, x, y);
        if layout.scroll.contains(lx, ly) {
            let max = f64::max(0.0, content_height(&self.inventory) - 250.0);
            self.recipe_scroll = (self.recipe_scroll - delta_y).clamp(0.0, max);
        }
    }

    fn visible(&self, layer: Layer) -> bool {
        match layer {
            Layer::Menu => self.menu_visible,
            Layer::Inventory => self.inventory_visible,
            Layer::Trade => self.trade_visible,
        }
    }

    fn top(&self) -> Option<Layer> {
        self.order.iter().rev().copied().find(|&l| self.visible(l))
    }

    /// Where a card sits: (centre x, centre y, scale, opacity).
    fn card_transform(&self, layer: Layer, w: f64, h: f64, cw: f64, ch: f64) -> (f64, f64, f64, f64) {
        // menus shrink to fit the Home card (they're full size in fullscreen)
        let fit = f64::min(1.0, f64::min((w - 32.0) / cw.max(1.0), (h - 36.0) / ch.max(1.0)));
        let (mut pop_scale, mut opacity) = (1.0, 1.0);
        if let Some((l, start)) = self.pop {
            if l == layer {
                let ms = (self.now.wrapping_sub(start)) as f64 / 1e6;
                opacity = ease_both((ms / 180.0).clamp(0.0, 1.0));
                pop_scale = 0.94 + 0.06 * back_out_soft((ms / 260.0).clamp(0.0, 1.0));
            }
        }
        // the card's shadow reaches further down than up, so the card sits 18 px above the middle
        // snapped like JavaFX (`Math.round`: halves go up, also below zero)
        let cx = crate::java::roundf((w - cw) / 2.0) + cw / 2.0;
        let cy = h / 2.0 - 18.0 * fit;
        (cx, cy, fit * pop_scale, opacity)
    }

    fn local(&self, layer: Layer, w: f64, h: f64, cw: f64, ch: f64, x: f64, y: f64) -> (f64, f64) {
        let (cx, cy, s, _) = self.card_transform(layer, w, h, cw, ch);
        let s = if s.abs() < 1e-6 { 1e-6 } else { s };
        ((x - cx) / s + cw / 2.0, (y - cy) / s + ch / 2.0)
    }

    /// What is under the pointer; `None` = the game itself.
    fn hit(&self, w: f64, h: f64, x: f64, y: f64) -> Option<Id> {
        if x < 0.0 || y < 0.0 || x >= w || y >= h {
            return None;
        }
        if let Some(layer) = self.top() {
            // a card is a Region with a drop shadow, picked by its bounds: those include the shadow (50 px to the
            // sides, 32 above, 68 below), so a click in that halo does not reach the scrim
            let inside = |cw: f64, ch: f64| {
                let (lx, ly) = self.local(layer, w, h, cw, ch, x, y);
                (Rect::new(-50.0, -32.0, cw + 100.0, ch + 100.0).contains(lx, ly), lx, ly)
            };
            return Some(match layer {
                Layer::Menu => {
                    let l = menu_layout(&self.menu);
                    let (on, lx, ly) = inside(l.w, l.h);
                    if !on {
                        Id::Scrim(layer)
                    } else if let Some(i) = l.tiles.iter().position(|r| r.contains(lx, ly)) {
                        Id::Tile(i)
                    } else if let Some((id, _)) = l.buttons.iter().find(|(_, r)| r.contains(lx, ly)) {
                        *id
                    } else if l.volumes[0].2.contains(lx, ly) {
                        Id::Music
                    } else if l.volumes[1].2.contains(lx, ly) {
                        Id::Sound
                    } else {
                        Id::Card(layer)
                    }
                }
                Layer::Inventory => {
                    let l = inventory_layout(&self.inventory);
                    let (on, lx, ly) = inside(l.w, l.h);
                    if !on {
                        Id::Scrim(layer)
                    } else if let Some(i) = (0..self.inventory.slots.len()).find(|&i| slot_rect(i).contains(lx, ly)) {
                        Id::Slot(i)
                    } else if l.scroll.contains(lx, ly) {
                        let t = thumb(&l, &self.inventory, self.recipe_scroll);
                        if t.map_or(false, |(r, _)| r.contains(lx, ly)) {
                            Id::ScrollThumb
                        } else if t.is_some() && lx >= l.scroll.x + 259.0 {
                            Id::ScrollTrack
                        } else {
                            let at = ly - l.scroll.y - 1.0 + self.recipe_scroll;
                            let i = (at / RECIPE_PITCH).floor();
                            if i >= 0.0 && (i as usize) < self.inventory.recipes.len() && at - i * RECIPE_PITCH < 48.0 && lx < l.scroll.x + 259.0 {
                                Id::Recipe(i as usize)
                            } else {
                                Id::Card(layer)
                            }
                        }
                    } else {
                        Id::Card(layer)
                    }
                }
                Layer::Trade => {
                    let l = trade_layout(&self.trade);
                    let (on, lx, ly) = inside(l.w, l.h);
                    if !on {
                        Id::Scrim(layer)
                    } else if let Some(i) = l.buy.iter().position(|r| r.contains(lx, ly)) {
                        Id::Buy(i)
                    } else if l.leave.contains(lx, ly) {
                        Id::Leave
                    } else {
                        Id::Card(layer)
                    }
                }
            });
        }
        if self.hud_visible {
            if Rect::new(w - 86.0, 12.0, 34.0, 34.0).contains(x, y) {
                return Some(Id::HudFullscreen);
            }
            if Rect::new(w - 46.0, 12.0, 34.0, 34.0).contains(x, y) {
                return Some(Id::HudMenu);
            }
        }
        None
    }

    fn set_hover(&mut self, id: Option<Id>) -> bool {
        if self.hover != id {
            self.hover = id;
            self.hover_since = self.now;
            return true;
        }
        false
    }
}

/// Slider value for a pointer x in card coordinates.
#[derive(Debug, Clone, Copy)]
enum SliderDrag {
    Thumb { at: f64, from: f32 },
    Track,
}

/// A press or drag on a volume slider, as JavaFX's `SliderSkin` handles it: on the thumb it moves relative to where
/// it was grabbed, on the track the value jumps to the pointer; elsewhere in the control nothing happens.
fn slide(a: &mut Arcade, id: Id, x: f64, y: f64, press: bool) {
    let l = menu_layout(&a.ui.menu);
    let (lx, ly) = a.ui.local(Layer::Menu, a.width, a.height, l.w, l.h, x, y);
    let music = id == Id::Music;
    let slider = l.volumes[if music { 0 } else { 1 }].2;
    let value = if music { a.sh.audio.music_volume() } else { a.sh.audio.sfx_volume() };
    let length = slider.w - 8.0;
    if press {
        let thumb = slider.x + value.clamp(0.0, 1.0) as f64 * length;
        a.ui.slider_drag = if lx >= thumb && lx < thumb + 8.0 && ly >= slider.y && ly < slider.y + 12.0 {
            Some(SliderDrag::Thumb { at: lx, from: value })
        } else if lx >= slider.x + 1.0 && lx < slider.x + slider.w - 1.0 && ly >= slider.y + 3.0 && ly < slider.y + 8.0 {
            Some(SliderDrag::Track)
        } else {
            None
        };
        if matches!(a.ui.slider_drag, Some(SliderDrag::Thumb { .. })) {
            return;
        }
    }
    let v = match a.ui.slider_drag {
        Some(SliderDrag::Thumb { at, from }) => from as f64 + (lx - at) / length,
        // the track starts 1 px into the control; its x is divided by the length the thumb can travel
        Some(SliderDrag::Track) => (lx - slider.x - 1.0) / length,
        None => return,
    };
    let v = v.clamp(0.0, 1.0) as f32;
    if v == value {
        return;
    }
    let audio = &a.sh.audio;
    if music {
        audio.set_music_volume(v);
        audio.set_music_on(v > 0.001);
    } else {
        audio.set_sfx_volume(v);
        audio.set_sfx_on(v > 0.001);
    }
    a.sh.save_soon();
}

/// Pointer handling of the controls; says whether the event is for the game canvas.
/// The release closed what was under the pointer (Resume, Leave, a scrim): it is over the game now without having
/// moved, and JavaFX tells the canvas the pointer entered.
pub(super) fn entered_canvas(a: &mut Arcade, x: f64, y: f64) -> bool {
    if a.ui.over_canvas || a.ui.hit(a.width, a.height, x, y).is_some() {
        return false;
    }
    a.ui.over_canvas = true;
    true
}

pub(super) fn route(a: &mut Arcade, e: MouseEvent) -> Route {
    let (w, h) = (a.width, a.height);
    // a drag that started on the game stays with it
    if a.ui.dragging_canvas && matches!(e.kind, MouseKind::Dragged | MouseKind::Released) {
        if e.kind == MouseKind::Released {
            a.ui.dragging_canvas = false;
        }
        return Route::Canvas;
    }
    let hit = if e.kind == MouseKind::Exited { None } else { a.ui.hit(w, h, e.x, e.y) };
    if a.ui.set_hover(hit) {
        if let Some(Id::Tile(_)) = hit {
            a.sh.play1("turn");
        }
    }
    let on_canvas = hit.is_none() && e.kind != MouseKind::Exited;
    let left = a.ui.over_canvas && !on_canvas;
    a.ui.over_canvas = on_canvas;
    match e.kind {
        MouseKind::Pressed => {
            a.ui.pressed = hit;
            match hit {
                None => {
                    a.ui.dragging_canvas = true;
                    return Route::Canvas;
                }
                Some(Id::Slot(i)) => a.click_slot(i, e.button == MouseButton::Secondary),
                Some(id @ (Id::Music | Id::Sound)) => slide(a, id, e.x, e.y, true),
                Some(Id::ScrollThumb) => {
                    let l = inventory_layout(&a.ui.inventory);
                    let (_, ly) = a.ui.local(Layer::Inventory, w, h, l.w, l.h, e.x, e.y);
                    if let Some((t, _)) = thumb(&l, &a.ui.inventory, a.ui.recipe_scroll) {
                        a.ui.scroll_grab = Some(ly - t.y);
                    }
                }
                Some(Id::ScrollTrack) => {
                    let l = inventory_layout(&a.ui.inventory);
                    let (_, ly) = a.ui.local(Layer::Inventory, w, h, l.w, l.h, e.x, e.y);
                    if let Some((t, _)) = thumb(&l, &a.ui.inventory, a.ui.recipe_scroll) {
                        let max = content_height(&a.ui.inventory) - 250.0;
                        let page = if ly < t.y { -250.0 } else { 250.0 };
                        a.ui.recipe_scroll = (a.ui.recipe_scroll + page).clamp(0.0, max);
                    }
                }
                _ => {}
            }
        }
        MouseKind::Dragged => match a.ui.pressed {
            Some(id @ (Id::Music | Id::Sound)) => slide(a, id, e.x, e.y, false),
            Some(Id::ScrollThumb) => {
                let l = inventory_layout(&a.ui.inventory);
                let (_, ly) = a.ui.local(Layer::Inventory, w, h, l.w, l.h, e.x, e.y);
                if let (Some(grab), Some((_, free))) = (a.ui.scroll_grab, thumb(&l, &a.ui.inventory, a.ui.recipe_scroll)) {
                    let max = content_height(&a.ui.inventory) - 250.0;
                    let at = (ly - grab - l.scroll.y - 2.0).clamp(0.0, free);
                    a.ui.recipe_scroll = if free > 0.0 { at / free * max } else { 0.0 };
                }
            }
            _ => {}
        },
        MouseKind::Released => {
            let pressed = a.ui.pressed.take();
            a.ui.scroll_grab = None;
            a.ui.slider_drag = None;
            if matches!(pressed, Some(Id::Music | Id::Sound)) {
                a.sh.play1("click");
            }
            if pressed.is_some() && pressed == hit {
                click(a, hit.expect("checked"));
            }
        }
        _ => {}
    }
    if on_canvas {
        Route::Canvas
    } else if left {
        Route::LeftCanvas
    } else {
        Route::Handled
    }
}

fn click(a: &mut Arcade, id: Id) {
    match id {
        Id::HudFullscreen => {
            a.input();
            a.toggle_fullscreen();
        }
        Id::HudMenu => {
            a.input();
            a.toggle_menu();
        }
        Id::Scrim(Layer::Menu) => a.toggle_menu(),
        Id::Scrim(Layer::Inventory) => a.inventory_scrim(),
        Id::Scrim(Layer::Trade) | Id::Leave => {
            if id == Id::Leave {
                a.sh.play1("click");
            }
            a.close_trade();
        }
        Id::Tile(i) => {
            a.sh.play1("click");
            a.switch_to(i);
        }
        Id::Resume => {
            a.sh.play1("click");
            a.toggle_menu();
        }
        Id::Full => {
            a.sh.play1("click");
            a.toggle_menu();
            a.toggle_fullscreen();
        }
        Id::Reset => a.reset_button(),
        Id::Settings => {
            a.sh.play1("click");
            a.rest();
            a.events.push(super::HostEvent::OpenSettings);
        }
        Id::Back => {
            a.sh.play1("click");
            a.ui.hide_menu();
            a.rest();
        }
        Id::Friendly => {
            if a.ui.menu.friendly_fire.map_or(false, |f| f.1) {
                a.sh.play1("click");
                let on = !a.world.friendly_fire;
                a.world.set_friendly_fire(&mut a.sh, on);
                a.build_menu();
            }
        }
        Id::Recipe(i) => a.click_recipe(i),
        Id::Buy(i) => {
            if a.ui.trade.rows.get(i).map_or(false, |r| r.can) {
                a.click_buy(i);
            }
        }
        Id::Card(_) | Id::Music | Id::Sound | Id::Slot(_) | Id::ScrollThumb | Id::ScrollTrack => {}
    }
}

// ------------------------------------------------------------------ drawing

const EXPAND: &str = "M4 9V4h5M15 4h5v5M20 15v5h-5M9 20H4v-5";
const CLOSE: &str = "M6 6l12 12M18 6 6 18";
const PAUSE: &str = "M6.5 4.5h3.5v15H6.5zM14 4.5h3.5v15H14z";

fn icon(canvas: &SkCanvas, path: &str, filled: bool, r: Rect, color: Color) {
    let Some(path) = parse_path::from_svg(path) else { return };
    let size = 15.0;
    canvas.save();
    canvas.translate(((r.x + 10.0 - 0.5 * (size - 15.0)) as f32, (r.y + 10.0) as f32));
    canvas.scale(((size / 24.0) as f32, (size / 24.0) as f32));
    if filled {
        canvas.draw_path(&path, &paint(color));
    }
    let mut p = paint(color);
    p.set_style(sk::paint::Style::Stroke);
    p.set_stroke_width(2.2);
    p.set_stroke_cap(sk::paint::Cap::Round);
    p.set_stroke_join(sk::paint::Join::Round);
    canvas.draw_path(&path, &p);
    canvas.restore();
}

pub(super) fn draw(a: &mut Arcade, target: &SkCanvas) {
    let (w, h) = (a.width, a.height);
    if w < 2.0 || h < 2.0 {
        return;
    }
    draw_hud_buttons(a, target);
    for layer in a.ui.order.clone() {
        if !a.ui.visible(layer) {
            continue;
        }
        fill(target, Rect::new(0.0, 0.0, w, h), 0.0, Color::rgba(6, 4, 5, 0.62));
        let (cw, ch) = match layer {
            Layer::Menu => {
                let l = menu_layout(&a.ui.menu);
                (l.w, l.h)
            }
            Layer::Inventory => {
                let l = inventory_layout(&a.ui.inventory);
                (l.w, l.h)
            }
            Layer::Trade => {
                let l = trade_layout(&a.ui.trade);
                (l.w, l.h)
            }
        };
        let (cx, cy, s, opacity) = a.ui.card_transform(layer, w, h, cw, ch);
        target.save();
        target.translate((cx as f32, cy as f32));
        target.scale((s as f32, s as f32));
        target.translate(((-cw / 2.0) as f32, (-ch / 2.0) as f32));
        if opacity < 1.0 {
            target.save_layer_alpha_f(None, opacity as f32);
        }
        let card = Rect::new(0.0, 0.0, cw, ch);
        shadow(target, card, 16.0, Color::rgba(0, 0, 0, 0.6), 50.0, 0.1, 18.0);
        fill(target, card, 16.0, Color::web("#141011"));
        border(target, card, 16.0, white_line(0.10), 1.0);
        match layer {
            Layer::Menu => draw_menu(a, target),
            Layer::Inventory => draw_inventory(&a.ui, target),
            Layer::Trade => draw_trade(&a.ui, target),
        }
        if opacity < 1.0 {
            target.restore();
        }
        target.restore();
    }
    draw_tooltip(&a.ui, target, w, h);
    if a.ui.cursor.1 > 0 {
        let mut state = GState::default();
        let mut g = GraphicsContext::new(target, &mut state);
        image(&mut g, &items::icon(a.ui.cursor.0), a.ui.mouse.0 - 16.0, a.ui.mouse.1 - 16.0, 32.0);
    }
}

fn draw_hud_buttons(a: &mut Arcade, target: &SkCanvas) {
    let opacity = a.ui.hud_opacity();
    if !a.ui.hud_visible || opacity <= 0.001 {
        return;
    }
    let w = a.width;
    target.save_layer_alpha_f(None, opacity as f32);
    for (id, x) in [(Id::HudFullscreen, w - 86.0), (Id::HudMenu, w - 46.0)] {
        let r = Rect::new(x, 12.0, 34.0, 34.0);
        let hover = a.ui.hover == Some(id);
        fill(target, r, 12.0, if hover { a.ui.accent.derive_color(0.0, 1.0, 1.0, 0.35) } else { Color::rgba(10, 7, 8, 0.62) });
        border(target, r, 12.0, white_line(0.10), 1.0);
        let color = Color::web(TEXT);
        if id == Id::HudMenu {
            icon(target, PAUSE, true, r, color);
        } else {
            icon(target, if a.fullscreen { CLOSE } else { EXPAND }, false, r, color);
        }
    }
    target.restore();
}

struct Button<'a> {
    rect: Rect,
    label: &'a str,
    primary: bool,
    hover: bool,
    danger: bool,
    disabled: bool,
}

fn button(ui: &Ui, target: &SkCanvas, b: Button) {
    if b.disabled {
        target.save_layer_alpha_f(None, 0.4);
    }
    let hover = b.hover && !b.disabled;
    let text_color;
    let font;
    if b.primary {
        if hover {
            shadow(target, b.rect, 12.0, ui.accent.derive_color(0.0, 1.0, 1.0, 0.35), 18.0, 0.1, 4.0);
        }
        fill(target, b.rect, 12.0, if hover { blend(ui.accent, Color::WHITE, 0.12) } else { ui.accent });
        text_color = ui.on_accent;
        font = geist_bold(13.0);
    } else {
        fill(target, b.rect, 12.0, Color::web(if hover { "#2a2122" } else { "#1d1718" }));
        let line = if b.danger {
            ui.accent.derive_color(0.0, 1.0, 1.0, 0.35)
        } else {
            white_line(if hover { 0.16 } else { 0.08 })
        };
        border(target, b.rect, 12.0, line, 1.0);
        // `-velo-accent-text`
        text_color = if b.danger { blend(ui.accent, Color::WHITE, 0.25) } else { Color::web("#E9E1DF") };
        font = geist_semi(13.0);
    }
    let mut state = GState::default();
    let mut g = GraphicsContext::new(target, &mut state);
    let width = font.measure(b.label);
    text(&mut g, b.label, (b.rect.x + (b.rect.w - width) / 2.0).round(), b.rect.y + 23.0, font, text_color);
    if b.disabled {
        target.restore();
    }
}

fn draw_menu(a: &mut Arcade, target: &SkCanvas) {
    let layout = menu_layout(&a.ui.menu);
    let hover = a.ui.hover;
    {
        let mut state = GState::default();
        let mut g = GraphicsContext::new(target, &mut state);
        text(&mut g, "PAUSED", 25.0, 50.0, mono_bold(24.0), Color::web(TEXT));
        text(&mut g, "Something to do while the game loads", 25.0, 74.0, geist(12.0), Color::web(SUB));
    }
    let rig = a.sh.rig.clone();
    let background = mix(a.sh.backdrop.background(), a.sh.backdrop.accent(), 0.16);
    let ground = mix(a.sh.backdrop.background(), a.sh.backdrop.accent(), 0.3);
    for (i, r) in layout.tiles.iter().enumerate() {
        let on = i == a.ui.menu.game;
        let hovered = hover == Some(Id::Tile(i));
        let r = Rect::new(r.x, r.y - if hovered { 2.0 } else { 0.0 }, r.w, r.h);
        let bg = if hovered {
            "#221a1b"
        } else if on {
            "#23161a"
        } else {
            "#1a1415"
        };
        fill(target, r, 12.0, Color::web(bg));
        let line = if hovered {
            Color::rgba(255, 107, 111, 0.5)
        } else if on {
            a.ui.accent
        } else {
            white_line(0.08)
        };
        border(target, r, 12.0, line, 1.5);
        target.save();
        target.translate(((r.x + 10.0) as f32, (r.y + 10.0) as f32));
        target.clip_rect(sk::Rect::from_wh(132.0, 60.0), None, None);
        {
            let mut state = GState::default();
            let mut g = GraphicsContext::new(target, &mut state);
            g.set_image_smoothing(false);
            paint_tile_art(&mut g, i, rig.clone(), background, ground);
        }
        target.restore();
        let mut state = GState::default();
        let mut g = GraphicsContext::new(target, &mut state);
        text(&mut g, TILE_NAMES[i].0, r.x + 10.0, r.y + 91.0, mono_bold(13.0), Color::web(TEXT));
        text(&mut g, TILE_NAMES[i].1, r.x + 10.0, r.y + 112.0, geist(11.0), Color::web(SUB));
    }
    let content = a.ui.menu.clone();
    for (id, rect) in &layout.buttons {
        let friendly;
        let (label, primary, disabled): (&str, bool, bool) = match id {
            Id::Resume => ("Resume", true, false),
            Id::Full => (if content.fullscreen { "Leave fullscreen" } else { "Fullscreen" }, false, false),
            Id::Reset => (
                if content.confirm_reset {
                    "Sure? Click again"
                } else if content.world {
                    "Reset world"
                } else {
                    "New round"
                },
                false,
                false,
            ),
            Id::Settings => ("Launcher settings", false, false),
            Id::Back => ("Back to the launcher", false, false),
            _ => {
                let (on, may) = content.friendly_fire.unwrap_or((false, true));
                friendly = format!("Friendly fire: {}{}", if on { "On" } else { "Off" }, if may { "" } else { " (the host decides)" });
                (friendly.as_str(), false, !may)
            }
        };
        button(&a.ui, target, Button {
            rect: *rect,
            label,
            primary,
            hover: hover == Some(*id),
            danger: *id == Id::Reset && content.confirm_reset,
            disabled,
        });
    }
    for (i, (row, name_w, slider)) in layout.volumes.iter().enumerate() {
        let id = if i == 0 { Id::Music } else { Id::Sound };
        let value = if i == 0 { a.sh.audio.music_volume() } else { a.sh.audio.sfx_volume() };
        fill(target, *row, 0.0, white_line(0.04));
        border(target, *row, 0.0, white_line(0.10), 1.0);
        fill(target, Rect::new(slider.x + 1.0, slider.y + 3.0, slider.w - 2.0, 5.0), 3.0, Color::rgba(255, 255, 255, 0.14));
        let thumb = Rect::new(slider.x + value.clamp(0.0, 1.0) as f64 * (slider.w - 8.0), slider.y, 8.0, 12.0);
        let hovered = hover == Some(id) || a.ui.pressed == Some(id);
        // the later `.slider .thumb` rule of launcher.css wins over the arcade's: a dark drop shadow, no glow
        shadow(target, thumb, 4.0, Color::rgba(0, 0, 0, 0.5), 6.0, 0.0, 1.0);
        fill(target, thumb, 4.0, if hovered { Color::web("#ff4b52") } else { a.ui.accent });
        let mut state = GState::default();
        let mut g = GraphicsContext::new(target, &mut state);
        text(&mut g, if i == 0 { "Music" } else { "Sounds" }, row.x + 11.0, row.y + 21.0, mono(12.0), Color::web(SUB));
        let _ = name_w;
        let pct = format!("{}%", crate::java::round((value * 100.0) as f64));
        text(&mut g, &pct, slider.x + slider.w + 10.0, row.y + 21.0, mono(12.0), Color::web(SUB));
    }
    let _ = layout.content_w;
}

/// The little picture on a game's tile (132 x 60).
fn paint_tile_art(g: &mut GraphicsContext, which: usize, rig: Option<Rc<SkinRig>>, background: Color, ground: Color) {
    g.set_fill(background);
    g.save();
    g.translate(0.0, -10.0);
    g.fill_rect(0.0, 0.0, 132.0, 72.0);
    g.set_fill(ground);
    g.fill_rect(0.0, 44.0, 132.0, 28.0);
    if which == WORLD {
        for i in 0..9 {
            g.draw_image_sized(&items::icon(items::GRASS), (i * 16 - 4) as f64, 56.0, 16.0, 16.0);
        }
        g.draw_image_sized(&items::icon(items::TRUNK), 96.0, 40.0, 16.0, 16.0);
        g.draw_image_sized(&items::icon(items::TRUNK), 96.0, 24.0, 16.0, 16.0);
        for dx in -1..=1 {
            g.draw_image_sized(&items::icon(items::LEAVES), (96 + dx * 16) as f64, 10.0, 16.0, 16.0);
        }
        if let Some(rig) = rig {
            rig.draw_side(g, 40.0, 56.0, 1.5, 1, 18.0, -14.0, -60.0, 0.0, 1.0, Some(&items::icon(items::STONE_PICK)), 45.0);
        }
    } else if which == SNAKE {
        if let Some(rig) = rig {
            for i in (1..=5).rev() {
                let img = if i == 5 { &rig.pants } else { &rig.shirt };
                g.draw_image_sized(img, (22 + i * -3 + (5 - i) * 16) as f64, 40.0, 14.0, 14.0);
            }
            g.save();
            g.translate(104.0, 47.0);
            g.rotate(90.0);
            g.draw_image_sized(&rig.face, -9.0, -9.0, 18.0, 18.0);
            g.restore();
        }
        g.draw_image_sized(&items::icon(items::RUBY), 106.0, 18.0, 16.0, 16.0);
    } else if which == BLOCKS {
        let cells = [[1, 3, 0], [2, 3, 0], [3, 3, 2], [4, 3, 2], [5, 3, 2], [6, 3, 4], [2, 2, 1], [5, 2, 3], [6, 2, 4], [6, 1, 4], [3, 0, 5]];
        let kinds = [items::RUBY_ORE, items::STONE, items::PLANKS, items::GRASS, items::BRICK, items::IRON_ORE];
        for c in cells {
            g.draw_image_sized(&items::icon(kinds[c[2] as usize]), (10 + c[0] * 14) as f64, (12 + c[1] * 14) as f64, 14.0, 14.0);
        }
    }
    g.restore();
}

/// A row of "icon count" pairs, returning where the next thing goes.
fn needs(g: &mut GraphicsContext, list: &[Need], mut x: f64, y: f64, accent_text: Color) -> f64 {
    for need in list {
        image(g, &items::icon(need.id), x, y, 16.0);
        let label = need.count.to_string();
        let font = mono(11.0);
        let w = font.measure(&label).ceil();
        text(g, &label, x + 22.0, y + 13.0, font, if need.ok { Color::web("#C9B9B6") } else { accent_text });
        x += 22.0 + w + 6.0;
    }
    x
}

fn draw_inventory(ui: &Ui, target: &SkCanvas) {
    let view = &ui.inventory;
    let layout = inventory_layout(view);
    let accent_text = blend(ui.accent, Color::WHITE, 0.25);
    for (i, &(id, count)) in view.slots.iter().enumerate() {
        let r = slot_rect(i);
        let bg = if ui.hover == Some(Id::Slot(i)) {
            "#2a2122"
        } else if i < 9 {
            "#221a1b"
        } else {
            "#1d1718"
        };
        fill(target, r, 8.0, Color::web(bg));
        if i == view.selected {
            border(target, r, 8.0, ui.accent, 1.5);
        } else {
            border(target, r, 8.0, white_line(0.06), 1.0);
        }
        if count > 0 {
            let mut state = GState::default();
            let mut g = GraphicsContext::new(target, &mut state);
            image(&mut g, &items::icon(id), r.x + 6.0, r.y + 6.0, 32.0);
            if count > 1 {
                let label = count.to_string();
                let font = mono(11.0);
                let w = font.measure(&label).ceil();
                let (x, y) = (r.x + 40.0 - w, r.y + 27.0 + 12.0);
                text(&mut g, &label, x + 1.0, y + 1.0, font.clone(), Color::rgba(0, 0, 0, 0.9));
                text(&mut g, &label, x, y, font, Color::web(TEXT));
            }
        }
    }
    {
        let mut state = GState::default();
        let mut g = GraphicsContext::new(target, &mut state);
        text(&mut g, "INVENTORY", 25.0, 40.0, mono_bold(15.0), Color::web(TEXT));
        for (i, line) in layout.hint.iter().enumerate() {
            text(&mut g, line, 25.0, 255.0 + 13.0 + i as f64 * 17.0, geist(12.0), Color::web(SUB));
        }
        text(&mut g, "CRAFTING", layout.right_x, 40.0, mono_bold(15.0), Color::web(TEXT));
        for (i, line) in layout.note.iter().enumerate() {
            text(&mut g, line, layout.right_x, 54.0 + 13.0 + i as f64 * 17.0, geist(12.0), Color::web(SUB));
        }
    }
    let view_rect = Rect::new(layout.scroll.x + 1.0, layout.scroll.y + 1.0, 258.0, 250.0);
    target.save();
    target.clip_rect(sk_rect(view_rect), None, None);
    for (i, row) in view.recipes.iter().enumerate() {
        let r = Rect::new(view_rect.x, view_rect.y + i as f64 * RECIPE_PITCH - ui.recipe_scroll, 258.0, 48.0);
        if r.y + r.h < view_rect.y || r.y > view_rect.y + view_rect.h {
            continue;
        }
        if !row.can {
            target.save_layer_alpha_f(None, 0.5);
        }
        fill(target, r, 10.0, Color::web(if ui.hover == Some(Id::Recipe(i)) { "#2a1d1f" } else { "#1d1718" }));
        let mut state = GState::default();
        let mut g = GraphicsContext::new(target, &mut state);
        image(&mut g, &items::icon(row.result), r.x + 8.0, r.y + 8.0, 32.0);
        text(&mut g, &row.name, r.x + 50.0, r.y + 19.0, geist(12.5), Color::web(TEXT));
        let x = needs(&mut g, &row.needs, r.x + 50.0, r.y + 26.0, accent_text);
        if let Some((icon_id, ready)) = row.station {
            g.set_global_alpha(if ready { 0.9 } else { 0.35 });
            image(&mut g, &items::icon(icon_id), x, r.y + 26.0, 16.0);
            g.set_global_alpha(1.0);
        }
        if !row.can {
            target.restore();
        }
    }
    target.restore();
    if let Some((t, _)) = thumb(&layout, view, ui.recipe_scroll) {
        let hot = ui.hover == Some(Id::ScrollThumb) || ui.scroll_grab.is_some();
        fill(target, Rect::new(t.x + 1.0, t.y, t.w - 2.0, t.h), 6.0, Color::rgba(255, 255, 255, if hot { 0.30 } else { 0.12 }));
    }
}

fn draw_trade(ui: &Ui, target: &SkCanvas) {
    let view = &ui.trade;
    let layout = trade_layout(view);
    let accent_text = blend(ui.accent, Color::WHITE, 0.25);
    {
        let mut state = GState::default();
        let mut g = GraphicsContext::new(target, &mut state);
        text(&mut g, &view.title, 25.0, 23.0 + 21.0, mono_bold(18.0), Color::web(TEXT));
        for (i, line) in layout.quote.iter().enumerate() {
            text(&mut g, line, 25.0, 54.0 + 13.0 + i as f64 * 17.0, geist(12.0), Color::web(SUB));
        }
    }
    for (i, row) in view.rows.iter().enumerate() {
        let r = layout.rows[i];
        fill(target, r, 10.0, Color::web("#1d1718"));
        {
            let mut state = GState::default();
            let mut g = GraphicsContext::new(target, &mut state);
            image(&mut g, &items::icon(row.result), r.x + 8.0, r.y + 9.0, 32.0);
            text(&mut g, &row.name, r.x + 50.0, r.y + 19.0, geist(12.5), Color::web(TEXT));
            if let Some(locked) = row.locked {
                text(&mut g, locked, r.x + 50.0, r.y + 39.0, geist(13.0), accent_text);
            } else {
                needs(&mut g, &row.cost, r.x + 50.0, r.y + 26.0, accent_text);
            }
        }
        button(ui, target, Button {
            rect: layout.buy[i],
            label: "Buy",
            primary: row.can,
            hover: ui.hover == Some(Id::Buy(i)),
            danger: false,
            disabled: !row.can,
        });
    }
    button(ui, target, Button { rect: layout.leave, label: "Leave", primary: false, hover: ui.hover == Some(Id::Leave), danger: false, disabled: false });
}

/// JavaFX tooltips: after a second of resting on the control, next to the pointer, for five seconds.
fn draw_tooltip(ui: &Ui, target: &SkCanvas, w: f64, h: f64) {
    let tip = match ui.hover {
        Some(Id::HudFullscreen) => "Fullscreen (F)".to_string(),
        Some(Id::HudMenu) => "Menu (Esc)".to_string(),
        Some(Id::Slot(i)) => match ui.inventory.slots.get(i) {
            Some(&(id, count)) if count > 0 => items::name(id).to_string(),
            _ => return,
        },
        _ => return,
    };
    let ms = (ui.now.wrapping_sub(ui.hover_since)) as f64 / 1e6;
    if !(1000.0..6000.0).contains(&ms) || ui.pressed.is_some() {
        return;
    }
    let font = Font::new("Geist Medium", 12.0);
    let width = font.measure(&tip).ceil() + 22.0;
    let height = 29.0;
    let x = (ui.mouse.0 + 10.0).min(w - width);
    let y = (ui.mouse.1 + 7.0).min(h - height);
    let r = Rect::new(x, y, width, height);
    shadow(target, r, 8.0, Color::rgba(0, 0, 0, 0.5), 12.0, 0.1, 4.0);
    // `-velo-surface-3` of the default theme
    fill(target, r, 8.0, Color::web("#242021"));
    border(target, r, 8.0, Color::rgba(255, 255, 255, 0.12), 1.0);
    let mut state = GState::default();
    let mut g = GraphicsContext::new(target, &mut state);
    text(&mut g, &tip, r.x + 11.0, r.y + 19.0, font, Color::web(TEXT));
}
