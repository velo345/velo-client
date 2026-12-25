//! 3D engine gate, Rust side: builds the scenes of gate/ui/corpus/scene3d.json (same file as Dump3D.java) and writes
//! a PNG each. usage: scene3d_gate <corpus.json> <out dir> [scene name]
//! `VELO_3D_GATE_GPU=1`: draw through the GPU path (`scene3d::gpu`) on a windowless EGL context instead of the CPU rasteriser.

use std::sync::Arc;

use serde_json::Value;
use velo_ui::color::Rgba;
use velo_ui::scene3d::*;

fn color(s: &str) -> Rgba {
    Rgba::web(s)
}

fn vec3(v: &Value) -> Vec<f64> {
    v.as_array().map(|a| a.iter().filter_map(|x| x.as_f64()).collect()).unwrap_or_default()
}

fn axis(a: &str) -> V3 {
    match a {
        "x" => [1.0, 0.0, 0.0],
        "y" => [0.0, 1.0, 0.0],
        _ => [0.0, 0.0, 1.0],
    }
}

fn texture(spec: &str) -> Arc<Texture> {
    let p: Vec<&str> = spec.split(':').collect();
    let size: usize = p[1].parse().unwrap();
    let cell: usize = p[2].parse().unwrap();
    let (a, b) = (color(p[3]).bytes(), color(p[4]).bytes());
    let argb = |c: [u8; 4]| (c[3] as u32) << 24 | (c[0] as u32) << 16 | (c[1] as u32) << 8 | c[2] as u32;
    let mut px = Vec::new();
    for y in 0..size {
        for x in 0..size {
            let first = if p[0] == "checker" { (x / cell + y / cell) % 2 == 0 } else { (x / cell) % 2 == 0 };
            px.push(argb(if first { a } else { b }));
        }
    }
    Texture::from_argb(size, size, &px)
}

fn material(m: &Value) -> Material {
    let mut r = Material::default();
    if let Some(c) = m["diffuse"].as_str() {
        r.diffuse_color = color(c);
    }
    if let Some(t) = m["map"].as_str() {
        r.diffuse_map = Some(texture(t));
    }
    if let Some(c) = m["spec"].as_str() {
        r.specular_color = Some(color(c));
    }
    if let Some(p) = m["power"].as_f64() {
        r.specular_power = p;
    }
    if let Some(t) = m["illum"].as_str() {
        r.self_illum_map = Some(texture(t));
    }
    r
}

fn build(s: &mut Scene3D, o: &Value, cam: &mut Option<N3>) -> N3 {
    let t = o["t"].as_str().unwrap();
    let num = |k: &str, d: f64| o[k].as_f64().unwrap_or(d);
    let n = match t {
        "box" => {
            let m = s.add_material(material(&o["mat"]));
            s.cuboid(num("w", 1.0), num("h", 1.0), num("d", 1.0), m)
        }
        "sphere" => {
            let m = s.add_material(material(&o["mat"]));
            s.sphere(num("r", 1.0), m)
        }
        "mesh" => {
            let mut mesh = Mesh::new();
            mesh.points = vec3(&o["points"]).iter().map(|v| *v as f32).collect();
            mesh.tex_coords = vec3(&o["tex"]).iter().map(|v| *v as f32).collect();
            mesh.faces = vec3(&o["faces"]).iter().map(|v| *v as i32).collect();
            mesh.smoothing = vec3(&o["smooth"]).iter().map(|v| *v as i32).collect();
            let id = s.add_mesh(mesh);
            let m = s.add_material(material(&o["mat"]));
            let n = s.mesh_view(id, m);
            s.set_cull_face(n, match o["cull"].as_str().unwrap_or("back") {
                "none" => CullFace::None,
                "front" => CullFace::Front,
                _ => CullFace::Back,
            });
            n
        }
        "ambient" => s.ambient_light(color(o["color"].as_str().unwrap())),
        "point" => s.point_light(color(o["color"].as_str().unwrap())),
        "camera" => {
            let c = s.camera(num("fov", 30.0), num("near", 0.1), num("far", 1000.0));
            cam.get_or_insert(c);
            c
        }
        _ => {
            let g = s.group();
            for c in o["children"].as_array().cloned().unwrap_or_default() {
                let k = build(s, &c, cam);
                s.add_child(g, k);
            }
            g
        }
    };
    if o["translate"].is_array() {
        let v = vec3(&o["translate"]);
        s.set_translate(n, v[0], v[1], v[2]);
    }
    if let Some(a) = o["rotate"].as_f64() {
        s.set_rotate(n, a);
        if let Some(ax) = o["axis"].as_str() {
            s.set_rotation_axis(n, axis(ax));
        }
    }
    if o["scale"].is_array() {
        let v = vec3(&o["scale"]);
        s.set_scale(n, v[0], v[1], v[2]);
    }
    for tr in o["transforms"].as_array().cloned().unwrap_or_default() {
        let t = match tr["k"].as_str().unwrap() {
            "rotate" => {
                let p = if tr["pivot"].is_array() { vec3(&tr["pivot"]) } else { vec![0.0; 3] };
                Transform::Rotate { angle: tr["a"].as_f64().unwrap(), pivot: [p[0], p[1], p[2]], axis: axis(tr["axis"].as_str().unwrap()) }
            }
            "translate" => {
                let v = vec3(&tr["v"]);
                Transform::Translate([v[0], v[1], v[2]])
            }
            _ => {
                let v = vec3(&tr["v"]);
                Transform::Scale { factors: [v[0], v[1], v[2]], pivot: [0.0; 3] }
            }
        };
        s.add_transform(n, t);
    }
    n
}

/// A windowless GL context (EGL device platform, no surface) with Skia on it, for the GPU path.
struct Gpu {
    ctx: velo_ui::skia::gpu::DirectContext,
    _context: glutin::api::egl::context::PossiblyCurrentContext,
}

fn gpu() -> Option<Gpu> {
    use glutin::api::egl;
    use glutin::config::{ConfigSurfaceTypes, ConfigTemplateBuilder};
    use glutin::context::{ContextApi, ContextAttributesBuilder, Version};
    use glutin::prelude::*;
    std::env::var_os("VELO_3D_GATE_GPU")?;
    let device = egl::device::Device::query_devices().expect("EGL devices").next().expect("an EGL device");
    // SAFETY: no native display handle is passed
    let display = unsafe { egl::display::Display::with_device(&device, None) }.expect("EGL display");
    // SAFETY: the display lives as long as the process
    let config = unsafe { display.find_configs(ConfigTemplateBuilder::new().with_surface_type(ConfigSurfaceTypes::empty()).build()) }.expect("configs").next().expect("a config");
    let attrs = ContextAttributesBuilder::new().with_context_api(ContextApi::OpenGl(Some(Version::new(3, 3)))).build(None);
    // SAFETY: as above
    let context = unsafe { display.create_context(&config, &attrs) }.expect("context").make_current_surfaceless().expect("current");
    let get = |name: &str| display.get_proc_address(&std::ffi::CString::new(name).unwrap());
    let interface = velo_ui::skia::gpu::gl::Interface::new_load_with(|name| if name == "eglGetCurrentDisplay" { std::ptr::null() } else { get(name) }).expect("interface");
    let ctx = velo_ui::skia::gpu::direct_contexts::make_gl(interface, None).expect("skia");
    velo_ui::scene3d::gpu::init(&mut |name: &str| get(name));
    eprintln!("3D through the GPU path");
    Some(Gpu { ctx, _context: context })
}

fn render(gpu: &mut Option<Gpu>, s: &Scene3D, root: N3, p: &RenderParams) -> Frame {
    let Some(g) = gpu else { return s.render(root, p) };
    let job = s.prepare(root, p);
    let (w, h) = job.size();
    let mut surface = None;
    let image = velo_ui::scene3d::gpu::render(&mut g.ctx, &job, &mut surface).expect("gpu frame");
    g.ctx.reset(None);
    let info = velo_ui::skia::ImageInfo::new((w as i32, h as i32), velo_ui::skia::ColorType::BGRA8888, velo_ui::skia::AlphaType::Premul, None);
    let mut bytes = vec![0u8; w * h * 4];
    assert!(image.read_pixels_with_context(&mut g.ctx, &info, &mut bytes, w * 4, (0, 0), velo_ui::skia::image::CachingHint::Disallow));
    let argb = bytes.chunks_exact(4).map(|c| u32::from_be_bytes([c[3], c[2], c[1], c[0]])).collect();
    Frame { w, h, argb }
}

fn builtin_present(gpu: &mut Option<Gpu>, out: &std::path::Path, name: &str, sc: &Value) {
    std::env::set_var("VELO_UI_HEADLESS", "1");
    let b = &sc["builtin"];
    let mut ui = velo_ui::prelude::Ui::new();
    let present = velo_ui::present3d::Present3D::new(&mut ui);
    let f = |k: &str| b[k].as_f64().unwrap();
    present.set_spin(&mut ui, f("spin"));
    present.set_tilt(&mut ui, f("tilt"));
    present.set_gift_y(&mut ui, f("gift_y"));
    let sc3 = vec3(&b["scale"]);
    present.set_gift_scale(&mut ui, sc3[0], sc3[1], sc3[2]);
    let lid = vec3(&b["lid"]);
    present.set_lid(&mut ui, lid[0], lid[1], lid[2]);
    let s = present.view.state.borrow();
    let frame = render(gpu, &s.scene, s.root, &RenderParams { width: 320.0, height: 320.0, scale: 1.0, camera: s.camera, fill: Rgba::TRANSPARENT, antialiasing: true });
    let raw: Vec<u8> = frame.argb.iter().flat_map(|p| p.to_be_bytes()).collect();
    std::fs::write(out.join(format!("{name}.raw")), raw).unwrap();
    std::fs::write(out.join(format!("{name}.png")), frame.to_image().unwrap().encode_png().unwrap()).unwrap();
    over_file(out, name, &frame);
}

/// The on-screen path: the picture drawn by Skia over an opaque background.
fn over_file(out: &std::path::Path, name: &str, frame: &velo_ui::scene3d::Frame) {
    let (w, h) = (frame.w as i32, frame.h as i32);
    let mut surface = velo_ui::skia::surfaces::raster_n32_premul((w, h)).expect("surface");
    surface.canvas().clear(velo_ui::skia::Color::from_rgb(0x10, 0x20, 0x30));
    surface.canvas().draw_image(frame.to_image().expect("image").skia(), (0, 0), None);
    let info = velo_ui::skia::ImageInfo::new((w, h), velo_ui::skia::ColorType::BGRA8888, velo_ui::skia::AlphaType::Premul, None);
    let mut bytes = vec![0u8; (w * h * 4) as usize];
    assert!(surface.read_pixels(&info, &mut bytes, (w * 4) as usize, (0, 0)));
    let over: Vec<u8> = bytes.chunks_exact(4).flat_map(|c| [c[3], c[2], c[1], c[0]]).collect();
    std::fs::write(out.join(format!("{name}_over.raw")), over).unwrap();
}

fn main() {
    let a: Vec<String> = std::env::args().collect();
    let corpus: Value = serde_json::from_slice(&std::fs::read(&a[1]).expect("corpus")).expect("json");
    let out = std::path::Path::new(&a[2]);
    std::fs::create_dir_all(out).unwrap();
    let mut gpu = gpu();
    for sc in corpus["scenes"].as_array().unwrap() {
        let name = sc["name"].as_str().unwrap();
        if let Some(only) = a.get(3) {
            if only != name {
                continue;
            }
        }
        if sc["builtin"]["kind"] == "present" {
            builtin_present(&mut gpu, &out, name, sc);
            continue;
        }
        let mut s = Scene3D::new();
        let root = s.group();
        let mut cam = None;
        for n in sc["nodes"].as_array().unwrap() {
            let k = build(&mut s, n, &mut cam);
            s.add_child(root, k);
        }
        let fill = sc["fill"].as_str().map(color).unwrap_or(Rgba::TRANSPARENT);
        let t = std::time::Instant::now();
        let frame = render(
            &mut gpu,
            &s,
            root,
            &RenderParams { width: sc["w"].as_f64().unwrap(), height: sc["h"].as_f64().unwrap(), scale: 1.0, camera: cam.unwrap(), fill, antialiasing: sc["aa"].as_bool().unwrap_or(true) },
        );
        let ms = t.elapsed().as_secs_f64() * 1000.0;
        let raw: Vec<u8> = frame.argb.iter().flat_map(|p| p.to_be_bytes()).collect();
        std::fs::write(out.join(format!("{name}.raw")), raw).unwrap();
        // the on-screen path: the picture drawn by Skia over an opaque background, as a Canvas node draws it
        let (w, h) = (frame.w as i32, frame.h as i32);
        let mut surface = velo_ui::skia::surfaces::raster_n32_premul((w, h)).expect("surface");
        surface.canvas().clear(velo_ui::skia::Color::from_rgb(0x10, 0x20, 0x30));
        surface.canvas().draw_image(frame.to_image().expect("image").skia(), (0, 0), None);
        let info = velo_ui::skia::ImageInfo::new((w, h), velo_ui::skia::ColorType::BGRA8888, velo_ui::skia::AlphaType::Premul, None);
        let mut bytes = vec![0u8; (w * h * 4) as usize];
        assert!(surface.read_pixels(&info, &mut bytes, (w * 4) as usize, (0, 0)));
        let over: Vec<u8> = bytes.chunks_exact(4).flat_map(|c| [c[3], c[2], c[1], c[0]]).collect();
        std::fs::write(out.join(format!("{name}_over.raw")), over).unwrap();
        let png = frame.to_image().and_then(|i| i.encode_png()).expect("png");
        std::fs::write(out.join(format!("{name}.png")), png).unwrap();
        println!("{name}: {ms:.1} ms");
    }
}
