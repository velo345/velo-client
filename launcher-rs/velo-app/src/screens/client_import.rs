//! `ui/ClientImportView`: switching from another launcher - pick where from, what comes along and where it goes.

use crate::screens::instance::packs::icon_view;
use crate::screens::{kit, skeleton_more};
use crate::{data, profiles, widgets};
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_core::data::client_import::{self, Options, Source};
use velo_core::instance::{builtin_icons, store, Icon, Instance};
use velo_core::version;
use velo_ui::prelude::*;
use velo_ui::ui_motion;
use velo_ui::value::Paint;

/// (client, logo, letter, colour); the client's own icon only says which launcher you're importing from.
const BRANDS: [(&str, &str, &str, &str); 14] = [
    ("Minecraft Launcher", "minecraft", "M", "#5ba33b"),
    ("Lunar Client", "lunar", "L", "#6c74ff"),
    ("OneClient", "oneclient", "O", "#1a6bff"),
    ("Dawn Client", "dawn", "D", "#ff8a1f"),
    ("NoRisk Client", "norisk", "N", "#ef4a52"),
    ("Modrinth App", "modrinth", "M", "#1bd96a"),
    ("Prism / MultiMC", "prism", "P", "#b07cff"),
    ("CurseForge", "curseforge", "C", "#f16436"),
    // tiles for these only show up when found
    ("LabyMod", "labymod", "L", "#2f6dff"),
    ("ATLauncher", "atlauncher", "A", "#4aa3df"),
    ("GDLauncher", "gdlauncher", "G", "#e8a33d"),
    ("FTB App", "ftb", "F", "#d63b3b"),
    ("Technic", "technic", "T", "#e2462f"),
    ("Other launchers", "other", "+", "#7a7f8c"),
];
const CORE_BRANDS: usize = 9;

fn logo_bytes(name: &str) -> Option<&'static [u8]> {
    macro_rules! logos {
        ($($n:literal),*) => {
            match name {
                $($n => Some(&include_bytes!(concat!("../../../../launcher/src/main/resources/net/veloclient/launcher/clients/", $n, ".png"))[..]),)*
                _ => None,
            }
        };
    }
    logos!("atlauncher", "curseforge", "dawn", "ftb", "gdlauncher", "labymod", "lunar", "minecraft", "modrinth", "norisk", "oneclient", "prism", "technic")
}

/// The client's logo at `size` px, or its letter in a coloured circle.
pub fn brand_logo(ui: &mut Ui, client: &str, size: f64) -> NodeId {
    let brand = BRANDS.iter().find(|b| b.0 == client);
    if let Some(image) = brand.and_then(|b| logo_bytes(b.1)).and_then(Image::from_bytes) {
        let view = ui.image_view(Some(crate::res::scaled(&image, size * 2.0, size * 2.0)));
        ui.set_fit_width(view, size);
        ui.set_fit_height(view, size);
        ui.set_smooth(view, true);
        return view;
    }
    let disc = ui.circle(size / 2.0);
    ui.set_shape_fill(disc, Some(Paint::Color(Rgba::web(brand.map_or("#ff4d4d", |b| b.3)))));
    let letter = brand.map_or_else(|| client.chars().take(1).collect(), |b| b.2.to_string());
    let letter = ui.label(&letter);
    ui.set_style(letter, &format!("-fx-font-size: {}px; -fx-font-weight: 900; -fx-text-fill: white;", (size * 0.45).round()));
    ui.stack(&[disc, letter])
}

// Material icons (Apache 2.0), 24 x 24.
const ICON_KEYS: &str = "M20 5H4c-1.1 0-1.99.9-1.99 2L2 17c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V7c0-1.1-.9-2-2-2zm-9 3h2v2h-2V8zm0 3h2v2h-2v-2zM8 8h2v2H8V8zm0 3h2v2H8v-2zm-1 2H5v-2h2v2zm0-3H5V8h2v2zm9 7H8v-2h8v2zm0-4h-2v-2h2v2zm0-3h-2V8h2v2zm3 3h-2v-2h2v2zm0-3h-2V8h2v2z";
const ICON_SERVERS: &str = "M20 13H4c-.55 0-1 .45-1 1v6c0 .55.45 1 1 1h16c.55 0 1-.45 1-1v-6c0-.55-.45-1-1-1zM7 19c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2zM20 3H4c-.55 0-1 .45-1 1v6c0 .55.45 1 1 1h16c.55 0 1-.45 1-1V4c0-.55-.45-1-1-1zM7 9c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2z";
const ICON_MODS: &str = "M20.5 11H19V7c0-1.1-.9-2-2-2h-4V3.5C13 2.12 11.88 1 10.5 1S8 2.12 8 3.5V5H4c-1.1 0-1.99.9-1.99 2v3.8H3.5c1.49 0 2.7 1.21 2.7 2.7s-1.21 2.7-2.7 2.7H2V20c0 1.1.9 2 2 2h3.8v-1.5c0-1.49 1.21-2.7 2.7-2.7 1.49 0 2.7 1.21 2.7 2.7V22H17c1.1 0 2-.9 2-2v-4h1.5c1.38 0 2.5-1.12 2.5-2.5S21.88 11 20.5 11z";
const ICON_CONFIG: &str = "M19.14 12.94c.04-.3.06-.61.06-.94 0-.32-.02-.64-.07-.94l2.03-1.58c.18-.14.23-.41.12-.61l-1.92-3.32c-.12-.22-.37-.29-.59-.22l-2.39.96c-.5-.38-1.03-.7-1.62-.94l-.36-2.54c-.04-.24-.24-.41-.48-.41h-3.84c-.24 0-.43.17-.47.41l-.36 2.54c-.59.24-1.13.57-1.62.94l-2.39-.96c-.22-.08-.47 0-.59.22L2.74 8.87c-.12.21-.08.47.12.61l2.03 1.58c-.05.3-.09.63-.09.94s.02.64.07.94l-2.03 1.58c-.18.14-.23.41-.12.61l1.92 3.32c.12.22.37.29.59.22l2.39-.96c.5.38 1.03.7 1.62.94l.36 2.54c.05.24.24.41.48.41h3.84c.24 0 .44-.17.47-.41l.36-2.54c.59-.24 1.13-.56 1.62-.94l2.39.96c.22.08.47 0 .59-.22l1.92-3.32c.12-.22.07-.47-.12-.61l-2.01-1.58zM12 15.6c-1.98 0-3.6-1.62-3.6-3.6s1.62-3.6 3.6-3.6 3.6 1.62 3.6 3.6-1.62 3.6-3.6 3.6z";
const ICON_PACKS: &str = "M21 19V5c0-1.1-.9-2-2-2H5c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2zM8.5 13.5l2.5 3.01L14.5 12l4.5 6H5l3.5-4.5z";
const ICON_SHADERS: &str = "M19 9l1.25-2.75L23 5l-2.75-1.25L19 1l-1.25 2.75L15 5l2.75 1.25L19 9zm-7.5.5L9 4 6.5 9.5 1 12l5.5 2.5L9 20l2.5-5.5L17 12l-5.5-2.5zM19 15l-1.25 2.75L15 19l2.75 1.25L19 23l1.25-2.75L23 19l-2.75-1.25L19 15z";
const ICON_WORLDS: &str = "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm-1 17.93c-3.95-.49-7-3.85-7-7.93 0-.62.08-1.21.21-1.79L9 15v1c0 1.1.9 2 2 2v1.93zm6.9-2.54c-.26-.81-1-1.39-1.9-1.39h-1v-3c0-.55-.45-1-1-1H8v-2h2c.55 0 1-.45 1-1V7h2c1.1 0 2-.9 2-2v-.41c2.93 1.19 5 4.06 5 7.41 0 2.08-.8 3.97-2.1 5.39z";
const ICON_CHECK: &str = "M9 16.17L4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z";

#[derive(Clone, Copy, PartialEq)]
enum Part {
    Settings,
    Servers,
    Mods,
    Configs,
    Packs,
    Shaders,
    Worlds,
}

fn hint(ui: &mut Ui, text: &str) -> NodeId {
    let l = widgets::label(ui, text, &["settings-row-hint"]);
    ui.set_wrap_text(l, true);
    l
}

fn card(ui: &mut Ui, number: &str, heading: &str, body: NodeId) -> NodeId {
    let step = ui.label(number);
    ui.set_min_size(step, 28.0, 28.0);
    ui.set_alignment(step, Pos::Center);
    ui.set_style(step, "-fx-background-color: linear-gradient(to bottom right, #ff4d4d, #b71c1c); -fx-background-radius: 14; -fx-text-fill: white; -fx-font-weight: 900;");
    let title = ui.label(heading);
    ui.set_style(title, "-fx-font-size: 18px; -fx-font-weight: 800; -fx-text-fill: white;");
    let top = ui.hbox(10.0, &[step, title]);
    ui.set_alignment(top, Pos::CenterLeft);
    let card = ui.vbox(14.0, &[top, body]);
    ui.add_class(card, "settings-card");
    ui.set_padding(card, 24.0);
    card
}

fn labeled(ui: &mut Ui, text: &str, control: NodeId) -> NodeId {
    let l = ui.label(text);
    ui.set_style(l, "-fx-text-fill: rgba(255,255,255,0.55); -fx-font-size: 11px;");
    ui.vbox(4.0, &[l, control])
}

fn tile_style(selected: bool, enabled: bool) -> String {
    format!(
        "-fx-background-radius: 16; -fx-border-radius: 16; -fx-cursor: {}; -fx-background-color: {}; -fx-border-color: {}; -fx-border-width: {};",
        if enabled { "hand" } else { "default" },
        if selected { "rgba(255,77,77,0.16)" } else { "rgba(255,255,255,0.05)" },
        if selected { "rgba(255,90,90,0.85)" } else { "rgba(255,255,255,0.08)" },
        if selected { 2 } else { 1 }
    )
}

fn chip_style(selected: bool) -> String {
    format!(
        "-fx-background-radius: 20; -fx-padding: 6 14 6 14; -fx-cursor: hand; -fx-text-fill: white; -fx-background-color: {};",
        if selected { "rgba(255,77,77,0.35)" } else { "rgba(255,255,255,0.07)" }
    )
}

fn segment_style(selected: bool) -> String {
    format!(
        "-fx-background-radius: 10; -fx-padding: 7 16 7 16; -fx-cursor: hand; -fx-font-weight: 700; -fx-text-fill: {}; -fx-background-color: {};",
        if selected { "white" } else { "rgba(255,255,255,0.6)" },
        if selected { "linear-gradient(to bottom right, #ff4d4d, #b71c1c)" } else { "transparent" }
    )
}

fn scale(ui: &mut Ui, node: NodeId, to: f64) {
    let t = ui.scale_transition(140.0, node, (None, None), (Some(to), Some(to)));
    ui.play(t);
}

fn capitalize(text: &str) -> String {
    if text == "neoforge" {
        return "NeoForge".into();
    }
    let mut chars = text.chars();
    chars.next().map_or_else(String::new, |c| c.to_uppercase().collect::<String>() + chars.as_str())
}

type Open = Rc<dyn Fn(&mut Ui, Instance)>;

/// The page's state as you click through it.
struct Flow {
    steps: NodeId,
    sources: Vec<Source>,
    open_profile: Open,
    chosen: RefCell<Option<Source>>,
    chosen_index: Cell<u64>,
    picked: RefCell<Vec<(Part, bool)>>,
    what: Cell<Option<NodeId>>,
    where_card: Cell<Option<NodeId>>,
}

impl Flow {
    fn on(&self, part: Part) -> bool {
        self.picked.borrow().iter().any(|(p, v)| *p == part && *v)
    }
}

/// Tiles to a row, so the last row is never a stray one or two on the left.
fn columns(tiles: usize) -> usize {
    match tiles {
        9 => 3,
        10 | 13 | 14 => 5,
        _ => 4,
    }
}

fn start(ui: &mut Ui, flow: &Rc<Flow>) {
    let tiles = ui.flow(TILE_GAP, TILE_GAP, &[]);
    ui.set_alignment(tiles, Pos::Center);
    let shown = (0..BRANDS.len()).filter(|i| *i < CORE_BRANDS || flow.sources.iter().any(|s| s.client == BRANDS[*i].0)).count();
    let cols = columns(shown);
    // the row fills the card
    let width = ((ROW - TILE_GAP * (cols - 1) as f64) / cols as f64).floor();
    ui.set_pref_wrap_length(tiles, ROW);
    // the ones on this PC first
    let mut ordered: Vec<usize> = (0..BRANDS.len()).collect();
    ordered.sort_by_key(|i| !flow.sources.iter().any(|s| s.client == BRANDS[*i].0));
    for i in ordered {
        let brand = BRANDS[i];
        let mine: Vec<Source> = flow.sources.iter().filter(|s| s.client == brand.0).cloned().collect();
        if mine.is_empty() && i >= CORE_BRANDS {
            continue;
        }
        let tile = client_tile(ui, flow, brand.0, mine, width);
        ui.add(tiles, tile);
    }
    let card = card(ui, "1", "Where are you coming from?", tiles);
    if flow.sources.is_empty() {
        let none = hint(ui, "We didn't find another launcher with anything to bring over on this PC.");
        ui.add(card, none);
    }
    ui.rebuild(flow.steps, &[card]);
    if !crate::app::app().tour {
        ui_motion::stagger_children(ui, tiles, 10);
    }
    if crate::app::app().tour && !flow.sources.is_empty() {
        // the screenshot tour shows the whole page with the last setup picked
        let last = flow.sources[flow.sources.len() - 1].clone();
        choose(ui, flow, last);
    }
}

fn client_tile(ui: &mut Ui, flow: &Rc<Flow>, client: &'static str, mine: Vec<Source>, width: f64) -> NodeId {
    let found = !mine.is_empty();
    let logo = brand_logo(ui, client, 60.0);
    if !found && ui.type_name(logo) == "ImageView" {
        ui.set_effect(logo, Some(Effect::ColorAdjust { hue: 0.0, saturation: -0.85, brightness: -0.1, contrast: 0.0 }));
    }
    let name = ui.label(client);
    ui.set_style(name, "-fx-font-weight: 700; -fx-text-fill: white; -fx-font-size: 14px; -fx-text-alignment: center;");
    ui.set_wrap_text(name, true);
    ui.set_alignment(name, Pos::Center);
    ui.set_pref_width(name, width.min(166.0) - 16.0);
    ui.set_max_width(name, width.min(166.0) - 16.0);
    ui.set_min_height(name, USE_PREF_SIZE);
    let status = ui.label(if found { "Found" } else { "Not on this PC" });
    ui.set_style(status, if found {
        "-fx-background-color: rgba(70,210,120,0.18); -fx-text-fill: #6fe39a; -fx-background-radius: 8; -fx-padding: 1 8 1 8; -fx-font-size: 11.5px; -fx-font-weight: 800;"
    } else {
        "-fx-text-fill: rgba(255,255,255,0.55); -fx-font-size: 11.5px;"
    });
    let content = ui.vbox(8.0, &[logo, name, status]);
    ui.set_alignment(content, Pos::Center);
    let tile = ui.button("");
    ui.set_graphic(tile, Some(content));
    ui.set_pref_size(tile, width, 148.0);
    ui.set_style(tile, &tile_style(false, found));
    ui.set_disable(tile, !found);
    if !found {
        ui.set_opacity(tile, 0.45);
    }
    ui.on_mouse_entered(tile, move |ui, _| scale(ui, tile, if found { 1.05 } else { 1.0 }));
    ui.on_mouse_exited(tile, move |ui, _| scale(ui, tile, 1.0));
    let flow = flow.clone();
    ui.on_action(tile, move |ui, _| {
        if let Some(parent) = ui.parent(tile) {
            for n in ui.children(parent) {
                if ui.type_name(n) == "Button" && !ui.is_disabled(n) {
                    ui.set_style(n, &tile_style(false, true));
                }
            }
        }
        ui.set_style(tile, &tile_style(true, true));
        pick_source(ui, &flow, mine.clone());
    });
    tile
}

fn mod_count_of(source: &Source) -> usize {
    source.mod_count(&crate::app::app().env)
}

fn pick_source(ui: &mut Ui, flow: &Rc<Flow>, mine: Vec<Source>) {
    if mine.len() == 1 {
        choose(ui, flow, mine[0].clone());
        return;
    }
    // several setups of that launcher (versions, instances): pick one
    let chips = ui.flow(8.0, 8.0, &[]);
    for source in mine {
        let mut text = source.name.clone();
        if let Some(mc) = source.mc_version.as_ref().filter(|mc| !source.name.contains(mc.as_str())) {
            text.push_str(&format!("  \u{b7}  {mc}"));
        }
        if let Some(loader) = source.loader.as_ref().filter(|l| *l != "fabric") {
            text.push_str(&format!("  \u{b7}  {}", capitalize(loader)));
        }
        let mods = mod_count_of(&source);
        if mods > 0 {
            text.push_str(&format!("  \u{b7}  {mods} mods"));
        }
        let chip = ui.button(&text);
        ui.set_style(chip, &chip_style(false));
        let flow = flow.clone();
        ui.on_action(chip, move |ui, _| {
            for n in ui.children(chips) {
                ui.set_style(n, &chip_style(false));
            }
            ui.set_style(chip, &chip_style(true));
            choose(ui, &flow, source.clone());
        });
        ui.add(chips, chip);
    }
    let Some(card) = ui.children(flow.steps).first().copied() else { return };
    for n in ui.children(card) {
        if ui.node_id_string(n).as_deref() == Some("chips") {
            ui.remove(card, n);
            ui.dispose(n);
        }
    }
    ui.set_id(chips, "chips");
    ui.add(card, chips);
    crate::shell::motion::popover(ui, chips);
    // retainAll(card): the later steps go
    for n in ui.children(flow.steps) {
        if n != card {
            ui.remove(flow.steps, n);
            ui.dispose(n);
        }
    }
}

fn choose(ui: &mut Ui, flow: &Rc<Flow>, source: Source) {
    let env = crate::app::app().env.clone();
    *flow.chosen.borrow_mut() = Some(source.clone());
    flow.chosen_index.set(flow.chosen_index.get() + 1);
    flow.picked.borrow_mut().clear();
    let options = ui.flow(10.0, 10.0, &[]);
    let count = |n: usize| (n > 0).then(|| n.to_string());
    let flag = |b: bool| b.then(String::new);
    let rows = [
        (Part::Settings, ICON_KEYS, "Keybinds & settings", flag(source.has_options())),
        (Part::Servers, ICON_SERVERS, "Servers", flag(source.has_servers())),
        (Part::Mods, ICON_MODS, "Mods", count(source.mod_count(&env))),
        (Part::Configs, ICON_CONFIG, "Mod settings", flag(source.has_config())),
        (Part::Packs, ICON_PACKS, "Resource packs", count(source.resource_pack_count())),
        (Part::Shaders, ICON_SHADERS, "Shaders", count(source.shader_pack_count())),
        // worlds come along by default too: moving clients should bring everything
        (Part::Worlds, ICON_WORLDS, "Worlds", count(source.world_count())),
    ];
    for (part, icon, label, number) in rows {
        let Some(number) = number else { continue };
        add_option(ui, flow, options, part, icon, label, &number);
    }
    let what = card(ui, "2", "What should come along?", options);
    if flow.picked.borrow().iter().any(|(p, _)| *p == Part::Mods) {
        let h = hint(ui, "Mods are downloaded again in the right version for your new profile.");
        let list = mod_list(ui, flow, &source);
        ui.add_all(what, &[h, list]);
    }
    let where_card = build_where(ui, flow, &source);
    flow.what.set(Some(what));
    flow.where_card.set(Some(where_card));
    let first = ui.children(flow.steps).first().copied();
    for n in ui.children(flow.steps) {
        if Some(n) != first {
            ui.remove(flow.steps, n);
            ui.dispose(n);
        }
    }
    ui.add_all(flow.steps, &[what, where_card]);
    crate::shell::motion::popover(ui, what);
    crate::shell::motion::popover(ui, where_card);
    if !crate::app::app().tour {
        ui_motion::stagger_children(ui, options, 8);
    }
}

fn add_option(ui: &mut Ui, flow: &Rc<Flow>, pane: NodeId, part: Part, icon: &str, label: &str, count: &str) {
    flow.picked.borrow_mut().push((part, true));
    let glyph = ui.svg_path(icon);
    ui.set_scale(glyph, 1.1);
    let bubble = ui.stack(&[glyph]);
    ui.set_min_size(bubble, 40.0, 40.0);
    ui.set_max_size(bubble, 40.0, 40.0);
    let text = ui.label(label);
    ui.set_style(text, "-fx-font-weight: 700; -fx-text-fill: white;");
    ui.set_min_width(text, USE_PREF_SIZE);
    let words = ui.vbox(1.0, &[text]);
    ui.set_alignment(words, Pos::CenterLeft);
    if !count.is_empty() {
        let number = ui.label(count);
        ui.set_style(number, "-fx-text-fill: rgba(255,255,255,0.55); -fx-font-size: 11px;");
        ui.add(words, number);
    }
    let tick = ui.svg_path(ICON_CHECK);
    ui.set_scale(tick, 0.7);
    let grow = widgets::hspacer(ui);
    let content = ui.hbox(10.0, &[bubble, words, grow, tick]);
    ui.set_alignment(content, Pos::CenterLeft);
    let toggle = ui.button("");
    ui.set_graphic(toggle, Some(content));
    ui.set_pref_width(toggle, 250.0);
    ui.set_min_height(toggle, 58.0);
    let paint = {
        let flow = flow.clone();
        move |ui: &mut Ui| {
            let on = flow.on(part);
            ui.set_style(toggle, &format!("{} -fx-alignment: center-left; -fx-padding: 8 12 8 10;", tile_style(on, true)));
            ui.set_style(bubble, &format!("-fx-background-radius: 12; -fx-background-color: {};", if on { "rgba(255,77,77,0.25)" } else { "rgba(255,255,255,0.06)" }));
            let fill = if on { Rgba::web("#ff8080") } else { Rgba::web_a("#ffffff", 0.6) };
            ui.set_shape_fill(glyph, Some(Paint::Color(fill)));
            ui.set_shape_fill(tick, Some(Paint::Color(Rgba::web("#ff6b6b"))));
            ui.set_visible(tick, on);
        }
    };
    paint(ui);
    let flow = flow.clone();
    ui.on_action(toggle, move |ui, _| {
        if let Some(entry) = flow.picked.borrow_mut().iter_mut().find(|(p, _)| *p == part) {
            entry.1 = !entry.1;
        }
        paint(ui);
        scale(ui, toggle, 0.96);
        widgets::later(ui, 90.0, move |ui| scale(ui, toggle, 1.0));
    });
    ui.add(pane, toggle);
}

fn build_where(ui: &mut Ui, flow: &Rc<Flow>, source: &Source) -> NodeId {
    let env = crate::app::app().env.clone();
    let fresh = ui.button("New profile");
    ui.set_style(fresh, &segment_style(true));
    let existing = ui.button("A profile I have");
    ui.set_style(existing, &segment_style(false));
    let switcher = ui.hbox(0.0, &[fresh, existing]);
    ui.set_style(switcher, "-fx-background-color: rgba(255,255,255,0.05); -fx-background-radius: 12; -fx-padding: 3;");
    ui.set_max_width(switcher, USE_PREF_SIZE);
    let default_name = format!("From {}", source.client);
    let name = ui.text_field(&default_name);
    ui.set_pref_width(name, 240.0);
    let ids: Vec<&str> = version::ALL.iter().map(|v| v.id).collect();
    let version_box = ui.combo_box(&ids);
    let wanted = source.mc_version.as_deref().filter(|v| ids.contains(v)).unwrap_or("26.2");
    ui.select_index(version_box, ids.iter().position(|v| *v == wanted));
    let name_col = labeled(ui, "Name", name);
    let version_pick = crate::screens::parts::choice(ui, "Minecraft", version_box);
    let version_col = labeled(ui, "Minecraft", version_pick);
    let new_row = ui.hbox(10.0, &[name_col, version_col]);
    let instances = data::instances(&env);
    let labels: Vec<String> = instances.iter().map(|i| format!("{}  \u{b7}  {}", data::name_of(i), data::version_of(i))).collect();
    let refs: Vec<&str> = labels.iter().map(String::as_str).collect();
    let profiles_box = ui.combo_box(&refs);
    if !instances.is_empty() {
        ui.select_index(profiles_box, Some(0));
    }
    let profile_pick = crate::screens::parts::choice(ui, "Profile", profiles_box);
    let profile_col = labeled(ui, "Profile", profile_pick);
    let existing_row = ui.vbox(0.0, &[profile_col]);
    let target = ui.stack(&[new_row]);
    ui.set_alignment(target, Pos::TopLeft);
    let use_new = Rc::new(Cell::new(true));
    for (button, is_new) in [(fresh, true), (existing, false)] {
        let use_new = use_new.clone();
        ui.on_action(button, move |ui, _| {
            use_new.set(is_new);
            ui.set_style(fresh, &segment_style(is_new));
            ui.set_style(existing, &segment_style(!is_new));
            let row = if is_new { new_row } else { existing_row };
            ui.set_children(target, &[row]);
            crate::shell::motion::popover(ui, row);
        });
    }
    ui.set_disable(existing, instances.is_empty());
    let go = widgets::button(ui, "Bring it over", &["primary-button"]);
    ui.set_style(go, "-fx-font-size: 15px; -fx-padding: 12 34 12 34;");
    let flow = flow.clone();
    ui.on_action(go, move |ui, _| {
        let app = crate::app::app();
        let instance = if use_new.get() {
            let typed = ui.get_text(name);
            let profile_name = if typed.trim().is_empty() { default_name.clone() } else { typed.trim().to_string() };
            let version = ui.combo_value(version_box).map(|v| v.to_string()).unwrap_or_else(|| "26.2".into());
            match store::create_new(&app.env, &profile_name, &version, Icon::builtin(builtin_icons::DEFAULT)) {
                Ok(i) => {
                    profiles::install_mod_loader_jars(&app, ui, &i);
                    i
                }
                Err(e) => {
                    app.show_placeholder_alert(ui, "Couldn't create the profile", &e.to_string());
                    return;
                }
            }
        } else {
            match ui.selected_index(profiles_box).and_then(|i| instances.get(i)) {
                Some(i) => i.clone(),
                None => return,
            }
        };
        run(ui, &flow, instance);
    });
    let body = ui.vbox(14.0, &[switcher, target, go]);
    card(ui, "3", "Where should it go?", body)
}

fn run(ui: &mut Ui, flow: &Rc<Flow>, instance: Instance) {
    let Some(source) = flow.chosen.borrow().clone() else { return };
    let options = Options {
        settings: flow.on(Part::Settings),
        servers: flow.on(Part::Servers),
        mods: flow.on(Part::Mods),
        configs: flow.on(Part::Configs),
        resource_packs: flow.on(Part::Packs),
        shader_packs: flow.on(Part::Shaders),
        worlds: flow.on(Part::Worlds),
    };
    let bar = ui.progress_bar(0.0);
    ui.set_pref_width(bar, 420.0);
    let status = hint(ui, "Getting started...");
    let working = ui.vbox(12.0, &[bar, status]);
    if let Some(card) = flow.where_card.get() {
        let head = ui.children(card).first().copied();
        for n in ui.children(card) {
            if Some(n) != head {
                ui.remove(card, n);
                ui.dispose(n);
            }
        }
        ui.add(card, working);
        crate::shell::motion::popover(ui, working);
    }
    if let Some(first) = ui.children(flow.steps).first().copied() {
        ui.set_disable(first, true);
    }
    if let Some(what) = flow.what.get() {
        ui.set_disable(what, true);
    }
    let env = crate::app::app().env.clone();
    let handle = std::sync::Mutex::new(ui.handle());
    let (id, mc) = (data::id_of(&instance).to_string(), data::version_of(&instance).to_string());
    let flow = flow.clone();
    widgets::background(
        ui,
        move || {
            let say = |text: String| {
                handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| {
                    if ui.exists(status) {
                        ui.set_text(status, &text);
                    }
                });
            };
            let shown = std::sync::Mutex::new(0.0f64);
            let fraction = |f: f64| {
                // never backwards, and not a run_later per byte
                let mut last = shown.lock().unwrap_or_else(|e| e.into_inner());
                if f >= *last + 0.005 || f >= 1.0 {
                    *last = f;
                    handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| {
                        if ui.exists(bar) {
                            let now = ui.progress(bar).max(f);
                            ui.set_progress(bar, now);
                        }
                    });
                }
            };
            std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| client_import::import_into(&env, &source, &options, &id, &mc, &say, &fraction)))
                .unwrap_or_else(|_| "The import stopped: an internal error".to_string())
        },
        move |ui, summary| done(ui, &flow, instance, summary),
    );
}

fn done(ui: &mut Ui, flow: &Rc<Flow>, instance: Instance, summary: String) {
    if !ui.exists(flow.steps) {
        return;
    }
    let tick = ui.svg_path(ICON_CHECK);
    ui.set_shape_fill(tick, Some(Paint::Color(Rgba::WHITE)));
    ui.set_scale(tick, 1.6);
    let disc = ui.circle(30.0);
    ui.set_shape_fill(disc, Some(Paint::Color(Rgba::web("#3fbf6f"))));
    let badge = ui.stack(&[disc, tick]);
    let title = widgets::label(ui, "All set!", &["page-title"]);
    let text = hint(ui, &format!("{summary} Into \"{}\".", data::name_of(&instance)));
    let open = widgets::button(ui, "Open profile", &["primary-button"]);
    let open_profile = flow.open_profile.clone();
    ui.on_action(open, move |ui, _| open_profile(ui, instance.clone()));
    let boxed = ui.vbox(12.0, &[badge, title, text, open]);
    ui.set_alignment(boxed, Pos::Center);
    ui.set_padding(boxed, 30.0);
    ui.add_class(boxed, "settings-card");
    ui.rebuild(flow.steps, &[boxed]);
    if !crate::app::app().tour {
        ui.set_scale(badge, 0.2);
        let pop = ui.scale_transition(420.0, badge, (None, None), (Some(1.0), Some(1.0)));
        ui.set_interpolator(pop, Interpolator::Spline(0.3, 1.0, 0.5, 1.0));
        let fade = ui.fade(260.0, boxed, Some(0.0), Some(1.0));
        let both = ui.parallel(vec![pop, fade]);
        ui.play(both);
    }
}

/// The source's mods: names at once, then Modrinth's titles and icons as they are found.
fn mod_list(ui: &mut Ui, flow: &Rc<Flow>, source: &Source) -> NodeId {
    let grid = ui.flow(6.0, 6.0, &[]);
    ui.set_pref_wrap_length(grid, 560.0);
    let env = crate::app::app().env.clone();
    let source = source.clone();
    let asked = flow.chosen_index.get();
    let flow = flow.clone();
    widgets::background(ui, move || client_import::list_mods(&env, &source), move |ui, mods| {
        if flow.chosen_index.get() != asked || !ui.exists(grid) {
            return;
        }
        let shown = mods.len().min(60);
        let mut slots = Vec::new();
        for m in &mods[..shown] {
            let spin = ui.progress_indicator(-1.0);
            ui.set_pref_size(spin, 16.0, 16.0);
            ui.set_max_size(spin, 16.0, 16.0);
            let icon = ui.stack(&[spin]);
            ui.set_pref_size(icon, 22.0, 22.0);
            ui.set_min_size(icon, 22.0, 22.0);
            let name = ui.label(&m.name);
            ui.set_style(name, "-fx-text-fill: #d6d9e0; -fx-font-size: 12px;");
            let chip = ui.hbox(6.0, &[icon, name]);
            ui.set_alignment(chip, Pos::CenterLeft);
            ui.set_style(chip, "-fx-background-color: rgba(255,255,255,0.05); -fx-background-radius: 8; -fx-padding: 4 9 4 5;");
            ui.add(grid, chip);
            slots.push((m.jar.clone(), icon, name));
        }
        if mods.len() > shown {
            let more = hint(ui, &format!("+ {} more", mods.len() - shown));
            ui.add(grid, more);
        }
        let jars: Vec<std::path::PathBuf> = slots.iter().map(|(j, ..)| j.clone()).collect();
        let tour = crate::app::app().tour;
        widgets::background(
            ui,
            move || if tour { Default::default() } else { client_import::identify(&jars) },
            move |ui, found: std::collections::HashMap<std::path::PathBuf, velo_core::modrinth::Project>| {
                for (jar, icon, name) in slots {
                    if !ui.exists(icon) {
                        return;
                    }
                    let project = found.get(&jar);
                    let view = icon_view(ui, project.and_then(|p| p.icon_url.as_deref()), 22.0);
                    ui.rebuild(icon, &[view]);
                    if let Some(p) = project {
                        ui.set_text(name, &p.title);
                    }
                }
            },
        );
    });
    grid
}

const COLUMN: f64 = 790.0;
/// The tile grid inside the card.
const ROW: f64 = 732.0;
const TILE_GAP: f64 = 14.0;

/// `ClientImportView.build`.
pub fn build(ui: &mut Ui, on_back: Rc<dyn Fn(&mut Ui)>, open_profile: Open) -> NodeId {
    let title = widgets::label(ui, "Switch to Velo Client", &["page-title"]);
    let back = kit::back_button(ui, "Home", Some(on_back));
    let header = ui.hbox(14.0, &[back, title]);
    ui.set_alignment(header, Pos::CenterLeft);
    ui.set_padding(header, (4.0, 4.0, 0.0, 4.0));
    ui.set_min_height(header, USE_PREF_SIZE);
    let scanning = widgets::label(ui, "Looking for your other launchers...", &["page-subtitle"]);
    let loading = skeleton_more::grid(ui, 9, 234.0, 148.0);
    let steps = ui.vbox(16.0, &[scanning, loading]);
    let root = ui.vbox(0.0, &[steps]);
    ui.set_padding(root, (24.0, 4.0, 24.0, 4.0));
    // one column in the middle of the page, four launchers to a row
    ui.set_max_width(root, COLUMN);
    ui.set_max_height(root, USE_PREF_SIZE);
    let middle = ui.vbox(0.0, &[root]);
    ui.set_alignment(middle, Pos::Center);
    // never squeezed into a short window: it scrolls instead
    ui.set_min_height(root, USE_PREF_SIZE);
    ui.set_min_height(middle, USE_PREF_SIZE);
    let scroll = ui.scroll_pane(Some(middle));
    ui.set_fit_to_width(scroll, true);
    ui.set_fit_to_height(scroll, true);
    ui.add_class(scroll, "scroll-pane");
    // the header stays top left like on the other pages; only the steps are centred
    let wrapper = ui.vbox(0.0, &[header, scroll]);
    ui.set_vgrow(scroll, Priority::Always);
    let env = crate::app::app().env.clone();
    widgets::background(ui, move || client_import::detect(&env), move |ui, sources| {
        if !ui.exists(steps) {
            return;
        }
        let flow = Rc::new(Flow {
            steps,
            sources,
            open_profile,
            chosen: RefCell::new(None),
            chosen_index: Cell::new(0),
            picked: RefCell::default(),
            what: Cell::new(None),
            where_card: Cell::new(None),
        });
        start(ui, &flow);
    });
    wrapper
}

/// `showClientImport`.
pub fn show(app: &Rc<crate::app::App>, ui: &mut Ui) {
    app.set_current_page(show);
    app.set_active_page(ui, "library");
    let page = build(
        ui,
        Rc::new(|ui| crate::app::app().navigate(ui, "home")),
        Rc::new(|ui, instance| crate::screens::instance::show(&crate::app::app(), ui, &instance)),
    );
    app.set_content(ui, page);
    app.shell().top_bar.set_title(ui, "");
}
