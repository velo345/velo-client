//! The Rust side of gate/world/GameGate.java: the same script, the same state dumps and frame pictures.
//! Usage: gate_game script.txt outdir

use std::io::Write;
use std::path::PathBuf;
use std::sync::Arc;
use velo_canvas::Color;
use velo_world::arcade::{Arcade, KeyKind, Options, BLOCKS, SNAKE, WORLD};
use velo_world::coop::NoSocial;
use velo_world::items;
use velo_world::java::{self, Unseeded};
use velo_world::level::{Level, LevelId};
use velo_world::shared::{Key, MouseButton, MouseEvent, MouseKind};

struct Gate {
    arcade: Arcade,
    now: i64,
    saved: String,
    out: std::io::BufWriter<std::fs::File>,
    dir: PathBuf,
}

fn key(name: &str) -> Key {
    match name {
        "A" => Key::A,
        "B" => Key::B,
        "C" => Key::C,
        "D" => Key::D,
        "E" => Key::E,
        "F" => Key::F,
        "I" => Key::I,
        "Q" => Key::Q,
        "S" => Key::S,
        "W" => Key::W,
        "X" => Key::X,
        "UP" => Key::Up,
        "DOWN" => Key::Down,
        "LEFT" => Key::Left,
        "RIGHT" => Key::Right,
        "SPACE" => Key::Space,
        "ENTER" => Key::Enter,
        "ESCAPE" => Key::Escape,
        "TAB" => Key::Tab,
        "F11" => Key::F11,
        n if n.starts_with("DIGIT") => Key::Digit(n[5..].parse().unwrap()),
        _ => Key::Other,
    }
}

impl Gate {
    fn dump(&mut self) {
        let mut s = String::new();
        self.arcade.gate_dump(&mut s);
        self.out.write_all(s.as_bytes()).unwrap();
    }

    fn frame(&mut self) {
        self.now += 16_666_667;
        let (w, h) = (self.arcade.canvas().width(), self.arcade.canvas().height());
        if let Some(mut g) = self.arcade.canvas().graphics() {
            g.clear_rect(0.0, 0.0, w, h);
        }
        if self.arcade.running() {
            if self.arcade.gate_tick(self.now) {
                self.out.write_all(b"T ConcurrentModificationException\n").unwrap();
                if let Some(mut g) = self.arcade.canvas().graphics() {
                    g.set_global_alpha(1.0);
                }
            }
        }
    }

    fn snapshot(&mut self, name: &str) {
        let canvas = self.arcade.canvas();
        let (w, h) = (canvas.width() as i32, canvas.height() as i32);
        let mut bytes = Vec::new();
        bytes.extend_from_slice(&w.to_be_bytes());
        bytes.extend_from_slice(&h.to_be_bytes());
        for p in canvas.read_argb() {
            bytes.extend_from_slice(&p.to_be_bytes());
        }
        std::fs::write(self.dir.join(format!("{name}.rust.argb")), bytes).unwrap();
    }

    fn run(&mut self, line: &str) {
        let a: Vec<&str> = line.split(' ').collect();
        let int = |i: usize| a[i].parse::<i32>().unwrap();
        let num = |i: usize| a[i].parse::<f64>().unwrap();
        let arc = &mut self.arcade;
        match a[0] {
            "" => {}
            c if c.starts_with('#') => {}
            "size" => arc.resize(num(1), num(2)),
            "skin" => {
                let png = (a[1] != "-").then(|| std::fs::read(a[1]).unwrap());
                arc.set_skin(png.as_deref(), a[2] == "true");
            }
            "seed" => arc.world.new_world(a[1].parse().unwrap()),
            "start" => arc.start(),
            "rest" => arc.rest(),
            "suspend" => arc.suspend(),
            "tick" => {
                for _ in 0..int(1) {
                    self.frame();
                    self.dump();
                }
            }
            "skip" => {
                for _ in 0..int(1) {
                    self.frame();
                    self.arcade.sh.audio.drain_voices();
                }
                self.dump();
            }
            "key" => {
                let kind = if a[2] == "down" { KeyKind::Pressed } else { KeyKind::Released };
                arc.handle_key(key(a[1]), kind, a.len() > 3 && a[3] == "ctrl");
            }
            "mouse" => {
                let kind = match a[1] {
                    "pressed" => MouseKind::Pressed,
                    "released" => MouseKind::Released,
                    "dragged" => MouseKind::Dragged,
                    "exited" => MouseKind::Exited,
                    _ => MouseKind::Moved,
                };
                let button = match a[4] {
                    "primary" => MouseButton::Primary,
                    "secondary" => MouseButton::Secondary,
                    _ => MouseButton::None,
                };
                arc.gate_canvas_mouse(MouseEvent { kind, x: num(2), y: num(3), button });
            }
            "scroll" => arc.gate_canvas_scroll(num(1)),
            "tour" => {
                if arc.tour(a[1]) {
                    self.out.write_all(b"T tour ConcurrentModificationException\n").unwrap();
                }
            }
            "tp" => arc.world.gate_place(num(1), num(2)),
            "gate" => {
                let i = int(1) as usize;
                let (x, y) = (arc.world.world.gate_x(i) as f64 + 2.5, (arc.world.world.gate_y(i) + 1) as f64 - 1e-3);
                arc.world.gate_place(x, y);
            }
            "tile" => {
                let level = arc.world.level;
                arc.world.level_mut(level).set(int(1), int(2), int(3));
            }
            "give" => {
                arc.world.core.give(&mut arc.sh, int(1), int(2));
                arc.gate_after_call();
            }
            "cleared" => arc.world.world.set_cleared(int(1) as usize, true),
            "health" => {
                arc.world.max_health = int(1);
                arc.world.health = int(1);
            }
            "armor" => arc.world.armor = int(1),
            "select" => arc.world.core.select(&mut arc.sh, int(1)),
            "puzzle" => {
                let LevelId::Dungeon(d) = arc.world.level else { panic!("not in a dungeon") };
                let dg = arc.world.dungeon(d);
                let piece = dg.puzzle[int(1) as usize % dg.puzzle.len()];
                arc.world.gate_place(piece[0] as f64 + num(2), (piece[1] + 1) as f64 - 1e-3);
            }
            "solve" => {
                use velo_world::dungeon::Riddle;
                let LevelId::Dungeon(d) = arc.world.level else { panic!("not in a dungeon") };
                let dg = arc.world.dungeon(d);
                for (i, p) in dg.puzzle.clone().iter().enumerate() {
                    match dg.riddle {
                        Riddle::Levers => dg.set(p[0], p[1], items::LEVER_ON),
                        Riddle::Runes => dg.set(p[0], p[1], items::RUNE_LIT),
                        Riddle::Keys => dg.set(p[0], p[1], items::AIR),
                        Riddle::Plates => dg.set(p[0], p[1] - 1, items::CRATE),
                        Riddle::Braziers => dg.set(p[0], p[1], items::BRAZIER_LIT),
                        Riddle::Glyphs => dg.set(p[0], p[1], items::GLYPH + dg.glyph_target[i]),
                    }
                }
            }
            "arena" => {
                let LevelId::Dungeon(d) = arc.world.level else { panic!("not in a dungeon") };
                let dg = arc.world.dungeon(d);
                let (x, y) = (dg.boss_x - num(1), dg.boss_y);
                arc.world.gate_place(x, y);
            }
            "bosshit" => {
                arc.world.gate_boss_hit(&mut arc.sh, int(1), int(2));
                arc.gate_after_call();
            }
            "mobhit" => {
                arc.world.gate_mob_hit(&mut arc.sh, int(1));
                arc.gate_after_call();
            }
            "menu" => arc.toggle_menu(),
            "inv" => {
                arc.toggle_inventory();
                arc.gate_after_call();
            }
            "slot" => arc.gate_click_slot(int(1) as usize, a[2] == "1"),
            "recipe" => arc.gate_click_recipe(int(1) as usize),
            "buy" => arc.gate_buy(int(1) as usize),
            "traderoom" => arc.world.core.shop = arc.world.trades(),
            "switch" => arc.gate_switch(match a[1] {
                "snake" => SNAKE,
                "blocks" => BLOCKS,
                _ => WORLD,
            }),
            "save" => {
                self.saved = arc.save_object().to_string();
                writeln!(self.out, "J {}", self.saved).unwrap();
            }
            "reload" => {
                let saved = self.saved.clone();
                arc.gate_load(&saved).unwrap();
            }
            "writesave" => std::fs::write(self.dir.join(a[1]), arc.save_object().to_string()).unwrap(),
            "frame" => {
                self.frame();
                self.dump();
                self.snapshot(a[1]);
            }
            other => panic!("unknown command {other}"),
        }
    }
}

fn main() {
    let mut args = std::env::args().skip(1);
    let script = std::fs::read_to_string(args.next().expect("script")).unwrap();
    let dir = PathBuf::from(args.next().expect("outdir"));
    std::fs::create_dir_all(&dir).unwrap();
    java::set_splittable_defaulter(0x5EED);
    java::pin_unseeded(Unseeded::Liquids, Some(5));
    java::pin_unseeded(Unseeded::BlockfallChance, Some(6));
    java::pin_unseeded(Unseeded::BlockfallShuffle, Some(8));
    let arcade = Arcade::new(Options {
        accent: Color::web("#D7262D"),
        background: Color::web("#0C0A0A"),
        on_accent: Color::WHITE,
        root: dir.join("root"),
        tour: true,
        social: Arc::new(NoSocial),
    });
    arcade.audio().force_running();
    let out = std::io::BufWriter::with_capacity(1 << 20, std::fs::File::create(dir.join("rust.txt")).unwrap());
    let mut gate = Gate { arcade, now: 0, saved: String::new(), out, dir };
    for line in script.lines() {
        let line = line.trim();
        let ok = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| gate.run(line)));
        if ok.is_err() {
            writeln!(gate.out, "script line failed: {line}").unwrap();
            gate.out.flush().unwrap();
            std::process::exit(1);
        }
    }
    gate.out.flush().unwrap();
}
