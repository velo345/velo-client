//! The bits of Java the translated effect code leans on: reference arrays and lists, mutable fields, `Math` with
//! Java's rules and `java.util.Random` bit for bit.

use std::cell::{Cell, RefCell};
pub use std::rc::Rc;

pub use velo_core::shared::fx_colors::Settings;

/// A field of an object (Java objects are shared and mutable).
#[derive(Default)]
pub struct Var<T>(RefCell<T>);

impl<T: Clone> Var<T> {
    pub fn get(&self) -> T {
        self.0.borrow().clone()
    }
    pub fn set(&self, v: T) {
        *self.0.borrow_mut() = v;
    }
}

/// A Java array reference (`Default` is null).
pub struct Arr<T>(Option<Rc<RefCell<Vec<T>>>>);

impl<T> Clone for Arr<T> {
    fn clone(&self) -> Self {
        Arr(self.0.clone())
    }
}
impl<T> Default for Arr<T> {
    fn default() -> Self {
        Arr(None)
    }
}

impl<T: Clone + Default> Arr<T> {
    pub fn new(n: i32) -> Arr<T> {
        Arr::of(vec![T::default(); n.max(0) as usize])
    }
}

impl<T: Clone> Arr<T> {
    pub fn of(values: Vec<T>) -> Arr<T> {
        Arr(Some(Rc::new(RefCell::new(values))))
    }
    fn data(&self) -> &Rc<RefCell<Vec<T>>> {
        self.0.as_ref().expect("array is null")
    }
    pub fn is_null(&self) -> bool {
        self.0.is_none()
    }
    pub fn len(&self) -> usize {
        self.data().borrow().len()
    }
    pub fn is_empty(&self) -> bool {
        self.len() == 0
    }
    pub fn get(&self, i: i32) -> T {
        self.data().borrow()[i as usize].clone()
    }
    pub fn set(&self, i: i32, v: T) {
        self.data().borrow_mut()[i as usize] = v;
    }
    pub fn deep_clone(&self) -> Arr<T> {
        Arr::of(self.data().borrow().clone())
    }
    pub fn snapshot(&self) -> Vec<T> {
        self.data().borrow().clone()
    }
}

/// `ArrayList`
pub struct JList<T>(RefCell<Vec<T>>);

impl<T> Default for JList<T> {
    fn default() -> Self {
        JList(RefCell::new(Vec::new()))
    }
}

impl<T: Clone> JList<T> {
    #[allow(clippy::new_ret_no_self)]
    pub fn new() -> Rc<JList<T>> {
        Rc::new(JList::default())
    }
    pub fn add(&self, v: T) -> bool {
        self.0.borrow_mut().push(v);
        true
    }
    pub fn get(&self, i: i32) -> T {
        self.0.borrow()[i as usize].clone()
    }
    pub fn remove(&self, i: i32) -> T {
        self.0.borrow_mut().remove(i as usize)
    }
    pub fn size(&self) -> i32 {
        self.0.borrow().len() as i32
    }
    pub fn is_empty(&self) -> bool {
        self.0.borrow().is_empty()
    }
    pub fn clear(&self) {
        self.0.borrow_mut().clear();
    }
    pub fn snapshot(&self) -> Vec<T> {
        self.0.borrow().clone()
    }
}

const MULTIPLIER: u64 = 0x5_DEEC_E66D;
const MASK: u64 = (1 << 48) - 1;

/// `java.util.Random`
pub struct JRandom(Cell<u64>);

impl Default for JRandom {
    fn default() -> Self {
        static UNIQUE: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(8_682_522_807_148_012);
        let unique = UNIQUE.fetch_add(0x9E37_79B9_7F4A_7C15, std::sync::atomic::Ordering::Relaxed);
        let time = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_nanos() as u64);
        JRandom(Cell::new((unique ^ time ^ MULTIPLIER) & MASK))
    }
}

impl JRandom {
    #[allow(clippy::new_ret_no_self)]
    pub fn new(seed: i64) -> Rc<JRandom> {
        let r = JRandom(Cell::new(0));
        r.set_seed(seed);
        Rc::new(r)
    }
    pub fn unseeded() -> Rc<JRandom> {
        Rc::new(JRandom::default())
    }
    pub fn set_seed(&self, seed: i64) {
        self.0.set((seed as u64 ^ MULTIPLIER) & MASK);
    }
    fn next(&self, bits: u32) -> i32 {
        let seed = self.0.get().wrapping_mul(MULTIPLIER).wrapping_add(0xB) & MASK;
        self.0.set(seed);
        (seed >> (48 - bits)) as u32 as i32
    }
    pub fn next_int(&self, bound: i32) -> i32 {
        assert!(bound > 0, "bound must be positive");
        let mut r = self.next(31);
        let m = bound - 1;
        if bound & m == 0 {
            return ((bound as i64 * r as i64) >> 31) as i32;
        }
        let mut u = r;
        loop {
            r = u % bound;
            if u.wrapping_sub(r).wrapping_add(m) >= 0 {
                return r;
            }
            u = self.next(31);
        }
    }
    pub fn next_float(&self) -> f32 {
        self.next(24) as f32 / (1 << 24) as f32
    }
    pub fn next_boolean(&self) -> bool {
        self.next(1) != 0
    }
    pub fn next_long(&self) -> i64 {
        ((self.next(32) as i64) << 32).wrapping_add(self.next(32) as i64)
    }
}

/// `java.lang.Math`, one name per overload.
pub mod math {
    pub fn abs_f32(v: f32) -> f32 {
        v.abs()
    }
    pub fn abs_f64(v: f64) -> f64 {
        v.abs()
    }
    pub fn abs_i32(v: i32) -> i32 {
        v.wrapping_abs()
    }
    // Java's max / min: NaN wins, and -0.0 is below 0.0
    pub fn max_f32(a: f32, b: f32) -> f32 {
        if a.is_nan() || (a == 0.0 && b == 0.0 && a.is_sign_positive()) {
            a
        } else if a >= b && !(a == 0.0 && b == 0.0) {
            a
        } else {
            b
        }
    }
    pub fn min_f32(a: f32, b: f32) -> f32 {
        if a.is_nan() || (a == 0.0 && b == 0.0 && a.is_sign_negative()) {
            a
        } else if a <= b && !(a == 0.0 && b == 0.0) {
            a
        } else {
            b
        }
    }
    pub fn max_f64(a: f64, b: f64) -> f64 {
        if a.is_nan() || a > b {
            a
        } else {
            b
        }
    }
    pub fn min_f64(a: f64, b: f64) -> f64 {
        if a.is_nan() || a < b {
            a
        } else {
            b
        }
    }
    pub fn max_i32(a: i32, b: i32) -> i32 {
        a.max(b)
    }
    pub fn min_i32(a: i32, b: i32) -> i32 {
        a.min(b)
    }
    pub fn max_i64(a: i64, b: i64) -> i64 {
        a.max(b)
    }
    pub fn min_i64(a: i64, b: i64) -> i64 {
        a.min(b)
    }
    pub fn round_f32(v: f32) -> i32 {
        (v as f64 + 0.5).floor() as i32
    }
    pub fn round_f64(v: f64) -> i64 {
        (v + 0.5).floor() as i64
    }
    pub fn floor_f64(v: f64) -> f64 {
        v.floor()
    }
    pub fn ceil_f64(v: f64) -> f64 {
        v.ceil()
    }
    pub fn sqrt_f64(v: f64) -> f64 {
        v.sqrt()
    }
    pub fn sin_f64(v: f64) -> f64 {
        v.sin()
    }
    pub fn cos_f64(v: f64) -> f64 {
        v.cos()
    }
    pub fn exp_f64(v: f64) -> f64 {
        v.exp()
    }
    pub fn pow_f64(a: f64, b: f64) -> f64 {
        a.powf(b)
    }
    pub fn atan2_f64(y: f64, x: f64) -> f64 {
        y.atan2(x)
    }
    pub fn floor_mod_i32(a: i32, b: i32) -> i32 {
        let r = a.wrapping_rem(b);
        if r != 0 && (r < 0) != (b < 0) {
            r + b
        } else {
            r
        }
    }
    pub fn floor_mod_i64(a: i64, b: i64) -> i64 {
        let r = a.wrapping_rem(b);
        if r != 0 && (r < 0) != (b < 0) {
            r + b
        } else {
            r
        }
    }
}

/// `java.lang.String`, counted in UTF-16 as Java does.
pub mod string {
    pub fn length(s: &str) -> i32 {
        s.encode_utf16().count() as i32
    }
    pub fn char_at(s: &str, i: i32) -> u16 {
        s.encode_utf16().nth(i as usize).unwrap_or(0)
    }
}

/// `AuraEffects.Out`: where the effects go.
pub trait Out {
    #[allow(clippy::too_many_arguments)]
    fn sprite(&self, x: f32, y: f32, z: f32, size: f32, rgb: i32, alpha: f32, shape: i32);
    #[allow(clippy::too_many_arguments)]
    fn beam(&self, x1: f32, y1: f32, z1: f32, x2: f32, y2: f32, z2: f32, width: f32, rgb: i32, alpha: f32);
    /// A flat upright card centred on (x, y, z), facing outwards along (nx, nz), showing atlas `cell`.
    #[allow(clippy::too_many_arguments)]
    fn panel(&self, x: f32, y: f32, z: f32, w: f32, h: f32, nx: f32, nz: f32, cell: i32, rgb: i32, alpha: f32);
    /// A sprite turned by `rot` radians within its quads.
    #[allow(clippy::too_many_arguments)]
    fn sprite_rot(&self, x: f32, y: f32, z: f32, size: f32, rgb: i32, alpha: f32, shape: i32, rot: f32) {
        let _ = rot;
        self.sprite(x, y, z, size, rgb, alpha, shape);
    }
    /// A free quad showing atlas `cell`: four corners (x y z each).
    fn quad(&self, c: Arr<f32>, cell: i32, rgb: i32, alpha: f32) {
        let x = (c.get(0) + c.get(3) + c.get(6) + c.get(9)) / 4.0;
        let y = (c.get(1) + c.get(4) + c.get(7) + c.get(10)) / 4.0;
        let z = (c.get(2) + c.get(5) + c.get(8) + c.get(11)) / 4.0;
        let (a, b, d) = (c.get(6) - c.get(0), c.get(7) - c.get(1), c.get(8) - c.get(2));
        let size = ((a * a + b * b + d * d) as f64).sqrt() as f32 / 2.0;
        let _ = cell;
        // GLOW
        self.sprite(x, y, z, size, rgb, alpha * 0.6, 0);
    }
}
