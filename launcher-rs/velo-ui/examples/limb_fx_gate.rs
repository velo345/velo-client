//! The hand and foot effects drawn live on the 3D player of a viewer (aura_fx::attach_limbs), offscreen. usage:
//! limb_fx_gate <resources dir> <skin.png> <out dir>  (run with HOME pointing at an empty folder)

use std::path::Path;
use std::sync::Arc;

use velo_ui::prelude::*;
use velo_ui::skin3d;

fn main() {
    std::env::set_var("VELO_UI_HEADLESS", "1");
    let a: Vec<String> = std::env::args().collect();
    let out = Path::new(&a[3]);
    std::fs::create_dir_all(out).unwrap();
    let env = Arc::new(velo_core::env::Env::new("0".into(), false, a[1].clone().into(), "/usr/lib/jvm/java-25-amazon-corretto".into()));
    let skin = std::fs::read(&a[2]).unwrap();
    for (name, fx, yaw) in [
        ("shards", vec![("shards", -1)], 25.0),
        ("sparks", vec![("sparks", -1)], 25.0),
        ("runes", vec![("runes", 0xFF8800)], 25.0),
        ("dust", vec![("dust", -1)], 25.0),
        ("anklet", vec![("anklet", -1)], 25.0),
        ("heelwings", vec![("heelwings", -1)], 160.0),
        ("both", vec![("shards", -1), ("anklet", -1)], 25.0),
    ] {
        let mut ui = Ui::new();
        let viewer = skin3d::create_viewer_with(&mut ui, &skin, false, skin3d::Options { initial_yaw: yaw, interactive: true, ..Default::default() }).expect("viewer");
        let list: Vec<(String, i32)> = fx.iter().map(|(id, c)| (id.to_string(), *c)).collect();
        velo_ui::aura_fx::attach_limbs(&mut ui, &env, viewer, move || list.clone());
        let ticks = std::rc::Rc::new(std::cell::Cell::new(0u32));
        let t2 = ticks.clone();
        velo_ui::scene3d::view::while_shown(&mut ui, viewer, move |_, _| t2.set(t2.get() + 1));
        let root = ui.stack(&[viewer]);
        let win = ui.offscreen(root, 340.0, 420.0);
        for k in 0..3 {
            for _ in 0..24 {
                ui.pulse(Some(16.0));
                std::thread::sleep(std::time::Duration::from_millis(16));
            }
            ui.save_png(win, &out.join(format!("{name}_{k}.png"))).expect("png");
        }
        // a long run: the colours must still be the effect's own at the end (the palette is rebuilt every frame)
        for _ in 0..300 {
            ui.pulse(Some(16.0));
            std::thread::sleep(std::time::Duration::from_millis(5));
        }
        ui.save_png(win, &out.join(format!("{name}_late.png"))).expect("png");
        println!("{name}: ticks {}", ticks.get());
    }
}
