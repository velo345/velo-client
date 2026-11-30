//! The Rust side of `gate/ui/pixels.sh`: writes what `gate/ui/DumpPixels.java` writes.

use std::io::Write;

use velo_ui::glass::pixel_scenes;

fn main() {
    let path = std::env::args().nth(1).expect("output file");
    let mut out = std::io::BufWriter::new(std::fs::File::create(path).expect("create"));
    for info in pixel_scenes::ALL {
        let s = pixel_scenes::render(Some(info.id));
        for layer in [Some(&s.base), s.twinkle_a.as_ref(), s.twinkle_b.as_ref(), s.shooting.as_ref(), s.drift.as_ref()] {
            out.write_all(&[layer.is_some() as u8]).expect("write");
            if let Some(layer) = layer {
                let bytes: Vec<u8> = layer.iter().flat_map(|p| p.to_be_bytes()).collect();
                out.write_all(&bytes).expect("write");
            }
        }
    }
}
