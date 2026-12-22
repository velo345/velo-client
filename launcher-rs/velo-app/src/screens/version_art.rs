//! `ui/VersionArt`: the picture of each Minecraft version and the version tile. One scene per version from a throwaway
//! world with that update's scenery, path traced offline.

use crate::widgets;
use std::cell::RefCell;
use std::collections::HashMap;
use velo_ui::prelude::*;

pub const W: f64 = 704.0;
pub const H: f64 = 396.0;

macro_rules! art {
    ($($v:literal),*) => {
        fn bytes(version: &str) -> Option<&'static [u8]> {
            match version {
                $($v => Some(include_bytes!(concat!("../../assets/versions/", $v, ".jpg"))),)*
                _ => None,
            }
        }
    };
}

art!("1.8.9", "1.9.4", "1.21.1", "1.21.4", "1.21.10", "1.21.11", "26.1", "26.2", "26.3", "26.4");

thread_local! {
    static CACHE: RefCell<HashMap<String, Image>> = RefCell::default();
}

fn cached(version: &str) -> Option<Image> {
    CACHE.with(|c| c.borrow().get(version).cloned())
}

/// `VersionArt.load`: hands the picture over, decoding it in the background the first time.
pub fn load(ui: &mut Ui, version: &str, ready: impl FnOnce(&mut Ui, Image) + 'static) {
    if let Some(image) = cached(version) {
        ready(ui, image);
        return;
    }
    let Some(data) = bytes(version) else { return };
    let version = version.to_string();
    if crate::app::app().tour {
        if let Some(image) = Image::from_bytes(data) {
            CACHE.with(|c| c.borrow_mut().insert(version, image.clone()));
            ready(ui, image);
        }
        return;
    }
    widgets::background(ui, move || Image::from_bytes(data), move |ui, image| {
        let Some(image) = image else { return };
        CACHE.with(|c| c.borrow_mut().insert(version, image.clone()));
        ready(ui, image);
    });
}

/// The picture alone, with rounded corners, fading in once it is decoded.
pub fn picture(ui: &mut Ui, version: &str, width: f64) -> NodeId {
    let height = (width * H / W).round();
    let view = ui.image_view(None);
    ui.set_fit_width(view, width);
    ui.set_fit_height(view, height);
    ui.set_smooth(view, true);
    widgets::round_clip(ui, view, width, height, 16.0);
    let placeholder = widgets::region(ui, &["nw-blank"]);
    ui.set_pref_size(placeholder, width, height);
    ui.set_opacity(view, 0.0);
    load(ui, version, move |ui, image| {
        if !ui.exists(view) {
            return;
        }
        ui.set_image(view, Some(image));
        ui.set_visible(placeholder, false);
        if crate::app::app().tour {
            ui.set_opacity(view, 1.0);
        } else {
            let fade = ui.fade(220.0, view, None, Some(1.0));
            ui.play(fade);
        }
    });
    let pane = ui.stack(&[placeholder, view]);
    ui.set_pref_size(pane, width, height);
    ui.set_max_size(pane, width, height);
    pane
}

/// The middle of the picture as a profile's square icon; `None` for a version without one.
pub fn square(ui: &mut Ui, version: &str, size: f64) -> Option<NodeId> {
    bytes(version)?;
    let view = ui.image_view(None);
    ui.set_fit_width(view, size);
    ui.set_fit_height(view, size);
    ui.set_smooth(view, true);
    widgets::round_clip(ui, view, size, size, size * 0.44);
    load(ui, version, move |ui, image| {
        if ui.exists(view) {
            ui.set_image(view, Some(image.clone()));
            crop(ui, view, &image, 1.0);
        }
    });
    let pane = ui.stack(&[view]);
    ui.set_pref_size(pane, size, size);
    ui.set_min_size(pane, size, size);
    ui.set_max_size(pane, size, size);
    Some(pane)
}

/// A version tile: the picture with the number (and "Newest") under it.
pub fn tile(ui: &mut Ui, version: &str, newest: bool, width: f64) -> NodeId {
    let art = picture(ui, version, width);
    let number = widgets::label(ui, version, &["nw-number"]);
    let labels = ui.hbox(8.0, &[number]);
    ui.set_alignment(labels, Pos::CenterLeft);
    ui.set_padding(labels, (0.0, 0.0, 2.0, 2.0));
    if newest {
        let tag = widgets::label(ui, "Newest", &["nw-note"]);
        ui.add(labels, tag);
    }
    ui.vbox(6.0, &[art, labels])
}

/// A crop of the picture to `ratio` (width / height) around its middle (Java's viewport rectangles).
pub fn crop(ui: &mut Ui, view: NodeId, image: &Image, ratio: f64) {
    ui.set_viewport(view, None);
    let (w, h) = (image.width(), image.height());
    if w / ratio < h {
        ui.set_viewport(view, Some(Bounds::new(0.0, (h - w / ratio) / 2.0, w, w / ratio)));
    } else if h * ratio < w {
        ui.set_viewport(view, Some(Bounds::new((w - h * ratio) / 2.0, 0.0, h * ratio, h)));
    }
}
