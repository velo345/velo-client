//! Compares the PNGs of the geometry gate pixel by pixel. usage: pixdiff <java dir> <rust dir> <diff dir>
//! A pixel differs when a channel is more than 24 of 255 away; the worst scenes get a diff picture
//! (Java | Rust | differing pixels in magenta).

use velo_ui::image::Image;

fn main() {
    let a: Vec<String> = std::env::args().collect();
    let (java, rust, out) = (std::path::Path::new(&a[1]), std::path::Path::new(&a[2]), std::path::Path::new(&a[3]));
    std::fs::create_dir_all(out).expect("out");
    let mut names: Vec<String> = std::fs::read_dir(java)
        .expect("java dir")
        .filter_map(|e| e.ok()?.file_name().into_string().ok())
        .filter(|n| n.ends_with(".png"))
        .collect();
    names.sort();
    let mut results = Vec::new();
    for name in names {
        let (Some(j), Some(r)) = (Image::from_path(&java.join(&name)), Image::from_path(&rust.join(&name))) else {
            println!("{name}: missing");
            continue;
        };
        if (j.width(), j.height()) != (r.width(), r.height()) {
            println!("{name}: size {}x{} / {}x{}", j.width(), j.height(), r.width(), r.height());
            continue;
        }
        let (w, h) = (j.width() as usize, j.height() as usize);
        let (pj, pr) = (j.argb_pixels(), r.argb_pixels());
        let delta = |x: u32, y: u32| (0..3).map(|s| (((x >> (s * 8)) & 255) as i32 - ((y >> (s * 8)) & 255) as i32).abs()).max().unwrap_or(0);
        let (mut bad, mut slight, mut sum) = (0usize, 0usize, 0u64);
        for (x, y) in pj.iter().zip(&pr) {
            let d = delta(*x, *y);
            sum += d as u64;
            bad += (d > 24) as usize;
            slight += (d > 4) as usize;
        }
        let n = (w * h) as f64;
        results.push((bad as f64 * 100.0 / n, slight as f64 * 100.0 / n, sum as f64 / n, name.clone()));
        let mut strip = vec![0xFF00_0000u32; w * 3 * h];
        for y in 0..h {
            for x in 0..w {
                let i = y * w + x;
                strip[y * w * 3 + x] = pj[i];
                strip[y * w * 3 + w + x] = pr[i];
                strip[y * w * 3 + 2 * w + x] = if delta(pj[i], pr[i]) > 24 { 0xFFFF_00FF } else { 0xFF00_0000 | ((pj[i] >> 2) & 0x3F3F3F) };
            }
        }
        if let Some(png) = Image::from_argb(w * 3, h, &strip).and_then(|i| i.encode_png()) {
            let _ = std::fs::write(out.join(&name), png);
        }
    }
    results.sort_by(|a, b| b.0.total_cmp(&a.0));
    for r in &results {
        println!("{:6.3}% clearly different, {:6.2}% over 4/255, mean {:5.2}  {}", r.0, r.1, r.2, r.3);
    }
}
