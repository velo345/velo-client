//! A 3D material's image: premultiplied RGBA8 with a mip chain (JavaFX's 3D textures are mipmapped and filtered
//! linearly; see `rasterize` for how the level is chosen).

use std::sync::Arc;

pub struct Texture {
    pub levels: Vec<Level>,
}

pub struct Level {
    pub w: usize,
    pub h: usize,
    pub px: Vec<[u8; 4]>,
}

impl Texture {
    /// `pixels` are straight (non-premultiplied) `0xAARRGGBB` like `Image.getPixelReader().getArgb`.
    pub fn from_argb(w: usize, h: usize, pixels: &[u32]) -> Arc<Texture> {
        // an image that failed to decode (or a cosmetic file cut short) arrives as 0 wide or 0 high: the mip taps
        // below would clamp into an empty level and panic, so it becomes one transparent pixel instead
        if w == 0 || h == 0 || pixels.len() < w * h {
            return Arc::new(Texture { levels: vec![Level { w: 1, h: 1, px: vec![[0; 4]] }] });
        }
        let pixels = &pixels[..w * h];
        let px: Vec<[u8; 4]> = pixels
            .iter()
            .map(|&p| {
                let (a, r, g, b) = ((p >> 24) & 255, (p >> 16) & 255, (p >> 8) & 255, p & 255);
                let pm = |c: u32| ((c * a + 127) / 255) as u8;
                [pm(r), pm(g), pm(b), a as u8]
            })
            .collect();
        let mut levels = vec![Level { w, h, px }];
        while levels.last().map(|l| l.w > 1 || l.h > 1).unwrap_or(false) {
            let prev = levels.last().unwrap();
            let (nw, nh) = ((prev.w / 2).max(1), (prev.h / 2).max(1));
            // a linear-filtered blit of the level above (what the driver's mipmap generation does): for even sizes
            // the 2x2 average, for odd ones a weighted one
            let mut out = Vec::with_capacity(nw * nh);
            let taps = |i: usize, n: usize, old: usize| {
                let at = (i as f64 + 0.5) * old as f64 / n as f64 - 0.5;
                let i0 = at.floor();
                let f = (at - i0) as f32;
                let clamp = |v: i64| v.clamp(0, old as i64 - 1) as usize;
                (clamp(i0 as i64), clamp(i0 as i64 + 1), f)
            };
            for y in 0..nh {
                let (y0, y1, fy) = taps(y, nh, prev.h);
                for x in 0..nw {
                    let (x0, x1, fx) = taps(x, nw, prev.w);
                    let s = [prev.px[y0 * prev.w + x0], prev.px[y0 * prev.w + x1], prev.px[y1 * prev.w + x0], prev.px[y1 * prev.w + x1]];
                    let mut o = [0u8; 4];
                    for c in 0..4 {
                        let top = s[0][c] as f32 * (1.0 - fx) + s[1][c] as f32 * fx;
                        let bottom = s[2][c] as f32 * (1.0 - fx) + s[3][c] as f32 * fx;
                        o[c] = (top * (1.0 - fy) + bottom * fy + 0.5) as u8;
                    }
                    out.push(o);
                }
            }
            levels.push(Level { w: nw, h: nh, px: out });
        }
        Arc::new(Texture { levels })
    }

    pub fn width(&self) -> usize {
        self.levels[0].w
    }
    pub fn height(&self) -> usize {
        self.levels[0].h
    }

    fn bilinear(&self, level: usize, u: f64, v: f64) -> [f32; 4] {
        let l = &self.levels[level];
        let x = u * l.w as f64 - 0.5;
        let y = v * l.h as f64 - 0.5;
        let (x0, y0) = (floor(x), floor(y));
        let (fx, fy) = ((x - x0) as f32, (y - y0) as f32);
        let wrap = |i: i64, n: usize| if (0..n as i64).contains(&i) { i as usize } else { i.rem_euclid(n as i64) as usize };
        let (xi, yi) = (x0 as i64, y0 as i64);
        let (xa, xb, ya, yb) = (wrap(xi, l.w), wrap(xi + 1, l.w), wrap(yi, l.h), wrap(yi + 1, l.h));
        let (p00, p10, p01, p11) = (l.px[ya * l.w + xa], l.px[ya * l.w + xb], l.px[yb * l.w + xa], l.px[yb * l.w + xb]);
        let mut o = [0f32; 4];
        for c in 0..4 {
            let top = p00[c] as f32 * (1.0 - fx) + p10[c] as f32 * fx;
            let bot = p01[c] as f32 * (1.0 - fx) + p11[c] as f32 * fx;
            o[c] = (top * (1.0 - fy) + bot * fy) / 255.0;
        }
        o
    }

    /// Premultiplied RGBA at `(u, v)`; `lod` is the mip level as a real number (trilinear between two).
    pub fn sample(&self, u: f64, v: f64, lod: f64) -> [f32; 4] {
        let max = (self.levels.len() - 1) as f64;
        let lod = lod.clamp(0.0, max);
        let l0 = lod as usize;
        let t = (lod - l0 as f64) as f32;
        let a = self.bilinear(l0, u, v);
        if t < 1e-4 || l0 + 1 >= self.levels.len() {
            return a;
        }
        let b = self.bilinear(l0 + 1, u, v);
        [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t, a[3] + (b[3] - a[3]) * t]
    }
}

/// `f64::floor` without the library call (the build has no SSE4.1): for the sizes a texture coordinate takes.
#[inline(always)]
fn floor(x: f64) -> f64 {
    let t = x as i64 as f64;
    if t > x {
        t - 1.0
    } else {
        t
    }
}

#[cfg(test)]
mod tests {
    use super::Texture;

    #[test]
    fn empty_or_short_images_do_not_panic() {
        for (w, h, n) in [(0, 16, 0), (16, 0, 0), (0, 0, 0), (4, 4, 3)] {
            let t = Texture::from_argb(w, h, &vec![0xFFFF_FFFFu32; n]);
            assert_eq!((t.width(), t.height()), (1, 1));
        }
        let t = Texture::from_argb(1, 7, &[0xFF00_0000; 7]);
        assert_eq!(t.levels.last().map(|l| (l.w, l.h)), Some((1, 1)));
    }
}
