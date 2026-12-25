//! `png <scene.argb> <out.png>`            draw once on the CPU
//! `window <scene.argb> <out.png>`         GPU window: time frames with the shared frosted picture and with a
//!                                         live backdrop blur, save a screenshot, quit
mod frost;
mod scene;
mod window;

use std::time::Instant;

fn main() {
    let started = Instant::now();
    let args: Vec<String> = std::env::args().collect();
    let assets = scene::Assets::load(&args[2]);
    match args[1].as_str() {
        "png" => {
            let mut surface = skia_safe::surfaces::raster_n32_premul((scene::W, scene::H)).expect("surface");
            scene::draw(surface.canvas(), &assets, scene::Glass::Frosted);
            scene::save_png(&surface.image_snapshot(), None, &args[3]);
            println!("drawn in {} ms", started.elapsed().as_millis());
        }
        "window" => window::run(assets, args[3].clone(), started),
        other => panic!("unknown mode {other}"),
    }
}
