//! Effects gate, Rust side: the same float stream as gate/ui/DumpEffects.java. usage: effects_gate <out.bin>

use std::cell::{Cell, RefCell};

use velo_ui::effects::java::{math, Arr, Out, Settings};
use velo_ui::effects::{aura, killfx};

#[derive(Default)]
struct Stream {
    bytes: RefCell<Vec<u8>>,
    calls: Cell<u64>,
}

impl Stream {
    fn f(&self, v: f32) {
        let bits = if v.is_nan() { 0x7fc0_0000 } else { v.to_bits() };
        self.bytes.borrow_mut().extend_from_slice(&bits.to_be_bytes());
    }
    fn i(&self, v: i32) {
        self.f(f32::from_bits(v as u32));
    }
    fn call(&self, tag: i32, v: [f32; 4]) {
        self.calls.set(self.calls.get() + 1);
        self.i(tag);
        v.iter().for_each(|x| self.f(*x));
    }
}

impl Out for Stream {
    fn sprite(&self, x: f32, y: f32, z: f32, size: f32, rgb: i32, alpha: f32, shape: i32) {
        self.call(1, [x, y, z, size]);
        self.i(rgb);
        self.f(alpha);
        self.i(shape);
    }
    fn sprite_rot(&self, x: f32, y: f32, z: f32, size: f32, rgb: i32, alpha: f32, shape: i32, rot: f32) {
        self.call(2, [x, y, z, size]);
        self.i(rgb);
        self.f(alpha);
        self.i(shape);
        self.f(rot);
    }
    fn beam(&self, x1: f32, y1: f32, z1: f32, x2: f32, y2: f32, z2: f32, width: f32, rgb: i32, alpha: f32) {
        self.call(3, [x1, y1, z1, x2]);
        self.f(y2);
        self.f(z2);
        self.f(width);
        self.i(rgb);
        self.f(alpha);
    }
    fn panel(&self, x: f32, y: f32, z: f32, w: f32, h: f32, nx: f32, nz: f32, cell: i32, rgb: i32, alpha: f32) {
        self.call(4, [x, y, z, w]);
        self.f(h);
        self.f(nx);
        self.f(nz);
        self.i(cell);
        self.i(rgb);
        self.f(alpha);
    }
    fn quad(&self, c: Arr<f32>, cell: i32, rgb: i32, alpha: f32) {
        self.call(5, [c.get(0), c.get(1), c.get(2), c.get(3)]);
        for k in 4..12 {
            self.f(c.get(k));
        }
        self.i(cell);
        self.i(rgb);
        self.f(alpha);
    }
}

fn main() {
    let path = std::env::args().nth(1).expect("out");
    let o = Stream::default();
    let settings = [
        Settings::default(),
        Settings::new(1.4, 2.0, 1.8, 0),
        Settings::new(0.7, 0.5, 0.4, aura::RAINBOW),
        Settings::new(1.1, 1.3, 2.0, aura::custom(0x33CC77)),
        Settings::new(1.0, 1.0, 1.0, 3),
    ];
    for (ordinal, kind) in aura::Kind::VALUES.into_iter().enumerate() {
        o.i(aura::accent(kind, settings[0]));
        o.f(aura::preview_drop(kind));
        for (s, &set) in settings.iter().enumerate() {
            aura::set_particle_scale(if s == 4 { 0.5 } else { 1.0 });
            let e = aura::Emitter::new(kind);
            e.random.get().set_seed(1234 + ordinal as i64 * 31 + s as i64);
            for frame in 0..150 {
                let (px, py, pz) = (frame as f64 * 0.013, 64.0 + math::sin_f64(frame as f64 * 0.05) * 0.1, -3.0 + frame as f64 * 0.007);
                e.ground(if frame % 50 < 10 { f32::NAN } else { -0.02 * (frame % 7) as f32 });
                let dt = if frame % 23 == 0 { 0.09 } else { 1.0 / 30.0 };
                e.update(dt, set, px, py, pz);
                if frame % 11 == 10 || frame < 3 {
                    e.draw(set, px, py, pz, &o);
                    o.i(-77);
                }
            }
        }
    }
    for shape in 0..40 {
        for flags in [0, aura::FLAT, aura::UPRIGHT, aura::FACING] {
            o.i(aura::cell(shape | flags));
            o.i(aura::upright(shape | flags) as i32);
            o.i(aura::flat(shape | flags) as i32);
            o.i(aura::facing(shape | flags) as i32);
        }
    }
    aura::set_particle_scale(1.0);
    for kind in killfx::Kind::VALUES {
        o.i(killfx::accent(kind, settings[0]));
        o.f(killfx::duration(kind));
        o.f(killfx::highlight(kind));
        let framing = killfx::preview_framing(kind);
        for k in 0..framing.len() as i32 {
            o.f(framing.get(k));
        }
        for (s, &set) in settings.iter().enumerate() {
            let burst = killfx::Burst::new(kind, 7 + s as i64 * 1000).facing(0.3 + s as f64, -0.8);
            for frame in 0..110 {
                let dt = if frame % 17 == 0 { 0.07 } else { 1.0 / 30.0 };
                burst.update(dt, set);
                if frame % 4 == 1 || frame < 3 {
                    burst.draw(set, &o);
                    o.i(-78);
                }
                o.i(burst.done() as i32);
                o.f(burst.time());
            }
        }
    }
    std::fs::write(path, o.bytes.borrow().as_slice()).unwrap();
    println!("calls {}", o.calls.get());
}
