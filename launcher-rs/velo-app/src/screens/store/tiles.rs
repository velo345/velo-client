//! `ui/StoreTiles`: the one tile shape every cosmetic uses in the Store and the Locker - the item's art on a glow in
//! its colour, a rarity line, name and the price (or Owned / Equipped). Hovering lifts the tile and shows a "Try on"
//! hint.

use crate::app::app;
use crate::screens::kit;
use crate::widgets;
use std::cell::Cell;
use std::rc::Rc;
use velo_ui::prelude::*;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Rarity {
    Common,
    Rare,
    Epic,
    Legendary,
    Mythic,
}

impl Rarity {
    pub fn label(self) -> &'static str {
        match self {
            Rarity::Common => "COMMON",
            Rarity::Rare => "RARE",
            Rarity::Epic => "EPIC",
            Rarity::Legendary => "LEGENDARY",
            Rarity::Mythic => "MYTHIC",
        }
    }

    pub fn color(self) -> &'static str {
        match self {
            Rarity::Common => "#C9CDD4",
            Rarity::Rare => "#7DBBFF",
            Rarity::Epic => "#BCA6FF",
            Rarity::Legendary => "#F7C04A",
            Rarity::Mythic => "#FF7A7E",
        }
    }

    /// The server can set one per item; otherwise the price decides.
    pub fn of(item_id: &str, price: i64) -> Rarity {
        if let Some(from_server) = app().net.store.rarity(item_id) {
            for r in [Rarity::Common, Rarity::Rare, Rarity::Epic, Rarity::Legendary, Rarity::Mythic] {
                if r.label().eq_ignore_ascii_case(&from_server) {
                    return r;
                }
            }
        }
        match price {
            ..=600 => Rarity::Common,
            601..=1500 => Rarity::Rare,
            1501..=2500 => Rarity::Epic,
            2501..=3000 => Rarity::Legendary,
            _ => Rarity::Mythic,
        }
    }
}

/// What the tile says under the name.
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum State {
    ForSale,
    Owned,
    Equipped,
    Locked,
}

/// `NumberFormat.getIntegerInstance(Locale.US)` / `%,d`.
pub fn format(coins: i64) -> String {
    let digits = coins.unsigned_abs().to_string();
    let mut out = String::new();
    if coins < 0 {
        out.push('-');
    }
    for (i, c) in digits.chars().enumerate() {
        if i > 0 && (digits.len() - i) % 3 == 0 {
            out.push(',');
        }
        out.push(c);
    }
    out
}

/// The Velo Coin as a Label (`StoreTiles.coin`).
pub fn coin(ui: &mut Ui, size: f64) -> NodeId {
    let coin = ui.label("");
    let image = kit::coin_image(ui, size);
    ui.set_graphic(coin, Some(image));
    widgets::fixed(ui, coin, size, size);
    coin
}

/// Price with coin, optionally with the full price struck through next to it (a deal).
pub fn price(ui: &mut Ui, coins: i64, full_price: Option<i64>, size: f64) -> NodeId {
    let amount = ui.label(&format(coins));
    ui.set_style(amount, &format!("-fx-text-fill: -velo-gold; -fx-font-family: 'Geist'; -fx-font-weight: bold; -fx-font-size: {size}px;"));
    let coin = coin(ui, size + 3.0);
    let boxed = ui.hbox(6.0, &[coin, amount]);
    ui.set_alignment(boxed, Pos::CenterLeft);
    if let Some(full) = full_price.filter(|f| *f > coins) {
        let was = ui.label(&format(full));
        ui.set_style(was, &format!("-fx-text-fill: -velo-text-3; -fx-strikethrough: true; -fx-font-size: {}px;", size - 2.0));
        ui.add(boxed, was);
    }
    boxed
}

thread_local! {
    static PICKED: Cell<Option<NodeId>> = const { Cell::new(None) };
}

pub struct TileSpec<'a> {
    #[allow(dead_code)] // the flat look draws no item colour; callers still pass it
    pub accent: &'a str,
    pub rarity: Rarity,
    pub kind: &'a str,
    pub name: &'a str,
    pub state: State,
    pub price: i64,
    pub full_price: Option<i64>,
    pub deal_label: Option<String>,
}

/// A generic tile around `art`.
pub fn tile(ui: &mut Ui, art: NodeId, spec: TileSpec<'_>, on_click: impl Fn(&mut Ui) + 'static) -> NodeId {
    let stage = ui.stack(&[]);
    ui.add_class(stage, "tile-stage");
    ui.set_min_height(stage, 150.0);
    ui.set_pref_height(stage, 160.0);
    ui.add(stage, art);
    widgets::follow_clip(ui, stage, 0.0);
    // a picture wider than its column pushed itself (and the "Try on" hint) out to the right
    ui.set_min_width(stage, 0.0);
    ui.set_pref_width(stage, 0.0);
    ui.set_max_width(stage, MAX);
    if let Some(wide) = ui.fit_width(art).filter(|w| *w > 0.0) {
        ui.set_preserve_ratio(art, true);
        ui.listen(stage, Prop::Width, move |ui, s| {
            let w = ui.width(s);
            if w > 0.0 && ui.exists(art) {
                ui.set_fit_width(art, wide.min(w));
            }
        });
    }
    if let Some(deal) = &spec.deal_label {
        let deal = widgets::label(ui, deal, &["badge", "badge-new"]);
        ui.set_style(deal, "-fx-font-size: 11px;");
        ui.set_child_alignment(deal, Pos::TopLeft);
        ui.set_margin(deal, 10.0);
        ui.add(stage, deal);
    }
    let title = widgets::label(ui, spec.name, &["shop-name"]);
    ui.set_min_width(title, 0.0);
    if crate::shell::stage::world() {
        // beside the figure the tiles are narrow: a long name takes a second line
        ui.set_wrap_text(title, true);
        ui.set_min_height(title, USE_PREF_SIZE);
    }
    let footer = match spec.state {
        State::Equipped => widgets::label(ui, "Equipped", &["shop-state"]),
        State::Owned => widgets::label(ui, "Owned", &["shop-state"]),
        State::Locked => widgets::label(ui, "Not for sale", &["shop-state"]),
        State::ForSale => price(ui, spec.price, spec.full_price, 13.5),
    };
    let text = ui.vbox(3.0, &[title, footer]);
    ui.set_padding(text, (8.0, 11.0, 11.0, 11.0));
    let tile = ui.vbox(0.0, &[stage, text]);
    ui.add_classes(tile, &["shop-tile", "motion-card"]);
    ui.install_tooltip(tile, Tooltip::new(&format!("{}  \u{b7}  {}", spec.rarity.label(), spec.kind)).show_delay(600));
    widgets::follow_clip(ui, tile, 24.0);
    // the "Try on" hint is made on the first hover
    let hint: Rc<Cell<Option<NodeId>>> = Rc::default();
    let h = hint.clone();
    ui.on_mouse_entered(tile, move |ui, _| {
        let node = match h.get() {
            Some(n) => n,
            None => {
                let n = ui.label("Try on");
                ui.set_style(
                    n,
                    "-fx-background-color: rgba(11,11,14,0.82); -fx-background-radius: 8; -fx-border-color: rgba(255,255,255,0.14); -fx-border-radius: 8; -fx-padding: 6 11 6 11; -fx-text-fill: white; -fx-font-family: 'Geist SemiBold'; -fx-font-size: 12px;",
                );
                let eye = icons::icon(ui, "eye", 13.0, Rgba::WHITE);
                ui.set_graphic(n, Some(eye));
                ui.set_opacity(n, 0.0);
                ui.set_mouse_transparent(n, true);
                ui.set_child_alignment(n, Pos::TopRight);
                ui.set_margin(n, 10.0);
                ui.add(stage, n);
                h.set(Some(n));
                n
            }
        };
        let f = ui.fade(160.0, node, None, Some(1.0));
        ui.play(f);
    });
    ui.on_mouse_exited(tile, move |ui, _| {
        if let Some(n) = hint.get() {
            let f = ui.fade(160.0, n, None, Some(0.0));
            ui.play(f);
        }
    });
    ui.on_mouse_clicked(tile, move |ui, _| {
        // the one the figure is trying on keeps an outline
        if let Some(old) = PICKED.with(|p| p.replace(Some(tile))).filter(|o| ui.exists(*o)) {
            ui.remove_class(old, "shop-tile-on");
        }
        ui.add_class(tile, "shop-tile-on");
        on_click(ui);
    });
    tile
}

/// `dealLabel(price, full)`.
pub fn deal_label(price: i64, full: Option<i64>) -> Option<String> {
    let full = full.filter(|f| *f > price && *f != 0)?;
    Some(format!("\u{2212}{}%", (100.0 * (full - price) as f64 / full as f64).round() as i64))
}

/// A FlowPane whose tiles stretch so each row is filled evenly (`min_tile` wide at least).
pub fn grid(ui: &mut Ui, min_tile: f64, gap: f64) -> NodeId {
    let grid = ui.flow(gap, gap, &[]);
    let fit = move |ui: &mut Ui, g: NodeId| {
        let width = ui.width(g);
        if width <= 0.0 {
            return;
        }
        let columns = (((width + gap) / (min_tile + gap)) as usize).max(1);
        let tile = ((width - gap * (columns - 1) as f64) / columns as f64).floor() - 0.5;
        for child in ui.children(g) {
            ui.set_pref_width(child, tile);
            ui.set_min_width(child, tile);
            ui.set_max_width(child, tile);
        }
    };
    ui.listen(grid, Prop::Width, fit);
    ui.listen(grid, Prop::Children, fit);
    grid
}
