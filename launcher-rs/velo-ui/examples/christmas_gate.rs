//! ChristmasScene gate, Rust side (as gate/ui/DumpChristmas.java). usage: christmas_gate <out.bin>

use velo_ui::christmas_scene::Scene;

fn dump(o: &mut Vec<u8>, pixels: &[i32]) {
    o.extend_from_slice(&(pixels.len() as i32).to_be_bytes());
    pixels.iter().for_each(|p| o.extend_from_slice(&p.to_be_bytes()));
}

fn main() {
    let mut o = Vec::new();
    for (w, h) in [(1100.0, 680.0), (600.0, 400.0), (240.0, 160.0), (1920.0, 1080.0)] {
        let mut scene = Scene::new(w, h);
        dump(&mut o, &scene.frame);
        o.extend_from_slice(&scene.player_ground_y().to_be_bytes());
        scene.hold_smoke();
        scene.tick(1.0 / 30.0, || 0.0);
        dump(&mut o, &scene.frame);
        for time in [5.3, 9.7, 20.7, 31.3, 47.1, 120.4] {
            scene.t = time;
            scene.draw();
            dump(&mut o, &scene.frame);
        }
    }
    std::fs::write(std::env::args().nth(1).unwrap(), o).unwrap();
}
