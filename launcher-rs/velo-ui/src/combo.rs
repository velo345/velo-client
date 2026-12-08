//! ComboBox, MenuButton, ListView (virtualised), TabPane and TitledPane, with the skins' internal structure.

use std::rc::Rc;

use crate::anim::{Interpolator, KeyFrame, KeyValue, Target};
use crate::event::{Event, EventType, KeyCode, MouseButton};
use crate::geom::*;
use crate::layout::Dim;
use crate::node::*;
use crate::popup::{MenuItem, PopupOptions};
use crate::text;
use crate::ui::Ui;

const DEFAULT_CELL: f64 = 24.0;

/// A `Tab` of a TabPane.
#[derive(Clone)]
pub struct Tab {
    pub text: Rc<str>,
    pub content: Option<NodeId>,
    pub closable: bool,
    pub disabled: bool,
}

impl Tab {
    pub fn new(text: &str, content: Option<NodeId>) -> Tab {
        Tab { text: text.into(), content, closable: false, disabled: false }
    }
}

/// The little arrows of the skins: never stretched.
fn arrow_node(ui: &mut Ui) -> NodeId {
    let arrow = ui.region();
    internal(ui, arrow, &["arrow"]);
    ui.set_max_size(arrow, USE_PREF_SIZE, USE_PREF_SIZE);
    ui.set_mouse_transparent(arrow, true);
    arrow
}

fn internal(ui: &mut Ui, id: NodeId, classes: &[&str]) -> NodeId {
    ui.set_classes(id, classes);
    ui.n_mut(id).internal = true;
    id
}

impl Ui {
    // ---- ComboBox ----

    /// `new ComboBox<>()`: items are their display strings (keep your values beside them by index).
    pub fn combo_box(&mut self, items: &[&str]) -> NodeId {
        let cell = self.label("");
        internal(self, cell, &["list-cell", "indexed-cell", "cell"]);
        let arrow = arrow_node(self);
        let button = self.stack(&[arrow]);
        internal(self, button, &["arrow-button"]);
        let data = ComboData {
            items: items.iter().map(|s| Rc::from(*s)).collect(),
            selected: None,
            prompt: "".into(),
            button_cell: cell,
            arrow_button: button,
            popup: None,
            visible_row_count: 10,
            cell_factory: None,
            editor: None,
            typed: None,
        };
        let id = self.alloc(Kind::Combo(Box::new(data)), "ComboBox");
        self.n_mut(id).classes = vec!["combo-box-base".into(), "combo-box".into()];
        self.n_mut(id).focus_traversable = true;
        self.add(id, cell);
        self.add(id, button);
        // a hidden cell styled like the popup's, to measure the items
        let probe = self.label("");
        internal(self, probe, &["list-cell", "indexed-cell", "cell"]);
        let sheet = self.vbox(0.0, &[probe]);
        internal(self, sheet, &["sheet"]);
        let clipped = self.vbox(0.0, &[sheet]);
        internal(self, clipped, &["clipped-container"]);
        let flow = self.vbox(0.0, &[clipped]);
        internal(self, flow, &["virtual-flow"]);
        let list = self.vbox(0.0, &[flow]);
        internal(self, list, &["list-view"]);
        self.add(id, list);
        self.n_mut(list).managed = false;
        self.n_mut(list).visible = false;
        self.update_combo_cell(id);
        id
    }

    fn combo(&self, id: NodeId) -> Option<&ComboData> {
        match &self.get(id)?.kind {
            Kind::Combo(c) => Some(c),
            _ => None,
        }
    }

    fn combo_mut(&mut self, id: NodeId) -> Option<&mut ComboData> {
        match &mut self.get_mut(id)?.kind {
            Kind::Combo(c) => Some(c),
            _ => None,
        }
    }

    /// `getItems().setAll(...)`
    pub fn set_items(&mut self, id: NodeId, items: &[&str]) {
        let Some(c) = self.combo_mut(id) else { return };
        let keep = c.selected.and_then(|i| c.items.get(i).cloned());
        c.items = items.iter().map(|s| Rc::from(*s)).collect();
        c.selected = keep.and_then(|k| c.items.iter().position(|i| *i == k));
        self.update_combo_cell(id);
        self.request_layout(id);
    }

    pub fn items(&self, id: NodeId) -> Vec<Rc<str>> {
        self.combo(id).map(|c| c.items.clone()).unwrap_or_default()
    }

    pub fn selected_index(&self, id: NodeId) -> Option<usize> {
        match self.get(id).map(|n| &n.kind) {
            Some(Kind::Combo(c)) => c.selected,
            Some(Kind::Tabs(t)) => Some(t.selected),
            Some(Kind::List(l)) => l.selected,
            _ => None,
        }
    }

    /// `getValue()`
    pub fn combo_value(&self, id: NodeId) -> Option<Rc<str>> {
        let c = self.combo(id)?;
        match c.selected {
            Some(i) => c.items.get(i).cloned(),
            // typed into an editable box
            None => c.typed.clone().filter(|_| c.editor.is_some()),
        }
    }

    /// `getSelectionModel().select(index)`; fires the action like JavaFX does when the value changes.
    pub fn select_index(&mut self, id: NodeId, index: Option<usize>) {
        match self.get(id).map(|n| &n.kind) {
            Some(Kind::Tabs(_)) => return self.select_tab(id, index.unwrap_or(0)),
            Some(Kind::List(_)) => return self.select_row(id, index),
            _ => {}
        }
        let Some(c) = self.combo_mut(id) else { return };
        if c.selected == index {
            return;
        }
        c.selected = index;
        c.typed = None;
        let (editor, value) = (c.editor, index.and_then(|i| c.items.get(i).cloned()));
        if let Some(editor) = editor {
            self.set_text(editor, value.as_deref().unwrap_or(""));
        }
        self.update_combo_cell(id);
        self.request_layout(id);
        self.notify(id, Prop::Value);
        self.fire(id);
    }

    /// `setValue(item)`
    pub fn set_combo_value(&mut self, id: NodeId, value: &str) {
        let at = self.combo(id).and_then(|c| c.items.iter().position(|i| &**i == value));
        let editor = self.combo(id).and_then(|c| c.editor);
        self.select_index(id, at);
        if let (None, Some(editor)) = (at, editor) {
            if let Some(c) = self.combo_mut(id) {
                c.typed = Some(value.into());
            }
            self.set_text(editor, value);
            self.notify(id, Prop::Value);
        }
    }

    pub fn set_combo_prompt(&mut self, id: NodeId, prompt: &str) {
        if let Some(c) = self.combo_mut(id) {
            c.prompt = prompt.into();
        }
        self.update_combo_cell(id);
    }

    pub fn set_visible_row_count(&mut self, id: NodeId, n: usize) {
        if let Some(c) = self.combo_mut(id) {
            c.visible_row_count = n;
        }
    }

    pub fn set_cell_factory(&mut self, id: NodeId, f: impl Fn(&mut Ui, usize, &str) -> NodeId + 'static) {
        if let Some(c) = self.combo_mut(id) {
            c.cell_factory = Some(Rc::new(f));
        }
        self.update_combo_cell(id);
    }

    fn update_combo_cell(&mut self, id: NodeId) {
        let Some(c) = self.combo(id).cloned() else { return };
        let value = c.selected.and_then(|i| c.items.get(i).cloned());
        let text = value.clone().unwrap_or(c.prompt.clone());
        let old = self.graphic(c.button_cell);
        match (&c.cell_factory, c.selected, value) {
            (Some(f), Some(i), Some(v)) => {
                let g = f(self, i, &v);
                self.set_text(c.button_cell, "");
                self.set_graphic(c.button_cell, Some(g));
            }
            _ => {
                self.set_graphic(c.button_cell, None);
                self.set_text(c.button_cell, &text);
            }
        }
        if let Some(o) = old {
            self.dispose(o);
        }
        self.set_pseudo_bit(c.button_cell, pseudo::FILLED, c.selected.is_some());
        self.set_pseudo_bit(c.button_cell, pseudo::EMPTY, c.selected.is_none());
    }

    fn probe_cell(&self, id: NodeId) -> Option<NodeId> {
        let mut at = *self.n(id).children.get(2)?;
        // list-view > virtual-flow > clipped-container > sheet > cell, styled like Java's unshown dropdown list
        for _ in 0..4 {
            at = *self.n(at).children.first()?;
        }
        Some(at)
    }

    /// Widest item as a popup cell would draw it.
    fn max_item_width(&mut self, id: NodeId) -> f64 {
        let Some(c) = self.combo(id).cloned() else { return 0.0 };
        let Some(probe) = self.probe_cell(id) else { return 0.0 };
        self.apply_css(probe);
        let font = self.n(probe).style.font.clone();
        let pad = self.snapped_insets(probe);
        let widest = c.items.iter().map(|i| text::width(&font, i)).fold(0.0, f64::max);
        // VirtualFlow.getMaxCellWidth, plus the dropdown list's 1 px insets
        (widest + pad.horizontal()).ceil() + 2.0
    }

    fn combo_arrow_width(&mut self, id: NodeId) -> (f64, f64, f64) {
        let c = self.combo(id).unwrap().clone();
        let arrow = self.n(c.arrow_button).children[0];
        let aw = { let v = self.pref_width(arrow, -1.0); self.snap_size(arrow, v) };
        let i = self.snapped_insets(c.arrow_button);
        let ah = self.pref_height(arrow, -1.0);
        (aw, i.left + aw + i.right, i.top + ah + i.bottom)
    }

    pub(crate) fn compute_combo(&mut self, id: NodeId, which: usize, dim: Dim, arg: f64) -> f64 {
        let c = self.combo(id).unwrap().clone();
        let i = self.snapped_insets(id);
        match dim {
            Dim::Width => {
                if which == 0 {
                    return 50.0;
                }
                let (_, button, _) = self.combo_arrow_width(id);
                let own = i.left + self.pref_width(c.editor.unwrap_or(c.button_cell), arg) + button + i.right;
                let list = self.max_item_width(id) + 30.0;
                own.max(list)
            }
            Dim::Height => i.top + self.pref_height(c.editor.unwrap_or(c.button_cell), -1.0) + i.bottom,
        }
    }

    pub(crate) fn layout_combo(&mut self, id: NodeId) {
        let c = self.combo(id).unwrap().clone();
        let i = self.snapped_insets(id);
        let (x, y) = (i.left, i.top);
        let (w, h) = (self.n(id).width - i.horizontal(), self.n(id).height - i.vertical());
        let (_, button, _) = self.combo_arrow_width(id);
        self.resize_relocate(c.editor.unwrap_or(c.button_cell), x, y, w - button, h);
        self.resize(c.arrow_button, button, h);
        self.position_in_area(id, c.arrow_button, Bounds::new(x + w - button, y, button, h), Insets::EMPTY, HPos::Center, VPos::Center);
    }

    /// `show()` / `hide()`
    pub fn set_showing(&mut self, id: NodeId, show: bool) {
        match self.get(id).map(|n| &n.kind) {
            Some(Kind::Menu(_)) => return self.set_menu_showing(id, show),
            Some(Kind::Combo(_)) => {}
            _ => return,
        }
        let open = self.combo(id).and_then(|c| c.popup).filter(|p| self.popup_showing(*p));
        if !show {
            if let Some(p) = open {
                self.hide_popup(p);
            }
            return;
        }
        if open.is_some() {
            return;
        }
        let Some(win) = self.window_of(id) else { return };
        let c = self.combo(id).unwrap().clone();
        let width = self.n(id).width;
        let factory = c.cell_factory.clone();
        let list = self.list_view(c.items.clone(), move |ui, index, item| {
            let cell = ui.label(item);
            if let Some(f) = &factory {
                let graphic = f(ui, index, item);
                ui.set_text(cell, "");
                ui.set_graphic(cell, Some(graphic));
            }
            cell
        });
        self.set_focus_traversable(list, false);
        if let Some(l) = self.list_mut(list) {
            l.selected = c.selected;
            l.on_pick = Some(Rc::new(move |ui: &mut Ui, index: usize| {
                ui.set_showing(id, false);
                ui.select_index(id, Some(index));
            }));
        }
        let root = self.vbox(0.0, &[list]);
        self.set_classes(root, &["combo-box-popup"]);
        self.n_mut(root).style_parent = Some(id);
        let b = self.bounds_in_scene(id);
        let popup = self.show_popup(win, root, b.x, b.y + b.h, PopupOptions { auto_hide: true, hide_on_escape: true, keep_inside: true, ..Default::default() });
        self.apply_css(root);
        // height: at most `visibleRowCount` rows, width: the combo's or the widest cell
        let probe = self.probe_cell(id);
        let cell_h = probe.map_or(DEFAULT_CELL, |p| {
            self.apply_css(p);
            self.pref_height(p, -1.0).max(1.0)
        });
        self.set_fixed_cell_size(list, cell_h);
        let shown = c.items.len().min(c.visible_row_count).max(1) as f64;
        let pad = self.snapped_insets(list);
        let height = shown * cell_h + pad.vertical();
        self.set_pref_height(list, height);
        self.set_max_height(list, height);
        let w = (self.max_item_width(id) + 30.0).max(width);
        self.set_pref_width(list, w);
        // above the box when there is no room below
        let (_, wh) = self.window_size(win);
        if b.y + b.h + height > wh && b.y - height >= 0.0 {
            self.set_popup_position(popup, b.x, b.y - height);
        }
        if let Some(c) = self.combo_mut(id) {
            c.popup = Some(popup);
        }
        self.set_pseudo_bit(id, pseudo::SHOWING, true);
        self.notify(id, Prop::Showing);
        self.set_on_popup_hidden(popup, move |ui| {
            ui.set_pseudo_bit(id, pseudo::SHOWING, false);
            ui.popup_closed_at.insert(id, std::time::Instant::now());
            ui.notify(id, Prop::Showing);
            ui.run_later(move |ui| ui.dispose(root));
        });
    }

    pub fn is_showing(&self, id: NodeId) -> bool {
        self.has_pseudo_bit(id, pseudo::SHOWING)
    }

    /// The press that auto-hid the popup lands on its owner too: that click means "close".
    fn just_closed(&self, id: NodeId) -> bool {
        self.popup_closed_at.get(&id).is_some_and(|t| t.elapsed().as_millis() < 300)
    }

    pub(crate) fn combo_behave(&mut self, id: NodeId, e: &Event) {
        let Some(c) = self.combo(id).cloned() else { return };
        match e.ty {
            // in the text field of an editable box a press places the caret
            EventType::MousePressed if e.button == MouseButton::Primary && !c.editor.is_some_and(|ed| ed == e.target || self.is_ancestor(ed, e.target)) => {
                self.request_focus(id);
                if self.just_closed(id) {
                    self.popup_closed_at.remove(&id);
                } else {
                    let show = !self.is_showing(id);
                    self.set_showing(id, show);
                }
                e.consume();
            }
            EventType::KeyPressed => match e.key {
                KeyCode::Down => {
                    let next = c.selected.map_or(0, |i| i + 1);
                    if next < c.items.len() {
                        self.select_index(id, Some(next));
                    }
                    e.consume();
                }
                KeyCode::Up => {
                    if let Some(i) = c.selected.filter(|i| *i > 0) {
                        self.select_index(id, Some(i - 1));
                    }
                    e.consume();
                }
                KeyCode::Space | KeyCode::Enter => {
                    let show = !self.is_showing(id);
                    self.set_showing(id, show);
                    e.consume();
                }
                _ => {}
            },
            _ => {}
        }
    }

    // ---- MenuButton ----

    /// `new MenuButton(text)` with its items.
    pub fn menu_button(&mut self, text: &str, items: Vec<MenuItem>) -> NodeId {
        let label = self.label(text);
        internal(self, label, &["label"]);
        self.n_mut(label).mouse_transparent = true;
        let arrow = arrow_node(self);
        let button = self.stack(&[arrow]);
        internal(self, button, &["arrow-button"]);
        self.n_mut(button).mouse_transparent = true;
        let data = MenuData { items: Rc::new(items), label, arrow_button: button, popup: None };
        let id = self.alloc(Kind::Menu(Box::new(data)), "MenuButton");
        self.n_mut(id).classes = vec!["menu-button".into()];
        self.set_pseudo_bit(id, pseudo::OPENVERTICALLY, true);
        self.n_mut(id).focus_traversable = true;
        self.add(id, label);
        self.add(id, button);
        id
    }

    fn menu(&self, id: NodeId) -> Option<&MenuData> {
        match &self.get(id)?.kind {
            Kind::Menu(m) => Some(m),
            _ => None,
        }
    }

    /// The label inside a MenuButton (for text, graphic and tooltip changes).
    pub fn menu_label(&self, id: NodeId) -> Option<NodeId> {
        self.menu(id).map(|m| m.label)
    }

    pub fn set_menu_items(&mut self, id: NodeId, items: Vec<MenuItem>) {
        if let Some(Kind::Menu(m)) = self.get_mut(id).map(|n| &mut n.kind) {
            m.items = Rc::new(items);
        }
    }

    pub(crate) fn compute_menu(&mut self, id: NodeId, which: usize, dim: Dim, arg: f64) -> f64 {
        let m = self.menu(id).unwrap().clone();
        let i = self.snapped_insets(id);
        match dim {
            Dim::Width => {
                let lw = if which == 0 { self.min_width(m.label, -1.0) } else { self.pref_width(m.label, -1.0) };
                i.left + lw + { let v = self.pref_width(m.arrow_button, -1.0); self.snap_size(id, v) } + i.right
            }
            Dim::Height => i.top + self.pref_height(m.label, arg).max(self.pref_height(m.arrow_button, -1.0)) + i.bottom,
        }
    }

    pub(crate) fn layout_menu(&mut self, id: NodeId) {
        let m = self.menu(id).unwrap().clone();
        let i = self.snapped_insets(id);
        let (w, h) = (self.n(id).width - i.horizontal(), self.n(id).height - i.vertical());
        let aw = { let v = self.pref_width(m.arrow_button, -1.0); self.snap_size(id, v) };
        self.resize_relocate(m.label, i.left, i.top, w - aw, h);
        self.resize_relocate(m.arrow_button, i.left + w - aw, i.top, aw, h);
    }

    fn set_menu_showing(&mut self, id: NodeId, show: bool) {
        let Some(m) = self.menu(id).cloned() else { return };
        let open = m.popup.filter(|p| self.popup_showing(*p));
        if !show {
            if let Some(p) = open {
                self.hide_popup(p);
            }
            return;
        }
        if open.is_some() {
            return;
        }
        let Some(win) = self.window_of(id) else { return };
        let b = self.bounds_in_scene(id);
        let popup = self.show_context_menu(win, &m.items, b.x, b.y + b.h);
        if let Some(root) = self.popup_root(popup) {
            self.n_mut(root).style_parent = Some(id);
            self.mark_style(root);
        }
        if let Some(Kind::Menu(m)) = self.get_mut(id).map(|n| &mut n.kind) {
            m.popup = Some(popup);
        }
        self.set_pseudo_bit(id, pseudo::SHOWING, true);
        self.set_on_popup_hidden(popup, move |ui| {
            ui.set_pseudo_bit(id, pseudo::SHOWING, false);
            ui.popup_closed_at.insert(id, std::time::Instant::now());
        });
    }

    pub(crate) fn menu_behave(&mut self, id: NodeId, e: &Event) {
        let open = match e.ty {
            EventType::MousePressed => e.button == MouseButton::Primary,
            EventType::KeyPressed => matches!(e.key, KeyCode::Space | KeyCode::Enter | KeyCode::Down),
            _ => false,
        };
        if !open {
            return;
        }
        if self.just_closed(id) {
            self.popup_closed_at.remove(&id);
        } else {
            let show = !self.is_showing(id);
            self.set_menu_showing(id, show);
        }
        e.consume();
    }

    // ---- ListView ----

    /// `new ListView<>(items)` with a cell factory: `factory(ui, index, key)` builds a row's content when it comes into
    /// view; `keys` name the rows.
    pub fn list_view(&mut self, keys: Vec<Rc<str>>, factory: impl Fn(&mut Ui, usize, &str) -> NodeId + 'static) -> NodeId {
        let sheet = self.pane(&[]);
        internal(self, sheet, &["sheet"]);
        let clipped = self.pane(&[sheet]);
        internal(self, clipped, &["clipped-container"]);
        let vbar = self.scroll_bar(Orientation::Vertical);
        self.n_mut(vbar).internal = true;
        self.n_mut(vbar).visible = false;
        let data = ListData {
            count: keys.len(),
            factory: Rc::new(factory),
            keys: Rc::new(keys),
            fixed_cell_size: 0.0,
            scroll: 0.0,
            vbar,
            sheet,
            cells: Vec::new(),
            selected: None,
            heights: Vec::new(),
            on_pick: None,
        };
        let id = self.alloc(Kind::List(Box::new(data)), "ListView");
        self.n_mut(id).classes = vec!["list-view".into()];
        self.n_mut(id).focus_traversable = true;
        let flow = self.pane(&[clipped, vbar]);
        internal(self, flow, &["virtual-flow"]);
        self.add(id, flow);
        id
    }

    fn list(&self, id: NodeId) -> Option<&ListData> {
        match &self.get(id)?.kind {
            Kind::List(l) => Some(l),
            _ => None,
        }
    }

    fn list_mut(&mut self, id: NodeId) -> Option<&mut ListData> {
        match &mut self.get_mut(id)?.kind {
            Kind::List(l) => Some(l),
            _ => None,
        }
    }

    pub fn set_list_keys(&mut self, id: NodeId, keys: Vec<Rc<str>>) {
        let Some(l) = self.list_mut(id) else { return };
        l.count = keys.len();
        l.keys = Rc::new(keys);
        l.heights.clear();
        let cells = std::mem::take(&mut l.cells);
        for (_, c) in cells {
            self.dispose(c);
        }
        self.request_layout(id);
    }

    pub fn set_fixed_cell_size(&mut self, id: NodeId, h: f64) {
        if let Some(l) = self.list_mut(id) {
            l.fixed_cell_size = h;
        }
        self.request_layout(id);
    }

    /// `scrollTo(index)`
    pub fn scroll_to(&mut self, id: NodeId, index: usize) {
        let Some(l) = self.list(id) else { return };
        let h = if l.fixed_cell_size > 0.0 { l.fixed_cell_size } else { DEFAULT_CELL };
        let at: f64 = (0..index.min(l.count)).map(|i| l.heights.get(i).copied().filter(|v| *v > 0.0).unwrap_or(h)).sum();
        self.list_mut(id).unwrap().scroll = at;
        self.request_layout(id);
    }

    fn select_row(&mut self, id: NodeId, index: Option<usize>) {
        let Some(l) = self.list_mut(id) else { return };
        if l.selected == index {
            return;
        }
        l.selected = index;
        let cells = l.cells.clone();
        for (i, c) in cells {
            self.set_pseudo_bit(c, pseudo::SELECTED, Some(i) == index);
        }
        self.notify(id, Prop::Value);
    }

    pub(crate) fn compute_list(&mut self, _id: NodeId, which: usize, dim: Dim, _arg: f64) -> f64 {
        match (which, dim) {
            (0, _) => 0.0,
            (_, Dim::Width) => 248.0,
            _ => 400.0,
        }
    }

    pub(crate) fn layout_list(&mut self, id: NodeId) {
        let l = self.list(id).unwrap().clone();
        let i = self.snapped_insets(id);
        let (w, h) = ((self.n(id).width - i.horizontal()).max(0.0), (self.n(id).height - i.vertical()).max(0.0));
        let estimate = if l.fixed_cell_size > 0.0 { l.fixed_cell_size } else { DEFAULT_CELL };
        let mut heights = l.heights.clone();
        heights.resize(l.count, 0.0);
        let total = |hs: &[f64]| -> f64 { hs.iter().map(|v| if *v > 0.0 { *v } else { estimate }).sum() };
        let bar_w = { let v = self.pref_width(l.vbar, -1.0); self.snap_size(id, v) };
        let needs_bar = total(&heights) > h;
        let width = if needs_bar { w - bar_w } else { w };
        let max_scroll = (total(&heights) - h).max(0.0);
        let scroll = l.scroll.clamp(0.0, max_scroll);
        // rows in view
        let mut y = 0.0;
        let mut first = 0;
        while first < l.count {
            let rh = if heights[first] > 0.0 { heights[first] } else { estimate };
            if y + rh > scroll {
                break;
            }
            y += rh;
            first += 1;
        }
        let mut kept: Vec<(usize, NodeId)> = Vec::new();
        let mut old = l.cells.clone();
        let mut top = y - scroll;
        let mut index = first;
        while index < l.count && top < h {
            let cell = match old.iter().position(|c| c.0 == index) {
                Some(p) => old.remove(p).1,
                None => {
                    let content = (l.factory)(self, index, &l.keys[index]);
                    // a ListCell is a Labeled: a label from the factory is the cell itself, anything else its graphic
                    let cell = if matches!(self.n(content).kind, Kind::Labeled(_)) {
                        content
                    } else {
                        let cell = self.label("");
                        self.set_graphic(cell, Some(content));
                        cell
                    };
                    for class in ["cell", "indexed-cell", "list-cell"] {
                        if !self.has_class(cell, class) {
                            self.add_class(cell, class);
                        }
                    }
                    self.set_max_width(cell, MAX);
                    self.add(l.sheet, cell);
                    // the list places its rows itself: the sheet must not shrink them to their text afterwards
                    self.n_mut(cell).managed = false;
                    self.set_pseudo_bit(cell, pseudo::FILLED, true);
                    self.set_pseudo_bit(cell, if index % 2 == 0 { pseudo::EVEN } else { pseudo::ODD }, true);
                    self.set_pseudo_bit(cell, pseudo::SELECTED, l.selected == Some(index));
                    self.on_mouse_pressed(cell, move |ui, _| ui.select_row(id, Some(index)));
                    self.on_mouse_released(cell, move |ui, e| {
                        let pick = ui.list(id).and_then(|l| l.on_pick.clone());
                        if let (Some(pick), true) = (pick, e.button == MouseButton::Primary) {
                            pick(ui, index);
                        }
                    });
                    cell
                }
            };
            self.apply_css(cell);
            let rh = if l.fixed_cell_size > 0.0 { l.fixed_cell_size } else { { let v = self.pref_height(cell, width); self.snap_size(cell, v) } };
            heights[index] = rh;
            self.resize_relocate(cell, 0.0, self.snap_pos(id, top), width, rh);
            self.layout_tree(cell);
            kept.push((index, cell));
            top += rh;
            index += 1;
        }
        for (_, c) in old {
            self.dispose(c);
        }
        let flow = self.n(id).children[0];
        let clipped = self.n(flow).children[0];
        self.resize_relocate(flow, i.left, i.top, w, h);
        self.resize_relocate(clipped, 0.0, 0.0, width, h);
        self.resize_relocate(l.sheet, 0.0, 0.0, width, h);
        if self.n(l.sheet).clip.is_none() {
            let clip = self.rectangle(width, h);
            self.set_clip(l.sheet, Some(clip));
        }
        if let Some(clip) = self.n(l.sheet).clip {
            self.set_shape_size(clip, width, h);
        }
        let show = total(&heights) > h;
        self.n_mut(l.vbar).visible = show;
        if show {
            self.resize_relocate(l.vbar, w - bar_w, 0.0, bar_w, h);
            let max = (total(&heights) - h).max(1.0);
            self.set_scroll_bar_range(l.vbar, 0.0, max, h / total(&heights) * max);
            self.set_scroll_bar_value(l.vbar, scroll);
            self.layout_tree(l.vbar);
        }
        let d = self.list_mut(id).unwrap();
        d.cells = kept;
        d.heights = heights;
        d.scroll = scroll;
    }

    pub(crate) fn list_scrolled(&mut self, list: NodeId, value: f64) {
        self.stop_list_glide(list);
        self.set_list_scroll(list, value);
    }

    /// A ListView's scroll offset in pixels.
    pub(crate) fn list_scroll(&self, list: NodeId) -> f64 {
        self.list(list).map_or(0.0, |l| l.scroll)
    }

    pub(crate) fn set_list_scroll(&mut self, list: NodeId, value: f64) {
        if let Some(l) = self.list_mut(list) {
            if l.scroll != value {
                l.scroll = value;
                self.request_layout(list);
            }
        }
    }

    pub(crate) fn list_behave(&mut self, id: NodeId, e: &Event) {
        let Some(l) = self.list(id) else { return };
        let (scroll, selected, count) = (l.scroll, l.selected, l.count);
        match e.ty {
            EventType::Scroll => {
                let estimate = if l.fixed_cell_size > 0.0 { l.fixed_cell_size } else { DEFAULT_CELL };
                let total: f64 = (0..count).map(|i| l.heights.get(i).copied().filter(|v| *v > 0.0).unwrap_or(estimate)).sum();
                let max = (total - self.n(id).height + self.snapped_insets(id).vertical()).max(0.0);
                let glide = self.list_wheel_glides(e);
                let from = self.list_glide_target(id).filter(|_| glide).unwrap_or(scroll);
                let next = (from - e.delta_y * if e.precise { 1.0 } else { crate::scroll::NOTCH_SCALE }).clamp(0.0, max);
                if next != from {
                    if glide {
                        self.list_glide_to(id, next);
                    } else {
                        self.stop_list_glide(id);
                        self.set_list_scroll(id, next);
                    }
                    e.consume();
                }
            }
            EventType::KeyPressed => {
                let next = match e.key {
                    KeyCode::Down => selected.map_or(0, |i| (i + 1).min(count.saturating_sub(1))),
                    KeyCode::Up => selected.map_or(0, |i| i.saturating_sub(1)),
                    _ => return,
                };
                self.select_row(id, Some(next));
                e.consume();
            }
            _ => {}
        }
    }

    // ---- TabPane ----

    /// `new TabPane(tabs...)`
    pub fn tab_pane(&mut self, tabs: Vec<Tab>) -> NodeId {
        let background = self.region();
        internal(self, background, &["tab-header-background"]);
        let headers = self.hbox(0.0, &[]);
        internal(self, headers, &["headers-region"]);
        let header = self.stack(&[background, headers]);
        internal(self, header, &["tab-header-area"]);
        self.set_alignment(header, Pos::BottomLeft);
        let area = self.stack(&[]);
        internal(self, area, &["tab-content-area"]);
        let data = TabData { tabs: Vec::new(), selected: 0, header, headers, content_area: area, tab_nodes: Vec::new() };
        let id = self.alloc(Kind::Tabs(Box::new(data)), "TabPane");
        self.n_mut(id).classes = vec!["tab-pane".into()];
        self.n_mut(id).focus_traversable = true;
        self.add(id, area);
        self.add(id, header);
        self.set_tabs(id, tabs);
        id
    }

    fn tabs_data(&self, id: NodeId) -> Option<&TabData> {
        match &self.get(id)?.kind {
            Kind::Tabs(t) => Some(t),
            _ => None,
        }
    }

    fn tabs_data_mut(&mut self, id: NodeId) -> Option<&mut TabData> {
        match &mut self.get_mut(id)?.kind {
            Kind::Tabs(t) => Some(t),
            _ => None,
        }
    }

    pub fn set_tabs(&mut self, id: NodeId, tabs: Vec<Tab>) {
        let Some(d) = self.tabs_data(id).cloned() else { return };
        for n in &d.tab_nodes {
            self.dispose(*n);
        }
        let mut nodes = Vec::new();
        for (index, tab) in tabs.iter().enumerate() {
            let label = self.label(&tab.text);
            self.set_classes(label, &["tab-label", "label"]);
            let container = self.stack(&[label]);
            self.set_classes(container, &["tab-container"]);
            let indicator = self.region();
            self.set_classes(indicator, &["focus-indicator"]);
            self.n_mut(indicator).mouse_transparent = true;
            let node = self.stack(&[container, indicator]);
            self.set_classes(node, &["tab"]);
            self.set_disable(node, tab.disabled);
            self.on_mouse_pressed(node, move |ui, e| {
                if e.button == MouseButton::Primary {
                    ui.select_tab(id, index);
                }
            });
            self.add(d.headers, node);
            nodes.push(node);
        }
        if let Some(t) = self.tabs_data_mut(id) {
            t.tabs = tabs;
            t.tab_nodes = nodes;
            t.selected = t.selected.min(t.tabs.len().saturating_sub(1));
        }
        self.show_tab(id);
    }

    /// `tab.setContent(node)`
    pub fn set_tab_content(&mut self, id: NodeId, index: usize, content: NodeId) {
        if let Some(t) = self.tabs_data_mut(id) {
            if let Some(tab) = t.tabs.get_mut(index) {
                tab.content = Some(content);
            }
        }
        self.show_tab(id);
    }

    pub fn set_tab_text(&mut self, id: NodeId, index: usize, text: &str) {
        let Some(t) = self.tabs_data(id) else { return };
        let Some(&node) = t.tab_nodes.get(index) else { return };
        if let Some(label) = self.lookup(node, ".tab-label") {
            self.set_text(label, text);
        }
    }

    pub fn select_tab(&mut self, id: NodeId, index: usize) {
        let Some(t) = self.tabs_data_mut(id) else { return };
        if t.selected == index || index >= t.tabs.len() {
            return;
        }
        t.selected = index;
        self.show_tab(id);
        self.notify(id, Prop::Value);
    }

    fn show_tab(&mut self, id: NodeId) {
        let Some(t) = self.tabs_data(id).cloned() else { return };
        for (i, node) in t.tab_nodes.iter().enumerate() {
            self.set_pseudo_bit(*node, pseudo::SELECTED, i == t.selected);
        }
        let content = t.tabs.get(t.selected).and_then(|t| t.content);
        let current: Vec<NodeId> = self.children(t.content_area);
        if current.first().copied() != content {
            self.set_children(t.content_area, content.as_slice());
        }
        self.request_layout(id);
    }

    pub(crate) fn compute_tabs(&mut self, id: NodeId, which: usize, dim: Dim, arg: f64) -> f64 {
        let t = self.tabs_data(id).unwrap().clone();
        let i = self.snapped_insets(id);
        let contents: Vec<NodeId> = t.tabs.iter().filter_map(|t| t.content).collect();
        match dim {
            Dim::Width => {
                let mut max = self.pref_width(t.headers, -1.0);
                for c in contents {
                    max = max.max(self.pref_width(c, -1.0));
                }
                if which == 0 {
                    i.horizontal()
                } else {
                    i.left + self.snap_size(id, max) + i.right
                }
            }
            Dim::Height => {
                let header = { let v = self.pref_height(t.header, -1.0); self.snap_size(id, v) };
                let mut max = 0.0f64;
                for c in contents {
                    max = max.max(if which == 0 { self.min_height(c, arg) } else { self.pref_height(c, arg) });
                }
                i.top + header + max + i.bottom
            }
        }
    }

    pub(crate) fn layout_tabs(&mut self, id: NodeId) {
        let t = self.tabs_data(id).unwrap().clone();
        let i = self.snapped_insets(id);
        let (w, h) = (self.n(id).width - i.horizontal(), self.n(id).height - i.vertical());
        let header = { let v = self.pref_height(t.header, -1.0); self.snap_size(id, v) };
        self.resize_relocate(t.header, i.left, i.top, w, header);
        self.resize_relocate(t.content_area, i.left, i.top + header, w, (h - header).max(0.0));
    }

    pub(crate) fn tabs_behave(&mut self, id: NodeId, e: &Event) {
        if e.ty != EventType::KeyPressed || self.focus_owner(e.window) != Some(id) {
            return;
        }
        let Some(t) = self.tabs_data(id) else { return };
        let (sel, n) = (t.selected, t.tabs.len());
        match e.key {
            KeyCode::Left if sel > 0 => self.select_tab(id, sel - 1),
            KeyCode::Right if sel + 1 < n => self.select_tab(id, sel + 1),
            _ => return,
        }
        e.consume();
    }

    // ---- TitledPane ----

    /// `new TitledPane(title, content)`
    pub fn titled_pane(&mut self, title: &str, content: Option<NodeId>) -> NodeId {
        let arrow = arrow_node(self);
        let arrow_button = self.stack(&[arrow]);
        internal(self, arrow_button, &["arrow-button"]);
        let text = self.label(title);
        internal(self, text, &["text", "label"]);
        self.n_mut(text).mouse_transparent = true;
        let title_box = self.hbox(0.0, &[arrow_button, text]);
        internal(self, title_box, &["title"]);
        self.set_alignment(title_box, Pos::CenterLeft);
        let holder = self.stack(&[]);
        internal(self, holder, &["content"]);
        let data = TitledData {
            expanded: true,
            animated: true,
            collapsible: true,
            title: title_box,
            title_text: text,
            arrow_button,
            content_holder: holder,
            content: None,
            transition: 1.0,
        };
        let id = self.alloc(Kind::Titled(Box::new(data)), "TitledPane");
        self.n_mut(id).classes = vec!["titled-pane".into()];
        self.n_mut(id).focus_traversable = true;
        self.add(id, holder);
        self.add(id, title_box);
        self.set_pseudo_class(id, "expanded", true);
        self.set_titled_content(id, content);
        id
    }

    fn titled(&self, id: NodeId) -> Option<&TitledData> {
        match &self.get(id)?.kind {
            Kind::Titled(t) => Some(t),
            _ => None,
        }
    }

    fn titled_mut(&mut self, id: NodeId) -> Option<&mut TitledData> {
        match &mut self.get_mut(id)?.kind {
            Kind::Titled(t) => Some(t),
            _ => None,
        }
    }

    pub(crate) fn set_titled_content(&mut self, id: NodeId, content: Option<NodeId>) {
        let Some(t) = self.titled(id).cloned() else { return };
        self.set_children(t.content_holder, content.as_slice());
        self.titled_mut(id).unwrap().content = content;
        self.request_layout(id);
    }

    /// The title text label (for `setText`, `setGraphic`).
    pub fn titled_title(&self, id: NodeId) -> Option<NodeId> {
        self.titled(id).map(|t| t.title_text)
    }

    pub fn set_animated(&mut self, id: NodeId, on: bool) {
        if let Some(t) = self.titled_mut(id) {
            t.animated = on;
        }
    }

    pub fn is_expanded(&self, id: NodeId) -> bool {
        self.titled(id).is_some_and(|t| t.expanded)
    }

    pub fn set_expanded(&mut self, id: NodeId, expanded: bool) {
        let Some(t) = self.titled(id).cloned() else { return };
        if t.expanded == expanded {
            return;
        }
        self.titled_mut(id).unwrap().expanded = expanded;
        self.set_pseudo_class(id, "expanded", expanded);
        let end = if expanded { 1.0 } else { 0.0 };
        if t.animated && self.window_of(id).is_some() {
            let target = Target::Double(
                Rc::new(move |ui: &mut Ui, v: f64| {
                    if let Some(t) = ui.titled_mut(id) {
                        t.transition = v;
                    }
                    ui.request_layout(id);
                }),
                Rc::new(move |ui: &Ui| ui.titled(id).map_or(end, |t| t.transition)),
            );
            let a = self.timeline(vec![KeyFrame::new(350.0, vec![KeyValue::eased(target, end, Interpolator::EaseBoth)])]);
            self.set_on_finished(a, move |ui| ui.dispose_animation(a));
            self.play(a);
        } else {
            self.titled_mut(id).unwrap().transition = end;
        }
        self.request_layout(id);
        self.notify(id, Prop::Expanded);
    }

    pub(crate) fn compute_titled(&mut self, id: NodeId, which: usize, dim: Dim, arg: f64) -> f64 {
        let t = self.titled(id).unwrap().clone();
        let i = self.snapped_insets(id);
        match dim {
            Dim::Width => {
                let title = { let v = self.pref_width(t.title, -1.0); self.snap_size(id, v) };
                let content = { let v = self.pref_width(t.content_holder, -1.0); self.snap_size(id, v) };
                let w = if which == 0 { self.min_width(t.title, -1.0) } else { title.max(content) };
                i.left + w + i.right
            }
            Dim::Height => {
                let title = { let v = self.pref_height(t.title, -1.0); self.snap_size(id, v) };
                let content = if which == 0 { 0.0 } else { self.pref_height(t.content_holder, arg) * t.transition };
                i.top + title + self.snap_size(id, content) + i.bottom
            }
        }
    }

    pub(crate) fn layout_titled(&mut self, id: NodeId) {
        let t = self.titled(id).unwrap().clone();
        let i = self.snapped_insets(id);
        let (w, h) = (self.n(id).width - i.horizontal(), self.n(id).height - i.vertical());
        let title = { let v = self.pref_height(t.title, -1.0); self.snap_size(id, v) };
        self.resize_relocate(t.title, i.left, i.top, w, title);
        let full = { let v = self.pref_height(t.content_holder, w); self.snap_size(id, v) };
        let visible = (h - title).max(0.0);
        let ch = if t.transition < 1.0 { full } else { visible.max(0.0) };
        self.resize_relocate(t.content_holder, i.left, i.top + title, w, ch);
        self.n_mut(t.content_holder).visible = t.transition > 0.0;
        let clip = self.n(t.content_holder).clip;
        if t.transition < 1.0 {
            match clip {
                Some(c) => self.set_shape_size(c, w, full * t.transition),
                None => {
                    let c = self.rectangle(w, full * t.transition);
                    self.set_clip(t.content_holder, Some(c));
                }
            }
        } else if let Some(c) = clip {
            self.set_clip(t.content_holder, None);
            self.dispose(c);
        }
        if let Some(arrow) = self.n(t.arrow_button).children.first().copied() {
            self.set_rotate(arrow, -90.0 * (1.0 - t.transition));
        }
    }

    pub(crate) fn titled_behave(&mut self, id: NodeId, e: &Event) {
        let Some(t) = self.titled(id).cloned() else { return };
        if !t.collapsible {
            return;
        }
        let toggle = match e.ty {
            EventType::MouseReleased => e.button == MouseButton::Primary && self.is_ancestor(t.title, e.target),
            EventType::KeyPressed => e.key == KeyCode::Space && self.focus_owner(e.window) == Some(id),
            _ => false,
        };
        if toggle {
            self.set_expanded(id, !t.expanded);
            e.consume();
        }
    }
}

impl Ui {
    /// `setEditable(true)` on a ComboBox: a text field takes the cell's place; `combo_value` is what it shows, and
    /// Enter (or leaving the field) takes over what was typed, firing the action if the value changed.
    pub fn set_combo_editable(&mut self, id: NodeId, on: bool) {
        let Some(c) = self.combo(id).cloned() else { return };
        if on == c.editor.is_some() {
            return;
        }
        self.set_pseudo_bit(id, pseudo::EDITABLE, on);
        self.n_mut(c.button_cell).managed = !on;
        self.n_mut(c.button_cell).visible = !on;
        if on {
            let text = self.combo_value(id).unwrap_or_default();
            let editor = self.text_field(&text);
            self.n_mut(editor).internal = true;
            self.add(id, editor);
            if let Some(c) = self.combo_mut(id) {
                c.editor = Some(editor);
            }
            self.on_action(editor, move |ui, _| ui.commit_combo_editor(id));
            self.listen(editor, Prop::Focused, move |ui, e| {
                if !ui.is_focused(e) {
                    ui.commit_combo_editor(id);
                }
            });
        } else if let Some(editor) = c.editor {
            if let Some(c) = self.combo_mut(id) {
                c.editor = None;
            }
            self.dispose(editor);
        }
        self.request_layout(id);
    }

    fn commit_combo_editor(&mut self, id: NodeId) {
        let Some(editor) = self.combo(id).and_then(|c| c.editor) else { return };
        let typed = self.get_text(editor);
        let Some(c) = self.combo_mut(id) else { return };
        let before = c.typed.clone().or_else(|| c.selected.and_then(|i| c.items.get(i).cloned()));
        if before.as_deref() == Some(typed.as_str()) || (before.is_none() && typed.is_empty()) {
            return;
        }
        let at = c.items.iter().position(|i| **i == *typed);
        c.selected = at;
        c.typed = at.is_none().then(|| typed.as_str().into());
        self.notify(id, Prop::Value);
        self.fire(id);
    }
}
