//! How long a Home-shaped 3D frame takes: the idle player with cloak and wings, posed and rendered every pulse.
//! usage: scene3d_bench <wings work dir> <skin.png> <cape.png> [wings id] (run gate/ui/wings3d.sh first)

use std::path::Path;
use std::sync::Arc;

use velo_ui::prelude::*;
use velo_ui::skin3d;
use velo_ui::wings3d::Wings3D;

fn main() {
    std::env::set_var("VELO_UI_HEADLESS", "1");
    let a: Vec<String> = std::env::args().collect();
    let work = Path::new(&a[1]);
    let mut env = velo_core::env::Env::new("0".into(), false, work.join("res"), "/usr/lib/jvm/java-25-amazon-corretto".into());
    env.root = work.join("home/.velo-client");
    let env = Arc::new(env);
    let skin = std::fs::read(&a[2]).expect("skin");
    let mut cape = velo_core::data::gif_frames::decode(b"GIF89a\x01\x00\x01\x00\x80\x00\x00\x00\x00\x00\xff\xff\xff,\x00\x00\x00\x00\x01\x00\x01\x00\x00\x02\x02D\x01\x00;").unwrap().frames;
    let image = Image::from_path(Path::new(&a[3])).expect("cape");
    let rgba: Vec<u8> = image.argb_pixels().iter().flat_map(|p| [(p >> 16) as u8, (p >> 8) as u8, *p as u8, (p >> 24) as u8]).collect();
    cape[0].image = image::RgbaImage::from_raw(image.width() as u32, image.height() as u32, rgba).unwrap();
    for wings in a.get(4).map(|w| vec![w.clone()]).unwrap_or_else(|| ["", "angelic", "hellblade", "phoenix"].map(String::from).to_vec()) {
        for scale in [1.0, 1.5, 2.0] {
            let mut ui = Ui::new();
            let (env, pick) = (env.clone(), wings.clone());
            let node = skin3d::create_idle_viewer(
                &mut ui,
                &skin,
                false,
                Some(&cape),
                Some(Box::new(move |ui, view, model| {
                    if !pick.is_empty() {
                        Wings3D::new(ui, &env, view, model).show(ui, Some(&pick));
                    }
                })),
            )
            .expect("viewer");
            let root = ui.stack(&[node]);
            let win = ui.offscreen(root, 420.0, 640.0);
            ui.set_window_scale(win, scale);
            for _ in 0..10 {
                ui.pulse(Some(16.0));
            }
            // paced like the window loop; with VELO_3D_ASYNC=1 a pulse is only the UI thread's share of a frame
            let mut times: Vec<f64> = (0..120)
                .map(|_| {
                    let t = std::time::Instant::now();
                    ui.pulse(Some(16.0));
                    let took = t.elapsed();
                    std::thread::sleep(std::time::Duration::from_millis(16).saturating_sub(took));
                    took.as_secs_f64() * 1000.0
                })
                .collect();
            times.sort_by(f64::total_cmp);
            println!("idle player 420x640 + cloak + wings '{wings}' at scale {scale}: median {:.1} ms, p95 {:.1} ms", times[60], times[114]);
        }
    }
}
