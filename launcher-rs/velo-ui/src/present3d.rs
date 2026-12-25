//! Port of `AdventCalendar.Present3D`'s scene: the wrapped box with a ribbon and a bow, lit like in Java, seen by a
//! camera tilted 22 degrees. The screen drives it (drop, shake, pop, idle spin) through the setters.

use crate::color::Rgba;
use crate::scene3d::view::{sub_scene, SubScene};
use crate::scene3d::{Material, Scene3D, Transform, TransformId, N3};
use crate::ui::Ui;

/// The 320 x 320 sub scene (translated up 20) and the handles the animations move.
#[derive(Clone)]
pub struct Present3D {
    pub view: SubScene,
    gift: N3,
    lid: N3,
    spin_y: TransformId,
    tilt_z: TransformId,
    lid_x: TransformId,
}

fn material(s: &mut Scene3D, color: Rgba) -> crate::scene3d::MaterialId {
    s.add_material(Material { diffuse_color: color, specular_color: Some(Rgba { r: 1.0, g: 1.0, b: 1.0, a: 0.35 }), specular_power: 18.0, ..Default::default() })
}

fn axis(x: f64, y: f64, z: f64) -> [f64; 3] {
    [x, y, z]
}

impl Present3D {
    pub fn new(ui: &mut Ui) -> Present3D {
        let mut s = Scene3D::new();
        let paper = material(&mut s, Rgba::web("#C8202E"));
        let paper_light = material(&mut s, Rgba::web("#E0303E"));
        let ribbon = material(&mut s, Rgba::web("#F2C24A"));
        let gold = material(&mut s, Rgba::web("#D9A633"));
        let body = s.cuboid(1.6, 1.3, 1.6, paper);
        let ribbon_a = s.cuboid(0.3, 1.32, 1.62, ribbon);
        let ribbon_b = s.cuboid(1.62, 1.32, 0.3, ribbon);
        let lid_box = s.cuboid(1.76, 0.34, 1.76, paper_light);
        let lid_a = s.cuboid(0.32, 0.36, 1.78, ribbon);
        let lid_b = s.cuboid(1.78, 0.36, 0.32, ribbon);
        let bow_left = s.cuboid(0.56, 0.3, 0.2, ribbon);
        s.set_translate(bow_left, -0.26, -0.3, 0.0);
        s.set_rotate(bow_left, -32.0);
        let bow_right = s.cuboid(0.56, 0.3, 0.2, ribbon);
        s.set_translate(bow_right, 0.26, -0.3, 0.0);
        s.set_rotate(bow_right, 32.0);
        let knot = s.cuboid(0.22, 0.22, 0.24, gold);
        s.set_translate_y(knot, -0.26);
        let lid = s.group();
        s.add_children(lid, &[lid_box, lid_a, lid_b, bow_left, bow_right, knot]);
        s.set_translate_y(lid, -0.82);
        let lid_x = s.add_transform(lid, Transform::Rotate { angle: 0.0, pivot: [0.0; 3], axis: axis(1.0, 0.0, 0.0) });
        let gift = s.group();
        s.add_children(gift, &[body, ribbon_a, ribbon_b, lid]);
        let tilt_z = s.add_transform(gift, Transform::Rotate { angle: 0.0, pivot: [0.0; 3], axis: axis(0.0, 0.0, 1.0) });
        let spin_y = s.add_transform(gift, Transform::Rotate { angle: -28.0, pivot: [0.0; 3], axis: axis(0.0, 1.0, 0.0) });

        let ambient = s.ambient_light(Rgba::rgb(120, 120, 140));
        let key = s.point_light(Rgba::rgb(255, 240, 220));
        s.set_translate(key, -3.0, -4.0, -5.0);
        let rim = s.point_light(Rgba::rgb(90, 140, 255));
        s.set_translate(rim, 4.0, -1.0, 3.0);
        let world = s.group();
        s.add_children(world, &[gift, ambient, key, rim]);
        let camera = s.camera(32.0, 0.1, 100.0);
        s.add_transform(camera, Transform::Rotate { angle: -22.0, pivot: [0.0; 3], axis: axis(1.0, 0.0, 0.0) });
        s.add_transform(camera, Transform::Translate([0.0, 0.0, -7.4]));
        let view = sub_scene(ui, s, world, camera);
        ui.set_pref_size(view.wrapper(), 320.0, 320.0);
        ui.set_min_size(view.wrapper(), 320.0, 320.0);
        ui.set_max_size(view.wrapper(), 320.0, 320.0);
        ui.set_translate_y(view.wrapper(), -20.0);
        Present3D { view, gift, lid, spin_y, tilt_z, lid_x }
    }

    pub fn node(&self) -> crate::node::NodeId {
        self.view.wrapper()
    }

    fn set(&self, ui: &mut Ui, f: impl FnOnce(&mut Scene3D)) {
        self.view.update(ui, f);
    }

    /// `gift.setTranslateY`
    pub fn set_gift_y(&self, ui: &mut Ui, y: f64) {
        let g = self.gift;
        self.set(ui, |s| s.set_translate_y(g, y));
    }

    /// `gift.setScaleX/Y/Z` (about the middle of the gift's bounds, as JavaFX does)
    pub fn set_gift_scale(&self, ui: &mut Ui, x: f64, y: f64, z: f64) {
        let g = self.gift;
        self.set(ui, |s| s.set_scale(g, x, y, z));
    }

    /// The idle turn / the wobble before it opens (degrees)
    pub fn set_spin(&self, ui: &mut Ui, degrees: f64) {
        let t = self.spin_y;
        self.set(ui, |s| s.set_transform(t, Transform::Rotate { angle: degrees, pivot: [0.0; 3], axis: axis(0.0, 1.0, 0.0) }));
    }

    pub fn set_tilt(&self, ui: &mut Ui, degrees: f64) {
        let t = self.tilt_z;
        self.set(ui, |s| s.set_transform(t, Transform::Rotate { angle: degrees, pivot: [0.0; 3], axis: axis(0.0, 0.0, 1.0) }));
    }

    /// The lid flying off: its y, z and the turn about x.
    pub fn set_lid(&self, ui: &mut Ui, y: f64, z: f64, degrees: f64) {
        let (lid, t) = (self.lid, self.lid_x);
        self.set(ui, |s| {
            s.set_translate(lid, 0.0, y, z);
            s.set_transform(t, Transform::Rotate { angle: degrees, pivot: [0.0; 3], axis: axis(1.0, 0.0, 0.0) });
        });
    }
}
