//! The Rust side of the frost gate: writes what `gate/ui/DumpBackdrop.java` writes.

use std::io::Write;

use velo_ui::glass::{backdrop, pixel_scenes};

fn image(out: &mut impl Write, w: usize, h: usize, px: &[u32]) {
    out.write_all(&(w as u32).to_be_bytes()).expect("write");
    out.write_all(&(h as u32).to_be_bytes()).expect("write");
    let bytes: Vec<u8> = px.iter().flat_map(|p| p.to_be_bytes()).collect();
    out.write_all(&bytes).expect("write");
}

fn main() {
    let path = std::env::args().nth(1).expect("output file");
    let mut out = std::io::BufWriter::new(std::fs::File::create(path).expect("create"));
    for info in pixel_scenes::ALL {
        let half = backdrop::halve(&pixel_scenes::render(Some(info.id)).base, pixel_scenes::W, pixel_scenes::H);
        let tint = backdrop::average_tint(&half);
        for v in tint {
            out.write_all(&(v as f64).to_be_bytes()).expect("write");
        }
        for alpha in [0.45, 0.62] {
            let frosted = backdrop::frost(&half, pixel_scenes::W / 2, pixel_scenes::H / 2, tint, alpha);
            image(&mut out, pixel_scenes::W / 2, pixel_scenes::H / 2, &frosted);
        }
    }
    for alpha in [0.15, 0.45, 0.85] {
        let (w, h, px) = backdrop::plain_frost_pixels(alpha);
        image(&mut out, w, h, &px);
    }
}
