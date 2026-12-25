//! Shields: skins for the shield you hold in game - the server's items (`shield_<id>`, type "shield"), which one is
//! equipped (`cosmetics-shield.json`, the same file the game reads) and each one's model as quads for the 3D preview.

use crate::data::{velo_paths, wings};
use crate::env::Env;
use crate::files::{read_object, Listeners};
use crate::gson::{self, Tree};
use anyhow::Result;
use indexmap::IndexMap;
use serde_json::Value;
use std::path::PathBuf;

pub const ITEM_PREFIX: &str = "shield_";

/// One cuboid (Blockbench space: y up, 1/16 block, the front faces north / -z).
#[derive(Clone, Debug, PartialEq)]
pub struct ShieldBox {
    pub from: [f32; 3],
    pub to: [f32; 3],
    /// face name -> [u0, v0, u1, v1] in texture units
    pub faces: Vec<(usize, [f32; 4])>,
    pub origin: [f32; 3],
    pub rotation: [f32; 3],
    pub glow: bool,
}

#[derive(Clone, Debug, PartialEq, Default)]
pub struct ShieldModel {
    pub tex: [f32; 2],
    /// Painted art (linear sampling) rather than pixel art (nearest).
    pub smooth: bool,
    pub frames: usize,
    pub frame_ms: u64,
    pub boxes: Vec<ShieldBox>,
}

/// A textured quad: corners top-left, top-right, bottom-right, bottom-left seen from outside, uv 0-1.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Quad {
    pub corners: [[f32; 3]; 4],
    pub uv: [[f32; 2]; 4],
    pub glow: bool,
}

const FACES: [&str; 6] = ["south", "north", "east", "west", "up", "down"];
/// Per face its corners as (x, y, z) picks of from (0) / to (1), in [`Quad`] order.
const CORNERS: [[[usize; 3]; 4]; 6] = [
    [[0, 1, 1], [1, 1, 1], [1, 0, 1], [0, 0, 1]],
    [[1, 1, 0], [0, 1, 0], [0, 0, 0], [1, 0, 0]],
    [[1, 1, 1], [1, 1, 0], [1, 0, 0], [1, 0, 1]],
    [[0, 1, 0], [0, 1, 1], [0, 0, 1], [0, 0, 0]],
    [[0, 1, 0], [1, 1, 0], [1, 1, 1], [0, 1, 1]],
    [[0, 0, 1], [1, 0, 1], [1, 0, 0], [0, 0, 0]],
];

fn vec3(o: &Value, key: &str) -> Option<[f32; 3]> {
    let a = o.get(key)?.as_array()?;
    Some([a.first()?.as_f64()? as f32, a.get(1)?.as_f64()? as f32, a.get(2)?.as_f64()? as f32])
}

impl ShieldModel {
    /// The catalog item's inline `model`; None when it isn't a shield model.
    pub fn parse(model: &Value) -> Option<ShieldModel> {
        let tex = model.get("tex")?.as_array()?;
        let tex = [tex.first()?.as_f64()? as f32, tex.get(1)?.as_f64()? as f32];
        if tex[0] <= 0.0 || tex[1] <= 0.0 {
            return None;
        }
        let mut boxes = Vec::new();
        for b in model.get("boxes")?.as_array()? {
            let (Some(from), Some(to)) = (vec3(b, "from"), vec3(b, "to")) else { continue };
            let mut faces = Vec::new();
            for (i, name) in FACES.iter().enumerate() {
                let Some(uv) = b.get("faces").and_then(|f| f.get(*name)).and_then(Value::as_array) else { continue };
                if uv.len() == 4 {
                    let v = |k: usize| uv[k].as_f64().unwrap_or(0.0) as f32;
                    faces.push((i, [v(0), v(1), v(2), v(3)]));
                }
            }
            boxes.push(ShieldBox {
                from,
                to,
                faces,
                origin: vec3(b, "origin").unwrap_or([0.0; 3]),
                rotation: vec3(b, "rotation").unwrap_or([0.0; 3]),
                glow: b.get("glow").and_then(Value::as_bool).unwrap_or(false),
            });
        }
        if boxes.is_empty() || boxes.len() > 512 {
            return None;
        }
        Some(ShieldModel {
            tex,
            smooth: model.get("smooth").and_then(Value::as_bool).unwrap_or(false),
            frames: model.get("frames").and_then(Value::as_u64).unwrap_or(0).min(256) as usize,
            frame_ms: model.get("frameMs").and_then(Value::as_u64).unwrap_or(50).clamp(10, 10_000),
            boxes,
        })
    }

    /// Every face of every box, turned by the box's rotation (Blockbench: R = Rz * Ry * Rx around its origin).
    pub fn quads(&self) -> Vec<Quad> {
        let mut out = Vec::new();
        for b in &self.boxes {
            let [rx, ry, rz] = b.rotation.map(|d| f64::from(d).to_radians());
            let turned = rx != 0.0 || ry != 0.0 || rz != 0.0;
            let turn = |p: [f32; 3]| -> [f32; 3] {
                if !turned {
                    return p;
                }
                let (mut x, mut y, mut z) = (f64::from(p[0] - b.origin[0]), f64::from(p[1] - b.origin[1]), f64::from(p[2] - b.origin[2]));
                (y, z) = (y * rx.cos() - z * rx.sin(), y * rx.sin() + z * rx.cos());
                (x, z) = (x * ry.cos() + z * ry.sin(), -x * ry.sin() + z * ry.cos());
                (x, y) = (x * rz.cos() - y * rz.sin(), x * rz.sin() + y * rz.cos());
                [x as f32 + b.origin[0], y as f32 + b.origin[1], z as f32 + b.origin[2]]
            };
            for (face, uv) in &b.faces {
                let ends = [b.from, b.to];
                let corners = CORNERS[*face].map(|pick| turn([ends[pick[0]][0], ends[pick[1]][1], ends[pick[2]][2]]));
                let (u0, v0, u1, v1) = (uv[0] / self.tex[0], uv[1] / self.tex[1], uv[2] / self.tex[0], uv[3] / self.tex[1]);
                out.push(Quad { corners, uv: [[u0, v0], [u1, v0], [u1, v1], [u0, v1]], glow: b.glow });
            }
        }
        out
    }
}

#[derive(Clone, Debug, PartialEq)]
pub struct ShieldType {
    pub id: String,
    pub name: String,
    pub description: String,
    pub price: i32,
    pub in_store: bool,
    pub status: String,
    pub accent: String,
    pub files: IndexMap<String, String>,
    pub model: Option<ShieldModel>,
}

impl ShieldType {
    pub fn item_id(&self) -> String {
        format!("{ITEM_PREFIX}{}", self.id)
    }

    pub fn file(&self, role: &str) -> Option<String> {
        self.files.get(role).cloned()
    }
}

/// The shields the catalog has (for sale, owned, or the owner's testing ones), in its order; empty until it loaded.
pub fn all(env: &Env) -> Vec<ShieldType> {
    wings::server_items(env, "shield")
        .iter()
        .filter_map(|o| {
            let full = o.text("id")?;
            let id = full.strip_prefix(ITEM_PREFIX)?.to_string();
            let files = o.object("files").into_iter().flatten().filter_map(|(k, v)| Some((k.clone(), gson::as_text(v)?))).collect();
            Some(ShieldType {
                id,
                name: o.str_or("name", &full),
                description: o.str_or("description", ""),
                price: o.int("price").unwrap_or(1500),
                in_store: o.flag("inStore"),
                status: o.str_or("status", ""),
                accent: o.str_or("accent", "#8fb4ff"),
                files,
                model: o.get("model").filter(|m| m.is_object()).and_then(ShieldModel::parse),
            })
        })
        .collect()
}

pub fn for_sale(env: &Env) -> Vec<ShieldType> {
    all(env).into_iter().filter(|s| s.in_store).collect()
}

pub fn by_id(env: &Env, id: &str) -> Option<ShieldType> {
    all(env).into_iter().find(|s| s.id == id)
}

pub fn owns(id: &str) -> bool {
    crate::data::store_items::owns(&format!("{ITEM_PREFIX}{id}"))
}

pub fn name(env: &Env, id: Option<&str>) -> String {
    match id {
        None => "None".into(),
        Some(id) => by_id(env, id).map_or_else(|| id.to_string(), |s| s.name),
    }
}

// ---- Equipped (cosmetics-shield.json, shared with the game) ----

fn file(env: &Env) -> PathBuf {
    velo_paths::account_config(env, "cosmetics-shield.json")
}

pub fn equipped(env: &Env) -> Option<String> {
    read_object(&file(env)).text("shieldId")
}

/// Run after the equipped shield changes (the worn loadout takes it).
pub static LISTENERS: Listeners = Listeners::new();

/// Equips a shield skin (None takes it off) - a running game picks the file up at once.
pub fn equip(env: &Env, id: Option<&str>) -> Result<()> {
    crate::locker_files::request_show(env, id.map(|_| "shield"));
    let mut o = read_object(&file(env));
    o["shieldId"] = id.into();
    wings::write_config(env, &file(env), &o).map_err(|e| e.context("Couldn't save the shield"))?;
    LISTENERS.run();
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn vanilla_plate_quads() {
        let model = ShieldModel::parse(&json!({"shield": 1, "tex": [32, 24], "smooth": true, "frames": 24, "frameMs": 62, "boxes": [
            {"from": [-6, -11, -2], "to": [6, 11, -1], "glow": true, "faces": {"north": [0, 0, 12, 22], "south": [12, 0, 24, 22]}},
            {"from": [-1, -3, -1], "to": [1, 3, 5], "faces": {"up": [26, 0, 28, 6]}, "origin": [0, 0, 0], "rotation": [0, 90, 0]}
        ]}))
        .unwrap();
        assert_eq!((model.frames, model.frame_ms, model.smooth), (24, 62, true));
        let quads = model.quads();
        assert_eq!(quads.len(), 3);
        // south first (FACES order): top-left is (from.x, to.y, to.z)
        assert_eq!(quads[0].corners[0], [-6.0, 11.0, -1.0]);
        assert_eq!(quads[0].uv[0], [12.0 / 32.0, 0.0]);
        assert_eq!(quads[0].uv[2], [24.0 / 32.0, 22.0 / 24.0]);
        // north: top-left is (to.x, to.y, from.z), seen from the front
        assert_eq!(quads[1].corners[0], [6.0, 11.0, -2.0]);
        assert!(quads[1].glow && !quads[2].glow);
        // +90 degrees around y takes +z to +x
        let c = quads[2].corners[2]; // (to.x, to.y, to.z) = (1, 3, 5)
        assert!((c[0] - 5.0).abs() < 1e-4 && (c[1] - 3.0).abs() < 1e-4 && (c[2] + 1.0).abs() < 1e-4, "{c:?}");
    }

    #[test]
    fn not_a_shield_model() {
        assert!(ShieldModel::parse(&json!({"bone": "head"})).is_none());
        assert!(ShieldModel::parse(&json!({"tex": [32, 24], "boxes": []})).is_none());
    }
}
