//! `LauncherApp.showServers` / `serversAside` / `buildServerRow` / `pingInto` / `motdTexts`, `ui/ServerEditDialog` and
//! the hosted-world join (`discoverJoiner`, `joinHostedWorld`, `joinFriendServer`).

use crate::app::App;
use super::parts;
use crate::{data, widgets};
use std::cell::{Cell, RefCell};
use std::collections::HashMap;
use std::rc::Rc;
use velo_core::instance::Instance;
use velo_core::paths::Layout;
use velo_core::server::SavedServer;
use velo_core::store;
use velo_net::net::motd::{self, Segment};
use velo_ui::prelude::*;
use velo_ui::value::{Paint, Shadow};

fn layout() -> Layout {
    Layout::new(crate::app::app().env.root.clone())
}

fn name_of(s: &SavedServer) -> String {
    s.name.clone().unwrap_or_default()
}

// ---- favourites: the same file and key the in-game list uses (`config/velo-servers.json`, "favourites") ----

fn fav_file() -> std::path::PathBuf {
    crate::app::app().env.root.join("velo-servers.json")
}

fn favourites() -> Vec<String> {
    let text = std::fs::read_to_string(fav_file()).unwrap_or_default();
    let json: serde_json::Value = serde_json::from_str(&text).unwrap_or_default();
    json.get("favourites")
        .and_then(|v| v.as_array())
        .map(|a| a.iter().filter_map(|v| v.as_str().map(str::to_lowercase)).collect())
        .unwrap_or_default()
}

fn toggle_favourite(address: &str) {
    let text = std::fs::read_to_string(fav_file()).unwrap_or_default();
    let mut json: serde_json::Value = serde_json::from_str(&text).unwrap_or_else(|_| serde_json::json!({}));
    if !json.is_object() {
        json = serde_json::json!({});
    }
    let key = address.to_lowercase();
    let mut list = favourites();
    if let Some(i) = list.iter().position(|a| *a == key) {
        list.remove(i);
    } else {
        list.push(key);
    }
    json["favourites"] = serde_json::json!(list);
    if let Err(e) = std::fs::write(fav_file(), json.to_string()) {
        velo_system::log::info(format!("Couldn't save favourites: {e}"));
    }
}

// ---- partner servers: in the list from the start ----

/// Partners known without asking the server (name, address).
pub const BUILT_IN_PARTNERS: &[(&str, &str)] = &[("LuckySMP", "luckysmp.net")];

/// Puts each partner into the saved list once, at the end. What was offered is remembered, so a server the player
/// removes stays removed.
pub fn seed_partners(partners: &[(&str, &str)]) {
    let file = crate::app::app().env.root.join("partner-servers.json");
    let mut added: Vec<String> = std::fs::read_to_string(&file).ok().and_then(|t| serde_json::from_str(&t).ok()).unwrap_or_default();
    for (name, address) in partners {
        let key = address.to_lowercase();
        if key.is_empty() || added.contains(&key) {
            continue;
        }
        let saved = store::load_servers(&layout(), velo_core::files::uuid);
        let known = saved.iter().any(|s| s.address().eq_ignore_ascii_case(&key));
        // the note first: if it can't be written, adding would bring a removed server back every time
        added.push(key.clone());
        if let Err(e) = std::fs::write(&file, serde_json::json!(added).to_string()) {
            velo_system::log::info(format!("Couldn't save the partner list: {e}"));
            return;
        }
        if !known {
            if let Err(e) = store::add_server(&layout(), name, address, 25565, None) {
                velo_system::log::info(format!("Couldn't add the partner server: {e}"));
            }
        }
    }
}

fn add_server_dialog(ui: &mut Ui, address: &str) {
    edit_dialog(ui, "Add Server", "", address, 25565, None, |ui, r| {
        if let Err(e) = store::add_server(&layout(), &r.name, &r.host, r.port, r.instance_id.as_deref()) {
            velo_system::log::info(format!("Couldn't save the server: {e}"));
        }
        reload(ui);
    });
}

pub fn show(app: &Rc<App>, ui: &mut Ui) {
    show_filter(app, ui, "all");
}

fn show_filter(app: &Rc<App>, ui: &mut Ui, filter: &'static str) {
    app.set_current_page(match filter {
        "favourites" => show_favourites,
        "discover" => show_discover,
        _ => show,
    });
    app.set_active_page(ui, "servers");
    let tabs = parts::segmented(ui, &[("all", "All"), ("favourites", "Favourites"), ("discover", "Discover")], filter, |ui, id| {
        let filter = match id {
            "favourites" => "favourites",
            "discover" => "discover",
            _ => "all",
        };
        show_filter(&crate::app::app(), ui, filter);
    });
    ui.add_class(tabs, "frost");
    if filter == "discover" {
        let spacer = widgets::hspacer(ui);
        let toolbar = ui.hbox(8.0, &[tabs, spacer]);
        ui.set_alignment(toolbar, Pos::CenterLeft);
        ui.set_min_height(toolbar, 36.0);
        let discover = crate::screens::discover::build(ui, joiner());
        ui.set_vgrow(discover, Priority::Always);
        show_body(app, ui, toolbar, discover);
        return;
    }
    let servers = data::servers(&app.env);
    let favs = favourites();
    let (search_box, search) = parts::search(ui, "Search by name or address", |_, _| {});
    ui.add_class(search_box, "frost");
    ui.set_pref_width(search_box, 340.0);
    let clear = widgets::button(ui, "", &["srv-clear"]);
    let x = icons::icon(ui, "x", 14.0, Rgba::web("#a59ea3"));
    ui.set_graphic(clear, Some(x));
    ui.set_shown(clear, false);
    ui.add(search_box, clear);
    ui.on_action(clear, move |ui, _| {
        ui.set_text(search, "");
        ui.request_focus(search);
    });
    let refresh_all = parts::icon_button(ui, "refresh", "Refresh all", |_, _| {});
    ui.add_classes(refresh_all, &["frost", "srv-refresh"]);
    let add = parts::button_icon(ui, "plus", "Add server", parts::Kind::White, |ui| add_server_dialog(ui, ""));
    let spacer = widgets::hspacer(ui);
    let toolbar = ui.hbox(8.0, &[tabs, spacer, search_box, refresh_all, add]);
    ui.set_alignment(toolbar, Pos::CenterLeft);

    let refreshers: Rc<RefCell<Vec<Rc<dyn Fn(&mut Ui)>>>> = Rc::default();
    let searching: Rc<Cell<bool>> = Rc::default();
    let grid = two_columns(ui);
    let order: Order = Rc::default();
    let mut rows = Vec::new();
    for server in &servers {
        let pinned = favs.contains(&server.address().to_lowercase());
        if filter == "favourites" && !pinned {
            continue;
        }
        let row = server_row(app, ui, server, &refreshers, pinned, &searching);
        drag_to_reorder(ui, row.card, server.id.clone().unwrap_or_default(), "", &order);
        ui.add(grid, row.card);
        rows.push((row, format!("{} {}", name_of(server), server.address()).to_lowercase()));
    }
    let rows = Rc::new(rows);
    let list = ui.vbox(14.0, &[]);
    if rows.is_empty() {
        let (title, hint) = if filter == "favourites" && !servers.is_empty() {
            ("No favourites yet", "Star a server to pin it here.")
        } else {
            ("No servers yet", "Add the servers you play on.")
        };
        let title = parts::heading(ui, title);
        let hint = parts::mute(ui, hint);
        let empty = note(ui, &[title, hint]);
        ui.add(list, empty);
    } else {
        ui.add(list, grid);
    }
    // nothing matches: say so, and offer what was typed as a new server
    let none = parts::heading(ui, "No server matches");
    let offer = parts::button_icon(ui, "plus", "Add it", parts::Kind::Plain, move |ui| {
        let typed = ui.get_text(search).trim().to_string();
        add_server_dialog(ui, &typed);
    });
    let nothing = note(ui, &[none, offer]);
    ui.set_shown(nothing, false);
    ui.add(list, nothing);
    {
        let rows = rows.clone();
        ui.listen(search, Prop::Text, move |ui, f| {
            let typed = ui.get_text(f).trim().to_string();
            let q = typed.to_lowercase();
            searching.set(!q.is_empty());
            ui.set_shown(clear, !q.is_empty());
            let mut first = true;
            for (row, key) in rows.iter() {
                let found = q.is_empty() || key.contains(&q);
                ui.set_shown(row.card, found);
                (row.arrange)(ui);
                // what Enter would join
                ui.toggle_class(row.card, "srv-first", !q.is_empty() && found && first);
                first &= !found;
            }
            let empty = !q.is_empty() && first && !rows.is_empty();
            ui.set_shown(nothing, empty);
            ui.set_shown(offer, typed.contains('.') && !typed.contains(char::is_whitespace));
        });
    }
    {
        let rows = rows.clone();
        ui.on_key_pressed(search, move |ui, e| match e.key {
            KeyCode::Escape if !ui.get_text(search).is_empty() => {
                e.consume();
                ui.set_text(search, "");
            }
            KeyCode::Enter if !ui.get_text(search).trim().is_empty() => {
                e.consume();
                if let Some((row, _)) = rows.iter().find(|(r, _)| ui.is_visible(r.card)) {
                    ui.fire(row.join);
                }
            }
            _ => {}
        });
    }
    {
        let refreshers = refreshers.clone();
        ui.on_action(refresh_all, move |ui, _| {
            let all = refreshers.borrow().clone();
            for f in all {
                f(ui);
            }
        });
    }
    // room around the cards inside the pane, so a lifted one and its shadow are never cut off; the pane reaches
    // out by the same amount and the cards stay in line with the toolbar
    ui.set_padding(list, ROOM);
    let scroll = ui.scroll_pane(Some(list));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.set_vbar_policy(scroll, ScrollPolicy::Never);
    ui.set_vgrow(scroll, Priority::Always);
    ui.set_margin(scroll, (-ROOM, -ROOM, -ROOM, -ROOM));
    show_body(app, ui, toolbar, scroll);
}

/// The part of the page below the tabs.
const TAB_BODY: &str = "srv-tab-body";

/// Puts the page up. After a tab click only what is below the tabs moves: the last tab's body leaves as the new one
/// comes in, and the bar with the tabs stays where it is.
fn show_body(app: &Rc<App>, ui: &mut Ui, toolbar: NodeId, body: NodeId) {
    let way = parts::turn();
    // the last tab's body, taken out of its page before that page is freed
    let old = way.and_then(|_| app.page_body(ui, TAB_BODY));
    ui.add_class(body, TAB_BODY);
    let holder = ui.stack(&[body]);
    ui.set_vgrow(holder, Priority::Always);
    if let Some(old) = old {
        ui.set_mouse_transparent(old, true);
        ui.set_children(holder, &[body, old]);
    }
    let page = ui.vbox(14.0, &[toolbar, holder]);
    ui.add_class(page, "page");
    match way {
        Some(way) => {
            app.set_content_turned(ui, page);
            crate::shell::motion::turn(ui, old, body, way);
        }
        None => app.set_content(ui, page),
    }
    app.shell().top_bar.set_own_search(ui, true);
}

/// A message in the middle of an empty list, on its own glass so it stays readable over the place.
fn note(ui: &mut Ui, children: &[NodeId]) -> NodeId {
    let card = ui.vbox(12.0, children);
    ui.set_alignment(card, Pos::Center);
    ui.add_classes(card, &["frost", "srv-note"]);
    ui.set_max_width(card, USE_PREF_SIZE);
    let holder = ui.vbox(0.0, &[card]);
    ui.set_alignment(holder, Pos::TopCenter);
    ui.set_padding(holder, (24.0, 0.0, 0.0, 0.0));
    holder
}

fn show_favourites(app: &Rc<App>, ui: &mut Ui) {
    show_filter(app, ui, "favourites");
}

fn show_discover(app: &Rc<App>, ui: &mut Ui) {
    show_filter(app, ui, "discover");
}

/// The page again, on the tab it was on.
fn reload(ui: &mut Ui) {
    crate::app::app().rerun_current_page(ui);
}

/// Space inside the list's scroll pane for a lifted card.
const ROOM: f64 = 14.0;

/// Two equal columns (one when the window is very narrow).
fn two_columns(ui: &mut Ui) -> NodeId {
    let gap = 8.0;
    let grid = ui.flow(gap, gap, &[]);
    let fit = move |ui: &mut Ui, g: NodeId| {
        let width = ui.width(g);
        if width <= 0.0 {
            return;
        }
        let columns = if width < 780.0 { 1.0 } else { 2.0 };
        let cell = ((width - gap * (columns - 1.0)) / columns).floor() - 0.5;
        for child in ui.children(g) {
            ui.set_pref_width(child, cell);
            ui.set_min_width(child, cell);
            ui.set_max_width(child, cell);
        }
    };
    ui.listen(grid, Prop::Width, fit);
    ui.listen(grid, Prop::Children, fit);
    grid
}

/// The rows on screen: node, server id, hover tooltip ("" = none).
pub type Order = Rc<RefCell<Vec<(NodeId, String, String)>>>;

// Rows on their way somewhere: the running glide and where it ends (shared, so a new drag can stop an old one).
thread_local! {
    static GLIDES: RefCell<HashMap<NodeId, (AnimationId, f64, f64)>> = RefCell::default();
}

/// How long a row takes to slide into a place.
const SLIDE_MS: f64 = 240.0;

fn stop_glide(ui: &mut Ui, node: NodeId) {
    if let Some((animation, _, _)) = GLIDES.with(|g| g.borrow_mut().remove(&node)) {
        ui.dispose_animation(animation);
    }
}

/// Eases `node` from where it is to (x, y); returns the animation when one was started.
fn glide(ui: &mut Ui, node: NodeId, x: f64, y: f64) -> Option<AnimationId> {
    let old = GLIDES.with(|g| g.borrow().get(&node).copied());
    match old {
        Some((_, to_x, to_y)) if (to_x, to_y) == (x, y) => return None,
        Some(_) => stop_glide(ui, node),
        None if (ui.translate_x(node), ui.translate_y(node)) == (x, y) => return None,
        None => {}
    }
    let animation = ui.translate(SLIDE_MS, node, (None, None), (Some(x), Some(y)));
    ui.set_interpolator(animation, EASE_OUT_VELO);
    GLIDES.with(|g| g.borrow_mut().insert(node, (animation, x, y)));
    ui.play(animation);
    Some(animation)
}

/// How much a held row grows: a few pixels, more noticeable on a small tile.
fn held_scale(width: f64) -> f64 {
    1.0 + (6.0 / width.max(1.0)).max(0.012)
}

/// Grows or shrinks a picked-up row.
fn lift(ui: &mut Ui, node: NodeId, ms: f64, to: f64) {
    let animation = ui.scale_transition(ms, node, (None, None), (Some(to), Some(to)));
    ui.set_interpolator(animation, EASE_OUT_VELO);
    ui.play(animation);
}

/// Back among the others.
fn set_down(ui: &mut Ui, row: NodeId) {
    if ui.exists(row) {
        ui.set_view_order(row, 0.0);
        ui.remove_class(row, "srv-drop");
    }
}

/// Any server list (cards, menu rows, quick tiles): the picked one follows the mouse, the others move out of its way,
/// and the drop saves the new order. The flag says the last press became a drag (buttons must not act on it then).
pub fn drag_to_reorder(ui: &mut Ui, row: NodeId, id: String, tip: &str, order: &Order) -> Rc<Cell<bool>> {
    order.borrow_mut().push((row, id.clone(), tip.to_string()));
    // Freeze the visible slots on pickup. Moving cards must never change
    // hit testing, especially between columns or while searching.
    let slots = Rc::new(RefCell::new(Vec::new()));
    let dragged: Rc<Cell<bool>> = Rc::default();
    let dragging: Rc<Cell<bool>> = Rc::default();
    {
        let (slots, order, dragged) = (slots.clone(), order.clone(), dragged.clone());
        ui.on_mouse_pressed(row, move |ui, e| {
            slots.borrow_mut().clear();
            dragged.set(false);
            if e.button != MouseButton::Primary {
                return;
            }
            for (node, _, _) in order.borrow().iter() {
                if ui.is_visible(*node) {
                    // anything still sliding from the last drop is put in its place first
                    stop_glide(ui, *node);
                    ui.set_translate_x(*node, 0.0);
                    ui.set_translate_y(*node, 0.0);
                    set_down(ui, *node);
                    let b = ui.bounds_in_scene(*node);
                    slots.borrow_mut().push((*node, b, e.scene_x, e.scene_y));
                }
            }
        });
    }
    // the slot under the pointer, else the nearest one: what the held row shows is where it goes
    let under = {
        let slots = slots.clone();
        move |x: f64, y: f64| {
            let away = |b: &Bounds| (b.x - x).max(x - b.x - b.w).max(0.0).hypot((b.y - y).max(y - b.y - b.h).max(0.0));
            slots.borrow().iter().enumerate().min_by(|a, b| away(&(a.1).1).total_cmp(&away(&(b.1).1))).map(|(i, _)| i)
        }
    };
    {
        let (dragging, dragged, slots, under) = (dragging.clone(), dragged.clone(), slots.clone(), under.clone());
        let order = order.clone();
        ui.on_mouse_dragged(row, move |ui, e| {
            if e.still_since_press {
                return;
            }
            let slots = slots.borrow();
            let Some(from) = slots.iter().position(|s| s.0 == row) else { return };
            let to = under(e.scene_x, e.scene_y).unwrap_or(from);
            if !dragging.replace(true) {
                dragged.set(true);
                ui.set_view_order(row, -1.0);
                ui.add_class(row, "srv-drop");
                ui.set_cursor(row, Cursor::Hand);
                lift(ui, row, 140.0, held_scale(slots[from].1.w));
                // nothing else reacts to the pointer passing over it
                for (node, _, tip) in order.borrow().iter() {
                    if *node != row {
                        ui.add_class(*node, "srv-still");
                    }
                    if !tip.is_empty() {
                        ui.uninstall_tooltip(*node);
                    }
                }
            }
            for (i, &(node, b, x, y)) in slots.iter().enumerate() {
                if node == row {
                    // under the mouse, but only along the list and never past it: a one-column list keeps x, a row of
                    // tiles keeps y
                    let along = |shift: f64, start: f64, size: f64, spans: &mut dyn Iterator<Item = (f64, f64)>| {
                        let (lo, hi) = spans.fold((f64::MAX, f64::MIN), |(lo, hi), (at, len)| (lo.min(at), hi.max(at + len)));
                        let (min, max) = (lo - start, hi - size - start);
                        if max - min < 1.0 { 0.0 } else { shift.clamp(min, max) }
                    };
                    ui.set_translate_x(node, along(e.scene_x - x, b.x, b.w, &mut slots.iter().map(|s| (s.1.x, s.1.w))));
                    ui.set_translate_y(node, along(e.scene_y - y, b.y, b.h, &mut slots.iter().map(|s| (s.1.y, s.1.h))));
                    continue;
                }
                let dest = if from < i && i <= to { i - 1 }
                    else if to <= i && i < from { i + 1 }
                    else { i };
                glide(ui, node, slots[dest].1.x - b.x, slots[dest].1.y - b.y);
            }
        });
    }
    let order = order.clone();
    ui.on_mouse_released(row, move |ui, e| {
        if !dragging.replace(false) {
            return;
        }
        let target = under(e.scene_x, e.scene_y).map(|i| slots.borrow()[i].0);
        for (node, _, tip) in order.borrow().iter() {
            ui.remove_class(*node, "srv-still");
            if !tip.is_empty() {
                widgets::tooltip(ui, *node, tip);
            }
        }
        // where everything is right now: after the move each one glides from there into its place
        // (centres: the held one is still a little bigger)
        let nodes: Vec<NodeId> = slots.borrow_mut().drain(..).map(|s| s.0).collect();
        let centre = |ui: &mut Ui, n: NodeId| {
            let b = ui.bounds_in_scene(n);
            (b.x + b.w / 2.0, b.y + b.h / 2.0)
        };
        let seen: Vec<(NodeId, (f64, f64))> = nodes.iter().map(|&n| (n, centre(ui, n))).collect();
        for &node in &nodes {
            stop_glide(ui, node);
            ui.set_translate_x(node, 0.0);
            ui.set_translate_y(node, 0.0);
        }
        if let Some(target) = target.filter(|n| *n != row) {
            move_saved(ui, &order, row, &id, target);
        }
        ui.layout();
        lift(ui, row, SLIDE_MS, 1.0);
        let mut landing = false;
        for (node, was) in seen {
            let now = centre(ui, node);
            ui.set_translate_x(node, was.0 - now.0);
            ui.set_translate_y(node, was.1 - now.1);
            let animation = glide(ui, node, 0.0, 0.0);
            // it stays on top until it has arrived
            if let (true, Some(animation)) = (node == row, animation) {
                ui.set_on_finished(animation, move |ui| set_down(ui, row));
                landing = true;
            }
        }
        if !landing {
            set_down(ui, row);
        }
    });
    dragged
}

/// Saves `row` at the place of `target` and moves it there on screen.
fn move_saved(ui: &mut Ui, order: &Order, row: NodeId, id: &str, target: NodeId) {
    let mut rows = order.borrow_mut();
    let Some(src) = rows.iter().position(|r| r.0 == row) else { return };
    let Some(dst) = rows.iter().position(|r| r.0 == target) else { return };
    let wanted = &rows[dst].1;
    let mut servers = store::load_servers(&layout(), velo_core::files::uuid);
    let at = |list: &[SavedServer], wanted: &str| list.iter().position(|s| s.id.as_deref() == Some(wanted));
    let (Some(from), Some(to)) = (at(&servers, id), at(&servers, wanted)) else { return };
    let moved = servers.remove(from);
    servers.insert(to, moved);
    if let Err(e) = store::save_servers(&layout(), &servers) {
        velo_system::log::info(format!("Couldn't save the servers: {e}"));
        return;
    }
    let moved = rows.remove(src);
    rows.insert(dst, moved);
    if let Some(parent) = ui.parent(row) {
        // (other things may sit around the rows: place it where the target is)
        if let Some(index) = ui.index_of(parent, target) {
            ui.insert(parent, index, row);
        }
    }
}

fn favicon(ui: &mut Ui, size: f64) -> (NodeId, NodeId) {
    let icon = ui.image_view(widgets::fallback_server_icon());
    ui.set_fit_width(icon, size);
    ui.set_fit_height(icon, size);
    ui.set_smooth(icon, false);
    let holder = ui.stack(&[icon]);
    ui.add_class(holder, "server-icon");
    ui.set_min_size(holder, size, size);
    ui.set_max_size(holder, size, size);
    widgets::round_clip(ui, holder, size, size, 20.0);
    (icon, holder)
}

/// Players over ping, right aligned; returns (box, players, ping, bars).
fn stats_box(ui: &mut Ui) -> (NodeId, NodeId, NodeId, NodeId) {
    let players = ui.label("");
    ui.add_classes(players, &["server-stat-value"]);
    ui.set_min_width(players, USE_PREF_SIZE);
    let ping = ui.label("");
    ui.add_classes(ping, &["server-stat-value", "srv-ping"]);
    ui.set_min_width(ping, USE_PREF_SIZE);
    let bars = ui.hbox(2.0, &[]);
    ui.set_alignment(bars, Pos::BottomLeft);
    for h in [3.0, 5.0, 8.0, 11.0] {
        let bar = widgets::region(ui, &["ping-bar"]);
        ui.set_min_size(bar, 2.0, h);
        ui.set_max_size(bar, 2.0, h);
        ui.add(bars, bar);
    }
    ui.set_max_size(bars, USE_PREF_SIZE, USE_PREF_SIZE);
    let ping_row = ui.hbox(7.0, &[bars, ping]);
    ui.set_alignment(ping_row, Pos::CenterRight);
    let boxed = ui.vbox(3.0, &[players, ping_row]);
    ui.set_alignment(boxed, Pos::CenterRight);
    ui.set_min_width(boxed, 96.0);
    (boxed, players, ping, bars)
}

/// A card on the page: the node, the Join button and the layout of its text (changes while searching).
struct Row {
    card: NodeId,
    join: NodeId,
    arrange: Rc<dyn Fn(&mut Ui)>,
}

fn server_row(app: &Rc<App>, ui: &mut Ui, server: &SavedServer, refreshers: &Rc<RefCell<Vec<Rc<dyn Fn(&mut Ui)>>>>, pinned: bool, searching: &Rc<Cell<bool>>) -> Row {
    // icon (join on hover) | name and MOTD (name over address when there is none, or while searching) | star, more | players and ping
    let (icon, lead) = favicon(ui, 60.0);
    let instances = data::instances(&app.env);
    let chosen: Option<Instance> = instances.iter().find(|i| i.id.is_some() && i.id == server.instance_id).cloned();

    let connect = widgets::button(ui, "", &["srv-play"]);
    let glyph = icons::icon(ui, "play", 22.0, Rgba::WHITE);
    ui.set_graphic(connect, Some(glyph));
    ui.set_min_size(connect, 60.0, 60.0);
    ui.set_max_size(connect, 60.0, 60.0);
    let tip = match &chosen {
        None => "Choose which profile to launch with first.".to_string(),
        Some(_) if app.session().is_none() => "Sign in with your Microsoft account first.".to_string(),
        Some(i) => format!("Launch {} straight into {}", data::name_of(i), name_of(server)),
    };
    ui.install_tooltip(connect, Tooltip::new(&tip));
    // over the logo, which stays in sight under a light scrim
    let lead = ui.stack(&[lead, connect]);
    ui.set_min_size(lead, 60.0, 60.0);
    ui.set_max_size(lead, 60.0, 60.0);

    let name = widgets::label(ui, &name_of(server), &["server-name"]);
    ui.set_min_width(name, 0.0);
    let address = widgets::label(ui, &server.address(), &["server-version"]);
    ui.set_min_width(address, 0.0);
    let title_row = ui.hbox(9.0, &[name, address]);
    ui.set_alignment(title_row, Pos::BaselineLeft);
    let under = widgets::label(ui, &server.address(), &["srv-address"]);
    ui.set_min_width(under, 0.0);
    let pinging = pinging_text(ui);
    let motd_flow = motd_box(ui, &[pinging]);
    // as wide as its longest line, so lines the server centred stay centred under each other
    ui.set_max_width(motd_flow, USE_PREF_SIZE);
    let info = ui.vbox(5.0, &[title_row, under, motd_flow]);
    ui.set_alignment(info, Pos::CenterLeft);
    ui.set_min_height(info, 60.0);
    ui.set_hgrow(info, Priority::Always);
    ui.set_min_width(info, 0.0);
    ui.set_pref_width(info, 0.0);
    widgets::follow_clip(ui, info, 0.0);

    // what the ping found: "motd", or "" (nothing to show under the name but the address)
    let answer = ui.label("");
    let arrange: Rc<dyn Fn(&mut Ui)> = {
        let searching = searching.clone();
        Rc::new(move |ui| {
            let motd = ui.get_text(answer) == "motd" && !searching.get();
            ui.set_shown(address, motd);
            ui.set_shown(under, !motd);
            ui.set_shown(motd_flow, motd);
        })
    };
    arrange(ui);
    {
        let arrange = arrange.clone();
        ui.listen(answer, Prop::Text, move |ui, _| arrange(ui));
    }

    let (stats, players, ping, bars) = stats_box(ui);
    let version = ui.label("");
    ui.listen(version, Prop::Text, move |ui, v| {
        let text = ui.get_text(v);
        if !text.is_empty() {
            ui.install_tooltip(stats, Tooltip::new(&text));
        }
    });

    let progress = ui.progress_bar(0.0);
    ui.set_max_width(progress, MAX);
    ui.set_shown(progress, false);
    let status = widgets::label(ui, "", &["version-tag"]);
    ui.set_text_fill(status, widgets::argb(app.theme().text));
    ui.set_shown(status, false);
    ui.set_wrap_text(status, true);

    let ping_again: Rc<dyn Fn(&mut Ui)> = {
        let server = server.clone();
        let row = PingRow { motd: motd_flow, players, ping, bars, version, icon, answer: Some((answer, stats)) };
        Rc::new(move |ui| {
            if !ui.exists(row.motd) {
                return;
            }
            let t = pinging_text(ui);
            ui.rebuild(row.motd, &[t]);
            ping_into(ui, &server, row);
        })
    };
    refreshers.borrow_mut().push(ping_again.clone());


    let more = parts::icon_button(ui, "chevron-right", "Server options", |_, _| {});
    let star = parts::icon_button(ui, "star", if pinned { "Unpin" } else { "Pin to Favourites" }, |_, _| {});
    ui.add_class(star, if pinned { "v-fav-on" } else { "srv-tool" });
    {
        let address = server.address();
        ui.on_action(star, move |ui, _| {
            toggle_favourite(&address);
            reload(ui);
        });
    }

    let options: Rc<dyn Fn(&mut Ui)> = {
        let (server, instances, again) = (server.clone(), instances.clone(), ping_again.clone());
        Rc::new(move |ui| server_options(ui, &server, &instances, pinned, connect, again.clone()))
    };
    {
        let server = server.clone();
        let options = options.clone();
        ui.on_action(connect, move |ui, _| {
            let app = crate::app::app();
            let Some(instance) = chosen.clone() else {
                options(ui);
                return;
            };
            if app.session().is_none() {
                app.ask_sign_in(ui, "Sign in to join servers.");
                return;
            }
            crate::launch::launch(&app, ui, instance, Some(server.address()), crate::launch::Widgets { trigger: connect, progress, status });
        });
    }
    let actions = ui.hbox(4.0, &[star, more]);
    ui.set_alignment(actions, Pos::CenterRight);
    ui.set_min_width(actions, USE_PREF_SIZE);
    let row = ui.hbox(12.0, &[lead, info, actions, stats]);
    ui.set_alignment(row, Pos::CenterLeft);
    let card = ui.vbox(8.0, &[row, progress, status]);
    ui.add_classes(card, &["srv-row", "server-glass"]);
    velo_ui::glass::glass::install(ui, card, 12.0);
    {
        let options = options.clone();
        ui.on_action(more, move |ui, _| options(ui));
    }
    ui.on_mouse_clicked(card, move |ui, e| {
        if e.button == MouseButton::Secondary {
            options(ui);
        } else if e.click_count == 2 {
            ui.fire(connect);
        }
    });
    ping_again(ui);
    Row { card, join: connect, arrange }
}

/// Everything you can do with one server, as a list.
fn server_options(ui: &mut Ui, server: &SavedServer, instances: &[Instance], pinned: bool, connect: NodeId, again: Rc<dyn Fn(&mut Ui)>) {
    let list = ui.vbox(2.0, &[]);
    let sheet: Rc<RefCell<Option<parts::Sheet>>> = Rc::default();
    let entry = |ui: &mut Ui, icon: &str, text: &str, mark: bool, act: Rc<dyn Fn(&mut Ui)>| {
        let lead = icons::icon(ui, icon, 17.0, Rgba::web("#cfccc5"));
        let trailing: Vec<NodeId> = if mark { vec![icons::icon(ui, "check", 15.0, Rgba::web("#f5f3ee"))] } else { Vec::new() };
        let sheet = sheet.clone();
        let close_then: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui| {
            if let Some(s) = sheet.borrow_mut().take() {
                s.close(ui);
            }
            act(ui);
        });
        let row = parts::row(ui, Some(lead), text, "", &trailing, Some(close_then));
        ui.add(list, row);
    };
    entry(ui, "play", "Join", false, Rc::new(move |ui| ui.fire(connect)));
    let address = server.address();
    entry(ui, "star", if pinned { "Remove from Favourites" } else { "Add to Favourites" }, false, {
        let address = address.clone();
        Rc::new(move |ui| {
            toggle_favourite(&address);
            reload(ui);
        })
    });
    entry(ui, "edit", "Edit server", false, {
        let server = server.clone();
        Rc::new(move |ui| {
            let now = server.clone();
            let server = server.clone();
            edit_dialog(ui, "Edit Server", &name_of(&now), &now.host, now.port, now.instance_id.as_deref(), move |ui, r| {
                let updated = SavedServer { name: Some(r.name), host: r.host, port: r.port, instance_id: r.instance_id, ..server.clone() };
                if let Err(e) = store::update_server(&layout(), &updated) {
                    velo_system::log::info(format!("Couldn't save the server: {e}"));
                }
                reload(ui);
            });
        })
    });
    entry(ui, "copy", "Copy address", false, Rc::new(move |ui| ui.set_clipboard_text(&address)));
    entry(ui, "refresh", "Refresh status", false, again);
    entry(ui, "trash", "Remove", false, {
        let server = server.clone();
        Rc::new(move |ui| {
            let mut dialog = crate::screens::dialogs::alert(ui, AlertType::Confirmation);
            dialog.title = "Remove server?".into();
            dialog.header_text = Some(format!("Remove \"{}\"?", name_of(&server)));
            dialog.content_text = Some("It's only removed from this list - you can add it again any time.".into());
            let server = server.clone();
            ui.show_alert(crate::app::app().shell().win, dialog, move |ui, result| {
                if result.is_some_and(|b| b == ButtonType::ok()) {
                    if let Err(e) = store::remove_server(&layout(), server.id.as_deref().unwrap_or("")) {
                        velo_system::log::info(format!("Couldn't remove the server: {e}"));
                    }
                    reload(ui);
                }
            });
        })
    });
    if !instances.is_empty() {
        let head = widgets::label(ui, "Launch with", &["shop-group"]);
        ui.add(list, head);
    }
    for instance in instances {
        let current = instance.id.is_some() && instance.id == server.instance_id;
        let label = format!("{}  \u{b7}  {}", data::name_of(instance), data::version_of(instance));
        let (id, server) = (instance.id.clone(), server.clone());
        entry(ui, "layers", &label, current, Rc::new(move |ui| {
            let updated = SavedServer { instance_id: id.clone(), ..server.clone() };
            if let Err(e) = store::update_server(&layout(), &updated) {
                velo_system::log::info(format!("Couldn't save the server: {e}"));
            }
            reload(ui);
        }));
    }
    let scroll = ui.scroll_pane(Some(list));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.set_max_height(scroll, 460.0);
    *sheet.borrow_mut() = Some(parts::dialog(ui, &name_of(server), scroll, 420.0));
}

#[derive(Clone, Copy)]
struct PingRow {
    motd: NodeId,
    players: NodeId,
    ping: NodeId,
    bars: NodeId,
    version: NodeId,
    icon: NodeId,
    /// A list card: (its flag for [`server_row`]'s layout, the box that explains a failed ping).
    answer: Option<(NodeId, NodeId)>,
}

fn pinging_text(ui: &mut Ui) -> NodeId {
    let text = ui.text("Pinging");
    let color = widgets::argb(crate::app::app().theme().text);
    ui.set_shape_fill(text, Some(Paint::Color(color)));
    text
}

fn paint_ping_bars(ui: &mut Ui, bars: NodeId, lit: usize, color: &str) {
    for (i, bar) in ui.children(bars).into_iter().enumerate() {
        for class in ["v-pbar-good", "v-pbar-ok", "v-pbar-bad"] {
            ui.remove_class(bar, class);
        }
        if i < lit {
            ui.add_class(bar, color);
        }
    }
}

fn ping_into(ui: &mut Ui, server: &SavedServer, row: PingRow) {
    ping_address(ui, server.host.clone(), u16::try_from(server.port).unwrap_or(25565), row, || true);
}

/// Why a ping found nothing, in the player's words.
fn ping_failure(e: &std::io::Error) -> &'static str {
    let text = e.to_string().to_ascii_lowercase();
    if text.contains("lookup") || text.contains("unresolved") || text.contains("resolve") || text.contains("name or service") {
        "Unknown host - check the address"
    } else if matches!(e.kind(), std::io::ErrorKind::TimedOut | std::io::ErrorKind::WouldBlock) {
        "No answer from the server (timed out)"
    } else {
        "Can't connect to server"
    }
}

/// Pings `host:port` into `row`; the answer is dropped when `current()` says it's stale by then.
fn ping_address(ui: &mut Ui, host: String, port: u16, row: PingRow, current: impl Fn() -> bool + 'static) {
    ui.set_text(row.players, "");
    ui.set_text(row.ping, "");
    for class in ["server-ping-good", "server-ping-ok", "server-ping-bad", "server-dim"] {
        ui.remove_class(row.ping, class);
    }
    ui.remove_class(row.players, "server-dim");
    paint_ping_bars(ui, row.bars, 0, "");
    ui.set_opacity(row.icon, 1.0);
    widgets::background(ui, move || velo_net::net::pinger::ping(&host, port).map_err(|e| ping_failure(&e)), move |ui, result| {
        if !ui.exists(row.motd) || !current() {
            return;
        }
        match result {
            Ok(p) => {
                let has = !motd::plain_text(&p.motd).trim().is_empty();
                let texts = if has { motd_lines(ui, &p.motd) } else { Vec::new() };
                ui.rebuild(row.motd, &texts);
                match row.answer {
                    Some((flag, _)) => ui.set_text(flag, if has { "motd" } else { "" }),
                    None => ui.set_shown(row.motd, has),
                }
                // the " / max" graphic first: the box sizes itself on the text change (Java also on the graphic's)
                let max = widgets::label(ui, &format!(" / {}", crate::screens::discover::grouped(i64::from(p.max_players))), &["server-stat-max"]);
                ui.set_graphic(row.players, Some(max));
                ui.set_content_display(row.players, ContentDisplay::Right);
                ui.set_graphic_text_gap(row.players, 0.0);
                ui.set_text(row.players, &crate::screens::discover::grouped(i64::from(p.online_players)));
                let ms = p.latency_millis;
                ui.set_text(row.ping, &format!("{ms} ms"));
                let (quality, lit, color) = if ms < 60 {
                    ("server-ping-good", 4, "v-pbar-good")
                } else if ms < 120 {
                    ("server-ping-ok", 3, "v-pbar-ok")
                } else {
                    ("server-ping-bad", 2, "v-pbar-bad")
                };
                ui.add_class(row.ping, quality);
                paint_ping_bars(ui, row.bars, lit, color);
                // some servers colour their version text with legacy codes
                let version = serde_json::Value::String(p.version_name.clone());
                ui.set_text(row.version, &motd::plain_text(&motd::parse(Some(&version))));
                // favicons are 64 px pixel art: decoded at full size, scaled without smoothing
                let image = p.favicon_png_base64.and_then(|b| widgets::decode_base64(&b)).and_then(|b| Image::from_bytes(&b));
                ui.set_image(row.icon, image.or_else(widgets::fallback_server_icon));
            }
            Err(why) => {
                let offline = ui.text(why);
                ui.set_shape_fill(offline, Some(Paint::Color(Rgba::web("#a59ea3"))));
                ui.set_style(offline, "-fx-font-family: 'Geist'; -fx-font-size: 13px;");
                ui.rebuild(row.motd, &[offline]);
                if let Some((flag, stats)) = row.answer {
                    ui.set_text(flag, "");
                    ui.install_tooltip(stats, Tooltip::new(why));
                }
                ui.set_text(row.players, "Offline");
                ui.set_graphic(row.players, None);
                ui.add_class(row.players, "server-dim");
                ui.set_text(row.ping, "\u{2013}");
                ui.add_class(row.ping, "server-dim");
            }
        }
    });
}

/// Width a MOTD line may take before its font shrinks.
const MOTD_WIDTH: f64 = 390.0;

fn motd_box(ui: &mut Ui, children: &[NodeId]) -> NodeId {
    let b = ui.vbox(2.0, children);
    ui.set_alignment(b, Pos::CenterLeft);
    ui.set_min_width(b, 0.0);
    b
}

/// The MOTD's two lines, each without the spaces servers pad it with; `true` = it was padded to sit in the middle.
fn motd_split(segments: &[Segment]) -> Vec<(bool, Vec<Segment>)> {
    let mut lines: Vec<Vec<Segment>> = vec![Vec::new()];
    for segment in segments {
        for (i, part) in segment.text.split('\n').enumerate() {
            if i > 0 {
                lines.push(Vec::new());
            }
            if let (false, Some(line)) = (part.is_empty(), lines.last_mut()) {
                line.push(Segment { text: part.to_string(), ..segment.clone() });
            }
        }
    }
    lines
        .into_iter()
        .take(2)
        .map(|mut line| {
            let mut padding = 0;
            while let Some(first) = line.first_mut() {
                let rest = first.text.trim_start();
                padding += first.text.chars().count() - rest.chars().count();
                first.text = rest.to_string();
                if !first.text.is_empty() {
                    break;
                }
                line.remove(0);
            }
            while let Some(last) = line.last_mut() {
                last.text.truncate(last.text.trim_end().len());
                if !last.text.is_empty() {
                    break;
                }
                line.pop();
            }
            (padding >= 2, line)
        })
        .collect()
}

/// One row per MOTD line, each segment its own styled `Text` run. In the UI font: a pixel font smears at any size that
/// is no whole multiple of its grid.
fn motd_lines(ui: &mut Ui, segments: &[Segment]) -> Vec<NodeId> {
    motd_split(segments)
        .into_iter()
        .map(|(centred, line)| {
            let chars: usize = line.iter().map(|s| s.text.chars().count()).sum();
            // the UI font is a little over half its size wide per character
            let size = (MOTD_WIDTH * 1.7 / chars.max(1) as f64).clamp(10.0, 13.0);
            let runs: Vec<NodeId> = line.iter().map(|segment| motd_run(ui, segment, size)).collect();
            let row = ui.hbox(0.0, &runs);
            ui.set_alignment(row, if centred { Pos::Center } else { Pos::CenterLeft });
            ui.set_min_height(row, 17.0);
            row
        })
        .collect()
}

fn motd_run(ui: &mut Ui, segment: &Segment, size: f64) -> NodeId {
    let text = ui.text(&segment.text);
    let argb = segment.argb_color;
    let (r, g, b) = ((argb >> 16) as u8, (argb >> 8) as u8, argb as u8);
    ui.set_shape_fill(text, Some(Paint::Color(Rgba::rgb(r, g, b))));
    // inline style, not set_font: the root's family is inherited through CSS and beats fonts set in code
    ui.set_style(
        text,
        &format!(
            "-fx-font-family: '{}'; -fx-font-size: {size:.2}px; -fx-font-weight: {}; -fx-font-style: {};",
            // only the SemiBold face is its own family; "Onest" is Regular, or SemiBold when bold
            if segment.bold { "Onest" } else { "Onest SemiBold" },
            if segment.bold { "bold" } else { "normal" },
            if segment.italic { "italic" } else { "normal" }
        ),
    );
    ui.set_underline(text, segment.underlined);
    ui.set_strikethrough(text, segment.strikethrough);
    text
}

// ---- the add / edit dialog ----

/// `ServerEditDialog.Result`.
pub struct ServerResult {
    pub name: String,
    pub host: String,
    pub port: i32,
    pub instance_id: Option<String>,
}

fn labeled(ui: &mut Ui, label: &str, control: NodeId) -> NodeId {
    let l = widgets::label(ui, label, &["field-label"]);
    ui.vbox(6.0, &[l, control])
}

/// `ServerEditDialog.show`; `done` runs only when the dialog was confirmed with an address.
pub fn edit_dialog(ui: &mut Ui, title: &str, name: &str, host: &str, port: i32, instance_id: Option<&str>, done: impl FnOnce(&mut Ui, ServerResult) + 'static) {
    let app = crate::app::app();
    let instances = data::instances(&app.env);
    let name_field = ui.text_field(name);
    ui.set_prompt_text(name_field, "Display name, e.g. My Server");
    let host_field = ui.text_field(host);
    ui.set_prompt_text(host_field, "play.example.net");
    let port_field = ui.text_field(&if port > 0 { port.to_string() } else { "25565".into() });
    ui.set_prompt_text(port_field, "25565");
    let mut labels = vec!["None - just save the address".to_string()];
    labels.extend(instances.iter().map(|i| format!("{}  (Minecraft {})", data::name_of(i), data::version_of(i))));
    let refs: Vec<&str> = labels.iter().map(String::as_str).collect();
    let instance_box = ui.combo_box(&refs);
    let selected = instances.iter().position(|i| instance_id.is_some() && i.id.as_deref() == instance_id).map_or(0, |i| i + 1);
    ui.select_index(instance_box, Some(selected));
    ui.set_hgrow(host_field, Priority::Always);
    ui.set_pref_width(port_field, 96.0);
    let address_col = labeled(ui, "Address", host_field);
    let port_col = labeled(ui, "Port", port_field);
    let address = ui.hbox(10.0, &[address_col, port_col]);
    ui.set_hgrow(address_col, Priority::Always);
    ui.set_max_width(instance_box, MAX);
    let name_col = labeled(ui, "Name", name_field);
    let with_col = labeled(ui, "Launch with", instance_box);
    let preview = live_preview(ui, host_field, port_field);
    let content = ui.vbox(18.0, &[name_col, address, preview, with_col]);
    ui.set_padding(content, (4.0, 0.0, 4.0, 0.0));
    // wide enough for a full 45-character MOTD line in the preview (MOTD_WIDTH plus the card and plate padding)
    ui.set_pref_width(content, 500.0);
    let confirm = ButtonType::new(if host.trim().is_empty() { "Add server" } else { "Save" }, 'O');
    let dialog = Dialog {
        title: title.into(),
        header_text: Some(title.into()),
        content: Some(content),
        buttons: vec![ButtonType::cancel(), confirm.clone()],
        ..Default::default()
    };
    let handle = ui.build_dialog(dialog);
    let done = RefCell::new(Some(done));
    handle.set_on_result(move |ui, result| {
        if result.as_ref() != Some(&confirm) {
            return;
        }
        let typed_host = ui.get_text(host_field);
        let typed_name = ui.get_text(name_field);
        let name = if typed_name.trim().is_empty() { typed_host.clone() } else { typed_name.trim().to_string() };
        let host = typed_host.trim().to_string();
        let port = ui.get_text(port_field).trim().parse().unwrap_or(25565);
        if host.is_empty() {
            return;
        }
        let instance_id = ui.selected_index(instance_box).filter(|i| *i > 0).and_then(|i| instances.get(i - 1)).and_then(|i| i.id.clone());
        if let Some(done) = done.borrow_mut().take() {
            done(ui, ServerResult { name, host, port, instance_id });
        }
    });
    ui.show_dialog(app.shell().win, &handle);
}

/// The server as the list will show it, filled in live while the address is typed: icon, name, version, MOTD in its
/// own colours, players and ping. Pinged (the normal status handshake) only once the address stopped changing for
/// 400 ms; an answer for an address that has since changed is dropped.
fn live_preview(ui: &mut Ui, host_field: NodeId, port_field: NodeId) -> NodeId {
    let (icon, icon_holder) = favicon(ui, 48.0);

    let name = widgets::label(ui, "", &["server-name"]);
    ui.set_min_width(name, 0.0);
    let version = widgets::label(ui, "", &["server-version"]);
    ui.set_min_width(version, 0.0);
    let info = ui.vbox(3.0, &[name, version]);
    ui.set_alignment(info, Pos::CenterLeft);
    ui.set_hgrow(info, Priority::Always);
    ui.set_min_width(info, 0.0);

    let (stats, players, ping, bars) = stats_box(ui);

    let top = ui.hbox(12.0, &[icon_holder, info, stats]);
    ui.set_alignment(top, Pos::CenterLeft);
    // the MOTD gets the whole width, on a dark plate like the game's list
    let motd_flow = motd_box(ui, &[]);
    ui.add_class(motd_flow, "srv-motd-box");
    ui.set_min_height(motd_flow, 54.0);
    let card = ui.vbox(12.0, &[top, motd_flow]);
    ui.add_class(card, "server-card");
    let preview_row = PingRow { motd: motd_flow, players, ping, bars, version, icon, answer: None };

    // host[:port] as typed (the port box wins when the host has none)
    let address = move |ui: &mut Ui| -> Option<(String, u16)> {
        let typed = ui.get_text(host_field).trim().to_string();
        let port = ui.get_text(port_field).trim().parse::<u16>().unwrap_or(25565);
        if typed.is_empty() || typed.contains(char::is_whitespace) {
            return None;
        }
        match typed.rsplit_once(':') {
            Some((h, p)) if !h.contains(':') && !h.is_empty() => p.parse::<u16>().ok().map(|p| (h.to_string(), p)),
            _ => Some((typed, port)),
        }
    };
    // what the card shows before an answer: a hint, or "Pinging"
    let idle = move |ui: &mut Ui, hint: Option<&str>, shown: &str| {
        ui.set_text(name, shown);
        ui.set_text(version, "");
        let line = match hint {
            Some(h) => {
                let t = ui.text(h);
                ui.set_shape_fill(t, Some(Paint::Color(widgets::argb(crate::app::app().theme().text))));
                ui.set_opacity(t, 0.6);
                t
            }
            None => pinging_text(ui),
        };
        ui.rebuild(motd_flow, &[line]);
        ui.set_shown(motd_flow, true);
        ui.set_text(players, "\u{2013}");
        ui.set_graphic(players, None);
        ui.set_text(ping, "\u{2013}");
        paint_ping_bars(ui, bars, 0, "");
        ui.set_image(icon, widgets::fallback_server_icon());
    };
    let generation: Rc<std::cell::Cell<u64>> = Rc::default();
    let pause = ui.pause_transition(400.0);
    {
        let generation = generation.clone();
        ui.set_on_finished(pause, move |ui| {
            if !ui.exists(motd_flow) {
                return;
            }
            let Some((host, port)) = address(ui) else {
                return;
            };
            let mine = generation.get();
            let generation = generation.clone();
            ping_address(ui, host, port, preview_row, move || generation.get() == mine);
        });
    }
    let typed = {
        let generation = generation.clone();
        move |ui: &mut Ui| {
            // a new address: any answer still on its way is stale now
            generation.set(generation.get() + 1);
            ui.stop_animation(pause);
            match address(ui) {
                None if ui.get_text(host_field).trim().is_empty() => idle(ui, Some("Type an address to see the server here"), "New server"),
                None => {
                    let shown = ui.get_text(host_field).trim().to_string();
                    idle(ui, Some("That isn't a valid address"), &shown);
                }
                Some((host, port)) => {
                    let shown = if port == 25565 { host } else { format!("{host}:{port}") };
                    idle(ui, None, &shown);
                    ui.play_from_start(pause);
                }
            }
        }
    };
    let typed = Rc::new(typed);
    for field in [host_field, port_field] {
        let typed = typed.clone();
        ui.listen(field, Prop::Text, move |ui, _| typed(ui));
    }
    typed(ui);
    card
}

// ---- joining from Discover and friends ----

/// `joinFriendServer`: the first launch target joins `address`; `trigger` shows the busy state.
pub fn join_friend_server(ui: &mut Ui, address: &str, trigger: Option<NodeId>) {
    let app = crate::app::app();
    let targets = data::ordered_launch_targets(&app.env);
    let Some(first) = targets.first() else {
        app.show_placeholder_alert(ui, "No profile yet", "Create a profile on the Home screen first - Join launches it straight into your friend's server.");
        return;
    };
    let trigger = trigger.unwrap_or_else(|| ui.button(""));
    let progress = ui.progress_bar(0.0);
    let status = ui.label("");
    crate::launch::launch(&app, ui, first.instance.clone(), Some(address.to_string()), crate::launch::Widgets { trigger, progress, status });
}

fn join_hosted_world(ui: &mut Ui, world_id: &str, version: &str, trigger: NodeId) {
    let app = crate::app::app();
    let targets = data::ordered_launch_targets(&app.env);
    if targets.is_empty() {
        app.show_placeholder_alert(ui, "No profile yet", "Create a profile on the Home screen first.");
        return;
    }
    let Some(instance) = targets.iter().map(|t| &t.instance).find(|i| data::version_of(i) == version).cloned() else {
        app.show_placeholder_alert(ui, &format!("Needs Minecraft {version}"), &format!("That world runs Minecraft {version} - make a {version} profile to join it."));
        return;
    };
    let note = serde_json::json!({"world": world_id, "at": velo_net::auth::session::now_millis()});
    let config = app.env.config();
    if let Err(e) = std::fs::create_dir_all(&config).and_then(|()| std::fs::write(config.join("pending-world-join.json"), note.to_string())) {
        app.show_placeholder_alert(ui, "Couldn't join", &e.to_string());
        return;
    }
    let progress = ui.progress_bar(0.0);
    let status = ui.label("");
    crate::launch::launch(&app, ui, instance, None, crate::launch::Widgets { trigger, progress, status });
}

/// `discoverJoiner`.
pub fn joiner() -> Rc<crate::screens::discover::Joiner> {
    Rc::new(crate::screens::discover::Joiner {
        server: Rc::new(|ui, address, trigger| join_friend_server(ui, address, Some(trigger))),
        world: Rc::new(join_hosted_world),
    })
}
