//! Mirrors `SnakeGame`: Snake, made of your skin - the head is your face (turned the way it crawls), the body is cut
//! from your shirt and the tail is your legs. Rubies make it longer and faster. Moves on a grid but is drawn gliding
//! between cells.

use crate::backdrop::mix;
use crate::game::MiniGame;
use crate::gson::Object;
use crate::items;
use crate::java::SplittableRandom;
use crate::shared::{banner, label, Key, Shared};
use crate::sim::Cme;
use std::collections::VecDeque;
use velo_canvas::{Color, CycleMethod, GraphicsContext, Image, RadialGradient, Stop};

pub struct SnakeGame {
    random: SplittableRandom,
    cols: i32,
    rows: i32,
    body: Vec<[i32; 2]>,
    previous: Vec<[i32; 2]>,
    dx: i32,
    dy: i32,
    turns: VecDeque<[i32; 2]>,
    timer: f64,
    grow: i32,
    food: Option<[i32; 2]>,
    started: bool,
    alive: bool,
    dead_for: f64,
    score: i32,
    best: i32,
    t: f64,
    shirt_dark: Option<Image>,
    cell: f64,
    ox: f64,
    oy: f64,
}

impl Default for SnakeGame {
    fn default() -> Self {
        SnakeGame::new()
    }
}

impl SnakeGame {
    pub fn new() -> SnakeGame {
        SnakeGame {
            random: SplittableRandom::unseeded(),
            cols: 0,
            rows: 0,
            body: Vec::new(),
            previous: Vec::new(),
            dx: 1,
            dy: 0,
            turns: VecDeque::new(),
            timer: 0.0,
            grow: 0,
            food: None,
            started: false,
            alive: true,
            dead_for: 0.0,
            score: 0,
            best: 0,
            t: 0.0,
            shirt_dark: None,
            cell: 0.0,
            ox: 0.0,
            oy: 0.0,
        }
    }

    fn step(&self) -> f64 {
        f64::max(0.065, 0.135 - self.body.len() as f64 * 0.0018)
    }

    fn reset(&mut self) {
        let cy = self.rows / 2;
        self.body = (0..4).map(|i| [self.cols / 3 - i, cy]).collect();
        self.previous = self.body.clone();
        self.dx = 1;
        self.dy = 0;
        self.turns.clear();
        self.grow = 0;
        self.score = 0;
        self.alive = true;
        self.dead_for = 0.0;
        self.started = false;
        self.place_food();
    }

    fn place_food(&mut self) {
        for _ in 0..500 {
            let x = self.random.next_int(self.cols);
            let y = self.random.next_int(self.rows);
            if !self.body.iter().any(|p| p[0] == x && p[1] == y) {
                self.food = Some([x, y]);
                return;
            }
        }
    }

    fn tick(&mut self, sh: &mut Shared) {
        if let Some(turn) = self.turns.pop_front() {
            self.dx = turn[0];
            self.dy = turn[1];
            sh.play1("turn");
        }
        self.previous = self.body.clone();
        let head = self.body[0];
        let nx = head[0] + self.dx;
        let ny = head[1] + self.dy;
        let mut hit = nx < 0 || ny < 0 || nx >= self.cols || ny >= self.rows;
        let mut i = 0;
        while i < self.body.len() - if self.grow > 0 { 0 } else { 1 } && !hit {
            if self.body[i] == [nx, ny] {
                hit = true;
            }
            i += 1;
        }
        if hit {
            self.die(sh);
            return;
        }
        self.body.insert(0, [nx, ny]);
        if self.grow > 0 {
            self.grow -= 1;
        } else {
            self.body.pop();
        }
        if self.previous.len() > self.body.len() {
            self.previous.pop();
        }
        while self.previous.len() < self.body.len() {
            self.previous.push(self.body[self.previous.len()]);
        }
        if self.food == Some([nx, ny]) {
            self.grow += 2;
            self.score += 1;
            sh.play1("eat");
            let (x, y) = self.cell_center(nx, ny);
            sh.burst(x, y, Color::web("#FF4A52"), 14, 0.0);
            self.place_food();
        }
    }

    fn die(&mut self, sh: &mut Shared) {
        self.alive = false;
        self.best = self.best.max(self.score);
        sh.play1("gameover");
        sh.shake(10.0);
        for i in 0..self.body.len() {
            let (x, y) = self.cell_center(self.body[i][0], self.body[i][1]);
            sh.burst(x, y, if i == 0 { Color::web("#F4EFEE") } else { Color::web("#D7262D") }, 4, 300.0);
        }
    }

    fn cell_center(&self, x: i32, y: i32) -> (f64, f64) {
        (self.ox + (x as f64 + 0.5) * self.cell, self.oy + (y as f64 + 0.5) * self.cell)
    }

    fn layout(&mut self, w: f64, h: f64) {
        let target = if h >= 620.0 { 30.0 } else { 24.0 };
        if self.cols == 0 {
            self.cols = 10.max(((w - 56.0) / target) as i32);
            self.rows = 8.max(((h - 110.0) / target) as i32);
            self.reset();
        }
        self.cell = f64::min((w - 56.0) / self.cols as f64, (h - 110.0) / self.rows as f64).floor();
        self.ox = crate::java::roundf((w - self.cols as f64 * self.cell) / 2.0);
        self.oy = crate::java::roundf(56.0 + (h - 56.0 - 30.0 - self.rows as f64 * self.cell) / 2.0);
    }

    /// Screenshot tour: a long, winding snake about to eat.
    pub fn tour_setup(&mut self) {
        if self.cols == 0 {
            self.cols = 26;
            self.rows = 12;
        }
        self.body = vec![
            [14, 5], [13, 5], [12, 5], [11, 5], [10, 5], [10, 6], [10, 7], [11, 7], [12, 7], [13, 7], [14, 7], [15, 7], [16, 7], [16, 8],
            [16, 9], [15, 9], [14, 9], [13, 9],
        ];
        self.previous = self.body.clone();
        self.dx = 1;
        self.dy = 0;
        self.food = Some([17, 5]);
        self.started = true;
        self.alive = true;
        self.score = 14;
        self.best = 31;
    }

    /// For the determinism gate.
    pub fn dump(&self, out: &mut String) {
        use crate::gate_fmt::{b, d, list};
        use std::fmt::Write;
        let cells = |v: &[[i32; 2]]| list(v.iter().map(|p| format!("{},{}", p[0], p[1])));
        let turns: Vec<[i32; 2]> = self.turns.iter().copied().collect();
        let _ = writeln!(
            out,
            "N {}x{} d={},{} timer={} grow={} food={} flags={}{} dead={} score={},{} t={} body={} prev={} turns={} rnd={}",
            self.cols,
            self.rows,
            self.dx,
            self.dy,
            d(self.timer),
            self.grow,
            self.food.map_or("-".to_string(), |f| format!("{},{}", f[0], f[1])),
            b(self.started),
            b(self.alive),
            d(self.dead_for),
            self.score,
            self.best,
            d(self.t),
            cells(&self.body),
            cells(&self.previous),
            cells(&turns),
            self.random.state()
        );
    }
}

fn shade(image: &Image) -> Image {
    let px = image.pixels().iter().map(|&p| items::shade(p, 0.82)).collect();
    Image::from_argb(image.pixel_width(), image.pixel_height(), px)
}

impl MiniGame for SnakeGame {
    fn id(&self) -> &'static str {
        "snake"
    }

    fn music(&mut self) -> String {
        "snake".into()
    }

    fn update(&mut self, sh: &mut Shared, dt: f64) -> Result<(), Cme> {
        self.t += dt;
        if self.cols == 0 {
            return Ok(());
        }
        if !self.alive {
            self.dead_for += dt;
            return Ok(());
        }
        if !self.started {
            return Ok(());
        }
        self.timer += dt;
        while self.timer >= self.step() {
            self.timer -= self.step();
            self.tick(sh);
            if !self.alive {
                break;
            }
        }
        Ok(())
    }

    fn render(&mut self, sh: &mut Shared, g: &mut GraphicsContext, w: f64, h: f64, time: f64) {
        sh.backdrop.draw(g, w, h, time * 14.0, 0.0, time);
        self.layout(w, h);
        let (cell, ox, oy) = (self.cell, self.ox, self.oy);
        let (cols, rows) = (self.cols, self.rows);
        g.set_fill(Color::rgba(20, 14, 15, 0.82));
        g.fill_round_rect(ox - 8.0, oy - 8.0, cols as f64 * cell + 16.0, rows as f64 * cell + 16.0, 14.0, 14.0);
        for y in 0..rows {
            for x in 0..cols {
                if (x + y) % 2 == 0 {
                    g.set_fill(Color::rgba(255, 240, 240, 0.025));
                    g.fill_rect(ox + x as f64 * cell, oy + y as f64 * cell, cell, cell);
                }
            }
        }
        g.set_stroke(mix(sh.backdrop.background(), sh.backdrop.accent(), 0.45));
        g.set_line_width(2.0);
        g.stroke_round_rect(ox - 8.0, oy - 8.0, cols as f64 * cell + 16.0, rows as f64 * cell + 16.0, 14.0, 14.0);

        if let Some(food) = self.food {
            let (cx, cy) = self.cell_center(food[0], food[1]);
            let bob = (self.t * 4.0).sin() * cell * 0.06;
            g.set_fill(RadialGradient::new(
                cx,
                cy,
                cell * 1.4,
                false,
                CycleMethod::NoCycle,
                &[Stop::new(0.0, Color::rgba(255, 60, 70, 0.35 + 0.1 * (self.t * 5.0).sin())), Stop::new(1.0, Color::TRANSPARENT)],
            ));
            g.fill_rect(cx - cell * 1.5, cy - cell * 1.5, cell * 3.0, cell * 3.0);
            g.draw_image_sized(&items::icon(items::RUBY), cx - cell * 0.5, cy - cell * 0.5 + bob, cell, cell);
        }

        let rig = sh.rig.clone();
        if self.shirt_dark.is_none() {
            if let Some(rig) = &rig {
                self.shirt_dark = Some(shade(&rig.shirt));
            }
        }
        let a = if self.alive && self.started { f64::min(1.0, self.timer / self.step()) } else { 1.0 };
        if self.alive {
            for i in (0..self.body.len()).rev() {
                let now = self.body[i];
                let before = if i < self.previous.len() { self.previous[i] } else { now };
                let x = ox + (before[0] as f64 + (now[0] - before[0]) as f64 * a) * cell;
                let y = oy + (before[1] as f64 + (now[1] - before[1]) as f64 * a) * cell;
                let Some(rig) = &rig else {
                    g.set_fill(Color::web("#D7262D"));
                    g.fill_rect(x + 1.0, y + 1.0, cell - 2.0, cell - 2.0);
                    continue;
                };
                if i == 0 {
                    let angle = if self.dx == 1 {
                        90.0
                    } else if self.dx == -1 {
                        -90.0
                    } else if self.dy == 1 {
                        180.0
                    } else {
                        0.0
                    };
                    g.save();
                    g.translate(x + cell / 2.0, y + cell / 2.0);
                    g.rotate(angle);
                    let s = cell * 1.12;
                    g.set_fill(Color::rgba(0, 0, 0, 0.4));
                    g.fill_rect(-s / 2.0 + 2.0, -s / 2.0 + 3.0, s, s);
                    g.set_fill(Color::web("#F4EFEE"));
                    g.fill_rect(-s / 2.0 - 2.0, -s / 2.0 - 2.0, s + 4.0, s + 4.0);
                    g.draw_image_sized(&rig.face, -s / 2.0, -s / 2.0, s, s);
                    g.restore();
                } else {
                    let tail = i == self.body.len() - 1;
                    let image: &Image = if tail {
                        &rig.pants
                    } else if i % 2 == 0 {
                        &rig.shirt
                    } else {
                        self.shirt_dark.as_ref().expect("made from the rig")
                    };
                    let inset = if tail { cell * 0.16 } else { cell * 0.08 };
                    // a lit rim around every segment so dark skins still read on the dark board
                    g.set_fill(Color::rgba(0, 0, 0, 0.35));
                    g.fill_rect(x + inset + 2.0, y + inset + 3.0, cell - inset * 2.0, cell - inset * 2.0);
                    g.set_fill(mix(sh.backdrop.accent(), Color::WHITE, 0.15).derive_color(0.0, 1.0, 1.0, 0.9));
                    g.fill_rect(x + inset - 1.5, y + inset - 1.5, cell - inset * 2.0 + 3.0, cell - inset * 2.0 + 3.0);
                    g.draw_image_sized(image, x + inset, y + inset, cell - inset * 2.0, cell - inset * 2.0);
                }
            }
        }

        label(g, "SNAKE", ox, oy - 22.0, 18.0, Color::web("#F4EFEE"), false);
        let score = format!("SCORE {}    BEST {}", self.score, self.best.max(self.score));
        label(g, &score, ox + cols as f64 * cell, oy - 22.0, 13.0, Color::web("#C9B9B6"), true);
        if !self.started && self.alive {
            banner(g, sh, time, w, h, "SNAKE", "Arrow keys or WASD to start", "Eat rubies, don't bite yourself");
        } else if !self.alive && self.dead_for > 0.6 {
            let line = format!("Score {}  \u{b7}  Best {}", self.score, self.best);
            banner(g, sh, time, w, h, "GAME OVER", &line, "Space to play again");
        }
    }

    fn key(&mut self, sh: &mut Shared, code: Key, down: bool) {
        if !down {
            return;
        }
        if !self.alive {
            if (code == Key::Space || code == Key::Enter) && self.dead_for > 0.5 {
                // (the Java game can't die before its board exists)
                if self.cols > 0 {
                    self.reset();
                }
                sh.play1("level");
            }
            return;
        }
        let d = match code {
            Key::Left | Key::A => Some([-1, 0]),
            Key::Right | Key::D => Some([1, 0]),
            Key::Up | Key::W => Some([0, -1]),
            Key::Down | Key::S => Some([0, 1]),
            _ => None,
        };
        let Some(mut d) = d else { return };
        if !self.started {
            self.started = true;
            self.timer = 0.0;
            if d[0] == -1 {
                d = [1, 0]; // can't start backwards into yourself
            }
        }
        let last = self.turns.back().copied().unwrap_or([self.dx, self.dy]);
        if (d[0] == -last[0] && d[1] == -last[1]) || d == last || self.turns.len() >= 2 {
            return;
        }
        self.turns.push_back(d);
    }

    fn restful(&self) -> bool {
        !self.started || (!self.alive && self.dead_for > 4.0)
    }

    fn save(&mut self, out: &mut Object) {
        out.add("snakeBest", self.best.max(self.score));
    }

    fn load(&mut self, _sh: &mut Shared, input: &Object) -> Result<(), String> {
        if input.has("snakeBest") {
            self.best = input.int("snakeBest")?;
        }
        Ok(())
    }
}
