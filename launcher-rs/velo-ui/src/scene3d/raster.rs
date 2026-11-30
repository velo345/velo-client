//! The software rasterizer behind `Scene3D::render`: 4x multisampled (JavaFX's `SceneAntialiasing.BALANCED`),
//! one shading per pixel and triangle, fixed-point edge functions with the top-left rule, depth by 1/z, and the
//! ES2 Phong shader of JavaFX (`com/sun/prism/es2/glsl/main*Lights.frag`) for the colour.

use super::material::Material;
use super::math::{dot, norm, V3};

/// Light as the shader sees it.
#[derive(Clone, Copy)]
pub struct ShaderLight {
    pub pos: V3,
    pub color: [f64; 3],
    pub attn: [f64; 3],
    pub range: f64,
}

pub struct Lighting {
    pub ambient: [f64; 3],
    pub lights: Vec<ShaderLight>,
}

#[derive(Clone, Copy, Default)]
pub struct Corner {
    pub sx: f64,
    pub sy: f64,
    pub iz: f64,
    pub pos: V3,
    pub nrm: [f32; 3],
    pub uv: [f64; 2],
}

pub struct Tri<'a> {
    pub v: [Corner; 3],
    pub material: &'a Material,
    pub lighting: &'a Lighting,
    pub opacity: f64,
}

pub const SAMPLES: usize = 4;
/// Mesa's 4x pattern in 1/256 pixel
const SAMPLE_POS: [(i64, i64); SAMPLES] = [(96, 32), (224, 96), (32, 160), (160, 224)];
const CENTER: [(i64, i64); 1] = [(128, 128)];

pub struct Target<'a> {
    pub w: usize,
    /// first row of this band and its rows
    pub y0: usize,
    pub rows: usize,
    pub color: &'a mut [[u8; 4]],
    pub depth: &'a mut [f32],
    pub eye: V3,
    pub far_iz: f64,
    /// 4 (multisampled) or 1 (pixel centre)
    pub samples: usize,
}

fn snap(v: f64) -> i64 {
    (v * 256.0).round() as i64
}

pub fn draw(t: &mut Target, tri: &Tri) {
    let p: [(i64, i64); 3] = [0, 1, 2].map(|i| (snap(tri.v[i].sx), snap(tri.v[i].sy)));
    let area = (p[1].0 - p[0].0) * (p[2].1 - p[0].1) - (p[1].1 - p[0].1) * (p[2].0 - p[0].0);
    if area == 0 {
        return;
    }
    // orient so that inside is positive
    let flip = area < 0;
    let area_abs = area.abs() as f64;
    let min_x = (p.iter().map(|q| q.0).min().unwrap() >> 8).max(0);
    let max_x = (((p.iter().map(|q| q.0).max().unwrap() + 255) >> 8)).min(t.w as i64 - 1);
    let min_y = (p.iter().map(|q| q.1).min().unwrap() >> 8).max(t.y0 as i64);
    let max_y = (((p.iter().map(|q| q.1).max().unwrap() + 255) >> 8)).min((t.y0 + t.rows) as i64 - 1);
    if min_x > max_x || min_y > max_y {
        return;
    }
    // edge i is opposite vertex i: from p[(i+1)%3] to p[(i+2)%3]
    let edge = |i: usize, x: i64, y: i64| -> i64 {
        let (a, b) = (p[(i + 1) % 3], p[(i + 2) % 3]);
        let e = (b.0 - a.0) * (y - a.1) - (b.1 - a.1) * (x - a.0);
        if flip { -e } else { e }
    };
    // top-left rule on the oriented edge direction
    let top_left = |i: usize| -> bool {
        let (mut a, mut b) = (p[(i + 1) % 3], p[(i + 2) % 3]);
        if flip {
            std::mem::swap(&mut a, &mut b);
        }
        let (dx, dy) = (b.0 - a.0, b.1 - a.1);
        // y grows downwards on screen; inside is to the left of a->b in this orientation
        (dy == 0 && dx > 0) || dy < 0
    };
    let tl = [top_left(0), top_left(1), top_left(2)];
    let iz = [tri.v[0].iz, tri.v[1].iz, tri.v[2].iz];
    for y in min_y..=max_y {
        for x in min_x..=max_x {
            let mut pass = 0u8;
            let mut sample_iz = [0f64; SAMPLES];
            let positions: &[(i64, i64)] = if t.samples == 1 { &CENTER } else { &SAMPLE_POS };
            for (s, &(ox, oy)) in positions.iter().enumerate() {
                let (px, py) = (x * 256 + ox, y * 256 + oy);
                let e = [edge(0, px, py), edge(1, px, py), edge(2, px, py)];
                if (0..3).all(|k| e[k] > 0 || (e[k] == 0 && tl[k])) {
                    let l = [e[0] as f64 / area_abs, e[1] as f64 / area_abs, e[2] as f64 / area_abs];
                    let z = l[0] * iz[0] + l[1] * iz[1] + l[2] * iz[2];
                    sample_iz[s] = z;
                    let idx = (y as usize - t.y0) * t.w * SAMPLES + x as usize * SAMPLES + s;
                    if z > t.far_iz && z as f32 > t.depth[idx] {
                        pass |= 1 << s;
                    }
                }
            }
            if pass == 0 {
                continue;
            }
            let rgba = shade_pixel(t, tri, x, y, &p, flip, area_abs);
            let Some(c) = rgba else { continue };
            let base = (y as usize - t.y0) * t.w * SAMPLES + x as usize * SAMPLES;
            for s in 0..t.samples {
                if pass & (1 << s) != 0 {
                    t.depth[base + s] = sample_iz[s] as f32;
                    let dst = &mut t.color[base + s];
                    blend(dst, c);
                }
            }
        }
    }
}

/// Premultiplied source over premultiplied destination.
fn blend(dst: &mut [u8; 4], src: [f32; 4]) {
    let inv = 1.0 - src[3];
    for k in 0..4 {
        let v = src[k] + dst[k] as f32 / 255.0 * inv;
        dst[k] = (v.clamp(0.0, 1.0) * 255.0 + 0.5) as u8;
    }
}

struct Frag {
    pos: V3,
    nrm: V3,
    uv: [f64; 2],
}

fn interp(tri: &Tri, l: [f64; 3]) -> Frag {
    let w = [l[0] * tri.v[0].iz, l[1] * tri.v[1].iz, l[2] * tri.v[2].iz];
    let sum = w[0] + w[1] + w[2];
    let w = [w[0] / sum, w[1] / sum, w[2] / sum];
    let mut pos = [0.0; 3];
    let mut nrm = [0.0; 3];
    let mut uv = [0.0; 2];
    for i in 0..3 {
        for k in 0..3 {
            pos[k] += w[i] * tri.v[i].pos[k];
            nrm[k] += w[i] * tri.v[i].nrm[k] as f64;
        }
        for k in 0..2 {
            uv[k] += w[i] * tri.v[i].uv[k];
        }
    }
    Frag { pos, nrm, uv }
}

fn shade_pixel(t: &Target, tri: &Tri, x: i64, y: i64, p: &[(i64, i64); 3], flip: bool, area: f64) -> Option<[f32; 4]> {
    let bary = |px: f64, py: f64| -> [f64; 3] {
        let q = ((px * 256.0) as i64, (py * 256.0) as i64);
        let mut l = [0.0; 3];
        for i in 0..3 {
            let (a, b) = (p[(i + 1) % 3], p[(i + 2) % 3]);
            let e = (b.0 - a.0) * (q.1 - a.1) - (b.1 - a.1) * (q.0 - a.0);
            l[i] = (if flip { -e } else { e }) as f64 / area;
        }
        l
    };
    let (cx, cy) = (x as f64 + 0.5, y as f64 + 0.5);
    let f = interp(tri, bary(cx, cy));
    let m = tri.material;
    // texture level from the screen-space change of the coordinates
    let mut lod = 0.0;
    if let Some(tex) = m.diffuse_map.as_ref().or(m.self_illum_map.as_ref()) {
        let fx = interp(tri, bary(cx + 1.0, cy));
        let fy = interp(tri, bary(cx, cy + 1.0));
        let (tw, th) = (tex.width() as f64, tex.height() as f64);
        let dx = ((fx.uv[0] - f.uv[0]) * tw).hypot((fx.uv[1] - f.uv[1]) * th);
        let dy = ((fy.uv[0] - f.uv[0]) * tw).hypot((fy.uv[1] - f.uv[1]) * th);
        let rho = dx.max(dy);
        lod = if rho > 1.0 { rho.log2() } else { 0.0 };
    }
    // diffuse: the uniform (premultiplied or not, see COLOR_UNIFORM_PREMULTIPLIED) times the texel
    let dc = m.diffuse_color;
    let k = if super::COLOR_UNIFORM_PREMULTIPLIED { dc.a as f32 } else { 1.0 };
    let uniform = [dc.r as f32 * k, dc.g as f32 * k, dc.b as f32 * k, dc.a as f32];
    let mut diffuse = uniform;
    if let Some(tex) = &m.diffuse_map {
        let c = tex.sample(f.uv[0], f.uv[1], lod);
        diffuse = [c[0] * uniform[0], c[1] * uniform[1], c[2] * uniform[2], c[3] * uniform[3]];
    }
    if diffuse[3] == 0.0 {
        return None;
    }
    let n = norm(f.nrm);
    let e = norm([t.eye[0] - f.pos[0], t.eye[1] - f.pos[1], t.eye[2] - f.pos[2]]);
    let ne = dot(n, e);
    let refl = [e[0] - 2.0 * ne * n[0], e[1] - 2.0 * ne * n[1], e[2] - 2.0 * ne * n[2]];
    let power = m.specular_power;
    let mut d = [0f64; 3];
    let mut s = [0f64; 3];
    for light in &tri.lighting.lights {
        let lv = [light.pos[0] - f.pos[0], light.pos[1] - f.pos[1], light.pos[2] - f.pos[2]];
        let dist = dot(lv, lv).sqrt();
        if dist > light.range {
            continue;
        }
        let l = [lv[0] / dist, lv[1] / dist, lv[2] / dist];
        let inv = light.attn[0] + light.attn[1] * dist + light.attn[2] * dist * dist;
        let nl = dot(n, l).clamp(0.0, 1.0);
        let rl = (-dot(refl, l)).clamp(0.0, 1.0).powf(power);
        for k in 0..3 {
            let c = light.color[k] / inv;
            d[k] += nl * c;
            s[k] += rl * c;
        }
    }
    let mut spec = [0f64; 3];
    if let Some(sc) = m.specular_color {
        spec = [sc.r, sc.g, sc.b];
    }
    let mut rgb = [0f32; 3];
    for k in 0..3 {
        rgb[k] = ((tri.lighting.ambient[k] + d[k]) * diffuse[k] as f64 + s[k] * spec[k]) as f32;
    }
    if let Some(tex) = &m.self_illum_map {
        let c = tex.sample(f.uv[0], f.uv[1], lod);
        for k in 0..3 {
            rgb[k] += c[k];
        }
    }
    let a = diffuse[3] * tri.opacity as f32;
    Some([rgb[0].clamp(0.0, 1.0) * tri.opacity as f32, rgb[1].clamp(0.0, 1.0) * tri.opacity as f32, rgb[2].clamp(0.0, 1.0) * tri.opacity as f32, a])
}
