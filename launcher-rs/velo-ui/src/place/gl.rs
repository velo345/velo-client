//! Draws a [`PlaceMesh`] with raw OpenGL on the window's context into a multisampled framebuffer and resolves it into
//! a texture Skia draws (as `scene3d::gpu` does for the 3D previews): sky, sun with shadows, fog, water, clouds, the
//! figures standing there, and the build-up in which every block drops into its place.

use std::cell::RefCell;
use std::ffi::{c_char, c_void, CStr, CString};
use std::sync::Arc;

use super::mesh::{PlaceMesh, Vertex};
use super::scene::{Atmosphere, Dimension};
use crate::scene3d::Texture;

type Enum = u32;

const TEXTURE_2D: Enum = 0x0DE1;
const RENDERBUFFER: Enum = 0x8D41;
const FRAMEBUFFER: Enum = 0x8D40;
const READ_FRAMEBUFFER: Enum = 0x8CA8;
const DRAW_FRAMEBUFFER: Enum = 0x8CA9;
const COLOR_ATTACHMENT0: Enum = 0x8CE0;
const DEPTH_ATTACHMENT: Enum = 0x8D00;
const FRAMEBUFFER_COMPLETE: Enum = 0x8CD5;
const RGBA8: Enum = 0x8058;
const RGBA: Enum = 0x1908;
const DEPTH_COMPONENT: Enum = 0x1902;
const DEPTH_COMPONENT24: Enum = 0x81A6;
const DEPTH_BUFFER_BIT: u32 = 0x0100;
const SHADOW: i32 = 2048;
const UNSIGNED_BYTE: Enum = 0x1401;
const BYTE: Enum = 0x1400;
const SHORT: Enum = 0x1402;
const UNSIGNED_INT: Enum = 0x1405;
const FLOAT: Enum = 0x1406;
const ARRAY_BUFFER: Enum = 0x8892;
const ELEMENT_ARRAY_BUFFER: Enum = 0x8893;
const PIXEL_UNPACK_BUFFER: Enum = 0x88EC;
const STATIC_DRAW: Enum = 0x88E4;
const STREAM_DRAW: Enum = 0x88E0;
const TRIANGLES: Enum = 0x0004;
const VERTEX_SHADER: Enum = 0x8B31;
const FRAGMENT_SHADER: Enum = 0x8B30;
const COMPILE_STATUS: Enum = 0x8B81;
const LINK_STATUS: Enum = 0x8B82;
const DEPTH_TEST: Enum = 0x0B71;
const BLEND: Enum = 0x0BE2;
const CULL_FACE: Enum = 0x0B44;
const FRONT: Enum = 0x0404;
const BACK: Enum = 0x0405;
const SCISSOR_TEST: Enum = 0x0C11;
const STENCIL_TEST: Enum = 0x0B90;
const DITHER: Enum = 0x0BD0;
const FRAMEBUFFER_SRGB: Enum = 0x8DB9;
const MULTISAMPLE: Enum = 0x809D;
const POLYGON_OFFSET_FILL: Enum = 0x8037;
const LEQUAL: Enum = 0x0203;
const ONE: Enum = 1;
const ONE_MINUS_SRC_ALPHA: Enum = 0x0303;
const COLOR: Enum = 0x1800;
const DEPTH: Enum = 0x1801;
const COLOR_BUFFER_BIT: u32 = 0x4000;
const NEAREST: i32 = 0x2600;
const NEAREST_MIPMAP_LINEAR: i32 = 0x2702;
const TEXTURE_MAX_LEVEL: Enum = 0x813D;
const LINEAR: i32 = 0x2601;
const REPEAT: i32 = 0x2901;
const CLAMP_TO_EDGE: i32 = 0x812F;
const TEXTURE_MAG_FILTER: Enum = 0x2800;
const TEXTURE_MIN_FILTER: Enum = 0x2801;
const TEXTURE_WRAP_S: Enum = 0x2802;
const TEXTURE_WRAP_T: Enum = 0x2803;
const TEXTURE_COMPARE_MODE: Enum = 0x884C;
const TEXTURE_COMPARE_FUNC: Enum = 0x884D;
const COMPARE_REF_TO_TEXTURE: i32 = 0x884E;
const TEXTURE0: Enum = 0x84C0;
const UNPACK_ALIGNMENT: Enum = 0x0CF5;
const UNPACK_ROW_LENGTH: Enum = 0x0CF2;
const UNPACK_SKIP_ROWS: Enum = 0x0CF3;
const UNPACK_SKIP_PIXELS: Enum = 0x0CF4;
const VERSION: Enum = 0x1F02;
const MAX_SAMPLES: Enum = 0x8D57;

macro_rules! gl_fns {
    ($($name:ident : fn($($arg:ty),*) $(-> $ret:ty)?;)*) => {
        #[allow(non_snake_case, dead_code)]
        struct Fns { $($name: unsafe extern "system" fn($($arg),*) $(-> $ret)?,)* }
        impl Fns {
            fn load(get: &mut dyn FnMut(&str) -> *const c_void) -> Result<Fns, String> {
                Ok(Fns { $($name: {
                    let p = get(stringify!($name));
                    if p.is_null() { return Err(format!("{} missing", stringify!($name))); }
                    // SAFETY: the driver's entry point for this name has this signature (OpenGL 3.0 / ES 3.0)
                    unsafe { std::mem::transmute::<*const c_void, unsafe extern "system" fn($($arg),*) $(-> $ret)?>(p) }
                },)* })
            }
        }
    };
}

gl_fns! {
    glGetString: fn(Enum) -> *const u8;
    glGetIntegerv: fn(Enum, *mut i32);
    glGetError: fn() -> Enum;
    glCreateShader: fn(Enum) -> u32;
    glShaderSource: fn(u32, i32, *const *const c_char, *const i32);
    glCompileShader: fn(u32);
    glGetShaderiv: fn(u32, Enum, *mut i32);
    glGetShaderInfoLog: fn(u32, i32, *mut i32, *mut c_char);
    glDeleteShader: fn(u32);
    glCreateProgram: fn() -> u32;
    glAttachShader: fn(u32, u32);
    glBindAttribLocation: fn(u32, u32, *const c_char);
    glLinkProgram: fn(u32);
    glGetProgramiv: fn(u32, Enum, *mut i32);
    glGetProgramInfoLog: fn(u32, i32, *mut i32, *mut c_char);
    glUseProgram: fn(u32);
    glGetUniformLocation: fn(u32, *const c_char) -> i32;
    glUniform1i: fn(i32, i32);
    glUniform1f: fn(i32, f32);
    glUniform3f: fn(i32, f32, f32, f32);
    glUniform2f: fn(i32, f32, f32);
    glUniformMatrix4fv: fn(i32, i32, u8, *const f32);
    glGenVertexArrays: fn(i32, *mut u32);
    glBindVertexArray: fn(u32);
    glDeleteVertexArrays: fn(i32, *const u32);
    glGenBuffers: fn(i32, *mut u32);
    glBindBuffer: fn(Enum, u32);
    glBufferData: fn(Enum, isize, *const c_void, Enum);
    glDeleteBuffers: fn(i32, *const u32);
    glVertexAttribPointer: fn(u32, i32, Enum, u8, i32, *const c_void);
    glEnableVertexAttribArray: fn(u32);
    glGenFramebuffers: fn(i32, *mut u32);
    glBindFramebuffer: fn(Enum, u32);
    glFramebufferRenderbuffer: fn(Enum, Enum, Enum, u32);
    glFramebufferTexture2D: fn(Enum, Enum, Enum, u32, i32);
    glCheckFramebufferStatus: fn(Enum) -> Enum;
    glDeleteFramebuffers: fn(i32, *const u32);
    glGenRenderbuffers: fn(i32, *mut u32);
    glBindRenderbuffer: fn(Enum, u32);
    glRenderbufferStorage: fn(Enum, Enum, i32, i32);
    glRenderbufferStorageMultisample: fn(Enum, i32, Enum, i32, i32);
    glDeleteRenderbuffers: fn(i32, *const u32);
    glBlitFramebuffer: fn(i32, i32, i32, i32, i32, i32, i32, i32, u32, Enum);
    glDrawBuffers: fn(i32, *const Enum);
    glReadBuffer: fn(Enum);
    glGenTextures: fn(i32, *mut u32);
    glBindTexture: fn(Enum, u32);
    glActiveTexture: fn(Enum);
    glTexParameteri: fn(Enum, Enum, i32);
    glTexImage2D: fn(Enum, i32, i32, i32, i32, i32, Enum, Enum, *const c_void);
    glDeleteTextures: fn(i32, *const u32);
    glPixelStorei: fn(Enum, i32);
    glViewport: fn(i32, i32, i32, i32);
    glEnable: fn(Enum);
    glDisable: fn(Enum);
    glDepthFunc: fn(Enum);
    glCullFace: fn(Enum);
    glDepthMask: fn(u8);
    glColorMask: fn(u8, u8, u8, u8);
    glBlendFunc: fn(Enum, Enum);
    glBlendEquation: fn(Enum);
    glClearBufferfv: fn(Enum, i32, *const f32);
    glPolygonOffset: fn(f32, f32);
    glDrawArrays: fn(Enum, i32, i32);
    glDrawElements: fn(Enum, i32, Enum, *const c_void);
}

/// Column-major 4x4.
pub type Mat = [f32; 16];

pub fn mul(a: &Mat, b: &Mat) -> Mat {
    let mut o = [0.0; 16];
    for c in 0..4 {
        for r in 0..4 {
            o[c * 4 + r] = (0..4).map(|k| a[k * 4 + r] * b[c * 4 + k]).sum();
        }
    }
    o
}

fn norm(v: [f32; 3]) -> [f32; 3] {
    let l = (v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).sqrt().max(1e-6);
    [v[0] / l, v[1] / l, v[2] / l]
}

fn cross(a: [f32; 3], b: [f32; 3]) -> [f32; 3] {
    [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]]
}

fn dot(a: [f32; 3], b: [f32; 3]) -> f32 {
    a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
}

/// The view basis of a camera: (right, up, forward).
pub fn basis(eye: [f32; 3], to: [f32; 3]) -> ([f32; 3], [f32; 3], [f32; 3]) {
    let f = norm([to[0] - eye[0], to[1] - eye[1], to[2] - eye[2]]);
    let r = norm(cross(f, [0.0, 1.0, 0.0]));
    (r, cross(r, f), f)
}

fn look_at(eye: [f32; 3], to: [f32; 3]) -> Mat {
    let (r, u, f) = basis(eye, to);
    [r[0], u[0], -f[0], 0.0, r[1], u[1], -f[1], 0.0, r[2], u[2], -f[2], 0.0, -dot(r, eye), -dot(u, eye), dot(f, eye), 1.0]
}

const IDENTITY: Mat = [1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0];

/// The atlas premultiplied, then halved until a tile is one pixel. Cut-out tiles (leaves, plants) stay cut out and
/// keep how much of them is covered, so they neither thin out nor grow with distance.
fn atlas_levels(side: usize, rgba: &[u8]) -> Vec<Vec<u8>> {
    let mut first = rgba.to_vec();
    for p in first.chunks_exact_mut(4) {
        for c in 0..3 {
            p[c] = (p[c] as u32 * p[3] as u32 / 255) as u8;
        }
    }
    let tile = super::assets::TILE;
    // per tile: the share of solid pixels, or None when it has in-between alpha (glass)
    let cover: Vec<Option<f32>> = (0..(side / tile).pow(2))
        .map(|i| {
            let (x0, y0) = (i % (side / tile) * tile, i / (side / tile) * tile);
            let alphas = (0..tile * tile).map(|k| rgba[((y0 + k / tile) * side + x0 + k % tile) * 4 + 3]);
            alphas.clone().all(|a| a <= 5 || a >= 250).then(|| alphas.filter(|a| *a >= 250).count() as f32 / (tile * tile) as f32)
        })
        .collect();
    let mut levels = vec![first];
    for n in 1..=tile.trailing_zeros() as usize {
        let (from, s, t) = (&levels[n - 1], side >> n, tile >> n);
        let mut to = vec![0u8; s * s * 4];
        for y in 0..s {
            for x in 0..s {
                for c in 0..4 {
                    let at = |dx: usize, dy: usize| from[((y * 2 + dy) * s * 2 + x * 2 + dx) * 4 + c] as u32;
                    to[(y * s + x) * 4 + c] = ((at(0, 0) + at(1, 0) + at(0, 1) + at(1, 1) + 2) / 4) as u8;
                }
            }
        }
        for (i, cover) in cover.iter().enumerate() {
            let Some(cover) = *cover else { continue };
            let (x0, y0) = (i % (side / tile) * t, i / (side / tile) * t);
            let mut pixels: Vec<usize> = (0..t * t).map(|k| ((y0 + k / t) * s + x0 + k % t) * 4).collect();
            pixels.sort_by_key(|&p| std::cmp::Reverse(to[p + 3]));
            let solid = (cover * (t * t) as f32).round() as usize;
            for (rank, &p) in pixels.iter().enumerate() {
                let a = to[p + 3] as u32;
                if rank < solid && a > 0 {
                    for c in 0..3 {
                        to[p + c] = (to[p + c] as u32 * 255 / a).min(255) as u8;
                    }
                    to[p + 3] = 255;
                } else {
                    to[p..p + 4].fill(0);
                }
            }
        }
        levels.push(to);
    }
    levels
}

/// Lays place `from` onto place `onto` so that their blocks share one grid: turned by quarter turns to look about the
/// same way, then moved by whole blocks until the two player spots (nearly) meet.
pub fn grid_fit(from: &PlaceMesh, onto: &PlaceMesh) -> Mat {
    let (c, s) = [(1.0, 0.0), (0.0, 1.0), (-1.0, 0.0), (0.0, -1.0)][((onto.yaw - from.yaw) / 90.0).round().rem_euclid(4.0) as usize % 4];
    let p = from.spot;
    let turned = [p[0] * c - p[2] * s, p[1], p[0] * s + p[2] * c];
    let [x, y, z] = [0, 1, 2].map(|i| (onto.spot[i] - turned[i]).round());
    [c, 0.0, s, 0.0, 0.0, 1.0, 0.0, 0.0, -s, 0.0, c, 0.0, x, y, z, 1.0]
}

/// The camera's matrix; y is flipped so that row 0 of the texture is the top of the picture.
pub fn view_projection(eye: [f32; 3], to: [f32; 3], fov: f32, aspect: f32) -> Mat {
    let (near, far) = (0.15, 420.0);
    let t = 1.0 / (fov.to_radians() / 2.0).tan();
    let p = [t / aspect, 0.0, 0.0, 0.0, 0.0, -t, 0.0, 0.0, 0.0, 0.0, (far + near) / (near - far), -1.0, 0.0, 0.0, 2.0 * far * near / (near - far), 0.0];
    mul(&p, &look_at(eye, to))
}

fn ortho_from(centre: [f32; 3], sun: [f32; 3], half: f32) -> Mat {
    let eye = [centre[0] + sun[0] * 90.0, centre[1] + sun[1] * 90.0, centre[2] + sun[2] * 90.0];
    let (near, far) = (20.0, 180.0);
    let p = [1.0 / half, 0.0, 0.0, 0.0, 0.0, 1.0 / half, 0.0, 0.0, 0.0, 0.0, -2.0 / (far - near), 0.0, 0.0, 0.0, -(far + near) / (far - near), 1.0];
    mul(&p, &look_at(eye, centre))
}

/// Light and sky of an hour.
pub struct Look {
    /// direction to the sun, as (right, up, forward) of the camera
    sun: [f32; 3],
    sun_colour: [f32; 3],
    sky_top: [f32; 3],
    sky_low: [f32; 3],
    ambient: [f32; 3],
    fog: [f32; 3],
    cloud: [f32; 3],
    sky_below: [f32; 3],
    ground: [f32; 3],
    glow: [f32; 3],
    shaft: [f32; 3],
    /// where the fog begins and where it is all
    fog_range: [f32; 2],
    /// 1 = fog by the distance in space, not only across the ground
    fog_3d: f32,
    stars: f32,
    caustics: f32,
    shadows: f32,
}

fn linear(c: u32, k: f32) -> [f32; 3] {
    [c >> 16 & 255, c >> 8 & 255, c & 255].map(|v| (v as f32 / 255.0).powf(2.2) * k)
}

fn srgb(c: u32) -> [f32; 3] {
    linear(c, 1.0)
}

impl Look {
    /// Part of the way from this look to `to`.
    fn mix(mut self, to: &Look, k: f32) -> Look {
        for (a, b) in [(&mut self.sky_below, to.sky_below), (&mut self.ground, to.ground), (&mut self.glow, to.glow), (&mut self.shaft, to.shaft), (&mut self.sun_colour, to.sun_colour), (&mut self.sky_top, to.sky_top), (&mut self.sky_low, to.sky_low), (&mut self.ambient, to.ambient), (&mut self.fog, to.fog), (&mut self.cloud, to.cloud)] {
            *a = [0, 1, 2].map(|i| a[i] + (b[i] - a[i]) * k);
        }
        self.sun = to.sun;
        self.fog_range = [0, 1].map(|i| self.fog_range[i] + (to.fog_range[i] - self.fog_range[i]) * k);
        self.fog_3d = to.fog_3d;
        self.shadows += (to.shadows - self.shadows) * k;
        self.stars += (to.stars - self.stars) * k;
        self.caustics += (to.caustics - self.caustics) * k;
        self
    }

    pub fn of(time: u32, dimension: Dimension) -> Look {
        // intensities are the concept's lights divided by pi (a Lambert surface)
        let make = |sun: [f32; 3], sun_c: u32, sun_i: f32, sky: [u32; 2], amb: u32, amb_i: f32, fog: u32, cloud: u32| Look {
            sun,
            sun_colour: linear(sun_c, sun_i / std::f32::consts::PI),
            sky_top: srgb(sky[0]),
            sky_low: srgb(sky[1]),
            ambient: linear(amb, amb_i / std::f32::consts::PI),
            fog: srgb(fog),
            cloud: srgb(cloud),
            sky_below: srgb(sky[1]),
            ground: [0.26, 0.23, 0.2],
            glow: [0.95, 0.627, 0.323],
            shaft: [0.0; 3],
            fog_range: [92.0, 245.0],
            fog_3d: 0.0,
            stars: 0.0,
            caustics: 0.0,
            shadows: 1.0,
        };
        match dimension {
            Dimension::Nether => make([0.3, 0.9, -0.3], 0xffb090, 1.2, [0x2a0d0a, 0x5a1d14], 0xc08070, 2.2, 0x4a1a12, 0x000000),
            Dimension::End => make([-0.4, 0.8, -0.4], 0xd0c0ff, 1.4, [0x0c0814, 0x241a36], 0xa890c8, 2.0, 0x1c1428, 0x000000),
            Dimension::Overworld => match time {
                1500..=10999 => make([-0.8, 0.75, -0.25], 0xfff0d8, 2.8, [0x5f95e8, 0xb9d4f2], 0xbfd3ee, 1.4, 0xb7d0ec, 0xffffff),
                11000..=13799 => make([-0.9, 0.5, -0.45], 0xffb070, 2.7, [0x4d4a76, 0xf3a269], 0x9b8bb4, 1.2, 0xdd9a74, 0xf0a898),
                13800..=22199 => make([0.5, 0.8, -0.3], 0x8fa8e0, 1.0, [0x0b1026, 0x27355f], 0x6577b0, 1.6, 0x1f2a4c, 0x39456b),
                _ => make([0.85, 0.6, -0.45], 0xffdfb0, 2.5, [0x6b98d6, 0xf0dcc0], 0xb4c0d8, 1.2, 0xdfd2c2, 0xfff2e4),
            },
        }
    }
}

impl Look {
    /// The look of a place: its own when it brings one, else that of its hour.
    fn at(mesh: &PlaceMesh) -> Look {
        let mut look = Look::of(mesh.time, mesh.dimension);
        let Some(a) = mesh.look else { return look };
        let pi = std::f32::consts::PI;
        look.sun = a.sun;
        look.sun_colour = linear(a.sun_colour, a.sun_power / pi);
        look.sky_top = srgb(a.sky_top);
        look.sky_low = srgb(a.sky_low);
        look.sky_below = srgb(a.sky_below);
        look.ambient = linear(a.ambient, a.ambient_power / pi);
        look.ground = [a.ground >> 16 & 255, a.ground >> 8 & 255, a.ground & 255].map(|v| v as f32 / 255.0);
        look.fog = srgb(a.fog);
        look.glow = linear(a.glow, a.glow_power);
        look.shaft = linear(a.shaft, a.shaft_power);
        look.fog_range = [a.fog_near, a.fog_far.max(a.fog_near + 1.0)];
        look.fog_3d = 1.0;
        look.stars = if a.flags & Atmosphere::STARS != 0 { 1.0 } else { 0.0 };
        look.shadows = if a.flags & Atmosphere::FILL != 0 { 0.0 } else { 1.0 };
        look.caustics = if a.flags & Atmosphere::SUBMERGED != 0 { 1.0 } else { 0.0 };
        look
    }
}

/// Light shafts falling in from above and ahead, shared by the sky and the blocks: `ray` from the eye.
const SHAFTS: &str = "
uniform vec3 uShaft, uShaftDir; uniform float uTime;
float shafts(vec3 ray) {
  if (dot(uShaft, uShaft) <= 0.0) return 0.0;
  vec3 d = normalize(ray);
  float toward = max(dot(d, uShaftDir), 0.0);
  vec3 a = normalize(cross(uShaftDir, vec3(0.0, 0.0, 1.0) + uShaftDir.zxy * 0.3));
  vec3 b = cross(uShaftDir, a);
  float ang = atan(dot(d, a), dot(d, b));
  float n = sin(ang * 17.0 + uTime * 0.21) * 0.5 + sin(ang * 29.0 - uTime * 0.17) * 0.35 + sin(ang * 7.0 + 1.7) * 0.4;
  return smoothstep(0.05, 0.95, n) * pow(toward, 2.0) + pow(toward, 7.0) * 0.45;
}
";

/// A run of figure triangles sharing one picture.
pub struct ActorDraw {
    pub texture: Arc<Texture>,
    pub first: usize,
    pub count: usize,
}

/// The place that is leaving: seconds since the new one began to take over, and the camera it was last seen with.
#[derive(Clone)]
pub struct Swap {
    pub time: f32,
    pub from: Arc<PlaceMesh>,
    pub eye: [f32; 3],
    pub to: [f32; 3],
    pub fov: f32,
}

/// Everything about one frame apart from the mesh.
pub struct FrameParams<'a> {
    pub swap: Option<Swap>,
    pub eye: [f32; 3],
    pub to: [f32; 3],
    pub fov: f32,
    /// seconds since the place started building up
    pub time: f32,
    /// seconds since a wave left the player's spot (a game starts), below 0 = none
    pub wave: f32,
    pub actors: &'a [Vertex],
    pub draws: &'a [ActorDraw],
}

const VERT: &str = "
in vec3 aPos; in vec2 aUv; in vec4 aColor; in vec4 aNormal; in vec4 aCell;
uniform mat4 uViewProj; uniform mat4 uShadow; uniform float uTime; uniform float uBuild;
// another place taking over: seconds since it began, 1 = the coming place, -1 = the leaving one, its player's spot
uniform float uSwap; uniform float uSide; uniform vec3 uSpot;
// seconds since a wave left the player's spot, below 0 = none: a ring of light runs outwards and every block hops as it passes
uniform float uWave;
// lays the leaving place onto the coming one's block grid
uniform mat4 uModel;
centroid out vec2 vUv; centroid out vec4 vColor; out vec3 vNormal; centroid out vec3 vPos; centroid out vec4 vShadow; out float vNew; out vec4 vReveal;
void main() {
  vec3 pos = aPos; vNew = 0.0;
  vReveal = vec4(pos - aCell.xyz * 0.5, (-aCell.w - 1.0) * 0.001);
  if (uBuild > 0.5 && uSide != 0.0) {
    // a ring from the player outwards, every block at its own moment: it is either the old one or the new one
    vec3 at = (uModel * vec4(aCell.xyz * 0.5, 1.0)).xyz - uSpot;
    float d = length(at.xz);
    float order = fract(sin(dot(floor(at), vec3(12.9898, 78.233, 37.719))) * 43758.5453);
    float since = uSwap - (min(d, 40.0) * 0.02 + max(d - 40.0, 0.0) * 0.003 + clamp(at.y, -4.0, 20.0) * 0.008 + order * 0.22);
    if ((since < 0.0) == (uSide > 0.0)) { gl_Position = vec4(2.0, 2.0, 2.0, 1.0); vUv = vec2(0.0); vColor = vec4(0.0); vNormal = vec3(0.0); vPos = pos; vShadow = vec4(0.0); return; }
    if (uSide > 0.0) vNew = 0.55 * (1.0 - smoothstep(0.0, 0.2, since));
  }
  if (uBuild > 0.5) {
    float p = clamp((uTime - aCell.w * 0.001) / 0.55, 0.0, 1.0);
    if (p <= 0.0) { gl_Position = vec4(2.0, 2.0, 2.0, 1.0); vUv = vec2(0.0); vColor = vec4(0.0); vNormal = vec3(0.0); vPos = pos; vShadow = vec4(0.0); return; }
    float q = p - 1.0;
    float back = 1.0 + 2.4 * q * q * q + 1.4 * q * q;
    float fall = q * q * q;
    vec3 c = aCell.xyz * 0.5;
    pos = c + (aPos - c) * back + vec3(0.0, -fall * 3.5, 0.0);
    vNew = max(vNew, 1.0 - p);
    if (uWave >= 0.0) {
      vec3 at = (uModel * vec4(c, 1.0)).xyz - uSpot;
      float d = length(at.xz);
      float order = fract(sin(dot(floor(at), vec3(12.9898, 78.233, 37.719))) * 43758.5453);
      float since = uWave - d / 13.0 - max(at.y, 0.0) * 0.03 - order * 0.07;
      float fade = 1.0 - smoothstep(12.0, 26.0, d);
      // the ground right under the figures lights up but stays put, else they would stand in it
      float lift = smoothstep(2.8, 4.2, d) * fade;
      float h = clamp(since / 0.42, 0.0, 1.0);
      pos.y += sin(h * 3.14159) * 0.34 * lift;
      vNew = max(vNew, 1.15 * fade * smoothstep(0.0, 0.05, since) * (1.0 - smoothstep(0.05, 0.5, since)));
    }
  }
  pos = (uModel * vec4(pos, 1.0)).xyz;
  vUv = aUv; vColor = aColor; vNormal = mat3(uModel) * aNormal.xyz; vPos = pos;
  vShadow = uShadow * vec4(pos, 1.0);
  gl_Position = uViewProj * vec4(pos, 1.0);
}";

const FRAG: &str = "
centroid in vec2 vUv; centroid in vec4 vColor; in vec3 vNormal; centroid in vec3 vPos; centroid in vec4 vShadow; in float vNew; in vec4 vReveal;
uniform sampler2D uMap; uniform sampler2DShadow uDepth;
uniform vec3 uSun, uSunColour, uAmbient, uGround, uFog, uEye;
uniform float uAlpha, uScroll, uFrames, uGlass, uFog3d, uCaustic, uShadows;
uniform vec3 uGlow; uniform vec2 uFogRange;
out vec4 frag;
//SHAFTS
float caustic(vec2 p) {
  float t = uTime * 0.6;
  vec2 q = p * 1.3 + vec2(sin(p.y * 0.9 + t), cos(p.x * 0.8 - t * 0.8)) * 1.1;
  return pow(1.0 - abs(sin(q.x + t * 0.3) * sin(q.y - t * 0.4)), 6.0);
}
float blockStart(vec3 at) {
  vec3 blockPos = floor(at * 4.0);
  float order = fract(dot(blockPos, vec3(0.37, 0.13, 0.61)));
  return clamp(blockPos.y / 8.0, 0.0, 1.0) * 0.72 + order * 0.14;
}
void main() {
  if (vReveal.w >= 0.0) {
    if (vReveal.w < 1.0 && vReveal.w < blockStart(vReveal.xyz - normalize(vNormal) * 0.02)) discard;
  }
  vec2 uv = vUv;
  if (uFrames > 0.0) uv = vec2(fract(vUv.x), fract(fract(vUv.y + uScroll) / uFrames));
  vec4 t = texture(uMap, uv);
  if (t.a < (uGlass > 0.0 ? 0.02 : 0.5) && uFrames <= 0.0) discard;
  // glass in two goes: its solid pixels (uGlass 2, they hide what is behind), then the see-through ones (1)
  if (uGlass > 1.5 ? t.a < 0.99 : uGlass > 0.5 && t.a >= 0.99) discard;
  // glass keeps its own colour and how much it covers
  vec3 albedo = pow(t.rgb / max(t.a, 0.001), vec3(2.2));
  vec3 tint = vColor.rgb * vColor.rgb;
  if (uFrames > 0.0) tint *= 1.5;
  albedo *= tint;
  vec3 n = normalize(vNormal);
  float shade = 1.0;
  vec3 s = vShadow.xyz / vShadow.w * 0.5 + 0.5;
  if (s.x > 0.0 && s.x < 1.0 && s.y > 0.0 && s.y < 1.0 && s.z < 1.0) {
    float z = s.z - 0.0012 - 0.0015 * (1.0 - abs(dot(n, uSun)));
    float e = 1.0 / 2048.0;
    shade = (texture(uDepth, vec3(s.xy, z)) * 2.0 + texture(uDepth, vec3(s.xy + vec2(e, e), z)) + texture(uDepth, vec3(s.xy - vec2(e, e), z))
      + texture(uDepth, vec3(s.xy + vec2(e, -e), z)) + texture(uDepth, vec3(s.xy + vec2(-e, e), z))) / 6.0;
  }
  shade = mix(1.0, shade, uShadows);
  vec3 hemi = mix(uAmbient * uGround, uAmbient, n.y * 0.5 + 0.5);
  vec3 lit = albedo * (hemi + uSunColour * max(dot(n, uSun), 0.0) * shade);
  lit += albedo * uGlow * vColor.a * vColor.a;
  if (uCaustic > 0.0) lit += albedo * vec3(0.45, 0.9, 1.0) * caustic(vPos.xz + vPos.y * 0.4) * uCaustic * (0.25 + 0.75 * max(n.y, 0.0)) * 0.9;
  lit += albedo * vNew * vNew * 0.6;
  if (vReveal.w >= 0.0 && vReveal.w < 1.0) lit += albedo * (1.0 - smoothstep(0.0, 0.12, vReveal.w - blockStart(vReveal.xyz - normalize(vNormal) * 0.02))) * 0.9;
  float far = uFog3d > 0.0 ? distance(vPos, uEye) : distance(vPos.xz, uEye.xz);
  lit = mix(lit, uFog, smoothstep(uFogRange.x, uFogRange.y, far));
  lit += uShaft * shafts(vPos - uEye) * clamp((far - 5.0) / 20.0, 0.0, 1.0);
  frag = vec4(pow(lit, vec3(1.0 / 2.2)), 1.0) * (uGlass > 0.0 ? t.a : uAlpha);
}";

const DEPTH_FRAG: &str = "
centroid in vec2 vUv; centroid in vec4 vColor; in vec3 vNormal; centroid in vec3 vPos; centroid in vec4 vShadow; in float vNew; in vec4 vReveal;
uniform sampler2D uMap;
out vec4 frag;
float blockStart(vec3 at) {
  vec3 blockPos = floor(at * 4.0);
  float order = fract(dot(blockPos, vec3(0.37, 0.13, 0.61)));
  return clamp(blockPos.y / 8.0, 0.0, 1.0) * 0.72 + order * 0.14;
}
void main() { if (vReveal.w >= 0.0) {
    if (vReveal.w < 1.0 && vReveal.w < blockStart(vReveal.xyz - normalize(vNormal) * 0.02)) discard;
  }
  if (texture(uMap, vUv).a < 0.5) discard; frag = vec4(1.0); }";

const SKY_VERT: &str = "
in vec3 aPos;
uniform vec3 uRight, uUp, uForward;
out vec3 vRay;
void main() {
  vRay = uForward + uRight * aPos.x - uUp * aPos.y;
  gl_Position = vec4(aPos.xy, 0.0, 1.0);
}";

const SKY_FRAG: &str = "
in vec3 vRay;
uniform vec3 uTop, uLow, uBelow;
uniform float uStars;
out vec4 frag;
//SHAFTS
float speck(vec3 d, float scale) {
  vec3 p = d * scale, cell = floor(p);
  float r = fract(sin(dot(cell, vec3(12.9898, 78.233, 37.719))) * 43758.5453);
  return step(0.985, r) * smoothstep(0.42, 0.12, length(fract(p) - 0.5)) * fract(r * 91.7);
}
void main() {
  vec3 d = normalize(vRay);
  float h = clamp(d.y * 2.2, 0.0, 1.0);
  vec3 c = mix(uLow, uTop, pow(h, 0.8));
  c = mix(c, uBelow, clamp(-d.y * 3.0, 0.0, 1.0));
  if (uStars > 0.0) {
    float cloud = sin(d.x * 5.0 + sin(d.y * 7.0 + d.z * 3.0) * 1.6) * sin(d.y * 9.0 + d.z * 4.0 + sin(d.x * 6.0));
    float band = exp(-pow((d.y - 0.22 - d.x * 0.25) * 4.0, 2.0));
    c += uTop * (smoothstep(0.0, 0.9, cloud) * 1.4 + 2.2 * band * (0.6 + 0.4 * cloud)) * uStars;
    c += vec3(0.75, 0.62, 1.0) * (speck(d, 110.0) + speck(d.zxy, 230.0) * 0.6) * uStars;
  }
  c += uShaft * shafts(vRay);
  frag = vec4(pow(c, vec3(1.0 / 2.2)), 1.0);
}";

const CLOUD_VERT: &str = "
in vec3 aPos;
uniform mat4 uViewProj; uniform vec3 uCentre;
out vec2 vUv; out float vFar;
void main() {
  vec3 p = uCentre + vec3(aPos.x * 320.0, 0.0, aPos.y * 320.0);
  vUv = aPos.xy * 0.21;
  vFar = length(aPos.xy);
  gl_Position = uViewProj * vec4(p, 1.0);
}";

const CLOUD_FRAG: &str = "
in vec2 vUv; in float vFar;
uniform sampler2D uMap; uniform vec3 uColour; uniform float uScroll;
out vec4 frag;
void main() {
  float a = texture(uMap, vUv + vec2(uScroll, 0.0)).a;
  if (a < 0.1) discard;
  a *= 0.7 * (1.0 - smoothstep(0.55, 1.0, vFar));
  frag = vec4(pow(uColour, vec3(1.0 / 2.2)), 1.0) * a;
}";

struct Program {
    id: u32,
    at: std::collections::HashMap<&'static str, i32>,
}

struct Buffers {
    vao: u32,
    vbo: u32,
}

struct Uploaded {
    /// which mesh is in the buffers
    key: u64,
    solid: Buffers,
    water: Buffers,
    glass: Buffers,
    glass_quads: usize,
    inner: Buffers,
    inner_quads: usize,
    solid_quads: usize,
    water_quads: usize,
    atlas: u32,
    water_tex: (u32, f32),
    clouds: u32,
}

struct Renderer {
    f: Fns,
    lit: Program,
    depth: Program,
    sky: Program,
    cloud: Program,
    /// sky triangle and cloud square
    shapes: Buffers,
    actors: Buffers,
    index: u32,
    indices_for: usize,
    target: (u32, u32, u32, i32, i32),
    resolve_fbo: u32,
    shadow_fbo: u32,
    shadow_tex: u32,
    /// The finished place's own shadows (mesh id in `still_of`): copied each frame, only the figures are drawn anew.
    still_fbo: u32,
    still_of: u64,
    samples: i32,
    actor_textures: Vec<(std::sync::Weak<Texture>, u32)>,
    mesh: Option<Uploaded>,
    /// the place before this one, while the new one takes over
    old: Option<Uploaded>,
}

enum State {
    Off,
    Loaded(Box<Fns>),
    Ready(Box<Renderer>),
    Failed,
}

thread_local! {
    static STATE: RefCell<State> = const { RefCell::new(State::Off) };
}

/// Hands the window's GL entry points over. Call with the context current.
pub fn init(get: &mut dyn FnMut(&str) -> *const c_void) {
    if std::env::var_os("VELO_3D_CPU").is_some_and(|v| v != "0") {
        return;
    }
    let state = match Fns::load(get) {
        Ok(f) => State::Loaded(Box::new(f)),
        Err(e) => {
            eprintln!("[ui] no 3D place: {e}");
            State::Failed
        }
    };
    STATE.with(|s| *s.borrow_mut() = state);
}

/// Whether places can be drawn at all (a window with a usable GL context).
pub fn ready() -> bool {
    STATE.with(|s| matches!(*s.borrow(), State::Loaded(_) | State::Ready(_)))
}

pub fn shutdown() {
    STATE.with(|s| *s.borrow_mut() = State::Off);
}

/// Frees what the next frame makes again (the context current). The mesh's buffers stay: they are the only copy.
pub fn release() {
    STATE.with(|s| {
        if let State::Ready(r) = &mut *s.borrow_mut() {
            r.free();
        }
    });
}

/// Draws one frame into the GL texture `texture` (`w` x `h`).
pub(crate) fn draw(mesh: &Arc<PlaceMesh>, p: &FrameParams, texture: u32, w: i32, h: i32) -> Result<(), String> {
    STATE.with(|s| {
        let mut s = s.borrow_mut();
        if let State::Loaded(_) = &*s {
            let State::Loaded(f) = std::mem::replace(&mut *s, State::Failed) else { unreachable!() };
            match Renderer::new(*f) {
                Ok(r) => *s = State::Ready(Box::new(r)),
                Err(e) => return Err(e),
            }
        }
        match &mut *s {
            State::Ready(r) => r.draw(mesh, p, texture, w, h),
            _ => Err("no GL".into()),
        }
    })
}

/// After a failure nothing more is tried.
pub(crate) fn give_up() {
    STATE.with(|s| *s.borrow_mut() = State::Failed);
}

const ATTRIBUTES: [&str; 5] = ["aPos", "aUv", "aColor", "aNormal", "aCell"];

impl Renderer {
    fn new(f: Fns) -> Result<Renderer, String> {
        // SAFETY: plain GL calls on the current context with valid pointers
        unsafe {
            let version = (f.glGetString)(VERSION);
            if version.is_null() {
                return Err("no GL version".into());
            }
            let version = CStr::from_ptr(version as *const c_char).to_string_lossy().into_owned();
            let es = version.contains("OpenGL ES");
            let header = if es {
                "#version 300 es\nprecision highp float;\nprecision highp int;\nprecision highp sampler2DShadow;\n"
            } else {
                "#version 330 core\n"
            };
            let program = |vert: &str, frag: &str| -> Result<Program, String> {
                let compile = |kind: Enum, src: &str| -> Result<u32, String> {
                    let sh = (f.glCreateShader)(kind);
                    let text = CString::new(format!("{header}{src}")).map_err(|e| e.to_string())?;
                    let ptr = text.as_ptr();
                    (f.glShaderSource)(sh, 1, &ptr, std::ptr::null());
                    (f.glCompileShader)(sh);
                    let mut ok = 0;
                    (f.glGetShaderiv)(sh, COMPILE_STATUS, &mut ok);
                    if ok == 0 {
                        let mut log = [0 as c_char; 1024];
                        (f.glGetShaderInfoLog)(sh, 1024, std::ptr::null_mut(), log.as_mut_ptr());
                        return Err(CStr::from_ptr(log.as_ptr()).to_string_lossy().into_owned());
                    }
                    Ok(sh)
                };
                let (v, fr) = (compile(VERTEX_SHADER, vert)?, compile(FRAGMENT_SHADER, &frag.replace("//SHAFTS", SHAFTS))?);
                let id = (f.glCreateProgram)();
                (f.glAttachShader)(id, v);
                (f.glAttachShader)(id, fr);
                for (i, name) in ATTRIBUTES.iter().enumerate() {
                    let name = CString::new(*name).unwrap();
                    (f.glBindAttribLocation)(id, i as u32, name.as_ptr());
                }
                (f.glLinkProgram)(id);
                (f.glDeleteShader)(v);
                (f.glDeleteShader)(fr);
                let mut ok = 0;
                (f.glGetProgramiv)(id, LINK_STATUS, &mut ok);
                if ok == 0 {
                    let mut log = [0 as c_char; 1024];
                    (f.glGetProgramInfoLog)(id, 1024, std::ptr::null_mut(), log.as_mut_ptr());
                    return Err(CStr::from_ptr(log.as_ptr()).to_string_lossy().into_owned());
                }
                let names = ["uViewProj", "uShadow", "uTime", "uBuild", "uMap", "uDepth", "uSun", "uSunColour", "uAmbient", "uGround", "uFog", "uEye", "uAlpha", "uScroll", "uFrames", "uSwap", "uWave", "uSide", "uSpot", "uModel", "uGlass", "uRight", "uUp", "uForward", "uTop", "uLow", "uCentre", "uColour", "uBelow", "uStars", "uShaft", "uShaftDir", "uFogRange", "uFog3d", "uCaustic", "uGlow", "uShadows"];
                let at = names
                    .iter()
                    .map(|&n| {
                        let c = CString::new(n).unwrap();
                        (n, (f.glGetUniformLocation)(id, c.as_ptr()))
                    })
                    .collect();
                Ok(Program { id, at })
            };
            let lit = program(VERT, FRAG)?;
            let depth = program(VERT, DEPTH_FRAG)?;
            let sky = program(SKY_VERT, SKY_FRAG)?;
            let cloud = program(CLOUD_VERT, CLOUD_FRAG)?;
            let mut max_samples = 0;
            (f.glGetIntegerv)(MAX_SAMPLES, &mut max_samples);
            let shapes = buffers(&f);
            let points: [f32; 27] = [-1.0, -1.0, 0.0, 3.0, -1.0, 0.0, -1.0, 3.0, 0.0, -1.0, -1.0, 0.0, 1.0, -1.0, 0.0, 1.0, 1.0, 0.0, -1.0, -1.0, 0.0, 1.0, 1.0, 0.0, -1.0, 1.0, 0.0];
            (f.glBindVertexArray)(shapes.vao);
            (f.glBindBuffer)(ARRAY_BUFFER, shapes.vbo);
            (f.glBufferData)(ARRAY_BUFFER, std::mem::size_of_val(&points) as isize, points.as_ptr() as *const c_void, STATIC_DRAW);
            (f.glVertexAttribPointer)(0, 3, FLOAT, 0, 12, std::ptr::null());
            (f.glEnableVertexAttribArray)(0);
            (f.glBindVertexArray)(0);
            let actors = buffers(&f);
            layout(&f, &actors);
            let (mut index, mut resolve_fbo) = (0, 0);
            (f.glGenBuffers)(1, &mut index);
            (f.glGenFramebuffers)(1, &mut resolve_fbo);
            let (still_fbo, _) = shadow_map(&f)?;
            let (shadow_fbo, shadow_tex) = shadow_map(&f)?;
            Ok(Renderer { f, lit, depth, sky, cloud, shapes, actors, index, indices_for: 0, target: (0, 0, 0, 0, 0), resolve_fbo, shadow_fbo, shadow_tex, still_fbo, still_of: 0, samples: max_samples.clamp(1, 4), actor_textures: Vec::new(), mesh: None, old: None })
        }
    }

    fn texture(&self, w: usize, h: usize, rgba: &[u8], repeat: bool) -> u32 {
        let f = &self.f;
        let mut id = 0;
        // SAFETY: `rgba` holds w * h pixels
        unsafe {
            (f.glBindBuffer)(PIXEL_UNPACK_BUFFER, 0);
            for (k, v) in [(UNPACK_ALIGNMENT, 4), (UNPACK_ROW_LENGTH, 0), (UNPACK_SKIP_ROWS, 0), (UNPACK_SKIP_PIXELS, 0)] {
                (f.glPixelStorei)(k, v);
            }
            (f.glGenTextures)(1, &mut id);
            (f.glBindTexture)(TEXTURE_2D, id);
            (f.glTexImage2D)(TEXTURE_2D, 0, RGBA8 as i32, w as i32, h as i32, 0, RGBA, UNSIGNED_BYTE, rgba.as_ptr() as *const c_void);
            let wrap = if repeat { REPEAT } else { CLAMP_TO_EDGE };
            for (k, v) in [(TEXTURE_MIN_FILTER, NEAREST), (TEXTURE_MAG_FILTER, NEAREST), (TEXTURE_WRAP_S, wrap), (TEXTURE_WRAP_T, wrap)] {
                (f.glTexParameteri)(TEXTURE_2D, k, v);
            }
        }
        id
    }

    /// The block atlas with smaller versions for the distance (without them leaves sparkle and draw bright seams).
    fn atlas_texture(&self, side: usize, rgba: &[u8]) -> u32 {
        let levels = atlas_levels(side, rgba);
        let id = self.texture(side, side, &levels[0], false);
        let f = &self.f;
        // SAFETY: level n holds (side >> n) squared pixels
        unsafe {
            for (n, pixels) in levels.iter().enumerate().skip(1) {
                let s = (side >> n) as i32;
                (f.glTexImage2D)(TEXTURE_2D, n as i32, RGBA8 as i32, s, s, 0, RGBA, UNSIGNED_BYTE, pixels.as_ptr() as *const c_void);
            }
            (f.glTexParameteri)(TEXTURE_2D, TEXTURE_MAX_LEVEL, levels.len() as i32 - 1);
            (f.glTexParameteri)(TEXTURE_2D, TEXTURE_MIN_FILTER, NEAREST_MIPMAP_LINEAR);
        }
        id
    }

    fn drop_mesh(&mut self, m: Option<Uploaded>) {
        let Some(m) = m else { return };
        let f = &self.f;
        // SAFETY: names made by this renderer
        unsafe {
            for b in [&m.solid, &m.water, &m.inner, &m.glass] {
                (f.glDeleteVertexArrays)(1, &b.vao);
                (f.glDeleteBuffers)(1, &b.vbo);
            }
            for t in [m.atlas, m.water_tex.0, m.clouds] {
                (f.glDeleteTextures)(1, &t);
            }
        }
    }

    fn free(&mut self) {
        let old = self.old.take();
        self.drop_mesh(old);
        let f = &self.f;
        let (fbo, color, depth, _, _) = self.target;
        // SAFETY: names made by this renderer
        unsafe {
            (f.glDeleteFramebuffers)(1, &fbo);
            (f.glDeleteRenderbuffers)(1, &color);
            (f.glDeleteRenderbuffers)(1, &depth);
            for (_, t) in self.actor_textures.drain(..) {
                (f.glDeleteTextures)(1, &t);
            }
        }
        self.target = (0, 0, 0, 0, 0);
    }

    fn upload(&mut self, mesh: &Arc<PlaceMesh>, keep: bool) {
        let key = mesh.id;
        if self.mesh.as_ref().is_some_and(|m| m.key == key) {
            return;
        }
        // taken: the buffers hold it from here on
        let geometry = std::mem::take(&mut *mesh.geometry.lock().unwrap_or_else(|e| e.into_inner()));
        if geometry.solid.is_empty() {
            return;
        }
        let before = self.mesh.take();
        let gone = if keep { std::mem::replace(&mut self.old, before) } else { before };
        self.drop_mesh(gone);
        let side = super::assets::GRID * super::assets::TILE;
        let atlas = self.atlas_texture(side, &geometry.atlas);
        let (water_tex, frames) = match &geometry.water_tex {
            Some((w, h, px)) => (self.texture(*w, *h, px, true), (*h / (*w).max(1)).max(1) as f32),
            None => (self.texture(1, 1, &[255; 4], true), 1.0),
        };
        let clouds = match &geometry.cloud_tex {
            Some((w, h, px)) => self.texture(*w, *h, px, true),
            None => self.texture(1, 1, &[0; 4], true),
        };
        let fill = |f: &Fns, v: &[Vertex]| {
            let b = buffers(f);
            layout(f, &b);
            // SAFETY: `v` is live for the call
            unsafe {
                (f.glBindBuffer)(ARRAY_BUFFER, b.vbo);
                (f.glBufferData)(ARRAY_BUFFER, std::mem::size_of_val(v) as isize, v.as_ptr() as *const c_void, STATIC_DRAW);
            }
            b
        };
        let solid = fill(&self.f, &geometry.solid);
        let water = fill(&self.f, &geometry.water);
        let inner = fill(&self.f, &geometry.inner);
        let glass = fill(&self.f, &geometry.glass);
        let glass_quads = geometry.glass.len() / 4;
        let inner_quads = geometry.inner.len() / 4;
        let (solid_quads, water_quads) = (geometry.solid.len() / 4, geometry.water.len() / 4);
        self.index_quads(solid_quads.max(water_quads).max(inner_quads).max(glass_quads));
        self.mesh = Some(Uploaded { key, solid, water, glass, glass_quads, inner, inner_quads, solid_quads, water_quads, atlas, water_tex: (water_tex, frames), clouds });
    }

    fn index_quads(&mut self, quads: usize) {
        if quads <= self.indices_for {
            return;
        }
        let indices: Vec<u32> = (0..quads as u32).flat_map(|q| [0, 1, 2, 0, 2, 3].map(|i| q * 4 + i)).collect();
        let f = &self.f;
        // SAFETY: `indices` is live for the call
        unsafe {
            (f.glBindVertexArray)(0);
            (f.glBindBuffer)(ELEMENT_ARRAY_BUFFER, self.index);
            (f.glBufferData)(ELEMENT_ARRAY_BUFFER, (indices.len() * 4) as isize, indices.as_ptr() as *const c_void, STATIC_DRAW);
        }
        self.indices_for = quads;
    }

    fn target(&mut self, w: i32, h: i32) -> Result<u32, String> {
        let (fbo, color, depth, tw, th) = self.target;
        if fbo != 0 && tw == w && th == h {
            return Ok(fbo);
        }
        let f = &self.f;
        // SAFETY: plain GL calls on the current context
        unsafe {
            if fbo != 0 {
                (f.glDeleteFramebuffers)(1, &fbo);
                (f.glDeleteRenderbuffers)(1, &color);
                (f.glDeleteRenderbuffers)(1, &depth);
            }
            let (mut fbo, mut color, mut depth) = (0, 0, 0);
            (f.glGenFramebuffers)(1, &mut fbo);
            (f.glGenRenderbuffers)(1, &mut color);
            (f.glGenRenderbuffers)(1, &mut depth);
            (f.glBindFramebuffer)(FRAMEBUFFER, fbo);
            for (rb, format, attachment) in [(color, RGBA8, COLOR_ATTACHMENT0), (depth, DEPTH_COMPONENT24, DEPTH_ATTACHMENT)] {
                (f.glBindRenderbuffer)(RENDERBUFFER, rb);
                if self.samples > 1 {
                    (f.glRenderbufferStorageMultisample)(RENDERBUFFER, self.samples, format, w, h);
                } else {
                    (f.glRenderbufferStorage)(RENDERBUFFER, format, w, h);
                }
                (f.glFramebufferRenderbuffer)(FRAMEBUFFER, attachment, RENDERBUFFER, rb);
            }
            (f.glBindRenderbuffer)(RENDERBUFFER, 0);
            self.target = (fbo, color, depth, w, h);
            let status = (f.glCheckFramebufferStatus)(FRAMEBUFFER);
            if status != FRAMEBUFFER_COMPLETE {
                return Err(format!("framebuffer incomplete ({status:#x})"));
            }
            Ok(fbo)
        }
    }

    fn actor_texture(&mut self, t: &Arc<Texture>) -> u32 {
        if let Some((_, id)) = self.actor_textures.iter().find(|(w, _)| w.as_ptr() == Arc::as_ptr(t)) {
            return *id;
        }
        let f = &self.f;
        self.actor_textures.retain(|(w, id)| {
            let alive = w.strong_count() > 0;
            if !alive {
                // SAFETY: a name made by this renderer
                unsafe { (f.glDeleteTextures)(1, id) };
            }
            alive
        });
        let level = &t.levels[0];
        let px: Vec<u8> = level.px.iter().flatten().copied().collect();
        let id = self.texture(level.w, level.h, &px, false);
        self.actor_textures.push((Arc::downgrade(t), id));
        id
    }

    fn draw(&mut self, mesh: &Arc<PlaceMesh>, p: &FrameParams, texture: u32, w: i32, h: i32) -> Result<(), String> {
        // SAFETY: state calls; clears what an earlier user of the context left
        unsafe {
            (self.f.glGetError)();
        }
        self.upload(mesh, p.swap.is_some());
        if p.swap.is_none() {
            let old = self.old.take();
            self.drop_mesh(old);
        }
        let fbo = self.target(w, h)?;
        let textures: Vec<u32> = p.draws.iter().map(|d| self.actor_texture(&d.texture)).collect();
        self.index_quads(1);
        let look = Look::at(mesh);
        // the light turns with the camera's first view, so the shadow always falls the same way
        let yaw = mesh.yaw.to_radians();
        let (fwd, right) = ([-yaw.sin(), yaw.cos()], [-yaw.cos(), -yaw.sin()]);
        let sun = norm([right[0] * look.sun[0] + fwd[0] * look.sun[2], look.sun[1], right[1] * look.sun[0] + fwd[1] * look.sun[2]]);
        let spot = mesh.spot;
        let shadow = ortho_from([spot[0] + fwd[0] * 8.0, spot[1], spot[2] + fwd[1] * 8.0], sun, 40.0);
        let view = view_projection(p.eye, p.to, p.fov, w as f32 / h as f32);
        let m = self.mesh.as_ref().ok_or("no mesh")?;
        // the leaving place, laid onto the coming one's grid and seen through the same camera and sun
        let old = p.swap.as_ref().and_then(|s| Some((self.old.as_ref().filter(|o| o.key == s.from.id)?, s, grid_fit(&s.from, mesh))));
        let swap_time = p.swap.as_ref().map_or(0.0, |s| s.time);
        let side = if old.is_some() { 1.0f32 } else { 0.0 };
        // sky and light turn into the new place's while the blocks change
        let look = match &old {
            Some((_, s, ..)) => Look::at(&s.from).mix(&look, (s.time / 1.1).clamp(0.0, 1.0)),
            None => look,
        };
        let f = &self.f;
        // SAFETY: GL calls on the current context; every pointer is to live data of the stated size
        unsafe {
            for cap in [SCISSOR_TEST, STENCIL_TEST, CULL_FACE, DITHER, BLEND] {
                (f.glDisable)(cap);
            }
            (f.glDisable)(POLYGON_OFFSET_FILL);
            (f.glColorMask)(1, 1, 1, 1);
            (f.glDepthMask)(1);
            (f.glEnable)(DEPTH_TEST);
            (f.glDepthFunc)(LEQUAL);
            if !p.actors.is_empty() {
                (f.glBindBuffer)(ARRAY_BUFFER, self.actors.vbo);
                (f.glBufferData)(ARRAY_BUFFER, std::mem::size_of_val(p.actors) as isize, p.actors.as_ptr() as *const c_void, STREAM_DRAW);
            }

            // ---- shadows ----
            (f.glViewport)(0, 0, SHADOW, SHADOW);
            let one = 1.0f32;
            (f.glEnable)(POLYGON_OFFSET_FILL);
            (f.glPolygonOffset)(1.5, 3.0);
            let d = &self.depth;
            (f.glUseProgram)(d.id);
            (f.glUniformMatrix4fv)(d.at["uViewProj"], 1, 0, shadow.as_ptr());
            (f.glUniform1f)(d.at["uTime"], p.time);
            (f.glUniform1f)(d.at["uBuild"], 1.0);
            (f.glUniform1i)(d.at["uMap"], 0);
            (f.glUniform1f)(d.at["uSwap"], swap_time);
            // the shadows of the standing place are kept, they do not hop along
            (f.glUniform1f)(d.at["uWave"], -1.0);
            (f.glUniform1f)(d.at["uSide"], side);
            (f.glUniform3f)(d.at["uSpot"], spot[0], spot[1], spot[2]);
            (f.glUniformMatrix4fv)(d.at["uModel"], 1, 0, IDENTITY.as_ptr());
            (f.glActiveTexture)(TEXTURE0);
            (f.glBindTexture)(TEXTURE_2D, m.atlas);
            let built = p.time >= mesh.built_after && old.is_none();
            if built && self.still_of != m.key {
                (f.glBindFramebuffer)(FRAMEBUFFER, self.still_fbo);
                (f.glClearBufferfv)(DEPTH, 0, &one);
                elements(f, &m.solid, self.index, m.solid_quads);
                self.still_of = m.key;
            }
            (f.glBindFramebuffer)(FRAMEBUFFER, self.shadow_fbo);
            if built {
                (f.glBindFramebuffer)(READ_FRAMEBUFFER, self.still_fbo);
                (f.glBlitFramebuffer)(0, 0, SHADOW, SHADOW, 0, 0, SHADOW, SHADOW, DEPTH_BUFFER_BIT, NEAREST as Enum);
            } else {
                (f.glClearBufferfv)(DEPTH, 0, &one);
                elements(f, &m.solid, self.index, m.solid_quads);
                elements(f, &m.inner, self.index, m.inner_quads);
            }
            if let Some((o, _, fit)) = &old {
                (f.glUniformMatrix4fv)(d.at["uModel"], 1, 0, fit.as_ptr());
                (f.glUniform1f)(d.at["uSide"], -1.0);
                (f.glBindTexture)(TEXTURE_2D, o.atlas);
                elements(f, &o.solid, self.index, o.solid_quads);
                elements(f, &o.inner, self.index, o.inner_quads);
                (f.glUniformMatrix4fv)(d.at["uModel"], 1, 0, IDENTITY.as_ptr());
            }
            (f.glUniform1f)(d.at["uSide"], 0.0);
            (f.glUniform1f)(d.at["uBuild"], 0.0);
            (f.glBindVertexArray)(self.actors.vao);
            for (draw, &t) in p.draws.iter().zip(&textures) {
                (f.glBindTexture)(TEXTURE_2D, t);
                (f.glDrawArrays)(TRIANGLES, draw.first as i32, draw.count as i32);
            }
            (f.glDisable)(POLYGON_OFFSET_FILL);

            // ---- the picture ----
            (f.glBindFramebuffer)(FRAMEBUFFER, fbo);
            (f.glViewport)(0, 0, w, h);
            if self.samples > 1 {
                (f.glEnable)(MULTISAMPLE);
            }
            (f.glDisable)(FRAMEBUFFER_SRGB);
            let clear = [0.0f32, 0.0, 0.0, 1.0];
            (f.glClearBufferfv)(COLOR, 0, clear.as_ptr());
            (f.glClearBufferfv)(DEPTH, 0, &one);

            (f.glDepthMask)(0);
            (f.glDisable)(DEPTH_TEST);
            let s = &self.sky;
            (f.glUseProgram)(s.id);
            let (r, u, fw) = basis(p.eye, p.to);
            let tan = (p.fov.to_radians() / 2.0).tan();
            let aspect = w as f32 / h as f32;
            (f.glUniform3f)(s.at["uRight"], r[0] * tan * aspect, r[1] * tan * aspect, r[2] * tan * aspect);
            (f.glUniform3f)(s.at["uUp"], u[0] * tan, u[1] * tan, u[2] * tan);
            (f.glUniform3f)(s.at["uForward"], fw[0], fw[1], fw[2]);
            (f.glUniform3f)(s.at["uTop"], look.sky_top[0], look.sky_top[1], look.sky_top[2]);
            (f.glUniform3f)(s.at["uLow"], look.sky_low[0], look.sky_low[1], look.sky_low[2]);
            (f.glUniform3f)(s.at["uBelow"], look.sky_below[0], look.sky_below[1], look.sky_below[2]);
            (f.glUniform1f)(s.at["uStars"], look.stars);
            (f.glUniform3f)(s.at["uShaft"], look.shaft[0], look.shaft[1], look.shaft[2]);
            (f.glUniform3f)(s.at["uShaftDir"], fwd[0] * 0.8, 0.6, fwd[1] * 0.8);
            (f.glUniform1f)(s.at["uTime"], p.time);
            (f.glBindVertexArray)(self.shapes.vao);
            (f.glDrawArrays)(TRIANGLES, 0, 3);
            (f.glEnable)(DEPTH_TEST);
            (f.glDepthMask)(1);

            let l = &self.lit;
            (f.glUseProgram)(l.id);
            (f.glUniformMatrix4fv)(l.at["uViewProj"], 1, 0, view.as_ptr());
            (f.glUniformMatrix4fv)(l.at["uShadow"], 1, 0, shadow.as_ptr());
            (f.glUniform1f)(l.at["uTime"], p.time);
            (f.glUniform1f)(l.at["uBuild"], 1.0);
            (f.glUniform1i)(l.at["uMap"], 0);
            (f.glUniform1i)(l.at["uDepth"], 1);
            (f.glUniform3f)(l.at["uSun"], sun[0], sun[1], sun[2]);
            (f.glUniform3f)(l.at["uSunColour"], look.sun_colour[0], look.sun_colour[1], look.sun_colour[2]);
            (f.glUniform3f)(l.at["uAmbient"], look.ambient[0], look.ambient[1], look.ambient[2]);
            (f.glUniform3f)(l.at["uGround"], look.ground[0], look.ground[1], look.ground[2]);
            (f.glUniform3f)(l.at["uGlow"], look.glow[0], look.glow[1], look.glow[2]);
            (f.glUniform3f)(l.at["uShaft"], look.shaft[0], look.shaft[1], look.shaft[2]);
            (f.glUniform3f)(l.at["uShaftDir"], fwd[0] * 0.8, 0.6, fwd[1] * 0.8);
            (f.glUniform2f)(l.at["uFogRange"], look.fog_range[0], look.fog_range[1]);
            (f.glUniform1f)(l.at["uFog3d"], look.fog_3d);
            (f.glUniform1f)(l.at["uCaustic"], look.caustics);
            (f.glUniform1f)(l.at["uShadows"], look.shadows);
            (f.glUniform3f)(l.at["uFog"], look.fog[0], look.fog[1], look.fog[2]);
            (f.glUniform3f)(l.at["uEye"], p.eye[0], p.eye[1], p.eye[2]);
            (f.glUniform1f)(l.at["uAlpha"], 1.0);
            (f.glUniform1f)(l.at["uFrames"], 0.0);
            (f.glUniform1f)(l.at["uScroll"], 0.0);
            (f.glUniform1f)(l.at["uGlass"], 0.0);
            (f.glUniform1f)(l.at["uSwap"], swap_time);
            (f.glUniform1f)(l.at["uWave"], p.wave);
            (f.glUniform1f)(l.at["uSide"], side);
            (f.glUniform3f)(l.at["uSpot"], spot[0], spot[1], spot[2]);
            (f.glUniformMatrix4fv)(l.at["uModel"], 1, 0, IDENTITY.as_ptr());
            (f.glActiveTexture)(TEXTURE0 + 1);
            (f.glBindTexture)(TEXTURE_2D, self.shadow_tex);
            (f.glActiveTexture)(TEXTURE0);
            (f.glBindTexture)(TEXTURE_2D, m.atlas);
            elements(f, &m.solid, self.index, m.solid_quads);
            if p.time < mesh.built_after || old.is_some() || p.wave >= 0.0 {
                elements(f, &m.inner, self.index, m.inner_quads);
            }
            // only the glass faces turned this way, as in the game (else a pile of glass shows every frame behind it);
            // the picture is drawn upside down, so those are the ones GL calls the back
            let glass_faces = |buffers: &Buffers, quads: usize| {
                (f.glEnable)(CULL_FACE);
                (f.glCullFace)(FRONT);
                elements(f, buffers, self.index, quads);
                (f.glCullFace)(BACK);
                (f.glDisable)(CULL_FACE);
            };
            let glass_solid = |m: &Uploaded| {
                if m.glass_quads > 0 {
                    (f.glUniform1f)(l.at["uGlass"], 2.0);
                    glass_faces(&m.glass, m.glass_quads);
                    (f.glUniform1f)(l.at["uGlass"], 0.0);
                }
            };
            glass_solid(m);
            // draws of the leaving place: moved onto the new grid, its own textures; then back to the new one
            let leaving = |o: &Uploaded, fit: &Mat| {
                (f.glUniformMatrix4fv)(l.at["uModel"], 1, 0, fit.as_ptr());
                (f.glUniform1f)(l.at["uSide"], -1.0);
                (f.glBindTexture)(TEXTURE_2D, o.atlas);
            };
            let coming = || {
                (f.glUniformMatrix4fv)(l.at["uModel"], 1, 0, IDENTITY.as_ptr());
                (f.glUniform1f)(l.at["uSide"], side);
                (f.glBindTexture)(TEXTURE_2D, m.atlas);
            };
            if let Some((o, _, fit)) = &old {
                leaving(o, fit);
                elements(f, &o.solid, self.index, o.solid_quads);
                elements(f, &o.inner, self.index, o.inner_quads);
                glass_solid(o);
                coming();
            }

            (f.glUniform1f)(l.at["uSide"], 0.0);
            (f.glUniform1f)(l.at["uBuild"], 0.0);
            (f.glBindVertexArray)(self.actors.vao);
            for (draw, &t) in p.draws.iter().zip(&textures) {
                (f.glBindTexture)(TEXTURE_2D, t);
                (f.glDrawArrays)(TRIANGLES, draw.first as i32, draw.count as i32);
            }

            (f.glEnable)(BLEND);
            (f.glBlendEquation)(0x8006);
            (f.glBlendFunc)(ONE, ONE_MINUS_SRC_ALPHA);
            (f.glDepthMask)(0);
            (f.glUniform1f)(l.at["uBuild"], 1.0);
            let through = |m: &Uploaded| {
                if m.water_quads > 0 {
                    (f.glUniform1f)(l.at["uAlpha"], 0.78);
                    (f.glUniform1f)(l.at["uFrames"], m.water_tex.1);
                    (f.glUniform1f)(l.at["uScroll"], p.time * 0.03 % 1.0);
                    (f.glBindTexture)(TEXTURE_2D, m.water_tex.0);
                    elements(f, &m.water, self.index, m.water_quads);
                    (f.glUniform1f)(l.at["uAlpha"], 1.0);
                    (f.glUniform1f)(l.at["uFrames"], 0.0);
                }
                if m.glass_quads > 0 {
                    (f.glUniform1f)(l.at["uGlass"], 1.0);
                    (f.glBindTexture)(TEXTURE_2D, m.atlas);
                    glass_faces(&m.glass, m.glass_quads);
                    (f.glUniform1f)(l.at["uGlass"], 0.0);
                }
            };
            if let Some((o, _, fit)) = &old {
                leaving(o, fit);
                through(o);
                coming();
            } else {
                (f.glUniform1f)(l.at["uSide"], 0.0);
            }
            through(m);
            if mesh.dimension == Dimension::Overworld && !mesh.look.is_some_and(|l| l.flags & (Atmosphere::NO_CLOUDS | Atmosphere::SUBMERGED) != 0) {
                let c = &self.cloud;
                (f.glUseProgram)(c.id);
                (f.glUniformMatrix4fv)(c.at["uViewProj"], 1, 0, view.as_ptr());
                (f.glUniform3f)(c.at["uCentre"], spot[0], spot[1] + 62.0, spot[2]);
                (f.glUniform3f)(c.at["uColour"], look.cloud[0], look.cloud[1], look.cloud[2]);
                (f.glUniform1f)(c.at["uScroll"], p.time * 0.0009 % 1.0);
                (f.glUniform1i)(c.at["uMap"], 0);
                (f.glBindTexture)(TEXTURE_2D, m.clouds);
                (f.glBindVertexArray)(self.shapes.vao);
                (f.glDrawArrays)(TRIANGLES, 3, 6);
            }

            (f.glDepthMask)(1);
            (f.glBindVertexArray)(0);
            (f.glBindBuffer)(ARRAY_BUFFER, 0);
            (f.glUseProgram)(0);
            (f.glDisable)(DEPTH_TEST);
            (f.glDisable)(BLEND);
            (f.glBindFramebuffer)(DRAW_FRAMEBUFFER, self.resolve_fbo);
            (f.glFramebufferTexture2D)(DRAW_FRAMEBUFFER, COLOR_ATTACHMENT0, TEXTURE_2D, texture, 0);
            (f.glBindFramebuffer)(READ_FRAMEBUFFER, fbo);
            (f.glBlitFramebuffer)(0, 0, w, h, 0, 0, w, h, COLOR_BUFFER_BIT, NEAREST as Enum);
            (f.glFramebufferTexture2D)(DRAW_FRAMEBUFFER, COLOR_ATTACHMENT0, TEXTURE_2D, 0, 0);
            (f.glBindFramebuffer)(FRAMEBUFFER, 0);
            let err = (f.glGetError)();
            if err != 0 {
                return Err(format!("GL error {err:#x}"));
            }
        }
        Ok(())
    }
}

/// A depth texture for the sun's view and the framebuffer that draws into it (texture unit 1 keeps the binding).
fn shadow_map(f: &Fns) -> Result<(u32, u32), String> {
    let (mut fbo, mut tex) = (0, 0);
    // SAFETY: plain GL calls on the current context; no pixels are read from the null pointer
    unsafe {
        (f.glGenFramebuffers)(1, &mut fbo);
        (f.glGenTextures)(1, &mut tex);
        (f.glActiveTexture)(TEXTURE0 + 1);
        (f.glBindTexture)(TEXTURE_2D, tex);
        (f.glBindBuffer)(PIXEL_UNPACK_BUFFER, 0);
        (f.glTexImage2D)(TEXTURE_2D, 0, DEPTH_COMPONENT24 as i32, SHADOW, SHADOW, 0, DEPTH_COMPONENT, UNSIGNED_INT, std::ptr::null());
        for (k, v) in [(TEXTURE_MIN_FILTER, LINEAR), (TEXTURE_MAG_FILTER, LINEAR), (TEXTURE_WRAP_S, CLAMP_TO_EDGE), (TEXTURE_WRAP_T, CLAMP_TO_EDGE), (TEXTURE_COMPARE_MODE, COMPARE_REF_TO_TEXTURE), (TEXTURE_COMPARE_FUNC, LEQUAL as i32)] {
            (f.glTexParameteri)(TEXTURE_2D, k, v);
        }
        (f.glActiveTexture)(TEXTURE0);
        (f.glBindFramebuffer)(FRAMEBUFFER, fbo);
        (f.glFramebufferTexture2D)(FRAMEBUFFER, DEPTH_ATTACHMENT, TEXTURE_2D, tex, 0);
        let none: Enum = 0;
        (f.glDrawBuffers)(1, &none);
        (f.glReadBuffer)(0);
        let status = (f.glCheckFramebufferStatus)(FRAMEBUFFER);
        (f.glBindFramebuffer)(FRAMEBUFFER, 0);
        if status != FRAMEBUFFER_COMPLETE {
            return Err(format!("shadow framebuffer incomplete ({status:#x})"));
        }
    }
    Ok((fbo, tex))
}

fn buffers(f: &Fns) -> Buffers {
    let (mut vao, mut vbo) = (0, 0);
    // SAFETY: plain GL calls on the current context
    unsafe {
        (f.glGenVertexArrays)(1, &mut vao);
        (f.glGenBuffers)(1, &mut vbo);
    }
    Buffers { vao, vbo }
}

/// The [`Vertex`] layout.
fn layout(f: &Fns, b: &Buffers) {
    let stride = std::mem::size_of::<Vertex>() as i32;
    // SAFETY: offsets inside one vertex
    unsafe {
        (f.glBindVertexArray)(b.vao);
        (f.glBindBuffer)(ARRAY_BUFFER, b.vbo);
        for (i, (size, kind, normalised, offset)) in [(3, FLOAT, 0, 0usize), (2, FLOAT, 0, 12), (4, UNSIGNED_BYTE, 1, 20), (4, BYTE, 1, 24), (4, SHORT, 0, 28)].into_iter().enumerate() {
            (f.glVertexAttribPointer)(i as u32, size, kind, normalised, stride, offset as *const c_void);
            (f.glEnableVertexAttribArray)(i as u32);
        }
        (f.glBindVertexArray)(0);
    }
}

fn elements(f: &Fns, b: &Buffers, index: u32, quads: usize) {
    // SAFETY: the index buffer covers `quads`
    unsafe {
        (f.glBindVertexArray)(b.vao);
        (f.glBindBuffer)(ELEMENT_ARRAY_BUFFER, index);
        (f.glDrawElements)(TRIANGLES, (quads * 6) as i32, UNSIGNED_INT, std::ptr::null());
    }
}
