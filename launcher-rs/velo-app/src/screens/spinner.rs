//! JavaFX's editable `Spinner` (velo-ui has none yet): a text field with the two stacked arrow buttons, styled by the
//! `.spinner` rules of launcher.css.

use std::cell::Cell;
use std::rc::Rc;
use velo_ui::prelude::*;

#[derive(Clone)]
pub struct Spinner {
    pub node: NodeId,
    field: NodeId,
    value: Rc<Cell<f64>>,
    min: f64,
    max: f64,
    decimals: bool,
    changed: Rc<std::cell::RefCell<Option<Rc<dyn Fn(&mut Ui)>>>>,
}

impl Spinner {
    pub fn new(ui: &mut Ui, min: f64, max: f64, value: f64, step: f64, decimals: bool) -> Spinner {
        let field = ui.text_field("");
        ui.set_hgrow(field, Priority::Always);
        let arrow = |ui: &mut Ui, kind: &str, path: &str| {
            let glyph = ui.svg_path(path);
            ui.add_class(glyph, "spinner-glyph");
            ui.set_style(glyph, "-fx-fill: derive(-velo-text, -30%);");
            let button = ui.stack(&[glyph]);
            ui.add_class(button, kind);
            ui.set_cursor(button, Cursor::Hand);
            ui.set_vgrow(button, Priority::Always);
            button
        };
        let up = arrow(ui, "increment-arrow-button", "M0 4 L4 0 L8 4 Z");
        let down = arrow(ui, "decrement-arrow-button", "M0 0 L4 4 L8 0 Z");
        let arrows = ui.vbox(0.0, &[up, down]);
        let node = ui.hbox(0.0, &[field, arrows]);
        ui.add_class(node, "spinner");
        // JavaFX's skin comes out 33 px high with launcher.css
        ui.set_min_height(node, 33.0);
        ui.set_pref_height(node, 33.0);
        ui.set_max_height(node, 33.0);
        let spinner = Spinner { node, field, value: Rc::new(Cell::new(value.clamp(min, max))), min, max, decimals, changed: Rc::default() };
        spinner.show(ui);
        let s = spinner.clone();
        ui.on_mouse_clicked(up, move |ui, _| s.set(ui, s.value.get() + step));
        let s = spinner.clone();
        ui.on_mouse_clicked(down, move |ui, _| s.set(ui, s.value.get() - step));
        // typed values count on Enter and when the field is left
        let s = spinner.clone();
        ui.on_action(field, move |ui, _| s.commit(ui));
        let s = spinner.clone();
        ui.listen(field, Prop::Focused, move |ui, f| {
            if !ui.is_focused(f) {
                s.commit(ui);
            }
        });
        spinner
    }

    fn text(&self) -> String {
        if self.decimals {
            let v = self.value.get();
            // JavaFX's double converter: "#.##"
            let s = format!("{v:.2}");
            s.trim_end_matches('0').trim_end_matches('.').to_string()
        } else {
            format!("{}", self.value.get().round() as i64)
        }
    }

    fn show(&self, ui: &mut Ui) {
        let text = self.text();
        if ui.get_text(self.field) != text {
            ui.set_text(self.field, &text);
        }
    }

    fn commit(&self, ui: &mut Ui) {
        let typed: Option<f64> = ui.get_text(self.field).trim().replace(',', ".").parse().ok();
        match typed {
            Some(v) => self.set(ui, v),
            None => self.show(ui),
        }
    }

    pub fn value(&self) -> f64 {
        self.value.get()
    }

    pub fn set(&self, ui: &mut Ui, v: f64) {
        let v = v.clamp(self.min, self.max);
        let v = if self.decimals { (v * 100.0).round() / 100.0 } else { v.round() };
        let changed = (v - self.value.get()).abs() > f64::EPSILON;
        self.value.set(v);
        self.show(ui);
        if changed {
            let f = self.changed.borrow().clone();
            if let Some(f) = f {
                f(ui);
            }
        }
    }

    pub fn on_change(&self, f: impl Fn(&mut Ui) + 'static) {
        *self.changed.borrow_mut() = Some(Rc::new(f));
    }
}
