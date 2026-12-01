//! Probe: does a wings showcase animate over real pulses? usage: wings_anim_probe <work dir> <skin.png> <id> <out dir>
use std::path::Path;
use std::sync::Arc;

use velo_ui::prelude::*;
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
    let skin = std::fs::read(&a[2]).expect("skin");
    let id = a[3].clone();
    let mut ui = Ui::new();
    let pick = id.clone();
    let e2 = env.clone();
    let options = skin3d::Options {
        initial_yaw: 155.0,
        auto_spin: false,
        decorate: Some(Box::new(move |ui, view, model| {
            let w = velo_ui::wings3d::Wings3D::new(ui, &e2, view, model);
            w.show(ui, Some(&pick));
        })),
        ..Default::default()
    };
    let only = a.get(5).is_some_and(|m| m == "only");
    let node = if only {
        velo_ui::wings3d::wings_view(&mut ui, &env, &id, velo_ui::wings3d::Motion::Fly).expect("wings").0
    } else {
        skin3d::create_viewer_with(&mut ui, &skin, false, options).expect("viewer")
    };
    let root = ui.stack(&[node]);
    let win = ui.offscreen(root, 360.0, 420.0);
    let view: velo_ui::scene3d::view::SubScene = if only { (*ui.data::<velo_ui::scene3d::view::SubScene>(node).unwrap()).clone() } else { skin3d::viewer(&ui, node).unwrap().view.clone() };
    let mut last: Option<Vec<u32>> = None;
    for i in 0..6 {
        for _ in 0..10 {
            ui.pulse(None);
            std::thread::sleep(std::time::Duration::from_millis(16));
        }
        let s = view.state.borrow();
        let frame = s.scene.render(s.root, &velo_ui::scene3d::RenderParams { width: 360.0, height: 420.0, scale: 1.0, camera: s.camera, fill: s.fill, antialiasing: false });
        let diff = last.as_ref().map_or(0, |l| l.iter().zip(&frame.argb).filter(|(a, b)| a != b).count());
        println!("{id} frame {i}: {diff} pixels changed");
        std::fs::write(out.join(format!("{id}_{i}.png")), frame.to_image().unwrap().encode_png().unwrap()).unwrap();
        last = Some(frame.argb.clone());
    }
    let _ = win;
}
