//! The hand and foot effects (`cosmetics/aura/LimbEffects`, bodywear `wear_fx_<id>`) as real geometry in a 3D player's
//! scene: every frame the effect code is run for the arms or legs, its little shaded boxes are collected in limb space
//! (blocks, y down from the pivot) and put into one mesh next to the player's own boxes - so they turn with the viewer,
//! hide behind the body and stay on the arms and legs.

use std::cell::RefCell;
use std::collections::HashMap;

use crate::effects::java::{Arr, Out};
use crate::effects::limb;
use crate::node::NodeId;
use crate::scene3d::view::while_shown;
use crate::scene3d::{CullFace, Material, Mesh, Texture};
use crate::ui::Ui;

use super::model::JOINTS;

const FRAME_NANOS: u64 = 25_000_000;
const CELL: usize = 4;
const COLUMNS: usize = 32;
const SIZE: usize = CELL * COLUMNS;
/// Alpha steps of the palette (fading puffs).
const ALPHA_STEPS: f32 = 8.0;

/// Collects the quads an effect draws: four corners (blocks), colour, alpha.
#[derive(Default)]
struct Collect {
    quads: RefCell<Vec<([f32; 12], i32, f32)>>,
}

impl Out for Collect {
    fn sprite(&self, _: f32, _: f32, _: f32, _: f32, _: i32, _: f32, _: i32) {}
    fn beam(&self, _: f32, _: f32, _: f32, _: f32, _: f32, _: f32, _: f32, _: i32, _: f32) {}
    fn panel(&self, _: f32, _: f32, _: f32, _: f32, _: f32, _: f32, _: f32, _: i32, _: i32, _: f32) {}
    fn quad(&self, c: Arr<f32>, _cell: i32, rgb: i32, alpha: f32) {
        self.quads.borrow_mut().push((std::array::from_fn(|i| c.get(i as i32)), rgb, alpha));
    }
}

/// Solid colour cells (with their alpha) of one frame's quads. The box shading is part of a quad's colour and the boxes
/// turn, so nearly every quad has a new colour every frame: the palette starts empty each frame.
#[derive(Default)]
struct Palette {
    slots: HashMap<(i32, i32), usize>,
    argb: Vec<u32>,
}

impl Palette {
    fn slot(&mut self, rgb: i32, alpha: f32) -> usize {
        let a = (alpha.clamp(0.0, 1.0) * ALPHA_STEPS).round() as i32;
        let next = self.argb.len();
        if let Some(&slot) = self.slots.get(&(rgb, a)) {
            return slot;
        }
        if next >= COLUMNS * COLUMNS {
            return 0;
        }
        self.slots.insert((rgb, a), next);
        self.argb.push(((a as f32 / ALPHA_STEPS * 255.0).round() as u32) << 24 | (rgb as u32 & 0xFF_FFFF));
        next
    }

    /// The diffuse map (black, only its alpha counts) and the self-lit colour (premultiplied: the box shading is in it).
    fn textures(&self) -> (std::sync::Arc<Texture>, std::sync::Arc<Texture>) {
        let mut diffuse = vec![0u32; SIZE * SIZE];
        let mut illum = vec![0u32; SIZE * SIZE];
        for (i, argb) in self.argb.iter().enumerate() {
            let (x0, y0) = ((i % COLUMNS) * CELL, (i / COLUMNS) * CELL);
            let a = argb >> 24;
            let c = |sh: u32| ((argb >> sh) & 255) * a / 255;
            for y in y0..y0 + CELL {
                diffuse[y * SIZE + x0..y * SIZE + x0 + CELL].fill(a << 24);
                illum[y * SIZE + x0..y * SIZE + x0 + CELL].fill(0xFF00_0000 | c(16) << 16 | c(8) << 8 | c(0));
            }
        }
        (Texture::from_argb(SIZE, SIZE, &diffuse), Texture::from_argb(SIZE, SIZE, &illum))
    }
}

/// Draws the hand and foot effects `effects` (ids like "shards", with a colour or -1) on both arms or both legs of the
/// 3D player of the viewer `viewer_node`, live. `effects` is asked a few times a second.
pub fn attach(ui: &mut Ui, viewer_node: NodeId, effects: impl Fn() -> Vec<(String, i32)> + 'static) {
    let Some(viewer) = super::viewer(ui, viewer_node) else { return };
    let view = viewer.view.clone();
    let (mesh, material, node) = view.update(ui, |s| {
        let mesh = s.add_mesh(Mesh::new());
        let material = s.add_material(Material::default());
        let node = s.mesh_view(mesh, material);
        s.set_cull_face(node, CullFace::None);
        s.set_visible(node, false);
        s.add_child(viewer.model, node);
        (mesh, material, node)
    });
    let mut shown: Vec<(String, i32)> = Vec::new();
    let mut last: Option<u64> = None;
    let mut start: Option<u64> = None;
    let mut frames = 0u32;
    while_shown(ui, viewer_node, move |ui, now| {
        if last.is_some_and(|l| now - l < FRAME_NANOS) {
            return;
        }
        last = Some(now);
        // what is worn (and its colour) is read a few times a second, not every frame
        if frames % 6 == 0 {
            shown = effects();
        }
        frames = frames.wrapping_add(1);
        let time = (now - *start.get_or_insert(now)) as f32 / 1e9;
        let collect = Collect::default();
        let mut quads: Vec<([f32; 12], i32, f32, usize)> = Vec::new();
        for (id, rgb) in &shown {
            let (first, count) = if limb::is_hand(id) { (0, 2) } else { (2, 2) };
            for k in first..first + count {
                limb::draw(id, k % 2 == 1, time, 0.0, 0.0, *rgb, &collect);
                let pivot = JOINTS[2 + k];
                for (c, rgb, alpha) in collect.quads.borrow_mut().drain(..) {
                    let moved: [f32; 12] = std::array::from_fn(|i| c[i] * 16.0 + pivot[i % 3] as f32);
                    quads.push((moved, rgb, alpha, 0));
                }
            }
        }
        let mut palette = Palette::default();
        let mut data = Mesh::new();
        for (c, rgb, alpha, slot) in quads.iter_mut() {
            if *alpha < 0.5 / ALPHA_STEPS {
                continue;
            }
            *slot = palette.slot(*rgb, *alpha);
            let p_base = (data.points.len() / 3) as i32;
            data.points.extend_from_slice(c);
            let t = (data.tex_coords.len() / 2) as i32;
            let (u, v) = (((*slot % COLUMNS) * CELL + CELL / 2) as f32 / SIZE as f32, ((*slot / COLUMNS) * CELL + CELL / 2) as f32 / SIZE as f32);
            data.tex_coords.extend_from_slice(&[u, v]);
            for k in [0, 1, 2, 0, 2, 3] {
                data.faces.extend_from_slice(&[p_base + k, t]);
            }
        }
        let visible = !data.faces.is_empty();
        let maps = visible.then(|| palette.textures());
        view.update(ui, |s| {
            *s.mesh_mut(mesh) = data;
            s.set_visible(node, visible);
            if let Some((diffuse, illum)) = maps {
                let m = s.material_mut(material);
                m.diffuse_map = Some(diffuse);
                m.self_illum_map = Some(illum);
            }
        });
    });
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn every_effect_draws_something() {
        for id in limb::HANDS.iter().chain(limb::FEET.iter()) {
            let out = Collect::default();
            limb::draw(id, false, 1.3, 0.0, 0.0, -1, &out);
            let quads = out.quads.borrow();
            let (min, max) = quads.iter().fold(([9e9f32; 3], [-9e9f32; 3]), |(mut lo, mut hi), (c, _, _)| {
                for k in 0..12 {
                    lo[k % 3] = lo[k % 3].min(c[k] * 16.0);
                    hi[k % 3] = hi[k % 3].max(c[k] * 16.0);
                }
                (lo, hi)
            });
            println!("{id}: {} quads, {min:?} .. {max:?}", quads.len());
            assert!(!quads.is_empty(), "{id} draws nothing");
        }
    }

    /// One frame never needs more colour cells than the palette has, even with a hand and a foot effect on both limbs.
    #[test]
    fn a_frame_fits_the_palette() {
        let mut worst = 0;
        for step in 0..300 {
            let time = step as f32 * 0.137;
            let mut palette = Palette::default();
            for id in ["shards", "anklet", "sparks", "heelwings", "runes", "dust"] {
                for left in [false, true] {
                    let out = Collect::default();
                    limb::draw(id, left, time, 0.0, 0.0, -1, &out);
                    for (_, rgb, alpha) in out.quads.borrow().iter() {
                        palette.slot(*rgb, *alpha);
                    }
                }
            }
            worst = worst.max(palette.argb.len());
        }
        println!("most colour cells in a frame, all six effects on both sides: {worst} of {}", COLUMNS * COLUMNS);
        assert!(worst < COLUMNS * COLUMNS);
    }
}
