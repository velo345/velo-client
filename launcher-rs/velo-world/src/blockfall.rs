//! Mirrors `BlockfallGame`: a falling-blocks puzzle built from the world's own blocks. Fill a row to clear it; the
//! blocks burst into pixels. Ghost piece, next preview, hard drop, levels that speed up.

use crate::backdrop::mix;
use crate::game::MiniGame;
use crate::gson::Object;
use crate::items;
use crate::java::{JRandom, Unseeded};
use crate::shared::{banner, label, Key, Shared};
use crate::sim::Cme;
use std::cell::RefCell;
use velo_canvas::{BlendMode, Color, CycleMethod, GraphicsContext, RadialGradient, Stop};

const W: i32 = 10;
const H: i32 = 20;
/// The seven four-block shapes, as cells in a 4x4 box. 7: your glowing head (2x2) - clearing it clears the board.
const SHAPES: [[[i32; 2]; 4]; 8] = [
    [[0, 1], [1, 1], [2, 1], [3, 1]],
    [[1, 0], [2, 0], [1, 1], [2, 1]],
    [[1, 0], [0, 1], [1, 1], [2, 1]],
    [[1, 0], [2, 0], [0, 1], [1, 1]],
    [[0, 0], [1, 0], [1, 1], [2, 1]],
    [[0, 0], [0, 1], [1, 1], [2, 1]],
    [[2, 0], [0, 1], [1, 1], [2, 1]],
    [[1, 0], [2, 0], [1, 1], [2, 1]],
];
const HEAD: i32 = 7;
const SKINS: [i32; 7] = [items::RUBY_ORE, items::STONE, items::PLANKS, items::GRASS, items::BRICK, items::IRON_ORE, items::COAL_ORE];

thread_local! {
    /// `Collections.r`: one random source shared by every `Collections.shuffle(list)`.
    static SHUFFLE: RefCell<Option<JRandom>> = const { RefCell::new(None) };
}

fn shuffle(list: &mut [i32]) {
    SHUFFLE.with(|s| s.borrow_mut().get_or_insert_with(|| JRandom::unseeded(Unseeded::BlockfallShuffle)).shuffle(list));
}

/// For the determinism gate.
pub fn reset_shuffle() {
    SHUFFLE.with(|s| *s.borrow_mut() = None);
}

pub struct BlockfallGame {
    board: [[i32; W as usize]; H as usize],
    bag: Vec<i32>,
    kind: i32,
    next: i32,
    cells: Vec<[i32; 2]>,
    px: i32,
    py: i32,
    fall: f64,
    lock: f64,
    lock_moves: i32,
    left: bool,
    right: bool,
    down: bool,
    repeat: f64,
    lines: i32,
    score: i32,
    best: i32,
    started: bool,
    over: bool,
    over_for: f64,
    clearing: Vec<i32>,
    clear_timer: f64,
    t: f64,
    cell: f64,
    bx: f64,
    by: f64,
    since_head: i32,
    nuke: bool,
    chance: JRandom,
}

fn quadrant(c: [i32; 2]) -> i32 {
    c[1] * 2 + (c[0] - 1)
}

fn block_color(value: i32) -> Color {
    Color::web(match value {
        1 => "#D7262D",
        2 => "#6E6772",
        3 => "#8A5A3A",
        4 => "#6C7A43",
        5 => "#5C5560",
        6 => "#C9A27E",
        7 => "#3A3540",
        _ => "#FF6B6F",
    })
}

impl BlockfallGame {
    pub fn new(sh: &mut Shared) -> BlockfallGame {
        let mut g = BlockfallGame {
            board: [[0; W as usize]; H as usize],
            bag: Vec::new(),
            kind: 0,
            next: 0,
            cells: Vec::new(),
            px: 0,
            py: 0,
            fall: 0.0,
            lock: 0.0,
            lock_moves: 0,
            left: false,
            right: false,
            down: false,
            repeat: 0.0,
            lines: 0,
            score: 0,
            best: 0,
            started: false,
            over: false,
            over_for: 0.0,
            clearing: Vec::new(),
            clear_timer: 0.0,
            t: 0.0,
            cell: 0.0,
            bx: 0.0,
            by: 0.0,
            since_head: 0,
            nuke: false,
            chance: JRandom::unseeded(Unseeded::BlockfallChance),
        };
        g.reset(sh);
        g
    }

    fn reset(&mut self, sh: &mut Shared) {
        self.board = [[0; W as usize]; H as usize];
        self.bag.clear();
        self.lines = 0;
        self.score = 0;
        self.over = false;
        self.over_for = 0.0;
        self.started = false;
        self.clearing.clear();
        self.next = self.draw_piece();
        self.spawn(sh);
    }

    fn level(&self) -> i32 {
        self.lines / 10 + 1
    }

    fn draw_piece(&mut self) -> i32 {
        self.since_head += 1;
        if self.since_head > 9 && self.chance.next_double() < 0.11 {
            self.since_head = 0;
            return HEAD;
        }
        if self.bag.is_empty() {
            self.bag = (0..7).collect();
            shuffle(&mut self.bag);
        }
        self.bag.remove(0)
    }

    fn spawn(&mut self, sh: &mut Shared) {
        self.kind = self.next;
        self.next = self.draw_piece();
        self.cells = SHAPES[self.kind as usize].to_vec();
        self.px = 3;
        self.py = -1;
        self.lock = 0.0;
        self.lock_moves = 0;
        self.fall = 0.0;
        if !self.fits(&self.cells, self.px, self.py) {
            self.over = true;
            self.best = self.best.max(self.score);
            sh.play1("gameover");
            sh.shake(8.0);
        }
    }

    fn fits(&self, shape: &[[i32; 2]], x: i32, y: i32) -> bool {
        shape.iter().all(|c| {
            let cx = x + c[0];
            let cy = y + c[1];
            !(cx < 0 || cx >= W || cy >= H) && !(cy >= 0 && self.board[cy as usize][cx as usize] != 0)
        })
    }

    fn rotate(&mut self, sh: &mut Shared) {
        if self.kind == 1 || self.kind == HEAD || self.cells.len() < 4 {
            return; // the square
        }
        let size = if self.kind == 0 { 4 } else { 3 };
        let turned: Vec<[i32; 2]> = self.cells.iter().map(|c| [size - 1 - c[1], c[0]]).collect();
        for kick in [[0, 0], [-1, 0], [1, 0], [-2, 0], [2, 0], [0, -1]] {
            if self.fits(&turned, self.px + kick[0], self.py + kick[1]) {
                self.cells = turned;
                self.px += kick[0];
                self.py += kick[1];
                sh.play1("rotate");
                self.touch_lock();
                return;
            }
        }
    }

    fn touch_lock(&mut self) {
        if self.lock_moves < 12 {
            self.lock = 0.0;
            self.lock_moves += 1;
        }
    }

    fn shift(&mut self, sh: &mut Shared, dx: i32) -> bool {
        if self.fits(&self.cells, self.px + dx, self.py) {
            self.px += dx;
            sh.play1("move");
            self.touch_lock();
            return true;
        }
        false
    }

    fn hard_drop(&mut self, sh: &mut Shared) {
        let mut dropped = 0;
        // (an empty piece would fall forever; there is none while nothing is clearing)
        while !self.cells.is_empty() && self.fits(&self.cells, self.px, self.py + 1) {
            self.py += 1;
            dropped += 1;
        }
        self.score += dropped * 2;
        sh.play1("drop");
        sh.shake(4.0);
        for i in 0..self.cells.len() {
            let c = self.cells[i];
            let (x, y) = self.center(self.px + c[0], self.py + c[1]);
            sh.burst(x, y + self.cell / 2.0, Color::rgba(255, 230, 220, 0.8), 2, 200.0);
        }
        self.place(sh);
    }

    fn place(&mut self, sh: &mut Shared) {
        for i in 0..self.cells.len() {
            let c = self.cells[i];
            let cy = self.py + c[1];
            if cy >= 0 {
                self.board[cy as usize][(self.px + c[0]) as usize] = if self.kind == HEAD { 8 + quadrant(c) } else { self.kind + 1 };
            }
        }
        for y in 0..H {
            if self.board[y as usize].iter().all(|&v| v != 0) {
                self.clearing.push(y);
                if self.board[y as usize].iter().any(|&v| v >= 8) {
                    self.nuke = true;
                }
            }
        }
        if !self.clearing.is_empty() {
            self.clear_timer = 0.28;
            sh.play1("clear");
            let n = self.clearing.len();
            let before = self.level();
            self.score += [0, 100, 300, 500, 800][n.min(4)] * self.level();
            self.lines += n as i32;
            if self.level() > before {
                sh.play1("level");
            }
            if n >= 4 {
                sh.shake(10.0);
            }
            self.cells = Vec::new();
        } else {
            sh.play("place", 0.6, 1.2);
            self.spawn(sh);
        }
    }

    fn finish_clear(&mut self, sh: &mut Shared) {
        if self.nuke {
            // the head went: everything on the board goes with it
            self.nuke = false;
            for y in 0..H {
                for x in 0..W {
                    let v = self.board[y as usize][x as usize];
                    if v != 0 {
                        let (px, py) = self.center(x, y);
                        sh.burst(px, py, block_color(v), 3, 380.0);
                    }
                }
                self.board[y as usize] = [0; W as usize];
            }
            self.score += 2000 * self.level();
            sh.shake(16.0);
            sh.flash(Color::rgba(255, 80, 88, 0.55));
            sh.play1("level");
            sh.play1("whoosh");
            self.clearing.clear();
            self.spawn(sh);
            return;
        }
        for i in 0..self.clearing.len() {
            let row = self.clearing[i];
            for x in 0..W {
                let (px, py) = self.center(x, row);
                sh.burst(px, py, block_color(self.board[row as usize][x as usize]), 3, 420.0);
            }
        }
        self.clearing.sort();
        for i in 0..self.clearing.len() {
            let row = self.clearing[i];
            let mut y = row;
            while y > 0 {
                self.board[y as usize] = self.board[y as usize - 1];
                y -= 1;
            }
            self.board[0] = [0; W as usize];
        }
        self.clearing.clear();
        self.spawn(sh);
    }

    fn center(&self, x: i32, y: i32) -> (f64, f64) {
        (self.bx + (x as f64 + 0.5) * self.cell, self.by + (y as f64 + 0.5) * self.cell)
    }

    fn stat(g: &mut GraphicsContext, x: f64, y: f64, name: &str, value: &str) {
        label(g, name, x, y, 11.0, Color::web("#9C8C89"), false);
        label(g, value, x, y + 18.0, 15.0, Color::web("#F4EFEE"), false);
    }

    /// kind 0..6 = block pieces, 7..10 = the head's quadrants (top left, top right, bottom left, bottom right).
    #[allow(clippy::too_many_arguments)]
    fn block(&self, sh: &Shared, g: &mut GraphicsContext, x: f64, y: f64, size: f64, kind: i32, brightness: f64) {
        if kind >= 7 {
            self.head(sh, g, x, y, size, kind - 7, brightness);
            return;
        }
        g.draw_image_sized(&items::icon(SKINS[kind.max(0) as usize]), x, y, size, size);
        g.set_fill(Color::rgba(255, 255, 255, 0.16));
        g.fill_rect(x, y, size, f64::max(1.0, size / 16.0 * 1.5));
        g.set_fill(Color::rgba(0, 0, 0, 0.28));
        g.fill_rect(x, y + size - f64::max(1.0, size / 16.0 * 2.0), size, f64::max(1.0, size / 16.0 * 2.0));
        if brightness < 1.0 {
            g.set_fill(Color::rgba(10, 8, 8, 1.0 - brightness));
            g.fill_rect(x, y, size, size);
        }
    }

    #[allow(clippy::too_many_arguments)]
    fn head(&self, sh: &Shared, g: &mut GraphicsContext, x: f64, y: f64, size: f64, quadrant: i32, brightness: f64) {
        let pulse = 0.5 + 0.5 * (self.t * 5.0).sin();
        g.set_global_blend_mode(BlendMode::SrcOver); // SCREEN left see-through pixels on the canvas
        let cx = x + if quadrant % 2 == 0 { size } else { 0.0 };
        let cy = y + if quadrant < 2 { size } else { 0.0 };
        g.set_fill(RadialGradient::new(
            cx,
            cy,
            size * 2.2,
            false,
            CycleMethod::NoCycle,
            &[Stop::new(0.0, Color::rgba(255, 70, 80, 0.10 + 0.12 * pulse)), Stop::new(1.0, Color::TRANSPARENT)],
        ));
        g.fill_rect(x - size, y - size, size * 3.0, size * 3.0);
        g.set_global_blend_mode(BlendMode::SrcOver);
        if let Some(rig) = &sh.rig {
            let sx = ((quadrant % 2) * 4) as f64;
            let sy = ((quadrant / 2) * 4) as f64;
            g.draw_image_region(&rig.face, sx, sy, 4.0, 4.0, x, y, size, size);
        } else {
            g.set_fill(Color::web("#D7262D"));
            g.fill_rect(x, y, size, size);
        }
        // glowing rim on the head's outer edges
        g.set_stroke(Color::rgba(255, 120, 125, 0.55 + 0.45 * pulse));
        g.set_line_width(f64::max(1.5, size / 10.0));
        let lw = g.get_line_width() / 2.0;
        if quadrant < 2 {
            g.stroke_line(x, y + lw, x + size, y + lw);
        } else {
            g.stroke_line(x, y + size - lw, x + size, y + size - lw);
        }
        if quadrant % 2 == 0 {
            g.stroke_line(x + lw, y, x + lw, y + size);
        } else {
            g.stroke_line(x + size - lw, y, x + size - lw, y + size);
        }
        if brightness < 1.0 {
            g.set_fill(Color::rgba(10, 8, 8, 1.0 - brightness));
            g.fill_rect(x, y, size, size);
        }
    }

    /// Screenshot tour: a half-built stack with a piece on its way down.
    pub fn tour_setup(&mut self) {
        let mut r = JRandom::new(4);
        for y in H - 9..H {
            let gap = r.next_int(W);
            for x in 0..W {
                if x != gap && (y > H - 6 || r.next_double() < 0.55) {
                    self.board[y as usize][x as usize] = 1 + r.next_int(7);
                }
            }
        }
        self.kind = HEAD;
        self.cells = SHAPES[HEAD as usize].to_vec();
        self.px = 3;
        self.py = 7;
        self.next = 0;
        self.started = true;
        self.lines = 23;
        self.score = 8450;
        self.best = 12200;
    }

    /// For the determinism gate.
    pub fn dump(&self, out: &mut String) {
        use crate::gate_fmt::{b, d, fnv, list};
        use std::fmt::Write;
        let board: String = self.board.iter().flat_map(|r| r.iter()).map(|v| format!("{v},")).collect();
        let _ = writeln!(
            out,
            "B type={},{} at={},{} fall={} lock={},{} keys={}{}{} repeat={} lines={} score={},{} flags={}{} over={} clearing={} {} t={} head={} nuke={} bag={} cells={} board={:x}",
            self.kind,
            self.next,
            self.px,
            self.py,
            d(self.fall),
            d(self.lock),
            self.lock_moves,
            b(self.left),
            b(self.right),
            b(self.down),
            d(self.repeat),
            self.lines,
            self.score,
            self.best,
            b(self.started),
            b(self.over),
            d(self.over_for),
            list(self.clearing.iter().map(|v| v.to_string())),
            d(self.clear_timer),
            d(self.t),
            self.since_head,
            b(self.nuke),
            list(self.bag.iter().map(|v| v.to_string())),
            list(self.cells.iter().map(|p| format!("{},{}", p[0], p[1]))),
            fnv(&board)
        );
    }
}

impl MiniGame for BlockfallGame {
    fn id(&self) -> &'static str {
        "blocks"
    }

    fn music(&mut self) -> String {
        "blocks".into()
    }

    fn update(&mut self, sh: &mut Shared, dt: f64) -> Result<(), Cme> {
        self.t += dt;
        if self.over {
            self.over_for += dt;
            return Ok(());
        }
        if !self.started {
            return Ok(());
        }
        if !self.clearing.is_empty() {
            self.clear_timer -= dt;
            if self.clear_timer <= 0.0 {
                self.finish_clear(sh);
            }
            return Ok(());
        }
        if self.left != self.right {
            self.repeat -= dt;
            if self.repeat <= 0.0 {
                self.shift(sh, if self.left { -1 } else { 1 });
                self.repeat = 0.05;
            }
        }
        let interval = if self.down { 0.035 } else { f64::max(0.05, 0.75 - (self.level() - 1) as f64 * 0.065) };
        let grounded = !self.fits(&self.cells, self.px, self.py + 1);
        if grounded {
            self.lock += dt;
            if self.lock > 0.45 {
                self.place(sh);
            }
            return Ok(());
        }
        self.fall += dt;
        while self.fall >= interval {
            self.fall -= interval;
            if self.fits(&self.cells, self.px, self.py + 1) {
                self.py += 1;
                if self.down {
                    self.score += 1;
                }
            }
        }
        Ok(())
    }

    fn render(&mut self, sh: &mut Shared, g: &mut GraphicsContext, w: f64, h: f64, time: f64) {
        sh.backdrop.draw(g, w, h, time * 10.0, 0.0, time);
        self.cell = f64::min((h - 60.0) / H as f64, 30.0).floor();
        let cell = self.cell;
        let panel_w = f64::max(110.0, cell * 5.5);
        let total = W as f64 * cell + 24.0 + panel_w;
        self.bx = crate::java::roundf((w - total) / 2.0);
        self.by = crate::java::roundf((h - H as f64 * cell) / 2.0 + 6.0);
        let (bx, by) = (self.bx, self.by);
        let (bw, bh) = (W as f64 * cell, H as f64 * cell);
        g.set_fill(Color::rgba(8, 6, 6, 0.78));
        g.fill_round_rect(bx - 8.0, by - 8.0, bw + 16.0, bh + 16.0, 14.0, 14.0);
        g.set_stroke(mix(sh.backdrop.background(), sh.backdrop.accent(), 0.45));
        g.set_line_width(2.0);
        g.stroke_round_rect(bx - 8.0, by - 8.0, bw + 16.0, bh + 16.0, 14.0, 14.0);
        g.set_stroke(Color::rgba(255, 240, 240, 0.035));
        g.set_line_width(1.0);
        for x in 1..W {
            g.stroke_line(bx + x as f64 * cell + 0.5, by, bx + x as f64 * cell + 0.5, by + bh);
        }
        for y in 0..H {
            let flashing = self.clearing.contains(&y);
            for x in 0..W {
                let v = self.board[y as usize][x as usize];
                if v != 0 {
                    let (cx, cy) = (bx + x as f64 * cell, by + y as f64 * cell);
                    self.block(sh, g, cx, cy, cell, v - 1, if self.over { 0.45 } else { 1.0 });
                    if flashing {
                        g.set_fill(Color::rgba(255, 245, 240, 0.25 + 0.6 * (self.t * 30.0).sin().abs()));
                        g.fill_rect(cx, cy, cell, cell);
                    }
                }
            }
        }
        if !self.over && !self.cells.is_empty() {
            let mut ghost = self.py;
            while self.fits(&self.cells, self.px, ghost + 1) {
                ghost += 1;
            }
            g.set_stroke(Color::rgba(255, 230, 225, 0.28));
            g.set_line_width(1.5);
            for c in &self.cells {
                if ghost + c[1] >= 0 {
                    g.stroke_rect(bx + (self.px + c[0]) as f64 * cell + 2.0, by + (ghost + c[1]) as f64 * cell + 2.0, cell - 4.0, cell - 4.0);
                }
            }
            for i in 0..self.cells.len() {
                let c = self.cells[i];
                if self.py + c[1] >= 0 {
                    let kind = if self.kind == HEAD { 7 + quadrant(c) } else { self.kind };
                    self.block(sh, g, bx + (self.px + c[0]) as f64 * cell, by + (self.py + c[1]) as f64 * cell, cell, kind, 1.0);
                }
            }
        }
        // side panel: fixed pixel spacing (the board's cells get small in the Home card)
        let sx = bx + bw + 24.0;
        g.set_fill(Color::rgba(8, 6, 6, 0.72));
        g.fill_round_rect(sx, by - 8.0, panel_w, 92.0, 12.0, 12.0);
        label(g, "NEXT", sx + 12.0, by + 12.0, 11.0, Color::web("#C9B9B6"), false);
        let mini = f64::min(16.0, (panel_w - 24.0) / 4.0);
        for c in SHAPES[self.next as usize] {
            let nudge = if self.next == 1 || self.next == HEAD { mini / 2.0 } else { 0.0 };
            let kind = if self.next == HEAD { 7 + quadrant(c) } else { self.next };
            self.block(sh, g, sx + (panel_w - 4.0 * mini) / 2.0 + c[0] as f64 * mini + nudge, by + 30.0 + c[1] as f64 * mini, mini, kind, 1.0);
        }
        let ty = by + 98.0;
        g.set_fill(Color::rgba(8, 6, 6, 0.72));
        g.fill_round_rect(sx, ty, panel_w, 4.0 * 40.0 + 14.0, 12.0, 12.0);
        Self::stat(g, sx + 12.0, ty + 20.0, "SCORE", &self.score.to_string());
        Self::stat(g, sx + 12.0, ty + 60.0, "LINES", &self.lines.to_string());
        Self::stat(g, sx + 12.0, ty + 100.0, "LEVEL", &self.level().to_string());
        Self::stat(g, sx + 12.0, ty + 140.0, "BEST", &self.best.max(self.score).to_string());
        if !self.started && !self.over {
            banner(g, sh, time, w, h, "BLOCKFALL", "Space to start", "A/D move \u{b7} W rotate \u{b7} S soft drop \u{b7} Space drop");
        } else if self.over && self.over_for > 0.6 {
            let line = format!("Score {}  \u{b7}  Best {}", self.score, self.best);
            banner(g, sh, time, w, h, "GAME OVER", &line, "Space to play again");
        }
    }

    fn key(&mut self, sh: &mut Shared, code: Key, pressed: bool) {
        match code {
            Key::Left | Key::A => {
                self.left = pressed;
                if pressed && self.started && !self.over && self.clearing.is_empty() {
                    self.shift(sh, -1);
                    self.repeat = 0.16;
                }
            }
            Key::Right | Key::D => {
                self.right = pressed;
                if pressed && self.started && !self.over && self.clearing.is_empty() {
                    self.shift(sh, 1);
                    self.repeat = 0.16;
                }
            }
            Key::Down | Key::S => self.down = pressed,
            Key::Up | Key::W | Key::X => {
                if pressed && self.started && !self.over && self.clearing.is_empty() {
                    self.rotate(sh);
                }
            }
            Key::Space | Key::Enter => {
                if !pressed {
                    return;
                }
                if self.over {
                    if self.over_for > 0.5 {
                        self.reset(sh);
                        self.started = true;
                        sh.play1("level");
                    }
                } else if !self.started {
                    self.started = true;
                    sh.play1("level");
                } else if self.clearing.is_empty() {
                    self.hard_drop(sh);
                }
            }
            _ => {}
        }
    }

    fn restful(&self) -> bool {
        !self.started || (self.over && self.over_for > 4.0)
    }

    fn save(&mut self, out: &mut Object) {
        out.add("blocksBest", self.best.max(self.score));
    }

    fn load(&mut self, _sh: &mut Shared, input: &Object) -> Result<(), String> {
        if input.has("blocksBest") {
            self.best = input.int("blocksBest")?;
        }
        Ok(())
    }
}
