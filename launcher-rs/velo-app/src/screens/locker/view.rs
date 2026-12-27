//! `ui/CosmeticsView` and `LauncherApp.showCosmetics` / `showSkins` / `refreshOwned`: the Locker. You in 3D on the
//! left wearing the selection (loadouts under it), the kinds as a list, and the slot's items on the right - hover to
//! preview, click to wear, right-click for a menu.
//! Not ported: `KillFxSound` (the kill effect's sound and its "Play with sound" button).

use super::loadouts::{self, Loadout};
use super::{cape_import, name_preview, name_style_editor, skins_section};
use crate::app::{app, App};
use crate::screens::store::{art, item_pages, kill_fx_sound, tiles};
use crate::screens::parts::{self, Kind};
use crate::screens::{categories, cosmetic_ui, kit, skeleton_more};
use crate::shell::{scroll_keeper, stage, toasts};
use crate::{res, widgets};
use std::cell::{Cell, RefCell};
use std::collections::HashSet;
use std::rc::Rc;
use velo_core::data::{auras, cape_library, cloak_uploads, emotes, kill_fx, name_style_setting, pets, shields, skin_library, store_items, wear, wings};
use velo_core::shared::fx_colors;
use velo_ui::prelude::*;
use velo_ui::value::Paint;
use velo_ui::wings3d::{Motion, Wings3D};
use velo_ui::{aura_fx, emote_figure, skin3d, ui_sounds};

/// An aura's settings the preview reads every frame.
type Live = Rc<Cell<fx_colors::Settings>>;

#[derive(Clone, Copy, PartialEq, Eq, Debug, PartialOrd, Ord, Default)]
pub enum Slot {
    Skin,
    #[default]
    Cape,
    Wings,
    Aura,
    Name,
    Emotes,
    KillFx,
    Headwear,
    Wear,
    Pets,
    Shield,
    Badge,
}

const MOTIONS: [&str; 6] = ["Idle", "Walk", "Fly", "Glide", "Sneak", "Swim"];
const MOTION_VALUES: [Motion; 6] = [Motion::Idle, Motion::Walk, Motion::Fly, Motion::Glide, Motion::Sneak, Motion::Swim];
/// The controls under the figure.
const DOCK_WIDTH: f64 = 440.0;
const NONE_TONE: &str = "#8a8a95";
/// Two columns of items in the right panel.
const CELL_MIN: f64 = 150.0;

/// The Java class's static fields.
struct State {
    slot: Slot,
    /// -1 / 1: the next build slides its panel in from above / below.
    pending_slide: i32,
    selected_cape: Option<String>,
    equip_requested: bool,
    menu_requested: Option<(f64, f64)>,
    equip_now: bool,
    menu_now: Option<(f64, f64)>,
    live: Option<(NodeId, NodeId)>,
    /// What the mouse is over in the catalog; "" = the "none" cell (cloaks have none: their preview is the worn one).
    selected_wings: Option<String>,
    selected_aura: Option<String>,
    selected_killfx: Option<String>,
    /// The next play of the preview has its sound, and the card on stage.
    killfx_sound: bool,
    killfx_card: Option<NodeId>,
    wear_slot: &'static str,
    selected_wear: Option<String>,
    selected_emote: Option<String>,
    wheel_slot: usize,
    selected_skin: Option<String>,
    cape_filter: usize,
    /// 0 Velo Cloaks, 1 My Uploads, 2 Community.
    cape_tab: usize,
    /// Your uploads from the server (None = load them), and Community for "sort|query".
    uploads: Option<Vec<cloak_uploads::Upload>>,
    uploads_loading: bool,
    community: Option<(String, Vec<cloak_uploads::Community>)>,
    community_loading: bool,
    community_error: Option<String>,
    community_sort: &'static str,
    community_query: String,
    search_field: Option<NodeId>,
    search_focus: bool,
    motion: usize,
    full_look: bool,
    /// The last few 3D previews (access order), so a rebuild doesn't drop back to the placeholder.
    viewers: Vec<(String, NodeId, Option<Wings3D>, Option<Live>)>,
    /// The card's settings sheet is open: it stays so while you browse.
    customize_open: bool,
    /// The wings and aura of the preview on screen: the sliders move them live.
    wings_model: Option<Wings3D>,
    aura_live: Option<Live>,
    selected_pet: Option<String>,
    selected_shield: Option<String>,
    skin_copy_checked: HashSet<String>,
}

impl Default for State {
    fn default() -> State {
        State {
            customize_open: false,
            slot: Slot::Cape,
            pending_slide: 0,
            selected_cape: None,
            equip_requested: false,
            menu_requested: None,
            equip_now: false,
            menu_now: None,
            live: None,
            selected_wings: None,
            selected_aura: None,
            selected_killfx: None,
            killfx_sound: false,
            killfx_card: None,
            wear_slot: "head",
            selected_wear: None,
            selected_emote: None,
            wheel_slot: 0,
            selected_skin: None,
            cape_filter: 0,
            cape_tab: 0,
            uploads: None,
            uploads_loading: false,
            community: None,
            community_loading: false,
            community_error: None,
            community_sort: "new",
            community_query: String::new(),
            search_field: None,
            search_focus: false,
            motion: 0,
            full_look: true,
            viewers: Vec::new(),
            wings_model: None,
            aura_live: None,
            selected_pet: None,
            selected_shield: None,
            skin_copy_checked: HashSet::new(),
        }
    }
}

thread_local! {
    static STATE: RefCell<State> = RefCell::default();
    /// The top-bar search (lower case): cells whose name doesn't contain it are hidden.
    static QUERY: RefCell<String> = const { RefCell::new(String::new()) };
}

fn searching() -> bool {
    QUERY.with(|q| !q.borrow().is_empty())
}

fn hit(name: &str) -> bool {
    QUERY.with(|q| {
        let q = q.borrow();
        q.is_empty() || name.to_lowercase().contains(q.as_str())
    })
}

fn with<R>(f: impl FnOnce(&mut State) -> R) -> R {
    STATE.with(|s| f(&mut s.borrow_mut()))
}

pub fn show_tab(slot: Slot) {
    categories::choose("locker", None);
    with(|s| s.slot = slot);
}

fn slot() -> Slot {
    with(|s| s.slot)
}

/// `installLoadoutSync`: keeps the worn loadout in step with every change, wherever it's made - from launcher start.
pub fn install_loadout_sync(ui: &mut Ui) {
    thread_local! {
        static INSTALLED: Cell<bool> = const { Cell::new(false) };
    }
    if INSTALLED.with(|i| i.replace(true)) {
        return;
    }
    let ui_thread = std::thread::current().id();
    let listener = |ui: &mut Ui, skin: bool| {
        let handle = std::sync::Arc::new(std::sync::Mutex::new(ui.handle()));
        move || {
            let run = move || if skin { loadouts::skin_changed() } else { loadouts::sync_active() };
            if std::thread::current().id() == ui_thread {
                run();
            } else {
                handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |_| run());
            }
        }
    };
    wings::SETTINGS_LISTENERS.add(listener(ui, false));
    auras::SETTINGS_LISTENERS.add(listener(ui, false));
    cape_library::EQUIP_LISTENERS.add(listener(ui, false));
    wear::LISTENERS.add(listener(ui, false));
    kill_fx::LISTENERS.add(listener(ui, false));
    pets::LISTENERS.add(listener(ui, false));
    shields::LISTENERS.add(listener(ui, false));
    skin_library::LISTENERS.add(listener(ui, true));
}

/// `CosmeticsView.syncActiveLoadout`.
pub fn sync_active_loadout() {
    loadouts::sync_active();
}

// ---- LauncherApp ----

pub fn show(app_: &Rc<App>, ui: &mut Ui) {
    app_.set_current_page(show);
    // already on show: update what changed instead of building the page (and the figure) again
    if let Some(kept) = staged(ui).filter(|_| stage::world()) {
        app_.set_active_page(ui, "locker");
        return update(ui, kept);
    }
    let page = build(ui);
    app_.set_active_page(ui, "locker");
    app_.set_content(ui, page);
    bar_tools(app_, ui, page);
    // the server's wings catalog, and the page again if it changed
    let env = app_.env.clone();
    let page = app_.current_page_token();
    widgets::background(ui, move || wings::refresh(&env), move |ui, changed| {
        if changed {
            super::super::store::art::forget_wings();
            app().rerun_if_still_on(ui, &page);
        }
    });
    refresh_owned(ui);
}

pub fn show_skins(app_: &Rc<App>, ui: &mut Ui) {
    show_tab(Slot::Skin);
    show(app_, ui);
}

/// Fetches what you own again and shows the page again if it changed and you're still on it.
pub fn refresh_owned(ui: &mut Ui) {
    let store = app().net.store.clone();
    let env = app().env.clone();
    let before = store.owned();
    let loaded_before = store.wallet_loaded();
    // whatever page is open now (Java captures `currentPage`), not only the Locker: a wallet that arrives on connect
    // also redraws the Store
    let page = app().current_page_token();
    widgets::background(
        ui,
        move || {
            if store.wallet().is_err() {
                return false;
            }
            store_items::restore_missing(&env);
            if !loaded_before || store.owned() != before {
                // the catalog lists owned testing items too
                wings::refresh(&env);
                return true;
            }
            false
        },
        move |ui, changed| {
            if changed {
                app().rerun_if_still_on(ui, &page);
            }
        },
    );
}

/// Detaches the cached previews so a page that goes away doesn't take them along.
fn release_viewers(ui: &mut Ui) {
    for (_, node, ..) in with(|s| s.viewers.clone()) {
        if let Some(parent) = ui.parent(node) {
            ui.remove(parent, node);
        }
    }
}

/// `CosmeticsView.build(owner, host)`.
pub fn build(ui: &mut Ui) -> NodeId {
    install_loadout_sync(ui);
    release_viewers(ui);
    let page = ui.stack(&[]);
    let first = content(ui, page);
    ui.add(page, first);
    if stage::world() {
        ui.add_class(page, "v-staged");
    }
    ui.listen(page, Prop::Scene, move |ui, p| {
        if ui.window_of(p).is_none() {
            release_viewers(ui);
        }
    });
    ensure_wallet(ui, page);
    page
}

/// The parts of the page in the place that stay while it updates: the figure and the glass panels are never built
/// again, so nothing flickers and you do not jump when something is picked or worn.
#[derive(Clone)]
struct Staged {
    page: NodeId,
    /// holds the category list
    rail: NodeId,
    /// what the list shows now (see `rail_key`)
    rail_key: String,
    catalog: NodeId,
    slot: Slot,
    middle: NodeId,
    holder: NodeId,
    /// Full look / only
    bottom: NodeId,
    /// the name over your head; true = the Name style one
    tag: Option<(NodeId, bool)>,
}

thread_local! {
    static STAGED: RefCell<Option<Staged>> = const { RefCell::new(None) };
}

/// The Locker page in the place, while it is the page on show.
fn staged(ui: &Ui) -> Option<Staged> {
    let content = app().content();
    STAGED.with(|s| s.borrow().clone()).filter(|s| ui.exists(s.page) && ui.parent(s.page) == Some(content) && ui.children(content).first() == Some(&s.page))
}

/// The list's next build starts at the top.
fn to_top(ui: &mut Ui, page: NodeId) {
    scroll_keeper::reset(ui, page);
    if let Some(s) = staged(ui) {
        scroll_keeper::reset(ui, s.catalog);
    }
}

/// `refresh`: the page built again in place, keeping its scroll positions.
fn refresh(ui: &mut Ui, page: NodeId) {
    if !ui.exists(page) {
        return;
    }
    if let Some(kept) = staged(ui).filter(|s| s.page == page) {
        return update(ui, kept);
    }
    release_viewers(ui);
    let next = content(ui, page);
    kit::keep_scroll_set(ui, page, next);
}

/// What you own comes from the server - fetch it once, then redraw.
fn ensure_wallet(ui: &mut Ui, page: NodeId) {
    let store = app().net.store.clone();
    if store.wallet_loaded() {
        return;
    }
    widgets::background(ui, move || store.wallet().is_ok(), move |ui, ok| {
        if ok {
            refresh(ui, page);
        }
    });
}

/// The search and the upload button in the top bar. Typing waits a moment, then redraws the open panel.
fn bar_tools(app_: &Rc<App>, ui: &mut Ui, page: NodeId) {
    let (search_box, field) = parts::search(ui, "Search", |_, _| {});
    ui.set_pref_width(search_box, 200.0);
    let current = QUERY.with(|q| q.borrow().clone());
    ui.set_text(field, &current);
    let pause = ui.pause_transition(220.0);
    ui.set_on_finished(pause, move |ui| {
        if !ui.exists(field) {
            return;
        }
        let typed = ui.get_text(field).trim().to_lowercase();
        if QUERY.with(|q| *q.borrow() == typed) {
            return;
        }
        QUERY.with(|q| *q.borrow_mut() = typed);
        refresh(ui, page);
    });
    ui.listen(field, Prop::Text, move |ui, _| ui.play_from_start(pause));
    parts::page_tools(ui, &[search_box]);
    app_.shell().top_bar.set_own_search(ui, true);
}

/// "Surprise me": a random look from what you own, worn at once.
fn surprise(ui: &mut Ui, page: NodeId) {
    let env = app().env.clone();
    let mut seed = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(1, |d| d.as_nanos() as u64) | 1;
    let mut next = move |n: usize| {
        seed ^= seed << 13;
        seed ^= seed >> 7;
        seed ^= seed << 17;
        (seed % n.max(1) as u64) as usize
    };
    let mut look = Loadout::current("");
    let capes: Vec<_> = cape_library::list_all(&env).into_iter().filter(|c| !cloak_uploads::is_community(c)).collect();
    // a pick of None sometimes, so not everything is always on
    look.cape = (!capes.is_empty() && next(10) < 9).then(|| capes[next(capes.len())].id.clone());
    let wing = owned_wings();
    look.wings = (!wing.is_empty() && next(2) == 0).then(|| wing[next(wing.len())].id.clone());
    look.wings_settings = None;
    let aura = owned_auras();
    look.aura = (!aura.is_empty() && next(10) < 8).then(|| aura[next(aura.len())].id.clone());
    look.aura_settings = None;
    let kill: Vec<_> = kill_fx::all(&env).into_iter().filter(|k| kill_fx::owns(&k.id)).collect();
    look.kill_fx = Some(if kill.is_empty() { String::new() } else { kill[next(kill.len())].id.clone() });
    // one hat of any kind, and each body slot more often than not
    let owned: Vec<_> = wear::all(&env).into_iter().filter(|w| wear::owns(&w.id) && !retired_fx(&w.id)).collect();
    let mut worn = std::collections::BTreeMap::new();
    let hats: Vec<_> = owned.iter().filter(|w| wear::headwear(&w.slot)).collect();
    if !hats.is_empty() && next(10) < 9 {
        let hat = hats[next(hats.len())];
        worn.insert(hat.slot.to_string(), hat.id.clone());
    }
    for slot in wear::SLOTS.iter().filter(|s| !wear::headwear(s)) {
        let here: Vec<_> = owned.iter().filter(|w| w.slot == *slot).collect();
        if !here.is_empty() && next(3) < 2 {
            worn.insert(slot.to_string(), here[next(here.len())].id.clone());
        }
    }
    // their own colours and placement, not a reset
    let (mut colors, mut offsets, mut depths) = Default::default();
    for id in worn.values() {
        let keep: [(&mut std::collections::BTreeMap<String, i32>, i32); 3] =
            [(&mut colors, wear::color(&env, id)), (&mut offsets, wear::offset(&env, id)), (&mut depths, wear::depth(&env, id))];
        for (map, value) in keep {
            map.insert(id.clone(), value);
        }
    }
    look.wear = Some(worn);
    look.wear_colors = Some(colors);
    look.wear_offsets = Some(offsets);
    look.wear_depths = Some(depths);
    let pet: Vec<_> = pets::store_pets(&env).into_iter().filter(|p| pets::owns(p.pet.id)).collect();
    let pet = if pet.is_empty() || next(4) == 0 { String::new() } else { pet[next(pet.len())].pet.id.to_string() };
    let shield: Vec<_> = shields::all(&env).into_iter().filter(|s| shields::owns(&s.id)).collect();
    let shield = if shield.is_empty() { String::new() } else { shield[next(shield.len())].id.to_string() };
    look.extras = Some([("pet".to_string(), pet), ("shield".to_string(), shield)].into());
    // the skin and name style are who you are: they stay
    look.skin = None;
    look.name_style = None;
    look.name_style_on = None;
    loadouts::set_active("");
    look.wear(ui);
    toasts::show(ui, page, "check", "#3DDC97", "Random look on");
    refresh(ui, page);
}

thread_local! {
    /// set when the next kill effect on the figure plays with its sound
    static KILL_SOUND: Rc<Cell<bool>> = Rc::default();
}

/// The wings in whichever preview is up.
fn wings_model() -> Option<Wings3D> {
    if stage::world() {
        stage::wings()
    } else {
        with(|s| s.wings_model.clone())
    }
}

/// What a build starts from: the clicks it has to act on, and the tab.
fn begin() -> Slot {
    let current = with(|s| {
        s.equip_now = s.equip_requested;
        s.menu_now = s.menu_requested.take();
        s.equip_requested = false;
        s.live = None;
        s.slot
    });
    if !matches!(current, Slot::Headwear | Slot::Wear) {
        // the try-on of headwear and bodywear only lives in their own tabs
        wear::clear_preview();
    }
    current
}

/// The open tab's items.
/// What the card under the figure is about, filled in while the panel is built.
struct Chosen {
    name: String,
    equipped: bool,
    toggle: Option<Action>,
}

thread_local! {
    static CHOSEN: RefCell<Option<Chosen>> = const { RefCell::new(None) };
    static SHEET: Cell<Option<NodeId>> = const { Cell::new(None) };
}

/// The chosen item's settings: in the card under the figure, in the list where there is no figure card.
fn settings_place(ui: &mut Ui, content: NodeId, settings: NodeId) {
    if stage::world() {
        SHEET.with(|s| s.set(Some(settings)));
    } else {
        ui.add(content, settings);
    }
}

fn panel_for(ui: &mut Ui, page: NodeId, current: Slot, player: Option<&str>) -> NodeId {
    CHOSEN.with(|c| *c.borrow_mut() = None);
    SHEET.with(|s| s.set(None));
    let panel = match current {
        Slot::Skin => skins_panel(ui, page),
        Slot::Cape => capes_panel(ui, page),
        Slot::Wings => wings_panel(ui, page),
        Slot::Aura => auras_panel(ui, page),
        Slot::Name => name_style_editor::panel(ui, player),
        Slot::Emotes => emotes_panel(ui, page),
        Slot::KillFx => kill_fx_panel(ui, page),
        Slot::Headwear => wear_panel(ui, page, true),
        Slot::Wear => wear_panel(ui, page, false),
        Slot::Pets => pets_panel(ui, page),
        Slot::Shield => shields_panel(ui, page),
        Slot::Badge => badge_panel(ui, page),
    };
    let slide = with(|s| std::mem::take(&mut s.pending_slide));
    // the staged page already slides its items in sideways: a second fade on top blanks them for a frame
    if slide != 0 && !stage::world() {
        slide_in(ui, panel, slide);
    }
    panel
}

fn content(ui: &mut Ui, page: NodeId) -> NodeId {
    let current = begin();
    let slots = slots_grid(ui, page);
    let player = app().session().map(|s| s.username);
    let panel = panel_for(ui, page, current, player.as_deref());
    if stage::world() {
        return world_page(ui, page, slots, panel, player.as_deref());
    }
    let stage = if current == Slot::Name { name_style_editor::stage(ui, player.as_deref()) } else { self::stage(ui, page) };
    // Categories, dressing room, inventory.
    ui.set_vgrow(stage, Priority::Always);
    ui.set_hgrow(stage, Priority::Never);
    ui.set_min_height(stage, 220.0);
    let loadouts = loadouts_card(ui, page);
    ui.set_min_height(loadouts, USE_PREF_SIZE);
    let left = ui.vbox(14.0, &[stage, loadouts]);
    ui.set_min_width(left, 270.0);
    ui.set_pref_width(left, 420.0);
    ui.set_hgrow(left, Priority::Always);
    ui.set_vgrow(panel, Priority::Always);
    ui.set_max_width(panel, MAX);
    let catalog = ui.vbox(0.0, &[panel]);
    ui.add_class(catalog, "locker-items");
    ui.set_padding(catalog, (14.0, 12.0, 8.0, 14.0));
    ui.set_vgrow(panel, Priority::Always);
    let categories = ui.scroll_pane(Some(slots));
    ui.set_hbar_policy(categories, ScrollPolicy::Never);
    ui.set_fit_to_width(categories, true);
    ui.add_class(categories, "shop-rail-scroll");
    ui.set_min_width(categories, 196.0);
    ui.set_pref_width(categories, 196.0);
    ui.set_max_width(categories, 196.0);
    ui.set_min_width(catalog, 380.0);
    ui.set_pref_width(catalog, 440.0);
    ui.set_max_width(catalog, 500.0);
    ui.set_min_width(panel, 0.0);
    let body = ui.hbox(14.0, &[categories, left, catalog]);
    ui.add_classes(body, &["page", "v-locker"]);
    ui.set_vgrow(body, Priority::Always);
    body
}

/// Everything the category list shows: it is only built again when this changes.
fn rail_key() -> String {
    let env = app().env.clone();
    let worn: Vec<Option<String>> = wear::SLOTS.iter().map(|s| wear::equipped(&env, s)).collect();
    let wheel: Vec<Option<String>> = (0..emotes::SLOTS).map(|i| emotes::slot(&env, i)).collect();
    format!(
        "{:?}|{:?}|{:?}|{:?}|{:?}|{}|{}|{:?}|{worn:?}|{:?}|{:?}|{:?}|{wheel:?}|{:?}|{:?}|{}",
        slot(),
        cape_library::equipped_cape_id(&env),
        wings::equipped(&env),
        auras::equipped(&env),
        app().session().map(|s| s.username),
        name_style_setting::enabled(&env),
        name_style_setting::style(&env).effect.label(),
        kill_fx::equipped(&env),
        pets::equipped(&env),
        shields::equipped(&env),
        widgets::worn_badges(app().net.store.is_plus_cached()),
        kill_fx::equipped(&env).map(|id| kill_fx::color(&env, &id)),
        categories::chosen("locker"),
        app().net.store.owned().len(),
    )
}

fn categories(ui: &mut Ui, slots: NodeId) -> NodeId {
    let categories = ui.scroll_pane(Some(slots));
    ui.set_hbar_policy(categories, ScrollPolicy::Never);
    ui.set_fit_to_width(categories, true);
    ui.add_class(categories, "shop-rail-scroll");
    ui.set_min_height(categories, 0.0);
    ui.set_max_height(categories, USE_PREF_SIZE);
    categories
}

/// The panel's content: the items, under the name lines on the Name style tab.
fn catalog_inner(ui: &mut Ui, panel: NodeId, current: Slot, player: Option<&str>) -> NodeId {
    ui.set_max_width(panel, MAX);
    ui.set_min_width(panel, 0.0);
    let inner = if current == Slot::Name {
        let lines = name_style_editor::lines(ui, player);
        // on the same left edge as the lines above it
        ui.set_padding(panel, 0.0);
        ui.set_vgrow(panel, Priority::Always);
        ui.vbox(14.0, &[lines, panel])
    } else {
        panel
    };
    ui.set_vgrow(inner, Priority::Always);
    inner
}

/// The kinds and the items float over the place; you stand between them wearing the selection.
fn world_page(ui: &mut Ui, page: NodeId, slots: NodeId, panel: NodeId, player: Option<&str>) -> NodeId {
    let current = slot();
    let list = categories(ui, slots);
    let panel_box = ui.vbox(0.0, &[list]);
    ui.set_padding(panel_box, 8.0);
    ui.add_class(panel_box, "v-float");
    ui.set_min_height(panel_box, 0.0);
    ui.set_max_height(panel_box, USE_PREF_SIZE);
    let rail = ui.vbox(0.0, &[panel_box]);
    ui.set_min_width(rail, 224.0);
    ui.set_pref_width(rail, 224.0);
    ui.set_max_width(rail, 224.0);
    ui.set_pick_on_bounds(rail, false);

    ui.add_class(rail, "v-from-left");
    let (middle, holder) = stage::new(ui, stage::Kind::Locker);
    let bottom = ui.vbox(8.0, &[]);
    ui.set_alignment(bottom, Pos::BottomCenter);
    ui.set_pick_on_bounds(bottom, false);
    ui.set_max_height(bottom, USE_PREF_SIZE);
    ui.set_child_alignment(bottom, Pos::BottomCenter);
    ui.add_class(bottom, "v-from-below");
    ui.add(middle, bottom);

    let inner = catalog_inner(ui, panel, current, player);
    let catalog = ui.vbox(0.0, &[inner]);
    ui.add_classes(catalog, &["locker-items", "v-float", "v-from-right"]);
    ui.set_padding(catalog, 14.0);
    ui.set_min_width(catalog, 360.0);
    ui.set_pref_width(catalog, 420.0);
    ui.set_max_width(catalog, 420.0);
    let body = ui.hbox(14.0, &[rail, middle, catalog]);
    ui.add_classes(body, &["page", "v-locker", "v-staged"]);
    ui.set_vgrow(body, Priority::Always);

    let mut kept = Staged { page, rail: panel_box, rail_key: rail_key(), catalog, slot: current, middle, holder, bottom, tag: None };
    world_stage(ui, &mut kept, player);
    STAGED.with(|s| *s.borrow_mut() = Some(kept));
    body
}

/// The same page after a click: only the list, the items and the few controls change.
fn update(ui: &mut Ui, mut kept: Staged) {
    let current = begin();
    let player = app().session().map(|s| s.username);
    let key = rail_key();
    if key != kept.rail_key {
        let slots = slots_grid(ui, kept.page);
        let list = categories(ui, slots);
        kit::keep_scroll_set(ui, kept.rail, list);
        kept.rail_key = key;
    }
    let panel = panel_for(ui, kept.page, current, player.as_deref());
    let inner = catalog_inner(ui, panel, current, player.as_deref());
    if current == kept.slot {
        kit::keep_scroll_set(ui, kept.catalog, inner);
    } else {
        ui.rebuild(kept.catalog, &[inner]);
        velo_ui::glass::glass::apply_now(ui, inner);
        let way = if current < kept.slot { -1.0 } else { 1.0 };
        crate::shell::motion::slide_in_painted(ui, inner, 26.0 * way, |_| {});
    }
    kept.slot = current;
    world_stage(ui, &mut kept, player.as_deref());
    STAGED.with(|s| *s.borrow_mut() = Some(kept));
}

/// Over the middle: your name tag, what you're looking at, and the few controls.
fn world_stage(ui: &mut Ui, kept: &mut Staged, player: Option<&str>) {
    let current = slot();
    let (page, middle, holder, bottom) = (kept.page, kept.middle, kept.holder, kept.bottom);
    let named = current == Slot::Name;
    // the tag stays where it floats; only the Name style one is drawn again (it shows the style)
    let tag = match kept.tag {
        Some((tag, false)) if !named && ui.exists(tag) => Some(tag),
        old => {
            let tag = if named {
                let tag = name_style_editor::head_tag(ui, player);
                ui.set_child_alignment(tag, Pos::TopCenter);
                ui.set_margin(tag, (64.0, 0.0, 0.0, 0.0));
                ui.add(middle, tag);
                Some(tag)
            } else {
                stage::tag(ui, middle)
            };
            if let Some((old, _)) = old.filter(|o| ui.exists(o.0)) {
                if let Some(tag) = tag {
                    let (x, y) = (ui.translate_x(old), ui.translate_y(old));
                    ui.set_translate_x(tag, x);
                    ui.set_translate_y(tag, y);
                }
                ui.remove(middle, old);
                ui.dispose(old);
            }
            tag
        }
    };
    kept.tag = tag.map(|t| (t, named));
    // the right-click menus take their window from here
    with(|s| s.live = Some((holder, bottom)));

    let only = match current {
        Slot::Cape => Some("Cloak only"),
        Slot::Wings => Some("Wings only"),
        Slot::Aura => Some("Aura only"),
        Slot::Skin | Slot::Name | Slot::Badge => Some("Skin only"),
        Slot::Headwear => Some("Headwear"),
        Slot::Wear => Some("Bodywear"),
        Slot::Emotes | Slot::KillFx | Slot::Pets | Slot::Shield => None,
    };
    let toggle = only.filter(|_| stage::signed_in()).map(|only| {
        let full = with(|s| s.full_look);
        let toggle = parts::segmented(ui, &[("full", "Full look"), ("only", only)], if full { "full" } else { "only" }, move |ui, id| {
            let full = id == "full";
            if with(|s| std::mem::replace(&mut s.full_look, full)) != full {
                refresh(ui, page);
            }
        });
        stretch_segments(ui, toggle);
        toggle
    });

    let look = world_look();
    let pose = motion_chips(ui);
    stretch_segments(ui, pose);
    let mut under: Vec<NodeId> = Vec::new();
    if !stage::signed_in() {
        under.push(muted(ui, "Sign in to see everything on your own skin"));
    }
    under.push(item_card(ui, page, toggle, pose, look.emote.clone().map(|id| (holder, id))));
    ui.rebuild(bottom, &under);
    stage::wear(ui, holder, tag, look);
}

/// Under the figure, like the Store's card: what you picked, its button and settings, then view, pose and looks.
fn item_card(ui: &mut Ui, page: NodeId, view: Option<NodeId>, pose: NodeId, emote: Option<(NodeId, String)>) -> NodeId {
    let chosen = CHOSEN.with(|c| c.borrow_mut().take());
    let settings = SHEET.with(Cell::take);
    let block = ui.vbox(10.0, &[]);
    ui.set_alignment(block, Pos::Center);
    ui.set_padding(block, 12.0);
    ui.add_class(block, "shop-item");
    ui.set_style(block, "-fx-background-color: rgba(15,16,20,0.87); -fx-background-radius: 14;");
    ui.set_min_width(block, 0.0);
    ui.set_pref_width(block, DOCK_WIDTH);
    ui.set_max_size(block, DOCK_WIDTH, USE_PREF_SIZE);

    let sheet = settings.map(|settings| {
        let sheet = kit::page_scroll(ui, settings);
        ui.set_fit_to_width(sheet, true);
        ui.set_hbar_policy(sheet, ScrollPolicy::Never);
        ui.set_min_height(sheet, 0.0);
        ui.set_max_height(sheet, 300.0);
        ui.listen(settings, Prop::Height, move |ui, n| {
            let height = ui.height(n);
            ui.set_pref_height(sheet, height);
            ui.set_vbar_policy(sheet, if height > 300.0 { ScrollPolicy::AsNeeded } else { ScrollPolicy::Never });
        });
        ui.set_shown(sheet, with(|s| s.customize_open));
        ui.add(block, sheet);
        sheet
    });

    let mut row: Vec<NodeId> = Vec::new();
    if let Some(chosen) = chosen {
        let kind_name = match slot() {
            Slot::Skin => "Skin",
            Slot::Cape => "Cloak",
            Slot::Wings => "Wings",
            Slot::Aura => "Aura",
            Slot::Emotes => "Emote",
            Slot::KillFx => "Kill effect",
            Slot::Headwear => "Headwear",
            Slot::Wear => "Bodywear",
            Slot::Pets => "Pet",
            Slot::Shield => "Shield",
            Slot::Name => "Name",
            Slot::Badge => "Badge",
        };
        let crumb = if chosen.equipped { format!("{kind_name} \u{b7} Equipped") } else { kind_name.to_string() };
        let crumb = widgets::label(ui, &crumb, &["stage-crumb"]);
        let name = widgets::label(ui, &chosen.name, &["stage-name"]);
        ui.set_style(name, "-fx-font-size: 30px;");
        let head = ui.vbox(0.0, &[crumb, name]);
        ui.set_alignment(head, Pos::Center);
        ui.add(block, head);
        if let Some(toggle) = chosen.toggle {
            let (words, kind) = if chosen.equipped { ("Take off", Kind::Plain) } else { ("Equip", Kind::Primary) };
            let button = parts::button(ui, words, kind, move |ui| toggle(ui));
            ui.set_max_width(button, MAX);
            ui.set_hgrow(button, Priority::Always);
            row.push(button);
        }
    }
    if let Some((holder, id)) = emote {
        row.push(parts::button(ui, "Play again", Kind::Plain, move |ui| stage::play_emote(ui, holder, &id)));
    }
    if let Some(sheet) = sheet {
        let lit = "-fx-background-color: rgba(255,255,255,0.22);";
        let customize = parts::button_icon(ui, "sliders", "Customize", Kind::Plain, |_| {});
        ui.set_min_width(customize, USE_PREF_SIZE);
        ui.set_style(customize, if with(|s| s.customize_open) { lit } else { "" });
        ui.on_action(customize, move |ui, _| {
            let open = with(|s| {
                s.customize_open = !s.customize_open;
                s.customize_open
            });
            ui.set_shown(sheet, open);
            ui.set_style(customize, if open { lit } else { "" });
        });
        row.push(customize);
    }
    row.extend(loadout_buttons(ui, page, true));
    let row = ui.hbox(8.0, &row);
    ui.set_alignment(row, Pos::Center);
    ui.add(block, row);
    if let Some(view) = view {
        ui.add(block, view);
    }
    ui.add(block, pose);
    block
}

/// What the figure wears for the open tab.
fn world_look() -> stage::Look {
    let env = app().env.clone();
    let current = slot();
    let full = with(|s| s.full_look) || matches!(current, Slot::Emotes | Slot::KillFx | Slot::Pets | Slot::Shield);
    let mut look = if full { stage::Look::equipped() } else { stage::Look { pet: Some(None), ..Default::default() } };
    match current {
        Slot::Cape if !full => look.cloak = equipped_cape().map(stage::Cloak::Library),
        // nothing picked (or owned) in the tab keeps what is worn
        Slot::Wings => look.wings = Some(selected_wings_id()).filter(|id| wings::by_id(&env, id).is_some()).or(look.wings),
        Slot::Aura => look.aura = Some(selected_aura_id()).filter(|id| auras::by_id(&env, id).is_some()).or(look.aura),
        Slot::Shield => look.shield = Some(selected_shield_id()).filter(|id| !id.is_empty()),
        Slot::Pets => look.pet = Some(Some(selected_pet_id()).filter(|id| !id.is_empty())),
        Slot::Emotes => look.emote = Some(selected_emote_id()).filter(|id| !id.is_empty()),
        Slot::KillFx => {
            let id = selected_kill_fx_id();
            let sound = KILL_SOUND.with(Clone::clone);
            sound.set(with(|s| std::mem::take(&mut s.killfx_sound)));
            let kind = id.clone();
            let env = env.clone();
            look.kill = Some(stage::Kill { id, settings: Rc::new(move || kill_fx::settings(&env, &kind)), sound });
        }
        Slot::Skin => {
            let selected = with(|s| s.selected_skin.clone());
            let skin = selected.and_then(|id| skin_library::all(&env).into_iter().find(|s| s.id.as_ref() == Some(&id)));
            look.skin = skin.and_then(|s| skins_section::png_bytes(&s).map(|png| (png, s.slim)));
        }
        _ => {}
    }
    look.motion = Some(MOTION_VALUES[with(|s| s.motion)]);
    let back_slot = current == Slot::Wear && with(|s| s.wear_slot) == "back";
    look.back = matches!(current, Slot::Cape | Slot::Wings) || back_slot;
    look
}

// ---- left: slots + loadouts ----

fn equipped_cape() -> Option<cape_library::CapeEntry> {
    let env = app().env.clone();
    let id = cape_library::equipped_cape_id(&env)?;
    cape_library::list_all(&env).into_iter().find(|c| c.id == id)
}

/// The slot's key in the category list the Store has too.
fn category_of(slot: Slot) -> &'static str {
    match slot {
        Slot::Skin => "skin",
        Slot::Cape => "cloaks",
        Slot::Wings => "wings",
        Slot::Aura => "auras",
        Slot::Name => "namestyle",
        Slot::Emotes => "emotes",
        Slot::KillFx => "killfx",
        Slot::Headwear => "headwear",
        Slot::Wear => "bodywear",
        Slot::Pets => "pets",
        Slot::Shield => "shields",
        Slot::Badge => "badges",
    }
}

const SLOTS_LISTED: [Slot; 12] = [
    Slot::Skin,
    Slot::Cape,
    Slot::Wings,
    Slot::Aura,
    Slot::Name,
    Slot::Emotes,
    Slot::KillFx,
    Slot::Headwear,
    Slot::Wear,
    Slot::Pets,
    Slot::Shield,
    Slot::Badge,
];

/// What a slot's row says: how many you have, what is on (the tooltip), and the groups it unfolds into.
fn category_row(slot: Slot) -> categories::Row {
    let env = app().env.clone();
    let none = || "None".to_string();
    let (count, worn, subs) = match slot {
        Slot::Skin => (None, app().session().map_or_else(|| "Sign in".to_string(), |s| s.username), Vec::new()),
        Slot::Cape => {
            let velo: Vec<_> = cape_library::list_all(&env).into_iter().filter(|c| !cloak_uploads::is_community(c)).collect();
            let groups = categories::cloak_groups();
            let ids: Vec<String> = velo.iter().filter(|c| !cloak_uploads::is_own(c)).map(|c| cape_library::source_item_id(c).unwrap_or_default()).collect();
            let subs = categories::cloak_subs(&groups, ids.iter().map(String::as_str));
            (Some(velo.len()), equipped_cape().map_or_else(none, |c| c.name), subs)
        }
        Slot::Wings => {
            let owned = owned_wings();
            let worn = wings::equipped(&env).and_then(|id| wings::by_id(&env, &id)).map_or_else(none, |w| w.name);
            (Some(owned.len()), worn, categories::wing_subs(owned.iter()))
        }
        Slot::Aura => {
            let worn = auras::equipped(&env).and_then(|id| auras::by_id(&env, &id)).map_or_else(none, |a| a.name);
            (Some(auras::all(&env).iter().filter(|a| auras::owns(&a.id)).count()), worn, Vec::new())
        }
        Slot::Name => {
            let style = name_style_setting::style(&env);
            let worn = if name_style_setting::enabled(&env) { style.effect.label().to_string() } else { none() };
            (None, worn, Vec::new())
        }
        Slot::Emotes => {
            let on_wheel = (0..emotes::SLOTS).filter(|i| emotes::slot(&env, *i).is_some()).count();
            let worn = if on_wheel == 0 { none() } else { format!("{on_wheel} on your wheel") };
            (Some(emotes::owned(&env).len()), worn, Vec::new())
        }
        Slot::KillFx => {
            let worn = kill_fx::name(&env, kill_fx::equipped(&env).as_deref());
            (Some(kill_fx::all(&env).iter().filter(|k| kill_fx::owns(&k.id)).count()), worn, Vec::new())
        }
        Slot::Headwear | Slot::Wear => {
            let head = slot == Slot::Headwear;
            let on = wear::SLOTS.iter().filter(|s| wear::headwear(s) == head && wear::equipped(&env, s).is_some_and(|id| !retired_fx(&id))).count();
            let worn = if on == 0 { none() } else { format!("{on}{}", if on == 1 { " item" } else { " items" }) };
            let listed = listed_wear(head);
            let count = listed.iter().filter(|w| wear::owns(&w.id)).count();
            // the groups hold everything listed; their numbers are what you own, like the category's
            let mut subs = categories::wear_subs(listed.iter());
            for sub in &mut subs {
                sub.count = listed.iter().filter(|w| categories::wear_group(w) == sub.key && wear::owns(&w.id)).count();
            }
            subs.retain(|s| s.count > 0);
            (Some(count), worn, subs)
        }
        Slot::Pets => {
            let worn = pets::name(pets::equipped(&env).as_deref());
            (Some(pets::store_pets(&env).iter().filter(|p| pets::owns(p.pet.id)).count()), worn, Vec::new())
        }
        Slot::Shield => {
            let worn = shields::name(&env, shields::equipped(&env).as_deref());
            (Some(shields::all(&env).iter().filter(|x| shields::owns(&x.id)).count()), worn, Vec::new())
        }
        Slot::Badge => {
            let worn = widgets::worn_badges(app().net.store.is_plus_cached());
            (None, worn.iter().map(|b| badge_title(b)).collect::<Vec<_>>().join(" + "), Vec::new())
        }
    };
    categories::Row { key: category_of(slot), count, tooltip: Some(format!("Wearing: {worn}")), subs }
}

/// What the Headwear / Bodywear panel lists: yours; the owner sees every item.
fn listed_wear(head: bool) -> Vec<wear::WearType> {
    let owner = app().net.store.is_owner();
    wear::all(&app().env)
        .into_iter()
        .filter(|w| wear::headwear(&w.slot) == head && !retired_fx(&w.id) && (wear::owns(&w.id) || owner))
        .collect()
}

/// The kinds as one vertical list in a glass column: the Store's list, with what you own.
fn slots_grid(ui: &mut Ui, page: NodeId) -> NodeId {
    // nothing owned, nothing to pick: not listed (Cloaks holds uploading and the community ones)
    let rows = SLOTS_LISTED.into_iter().map(category_row).filter(|r| r.count != Some(0) || r.key == category_of(slot()) || r.key == category_of(Slot::Cape)).collect();
    let pick: categories::Pick = Rc::new(move |ui, key, sub| {
        let Some(target) = SLOTS_LISTED.into_iter().find(|s| category_of(*s) == key) else {
            return;
        };
        categories::choose("locker", sub.clone());
        // a slot further down slides the new panel up from below, and back
        with(|s| {
            if s.slot != target {
                s.pending_slide = if target > s.slot { 1 } else { -1 };
                s.slot = target;
            }
            // the groups sort the Velo cloaks
            if sub.is_some() && target == Slot::Cape {
                s.cape_tab = 0;
            }
            s.selected_wear = None;
        });
        wear::clear_preview();
        ui_sounds::tab();
        // another kind: its list starts at the top
        to_top(ui, page);
        refresh(ui, page);
    });
    let list = categories::sidebar(ui, "locker", rows, category_of(slot()), pick);
    ui.set_max_width(list, MAX);
    ui.add_class(list, "locker-kinds");
    list
}

/// The new slot's panel glides in vertically and fades up. Opacity only on the panel - never on the 3D stage.
fn slide_in(ui: &mut Ui, panel: NodeId, direction: i32) {
    if app().tour {
        return;
    }
    ui.set_opacity(panel, velo_ui::ui_motion::ENTER_OPACITY);
    ui.set_translate_y(panel, 28.0 * f64::from(direction));
    let fade = ui.fade(200.0, panel, None, Some(1.0));
    let glide = ui.translate(300.0, panel, (None, None), (None, Some(0.0)));
    ui.set_interpolator(glide, Interpolator::Spline(0.16, 1.0, 0.3, 1.0));
    let both = ui.parallel(vec![fade, glide]);
    ui.play(both);
}

fn library_frames(cape: &cape_library::CapeEntry) -> cosmetic_ui::FrameSource {
    let cape = cape.clone();
    Rc::new(move |ui, done| cosmetic_ui::frames_async(ui, &cape, done))
}

/// `compact`: only the chips, floating over the place.
fn loadouts_card(ui: &mut Ui, page: NodeId) -> NodeId {
    let buttons = loadout_buttons(ui, page, false);
    let row = ui.flow(6.0, 6.0, &buttons);
    let title = parts::strong(ui, "Loadouts");
    parts::card(ui, 10.0, &[title, row])
}

/// "Surprise me" and the looks switcher; `under_figure` = in the card there, where the menu opens upwards.
fn loadout_buttons(ui: &mut Ui, page: NodeId, under_figure: bool) -> [NodeId; 2] {
    let list = loadouts::load();
    let count = list.len();
    let worn = loadouts::worn(&list);
    let words = if under_figure { "" } else { "Surprise me" };
    let random = parts::button_small(ui, words, Kind::Ghost, move |ui| surprise(ui, page));
    let shuffle = icons::icon_width(ui, "refresh", 12.0, Rgba::web("#A9A9B3"), 2.4);
    ui.set_graphic(random, Some(shuffle));
    widgets::tooltip(ui, random, "Surprise me");
    // the switcher is always there: with nothing saved yet it is where you save the first one
    let text = worn.clone().unwrap_or_else(|| if count > 0 { format!("Looks ({count})") } else { "Looks".into() });
    let anchor: Rc<Cell<Option<NodeId>>> = Rc::default();
    let at = anchor.clone();
    let looks = parts::button_small(ui, &text, if worn.is_some() { Kind::White } else { Kind::Ghost }, move |ui| {
        if let Some(anchor) = at.get() {
            looks_menu(ui, page, anchor, under_figure);
        }
    });
    anchor.set(Some(looks));
    let chevron = icons::icon_width(ui, "down", 12.0, Rgba::web("#A9A9B3"), 2.4);
    ui.set_graphic(looks, Some(chevron));
    ui.set_content_display(looks, ContentDisplay::Right);
    widgets::tooltip(ui, looks, "Saved looks");
    [random, looks]
}

/// The saved looks under `anchor`: a row wears its look, its bin asks once and deletes it. The last row saves
/// what you're wearing now.
fn looks_menu(ui: &mut Ui, page: NodeId, anchor: NodeId, above: bool) {
    use crate::shell::popover::{self, Side};
    let looks = loadouts::load();
    let count = looks.len();
    let worn = loadouts::worn(&looks);
    let save = widgets::button(ui, "Save current look", &["lk-look-save", "no-motion"]);
    let plus = icons::icon_width(ui, "plus", 13.0, Rgba::web("#F5F3EE"), 2.4);
    ui.set_graphic(save, Some(plus));
    ui.set_max_width(save, MAX);
    ui.set_min_height(save, LOOK_ROW);
    ui.set_pref_height(save, LOOK_ROW);
    ui.on_action(save, move |ui, _| {
        popover::hide_current(ui);
        save_dialog(ui, page, count);
    });
    let menu = ui.vbox(4.0, &[]);
    if count > 0 {
        let list = ui.vbox(0.0, &[]);
        for look in looks {
            let row = look_row(ui, page, list, look, worn.as_deref());
            ui.add(list, row);
        }
        let scroll = ui.scroll_pane(Some(list));
        ui.set_fit_to_width(scroll, true);
        ui.set_hbar_policy(scroll, ScrollPolicy::Never);
        let height = (count as f64 * LOOK_ROW + 2.0).min(LOOK_ROW * 8.0 + 2.0);
        ui.set_min_height(scroll, height);
        ui.set_pref_height(scroll, height);
        ui.set_max_height(scroll, height);
        ui.add(menu, scroll);
    }
    ui.add(menu, save);
    popover::show(ui, anchor, menu, if above { Side::AboveRight } else { Side::BelowLeft }, 260.0);
}

const LOOK_ROW: f64 = 36.0;

fn look_row(ui: &mut Ui, page: NodeId, list: NodeId, look: Loadout, worn: Option<&str>) -> NodeId {
    let row = ui.hbox(6.0, &[]);
    ui.add_class(row, "lk-look");
    ui.set_min_height(row, LOOK_ROW);
    ui.set_pref_height(row, LOOK_ROW);
    ui.set_max_height(row, LOOK_ROW);
    ui.set_alignment(row, Pos::CenterLeft);
    let worn = worn == Some(look.title());
    fill_look_row(ui, page, list, row, look, worn);
    row
}

/// The row at rest: name, a tick on the one you're wearing, the bin.
fn fill_look_row(ui: &mut Ui, page: NodeId, list: NodeId, row: NodeId, look: Loadout, worn: bool) {
    let name = widgets::label(ui, look.title(), &["lk-look-name"]);
    ui.set_min_width(name, 0.0);
    let space = widgets::hspacer(ui);
    let pick = ui.hbox(8.0, &[name, space]);
    ui.set_alignment(pick, Pos::CenterLeft);
    ui.set_min_width(pick, 0.0);
    ui.set_max_height(pick, MAX);
    ui.set_hgrow(pick, Priority::Always);
    ui.set_cursor(pick, Cursor::Hand);
    if worn {
        let tick = icons::icon(ui, "check", 15.0, Rgba::web("#4cd07d"));
        ui.add(pick, tick);
    }
    let wear = look.clone();
    ui.on_mouse_clicked(pick, move |ui, e| {
        if e.button != MouseButton::Primary {
            return;
        }
        crate::shell::popover::hide_current(ui);
        // not synced while switching: applying B's colours mustn't overwrite A
        loadouts::set_active("");
        wear.wear(ui);
        loadouts::set_active(wear.title());
        // show the look just put on, not what was being browsed before
        with(|s| {
            s.selected_cape = None;
            s.selected_wings = None;
            s.selected_aura = None;
        });
        toasts::show(ui, page, "check", "#3DDC97", &format!("\"{}\" equipped", wear.title()));
        refresh(ui, page);
    });
    let bin = widgets::button(ui, "", &["lk-bin", "no-motion"]);
    let glyph = icons::icon(ui, "trash", 14.0, Rgba::web("#85858F"));
    ui.set_graphic(bin, Some(glyph));
    widgets::tooltip(ui, bin, "Delete");
    ui.on_action(bin, move |ui, _| {
        let look = look.clone();
        // the button can't be replaced while it is still handling its own press
        ui.run_later(move |ui| confirm_look_row(ui, page, list, row, look));
    });
    ui.rebuild(row, &[pick, bin]);
}

/// The row asking: delete it or keep it.
fn confirm_look_row(ui: &mut Ui, page: NodeId, list: NodeId, row: NodeId, look: Loadout) {
    let ask = widgets::label(ui, look.title(), &["lk-look-name"]);
    ui.set_min_width(ask, 0.0);
    let space = widgets::hspacer(ui);
    ui.set_hgrow(space, Priority::Always);
    let delete = widgets::button(ui, "Delete", &["lk-yes", "no-motion"]);
    let keep = widgets::button(ui, "Keep", &["lk-no", "no-motion"]);
    for b in [delete, keep] {
        ui.set_min_width(b, USE_PREF_SIZE);
    }
    let name = look.title().to_string();
    ui.on_action(delete, move |ui, _| {
        let mut next = loadouts::load();
        next.retain(|l| l.title() != name);
        loadouts::save(&next);
        ui.run_later(move |ui| {
            ui.remove(list, row);
            if ui.children(list).is_empty() {
                crate::shell::popover::hide_current(ui);
            }
        });
        refresh(ui, page);
    });
    ui.on_action(keep, move |ui, _| {
        let look = look.clone();
        ui.run_later(move |ui| {
            let worn = loadouts::worn(&loadouts::load()).as_deref() == Some(look.title());
            fill_look_row(ui, page, list, row, look, worn);
        });
    });
    ui.rebuild(row, &[ask, space, delete, keep]);
}

/// A bar that fills the dock, its items all the same width.
fn stretch_segments(ui: &mut Ui, bar: NodeId) {
    ui.set_min_width(bar, 0.0);
    ui.set_max_width(bar, MAX);
    for item in ui.children(bar) {
        // the gliding pill is not one of them
        if ui.is_managed(item) {
            ui.set_min_width(item, 0.0);
            ui.set_pref_width(item, 1.0);
            ui.set_max_width(item, MAX);
            ui.set_hgrow(item, Priority::Always);
        }
    }
}

/// The `TextInputDialog` naming a look.
fn save_dialog(ui: &mut Ui, page: NodeId, count: usize) {
    let field = ui.text_field(&format!("Look {}", count + 1));
    let dialog = Dialog {
        alert_type: AlertType::Confirmation,
        title: "Save loadout".into(),
        header_text: Some("Name this look - cloak, wings, aura, bodywear, kill effect, skin and name style, with their colours and settings".into()),
        content: Some(field),
        buttons: vec![ButtonType::ok(), ButtonType::cancel()],
        ..Default::default()
    };
    let handle = ui.build_dialog(dialog);
    handle.set_on_result(move |ui, result| {
        let name = ui.get_text(field).trim().to_string();
        if !result.is_some_and(|b| b == ButtonType::ok()) || name.is_empty() {
            return;
        }
        let mut next = loadouts::load();
        next.retain(|l| l.title().to_lowercase() != name.to_lowercase());
        next.push(Loadout::current(&name));
        loadouts::set_active(&name);
        loadouts::save(&next);
        refresh(ui, page);
    });
    ui.show_dialog(app().shell().win, &handle);
    ui.request_focus(field);
}

// ---- middle: you, wearing the selection ----

fn muted(ui: &mut Ui, text: &str) -> NodeId {
    widgets::label(ui, text, &["t-muted"])
}

fn radial_floor(ui: &mut Ui, rx: f64, ry: f64, accent: &str, alpha: f64) -> NodeId {
    let floor = ui.shape(Geometry::Ellipse { cx: 0.0, cy: 0.0, rx, ry });
    let color = Rgba::web(accent);
    let stops = vec![
        velo_ui::value::Stop { offset: 0.0, color: color.with_alpha(alpha) },
        velo_ui::value::Stop { offset: 1.0, color: color.with_alpha(0.0) },
    ];
    ui.set_shape_fill(
        floor,
        Some(Paint::Radial { focus_angle: 0.0, focus_distance: 0.5, center: (0.5, 0.5), radius: 0.5, proportional_center: true, proportional_radius: true, stops }),
    );
    ui.set_mouse_transparent(floor, true);
    floor
}

fn stage(ui: &mut Ui, page: NodeId) -> NodeId {
    let current = slot();
    let session = app().session();
    let stage = ui.stack(&[]);
    ui.set_min_width(stage, 260.0);
    ui.set_style(stage, "-fx-background-color: rgba(255,255,255,0.035); -fx-background-radius: 12;");
    let viewer_box = ui.stack(&[]);
    ui.set_min_size(viewer_box, 260.0, 360.0);
    ui.set_margin(viewer_box, (96.0, 0.0, 70.0, 0.0));
    ui.add(stage, viewer_box);
    let floor = radial_floor(ui, 110.0, 14.0, "#000000", 0.5);
    ui.set_child_alignment(floor, Pos::BottomCenter);
    ui.set_margin(floor, (0.0, 0.0, 76.0, 0.0));
    ui.insert(stage, 0, floor);
    // your name tag over the player, like in game
    if let Some(s) = &session {
        let tag = name_preview::name_tag(ui, &s.username, app().net.store.is_plus_cached());
        ui.set_child_alignment(tag, Pos::TopCenter);
        ui.set_margin(tag, (62.0, 0.0, 0.0, 0.0));
        ui.add(stage, tag);
    }
    if session.is_none() {
        let sign_in = muted(ui, "Sign in to see everything on your own skin");
        ui.add(viewer_box, sign_in);
    } else {
        let synced = widgets::label(ui, "Synced \u{b7} other Velo players see this", &["v-small", "v-synced"]);
        ui.set_min_width(synced, USE_PREF_SIZE);
        // on a narrow stage the look toggle needs the room
        ui.set_visible(synced, false);
        ui.listen(stage, Prop::Width, move |ui, s| {
            let wide = ui.width(s) > 560.0;
            ui.set_visible(synced, wide);
        });
        ui.set_child_alignment(synced, Pos::TopCenter);
        ui.set_margin(synced, (18.0, 0.0, 0.0, 0.0));
        ui.add(stage, synced);
    }
    let bottom = ui.hbox(10.0, &[]);
    ui.set_alignment(bottom, Pos::Center);
    ui.set_pick_on_bounds(bottom, false);
    ui.set_max_height(bottom, USE_PREF_SIZE);
    ui.set_child_alignment(bottom, Pos::BottomCenter);
    ui.set_margin(bottom, (0.0, 0.0, 20.0, 0.0));
    ui.add(stage, bottom);

    // full look (default): everything you wear, with what you're browsing swapped in
    let full_look = with(|s| s.full_look);
    let only = match current {
        Slot::Cape => "Cloak only",
        Slot::Wings => "Wings only",
        Slot::Aura => "Aura only",
        Slot::Skin | Slot::Name | Slot::Badge => "Skin only",
        Slot::Emotes => "Emote",
        Slot::KillFx => "Kill effect",
        Slot::Headwear => "Headwear",
        Slot::Wear => "Bodywear",
        Slot::Pets => "Pet",
        Slot::Shield => "Shield",
    };
    let toggle = parts::segmented(ui, &[("full", "Full look"), ("only", only)], if full_look { "full" } else { "only" }, move |ui, id| {
        let full = id == "full";
        if with(|s| std::mem::replace(&mut s.full_look, full)) != full {
            refresh(ui, page);
        }
    });
    ui.set_max_size(toggle, USE_PREF_SIZE, USE_PREF_SIZE);
    ui.set_child_alignment(toggle, Pos::TopLeft);
    ui.set_margin(toggle, (14.0, 0.0, 0.0, 14.0));
    if session.is_some() && !matches!(current, Slot::Emotes | Slot::KillFx | Slot::Pets | Slot::Shield) {
        ui.add(stage, toggle);
    } else {
        ui.dispose(toggle);
    }

    with(|s| s.live = Some((viewer_box, bottom)));
    if current == Slot::Pets {
        let node = pet_stage(ui);
        ui.rebuild(viewer_box, &[node]);
    } else if current == Slot::Shield {
        let node = shield_stage(ui);
        ui.rebuild(viewer_box, &[node]);
    } else if current == Slot::KillFx {
        let node = kill_fx_stage(ui);
        ui.rebuild(viewer_box, &[node]);
    } else if current == Slot::Emotes {
        // you, doing the emote you picked (with its particles)
        let env = app().env.clone();
        if let Some(emote) = emotes::by_id(&env, &selected_emote_id()) {
            let node = item_pages::emote_stage(ui, session.clone(), &emote, 340.0, 420.0);
            transparent_stage(ui, node);
            ui.rebuild(viewer_box, &[node]);
        }
    } else if full_look && session.is_some() {
        outfit_viewer(ui, viewer_box, bottom);
    } else {
        match current {
            Slot::Headwear | Slot::Wear => {
                if session.is_some() {
                    let yaw = if with(|s| s.wear_slot) == "back" { 160.0 } else { 25.0 };
                    skin_viewer(ui, viewer_box, yaw);
                }
            }
            Slot::Cape => cape_viewer(ui, viewer_box),
            Slot::Wings => wings_viewer(ui, viewer_box, bottom),
            Slot::Aura => {
                let env = app().env.clone();
                let selected = selected_aura_id();
                if auras::by_id(&env, &selected).is_some() {
                    let live: Live = Rc::new(Cell::new(auras::settings(&env, &selected)));
                    with(|s| s.aura_live = Some(live.clone()));
                    let node = item_pages::aura_stage(ui, session.clone(), &selected, live, 340.0, 420.0);
                    transparent_stage(ui, node);
                    ui.rebuild(viewer_box, &[node]);
                }
            }
            Slot::Skin => {
                let env = app().env.clone();
                let selected = with(|s| s.selected_skin.clone());
                let skin = selected.as_ref().and_then(|id| skin_library::all(&env).into_iter().find(|s| s.id.as_ref() == Some(id)));
                if let Some(skin) = skin {
                    if let Some(viewer) = skins_section::viewer(ui, &skin) {
                        ui.rebuild(viewer_box, &[viewer]);
                    }
                } else if session.is_some() {
                    skin_viewer(ui, viewer_box, 25.0);
                }
                let words = if selected.is_none() { "The skin on your account now" } else { "Preview - Equip uploads it to your account" };
                let hint = muted(ui, words);
                ui.add(bottom, hint);
            }
            _ => {}
        }
    }
    if ui.children(bottom).is_empty() && current != Slot::Pets {
        let hint = muted(ui, "Drag to rotate");
        ui.add(bottom, hint);
    }
    stage
}

fn transparent_stage(ui: &mut Ui, node: NodeId) {
    ui.remove_class(node, "cape-stage");
    ui.remove_class(node, "showcase-stage");
    ui.set_style(node, "-fx-background-color: transparent;");
}

/// Your account's skin alone, turning by hand.
fn skin_viewer(ui: &mut Ui, boxed: NodeId, yaw: f64) {
    let placeholder = skeleton_more::player(ui);
    ui.rebuild(boxed, &[placeholder]);
    cosmetic_ui::skin(ui, app().session(), move |ui, data| {
        let Some(data) = data.filter(|_| ui.exists(boxed)) else { return };
        let options = skin3d::Options { cape: None, interactive: true, initial_yaw: yaw, auto_spin: false, decorate: None };
        if let Some(viewer) = skin3d::create_viewer_with(ui, &data.png_bytes, data.slim, options) {
            aura_fx::attach_limbs(ui, &app().env, viewer, data.slim, || worn_limb_fx(&app().env));
            ui.rebuild(boxed, &[viewer]);
        }
    });
}

/// Puts a cached preview back as it is (no placeholder, no fade).
fn reuse_viewer(ui: &mut Ui, boxed: NodeId, key: &str) -> bool {
    let found = with(|s| {
        let at = s.viewers.iter().position(|v| v.0 == key)?;
        let entry = s.viewers.remove(at);
        s.viewers.push(entry.clone());
        // `restoreHandles`: only a handle the cached preview has replaces the current one
        if entry.2.is_some() {
            s.wings_model = entry.2.clone();
        }
        if entry.3.is_some() {
            s.aura_live = entry.3.clone();
        }
        Some(entry.1)
    });
    let Some(node) = found.filter(|n| ui.exists(*n)) else { return false };
    if let Some(old) = ui.parent(node) {
        ui.remove(old, node);
    }
    ui.set_opacity(node, 1.0);
    ui.rebuild(boxed, &[node]);
    true
}

fn remember_viewer(ui: &mut Ui, key: &str, node: NodeId) {
    let dropped = with(|s| {
        s.viewers.retain(|v| v.0 != key);
        let (wings, aura) = (s.wings_model.clone(), s.aura_live.clone());
        s.viewers.push((key.to_string(), node, wings, aura));
        (s.viewers.len() > 4).then(|| s.viewers.remove(0).1)
    });
    // one that fell out of the cache and isn't shown any more
    if let Some(old) = dropped {
        if ui.exists(old) && ui.parent(old).is_none() {
            ui.dispose(old);
        }
    }
}

/// Swaps the cached viewer out of a box instead of disposing it.
fn put_in_box(ui: &mut Ui, boxed: NodeId, node: NodeId) {
    let cached: Vec<NodeId> = with(|s| s.viewers.iter().map(|v| v.1).collect());
    for child in ui.children(boxed) {
        if cached.contains(&child) {
            ui.remove(boxed, child);
        }
    }
    ui.rebuild(boxed, &[node]);
}

fn fade_in(ui: &mut Ui, node: NodeId) {
    if app().tour {
        return;
    }
    ui.set_opacity(node, 0.0);
    let fade = ui.fade(200.0, node, None, Some(1.0));
    ui.play(fade);
}

#[derive(Default)]
struct Parts {
    frames: Option<Option<cosmetic_ui::Frames>>,
    skin: Option<Option<(Vec<u8>, bool)>>,
    /// The wings' files are in memory (read on the art thread: a model and its textures are tens of MB to decode).
    wings: bool,
}

/// The whole look on your skin: the equipped cloak, with the item you're looking at in the open tab in place.
fn outfit_viewer(ui: &mut Ui, boxed: NodeId, bottom: NodeId) {
    let env = app().env.clone();
    let current = slot();
    let selected_skin = with(|s| s.selected_skin.clone());
    // the preview is what you wear - hovering a card only lights the card
    let cape_id = cape_library::equipped_cape_id(&env);
    let wings_id = wings::equipped(&env).filter(|w| !w.is_empty() && wings::by_id(&env, w).is_some());
    let aura_id = auras::equipped(&env).filter(|a| !a.is_empty() && auras::by_id(&env, a).is_some());
    let cape = cape_id.as_ref().and_then(|id| cape_library::list_all(&env).into_iter().find(|c| &c.id == id));
    let library_skin = selected_skin
        .filter(|_| current == Slot::Skin)
        .and_then(|id| skin_library::all(&env).into_iter().find(|s| s.id.as_ref() == Some(&id)));
    let session = app().session();
    let limb_fx = worn_limb_fx(&env);
    let key = format!(
        "outfit:{cape_id:?}:{wings_id:?}:{aura_id:?}:{limb_fx:?}:{}:{}",
        library_skin.as_ref().and_then(|s| s.id.clone()).unwrap_or_default(),
        session.as_ref().map(|s| s.uuid.clone()).unwrap_or_default()
    );
    // the preview rebuilds on every hover: the motion chips are there once, never next to the old ones
    for child in ui.children(bottom) {
        if ui.has_class(child, "segment-bar") {
            ui.remove(bottom, child);
            ui.dispose(child);
        }
    }
    if wings_id.is_some() {
        let chips = motion_chips(ui);
        ui.add(bottom, chips);
    }
    if reuse_viewer(ui, boxed, &key) {
        return;
    }
    with(|s| {
        s.wings_model = None;
        s.aura_live = None;
    });
    let placeholder = skeleton_more::player(ui);
    put_in_box(ui, boxed, placeholder);
    let parts: Rc<RefCell<Parts>> = Rc::default();
    parts.borrow_mut().wings = wings_id.is_none();
    let has_back = wings_id.is_some();
    let build: Rc<dyn Fn(&mut Ui)> = {
        let parts = parts.clone();
        let (wings_id, aura_id) = (wings_id.clone(), aura_id.clone());
        Rc::new(move |ui| {
            let (frames, skin) = {
                let p = parts.borrow();
                match (&p.frames, &p.skin, p.wings) {
                    (Some(f), Some(s), true) => (f.clone(), s.clone()),
                    _ => return,
                }
            };
            if !ui.exists(boxed) {
                return;
            }
            let Some((png, slim)) = skin else { return put_in_box_empty(ui, boxed) };
            let cape = frames.as_ref().filter(|f| !f.is_empty()).map(|f| f.as_slice());
            // facing away a little when wings or a cape are on, so the back is in view
            let yaw = if has_back || cape.is_some() { 155.0 } else { 25.0 };
            let env = app().env.clone();
            let wings_for = wings_id.clone();
            let wings_env = env.clone();
            let decorate: Option<skin3d::Decorate> = wings_for.map(|id| -> skin3d::Decorate {
                Box::new(move |ui, view, model| {
                    let env = wings_env;
                    let w = Wings3D::new(ui, &env, view, model);
                    w.settings(Some(wings::settings(&env, &id)));
                    w.motion(MOTION_VALUES[with(|s| s.motion)]);
                    w.show(ui, Some(&id));
                    with(|s| s.wings_model = Some(w));
                })
            });
            let options = skin3d::Options { cape, interactive: true, initial_yaw: yaw, auto_spin: true, decorate };
            let Some(viewer) = skin3d::create_viewer_with(ui, &png, slim, options) else { return put_in_box_empty(ui, boxed) };
            if let Some(aura) = &aura_id {
                let live: Live = Rc::new(Cell::new(auras::settings(&env, aura)));
                with(|s| s.aura_live = Some(live.clone()));
                let id = aura.clone();
                aura_fx::attach(ui, &env, viewer, move || aura_fx::Shown { id: Some(id.clone()), settings: live.get() });
            }
            {
                let env2 = env.clone();
                aura_fx::attach_limbs(ui, &env, viewer, slim, move || worn_limb_fx(&env2));
            }
            put_in_box(ui, boxed, viewer);
            remember_viewer(ui, &key, viewer);
            fade_in(ui, viewer);
        })
    };
    if let Some(id) = wings_id.clone() {
        // the viewer for these wings is built once their files are read; the old one stays up meanwhile
        let (p, b, env) = (parts.clone(), build.clone(), env.clone());
        widgets::art_task(ui, move || velo_ui::wings3d::prewarm(&env, &id), move |ui, ()| {
            p.borrow_mut().wings = true;
            b(ui);
        });
    }
    match &cape {
        Some(cape) => {
            let (p, b) = (parts.clone(), build.clone());
            cosmetic_ui::viewer_frames_async(ui, cape, move |ui, f| {
                p.borrow_mut().frames = Some(Some(f));
                b(ui);
            });
        }
        None => parts.borrow_mut().frames = Some(None),
    }
    if let Some(skin) = library_skin {
        let (p, b) = (parts, build);
        let png = skins_section::png_bytes(&skin);
        ui.run_later(move |ui| {
            p.borrow_mut().skin = Some(png.map(|png| (png, skin.slim)));
            b(ui);
        });
    } else {
        cosmetic_ui::skin(ui, session, move |ui, data| {
            parts.borrow_mut().skin = Some(data.map(|d| (d.png_bytes, d.slim)));
            build(ui);
        });
    }
}

fn put_in_box_empty(ui: &mut Ui, boxed: NodeId) {
    ui.rebuild(boxed, &[]);
}

/// Idle / walk / fly... for the wings in the preview.
fn motion_chips(ui: &mut Ui) -> NodeId {
    let active = with(|s| s.motion);
    let ids: Vec<String> = (0..MOTIONS.len()).map(|i| i.to_string()).collect();
    let items: Vec<(&str, &str)> = ids.iter().map(String::as_str).zip(MOTIONS).collect();
    parts::segmented(ui, &items, &active.to_string(), |ui, id| {
        let Ok(i) = id.parse::<usize>() else { return };
        with(|s| {
            s.motion = i;
        });
        stage::set_motion(ui, MOTION_VALUES[i]);
        if let Some(model) = wings_model() {
            model.motion(MOTION_VALUES[i]);
        }
    })
}

fn cape_viewer(ui: &mut Ui, boxed: NodeId) {
    let env = app().env.clone();
    // always the cloak you wear - never the one under the mouse or the one picked in the list
    let id = cape_library::equipped_cape_id(&env);
    let selected = id.as_ref().and_then(|id| cape_library::list_all(&env).into_iter().find(|c| &c.id == id));
    let Some(session) = app().session() else { return };
    let key = format!("cape:{}:{}", id.unwrap_or_else(|| "null".into()), session.uuid);
    if reuse_viewer(ui, boxed, &key) {
        return;
    }
    let placeholder = skeleton_more::player(ui);
    put_in_box(ui, boxed, placeholder);
    let parts: Rc<RefCell<Parts>> = Rc::default();
    let build: Rc<dyn Fn(&mut Ui)> = {
        let parts = parts.clone();
        Rc::new(move |ui| {
            let (frames, skin) = {
                let p = parts.borrow();
                match (&p.frames, &p.skin) {
                    (Some(f), Some(s)) => (f.clone(), s.clone()),
                    _ => return,
                }
            };
            if !ui.exists(boxed) {
                return;
            }
            let cape = frames.as_ref().filter(|f| !f.is_empty()).map(|f| f.as_slice());
            match skin.and_then(|(png, slim)| skin3d::create_showcase(ui, &png, slim, cape)) {
                Some(viewer) => {
                    put_in_box(ui, boxed, viewer);
                    remember_viewer(ui, &key, viewer);
                    fade_in(ui, viewer);
                }
                None => put_in_box_empty(ui, boxed),
            }
        })
    };
    match &selected {
        Some(cape) => {
            let (p, b) = (parts.clone(), build.clone());
            cosmetic_ui::viewer_frames_async(ui, cape, move |ui, f| {
                p.borrow_mut().frames = Some(Some(f));
                b(ui);
            });
        }
        None => parts.borrow_mut().frames = Some(None),
    }
    cosmetic_ui::skin(ui, Some(session), move |ui, data| {
        parts.borrow_mut().skin = Some(data.map(|d| (d.png_bytes, d.slim)));
        build(ui);
    });
}

fn wings_viewer(ui: &mut Ui, boxed: NodeId, bottom: NodeId) {
    let env = app().env.clone();
    with(|s| s.wings_model = None);
    let Some(selected) = wings::by_id(&env, &selected_wings_id()) else { return };
    let still = art::wing_image_view(ui, &selected.id, 300.0);
    ui.rebuild(boxed, &[still]);
    let id = selected.id.clone();
    cosmetic_ui::skin(ui, app().session(), move |ui, skin| {
        let Some(skin) = skin.filter(|_| ui.exists(boxed)) else { return };
        let env = app().env.clone();
        let viewer = skin3d::create_wings_showcase(ui, &env, &skin.png_bytes, skin.slim, move |ui, w| {
            w.settings(Some(wings::settings(&app().env, &id)));
            w.motion(MOTION_VALUES[with(|s| s.motion)]);
            w.show(ui, Some(&id));
            with(|s| s.wings_model = Some(w));
        });
        if let Some(viewer) = viewer {
            ui.rebuild(boxed, &[viewer]);
        }
    });
    let chips = motion_chips(ui);
    ui.add(bottom, chips);
}

// ---- right: the slot's items ----

fn badge_title(badge: &str) -> &'static str {
    match badge {
        "plus" => "Velo+",
        "og" => "OG",
        "creator" => "Creator",
        "owner" => "Owner",
        "admin" => "Admin",
        "mod" => "Mod",
        "helper" => "Helper",
        "tester" => "Tester",
        "luckysmp" => "LuckySMP",
        "mythicempire" => "MythicEmpire",
        _ => "Velo",
    }
}

thread_local! {
    /// the badge just put on: its slot and number pop in
    static FRESH_BADGE: Cell<Option<&'static str>> = const { Cell::new(None) };
}

/// Grows and fades `node` in.
fn pop_in(ui: &mut Ui, node: NodeId) {
    ui.set_opacity(node, 0.0);
    let fade = ui.fade(220.0, node, None, Some(1.0));
    let grow = ui.scale_transition(220.0, node, (Some(0.6), Some(0.6)), (Some(1.0), Some(1.0)));
    ui.play(fade);
    ui.play(grow);
}

fn number_chip(ui: &mut Ui, number: usize) -> NodeId {
    let digit = widgets::label(ui, &number.to_string(), &["badge-number-text"]);
    let chip = ui.stack(&[digit]);
    ui.add_class(chip, "badge-number");
    widgets::fixed(ui, chip, 22.0, 22.0);
    chip
}

/// A third pick takes the second slot; a worn one comes off (never the last: plain Velo stays).
fn toggle_badge(badge: &'static str, plus: bool) {
    let mut worn = widgets::worn_badges(plus);
    let mut fresh = None;
    if let Some(at) = worn.iter().position(|b| *b == badge) {
        worn.remove(at);
        if worn.is_empty() {
            worn.push("velo");
        }
    } else {
        if worn.len() < velo_core::data::badges::MAX_WORN {
            worn.push(badge);
        } else if let Some(last) = worn.last_mut() {
            *last = badge;
        }
        fresh = Some(badge);
    }
    FRESH_BADGE.set(fresh);
    widgets::wear_badges(&worn);
}

/// Badges: up to two of them go next to your name.
fn badge_panel(ui: &mut Ui, page: NodeId) -> NodeId {
    let env = app().env.clone();
    let plus = app().net.store.is_plus_cached();
    let staff = velo_core::data::badges::staff_level(&env);
    let worn = widgets::worn_badges(plus);
    let fresh = FRESH_BADGE.take();
    let may = |id: &str| velo_core::data::badges::may_wear(&env, id, plus);

    // the team card stands for whichever place on the team you have
    let team = staff.filter(|level| *level != "tester");
    let cards: [(&'static str, &str, &str); 8] = [
        ("velo", "Velo", "Everyone on Velo"),
        ("plus", "Velo+", if plus { "Your membership" } else { "With Velo+" }),
        ("og", "OG", if may("og") { "First two weeks" } else { "For the first players" }),
        ("creator", "Creator", if may("creator") { "Velo creator" } else { "For Velo creators" }),
        (team.unwrap_or("helper"), team.map_or("Team", badge_title), if team.is_some() { "Velo team" } else { "For the Velo team" }),
        ("tester", "Tester", if may("tester") { "You test Velo" } else { "For Velo testers" }),
        ("luckysmp", "LuckySMP", if may("luckysmp") { "Velo partner" } else { "Play 10 min on luckysmp.net" }),
        ("mythicempire", "MythicEmpire", if may("mythicempire") { "Velo partner" } else { "Play 10 min on mythicempire.de" }),
    ];
    let owned = cards.iter().filter(|c| may(c.0)).count();
    let panel = panel_shell(ui, "Badges", owned, &[]);
    let slots = ui.hbox(8.0, &[]);
    for i in 0..velo_core::data::badges::MAX_WORN {
        let number = widgets::label(ui, &format!("Slot {}", i + 1), &["badge-preview-tag"]);
        let (image, title) = match worn.get(i) {
            Some(id) => (widgets::badge_image(ui, id, 28.0), widgets::label(ui, badge_title(id), &["v-strong"])),
            None => (ui.stack(&[]), muted(ui, "Empty")),
        };
        let art = ui.stack(&[image]);
        widgets::fixed(ui, art, 44.0, 30.0);
        let words = ui.vbox(1.0, &[number, title]);
        ui.set_min_width(words, 0.0);
        let slot = ui.hbox(8.0, &[art, words]);
        ui.set_alignment(slot, Pos::CenterLeft);
        ui.add_class(slot, "badge-slot");
        ui.set_padding(slot, (9.0, 10.0, 9.0, 8.0));
        ui.set_hgrow(slot, Priority::Always);
        ui.set_min_width(slot, 0.0);
        ui.set_pref_width(slot, 180.0);
        ui.add(slots, slot);
        if fresh.is_some() && worn.get(i).copied() == fresh {
            pop_in(ui, image);
        }
    }

    // as it looks in game
    let name = app().session().map(|s| s.username).or_else(crate::screens::home_player::tour_name).unwrap_or_else(|| "Player".to_string());
    let lines = ui.vbox(6.0, &[]);
    for (place, text) in [("TAB", name.clone()), ("CHAT", format!("<{name}> gg"))] {
        let tag = widgets::label(ui, place, &["badge-preview-tag"]);
        ui.set_min_width(tag, 34.0);
        let images = widgets::badges_image(ui, &worn, 14.0);
        let who = widgets::label(ui, &text, &["badge-preview-name"]);
        let line = ui.hbox(7.0, &[tag, images, who]);
        ui.set_alignment(line, Pos::CenterLeft);
        ui.add_class(line, "badge-preview-line");
        ui.set_padding(line, (5.0, 10.0, 5.0, 10.0));
        ui.add(lines, line);
        if fresh.is_some() {
            pop_in(ui, images);
        }
    }
    ui.add(panel, slots);
    ui.add(panel, lines);

    let grid = ui.grid();
    ui.set_hgap(grid, 8.0);
    ui.set_vgap(grid, 8.0);
    ui.set_column_constraints(grid, vec![ColumnConstraints { percent_width: 50.0, ..Default::default() }; 2]);
    for (i, (id, title, line)) in cards.into_iter().enumerate() {
        let locked = !may(id);
        let at = worn.iter().position(|b| *b == id);
        let image = widgets::badge_image(ui, id, if matches!(id, "velo" | "plus") { 40.0 } else { 36.0 });
        let art_box = ui.stack(&[image]);
        ui.set_min_height(art_box, 66.0);
        if locked {
            ui.set_opacity(image, 0.3);
            let glyph = icons::icon_width(ui, "lock", 12.0, Rgba::WHITE, 2.2);
            let lock = ui.stack(&[glyph]);
            ui.add_class(lock, "badge-lock");
            widgets::fixed(ui, lock, 22.0, 22.0);
            ui.set_child_alignment(lock, Pos::TopRight);
            ui.add(art_box, lock);
        }
        if let Some(at) = at {
            let chip = number_chip(ui, at + 1);
            ui.set_child_alignment(chip, Pos::TopLeft);
            ui.add(art_box, chip);
            if fresh == Some(id) {
                pop_in(ui, chip);
            }
        }
        let name = widgets::label(ui, title, &["v-strong"]);
        let sub = muted(ui, line);
        ui.set_wrap_text(sub, true);
        ui.set_min_height(sub, USE_PREF_SIZE);
        let text = ui.vbox(1.0, &[name, sub]);
        let card = ui.vbox(4.0, &[art_box, text]);
        ui.add_classes(card, &["badge-card", if at.is_some() { "badge-card-on" } else { "badge-card-off" }]);
        ui.set_padding(card, 9.0);
        ui.set_min_width(card, 0.0);
        if !locked {
            ui.set_cursor(card, Cursor::Hand);
            ui.on_mouse_clicked(card, move |ui, _| {
                toggle_badge(id, plus);
                app().refresh_account_badge(ui);
                refresh(ui, page);
            });
        } else if id == "plus" {
            ui.set_cursor(card, Cursor::Hand);
            ui.on_mouse_clicked(card, |ui, _| app().navigate(ui, "store"));
        }
        ui.grid_add(grid, card, i % 2, i / 2, 1, 1);
    }
    let cards_box = ui.vbox(0.0, &[grid]);
    let list = scroll(ui, cards_box);
    ui.add(panel, list);
    panel
}

fn panel_shell(ui: &mut Ui, title: &str, count: usize, actions: &[NodeId]) -> NodeId {
    let heading = parts::heading(ui, title);
    let number = parts::small(ui, &count.to_string());
    let title = ui.hbox(8.0, &[heading, number]);
    ui.set_alignment(title, Pos::BaselineLeft);
    // the title in the middle of the buttons' height
    ui.set_max_height(title, USE_PREF_SIZE);
    let spacer = widgets::hspacer(ui);
    let head = ui.hbox(8.0, &[title, spacer]);
    ui.set_alignment(head, Pos::CenterLeft);
    ui.add_all(head, actions);
    let panel = ui.vbox(14.0, &[head]);

    panel
}

fn scroll(ui: &mut Ui, content: NodeId) -> NodeId {
    // everything filtered away: say so, and offer to clear the search
    if searching() && !ui.children(content).is_empty() && !ui.children(content).iter().any(|c| ui.is_visible(*c)) {
        let query = QUERY.with(|q| q.borrow().clone());
        let title = parts::heading(ui, &format!("Nothing called \"{query}\" here"));
        let clear = parts::button(ui, "Clear search", Kind::Ghost, |ui| {
            QUERY.with(|q| q.borrow_mut().clear());
            show(&app(), ui);
        });
        let note = ui.vbox(10.0, &[title, clear]);
        ui.set_padding(note, (30.0, 0.0, 0.0, 0.0));
        ui.add(content, note);
    }
    let scroll = ui.scroll_pane(Some(content));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.set_vgrow(scroll, Priority::Always);
    scroll
}

type Action = Rc<dyn Fn(&mut Ui)>;

struct CellSpec<'a> {
    #[allow(dead_code)] // the flat look draws no item colour; callers still pass it
    accent: &'a str,
    name: &'a str,
    equipped: bool,
    /// The fit width of a picture that has one: it shrinks to its column.
    picture_width: Option<f64>,
}

/// A compact item cell: art, name, a check when worn. Left click wears it, right click opens its menu.
fn cell(ui: &mut Ui, art_node: NodeId, spec: CellSpec<'_>, on_click: Action) -> NodeId {
    let art_box = ui.stack(&[art_node]);
    ui.set_min_height(art_box, 104.0);
    ui.set_pref_height(art_box, 104.0);
    // the art never makes the card wider than its column
    ui.set_min_width(art_box, 0.0);
    ui.set_pref_width(art_box, 0.0);
    ui.set_max_width(art_box, MAX);
    match spec.picture_width {
        Some(fit) => {
            ui.set_preserve_ratio(art_node, true);
            ui.listen(art_box, Prop::Width, move |ui, b| {
                let w = ui.width(b);
                ui.set_fit_width(art_node, fit.min(w - 10.0));
            });
        }
        None => {
            if ui.type_name(art_node) != "ImageView" {
                ui.set_min_width(art_node, 0.0);
            }
        }
    }
    ui.set_style(art_box, "-fx-background-color: transparent;");
    widgets::follow_clip(ui, art_box, 0.0);
    let label = widgets::label(ui, spec.name, &["v-strong", if spec.equipped { "v-cell-name-on" } else { "v-cell-name" }]);
    ui.set_style(label, "-fx-font-size: 12.5px;");
    ui.set_min_width(label, 0.0);
    ui.set_hgrow(label, Priority::Always);
    ui.set_max_width(label, MAX);
    let footer = ui.hbox(6.0, &[label]);
    ui.set_alignment(footer, Pos::CenterLeft);
    if spec.equipped {
        let worn = widgets::label(ui, "Worn", &["locker-worn"]);
        ui.add(footer, worn);
    }
    ui.set_padding(footer, (8.0, 10.0, 10.0, 10.0));
    ui.add_class(footer, if spec.equipped { "v-cell-ft-on" } else { "v-cell-ft" });
    let cell = ui.vbox(0.0, &[art_box, footer]);
    // the top-bar search hides what doesn't match
    if !hit(spec.name) {
        ui.set_shown(cell, false);
    }
    ui.add_classes(cell, &[if spec.equipped { "locker-cell-worn" } else { "locker-cell" }, "motion-card"]);
    ui.on_mouse_clicked(cell, move |ui, e| {
        match e.button {
            MouseButton::Secondary => with(|s| s.menu_requested = Some((e.scene_x, e.scene_y))),
            MouseButton::Primary => with(|s| s.equip_requested = true),
            _ => return,
        }
        on_click(ui);
    });
    cell
}

/// The item that was just clicked is the selected one in this build: a left click wears it (unless it's worn
/// already), a right click opens its menu. Returns an empty placeholder.
fn action_bar(ui: &mut Ui, name: &str, equipped: bool, toggle: Action, delete: Option<Action>) -> NodeId {
    action_bar_with(ui, name, equipped, toggle, delete, Vec::new())
}

/// Same, with more entries in the menu before Delete (My Uploads: rename, visible to others).
fn action_bar_with(ui: &mut Ui, name: &str, equipped: bool, toggle: Action, delete: Option<Action>, extras: Vec<MenuItem>) -> NodeId {
    if with(|s| std::mem::take(&mut s.equip_now)) && !equipped {
        let toggle = toggle.clone();
        ui.run_later(move |ui| toggle(ui));
    }
    CHOSEN.with(|c| *c.borrow_mut() = Some(Chosen { name: name.to_string(), equipped, toggle: Some(toggle.clone()) }));
    if let Some((x, y)) = with(|s| s.menu_now.take()) {
        let name = name.to_string();
        ui.run_later(move |ui| {
            let words = if equipped { "Take off".to_string() } else { format!("Wear {name}") };
            let t = toggle.clone();
            let mut items = vec![MenuItem::new(&words).action(move |ui| t(ui))];
            if matches!(slot(), Slot::Wings | Slot::Aura | Slot::KillFx | Slot::Headwear | Slot::Wear) {
                // the item is selected now: its settings are open in the panel
                items.push(MenuItem::new("Edit properties").action(|ui| {
                    with(|s| s.customize_open = true);
                    if let Some(page) = STAGED.with(|s| s.borrow().as_ref().map(|k| k.page)) {
                        refresh(ui, page);
                    }
                }));
            }
            items.extend(extras.iter().cloned());
            if let Some(delete) = delete.clone() {
                items.push(MenuItem::separator());
                let mut remove = MenuItem::new("Delete").action(move |ui| delete(ui));
                remove.style_classes.push("menu-item-danger".into());
                items.push(remove);
            }
            if let Some((boxed, _)) = with(|s| s.live) {
                if let Some(win) = ui.window_of(boxed) {
                    ui.show_context_menu(win, &items, x, y);
                }
            }
        });
    }
    let none = ui.region();
    ui.set_shown(none, false);
    none
}

fn store_link(ui: &mut Ui, text: &str) -> NodeId {
    let get = parts::button_small(ui, text, Kind::Ghost, |ui| app().navigate(ui, "store"));
    let glyph = icons::icon(ui, "store", 14.0, Rgba::web("#A9A9B3"));
    ui.set_graphic(get, Some(glyph));
    get
}

fn empty_state(ui: &mut Ui, title: &str, text: &str, button: &str) -> NodeId {
    let t = parts::heading(ui, title);
    let d = muted(ui, text);
    ui.set_wrap_text(d, true);
    let open = parts::button(ui, button, Kind::Primary, |ui| app().navigate(ui, "store"));
    let boxed = ui.vbox(10.0, &[t, d, open]);
    ui.set_padding(boxed, (28.0, 20.0, 28.0, 20.0));
    ui.add_class(boxed, "dashed-tile");
    ui.set_alignment(boxed, Pos::Center);
    boxed
}

fn error(ui: &mut Ui, title: &str, message: &str) {
    kit::inform(ui, AlertType::Error, title, Some(title), message);
}

fn cross(ui: &mut Ui) -> NodeId {
    icons::icon(ui, "close", 26.0, Rgba::web("#5A5A63"))
}

// capes

fn selected_cape_id() -> Option<String> {
    let env = app().env.clone();
    let capes = cape_library::list_all(&env);
    let equipped = cape_library::equipped_cape_id(&env);
    with(|s| {
        if s.selected_cape.as_ref().is_none_or(|id| !capes.iter().any(|c| &c.id == id)) {
            s.selected_cape = equipped.or_else(|| capes.first().map(|c| c.id.clone()));
        }
        s.selected_cape.clone()
    })
}

fn upload_cape(ui: &mut Ui, page: NodeId) {
    cape_import::show(ui, move |ui, result| {
        toasts::show(ui, page, "check", "#3DDC97", "Making your cloak");
        let env = app().env.clone();
        let name = result.name.clone();
        widgets::background(
            ui,
            move || -> Result<(), String> {
                let prepared = (result.prepare)()?;
                match prepared {
                    cape_import::Prepared::Gif(gif) => cape_library::import_animated_gif(&env, &result.name, &gif, result.preset, None),
                    cape_import::Prepared::Texture(texture) => cape_library::import_texture(&env, &result.name, &texture, result.preset),
                }
                .map(|_| ())
                .map_err(|e| e.to_string())
            },
            move |ui, done| match done {
                Ok(()) => {
                    toasts::show(ui, page, "check", "#3DDC97", &format!("\"{name}\" added - it's in review for Community"));
                    // My Uploads sends it to the server (review) on its next sync
                    with(|s| {
                        s.cape_tab = 1;
                        s.uploads = None;
                    });
                    refresh(ui, page);
                }
                Err(message) => error(ui, "Upload failed", &message),
            },
        );
    });
}

const CAPE_TABS: [&str; 3] = ["Velo Cloaks", "My Uploads", "Community"];

/// Loads (and syncs) your uploads once per Locker visit; the page redraws when they're in.
fn ensure_uploads(ui: &mut Ui, page: NodeId) {
    if with(|s| s.uploads.is_some() || s.uploads_loading) || app().session().is_none() {
        return;
    }
    with(|s| s.uploads_loading = true);
    let env = app().env.clone();
    let plus = app().net.store.is_plus_cached();
    widgets::background(ui, move || cloak_uploads::sync(&env, plus, true).ok(), move |ui, list| {
        with(|s| {
            s.uploads_loading = false;
            s.uploads = Some(list.unwrap_or_default());
        });
        refresh(ui, page);
    });
}

/// Loads a Community page for the current sort + search (again only when they change).
fn ensure_community(ui: &mut Ui, page: NodeId) {
    let key = with(|s| format!("{}|{}", s.community_sort, s.community_query.trim()));
    if with(|s| s.community_loading || s.community.as_ref().is_some_and(|(k, _)| *k == key)) {
        return;
    }
    with(|s| s.community_loading = true);
    let env = app().env.clone();
    let (sort, query) = with(|s| (s.community_sort, s.community_query.clone()));
    widgets::background(ui, move || cloak_uploads::community(&env, sort, &query).map_err(|e| e.to_string()), move |ui, result| {
        with(|s| {
            s.community_loading = false;
            match result {
                Ok(list) => {
                    s.community = Some((key, list));
                    s.community_error = None;
                }
                Err(e) => {
                    s.community = Some((key, Vec::new()));
                    s.community_error = Some(e);
                }
            }
        });
        let focus = with(|s| s.search_focus);
        refresh(ui, page);
        if focus {
            if let Some(field) = with(|s| s.search_field) {
                if ui.exists(field) {
                    ui.request_focus(field);
                    let n = ui.get_text(field).chars().count();
                    ui.position_caret(field, n);
                }
            }
        }
    });
}

/// The segmented switch under the title: Velo Cloaks N | My Uploads N | Community.
fn cape_switch(ui: &mut Ui, page: NodeId, tab: usize, counts: [usize; 2]) -> NodeId {
    let labels: Vec<String> = CAPE_TABS.into_iter().enumerate().map(|(i, name)| if i < 2 { format!("{name}  {}", counts[i]) } else { name.to_string() }).collect();
    let ids: Vec<String> = (0..labels.len()).map(|i| i.to_string()).collect();
    let items: Vec<(&str, &str)> = ids.iter().map(String::as_str).zip(labels.iter().map(String::as_str)).collect();
    parts::segmented(ui, &items, &tab.to_string(), move |ui, id| {
        let Ok(i) = id.parse::<usize>() else { return };
        with(|s| {
            s.cape_tab = i;
            s.equip_requested = false;
            s.menu_requested = None;
        });
        scroll_keeper::reset(ui, page);
        refresh(ui, page);
    })
}

fn chip(ui: &mut Ui, text: &str, active: bool, on: Action) -> NodeId {
    parts::button_small(ui, text, if active { Kind::White } else { Kind::Plain }, move |ui| on(ui))
}

/// A small pill on a cloak picture (review state, or the ✦ of an animated cloak).
fn pill(ui: &mut Ui, text: &str, color: &str) -> NodeId {
    let label = ui.label(text);
    ui.set_style(
        label,
        &format!("-fx-font-size: 10px; -fx-font-weight: bold; -fx-text-fill: {color}; -fx-background-color: {color}26; -fx-border-color: {color}80; -fx-background-radius: 999; -fx-border-radius: 999; -fx-padding: 1 7 1 7;"),
    );
    ui.set_mouse_transparent(label, true);
    label
}

/// Puts the marks on a cell's picture: status top left, ✦ top right, and for a locked animated cloak a veil with a
/// lock and "Velo+ shows animated cloaks".
fn mark(ui: &mut Ui, art: NodeId, status: Option<(&str, &str)>, animated: bool, locked: bool) {
    if locked {
        let lock = icons::icon(ui, "lock", 18.0, Rgba::web("#E4E4EA"));
        let text = ui.label("Velo+ shows animated cloaks");
        ui.set_style(text, "-fx-font-size: 10px; -fx-text-fill: #E4E4EA;");
        ui.set_wrap_text(text, true);
        ui.set_text_alignment(text, TextAlignment::Center);
        let veil = ui.vbox(4.0, &[lock, text]);
        ui.set_alignment(veil, Pos::Center);
        ui.set_style(veil, "-fx-background-color: rgba(11,11,16,0.62); -fx-background-radius: 8; -fx-padding: 6;");
        ui.set_mouse_transparent(veil, true);
        ui.add(art, veil);
    }
    if let Some((text, color)) = status {
        let p = pill(ui, text, color);
        ui.add(art, p);
        ui.set_child_alignment(p, Pos::TopLeft);
        ui.set_margin(p, (6.0, 0.0, 0.0, 6.0));
    }
    if animated {
        let p = pill(ui, "✦", if locked { "#E9C65A" } else { "#E9D27A" });
        ui.add(art, p);
        ui.set_child_alignment(p, Pos::TopRight);
        ui.set_margin(p, (6.0, 6.0, 0.0, 0.0));
    }
}

fn rename_dialog(ui: &mut Ui, page: NodeId, cape: cape_library::CapeEntry, upload: Option<cloak_uploads::Upload>) {
    let field = ui.text_field(&cape.name);
    let dialog = Dialog {
        alert_type: AlertType::Confirmation,
        title: "Rename cloak".into(),
        header_text: Some(if upload.as_ref().is_some_and(|u| u.approved()) {
            "The name shows in Community too - a new name is reviewed again".into()
        } else {
            "Give your cloak a name".into()
        }),
        content: Some(field),
        buttons: vec![ButtonType::ok(), ButtonType::cancel()],
        ..Default::default()
    };
    let handle = ui.build_dialog(dialog);
    handle.set_on_result(move |ui, result| {
        let name: String = ui.get_text(field).trim().chars().take(32).collect();
        if !result.is_some_and(|b| b == ButtonType::ok()) || name.is_empty() || name == cape.name {
            return;
        }
        let env = app().env.clone();
        let (cape, upload, n) = (cape.clone(), upload.clone(), name.clone());
        widgets::background(
            ui,
            move || -> Result<(), String> {
                cape_library::rename(&cape, &n).map_err(|e| e.to_string())?;
                if let Some(u) = upload {
                    let _ = cloak_uploads::rename(&env, &u.hash, &n);
                }
                Ok(())
            },
            move |ui, done| {
                match done {
                    Ok(()) => toasts::show(ui, page, "check", "#3DDC97", &format!("Renamed to \"{name}\"")),
                    Err(e) => error(ui, "Rename failed", &e),
                }
                with(|s| s.uploads = None);
                refresh(ui, page);
            },
        );
    });
    ui.show_dialog(app().shell().win, &handle);
    ui.request_focus(field);
}

/// Wears a Community cloak: downloads it into the library once, then it's an ordinary equip.
fn wear_community(ui: &mut Ui, page: NodeId, cloak: cloak_uploads::Community) {
    if cloak.animated && !app().net.store.is_plus_cached() {
        toasts::show(ui, page, "info", "#E9C65A", "Animated Community cloaks are part of Velo+");
        app().navigate(ui, "plus");
        return;
    }
    toasts::show(ui, page, "check", "#3DDC97", &format!("Getting \"{}\"", cloak.name));
    let env = app().env.clone();
    let name = cloak.name.clone();
    widgets::background(
        ui,
        move || {
            let entry = cloak_uploads::fetch_community(&env, &cloak).map_err(|e| e.to_string())?;
            cape_library::equip(&env, &entry.id).map_err(|e| e.to_string())?;
            Ok::<String, String>(entry.id)
        },
        move |ui, done| match done {
            Ok(id) => {
                with(|s| s.selected_cape = Some(id));
                toasts::show(ui, page, "check", "#3DDC97", &format!("Wearing \"{name}\""));
                refresh(ui, page);
            }
            Err(e) => error(ui, "Couldn't wear it", &e),
        },
    );
}

fn report_community(ui: &mut Ui, page: NodeId, cloak: cloak_uploads::Community) {
    let text = format!("Report \"{}\" to the Velo team? Staff look at it again and take it down if it breaks the rules.", cloak.name);
    kit::confirm(ui, "Report cloak", &text, move |ui| {
        let env = app().env.clone();
        let hash = cloak.hash.clone();
        widgets::background(ui, move || cloak_uploads::report(&env, &hash, "Reported from the launcher Locker").map_err(|e| e.to_string()), move |ui, done| {
            match done {
                Ok(()) => toasts::show(ui, page, "check", "#3DDC97", "Reported - thanks"),
                Err(e) => error(ui, "Report failed", &e),
            }
        });
    });
}

fn community_cell(ui: &mut Ui, page: NodeId, cloak: &cloak_uploads::Community, worn: bool, locked: bool) -> NodeId {
    let spin = kit::spinner(ui, 20.0);
    let art_node = ui.stack(&[spin]);
    let (click, right) = (cloak.clone(), cloak.clone());
    let node = cell(
        ui,
        art_node,
        CellSpec { accent: if locked { "#E9C65A" } else { "#a78bfa" }, name: &cloak.name, equipped: worn, picture_width: None },
        Rc::new(move |ui| {
            // right click: wear / report; left click: wear
            if let Some((x, y)) = with(|s| s.menu_requested.take()) {
                with(|s| s.equip_requested = false);
                let c = click.clone();
                let r = right.clone();
                let mut items = vec![MenuItem::new(if locked { "Get Velo+ to wear it" } else { "Wear" }).action(move |ui| wear_community(ui, page, c.clone()))];
                items.push(MenuItem::separator());
                let mut report = MenuItem::new("Report").action(move |ui| report_community(ui, page, r.clone()));
                report.style_classes.push("menu-item-danger".into());
                items.push(report);
                ui.show_context_menu(app().shell().win, &items, x, y);
                return;
            }
            with(|s| s.equip_requested = false);
            wear_community(ui, page, click.clone());
        }));
    let by = if cloak.uploader.is_empty() { format!("{} worn", cloak.worn) } else { format!("by {} · {} worn", cloak.uploader, cloak.worn) };
    widgets::tooltip(ui, node, &by);
    // the server's front still (100 x 160) - never the full GIF in a grid
    let env = app().env.clone();
    let hash = cloak.hash.clone();
    widgets::background(ui, move || cloak_uploads::thumbnail(&env, &hash).ok(), move |ui, bytes| {
        if !ui.exists(art_node) {
            return;
        }
        let Some(image) = bytes.as_deref().and_then(Image::from_bytes) else { return };
        let view = ui.image_view(Some(image));
        ui.set_fit_height(view, 96.0);
        ui.set_preserve_ratio(view, true);
        ui.set_smooth(view, false);
        ui.rebuild(art_node, &[view]);
    });
    if let Some(art_box) = ui.children(node).first().copied() {
        mark(ui, art_box, None, cloak.animated, locked);
    }
    node
}

fn capes_panel(ui: &mut Ui, page: NodeId) -> NodeId {
    let env = app().env.clone();
    let all = cape_library::list_all(&env);
    let equipped = cape_library::equipped_cape_id(&env);
    let selected = selected_cape_id();
    let plus = app().net.store.is_plus_cached();
    let tab = with(|s| s.cape_tab);
    let velo: Vec<_> = all.iter().filter(|c| !cloak_uploads::is_own(c) && !cloak_uploads::is_community(c)).cloned().collect();
    let own: Vec<_> = all.iter().filter(|c| cloak_uploads::is_own(c)).cloned().collect();
    let import = widgets::button(ui, "Upload", &["v-btn", "v-btn-small"]);
    let glyph = icons::icon(ui, "upload", 14.0, Rgba::web("#E4E4E8"));
    ui.set_graphic(import, Some(glyph));
    widgets::tooltip(ui, import, "Upload your own cloak: a cloak texture, or any picture or GIF");
    ui.on_action(import, move |ui, _| upload_cape(ui, page));
    let more = store_link(ui, "Get more");
    let panel = panel_shell(ui, "Cloaks", velo.len() + own.len(), &[import, more]);
    let switch = cape_switch(ui, page, tab, [velo.len(), own.len()]);
    let filter = with(|s| s.cape_filter);
    let ids = ["0", "1", "2"];
    let filters = parts::segmented(ui, &[(ids[0], "All"), (ids[1], "Animated"), (ids[2], "Static")], ids[filter.min(2)], move |ui, id| {
        let i = id.parse().unwrap_or(0);
        with(|s| s.cape_filter = i);
        refresh(ui, page);
    });
    let show = move |animated: bool| !(filter == 1 && !animated || filter == 2 && animated);
    let grid = tiles::grid(ui, CELL_MIN, 8.0);
    let mut uploads_now: Vec<cloak_uploads::Upload> = Vec::new();
    match tab {
        1 => {
            ensure_uploads(ui, page);
            uploads_now = with(|s| s.uploads.clone()).unwrap_or_default();
            // the Upload tile always first
            let hint = ui.label("Any picture or GIF");
            ui.set_style(hint, "-fx-font-size: 10px; -fx-text-fill: #8A8A96;");
            let arrow = icons::icon(ui, "upload", 26.0, Rgba::web("#5ac8ff"));
            let upload_art = ui.vbox(6.0, &[arrow, hint]);
            ui.set_alignment(upload_art, Pos::Center);
            let own_cell = cell(
                ui,
                upload_art,
                CellSpec { accent: "#5ac8ff", name: "Upload", equipped: false, picture_width: None },
                Rc::new(move |ui| {
                    with(|s| {
                        s.equip_requested = false;
                        s.menu_requested = None;
                    });
                    upload_cape(ui, page)
                }));
            ui.add(grid, own_cell);
            let loaded = with(|s| s.uploads.is_some());
            for cape in own.iter().filter(|c| show(c.animated)) {
                let status = cloak_uploads::status_of(cape, &uploads_now).map(|u| {
                    if u.approved() {
                        ("Approved", "#3DDC97")
                    } else if u.rejected() {
                        ("Rejected", "#FF6B6B")
                    } else {
                        ("In review", "#E9B949")
                    }
                });
                let status = status.or_else(|| (loaded && app().session().is_some() && (!cape.animated || plus)).then_some(("Uploading", "#9A9AA6")));
                let node = library_cell(ui, page, cape, equipped.as_ref() == Some(&cape.id), "#5ac8ff");
                if let Some(art) = ui.children(node).first().copied() {
                    mark(ui, art, status, cape.animated, cape.animated && !plus);
                }
                if let Some(u) = cloak_uploads::status_of(cape, &uploads_now).filter(|u| u.rejected()) {
                    widgets::tooltip(ui, node, &format!("Rejected: {}", u.reason.clone().unwrap_or_else(|| "not for Community".into())));
                }
                ui.add(grid, node);
            }
        }
        2 => {
            ensure_community(ui, page);
            let worn_ref = equipped.as_ref().and_then(|id| all.iter().find(|c| &c.id == id)).and_then(cape_library::source_item_id);
            let (list, error_text, loading) =
                with(|s| (s.community.as_ref().map(|(_, l)| l.clone()).unwrap_or_default(), s.community_error.clone(), s.community_loading));
            for cloak in list.iter().filter(|c| show(c.animated)) {
                let node = community_cell(ui, page, cloak, worn_ref.as_deref() == Some(cloak.cape_id.as_str()), cloak.animated && !plus);
                ui.add(grid, node);
            }
            if list.is_empty() {
                let text = if loading {
                    "Loading Community cloaks".to_string()
                } else if let Some(e) = error_text {
                    e
                } else if with(|s| s.community_query.trim().is_empty()) {
                    "No Community cloaks yet - approved uploads that players share show up here".to_string()
                } else {
                    "Nothing found".to_string()
                };
                let note = muted(ui, &text);
                ui.set_wrap_text(note, true);
                ui.add(grid, note);
            }
        }
        _ => {
            let x = cross(ui);
            let none = cell(
                ui,
                x,
                CellSpec { accent: "#000000", name: "No cloak", equipped: equipped.is_none(), picture_width: None },
                Rc::new(move |ui| {
                    with(|s| {
                        s.equip_requested = false;
                        s.menu_requested = None;
                        s.selected_cape = None;
                    });
                    let _ = cape_library::unequip(&app().env);
                    refresh(ui, page);
                }));
            ui.add(grid, none);
            let only = categories::chosen("locker");
            let groups = categories::cloak_groups();
            let wanted = |c: &&cape_library::CapeEntry| {
                let group = || cape_library::source_item_id(c).and_then(|id| groups.get(&id).cloned()).unwrap_or_default();
                show(c.animated) && only.as_deref().is_none_or(|g| group() == g)
            };
            for cape in velo.iter().filter(wanted) {
                let node = library_cell(ui, page, cape, equipped.as_ref() == Some(&cape.id), "#5ac8ff");
                ui.add(grid, node);
            }
        }
    }
    if let Some(way) = parts::turn() {
        let cells = ui.content_children(grid);
        crate::shell::motion::swap(ui, &cells, way);
    }
    let list = scroll(ui, grid);
    // All / Animated / Static, then Newest / Popular; Community's search has a row of its own under them
    let controls = ui.vbox(8.0, &[]);
    let row = ui.flow(8.0, 8.0, &[filters]);
    ui.add(controls, row);
    if tab == 2 {
        let sort = with(|s| s.community_sort);
        let sort = parts::segmented(ui, &[("new", "Newest"), ("popular", "Popular")], sort, move |ui, id| {
            with(|s| s.community_sort = if id == "popular" { "popular" } else { "new" });
            refresh(ui, page);
        });
        ui.add(row, sort);
        let pause = ui.pause_transition(350.0);
        ui.set_on_finished(pause, move |ui| {
            if with(|s| s.search_field).is_some_and(|f| ui.exists(f)) {
                ensure_community(ui, page);
            }
        });
        let (search_box, search) = parts::search(ui, "Search cloaks or players", move |ui, text| {
            // kept at once: a page that redraws while you type must not lose letters
            let typed: String = text.chars().take(40).collect();
            if with(|s| std::mem::replace(&mut s.community_query, typed.clone()) != typed) {
                ui.play_from_start(pause);
            }
        });
        ui.set_text(search, &with(|s| s.community_query.clone()));
        with(|s| s.search_field = Some(search));
        ui.listen(search, Prop::Focused, |ui, f| {
            let focused = ui.is_focused(f);
            with(|s| s.search_focus = focused);
        });
        ui.add(controls, search_box);
    }
    ui.add_all(panel, &[switch, controls, list]);
    // the selected cloak's actions (wear / take off, menu) - own and Velo cloaks
    let pool: Vec<cape_library::CapeEntry> = match tab {
        0 => velo.clone(),
        1 => own.clone(),
        _ => Vec::new(),
    };
    if let Some(chosen) = pool.iter().find(|c| selected.as_ref() == Some(&c.id)).cloned() {
        let is_equipped = equipped.as_ref() == Some(&chosen.id);
        let c = chosen.clone();
        let toggle: Action = Rc::new(move |ui| {
            let env = app().env.clone();
            if is_equipped {
                let _ = cape_library::unequip(&env);
            } else {
                let _ = cape_library::equip(&env, &c.id);
                toasts::show(ui, page, "check", "#3DDC97", "Cloak equipped");
            }
            refresh(ui, page);
        });
        let upload = if tab == 1 { cloak_uploads::status_of(&chosen, &uploads_now).cloned() } else { None };
        let c = chosen.clone();
        let u = upload.clone();
        let delete: Action = Rc::new(move |ui| {
            let (c, u) = (c.clone(), u.clone());
            let text = if u.is_some() { "It's removed from your uploads and from Community too." } else { "It's removed from your cloak library." };
            kit::confirm(ui, &format!("Delete \"{}\"?", c.name), text, move |ui| match cape_library::delete(&app().env, &c) {
                Ok(()) => {
                    if let Some(u) = u {
                        let env = app().env.clone();
                        widgets::background(ui, move || cloak_uploads::delete(&env, &u.hash).ok(), |_, _| {});
                    }
                    with(|s| {
                        s.selected_cape = None;
                        s.uploads = None;
                    });
                    refresh(ui, page);
                }
                Err(e) => error(ui, "Delete failed", &e.to_string()),
            });
        });
        let extras: Vec<MenuItem> = if tab == 1 {
            let mut extra = Vec::new();
            let (c, u) = (chosen.clone(), upload.clone());
            extra.push(MenuItem::new("Rename").action(move |ui| rename_dialog(ui, page, c.clone(), u.clone())));
            if let Some(u) = upload.clone() {
                let words = if u.shared { "Visible to others: On" } else { "Visible to others: Off" };
                extra.push(MenuItem::new(words).action(move |ui| {
                    let env = app().env.clone();
                    let (hash, next) = (u.hash.clone(), !u.shared);
                    let message = if !next {
                        "Only you share it now"
                    } else if u.approved() {
                        "Others can wear it from Community"
                    } else {
                        "Others can wear it once it's approved"
                    };
                    toasts::show(ui, page, "check", "#3DDC97", message);
                    widgets::background(ui, move || cloak_uploads::set_shared(&env, &hash, next).ok(), move |ui, _| {
                        with(|s| s.uploads = None);
                        refresh(ui, page);
                    });
                }));
            }
            if chosen.animated && !plus {
                extra.push(MenuItem::new("Get Velo+ (animated cloaks)").action(|ui| app().navigate(ui, "plus")));
            }
            extra
        } else {
            Vec::new()
        };
        let bar = action_bar_with(ui, &chosen.name, is_equipped, toggle, Some(delete), extras);
        ui.add(panel, bar);
        if let Some(u) = upload {
            let line = if u.rejected() {
                format!("Rejected: {}", u.reason.clone().unwrap_or_else(|| "not for Community".into()))
            } else if u.approved() {
                if u.shared {
                    format!("Approved - in Community{}", if u.worn > 0 { format!(", worn by {}", u.worn) } else { String::new() })
                } else {
                    "Approved - not shared with others".into()
                }
            } else {
                "In review - Community shows it once it's approved".into()
            };
            let note = muted(ui, &line);
            if u.rejected() {
                ui.set_style(note, "-fx-text-fill: #FF8A8A;");
            }
            ui.add(panel, note);
        }
    }
    panel
}

/// A library cloak cell: click picks it (and wears it), hover previews it.
fn library_cell(ui: &mut Ui, page: NodeId, cape: &cape_library::CapeEntry, worn: bool, accent: &str) -> NodeId {
    let spin = kit::spinner(ui, 20.0);
    let art_node = ui.stack(&[spin]);
    let click = cape.id.clone();
    let node = cell(
        ui,
        art_node,
        CellSpec { accent, name: &cape.name, equipped: worn, picture_width: None },
        Rc::new(move |ui| {
            with(|s| s.selected_cape = Some(click.clone()));
            refresh(ui, page);
        }));
    let source = library_frames(cape);
    cosmetic_ui::card_picture(ui, art_node, node, &format!("lib:{}", cape.id), &cosmetic_ui::version(cape), 120.0, 120.0, 96.0, source, cape.animated, None);
    node
}

// wings

fn owned_wings() -> Vec<wings::WingType> {
    wings::all(&app().env).iter().filter(|w| store_items::owns(&w.item_id())).cloned().collect()
}

/// The selection when it's still owned, else the equipped one, else the first owned.
fn keep_selection(selected: &mut Option<String>, equipped: Option<String>, owned: &[String]) -> String {
    // "" = the None cell was pressed: it stays picked until something is worn again
    let stale = match selected.as_deref() {
        None => true,
        Some("") => equipped.is_some(),
        Some(id) => !owned.iter().any(|o| o == id),
    };
    if stale {
        *selected = equipped.filter(|e| owned.contains(e)).or_else(|| owned.first().cloned());
    }
    selected.clone().unwrap_or_default()
}

fn selected_wings_id() -> String {
    let ids: Vec<String> = owned_wings().into_iter().map(|w| w.id).collect();
    let equipped = wings::equipped(&app().env);
    with(|s| keep_selection(&mut s.selected_wings, equipped, &ids))
}

fn wings_panel(ui: &mut Ui, page: NodeId) -> NodeId {
    let owned = owned_wings();
    let only = categories::chosen("locker");
    let equipped = wings::equipped(&app().env);
    let selected = selected_wings_id();
    let more = store_link(ui, "Get more");
    let panel = panel_shell(ui, "Wings", owned.len(), &[more]);
    let grid = tiles::grid(ui, CELL_MIN, 8.0);
    let x = cross(ui);
    let none = cell(
        ui,
        x,
        CellSpec { accent: NONE_TONE, name: "None", equipped: equipped.is_none(), picture_width: None },
        Rc::new(move |ui| {
            with(|s| {
                s.selected_wings = Some(String::new());
                s.equip_requested = false;
                s.menu_requested = None;
            });
            let _ = wings::equip(&app().env, None);
            refresh(ui, page);
        }));
    ui.add(grid, none);
    for kind in owned.iter().filter(|w| only.as_deref().is_none_or(|g| categories::wing_group(w) == g)) {
        let still = art::wing_image_view(ui, &kind.id, 92.0);
        let picture = ui.stack(&[still]);
        art::fit_to_column(ui, picture, still);
        let click = kind.id.clone();
        let node = cell(
            ui,
            picture,
            CellSpec {
                accent: &kind.accent,
                name: &kind.name,
                equipped: equipped.as_ref() == Some(&kind.id),
                picture_width: None,
            },
            Rc::new(move |ui| {
                with(|s| s.selected_wings = Some(click.clone()));
                refresh(ui, page);
            }));
        // the viewer for the pair under the mouse is built 170 ms after it stops; its files are read meanwhile
        let warm = kind.id.clone();
        ui.on_mouse_entered(node, move |_, _| velo_ui::wings3d::prewarm_later(&app().env, &warm));
        art::wings_on_hover(ui, picture, still, node, &kind.id);
        ui.add(grid, node);
    }
    let content = ui.vbox(16.0, &[grid]);
    if owned.is_empty() {
        let empty = empty_state(ui, "No wings yet", "Every pair is animated and everyone with Velo sees them.", "Browse wings");
        ui.rebuild(content, &[empty]);
    }
    let chosen = owned.iter().find(|w| w.id == selected).cloned();
    if let Some(kind) = &chosen {
        let settings = wings_settings(ui, page, kind);
        settings_place(ui, content, settings);
    }
    let list = scroll(ui, content);
    ui.add(panel, list);
    if let Some(kind) = chosen {
        let is_equipped = equipped.as_ref() == Some(&kind.id);
        let id = kind.id.clone();
        let toggle: Action = Rc::new(move |ui| {
            let _ = wings::equip(&app().env, (!is_equipped).then_some(id.as_str()));
            if !is_equipped {
                toasts::show(ui, page, "check", "#3DDC97", "Wings equipped - they show in your next game");
            }
            refresh(ui, page);
        });
        let bar = action_bar(ui, &kind.name, is_equipped, toggle, None);
        ui.add(panel, bar);
    }
    panel
}

/// `String.format("%.0f", v)`: half up.
fn half_up(v: f64, decimals: usize) -> String {
    let k = 10f64.powi(decimals as i32);
    let rounded = (v.abs() * k + 0.5 + 1e-9).floor() / k;
    let sign = if v < 0.0 { "-" } else { "" };
    format!("{sign}{rounded:.decimals$}")
}

#[derive(Clone, Copy)]
enum Shown {
    Percent,
    Offset,
    Degrees,
}

fn shown(kind: Shown, v: f64) -> String {
    match kind {
        Shown::Percent => format!("{}%", half_up(v * 100.0, 0)),
        Shown::Offset => {
            let text = half_up(v, 2);
            if text.starts_with('-') {
                text
            } else {
                format!("+{text}")
            }
        }
        Shown::Degrees => format!("{}\u{b0}", half_up(v, 0)),
    }
}

fn slider_row(ui: &mut Ui, name: &str, slider: NodeId, value: Rc<dyn Fn(f64) -> String>) -> NodeId {
    let label = widgets::label(ui, name, &["t-body"]);
    ui.set_min_width(label, 100.0);
    let now = ui.slider_value(slider);
    let number = widgets::label(ui, &value(now), &["t-mono"]);
    ui.set_min_width(number, 56.0);
    ui.set_alignment(number, Pos::CenterRight);
    ui.listen(slider, Prop::Value, move |ui, s| {
        let v = ui.slider_value(s);
        ui.set_text(number, &value(v));
    });
    ui.set_hgrow(slider, Priority::Always);
    let row = ui.hbox(12.0, &[label, slider, number]);
    ui.set_alignment(row, Pos::CenterLeft);
    row
}

/// The game's wear settings for this pair, saved when you let go.
fn wings_settings(ui: &mut Ui, page: NodeId, kind: &wings::WingType) -> NodeId {
    let current = Rc::new(Cell::new(wings::settings(&app().env, &kind.id)));
    let boxed = ui.vbox(10.0, &[]);
    let title = widgets::label(ui, "How you wear them", &["v-strong"]);
    let reset = widgets::button(ui, "Reset", &["v-btn", "v-btn-small", "v-ghost"]);
    let id = kind.id.clone();
    ui.on_action(reset, move |ui, _| {
        let _ = wings::set_settings(&app().env, &id, None);
        refresh(ui, page);
    });
    let spacer = widgets::hspacer(ui);
    let head = ui.hbox(0.0, &[title, spacer, reset]);
    ui.set_alignment(head, Pos::CenterLeft);
    ui.add(boxed, head);
    let s = current.get();
    let rows: [(&str, f64, f64, f64, Shown); 6] = [
        ("Size", 0.4, 2.0, f64::from(s.scale), Shown::Percent),
        ("Height", -0.5, 0.5, f64::from(-s.offset_y), Shown::Offset),
        ("Distance", -0.2, 0.5, f64::from(s.offset_z), Shown::Offset),
        ("Spread", -30.0, 60.0, f64::from(s.spread), Shown::Degrees),
        ("Flap speed", 0.25, 3.0, f64::from(s.flap_speed), Shown::Percent),
        ("Flap strength", 0.0, 2.0, f64::from(s.flap_strength), Shown::Percent),
    ];
    let save: Rc<dyn Fn()> = {
        let (current, id) = (current.clone(), kind.id.clone());
        Rc::new(move || {
            let _ = wings::set_settings(&app().env, &id, Some(current.get()));
        })
    };
    for (field, (name, min, max, value, format)) in rows.into_iter().enumerate() {
        let slider = ui.slider(min, max, value);
        let row = slider_row(ui, name, slider, Rc::new(move |v| shown(format, v)));
        ui.add(boxed, row);
        let c = current.clone();
        ui.listen(slider, Prop::Value, move |ui, sl| {
            let mut s = c.get();
            let v = ui.slider_value(sl) as f32;
            match field {
                0 => s.scale = v,
                1 => s.offset_y = -v,
                2 => s.offset_z = v,
                3 => s.spread = v,
                4 => s.flap_speed = v,
                _ => s.flap_strength = v,
            }
            c.set(s);
            if let Some(model) = wings_model() {
                model.settings(Some(s));
            }
        });
        let save2 = save.clone();
        ui.on_mouse_released(slider, move |_, _| save2());
        let save2 = save.clone();
        ui.on_key_released(slider, move |_, _| save2());
    }
    // `WingRigs.recolorable`: the hues round the wheel, then white, then a cycling rainbow
    if kind.id == "neon" {
        const WHITE: f64 = 361.0;
        const RAINBOW: f64 = 362.0;
        let code = current.get().color;
        let slider = ui.slider(1.0, RAINBOW, if code <= 0 { WHITE } else { f64::from(code) });
        ui.set_block_increment(slider, 1.0);
        let row = slider_row(
            ui,
            "Colour",
            slider,
            Rc::new(|v| {
                if v >= RAINBOW - 0.5 {
                    "Rainbow".into()
                } else if v >= WHITE - 0.5 {
                    "White".into()
                } else if v < 0.5 {
                    "Own".into()
                } else {
                    format!("{}\u{b0}", (v - 1.0).round() as i64)
                }
            }),
        );
        ui.add(boxed, row);
        let c = current.clone();
        ui.listen(slider, Prop::Value, move |ui, sl| {
            let mut s = c.get();
            s.color = ui.slider_value(sl).round() as i32;
            c.set(s);
            if let Some(model) = wings_model() {
                model.settings(Some(s));
            }
        });
        let save2 = save.clone();
        ui.on_mouse_released(slider, move |_, _| save2());
        let save2 = save.clone();
        ui.on_key_released(slider, move |_, _| save2());
    }
    let note = muted(ui, "Saved for the game - it picks them up the next time it starts.");
    ui.set_wrap_text(note, true);
    ui.add(boxed, note);
    ui.add_class(boxed, "card");
    ui.set_padding(boxed, 16.0);
    boxed
}

// auras

fn owned_auras() -> Vec<auras::AuraType> {
    auras::all(&app().env).into_iter().filter(|a| auras::owns(&a.id)).collect()
}

fn selected_aura_id() -> String {
    let ids: Vec<String> = owned_auras().into_iter().map(|a| a.id).collect();
    let equipped = auras::equipped(&app().env);
    with(|s| keep_selection(&mut s.selected_aura, equipped, &ids))
}

fn auras_panel(ui: &mut Ui, page: NodeId) -> NodeId {
    let owned = owned_auras();
    let equipped = auras::equipped(&app().env);
    let selected = selected_aura_id();
    let more = store_link(ui, "Get more");
    let panel = panel_shell(ui, "Auras", owned.len(), &[more]);
    let grid = tiles::grid(ui, CELL_MIN, 8.0);
    let x = cross(ui);
    let none = cell(
        ui,
        x,
        CellSpec { accent: NONE_TONE, name: "None", equipped: equipped.is_none(), picture_width: None },
        Rc::new(move |ui| {
            with(|s| {
                s.selected_aura = Some(String::new());
                s.equip_requested = false;
                s.menu_requested = None;
            });
            let _ = auras::equip(&app().env, None);
            refresh(ui, page);
        }));
    ui.add(grid, none);
    for aura in &owned {
        let picture = art::aura_art(ui, aura, 150.0, 104.0);
        let click = aura.id.clone();
        let node = cell(
            ui,
            picture,
            CellSpec {
                accent: &aura.accent,
                name: &aura.name,
                equipped: equipped.as_ref() == Some(&aura.id),
                picture_width: Some(150.0),
            },
            Rc::new(move |ui| {
                with(|s| s.selected_aura = Some(click.clone()));
                refresh(ui, page);
            }));
        ui.add(grid, node);
    }
    let content = ui.vbox(16.0, &[grid]);
    if owned.is_empty() {
        let empty = empty_state(ui, "No auras yet", "Animated effects around you - your colour, size and speed.", "Browse auras");
        ui.rebuild(content, &[empty]);
    }
    let chosen = owned.iter().find(|a| a.id == selected).cloned();
    if let Some(aura) = &chosen {
        let settings = item_pages::aura_settings_panel(ui, &aura.id, Rc::new(|s| {
            if stage::world() {
                stage::aura_live().set(s);
            } else {
                with(|st| if let Some(live) = &st.aura_live { live.set(s) });
            }
        }));
        let card = ui.vbox(0.0, &[settings]);
        ui.add_class(card, "card");
        ui.set_padding(card, 16.0);
        settings_place(ui, content, card);
    }
    let list = scroll(ui, content);
    ui.add(panel, list);
    if let Some(aura) = chosen {
        let is_equipped = equipped.as_ref() == Some(&aura.id);
        let id = aura.id.clone();
        let toggle: Action = Rc::new(move |ui| {
            let _ = auras::equip(&app().env, (!is_equipped).then_some(id.as_str()));
            if !is_equipped {
                toasts::show(ui, page, "check", "#3DDC97", "Aura equipped - it shows in your next game");
            }
            refresh(ui, page);
        });
        let bar = action_bar(ui, &aura.name, is_equipped, toggle, None);
        ui.add(panel, bar);
    }
    panel
}

// kill effects

fn selected_kill_fx_id() -> String {
    with(|s| s.selected_killfx.clone()).unwrap_or_else(|| kill_fx::equipped(&app().env).unwrap_or_default())
}

// ---- pets ----

fn selected_pet_id() -> String {
    let equipped = pets::equipped(&app().env);
    with(|s| s.selected_pet.get_or_insert_with(|| equipped.unwrap_or_default()).clone())
}

fn pet_image(ui: &mut Ui, id: &str, size: f64) -> NodeId {
    let file = app().env.resources.join("pets").join(format!("{id}.jpg"));
    let view = ui.image_view(None);
    res::file_into(ui, view, &file, size * 2.0, size * 2.0);
    ui.set_fit_width(view, size);
    ui.set_fit_height(view, size);
    widgets::round_clip(ui, view, size, size, size * 0.35);
    view
}

/// The picked pet, big.
fn pet_stage(ui: &mut Ui) -> NodeId {
    let id = selected_pet_id();
    if id.is_empty() {
        return muted(ui, "No pet - pick one on the right");
    }
    // The pet in 3D; without its model the turntable from its HD sheet, and the bundled picture offline.
    let fallback = match pets::store_pet(&app().env, &id).filter(|p| p.sheet_hd_sha.is_some()) {
        Some(pet) => {
            let sheet = crate::screens::store::art::PetSheet::new(ui, &pet, 340.0, true).with_hd(pet.sheet_hd_sha.clone());
            widgets::round_clip(ui, sheet.view, 340.0, 340.0, 340.0 * 0.12);
            let holder = ui.stack(&[sheet.view]);
            sheet.turnable(ui, holder);
            holder
        }
        None => pet_image(ui, &id, 340.0),
    };
    let picture = crate::screens::store::art::pet_preview(ui, &id, 340.0, fallback);
    let name = widgets::label(ui, &pets::name(Some(&id)), &["v-h3"]);
    let boxed = ui.vbox(14.0, &[picture, name]);
    ui.set_alignment(boxed, Pos::Center);
    boxed
}

fn pets_panel(ui: &mut Ui, page: NodeId) -> NodeId {
    let env = app().env.clone();
    let equipped = pets::equipped(&env);
    let selected = selected_pet_id();
    let all = pets::all();
    let panel = panel_shell(ui, "Pets", all.len(), &[]);
    let grid = tiles::grid(ui, CELL_MIN, 8.0);
    let x = cross(ui);
    let pick = |id: String| -> Action {
        Rc::new(move |ui| {
            with(|s| s.selected_pet = Some(id.clone()));
            if id.is_empty() {
                // "None": the pet is put away now, not on a second click
                with(|s| s.equip_requested = false);
                pets::equip(&app().env, None);
                toasts::show(ui, page, "check", "#3DDC97", "Pet put away");
            }
            refresh(ui, page);
        })
    };
    let none = cell(
        ui,
        x,
        CellSpec { accent: NONE_TONE, name: "None", equipped: equipped.is_none(), picture_width: None },
        pick(String::new()));
    ui.add(grid, none);
    for pet in &all {
        let picture = pet_image(ui, pet.id, 104.0);
        let node = cell(
            ui,
            picture,
            CellSpec {
                accent: pet.accent,
                name: pet.name,
                equipped: equipped.as_deref() == Some(pet.id),
                picture_width: Some(104.0),
            },
            pick(pet.id.to_string()));
        if !pets::owns(pet.id) {
            ui.set_opacity(node, 0.45); // not yours yet - in the Store
        }
        ui.add(grid, node);
    }
    let content = ui.vbox(16.0, &[grid]);
    let selected_owned = selected.is_empty() || pets::owns(&selected);
    let words = if selected_owned {
        "Your pet follows you in game. Tricks, size and when it reacts to hits are the Pets module's settings in game.".to_string()
    } else {
        let price = pets::store_pet(&env, &selected)
            .map(|p| format!("{} Velo Coins", tiles::format(i64::from(app().net.store.price(&p.item_id, p.price)))))
            .unwrap_or_else(|| "open the Store".into());
        format!("{} is in the Store - {price}. Buy it there and it's yours to take out here.", pets::name(Some(&selected)))
    };
    let hint = widgets::label(ui, &words, &["stage-hint"]);
    ui.set_wrap_text(hint, true);
    ui.add(content, hint);
    let list = scroll(ui, content);
    ui.add(panel, list);
    let is_equipped = if selected.is_empty() { equipped.is_none() } else { equipped.as_deref() == Some(selected.as_str()) };
    if !is_equipped && selected_owned {
        let id = selected.clone();
        let toggle: Action = Rc::new(move |ui| {
            pets::equip(&app().env, (!id.is_empty()).then_some(id.as_str()));
            let words = if id.is_empty() { "Pet put away" } else { "Pet picked - it joins you in your next game" };
            toasts::show(ui, page, "check", "#3DDC97", words);
            refresh(ui, page);
        });
        let name = pets::name((!selected.is_empty()).then_some(selected.as_str()));
        let bar = action_bar(ui, &name, false, toggle, None);
        ui.add(panel, bar);
    } else if selected_owned {
        let name = pets::name((!selected.is_empty()).then_some(selected.as_str()));
        CHOSEN.with(|c| *c.borrow_mut() = Some(Chosen { name: name.to_string(), equipped: true, toggle: None }));
    }
    panel
}

// ---- shields ----

fn selected_shield_id() -> String {
    let equipped = shields::equipped(&app().env);
    with(|s| s.selected_shield.get_or_insert_with(|| equipped.unwrap_or_default()).clone())
}

/// The picked shield in 3D, turning (drag it to see the back).
fn shield_stage(ui: &mut Ui) -> NodeId {
    let id = selected_shield_id();
    let Some(kind) = shields::by_id(&app().env, &id) else {
        return muted(ui, if id.is_empty() { "No shield skin - pick one on the right" } else { "This shield isn't in the catalog right now" });
    };
    let viewer = crate::screens::store::art::shield_viewer(ui, &kind, 340.0, 400.0);
    let name = widgets::label(ui, &kind.name, &["v-h3"]);
    let boxed = ui.vbox(6.0, &[viewer, name]);
    ui.set_alignment(boxed, Pos::Center);
    boxed
}

fn shields_panel(ui: &mut Ui, page: NodeId) -> NodeId {
    let env = app().env.clone();
    let equipped = shields::equipped(&env);
    let selected = selected_shield_id();
    let owner = app().net.store.is_owner();
    let all: Vec<_> = shields::all(&env).into_iter().filter(|s| s.in_store || shields::owns(&s.id) || owner).collect();
    let panel = panel_shell(ui, "Shields", all.len(), &[]);
    let grid = tiles::grid(ui, CELL_MIN, 8.0);
    let x = cross(ui);
    let pick = |id: String| -> Action {
        Rc::new(move |ui| {
            with(|s| s.selected_shield = Some(id.clone()));
            if id.is_empty() {
                // "None": the shield skin comes off now, not on a second click
                with(|s| s.equip_requested = false);
                if shields::equip(&app().env, None).is_ok() {
                    toasts::show(ui, page, "check", "#3DDC97", "Shield skin taken off");
                }
            }
            refresh(ui, page);
        })
    };
    let none = cell(ui, x, CellSpec { accent: NONE_TONE, name: "None", equipped: equipped.is_none(), picture_width: None }, pick(String::new()));
    ui.add(grid, none);
    for kind in &all {
        let picture = crate::screens::store::art::shield_art(ui, kind, 96.0);
        let node = cell(
            ui,
            picture,
            CellSpec { accent: &kind.accent, name: &kind.name, equipped: equipped.as_deref() == Some(kind.id.as_str()), picture_width: Some(96.0) },
            pick(kind.id.clone()));
        if !shields::owns(&kind.id) {
            ui.set_opacity(node, 0.45); // not yours yet - in the Store
        }
        ui.add(grid, node);
    }
    let content = ui.vbox(16.0, &[grid]);
    let chosen = all.iter().find(|s| s.id == selected);
    let selected_owned = selected.is_empty() || shields::owns(&selected);
    let words = if selected_owned {
        "Your shield skin shows on the shield you hold and block with - for you and every Velo player around you. A shield with a banner on it keeps its banner.".to_string()
    } else {
        let price = chosen
            .map(|s| format!("{} Velo Coins", tiles::format(i64::from(app().net.store.price(&s.item_id(), s.price)))))
            .unwrap_or_else(|| "open the Store".into());
        format!("{} is in the Store - {price}. Buy it there and it's yours to equip here.", shields::name(&env, Some(&selected)))
    };
    let hint = widgets::label(ui, &words, &["stage-hint"]);
    ui.set_wrap_text(hint, true);
    ui.add(content, hint);
    let list = scroll(ui, content);
    ui.add(panel, list);
    let is_equipped = if selected.is_empty() { equipped.is_none() } else { equipped.as_deref() == Some(selected.as_str()) };
    if !is_equipped && selected_owned {
        let id = selected.clone();
        let toggle: Action = Rc::new(move |ui| {
            let saved = shields::equip(&app().env, (!id.is_empty()).then_some(id.as_str())).is_ok();
            let words = if !saved {
                "Couldn't save the shield"
            } else if id.is_empty() {
                "Shield skin taken off"
            } else {
                "Shield skin equipped"
            };
            toasts::show(ui, page, if saved { "check" } else { "info" }, if saved { "#3DDC97" } else { "#E9C65A" }, words);
            refresh(ui, page);
        });
        let name = shields::name(&env, (!selected.is_empty()).then_some(selected.as_str()));
        let bar = action_bar(ui, &name, false, toggle, None);
        ui.add(panel, bar);
    }
    panel
}

/// A hand / foot effect that was taken out again (its owners still have it): no code draws it, so the Locker doesn't list it.
fn retired_fx(wear_id: &str) -> bool {
    wear_id.starts_with("fx_") && velo_ui::effects::limb::effect(wear_id).is_none()
}

/// The hand and foot effects you wear (id without "wear_", colour or -1): drawn live on the 3D player.
pub(crate) fn worn_limb_fx(env: &velo_core::env::EnvRef) -> Vec<(String, i32)> {
    ["wrist", "ankle"]
        .into_iter()
        .filter_map(|slot| wear::equipped(env, slot))
        .filter_map(|id| velo_ui::effects::limb::effect(&id).map(|fx| (fx.to_string(), velo_core::shared::wear_tint::rgb(wear::color(env, &id)))))
        .collect()
}

fn kill_fx_stage(ui: &mut Ui) -> NodeId {
    let env = app().env.clone();
    let id = selected_kill_fx_id();
    with(|s| s.killfx_card = None);
    if kill_fx::by_id(&env, &id).is_none() {
        let name = if id.is_empty() { "No kill effect".to_string() } else { kill_fx::name(&env, Some(&id)) };
        let line = widgets::label(ui, &name, &["v-strong"]);
        let hint = muted(ui, if id.is_empty() { "Pick one on the right" } else { "Free \u{b7} vanilla particles and sounds - see it in game" });
        let skull = icons::icon(ui, "skull", 34.0, Rgba::web("#5A5A63"));
        let boxed = ui.vbox(8.0, &[skull, line, hint]);
        ui.set_alignment(boxed, Pos::Center);
        return boxed;
    }
    let Some(kind) = velo_ui::effects::killfx::kind(&id) else { return ui.region() };
    let env2 = env.clone();
    let sound = id.clone();
    let on_start = move |_: &mut Ui| {
        if with(|s| std::mem::take(&mut s.killfx_sound)) {
            kill_fx_sound::play(&sound);
        }
    };
    let card = aura_fx::kill_fx_card(ui, &env, kind, move || kill_fx::settings(&env2, &id), 340.0, 420.0, on_start, |_| kill_fx_sound::stop());
    with(|s| s.killfx_card = Some(card));
    card
}

fn kill_fx_panel(ui: &mut Ui, page: NodeId) -> NodeId {
    let env = app().env.clone();
    let equipped = kill_fx::equipped(&env);
    let selected = selected_kill_fx_id();
    let owned: Vec<_> = kill_fx::all(&env).into_iter().filter(|k| kill_fx::owns(&k.id)).collect();
    let more = store_link(ui, "Get more");
    let panel = panel_shell(ui, "Kill effects", owned.len() + kill_fx::FREE.len(), &[more]);
    let grid = tiles::grid(ui, CELL_MIN, 8.0);
    let add = |ui: &mut Ui, id: &str, art_node: NodeId, picture_width: Option<f64>| {
        let env = app().env.clone();
        let accent = kill_fx::by_id(&env, id).map_or_else(|| NONE_TONE.to_string(), |k| k.accent);
        let name = kill_fx::name(&env, (!id.is_empty()).then_some(id));
        let is_equipped = if id.is_empty() { equipped.is_none() } else { equipped.as_deref() == Some(id) };
        let pick = id.to_string();
        let node = cell(
            ui,
            art_node,
            CellSpec { accent: &accent, name: &name, equipped: is_equipped, picture_width },
            Rc::new(move |ui| {
                let heard = kill_fx::ids().any(|i| i == pick);
                with(|s| {
                    s.selected_killfx = Some(pick.clone());
                    s.killfx_sound = heard;
                });
                kill_fx_sound::stop();
                if pick.is_empty() {
                    // "None": the effect is taken off now, not on a second click
                    with(|s| s.equip_requested = false);
                    let _ = kill_fx::equip(&app().env, None);
                }
                refresh(ui, page);
            }));
        ui.add(grid, node);
    };
    let x = cross(ui);
    add(ui, "", x, None);
    for (id, _) in kill_fx::FREE {
        let free = ui.label("FREE");
        ui.set_style(free, "-fx-text-fill: #7be07b; -fx-font-weight: bold; -fx-font-size: 11px;");
        let skull = icons::icon(ui, "skull", 26.0, Rgba::web("#C9C9D1"));
        let art_node = ui.vbox(6.0, &[skull, free]);
        ui.set_alignment(art_node, Pos::Center);
        ui.set_min_size(art_node, 150.0, 104.0);
        add(ui, id, art_node, None);
    }
    for kind in &owned {
        let picture = art::kill_fx_art(ui, kind, 150.0, 104.0);
        add(ui, &kind.id, picture, Some(150.0));
    }
    let content = ui.vbox(16.0, &[grid]);
    // settings: how loud, which colour
    let settings = ui.vbox(10.0, &[]);
    let title = widgets::label(ui, "Settings", &["v-h3"]);
    let volume = item_pages::kill_fx_volume(ui);
    ui.add_all(settings, &[title, volume]);
    if let Some(kind) = kill_fx::by_id(&env, &selected) {
        let replay = item_pages::kill_fx_replay(ui, |ui| {
            if stage::world() {
                KILL_SOUND.with(|sound| sound.set(true));
                stage::replay_kill(ui);
                return;
            }
            if let Some(card) = with(|s| {
                s.killfx_sound = true;
                s.killfx_card
            }) {
                aura_fx::restart_kill_fx(ui, card);
            }
        });
        let colours = item_pages::kill_fx_colours(ui, &kind, Rc::new(|_| {}));
        ui.add_all(settings, &[replay, colours]);
    } else if selected == "free_burst" || selected == "free_confetti" {
        let colours = free_colours(ui);
        ui.add(settings, colours);
    }
    let when = widgets::label(ui, "When it plays (only your kills or any player) is the Kill Effects module's setting in game.", &["stage-hint"]);
    ui.set_wrap_text(when, true);
    ui.add(settings, when);
    ui.add_class(settings, "card");
    ui.set_padding(settings, 16.0);
    settings_place(ui, content, settings);
    let list = scroll(ui, content);
    ui.add(panel, list);
    let is_equipped = if selected.is_empty() { equipped.is_none() } else { equipped.as_deref() == Some(selected.as_str()) };
    if !is_equipped || !selected.is_empty() {
        let id = selected.clone();
        let toggle: Action = Rc::new(move |ui| {
            let value = (!is_equipped && !id.is_empty()).then_some(id.as_str());
            let _ = kill_fx::equip(&app().env, value);
            if value.is_some() {
                toasts::show(ui, page, "check", "#3DDC97", "Kill effect equipped - it plays in your next game");
            }
            refresh(ui, page);
        });
        let name = kill_fx::name(&env, (!selected.is_empty()).then_some(selected.as_str()));
        let bar = action_bar(ui, &name, is_equipped, toggle, None);
        ui.add(panel, bar);
    }
    panel
}

// bodywear

/// The Headwear tab (hats, ears, glasses, masks) or the Bodywear tab (the other slots): a category at a time; click an
/// item you own to try it on, wear it, and colour recolourable ones. The Hands slot is two categories: the watches and
/// the hand effects (Hand FX); Foot FX is the ankle slot.
fn wear_panel(ui: &mut Ui, page: NodeId, head: bool) -> NodeId {
    let env = app().env.clone();
    let all: Vec<_> = wear::all(&env).into_iter().filter(|w| !retired_fx(&w.id)).collect();
    // the list narrows to the group chosen in the category list
    let only = categories::chosen("locker");
    let listed: Vec<_> = listed_wear(head).into_iter().filter(|w| only.as_deref().is_none_or(|g| categories::wear_group(w) == g)).collect();
    // the slot the colour controls and "None" act on: the pick's, else the group's, else what it was
    let picked = with(|s| s.selected_wear.clone());
    let lead = picked.as_deref().and_then(|id| listed.iter().find(|w| w.id == id)).or_else(|| only.as_ref().and_then(|_| listed.first()));
    let lead = lead.map(|w| w.slot.clone());
    let wear_slot = with(|s| {
        if wear::headwear(s.wear_slot) != head {
            // coming from the other tab: its first slot
            s.wear_slot = wear::SLOTS.into_iter().find(|slot| wear::headwear(slot) == head).unwrap_or("head");
            s.selected_wear = None;
        }
        if let Some(slot) = &lead {
            s.wear_slot = wear::SLOTS.into_iter().find(|x| x == slot).unwrap_or(s.wear_slot);
        }
        s.wear_slot
    });
    // a retired effect still in the slot draws nothing, so it counts as nothing worn
    let equipped = wear::equipped(&env, wear_slot).filter(|id| !retired_fx(id));
    let selected = with(|s| s.selected_wear.clone()).unwrap_or_else(|| equipped.clone().unwrap_or_default());
    wear::set_preview(wear_slot, (!selected.is_empty()).then_some(selected.as_str()));
    let owned: Vec<_> = all.iter().filter(|w| wear::owns(&w.id)).cloned().collect();
    let more = store_link(ui, "Get more");
    let title = if head { "Headwear" } else { "Bodywear" };
    let panel = panel_shell(ui, title, owned.iter().filter(|w| wear::headwear(&w.slot) == head).count(), &[more]);
    let grid = tiles::grid(ui, CELL_MIN, 8.0);
    let add = |ui: &mut Ui, id: &str, art_node: NodeId, picture_width: Option<f64>| {
        let kind = all.iter().find(|w| w.id == id);
        let accent = kind.map_or(NONE_TONE, |k| k.accent.as_str());
        let name = if id.is_empty() { "None" } else { kind.map_or(id, |k| k.name.as_str()) };
        let is_equipped = match kind {
            _ if id.is_empty() => equipped.is_none(),
            Some(k) => wear::equipped(&env, &k.slot).as_deref() == Some(id),
            None => false,
        };
        let pick = id.to_string();
        let node = cell(
            ui,
            art_node,
            CellSpec { accent, name, equipped: is_equipped, picture_width },
            Rc::new(move |ui| {
                with(|s| s.selected_wear = Some(pick.clone()));
                if pick.is_empty() {
                    // "None": the slot is emptied now, not on a second click
                    with(|s| s.equip_requested = false);
                    let _ = wear::equip(&app().env, wear_slot, None);
                    wear::clear_preview();
                }
                refresh(ui, page);
            }));
        if !id.is_empty() && !wear::owns(id) {
            ui.set_opacity(node, 0.45); // not yours yet - in the Store
        }
        ui.add(grid, node);
    };
    // "None" empties one slot, so it needs one group to speak for
    if only.is_some() {
        let x = cross(ui);
        add(ui, "", x, None);
    }
    for kind in &listed {
        let picture = art::wear_art(ui, kind, 150.0);
        add(ui, &kind.id, picture, Some(150.0));
    }
    let content = ui.vbox(16.0, &[grid]);
    let selected_type = all.iter().find(|w| w.id == selected);
    let selected_owned = selected_type.is_none_or(|k| wear::owns(&k.id));
    let height = selected_type.is_some_and(|k| wear::owns(&k.id) && wear::adjustable(&k.slot));
    if let Some(kind) = selected_type.filter(|k| selected_owned && (k.tintable() || height)) {
        let settings = ui.vbox(14.0, &[]);
        if kind.tintable() {
            let colour = item_pages::wear_colour(ui, kind);
            ui.add(settings, colour);
        }
        if height {
            let placement = item_pages::wear_placement(ui, kind);
            ui.add(settings, placement);
        }
        ui.add_class(settings, "card");
        ui.set_padding(settings, 16.0);
        settings_place(ui, content, settings);
    }
    if let Some(kind) = selected_type.filter(|_| !selected_owned) {
        let price = tiles::format(i64::from(app().net.store.price(&kind.item_id(), kind.price)));
        let line = muted(ui, &format!("{} isn't yours yet - {price} Velo Coins in the Store.", kind.name));
        ui.set_wrap_text(line, true);
        ui.add(content, line);
    }
    if listed.is_empty() {
        let none = muted(ui, if head { "Nothing here yet - the Store has hats, ears, glasses, masks and headbands." } else { "Nothing here yet - the Store has scarves, chains, watches, shoes and backpacks." });
        ui.set_wrap_text(none, true);
        ui.add(content, none);
    }
    let list = scroll(ui, content);
    ui.add(panel, list);
    let is_equipped = if selected.is_empty() { equipped.is_none() } else { equipped.as_deref() == Some(selected.as_str()) };
    if !selected.is_empty() && selected_owned {
        let name = selected_type.map_or_else(|| selected.clone(), |k| k.name.clone());
        let id = selected.clone();
        let toggle: Action = Rc::new(move |ui| {
            let _ = wear::equip(&app().env, wear_slot, (!is_equipped).then_some(id.as_str()));
            wear::clear_preview();
            with(|s| s.selected_wear = None);
            refresh(ui, page);
        });
        let bar = action_bar(ui, &name, is_equipped, toggle, None);
        ui.add(panel, bar);
    }
    panel
}

/// The free Color Burst / Confetti Rain colour.
fn free_colours(ui: &mut Ui) -> NodeId {
    let label = widgets::label(ui, "Colour (Color Burst, Confetti Rain)", &["page-subtitle"]);
    let swatches = ui.hbox(6.0, &[]);
    let current = kill_fx::free_color(&app().env) & 0xFF_FFFF;
    let cells: Rc<RefCell<Vec<(NodeId, i32)>>> = Rc::default();
    let style = |rgb: i32, on: bool| {
        format!(
            "-fx-background-color: #{rgb:06x}; -fx-background-radius: 6; -fx-border-radius: 6; -fx-border-width: 2; -fx-cursor: hand; -fx-border-color: {};",
            if on { "white" } else { "transparent" }
        )
    };
    for (i, rgb) in fx_colors::PALETTE.into_iter().enumerate() {
        let cell = ui.region();
        widgets::fixed(ui, cell, 22.0, 22.0);
        ui.set_style(cell, &style(rgb, rgb == current));
        widgets::tooltip(ui, cell, fx_colors::PALETTE_NAMES[i]);
        let all = cells.clone();
        ui.on_mouse_clicked(cell, move |ui, _| {
            let _ = kill_fx::set_free_color(&app().env, 0xFF00_0000u32 as i32 | rgb);
            for (other, c) in all.borrow().iter() {
                ui.set_style(*other, &style(*c, *c == rgb));
            }
        });
        cells.borrow_mut().push((cell, rgb));
        ui.add(swatches, cell);
    }
    ui.vbox(6.0, &[label, swatches])
}

// emotes

fn selected_emote_id() -> String {
    let env = app().env.clone();
    let (selected, wheel) = with(|s| (s.selected_emote.clone(), s.wheel_slot));
    if selected.as_ref().is_none_or(|id| !emotes::owns(id)) {
        let next = emotes::slot(&env, wheel).or_else(|| emotes::owned(&env).first().map(|e| e.id.clone()));
        with(|s| s.selected_emote = next.clone());
        return next.unwrap_or_default();
    }
    selected.unwrap_or_default()
}

/// Your emote wheel: pick a slot (1-8), then one of your emotes to put there.
fn emotes_panel(ui: &mut Ui, page: NodeId) -> NodeId {
    let env = app().env.clone();
    let owned = emotes::owned(&env);
    selected_emote_id();
    let more = store_link(ui, "Get more");
    let panel = panel_shell(ui, "Emotes", owned.len(), &[more]);
    let wheel = ui.flow(8.0, 8.0, &[]);
    let wheel_slot = with(|s| s.wheel_slot);
    for i in 0..emotes::SLOTS {
        let id = emotes::slot(&env, i);
        let name = id.as_ref().map_or_else(|| "Empty".to_string(), |id| emotes::by_id(&env, id).map_or_else(|| id.clone(), |e| e.name));
        let b = widgets::button(ui, &format!("{}  {name}", i + 1), &["v-btn", "v-btn-small", if i == wheel_slot { "v-primary" } else { "v-ghost" }]);
        ui.set_min_width(b, 112.0);
        ui.on_action(b, move |ui, _| {
            let id = id.clone();
            with(|s| {
                s.wheel_slot = i;
                if id.is_some() {
                    s.selected_emote = id;
                }
            });
            refresh(ui, page);
        });
        ui.add(wheel, b);
    }
    let grid = tiles::grid(ui, CELL_MIN, 8.0);
    for emote in &owned {
        let on_slot = emotes::slot_of(&env, &emote.id);
        let figure = emote_figure::create_still(ui, &env, emote, 150.0, 104.0);
        let name = on_slot.map_or_else(|| emote.name.clone(), |s| format!("{} \u{b7} {}", s + 1, emote.name));
        let (id, title) = (emote.id.clone(), emote.name.clone());
        let node = cell(
            ui,
            figure,
            CellSpec { accent: &emote.accent, name: &name, equipped: on_slot.is_some(), picture_width: None },
            Rc::new(move |ui| {
                let at = with(|s| {
                    s.selected_emote = Some(id.clone());
                    s.wheel_slot
                });
                let _ = emotes::set_slot(&app().env, at, Some(&id));
                toasts::show(ui, page, "check", "#3DDC97", &format!("{title} is on slot {} - in your next game", at + 1));
                refresh(ui, page);
            }));
        ui.add(grid, node);
    }
    let content = ui.vbox(16.0, &[wheel, grid]);
    if owned.is_empty() {
        let empty = empty_state(ui, "No emotes yet", "Wave, dance, flex and celebrate - each emote with its own particles and sounds.", "Browse emotes");
        ui.rebuild(content, &[empty]);
    }
    let list = scroll(ui, content);
    ui.add(panel, list);
    if let Some(id) = emotes::slot(&env, wheel_slot) {
        let name = emotes::by_id(&env, &id).map(|e| e.name).unwrap_or_default();
        let toggle: Action = Rc::new(move |ui| {
            let at = with(|s| s.wheel_slot);
            let _ = emotes::set_slot(&app().env, at, None);
            refresh(ui, page);
        });
        let bar = action_bar(ui, &format!("Slot {}: {name}", wheel_slot + 1), true, toggle, None);
        ui.add(panel, bar);
    }
    panel
}

// skins

fn skins_panel(ui: &mut Ui, page: NodeId) -> NodeId {
    let env = app().env.clone();
    let skins = skin_library::all(&env);
    let equipped = skin_library::equipped_id(&env);
    let panel = panel_shell(ui, "Skins", skins.len() + 1, &[]);
    let status = muted(ui, "");
    ui.set_wrap_text(status, true);

    let player = ui.text_field("");
    ui.set_prompt_text(player, "Copy a player's skin: username");
    ui.set_hgrow(player, Priority::Always);
    let add = widgets::button(ui, "Add", &["v-btn", "v-btn-small"]);
    let add_player = move |ui: &mut Ui| {
        let query = ui.get_text(player).trim().to_string();
        if query.is_empty() {
            return;
        }
        ui.set_text(status, &format!("Looking up {query}"));
        let env = app().env.clone();
        kit::run(
            ui,
            move || skin_library::add_from_player(&env, &query).map_err(|e| e.to_string()),
            move |ui, skin| {
                ui.set_text(player, "");
                with(|s| s.selected_skin = skin.id.clone());
                refresh(ui, page);
            },
            move |ui, e| ui.set_text(status, &e),
        );
    };
    ui.on_action(add, move |ui, _| add_player(ui));
    ui.on_action(player, move |ui, _| add_player(ui));
    let slim = ui.check_box("Slim");
    let upload = widgets::button(ui, "Upload PNG", &["v-btn", "v-btn-small"]);
    let glyph = icons::icon(ui, "upload", 14.0, Rgba::web("#E4E4E8"));
    ui.set_graphic(upload, Some(glyph));
    ui.on_action(upload, move |ui, _| {
        let chooser = FileChooser::new("Choose a skin PNG (64x64)").filter("Skin PNG", &["*.png"]);
        ui.show_open_dialog(chooser, move |ui, file| {
            let Some(file) = file else { return };
            let name = file.file_name().map(|n| n.to_string_lossy().to_string()).unwrap_or_default();
            let name = name.strip_suffix(".png").map(str::to_string).unwrap_or(name);
            let is_slim = ui.is_selected(slim);
            let env = app().env.clone();
            kit::run(
                ui,
                move || {
                    let bytes = std::fs::read(&file).map_err(|e| e.to_string())?;
                    skin_library::add_png(&env, &name, &bytes, is_slim).map_err(|e| e.to_string())
                },
                move |ui, skin| {
                    with(|s| s.selected_skin = skin.id.clone());
                    refresh(ui, page);
                },
                move |ui, e| ui.set_text(status, &e),
            );
        });
    });
    // two rows: one is too narrow for all four
    let copy_row = ui.hbox(8.0, &[player, add]);
    ui.set_alignment(copy_row, Pos::CenterLeft);
    let file_row = ui.hbox(8.0, &[upload, slim]);
    ui.set_alignment(file_row, Pos::CenterLeft);
    let add_row = ui.vbox(8.0, &[copy_row, file_row]);

    let grid = tiles::grid(ui, CELL_MIN, 8.0);
    let selected = with(|s| s.selected_skin.clone());
    // the account's skin is a normal entry (copied in below), marked as worn
    for skin in &skins {
        let art_node = match skins_section::front(skin) {
            Some(front) => {
                let view = ui.image_view(Some(front));
                ui.set_fit_height(view, 96.0);
                ui.set_preserve_ratio(view, true);
                view
            }
            None => icons::icon(ui, "skin", 26.0, Rgba::web("#5A5A63")),
        };
        let id = skin.id.clone();
        let name = skin.name.clone().unwrap_or_default();
        let node = cell(
            ui,
            art_node,
            CellSpec { accent: "#bca6ff", name: &name, equipped: skin.id == equipped && equipped.is_some(), picture_width: None },
            Rc::new(move |ui| {
                with(|s| s.selected_skin = id.clone());
                refresh(ui, page);
            }));
        ui.add(grid, node);
    }
    let list = scroll(ui, grid);
    ui.add_all(panel, &[add_row, list, status]);
    let chosen = selected.as_ref().and_then(|id| skins.iter().find(|s| s.id.as_ref() == Some(id))).cloned();
    if let Some(chosen) = chosen {
        let is_equipped = chosen.id == equipped && equipped.is_some();
        let name = chosen.name.clone().unwrap_or_default();
        let title = format!("{name}{}", if chosen.slim { "  \u{b7}  slim" } else { "  \u{b7}  classic" });
        let (skin, skin_name) = (chosen.clone(), name.clone());
        let toggle: Action = Rc::new(move |ui| {
            if is_equipped {
                return;
            }
            if app().session().is_none() {
                ui.set_text(status, "Sign in first.");
                return;
            }
            ui.set_text(status, &format!("Uploading {skin_name} to your Minecraft account"));
            let (skin, skin_name) = (skin.clone(), skin_name.clone());
            app().require_signed_in(
                ui,
                Rc::new(move |ui, fresh| {
                    let (env, skin, skin_name) = (app().env.clone(), skin.clone(), skin_name.clone());
                    kit::run(
                        ui,
                        move || skin_library::equip(&env, &skin, fresh.access_token(), &fresh.uuid).map_err(|e| e.to_string()),
                        move |ui, ()| {
                            cosmetic_ui::forget_skin();
                            toasts::show(ui, page, "check", "#3DDC97", &format!("Skin changed to {skin_name}"));
                            refresh(ui, page);
                        },
                        move |ui, e| ui.set_text(status, &e),
                    );
                }),
            );
        });
        let skin = chosen.clone();
        let delete: Action = Rc::new(move |ui| match skin_library::delete(&app().env, &skin) {
            Ok(()) => {
                with(|s| s.selected_skin = None);
                refresh(ui, page);
            }
            Err(e) => ui.set_text(status, &format!("Couldn't delete: {e}")),
        });
        let bar = action_bar(ui, &title, is_equipped, toggle, Some(delete));
        ui.add(panel, bar);
    }
    // the skin on your account is kept in the list by itself - added once, and only if it isn't there yet
    auto_copy_account_skin(ui, page);
    panel
}

fn auto_copy_account_skin(ui: &mut Ui, page: NodeId) {
    let Some(session) = app().session() else { return };
    if !with(|s| s.skin_copy_checked.insert(session.uuid.clone())) {
        return;
    }
    let (fetcher, env, uuid) = (app().net.skin.clone(), app().env.clone(), session.uuid.clone());
    widgets::background(
        ui,
        move || -> Result<bool, String> {
            let Some(data) = fetcher.fetch(&session) else { return Ok(false) };
            let same = match skin_library::find_same(&env, &data.png_bytes) {
                None => skin_library::add_png(&env, &session.username, &data.png_bytes, data.slim).map_err(|e| e.to_string())?,
                Some(same) if same.id == skin_library::equipped_id(&env) => return Ok(false),
                Some(same) => same,
            };
            // the one on the account is the one worn
            skin_library::mark_equipped(&env, &same).map_err(|e| e.to_string())?;
            Ok(true)
        },
        move |ui, done| match done {
            Ok(true) => refresh(ui, page),
            Ok(false) => {}
            // offline / unreadable: try again next launcher start
            Err(_) => with(|s| {
                s.skin_copy_checked.remove(&uuid);
            }),
        },
    );
}
