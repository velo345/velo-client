//! The 3D player gate, Rust side: the viewers of `skin3d` in an offscreen window on the inputs DumpSkin3D.java wrote,
//! premultiplied pixels raw plus PNG. usage: skin3d_gate <java out dir> <rust out dir>

use std::path::Path;

use velo_core::data::gif_frames::{self, Frame};
use velo_ui::prelude::*;
use velo_ui::scene3d::RenderParams;
use velo_ui::skin3d;

fn frame(path: &Path) -> Frame {
    let image = velo_ui::image::Image::from_path(path).expect("cape png");
    let (w, h) = (image.width() as u32, image.height() as u32);
    let rgba: Vec<u8> = image.argb_pixels().iter().flat_map(|p| [(p >> 16) as u8, (p >> 8) as u8, *p as u8, (p >> 24) as u8]).collect();
    // a one-frame GIF decode would quantise the colours: build the frame straight from the pixels
    let mut f = gif_frames::decode(TINY_GIF).expect("gif").frames.remove(0);
    f.image = FromRaw::from_raw(w, h, rgba).expect("pixels");
    f.delay_millis = 100;
    f
}

trait FromRaw: Sized {
    fn from_raw(w: u32, h: u32, data: Vec<u8>) -> Option<Self>;
}
impl FromRaw for image::RgbaImage {
    fn from_raw(w: u32, h: u32, data: Vec<u8>) -> Option<Self> {
        image::RgbaImage::from_raw(w, h, data)
    }
}

const TINY_GIF: &[u8] = b"GIF89a\x01\x00\x01\x00\x80\x00\x00\x00\x00\x00\xff\xff\xff!\xf9\x04\x00\x00\x00\x00\x00,\x00\x00\x00\x00\x01\x00\x01\x00\x00\x02\x02D\x01\x00;";

fn save(out: &Path, name: &str, w: usize, h: usize, argb: &[u32]) {
    let raw: Vec<u8> = argb.iter().flat_map(|p| p.to_be_bytes()).collect();
    std::fs::write(out.join(format!("{name}.raw")), raw).unwrap();
    let image = velo_ui::image::Image::from_argb_premul(w, h, argb).unwrap();
    std::fs::write(out.join(format!("{name}.png")), image.encode_png().unwrap()).unwrap();
}

fn shot(out: &Path, name: &str, w: f64, h: f64, make: impl FnOnce(&mut Ui) -> Option<NodeId>) {
    let mut ui = Ui::new();
    let node = make(&mut ui).expect("viewer");
    let root = ui.stack(&[node]);
    let _win = ui.offscreen(root, w, h);
    ui.layout();
    let viewer = skin3d::viewer(&ui, node).expect("viewer handle");
    let start = std::time::Instant::now();
    let s = viewer.view.state.borrow();
    let frame = s.scene.render(s.root, &RenderParams { width: ui.width(node), height: ui.height(node), scale: 1.0, camera: s.camera, fill: s.fill, antialiasing: true });
    println!("{name}: {}x{} in {:.1} ms", frame.w, frame.h, start.elapsed().as_secs_f64() * 1000.0);
    save(out, name, frame.w, frame.h, &frame.argb);
}

fn main() {
    std::env::set_var("VELO_UI_HEADLESS", "1");
    let a: Vec<String> = std::env::args().collect();
    let (java, out) = (Path::new(&a[1]), Path::new(&a[2]));
    std::fs::create_dir_all(out).unwrap();
    let read = |n: &str| std::fs::read(java.join("in").join(n)).expect(n);
    let (classic, hd, legacy) = (read("skin.png"), read("hd.png"), read("legacy.png"));
    let layout = [frame(&java.join("in/cape.png"))];
    let region = [frame(&java.join("in/region.png"))];
    let viewer = |png: &[u8], slim: bool, cape: Option<&[Frame]>, yaw: f64| {
        let (png, cape) = (png.to_vec(), cape.map(<[Frame]>::to_vec));
        move |ui: &mut Ui| skin3d::create_viewer_with(ui, &png, slim, skin3d::Options { cape: cape.as_deref(), initial_yaw: yaw, ..Default::default() })
    };
    shot(out, "front", 300.0, 420.0, viewer(&classic, false, None, 20.0));
    shot(out, "slim", 300.0, 420.0, viewer(&classic, true, None, 25.0));
    shot(out, "hd_side", 300.0, 420.0, viewer(&hd, false, None, 130.0));
    shot(out, "legacy", 220.0, 300.0, viewer(&legacy, false, None, 20.0));
    shot(out, "cape_back", 360.0, 480.0, viewer(&classic, false, Some(&layout), 150.0));
    shot(out, "cape_region", 200.0, 260.0, viewer(&classic, false, Some(&region), 180.0));
    shot(out, "front_large", 640.0, 900.0, viewer(&classic, false, None, 20.0));
    shot(out, "emote_rest", 300.0, 420.0, |ui| skin3d::create_emote_viewer(ui, &classic, false, || None));
    shot(out, "idle", 420.0, 640.0, |ui| skin3d::create_idle_viewer(ui, &classic, false, Some(&layout), None));
    skin3d::set_party_hat(true);
    shot(out, "idle_hat", 420.0, 640.0, |ui| skin3d::create_idle_viewer(ui, &classic, true, None, None));
    for (name, cape, w, h) in [("thumb", &layout[0], 120.0, 160.0), ("thumb_region", &region[0], 300.0, 380.0)] {
        let (s, root, camera) = skin3d::cape_thumbnail_scene(cape, w, h);
        let frame = s.render(root, &RenderParams { width: w, height: h, scale: 1.0, camera, fill: velo_ui::color::Rgba::TRANSPARENT, antialiasing: true });
        save(out, name, frame.w, frame.h, &frame.argb);
    }
}
