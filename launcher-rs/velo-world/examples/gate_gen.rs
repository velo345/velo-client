//! Prints what the Rust generators make, in the format of gate/world/GenGate.java.
use std::fmt::Write;
use velo_canvas::Image;
use velo_world::gson::double_to_string as ds;
use velo_world::items;
use velo_world as _;
use velo_world::level::Level;
use velo_world::world::{self, World};
use velo_world::dungeon::Dungeon;

fn fnv(mut h: u64, v: u64) -> u64 {
    h ^= v & 0xFF;
    h.wrapping_mul(0x100000001b3)
}

fn fnv_int(mut h: u64, v: i32) -> u64 {
    for i in 0..4 {
        h = fnv(h, (v as u32 >> (i * 8)) as u64);
    }
    h
}

/// JavaFX keeps pixels premultiplied, so `getArgb` hands back a rounded value for translucent ones.
fn fx_read(p: u32) -> u32 {
    let a = p >> 24;
    if a == 0 || a == 255 {
        return if a == 0 { 0 } else { p };
    }
    let ch = |s: u32| {
        let pre = (((p >> s) & 0xFF) * a + 127) / 255;
        ((pre * 255 + a / 2) / a).min(255)
    };
    (a << 24) | (ch(16) << 16) | (ch(8) << 8) | ch(0)
}

fn image(img: &Image) -> u64 {
    let mut h = 0xcbf29ce484222325u64;
    h = fnv_int(h, img.pixel_width() as i32);
    h = fnv_int(h, img.pixel_height() as i32);
    for &p in img.pixels() {
        h = fnv_int(h, fx_read(p) as i32);
    }
    h
}

fn main() {
    let mut out = String::new();
    let seeds: [i64; 5] = [1, 12345, -987654321, 8_123_456_789_012_345_678, 0];
    for seed in seeds {
        writeln!(out, "noise {seed} {} {} {} {} {} {} {}", ds(world::hash(seed, 17)), ds(world::hash(seed, -5000000000)), ds(world::noise1(seed, 3.7)),
            ds(world::noise1(seed, -1234.5678)), ds(world::fractal(seed, 77.7, 3)), ds(world::noise2(seed, 5.5, -9.25)), ds(world::noise2(seed, -1000.1, 333.3))).unwrap();
    }
    for seed in seeds {
        for mode in 0..2 {
            let mut w = World::new(seed);
            if mode == 1 {
                w.set_cleared(0, true);
                w.set_cleared(1, true);
                w.set_cleared(2, true);
            }
            let mut all = 0xcbf29ce484222325u64;
            for cx in -70..=50 {
                let mut h = 0xcbf29ce484222325u64;
                for lx in 0..16 {
                    for y in 0..128 {
                        h = fnv_int(h, w.get(cx * 16 + lx, y));
                    }
                }
                all = fnv_int(all, h as i32);
                all = fnv_int(all, (h >> 32) as i32);
                if cx % 10 == 0 {
                    writeln!(out, "chunk {seed} {mode} {cx} {:x}", h).unwrap();
                }
            }
            writeln!(out, "chunks {seed} {mode} {:x}", all).unwrap();
            let (mut dh, mut bh, mut wh) = (0xcbf29ce484222325u64, 0xcbf29ce484222325u64, 0xcbf29ce484222325u64);
            for x in -1200..800 {
                dh = fnv_int(dh, w.decor_at(x, w.surface(x) - 1));
                dh = fnv_int(dh, w.decor_at(x, w.surface(x) + 20 + (x & 31)));
                bh = fnv_int(bh, w.biome(x));
                bh = fnv_int(bh, w.surface(x));
                bh = fnv_int(bh, if w.is_tree(x) { w.tree_top(x) } else { -1 });
                wh = fnv_int(wh, w.wall_at(x, w.surface(x) + (x & 63) - 4));
                let bw = w.biome_weights(x as f64);
                bh = fnv_int(bh, (bw[1] * 1e6) as i32);
            }
            writeln!(out, "decor {seed} {mode} {:x} biome {:x} wall {:x}", dh, bh, wh).unwrap();
        }
        let w = World::new(seed);
        let mut sb = format!("structs {seed}");
        for r in -8..=8 {
            let s = w.structure_for(r);
            write!(sb, " [{r} {} {} {} {} {} {}", s.kind, s.x0, s.width, s.ground, s.seed, s.smithy).unwrap();
            for h in &s.houses {
                write!(sb, " {}:{}", h[0], h[1]).unwrap();
            }
            sb.push(']');
        }
        writeln!(out, "{sb}").unwrap();
        writeln!(out, "gates {seed} {},{} {},{} {},{}", w.gate_x(0), w.gate_y(0), w.gate_x(1), w.gate_y(1), w.gate_x(2), w.gate_y(2)).unwrap();
        for i in 0..3 {
            let d = Dungeon::new(seed, i);
            let mut h = 0xcbf29ce484222325u64;
            for y in 0..d.height_tiles {
                for x in 0..d.width {
                    h = fnv_int(h, d.get(x, y));
                    h = fnv_int(h, d.decor_at(x, y));
                }
            }
            let mut s = format!("dungeon {seed} {i} {:x} {} start {},{} plaque {},{} target {},{} glyph", h, d.riddle.name(), d.start_x, d.start_y, d.plaque_x, d.plaque_y, d.target_x, d.target_y);
            for g in d.glyph_target {
                write!(s, " {g}").unwrap();
            }
            s.push_str(" rune");
            for g in d.rune_symbol {
                write!(s, " {g}").unwrap();
            }
            s.push_str(" puzzle");
            for p in &d.puzzle {
                write!(s, " {},{}", p[0], p[1]).unwrap();
            }
            s.push_str(" doors");
            for p in &d.doors {
                write!(s, " {},{},{}", p[0], p[1], p[2]).unwrap();
            }
            s.push_str(" traps");
            for p in &d.traps {
                write!(s, " {},{},{},{}", p[0], p[1], p[2], p[3]).unwrap();
            }
            s.push_str(" spawns");
            for p in &d.spawns {
                write!(s, " {},{},{}", p[0], p[1], p[2]).unwrap();
            }
            write!(s, " boss {},{} arena {},{},{},{}", ds(d.boss_x), ds(d.boss_y), d.arena_x0, d.arena_x1, d.arena_y0, d.arena_y1).unwrap();
            writeln!(out, "{s}").unwrap();
        }
    }
    for id in 0..256 {
        if !items::known(id) && id != 0 {
            continue;
        }
        let mut s = format!(
            "item {id} {}|{}|{}|{}|{}|{}|{}|{}|{}|{}|{}|{}|{} icon {:x}",
            items::name(id), items::max_stack(id), ds(items::hardness(id)), items::needs_tier(id), items::pick_tier(id), items::damage(id), items::bow(id),
            items::defense(id), ds(items::glow(id)), items::solid(id), items::clear(id), items::tone(id) as i32, items::text(id), image(&items::icon(id))
        );
        if id < 64 && id > 0 {
            write!(s, " wall {:x} t1 {:x} t2 {:x}", image(&items::wall(id)), image(&items::tile(id, 1, 0)), image(&items::tile(id, 2, 0))).unwrap();
        }
        writeln!(out, "{s}").unwrap();
    }
    for k in 0..14 {
        writeln!(out, "decorimg {k} {:x}", image(&items::decor(k))).unwrap();
    }
    for b in 0..3 {
        for v in 0..3 {
            writeln!(out, "canopy {b} {v} {:x}", image(&items::canopy(b, v))).unwrap();
        }
    }
    for c in 0..4 {
        writeln!(out, "crack {c} {:x}", image(&items::crack(c))).unwrap();
    }
    for (n, r) in items::recipes().iter().enumerate() {
        let st = match r.station {
            items::Station::Hand => "HAND",
            items::Station::Bench => "BENCH",
            items::Station::Anvil => "ANVIL",
        };
        let mut s = format!("recipe {n} {}x{} {st}", r.result.id, r.result.count);
        for need in &r.needs {
            write!(s, " {}x{}", need.id, need.count).unwrap();
        }
        writeln!(out, "{s}").unwrap();
    }
    for kind in 0..=14 {
        let n = if kind == velo_world::actors::VILLAGER { 23 } else { velo_world::mob_art::frames(kind) };
        for f in 0..n {
            if kind == velo_world::actors::VILLAGER && f % 10 > 2 {
                continue;
            }
            writeln!(out, "mobart {kind} {f} {:x} {:x}", image(&velo_world::mob_art::frame(kind, f, false)), image(&velo_world::mob_art::frame(kind, f, true))).unwrap();
        }
    }
    for part in ["warden", "golem", "herald"] {
        for f in [0, 1, 2, 3, 10, 11, 12, 13] {
            writeln!(out, "bossart {part} {f} {:x} {:x}", image(&velo_world::boss_art::get(part, f, false)), image(&velo_world::boss_art::get(part, f, true))).unwrap();
        }
    }
    for part in ["warden_sword", "golem_arm", "herald_hand"] {
        writeln!(out, "bossart {part} 0 {:x} {:x}", image(&velo_world::boss_art::get(part, 0, false)), image(&velo_world::boss_art::get(part, 0, true))).unwrap();
    }
    print!("{out}");
}
