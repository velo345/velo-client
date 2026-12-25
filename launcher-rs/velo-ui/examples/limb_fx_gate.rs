//! The hand and foot effects drawn live on the 3D player of a viewer (aura_fx::attach_limbs), offscreen. usage:
//! limb_fx_gate <resources dir> <skin.png> <out dir> [slim 0|1] [names a,b] [width] [height] [camera z]  (run with HOME pointing at an empty folder)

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
    let slim = a.get(4).is_some_and(|v| v == "1");
    // optional: only these effect names (comma separated), the picture size and the camera distance
    let only: Option<Vec<String>> = a.get(5).filter(|v| !v.is_empty()).map(|v| v.split(',').map(str::to_string).collect());
    let (width, height): (f64, f64) = (a.get(6).and_then(|v| v.parse().ok()).unwrap_or(340.0), a.get(7).and_then(|v| v.parse().ok()).unwrap_or(420.0));
    let camera_z: Option<f64> = a.get(8).and_then(|v| v.parse().ok());
    let all: Vec<(String, Vec<(&str, i32)>, f64)> = vec![
        ("flamegloves".into(), vec![("flamegloves", -1)], 25.0),
        ("flamegloves_blue".into(), vec![("flamegloves", 0x3FA0FF)], 25.0),
        ("flamegloves_green".into(), vec![("flamegloves", 0x40E060)], 25.0),
        ("frostgloves".into(), vec![("frostgloves", -1)], 25.0),
        ("frostgloves_pink".into(), vec![("frostgloves", 0xFF6AD0)], 25.0),
        ("voltgloves".into(), vec![("voltgloves", -1)], 25.0),
        ("voltgloves_gold".into(), vec![("voltgloves", 0xFFC830)], 25.0),
        ("flameboots".into(), vec![("flameboots", -1)], 25.0),
        ("flameboots_green".into(), vec![("flameboots", 0x40E060)], 25.0),
        ("voidboots".into(), vec![("voidboots", -1)], 25.0),
        ("voidboots_red".into(), vec![("voidboots", 0xFF3050)], 25.0),
        ("galeboots".into(), vec![("galeboots", -1)], 25.0),
        ("galeboots_orange".into(), vec![("galeboots", 0xFF8A20)], 25.0),
        ("both".into(), vec![("flamegloves", -1), ("flameboots", -1)], 25.0),
    ];
    for (name, fx, yaw) in all.into_iter().filter(|(n, _, _)| only.as_ref().is_none_or(|o| o.iter().any(|x| x == n))) {
        let mut ui = Ui::new();
        let viewer = skin3d::create_viewer_with(&mut ui, &skin, slim, skin3d::Options { initial_yaw: yaw, interactive: true, ..Default::default() }).expect("viewer");
        let list: Vec<(String, i32)> = fx.iter().map(|(id, c)| (id.to_string(), *c)).collect();
        velo_ui::aura_fx::attach_limbs(&mut ui, &env, viewer, slim, move || list.clone());
        if let Some(z) = camera_z {
            if let Some(v) = skin3d::viewer(&ui, viewer) {
                v.set_camera_z(&mut ui, z);
            }
        }
        let ticks = std::rc::Rc::new(std::cell::Cell::new(0u32));
        let t2 = ticks.clone();
        velo_ui::scene3d::view::while_shown(&mut ui, viewer, move |_, _| t2.set(t2.get() + 1));
        let root = ui.stack(&[viewer]);
        if std::env::var("GATE_TRANSPARENT").is_ok() {
            ui.set_style(root, "-fx-background-color: transparent;");
        }
        let win = ui.offscreen(root, width, height);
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
