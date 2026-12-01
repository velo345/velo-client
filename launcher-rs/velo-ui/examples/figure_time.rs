//! How long building one 3D player takes (the cost of a page with a viewer): `figure_time <skin.png> [cape.png]`.
use velo_ui::skin3d;

fn main() {
    let a: Vec<String> = std::env::args().collect();
    let skin = std::fs::read(&a[1]).expect("skin");
    let rounds: usize = a.get(2).and_then(|r| r.parse().ok()).unwrap_or(6);
    for round in 0..rounds {
        let t = std::time::Instant::now();
        let fig = skin3d::figure(&skin, false, None, 25.0).expect("figure");
        let built = t.elapsed();
        let t = std::time::Instant::now();
        let params = velo_ui::scene3d::RenderParams { width: 420.0, height: 640.0, scale: 1.0, camera: fig.camera, fill: velo_ui::color::Rgba::TRANSPARENT, antialiasing: true };
        let job = fig.scene.prepare(fig.root, &params);
        let prepared = t.elapsed();
        let t = std::time::Instant::now();
        let _ = job.raster();
        println!("round {round}: figure {:.1} ms, prepare {:.1} ms, raster {:.1} ms", built.as_secs_f64() * 1e3, prepared.as_secs_f64() * 1e3, t.elapsed().as_secs_f64() * 1e3);
    }
}
