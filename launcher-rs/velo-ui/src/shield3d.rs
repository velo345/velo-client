//! A shield skin in 3D: the catalog model's cuboids with the base texture lit and the glow frames on top as the
//! self-illumination map, turning on its own and by hand so both sides show.

use std::cell::{Cell, RefCell};
use std::path::Path;
use std::rc::Rc;
use std::sync::Arc;

use velo_core::data::shields::ShieldModel;

use crate::event::EventType;
use crate::image::Image;
use crate::node::NodeId;
use crate::scene3d::view::{sub_scene, while_shown_paced};
use crate::scene3d::{CullFace, Material, MaterialId, Mesh, Scene3D, Texture, Transform, TransformId, N3};
use crate::skin3d::model::{viewer_lights, x_rotate, y_rotate};
use crate::ui::Ui;

/// Everything a viewer needs, decoded (build it off the UI thread).
pub struct Art {
    mesh: Mesh,
    base: Arc<Texture>,
    glow: Vec<Arc<Texture>>,
    frame_ms: u64,
}

/// Pixel art is enlarged without smoothing first: the 3D textures are always sampled linearly.
fn texture(w: usize, h: usize, argb: &[u32], smooth: bool) -> Arc<Texture> {
    let k = if smooth { 1 } else { (512usize.div_ceil(w.max(h).max(1))).clamp(1, 16) };
    if k == 1 {
        return Texture::from_argb(w, h, argb);
    }
    let mut out = Vec::with_capacity(w * k * h * k);
    for y in 0..h * k {
        let row = &argb[(y / k) * w..(y / k) * w + w];
        for p in row {
            out.extend(std::iter::repeat_n(*p, k));
        }
    }
    Texture::from_argb(w * k, h * k, &out)
}

fn pixels(file: &Path) -> Option<(usize, usize, Vec<u32>)> {
    let image = Image::from_path(file)?;
    let (w, h) = (image.width() as usize, image.height() as usize);
    let argb = image.argb_pixels();
    (w > 0 && h > 0 && argb.len() == w * h).then_some((w, h, argb))
}

/// Blockbench (y up, front to -z) -> the scene (y down): half a turn around x, so nothing is mirrored.
fn mesh_of(model: &ShieldModel) -> Mesh {
    let mut mesh = Mesh::new();
    for (i, q) in model.quads().iter().enumerate() {
        let at = (i * 4) as i32;
        for k in 0..4 {
            mesh.points.extend([q.corners[k][0], -q.corners[k][1], -q.corners[k][2]]);
            mesh.tex_coords.extend(q.uv[k]);
        }
        // corners go clockwise seen from outside; faces want them counter-clockwise
        for tri in [[0, 3, 2], [0, 2, 1]] {
            for c in tri {
                mesh.faces.extend([at + c, at + c]);
            }
            mesh.smoothing.push(1 << (i % 31));
        }
    }
    mesh
}

/// Decodes the textures and builds the mesh. `glow_file`: the strip of `model.frames` frames, top to bottom.
pub fn load(model: &ShieldModel, texture_file: &Path, glow_file: Option<&Path>) -> Option<Art> {
    let (w, h, argb) = pixels(texture_file)?;
    let base = texture(w, h, &argb, model.smooth);
    let mut glow = Vec::new();
    if let Some((gw, gh, strip)) = glow_file.filter(|_| model.frames > 0).and_then(pixels) {
        let fh = gh / model.frames;
        if fh > 0 {
            for i in 0..model.frames {
                glow.push(texture(gw, fh, &strip[i * fh * gw..(i + 1) * fh * gw], model.smooth));
            }
        }
    }
    let mesh = mesh_of(model);
    (mesh.face_count() > 0).then_some(Art { mesh, base, glow, frame_ms: model.frame_ms.max(10) })
}

struct Built {
    scene: Scene3D,
    root: N3,
    camera: N3,
    shield: N3,
    yaw: TransformId,
    materials: Vec<MaterialId>,
    /// the camera's z at rest
    home: f64,
}

/// At `start` = 180 the front faces the camera.
fn build(art: Art, start: f64) -> Built {
    let mut scene = Scene3D::new();
    let (lo, hi) = art.mesh.bounds().unwrap_or(([-6.0, -11.0, -5.0], [6.0, 11.0, 2.0]));
    let materials = materials_of(&mut scene, &art);
    let mesh = scene.add_mesh(art.mesh);
    let shield = scene.mesh_view(mesh, materials[0]);
    scene.set_cull_face(shield, CullFace::None);
    // turns around the plate's middle, not the handle's
    scene.add_transform(shield, Transform::Translate([-(lo[0] + hi[0]) / 2.0, -(lo[1] + hi[1]) / 2.0, 0.0]));
    let rig = scene.group();
    scene.add_child(rig, shield);
    let yaw = scene.add_transform(rig, y_rotate(start));
    let camera = scene.camera(30.0, 0.1, 1000.0);
    let home = -(hi[1] - lo[1]).max(hi[0] - lo[0]).max(16.0) * 2.6;
    scene.set_translate_z(camera, home);
    let root = scene.group();
    scene.add_children(root, &[rig, camera]);
    viewer_lights(&mut scene, root);
    Built { scene, root, camera, shield, yaw, materials, home }
}

/// Puts the shield into the left hand of an idle player (`viewer`); false for other nodes. Held like the game's off
/// hand: the handle in the fist, the plate just outside the arm, upright with its front outwards and a little ahead.
pub fn hold(ui: &mut Ui, viewer: NodeId, art: Art) -> bool {
    let Some(arm) = ui.data::<crate::skin3d::LeftArm>(viewer).map(|a| (*a).clone()) else { return false };
    let frame_ms = art.frame_ms;
    let (shield, materials) = arm.view.update(ui, |s| {
        let (elbow, shield, materials) = attach(s, arm.bone, arm.outer, art);
        arm.shield.set(Some(elbow));
        (shield, materials)
    });
    if materials.len() > 1 {
        let view = arm.view.clone();
        let mut shown = 0;
        while_shown_paced(ui, viewer, Some(view.pace()), move |ui, now| {
            let frame = (now / 1_000_000 / frame_ms) as usize % materials.len();
            if frame != shown {
                shown = frame;
                view.update(ui, |s| s.set_material(shield, materials[frame]));
            }
        });
    }
    true
}

/// How far the held handle reaches back from the plate (mesh z; the plate is at 1..2).
const HANDLE_END: f32 = -2.5;

/// Hangs the shield on the left arm's `bone` (`outer`: model x of the arm's outer face) and returns the two elbow
/// transforms, the plate and its material per animation frame.
fn attach(s: &mut Scene3D, bone: N3, outer: f64, mut art: Art) -> ([TransformId; 2], N3, Vec<MaterialId>) {
    let (lo, hi) = art.mesh.bounds().unwrap_or(([-6.0, -11.0, -5.0], [6.0, 11.0, 2.0]));
    // the game's handle is deeper than an arm is wide: end it inside the fist, not in front of the body
    for p in art.mesh.points.chunks_exact_mut(3) {
        p[2] = p[2].max(HANDLE_END);
    }
    let materials = materials_of(s, &art);
    let mesh = s.add_mesh(art.mesh);
    let shield = s.mesh_view(mesh, materials[0]);
    s.set_cull_face(shield, CullFace::None);
    s.add_transform(shield, Transform::Translate([-(lo[0] + hi[0]) / 2.0, -(lo[1] + hi[1]) / 2.0, 0.0]));
    // turned to face outwards, and stood upright against the arm's forward reach
    let grip = s.group();
    s.add_child(grip, shield);
    s.add_transform(grip, x_rotate(-crate::skin3d::HOLD_PITCH));
    s.add_transform(grip, y_rotate(98.0));
    // the elbow first (the idle viewer turns it while an emote bends the arm), then out to the fist
    let held = s.group();
    s.add_child(held, grip);
    let elbow = [s.add_transform(held, crate::skin3d::elbow(0.0, [1.0, 0.0, 0.0])), s.add_transform(held, crate::skin3d::elbow(0.0, [0.0, 0.0, 1.0]))];
    // clear of the sleeve's outer layer; the handle ends above the hand's underside
    s.add_transform(held, Transform::Translate([outer + 0.35, 0.75, 0.0]));
    s.add_child(bone, held);
    (elbow, shield, materials)
}

/// One material per glow frame (one in all when nothing glows).
fn materials_of(s: &mut Scene3D, art: &Art) -> Vec<MaterialId> {
    if art.glow.is_empty() {
        vec![s.add_material(Material { diffuse_map: Some(art.base.clone()), ..Default::default() })]
    } else {
        art.glow.iter().map(|g| s.add_material(Material { diffuse_map: Some(art.base.clone()), self_illum_map: Some(g.clone()), ..Default::default() })).collect()
    }
}

/// The viewer: front at a three-quarter angle first, then a slow spin; `interactive` = drag to turn, wheel to zoom.
pub fn create(ui: &mut Ui, art: Art, interactive: bool) -> NodeId {
    let frame_ms = art.frame_ms;
    let start = 180.0 - 28.0;
    let Built { scene, root, camera, shield, yaw, materials, home } = build(art, start);
    let view = sub_scene(ui, scene, root, camera);
    let wrapper = view.wrapper();
    ui.set_pick_on_bounds(wrapper, interactive);

    let angle = Rc::new(Cell::new(start));
    let touched = Rc::new(Cell::new(false));
    if interactive {
        let last_x = Rc::new(Cell::new(0.0));
        let (x, t) = (last_x.clone(), touched.clone());
        ui.on_mouse_pressed(wrapper, move |_, e| {
            x.set(e.scene_x);
            t.set(true);
        });
        let (x, t, a, v) = (last_x, touched.clone(), angle.clone(), view.clone());
        ui.on_mouse_dragged(wrapper, move |ui, e| {
            a.set(a.get() + (e.scene_x - x.get()) * 0.5);
            x.set(e.scene_x);
            t.set(true);
            v.update(ui, |s| s.set_transform(yaw, y_rotate(a.get())));
        });
        let (v, z) = (view.clone(), Rc::new(Cell::new(home)));
        ui.add_event_handler(wrapper, EventType::Scroll, move |ui, e| {
            z.set((z.get() + e.delta_y * 0.15).clamp(home * 1.8, home * 0.45));
            v.update(ui, |s| s.set_translate_z(camera, z.get()));
            e.consume();
        });
    }
    let v = view.clone();
    let last = RefCell::new(0u64);
    let mut interaction: Option<u64> = None;
    let mut shown = 0usize;
    while_shown_paced(ui, wrapper, Some(view.pace()), move |ui, now| {
        if touched.replace(false) {
            interaction = Some(now);
        }
        let mut last = last.borrow_mut();
        let dt = if *last == 0 { 0.0 } else { ((now - *last) as f64 / 1e9).min(0.05) };
        *last = now;
        let spin = interaction.is_none_or(|t| now - t > 3_000_000_000);
        if spin {
            angle.set(angle.get() + dt * 30.0);
        }
        let frame = if materials.len() > 1 { (now / 1_000_000 / frame_ms) as usize % materials.len() } else { 0 };
        if !spin && frame == shown {
            return;
        }
        shown = frame;
        v.update(ui, |s| {
            s.set_transform(yaw, y_rotate(angle.get()));
            s.set_material(shield, materials[frame]);
        });
    });
    wrapper
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::color::Rgba;
    use crate::scene3d::RenderParams;
    use serde_json::json;

    /// The front (north) face's left half is red, its right half blue; the back is green.
    fn art() -> Art {
        let model = ShieldModel::parse(&json!({"tex": [4, 1], "smooth": false, "boxes": [
            {"from": [-6, -11, -2], "to": [6, 11, -1], "faces": {"north": [0, 0, 2, 1], "south": [2, 0, 4, 1]}}
        ]}))
        .unwrap();
        let mesh = mesh_of(&model);
        let base = texture(4, 1, &[0xFFFF0000, 0xFF0000FF, 0xFF00FF00, 0xFF00FF00], false);
        Art { mesh, base, glow: Vec::new(), frame_ms: 50 }
    }

    fn render(yaw: f64) -> (usize, Vec<u32>) {
        let b = build(art(), yaw);
        let frame = b.scene.render(b.root, &RenderParams { width: 120.0, height: 160.0, scale: 1.0, camera: b.camera, fill: Rgba::TRANSPARENT, antialiasing: false });
        (frame.w, frame.argb)
    }

    #[test]
    fn front_is_not_mirrored_and_back_shows_when_turned() {
        let (w, px) = render(180.0);
        let at = |x: usize, y: usize| px[y * w + x];
        let (left, right) = (at(w / 2 - 10, 80), at(w / 2 + 10, 80));
        // seen from the front: red on the viewer's left, blue on the right
        assert!((left >> 16) & 255 > 60 && left & 255 < 40, "left {left:08x}");
        assert!(right & 255 > 60 && (right >> 16) & 255 < 40, "right {right:08x}");
        let (w, px) = render(0.0);
        let mid = px[80 * w + w / 2];
        assert!((mid >> 8) & 255 > 60 && (mid >> 16) & 255 < 40, "back {mid:08x}");
    }

    /// Contact sheet of the held shield: `VELO_SHIELD_SHEET=<dir with steve-wide.png, steve-slim.png> cargo test`.
    #[test]
    #[ignore]
    fn held_sheet() {
        use crate::skin3d::{apply_idle, blend_emote, idle_pose, idle_scene, Skin, HOLD_PITCH};
        let dir = std::path::PathBuf::from(std::env::var("VELO_SHIELD_SHEET").unwrap());
        let seed = Path::new(env!("CARGO_MANIFEST_DIR")).join("../../server/cosmetics-seed");
        let read = |f: &Path| serde_json::from_slice::<serde_json::Value>(&std::fs::read(f).unwrap()).unwrap();
        let catalog = read(&seed.join("seed.json"));
        let item = catalog["items"].as_array().unwrap().iter().find(|i| i["assets"]["texture"] == "shields/lionheart.png" || i["files"]["texture"] == "shields/lionheart.png").cloned();
        let model = item.map(|i| i["model"].clone()).unwrap_or_else(|| catalog["items"][313]["model"].clone());
        let model = ShieldModel::parse(&model).unwrap();
        let shot = |slim: bool, yaw_at: f64, emote: Option<(&str, f64)>, distance: f64| {
            let skin = Skin::from_png(&std::fs::read(dir.join(if slim { "steve-slim.png" } else { "steve-wide.png" })).unwrap()).unwrap();
            let mut i = idle_scene(&skin, slim, false);
            let art = load(&model, &seed.join("shields/lionheart.png"), None).unwrap();
            let (elbow, ..) = attach(&mut i.scene, i.bones[3], if slim { 7.0 } else { 8.0 }, art);
            let mut pose = idle_pose(1.0, 0.0, 0.0, 0.0);
            pose.angles[3][2] = HOLD_PITCH + pose.angles[3][2] * 0.2;
            if let Some((name, at)) = emote {
                let a = velo_core::data::emotes::parse(name, &read(&seed.join(format!("emotes/{name}.vemote.json")))).unwrap();
                let mut e = crate::emote_figure::REST;
                let folds = a.pose_bent(at * a.duration() * a.fps, &mut e);
                blend_emote(&mut pose, &e, folds.as_ref(), 1.0, 0.0);
            }
            apply_idle(&mut i.scene, &i.joints, &mut i.limbs, i.rig, &pose);
            let [bx, bz] = pose.folds[1].map(|v| f64::from(v).to_degrees());
            i.scene.set_transform(elbow[0], crate::skin3d::elbow(bx, [1.0, 0.0, 0.0]));
            i.scene.set_transform(elbow[1], crate::skin3d::elbow(bz, [0.0, 0.0, 1.0]));
            i.scene.set_transform(i.yaw, y_rotate(yaw_at));
            // close-ups aim at the shield arm
            let aim = if distance < 100.0 { 7.0 * yaw_at.to_radians().cos() } else { 0.0 };
            i.scene.set_translate(i.camera, aim, -0.5, -distance);
            i.scene.render(i.root, &RenderParams { width: 320.0, height: 440.0, scale: 1.0, camera: i.camera, fill: Rgba::rgb(36, 38, 48), antialiasing: true })
        };
        // front, three-quarter and side of the shield arm, then the other side and the back
        let yaws = [0.0, 45.0, 90.0, -45.0, -90.0, 180.0];
        let rows = [(false, None), (true, None), (false, None), (true, None), (false, Some(("cheer", 0.4))), (false, Some(("bow", 0.5))), (true, Some(("dab_groove", 0.5))), (false, Some(("zombie_dance", 0.3)))];
        let mut sheet = image::RgbaImage::new(320 * yaws.len() as u32, 440 * rows.len() as u32);
        for (r, (slim, emote)) in rows.into_iter().enumerate() {
            for (c, yaw) in yaws.into_iter().enumerate() {
                let frame = shot(slim, yaw, emote, if r < 2 { 90.0 } else { 110.0 });
                for (k, p) in frame.argb.iter().enumerate() {
                    let px = image::Rgba([(p >> 16) as u8, (p >> 8) as u8, *p as u8, 255]);
                    sheet.put_pixel((c * 320 + k % frame.w) as u32, (r * 440 + k / frame.w) as u32, px);
                }
            }
        }
        sheet.save(dir.join("sheet.png")).unwrap();
    }
}
