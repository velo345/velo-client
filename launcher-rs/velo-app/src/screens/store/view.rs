//! `ui/StoreView` and `LauncherApp.showStore`: Featured (the current collection, categories, daily picks, Velo+ and
//! coins, auras, emotes, cloaks), a tab per kind, Bundles, Velo+ and the Wishlist. The collection banner shows the
//! pair's picture (the 3D showcase needs `Wings3D`, not ported).

use super::{art, item_pages, sale, tiles, web_code};
use crate::app::{app, App};
use crate::screens::parts::{self, Kind};
use crate::screens::kit;
use crate::shell::stage;
use crate::{res, widgets};
use serde_json::Value;
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_core::data::store_items::{self, StoreItem};
use velo_core::data::{auras, badges, emotes, kill_fx, pets, shields, wear, wings};
use velo_ui::prelude::*;

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Page {
    Featured,
    Wings,
    Capes,
    Auras,
    Emotes,
    KillFx,
    Headwear,
    Wear,
    Pets,
    Shields,
    Bundles,
    Plus,
    Wishlist,
    Owned,
}

const PAGES: [(Page, &str); 12] = [
    (Page::Featured, "Featured"),
    (Page::Wings, "Wings"),
    (Page::Capes, "Cloaks"),
    (Page::Auras, "Auras"),
    (Page::Emotes, "Emotes"),
    (Page::KillFx, "Kill FX"),
    (Page::Headwear, "Headwear"),
    (Page::Wear, "Bodywear"),
    (Page::Pets, "Pets"),
    (Page::Shields, "Shields"),
    (Page::Bundles, "Bundles"),
    (Page::Plus, "Velo+"),
];

thread_local! {
    /// Which tab was open last (kept while the launcher runs).
    static PAGE: Cell<Page> = const { Cell::new(Page::Featured) };
    /// The bundle whose page is open, or None for the store's tabs.
    static OPEN_BUNDLE: RefCell<Option<String>> = const { RefCell::new(None) };
    /// Known once the server answered: a linked Discord hides the banner right away on the next build.
    static DISCORD_LINKED: Cell<Option<bool>> = const { Cell::new(None) };
    /// What the top-bar search holds (lower case, trimmed): the tabs list only the items whose name contains it.
    static QUERY: RefCell<String> = const { RefCell::new(String::new()) };
    /// The top-bar search field, so "Clear search" can empty it.
    static SEARCH: Cell<Option<NodeId>> = const { Cell::new(None) };
}

fn query() -> String {
    QUERY.with(|q| q.borrow().clone())
}

fn searching() -> bool {
    QUERY.with(|q| !q.borrow().is_empty())
}

/// Whether an item called `name` stays in the lists (everything does while nothing is typed).
fn hit(name: &str) -> bool {
    QUERY.with(|q| {
        let q = q.borrow();
        q.is_empty() || name.to_lowercase().contains(q.as_str())
    })
}

fn page_now() -> Page {
    page()
}

fn page() -> Page {
    PAGE.with(Cell::get)
}

fn set_page(p: Page) {
    PAGE.with(|c| c.set(p));
    close_subpage();
    SELECTED.with(|s| *s.borrow_mut() = None);
}

/// `showFeaturedTab` / `showPlusTab` / ...
pub fn show_tab(p: Page) {
    set_page(p);
}

pub fn subpage_open() -> bool {
    OPEN_BUNDLE.with(|b| b.borrow().is_some())
}

/// Back to the tabs: closes an open bundle page.
pub fn close_subpage() {
    OPEN_BUNDLE.with(|b| *b.borrow_mut() = None);
}

/// Dev (screenshot tour): the Bundles tab, or the first bundle's own page.
pub fn show_bundles_for_tour(open_first: bool) {
    set_page(Page::Bundles);
    if open_first {
        let first = bundles().first().map(|b| b.id.clone());
        OPEN_BUNDLE.with(|b| *b.borrow_mut() = first);
    }
}

/// `LauncherApp.showStore`.
pub fn show(app_: &Rc<App>, ui: &mut Ui) {
    app_.set_current_page(show);
    // already on show: the figure and the glass stay, only the lists change
    if let Some(kept) = staged(ui) {
        app_.set_active_page(ui, "store");
        update(ui, kept);
        return stage_up(ui);
    }
    let page = build(ui);
    app_.set_active_page(ui, "store");
    app_.set_content(ui, page);
    app_.shell().top_bar.set_own_search(ui, true);
    if stage::world() {
        stage_up(ui);
    }
    // the server's wings catalog (new pairs, prices, what's for sale), then the page again if it changed
    let env = app_.env.clone();
    let page = app_.current_page_token();
    widgets::background(
        ui,
        move || wings::refresh(&env),
        move |ui, changed| {
            if changed {
                art::forget_wings();
                app().rerun_if_still_on(ui, &page);
            }
        },
    );
    // server prices for the cards (shown on the next visit if they weren't loaded yet)
    let store = app_.net.store.clone();
    std::thread::spawn(move || {
        // the bundled prices stay if this fails
        let _ = store.catalog();
    });
}

fn rebuild(ui: &mut Ui) {
    show(&app(), ui);
}

fn go(ui: &mut Ui, p: Page) {
    set_page(p);
    // another tab: its list starts at the top (in place, `update` does that itself)
    if staged(ui).is_none() {
        app().scroll_from_top_once();
    }
    rebuild(ui);
}

// ---- the figure in the place ----

#[derive(Clone, Copy)]
struct World {
    holder: NodeId,
    info: NodeId,
    tag: Option<NodeId>,
}

thread_local! {
    static WORLD: Cell<Option<World>> = const { Cell::new(None) };
    /// The item the figure tries on (its store item id).
    static SELECTED: RefCell<Option<String>> = const { RefCell::new(None) };
    static OPENING: Cell<bool> = const { Cell::new(false) };
}

/// Whether the Store with its figure is on screen, so an item can be put straight on it.
pub fn world_up(ui: &mut Ui) -> bool {
    OPENING.with(Cell::get) || WORLD.with(Cell::get).is_some_and(|w| ui.exists(w.info) && ui.window_of(w.info).is_some())
}

pub fn set_selected(item_id: &str) {
    wear::clear_preview();
    SELECTED.with(|s| *s.borrow_mut() = Some(item_id.to_string()));
}

pub fn holder() -> Option<NodeId> {
    WORLD.with(Cell::get).map(|w| w.holder)
}

/// The block under the figure, and what the figure wears with it.
pub fn show_info(ui: &mut Ui, block: Option<NodeId>, look: stage::Look) {
    let Some(world) = WORLD.with(Cell::get).filter(|w| ui.exists(w.info)) else { return };
    ui.rebuild(world.info, block.as_slice());
    stage::wear(ui, world.holder, world.tag, look);
}

fn stage_up(ui: &mut Ui) {
    OPENING.with(|o| o.set(true));
    let id = SELECTED.with(|s| s.borrow().clone()).or_else(default_item);
    if !id.is_some_and(|id| open_by_id(ui, &id)) {
        show_info(ui, None, stage::Look::equipped());
    }
    OPENING.with(|o| o.set(false));
}

/// The first thing the open tab offers.
fn default_item() -> Option<String> {
    let env = app().env.clone();
    match page() {
        Page::Featured => {
            let collection = wings::featured(&env);
            let list = collection.map(|c| wings::in_collection(&env, &c.id)).unwrap_or_default();
            list.first().cloned().or_else(|| wings::for_sale(&env).into_iter().next()).map(|w| w.item_id())
        }
        Page::Wings => wings::for_sale(&env).first().map(|w| w.item_id()),
        Page::Capes => store_items::all(&env).into_iter().find(|i| i.in_store).map(|i| i.id),
        Page::Auras => auras::all(&env).into_iter().find(|a| a.in_store).map(|a| a.item_id()),
        Page::Emotes => emotes::for_sale(&env).first().map(|e| e.item_id()),
        Page::KillFx => kill_fx::all(&env).into_iter().find(|k| k.in_store).map(|k| k.item_id()),
        p @ (Page::Headwear | Page::Wear) => {
            wear::all(&env).into_iter().find(|w| w.in_store && wear::headwear(&w.slot) == (p == Page::Headwear)).map(|w| w.item_id())
        }
        Page::Pets => pets::store_pets(&env).into_iter().find(|p| p.in_store).map(|p| p.item_id),
        Page::Shields => shields::all(&env).into_iter().find(|s| s.in_store).map(|s| s.item_id()),
        Page::Owned => owned_first(),
        Page::Bundles | Page::Plus | Page::Wishlist => None,
    }
}

/// Dev (screenshot tour): the item's page, listed in the shop or not.
pub fn tour_item(ui: &mut Ui, item_id: &str) {
    set_selected(item_id);
    open_by_id(ui, item_id);
}

/// Opens whatever item carries `item_id`; false if it's unknown here.
fn open_by_id(ui: &mut Ui, item_id: &str) -> bool {
    let env = app().env.clone();
    let app_ = app();
    if let Some(w) = wings::all(&env).iter().find(|w| w.item_id() == item_id).cloned() {
        item_pages::show_wings(&app_, ui, &w);
    } else if let Some(a) = auras::all(&env).into_iter().find(|a| a.item_id() == item_id) {
        item_pages::show_aura(&app_, ui, &a);
    } else if let Some(e) = emotes::all(&env).into_iter().find(|e| e.item_id() == item_id) {
        item_pages::show_emote(&app_, ui, &e);
    } else if let Some(k) = kill_fx::all(&env).into_iter().find(|k| k.item_id() == item_id) {
        item_pages::show_kill_fx(&app_, ui, &k);
    } else if let Some(s) = shields::all(&env).into_iter().find(|s| s.item_id() == item_id) {
        item_pages::show_shield(&app_, ui, &s);
    } else if let Some(p) = pets::store_pets(&env).into_iter().find(|p| p.item_id == item_id) {
        item_pages::show_pet(&app_, ui, &p);
    } else if let Some(w) = wear::all(&env).into_iter().find(|w| w.item_id() == item_id) {
        item_pages::show_wear(&app_, ui, &w);
    } else if let Some(c) = store_items::all(&env).into_iter().find(|c| c.id == item_id) {
        item_pages::show_cape(&app_, ui, &c);
    } else {
        return false;
    }
    true
}

/// The parts of the Store in the place that are swapped while the figure and the glass stay.
#[derive(Clone)]
struct Staged {
    body: NodeId,
    /// holds the category list
    rail: NodeId,
    /// holds the title and the items
    main: NodeId,
    /// the tab and bundle on show
    view: (Page, Option<String>),
}

thread_local! {
    static STAGED: RefCell<Option<Staged>> = const { RefCell::new(None) };
}

fn view_now() -> (Page, Option<String>) {
    (page(), OPEN_BUNDLE.with(|b| b.borrow().clone()))
}

/// The Store in the place, while it is the page on show.
fn staged(ui: &Ui) -> Option<Staged> {
    let content = app().content();
    STAGED.with(|s| s.borrow().clone()).filter(|s| ui.exists(s.body) && ui.parent(s.body) == Some(content) && ui.children(content).first() == Some(&s.body))
}

fn update(ui: &mut Ui, mut kept: Staged) {
    let (strip, main) = parts_of(ui);
    let view = view_now();
    if view == kept.view {
        kit::keep_scroll_set(ui, kept.rail, strip);
        kit::keep_scroll_set(ui, kept.main, main);
    } else {
        // the list of categories keeps its place, the items start at the top
        kit::keep_scroll_set(ui, kept.rail, strip);
        ui.rebuild(kept.main, &[main]);
        velo_ui::glass::glass::apply_now(ui, main);
        kept.view = view;
    }
    STAGED.with(|s| *s.borrow_mut() = Some(kept));
}

/// The categories and the items float over the place; you stand between them wearing what you picked.
fn world_page(ui: &mut Ui, strip: NodeId, main: NodeId) -> NodeId {
    ui.set_min_height(strip, 0.0);
    ui.set_max_height(strip, USE_PREF_SIZE);
    let panel_box = ui.vbox(0.0, &[strip]);
    ui.set_padding(panel_box, 8.0);
    ui.add_class(panel_box, "v-float");
    ui.set_min_height(panel_box, 0.0);
    ui.set_max_height(panel_box, USE_PREF_SIZE);
    let rail = ui.vbox(0.0, &[panel_box]);
    ui.set_min_width(rail, 196.0);
    ui.set_max_width(rail, 196.0);
    ui.set_pick_on_bounds(rail, false);
    let (middle, holder) = stage::new(ui, stage::Kind::Store);
    let tag = stage::tag(ui, middle);
    let info = ui.vbox(0.0, &[]);
    ui.set_alignment(info, Pos::BottomCenter);
    ui.set_pick_on_bounds(info, false);
    ui.set_max_size(info, 480.0, USE_PREF_SIZE);
    ui.set_child_alignment(info, Pos::BottomCenter);
    ui.add(middle, info);
    WORLD.with(|w| w.set(Some(World { holder, info, tag })));
    let inner = main;
    let main = ui.vbox(0.0, &[inner]);
    ui.add_class(main, "v-float");
    ui.set_padding(main, (14.0, 14.0, 0.0, 14.0));
    ui.set_hgrow(main, Priority::Never);
    ui.set_min_width(main, 420.0);
    ui.set_pref_width(main, 520.0);
    ui.set_max_width(main, 540.0);
    let body = ui.hbox(14.0, &[rail, middle, main]);
    ui.add_classes(body, &["page", "v-store", "v-staged"]);
    STAGED.with(|s| *s.borrow_mut() = Some(Staged { body, rail: panel_box, main, view: view_now() }));
    body
}

/// Categories on the left; the open one's title, search and items on the right.
fn build(ui: &mut Ui) -> NodeId {
    let (strip, main) = parts_of(ui);
    if stage::world() {
        return world_page(ui, strip, main);
    }
    ui.set_hgrow(main, Priority::Always);
    ui.set_min_width(main, 0.0);
    let page = ui.hbox(18.0, &[strip, main]);
    ui.add_classes(page, &["page", "v-store"]);
    page
}

/// The category list, and the title, search and items.
fn parts_of(ui: &mut Ui) -> (NodeId, NodeId) {
    let current = page();
    let rail = rail(ui, current);
    let strip = ui.scroll_pane(Some(rail));
    ui.set_fit_to_width(strip, true);
    ui.set_hbar_policy(strip, ScrollPolicy::Never);
    ui.add_class(strip, "shop-rail-scroll");
    ui.set_min_width(strip, 180.0);
    ui.set_pref_width(strip, 180.0);
    ui.set_max_width(strip, 180.0);

    let list = content(ui, current);
    let holder = ui.vbox(0.0, &[list]);
    ui.set_vgrow(holder, Priority::Always);

    let bundle_open = OPEN_BUNDLE.with(|b| b.borrow().is_some());
    let name = match current {
        Page::Featured => "Discover",
        Page::Wishlist => "Saved",
        Page::Owned => "Owned",
        p => PAGES.iter().find(|x| x.0 == p).map_or("Store", |x| x.1),
    };
    let title = widgets::label(ui, if bundle_open { "Bundles" } else { name }, &["shop-title"]);
    ui.set_min_width(title, USE_PREF_SIZE);
    let spacer = widgets::hspacer(ui);
    // typing swaps the list under the title, not the page
    let (search_box, field) = parts::search(ui, "Search the store", move |ui, text| {
        let q = text.trim().to_lowercase();
        if q == query() {
            return;
        }
        QUERY.with(|c| *c.borrow_mut() = q);
        if ui.exists(holder) {
            let list = content(ui, page_now());
            ui.rebuild(holder, &[list]);
        }
    });
    ui.set_pref_width(search_box, 260.0);
    ui.set_text(field, &query());
    SEARCH.with(|c| c.set(Some(field)));
    let tools = ui.hbox(8.0, &[title, spacer, search_box]);
    ui.set_alignment(tools, Pos::CenterLeft);
    if app().net.store.is_owner() {
        let owner = parts::icon_button(ui, "crown", "Owner panel", |ui, _| app().navigate(ui, "owner"));
        ui.add(tools, owner);
    }

    let main = ui.vbox(12.0, &[tools, holder]);
    ui.set_vgrow(main, Priority::Always);
    (strip, main)
}

/// How many items a category holds; None where a count says nothing.
fn count(p: Page) -> Option<usize> {
    let env = app().env.clone();
    let owner = app().net.store.is_owner();
    Some(match p {
        Page::Wings => wings::for_sale(&env).len(),
        Page::Capes => store_items::all(&env).iter().filter(|i| i.in_store || store_items::owns(&i.id)).count(),
        Page::Auras => auras::all(&env).iter().filter(|a| a.in_store || auras::owns(&a.id) || owner).count(),
        Page::Emotes => emotes::all(&env).iter().filter(|e| e.in_store || emotes::owns(&e.id)).count(),
        Page::KillFx => kill_fx::all(&env).iter().filter(|k| k.in_store || kill_fx::owns(&k.id) || owner).count(),
        Page::Headwear | Page::Wear => wear::all(&env)
            .iter()
            .filter(|w| wear::headwear(&w.slot) == (p == Page::Headwear) && (w.in_store || wear::owns(&w.id) || owner))
            .count(),
        Page::Pets => pets::store_pets(&env).iter().filter(|x| x.in_store || pets::owns(x.pet.id) || owner).count(),
        Page::Shields => shields::all(&env).iter().filter(|x| x.in_store || shields::owns(&x.id) || owner).count(),
        Page::Bundles => bundles().len(),
        Page::Wishlist => wished_items().len(),
        Page::Owned => Owned::load(false).len(),
        Page::Featured | Page::Plus => return None,
    })
}

fn rail(ui: &mut Ui, current: Page) -> NodeId {
    const GROUPS: [(&str, &[Page]); 5] = [
        ("", &[Page::Featured]),
        ("On you", &[Page::Wings, Page::Capes, Page::Headwear, Page::Wear, Page::Shields]),
        ("Effects", &[Page::Auras, Page::Emotes, Page::KillFx]),
        ("More", &[Page::Pets, Page::Bundles, Page::Plus]),
        ("", &[Page::Wishlist, Page::Owned]),
    ];
    let nav = ui.vbox(2.0, &[]);
    for (at, (group, pages)) in GROUPS.iter().enumerate() {
        if !group.is_empty() {
            let head = widgets::label(ui, group, &["shop-group"]);
            ui.add(nav, head);
        } else if at > 0 {
            let line = parts::line(ui);
            ui.set_margin(line, (10.0, 10.0, 8.0, 10.0));
            ui.add(nav, line);
        }
        for &target in *pages {
            let (name, icon) = match target {
                Page::Featured => ("Discover", "compass"),
                Page::Wings => ("Wings", "wings"),
                Page::Capes => ("Cloaks", "cape"),
                Page::Headwear => ("Headwear", "hat"),
                Page::Wear => ("Bodywear", "shirt"),
                Page::Shields => ("Shields", "shield"),
                Page::Auras => ("Auras", "aura"),
                Page::Emotes => ("Emotes", "user"),
                Page::KillFx => ("Kill FX", "sword"),
                Page::Pets => ("Pets", "paw"),
                Page::Bundles => ("Bundles", "box"),
                Page::Plus => ("Velo+", "crown"),
                Page::Wishlist => ("Saved", "heart"),
                Page::Owned => ("Owned", "bag"),
            };
            let on = target == current;
            let glyph = icons::icon(ui, icon, 17.0, Rgba::web(if on { "#161718" } else { "#cfccc5" }));
            let label = widgets::label(ui, name, &["shop-cat-name"]);
            let spacer = widgets::hspacer(ui);
            let row = ui.hbox(11.0, &[glyph, label, spacer]);
            if let Some(n) = count(target).filter(|n| *n > 0) {
                let n = widgets::label(ui, &n.to_string(), &["shop-cat-count"]);
                ui.add(row, n);
            }
            ui.set_alignment(row, Pos::CenterLeft);
            ui.add_class(row, "shop-cat");
            ui.toggle_class(row, "shop-cat-on", on);
            ui.set_cursor(row, Cursor::Hand);
            ui.on_mouse_clicked(row, move |ui, _| go(ui, target));
            ui.add(nav, row);
        }
    }
    nav
}

/// The list under the tabs: the open tab's sections, or - while something is typed - only what matches.
fn content(ui: &mut Ui, current: Page) -> NodeId {
    let find = searching();
    let body = ui.vbox(26.0, &[]);
    ui.set_padding(body, (4.0, 4.0, 24.0, 0.0));
    let bundle = if find { None } else { OPEN_BUNDLE.with(|b| b.borrow().clone()).and_then(|id| bundles().into_iter().find(|b| b.id == id)) };
    if let Some(bundle) = &bundle {
        let node = bundle_page(ui, bundle);
        ui.add(body, node);
    } else if current != Page::Plus && current != Page::Featured && current != Page::Owned && !find {
        // the Discord sits at the top of every tab - at the bottom nobody found it
        let banner = discord_banner(ui);
        ui.add(body, banner);
    }
    if bundle.is_none() {
        match current {
            // searching from Featured looks through everything
            Page::Featured if find => {
                build_wings(ui, body);
                build_capes(ui, body);
                build_auras(ui, body);
                build_emotes(ui, body);
                build_kill_fx(ui, body);
                build_wear(ui, body, true);
                build_wear(ui, body, false);
                build_pets(ui, body);
                build_shields(ui, body);
                build_bundles(ui, body);
            }
            Page::Featured => build_featured(ui, body),
            Page::Wings => build_wings(ui, body),
            Page::Capes => build_capes(ui, body),
            Page::Auras => build_auras(ui, body),
            Page::Emotes => build_emotes(ui, body),
            Page::KillFx => build_kill_fx(ui, body),
            Page::Headwear => build_wear(ui, body, true),
            Page::Wear => build_wear(ui, body, false),
            Page::Pets => build_pets(ui, body),
            Page::Shields => build_shields(ui, body),
            Page::Bundles => build_bundles(ui, body),
            Page::Plus => {
                let node = plus_page(ui);
                ui.add(body, node);
            }
            Page::Wishlist => build_wishlist(ui, body),
            Page::Owned => build_owned(ui, body),
        }
        if find && !matches!(current, Page::Plus | Page::Wishlist) && ui.children(body).is_empty() {
            let none = nothing_found(ui);
            ui.add(body, none);
        }
    }
    refresh_wallet(ui, body);

    let scroll = kit::page_scroll(ui, body);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.set_vgrow(scroll, Priority::Always);
    scroll
}

/// Nothing matches what is typed: say so, and offer the way back.
fn nothing_found(ui: &mut Ui) -> NodeId {
    let title = parts::heading(ui, &format!("Nothing called \"{}\"", query()));
    let hint = parts::mute(ui, "Check the spelling, or try a shorter word.");
    let clear = parts::button(ui, "Clear search", Kind::Ghost, |ui| {
        if let Some(f) = SEARCH.with(Cell::get).filter(|f| ui.exists(*f)) {
            ui.set_text(f, "");
        }
    });
    let empty = ui.vbox(10.0, &[title, hint, clear]);
    ui.set_alignment(empty, Pos::Center);
    ui.set_padding(empty, (60.0, 0.0, 0.0, 0.0));
    empty
}

/// The wallet lives on the server: refresh it, and redraw when it turns out you own something new.
fn refresh_wallet(ui: &mut Ui, anchor: NodeId) {
    let store = app().net.store.clone();
    let env = app().env.clone();
    let was_owner = store.is_owner();
    let before = store.owned();
    widgets::background(
        ui,
        move || {
            // offline / signed out: cached values stay
            if store.wallet().is_ok() {
                store_items::restore_missing(&env);
                if store.cached_catalog().is_none() {
                    let _ = store.catalog();
                }
            }
            (store.is_owner(), store.owned())
        },
        move |ui, (owner, owned)| {
            let changed = !was_owner && owner || owned != before;
            if changed && ui.exists(anchor) && ui.window_of(anchor).is_some() {
                rebuild(ui);
            }
        },
    );
}

fn muted(ui: &mut Ui, text: &str) -> NodeId {
    widgets::label(ui, text, &["t-muted"])
}

/// `section(title, subtitle, linkText, onLink, content)`.
fn section(ui: &mut Ui, title: &str, subtitle: Option<&str>, link: Option<(&str, Rc<dyn Fn(&mut Ui)>)>, content: NodeId) -> NodeId {
    let t = widgets::label(ui, title, &["t-title-sm"]);
    if stage::world() {
        // beside the figure the line under the title wraps instead of running out
        ui.set_min_width(t, USE_PREF_SIZE);
        let top = ui.hbox(12.0, &[t]);
        ui.set_alignment(top, Pos::BaselineLeft);
        if let Some((text, on_link)) = link {
            let spacer = widgets::hspacer(ui);
            let l = widgets::label(ui, text, &["t-link"]);
            ui.set_min_width(l, USE_PREF_SIZE);
            ui.on_mouse_clicked(l, move |ui, _| on_link(ui));
            ui.add_all(top, &[spacer, l]);
        }
        let head = ui.vbox(4.0, &[top]);
        if let Some(subtitle) = subtitle {
            let sub = muted(ui, subtitle);
            ui.set_wrap_text(sub, true);
            ui.set_min_height(sub, USE_PREF_SIZE);
            ui.add(head, sub);
        }
        return ui.vbox(14.0, &[head, content]);
    }
    let head = ui.hbox(12.0, &[t]);
    ui.set_alignment(head, Pos::BaselineLeft);
    if let Some(subtitle) = subtitle {
        let sub = muted(ui, subtitle);
        ui.add(head, sub);
    }
    if let Some((text, on_link)) = link {
        let spacer = widgets::hspacer(ui);
        let l = widgets::label(ui, text, &["t-link"]);
        ui.on_mouse_clicked(l, move |ui, _| on_link(ui));
        ui.add_all(head, &[spacer, l]);
    }
    ui.vbox(14.0, &[head, content])
}

fn jump(p: Page) -> Rc<dyn Fn(&mut Ui)> {
    Rc::new(move |ui| go(ui, p))
}

// ---- Featured ----

fn build_featured(ui: &mut Ui, body: NodeId) {
    let env = app().env.clone();
    let for_sale = wings::for_sale(&env);
    let collection = wings::featured(&env);
    let mut featured = collection.as_ref().map_or_else(|| for_sale.clone(), |c| wings::in_collection(&env, &c.id));
    if featured.is_empty() {
        featured = for_sale;
    }
    // the newest collection on top, then everything else (the categories are in the list on the left)
    if !featured.is_empty() {
        let hero = if stage::world() {
            compact_hero(ui, collection.as_ref(), &featured)
        } else {
            featured_hero(ui, collection.as_ref(), Rc::new(featured))
        };
        ui.add(body, hero);
    }
    if app().net.store.welcome_gift() {
        let gift = welcome_gift_banner(ui);
        ui.add(body, gift);
    }
    let daily = daily_picks(ui);
    ui.add(body, daily);
    // everything below the first screen is built one frame later
    ui.after_first_frame(move |ui| {
        if ui.exists(body) && ui.window_of(body).is_some() {
            build_featured_rest(ui, body);
        }
    });
}

fn build_featured_rest(ui: &mut Ui, body: NodeId) {
    let env = app().env.clone();
    if let Some(node) = featured_bundles(ui) {
        ui.add(body, node);
    }
    let row = plus_and_coins_row(ui);
    ui.add(body, row);
    let discord = discord_banner(ui);
    ui.add(body, discord);
    let auras: Vec<_> = auras::all(&env).into_iter().filter(|a| a.in_store).take(6).collect();
    if !auras.is_empty() {
        let grid = aura_grid(ui, &auras, 180.0);
        let s = section(ui, "Auras", Some("Animated effects around you \u{b7} your colour, size and speed"), Some(("All auras", jump(Page::Auras))), grid);
        ui.add(body, s);
    }
    let emotes: Vec<_> = emotes::for_sale(&env).into_iter().take(6).collect();
    if !emotes.is_empty() {
        let grid = emote_grid(ui, &emotes, 180.0);
        let s = section(ui, "Emotes", Some("Hold B in game \u{b7} each with its own particles and sounds"), Some(("All emotes", jump(Page::Emotes))), grid);
        ui.add(body, s);
    }
    let capes: Vec<_> = store_items::all(&env).into_iter().filter(|i| i.in_store).take(6).collect();
    if !capes.is_empty() {
        let grid = cape_grid(ui, &capes, 180.0);
        let s = section(ui, "Animated cloaks", None, Some(("All cloaks", jump(Page::Capes))), grid);
        ui.add(body, s);
    }
}

/// The collection beside the figure, which already shows the first pair: no second preview.
fn compact_hero(ui: &mut Ui, collection: Option<&wings::Collection>, list: &[wings::WingType]) -> NodeId {
    let until = list.iter().filter_map(|w| w.available_until).min();
    let tag_text = collection.map_or_else(|| "NEW COLLECTION".to_string(), |c| c.tag.to_uppercase());
    let tag = widgets::label(ui, &tag_text, &["badge", "badge-violet"]);
    let ends = widgets::label(ui, &until.map(|u| format!("Ends in {}", countdown(u))).unwrap_or_default(), &["t-mono"]);
    let tag_row = ui.hbox(10.0, &[tag, ends]);
    ui.set_alignment(tag_row, Pos::CenterLeft);
    let name = widgets::label(ui, collection.map_or("Wings", |c| c.name.as_str()), &["t-display"]);
    ui.set_style(name, "-fx-font-size: 32px;");
    let words = collection.map_or("Animated 3D wings every Velo player sees.", |c| c.description.as_str());
    let description = widgets::label(ui, words, &["t-body"]);
    ui.set_wrap_text(description, true);
    let thumbs = ui.flow(8.0, 8.0, &[]);
    for kind in list.iter().take(5) {
        let picture = art::wing_image_view(ui, &kind.id, 62.0);
        let thumb = ui.stack(&[picture]);
        widgets::fixed(ui, thumb, 76.0, 62.0);
        ui.set_style(thumb, &thumb_style(false));
        widgets::tooltip(ui, thumb, &kind.name);
        let kind = kind.clone();
        ui.on_mouse_clicked(thumb, move |ui, _| item_pages::show_wings(&app(), ui, &kind));
        ui.add(thumbs, thumb);
    }
    let shop = widgets::button(ui, "Shop the collection", &["primary-button"]);
    ui.on_action(shop, |ui, _| go(ui, Page::Wings));
    let hero = ui.vbox(10.0, &[tag_row, name, description, thumbs, shop]);
    ui.add_class(hero, "shop-banner");
    ui.set_padding(hero, (16.0, 16.0, 16.0, 16.0));
    hero
}

fn thumb_style(selected: bool) -> String {
    format!(
        "-fx-background-color: rgba(255,255,255,0.05); -fx-background-radius: 12; -fx-border-radius: 12; -fx-cursor: hand; -fx-border-width: 2; -fx-border-color: {};",
        if selected { "-velo-text" } else { "rgba(255,255,255,0.12)" }
    )
}

pub fn countdown(until_millis: i64) -> String {
    let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis() as i64);
    let minutes = ((until_millis - now) / 60_000).max(0);
    let (days, hours, mins) = (minutes / 1440, (minutes % 1440) / 60, minutes % 60);
    if days > 0 {
        format!("{days}d {hours:02}h {mins:02}m")
    } else {
        format!("{hours:02}h {mins:02}m")
    }
}

/// The banner: the collection's name, countdown and description on the left; each pair in turn on the right, with
/// the pairs as thumbnails to pick from.
fn featured_hero(ui: &mut Ui, collection: Option<&wings::Collection>, list: Rc<Vec<wings::WingType>>) -> NodeId {
    let until = list.iter().filter_map(|w| w.available_until).min();
    let tag_text = collection.map_or_else(|| "NEW COLLECTION".to_string(), |c| c.tag.to_uppercase());
    let tag = widgets::label(ui, &tag_text, &["badge", "badge-violet"]);
    let countdown_label = widgets::label(ui, &until.map(|u| format!("Ends in {}", countdown(u))).unwrap_or_default(), &["t-mono"]);
    let tag_row = ui.hbox(10.0, &[tag, countdown_label]);
    ui.set_alignment(tag_row, Pos::CenterLeft);
    let name = widgets::label(ui, collection.map_or("Wings", |c| c.name.as_str()), &["t-display"]);
    ui.set_style(name, "-fx-font-size: 56px;");
    let description = widgets::label(ui, collection.map_or("Animated 3D wings every Velo player sees.", |c| c.description.as_str()), &["t-body"]);
    ui.set_style(description, "-fx-font-size: 15px;");
    ui.set_wrap_text(description, true);
    ui.set_max_width(description, 440.0);
    let index = Rc::new(Cell::new(0usize));
    let shop = widgets::button(ui, "Shop the collection", &["primary-button", "button-lg"]);
    ui.on_action(shop, |ui, _| go(ui, Page::Wings));
    let try_on = ui.button("Try on");
    let eye = icons::icon(ui, "eye", 16.0, Rgba::web("#E4E4E8"));
    ui.set_graphic(try_on, Some(eye));
    ui.add_classes(try_on, &["glass-button", "button-lg"]);
    let (i, l) = (index.clone(), list.clone());
    ui.on_action(try_on, move |ui, _| item_pages::show_wings(&app(), ui, &l[i.get()]));
    let from = list.iter().map(|w| app().net.store.price(&w.item_id(), w.price)).min().unwrap_or(0);
    let from_label = muted(ui, "from");
    let price = tiles::price(ui, i64::from(from), None, 14.0);
    let from_box = ui.hbox(6.0, &[from_label, price]);
    ui.set_alignment(from_box, Pos::CenterLeft);
    let actions = ui.hbox(12.0, &[shop, try_on, from_box]);
    ui.set_alignment(actions, Pos::CenterLeft);
    let text = ui.vbox(14.0, &[tag_row, name, description, actions]);
    ui.set_alignment(text, Pos::CenterLeft);
    ui.set_padding(text, (36.0, 20.0, 36.0, 44.0));
    ui.set_min_width(text, 0.0);
    ui.set_hgrow(text, Priority::Always);

    let art_box = ui.stack(&[]);
    ui.set_min_size(art_box, 320.0, 360.0);
    ui.set_pref_size(art_box, 360.0, 380.0);
    let still = art::wing_image_view(ui, &list[0].id, 300.0);
    ui.add(art_box, still);
    // the live 3D pair on your skin once it is in; the picture stands in until then
    let model: Rc<RefCell<Option<velo_ui::wings3d::Wings3D>>> = Rc::default();
    {
        let (model, index, list, env) = (model.clone(), index.clone(), list.clone(), app().env.clone());
        crate::screens::cosmetic_ui::skin(ui, app().session(), move |ui, skin| {
            let Some(skin) = skin.filter(|_| ui.exists(art_box)) else { return };
            let viewer = velo_ui::skin3d::create_wings_showcase(ui, &env, &skin.png_bytes, skin.slim, move |ui, w| {
                w.motion(velo_ui::wings3d::Motion::Fly);
                w.show(ui, Some(&list[index.get()].id));
                *model.borrow_mut() = Some(w);
            });
            if let Some(viewer) = viewer {
                ui.rebuild(art_box, &[viewer]);
            }
        });
    }

    let thumbs = ui.vbox(10.0, &[]);
    ui.set_alignment(thumbs, Pos::Center);
    ui.set_padding(thumbs, (0.0, 26.0, 0.0, 0.0));
    let banner = ui.hbox(0.0, &[text, art_box, thumbs]);
    ui.add_class(banner, "shop-banner");
    ui.set_alignment(banner, Pos::CenterLeft);
    ui.set_min_height(banner, 360.0);
    let thumb_nodes: Rc<RefCell<Vec<NodeId>>> = Rc::default();
    let select: Rc<dyn Fn(&mut Ui, usize)> = {
        let (index, list, thumb_nodes, model) = (index.clone(), list.clone(), thumb_nodes.clone(), model.clone());
        Rc::new(move |ui, i| {
            index.set(i);
            if let Some(w) = model.borrow().as_ref() {
                w.show(ui, Some(&list[i].id));
            }
            let kind = &list[i];
            for (t, node) in thumb_nodes.borrow().iter().enumerate() {
                ui.set_style(*node, &thumb_style(t == i));
            }
            if ui.exists(still) {
                ui.set_image(still, art::wing_preview(&kind.id));
            }
        })
    };
    for (i, kind) in list.iter().take(4).enumerate() {
        let picture = art::wing_image_view(ui, &kind.id, 62.0);
        ui.set_fit_width(picture, 62.0);
        let thumb = ui.stack(&[picture]);
        widgets::fixed(ui, thumb, 76.0, 76.0);
        ui.set_style(thumb, &thumb_style(i == 0));
        widgets::tooltip(ui, thumb, &kind.name);
        let s = select.clone();
        ui.on_mouse_clicked(thumb, move |ui, _| s(ui, i));
        thumb_nodes.borrow_mut().push(thumb);
        ui.add(thumbs, thumb);
    }
    select(ui, 0);
    let (s, i, count) = (select.clone(), index.clone(), list.len());
    let cycle = ui.timeline(vec![KeyFrame::new(5000.0, vec![]).with_action(move |ui| s(ui, (i.get() + 1) % count))]);
    ui.set_cycle_count(cycle, INDEFINITE);
    let tick = ui.timeline(vec![KeyFrame::new(30_000.0, vec![]).with_action(move |ui| {
        if let Some(u) = until {
            ui.set_text(countdown_label, &format!("Ends in {}", countdown(u)));
        }
    })]);
    ui.set_cycle_count(tick, INDEFINITE);
    ui.listen(banner, Prop::Scene, move |ui, n| {
        if ui.window_of(n).is_some() {
            ui.play(cycle);
            ui.play(tick);
        } else {
            ui.stop_animation(cycle);
            ui.stop_animation(tick);
        }
    });
    ui.listen(banner, Prop::Width, move |ui, n| {
        let wide = ui.width(n) > 860.0;
        ui.set_shown(thumbs, wide);
    });
    widgets::follow_clip(ui, banner, 40.0);
    banner
}

// ---- daily picks ----

/// `java.util.Random`, so the day's pick is the same one the Java launcher shows.
struct JavaRandom(u64);

impl JavaRandom {
    fn new(seed: i64) -> JavaRandom {
        JavaRandom((seed as u64 ^ 0x5_DEEC_E66D) & ((1 << 48) - 1))
    }

    fn next(&mut self, bits: u32) -> i32 {
        self.0 = (self.0.wrapping_mul(0x5_DEEC_E66D).wrapping_add(0xB)) & ((1 << 48) - 1);
        (self.0 >> (48 - bits)) as i32
    }

    fn next_int(&mut self, bound: i32) -> i32 {
        let m = bound - 1;
        if bound & m == 0 {
            return ((i64::from(bound) * i64::from(self.next(31))) >> 31) as i32;
        }
        let mut u = self.next(31);
        loop {
            let r = u % bound;
            if u.wrapping_sub(r).wrapping_add(m) >= 0 {
                return r;
            }
            u = self.next(31);
        }
    }

    /// `Collections.shuffle(list, rnd)`.
    fn shuffle<T>(&mut self, list: &mut [T]) {
        for i in (2..=list.len()).rev() {
            let j = self.next_int(i as i32) as usize;
            list.swap(i - 1, j);
        }
    }
}

/// Four items a day: the server picks them when it sends "daily"; otherwise the same four come out of today's date.
fn daily_picks(ui: &mut Ui) -> NodeId {
    let env = app().env.clone();
    let catalog = app().net.store.cached_catalog();
    let today = chrono::Utc::now().date_naive();
    let mut ends_at = today.succ_opt().and_then(|d| d.and_hms_opt(0, 0, 0)).map_or(0, |d| d.and_utc().timestamp_millis());
    let mut ids: Vec<String> = Vec::new();
    if let Some(daily) = catalog.as_ref().and_then(|c| c.get("daily")).filter(|d| d.is_object()) {
        if let Some(items) = daily.get("items").and_then(Value::as_array) {
            ids.extend(items.iter().filter_map(|v| v.as_str().map(str::to_string)));
        }
        if let Some(e) = daily.get("endsAt").and_then(Value::as_i64) {
            ends_at = e;
        }
    }
    if ids.is_empty() {
        let mut pool: Vec<String> = Vec::new();
        pool.extend(wings::for_sale(&env).iter().map(|w| w.item_id()));
        pool.extend(store_items::for_sale(&env).into_iter().map(|i| i.id));
        pool.extend(auras::for_sale(&env).iter().map(|a| a.item_id()));
        pool.extend(emotes::for_sale(&env).iter().map(|e| e.item_id()));
        pool.extend(kill_fx::for_sale(&env).iter().map(|k| k.item_id()));
        pool.sort();
        let epoch_day = today.signed_duration_since(chrono::NaiveDate::from_ymd_opt(1970, 1, 1).unwrap_or(today)).num_days();
        JavaRandom::new(epoch_day * 31 + 7).shuffle(&mut pool);
        ids.extend(pool.into_iter().take(4));
    }
    let grid = tiles::grid(ui, 220.0, 16.0);
    for id in &ids {
        if let Some(tile) = tile_for(ui, id) {
            ui.add(grid, tile);
        }
    }
    kit::stagger(ui, grid, 24);
    let refresh = widgets::label(ui, &format!("refreshes in {}", countdown(ends_at)), &["t-mono"]);
    let title = widgets::label(ui, "Daily picks", &["t-title-sm"]);
    let head = ui.hbox(12.0, &[title, refresh]);
    ui.set_alignment(head, Pos::BaselineLeft);
    let tick = ui.timeline(vec![KeyFrame::new(30_000.0, vec![]).with_action(move |ui| {
        ui.set_text(refresh, &format!("refreshes in {}", countdown(ends_at)));
    })]);
    ui.set_cycle_count(tick, INDEFINITE);
    ui.listen(grid, Prop::Scene, move |ui, g| {
        if ui.window_of(g).is_some() {
            ui.play(tick);
        } else {
            ui.stop_animation(tick);
        }
    });
    ui.vbox(14.0, &[head, grid])
}

/// The tile for any store item id ("wings_..", "aura_..", or a cape id), or None if it's unknown here.
fn tile_for(ui: &mut Ui, item_id: &str) -> Option<NodeId> {
    let env = app().env.clone();
    if let Some(w) = wings::all(&env).iter().find(|w| w.item_id() == item_id).cloned() {
        let again = w.clone();
        return Some(art::wings_tile(ui, &w, move |ui| item_pages::show_wings(&app(), ui, &again)));
    }
    if let Some(a) = auras::all(&env).into_iter().find(|a| a.item_id() == item_id) {
        let again = a.clone();
        return Some(art::aura_tile(ui, &a, move |ui| item_pages::show_aura(&app(), ui, &again)));
    }
    if let Some(e) = emotes::all(&env).into_iter().find(|e| e.item_id() == item_id) {
        let again = e.clone();
        return Some(art::emote_tile(ui, &e, move |ui| item_pages::show_emote(&app(), ui, &again)));
    }
    if let Some(k) = kill_fx::all(&env).into_iter().find(|k| k.item_id() == item_id) {
        let again = k.clone();
        return Some(art::kill_fx_tile(ui, &k, move |ui| item_pages::show_kill_fx(&app(), ui, &again)));
    }
    let item = store_items::all(&env).into_iter().find(|i| i.id == item_id)?;
    let again = item.clone();
    Some(art::cape_tile(ui, &item, move |ui| item_pages::show_cape(&app(), ui, &again)))
}

/// Velo+ teaser on the left, coin packs on the right.
fn plus_and_coins_row(ui: &mut Ui) -> NodeId {
    let badge = ui.image_view(res::resource("velo-plus-badge.png", 96.0, 60.0));
    let pitch = widgets::label(ui, "Monthly coins, the Addons and the + badge", &["t-heading"]);
    ui.set_style(pitch, "-fx-font-size: 20px;");
    ui.set_wrap_text(pitch, true);
    let sub = widgets::label(ui, "Plus the VIP Discord role. Cancel any time.", &["t-body"]);
    let pitch_box = ui.vbox(6.0, &[pitch, sub]);
    ui.set_hgrow(pitch_box, Priority::Always);
    let get = widgets::button(ui, "Get Velo+", &["primary-button"]);
    ui.set_min_width(get, USE_PREF_SIZE);
    ui.on_action(get, |ui, _| go(ui, Page::Plus));
    let plus = if stage::world() {
        ui.set_min_height(pitch, USE_PREF_SIZE);
        ui.set_wrap_text(sub, true);
        ui.set_min_height(sub, USE_PREF_SIZE);
        ui.vbox(12.0, &[badge, pitch_box, get])
    } else {
        let row = ui.hbox(24.0, &[badge, pitch_box, get]);
        ui.set_alignment(row, Pos::CenterLeft);
        row
    };
    ui.set_padding(plus, (24.0, 28.0, 24.0, 28.0));
    ui.add_class(plus, "shop-banner");
    ui.set_cursor(plus, Cursor::Hand);
    ui.on_mouse_clicked(plus, |ui, _| go(ui, Page::Plus));
    ui.set_hgrow(plus, Priority::Always);

    let coins_title = widgets::label(ui, "Velo Coins", &["t-heading"]);
    let packs = ui.hbox(10.0, &[]);
    let coins = ui.vbox(14.0, &[coins_title, packs]);
    ui.add_class(coins, "card");
    ui.set_padding(coins, (18.0, 20.0, 18.0, 20.0));
    ui.set_min_width(coins, 380.0);
    ui.set_max_width(coins, 420.0);
    let cached = app().net.store.cached_catalog();
    fill_packs(ui, packs, cached.as_ref());
    if cached.is_none() {
        let store = app().net.store.clone();
        widgets::background(
            ui,
            move || store.catalog().ok(),
            move |ui, catalog| {
                if ui.exists(packs) {
                    fill_packs(ui, packs, catalog.as_ref());
                }
            },
        );
    }
    if stage::world() {
        ui.set_min_width(coins, 0.0);
        ui.set_max_width(coins, MAX);
        return ui.vbox(16.0, &[plus, coins]);
    }
    let row = ui.hbox(16.0, &[plus, coins]);
    ui.listen(row, Prop::Width, move |ui, r| {
        let wide = ui.width(r) > 900.0;
        ui.set_shown(coins, wide);
    });
    row
}

fn fill_packs(ui: &mut Ui, packs: NodeId, catalog: Option<&Value>) {
    ui.rebuild(packs, &[]);
    let Some(list) = catalog.and_then(|c| c.get("coinPacks")).and_then(Value::as_array) else {
        let hint = muted(ui, "Sign in to buy coins.");
        ui.add(packs, hint);
        return;
    };
    let currency = catalog.and_then(|c| c.get("currency")).and_then(Value::as_str).unwrap_or("EUR");
    let symbol = match currency {
        "EUR" => "\u{20ac}",
        "USD" => "$",
        other => other,
    };
    let i = |v: &Value, k: &str| v.get(k).and_then(Value::as_i64).unwrap_or(0);
    let mut best = 0;
    for k in 0..list.len().min(3) {
        if i(&list[k], "bonus") > i(&list[best], "bonus") {
            best = k;
        }
    }
    for (shown, pack) in list.iter().take(3).enumerate() {
        let total = i(pack, "coins") + i(pack, "bonus");
        let amount = ui.label(&tiles::format(total));
        ui.set_style(amount, "-fx-text-fill: -velo-gold; -fx-font-family: 'Geist'; -fx-font-weight: bold; -fx-font-size: 15px;");
        let price = muted(ui, &format!("{} {symbol}", velo_core::files::java_fixed(pack.get("price").and_then(Value::as_f64).unwrap_or(0.0), 2)));
        let picture = super::coins::pack_art(ui, shown, 80.0, 64.0);
        let content = ui.vbox(3.0, &[picture, amount, price]);
        ui.set_alignment(content, Pos::Center);
        ui.set_padding(content, (10.0, 4.0, 10.0, 4.0));
        let card = ui.stack(&[content]);
        ui.set_min_height(card, 128.0);
        ui.set_hgrow(card, Priority::Always);
        ui.set_max_width(card, MAX);
        let highlight = shown == best && i(pack, "bonus") > 0;
        let tone = if highlight { "rgba(247,192,74,0.08); -fx-border-color: rgba(247,192,74,0.4);" } else { "-velo-surface-2; -fx-border-color: -velo-hairline;" };
        ui.set_style(card, &format!("-fx-background-radius: 12; -fx-border-radius: 12; -fx-cursor: hand; -fx-background-color: {tone}"));
        if highlight {
            let bonus = ui.label(&format!("+{} BONUS", tiles::format(i(pack, "bonus"))));
            ui.set_style(
                bonus,
                "-fx-background-color: -velo-gold; -fx-text-fill: -velo-gold-ink; -fx-background-radius: 4; -fx-padding: 1 6 1 6; -fx-font-family: 'Geist'; -fx-font-weight: bold; -fx-font-size: 9px;",
            );
            ui.set_child_alignment(bonus, Pos::TopCenter);
            ui.set_margin(bonus, (-8.0, 0.0, 0.0, 0.0));
            ui.add(card, bonus);
        }
        ui.on_mouse_clicked(card, |ui, _| app().navigate(ui, "coins"));
        ui.add_class(card, "motion-card");
        ui.add(packs, card);
    }
}

// ---- tabs ----

fn empty_note(ui: &mut Ui, body: NodeId, text: &str) {
    if searching() {
        return;
    }
    let empty = muted(ui, text);
    ui.add(body, empty);
}

fn build_wings(ui: &mut Ui, body: NodeId) {
    let env = app().env.clone();
    for collection in wings::collections(&env) {
        let pairs: Vec<_> = wings::in_collection(&env, &collection.id).into_iter().filter(|w| hit(&w.name)).collect();
        if !pairs.is_empty() {
            let grid = wing_grid(ui, &pairs);
            let sub = format!("{} pairs of animated 3D wings", pairs.len());
            let s = section(ui, &collection.name, Some(&sub), None, grid);
            ui.add(body, s);
        }
    }
    let loose: Vec<_> = wings::for_sale(&env).into_iter().filter(|w| wings::collection(&env, &w.collection).is_none() && hit(&w.name)).collect();
    if !loose.is_empty() {
        let grid = wing_grid(ui, &loose);
        let sub = format!("{} pairs", loose.len());
        let s = section(ui, "More wings", Some(&sub), None, grid);
        ui.add(body, s);
    }
}

fn build_capes(ui: &mut Ui, body: NodeId) {
    let items: Vec<_> = store_items::all(&app().env).into_iter().filter(|i| (i.in_store || store_items::owns(&i.id)) && hit(&i.name)).collect();
    if items.is_empty() {
        return empty_note(ui, body, "No cloaks in the Store right now - check back soon.");
    }
    let grid = cape_grid(ui, &items, 200.0);
    let sub = format!("{} cloaks", items.len());
    let s = section(ui, "Animated cloaks", Some(&sub), None, grid);
    ui.add(body, s);
}

fn build_auras(ui: &mut Ui, body: NodeId) {
    // for sale, owned - and for the owner the ones still in testing
    let owner = app().net.store.is_owner();
    let list: Vec<_> = auras::all(&app().env).into_iter().filter(|a| (a.in_store || auras::owns(&a.id) || owner) && hit(&a.name)).collect();
    if list.is_empty() {
        return empty_note(ui, body, "No auras in the Store right now - check back soon.");
    }
    let grid = aura_grid(ui, &list, 200.0);
    let s = section(ui, "Auras", Some("Animated effects around you \u{b7} your colour, size and speed"), None, grid);
    ui.add(body, s);
}

fn build_kill_fx(ui: &mut Ui, body: NodeId) {
    let owner = app().net.store.is_owner();
    // for sale, owned - and for the owner the ones still in testing
    let list: Vec<_> = kill_fx::all(&app().env).into_iter().filter(|k| (k.in_store || kill_fx::owns(&k.id) || owner) && hit(&k.name)).collect();
    if list.is_empty() {
        return empty_note(ui, body, "No kill effects in the Store right now - check back soon.");
    }
    let grid = tiles::grid(ui, 200.0, 16.0);
    let cells = cells(list, |ui, k| {
        let again = k.clone();
        art::kill_fx_tile(ui, k, move |ui| item_pages::show_kill_fx(&app(), ui, &again))
    });
    kit::fill(ui, grid, cells, 24);
    let s = section(ui, "Kill effects", Some("Custom particles and sounds where your kills fall \u{b7} your colour"), None, grid);
    ui.add(body, s);
}

fn build_pets(ui: &mut Ui, body: NodeId) {
    let owner = app().net.store.is_owner();
    let list: Vec<_> = pets::store_pets(&app().env).into_iter().filter(|p| (p.in_store || pets::owns(p.pet.id) || owner) && hit(p.pet.name)).collect();
    if list.is_empty() {
        return empty_note(ui, body, "No pets in the Store right now - check back soon.");
    }
    let grid = tiles::grid(ui, 200.0, 16.0);
    let cells = cells(list, |ui, p| {
        let again = p.clone();
        art::pet_tile(ui, p, move |ui| item_pages::show_pet(&app(), ui, &again))
    });
    kit::fill(ui, grid, cells, 24);
    let s = section(ui, "Pets", Some("They follow you everywhere, do tricks and ride on your shoulder \u{b7} hover to see them move"), None, grid);
    ui.add(body, s);
}

fn build_shields(ui: &mut Ui, body: NodeId) {
    let owner = app().net.store.is_owner();
    let list: Vec<_> = shields::all(&app().env).into_iter().filter(|s| (s.in_store || shields::owns(&s.id) || owner) && hit(&s.name)).collect();
    if list.is_empty() {
        return empty_note(ui, body, "No shields in the Store right now - check back soon.");
    }
    let grid = tiles::grid(ui, 200.0, 16.0);
    let cells = cells(list, |ui, s| {
        let again = s.clone();
        art::shield_tile(ui, s, move |ui| item_pages::show_shield(&app(), ui, &again))
    });
    kit::fill(ui, grid, cells, 24);
    let s = section(ui, "Shields", Some("A new look for the shield you hold and block with \u{b7} hover to see both sides"), None, grid);
    ui.add(body, s);
}

/// The Headwear tab (hats, ears, glasses, masks) or the Bodywear tab (neck, hands, shoes, back): the same items,
/// split by slot.
fn build_wear(ui: &mut Ui, body: NodeId, head: bool) {
    let owner = app().net.store.is_owner();
    let all: Vec<_> = wear::all(&app().env)
        .into_iter()
        .filter(|w| wear::headwear(&w.slot) == head && (w.in_store || wear::owns(&w.id) || owner) && hit(&w.name))
        .collect();
    if all.is_empty() {
        let none = if head { "No headwear in the Store right now - check back soon." } else { "No bodywear in the Store right now - check back soon." };
        return empty_note(ui, body, none);
    }
    // one section per slot
    let mut first = true;
    for (s, slot) in wear::SLOTS.iter().enumerate() {
        // Hands: the watches, then the hand effects as a section of their own
        let parts: &[(&str, bool)] = if *slot == "wrist" { &[(wear::SLOT_NAMES[s], false), (wear::HAND_FX_NAME, true)] } else { &[(wear::SLOT_NAMES[s], false)] };
        for (name, fx) in parts {
            let items: Vec<_> = all.iter().filter(|w| w.slot == *slot && (*slot != "wrist" || w.is_fx() == *fx)).collect();
            if items.is_empty() {
                continue;
            }
            let grid = tiles::grid(ui, 200.0, 16.0);
            let cells = cells(items.into_iter().cloned(), |ui, item| {
                let again = item.clone();
                art::wear_tile(ui, item, move |ui| item_pages::show_wear(&app(), ui, &again))
            });
            kit::fill(ui, grid, cells, 24);
            let sub = first.then_some("One per slot, all worn at once \u{b7} recolour most of them");
            first = false;
            let node = section(ui, name, sub, None, grid);
            ui.add(body, node);
        }
    }
}

fn build_emotes(ui: &mut Ui, body: NodeId) {
    let list: Vec<_> = emotes::all(&app().env).into_iter().filter(|e| (e.in_store || emotes::owns(&e.id)) && hit(&e.name)).collect();
    if list.is_empty() {
        return empty_note(ui, body, "No emotes in the Store right now - check back soon.");
    }
    let grid = emote_grid(ui, &list, 200.0);
    let s = section(ui, "Emotes", Some("Hold B in game for your emote wheel \u{b7} particles and sounds included"), None, grid);
    ui.add(body, s);
}

/// Wishlisted items you don't own yet (owned ones drop off by themselves).
fn wished_items() -> Vec<String> {
    let store = &app().net.store;
    let owned = store.owned();
    let mut ids: Vec<String> = store.wishlist().into_iter().filter(|id| !owned.contains(id)).collect();
    ids.sort();
    ids
}

fn build_wishlist(ui: &mut Ui, body: NodeId) {
    let ids = wished_items();
    if ids.is_empty() {
        let empty = ui.vbox(8.0, &[]);
        ui.set_alignment(empty, Pos::Center);
        ui.set_padding(empty, (80.0, 0.0, 0.0, 0.0));
        let glyph = icons::icon(ui, "heart", 22.0, Rgba::web("#C9C9D1"));
        let chip = ui.stack(&[glyph]);
        ui.set_style(chip, "-fx-background-color: -velo-surface-2; -fx-background-radius: 14;");
        widgets::fixed(ui, chip, 52.0, 52.0);
        let title = widgets::label(ui, "Your wishlist is empty", &["v-strong"]);
        let hint = muted(ui, "Press the heart on any wings, cloak, aura or emote to keep it here - and to show friends what to gift you.");
        ui.set_wrap_text(hint, true);
        ui.set_min_height(hint, USE_PREF_SIZE);
        ui.set_min_width(hint, 0.0);
        ui.set_max_width(hint, 320.0);
        ui.add_all(empty, &[chip, title, hint]);
        ui.add(body, empty);
        return;
    }
    let env = app().env.clone();
    let total: i64 = ids.iter().map(|i| item_price(i)).sum();
    let w: Vec<_> = wings::all(&env).iter().filter(|w| ids.contains(&w.item_id())).cloned().collect();
    let c: Vec<_> = store_items::all(&env).into_iter().filter(|i| ids.contains(&i.id)).collect();
    let a: Vec<_> = auras::all(&env).into_iter().filter(|a| ids.contains(&a.item_id())).collect();
    let e: Vec<_> = emotes::all(&env).into_iter().filter(|e| ids.contains(&e.item_id())).collect();
    let subtitle = format!("{}{} \u{b7} {} coins together", ids.len(), if ids.len() == 1 { " item" } else { " items" }, tiles::format(total));
    let mut first = true;
    if !w.is_empty() {
        let grid = wing_grid(ui, &w);
        let s = section(ui, "Wishlist", Some(&subtitle), None, grid);
        ui.add(body, s);
        first = false;
    }
    if !c.is_empty() {
        let grid = cape_grid(ui, &c, 200.0);
        let sub = if first { subtitle.clone() } else { format!("{} cloaks", c.len()) };
        let s = section(ui, if first { "Wishlist" } else { "Cloaks" }, Some(&sub), None, grid);
        ui.add(body, s);
        first = false;
    }
    if !a.is_empty() {
        let grid = aura_grid(ui, &a, 200.0);
        let sub = if first { subtitle.clone() } else { format!("{} auras", a.len()) };
        let s = section(ui, if first { "Wishlist" } else { "Auras" }, Some(&sub), None, grid);
        ui.add(body, s);
        first = false;
    }
    if !e.is_empty() {
        let grid = emote_grid(ui, &e, 200.0);
        let sub = if first { subtitle.clone() } else { format!("{} emotes", e.len()) };
        let s = section(ui, if first { "Wishlist" } else { "Emotes" }, Some(&sub), None, grid);
        ui.add(body, s);
    }
}

// ---- owned ----

/// Everything in the catalog this account owns, by kind (the server's record, nothing assumed).
struct Owned {
    wings: Vec<wings::WingType>,
    capes: Vec<StoreItem>,
    auras: Vec<auras::AuraType>,
    emotes: Vec<emotes::EmoteType>,
    kill_fx: Vec<kill_fx::KillFxType>,
    wear: Vec<wear::WearType>,
    pets: Vec<pets::StorePet>,
    shields: Vec<shields::ShieldType>,
}

impl Owned {
    /// `searched`: only what the search field keeps.
    fn load(searched: bool) -> Owned {
        let env = app().env.clone();
        let keep = |name: &str| !searched || hit(name);
        Owned {
            wings: wings::all(&env).iter().filter(|w| store_items::owns(&w.item_id()) && keep(&w.name)).cloned().collect(),
            capes: store_items::all(&env).into_iter().filter(|c| store_items::owns(&c.id) && keep(&c.name)).collect(),
            auras: auras::all(&env).into_iter().filter(|a| auras::owns(&a.id) && keep(&a.name)).collect(),
            emotes: emotes::all(&env).into_iter().filter(|e| emotes::owns(&e.id) && keep(&e.name)).collect(),
            kill_fx: kill_fx::all(&env).into_iter().filter(|k| kill_fx::owns(&k.id) && keep(&k.name)).collect(),
            wear: wear::all(&env).into_iter().filter(|w| wear::owns(&w.id) && keep(&w.name)).collect(),
            pets: pets::store_pets(&env).into_iter().filter(|p| pets::owns(p.pet.id) && keep(p.pet.name)).collect(),
            shields: shields::all(&env).into_iter().filter(|s| shields::owns(&s.id) && keep(&s.name)).collect(),
        }
    }

    fn len(&self) -> usize {
        self.wings.len() + self.capes.len() + self.auras.len() + self.emotes.len() + self.kill_fx.len() + self.wear.len() + self.pets.len() + self.shields.len()
    }
}

/// The item the figure shows when the tab opens.
fn owned_first() -> Option<String> {
    let o = Owned::load(false);
    (o.wings.first().map(|w| w.item_id()))
        .or_else(|| o.capes.first().map(|c| c.id.clone()))
        .or_else(|| o.auras.first().map(|a| a.item_id()))
        .or_else(|| o.emotes.first().map(|e| e.item_id()))
        .or_else(|| o.kill_fx.first().map(|k| k.item_id()))
        .or_else(|| o.wear.first().map(|w| w.item_id()))
        .or_else(|| o.pets.first().map(|p| p.item_id.clone()))
        .or_else(|| o.shields.first().map(|s| s.item_id()))
}

/// A heading over one kind of owned item; nothing where there is none.
fn owned_section(ui: &mut Ui, body: NodeId, title: &str, cells: Vec<kit::GridCell>) {
    if cells.is_empty() {
        return;
    }
    let grid = tiles::grid(ui, tile_width(200.0), 16.0);
    kit::fill(ui, grid, cells, 24);
    let node = section(ui, title, None, None, grid);
    ui.add(body, node);
}

fn build_owned(ui: &mut Ui, body: NodeId) {
    if Owned::load(false).len() == 0 {
        let glyph = icons::icon(ui, "bag", 22.0, Rgba::web("#C9C9D1"));
        let title = widgets::label(ui, "Nothing owned yet", &["v-strong"]);
        let words = if app().session().is_some() { "What you buy or get as a gift shows up here." } else { "Sign in to see what you own." };
        let hint = muted(ui, words);
        ui.set_wrap_text(hint, true);
        ui.set_min_height(hint, USE_PREF_SIZE);
        ui.set_max_width(hint, 320.0);
        let empty = ui.vbox(8.0, &[glyph, title, hint]);
        ui.set_alignment(empty, Pos::Center);
        ui.set_padding(empty, (80.0, 0.0, 0.0, 0.0));
        ui.add(body, empty);
        return;
    }
    let o = Owned::load(true);
    let c = cells(o.wings, |ui, k| {
        let again = k.clone();
        art::wings_tile(ui, k, move |ui| item_pages::show_wings(&app(), ui, &again))
    });
    owned_section(ui, body, "Wings", c);
    let c = cells(o.capes, |ui, k| {
        let again = k.clone();
        art::cape_tile(ui, k, move |ui| item_pages::show_cape(&app(), ui, &again))
    });
    owned_section(ui, body, "Cloaks", c);
    let (head, bodywear): (Vec<_>, Vec<_>) = o.wear.into_iter().partition(|w| wear::headwear(&w.slot));
    for (title, list) in [("Headwear", head), ("Bodywear", bodywear)] {
        let c = cells(list, |ui, k| {
            let again = k.clone();
            art::wear_tile(ui, k, move |ui| item_pages::show_wear(&app(), ui, &again))
        });
        owned_section(ui, body, title, c);
    }
    let c = cells(o.shields, |ui, k| {
        let again = k.clone();
        art::shield_tile(ui, k, move |ui| item_pages::show_shield(&app(), ui, &again))
    });
    owned_section(ui, body, "Shields", c);
    let c = cells(o.auras, |ui, k| {
        let again = k.clone();
        art::aura_tile(ui, k, move |ui| item_pages::show_aura(&app(), ui, &again))
    });
    owned_section(ui, body, "Auras", c);
    let c = cells(o.emotes, |ui, k| {
        let again = k.clone();
        art::emote_tile(ui, k, move |ui| item_pages::show_emote(&app(), ui, &again))
    });
    owned_section(ui, body, "Emotes", c);
    let c = cells(o.kill_fx, |ui, k| {
        let again = k.clone();
        art::kill_fx_tile(ui, k, move |ui| item_pages::show_kill_fx(&app(), ui, &again))
    });
    owned_section(ui, body, "Kill effects", c);
    let c = cells(o.pets, |ui, k| {
        let again = k.clone();
        art::pet_tile(ui, k, move |ui| item_pages::show_pet(&app(), ui, &again))
    });
    owned_section(ui, body, "Pets", c);
}

// ---- bundles ----

/// A bundle: the server's offer (one price), or offline a collection with what its items cost together (`price` -1).
#[derive(Clone, Debug)]
pub struct Bundle {
    pub id: String,
    pub name: String,
    pub description: String,
    pub items: Vec<String>,
    pub price: i64,
}

pub fn bundles() -> Vec<Bundle> {
    let catalog = app().net.store.cached_catalog();
    if let Some(list) = catalog.as_ref().and_then(|c| c.get("bundles")).and_then(Value::as_array) {
        let text = |b: &Value, k: &str| b.get(k).and_then(Value::as_str).unwrap_or("").to_string();
        return list
            .iter()
            .map(|b| Bundle {
                id: text(b, "id"),
                name: text(b, "name"),
                description: text(b, "description"),
                items: b.get("items").and_then(Value::as_array).map(|a| a.iter().filter_map(|v| v.as_str().map(str::to_string)).collect()).unwrap_or_default(),
                price: b.get("price").and_then(Value::as_i64).unwrap_or(0),
            })
            .collect();
    }
    let env = app().env.clone();
    wings::collections(&env)
        .into_iter()
        .filter_map(|c| {
            let pairs: Vec<_> = wings::in_collection(&env, &c.id).into_iter().filter(|w| w.in_store).collect();
            (pairs.len() > 1).then(|| Bundle { id: c.id, name: c.name, description: c.description, items: pairs.iter().map(|w| w.item_id()).collect(), price: -1 })
        })
        .collect()
}

/// The regular price of any store item id, or 0 if it's unknown here.
fn item_price(item_id: &str) -> i64 {
    let env = app().env.clone();
    let store = app().net.store.clone();
    let price = |fallback: i32| i64::from(store.price(item_id, fallback));
    if let Some(w) = wings::all(&env).iter().find(|w| w.item_id() == item_id) {
        return price(w.price);
    }
    if let Some(a) = auras::all(&env).iter().find(|a| a.item_id() == item_id) {
        return price(a.price);
    }
    if let Some(e) = emotes::all(&env).iter().find(|e| e.item_id() == item_id) {
        return price(e.price);
    }
    store_items::by_id(&env, item_id).map_or(0, |i| price(i.price_coins))
}

/// The name of any store item id.
pub fn item_name(item_id: &str) -> String {
    let env = app().env.clone();
    wings::all(&env).iter().find(|w| w.item_id() == item_id).map(|w| w.name.clone())
        .or_else(|| auras::all(&env).into_iter().find(|a| a.item_id() == item_id).map(|a| a.name))
        .or_else(|| emotes::all(&env).into_iter().find(|e| e.item_id() == item_id).map(|e| e.name))
        .or_else(|| kill_fx::all(&env).into_iter().find(|k| k.item_id() == item_id).map(|k| k.name))
        .or_else(|| shields::all(&env).into_iter().find(|s| s.item_id() == item_id).map(|s| s.name))
        .or_else(|| wear::all(&env).into_iter().find(|w| w.item_id() == item_id).map(|w| w.name))
        .or_else(|| pets::store_pets(&env).into_iter().find(|p| p.item_id == item_id).map(|p| p.pet.name.to_string()))
        .or_else(|| store_items::by_id(&env, item_id).map(|i| i.name))
        .unwrap_or_default()
}

/// A small square picture of any store item (wings, cape or aura), or None if it's unknown here.
pub fn item_art(ui: &mut Ui, item_id: &str, size: f64) -> Option<NodeId> {
    let env = app().env.clone();
    if let Some(w) = wings::all(&env).iter().find(|w| w.item_id() == item_id).cloned() {
        let picture = art::wings_art(ui, &w, size * 0.78);
        return Some(framed(ui, picture, &w.accent, size));
    }
    if let Some(a) = auras::all(&env).into_iter().find(|a| a.item_id() == item_id) {
        let picture = art::aura_art(ui, &a, size, size);
        return Some(framed(ui, picture, &a.accent, size));
    }
    if let Some(e) = emotes::all(&env).into_iter().find(|e| e.item_id() == item_id) {
        let picture = art::emote_art_still(ui, &e, size, size);
        return Some(framed(ui, picture, &e.accent, size));
    }
    let item = store_items::by_id(&env, item_id)?;
    let picture = art::cape_art(ui, &item, None, size * 0.8);
    Some(framed(ui, picture, "#8a7dff", size))
}

fn framed(ui: &mut Ui, art_node: NodeId, _accent: &str, size: f64) -> NodeId {
    let boxed = ui.stack(&[art_node]);
    ui.set_style(
        boxed,
        "-fx-background-color: rgba(255,255,255,0.05); -fx-background-radius: 12;",
    );
    widgets::fixed(ui, boxed, size, size);
    widgets::round_clip(ui, boxed, size, size, 24.0);
    boxed
}

fn build_bundles(ui: &mut Ui, body: NodeId) {
    let grid = tiles::grid(ui, 340.0, 16.0);
    for bundle in bundles().into_iter().filter(|b| hit(&b.name)) {
        let card = bundle_card(ui, &bundle);
        ui.add(grid, card);
    }
    if ui.children(grid).is_empty() {
        return empty_note(ui, body, "No bundles right now.");
    }
    let s = section(ui, "Bundles", Some("Whole sets for less"), None, grid);
    ui.add(body, s);
}

/// Bundles on Featured: up to three, with a link to the rest.
fn featured_bundles(ui: &mut Ui) -> Option<NodeId> {
    let all: Vec<_> = bundles().into_iter().filter(|b| b.price >= 0).collect();
    if all.is_empty() {
        return None;
    }
    let grid = tiles::grid(ui, 340.0, 16.0);
    for bundle in all.iter().take(3) {
        let card = bundle_card(ui, bundle);
        ui.add(grid, card);
    }
    let link = (all.len() > 3).then(|| ("All bundles", jump(Page::Bundles)));
    Some(section(ui, "Bundles", Some("Whole sets for less"), link, grid))
}

fn separate_price(bundle: &Bundle) -> i64 {
    bundle.items.iter().map(|i| item_price(i)).sum()
}

/// What this player pays for a bundle: owning some items lowers it by their share (same formula as the server's
/// StoreService.buyBundle, rounded to 10 coins, at least 10).
fn your_price(bundle: &Bundle) -> i64 {
    if bundle.price < 0 {
        return bundle.price;
    }
    // the regular price (not a daily deal): the server works with that
    let store = app().net.store.clone();
    let regular = |i: &String| store.full_price(i).map_or_else(|| item_price(i), i64::from);
    let full: i64 = bundle.items.iter().map(regular).sum();
    let missing: i64 = bundle.items.iter().filter(|i| !store_items::owns(i)).map(regular).sum();
    if full <= 0 || missing == 0 || missing == full {
        return bundle.price;
    }
    (((bundle.price as f64 * missing as f64 / full as f64 / 10.0).round() as i64) * 10).max(10)
}

fn price_and_saving(ui: &mut Ui, row: NodeId, bundle: &Bundle, separate: i64, size: f64) {
    let yours = your_price(bundle);
    if yours != bundle.price && owned_count(bundle) < bundle.items.len() {
        // part of it is owned already: the price you pay, the full bundle price crossed out
        let price = tiles::price(ui, yours, Some(bundle.price), size);
        ui.add(row, price);
        return;
    }
    let price = tiles::price(ui, bundle.price, (separate > bundle.price).then_some(separate), size);
    ui.add(row, price);
    if separate > bundle.price {
        let percent = (100.0 * (separate - bundle.price) as f64 / separate as f64).round() as i64;
        let save = widgets::label(ui, &format!("save {percent}%"), &["badge", "badge-green"]);
        ui.add(row, save);
    }
}

fn owned_count(bundle: &Bundle) -> usize {
    bundle.items.iter().filter(|i| store_items::owns(i)).count()
}

fn open_bundle_page(ui: &mut Ui, id: &str) {
    OPEN_BUNDLE.with(|b| *b.borrow_mut() = Some(id.to_string()));
    rebuild(ui);
}

/// A bundle: a strip of its items (three, then "+N"), name, price and saving; clicking it opens its page.
fn bundle_card(ui: &mut Ui, bundle: &Bundle) -> NodeId {
    let pictures = ui.hbox(8.0, &[]);
    let mut shown = 0;
    for id in &bundle.items {
        if shown == 3 {
            break;
        }
        if let Some(a) = item_art(ui, id, 70.0) {
            ui.add(pictures, a);
            shown += 1;
        }
    }
    let more = bundle.items.len() - shown;
    if more > 0 {
        let plus = widgets::label(ui, &format!("+{more}"), &["t-title-sm"]);
        let boxed = ui.stack(&[plus]);
        widgets::fixed(ui, boxed, 70.0, 70.0);
        ui.set_style(boxed, "-fx-background-color: -velo-surface-2; -fx-background-radius: 12;");
        ui.add(pictures, boxed);
    }
    let title = widgets::label(ui, &bundle.name, &["t-heading"]);
    ui.set_wrap_text(title, true);
    let desc = muted(ui, &bundle.description);
    ui.set_wrap_text(desc, true);
    ui.set_managed(desc, !bundle.description.trim().is_empty());
    let owned = owned_count(bundle);
    let own_text = if owned > 0 { format!("  \u{b7}  you own {owned}") } else { String::new() };
    let count = muted(ui, &format!("{} items{own_text}", bundle.items.len()));
    let separate = separate_price(bundle);
    let price_row = ui.hbox(10.0, &[]);
    ui.set_alignment(price_row, Pos::CenterLeft);
    if bundle.price >= 0 {
        price_and_saving(ui, price_row, bundle, separate, 16.0);
    } else {
        let together = muted(ui, "Together");
        let price = tiles::price(ui, separate, None, 15.0);
        ui.add_all(price_row, &[together, price]);
    }
    let spacer = widgets::hspacer(ui);
    let view = widgets::button(ui, "View bundle", &["ghost-button"]);
    ui.set_min_width(view, USE_PREF_SIZE);
    let id = bundle.id.clone();
    ui.on_action(view, move |ui, _| open_bundle_page(ui, &id));
    ui.add_all(price_row, &[spacer, view]);
    ui.set_min_width(pictures, 0.0);
    let card = ui.vbox(12.0, &[pictures, title, desc, count, price_row]);
    ui.add_classes(card, &["card", "card-hover"]);
    ui.set_padding(card, 18.0);
    ui.set_min_width(card, 0.0);
    let id = bundle.id.clone();
    ui.on_mouse_clicked(card, move |ui, _| open_bundle_page(ui, &id));
    card
}

/// A bundle's own page: what it costs, the buy button, and only the items in it, each opening its own page.
fn bundle_page(ui: &mut Ui, bundle: &Bundle) -> NodeId {
    let back = widgets::button(ui, "Bundles", &["ghost-button", "button-sm"]);
    let chevron = icons::icon(ui, "chevron-left", 14.0, Rgba::web("#C9C9D1"));
    ui.set_graphic(back, Some(chevron));
    ui.on_action(back, |ui, _| {
        close_subpage();
        rebuild(ui);
    });
    let overline = widgets::label(ui, &format!("BUNDLE  \u{b7}  {} ITEMS", bundle.items.len()), &["t-overline"]);
    let title = widgets::label(ui, &bundle.name, &["t-title"]);
    ui.set_wrap_text(title, true);
    let desc = widgets::label(ui, &bundle.description, &["t-body"]);
    ui.set_wrap_text(desc, true);
    ui.set_managed(desc, !bundle.description.trim().is_empty());
    let separate = separate_price(bundle);
    let owned = owned_count(bundle);
    let price_row = ui.hbox(12.0, &[]);
    ui.set_alignment(price_row, Pos::CenterLeft);
    let status = muted(ui, "");
    ui.set_wrap_text(status, true);
    if bundle.price >= 0 {
        price_and_saving(ui, price_row, bundle, separate, 22.0);
        let all = owned == bundle.items.len();
        let words = if all { "Owned" } else if owned > 0 { "Buy the rest" } else { "Buy bundle" };
        let buy = widgets::button(ui, words, &["buy-button", "button-lg"]);
        ui.set_min_width(buy, USE_PREF_SIZE);
        ui.set_disable(buy, all);
        let (id, name) = (bundle.id.clone(), bundle.name.clone());
        ui.on_action(buy, move |ui, _| buy_bundle(ui, &id, &name, buy, status));
        let spacer = widgets::hspacer(ui);
        ui.add_all(price_row, &[spacer, buy]);
    } else {
        let together = muted(ui, "Together");
        let price = tiles::price(ui, separate, None, 20.0);
        ui.add_all(price_row, &[together, price]);
    }
    if owned > 0 && owned < bundle.items.len() {
        ui.set_text(status, &format!("You own {owned} of these already - you only pay for the rest."));
    }
    let head = ui.vbox(8.0, &[back, overline, title, desc, price_row, status]);
    ui.set_margin(price_row, (8.0, 0.0, 0.0, 0.0));
    ui.add_class(head, "card");
    ui.set_padding(head, (22.0, 26.0, 22.0, 26.0));

    let grid = tiles::grid(ui, tile_width(210.0), 16.0);
    for id in &bundle.items {
        if let Some(tile) = tile_for(ui, id) {
            ui.add(grid, tile);
        }
    }
    kit::stagger(ui, grid, 24);
    let s = section(ui, "In this bundle", Some("Click one to see it up close"), None, grid);
    ui.vbox(24.0, &[head, s])
}

fn buy_bundle(ui: &mut Ui, id: &str, name: &str, buy: NodeId, status: NodeId) {
    ui.set_disable(buy, true);
    ui.set_text(status, "Buying");
    let store = app().net.store.clone();
    let item = format!("bundle:{id}");
    let name = name.to_string();
    kit::run(
        ui,
        move || store.buy(&item).map(|_| ()).map_err(|e| e.to_string()),
        move |ui, ()| {
            crate::shell::toasts::show(ui, buy, "check", "#3DDC97", &format!("{name} added to your Locker"));
            rebuild(ui);
        },
        move |ui, error| {
            ui.set_disable(buy, false);
            ui.set_text(status, &error);
        },
    );
}

fn wing_grid(ui: &mut Ui, list: &[wings::WingType]) -> NodeId {
    let grid = tiles::grid(ui, tile_width(210.0), 16.0);
    let cells = cells(list.iter().cloned(), |ui, kind| {
        let again = kind.clone();
        art::wings_tile(ui, kind, move |ui| item_pages::show_wings(&app(), ui, &again))
    });
    kit::fill(ui, grid, cells, 24);
    grid
}

/// Narrower tiles beside the figure, so three fit.
fn tile_width(min: f64) -> f64 {
    if stage::world() {
        min.min(146.0)
    } else {
        min
    }
}

/// One tile per item for [`kit::fill`], each made when its turn comes.
fn cells<T: 'static>(list: impl IntoIterator<Item = T>, make: fn(&mut Ui, &T) -> NodeId) -> Vec<kit::GridCell> {
    list.into_iter().map(|item| Box::new(move |ui: &mut Ui| Some(make(ui, &item))) as kit::GridCell).collect()
}

fn cape_grid(ui: &mut Ui, list: &[StoreItem], min_tile: f64) -> NodeId {
    let grid = tiles::grid(ui, tile_width(min_tile), 16.0);
    let cells = cells(list.iter().cloned(), |ui, item| {
        let again = item.clone();
        art::cape_tile(ui, item, move |ui| item_pages::show_cape(&app(), ui, &again))
    });
    kit::fill(ui, grid, cells, 24);
    grid
}

fn emote_grid(ui: &mut Ui, list: &[emotes::EmoteType], min_tile: f64) -> NodeId {
    let grid = tiles::grid(ui, tile_width(min_tile), 16.0);
    let cells = cells(list.iter().cloned(), |ui, e| {
        let again = e.clone();
        art::emote_tile(ui, e, move |ui| item_pages::show_emote(&app(), ui, &again))
    });
    kit::fill(ui, grid, cells, 24);
    grid
}

fn aura_grid(ui: &mut Ui, list: &[auras::AuraType], min_tile: f64) -> NodeId {
    let grid = tiles::grid(ui, tile_width(min_tile), 16.0);
    let cells = cells(list.iter().cloned(), |ui, a| {
        let again = a.clone();
        art::aura_tile(ui, a, move |ui| item_pages::show_aura(&app(), ui, &again))
    });
    kit::fill(ui, grid, cells, 24);
    grid
}

// ---- Velo+ ----

/// What Velo+ adds: (icon, title, text).
const PLUS_FEATURES: [(&str, &str, &str); 8] = [
    ("globe", "World Hosting", "Play your singleplayer world with friends from anywhere - no port forwarding. Invite friends, share a code or go public in Discover. Friends join free."),
    ("download", "Cloud Sync & restore points", "Settings, HUD layouts, profiles, waypoints and keybinds on every PC. Roll back to any of 30 restore points."),
    ("clips", "Clips Pro", "A 2-5 minute replay buffer at 1080p60 with sound, automatic clips on kills and wins, share links (kept 60 days) and sending clips to friends."),
    ("sparkles", "Name Styles", "21 animated effects, your colours, 9 fonts and icons - on your name in chat, the tab list and above your head."),
    ("cape", "Animated custom cloaks", "Import your own GIF cloak and every Velo player sees it move."),
    ("image", "Your Home background", "Put your own picture or animated GIF on the launcher's Home screen instead of the island - always scaled to fill the card."),
    ("gift", "Velo Coins every month", "Spend them on wings, cloaks and auras in the Store."),
    ("crown", "The + badge & VIP role", "A red plus next to your name for every Velo player, and the VIP role on Discord."),
];

fn padded(ui: &mut Ui, node: NodeId) -> NodeId {
    let boxed = ui.vbox(0.0, &[node]);
    ui.set_padding(boxed, (13.0, 0.0, 13.0, 0.0));
    ui.set_style(boxed, "-fx-border-color: transparent transparent -velo-hairline transparent;");
    boxed
}

fn dash(ui: &mut Ui) -> NodeId {
    let dash = ui.region();
    widgets::fixed(ui, dash, 12.0, 2.0);
    ui.set_style(dash, "-fx-background-color: rgba(255,255,255,0.18);");
    dash
}

fn date_of(millis: i64) -> String {
    chrono::DateTime::from_timestamp_millis(millis).map(|t| t.with_timezone(&chrono::Local).format("%Y-%m-%d").to_string()).unwrap_or_default()
}

/// Velo+: the pitch, price and subscribe button on the left, Free vs Velo+ on the right, the perks underneath.
fn plus_page(ui: &mut Ui) -> NodeId {
    let badge = ui.image_view(res::resource("velo-plus-badge.png", 120.0, 72.0));
    let headline = widgets::label(ui, "Play more.\nUnlock everything.", &["t-display"]);
    ui.set_style(headline, "-fx-font-size: 40px;");
    ui.set_wrap_text(headline, true);
    ui.set_min_height(headline, USE_PREF_SIZE);
    ui.set_min_width(headline, 0.0);
    ui.set_text_overrun(headline, Overrun::Clip);
    let pitch = widgets::label(ui, "Host your world for friends, your setup in the cloud, pro clips, a name that moves and a monthly coin drop.", &["t-body"]);
    ui.set_style(pitch, "-fx-font-size: 15px;");
    ui.set_wrap_text(pitch, true);
    let price = widgets::label(ui, "", &["t-display"]);
    ui.set_style(price, "-fx-font-size: 36px;");
    let per = widgets::label(ui, "per month \u{b7} cancel any time", &["t-body"]);
    let price_row = ui.hbox(10.0, &[price, per]);
    ui.set_alignment(price_row, Pos::BaselineLeft);
    let status = ui.label("");
    ui.set_style(status, "-fx-text-fill: -velo-green; -fx-font-family: 'Geist SemiBold';");
    let subscribe = widgets::button(ui, "Subscribe to Velo+", &["primary-button", "button-lg"]);
    ui.set_disable(subscribe, true);
    // the yearly plan (shown once the server says there is one)
    let yearly = widgets::button(ui, "Yearly", &["button-lg"]);
    ui.set_shown(yearly, false);
    let buttons = ui.hbox(10.0, &[subscribe, yearly]);
    ui.set_alignment(buttons, Pos::CenterLeft);
    let message = muted(ui, "Secure checkout in your browser");
    ui.set_wrap_text(message, true);
    let left = ui.vbox(18.0, &[badge, headline, pitch, price_row, status, buttons, message]);
    ui.set_min_width(left, 380.0);
    ui.set_pref_width(left, 480.0);
    ui.set_max_width(left, 500.0);

    let table = ui.grid();
    ui.add_class(table, "card");
    ui.set_padding(table, (8.0, 22.0, 8.0, 22.0));
    ui.set_vgap(table, 0.0);
    ui.set_hgap(table, 10.0);
    let c0 = ColumnConstraints { hgrow: Some(Priority::Always), ..Default::default() };
    let c1 = ColumnConstraints { pref_width: 90.0, min_width: 90.0, max_width: 90.0, halignment: Some(HPos::Center), ..Default::default() };
    ui.set_column_constraints(table, vec![c0, c1.clone(), c1]);
    let what_head = widgets::label(ui, "What you get", &["t-strong"]);
    let free_head = muted(ui, "Free");
    let plus_head = widgets::label(ui, "Velo+", &["badge", "badge-new"]);
    ui.set_style(plus_head, "-fx-font-size: 11px; -fx-padding: 3 10 3 10;");
    let head = padded(ui, what_head);
    for (column, node) in [head, free_head, plus_head].into_iter().enumerate() {
        ui.grid_add(table, node, column, 0, 1, 1);
    }
    let rows = [
        ("Velo Client, launcher, free cosmetics", "Everything you have today", true),
        ("Velo Coins every month", "Spend on wings, cloaks and auras", false),
        ("World Hosting", "Your world for friends from anywhere, no port forwarding", false),
        ("Cloud Sync & Clips Pro", "Backups on every PC, 1080p60 clips with share links", false),
        ("Name Styles & animated cloaks", "Animated names, your own GIF cloak", false),
        ("Your Home background", "Your own picture or GIF in the launcher", false),
        ("The Velo+ badge", "In chat, tab list and above your head", false),
        ("VIP role in the Discord", "Given automatically once linked", false),
        ("Keeps Velo independent", "Built by a small team", false),
    ];
    let mut coins_row = None;
    for (i, (title, detail, in_free)) in rows.into_iter().enumerate() {
        let t = widgets::label(ui, title, &["t-strong"]);
        let d = muted(ui, detail);
        if i == 1 {
            coins_row = Some(t);
        }
        for label in [t, d] {
            ui.set_wrap_text(label, true);
            ui.set_min_height(label, USE_PREF_SIZE);
            ui.set_min_width(label, 0.0);
        }
        let cell = ui.vbox(2.0, &[t, d]);
        let free = if in_free { icons::icon_width(ui, "check", 17.0, Rgba::web("#A9A9B3"), 2.4) } else { dash(ui) };
        let cell = padded(ui, cell);
        let check = icons::icon_width(ui, "check", 17.0, Rgba::web("#FF5A5F"), 2.6);
        for (column, node) in [cell, free, check].into_iter().enumerate() {
            ui.grid_add(table, node, column, i + 1, 1, 1);
        }
    }
    ui.set_hgrow(table, Priority::Always);
    // beside the figure the panel is narrow: the comparison goes under the pitch
    let top = if stage::world() {
        ui.set_min_width(left, 0.0);
        ui.vbox(24.0, &[left, table])
    } else {
        let row = ui.hbox(48.0, &[left, table]);
        ui.set_alignment(row, Pos::TopLeft);
        row
    };

    let perks = ui.flow(14.0, 14.0, &[]);
    for (icon, title, text) in PLUS_FEATURES {
        let glyph = icons::icon(ui, icon, 18.0, Rgba::web("#FF7A7E"));
        let chip = ui.stack(&[glyph]);
        widgets::fixed(ui, chip, 38.0, 38.0);
        ui.set_style(chip, "-fx-background-color: -velo-accent-soft; -fx-background-radius: 10;");
        let t = widgets::label(ui, title, &["t-strong"]);
        let body = muted(ui, text);
        ui.set_wrap_text(body, true);
        let card = ui.vbox(10.0, &[chip, t, body]);
        ui.add_class(card, "card");
        ui.set_padding(card, 16.0);
        ui.set_pref_width(card, 300.0);
        ui.set_min_height(card, 150.0);
        ui.add(perks, card);
    }
    let show_plus = ui.check_box("Show the + of Velo+ on my badge");
    ui.set_selected(show_plus, badges::plus_show(&app().env));
    ui.on_action(show_plus, move |ui, _| {
        let on = ui.is_selected(show_plus);
        badges::plus_set(&app().env, on);
        widgets::switch_badge("plus", on, app().net.store.is_plus_cached());
        app().refresh_account_badge(ui);
    });
    ui.set_shown(show_plus, false);
    let addons = ui.vbox(14.0, &[perks, show_plus]);
    let addon_section = section(ui, "What's in Velo+", Some("Everything below switches on the moment you subscribe"), None, addons);

    // accounts that never had Velo+ get it free for a week first - one trial per account, no payment involved
    let trial = Rc::new(Cell::new(false));
    let trial_days = Rc::new(Cell::new(7i64));
    let store = app().net.store.clone();
    let (tm, td) = (trial.clone(), trial_days.clone());
    widgets::background(
        ui,
        move || store.plus_status().ok(),
        move |ui, result| {
            if !ui.exists(price) {
                return;
            }
            let Some(r) = result else {
                ui.set_text(price, "Velo+");
                ui.set_text(per, "Sign in to see the price");
                return;
            };
            let f = |k: &str| r.get(k).and_then(Value::as_f64).unwrap_or(0.0);
            let flag = |k: &str| r.get(k).and_then(Value::as_bool).unwrap_or(false);
            let amount = f("price");
            let currency = r.get("currency").and_then(Value::as_str).unwrap_or("EUR").to_string();
            let symbol = match currency.as_str() {
                "EUR" => "\u{20ac}".to_string(),
                "USD" => "$".to_string(),
                other => other.to_string(),
            };
            let coins = f("monthlyCoins") as i64;
            ui.set_text(price, &format!("{} {symbol}", velo_core::files::java_fixed(amount, 2)));
            if r.get("fullPrice").is_some_and(|v| !v.is_null()) {
                // a sale: the first payment is cheaper - show what it costs after, crossed out next to it
                let full = f("fullPrice");
                let was = sale::struck(ui, &format!("{} {symbol}", velo_core::files::java_fixed(full, 2)), 20.0);
                ui.insert(price_row, 0, was);
                ui.set_text(per, &format!("first month \u{b7} then {} {symbol} \u{b7} cancel any time", velo_core::files::java_fixed(full, 2)));
                ui.set_style(price, "-fx-font-size: 36px;-fx-text-fill: #FF6B6F;");
            }
            if let Some(label) = coins_row {
                ui.set_text(label, &format!("{} Velo Coins every month", tiles::format(coins)));
            }
            if flag("plus") {
                let until = r.get("until").and_then(Value::as_i64).unwrap_or(0);
                let text = if until > 7_258_118_400_000 {
                    "You're Velo+  \u{b7}  forever".to_string()
                } else {
                    format!("You're Velo+  \u{b7}  active until {}", date_of(until))
                };
                ui.set_text(status, &text);
                ui.set_text(subscribe, "Extend / manage");
                ui.set_shown(show_plus, true);
            }
            ui.set_disable(subscribe, !flag("checkoutEnabled"));
            if !flag("checkoutEnabled") {
                ui.set_text(message, "Subscriptions aren't open on this server yet.");
            }
            let yearly_price = f("yearlyPrice");
            if yearly_price > 0.0 && flag("checkoutEnabled") {
                let saved = (100.0 - yearly_price / (amount * 12.0) * 100.0).round() as i64;
                let off = if saved > 0 { format!("  (-{saved}%)") } else { String::new() };
                ui.set_text(yearly, &format!("Yearly  \u{b7}  {} {symbol}{off}", velo_core::files::java_fixed(yearly_price, 2)));
                ui.set_shown(yearly, true);
            }
            if !flag("plus") && flag("trialAvailable") {
                tm.set(true);
                td.set(r.get("trialDays").and_then(Value::as_i64).unwrap_or(7));
                ui.set_text(subscribe, &format!("Start {}-day free trial", td.get()));
                ui.set_disable(subscribe, false);
                ui.set_text(message, &format!("Free for {} days, once per account - no payment, nothing renews by itself.", td.get()));
            }
        },
    );
    ui.on_action(yearly, move |ui, _| {
        ui.set_disable(yearly, true);
        ui.set_text(message, "Opening the payment page");
        let store = app().net.store.clone();
        kit::run(
            ui,
            move || store.plus_checkout(true).map_err(|e| e.to_string()),
            move |ui, json| {
                ui.set_disable(yearly, false);
                widgets::open_external(json.get("checkoutUrl").and_then(Value::as_str).unwrap_or(""));
                ui.set_text(message, "Finish the payment in your browser - a year of Velo+ switches on within a minute.");
            },
            move |ui, error| {
                ui.set_disable(yearly, false);
                ui.set_text(message, &error);
            },
        );
    });
    ui.on_action(subscribe, move |ui, _| {
        ui.set_disable(subscribe, true);
        let store = app().net.store.clone();
        if trial.get() {
            ui.set_text(message, "Starting your trial");
            let (trial, days) = (trial.clone(), trial_days.get());
            kit::run(
                ui,
                move || store.plus_trial().map_err(|e| e.to_string()),
                move |ui, json| {
                    trial.set(false);
                    let until = json.get("until").and_then(Value::as_i64).unwrap_or(0);
                    ui.set_text(status, &format!("Velo+ trial  \u{b7}  active until {}", date_of(until)));
                    ui.set_text(subscribe, "Subscribe");
                    ui.set_disable(subscribe, false);
                    ui.set_shown(show_plus, true);
                    ui.set_text(message, &format!("Velo+ is on for {days} days - restart the game to use it everywhere."));
                },
                move |ui, error| {
                    ui.set_disable(subscribe, false);
                    ui.set_text(message, &error);
                },
            );
            return;
        }
        ui.set_text(message, "Opening the payment page");
        kit::run(
            ui,
            move || store.plus_checkout(false).map_err(|e| e.to_string()),
            move |ui, json| {
                ui.set_disable(subscribe, false);
                widgets::open_external(json.get("checkoutUrl").and_then(Value::as_str).unwrap_or(""));
                ui.set_text(message, "Finish the payment in your browser - Velo+ switches on within a minute.");
            },
            move |ui, error| {
                ui.set_disable(subscribe, false);
                ui.set_text(message, &error);
            },
        );
    });
    let plus_body = ui.vbox(36.0, &[top, addon_section]);
    ui.set_padding(plus_body, (8.0, 0.0, 0.0, 0.0));
    plus_body
}

// ---- Discord, welcome gift ----

/// The 1.0 welcome gift: this account may pick any one cosmetic for free.
fn welcome_gift_banner(ui: &mut Ui) -> NodeId {
    let glyph = icons::icon(ui, "gift", 22.0, Rgba::web("#F7C04A"));
    let icon = ui.stack(&[glyph]);
    widgets::fixed(ui, icon, 48.0, 48.0);
    ui.set_style(icon, "-fx-background-color: rgba(247,192,74,0.18); -fx-background-radius: 12;");
    let title = widgets::label(ui, "Welcome to Velo 1.0 - pick one cosmetic, free", &["t-strong"]);
    ui.set_style(title, "-fx-font-size: 16px;");
    let until = chrono::DateTime::from_timestamp_millis(app().net.store.welcome_gift_until())
        .map(|t| t.with_timezone(&chrono::Local).format("%-d %B").to_string())
        .unwrap_or_default();
    let text = muted(ui, &format!("Any cloak, wings, aura or kill effect in the Store - open it and press Claim free. One per account, until {until}."));
    ui.set_wrap_text(text, true);
    let words = ui.vbox(3.0, &[title, text]);
    ui.set_hgrow(words, Priority::Always);
    let browse = widgets::button(ui, "Browse cloaks", &["buy-button"]);
    ui.on_action(browse, |ui, _| go(ui, Page::Capes));
    let boxed = ui.hbox(16.0, &[icon, words, browse]);
    ui.set_alignment(boxed, Pos::CenterLeft);
    ui.add_class(boxed, "card");
    ui.set_style(boxed, "-fx-border-color: rgba(247,192,74,0.5); -fx-background-color: -velo-glass-tint;");
    ui.set_padding(boxed, (16.0, 18.0, 16.0, 16.0));
    boxed
}

const PUBLIC_DISCORD: &str = "https://discord.gg/tGwn8RsMpv";

pub fn discord_banner(ui: &mut Ui) -> NodeId {
    let glyph = icons::icon(ui, "link", 20.0, Rgba::web("#8EA1FF"));
    let icon = ui.stack(&[glyph]);
    widgets::fixed(ui, icon, 46.0, 46.0);
    ui.set_style(icon, "-fx-background-color: rgba(88,101,242,0.18); -fx-background-radius: 12;");
    let title = widgets::label(ui, "Join the Velo Discord \u{b7} free Velo Neon cloak", &["t-strong"]);
    ui.set_style(title, "-fx-font-size: 17px;");
    let status = muted(
        ui,
        "Giveaways, sales first, the VIP role and help - link your Minecraft account there and the cloak is yours. It isn't sold in the Store.",
    );
    ui.set_wrap_text(status, true);
    let text = ui.vbox(3.0, &[title, status]);
    ui.set_hgrow(text, Priority::Always);
    let get_code = widgets::button(ui, "Copy link code", &["glass-button"]);
    ui.set_disable(get_code, true);
    let join = ui.button("Join the Discord");
    ui.set_style(join, "-fx-background-color: #5865F2; -fx-border-color: transparent; -fx-text-fill: white;");
    // the public invite works signed out too; the server's (when it answers) wins
    let invite = Rc::new(RefCell::new(PUBLIC_DISCORD.to_string()));
    let boxed = if stage::world() {
        // beside the figure there is no room for one line: the words, then the buttons
        ui.set_wrap_text(title, true);
        ui.set_min_height(title, USE_PREF_SIZE);
        ui.set_min_height(status, USE_PREF_SIZE);
        let buttons = ui.hbox(8.0, &[get_code, join]);
        ui.dispose(icon);
        ui.vbox(12.0, &[text, buttons])
    } else {
        let row = ui.hbox(16.0, &[icon, text, get_code, join]);
        ui.set_alignment(row, Pos::CenterLeft);
        row
    };
    ui.add_class(boxed, "card");
    ui.set_padding(boxed, (18.0, 20.0, 18.0, 18.0));
    ui.set_style(
        boxed,
        "-fx-border-color: rgba(255,255,255,0.10); -fx-border-width: 1; -fx-border-radius: 12; -fx-background-radius: 12; -fx-background-color: rgba(255,255,255,0.045);",
    );
    let i = invite.clone();
    ui.on_action(join, move |_, _| kit::open_url(Some(&i.borrow())));
    // only for people who haven't linked their Discord yet
    if DISCORD_LINKED.with(Cell::get) == Some(true) {
        ui.set_shown(boxed, false);
    }
    let store = app().net.store.clone();
    let i = invite.clone();
    widgets::background(
        ui,
        move || store.discord_status().ok(),
        move |ui, result| {
            if !ui.exists(boxed) {
                return;
            }
            let Some(r) = result else {
                ui.set_text(status, "Sign in to link your Discord.");
                return;
            };
            if let Some(url) = r.get("inviteUrl").and_then(Value::as_str).filter(|u| !u.trim().is_empty()) {
                *i.borrow_mut() = url.to_string();
            }
            let linked = r.get("linked").and_then(Value::as_bool).unwrap_or(false);
            DISCORD_LINKED.with(|c| c.set(Some(linked)));
            if linked {
                ui.set_shown(boxed, false);
                let name = r.get("discordName").and_then(Value::as_str).unwrap_or("");
                ui.set_text(status, &format!("Linked as {name} - the cloak is in your Locker."));
                ui.set_style(status, "-fx-text-fill: -velo-green;");
                ui.set_disable(get_code, true);
                ui.set_text(get_code, "Linked");
            } else {
                ui.set_disable(get_code, false);
            }
        },
    );
    ui.on_action(get_code, move |ui, _| {
        ui.set_disable(get_code, true);
        ui.set_text(status, "Getting a code");
        let store = app().net.store.clone();
        let invite = invite.clone();
        kit::run(
            ui,
            move || store.discord_code().map_err(|e| e.to_string()),
            move |ui, json| {
                ui.set_disable(get_code, false);
                let code = json.get("code").and_then(Value::as_str).unwrap_or("").to_string();
                let minutes = json.get("expiresInSeconds").and_then(Value::as_i64).unwrap_or(0) / 60;
                let words = if web_code::copy(ui, &code) {
                    format!("Copied! Paste it in the Discord link channel (valid {minutes} min).")
                } else {
                    format!("Your code: {code} - type it in the Discord link channel (valid {minutes} min).")
                };
                ui.set_text(status, &words);
                if invite.borrow().trim().is_empty() {
                    if let Some(url) = json.get("inviteUrl").and_then(Value::as_str) {
                        *invite.borrow_mut() = url.to_string();
                        ui.set_disable(join, url.trim().is_empty());
                    }
                }
            },
            move |ui, error| {
                ui.set_disable(get_code, false);
                ui.set_text(status, &error);
            },
        );
    });
    boxed
}

#[cfg(test)]
mod tests {
    use super::JavaRandom;

    /// Values printed by Java 25 (`Collections.shuffle` with `new Random(seed)`, `nextInt`).
    #[test]
    fn java_shuffle() {
        let mut list: Vec<i32> = (0..8).collect();
        JavaRandom::new(42).shuffle(&mut list);
        assert_eq!(list, [2, 6, 3, 1, 4, 0, 7, 5]);
        let mut rnd = JavaRandom::new(42);
        assert_eq!((rnd.next_int(100), rnd.next_int(100), rnd.next_int(7)), (30, 63, 6));
        let mut day: Vec<i32> = (0..30).collect();
        JavaRandom::new(20788 * 31 + 7).shuffle(&mut day);
        assert_eq!(&day[..4], [7, 21, 17, 24]);
    }
}
