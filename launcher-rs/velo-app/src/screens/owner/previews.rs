//! `ui/OwnerPreviews`: thumbnails of cosmetics for the owner panel - still pictures only (no live 3D or animation),
//! decoded straight to thumbnail size off the UI thread.

use super::str_or;
use crate::app::app;
use crate::widgets;
use serde_json::Value;
use std::cell::RefCell;
use std::collections::HashMap;
use velo_core::data::wings;
use velo_ui::image::Image;
use velo_ui::prelude::*;

/// A framed thumbnail for a cosmetic item (a server catalog entry), filled in as soon as its picture is ready.
pub fn thumb(ui: &mut Ui, item: &Value, width: f64, height: f64) -> NodeId {
    let id = str_or(item, "id", "");
    let cape = id.starts_with("cape_");
    let view = ui.image_view(None);
    ui.set_preserve_ratio(view, true);
    ui.set_smooth(view, true);
    ui.set_fit_width(view, if cape { height * 0.62 } else { width - 8.0 });
    ui.set_fit_height(view, height - 8.0);
    let frame = ui.stack(&[view]);
    widgets::fixed(ui, frame, width, height);
    let accent = str_or(item, "accent", "#ff4d4d");
    ui.set_style(
        frame,
        &format!("-fx-background-radius: 10; -fx-background-color: radial-gradient(center 50% 60%, radius 70%, {accent}66 0%, #16161d00 100%), #17171d;"),
    );
    load(ui, item, &id, width, height, view);
    frame
}

/// A small thumbnail for an item id we only know by name (not in the catalog).
pub fn placeholder(ui: &mut Ui, id: &str, width: f64, height: f64) -> NodeId {
    thumb(ui, &serde_json::json!({ "id": id }), width, height)
}

thread_local! {
    /// Decoded thumbnails by id, file and size: a tab or filter switch shows them at once.
    static DONE: RefCell<HashMap<String, Image>> = RefCell::default();
}

fn load(ui: &mut Ui, item: &Value, id: &str, width: f64, height: f64, view: NodeId) {
    let sha_of = |k: &str| item.get("files").and_then(|f| f.get(k)).and_then(Value::as_str).unwrap_or("");
    let key = format!("{id}|{}|{}|{width}x{height}", sha_of("gif"), sha_of("preview"));
    if let Some(known) = DONE.with(|d| d.borrow().get(&key).cloned()) {
        ui.set_image(view, Some(known));
        return;
    }
    // aura / kill-effect stills are drawn here, one at a time as the thumbnails come up
    let env = app().env.clone();
    let still = if let Some(kind) = id.strip_prefix("aura_").and_then(velo_ui::effects::aura::kind) {
        Some(velo_ui::aura_fx::snapshot(&env, kind, Default::default(), width, height))
    } else {
        id.strip_prefix("killfx_").and_then(velo_ui::effects::killfx::kind).map(|k| velo_ui::aura_fx::kill_fx_snapshot(&env, k, Default::default(), width, height))
    };
    if let Some(picture) = still {
        if let Some(image) = picture {
            DONE.with(|d| d.borrow_mut().insert(key, image.clone()));
            ui.set_image(view, Some(image));
        }
        return;
    }
    if id.starts_with("aura_") || id.starts_with("killfx_") {
        return;
    }
    let cape = id.starts_with("cape_");
    let sha = item
        .get("files")
        .and_then(|f| f.get(if cape { "gif" } else { "preview" }))
        .and_then(Value::as_str)
        .map(str::to_string);
    let env = app().env.clone();
    let id = id.to_string();
    widgets::background(
        ui,
        move || -> Option<Image> {
            match sha {
                Some(sha) if cape => cape_face(&wings::open_file(&env, Some(&sha)), height),
                Some(sha) => decode(&wings::open_file(&env, Some(&sha)), (width * 2.0) as u32, (height * 2.0) as u32),
                // wings bundled with the launcher: their own preview picture
                None => {
                    let all = wings::all(&env);
                    let local = all.iter().find(|w| w.item_id() == id)?;
                    decode(&wings::open_preview(&env, &local.id), ((width - 8.0) * 2.0) as u32, ((height - 8.0) * 2.0) as u32)
                }
            }
        },
        move |ui, image| {
            if let Some(image) = &image {
                DONE.with(|d| d.borrow_mut().insert(key, image.clone()));
            }
            if let Some(image) = image.filter(|_| ui.exists(view)) {
                ui.set_image(view, Some(image));
            }
        },
    );
}

/// Decoded at twice the display size at most, never the file's full resolution.
fn decode(bytes: &[u8], w: u32, h: u32) -> Option<Image> {
    if bytes.is_empty() {
        return None;
    }
    let picture = image::load_from_memory(bytes).ok()?;
    let picture = if picture.width() > w || picture.height() > h { picture.resize(w, h, image::imageops::FilterType::Triangle) } else { picture };
    let rgba = picture.to_rgba8();
    let argb: Vec<u32> = rgba.pixels().map(|p| u32::from(p[3]) << 24 | u32::from(p[0]) << 16 | u32::from(p[1]) << 8 | u32::from(p[2])).collect();
    Image::from_argb(rgba.width() as usize, rgba.height() as usize, &argb)
}

/// Frame 0 of a cape GIF, cropped to the outside of the cape (10 x 16 cape pixels of the 64 x 32 layout), enlarged with
/// nearest-neighbour to about twice the display height (cape textures are tiny pixel art).
fn cape_face(gif: &[u8], height: f64) -> Option<Image> {
    if gif.is_empty() {
        return None;
    }
    let decoded = velo_core::data::gif_frames::decode(gif).ok()?;
    let frame = &decoded.frames.first()?.image;
    let scale = (frame.width() / 64).max(1);
    let face = image::imageops::crop_imm(frame, scale, scale, (10 * scale).min(frame.width().saturating_sub(scale)), (16 * scale).min(frame.height().saturating_sub(scale))).to_image();
    let factor = (((height * 2.0 / f64::from(face.height().max(1))) + 0.5).floor() as u32).max(1);
    let scaled = image::imageops::resize(&face, face.width() * factor, face.height() * factor, image::imageops::FilterType::Nearest);
    let argb: Vec<u32> = scaled.pixels().map(|p| u32::from(p[3]) << 24 | u32::from(p[0]) << 16 | u32::from(p[1]) << 8 | u32::from(p[2])).collect();
    Image::from_argb(scaled.width() as usize, scaled.height() as usize, &argb)
}
