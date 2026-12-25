use crate::scene::{self, Assets, Glass};
use glutin::config::ConfigTemplateBuilder;
use glutin::context::{ContextApi, ContextAttributesBuilder, PossiblyCurrentContext, Version};
use glutin::display::GetGlDisplay;
use glutin::prelude::*;
use glutin::surface::{Surface, SwapInterval, WindowSurface};
use glutin_winit::{DisplayBuilder, GlWindow};
use raw_window_handle::HasWindowHandle;
use skia_safe::gpu::{self, gl::FramebufferInfo, SurfaceOrigin};
use skia_safe::ColorType;
use std::ffi::CString;
use std::num::NonZeroU32;
use std::time::Instant;
use winit::application::ApplicationHandler;
use winit::dpi::PhysicalSize;
use winit::event::WindowEvent;
use winit::event_loop::{ActiveEventLoop, EventLoop};
use winit::window::{Window, WindowId};

const FRAMES: usize = 600;

struct App {
    assets: Assets,
    png: String,
    started: Instant,
    done: bool,
}

impl ApplicationHandler for App {
    fn resumed(&mut self, event_loop: &ActiveEventLoop) {
        if !self.done {
            self.done = true;
            self.measure(event_loop);
        }
        event_loop.exit();
    }

    fn window_event(&mut self, event_loop: &ActiveEventLoop, _: WindowId, event: WindowEvent) {
        if matches!(event, WindowEvent::CloseRequested) {
            event_loop.exit();
        }
    }
}

impl App {
    fn measure(&mut self, event_loop: &ActiveEventLoop) {
        let attributes = Window::default_attributes()
            .with_title("Velo glass spike")
            .with_decorations(false)
            .with_inner_size(PhysicalSize::new(scene::W as u32, scene::H as u32));
        let (window, config) = DisplayBuilder::new()
            .with_window_attributes(Some(attributes))
            .build(event_loop, ConfigTemplateBuilder::new().with_alpha_size(8), |configs| {
                configs.min_by_key(|c| c.num_samples()).expect("no GL config")
            })
            .expect("window");
        let window = window.expect("window");
        let raw = window.window_handle().expect("handle").as_raw();
        let display = config.display();
        let context_attributes = ContextAttributesBuilder::new()
            .with_context_api(ContextApi::OpenGl(Some(Version::new(3, 3))))
            .build(Some(raw));
        let context = unsafe { display.create_context(&config, &context_attributes) }.expect("context");
        let surface_attributes = window.build_surface_attributes(Default::default()).expect("surface attributes");
        let gl_surface: Surface<WindowSurface> = unsafe { display.create_window_surface(&config, &surface_attributes) }.expect("surface");
        let context: PossiblyCurrentContext = context.make_current(&gl_surface).expect("current");
        // no vsync: we want the cost of a frame, not the screen's rate
        let _ = gl_surface.set_swap_interval(&context, SwapInterval::DontWait);

        let interface = gpu::gl::Interface::new_load_with(|name| display.get_proc_address(&CString::new(name).expect("name")))
            .expect("GL interface");
        let mut skia = gpu::direct_contexts::make_gl(interface, None).expect("skia GL context");
        let size = window.inner_size();
        let (w, h) = (NonZeroU32::new(size.width).expect("width").get() as i32, size.height as i32);
        let target = gpu::backend_render_targets::make_gl(
            (w, h),
            None,
            config.stencil_size() as usize,
            FramebufferInfo { fboid: 0, format: gpu::gl::Format::RGBA8.into(), ..Default::default() },
        );
        let mut surface = gpu::surfaces::wrap_backend_render_target(&mut skia, &target, SurfaceOrigin::BottomLeft, ColorType::RGBA8888, None, None)
            .expect("skia surface");

        println!("window {w}x{h}");
        let mut first = true;
        for (label, glass) in [("shared frosted picture", Glass::Frosted), ("live blur per panel", Glass::Live)] {
            let mut times = Vec::with_capacity(FRAMES);
            for i in 0..FRAMES + 60 {
                let begin = Instant::now();
                scene::draw(surface.canvas(), &self.assets, glass);
                skia.flush_submit_and_sync_cpu();
                // after the sync, so the time covers the GPU's work and not the compositor's pacing
                let took = begin.elapsed().as_secs_f64() * 1000.0;
                if i >= 60 {
                    times.push(took);
                }
                if first {
                    gl_surface.swap_buffers(&context).expect("swap");
                    println!("first frame presented {} ms after start", self.started.elapsed().as_millis());
                    first = false;
                }
            }
            times.sort_by(f64::total_cmp);
            println!("{label}: median {:.3} ms, 99th {:.3} ms", times[times.len() / 2], times[times.len() * 99 / 100]);
        }
        scene::draw(surface.canvas(), &self.assets, Glass::Frosted);
        skia.flush_submit_and_sync_cpu();
        let image = surface.image_snapshot();
        scene::save_png(&image, Some(&mut skia), &self.png);
        gl_surface.swap_buffers(&context).expect("swap");
        if let Ok(status) = std::fs::read_to_string("/proc/self/status") {
            for line in status.lines().filter(|l| l.starts_with("VmRSS") || l.starts_with("VmHWM")) {
                println!("{line}");
            }
        }
    }
}

pub fn run(assets: Assets, png: String, started: Instant) {
    let event_loop = EventLoop::new().expect("event loop");
    event_loop.run_app(&mut App { assets, png, started, done: false }).expect("run");
}
