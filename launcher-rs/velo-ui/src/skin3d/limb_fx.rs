//! The hand and foot effects (`cosmetics/aura/LimbEffects`, bodywear `wear_fx_<id>`) as real geometry in a 3D player's
//! scene: every frame the effect code is run for the arms or legs, the cards it draws (pixel-art sprites of the aura
//! atlas, tinted) are collected in limb space (blocks, y down from the pivot) and put into one mesh next to the player's
//! own boxes - so they turn with the viewer, hide behind the body and stay on the arms and legs.
//!
//! The scene has one texture per material and no per-quad tint, so every sprite a card needs, tinted its colour, is
//! drawn into a sheet of small tiles (kept between frames, grown as new colours turn up) and the card's four corners
//! point at its tile.

use std::cell::RefCell;
use std::collections::HashMap;
use std::sync::Arc;

use velo_core::env::EnvRef;

use crate::effects::aura;
use crate::effects::java::{Arr, Out};
use crate::effects::limb;
use crate::node::NodeId;
use crate::scene3d::view::while_shown;
use crate::scene3d::{CullFace, Material, Mesh, Texture};
use crate::ui::Ui;

use super::model::{parts, JOINTS};

const FRAME_NANOS: u64 = 25_000_000;
/// A sprite's tile (pixels), the edge pixels repeated this far round it so the filtering and the mip levels never reach the next tile.
const TILE: usize = 32;
const PAD: usize = 3;
const CELL: usize = TILE + 2 * PAD;
const COLUMNS: usize = 14;
const SLOTS: usize = COLUMNS * COLUMNS;
const SIZE: usize = CELL * COLUMNS;
/// Alpha steps of a card (fading sparks).
const ALPHA_STEPS: f32 = 10.0;

type Quad = ([f32; 12], i32, i32, f32);

/// Collects the quads an effect draws: four corners (blocks), atlas cell, colour, alpha.
#[derive(Default)]
struct Collect {
    quads: RefCell<Vec<Quad>>,
}

impl Out for Collect {
    fn sprite(&self, _: f32, _: f32, _: f32, _: f32, _: i32, _: f32, _: i32) {}
    fn beam(&self, _: f32, _: f32, _: f32, _: f32, _: f32, _: f32, _: f32, _: i32, _: f32) {}
    fn panel(&self, _: f32, _: f32, _: f32, _: f32, _: f32, _: f32, _: f32, _: i32, _: i32, _: f32) {}
    fn quad(&self, c: Arr<f32>, cell: i32, rgb: i32, alpha: f32) {
        self.quads.borrow_mut().push((std::array::from_fn(|i| c.get(i as i32)), cell & 0xFFFF, rgb, alpha));
    }
}

/// The tinted sprites of the quads drawn so far, as tiles of one sheet.
struct Sheet {
    atlas: Arc<(usize, Vec<u32>)>,
    slots: HashMap<(i32, i32, i32), usize>,
    /// Black, only the alpha counts (the scene's diffuse map).
    diffuse: Vec<u32>,
    /// The premultiplied colour (the self-lit map).
    illum: Vec<u32>,
    dirty: bool,
}

impl Sheet {
    fn new(atlas: Arc<(usize, Vec<u32>)>) -> Sheet {
        Sheet { atlas, slots: HashMap::new(), diffuse: vec![0; SIZE * SIZE], illum: vec![0xFF00_0000; SIZE * SIZE], dirty: true }
    }

    /// The tile of `cell` tinted `rgb` at `alpha` (None: the atlas is missing, or the sheet is full).
    fn slot(&mut self, cell: i32, rgb: i32, alpha: f32) -> Option<usize> {
        let step = (alpha.clamp(0.0, 1.0) * ALPHA_STEPS).round() as i32;
        if step == 0 || self.atlas.1.is_empty() {
            return None;
        }
        let key = (cell, rgb & 0xFF_FFFF, step);
        if let Some(&slot) = self.slots.get(&key) {
            return Some(slot);
        }
        let slot = self.slots.len();
        if slot >= SLOTS {
            return None;
        }
        self.slots.insert(key, slot);
        self.paint(slot, key);
        self.dirty = true;
        Some(slot)
    }

    fn paint(&mut self, slot: usize, (cell, rgb, step): (i32, i32, i32)) {
        let (width, pixels) = (self.atlas.0, &self.atlas.1);
        let (cx, cy, size) = (aura::cell_x(cell) as usize, aura::cell_y(cell) as usize, aura::cell_size(cell) as usize);
        let (x0, y0) = ((slot % COLUMNS) * CELL, (slot / COLUMNS) * CELL);
        let alpha = step as f32 / ALPHA_STEPS;
        let tint = [(rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255];
        for py in 0..CELL {
            for px in 0..CELL {
                // the tile's own pixel, the edge pixel in the padding
                let (tx, ty) = (px.saturating_sub(PAD).min(TILE - 1), py.saturating_sub(PAD).min(TILE - 1));
                let (sx, sy) = (cx + (tx * size + size / 2) / TILE, cy + (ty * size + size / 2) / TILE);
                let texel = pixels.get(sy * width + sx).copied().unwrap_or(0);
                let a = ((texel >> 24) & 255) as f32 / 255.0 * alpha;
                let channel = |sh: u32, tint: i32| (((texel >> sh) & 255) as f32 * tint as f32 / 255.0) * a;
                let at = (y0 + py) * SIZE + x0 + px;
                self.diffuse[at] = ((a * 255.0).round() as u32) << 24;
                self.illum[at] = 0xFF00_0000 | (channel(16, tint[0]).round() as u32) << 16 | (channel(8, tint[1]).round() as u32) << 8 | channel(0, tint[2]).round() as u32;
            }
        }
    }

    /// The tile's corners in the sheet (u0, v0, u1, v1).
    fn uv(slot: usize) -> [f32; 4] {
        let (x0, y0) = ((slot % COLUMNS) * CELL + PAD, (slot / COLUMNS) * CELL + PAD);
        let s = SIZE as f32;
        [x0 as f32 / s, y0 as f32 / s, (x0 + TILE) as f32 / s, (y0 + TILE) as f32 / s]
    }

    fn textures(&self) -> (Arc<Texture>, Arc<Texture>) {
        (Texture::from_argb(SIZE, SIZE, &self.diffuse), Texture::from_argb(SIZE, SIZE, &self.illum))
    }
}

/// Draws the hand and foot effects `effects` (ids like "flamegloves", with a colour or -1) on both arms or both legs of the
/// 3D player of the viewer `viewer_node`, live. `effects` is asked a few times a second. `slim`: the player has slim arms.
pub fn attach(ui: &mut Ui, env: &EnvRef, viewer_node: NodeId, slim: bool, effects: impl Fn() -> Vec<(String, i32)> + 'static) {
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
    let mut sheet = Sheet::new(crate::wings3d::atlas(env));
    let body = parts(slim);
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
        let mut quads: Vec<([f32; 12], i32, i32, f32)> = Vec::new();
        for (id, rgb) in &shown {
            let hand = limb::is_hand(id);
            let (first, count) = if hand { (0, 2) } else { (2, 2) };
            for k in first..first + count {
                let half = if hand && slim { 1.5 } else { 2.0 };
                limb::draw_with(id, k % 2 == 1, time, 0.0, 0.0, *rgb, half, [0.0, -1.0, 0.0], 1.0, &collect);
                // the limb's origin: its joint, the box's middle a little to the side of it
                let joint = JOINTS[2 + k];
                let origin = [joint[0] as f32 + (body[2 + k].cx - joint[0]) as f32, joint[1] as f32, joint[2] as f32];
                for (c, cell, rgb, alpha) in collect.quads.borrow_mut().drain(..) {
                    let moved: [f32; 12] = std::array::from_fn(|i| c[i] * 16.0 + origin[i % 3]);
                    quads.push((moved, cell, rgb, alpha));
                }
            }
        }
        // soft sprites (glows, sparks: the atlas' big cells) last: the scene writes depth for every pixel it blends, so a glow drawn
        // first would hide what is behind its plane
        let (mut solid, soft): (Vec<Quad>, Vec<Quad>) = quads.into_iter().partition(|q| q.1 >= aura::PIXEL_CELLS);
        solid.extend(soft);
        if sheet.slots.len() + solid.len() > SLOTS {
            sheet = Sheet::new(sheet.atlas.clone());
        }
        let mut data = Mesh::new();
        for (c, cell, rgb, alpha) in &solid {
            let Some(slot) = sheet.slot(*cell, *rgb, *alpha) else { continue };
            let uv = Sheet::uv(slot);
            let p_base = (data.points.len() / 3) as i32;
            data.points.extend_from_slice(c);
            let t = (data.tex_coords.len() / 2) as i32;
            // the corners are top-left, bottom-left, bottom-right, top-right of the sprite
            data.tex_coords.extend_from_slice(&[uv[0], uv[1], uv[0], uv[3], uv[2], uv[3], uv[2], uv[1]]);
            for k in [0, 1, 2, 0, 2, 3] {
                data.faces.extend_from_slice(&[p_base + k, t + k]);
            }
        }
        let visible = !data.faces.is_empty();
        let maps = (visible && sheet.dirty).then(|| {
            sheet.dirty = false;
            sheet.textures()
        });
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

    fn quads_of(id: &str, left: bool, time: f32, rgb: i32, half: f32, detail: f32) -> Vec<Quad> {
        let out = Collect::default();
        limb::draw_with(id, left, time, 0.0, 0.0, rgb, half, [0.0, -1.0, 0.0], detail, &out);
        out.quads.into_inner()
    }

    #[test]
    fn every_effect_draws_something() {
        for id in limb::HANDS.iter().chain(limb::FEET.iter()) {
            for detail in [1.0, 0.5, 0.2] {
                let quads = quads_of(id, false, 1.3, -1, 2.0, detail);
                println!("{id} detail {detail}: {} quads", quads.len());
                assert!(!quads.is_empty(), "{id} draws nothing at detail {detail}");
            }
        }
    }

    /// One frame never needs more tiles than the sheet has, even with a hand and a foot effect on both limbs, in many colours.
    #[test]
    fn a_frame_fits_the_sheet() {
        let mut worst = 0;
        for step in 0..300 {
            let time = step as f32 * 0.137;
            let mut keys = std::collections::HashSet::new();
            for id in limb::HANDS.iter().chain(limb::FEET.iter()) {
                for left in [false, true] {
                    for (cell, rgb, alpha) in quads_of(id, left, time, -1, 2.0, 1.0).into_iter().map(|q| (q.1, q.2, q.3)) {
                        keys.insert((cell, rgb, (alpha * ALPHA_STEPS).round() as i32));
                    }
                }
            }
            worst = worst.max(keys.len());
        }
        println!("most tiles in a frame, every effect on both sides: {worst} of {SLOTS}");
        assert!(worst < SLOTS);
    }

    /// Numbers to compare with the Java effect code (`LimbDump`): the quad count, the sum of every coordinate in pixels and of
    /// the atlas cells and colours, for every effect over many moments, standing and walking, at every detail step.
    #[test]
    fn dump_for_parity() {
        for (id, rgb) in [("flamegloves", -1), ("frostgloves", 0x3FA0FF), ("voltgloves", -1), ("flameboots", -1), ("voidboots", -1), ("galeboots", 0x55AA33)] {
            for (left, mv, detail) in [(false, 0.0, 1.0), (true, 0.7, 1.0), (false, 0.3, 0.5), (true, 0.0, 0.2)] {
                let (mut count, mut sum, mut cells, mut colours) = (0usize, 0f64, 0i64, 0i64);
                for step in 0..40 {
                    let out = Collect::default();
                    limb::draw_with(id, left, step as f32 * 0.173, step as f32 * 0.4, mv, rgb, if left { 1.5 } else { 2.0 }, [0.0, -1.0, 0.0], detail, &out);
                    for q in out.quads.into_inner() {
                        count += 1;
                        sum += q.0.iter().map(|v| *v as f64 * 16.0).sum::<f64>();
                        cells += q.1 as i64;
                        colours += q.2 as i64;
                    }
                }
                println!("PARITY {id} {} {count} {sum:.0} {cells} {colours}", detail);
            }
        }
    }

    /// Short effects: nothing rises more than about a limb's width past the wrist / ankle (a hand starts at y 6, a knee is at 6).
    #[test]
    fn effects_stay_at_hand_and_foot() {
        for id in limb::HANDS.iter().chain(limb::FEET.iter()) {
            let top = if limb::is_hand(id) { 3.0 } else { 5.0 };
            for mv in [0.0, 1.0] {
                for step in 0..400 {
                    let out = Collect::default();
                    limb::draw_with(id, step % 2 == 0, step as f32 * 0.071, 0.0, mv, -1, 2.0, [0.0, -1.0, 0.0], 1.0, &out);
                    for q in out.quads.into_inner() {
                        // cell 0 is the soft glow: its edge is invisible
                        if q.1 == 0 {
                            continue;
                        }
                        let highest = (0..4).map(|i| q.0[i * 3 + 1] * 16.0).fold(f32::MAX, f32::min);
                        assert!(highest >= top, "{id} reaches y {highest}");
                    }
                }
            }
        }
    }
}
