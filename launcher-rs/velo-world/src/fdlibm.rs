//! Java's `StrictMath` (the fdlibm port in `java.lang.FdLibm`) for sin, cos, exp, pow, atan2 and hypot. The game
//! logic uses these so it computes the same bits as the Java game (whose `Math` may differ from the C library by an
//! ulp) and the same on every platform.

#![allow(clippy::excessive_precision, clippy::approx_constant)]

#[inline]
fn hi(x: f64) -> i32 {
    (x.to_bits() >> 32) as u32 as i32
}
#[inline]
fn lo(x: f64) -> i32 {
    x.to_bits() as u32 as i32
}
#[inline]
fn with_hi(x: f64, h: i32) -> f64 {
    f64::from_bits((x.to_bits() & 0x0000_0000_FFFF_FFFF) | ((h as u32 as u64) << 32))
}
#[inline]
fn with_lo(x: f64, l: i32) -> f64 {
    f64::from_bits((x.to_bits() & 0xFFFF_FFFF_0000_0000) | l as u32 as u64)
}
const EXP_SIGNIF_BITS: i32 = 0x7fff_ffff;
const EXP_BITS: i32 = 0x7ff0_0000;
/// A double from its bit pattern, so the constants are exactly the JDK's.
const fn h(bits: u64) -> f64 {
    f64::from_bits(bits)
}

// ---- sin / cos ----

const S1: f64 = -1.66666666666666324348e-01;
const S2: f64 = 8.33333333332248946124e-03;
const S3: f64 = -1.98412698298579493134e-04;
const S4: f64 = 2.75573137070700676789e-06;
const S5: f64 = -2.50507602534068634195e-08;
const S6: f64 = 1.58969099521155010221e-10;

fn kernel_sin(x: f64, y: f64, iy: i32) -> f64 {
    let ix = hi(x) & EXP_SIGNIF_BITS;
    if ix < 0x3e40_0000 && x as i32 == 0 {
        return x;
    }
    let z = x * x;
    let v = z * x;
    let r = S2 + z * (S3 + z * (S4 + z * (S5 + z * S6)));
    if iy == 0 {
        x + v * (S1 + z * r)
    } else {
        x - ((z * (0.5 * y - v * r) - y) - v * S1)
    }
}

const C1: f64 = 4.16666666666666019037e-02;
const C2: f64 = -1.38888888888741095749e-03;
const C3: f64 = 2.48015872894767294178e-05;
const C4: f64 = -2.75573143513906633035e-07;
const C5: f64 = 2.08757232129817482790e-09;
const C6: f64 = -1.13596475577881948265e-11;

fn kernel_cos(x: f64, y: f64) -> f64 {
    let ix = hi(x) & EXP_SIGNIF_BITS;
    if ix < 0x3e40_0000 && x as i32 == 0 {
        return 1.0;
    }
    let z = x * x;
    let r = z * (C1 + z * (C2 + z * (C3 + z * (C4 + z * (C5 + z * C6)))));
    if ix < 0x3FD3_3333 {
        1.0 - (0.5 * z - (z * r - x * y))
    } else {
        let qx = if ix > 0x3fe9_0000 { 0.28125 } else { with_hi(0.0, ix - 0x0020_0000) };
        let hz = 0.5 * z - qx;
        let a = 1.0 - qx;
        a - (hz - (z * r - x * y))
    }
}

const NPIO2_HW: [i32; 32] = [
    0x3FF921FB, 0x400921FB, 0x4012D97C, 0x401921FB, 0x401F6A7A, 0x4022D97C, 0x4025FDBB, 0x402921FB, 0x402C463A, 0x402F6A7A, 0x4031475C,
    0x4032D97C, 0x40346B9C, 0x4035FDBB, 0x40378FDB, 0x403921FB, 0x403AB41B, 0x403C463A, 0x403DD85A, 0x403F6A7A, 0x40407E4C, 0x4041475C,
    0x4042106C, 0x4042D97C, 0x4043A28C, 0x40446B9C, 0x404534AC, 0x4045FDBB, 0x4046C6CB, 0x40478FDB, 0x404858EB, 0x404921FB,
];

/// `__ieee754_rem_pio2` up to |x| ~ 2^19 * pi/2; the game's angles never get near that.
fn rem_pio2(x: f64) -> Option<(i32, f64, f64)> {
    let invpio2 = h(0x3FE45F306DC9C883);
    let pio2_1 = h(0x3FF921FB54400000);
    let pio2_1t = h(0x3DD0B4611A626331);
    let pio2_2 = h(0x3DD0B4611A600000);
    let pio2_2t = h(0x3BA3198A2E037073);
    let pio2_3 = h(0x3BA3198A2E000000);
    let pio2_3t = h(0x397B839A252049C1);
    let hx = hi(x);
    let ix = hx & EXP_SIGNIF_BITS;
    if ix < 0x4002_d97c {
        return Some(if hx > 0 {
            let mut z = x - pio2_1;
            if ix != 0x3ff9_21fb {
                let y0 = z - pio2_1t;
                (1, y0, (z - y0) - pio2_1t)
            } else {
                z -= pio2_2;
                let y0 = z - pio2_2t;
                (1, y0, (z - y0) - pio2_2t)
            }
        } else {
            let mut z = x + pio2_1;
            if ix != 0x3ff_921fb {
                let y0 = z + pio2_1t;
                (-1, y0, (z - y0) + pio2_1t)
            } else {
                z += pio2_2;
                let y0 = z + pio2_2t;
                (-1, y0, (z - y0) + pio2_2t)
            }
        });
    }
    if ix <= 0x4139_21fb {
        let mut t = x.abs();
        let n = (t * invpio2 + 0.5) as i32;
        let fnn = n as f64;
        let mut r = t - fnn * pio2_1;
        let mut w = fnn * pio2_1t;
        let mut y0;
        if n < 32 && ix != NPIO2_HW[(n - 1) as usize] {
            y0 = r - w;
        } else {
            let j = ix >> 20;
            y0 = r - w;
            let mut i = j - ((hi(y0) >> 20) & 0x7ff);
            if i > 16 {
                t = r;
                w = fnn * pio2_2;
                r = t - w;
                w = fnn * pio2_2t - ((t - r) - w);
                y0 = r - w;
                i = j - ((hi(y0) >> 20) & 0x7ff);
                if i > 49 {
                    t = r;
                    w = fnn * pio2_3;
                    r = t - w;
                    w = fnn * pio2_3t - ((t - r) - w);
                    y0 = r - w;
                }
            }
        }
        let y1 = (r - y0) - w;
        return Some(if hx < 0 { (-n, -y0, -y1) } else { (n, y0, y1) });
    }
    None
}

pub fn sin(x: f64) -> f64 {
    let ix = hi(x) & EXP_SIGNIF_BITS;
    if ix <= 0x3fe9_21fb {
        kernel_sin(x, 0.0, 0)
    } else if ix >= EXP_BITS {
        x - x
    } else {
        match rem_pio2(x) {
            Some((n, y0, y1)) => match n & 3 {
                0 => kernel_sin(y0, y1, 1),
                1 => kernel_cos(y0, y1),
                2 => -kernel_sin(y0, y1, 1),
                _ => -kernel_cos(y0, y1),
            },
            None => x.sin(),
        }
    }
}

pub fn cos(x: f64) -> f64 {
    let ix = hi(x) & EXP_SIGNIF_BITS;
    if ix <= 0x3fe9_21fb {
        kernel_cos(x, 0.0)
    } else if ix >= EXP_BITS {
        x - x
    } else {
        match rem_pio2(x) {
            Some((n, y0, y1)) => match n & 3 {
                0 => kernel_cos(y0, y1),
                1 => -kernel_sin(y0, y1, 1),
                2 => -kernel_cos(y0, y1),
                _ => kernel_sin(y0, y1, 1),
            },
            None => x.cos(),
        }
    }
}

// ---- atan / atan2 ----

pub fn atan(x: f64) -> f64 {
    let atanhi = [h(0x3FDDAC670561BB4F), h(0x3FE921FB54442D18), h(0x3FEF730BD281F69B), h(0x3FF921FB54442D18)];
    let atanlo = [h(0x3C7A2B7F222F65E2), h(0x3C81A62633145C07), h(0x3C7007887AF0CBBD), h(0x3C91A62633145C07)];
    let at = [
        3.33333333333329318027e-01,
        -1.99999999998764832476e-01,
        1.42857142725034663711e-01,
        -1.11111104054623557880e-01,
        9.09088713343650656196e-02,
        -7.69187620504482999495e-02,
        6.66107313738753120669e-02,
        -5.83357013379057348645e-02,
        4.97687799461593236017e-02,
        -3.65315727442169155270e-02,
        1.62858201153657823623e-02,
    ];
    let mut x = x;
    let hx = hi(x);
    let ix = hx & EXP_SIGNIF_BITS;
    if ix >= 0x4410_0000 {
        if ix > EXP_BITS || (ix == EXP_BITS && lo(x) != 0) {
            return x + x;
        }
        return if hx > 0 { atanhi[3] + atanlo[3] } else { -atanhi[3] - atanlo[3] };
    }
    let id: i32;
    if ix < 0x3fdc_0000 {
        if ix < 0x3e20_0000 {
            return x;
        }
        id = -1;
    } else {
        x = x.abs();
        if ix < 0x3ff3_0000 {
            if ix < 0x3fe60000 {
                id = 0;
                x = (2.0 * x - 1.0) / (2.0 + x);
            } else {
                id = 1;
                x = (x - 1.0) / (x + 1.0);
            }
        } else if ix < 0x4003_8000 {
            id = 2;
            x = (x - 1.5) / (1.0 + 1.5 * x);
        } else {
            id = 3;
            x = -1.0 / x;
        }
    }
    let z = x * x;
    let w = z * z;
    let s1 = z * (at[0] + w * (at[2] + w * (at[4] + w * (at[6] + w * (at[8] + w * at[10])))));
    let s2 = w * (at[1] + w * (at[3] + w * (at[5] + w * (at[7] + w * at[9]))));
    if id < 0 {
        x - x * (s1 + s2)
    } else {
        let id = id as usize;
        let z = atanhi[id] - ((x * (s1 + s2) - atanlo[id]) - x);
        if hx < 0 {
            -z
        } else {
            z
        }
    }
}

pub fn atan2(y: f64, x: f64) -> f64 {
    let tiny = 1.0e-300;
    let pi_o_4 = h(0x3FE921FB54442D18);
    let pi_o_2 = h(0x3FF921FB54442D18);
    let pi_lo = h(0x3CA1A62633145C07);
    let pi = std::f64::consts::PI;
    let hx = hi(x);
    let ix = hx & EXP_SIGNIF_BITS;
    let lx = lo(x);
    let hy = hi(y);
    let iy = hy & EXP_SIGNIF_BITS;
    let ly = lo(y);
    if x.is_nan() || y.is_nan() {
        return x + y;
    }
    if (hx.wrapping_sub(0x3ff0_0000) | lx) == 0 {
        return atan(y);
    }
    let m = ((hy >> 31) & 1) | ((hx >> 30) & 2);
    if (iy | ly) == 0 {
        return match m {
            0 | 1 => y,
            2 => pi + tiny,
            _ => -pi - tiny,
        };
    }
    if (ix | lx) == 0 {
        return if hy < 0 { -pi_o_2 - tiny } else { pi_o_2 + tiny };
    }
    if ix == EXP_BITS {
        return if iy == EXP_BITS {
            match m {
                0 => pi_o_4 + tiny,
                1 => -pi_o_4 - tiny,
                2 => 3.0 * pi_o_4 + tiny,
                _ => -3.0 * pi_o_4 - tiny,
            }
        } else {
            match m {
                0 => 0.0,
                1 => -0.0,
                2 => pi + tiny,
                _ => -pi - tiny,
            }
        };
    }
    if iy == EXP_BITS {
        return if hy < 0 { -pi_o_2 - tiny } else { pi_o_2 + tiny };
    }
    let k = (iy - ix) >> 20;
    let z = if k > 60 {
        pi_o_2 + 0.5 * pi_lo
    } else if hx < 0 && k < -60 {
        0.0
    } else {
        atan((y / x).abs())
    };
    match m {
        0 => z,
        1 => -z,
        2 => pi - (z - pi_lo),
        _ => (z - pi_lo) - pi,
    }
}

// ---- hypot ----

pub fn hypot(x: f64, y: f64) -> f64 {
    let mut a = x.abs();
    let mut b = y.abs();
    if !a.is_finite() || !b.is_finite() {
        return if a == f64::INFINITY || b == f64::INFINITY { f64::INFINITY } else { a + b };
    }
    if b > a {
        std::mem::swap(&mut a, &mut b);
    }
    let mut ha = hi(a);
    let mut hb = hi(b);
    if ha - hb > 0x3c00000 {
        return a + b;
    }
    let mut k: i32 = 0;
    if a > h(0x5F300000FFFFFFFF) {
        ha -= 0x25800000;
        hb -= 0x25800000;
        a *= h(0x1A70000000000000);
        b *= h(0x1A70000000000000);
        k += 600;
    }
    if b < h(0x20B0000000000000) {
        if b < f64::MIN_POSITIVE {
            if b == 0.0 {
                return a;
            }
            let t1 = h(0x7FD0000000000000);
            b *= t1;
            a *= t1;
            k -= 1022;
        } else {
            ha += 0x25800000;
            hb += 0x25800000;
            a *= h(0x6570000000000000);
            b *= h(0x6570000000000000);
            k -= 600;
        }
    }
    let mut w = a - b;
    if w > b {
        let t1 = with_hi(0.0, ha);
        let t2 = a - t1;
        w = (t1 * t1 - (b * (-b) - t2 * (a + t1))).sqrt();
    } else {
        a += a;
        let y1 = with_hi(0.0, hb);
        let y2 = b - y1;
        let t1 = with_hi(0.0, ha + 0x00100000);
        let t2 = a - t1;
        w = (t1 * y1 - (w * (-w) - (t1 * y2 + t2 * b))).sqrt();
    }
    if k != 0 {
        f64::from_bits(((k + 1023) as u64) << 52) * w
    } else {
        w
    }
}

// ---- pow ----

pub fn pow(x: f64, y: f64) -> f64 {
    if y == 0.0 {
        return 1.0;
    }
    if x.is_nan() || y.is_nan() {
        return x + y;
    }
    let y_abs = y.abs();
    let mut x_abs = x.abs();
    if y == 2.0 {
        return x * x;
    } else if y == 0.5 {
        if x >= -f64::MAX {
            return (x + 0.0).sqrt();
        }
    } else if y_abs == 1.0 {
        return if y == 1.0 { x } else { 1.0 / x };
    } else if y_abs == f64::INFINITY {
        return if x_abs == 1.0 {
            y - y
        } else if x_abs > 1.0 {
            if y >= 0.0 {
                y
            } else {
                0.0
            }
        } else if y < 0.0 {
            -y
        } else {
            0.0
        };
    }
    let hx = hi(x);
    let mut ix = hx & EXP_SIGNIF_BITS;
    let mut y_is_int = 0;
    if hx < 0 {
        if y_abs >= h(0x4340000000000000) {
            y_is_int = 2;
        } else if y_abs >= 1.0 {
            let l = y_abs as i64;
            if l as f64 == y_abs {
                y_is_int = 2 - (l & 1) as i32;
            }
        }
    }
    if x_abs == 0.0 || x_abs == f64::INFINITY || x_abs == 1.0 {
        let mut z = x_abs;
        if y < 0.0 {
            z = 1.0 / z;
        }
        if hx < 0 {
            if (ix.wrapping_sub(0x3ff00000) | y_is_int) == 0 {
                z = f64::NAN;
            } else if y_is_int == 1 {
                z = -z;
            }
        }
        return z;
    }
    let mut n = (hx >> 31) + 1;
    if (n | y_is_int) == 0 {
        return f64::NAN;
    }
    let mut s = 1.0;
    if (n | (y_is_int - 1)) == 0 {
        s = -1.0;
    }
    let mut p_h;
    let mut p_l;
    let t1: f64;
    let t2: f64;
    let mut j: i32;
    let mut k: i32;
    if y_abs > h(0x41E00000FFFFFFFF) {
        let inv_ln2 = h(0x3FF71547652B82FE);
        let inv_ln2_h = h(0x3FF7154760000000);
        let inv_ln2_l = h(0x3E54AE0BF85DDF44);
        if x_abs < h(0x3FEFFFFF00000000) {
            return if y < 0.0 { s * f64::INFINITY } else { s * 0.0 };
        }
        if x_abs > h(0x3FF00000FFFFFFFF) {
            return if y > 0.0 { s * f64::INFINITY } else { s * 0.0 };
        }
        let t = x_abs - 1.0;
        let w = (t * t) * (0.5 - t * (0.3333333333333333333333 - t * 0.25));
        let u = inv_ln2_h * t;
        let v = t * inv_ln2_l - w * inv_ln2;
        t1 = with_lo(u + v, 0);
        t2 = v - (t1 - u);
    } else {
        let cp = h(0x3FEEC709DC3A03FD);
        let cp_h = h(0x3FEEC709E0000000);
        let cp_l = h(0xBE3E2FE0145B01F5);
        n = 0;
        if ix < 0x00100000 {
            x_abs *= h(0x4340000000000000);
            n -= 53;
            ix = hi(x_abs);
        }
        n += (ix >> 20) - 0x3ff;
        j = ix & 0x000fffff;
        ix = j | 0x3ff00000;
        if j <= 0x3988E {
            k = 0;
        } else if j < 0xBB67A {
            k = 1;
        } else {
            k = 0;
            n += 1;
            ix -= 0x00100000;
        }
        x_abs = with_hi(x_abs, ix);
        let bp = [1.0, 1.5];
        let dp_h = [0.0, h(0x3FE2B80340000000)];
        let dp_l = [0.0, h(0x3E4CFDEB43CFD006)];
        let l1 = h(0x3FE3333333333303);
        let l2 = h(0x3FDB6DB6DB6FABFF);
        let l3 = h(0x3FD55555518F264D);
        let l4 = h(0x3FD17460A91D4101);
        let l5 = h(0x3FCD864A93C9DB65);
        let l6 = h(0x3FCA7E284A454EEF);
        let ku = k as usize;
        let u = x_abs - bp[ku];
        let v = 1.0 / (x_abs + bp[ku]);
        let ss = u * v;
        let s_h = with_lo(ss, 0);
        let t_h = with_hi(0.0, ((ix >> 1) | 0x20000000) + 0x00080000 + (k << 18));
        let t_l = x_abs - (t_h - bp[ku]);
        let s_l = v * ((u - s_h * t_h) - s_h * t_l);
        let mut s2 = ss * ss;
        let mut r = s2 * s2 * (l1 + s2 * (l2 + s2 * (l3 + s2 * (l4 + s2 * (l5 + s2 * l6)))));
        r += s_l * (s_h + ss);
        s2 = s_h * s_h;
        let t_h = with_lo(3.0 + s2 + r, 0);
        let t_l = r - ((t_h - 3.0) - s2);
        let u = s_h * t_h;
        let v = s_l * t_h + t_l * ss;
        p_h = with_lo(u + v, 0);
        p_l = v - (p_h - u);
        let z_h = cp_h * p_h;
        let z_l = cp_l * p_h + p_l * cp + dp_l[ku];
        let t = n as f64;
        t1 = with_lo(((z_h + z_l) + dp_h[ku]) + t, 0);
        t2 = z_l - (((t1 - t) - dp_h[ku]) - z_h);
    }
    let y1 = with_lo(y, 0);
    p_l = (y - y1) * t1 + y * t2;
    p_h = y1 * t1;
    let mut z = p_l + p_h;
    j = hi(z);
    let i = lo(z);
    if j >= 0x40900000 {
        if (j.wrapping_sub(0x40900000) | i) != 0 {
            return s * f64::INFINITY;
        } else if p_l + 8.0085662595372944372e-0017 > z - p_h {
            return s * f64::INFINITY;
        }
    } else if (j & EXP_SIGNIF_BITS) >= 0x4090cc00 {
        if (j.wrapping_sub(0xc090cc00u32 as i32) | i) != 0 {
            return s * 0.0;
        } else if p_l <= z - p_h {
            return s * 0.0;
        }
    }
    let p1 = h(0x3FC555555555553E);
    let p2 = h(0xBF66C16C16BEBD93);
    let p3 = h(0x3F11566AAF25DE2C);
    let p4 = h(0xBEBBBD41C5D26BF1);
    let p5 = h(0x3E66376972BEA4D0);
    let lg2 = h(0x3FE62E42FEFA39EF);
    let lg2_h = h(0x3FE62E4300000000);
    let lg2_l = h(0xBE205C610CA86C39);
    let i = j & EXP_SIGNIF_BITS;
    k = (i >> 20) - 0x3ff;
    n = 0;
    if i > 0x3fe00000 {
        n = j.wrapping_add(0x00100000 >> (k + 1));
        k = ((n & EXP_SIGNIF_BITS) >> 20) - 0x3ff;
        let t = with_hi(0.0, n & !(0x000fffff >> k));
        n = ((n & 0x000fffff) | 0x00100000) >> (20 - k);
        if j < 0 {
            n = -n;
        }
        p_h -= t;
    }
    let t = with_lo(p_l + p_h, 0);
    let u = t * lg2_h;
    let v = (p_l - (t - p_h)) * lg2 + t * lg2_l;
    z = u + v;
    let w = v - (z - u);
    let t = z * z;
    let t1 = z - t * (p1 + t * (p2 + t * (p3 + t * (p4 + t * p5))));
    let r = (z * t1) / (t1 - 2.0) - (w + z * w);
    z = 1.0 - (r - z);
    j = hi(z);
    j = j.wrapping_add(n.wrapping_shl(20));
    if (j >> 20) <= 0 {
        // scalb(z, n) for results in the subnormal range
        z *= 2f64.powi(n);
    } else {
        z = with_hi(z, hi(z).wrapping_add(n.wrapping_shl(20)));
    }
    s * z
}

// ---- exp ----

pub fn exp(x: f64) -> f64 {
    let half = [0.5, -0.5];
    let huge = 1.0e+300;
    let twom1000 = h(0x0170000000000000);
    let o_threshold = h(0x40862E42FEFA39EF);
    let u_threshold = -h(0x40874910D52D3051);
    let ln2hi = [h(0x3FE62E42FEE00000), -h(0x3FE62E42FEE00000)];
    let ln2lo = [h(0x3DEA39EF35793C76), -h(0x3DEA39EF35793C76)];
    let invln2 = h(0x3FF71547652B82FE);
    let p1 = h(0x3FC555555555553E);
    let p2 = h(0xBF66C16C16BEBD93);
    let p3 = h(0x3F11566AAF25DE2C);
    let p4 = h(0xBEBBBD41C5D26BF1);
    let p5 = h(0x3E66376972BEA4D0);
    let mut x = x;
    let mut hix = 0.0;
    let mut low = 0.0;
    let mut k: i32 = 0;
    let mut hx = hi(x);
    let xsb = ((hx >> 31) & 1) as usize;
    hx &= EXP_SIGNIF_BITS;
    if hx >= 0x40862E42 {
        if hx >= 0x7ff00000 {
            return if ((hx & 0xfffff) | lo(x)) != 0 {
                x + x
            } else if xsb == 0 {
                x
            } else {
                0.0
            };
        }
        if x > o_threshold {
            return huge * huge;
        }
        if x < u_threshold {
            return twom1000 * twom1000;
        }
    }
    if hx > 0x3fd62e42 {
        if hx < 0x3FF0A2B2 {
            hix = x - ln2hi[xsb];
            low = ln2lo[xsb];
            k = 1 - xsb as i32 - xsb as i32;
        } else {
            k = (invln2 * x + half[xsb]) as i32;
            let t = k as f64;
            hix = x - t * ln2hi[0];
            low = t * ln2lo[0];
        }
        x = hix - low;
    } else if hx < 0x3e300000 {
        return 1.0 + x;
    }
    let t = x * x;
    let c = x - t * (p1 + t * (p2 + t * (p3 + t * (p4 + t * p5))));
    if k == 0 {
        return 1.0 - ((x * c) / (c - 2.0) - x);
    }
    let y = 1.0 - ((low - (x * c) / (2.0 - c)) - hix);
    if k >= -1021 {
        with_hi(y, hi(y).wrapping_add(k << 20))
    } else {
        with_hi(y, hi(y).wrapping_add((k + 1000) << 20)) * twom1000
    }
}
