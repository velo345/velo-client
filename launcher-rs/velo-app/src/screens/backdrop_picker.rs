//! The background of Home as tiles: a world of its own for every profile, one world for all, or Velo+'s own picture.

use crate::widgets;
use std::cell::{Cell, RefCell};
use std::collections::HashMap;
use std::rc::Rc;
use velo_ui::prelude::*;
use velo_ui::world::{self, World};

const TW: usize = 160;
const TH: usize = 100;
/// The saved choice "every profile has its own world".
pub const MATCH: &str = "auto";

thread_local! {
    static THUMBS: RefCell<HashMap<&'static str, Image>> = RefCell::default();
}

/// `BackdropPicker.Host`.
pub struct Host {
    pub current: String,
    pub plus: bool,
    pub pick: Rc<dyn Fn(&mut Ui, &str)>,
    /// Custom: choose a picture (Velo+), or explain Velo+ to non-members.
    pub custom: Rc<dyn Fn(&mut Ui)>,
    pub glass_darkness: f64,
    pub set_glass_darkness: Rc<dyn Fn(&mut Ui, f64)>,
    pub custom_blur: f64,
    pub custom_dim: f64,
    pub set_custom: Rc<dyn Fn(&mut Ui, f64, f64)>,
}

fn world_thumb(ui: &mut Ui, world: &'static World) -> NodeId {
    let view = ui.image_view(None);
    ui.set_fit_width(view, TW as f64);
    ui.set_fit_height(view, TH as f64);
    if let Some(cached) = THUMBS.with(|t| t.borrow().get(world.id).cloned()) {
        ui.set_image(view, Some(cached));
        return view;
    }
    let done = move |ui: &mut Ui, image: Option<Image>| {
        if let Some(image) = image {
            THUMBS.with(|t| t.borrow_mut().insert(world.id, image.clone()));
            if ui.exists(view) {
                ui.set_image(view, Some(image));
            }
        }
    };
    let render = move || world::thumbnail(world, TW as i32, TH as i32, world::THUMB_FOCUS);
    if crate::app::app().tour {
        let image = render();
        done(ui, image);
    } else {
        widgets::background(ui, render, done);
    }
    view
}

fn tile(ui: &mut Ui, host: &Rc<Host>, id: &'static str, name: &str, art: NodeId) -> NodeId {
    let frame = ui.stack(&[art]);
    ui.set_min_size(frame, TW as f64, TH as f64);
    ui.set_max_size(frame, TW as f64, TH as f64);
    widgets::round_clip(ui, frame, TW as f64, TH as f64, 18.0);
    let label = widgets::label(ui, name, &["bg-tile-name"]);
    let tile = ui.vbox(6.0, &[frame, label]);
    ui.add_classes(tile, &["bg-tile", if host.current == id { "bg-tile-on" } else { "bg-tile-off" }]);
    ui.set_padding(tile, 5.0);
    let host = host.clone();
    ui.on_mouse_clicked(tile, move |ui, _| {
        if id == "custom" {
            (host.custom.clone())(ui);
        } else {
            (host.pick.clone())(ui, id);
        }
    });
    tile
}

fn slider_row(ui: &mut Ui, name: &str, low: &str, high: &str, value: f64, live: bool, on_change: Rc<dyn Fn(&mut Ui, f64)>) -> NodeId {
    let title = widgets::label(ui, name, &["t-strong"]);
    ui.set_min_width(title, 54.0);
    let slider = ui.slider(0.0, 1.0, value);
    ui.set_hgrow(slider, Priority::Always);
    let last = Rc::new(Cell::new(value));
    let apply = {
        let on_change = on_change.clone();
        Rc::new(move |ui: &mut Ui| {
            let v = ui.slider_value(slider);
            if (v - last.replace(v)).abs() > f64::EPSILON {
                on_change(ui, v);
            }
        })
    };
    // after a drag, a click on the track or a key
    {
        let apply = apply.clone();
        ui.on_mouse_released(slider, move |ui, _| apply(ui));
    }
    ui.listen(slider, Prop::Value, move |ui, s| {
        if live || !ui.is_value_changing(s) {
            apply(ui);
        }
    });
    let lo = widgets::label(ui, low, &["t-muted"]);
    let hi = widgets::label(ui, high, &["t-muted"]);
    let row = ui.hbox(10.0, &[title, lo, slider, hi]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.set_max_width(row, 560.0);
    row
}

pub fn build(ui: &mut Ui, host: Host) -> NodeId {
    let host = Rc::new(host);
    let tiles = ui.flow(10.0, 10.0, &[]);
    let own = crate::app::app().current_profile().map_or(&world::ALL[0], |p| crate::shell::world::of_profile(crate::data::id_of(&p)));
    let art = world_thumb(ui, own);
    let matching = tile(ui, &host, MATCH, "Match profile", art);
    ui.add(tiles, matching);
    for world in &world::ALL {
        let art = world_thumb(ui, world);
        let t = tile(ui, &host, world.id, world.name, art);
        ui.add(tiles, t);
    }
    let glyph = icons::icon(ui, "image", 20.0, Rgba::web("#E4E4E8"));
    let art = ui.stack(&[glyph]);
    ui.add_class(art, "bg-tile-custom");
    let mark = widgets::badge_image(ui, "plus", 16.0);
    let badge = ui.stack(&[mark]);
    ui.add_class(badge, "bg-tile-plus");
    ui.set_max_size(badge, USE_PREF_SIZE, USE_PREF_SIZE);
    ui.set_child_alignment(badge, Pos::TopRight);
    ui.set_margin(badge, 7.0);
    ui.add(art, badge);
    let custom = tile(ui, &host, "custom", "Custom", art);
    ui.add(tiles, custom);
    let boxed = ui.vbox(12.0, &[tiles]);
    let glass = slider_row(ui, "Glass", "Clear", "Dark", host.glass_darkness, true, host.set_glass_darkness.clone());
    ui.add(boxed, glass);
    if host.current == "custom" && host.plus {
        let values = Rc::new(Cell::new((host.custom_blur, host.custom_dim)));
        let set = host.set_custom.clone();
        let (v, s) = (values.clone(), set.clone());
        let blur = slider_row(
            ui,
            "Blur",
            "Sharp",
            "Soft",
            host.custom_blur,
            false,
            Rc::new(move |ui, value| {
                v.set((value, v.get().1));
                s(ui, v.get().0, v.get().1);
            }),
        );
        let (v, s) = (values.clone(), set.clone());
        let dim = slider_row(
            ui,
            "Dim",
            "Bright",
            "Dark",
            host.custom_dim,
            false,
            Rc::new(move |ui, value| {
                v.set((v.get().0, value));
                s(ui, v.get().0, v.get().1);
            }),
        );
        ui.add_all(boxed, &[blur, dim]);
    }
    boxed
}
