//! `ui/VersionArt`: the picture of each Minecraft version (the Blender dioramas bundled with the launcher, one per
//! supported version, so the ray-traced fallback of `VoxelArt` is never needed) and the version tile.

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
                $($v => Some(include_bytes!(concat!("../../../../launcher/src/main/resources/net/veloclient/launcher/images/versions/", $v, ".jpg"))),)*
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

/// A version tile: the picture with rounded corners, the number (and "Newest") over its shaded bottom.
pub fn tile(ui: &mut Ui, version: &str, newest: bool, width: f64) -> NodeId {
    let height = (width * H / W).round();
    let view = ui.image_view(None);
    ui.set_fit_width(view, width);
    ui.set_fit_height(view, height);
    ui.set_smooth(view, true);
    widgets::round_clip(ui, view, width, height, 20.0);
    let placeholder = ui.region();
    ui.set_pref_size(placeholder, width, height);
    ui.set_style(placeholder, "-fx-background-color: rgba(255,255,255,0.05); -fx-background-radius: 10;");
    // a soft dark band at the bottom so the version number always reads
    let shade = ui.region();
    ui.set_pref_size(shade, width, height);
    ui.set_max_size(shade, width, height);
    ui.set_style(shade, "-fx-background-radius: 10; -fx-background-color: linear-gradient(to bottom, transparent 45%, rgba(0,0,0,0.62) 100%);");
    ui.set_mouse_transparent(shade, true);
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
            let fade = ui.fade(260.0, view, None, Some(1.0));
            ui.play(fade);
        }
    });
    let number = ui.label(version);
    ui.set_style(number, "-fx-text-fill: white; -fx-font-size: 17px; -fx-font-weight: bold; -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.75), 8, 0.3, 0, 1);");
    let labels = ui.hbox(7.0, &[number]);
    ui.set_alignment(labels, Pos::BottomLeft);
    ui.set_padding(labels, (0.0, 0.0, 9.0, 12.0));
    if newest {
        let tag = widgets::label(ui, "Newest", &["version-tag-pill", "version-tag-newest"]);
        ui.add(labels, tag);
    }
    ui.set_mouse_transparent(labels, true);
    let pane = ui.stack(&[placeholder, view, shade, labels]);
    ui.set_pref_size(pane, width, height);
    ui.set_max_size(pane, width, height);
    pane
}

/// A crop of the picture to `ratio` (width / height) around its middle (Java's viewport rectangles).
pub fn crop(ui: &mut Ui, view: NodeId, image: &Image, ratio: f64) {
    ui.set_viewport(view, None);
    let h = image.width() / ratio;
    if h < image.height() {
        ui.set_viewport(view, Some(Bounds::new(0.0, (image.height() - h) / 2.0, image.width(), h)));
    }
}
