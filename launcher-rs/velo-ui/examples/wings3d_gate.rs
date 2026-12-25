//! Wings render gate, Rust side: `skin3d::create_wings_showcase` for every pair, as gate/ui/DumpWings3D.java.
//! usage: wings3d_gate <wings work dir> <list.txt> <skin.png> <out dir>

use std::path::Path;
use std::sync::Arc;

use velo_ui::prelude::*;
use velo_ui::scene3d::RenderParams;
use velo_ui::skin3d;

fn main() {
    std::env::set_var("VELO_UI_HEADLESS", "1");
    let a: Vec<String> = std::env::args().collect();
    let work = Path::new(&a[1]);
    let out = Path::new(&a[4]);
    std::fs::create_dir_all(out).unwrap();
    let mut env = velo_core::env::Env::new("0".into(), false, work.join("res"), "/usr/lib/jvm/java-25-amazon-corretto".into());
    env.root = work.join("home/.velo-client");
    let env = Arc::new(env);
    let skin = std::fs::read(&a[3]).expect("skin");
    for line in std::fs::read_to_string(&a[2]).unwrap().lines() {
        let mut parts = line.split(' ');
        let id = parts.next().unwrap().to_string();
        let color: i32 = parts.next().map_or(0, |c| c.parse().unwrap());
        let name = if color != 0 { format!("{id}_c{color}") } else { id.clone() };
        let mut ui = Ui::new();
        let pick = id.clone();
        let node = skin3d::create_wings_showcase(&mut ui, &env, &skin, false, move |ui, wings| {
            if color != 0 {
                wings.settings(Some(velo_core::data::wings::Settings { scale: 1.15, offset_y: 0.05, offset_z: 0.02, spread: 18.0, flap_speed: 1.0, flap_strength: 1.0, color }));
            }
            wings.show(ui, Some(&pick));
        })
        .expect("viewer");
        let root = ui.stack(&[node]);
        let _win = ui.offscreen(root, 360.0, 420.0);
        ui.layout();
        let viewer = skin3d::viewer(&ui, node).unwrap();
        let start = std::time::Instant::now();
        let s = viewer.view.state.borrow();
        let frame = s.scene.render(s.root, &RenderParams { width: 360.0, height: 420.0, scale: 1.0, camera: s.camera, fill: s.fill, antialiasing: true });
        println!("{name}: {:.1} ms", start.elapsed().as_secs_f64() * 1000.0);
        let raw: Vec<u8> = frame.argb.iter().flat_map(|p| p.to_be_bytes()).collect();
        std::fs::write(out.join(format!("{name}.raw")), raw).unwrap();
        std::fs::write(out.join(format!("{name}.png")), frame.to_image().unwrap().encode_png().unwrap()).unwrap();
    }
}
