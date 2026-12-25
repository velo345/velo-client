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

#[derive(Default)]
pub struct Lighting {
    pub ambient: [f64; 3],
    pub lights: Vec<ShaderLight>,
}

#[derive(Clone, Copy, Default)]
pub struct Corner {
    pub sx: f64,
    pub sy: f64,
    pub iz: f64,
    /// eye vector and light vectors in tangent space
    pub eye: V3,
    pub light: [V3; 3],
    pub uv: [f64; 2],
}

pub struct Tri {
    pub v: [Corner; 3],
    /// index into the frame's materials
    pub material: u32,
    pub min_y: f32,
    pub max_y: f32,
}

pub const SAMPLES: usize = 4;
pub const DEPTH_MAX: u32 = (1 << 24) - 1;
/// Mesa's 4x pattern in 1/256 pixel
const SAMPLE_POS: [(i64, i64); SAMPLES] = [(96, 32), (224, 96), (32, 160), (160, 224)];
const CENTER: [(i64, i64); 1] = [(128, 128)];

pub struct Target<'a> {
    pub w: usize,
    /// first row of this band and its rows
    pub y0: usize,
    pub rows: usize,
    pub color: &'a mut [[u8; 4]],
    /// 24-bit depth like the pipeline's buffer: surfaces closer than a step are equal, which decides the seams
    pub depth: &'a mut [u32],
    /// `depth = (1 - near / z) * z_scale`
    pub near: f64,
    pub z_scale: f64,
    /// 4 (multisampled) or 1 (pixel centre)
    pub samples: usize,
}

fn snap(v: f64) -> i64 {
    (v * 256.0).round() as i64
}

pub fn draw(t: &mut Target, tri: &Tri, material: &Material, lighting: &Lighting) {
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
    // edge i is opposite vertex i: from p[(i+1)%3] to p[(i+2)%3]; e(x, y) = sx * x + sy * y + k, positive inside
    let sign: i64 = if flip { -1 } else { 1 };
    let mut step_x = [0i64; 3];
    let mut step_y = [0i64; 3];
    let mut base = [0i64; 3];
    for i in 0..3 {
        let (a, b) = (p[(i + 1) % 3], p[(i + 2) % 3]);
        let (dx, dy) = (b.0 - a.0, b.1 - a.1);
        step_x[i] = -dy * sign;
        step_y[i] = dx * sign;
        base[i] = (dy * a.0 - dx * a.1) * sign;
        // top-left rule on the oriented edge (y down, inside to the left of a->b): other edges need e > 0
        let (ox, oy) = (dx * sign, dy * sign);
        let top_left = (oy == 0 && ox > 0) || oy < 0;
        if !top_left {
            base[i] -= 1;
        }
    }
    let iz = [tri.v[0].iz, tri.v[1].iz, tri.v[2].iz];
    let positions: &[(i64, i64)] = if t.samples == 1 { &CENTER } else { &SAMPLE_POS };
    let samples = positions.len();
    let mut offset = [[0i64; 3]; SAMPLES];
    for (s, &(ox, oy)) in positions.iter().enumerate() {
        for i in 0..3 {
            offset[s][i] = step_x[i] * ox + step_y[i] * oy;
        }
    }
    // how far a sample can be above the pixel corner's value: pixels further outside have nothing inside
    let mut reach = [i64::MIN; 3];
    for o in offset.iter().take(samples) {
        for i in 0..3 {
            reach[i] = reach[i].max(o[i]);
        }
    }
    let inv_area = 1.0 / area_abs;
    // the rule's -1 is taken back for the weights
    let bias: [i64; 3] = [0, 1, 2].map(|i| {
        let (a, b) = (p[(i + 1) % 3], p[(i + 2) % 3]);
        let (ox, oy) = ((b.0 - a.0) * sign, (b.1 - a.1) * sign);
        i64::from(!((oy == 0 && ox > 0) || oy < 0))
    });
    for y in min_y..=max_y {
        let row = [0, 1, 2].map(|i| base[i] + step_y[i] * y * 256 + step_x[i] * min_x * 256);
        // the pixels of this row that can have a sample inside: each edge cuts the row at one place (exact integer
        // division), what is left is one run - the same pixels the per-pixel test used to find
        let (mut first, mut last) = (0i64, max_x - min_x);
        for i in 0..3 {
            let at_start = row[i] + reach[i];
            let per_pixel = step_x[i] * 256;
            if per_pixel == 0 {
                if at_start < 0 {
                    last = -1;
                }
            } else if per_pixel > 0 {
                first = first.max(-at_start.div_euclid(per_pixel));
            } else {
                last = last.min(at_start.div_euclid(-per_pixel));
            }
        }
        if first > last {
            continue;
        }
        let mut e = [0, 1, 2].map(|i| row[i] + step_x[i] * 256 * first);
        for x in (min_x + first)..=(min_x + last) {
            let here = e;
            for i in 0..3 {
                e[i] += step_x[i] * 256;
            }
            let mut pass = 0u8;
            let mut sample_depth = [0u32; SAMPLES];
            for s in 0..samples {
                let v = [here[0] + offset[s][0], here[1] + offset[s][1], here[2] + offset[s][2]];
                if (v[0] | v[1] | v[2]) >= 0 {
                    let z = ((v[0] + bias[0]) as f64 * iz[0] + (v[1] + bias[1]) as f64 * iz[1] + (v[2] + bias[2]) as f64 * iz[2]) * inv_area;
                    let depth = (1.0 - t.near * z) * t.z_scale;
                    let q = (depth.max(0.0) * DEPTH_MAX as f64 + 0.5) as u32;
                    sample_depth[s] = q;
                    let idx = (y as usize - t.y0) * t.w * SAMPLES + x as usize * SAMPLES + s;
                    if depth <= 1.0 && q <= t.depth[idx] {
                        pass |= 1 << s;
                    }
                }
            }
            if pass == 0 {
                continue;
            }
            // barycentric weights at the pixel centre and their change per pixel
            let centre = [0, 1, 2].map(|i| (here[i] + step_x[i] * 128 + step_y[i] * 128 + bias[i]) as f64 * inv_area);
            let per_x = [0, 1, 2].map(|i| (step_x[i] * 256) as f64 * inv_area);
            let per_y = [0, 1, 2].map(|i| (step_y[i] * 256) as f64 * inv_area);
            let Some(c) = shade_pixel(tri, material, lighting, centre, per_x, per_y) else { continue };
            let at = (y as usize - t.y0) * t.w * SAMPLES + x as usize * SAMPLES;
            for s in 0..samples {
                if pass & (1 << s) != 0 {
                    t.depth[at + s] = sample_depth[s];
                    blend(&mut t.color[at + s], c);
                }
            }
        }
    }
}

/// Premultiplied source over premultiplied destination.
fn blend(dst: &mut [u8; 4], src: [f32; 4]) {
    if src[3] >= 1.0 {
        *dst = src.map(|v| (v.clamp(0.0, 1.0) * 255.0 + 0.5) as u8);
        return;
    }
    let inv = 1.0 - src[3];
    for k in 0..4 {
        let v = src[k] + dst[k] as f32 / 255.0 * inv;
        dst[k] = (v.clamp(0.0, 1.0) * 255.0 + 0.5) as u8;
    }
}

/// Perspective-correct barycentric weights.
fn weights(tri: &Tri, l: [f64; 3]) -> [f64; 3] {
    let w = [l[0] * tri.v[0].iz, l[1] * tri.v[1].iz, l[2] * tri.v[2].iz];
    let sum = w[0] + w[1] + w[2];
    [w[0] / sum, w[1] / sum, w[2] / sum]
}

fn uv_at(tri: &Tri, w: [f64; 3]) -> [f64; 2] {
    [0, 1].map(|k| w[0] * tri.v[0].uv[k] + w[1] * tri.v[1].uv[k] + w[2] * tri.v[2].uv[k])
}

fn mix3(w: [f64; 3], a: V3, b: V3, c: V3) -> V3 {
    [0, 1, 2].map(|k| w[0] * a[k] + w[1] * b[k] + w[2] * c[k])
}

fn shade_pixel(tri: &Tri, m: &Material, lighting: &Lighting, centre: [f64; 3], per_x: [f64; 3], per_y: [f64; 3]) -> Option<[f32; 4]> {
    let w = weights(tri, centre);
    let uv = uv_at(tri, w);
    // texture level from the screen-space change of the coordinates
    let mut lod = 0.0;
    if let Some(tex) = m.diffuse_map.as_ref().or(m.self_illum_map.as_ref()) {
        let ux = uv_at(tri, weights(tri, [0, 1, 2].map(|i| centre[i] + per_x[i])));
        let uy = uv_at(tri, weights(tri, [0, 1, 2].map(|i| centre[i] + per_y[i])));
        let (tw, th) = (tex.width() as f64, tex.height() as f64);
        let (ax, ay) = ((ux[0] - uv[0]) * tw, (ux[1] - uv[1]) * th);
        let (bx, by) = ((uy[0] - uv[0]) * tw, (uy[1] - uv[1]) * th);
        let rho2 = (ax * ax + ay * ay).max(bx * bx + by * by);
        lod = if rho2 > 1.0 { 0.5 * rho2.log2() } else { 0.0 };
    }
    // diffuse: the uniform (premultiplied or not, see COLOR_UNIFORM_PREMULTIPLIED) times the texel
    let dc = m.diffuse_color;
    let k = if super::COLOR_UNIFORM_PREMULTIPLIED { dc.a as f32 } else { 1.0 };
    let uniform = [dc.r as f32 * k, dc.g as f32 * k, dc.b as f32 * k, dc.a as f32];
    let mut diffuse = uniform;
    if let Some(tex) = &m.diffuse_map {
        let c = tex.sample(uv[0], uv[1], lod);
        diffuse = [c[0] * uniform[0], c[1] * uniform[1], c[2] * uniform[2], c[3] * uniform[3]];
    }
    if diffuse[3] == 0.0 {
        return None;
    }
    // the normal map is empty, so the normal is the tangent-space z axis
    let e = norm(mix3(w, tri.v[0].eye, tri.v[1].eye, tri.v[2].eye));
    let refl = [e[0], e[1], -e[2]];
    let power = m.specular_power;
    let mut d = [0f64; 3];
    let mut s = [0f64; 3];
    for (i, light) in lighting.lights.iter().enumerate() {
        let lv = mix3(w, tri.v[0].light[i], tri.v[1].light[i], tri.v[2].light[i]);
        let dist = dot(lv, lv).sqrt();
        if dist > light.range {
            continue;
        }
        let l = [lv[0] / dist, lv[1] / dist, lv[2] / dist];
        let inv = light.attn[0] + light.attn[1] * dist + light.attn[2] * dist * dist;
        let nl = l[2].clamp(0.0, 1.0);
        let rl = if m.specular_color.is_some() { (-dot(refl, l)).clamp(0.0, 1.0).powf(power) } else { 0.0 };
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
        rgb[k] = ((lighting.ambient[k] + d[k]) * diffuse[k] as f64 + s[k] * spec[k]) as f32;
    }
    if let Some(tex) = &m.self_illum_map {
        let c = tex.sample(uv[0], uv[1], lod);
        for k in 0..3 {
            rgb[k] += c[k];
        }
    }
    let o = m.opacity as f32;
    Some([rgb[0].clamp(0.0, 1.0) * o, rgb[1].clamp(0.0, 1.0) * o, rgb[2].clamp(0.0, 1.0) * o, diffuse[3] * o])
}
