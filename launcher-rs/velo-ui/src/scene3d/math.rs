//! Affine 3D transforms (`javafx.scene.transform.Affine` / `Translate` / `Rotate` / `Scale`). Row-major 3x4: the last
//! row is (0 0 0 1). Axes as JavaFX: x right, y down, z into the screen.

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Aff {
    pub m: [f64; 12],
}

pub type V3 = [f64; 3];

pub fn sub(a: V3, b: V3) -> V3 {
    [a[0] - b[0], a[1] - b[1], a[2] - b[2]]
}
pub fn cross(a: V3, b: V3) -> V3 {
    [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]]
}
pub fn dot(a: V3, b: V3) -> f64 {
    a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
}
pub fn len(a: V3) -> f64 {
    dot(a, a).sqrt()
}
pub fn norm(a: V3) -> V3 {
    let l = len(a);
    if l < 1e-300 {
        [0.0, 0.0, 0.0]
    } else {
        [a[0] / l, a[1] / l, a[2] / l]
    }
}

impl Aff {
    pub const IDENTITY: Aff = Aff { m: [1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0] };

    pub fn translate(x: f64, y: f64, z: f64) -> Aff {
        Aff { m: [1.0, 0.0, 0.0, x, 0.0, 1.0, 0.0, y, 0.0, 0.0, 1.0, z] }
    }

    pub fn scale(sx: f64, sy: f64, sz: f64) -> Aff {
        Aff { m: [sx, 0.0, 0.0, 0.0, 0.0, sy, 0.0, 0.0, 0.0, 0.0, sz, 0.0] }
    }

    /// `new Rotate(angle, axis)` (degrees, around the origin).
    pub fn rotate(angle: f64, axis: V3) -> Aff {
        let (s, c) = angle.to_radians().sin_cos();
        let [x, y, z] = norm(axis);
        let t = 1.0 - c;
        Aff {
            m: [
                t * x * x + c, t * x * y - s * z, t * x * z + s * y, 0.0,
                t * x * y + s * z, t * y * y + c, t * y * z - s * x, 0.0,
                t * x * z - s * y, t * y * z + s * x, t * z * z + c, 0.0,
            ],
        }
    }

    /// `new Rotate(angle, px, py, pz, axis)`
    pub fn rotate_about(angle: f64, pivot: V3, axis: V3) -> Aff {
        Aff::translate(pivot[0], pivot[1], pivot[2]).mul(&Aff::rotate(angle, axis)).mul(&Aff::translate(-pivot[0], -pivot[1], -pivot[2]))
    }

    pub fn scale_about(s: V3, pivot: V3) -> Aff {
        Aff::translate(pivot[0], pivot[1], pivot[2]).mul(&Aff::scale(s[0], s[1], s[2])).mul(&Aff::translate(-pivot[0], -pivot[1], -pivot[2]))
    }

    /// `self * o`: `o` applies first.
    pub fn mul(&self, o: &Aff) -> Aff {
        let a = &self.m;
        let b = &o.m;
        let mut r = [0.0; 12];
        for row in 0..3 {
            for col in 0..4 {
                let mut v = a[row * 4] * b[col] + a[row * 4 + 1] * b[4 + col] + a[row * 4 + 2] * b[8 + col];
                if col == 3 {
                    v += a[row * 4 + 3];
                }
                r[row * 4 + col] = v;
            }
        }
        Aff { m: r }
    }

    pub fn apply(&self, p: V3) -> V3 {
        let m = &self.m;
        [
            m[0] * p[0] + m[1] * p[1] + m[2] * p[2] + m[3],
            m[4] * p[0] + m[5] * p[1] + m[6] * p[2] + m[7],
            m[8] * p[0] + m[9] * p[1] + m[10] * p[2] + m[11],
        ]
    }

    /// The linear part only (directions).
    pub fn apply_dir(&self, p: V3) -> V3 {
        let m = &self.m;
        [
            m[0] * p[0] + m[1] * p[1] + m[2] * p[2],
            m[4] * p[0] + m[5] * p[1] + m[6] * p[2],
            m[8] * p[0] + m[9] * p[1] + m[10] * p[2],
        ]
    }

    pub fn inverse(&self) -> Aff {
        let m = &self.m;
        let (a, b, c, d, e, f, g, h, i) = (m[0], m[1], m[2], m[4], m[5], m[6], m[8], m[9], m[10]);
        let det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g);
        let inv = if det.abs() < 1e-300 { 0.0 } else { 1.0 / det };
        let r = [
            (e * i - f * h) * inv, (c * h - b * i) * inv, (b * f - c * e) * inv,
            (f * g - d * i) * inv, (a * i - c * g) * inv, (c * d - a * f) * inv,
            (d * h - e * g) * inv, (b * g - a * h) * inv, (a * e - b * d) * inv,
        ];
        let (tx, ty, tz) = (m[3], m[7], m[11]);
        Aff {
            m: [
                r[0], r[1], r[2], -(r[0] * tx + r[1] * ty + r[2] * tz),
                r[3], r[4], r[5], -(r[3] * tx + r[4] * ty + r[5] * tz),
                r[6], r[7], r[8], -(r[6] * tx + r[7] * ty + r[8] * tz),
            ],
        }
    }
}
