//! The real window: winit + GL + Skia. Draws only when something changed; sleeps otherwise.
//! On Linux it prefers X11 (XWayland), like JavaFX, so window positions work.

use std::collections::HashMap;
use std::ffi::CString;
use std::num::NonZeroU32;
use std::path::PathBuf;
use std::time::{Duration, Instant};

use glutin::config::{Config, ConfigTemplateBuilder, GlConfig};
use glutin::context::{ContextApi, ContextAttributesBuilder, NotCurrentGlContext, PossiblyCurrentContext, PossiblyCurrentGlContext, Version};
use glutin::display::{GetGlDisplay, GlDisplay};
use glutin::surface::{GlSurface, Surface, SwapInterval, WindowSurface};
use glutin_winit::{DisplayBuilder, GlWindow};
use raw_window_handle::HasWindowHandle;
use skia_safe::gpu::{self, gl::FramebufferInfo, SurfaceOrigin};
use winit::application::ApplicationHandler;
use winit::dpi::{LogicalPosition, LogicalSize, PhysicalPosition, PhysicalSize};
use winit::event::{ElementState, Ime, MouseScrollDelta, WindowEvent};
use winit::event_loop::{ActiveEventLoop, ControlFlow, EventLoop, EventLoopProxy};
use winit::keyboard::{Key, KeyCode as WinitCode, NamedKey, PhysicalKey};
use winit::window::{CursorIcon, ResizeDirection, Window, WindowAttributes, WindowId as WinitId, WindowLevel};

use crate::event::{KeyCode, Modifiers, MouseButton};
use crate::geom::Bounds;
use crate::node::Cursor;
use crate::ui::{ScreenInfo, Ui, WindowId, WindowProp, WindowRequest};

/// The shortest time between two frames drawn on the CPU.
const SOFTWARE_FRAME: Duration = Duration::from_millis(16);

/// JavaFX scrolls 40 px per wheel notch.
const LINE: f64 = 40.0;

struct Shown {
    // the surface goes before the window it draws into
    /// GL windows: the window surface and the Skia surface on it.
    surface: Option<Surface<WindowSurface>>,
    skia: Option<skia_safe::Surface>,
    /// Software windows (no OpenGL): the CPU surface and its platform surface (`present.rs`).
    raster: Option<crate::present::RasterPresenter>,
    /// When the last frame went out (software windows have no vsync to wait on: frames are spaced by hand).
    last_frame: Option<Instant>,
    window: std::sync::Arc<Window>,
    id: WindowId,
    cursor: Option<Cursor>,
    hovered_files: Vec<PathBuf>,
    dropped_files: Vec<PathBuf>,
    ime: bool,
    mods: Modifiers,
    /// Last pointer place in the window (logical), for a resize by hand.
    pointer: (f64, f64),
    /// A resize by hand in progress (where the system has no resize drag).
    resizing: Option<crate::manual_resize::Drag>,
}

struct Gl {
    config: Config,
    context: PossiblyCurrentContext,
    skia: gpu::DirectContext,
    /// The pixel format has an alpha channel the compositor honours: a see-through window works. Not on every WGL / CGL
    /// setup - then such a window opens opaque (`VELO_UI_FORCE_OPAQUE=1` forces that, for the gate).
    transparent_ok: bool,
}

struct App {
    ui: Ui,
    gl: Option<Gl>,
    /// No OpenGL: every window is drawn on the CPU (`VELO_SOFTWARE=1`, or no GL context could be opened).
    software: bool,
    raster_context: Option<crate::present::RasterContext>,
    windows: HashMap<WinitId, Shown>,
    error: Option<String>,
    deadline: Option<Instant>,
    /// Something other than a repaint reached the loop since it last looked (input, a result from a thread).
    event_seen: bool,
    /// When the next pulse is due while only slow decorations move (their frames are 33 ms apart, not a vsync).
    next_pulse: Option<Instant>,
    smoke: Option<Smoke>,
}

/// `VELO_UI_SMOKE_AFTER=<ms>`: when the self-test takes its picture (default 1500).
fn smoke_after() -> Duration {
    Duration::from_millis(std::env::var("VELO_UI_SMOKE_AFTER").ok().and_then(|v| v.parse().ok()).unwrap_or(1500))
}

/// `VELO_UI_SMOKE=<dir>`: a self-test for virtual displays. After 1.5 s it saves what is on the GPU surface, counts
/// the frames drawn in the next 2 s without any input, writes `smoke.txt` and exits.
struct Smoke {
    dir: PathBuf,
    started: Instant,
    frames: u32,
    shot: Option<u32>,
}

/// Runs the launcher: `setup` builds the scene and calls `ui.create_window` (the first one is the main window).
/// Returns when the main window closes or `ui.exit()` is called.
pub fn run(mut ui: Ui, setup: impl FnOnce(&mut Ui)) -> Result<(), String> {
    let mut builder = EventLoop::<()>::with_user_event();
    #[cfg(target_os = "linux")]
    {
        use winit::platform::x11::EventLoopBuilderExtX11;
        if std::env::var_os("DISPLAY").is_some() {
            builder.with_x11();
        }
    }
    let event_loop = builder.build().map_err(|e| e.to_string())?;
    crate::perf::mark("event_loop_built");
    let proxy: EventLoopProxy<()> = event_loop.create_proxy();
    ui.set_waker(Box::new(move || {
        let _ = proxy.send_event(());
    }));
    crate::scene3d::view::draw_in_pulse();
    // Skia's CPU-side cache (decoded / scaled pictures, blur masks): 32 MB by default, emptied on the quiet trim
    skia_safe::graphics::set_resource_cache_total_bytes_limit(16 * 1024 * 1024);
    setup(&mut ui);
    let smoke = std::env::var_os("VELO_UI_SMOKE").map(|dir| Smoke { dir: dir.into(), started: Instant::now(), frames: 0, shot: None });
    let mut app = Guarded(App { ui, gl: None, software: false, raster_context: None, windows: HashMap::new(), error: None, deadline: None, event_seen: true, next_pulse: None, smoke });
    let ran = event_loop.run_app(&mut app).map_err(|e| e.to_string());
    crate::scene3d::gpu::shutdown();
    crate::place::gl::shutdown();
    ran?;
    let app = app.0;
    match app.error {
        Some(e) => Err(e),
        None => Ok(()),
    }
}

/// Set when the window opened with something less than a hardware 3.3 core context: what was tried and what is in use.
static TRIM_GPU: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);

/// For the perf log: what Skia's GPU resource cache held after the last frame (count, bytes).
static GPU_CACHE: std::sync::Mutex<(usize, usize)> = std::sync::Mutex::new((0, 0));

pub fn gpu_cache_usage() -> (usize, usize) {
    *GPU_CACHE.lock().unwrap_or_else(|e| e.into_inner())
}

/// Asks the window loop to hand Skia's unused GPU resources back after the next frame (the quiet trim, idle mode).
pub fn request_gpu_trim() {
    TRIM_GPU.store(true, std::sync::atomic::Ordering::Relaxed);
}

static FALLBACK: std::sync::Mutex<Option<String>> = std::sync::Mutex::new(None);

/// The fallback note, if the launcher runs on a simpler graphics setup than the first choice (log it, tell the player).
pub fn graphics_fallback() -> Option<String> {
    FALLBACK.lock().unwrap_or_else(|e| e.into_inner()).clone()
}

/// `VELO_UI_FORCE_OPAQUE=1`: behave as if the pixel format had no alpha channel (gate: the opaque fallback on Linux).
fn force_opaque() -> bool {
    std::env::var_os("VELO_UI_FORCE_OPAQUE").is_some_and(|v| v == "1")
}

/// The GL contexts to try on a display, best first: a 3.3 core context (what Skia and the glass shaders are written for;
/// Windows and macOS give it on every real GPU driver), then whatever the driver gives by default (an older / compatibility
/// context: Intel parts and VMs that stop at 3.1 - 3.2), then OpenGL ES. `VELO_UI_GL_TIERS=<n>` skips the first n (gate).
fn context_attempts(raw: Option<raw_window_handle::RawWindowHandle>) -> Vec<(&'static str, glutin::context::ContextAttributes)> {
    let skip = std::env::var("VELO_UI_GL_TIERS").ok().and_then(|v| v.parse::<usize>().ok()).unwrap_or(0);
    let all = vec![
        ("OpenGL 3.3 core", ContextAttributesBuilder::new().with_context_api(ContextApi::OpenGl(Some(Version::new(3, 3)))).build(raw)),
        ("OpenGL (the driver's default version)", ContextAttributesBuilder::new().with_context_api(ContextApi::OpenGl(None)).build(raw)),
        ("OpenGL ES", ContextAttributesBuilder::new().with_context_api(ContextApi::Gles(None)).build(raw)),
    ];
    all.into_iter().skip(skip).collect()
}

/// The first window, which also decides the GL setup every later window shares. Every step can fail on a real machine
/// (remote desktops and VMs without a GPU driver have only OpenGL 1.1), so each failure moves on to the next, more
/// forgiving try instead of ending the launcher: pixel formats (hardware with alpha, any with alpha, no alpha, software
/// renderers) x contexts (3.3 core, default, ES) - a window that failed is dropped, because a pixel format cannot be
/// taken off a window once set. Hardware formats always rank before software ones.
fn first_window(event_loop: &ActiveEventLoop, attributes: &WindowAttributes) -> Result<(Window, Surface<WindowSurface>, Gl), String> {
    let templates: [(&str, ConfigTemplateBuilder); 3] = [
        ("with alpha", ConfigTemplateBuilder::new().with_alpha_size(8)),
        ("without alpha", ConfigTemplateBuilder::new()),
        ("software renderers", ConfigTemplateBuilder::new().prefer_hardware_accelerated(Some(false))),
    ];
    let mut tried: Vec<String> = Vec::new();
    for (format, template) in templates {
        let picked = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
            DisplayBuilder::new().with_window_attributes(Some(attributes.clone())).build(event_loop, template, |configs| {
                // hardware first; then see-through capable; no multisampling (Skia anti-aliases itself)
                configs
                    .min_by_key(|c| (!c.hardware_accelerated(), !c.supports_transparency().unwrap_or(false), c.num_samples()))
                    .expect("no GL config")
            })
        }));
        let (window, config) = match picked {
            Ok(Ok((Some(window), config))) => (window, config),
            Ok(Ok((None, _))) => {
                tried.push(format!("pixel format {format}: no window"));
                continue;
            }
            Ok(Err(e)) => {
                tried.push(format!("pixel format {format}: {e}"));
                continue;
            }
            Err(_) => {
                tried.push(format!("pixel format {format}: none available"));
                continue;
            }
        };
        let display = config.display();
        let surface = match window.build_surface_attributes(Default::default()).map_err(|e| e.to_string()).and_then(|a| {
            unsafe { display.create_window_surface(&config, &a) }.map_err(|e| e.to_string())
        }) {
            Ok(surface) => surface,
            Err(e) => {
                tried.push(format!("pixel format {format}: no surface ({e})"));
                continue;
            }
        };
        let Ok(raw) = window.window_handle().map(|h| h.as_raw()) else {
            tried.push(format!("pixel format {format}: no window handle"));
            continue;
        };
        for (api, attrs) in context_attempts(Some(raw)) {
            let context = match unsafe { display.create_context(&config, &attrs) }.map_err(|e| e.to_string()).and_then(|c| c.make_current(&surface).map_err(|e| e.to_string())) {
                Ok(context) => context,
                Err(e) => {
                    tried.push(format!("{api} ({format}): {e}"));
                    continue;
                }
            };
            let interface = gpu::gl::Interface::new_load_with(|name| {
                // Skia would otherwise ask the EGL library about a display that is not its current one and crash
                if name == "eglGetCurrentDisplay" {
                    return std::ptr::null();
                }
                display.get_proc_address(&CString::new(name).expect("name"))
            });
            let Some(mut skia) = interface.and_then(|i| gpu::direct_contexts::make_gl(i, None)) else {
                tried.push(format!("{api} ({format}): the context opened but Skia cannot draw with it (too old)"));
                continue;
            };
            skia.set_resource_cache_limit(64 * 1024 * 1024);
            // the 3D previews draw with the same context (raw GL, `scene3d::gpu`)
            crate::scene3d::gpu::init(&mut |name: &str| display.get_proc_address(&CString::new(name).expect("name")));
            crate::place::gl::init(&mut |name: &str| display.get_proc_address(&CString::new(name).expect("name")));
            crate::perf::mark("gl_ready");
            let transparent_ok = !force_opaque() && config.supports_transparency().unwrap_or(false);
            if !tried.is_empty() || api != "OpenGL 3.3 core" {
                let note = format!("graphics fallback in use: {api}, pixel format {format}; before that: {}", tried.join("; "));
                eprintln!("[ui] {note}");
                *FALLBACK.lock().unwrap_or_else(|e| e.into_inner()) = Some(note);
            }
            return Ok((window, surface, Gl { config: config.clone(), context, skia, transparent_ok }));
        }
    }
    Err(format!("No OpenGL context could be opened. Tried: {}", tried.join("; ")))
}

impl App {
    fn open_missing(&mut self, event_loop: &ActiveEventLoop) {
        let wanted: Vec<usize> = (0..self.ui.windows.len())
            .filter(|&i| self.ui.windows[i].alive && !self.windows.values().any(|w| w.id.0 == i))
            .collect();
        for i in wanted {
            if let Err(e) = self.open(event_loop, WindowId(i)) {
                self.error = Some(e);
                event_loop.exit();
                return;
            }
        }
    }

    fn attributes(&self, id: WindowId) -> WindowAttributes {
        let spec = &self.ui.windows[id.0].spec;
        let transparent = spec.transparent && !self.software && self.gl.as_ref().map_or(!force_opaque(), |g| g.transparent_ok);
        let mut a = Window::default_attributes()
            .with_title(&spec.title)
            .with_decorations(!spec.undecorated && !spec.transparent)
            .with_transparent(transparent)
            .with_resizable(spec.resizable)
            .with_inner_size(LogicalSize::new(spec.width, spec.height))
            .with_visible(false);
        if spec.min_width > 0.0 {
            a = a.with_min_inner_size(LogicalSize::new(spec.min_width, spec.min_height));
        }
        if spec.always_on_top {
            a = a.with_window_level(WindowLevel::AlwaysOnTop);
        }
        let w = &self.ui.windows[id.0];
        if w.x != 0.0 || w.y != 0.0 {
            a = a.with_position(LogicalPosition::new(w.x, w.y));
        }
        if let Some(png) = &spec.icon {
            if let Some(image) = crate::image::Image::from_bytes(png) {
                let rgba: Vec<u8> = image.argb_pixels().iter().flat_map(|p| [(p >> 16) as u8, (p >> 8) as u8, *p as u8, (p >> 24) as u8]).collect();
                if let Ok(icon) = winit::window::Icon::from_rgba(rgba, image.width() as u32, image.height() as u32) {
                    // Windows keeps a small icon (title bar) and a big one (taskbar, Alt+Tab): both are this picture
                    #[cfg(windows)]
                    {
                        use winit::platform::windows::WindowAttributesExtWindows;
                        a = a.with_taskbar_icon(Some(icon.clone()));
                    }
                    a = a.with_window_icon(Some(icon));
                }
            }
        }
        #[cfg(target_os = "linux")]
        {
            use winit::platform::x11::WindowAttributesExtX11;
            a = a.with_name(spec.app_id.clone(), spec.app_id.clone());
        }
        a
    }

    fn open(&mut self, event_loop: &ActiveEventLoop, id: WindowId) -> Result<(), String> {
        if let Some(place) = self.ui.windows[id.0].spec.placement.clone() {
            let primary = event_loop.primary_monitor();
            let mut screens: Vec<(bool, Bounds)> = event_loop
                .available_monitors()
                .map(|m| {
                    let scale = m.scale_factor();
                    let (p, s) = (m.position(), m.size());
                    (primary.as_ref() != Some(&m), Bounds::new(p.x as f64 / scale, p.y as f64 / scale, s.width as f64 / scale, s.height as f64 / scale))
                })
                .collect();
            screens.sort_by_key(|s| s.0);
            let bounds: Vec<Bounds> = screens.into_iter().map(|s| s.1).collect();
            let p = place(&bounds);
            let w = &mut self.ui.windows[id.0];
            (w.x, w.y, w.spec.width, w.spec.height, w.spec.min_width, w.spec.min_height) = (p.x, p.y, p.width, p.height, p.min_width, p.min_height);
        }
        let attributes = self.attributes(id);
        crate::perf::mark("opening_window");
        if !self.software && crate::present::forced() {
            eprintln!("[ui] software rendering forced (VELO_SOFTWARE or safe graphics mode)");
            self.software = true;
        }
        let (window, surface, raster) = if self.software {
            let (window, raster) = self.software_window(event_loop, &self.attributes(id))?;
            (window, None, Some(raster))
        } else {
            match &self.gl {
                Some(gl) => {
                    let window = glutin_winit::finalize_window(event_loop, attributes, &gl.config).map_err(|e| e.to_string())?;
                    let surface_attributes = window.build_surface_attributes(Default::default()).map_err(|e| e.to_string())?;
                    let surface = unsafe { gl.config.display().create_window_surface(&gl.config, &surface_attributes) }.map_err(|e| e.to_string())?;
                    gl.context.make_current(&surface).map_err(|e| e.to_string())?;
                    (std::sync::Arc::new(window), Some(surface), None)
                }
                None => match {
                    crate::perf::malloc_mark("before_gl");
                    let first = first_window(event_loop, &attributes);
                    crate::perf::malloc_mark("after_gl");
                    first
                } {
                    Ok((window, surface, gl)) => {
                        self.gl = Some(gl);
                        (std::sync::Arc::new(window), Some(surface), None)
                    }
                    // no OpenGL at all (remote desktop, VM without a GPU driver): JavaFX would use its software pipeline
                    Err(e) => {
                        self.software = true;
                        let (window, raster) = self.software_window(event_loop, &self.attributes(id)).map_err(|s| format!("{e}\nSoftware rendering: {s}"))?;
                        let note = format!("software rendering in use, no OpenGL: {e}");
                        eprintln!("[ui] {note}");
                        *FALLBACK.lock().unwrap_or_else(|e| e.into_inner()) = Some(note);
                        (window, None, Some(raster))
                    }
                },
            }
        };
        if let (Some(gl), Some(surface)) = (&self.gl, &surface) {
            let _ = surface.set_swap_interval(&gl.context, SwapInterval::Wait(NonZeroU32::MIN));
        }
        let scale = window.scale_factor();
        self.ui.set_window_scale(id, scale);
        self.screens(&window);
        let key = window.id();
        window.set_visible(true);
        crate::perf::mark("window_visible");
        let size: LogicalSize<f64> = window.inner_size().to_logical(scale);
        if size.width > 0.0 {
            self.ui.set_window_size(id, size.width, size.height);
        }
        self.windows.insert(key, Shown { surface, skia: None, raster, last_frame: None, window, id, cursor: None, hovered_files: Vec::new(), dropped_files: Vec::new(), ime: false, mods: Modifiers::default(), pointer: (0.0, 0.0), resizing: None });
        self.ui.windows[id.0].needs_paint = true;
        Ok(())
    }

    /// A window without OpenGL: a plain window with the CPU presenter (`present.rs`).
    fn software_window(&mut self, event_loop: &ActiveEventLoop, attributes: &WindowAttributes) -> Result<(std::sync::Arc<Window>, crate::present::RasterPresenter), String> {
        let window = std::sync::Arc::new(event_loop.create_window(attributes.clone()).map_err(|e| e.to_string())?);
        if self.raster_context.is_none() {
            self.raster_context = Some(crate::present::RasterContext::new(event_loop)?);
        }
        let context = self.raster_context.as_ref().ok_or("no display connection")?;
        let presenter = crate::present::RasterPresenter::new(context, window.clone())?;
        crate::perf::mark("software_ready");
        Ok((window, presenter))
    }

    fn screens(&mut self, window: &Window) {
        self.ui.screens = window
            .available_monitors()
            .map(|m| {
                let scale = m.scale_factor();
                let p = m.position();
                let s = m.size();
                ScreenInfo { bounds: Bounds::new(p.x as f64 / scale, p.y as f64 / scale, s.width as f64 / scale, s.height as f64 / scale), scale }
            })
            .collect();
    }

    fn draw(&mut self, key: WinitId) {
        // input may have built something since the last pulse: it is never painted before it is laid out
        if self.ui.layout_requested || self.ui.style_requested {
            self.ui.layout();
        }
        if self.windows.get(&key).is_some_and(|s| s.raster.is_some()) {
            self.draw_raster(key);
        } else {
            self.draw_gl(key);
        }
    }

    /// One frame on the CPU: Skia's raster surface, then only the pixels that changed go to the window.
    fn draw_raster(&mut self, key: WinitId) {
        let Some(shown) = self.windows.get_mut(&key) else { return };
        let Some(raster) = shown.raster.as_mut() else { return };
        let size = shown.window.inner_size();
        // a frame the system asked for (window uncovered) with nothing new to draw sends the last picture again
        let repaint = self.ui.needs_paint(shown.id) || !raster.has_size(size.width, size.height);
        if TRIM_GPU.swap(false, std::sync::atomic::Ordering::Relaxed) {
            self.ui.forget_paint_cache();
            skia_safe::graphics::purge_all_caches();
        }
        if repaint {
            let Some(surface) = raster.target(size.width, size.height) else { return };
            let scale = shown.window.scale_factor() as f32;
            let canvas = surface.canvas();
            canvas.save();
            canvas.clear(skia_safe::Color::BLACK);
            canvas.scale((scale, scale));
            self.ui.frame_deadline.remove(&shown.id.0);
            let painted = Instant::now();
            self.ui.paint_window(shown.id, canvas);
            canvas.restore();
            if crate::perf::enabled() {
                crate::perf::mark(format!("frame {} 0", painted.elapsed().as_micros()));
            }
        }
        if let Some(smoke) = &mut self.smoke {
            smoke.frames += 1;
            if smoke.shot.is_none() && smoke.started.elapsed() > smoke_after() {
                if let Some(png) = raster.png() {
                    let _ = std::fs::write(smoke.dir.join("window.png"), png);
                }
                smoke.shot = Some(smoke.frames);
            }
        }
        // no `pre_present_notify`: on Wayland it asks for a frame callback that only comes after a buffer commit, and an
        // unchanged frame commits nothing - winit would then hold back every later redraw. Frames are spaced by hand.
        raster.present(repaint);
        shown.last_frame = Some(Instant::now());
    }

    fn draw_gl(&mut self, key: WinitId) {
        let (Some(gl), Some(shown)) = (self.gl.as_mut(), self.windows.get_mut(&key)) else { return };
        let Some(gl_surface) = shown.surface.as_ref() else { return };
        let size = shown.window.inner_size();
        let (Some(w), Some(h)) = (NonZeroU32::new(size.width), NonZeroU32::new(size.height)) else { return };
        if gl.context.make_current(gl_surface).is_err() {
            return;
        }
        let stale = shown.skia.as_ref().map_or(true, |s| s.width() != size.width as i32 || s.height() != size.height as i32);
        if stale {
            gl_surface.resize(&gl.context, w, h);
            gl.skia.reset(None);
            let target = gpu::backend_render_targets::make_gl(
                (size.width as i32, size.height as i32),
                None,
                gl.config.stencil_size() as usize,
                FramebufferInfo { fboid: 0, format: gpu::gl::Format::RGBA8.into(), ..Default::default() },
            );
            shown.skia = gpu::surfaces::wrap_backend_render_target(&mut gl.skia, &target, SurfaceOrigin::BottomLeft, skia_safe::ColorType::RGBA8888, None, Some(&crate::paint::surface_props()));
        }
        // the 3D viewers' frames, drawn by GL into their textures before Skia records this frame
        crate::scene3d::gpu::render_pending(&mut self.ui, &mut gl.skia);
        crate::place::render_pending(&mut self.ui, &mut gl.skia);
        let Some(surface) = shown.skia.as_mut() else { return };
        let scale = shown.window.scale_factor() as f32;
        let canvas = surface.canvas();
        canvas.save();
        let transparent = gl.transparent_ok && self.ui.windows.get(shown.id.0).is_some_and(|w| w.spec.transparent);
        canvas.clear(if transparent { skia_safe::Color::TRANSPARENT } else { skia_safe::Color::BLACK });
        canvas.scale((scale, scale));
        self.ui.frame_deadline.remove(&shown.id.0);
        let painted = Instant::now();
        self.ui.paint_window(shown.id, canvas);
        canvas.restore();
        gl.skia.flush_and_submit();
        if TRIM_GPU.swap(false, std::sync::atomic::Ordering::Relaxed) {
            // the pictures kept between frames (shadows, canvases) are rebuilt by the next frame that needs them
            self.ui.forget_paint_cache();
            crate::scene3d::gpu::release(&mut gl.skia);
            crate::place::gl::release();
            gl.skia.reset(None);
            skia_safe::graphics::purge_all_caches();
            gl.skia.purge_unlocked_resources(skia_safe::gpu::PurgeResourceOptions::AllResources);
        }
        if crate::perf::enabled() {
            let u = gl.skia.resource_cache_usage();
            *GPU_CACHE.lock().unwrap_or_else(|e| e.into_inner()) = (u.resource_count, u.resource_bytes);
        }
        let paint_us = painted.elapsed().as_micros();
        if let Some(smoke) = &mut self.smoke {
            smoke.frames += 1;
            if smoke.shot.is_none() && smoke.started.elapsed() > smoke_after() {
                let image = surface.image_snapshot();
                if let Some(png) = image.encode(Some(&mut gl.skia), skia_safe::EncodedImageFormat::PNG, None) {
                    let _ = std::fs::write(smoke.dir.join("window.png"), png.as_bytes());
                }
                smoke.shot = Some(smoke.frames);
            }
        }
        shown.window.pre_present_notify();
        let swapped = Instant::now();
        let _ = gl_surface.swap_buffers(&gl.context);
        if crate::perf::enabled() {
            crate::perf::mark(format!("frame {paint_us} {}", swapped.elapsed().as_micros()));
        }
    }

    /// Applies what the scene asked the window to do, cursor and input-method state.
    fn sync(&mut self, event_loop: &ActiveEventLoop) {
        if self.ui.exit_requested() {
            // gone from the screen at once: the shutdown work after the loop (session end, voice, the parked game) must
            // never show as a frozen window - Windows titled it "not responding" (VELO-287)
            for shown in self.windows.values() {
                shown.window.set_visible(false);
            }
            exit_deadline();
            event_loop.exit();
            return;
        }
        let mut gone = Vec::new();
        for (key, shown) in self.windows.iter_mut() {
            let id = shown.id;
            if !self.ui.windows.get(id.0).is_some_and(|w| w.alive) {
                gone.push(*key);
                continue;
            }
            let requests = std::mem::take(&mut self.ui.windows[id.0].requests);
            for r in requests {
                match r {
                    WindowRequest::Close => {}
                    WindowRequest::Minimize => shown.window.set_minimized(true),
                    WindowRequest::SetTitle(t) => shown.window.set_title(&t),
                    WindowRequest::SetSize(w, h) => {
                        let _ = shown.window.request_inner_size(LogicalSize::new(w, h));
                    }
                    WindowRequest::SetPosition(x, y) => shown.window.set_outer_position(LogicalPosition::new(x, y)),
                    WindowRequest::SetMaximized(m) => shown.window.set_maximized(m),
                    WindowRequest::DragMove => {
                        let _ = shown.window.drag_window();
                        self.ui.pointer_grab_lost(id);
                    }
                    WindowRequest::DragResize(c) => {
                        let direction = match c {
                            Cursor::NResize => ResizeDirection::North,
                            Cursor::SResize => ResizeDirection::South,
                            Cursor::EResize => ResizeDirection::East,
                            Cursor::WResize => ResizeDirection::West,
                            Cursor::NeResize => ResizeDirection::NorthEast,
                            Cursor::NwResize => ResizeDirection::NorthWest,
                            Cursor::SeResize => ResizeDirection::SouthEast,
                            _ => ResizeDirection::SouthWest,
                        };
                        if shown.window.drag_resize_window(direction).is_err() {
                            // macOS has no resize drag: the pointer's moves are followed here until the button is let go
                            let scale = shown.window.scale_factor();
                            if let Ok(at) = shown.window.outer_position() {
                                let at: LogicalPosition<f64> = at.to_logical(scale);
                                let size: LogicalSize<f64> = shown.window.inner_size().to_logical(scale);
                                let pointer = (at.x + shown.pointer.0, at.y + shown.pointer.1);
                                shown.resizing = Some(crate::manual_resize::Drag { edge: c, x: at.x, y: at.y, width: size.width, height: size.height, pointer });
                            }
                        }
                        self.ui.pointer_grab_lost(id);
                    }
                    WindowRequest::Show => {
                        shown.window.set_minimized(false);
                        shown.window.set_visible(true);
                    }
                    WindowRequest::Hide => shown.window.set_visible(false),
                    WindowRequest::RequestFocus => shown.window.focus_window(),
                }
            }
            let cursor = self.ui.current_cursor(id);
            if shown.cursor != Some(cursor) {
                shown.cursor = Some(cursor);
                set_cursor(&shown.window, cursor);
            }
            let area = self.ui.ime_cursor_area(id).filter(|_| ime_in_use());
            if shown.ime != area.is_some() {
                shown.ime = area.is_some();
                shown.window.set_ime_allowed(shown.ime);
            }
            if let Some(a) = area {
                shown.window.set_ime_cursor_area(LogicalPosition::new(a.x, a.y), LogicalSize::new(1.0, a.h));
            }
        }
        for key in gone {
            self.windows.remove(&key);
        }
        if self.windows.is_empty() && !self.ui.windows.iter().any(|w| w.alive) {
            event_loop.exit();
        }
    }
}

/// A hidden launcher must not live on: if closing hangs anywhere (graphics driver teardown, the parked game, audio),
/// the process ends itself after 10 s. A normal close is done long before and takes this thread with it.
fn exit_deadline() {
    let _ = std::thread::Builder::new().name("exit-deadline".into()).spawn(|| {
        std::thread::sleep(Duration::from_secs(10));
        eprintln!("[ui] closing took over 10 s, ending the process");
        std::process::exit(0);
    });
}

/// Whether text fields switch the window's input method on. On X11 without an input method (no `XMODIFIERS`) there is
/// nothing to compose with - winit's own compose handles dead keys - and switching it on and off as fields come and go
/// (the Friends chat rebuilds its field several times when it opens) makes winit throw away and remake its X input
/// context each time, which can leave typing dead. `VELO_RS_IME_TOGGLE=1` brings the old switching back (A/B).
fn ime_in_use() -> bool {
    static IN_USE: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *IN_USE.get_or_init(|| {
        if std::env::var_os("VELO_RS_IME_TOGGLE").is_some() || !cfg!(target_os = "linux") || std::env::var_os("DISPLAY").is_none() {
            return true;
        }
        std::env::var("XMODIFIERS").is_ok_and(|m| !m.trim().is_empty())
    })
}

fn set_cursor(window: &Window, cursor: Cursor) {
    window.set_cursor_visible(cursor != Cursor::None);
    window.set_cursor(match cursor {
        Cursor::Default | Cursor::None => CursorIcon::Default,
        Cursor::Hand => CursorIcon::Pointer,
        Cursor::Text => CursorIcon::Text,
        Cursor::OpenHand => CursorIcon::Grab,
        Cursor::ClosedHand => CursorIcon::Grabbing,
        Cursor::Move => CursorIcon::Move,
        Cursor::Crosshair => CursorIcon::Crosshair,
        Cursor::Wait => CursorIcon::Wait,
        Cursor::HResize => CursorIcon::EwResize,
        Cursor::VResize => CursorIcon::NsResize,
        Cursor::NResize => CursorIcon::NResize,
        Cursor::SResize => CursorIcon::SResize,
        Cursor::EResize => CursorIcon::EResize,
        Cursor::WResize => CursorIcon::WResize,
        Cursor::NeResize => CursorIcon::NeResize,
        Cursor::NwResize => CursorIcon::NwResize,
        Cursor::SeResize => CursorIcon::SeResize,
        Cursor::SwResize => CursorIcon::SwResize,
        Cursor::Disappear => CursorIcon::NotAllowed,
    });
}

fn key_code(physical: PhysicalKey, logical: &Key) -> KeyCode {
    // letters follow the keyboard layout, like JavaFX's KeyCode
    if let Key::Character(s) = logical {
        if let Some(c) = s.chars().next().filter(char::is_ascii_alphabetic) {
            const LETTERS: [KeyCode; 26] = [
                KeyCode::A, KeyCode::B, KeyCode::C, KeyCode::D, KeyCode::E, KeyCode::F, KeyCode::G, KeyCode::H, KeyCode::I, KeyCode::J, KeyCode::K, KeyCode::L, KeyCode::M,
                KeyCode::N, KeyCode::O, KeyCode::P, KeyCode::Q, KeyCode::R, KeyCode::S, KeyCode::T, KeyCode::U, KeyCode::V, KeyCode::W, KeyCode::X, KeyCode::Y, KeyCode::Z,
            ];
            return LETTERS[(c.to_ascii_uppercase() as u8 - b'A') as usize];
        }
    }
    if let Key::Named(n) = logical {
        match n {
            NamedKey::Enter => return KeyCode::Enter,
            NamedKey::Escape => return KeyCode::Escape,
            NamedKey::Tab => return KeyCode::Tab,
            NamedKey::Space => return KeyCode::Space,
            NamedKey::Backspace => return KeyCode::Backspace,
            NamedKey::Delete => return KeyCode::Delete,
            NamedKey::Insert => return KeyCode::Insert,
            NamedKey::ArrowLeft => return KeyCode::Left,
            NamedKey::ArrowRight => return KeyCode::Right,
            NamedKey::ArrowUp => return KeyCode::Up,
            NamedKey::ArrowDown => return KeyCode::Down,
            NamedKey::Home => return KeyCode::Home,
            NamedKey::End => return KeyCode::End,
            NamedKey::PageUp => return KeyCode::PageUp,
            NamedKey::PageDown => return KeyCode::PageDown,
            NamedKey::Shift => return KeyCode::Shift,
            NamedKey::Control => return KeyCode::Control,
            NamedKey::Alt => return KeyCode::Alt,
            NamedKey::Super => return KeyCode::Meta,
            _ => {}
        }
    }
    let PhysicalKey::Code(c) = physical else { return KeyCode::Unknown };
    use WinitCode as W;
    match c {
        W::Digit0 | W::Numpad0 => KeyCode::Digit0,
        W::Digit1 | W::Numpad1 => KeyCode::Digit1,
        W::Digit2 | W::Numpad2 => KeyCode::Digit2,
        W::Digit3 | W::Numpad3 => KeyCode::Digit3,
        W::Digit4 | W::Numpad4 => KeyCode::Digit4,
        W::Digit5 | W::Numpad5 => KeyCode::Digit5,
        W::Digit6 | W::Numpad6 => KeyCode::Digit6,
        W::Digit7 | W::Numpad7 => KeyCode::Digit7,
        W::Digit8 | W::Numpad8 => KeyCode::Digit8,
        W::Digit9 | W::Numpad9 => KeyCode::Digit9,
        W::F1 => KeyCode::F1,
        W::F2 => KeyCode::F2,
        W::F3 => KeyCode::F3,
        W::F4 => KeyCode::F4,
        W::F5 => KeyCode::F5,
        W::F6 => KeyCode::F6,
        W::F7 => KeyCode::F7,
        W::F8 => KeyCode::F8,
        W::F9 => KeyCode::F9,
        W::F10 => KeyCode::F10,
        W::F11 => KeyCode::F11,
        W::F12 => KeyCode::F12,
        W::Minus => KeyCode::Minus,
        W::Equal => KeyCode::Equals,
        W::Comma => KeyCode::Comma,
        W::Period => KeyCode::Period,
        W::Slash => KeyCode::Slash,
        W::Semicolon => KeyCode::Semicolon,
        W::Quote => KeyCode::Quote,
        W::Backslash => KeyCode::Backslash,
        W::BracketLeft => KeyCode::OpenBracket,
        W::BracketRight => KeyCode::CloseBracket,
        W::Backquote => KeyCode::BackQuote,
        W::NumpadEnter => KeyCode::Enter,
        _ => KeyCode::Unknown,
    }
}

impl ApplicationHandler<()> for App {
    fn resumed(&mut self, event_loop: &ActiveEventLoop) {
        self.open_missing(event_loop);
    }

    fn user_event(&mut self, _: &ActiveEventLoop, _: ()) {
        // work from another thread (a 3D frame, a download): seen through `has_tasks`, run between pulses when the next one is not due
    }

    fn window_event(&mut self, event_loop: &ActiveEventLoop, key: WinitId, event: WindowEvent) {
        if !matches!(event, WindowEvent::RedrawRequested) {
            self.event_seen = true;
        }
        if matches!(event, WindowEvent::Focused(true) | WindowEvent::CursorEntered { .. }) {
            // the interface sounds' device, let go after a quiet while, opens before the first hover sound
            crate::ui_sounds::warm();
        }
        let Some(shown) = self.windows.get_mut(&key) else { return };
        let id = shown.id;
        let scale = shown.window.scale_factor();
        match event {
            WindowEvent::CloseRequested => self.ui.request_close(id),
            WindowEvent::RedrawRequested => self.draw(key),
            WindowEvent::Resized(PhysicalSize { width, height }) => {
                let maximized = shown.window.is_maximized();
                let minimized = shown.window.is_minimized().unwrap_or(false);
                let changed = self.ui.windows[id.0].maximized != maximized;
                self.ui.windows[id.0].maximized = maximized;
                if self.ui.windows[id.0].iconified != minimized {
                    self.ui.windows[id.0].iconified = minimized;
                    self.ui.notify_window(id, WindowProp::Iconified);
                }
                if width > 0 && height > 0 {
                    self.ui.set_window_size(id, width as f64 / scale, height as f64 / scale);
                    self.ui.windows[id.0].needs_paint = true;
                }
                if changed {
                    self.ui.notify_window(id, WindowProp::Maximized);
                }
            }
            WindowEvent::Moved(PhysicalPosition { x, y }) => {
                let w = &mut self.ui.windows[id.0];
                w.x = x as f64 / scale;
                w.y = y as f64 / scale;
                self.ui.notify_window(id, WindowProp::Position);
            }
            WindowEvent::ScaleFactorChanged { scale_factor, .. } => self.ui.set_window_scale(id, scale_factor),
            WindowEvent::Focused(f) => self.ui.window_focus_changed(id, f),
            WindowEvent::Occluded(false) => {
                self.ui.windows[id.0].needs_paint = true;
                if let Some(raster) = shown.raster.as_mut() {
                    raster.invalidate();
                }
            }
            WindowEvent::CursorMoved { position, .. } => {
                shown.pointer = (position.x / scale, position.y / scale);
                if let (Some(drag), Ok(at)) = (shown.resizing, shown.window.outer_position()) {
                    let at: LogicalPosition<f64> = at.to_logical(scale);
                    let spec = &self.ui.windows[id.0].spec;
                    let (x, y, w, h) = crate::manual_resize::bounds(&drag, (at.x + shown.pointer.0, at.y + shown.pointer.1), (spec.min_width, spec.min_height));
                    shown.window.set_outer_position(LogicalPosition::new(x, y));
                    let _ = shown.window.request_inner_size(LogicalSize::new(w, h));
                    return;
                }
                self.ui.pointer_moved(id, Some((position.x / scale, position.y / scale)));
            }
            WindowEvent::CursorLeft { .. } => self.ui.pointer_moved(id, None),
            WindowEvent::MouseInput { state, button, .. } => {
                let b = match button {
                    winit::event::MouseButton::Left => MouseButton::Primary,
                    winit::event::MouseButton::Right => MouseButton::Secondary,
                    winit::event::MouseButton::Middle => MouseButton::Middle,
                    _ => MouseButton::None,
                };
                if shown.resizing.is_some() && state == ElementState::Released {
                    shown.resizing = None;
                    return;
                }
                let mods = shown.mods;
                self.ui.pointer_button(id, b, state == ElementState::Pressed, mods);
            }
            WindowEvent::MouseWheel { delta, .. } => {
                let (mut dx, mut dy, precise) = match delta {
                    MouseScrollDelta::LineDelta(x, y) => (x as f64 * LINE, y as f64 * LINE, false),
                    MouseScrollDelta::PixelDelta(p) => (p.x / scale, p.y / scale, true),
                };
                let mods = shown.mods;
                // Shift + wheel scrolls sideways
                if mods.shift && dx == 0.0 {
                    (dx, dy) = (dy, 0.0);
                }
                self.ui.pointer_scroll_with(id, dx, dy, mods, precise);
            }
            WindowEvent::ModifiersChanged(m) => {
                let s = m.state();
                shown.mods = Modifiers { shift: s.shift_key(), ctrl: s.control_key(), alt: s.alt_key(), meta: s.super_key() };
            }
            WindowEvent::KeyboardInput { event, .. } => {
                let mods = shown.mods;
                let down = event.state == ElementState::Pressed;
                let code = key_code(event.physical_key, &event.logical_key);
                self.ui.key_event(id, code, down, mods);
                if down && !mods.ctrl && !mods.meta {
                    if let Some(text) = event.text.as_ref().filter(|t| t.chars().all(|c| !c.is_control())) {
                        self.ui.text_typed(id, text);
                    }
                }
            }
            WindowEvent::Ime(ime) => match ime {
                Ime::Commit(text) => {
                    if let Some(f) = self.ui.focus_owner(id) {
                        self.ui.set_preedit(f, "");
                    }
                    self.ui.text_typed(id, &text);
                }
                Ime::Preedit(text, _) => {
                    if let Some(f) = self.ui.focus_owner(id) {
                        self.ui.set_preedit(f, &text);
                    }
                }
                _ => {}
            },
            WindowEvent::HoveredFile(path) => {
                shown.hovered_files.push(path);
            }
            WindowEvent::HoveredFileCancelled => {
                let was_over = !shown.hovered_files.is_empty();
                shown.hovered_files.clear();
                if was_over {
                    self.ui.files_hover_cancelled(id);
                }
            }
            WindowEvent::DroppedFile(path) => shown.dropped_files.push(path),
            _ => {}
        }
        let _ = event_loop;
    }

    fn about_to_wait(&mut self, event_loop: &ActiveEventLoop) {
        // only slow decorations move and nothing else happened: the next pulse is not due yet, so the loop does not
        // spin on the vsync of a repaint nobody needs (30 pictures a second instead of 60)
        if !std::mem::take(&mut self.event_seen) && self.smoke.is_none() {
            let now = Instant::now();
            if let Some(due) = self.next_pulse.filter(|t| *t > now) {
                let mut waiting = self.deadline.is_some_and(|d| d <= now + Duration::from_millis(1)) || self.windows.values().any(|w| self.ui.needs_paint(w.id));
                if !waiting && self.ui.has_tasks() {
                    // only queued work while a paced decoration's pulse is close: run it without an animation step, draw what
                    // it changed, keep the pulse's beat. Otherwise (a far pulse, software windows) a full pulse as before.
                    let near = due <= now + Duration::from_millis(40);
                    if !near || self.windows.values().any(|w| w.raster.is_some()) {
                        waiting = true;
                    } else {
                        self.ui.run_between_pulses();
                        self.open_missing(event_loop);
                        self.sync(event_loop);
                        if let Some(d) = self.ui.take_deadline() {
                            self.deadline = Some(self.deadline.map_or(d, |old| old.min(d)));
                        }
                        waiting = self.ui.has_tasks() || self.deadline.is_some_and(|d| d <= now + Duration::from_millis(1));
                    }
                    if !waiting {
                        for shown in self.windows.values() {
                            if self.ui.needs_paint(shown.id) {
                                shown.window.request_redraw();
                            }
                        }
                    }
                }
                if !waiting {
                    event_loop.set_control_flow(ControlFlow::WaitUntil(self.deadline.map_or(due, |d| d.min(due))));
                    return;
                }
            }
        }
        // one drop gesture arrives as one event per file
        let drags: Vec<(WindowId, Vec<PathBuf>, Vec<PathBuf>)> = self
            .windows
            .values_mut()
            .map(|w| (w.id, w.hovered_files.clone(), std::mem::take(&mut w.dropped_files)))
            .collect();
        for (id, hovered, dropped) in drags {
            if !dropped.is_empty() {
                self.ui.files_dropped(id, dropped);
                for w in self.windows.values_mut().filter(|w| w.id == id) {
                    w.hovered_files.clear();
                }
            } else if !hovered.is_empty() {
                self.ui.files_hover(id, hovered);
            }
        }
        if self.deadline.is_some_and(|d| d <= Instant::now()) {
            self.deadline = None;
        }
        let pulse_began = Instant::now();
        let active = self.ui.pulse(None);
        if crate::perf::enabled() && pulse_began.elapsed() > Duration::from_micros(500) {
            crate::perf::mark(format!("pulse {}", pulse_began.elapsed().as_micros()));
        }
        if let Some(smoke) = &mut self.smoke {
            let age = smoke.started.elapsed();
            if smoke.shot.is_none() && age > smoke_after() {
                // force one frame to photograph
                for w in &mut self.ui.windows {
                    w.needs_paint = true;
                }
            }
            if age > smoke_after() + Duration::from_millis(2100) {
                let idle = smoke.frames.saturating_sub(smoke.shot.unwrap_or(0));
                let memory = std::fs::read_to_string("/proc/self/status").unwrap_or_default();
                let rss: Vec<&str> = memory.lines().filter(|l| l.starts_with("VmRSS") || l.starts_with("VmHWM")).collect();
                let size = self.windows.values().next().map(|w| (w.window.inner_size().width, w.window.inner_size().height, w.window.scale_factor()));
                let report = format!("frames until screenshot: {:?}\nframes in the 2 idle seconds after it: {idle}\nwindow: {size:?}\n{}\n", smoke.shot, rss.join("\n"));
                let _ = std::fs::write(smoke.dir.join("smoke.txt"), report);
                event_loop.exit();
                return;
            }
        }
        self.open_missing(event_loop);
        self.sync(event_loop);
        if TRIM_GPU.load(std::sync::atomic::Ordering::Relaxed) {
            // one more frame, then the purge (see `paint`)
            for w in &mut self.ui.windows {
                w.needs_paint = true;
            }
        }
        let mut painting = false;
        let mut next: Option<Instant> = self.ui.take_deadline();
        let now = Instant::now();
        for shown in self.windows.values() {
            let animated = self.ui.next_repaint_in(shown.id);
            let timer_due = self.deadline.is_none() && animated.is_some();
            if self.ui.needs_paint(shown.id) {
                // no vsync to wait on without OpenGL: software frames are spaced by hand (60 per second at most)
                let pause = shown.raster.as_ref().and_then(|_| shown.last_frame).map(|t| SOFTWARE_FRAME.saturating_sub(t.elapsed())).filter(|d| !d.is_zero());
                match pause {
                    Some(d) => next = Some(next.map_or(now + d, |n| n.min(now + d))),
                    None => {
                        shown.window.request_redraw();
                        painting = true;
                    }
                }
            } else if let Some(wait) = animated {
                if timer_due {
                    let at = now + wait;
                    next = Some(next.map_or(at, |n| n.min(at)));
                }
            }
        }
        if let Some(n) = next {
            self.deadline = Some(self.deadline.map_or(n, |d| d.min(n)));
        }
        // a due deadline means something on screen changes by itself (caret, GIF frame, tooltip)
        if let Some(d) = self.deadline {
            if d <= now + Duration::from_millis(1) {
                for shown in self.windows.values() {
                    self.ui.windows[shown.id.0].needs_paint = true;
                }
            }
        }
        let slow = self.ui.wake_after().filter(|d| d.as_secs_f64() * 1000.0 >= crate::anim::SLOW_BEAT_MS);
        self.next_pulse = if active { slow.map(|d| now + d - Duration::from_millis(2)) } else { None };
        // the self-test wakes up on its own, without asking for frames
        let smoke_wake = self.smoke.as_ref().map(|_| now + Duration::from_millis(100));
        event_loop.set_control_flow(if painting {
            ControlFlow::Wait
        } else if let (Some(w), None, false) = (smoke_wake, self.deadline, active) {
            ControlFlow::WaitUntil(w)
        } else if active {
            ControlFlow::WaitUntil(now + self.ui.wake_after().unwrap_or(Duration::from_millis(16)).max(Duration::from_millis(1)))
        } else if let Some(d) = self.deadline {
            ControlFlow::WaitUntil(d)
        } else {
            ControlFlow::Wait
        });
    }

    fn new_events(&mut self, _: &ActiveEventLoop, cause: winit::event::StartCause) {
        if let winit::event::StartCause::ResumeTimeReached { .. } = cause {
            if !self.deadline.is_some_and(|d| d <= Instant::now() + Duration::from_millis(1)) {
                return;
            }
            for shown in self.windows.values() {
                if self.ui.next_repaint_in(shown.id).is_some() {
                    self.ui.windows[shown.id.0].needs_paint = true;
                }
            }
            self.deadline = None;
        }
    }
}

/// JavaFX keeps running when a handler throws: the exception goes to the thread's uncaught-exception handler (here the
/// panic hook, which logs it and offers the "Something went wrong" card) and the next event is handled as usual.
/// Every entry the window loop calls into the UI goes through here, so a panic in a click handler, a timer, a queued
/// job or a repaint ends that one call, not the launcher.
struct Guarded(App);

/// How many panics in a row (within a few seconds) are survived before the program gives up: a handler that panics on
/// every frame would otherwise spin forever.
const PANIC_BURST: usize = 100;

fn guard(what: &str, step: impl FnOnce()) -> bool {
    thread_local! {
        static RECENT: std::cell::RefCell<Vec<Instant>> = const { std::cell::RefCell::new(Vec::new()) };
    }
    let Err(payload) = std::panic::catch_unwind(std::panic::AssertUnwindSafe(step)) else { return true };
    let burst = RECENT.with(|r| {
        let mut r = r.borrow_mut();
        let now = Instant::now();
        r.retain(|t| now.duration_since(*t) < Duration::from_secs(5));
        r.push(now);
        r.len()
    });
    eprintln!("[ui] a panic in {what} was caught; the launcher keeps running ({burst} in the last 5 s)");
    if burst > PANIC_BURST {
        std::panic::resume_unwind(payload);
    }
    false
}

impl ApplicationHandler<()> for Guarded {
    fn resumed(&mut self, event_loop: &ActiveEventLoop) {
        guard("resumed", || self.0.resumed(event_loop));
    }

    fn user_event(&mut self, event_loop: &ActiveEventLoop, event: ()) {
        guard("user_event", || self.0.user_event(event_loop, event));
    }

    fn window_event(&mut self, event_loop: &ActiveEventLoop, key: WinitId, event: WindowEvent) {
        guard("window_event", || self.0.window_event(event_loop, key, event));
    }

    fn about_to_wait(&mut self, event_loop: &ActiveEventLoop) {
        if !guard("about_to_wait", || self.0.about_to_wait(event_loop)) {
            // the rest of the step did not run: look again soon instead of waiting for input
            event_loop.set_control_flow(ControlFlow::WaitUntil(Instant::now() + Duration::from_millis(16)));
        }
    }

    fn new_events(&mut self, event_loop: &ActiveEventLoop, cause: winit::event::StartCause) {
        guard("new_events", || self.0.new_events(event_loop, cause));
    }

    /// macOS: Cmd+Q and the Dock's "Quit" end the process from inside winit's loop, so nothing after `run` would run
    /// (the parked game would stay, the window place would be lost): the shutdown work runs here instead, behind
    /// hidden windows. Elsewhere `run` returns and the caller runs it.
    fn exiting(&mut self, _: &ActiveEventLoop) {
        if cfg!(target_os = "macos") {
            for shown in self.0.windows.values() {
                shown.window.set_visible(false);
            }
            run_exit_hook();
        }
    }
}

thread_local! {
    static EXIT_HOOK: std::cell::RefCell<Option<Box<dyn FnOnce()>>> = const { std::cell::RefCell::new(None) };
}

/// What `Application.stop` does: runs once, when the launcher ends - after `run` returns, or (macOS) when the system
/// quits the application from inside the loop. Main thread only.
pub fn on_exit(hook: impl FnOnce() + 'static) {
    EXIT_HOOK.with(|h| *h.borrow_mut() = Some(Box::new(hook)));
}

/// Runs the hook of `on_exit` unless it already ran.
pub fn run_exit_hook() {
    if let Some(hook) = EXIT_HOOK.with(|h| h.borrow_mut().take()) {
        hook();
    }
}
