//! Emote previews with elbows and knees: renders the 3D emote viewer's scene and the flat figure at a few moments of
//! each named emote (a `.vemote.json` of the seed). usage: emote_bend_gate <skin.png> <out dir> <emote json>... (frames
//! at 0, 25, 50 and 75 percent of the loop)

use std::path::Path;

use velo_canvas::{Canvas, Color};
use velo_ui::emote_figure::{self, Sprites};

fn save(out: &Path, name: &str, w: usize, h: usize, argb: &[u32]) {
    let image = velo_ui::image::Image::from_argb_premul(w, h, argb).unwrap();
    std::fs::write(out.join(format!("{name}.png")), image.encode_png().unwrap()).unwrap();
}

fn main() {
    std::env::set_var("VELO_UI_HEADLESS", "1");
    let a: Vec<String> = std::env::args().collect();
    let (skin, out) = (std::fs::read(&a[1]).unwrap(), Path::new(&a[2]));
    std::fs::create_dir_all(out).unwrap();
    for file in &a[3..] {
        let json: serde_json::Value = serde_json::from_slice(&std::fs::read(file).unwrap()).unwrap();
        let id = Path::new(file).file_name().unwrap().to_str().unwrap().split('.').next().unwrap().to_string();
        let anim = velo_core::data::emotes::parse(&id, &json).unwrap();
        println!("{id}: {} frames, bends {}", anim.frame_count, !anim.bends.is_empty());
        if std::env::var_os("EMOTE_LIVE").is_some() {
            live(&skin, &anim, out, &id);
        }
        for (k, f) in [0.0, 0.25, 0.5, 0.75].into_iter().enumerate() {
            let t = anim.duration() * f;
            for (name, yaw) in [("a", 20.0), ("b", 160.0)] {
                let (w, h, px) = velo_ui::skin3d::emote_still(&skin, false, &anim, t, yaw, (200.0, 300.0)).unwrap();
                save(out, &format!("{id}_{k}{name}"), w, h, &px);
            }
            let mut canvas = Canvas::new(200.0, 220.0);
            if let Some(mut g) = canvas.graphics() {
                emote_figure::draw(&mut g, 200.0, 220.0, Some(&anim), Color::web("#8b7cf6"), t, &mut Sprites::default());
            }
            let image = velo_ui::image::Image::from_skia(canvas.image().unwrap());
            std::fs::write(out.join(format!("{id}_{k}flat.png")), image.encode_png().unwrap()).unwrap();
        }
    }
}

/// The real viewers (their timers, not a hand-made still): the emote viewer of the Store / Locker and the idle viewer of
/// Home playing the emote, pulsed for a few seconds; a frame of each is saved.
fn live(skin: &[u8], anim: &velo_core::data::emotes::Animation, out: &Path, id: &str) {
    use std::sync::Arc;
    use velo_ui::prelude::*;
    let anim = Arc::new(anim.clone());
    let mut ui = Ui::new();
    let a = anim.clone();
    let viewer = velo_ui::skin3d::create_emote_viewer(&mut ui, skin, false, move || Some(a.clone())).unwrap();
    let idle = velo_ui::skin3d::create_idle_viewer(&mut ui, skin, false, None, None).unwrap();
    velo_ui::skin3d::IdleControl::of(&ui, idle).unwrap().play_emote(anim.clone());
    for n in [viewer, idle] {
        ui.set_style(n, "-fx-pref-width: 340; -fx-pref-height: 460; -fx-min-width: 340; -fx-min-height: 460;");
    }
    let root = ui.hbox(0.0, &[viewer, idle]);
    let win = ui.offscreen(root, 700.0, 460.0);
    let start = std::time::Instant::now();
    for k in 0..4 {
        for _ in 0..30 {
            ui.pulse(Some(16.0));
            std::thread::sleep(std::time::Duration::from_millis(16));
        }
        ui.save_png(win, &out.join(format!("{id}_live{k}.png"))).unwrap();
    }
    println!("{id}: live viewers ran {:.1} s", start.elapsed().as_secs_f64());
}
