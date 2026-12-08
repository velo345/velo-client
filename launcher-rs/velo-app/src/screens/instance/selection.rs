//! `ui/PackSelection`: select several mods / packs at once and enable, disable or delete them together. The check boxes are
//! always there; a bar slides up from the bottom with the actions once something is ticked. Deleted files go to the
//! profile's backups folder.

use crate::screens::kit;
use crate::shell::toasts;
use crate::{data, widgets};
use std::cell::{Cell, RefCell};
use std::path::{Path, PathBuf};
use std::rc::Rc;
use velo_core::data::installed_assets::{self, Kind};
use velo_core::instance::Instance;
use velo_ui::prelude::*;

const DISABLED: &str = ".disabled";

struct Inner {
    instance: Instance,
    kind: Kind,
    folder: PathBuf,
    noun: &'static str,
    refresh: RefCell<Option<Rc<dyn Fn(&mut Ui)>>>,
    just_entered: Cell<bool>,
    /// Enabled file names (the key a file keeps whether or not it is disabled).
    selected: RefCell<Vec<String>>,
    /// key, the row or card, its check box
    rows: RefCell<Vec<(String, NodeId, NodeId)>>,
    last_clicked: RefCell<Option<String>>,
    decorated: Cell<usize>,
    bar_shown: Cell<bool>,
    bar: NodeId,
    count: NodeId,
    toggle_all: NodeId,
    enable: NodeId,
    disable: NodeId,
    delete: NodeId,
}

#[derive(Clone)]
pub struct PackSelection {
    inner: Rc<Inner>,
    pub mode_button: NodeId,
}

fn key_of(file: &Path) -> String {
    let name = file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
    name.strip_suffix(DISABLED).map(str::to_string).unwrap_or(name)
}

impl PackSelection {
    pub fn new(ui: &mut Ui, instance: &Instance, kind: Kind, folder: &Path, noun: &'static str) -> PackSelection {
        let mode_button = ui.button("Select");
        let check = icons::icon_width(ui, "check", 14.0, Rgba::web("#E4E4E8"), 2.2);
        ui.set_graphic(mode_button, Some(check));
        let count = widgets::label(ui, "", &["select-bar-count"]);
        let toggle_all = widgets::button(ui, "Select all", &["select-bar-link"]);
        let enable = widgets::button(ui, "Enable", &["select-bar-button"]);
        let g = icons::icon_width(ui, "play", 13.0, Rgba::web("#7dd3a0"), 2.2);
        ui.set_graphic(enable, Some(g));
        let disable = widgets::button(ui, "Disable", &["select-bar-button"]);
        let g = icons::icon_width(ui, "pause", 13.0, Rgba::web("#E4E4E8"), 2.2);
        ui.set_graphic(disable, Some(g));
        let delete = widgets::button(ui, "Delete", &["select-bar-button", "select-bar-danger"]);
        let g = icons::icon_width(ui, "trash", 13.0, Rgba::web("#ff8a8a"), 2.2);
        ui.set_graphic(delete, Some(g));
        let close = ui.button("");
        let g = icons::icon_width(ui, "close", 14.0, Rgba::web("#A9A9B3"), 2.2);
        ui.set_graphic(close, Some(g));
        ui.add_classes(close, &["icon-button", "icon-button-flat"]);
        let spacer = widgets::hspacer(ui);
        let bar = ui.hbox(8.0, &[count, toggle_all, spacer, enable, disable, delete, close]);
        ui.set_alignment(bar, Pos::CenterLeft);
        ui.add_class(bar, "select-bar");
        ui.set_max_width(bar, 640.0);
        ui.set_max_height(bar, USE_PREF_SIZE);
        ui.set_shown(bar, false);
        // check boxes are always there; the action bar slides in once something is ticked
        ui.set_shown(mode_button, false);
        let inner = Rc::new(Inner {
            instance: instance.clone(),
            kind,
            folder: folder.to_path_buf(),
            noun,
            refresh: RefCell::new(None),
            just_entered: Cell::new(false),
            selected: RefCell::default(),
            rows: RefCell::default(),
            last_clicked: RefCell::new(None),
            decorated: Cell::new(0),
            bar_shown: Cell::new(false),
            bar,
            count,
            toggle_all,
            enable,
            disable,
            delete,
        });
        let me = PackSelection { inner: inner.clone(), mode_button };
        let s = me.clone();
        ui.on_action(toggle_all, move |ui, _| {
            let everything = {
                let i = &s.inner;
                i.selected.borrow().len() == i.rows.borrow().len()
            };
            if everything {
                s.inner.selected.borrow_mut().clear();
            } else {
                let keys: Vec<String> = s.inner.rows.borrow().iter().map(|(k, ..)| k.clone()).collect();
                *s.inner.selected.borrow_mut() = keys;
            }
            s.sync_rows(ui);
        });
        let s = me.clone();
        ui.on_action(enable, move |ui, _| s.set_enabled(ui, true));
        let s = me.clone();
        ui.on_action(disable, move |ui, _| s.set_enabled(ui, false));
        let s = me.clone();
        ui.on_action(delete, move |ui, _| s.delete_selected(ui));
        let s = me.clone();
        ui.on_action(close, move |ui, _| s.clear(ui));
        me
    }

    pub fn set_refresh(&self, refresh: Rc<dyn Fn(&mut Ui)>) {
        *self.inner.refresh.borrow_mut() = Some(refresh);
    }

    /// The floating action bar: put it in a StackPane over the list, aligned to the bottom.
    pub fn bar(&self) -> NodeId {
        self.inner.bar
    }

    fn refresh(&self, ui: &mut Ui) {
        let r = self.inner.refresh.borrow().clone();
        if let Some(r) = r {
            r(ui);
        }
    }

    /// Esc clears the ticks, Ctrl+A selects everything listed, Delete deletes.
    pub fn install_keys(&self, ui: &mut Ui, root: NodeId) {
        let s = self.clone();
        ui.add_event_handler(root, EventType::KeyPressed, move |ui, e| {
            let has = !s.inner.selected.borrow().is_empty();
            if e.key == KeyCode::Escape && has {
                s.clear(ui);
                e.consume();
            } else if e.key == KeyCode::A && e.mods.shortcut() {
                let keys: Vec<String> = s.inner.rows.borrow().iter().map(|(k, ..)| k.clone()).collect();
                *s.inner.selected.borrow_mut() = keys;
                s.sync_rows(ui);
                e.consume();
            } else if e.key == KeyCode::Delete && has {
                s.delete_selected(ui);
                e.consume();
            }
        });
    }

    /// "Leave selection mode" just clears the ticks (the boxes stay).
    fn clear(&self, ui: &mut Ui) {
        self.inner.selected.borrow_mut().clear();
        self.sync_rows(ui);
    }

    /// Called before the list is rebuilt.
    pub fn begin_rows(&self) {
        self.inner.rows.borrow_mut().clear();
        self.inner.decorated.set(0);
    }

    /// Adds the check box to a freshly built row (rows of launcher-managed files get a gap instead).
    /// Adds the check box to a freshly built row (rows of launcher-managed files get a gap instead).
    pub fn decorate(&self, ui: &mut Ui, row: NodeId, file: &Path, selectable: bool, open: Option<Rc<dyn Fn(&mut Ui)>>) {
        let key = key_of(file);
        if !selectable {
            if let Some(open) = open {
                super::project_detail::opens_page(ui, row, open);
            }
            let gap = ui.region();
            ui.set_min_width(gap, 22.0);
            ui.insert(row, 0, gap);
            return;
        }
        let check = ui.check_box("");
        self.inner.rows.borrow_mut().push((key.clone(), row, check));
        ui.add_class(check, "select-check");
        ui.set_selected(check, self.inner.selected.borrow().contains(&key));
        let (s, k) = (self.clone(), key.clone());
        ui.on_action(check, move |ui, _| {
            let on = ui.is_selected(check);
            s.toggle(ui, &k, on, false);
        });
        ui.insert(row, 0, check);
        ui.set_cursor(row, Cursor::Hand);
        let (s, k) = (self.clone(), key.clone());
        ui.on_mouse_clicked(row, move |ui, e| {
            if is_control(ui, e.target, row) {
                return;
            }
            // a click opens the page; while something is ticked (or with shift) it ticks this one
            match &open {
                Some(open) if s.inner.selected.borrow().is_empty() && !e.mods.shift => open(ui),
                _ => {
                    let on = !s.inner.selected.borrow().contains(&k);
                    s.toggle(ui, &k, on, e.mods.shift);
                }
            }
        });
        style_row(ui, row, self.inner.selected.borrow().contains(&key));
        if self.inner.just_entered.get() && self.inner.decorated.get() < 30 && !crate::app::app().tour {
            // the boxes pop in one after another when selection mode turns on
            ui.set_scale(check, 0.0);
            let pop = ui.scale_transition(220.0, check, (Some(0.0), Some(0.0)), (Some(1.0), Some(1.0)));
            ui.set_interpolator(pop, velo_ui::ui_motion::back_out());
            ui.set_delay(pop, self.inner.decorated.get() as f64 * 14.0);
            ui.play(pop);
        }
        self.inner.decorated.set(self.inner.decorated.get() + 1);
    }

    /// A card: its check box sits at the end of its foot and only shows on hover or when ticked. A click opens the
    /// card's page; while something is selected it ticks the card instead.
    pub fn decorate_card(&self, ui: &mut Ui, card: NodeId, foot: NodeId, file: &Path, selectable: bool, open: Option<Rc<dyn Fn(&mut Ui)>>) {
        let key = key_of(file);
        let mut check = None;
        if selectable {
            let box_ = ui.check_box("");
            ui.add_class(box_, "select-check");
            ui.set_selected(box_, self.inner.selected.borrow().contains(&key));
            let (s, k) = (self.clone(), key.clone());
            ui.on_action(box_, move |ui, _| {
                let on = ui.is_selected(box_);
                s.toggle(ui, &k, on, false);
            });
            ui.add(foot, box_);
            self.inner.rows.borrow_mut().push((key.clone(), card, box_));
            style_row(ui, card, self.inner.selected.borrow().contains(&key));
            check = Some(box_);
        }
        if check.is_none() && open.is_none() {
            return;
        }
        ui.set_cursor(card, Cursor::Hand);
        let (s, k) = (self.clone(), key);
        ui.on_mouse_clicked(card, move |ui, e| {
            if is_control(ui, e.target, card) {
                return;
            }
            let picking = !s.inner.selected.borrow().is_empty() || e.mods.shift;
            match &open {
                Some(open) if !picking => open(ui),
                _ if check.is_some() => {
                    let on = !s.inner.selected.borrow().contains(&k);
                    s.toggle(ui, &k, on, e.mods.shift);
                }
                _ => {}
            }
        });
    }

    /// Called after the rows were added.
    pub fn end_rows(&self, ui: &mut Ui) {
        self.inner.just_entered.set(false);
        let keys: Vec<String> = self.inner.rows.borrow().iter().map(|(k, ..)| k.clone()).collect();
        self.inner.selected.borrow_mut().retain(|k| keys.contains(k));
        self.update_bar(ui);
    }

    fn toggle(&self, ui: &mut Ui, key: &str, on: bool, range: bool) {
        let last = self.inner.last_clicked.borrow().clone();
        let keys: Vec<String> = self.inner.rows.borrow().iter().map(|(k, ..)| k.clone()).collect();
        match last.filter(|l| range && keys.contains(l)) {
            Some(last) => {
                let (a, b) = (keys.iter().position(|k| *k == last).unwrap_or(0), keys.iter().position(|k| k == key).unwrap_or(0));
                let mut selected = self.inner.selected.borrow_mut();
                for k in &keys[a.min(b)..=a.max(b)] {
                    if !selected.contains(k) {
                        selected.push(k.clone());
                    }
                }
            }
            None => {
                let mut selected = self.inner.selected.borrow_mut();
                if on {
                    if !selected.iter().any(|k| k == key) {
                        selected.push(key.to_string());
                    }
                } else {
                    selected.retain(|k| k != key);
                }
            }
        }
        *self.inner.last_clicked.borrow_mut() = Some(key.to_string());
        self.sync_rows(ui);
    }

    fn sync_rows(&self, ui: &mut Ui) {
        let rows = self.inner.rows.borrow().clone();
        for (key, row, check) in rows {
            let on = self.inner.selected.borrow().contains(&key);
            if ui.exists(check) {
                ui.set_selected(check, on);
            }
            style_row(ui, row, on);
        }
        self.update_bar(ui);
    }

    fn singular(&self) -> &str {
        self.inner.noun.strip_suffix('s').unwrap_or(self.inner.noun)
    }

    fn update_bar(&self, ui: &mut Ui) {
        let i = &self.inner;
        let n = i.selected.borrow().len();
        let text = if n == 0 { format!("Pick {}", i.noun) } else { format!("{n} selected") };
        if ui.get_text(i.count) != text {
            ui.set_text(i.count, &text);
        }
        let all = n > 0 && n == i.rows.borrow().len();
        ui.set_text(i.toggle_all, if all { "Select none" } else { "Select all" });
        if (n > 0) != i.bar_shown.get() {
            i.bar_shown.set(n > 0);
            self.show_bar(ui, n > 0);
        }
        for b in [i.enable, i.disable, i.delete] {
            ui.set_disable(b, n == 0);
        }
    }

    fn show_bar(&self, ui: &mut Ui, show: bool) {
        let bar = self.inner.bar;
        if show {
            ui.set_shown(bar, true);
            ui.set_opacity(bar, 0.0);
            ui.set_translate_y(bar, 60.0);
        }
        let fade = ui.fade(if show { 220.0 } else { 160.0 }, bar, None, Some(if show { 1.0 } else { 0.0 }));
        let slide = ui.translate(if show { 320.0 } else { 180.0 }, bar, (None, None), (None, Some(if show { 0.0 } else { 60.0 })));
        ui.set_interpolator(slide, if show { Interpolator::Spline(0.16, 1.0, 0.3, 1.0) } else { Interpolator::EaseIn });
        let both = ui.parallel(vec![fade, slide]);
        if !show {
            let s = self.clone();
            ui.set_on_finished(both, move |ui| {
                if !s.inner.bar_shown.get() {
                    ui.set_shown(s.inner.bar, false);
                }
            });
        }
        ui.play(both);
    }

    /// The file on disk for a key, enabled or disabled; None if it is gone.
    fn file_for(&self, key: &str) -> Option<PathBuf> {
        let on = self.inner.folder.join(key);
        if on.exists() {
            return Some(on);
        }
        let off = self.inner.folder.join(format!("{key}{DISABLED}"));
        off.exists().then_some(off)
    }

    fn set_enabled(&self, ui: &mut Ui, on: bool) {
        let mut changed = 0;
        let keys = self.inner.selected.borrow().clone();
        for key in &keys {
            let Some(file) = self.file_for(key) else { continue };
            let target = self.inner.folder.join(if on { key.clone() } else { format!("{key}{DISABLED}") });
            if file != target && std::fs::rename(&file, &target).is_ok() {
                changed += 1;
            }
        }
        // rows dim / light up together before the list is rebuilt
        let rows = self.inner.rows.borrow().clone();
        for (key, row, _) in rows {
            if keys.contains(&key) {
                let fade = ui.fade(180.0, row, None, Some(if on { 1.0 } else { 0.5 }));
                ui.play(fade);
            }
        }
        let what = if changed == 1 { self.singular().to_string() } else { self.inner.noun.to_string() };
        toasts::show(ui, self.inner.bar, "check", "#3DDC97", &format!("{} {changed} {what}", if on { "Enabled" } else { "Disabled" }));
        let s = self.clone();
        crate::widgets::later(ui, 200.0, move |ui| s.refresh(ui));
    }

    fn delete_selected(&self, ui: &mut Ui) {
        let keys = self.inner.selected.borrow().clone();
        let n = keys.len();
        if n == 0 {
            return;
        }
        let what = if n == 1 { self.singular().to_string() } else { self.inner.noun.to_string() };
        let s = self.clone();
        kit::confirm(
            ui,
            &format!("Delete {n} {what}?"),
            "They're moved to this profile's backups folder, so you can bring them back if you need them.",
            move |ui| {
                let env = crate::app::app().env.clone();
                let id = data::id_of(&s.inner.instance).to_string();
                let backups = env.instance_dir(&id).join("backups").join(s.inner.folder.file_name().unwrap_or_default());
                let mut deleted = 0;
                for key in &keys {
                    let Some(file) = s.file_for(key) else { continue };
                    if std::fs::create_dir_all(&backups).is_ok() && std::fs::rename(&file, backups.join(file.file_name().unwrap_or_default())).is_ok() {
                        let _ = installed_assets::forget(&env, &id, s.inner.kind, key);
                        deleted += 1;
                    }
                }
                s.inner.selected.borrow_mut().clear();
                let what = if deleted == 1 { s.singular().to_string() } else { s.inner.noun.to_string() };
                toasts::show(ui, s.inner.bar, "check", "#3DDC97", &format!("Deleted {deleted} {what} - kept in backups"));
                s.refresh(ui);
            },
        );
    }
}

fn style_row(ui: &mut Ui, row: NodeId, on: bool) {
    ui.toggle_class(row, "mod-row-selected", on);
}

fn is_control(ui: &Ui, target: NodeId, row: NodeId) -> bool {
    let mut n = Some(target);
    while let Some(node) = n.filter(|n| *n != row) {
        if matches!(ui.type_name(node), "Button" | "CheckBox" | "ToggleButton" | "ComboBox" | "MenuButton" | "RadioButton") {
            return true;
        }
        n = ui.parent(node);
    }
    false
}
