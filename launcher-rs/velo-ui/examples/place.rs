//! Draws a captured place in a window (for a virtual display with `VELO_UI_SMOKE=<dir>`):
//! `place <scene file> <client jar> [width height [bare]]` (bare: without figures; used for the background stills).

use velo_ui::place::{assets::Assets, mesh, scene::Scene, Actor, Figure, PlaceView};
use velo_ui::prelude::*;

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let (scene, jar) = (args[0].clone(), args[1].clone());
    let size = |i: usize, or: f64| args.get(i).and_then(|v| v.parse().ok()).unwrap_or(or);
    let (width, height, bare) = (size(2, 1440.0), size(3, 900.0), args.get(4).is_some_and(|a| a == "bare"));
    velo_ui::app::run(Ui::new(), move |ui| {
        let view = PlaceView::new(ui);
        let root = ui.stack(&[view.node]);
        ui.create_window(WindowSpec { undecorated: true, width, height, ..Default::default() }, root);
        view.set_shown(ui, true);
        let mut assets = Assets::open(std::path::Path::new(&jar)).expect("jar");
        let actors: Vec<Actor> = [("wide/steve", false, 0.0, 0.0, 0.12), ("slim/alex", true, -1.75, 0.7, 0.3), ("wide/efe", false, 1.6, 0.5, -0.15)]
            .iter()
            .filter(|_| !bare)
            .filter_map(|&(skin, slim, right, forward, turn)| {
                let png = assets.file(&format!("textures/entity/player/{skin}.png"))?;
                let f = velo_ui::skin3d::figure(&png, slim, None, 0.0)?;
                Some(Actor { id: (right * 100.0) as i64 as u64, figure: Figure::of(&f.scene, f.rig), right, forward, turn })
            })
            .collect();
        view.set_actors(ui, actors);
        view.load(ui, "example", move || {
            let began = std::time::Instant::now();
            let data = std::fs::read(&scene).map_err(|e| e.to_string())?;
            let scene = Scene::read(&data)?;
            let m = mesh::build(&scene, &mut assets);
            let g = m.geometry.lock().unwrap();
            eprintln!("mesh: {} quads, {} water, {:?}, built after {}s, time {}", g.solid.len() / 4, g.water.len() / 4, began.elapsed(), m.built_after, m.time);
            drop(g);
            Ok(m)
        });
    })
    .expect("run");
}
