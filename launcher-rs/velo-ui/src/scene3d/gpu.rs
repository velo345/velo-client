//! The GPU path of [`Job::raster`]: the same prepared triangles (screen position, 1/z, tangent-space eye and light
//! vectors, texture coordinates) drawn with raw OpenGL on the window's context into a 4x multisampled framebuffer, shaded
//! by `shade_pixel` written as GLSL, and resolved into a texture Skia draws like any canvas picture. The CPU rasteriser
//! stays for software windows, headless runs and as the fallback (no GL 3.0 / ES 3.0, a shader that does not build, an
//! incomplete framebuffer, `VELO_3D_CPU=1`). Runs on the UI thread, between frames (`render_pending` from `draw_gl`).

use std::cell::{Cell, RefCell};
use std::collections::HashMap;
use std::ffi::{c_char, c_void, CStr, CString};
use std::sync::{Arc, Weak};
use std::time::{Duration, Instant};

use skia_safe::gpu::{self, DirectContext};

use super::texture::Texture;
use super::Job;
use crate::node::NodeId;
use crate::ui::Ui;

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
const DEPTH_COMPONENT24: Enum = 0x81A6;
const UNSIGNED_BYTE: Enum = 0x1401;
const FLOAT: Enum = 0x1406;
const ARRAY_BUFFER: Enum = 0x8892;
const PIXEL_UNPACK_BUFFER: Enum = 0x88EC;
const STREAM_DRAW: Enum = 0x88E0;
const TRIANGLES: Enum = 0x0004;
const VERTEX_SHADER: Enum = 0x8B31;
const FRAGMENT_SHADER: Enum = 0x8B30;
const COMPILE_STATUS: Enum = 0x8B81;
const LINK_STATUS: Enum = 0x8B82;
const DEPTH_TEST: Enum = 0x0B71;
const BLEND: Enum = 0x0BE2;
const CULL_FACE: Enum = 0x0B44;
const SCISSOR_TEST: Enum = 0x0C11;
const STENCIL_TEST: Enum = 0x0B90;
const DITHER: Enum = 0x0BD0;
const FRAMEBUFFER_SRGB: Enum = 0x8DB9;
const SAMPLE_ALPHA_TO_COVERAGE: Enum = 0x809E;
const POLYGON_OFFSET_FILL: Enum = 0x8037;
const MULTISAMPLE: Enum = 0x809D;
const LEQUAL: Enum = 0x0203;
const ONE: Enum = 1;
const ONE_MINUS_SRC_ALPHA: Enum = 0x0303;
const FUNC_ADD: Enum = 0x8006;
const COLOR: Enum = 0x1800;
const DEPTH: Enum = 0x1801;
const COLOR_BUFFER_BIT: u32 = 0x4000;
const NEAREST: i32 = 0x2600;
const LINEAR: i32 = 0x2601;
const LINEAR_MIPMAP_LINEAR: i32 = 0x2703;
const REPEAT: i32 = 0x2901;
const TEXTURE_MAG_FILTER: Enum = 0x2800;
const TEXTURE_MIN_FILTER: Enum = 0x2801;
const TEXTURE_WRAP_S: Enum = 0x2802;
const TEXTURE_WRAP_T: Enum = 0x2803;
const TEXTURE_BASE_LEVEL: Enum = 0x813C;
const TEXTURE_MAX_LEVEL: Enum = 0x813D;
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
    glUniform2f: fn(i32, f32, f32);
    glUniform3f: fn(i32, f32, f32, f32);
    glUniform4f: fn(i32, f32, f32, f32, f32);
    glUniform3fv: fn(i32, i32, *const f32);
    glUniform1fv: fn(i32, i32, *const f32);
    glGenVertexArrays: fn(i32, *mut u32);
    glBindVertexArray: fn(u32);
    glDeleteVertexArrays: fn(i32, *const u32);
    glGenBuffers: fn(i32, *mut u32);
    glBindBuffer: fn(Enum, u32);
    glBufferData: fn(Enum, isize, *const c_void, Enum);
    glDeleteBuffers: fn(i32, *const u32);
    glVertexAttribPointer: fn(u32, i32, Enum, u8, i32, *const c_void);
    glEnableVertexAttribArray: fn(u32);
    glVertexAttribDivisor: fn(u32, u32);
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
    glGenTextures: fn(i32, *mut u32);
    glBindTexture: fn(Enum, u32);
    glTexImage2D: fn(Enum, i32, i32, i32, i32, i32, Enum, Enum, *const c_void);
    glTexParameteri: fn(Enum, Enum, i32);
    glActiveTexture: fn(Enum);
    glDeleteTextures: fn(i32, *const u32);
    glPixelStorei: fn(Enum, i32);
    glViewport: fn(i32, i32, i32, i32);
    glEnable: fn(Enum);
    glDisable: fn(Enum);
    glDepthFunc: fn(Enum);
    glDepthMask: fn(u8);
    glColorMask: fn(u8, u8, u8, u8);
    glBlendFunc: fn(Enum, Enum);
    glBlendEquation: fn(Enum);
    glClearBufferfv: fn(Enum, i32, *const f32);
    glDrawArrays: fn(Enum, i32, i32);
    glBlitFramebuffer: fn(i32, i32, i32, i32, i32, i32, i32, i32, u32, Enum);
    glGetError: fn() -> Enum;
}

/// Floats per vertex: screen x, y, view z | u, v | eye | 3 light vectors.
const STRIDE: usize = 17;

const VERT: &str = r#"
in vec3 a_pos;
in vec2 a_uv;
in vec3 a_eye;
in vec3 a_l0;
in vec3 a_l1;
in vec3 a_l2;
uniform vec2 u_size;
uniform float u_near;
uniform float u_zs;
out vec2 v_uv;
out vec3 v_eye;
out vec3 v_l0;
out vec3 v_l1;
out vec3 v_l2;
void main() {
    float z = a_pos.z;
    // w = view z: the varyings are interpolated by 1/z like the CPU's weights(); window depth = (1 - near / z) * zs
    vec2 ndc = a_pos.xy / u_size * 2.0 - 1.0;
    gl_Position = vec4(ndc * z, 2.0 * u_zs * (z - u_near) - z, z);
    v_uv = a_uv;
    v_eye = a_eye;
    v_l0 = a_l0;
    v_l1 = a_l1;
    v_l2 = a_l2;
}
"#;

/// `raster::shade_pixel`, line for line.
const FRAG: &str = r#"
in vec2 v_uv;
in vec3 v_eye;
in vec3 v_l0;
in vec3 v_l1;
in vec3 v_l2;
uniform vec4 u_diffuse;
uniform int u_has_map;
uniform int u_has_spec;
uniform int u_has_illum;
uniform sampler2D u_map;
uniform sampler2D u_illum;
uniform vec3 u_spec;
uniform float u_power;
uniform float u_opacity;
uniform vec3 u_ambient;
uniform int u_lights;
uniform vec3 u_lcolor[3];
uniform vec3 u_lattn[3];
uniform float u_lrange[3];
out vec4 frag;
void main() {
    // both lookups before any branch: the level comes from the neighbours' coordinates
    vec4 texel = texture(u_map, v_uv);
    vec4 glow = texture(u_illum, v_uv);
    vec4 diffuse = u_diffuse;
    if (u_has_map != 0) diffuse *= texel;
    if (diffuse.a == 0.0) discard;
    vec3 e = normalize(v_eye);
    vec3 refl = vec3(e.xy, -e.z);
    vec3 d = vec3(0.0);
    vec3 s = vec3(0.0);
    for (int i = 0; i < 3; i++) {
        if (i >= u_lights) break;
        vec3 lv = i == 0 ? v_l0 : (i == 1 ? v_l1 : v_l2);
        float dist = length(lv);
        if (dist > u_lrange[i]) continue;
        vec3 l = lv / dist;
        vec3 at = u_lattn[i];
        float inv = at.x + at.y * dist + at.z * dist * dist;
        float nl = clamp(l.z, 0.0, 1.0);
        float rl = u_has_spec != 0 ? pow(clamp(-dot(refl, l), 0.0, 1.0), u_power) : 0.0;
        vec3 c = u_lcolor[i] / inv;
        d += nl * c;
        s += rl * c;
    }
    vec3 rgb = (u_ambient + d) * diffuse.rgb + s * u_spec;
    if (u_has_illum != 0) rgb += glow.rgb;
    frag = vec4(clamp(rgb, 0.0, 1.0) * u_opacity, diffuse.a * u_opacity);
}
"#;

struct Uniforms {
    size: i32,
    near: i32,
    zs: i32,
    diffuse: i32,
    has_map: i32,
    has_spec: i32,
    has_illum: i32,
    map: i32,
    illum: i32,
    spec: i32,
    power: i32,
    opacity: i32,
    ambient: i32,
    lights: i32,
    lcolor: i32,
    lattn: i32,
    lrange: i32,
}

/// A multisampled colour + depth target, grown to the largest frame asked for.
struct Target {
    fbo: u32,
    color: u32,
    depth: u32,
    size: (i32, i32),
}

struct Renderer {
    f: Fns,
    program: u32,
    u: Uniforms,
    vao: u32,
    vbo: u32,
    resolve_fbo: u32,
    /// 1x1 white, bound where a material has no map
    blank: u32,
    max_samples: i32,
    targets: HashMap<i32, Target>,
    textures: HashMap<usize, (Weak<Texture>, u32)>,
    vertices: Vec<f32>,
}

enum State {
    /// no GL context was handed over (software window, headless)
    Off,
    /// loaded, the program is built at the first frame
    Loaded(Box<Fns>),
    Ready(Box<Renderer>),
    Failed,
}

thread_local! {
    static STATE: RefCell<State> = const { RefCell::new(State::Off) };
    static PENDING: RefCell<Vec<(NodeId, Job)>> = const { RefCell::new(Vec::new()) };
    /// the resolve surface of each viewer (its texture is drawn into in place)
    static SURFACES: RefCell<HashMap<NodeId, (skia_safe::Surface, Instant)>> = RefCell::new(HashMap::new());
    static LAST_JOB: Cell<Option<Instant>> = const { Cell::new(None) };
    /// the window's Skia context, for reading a frame back into a CPU picture (snapshots of a window)
    static CONTEXT: RefCell<Option<DirectContext>> = const { RefCell::new(None) };
}

/// A 3D frame (a GPU texture) as a CPU picture, for drawing it into a CPU surface (window snapshots, `save_png`).
pub(crate) fn to_raster(image: &skia_safe::Image) -> Option<skia_safe::Image> {
    CONTEXT.with(|c| c.borrow_mut().as_mut().and_then(|ctx| image.make_raster_image(ctx, skia_safe::image::CachingHint::Disallow)))
}

/// Drops everything that holds on to the GL context (before the context itself goes, at the end of the window loop).
pub fn shutdown() {
    PENDING.with(|p| p.borrow_mut().clear());
    SURFACES.with(|s| s.borrow_mut().clear());
    CONTEXT.with(|c| *c.borrow_mut() = None);
    STATE.with(|s| *s.borrow_mut() = State::Off);
}

fn forced_cpu() -> bool {
    static CPU: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *CPU.get_or_init(|| std::env::var_os("VELO_3D_CPU").is_some_and(|v| v != "0"))
}

/// Hands the window's GL entry points over (`get` = the display's `get_proc_address`). Call with the context current.
pub fn init(get: &mut dyn FnMut(&str) -> *const c_void) {
    if forced_cpu() {
        return;
    }
    let state = match Fns::load(get) {
        Ok(f) => State::Loaded(Box::new(f)),
        Err(e) => {
            eprintln!("[ui] 3D on the CPU: {e}");
            State::Failed
        }
    };
    STATE.with(|s| *s.borrow_mut() = state);
}

/// True while 3D frames go to the GPU (a window with a usable GL context).
pub fn ready() -> bool {
    STATE.with(|s| matches!(*s.borrow(), State::Loaded(_) | State::Ready(_)))
}

/// Queues a viewer's frame for the next window frame (the newest job of a canvas wins).
pub(crate) fn queue(ui: &mut Ui, canvas: NodeId, job: Job) {
    PENDING.with(|p| {
        let mut p = p.borrow_mut();
        p.retain(|(n, _)| *n != canvas);
        p.push((canvas, job));
    });
    ui.request_paint(canvas);
}

/// Draws every queued viewer frame (the window's GL context current, before the window is painted) and resets Skia's view
/// of the GL state afterwards. Frames that cannot go to the GPU are drawn on the CPU here.
pub fn render_pending(ui: &mut Ui, ctx: &mut DirectContext) {
    let jobs = PENDING.with(|p| std::mem::take(&mut *p.borrow_mut()));
    let now = Instant::now();
    CONTEXT.with(|c| {
        if c.borrow().is_none() {
            *c.borrow_mut() = Some(ctx.clone());
        }
    });
    if jobs.is_empty() {
        // nothing drawn for a while: the multisampled buffers and surfaces go back
        if LAST_JOB.get().is_some_and(|t| now.duration_since(t) > Duration::from_secs(3)) {
            LAST_JOB.set(None);
            release(ctx);
        }
        return;
    }
    LAST_JOB.set(Some(now));
    let mut touched = false;
    for (canvas, job) in jobs {
        if !ui.exists(canvas) {
            continue;
        }
        let began = Instant::now();
        let mut surface = SURFACES.with(|s| s.borrow_mut().remove(&canvas).map(|e| e.0));
        touched = true;
        match render(ctx, &job, &mut surface) {
            Ok(image) => {
                if crate::perf::enabled() {
                    crate::perf::mark(format!("gpu3d {} {}x{}", began.elapsed().as_micros(), job.w, job.h));
                }
                ui.set_canvas_image(canvas, Some(crate::image::Image::from_skia(image)));
            }
            Err(e) => {
                eprintln!("[ui] 3D on the CPU from now on: {e}");
                STATE.with(|s| *s.borrow_mut() = State::Failed);
                ui.set_canvas_image(canvas, job.raster().to_image());
            }
        }
        if let Some(surface) = surface {
            SURFACES.with(|s| s.borrow_mut().insert(canvas, (surface, now)));
        }
    }
    SURFACES.with(|s| s.borrow_mut().retain(|n, e| ui.exists(*n) && now.duration_since(e.1) < Duration::from_secs(3)));
    if touched {
        ctx.reset(None);
    }
}

/// Frees the GPU 3D resources (memory trim; also after 3 s without a frame). The context must be current.
pub fn release(ctx: &mut DirectContext) {
    SURFACES.with(|s| s.borrow_mut().clear());
    STATE.with(|s| {
        if let State::Ready(r) = &mut *s.borrow_mut() {
            r.free_buffers();
        }
    });
    ctx.reset(None);
}

/// One frame into `surface` (made or remade at the job's size): Skia's texture, drawn by GL. The context must be current
/// and Skia's GL state is changed; call `ctx.reset(None)` before Skia draws again.
pub fn render(ctx: &mut DirectContext, job: &Job, surface: &mut Option<skia_safe::Surface>) -> Result<skia_safe::Image, String> {
    let size = (job.w as i32, job.h as i32);
    if !surface.as_ref().is_some_and(|s| (s.width(), s.height()) == size) {
        let info = skia_safe::ImageInfo::new(size, skia_safe::ColorType::RGBA8888, skia_safe::AlphaType::Premul, None);
        *surface = gpu::surfaces::render_target(ctx, gpu::Budgeted::Yes, &info, 0, gpu::SurfaceOrigin::TopLeft, None, false, false);
    }
    let target = surface.as_mut().ok_or("no texture for the 3D frame")?;
    let texture = gpu::surfaces::get_backend_texture(target, skia_safe::surface::BackendHandleAccess::FlushRead).ok_or("no backend texture")?;
    let info = gpu::backend_textures::get_gl_texture_info(&texture).ok_or("not a GL texture")?;
    if info.target != TEXTURE_2D {
        return Err(format!("texture target {:#x}", info.target));
    }
    STATE.with(|s| {
        let mut s = s.borrow_mut();
        if let State::Loaded(_) = &*s {
            let State::Loaded(f) = std::mem::replace(&mut *s, State::Failed) else { unreachable!() };
            *s = State::Ready(Box::new(Renderer::new(*f)?));
        }
        match &mut *s {
            State::Ready(r) => r.draw(job, info.id),
            _ => Err("the GPU path is off".into()),
        }
    })?;
    Ok(target.image_snapshot())
}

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
            let major = version.trim_start_matches(|c: char| !c.is_ascii_digit()).chars().next().and_then(|c| c.to_digit(10)).unwrap_or(0);
            if major < 3 {
                return Err(format!("GL {version}: 3.0 needed"));
            }
            let header = if es { "#version 300 es\nprecision highp float;\nprecision highp int;\n" } else { "#version 330 core\n" };
            let compile = |kind: Enum, src: &str| -> Result<u32, String> {
                let sh = (f.glCreateShader)(kind);
                let text = CString::new(format!("{header}{src}")).map_err(|e| e.to_string())?;
                let ptr = text.as_ptr();
                (f.glShaderSource)(sh, 1, &ptr, std::ptr::null());
                (f.glCompileShader)(sh);
                let mut ok = 0;
                (f.glGetShaderiv)(sh, COMPILE_STATUS, &mut ok);
                if ok == 0 {
                    let mut log = vec![0 as c_char; 2048];
                    let mut n = 0;
                    (f.glGetShaderInfoLog)(sh, 2048, &mut n, log.as_mut_ptr());
                    (f.glDeleteShader)(sh);
                    return Err(format!("shader: {}", CStr::from_ptr(log.as_ptr()).to_string_lossy()));
                }
                Ok(sh)
            };
            let vs = compile(VERTEX_SHADER, VERT)?;
            let fs = compile(FRAGMENT_SHADER, FRAG)?;
            let program = (f.glCreateProgram)();
            (f.glAttachShader)(program, vs);
            (f.glAttachShader)(program, fs);
            for (i, name) in [c"a_pos", c"a_uv", c"a_eye", c"a_l0", c"a_l1", c"a_l2"].iter().enumerate() {
                (f.glBindAttribLocation)(program, i as u32, name.as_ptr());
            }
            (f.glLinkProgram)(program);
            (f.glDeleteShader)(vs);
            (f.glDeleteShader)(fs);
            let mut ok = 0;
            (f.glGetProgramiv)(program, LINK_STATUS, &mut ok);
            if ok == 0 {
                let mut log = vec![0 as c_char; 2048];
                let mut n = 0;
                (f.glGetProgramInfoLog)(program, 2048, &mut n, log.as_mut_ptr());
                return Err(format!("link: {}", CStr::from_ptr(log.as_ptr()).to_string_lossy()));
            }
            let loc = |name: &CStr| (f.glGetUniformLocation)(program, name.as_ptr());
            let u = Uniforms {
                size: loc(c"u_size"),
                near: loc(c"u_near"),
                zs: loc(c"u_zs"),
                diffuse: loc(c"u_diffuse"),
                has_map: loc(c"u_has_map"),
                has_spec: loc(c"u_has_spec"),
                has_illum: loc(c"u_has_illum"),
                map: loc(c"u_map"),
                illum: loc(c"u_illum"),
                spec: loc(c"u_spec"),
                power: loc(c"u_power"),
                opacity: loc(c"u_opacity"),
                ambient: loc(c"u_ambient"),
                lights: loc(c"u_lights"),
                lcolor: loc(c"u_lcolor[0]"),
                lattn: loc(c"u_lattn[0]"),
                lrange: loc(c"u_lrange[0]"),
            };
            let mut vao = 0;
            (f.glGenVertexArrays)(1, &mut vao);
            let mut vbo = 0;
            (f.glGenBuffers)(1, &mut vbo);
            let mut resolve_fbo = 0;
            (f.glGenFramebuffers)(1, &mut resolve_fbo);
            (f.glBindVertexArray)(vao);
            (f.glBindBuffer)(ARRAY_BUFFER, vbo);
            let stride = (STRIDE * 4) as i32;
            for (i, (n, at)) in [(3, 0), (2, 3), (3, 5), (3, 8), (3, 11), (3, 14)].into_iter().enumerate() {
                (f.glEnableVertexAttribArray)(i as u32);
                (f.glVertexAttribDivisor)(i as u32, 0);
                (f.glVertexAttribPointer)(i as u32, n, FLOAT, 0, stride, (at * 4) as *const c_void);
            }
            (f.glBindVertexArray)(0);
            let mut max_samples = 0;
            (f.glGetIntegerv)(MAX_SAMPLES, &mut max_samples);
            let mut r = Renderer { f, program, u, vao, vbo, resolve_fbo, blank: 0, max_samples, targets: HashMap::new(), textures: HashMap::new(), vertices: Vec::new() };
            r.blank = r.upload_levels(&[(1, 1, &[[255u8; 4]][..])]);
            Ok(r)
        }
    }

    fn free_buffers(&mut self) {
        let f = &self.f;
        for (_, t) in self.targets.drain() {
            // SAFETY: names made by this renderer on this context
            unsafe {
                (f.glDeleteFramebuffers)(1, &t.fbo);
                (f.glDeleteRenderbuffers)(1, &t.color);
                (f.glDeleteRenderbuffers)(1, &t.depth);
            }
        }
        for (_, (_, tex)) in self.textures.drain() {
            // SAFETY: as above
            unsafe { (f.glDeleteTextures)(1, &tex) };
        }
        self.vertices = Vec::new();
        // SAFETY: as above; an empty store keeps the name
        unsafe {
            (f.glBindBuffer)(ARRAY_BUFFER, self.vbo);
            (f.glBufferData)(ARRAY_BUFFER, 0, std::ptr::null(), STREAM_DRAW);
            (f.glBindBuffer)(ARRAY_BUFFER, 0);
        }
    }

    /// A mipmapped, repeating, trilinear texture of the given levels (premultiplied RGBA8, the CPU path's own mip chain).
    fn upload_levels(&self, levels: &[(usize, usize, &[[u8; 4]])]) -> u32 {
        let f = &self.f;
        let mut tex = 0;
        unpack_defaults(f);
        // SAFETY: the level slices hold w * h texels each
        unsafe {
            (f.glGenTextures)(1, &mut tex);
            (f.glBindTexture)(TEXTURE_2D, tex);
            for (i, (w, h, px)) in levels.iter().enumerate() {
                (f.glTexImage2D)(TEXTURE_2D, i as i32, RGBA8 as i32, *w as i32, *h as i32, 0, RGBA, UNSIGNED_BYTE, px.as_ptr() as *const c_void);
            }
            (f.glTexParameteri)(TEXTURE_2D, TEXTURE_BASE_LEVEL, 0);
            (f.glTexParameteri)(TEXTURE_2D, TEXTURE_MAX_LEVEL, levels.len() as i32 - 1);
            (f.glTexParameteri)(TEXTURE_2D, TEXTURE_MIN_FILTER, if levels.len() > 1 { LINEAR_MIPMAP_LINEAR } else { LINEAR });
            (f.glTexParameteri)(TEXTURE_2D, TEXTURE_MAG_FILTER, LINEAR);
            (f.glTexParameteri)(TEXTURE_2D, TEXTURE_WRAP_S, REPEAT);
            (f.glTexParameteri)(TEXTURE_2D, TEXTURE_WRAP_T, REPEAT);
        }
        tex
    }

    fn texture(&mut self, t: &Arc<Texture>) -> u32 {
        let key = Arc::as_ptr(t) as usize;
        if let Some((weak, tex)) = self.textures.get(&key) {
            if weak.upgrade().is_some_and(|alive| Arc::ptr_eq(&alive, t)) {
                return *tex;
            }
        }
        let levels: Vec<(usize, usize, &[[u8; 4]])> = t.levels.iter().map(|l| (l.w, l.h, &l.px[..])).collect();
        let tex = self.upload_levels(&levels);
        if let Some((_, old)) = self.textures.insert(key, (Arc::downgrade(t), tex)) {
            // SAFETY: a name of this renderer whose picture is gone
            unsafe { (self.f.glDeleteTextures)(1, &old) };
        }
        tex
    }

    fn target(&mut self, samples: i32, w: i32, h: i32) -> Result<u32, String> {
        let f = &self.f;
        if let Some(t) = self.targets.get(&samples) {
            if t.size.0 >= w && t.size.1 >= h {
                return Ok(t.fbo);
            }
        }
        let grown = self.targets.remove(&samples).map(|t| {
            // SAFETY: names of this renderer
            unsafe {
                (f.glDeleteFramebuffers)(1, &t.fbo);
                (f.glDeleteRenderbuffers)(1, &t.color);
                (f.glDeleteRenderbuffers)(1, &t.depth);
            }
            t.size
        });
        let (w, h) = grown.map_or((w, h), |g| (g.0.max(w), g.1.max(h)));
        let mut t = Target { fbo: 0, color: 0, depth: 0, size: (w, h) };
        // SAFETY: plain GL calls on the current context
        unsafe {
            (f.glGenFramebuffers)(1, &mut t.fbo);
            (f.glGenRenderbuffers)(1, &mut t.color);
            (f.glGenRenderbuffers)(1, &mut t.depth);
            (f.glBindFramebuffer)(FRAMEBUFFER, t.fbo);
            for (rb, format, attachment) in [(t.color, RGBA8, COLOR_ATTACHMENT0), (t.depth, DEPTH_COMPONENT24, DEPTH_ATTACHMENT)] {
                (f.glBindRenderbuffer)(RENDERBUFFER, rb);
                if samples > 1 {
                    (f.glRenderbufferStorageMultisample)(RENDERBUFFER, samples, format, w, h);
                } else {
                    (f.glRenderbufferStorage)(RENDERBUFFER, format, w, h);
                }
                (f.glFramebufferRenderbuffer)(FRAMEBUFFER, attachment, RENDERBUFFER, rb);
            }
            (f.glBindRenderbuffer)(RENDERBUFFER, 0);
            let status = (f.glCheckFramebufferStatus)(FRAMEBUFFER);
            if status != FRAMEBUFFER_COMPLETE {
                (f.glDeleteFramebuffers)(1, &t.fbo);
                (f.glDeleteRenderbuffers)(1, &t.color);
                (f.glDeleteRenderbuffers)(1, &t.depth);
                return Err(format!("3D framebuffer incomplete ({status:#x})"));
            }
        }
        let fbo = t.fbo;
        self.targets.insert(samples, t);
        Ok(fbo)
    }

    fn draw(&mut self, job: &Job, texture: u32) -> Result<(), String> {
        let (w, h) = (job.w as i32, job.h as i32);
        let samples = if job.samples > 1 { 4.min(self.max_samples).max(1) } else { 1 };
        let fbo = self.target(samples, w, h)?;
        // the vertices, in the job's order (draw order decides blending, as on the CPU)
        let mut vertices = std::mem::take(&mut self.vertices);
        vertices.clear();
        vertices.reserve(job.tris.len() * 3 * STRIDE);
        for tri in &job.tris {
            for c in &tri.v {
                let l = &c.light;
                vertices.extend_from_slice(&[
                    c.sx as f32,
                    c.sy as f32,
                    (1.0 / c.iz) as f32,
                    c.uv[0] as f32,
                    c.uv[1] as f32,
                    c.eye[0] as f32,
                    c.eye[1] as f32,
                    c.eye[2] as f32,
                    l[0][0] as f32,
                    l[0][1] as f32,
                    l[0][2] as f32,
                    l[1][0] as f32,
                    l[1][1] as f32,
                    l[1][2] as f32,
                    l[2][0] as f32,
                    l[2][1] as f32,
                    l[2][2] as f32,
                ]);
            }
        }
        // the textures first (they bind)
        let mut maps: Vec<(u32, u32)> = Vec::with_capacity(job.materials.len());
        for m in &job.materials {
            let a = m.diffuse_map.as_ref().map_or(self.blank, |t| self.texture(t));
            let b = m.self_illum_map.as_ref().map_or(self.blank, |t| self.texture(t));
            maps.push((a, b));
        }
        let f = &self.f;
        let u = &self.u;
        let lighting = &job.lighting;
        let fill = job.fill.map(|v| v as f32 / 255.0);
        // SAFETY: GL calls on the current context; every pointer is to live data of the stated size
        unsafe {
            (f.glBindFramebuffer)(FRAMEBUFFER, fbo);
            (f.glViewport)(0, 0, w, h);
            for cap in [SCISSOR_TEST, STENCIL_TEST, CULL_FACE, DITHER, SAMPLE_ALPHA_TO_COVERAGE, POLYGON_OFFSET_FILL] {
                (f.glDisable)(cap);
            }
            if !self.es() {
                (f.glDisable)(FRAMEBUFFER_SRGB);
                (f.glEnable)(MULTISAMPLE);
            }
            (f.glGetError)();
            (f.glColorMask)(1, 1, 1, 1);
            (f.glDepthMask)(1);
            (f.glClearBufferfv)(COLOR, 0, fill.as_ptr());
            let one = 1.0f32;
            (f.glClearBufferfv)(DEPTH, 0, &one);
            (f.glEnable)(DEPTH_TEST);
            (f.glDepthFunc)(LEQUAL);
            (f.glEnable)(BLEND);
            (f.glBlendEquation)(FUNC_ADD);
            (f.glBlendFunc)(ONE, ONE_MINUS_SRC_ALPHA);
            (f.glUseProgram)(self.program);
            (f.glUniform2f)(u.size, w as f32, h as f32);
            (f.glUniform1f)(u.near, job.near as f32);
            (f.glUniform1f)(u.zs, job.z_scale as f32);
            (f.glUniform1i)(u.map, 0);
            (f.glUniform1i)(u.illum, 1);
            (f.glUniform3f)(u.ambient, lighting.ambient[0] as f32, lighting.ambient[1] as f32, lighting.ambient[2] as f32);
            (f.glUniform1i)(u.lights, lighting.lights.len() as i32);
            let mut colors = [0f32; 9];
            let mut attn = [0f32; 9];
            let mut range = [0f32; 3];
            for (i, l) in lighting.lights.iter().take(3).enumerate() {
                for k in 0..3 {
                    colors[i * 3 + k] = l.color[k] as f32;
                    attn[i * 3 + k] = l.attn[k] as f32;
                }
                range[i] = if l.range.is_finite() { l.range.min(f32::MAX as f64) as f32 } else { f32::MAX };
            }
            (f.glUniform3fv)(u.lcolor, 3, colors.as_ptr());
            (f.glUniform3fv)(u.lattn, 3, attn.as_ptr());
            (f.glUniform1fv)(u.lrange, 3, range.as_ptr());
            (f.glBindVertexArray)(self.vao);
            (f.glBindBuffer)(ARRAY_BUFFER, self.vbo);
            (f.glBufferData)(ARRAY_BUFFER, (vertices.len() * 4) as isize, vertices.as_ptr() as *const c_void, STREAM_DRAW);
            // one draw per run of triangles with the same material
            let mut start = 0usize;
            while start < job.tris.len() {
                let slot = job.tris[start].material;
                let mut end = start + 1;
                while end < job.tris.len() && job.tris[end].material == slot {
                    end += 1;
                }
                let m = &job.materials[slot as usize];
                let dc = m.diffuse_color;
                let k = if super::COLOR_UNIFORM_PREMULTIPLIED { dc.a } else { 1.0 };
                (f.glUniform4f)(u.diffuse, (dc.r * k) as f32, (dc.g * k) as f32, (dc.b * k) as f32, dc.a as f32);
                (f.glUniform1i)(u.has_map, m.diffuse_map.is_some() as i32);
                (f.glUniform1i)(u.has_illum, m.self_illum_map.is_some() as i32);
                (f.glUniform1i)(u.has_spec, m.specular_color.is_some() as i32);
                let sc = m.specular_color.unwrap_or(crate::color::Rgba::TRANSPARENT);
                (f.glUniform3f)(u.spec, sc.r as f32, sc.g as f32, sc.b as f32);
                (f.glUniform1f)(u.power, m.specular_power as f32);
                (f.glUniform1f)(u.opacity, m.opacity as f32);
                let (a, b) = maps[slot as usize];
                (f.glActiveTexture)(TEXTURE0 + 1);
                (f.glBindTexture)(TEXTURE_2D, b);
                (f.glActiveTexture)(TEXTURE0);
                (f.glBindTexture)(TEXTURE_2D, a);
                (f.glDrawArrays)(TRIANGLES, (start * 3) as i32, ((end - start) * 3) as i32);
                start = end;
            }
            (f.glBindVertexArray)(0);
            (f.glBindBuffer)(ARRAY_BUFFER, 0);
            (f.glUseProgram)(0);
            (f.glDisable)(DEPTH_TEST);
            (f.glDisable)(BLEND);
            // resolve into Skia's texture
            (f.glBindFramebuffer)(DRAW_FRAMEBUFFER, self.resolve_fbo);
            (f.glFramebufferTexture2D)(DRAW_FRAMEBUFFER, COLOR_ATTACHMENT0, TEXTURE_2D, texture, 0);
            (f.glBindFramebuffer)(READ_FRAMEBUFFER, fbo);
            (f.glBlitFramebuffer)(0, 0, w, h, 0, 0, w, h, COLOR_BUFFER_BIT, NEAREST as Enum);
            (f.glFramebufferTexture2D)(DRAW_FRAMEBUFFER, COLOR_ATTACHMENT0, TEXTURE_2D, 0, 0);
            (f.glBindFramebuffer)(FRAMEBUFFER, 0);
            let err = (f.glGetError)();
            self.vertices = vertices;
            if err != 0 {
                return Err(format!("GL error {err:#x} while drawing 3D"));
            }
        }
        Ok(())
    }

    fn es(&self) -> bool {
        // SAFETY: a static string of the driver
        unsafe {
            let v = (self.f.glGetString)(VERSION);
            !v.is_null() && CStr::from_ptr(v as *const c_char).to_bytes().windows(9).any(|w| w == b"OpenGL ES")
        }
    }
}

/// Resets the pixel unpack state Skia may have left (row length, a bound transfer buffer) before texture uploads.
fn unpack_defaults(f: &Fns) {
    // SAFETY: plain state calls
    unsafe {
        (f.glBindBuffer)(PIXEL_UNPACK_BUFFER, 0);
        (f.glPixelStorei)(UNPACK_ALIGNMENT, 4);
        (f.glPixelStorei)(UNPACK_ROW_LENGTH, 0);
        (f.glPixelStorei)(UNPACK_SKIP_ROWS, 0);
        (f.glPixelStorei)(UNPACK_SKIP_PIXELS, 0);
    }
}
