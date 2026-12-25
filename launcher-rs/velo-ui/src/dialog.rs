//! javafx Dialog / Alert / TextInputDialog as in-window overlays, built like DialogPane (header panel, content,
//! button bar in Linux order) and styled like `ui/DialogStyling`: rounded card, dimmed window, pop-in, draggable.

use std::cell::{Cell, RefCell};
use std::rc::Rc;

use crate::anim::EASE_OUT_VELO;
use crate::event::{EventType, KeyCode, MouseButton};
use crate::geom::*;
use crate::node::*;
use crate::popup::{PopupId, PopupOptions};
use crate::ui::{Ui, WindowId};

/// `javafx.scene.control.ButtonType`: label and `ButtonData` code.
#[derive(Clone, PartialEq, Eq, Debug)]
pub struct ButtonType {
    pub text: String,
    /// ButtonBar.ButtonData type code: "O" ok, "C" cancel/close, "Y" yes, "N" no, "A" apply, "U" other, "L"/"R" ends.
    pub data: char,
}

impl ButtonType {
    pub fn new(text: &str, data: char) -> ButtonType {
        ButtonType { text: text.to_string(), data }
    }
    pub fn ok() -> ButtonType {
        ButtonType::new("OK", 'O')
    }
    pub fn cancel() -> ButtonType {
        ButtonType::new("Cancel", 'C')
    }
    pub fn yes() -> ButtonType {
        ButtonType::new("Yes", 'Y')
    }
    pub fn no() -> ButtonType {
        ButtonType::new("No", 'N')
    }
    pub fn close() -> ButtonType {
        ButtonType::new("Close", 'C')
    }
    pub fn apply() -> ButtonType {
        ButtonType::new("Apply", 'A')
    }
    fn is_default(&self) -> bool {
        matches!(self.data, 'O' | 'Y' | 'A')
    }
    fn is_cancel(&self) -> bool {
        matches!(self.data, 'C' | 'N')
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum AlertType {
    None,
    Information,
    Warning,
    Confirmation,
    Error,
}

const LINUX_ORDER: &str = "L_HE+UNYACBXIO_R";
const GAP_SIZE: f64 = 10.0;
/// ButtonBar's own default: 70 on macOS, 85 elsewhere.
const BUTTON_MIN_WIDTH: f64 = if cfg!(target_os = "macos") { 70.0 } else { 85.0 };

/// DialogPane's own layout.
struct PaneLayout {
    /// The header panel; without a header text it stays empty at the top left.
    panel: NodeId,
    header: Option<NodeId>,
    graphic: Option<NodeId>,
    content: NodeId,
    bar: NodeId,
}

impl PaneLayout {
    fn width_of(&self, ui: &mut Ui, id: NodeId, pref: bool) -> f64 {
        let i = ui.snapped_insets(id);
        let get = |ui: &mut Ui, n: NodeId| if pref { ui.pref_width(n, -1.0) } else { ui.min_width(n, -1.0) };
        let header = self.header.map_or(0.0, |h| get(ui, h) + 10.0);
        let graphic = match (self.header, self.graphic) {
            (None, Some(g)) => get(ui, g),
            _ => 0.0,
        };
        let content = get(ui, self.content);
        let bar = get(ui, self.bar);
        ui.snap_size(id, i.left + graphic + header.max(content.max(bar)) + i.right)
    }

    fn height_of(&self, ui: &mut Ui, id: NodeId, width: f64, pref: bool) -> f64 {
        let i = ui.snapped_insets(id);
        let get = |ui: &mut Ui, n: NodeId, w: f64| if pref { ui.pref_height(n, w) } else { ui.min_height(n, w) };
        let header = self.header.map_or(0.0, |h| get(ui, h, width));
        let bar = get(ui, self.bar, width);
        let (gw, gh) = match (self.header, self.graphic) {
            (None, Some(g)) => (ui.pref_width(g, -1.0), get(ui, g, width)),
            _ => (0.0, 0.0),
        };
        let available = if width == -1.0 { -1.0 } else { width - gw };
        let content = get(ui, self.content, available);
        ui.snap_size(id, i.top + header + gh.max(content) + bar + i.bottom)
    }
}

impl Custom for PaneLayout {
    fn compute_min_width(&self, ui: &mut Ui, id: NodeId, _h: f64) -> Option<f64> {
        Some(self.width_of(ui, id, false))
    }
    fn compute_pref_width(&self, ui: &mut Ui, id: NodeId, _h: f64) -> Option<f64> {
        Some(self.width_of(ui, id, true))
    }
    fn compute_min_height(&self, ui: &mut Ui, id: NodeId, w: f64) -> Option<f64> {
        Some(self.height_of(ui, id, w, false))
    }
    fn compute_pref_height(&self, ui: &mut Ui, id: NodeId, w: f64) -> Option<f64> {
        Some(self.height_of(ui, id, w, true))
    }
    fn layout_children(&self, ui: &mut Ui, id: NodeId) {
        // DialogPane grows itself to the height it prefers at its width
        let width = ui.width(id).max(ui.min_width(id, -1.0));
        let (min, pref, max) = (ui.min_height(id, width), ui.pref_height(id, width), ui.max_height(id, width));
        if pref > ui.height(id) && pref > min {
            ui.resize(id, width, crate::geom::bounded(min, pref, max));
        }
        let i = ui.snapped_insets(id);
        let (w, h) = (ui.width(id), ui.height(id) - i.vertical());
        let header_h = self.header.map_or(0.0, |n| ui.pref_height(n, w));
        let bar_h = ui.pref_height(self.bar, w);
        let (gw, gh) = match (self.header, self.graphic) {
            (None, Some(g)) => (ui.pref_width(g, -1.0), ui.pref_height(g, -1.0)),
            _ => (0.0, 0.0),
        };
        let content_h = h - (header_h + bar_h);
        let mut x = i.left;
        let mut y = i.top;
        match self.header {
            Some(header) => {
                ui.resize_relocate(header, x, y, w - i.horizontal(), header_h);
                y += header_h;
            }
            None => {
                ui.resize_relocate(self.panel, x, y, 0.0, 0.0);
                if let Some(g) = self.graphic {
                    ui.resize_relocate(g, x, y, gw, gh);
                    x += gw;
                }
            }
        }
        ui.resize_relocate(self.content, x, y, w - gw - i.horizontal(), content_h);
        y += if self.header.is_some() { content_h } else { gh.max(content_h) };
        ui.resize_relocate(self.bar, i.left, y, w - i.horizontal(), bar_h);
    }
}

/// ButtonBarSkin keeps SkinBase's sizes: preferred without the control's insets, minimum with them.
struct ButtonBar {
    container: NodeId,
}

impl ButtonBar {
    /// ButtonBarSkin.resizeButtons: all buttons get the widest preferred width.
    fn uniform(&self, ui: &mut Ui) {
        let buttons: Vec<NodeId> = ui.content_children(self.container).into_iter().filter(|&c| ui.type_name(c) == "Button").collect();
        let widest = buttons.iter().fold(BUTTON_MIN_WIDTH, |w: f64, &b| w.max(ui.pref_width(b, -1.0)));
        for b in buttons {
            ui.set_pref_width(b, widest);
        }
    }
}

impl Custom for ButtonBar {
    fn compute_pref_width(&self, ui: &mut Ui, _id: NodeId, _h: f64) -> Option<f64> {
        self.uniform(ui);
        Some(ui.pref_width(self.container, -1.0))
    }
    fn compute_pref_height(&self, ui: &mut Ui, _id: NodeId, _w: f64) -> Option<f64> {
        Some(ui.pref_height(self.container, -1.0))
    }
    fn compute_min_width(&self, ui: &mut Ui, id: NodeId, _h: f64) -> Option<f64> {
        let i = ui.snapped_insets(id);
        Some(i.left + ui.min_width(self.container, -1.0) + i.right)
    }
    fn compute_min_height(&self, ui: &mut Ui, id: NodeId, _w: f64) -> Option<f64> {
        let i = ui.snapped_insets(id);
        Some(i.top + ui.min_height(self.container, -1.0) + i.bottom)
    }
    fn layout_children(&self, ui: &mut Ui, id: NodeId) {
        self.uniform(ui);
        let i = ui.snapped_insets(id);
        let area = Bounds::new(i.left, i.top, ui.width(id) - i.horizontal(), ui.height(id) - i.vertical());
        ui.layout_in_area(id, self.container, area, -1.0, Insets::EMPTY, true, true, HPos::Center, VPos::Center);
    }
}

/// Describe a dialog, then [`Ui::build_dialog`] it.
pub struct Dialog {
    pub alert_type: AlertType,
    pub title: String,
    pub header_text: Option<String>,
    pub content_text: Option<String>,
    pub content: Option<NodeId>,
    pub graphic: Option<NodeId>,
    pub buttons: Vec<ButtonType>,
    pub style_classes: Vec<String>,
}

impl Default for Dialog {
    fn default() -> Dialog {
        Dialog { alert_type: AlertType::None, title: String::new(), header_text: None, content_text: None, content: None, graphic: None, buttons: Vec::new(), style_classes: Vec::new() }
    }
}

impl Dialog {
    /// `new Alert(type)` with its standard buttons.
    pub fn alert(kind: AlertType) -> Dialog {
        let buttons = match kind {
            AlertType::Confirmation => vec![ButtonType::ok(), ButtonType::cancel()],
            AlertType::None => Vec::new(),
            _ => vec![ButtonType::ok()],
        };
        Dialog { alert_type: kind, buttons, ..Dialog::default() }
    }
}

/// A built dialog: change its nodes (`button`, `set_on_result`...) before or after [`Ui::show_dialog`].
#[derive(Clone)]
pub struct DialogHandle {
    pub pane: NodeId,
    pub content: NodeId,
    pub header_label: Option<NodeId>,
    pub buttons: Rc<Vec<(ButtonType, NodeId)>>,
    popup: Rc<Cell<Option<PopupId>>>,
    result: Rc<RefCell<Option<Box<dyn FnOnce(&mut Ui, Option<ButtonType>)>>>>,
    /// Return false to keep the dialog open (like consuming the button's ActionEvent).
    filter: Rc<RefCell<Option<Box<dyn Fn(&mut Ui, &ButtonType) -> bool>>>>,
}

impl DialogHandle {
    /// `dialog.getDialogPane().lookupButton(type)`
    pub fn button(&self, kind: &ButtonType) -> Option<NodeId> {
        self.buttons.iter().find(|b| b.0 == *kind).map(|b| b.1)
    }
    /// `showAndWait().ifPresent(...)`: called once with the pressed type (`None` when closed without a button).
    pub fn set_on_result(&self, f: impl FnOnce(&mut Ui, Option<ButtonType>) + 'static) {
        *self.result.borrow_mut() = Some(Box::new(f));
    }
    pub fn set_button_filter(&self, f: impl Fn(&mut Ui, &ButtonType) -> bool + 'static) {
        *self.filter.borrow_mut() = Some(Box::new(f));
    }
    pub fn is_showing(&self, ui: &Ui) -> bool {
        self.popup.get().is_some_and(|p| ui.popup_showing(p))
    }
    /// `dialog.setResult(type); dialog.close()`
    pub fn close_with(&self, ui: &mut Ui, result: Option<ButtonType>) {
        if let Some(p) = self.popup.take() {
            ui.hide_popup(p);
        }
        let f = self.result.borrow_mut().take();
        if let Some(f) = f {
            f(ui, result);
        }
    }
    pub fn close(&self, ui: &mut Ui) {
        self.close_with(ui, None);
    }
}

impl Ui {
    pub fn build_dialog(&mut self, dialog: Dialog) -> DialogHandle {
        let mut header = None;
        let mut header_label = None;
        let mut graphic_holder = None;
        let has_header = dialog.header_text.as_deref().is_some_and(|h| !h.is_empty());
        let graphic_container = dialog.graphic.map(|g| {
            let c = self.stack(&[g]);
            self.set_classes(c, &["graphic-container"]);
            c
        });
        // the same children, in the same order, as DialogPane keeps them
        let panel = self.grid();
        self.set_max_width(panel, MAX);
        let mut children = vec![panel];
        if has_header {
            self.set_classes(panel, &["header-panel"]);
            let label = self.label(dialog.header_text.as_deref().unwrap_or(""));
            self.set_wrap_text(label, true);
            self.set_alignment(label, Pos::CenterLeft);
            self.set_max_size(label, MAX, MAX);
            self.grid_add(panel, label, 0, 0, 1, 1);
            let g = match graphic_container {
                Some(g) => g,
                None => self.stack(&[]),
            };
            self.grid_add(panel, g, 1, 0, 1, 1);
            self.set_column_constraints(
                panel,
                vec![
                    ColumnConstraints { hgrow: Some(Priority::Always), ..Default::default() },
                    ColumnConstraints { hgrow: Some(Priority::Never), fill_width: false, ..Default::default() },
                ],
            );
            header = Some(panel);
            header_label = Some(label);
        } else {
            if let Some(g) = graphic_container {
                graphic_holder = Some(g);
                children.push(g);
            }
        }
        let text = dialog.content_text.clone().unwrap_or_default();
        let text_label = self.label(&text);
        self.add_class(text_label, "content");
        self.set_max_size(text_label, MAX, MAX);
        self.set_wrap_text(text_label, true);
        self.set_pref_width(text_label, 360.0);
        self.set_shown(text_label, dialog.content.is_none() && !text.is_empty());
        children.push(text_label);
        let custom_content = dialog.content;
        let content = match custom_content {
            Some(c) => {
                if !self.has_class(c, "content") {
                    self.add_class(c, "content");
                }
                c
            }
            None => text_label,
        };
        // the button bar
        let mut types = dialog.buttons.clone();
        let rank = |d: char| LINUX_ORDER.find(d).unwrap_or(LINUX_ORDER.find('U').unwrap_or(0));
        types.sort_by_key(|t| rank(t.data));
        let container = self.hbox(GAP_SIZE, &[]);
        self.set_classes(container, &["container"]);
        self.set_alignment(container, Pos::Center);
        let spacer = self.region();
        self.set_hgrow(spacer, Priority::Always);
        self.add(container, spacer);
        let mut buttons = Vec::new();
        for kind in &types {
            let b = self.button(&kind.text);
            if kind.is_default() && !buttons.iter().any(|(t, _): &(ButtonType, NodeId)| t.is_default()) {
                self.set_default_button(b, true);
            }
            if kind.is_cancel() {
                self.set_cancel_button(b, true);
            }
            self.add(container, b);
            buttons.push((kind.clone(), b));
        }
        let bar = self.custom("ButtonBar", ButtonBar { container }, &[container]);
        self.set_classes(bar, &["button-bar"]);
        self.set_max_width(bar, MAX);
        children.push(bar);
        children.extend(custom_content);
        let pane = self.custom("DialogPane", PaneLayout { panel, header, graphic: graphic_holder, content, bar }, &children);
        self.add_class(pane, "dialog-pane");
        if dialog.alert_type != AlertType::None {
            self.add_class(pane, "alert");
            self.add_class(
                pane,
                match dialog.alert_type {
                    AlertType::Confirmation => "confirmation",
                    AlertType::Information => "information",
                    AlertType::Warning => "warning",
                    _ => "error",
                },
            );
        }
        for c in &dialog.style_classes {
            self.add_class(pane, c);
        }
        self.set_pseudo_class(pane, if has_header { "header" } else { "no-header" }, true);
        let handle = DialogHandle {
            pane,
            content,
            header_label,
            buttons: Rc::new(buttons),
            popup: Rc::new(Cell::new(None)),
            result: Rc::new(RefCell::new(None)),
            filter: Rc::new(RefCell::new(None)),
        };
        for (kind, b) in handle.buttons.iter() {
            let kind = kind.clone();
            let h = handle.clone();
            self.add_event_handler(*b, EventType::Action, move |ui, _| {
                let keep = h.filter.borrow().as_ref().map_or(false, |f| !f(ui, &kind));
                if !keep {
                    h.close_with(ui, Some(kind.clone()));
                }
            });
        }
        handle
    }

    /// Shows the dialog over `win`, centred, with the window dimmed behind it.
    pub fn show_dialog(&mut self, win: WindowId, handle: &DialogHandle) {
        let pane = handle.pane;
        if !self.has_class(pane, "velo-dialog") {
            self.add_class(pane, "velo-dialog");
        }
        let root = self.window_root(win);
        // the dialog takes the window's theme colours (they live in the root's inline style)
        let theme = self.style(root).replace("-fx-background-color: -velo-background;", "").replace("-fx-background-color: transparent;", "");
        let own = self.style(pane);
        self.set_style(pane, &format!("{theme}{own}"));
        self.add_class(pane, "root");
        let (ww, wh) = self.window_size(win);
        let popup = self.show_popup(
            win,
            pane,
            0.0,
            0.0,
            PopupOptions { modal: true, scrim_class: Some("modal-scrim".into()), hide_on_escape: false, auto_hide: false, keep_inside: true },
        );
        handle.popup.set(Some(popup));
        self.apply_css(pane);
        let w = crate::geom::bounded(self.min_width(pane, -1.0), self.pref_width(pane, -1.0), ww);
        let h = crate::geom::bounded(self.min_height(pane, w), self.pref_height(pane, w), wh);
        self.set_popup_position(popup, ((ww - w) / 2.0).round(), ((wh - h) / 2.0).round());
        // pop in
        self.set_opacity(pane, 0.0);
        self.set_scale(pane, 0.96);
        let fade = self.fade(180.0, pane, None, Some(1.0));
        let pop = self.scale_transition(220.0, pane, (None, None), (Some(1.0), Some(1.0)));
        self.set_interpolator(pop, EASE_OUT_VELO);
        let all = self.parallel(vec![fade, pop]);
        self.play(all);
        if let Some(scrim) = self.scrim_of(popup) {
            self.set_opacity(scrim, 0.0);
            let f = self.fade(180.0, scrim, None, Some(1.0));
            self.play(f);
        }
        // drag anywhere on the card that is not a control
        let grab = Rc::new(Cell::new(None::<(f64, f64)>));
        let g = grab.clone();
        self.add_event_handler(pane, EventType::MousePressed, move |ui, e| {
            if e.button == MouseButton::Primary {
                if let Some((x, y)) = ui.popup_position(popup) {
                    g.set(Some((e.scene_x - x, e.scene_y - y)));
                }
            }
        });
        self.add_event_handler(pane, EventType::MouseDragged, move |ui, e| {
            if let Some((dx, dy)) = grab.get() {
                ui.set_popup_position(popup, e.scene_x - dx, e.scene_y - dy);
            }
        });
        // Enter and Escape press the default and cancel buttons
        let h = handle.clone();
        self.add_event_handler(pane, EventType::KeyPressed, move |ui, e| {
            let wanted: fn(&ButtonType) -> bool = match e.key {
                KeyCode::Enter => ButtonType::is_default,
                KeyCode::Escape => ButtonType::is_cancel,
                _ => return,
            };
            if let Some((_, b)) = h.buttons.iter().find(|b| wanted(&b.0)) {
                ui.fire(*b);
                e.consume();
            } else if e.key == KeyCode::Escape {
                h.close(ui);
                e.consume();
            }
        });
        self.set_focus_traversable(pane, true);
        let first = self.focus_candidates(pane).into_iter().find(|n| *n != pane);
        let default = handle.buttons.iter().find(|b| b.0.is_default()).map(|b| b.1);
        self.request_focus(first.or(default).unwrap_or(pane));
    }

    /// `alert.showAndWait()` with a callback: the one-call form for yes/no questions and messages.
    pub fn show_alert(&mut self, win: WindowId, dialog: Dialog, on_result: impl FnOnce(&mut Ui, Option<ButtonType>) + 'static) -> DialogHandle {
        let h = self.build_dialog(dialog);
        h.set_on_result(on_result);
        self.show_dialog(win, &h);
        h
    }
}
