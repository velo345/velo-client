//! usage: zoom <a.png> <b.png> <x> <y> <w> <h> <out.png>: the same crop of both, side by side, 8x.

use velo_ui::image::Image;

fn main() {
    let a: Vec<String> = std::env::args().collect();
    let images: Vec<Image> = a[1..3].iter().map(|p| Image::from_path(std::path::Path::new(p)).expect("png")).collect();
    let n: Vec<usize> = a[3..7].iter().map(|v| v.parse().expect("number")).collect();
    let (x0, y0, w, h) = (n[0], n[1], n[2], n[3]);
    let k = 8;
    let (ow, oh) = (w * k * 2 + k, h * k);
    let mut out = vec![0xFFFF_00FFu32; ow * oh];
    for (i, image) in images.iter().enumerate() {
        let px = image.argb_pixels();
        let iw = image.width() as usize;
        for y in 0..oh {
            for x in 0..w * k {
                out[y * ow + i * (w * k + k) + x] = px[(y0 + y / k) * iw + x0 + x / k];
            }
        }
    }
    std::fs::write(&a[7], Image::from_argb(ow, oh, &out).and_then(|i| i.encode_png()).expect("encode")).expect("write");
}
