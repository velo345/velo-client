//! WingRigs gate, Rust side: the same float stream as gate/ui/DumpWingRigs.java.
//! usage: wingrigs_gate <wings work dir> <out.bin>

use std::io::Write;
use std::path::Path;

use velo_ui::wings3d::rigs::{self, Motion};

struct Out(Vec<u8>);

impl Out {
    fn f(&mut self, v: f32) {
        // Java's `writeFloat` writes one canonical NaN
        let bits = if v.is_nan() { 0x7fc0_0000 } else { v.to_bits() };
        self.0.write_all(&bits.to_be_bytes()).unwrap();
    }
    fn i(&mut self, v: i32) {
        self.f(f32::from_bits(v as u32));
    }
}

const EFFECTS: [&str; 22] = [
    "phoenix", "angelic", "raven", "shadowfang", "bonedragon", "cobweb", "frost", "wraith", "candycane", "snowdrift", "neon", "neon_white", "neon_cyan",
    "neon_pink", "neon_purple", "neon_red", "scifi_circuit", "ice_star", "nebula", "katana", "gold", "tentacle",
];
const TIMES: [f32; 7] = [0.0, 0.37, 1.9, 4.2, 17.3, 123.456, 3399.1];
const MOTIONS: [Motion; 7] = [Motion::Writhe, Motion::Flicker, Motion::Flutter, Motion::Fan, Motion::Float, Motion::Flex, Motion::Wave];

fn main() {
    let a: Vec<String> = std::env::args().collect();
    let work = Path::new(&a[1]);
    let mut o = Out(Vec::new());
    for id in EFFECTS {
        let Some(e) = rigs::effect(id) else {
            o.i(-1);
            continue;
        };
        o.i(e.motion as i32);
        o.f(e.billow);
        o.i(e.source as i32);
        o.i(e.particles.len() as i32);
        for p in &e.particles {
            o.i(p.kind as i32);
            o.i(p.color);
            o.i(p.count);
            let mut v = [0.0f32; 7];
            for index in 0..p.count {
                for half in 0..2 {
                    for t in TIMES {
                        for k in 0..9 {
                            rigs::particle(p, index, half, t + k as f32 * 0.113, 137, &mut v);
                            v.iter().for_each(|x| o.f(*x));
                        }
                    }
                }
            }
        }
        let Some(g) = e.glow else {
            o.i(-1);
            continue;
        };
        o.i(g.pattern as i32);
        for v in [g.hue, g.hue_width, g.min_sat, g.max_sat, g.min_val, g.max_val] {
            o.f(v);
        }
        o.i(g.color_a);
        o.i(g.color_b);
        o.f(g.strength);
        for r in (0..256u32).step_by(23) {
            for gr in (0..256u32).step_by(19) {
                for b in (0..256u32).step_by(29) {
                    o.f(rigs::mask(&g, 0xFF00_0000 | r << 16 | gr << 8 | b));
                }
            }
        }
        for k in 0..40 {
            let x = (k as f64 * 1.7).sin() as f32 * 0.7;
            let y = (k as f64 * 2.3).cos() as f32 * 0.5;
            let z = (k as f64 * 0.9).sin() as f32 * 0.1;
            o.f(rigs::glow_key(g.pattern, x, y, z, if k % 2 == 0 { 1 } else { -1 }, k as f32 / 39.0));
        }
        for k in (0..=256).step_by(3) {
            for mask in [0.005f32, 0.3, 0.77, 1.0] {
                for t in TIMES {
                    o.i(rigs::glow_color(&g, k as f32 / 255.0, mask, t) as i32);
                }
            }
        }
        o.i(rigs::glow_color(&rigs::tinted(&g, 0x123456), 0.4, 1.0, 2.5) as i32);
    }
    for code in (0..=362).step_by(7) {
        for t in TIMES {
            o.i(rigs::tint(code, t));
            o.i(rigs::tint_of("neon", code, t));
        }
    }
    for t in TIMES {
        o.i(rigs::tint(362, t));
        o.i(rigs::tint(361, t));
    }
    for k in 0..500 {
        let x = (k as f64 * 1.31).sin() as f32 * 0.9;
        let y = (k as f64 * 0.77).cos() as f32 * 0.6;
        let z = (k as f64 * 2.91).sin() as f32 * 0.2;
        let w = (k % 50) as f32 / 49.0;
        let t = k as f32 * 0.0731;
        o.f(rigs::hash(x, y, z));
        o.f(rigs::band(x, y, if k % 2 == 0 { 1 } else { -1 }));
        o.f(rigs::glint(w, t));
        o.f(rigs::glint_core(w, t));
        o.f(rigs::specular(x, y, z));
        o.f(rigs::ripple(x, y, w, t));
        o.f(rigs::billow(1.8, 0.45, w, t));
        let mut star = [0.0f32; 3];
        rigs::star(k % 7, k % 2, t, 911, &mut star);
        star.iter().for_each(|v| o.f(*v));
    }
    let rig = rigs::rig("clockwork").unwrap();
    for gear in &rig.gears {
        for side in [1, -1] {
            let m = rigs::gear_mesh(gear, &rig, side, 0.9);
            o.i(m.geometry.len() as i32);
            m.geometry.iter().for_each(|v| o.f(*v));
            m.uv.iter().for_each(|v| o.f(*v));
            m.triangles.iter().for_each(|v| o.i(*v));
        }
    }
    let mut env = velo_core::env::Env::new("0".into(), false, work.join("res"), "/usr/lib/jvm/java-25-amazon-corretto".into());
    env.root = work.join("home/.velo-client");
    for id in std::fs::read_to_string(work.join("ids.txt")).unwrap().lines() {
        let kind = velo_core::data::wings::by_id(&env, id);
        let model = kind.as_ref().and_then(|k| velo_core::data::wings::open(&env, &format!("{id}.vmesh")).and_then(|b| velo_ui::wings3d::parse_vmesh(&b, k.scale)));
        let Some(halves) = model else {
            o.i(-2);
            println!("no model {id}");
            continue;
        };
        for half in &halves {
            o.i(half.side);
            o.i(half.geometry.len() as i32);
            half.geometry.iter().step_by(37).for_each(|v| o.f(*v));
            let motion = match rigs::effect(id) {
                Some(e) if id != "tentacle" => e.motion,
                _ => Motion::Writhe,
            };
            let motions: Vec<Motion> = if id == "frost" || id == "tentacle" { MOTIONS.to_vec() } else { vec![motion] };
            for m in motions {
                let Some(arms) = rigs::arms(&half.geometry, 3, &half.triangles, m) else {
                    o.i(-1);
                    continue;
                };
                o.i(arms.arms as i32);
                for v in 0..half.geometry.len() / 3 {
                    o.i(rigs::bone(&arms, v));
                }
                let mut bones = Vec::new();
                for t in [0.0, 0.7, 2.35] {
                    rigs::bones(&arms, 0.45, t, half.side, &mut bones);
                    bones.iter().for_each(|v| o.f(*v));
                }
                let mut posed = vec![0.0f32; half.geometry.len()];
                rigs::pose(&arms, 0.45, 1.3, &half.geometry, 3, &mut posed, half.side);
                posed.iter().for_each(|v| o.f(*v));
            }
        }
    }
    std::fs::write(&a[2], o.0).unwrap();
}
