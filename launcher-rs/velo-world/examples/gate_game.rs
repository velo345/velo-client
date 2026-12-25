//! The Rust side of gate/world/GameGate.java: the same script, the same state dumps and frame pictures.
//! Usage: gate_game script.txt outdir

use std::io::Write;
use std::path::PathBuf;
use std::sync::Arc;
use velo_canvas::{skia_safe, Color};
use velo_world::arcade::{Arcade, KeyKind, Options, BLOCKS, SNAKE, WORLD};
use velo_world::coop::{CoopLink, PartyState, Social};
use velo_world::gson;
use std::collections::{BTreeMap, VecDeque};
use std::sync::Mutex;
use velo_world::items;
use velo_world::java::{self, Unseeded};
use velo_world::level::{Level, LevelId};
use velo_world::shared::{Key, MouseButton, MouseEvent, MouseKind};

/// The party the script pretends to be in (nothing here ever touches the network).
#[derive(Default)]
struct GateSocial {
    /// (party, session token, my uuid, my name)
    state: Mutex<(Option<PartyState>, Option<String>, Option<String>, String)>,
}

impl Social for GateSocial {
    fn party(&self) -> Option<PartyState> {
        self.state.lock().unwrap().0.clone()
    }
    fn session_token(&self) -> Option<String> {
        self.state.lock().unwrap().1.clone()
    }
    fn my_uuid(&self) -> Option<String> {
        self.state.lock().unwrap().2.clone()
    }
    fn my_name(&self) -> String {
        let name = self.state.lock().unwrap().3.clone();
        if name.is_empty() {
            "Player".into()
        } else {
            name
        }
    }
}

#[derive(Default)]
struct LinkState {
    peers: Vec<String>,
    inbox: VecDeque<gson::Object>,
    /// What went out since the last dump, per peer.
    sent: BTreeMap<String, Vec<String>>,
    closed: bool,
}

impl LinkState {
    fn deliver(&mut self, to: &str, line: String) {
        self.sent.entry(to.to_string()).or_default().push(line);
    }
}

struct FakeLink {
    host: bool,
    state: Arc<Mutex<LinkState>>,
}

impl CoopLink for FakeLink {
    fn is_host(&self) -> bool {
        self.host
    }
    fn alive(&self) -> bool {
        !self.state.lock().unwrap().closed
    }
    fn peer_count(&self) -> usize {
        self.state.lock().unwrap().peers.len()
    }
    fn send(&mut self, msg: &gson::Object) {
        let mut s = self.state.lock().unwrap();
        for p in s.peers.clone() {
            s.deliver(&p, msg.to_string());
        }
    }
    fn send_to(&mut self, peer: &str, msg: &gson::Object) {
        let mut s = self.state.lock().unwrap();
        if s.peers.iter().any(|p| p == peer) {
            s.deliver(peer, msg.to_string());
        }
    }
    fn send_except(&mut self, peer: &str, msg: &gson::Object) {
        let mut s = self.state.lock().unwrap();
        for p in s.peers.clone() {
            if p != peer {
                s.deliver(&p, msg.to_string());
            }
        }
    }
    fn drop_peer(&mut self, peer: &str) {
        self.state.lock().unwrap().peers.retain(|p| p != peer);
    }
    fn drain(&mut self) -> Vec<gson::Object> {
        self.state.lock().unwrap().inbox.drain(..).collect()
    }
    fn close(&mut self) {
        let mut s = self.state.lock().unwrap();
        s.closed = true;
        s.peers.clear();
    }
}

struct Gate {
    social: Arc<GateSocial>,
    link: Arc<Mutex<LinkState>>,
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
        for (peer, lines) in std::mem::take(&mut self.link.lock().unwrap().sent) {
            for line in lines {
                s.push_str(&format!("N {peer} {line}\n"));
            }
        }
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

    /// The whole arcade, menus included, as a host shows it.
    fn shot(&mut self, name: &str) {
        let (w, h) = (self.arcade.canvas().width() as i32, self.arcade.canvas().height() as i32);
        let mut surface = skia_safe::surfaces::raster_n32_premul((w, h)).unwrap();
        surface.canvas().clear(skia_safe::Color::TRANSPARENT);
        self.arcade.draw(surface.canvas());
        let info = skia_safe::ImageInfo::new((w, h), skia_safe::ColorType::BGRA8888, skia_safe::AlphaType::Unpremul, None);
        let mut pixels = vec![0u8; (w * h * 4) as usize];
        assert!(surface.read_pixels(&info, &mut pixels, (w * 4) as usize, (0, 0)));
        let mut bytes = Vec::with_capacity(pixels.len() + 8);
        bytes.extend_from_slice(&w.to_be_bytes());
        bytes.extend_from_slice(&h.to_be_bytes());
        for p in pixels.chunks_exact(4) {
            bytes.extend_from_slice(&u32::from_le_bytes([p[0], p[1], p[2], p[3]]).to_be_bytes());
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
            "social" => {
                // social <me> <leader> <my name> <member,member,...> | social -
                let mut state = self.social.state.lock().unwrap();
                *state = if a[1] == "-" {
                    Default::default()
                } else {
                    let members = a[4].split(',').map(str::to_string).collect();
                    (Some(PartyState { members, leader: a[2].to_string() }), Some("gate-token".into()), Some(a[1].to_string()), a[3].to_string())
                };
                drop(state);
                arc.world.gate_no_connect();
            }
            "coop" => {
                self.link = Default::default();
                let host = a[1] == "host";
                if !host {
                    self.link.lock().unwrap().peers.push("host".into());
                }
                arc.world.gate_set_link(Box::new(FakeLink { host, state: self.link.clone() }));
            }
            "peer" => {
                let mut s = self.link.lock().unwrap();
                s.peers.retain(|p| p != a[1]);
                s.peers.push(a[1].to_string());
                let mut joined = gson::Object::new();
                joined.add("t", "_join");
                joined.add("_from", a[1]);
                joined.add("name", a[2]);
                s.inbox.push_back(joined);
            }
            "left" => {
                let mut s = self.link.lock().unwrap();
                s.peers.retain(|p| p != a[1]);
                let mut left = gson::Object::new();
                left.add("t", "_leave");
                left.add("_from", a[1]);
                s.inbox.push_back(left);
            }
            "recv" => {
                let json = line.splitn(3, ' ').nth(2).unwrap();
                let mut msg = gson::parse_object(json).unwrap();
                msg.add("_from", a[1]);
                self.link.lock().unwrap().inbox.push_back(msg);
            }
            "ff" => arc.world.set_friendly_fire(&mut arc.sh, a[1] == "1"),
            "noconnect" => arc.world.gate_no_connect(),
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
            "pointer" => {
                let kind = match a[1] {
                    "pressed" => MouseKind::Pressed,
                    "released" => MouseKind::Released,
                    "moved" => MouseKind::Moved,
                    "dragged" => MouseKind::Dragged,
                    other => panic!("pointer {other}"),
                };
                let button = match a[4] {
                    "primary" => MouseButton::Primary,
                    "secondary" => MouseButton::Secondary,
                    _ => MouseButton::None,
                };
                arc.mouse(MouseEvent { kind, x: num(2), y: num(3), button });
            }
            "shot" => {
                self.frame();
                self.dump();
                self.shot(a[1]);
            }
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
    let social = Arc::new(GateSocial::default());
    // a scenario with `social` lines runs like a real launcher (not the tour: the arcade loads and saves arcade.json)
    let tour = !script.lines().any(|l| l.starts_with("social "));
    let _ = std::fs::remove_dir_all(dir.join("root"));
    let arcade = Arcade::new(Options {
        accent: Color::web("#D7262D"),
        background: Color::web("#0C0A0A"),
        on_accent: Color::WHITE,
        root: dir.join("root"),
        tour,
        social: social.clone(),
    });
    if !tour {
        std::fs::create_dir_all(dir.join("root")).unwrap();
        arcade.sh.audio.set_tour(false);
    }
    arcade.audio().force_running();
    let out = std::io::BufWriter::with_capacity(1 << 20, std::fs::File::create(dir.join("rust.txt")).unwrap());
    let mut gate = Gate { social, link: Default::default(), arcade, now: 0, saved: String::new(), out, dir };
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
