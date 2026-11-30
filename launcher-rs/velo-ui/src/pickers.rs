//! `ColorPicker` (the base of `ui/VeloColorPicker`), `DatePicker` and `Spinner`, with the style classes and parts
//! launcher.css and Modena address.

use std::cell::{Cell, RefCell};
use std::rc::Rc;

use crate::color::Rgba;
use crate::event::{EventType, KeyCode, MouseButton};
use crate::geom::*;
use crate::node::*;
use crate::popup::{PopupId, PopupOptions};
use crate::ui::Ui;

/// Marks `ComboBoxBase` controls built here (they hover-move and click like combo boxes).
pub const COMBO_BASE: &str = "velo.comboBase";

/// A calendar day.
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub struct Date {
    pub year: i32,
    pub month: u32,
    pub day: u32,
}

impl Date {
    pub fn days_in_month(year: i32, month: u32) -> u32 {
        match month {
            1 | 3 | 5 | 7 | 8 | 10 | 12 => 31,
            4 | 6 | 9 | 11 => 30,
            _ if (year % 4 == 0 && year % 100 != 0) || year % 400 == 0 => 29,
            _ => 28,
        }
    }
    /// 0 = Sunday.
    pub fn weekday(self) -> u32 {
        let t = [0i32, 3, 2, 5, 0, 3, 5, 1, 4, 6, 2, 4];
        let y = if self.month < 3 { self.year - 1 } else { self.year };
        ((y + y / 4 - y / 100 + y / 400 + t[self.month as usize - 1] + self.day as i32).rem_euclid(7)) as u32
    }
    /// The picker's text form, `M/d/yyyy`.
    pub fn format(self) -> String {
        format!("{}/{}/{}", self.month, self.day, self.year)
    }
    pub fn parse(text: &str) -> Option<Date> {
        let mut p = text.trim().split(['/', '.']).map(|v| v.trim().parse::<i32>().ok());
        let (month, day, year) = (p.next()??, p.next()??, p.next()??);
        let ok = (1..=12).contains(&month) && day >= 1 && day as u32 <= Date::days_in_month(year, month as u32);
        ok.then_some(Date { year, month: month as u32, day: day as u32 })
    }
}

const MONTHS: [&str; 12] = ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"];

struct ColorState {
    value: Cell<Rgba>,
    rect: NodeId,
    text: NodeId,
    on_show: RefCell<Option<Rc<dyn Fn(&mut Ui, NodeId)>>>,
}

struct DateState {
    value: Cell<Option<Date>>,
    editor: NodeId,
    popup: Cell<Option<PopupId>>,
}

struct SpinnerState {
    min: f64,
    max: f64,
    step: f64,
    value: Cell<f64>,
    integer: bool,
    editor: NodeId,
}

/// A `ComboBoxBaseSkin`: the display node, then the arrow button at the right.
struct ComboBaseLayout {
    display: NodeId,
    button: NodeId,
}

impl Custom for ComboBaseLayout {
    fn compute_pref_width(&self, ui: &mut Ui, id: NodeId, _h: f64) -> Option<f64> {
        let i = ui.snapped_insets(id);
        Some(i.left + ui.pref_width(self.display, -1.0) + ui.pref_width(self.button, -1.0) + i.right)
    }
    fn compute_pref_height(&self, ui: &mut Ui, id: NodeId, w: f64) -> Option<f64> {
        let i = ui.snapped_insets(id);
        Some(i.top + ui.pref_height(self.display, w) + i.bottom)
    }
    fn compute_min_width(&self, _ui: &mut Ui, _id: NodeId, _h: f64) -> Option<f64> {
        Some(50.0)
    }
    fn compute_min_height(&self, ui: &mut Ui, id: NodeId, w: f64) -> Option<f64> {
        self.compute_pref_height(ui, id, w)
    }
    fn layout_children(&self, ui: &mut Ui, id: NodeId) {
        let i = ui.snapped_insets(id);
        let (w, h) = (ui.width(id) - i.horizontal(), ui.height(id) - i.vertical());
        let aw = ui.pref_width(self.button, -1.0);
        ui.resize_relocate(self.display, i.left, i.top, w - aw, h);
        ui.resize_relocate(self.button, i.left + w - aw, i.top, aw, h);
    }
}

/// `SpinnerSkin` with the arrows stacked on the right.
struct SpinnerLayout {
    editor: NodeId,
    up: NodeId,
    down: NodeId,
}

impl SpinnerLayout {
    fn arrows(&self, ui: &mut Ui) -> f64 {
        ui.pref_width(self.up, -1.0).max(ui.pref_width(self.down, -1.0))
    }
}

impl Custom for SpinnerLayout {
    fn compute_pref_width(&self, ui: &mut Ui, id: NodeId, _h: f64) -> Option<f64> {
        // the arrows sit inside the editor's preferred width (SpinnerSkin)
        let i = ui.snapped_insets(id);
        Some(i.left + ui.pref_width(self.editor, -1.0) + i.right)
    }
    fn compute_pref_height(&self, ui: &mut Ui, id: NodeId, w: f64) -> Option<f64> {
        let i = ui.snapped_insets(id);
        Some(i.top + ui.pref_height(self.editor, w) + i.bottom)
    }
    fn layout_children(&self, ui: &mut Ui, id: NodeId) {
        let i = ui.snapped_insets(id);
        let (w, h) = (ui.width(id) - i.horizontal(), ui.height(id) - i.vertical());
        let aw = self.arrows(ui);
        ui.resize_relocate(self.editor, i.left, i.top, w - aw, h);
        let half = (h / 2.0).floor();
        ui.resize_relocate(self.up, i.left + w - aw, i.top, aw, half);
        ui.resize_relocate(self.down, i.left + w - aw, i.top + half, aw, h - half);
    }
}

fn arrow_button(ui: &mut Ui, button_class: &str, arrow_class: &str) -> NodeId {
    let arrow = ui.region();
    ui.add_class(arrow, arrow_class);
    ui.set_max_size(arrow, USE_PREF_SIZE, USE_PREF_SIZE);
    ui.set_mouse_transparent(arrow, true);
    let button = ui.stack(&[arrow]);
    ui.add_class(button, button_class);
    button
}

/// The names `ColorPickerSkin` shows instead of a code.
const COLOR_NAMES: [(u32, &str); 30] = [
    (0x0000_0000, "Transparent"), (0x0000_00FF, "Black"), (0x0000_FFFF, "Blue"), (0x00FF_FFFF, "Cyan"), (0x0000_8BFF, "Dark Blue"),
    (0x008B_8BFF, "Dark Cyan"), (0xA9A9_A9FF, "Dark Gray"), (0x0064_00FF, "Dark Green"), (0x8B00_8BFF, "Dark Magenta"),
    (0x8B00_00FF, "Dark Red"), (0x8080_80FF, "Gray"), (0x0080_00FF, "Green"), (0xADD8_E6FF, "Light Blue"), (0xE0FF_FFFF, "Light Cyan"),
    (0xD3D3_D3FF, "Light Gray"), (0x90EE_90FF, "Light Green"), (0xFFFF_E0FF, "Light Yellow"), (0x00FF_00FF, "Lime"),
    (0xFF00_FFFF, "Magenta"), (0x8000_00FF, "Maroon"), (0x0000_CDFF, "Medium Blue"), (0x0000_80FF, "Navy"), (0x8080_00FF, "Olive"),
    (0xFFA5_00FF, "Orange"), (0xFFC0_CBFF, "Pink"), (0x8000_80FF, "Purple"), (0xFF00_00FF, "Red"), (0x0080_80FF, "Teal"),
    (0xFFFF_FFFF, "White"), (0xFFFF_00FF, "Yellow"),
];

/// What the picker's label says: the colour's name, else `#rrggbb`.
fn color_text(c: Rgba) -> String {
    let bytes = c.bytes();
    let key = u32::from_be_bytes(bytes);
    match COLOR_NAMES.iter().find(|n| n.0 == key) {
        Some((_, name)) => (*name).to_string(),
        None => format!("#{:02x}{:02x}{:02x}", bytes[0], bytes[1], bytes[2]),
    }
}

/// `ColorPickerSkin`: the label and arrow; "button" style class = no arrow, `-fx-color-label-visible: false` = no
/// text; with text it is as wide as the longest colour name needs.
struct ColorPickerLayout {
    base: ComboBaseLayout,
}

impl ColorPickerLayout {
    fn label_visible(ui: &Ui, id: NodeId) -> bool {
        ui.lookup_css(id, "-fx-color-label-visible").is_none_or(|v| !v.trim().eq_ignore_ascii_case("false"))
    }

    fn sync_text(&self, ui: &mut Ui, id: NodeId) -> bool {
        let visible = Self::label_visible(ui, id);
        let wanted = if visible { color_text(ui.color_value(id)) } else { String::new() };
        if ui.get_text(self.base.display) != wanted {
            ui.set_text(self.base.display, &wanted);
        }
        visible
    }
}

impl Custom for ColorPickerLayout {
    fn compute_pref_width(&self, ui: &mut Ui, id: NodeId, _h: f64) -> Option<f64> {
        let visible = self.sync_text(ui, id);
        let i = ui.snapped_insets(id);
        let mut label = ui.pref_width(self.base.display, -1.0);
        if visible {
            let font = ui.font(self.base.display);
            let width = |s: &str| crate::text::layout_cached(&font, s, 0.0, 0.0, true).width;
            let widest = COLOR_NAMES.iter().map(|n| width(n.1)).chain([width("#000000")]).fold(0.0, f64::max);
            label = label.max(label - width(&ui.get_text(self.base.display)) + widest);
        }
        let arrow = if ui.has_class(id, "button") { 0.0 } else { ui.pref_width(self.base.button, -1.0) };
        Some(i.left + label.ceil() + arrow + i.right)
    }
    fn compute_pref_height(&self, ui: &mut Ui, id: NodeId, w: f64) -> Option<f64> {
        self.base.compute_pref_height(ui, id, w)
    }
    fn compute_min_width(&self, ui: &mut Ui, id: NodeId, _h: f64) -> Option<f64> {
        let i = ui.snapped_insets(id);
        Some(i.horizontal())
    }
    fn compute_min_height(&self, ui: &mut Ui, id: NodeId, w: f64) -> Option<f64> {
        self.base.compute_pref_height(ui, id, w)
    }
    fn layout_children(&self, ui: &mut Ui, id: NodeId) {
        self.sync_text(ui, id);
        let button_mode = ui.has_class(id, "button");
        ui.set_visible(self.base.button, !button_mode);
        if button_mode {
            let i = ui.snapped_insets(id);
            let (w, h) = (ui.width(id) - i.horizontal(), ui.height(id) - i.vertical());
            ui.resize_relocate(self.base.display, i.left, i.top, w, h);
        } else {
            self.base.layout_children(ui, id);
        }
    }
}

impl Ui {
    // ---- ColorPicker ----

    /// `new ColorPicker(value)`; set the popup with [`Ui::set_on_show_color_picker`] (`VeloColorPicker.show`).
    pub fn color_picker(&mut self, value: Rgba) -> NodeId {
        let rect = self.rectangle(12.0, 12.0);
        self.add_class(rect, "picker-color-rect");
        self.set_shape_fill(rect, Some(value.into()));
        let swatch = self.stack(&[rect]);
        self.add_class(swatch, "picker-color");
        let text = self.label(&color_text(value));
        self.add_class(text, "color-picker-label");
        self.set_graphic(text, Some(swatch));
        let button = arrow_button(self, "arrow-button", "arrow");
        let id = self.custom("ColorPicker", ColorPickerLayout { base: ComboBaseLayout { display: text, button } }, &[button, text]);
        // `ComboBoxBaseSkin.computeMaxHeight` is the preferred height
        self.set_max_height(id, USE_PREF_SIZE);
        self.set_classes(id, &["combo-box-base", "color-picker"]);
        self.set_focus_traversable(id, true);
        self.set_mouse_transparent(text, true);
        self.set_mouse_transparent(button, true);
        self.put_property(id, COMBO_BASE, true);
        self.set_data(id, ColorState { value: Cell::new(value), rect, text, on_show: RefCell::new(None) });
        self.add_event_handler(id, EventType::MousePressed, move |ui, e| {
            if e.button == MouseButton::Primary {
                ui.show_color_picker(id);
                e.consume();
            }
        });
        self.add_event_handler(id, EventType::KeyPressed, move |ui, e| {
            if matches!(e.key, KeyCode::Space | KeyCode::Enter) {
                ui.show_color_picker(id);
                e.consume();
            }
        });
        id
    }

    pub fn color_value(&self, id: NodeId) -> Rgba {
        self.data::<ColorState>(id).map_or(Rgba::WHITE, |s| s.value.get())
    }

    /// `setValue(color)` (does not fire the action).
    pub fn set_color_value(&mut self, id: NodeId, color: Rgba) {
        let Some(s) = self.data::<ColorState>(id) else { return };
        s.value.set(color);
        self.set_shape_fill(s.rect, Some(color.into()));
        self.request_layout(id);
        self.notify(id, Prop::Value);
    }

    pub fn set_on_show_color_picker(&mut self, id: NodeId, show: impl Fn(&mut Ui, NodeId) + 'static) {
        if let Some(s) = self.data::<ColorState>(id) {
            *s.on_show.borrow_mut() = Some(Rc::new(show));
        }
    }

    /// `show()`
    pub fn show_color_picker(&mut self, id: NodeId) {
        if self.is_disabled(id) {
            return;
        }
        let show = self.data::<ColorState>(id).and_then(|s| s.on_show.borrow().clone());
        if let Some(show) = show {
            show(self, id);
        }
    }

    // ---- DatePicker ----

    /// `new DatePicker()`; listen to `Prop::Value` or `on_action`.
    pub fn date_picker(&mut self) -> NodeId {
        let editor = self.text_field("");
        self.add_class(editor, "date-picker-display-node");
        let button = arrow_button(self, "arrow-button", "arrow");
        let id = self.custom("DatePicker", ComboBaseLayout { display: editor, button }, &[editor, button]);
        self.set_max_height(id, USE_PREF_SIZE);
        self.set_classes(id, &["combo-box-base", "date-picker"]);
        self.put_property(id, COMBO_BASE, true);
        self.set_data(id, DateState { value: Cell::new(None), editor, popup: Cell::new(None) });
        self.add_event_handler(button, EventType::MousePressed, move |ui, e| {
            ui.show_calendar(id);
            e.consume();
        });
        // typed dates count when the field is left or Enter is pressed
        let commit = move |ui: &mut Ui| {
            let Some(s) = ui.data::<DateState>(id) else { return };
            let text = ui.get_text(s.editor);
            let date = if text.trim().is_empty() { None } else { Date::parse(&text).or(s.value.get()) };
            if date != s.value.get() {
                ui.set_date_value(id, date);
                ui.fire(id);
            } else {
                ui.set_date_value(id, date);
            }
        };
        self.on_action(editor, move |ui, _| commit(ui));
        self.listen(editor, Prop::Focused, move |ui, n| {
            if !ui.is_focused(n) {
                commit(ui);
            }
        });
        id
    }

    pub fn date_value(&self, id: NodeId) -> Option<Date> {
        self.data::<DateState>(id).and_then(|s| s.value.get())
    }

    pub fn set_date_value(&mut self, id: NodeId, value: Option<Date>) {
        let Some(s) = self.data::<DateState>(id) else { return };
        let changed = s.value.replace(value) != value;
        self.set_text(s.editor, &value.map_or(String::new(), Date::format));
        if changed {
            self.notify(id, Prop::Value);
        }
    }

    pub fn set_date_prompt(&mut self, id: NodeId, prompt: &str) {
        if let Some(s) = self.data::<DateState>(id) {
            self.set_prompt_text(s.editor, prompt);
        }
    }

    fn today() -> Date {
        // days since 1970-01-01 to a calendar date (UTC)
        let z = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| (d.as_secs() / 86400) as i64) + 719_468;
        let era = z.div_euclid(146_097);
        let doe = z - era * 146_097;
        let yoe = (doe - doe / 1460 + doe / 36524 - doe / 146_096) / 365;
        let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
        let mp = (5 * doy + 2) / 153;
        let day = (doy - (153 * mp + 2) / 5 + 1) as u32;
        let month = if mp < 10 { mp + 3 } else { mp - 9 } as u32;
        let year = (yoe + era * 400 + (month <= 2) as i64) as i32;
        Date { year, month, day }
    }

    pub fn show_calendar(&mut self, id: NodeId) {
        let Some(s) = self.data::<DateState>(id) else { return };
        if let Some(p) = s.popup.take().filter(|p| self.popup_showing(*p)) {
            self.hide_popup(p);
            return;
        }
        let Some(win) = self.window_of(id) else { return };
        let root = self.vbox(0.0, &[]);
        self.add_class(root, "date-picker-popup");
        self.n_mut(root).style_parent = Some(id);
        let shown = s.value.get().unwrap_or_else(Ui::today);
        self.fill_calendar(id, root, shown.year, shown.month);
        let b = self.bounds_in_scene(id);
        let popup = self.show_popup(win, root, b.x, b.max_y(), PopupOptions { auto_hide: true, hide_on_escape: true, keep_inside: true, ..Default::default() });
        s.popup.set(Some(popup));
    }

    fn fill_calendar(&mut self, picker: NodeId, root: NodeId, year: i32, month: u32) {
        let title = self.label(&format!("{} {year}", MONTHS[month as usize - 1]));
        self.add_class(title, "spinner-label");
        let nav = |ui: &mut Ui, class: &str, text: &str, delta: i32| {
            let b = ui.button(text);
            ui.add_class(b, class);
            ui.on_action(b, move |ui, _| {
                let m = month as i32 - 1 + delta;
                let (y, m) = (year + m.div_euclid(12), m.rem_euclid(12) as u32 + 1);
                ui.fill_calendar(picker, root, y, m);
            });
            b
        };
        let previous = nav(self, "left-button", "<", -1);
        let next = nav(self, "right-button", ">", 1);
        let gap = self.region();
        self.set_hgrow(gap, Priority::Always);
        let header = self.hbox(6.0, &[previous, title, gap, next]);
        self.add_class(header, "month-year-pane");
        self.set_alignment(header, Pos::CenterLeft);
        let grid = self.grid();
        self.add_class(grid, "calendar-grid");
        for (column, name) in ["Su", "Mo", "Tu", "We", "Th", "Fr", "Sa"].iter().enumerate() {
            let l = self.label(name);
            self.add_class(l, "day-name-cell");
            self.grid_add(grid, l, column, 0, 1, 1);
        }
        let first = Date { year, month, day: 1 }.weekday() as usize;
        let selected = self.date_value(picker);
        for day in 1..=Date::days_in_month(year, month) {
            let at = first + day as usize - 1;
            let cell = self.label(&day.to_string());
            self.add_classes(cell, &["date-cell", "day-cell", "cell"]);
            let date = Date { year, month, day };
            self.set_pseudo_class(cell, "selected", selected == Some(date));
            self.set_pseudo_class(cell, "today", Ui::today() == date);
            self.set_alignment(cell, Pos::Center);
            self.on_mouse_released(cell, move |ui, _| {
                if let Some(p) = ui.data::<DateState>(picker).and_then(|s| s.popup.take()) {
                    ui.hide_popup(p);
                }
                ui.set_date_value(picker, Some(date));
                ui.fire(picker);
            });
            self.grid_add(grid, cell, at % 7, at / 7 + 1, 1, 1);
        }
        self.rebuild(root, &[header, grid]);
    }

    // ---- Spinner ----

    /// `new Spinner<>(min, max, value, step)`; `integer` for the Integer variant. Always editable. `Prop::Value`.
    pub fn spinner(&mut self, min: f64, max: f64, value: f64, step: f64, integer: bool) -> NodeId {
        let editor = self.text_field("");
        let up = arrow_button(self, "increment-arrow-button", "increment-arrow");
        let down = arrow_button(self, "decrement-arrow-button", "decrement-arrow");
        let id = self.custom("Spinner", SpinnerLayout { editor, up, down }, &[editor, up, down]);
        self.add_class(id, "spinner");
        self.set_max_height(id, USE_PREF_SIZE);
        self.set_data(id, SpinnerState { min, max, step, value: Cell::new(value.clamp(min, max)), integer, editor });
        self.set_spinner_value(id, value);
        for (button, direction) in [(up, 1.0), (down, -1.0)] {
            self.add_event_handler(button, EventType::MousePressed, move |ui, e| {
                if e.button == MouseButton::Primary {
                    ui.commit_spinner(id);
                    ui.step_spinner(id, direction);
                    e.consume();
                }
            });
        }
        self.add_event_filter(editor, EventType::KeyPressed, move |ui, e| match e.key {
            KeyCode::Up => {
                ui.step_spinner(id, 1.0);
                e.consume();
            }
            KeyCode::Down => {
                ui.step_spinner(id, -1.0);
                e.consume();
            }
            _ => {}
        });
        self.on_action(editor, move |ui, _| ui.commit_spinner(id));
        self.listen(editor, Prop::Focused, move |ui, n| {
            if !ui.is_focused(n) {
                ui.commit_spinner(id);
            }
        });
        id
    }

    pub fn spinner_value(&self, id: NodeId) -> f64 {
        self.data::<SpinnerState>(id).map_or(0.0, |s| s.value.get())
    }

    pub fn set_spinner_value(&mut self, id: NodeId, value: f64) {
        let Some(s) = self.data::<SpinnerState>(id) else { return };
        let v = value.clamp(s.min, s.max);
        let v = if s.integer { v.round() } else { v };
        let changed = s.value.replace(v) != v;
        let text = if s.integer {
            format!("{}", v as i64)
        } else {
            // DoubleSpinnerValueFactory's "#.##"
            let t = format!("{v:.2}");
            t.trim_end_matches('0').trim_end_matches('.').to_string()
        };
        self.set_text(s.editor, &text);
        if changed {
            self.notify(id, Prop::Value);
        }
    }

    fn step_spinner(&mut self, id: NodeId, direction: f64) {
        let Some(s) = self.data::<SpinnerState>(id) else { return };
        self.set_spinner_value(id, s.value.get() + direction * s.step);
    }

    fn commit_spinner(&mut self, id: NodeId) {
        let Some(s) = self.data::<SpinnerState>(id) else { return };
        let typed = self.get_text(s.editor).trim().replace(',', ".").parse::<f64>().ok();
        self.set_spinner_value(id, typed.unwrap_or(s.value.get()));
    }
}

#[cfg(test)]
mod tests {
    use super::Date;

    #[test]
    fn dates() {
        assert_eq!(Date { year: 2026, month: 11, day: 30 }.weekday(), 1);
        assert_eq!(Date::parse("2/29/2028"), Some(Date { year: 2028, month: 2, day: 29 }));
        assert_eq!(Date::parse("2/29/2027"), None);
    }
}
