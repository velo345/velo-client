//! The 3D player on Home (`LauncherApp.homePlayerStage` / `refreshHomePlayer` / `playHomeEmote` /
//! `installLockerWatch`): your skin with the equipped cloak, wings and aura, arriving with `PlayerEntrance`; B opens
//! the emote wheel, and what is equipped elsewhere (the game's Locker, another page) shows up here.

use super::{cosmetic_ui, emote_wheel, player_entrance};
use crate::app::{app, App};
use crate::shell::cast;
use crate::widgets;
use std::cell::RefCell;
use std::rc::Rc;
use velo_core::data::{auras, cape_library, shields, store_items, velo_paths, wings};
use velo_net::auth::skin::SkinData;
use velo_ui::prelude::*;
use velo_ui::skin3d;
use velo_ui::skin3d::IdleControl;

#[derive(Default)]
struct State {
    /// The built player and what it was built for (a different look rebuilds it).
    node: Option<NodeId>,
    key: String,
    /// The slot it stands in, while Home is on screen.
    slot: Option<NodeId>,
    skin: Option<SkinData>,
    /// The launcher appears first, the 3D player a moment later - the first time only.
    shown: bool,
}

thread_local! {
    static STATE: RefCell<State> = RefCell::default();
}

fn with<R>(f: impl FnOnce(&mut State) -> R) -> R {
    STATE.with(|s| f(&mut s.borrow_mut()))
}

/// `-Dvelo.tourSkin=<png>` (dev, signed out): puts a player on Home anyway.
pub(crate) fn tour_skin() -> Option<SkinData> {
    let path = velo_system::flags::get("velo.tourSkin")?;
    let png_bytes = std::fs::read(path).ok()?;
    Some(SkinData { png_bytes, slim: velo_system::flags::get("velo.tourSlim").is_some_and(|v| v == "true") })
}

/// The name above the player when signed out in a screenshot tour.
pub fn tour_name() -> Option<String> {
    velo_system::flags::get("velo.tourSkin")?;
    Some(velo_system::flags::get("velo.tourName").unwrap_or_else(|| "Velo2k".into()))
}

/// What the Home player wears (a different one rebuilds the model).
fn equipped_key() -> String {
    let env = &app().env;
    format!("{}|{:?}|{:?}|{:?}", cape_library::equipped_cape_id(env).unwrap_or_default(), wings::equipped(env), auras::equipped(env), shields::equipped(env))
}

fn key_of(skin: &SkinData) -> String {
    use std::hash::{Hash, Hasher};
    let mut h = std::collections::hash_map::DefaultHasher::new();
    skin.png_bytes.hash(&mut h);
    format!("{}:{}:{}", h.finish(), skin.slim, equipped_key())
}

/// `DressedPlayer.buildIdle`: everything heavy is decoded off the UI thread, so the player pops in without a blank frame.
fn build_idle(ui: &mut Ui, skin: SkinData, on_ready: impl FnOnce(&mut Ui, Option<NodeId>) + 'static) {
    let env = app().env.clone();
    let worker = env.clone();
    widgets::background(
        ui,
        move || {
            let (wings_id, _) = cosmetic_ui::equipped_wings_and_aura(&worker);
            velo_ui::wings3d::warm(&worker, wings_id.as_deref());
            let id = cape_library::equipped_cape_id(&worker)?;
            let cape = cape_library::list_all(&worker).into_iter().find(|c| c.id == id)?;
            Some(cosmetic_ui::viewer_frames_blocking(&worker, &cape))
        },
        move |ui, frames| {
            let (wings_id, aura_id) = cosmetic_ui::equipped_wings_and_aura(&env);
            let cape = frames.filter(|f| !f.is_empty());
            let viewer = skin3d::create_idle_viewer(ui, &skin.png_bytes, skin.slim, cape.as_deref(), cosmetic_ui::wings_decorate(&env, wings_id));
            if let Some(viewer) = viewer {
                cosmetic_ui::dress(ui, &env, viewer, aura_id);
                if let Some(kind) = shields::equipped(&env).and_then(|id| shields::by_id(&env, &id)) {
                    crate::shell::stage::hold_shield(ui, viewer, &kind);
                }
            }
            on_ready(ui, viewer);
        },
    );
}

/// Dev (screenshot tours): `-Dvelo.tourEmote=<id>` plays an emote, `-Dvelo.tourWheel=true` opens the wheel.
fn tour_extras(ui: &mut Ui, node: NodeId) {
    if velo_system::flags::is_true("velo.tourArcade") {
        widgets::later(ui, 2400.0, |ui| super::home::arcade::start(&app(), ui));
    }
    let wheel = velo_system::flags::get("velo.tourWheel").is_some_and(|v| v == "true");
    let emote = velo_system::flags::get("velo.tourEmote");
    if !wheel && emote.is_none() {
        return;
    }
    widgets::later(ui, 1400.0, move |ui| match &emote {
        _ if wheel => emote_wheel::toggle(ui, app().shell().layers, Rc::new(|ui, id| play_emote(ui, id))),
        Some(id) => emote_wheel::play(ui, node, id),
        None => {}
    });
}

/// With a place behind Home the player stands in it (arriving there, then a wave hello).
fn stand(ui: &mut Ui, node: NodeId, tag: Option<NodeId>) -> bool {
    if !app().shell().place.has_place() {
        return false;
    }
    cast::join(ui, node, 0, tag);
    if let Some(tag) = tag.filter(|t| ui.exists(*t)) {
        ui.set_opacity(tag, 0.0);
        // back on Home while the game runs: the tag comes with you once the game ends (`cast::set_away`)
        if cast::away() {
            return true;
        }
        let fade = ui.fade(320.0, tag, None, Some(1.0));
        ui.set_delay(fade, 1500.0);
        ui.play(fade);
    }
    widgets::later(ui, 2100.0, move |ui| {
        if ui.exists(node) && ui.window_of(node).is_some() && app().active_page() == "home" {
            player_entrance::wave(ui, node);
        }
    });
    true
}

/// Takes the player out of a Home that goes away, so it stands there again next time.
fn detach(ui: &mut Ui) {
    if let Some(node) = with(|s| s.node).filter(|n| ui.exists(*n)) {
        if let Some(parent) = ui.parent(node) {
            ui.remove(parent, node);
        }
    }
}

/// Fills Home's player slot (the name tag sits above it): fetches the skin and builds the player.
pub fn attach(app_: &Rc<App>, ui: &mut Ui, stage: NodeId, slot: NodeId, tag: Option<NodeId>) {
    let session = app_.session();
    // (dev tour flag: it wins over the account's skin, which a test run cannot fetch)
    let tour = tour_skin();
    if session.is_none() && tour.is_none() {
        return;
    }
    // the previous Home (if any) gives the player up before it is thrown away
    detach(ui);
    // (only once it has been on screen: the stage is also moved around while Home is put together)
    let on_screen = std::cell::Cell::new(false);
    ui.listen(stage, Prop::Scene, move |ui, n| {
        if ui.window_of(n).is_some() {
            on_screen.set(true);
        } else if on_screen.replace(false) && with(|s| s.slot) == Some(slot) {
            detach(ui);
            with(|s| s.slot = None);
        }
    });
    with(|s| s.slot = Some(slot));
    let show = move |ui: &mut Ui, skin: Option<SkinData>| {
        let Some(skin) = skin.filter(|_| ui.exists(slot)) else { return };
        with(|s| s.skin = Some(skin.clone()));
        let key = key_of(&skin);
        // the same look as the last time: put that player back as it was
        if let Some(node) = with(|s| s.node.filter(|_| s.key == key)).filter(|n| ui.exists(*n)) {
            ui.rebuild(slot, &[node]);
            ui.set_opacity(node, 1.0);
            ui.set_scale(node, 1.0);
            ui.set_translate_y(node, 0.0);
            if let Some(tag) = tag.filter(|t| ui.exists(*t)) {
                ui.set_opacity(tag, 1.0);
            }
            stand(ui, node, tag);
            return;
        }
        let build = move |ui: &mut Ui, skin: SkinData| {
            build_idle(ui, skin, move |ui, node| {
                let Some(node) = node else { return };
                if !ui.exists(slot) {
                    // a newer Home took over while this one was being built
                    return ui.dispose(node);
                }
                let old = with(|s| {
                    s.key = key;
                    s.node.replace(node)
                });
                ui.set_min_size(node, 0.0, 0.0);
                ui.rebuild(slot, &[node]);
                if let Some(old) = old.filter(|o| ui.exists(*o) && *o != node) {
                    ui.dispose(old);
                }
                if !stand(ui, node, tag) {
                    player_entrance::play(ui, stage, node, tag);
                }
                tour_extras(ui, node);
            });
        };
        if with(|s| s.shown) {
            build(ui, skin);
        } else {
            with(|s| s.shown = true);
            if let Some(tag) = tag.filter(|t| ui.exists(*t)) {
                ui.set_opacity(tag, 0.0);
            }
            let once = RefCell::new(Some((build, skin)));
            widgets::later(ui, 700.0, move |ui| {
                if let Some((build, skin)) = once.borrow_mut().take() {
                    build(ui, skin);
                }
            });
        }
    };
    match tour {
        Some(skin) => show(ui, Some(skin)),
        None => cosmetic_ui::skin(ui, session, show),
    }
}

/// Another account on the same Home: its skin replaces the one shown.
pub fn account_changed(ui: &mut Ui) {
    let Some(session) = app().session() else { return };
    cosmetic_ui::forget_skin();
    let who = session.uuid.clone();
    cosmetic_ui::skin(ui, Some(session), move |ui, skin| {
        // the account changed again while the skin was on its way
        let Some(skin) = skin.filter(|_| app().session().is_some_and(|s| s.uuid == who)) else { return };
        with(|s| s.skin = Some(skin));
        refresh(ui);
    });
}

/// `refreshHomePlayer`: rebuilds only the 3D player (cosmetics changed) and cross-fades it in.
pub fn refresh(ui: &mut Ui) {
    let (slot, skin, key) = with(|s| (s.slot, s.skin.clone(), s.key.clone()));
    let (Some(slot), Some(skin)) = (slot.filter(|s| ui.exists(*s) && ui.window_of(*s).is_some()), skin) else { return };
    let new_key = key_of(&skin);
    if new_key == key {
        return;
    }
    build_idle(ui, skin, move |ui, node| {
        let Some(node) = node.filter(|_| ui.exists(slot) && ui.window_of(slot).is_some()) else { return };
        ui.set_min_size(node, 0.0, 0.0);
        let old = with(|s| {
            s.key = new_key;
            s.node.replace(node)
        });
        if app().shell().place.has_place() {
            // the new look takes the old one's place on the stage
            if let Some(old) = old.filter(|o| ui.exists(*o)) {
                ui.dispose(old);
            }
            ui.add(slot, node);
            let tag = ui.parent(slot).and_then(|column| ui.children(column).first().copied()).filter(|t| *t != slot);
            cast::join(ui, node, 0, tag);
            return;
        }
        ui.set_opacity(node, 0.0);
        ui.add(slot, node);
        let fade = ui.fade(320.0, node, None, Some(1.0));
        ui.set_on_finished(fade, move |ui| {
            if let Some(old) = old.filter(|o| ui.exists(*o)) {
                ui.dispose(old);
            }
        });
        ui.play(fade);
    });
}

/// Home's 3D player, if it is built and on screen.
pub fn node(ui: &Ui) -> Option<NodeId> {
    with(|s| s.node).filter(|n| ui.exists(*n) && ui.window_of(*n).is_some() && IdleControl::of(ui, *n).is_some())
}

/// `playHomeEmote`: plays emote `id` on your Home player and tells your party (they see it on their Home).
pub fn play_emote(ui: &mut Ui, id: &str) {
    if let Some(node) = node(ui) {
        emote_wheel::play(ui, node, id);
    }
    let social = app().net.social.clone();
    if social.party().is_some() {
        let id = id.to_string();
        let _ = std::thread::Builder::new().name("velo-party-emote".into()).spawn(move || {
            social.party_emote(&id);
        });
    }
}

/// A backflip (the Konami code).
pub fn backflip(ui: &mut Ui) {
    if let Some(node) = node(ui) {
        emote_wheel::play(ui, node, "backflip");
    }
}

/// B opens the wheel; letting go plays the emote pointed at. Also starts the watch on the Locker's files.
pub fn install(app_: &Rc<App>, ui: &mut Ui) {
    let shell = app_.shell();
    let (layers, win) = (shell.layers, shell.win);
    let root = ui.window_root(win);
    // B on Home: the emote wheel, like in game - you emote on Home, and your party sees it on theirs
    ui.add_event_filter(root, EventType::KeyPressed, move |ui, e| {
        let a = app();
        let typing = ui.focus_owner(win).is_some_and(|n| matches!(ui.type_name(n), "TextField" | "TextArea" | "PasswordField") && !ui.get_text(n).is_empty());
        if e.key != KeyCode::B
            || e.mods.ctrl
            || e.mods.meta
            || e.mods.shift
            || e.mods.alt
            || a.active_page() != "home"
            || a.session().is_none() && velo_system::flags::get("velo.tourSkin").is_none()
            || typing
        {
            return;
        }
        if emote_wheel::is_open() {
            return e.consume(); // held down: key repeat keeps it open
        }
        if a.covered(ui) {
            return; // a dialog is open
        }
        e.consume();
        emote_wheel::toggle(ui, layers, Rc::new(|ui, id| play_emote(ui, id)));
    });
    // letting go of B plays the emote you're pointing at (hold to pick, like in game)
    ui.add_event_filter(root, EventType::KeyReleased, move |ui, e| {
        if e.key == KeyCode::B && emote_wheel::is_open() {
            e.consume();
            emote_wheel::release(ui, layers);
        }
    });
    if !app_.tour {
        install_art_replaced(ui);
        install_locker_watch(app_, ui);
    }
}

/// A Store cloak's art changed on the server and the library copy was swapped: drop its decoded frames, redraw (once for
/// a batch of swapped cloaks).
fn install_art_replaced(ui: &mut Ui) {
    let handle = std::sync::Mutex::new(ui.handle());
    let queued = std::sync::Arc::new(std::sync::atomic::AtomicBool::new(false));
    store_items::on_art_replaced(move |id| {
        let id = id.to_string();
        let queued = queued.clone();
        let handle = handle.lock().unwrap_or_else(|e| e.into_inner());
        handle.run_later(move |ui| {
            cosmetic_ui::forget_library_cape(&id);
            if !queued.swap(true, std::sync::atomic::Ordering::SeqCst) {
                let queued = queued.clone();
                widgets::later(ui, 50.0, move |ui| {
                    queued.store(false, std::sync::atomic::Ordering::SeqCst);
                    if app().active_page() == "home" {
                        refresh(ui);
                    } else {
                        app().rerun_current_page(ui);
                    }
                });
            }
        });
    });
}

fn locker_stamp(file: &std::path::Path) -> i64 {
    match std::fs::metadata(file) {
        Ok(m) => {
            let modified = m.modified().ok().and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok()).map_or(0, |d| d.as_millis() as i64);
            modified ^ (m.len() as i64).wrapping_shl(40)
        }
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => 0,
        Err(_) => -1,
    }
}

/// The game's Locker writes the same files: what you equip in game (or a cloak added there, or a bought one landing in
/// the library) shows up here without reopening the page. Changes are found by content (`locker_files`): this
/// launcher's own writes are known, so only someone else's redraw. (It used to drop every equip change that arrived
/// while this window had focus, taking it for its own - click back into the launcher within a second of equipping in
/// game and the change was lost.)
fn install_locker_watch(app_: &Rc<App>, ui: &mut Ui) {
    const FILES: [&str; 9] = [
        "cosmetics-cape.json",
        "cosmetics-wings.json",
        "cosmetics-aura.json",
        "cosmetics-wear.json",
        "cosmetics-killfx.json",
        "cosmetics-shield.json",
        "cosmetics-emotes.json",
        "name-style.json",
        "loadout-active.txt",
    ];
    let env = app_.env.clone();
    let handle = ui.handle();
    // the file checks run on their own thread: the UI thread only hears about real changes
    let _ = std::thread::Builder::new().name("velo-locker-watch".into()).spawn(move || {
        let mut last: Option<(i64, Option<String>)> = None;
        loop {
            let account = velo_paths::account();
            let fresh = last.as_ref().is_none_or(|(_, a)| *a != account);
            let mut equip_changed = false;
            for name in FILES {
                let file = velo_paths::account_config(&env, name);
                if fresh {
                    velo_core::locker_files::baseline(&file);
                } else {
                    equip_changed |= velo_core::locker_files::changed(&file);
                }
            }
            let mut capes = 0i64;
            if let Ok(list) = std::fs::read_dir(velo_paths::capes(&env)) {
                let mut paths: Vec<_> = list.flatten().map(|e| e.path()).filter(|p| p.to_string_lossy().ends_with(".velocape")).collect();
                paths.sort();
                for path in paths {
                    use std::hash::{Hash, Hasher};
                    let mut h = std::collections::hash_map::DefaultHasher::new();
                    path.file_name().hash(&mut h);
                    capes = capes.wrapping_mul(31).wrapping_add(h.finish() as i64).wrapping_add(locker_stamp(&path));
                }
            }
            let library_changed = !fresh && last.as_ref().is_some_and(|l| l.0 != capes);
            last = Some((capes, account));
            if library_changed || equip_changed {
                if velo_ui::perf::enabled() {
                    velo_ui::perf::mark(format!("locker_watch library_changed={library_changed} equip_changed={equip_changed}"));
                }
                handle.run_later(move |ui| match app().active_page().as_str() {
                    "home" => refresh(ui),
                    "locker" => app().rerun_current_page(ui),
                    _ => {}
                });
            }
            std::thread::sleep(std::time::Duration::from_secs(1));
        }
    });
}
