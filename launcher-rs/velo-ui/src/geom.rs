//! javafx.geometry: points, bounds, insets, alignment enums and pixel snapping (`Region.snap*`).

#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct Point {
    pub x: f64,
    pub y: f64,
}

impl Point {
    pub fn new(x: f64, y: f64) -> Point {
        Point { x, y }
    }
}

/// `Bounds` / `Rectangle2D`.
#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct Bounds {
    pub x: f64,
    pub y: f64,
    pub w: f64,
    pub h: f64,
}

impl Bounds {
    pub fn new(x: f64, y: f64, w: f64, h: f64) -> Bounds {
        Bounds { x, y, w, h }
    }
    pub fn min_x(&self) -> f64 {
        self.x
    }
    pub fn min_y(&self) -> f64 {
        self.y
    }
    pub fn max_x(&self) -> f64 {
        self.x + self.w
    }
    pub fn max_y(&self) -> f64 {
        self.y + self.h
    }
    pub fn width(&self) -> f64 {
        self.w
    }
    pub fn height(&self) -> f64 {
        self.h
    }
    pub fn center_x(&self) -> f64 {
        self.x + self.w / 2.0
    }
    pub fn center_y(&self) -> f64 {
        self.y + self.h / 2.0
    }
    pub fn contains(&self, x: f64, y: f64) -> bool {
        x >= self.x && x <= self.x + self.w && y >= self.y && y <= self.y + self.h
    }
    pub fn is_empty(&self) -> bool {
        self.w < 0.0 || self.h < 0.0
    }
    pub fn union(&self, o: &Bounds) -> Bounds {
        if self.is_empty() {
            return *o;
        }
        if o.is_empty() {
            return *self;
        }
        let x = self.x.min(o.x);
        let y = self.y.min(o.y);
        Bounds { x, y, w: self.max_x().max(o.max_x()) - x, h: self.max_y().max(o.max_y()) - y }
    }
    pub fn intersects(&self, o: &Bounds) -> bool {
        self.x < o.max_x() && o.x < self.max_x() && self.y < o.max_y() && o.y < self.max_y()
    }
    pub const EMPTY: Bounds = Bounds { x: 0.0, y: 0.0, w: -1.0, h: -1.0 };
}

/// `new Insets(top, right, bottom, left)`.
#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct Insets {
    pub top: f64,
    pub right: f64,
    pub bottom: f64,
    pub left: f64,
}

impl Insets {
    pub const EMPTY: Insets = Insets { top: 0.0, right: 0.0, bottom: 0.0, left: 0.0 };
    pub fn new(top: f64, right: f64, bottom: f64, left: f64) -> Insets {
        Insets { top, right, bottom, left }
    }
    pub fn all(v: f64) -> Insets {
        Insets::new(v, v, v, v)
    }
    pub fn horizontal(&self) -> f64 {
        self.left + self.right
    }
    pub fn vertical(&self) -> f64 {
        self.top + self.bottom
    }
}

impl From<f64> for Insets {
    fn from(v: f64) -> Insets {
        Insets::all(v)
    }
}

impl From<(f64, f64, f64, f64)> for Insets {
    fn from(v: (f64, f64, f64, f64)) -> Insets {
        Insets::new(v.0, v.1, v.2, v.3)
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum HPos {
    Left,
    Center,
    Right,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum VPos {
    Top,
    Center,
    Baseline,
    Bottom,
}

/// `javafx.geometry.Pos`.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Pos {
    TopLeft,
    TopCenter,
    TopRight,
    CenterLeft,
    Center,
    CenterRight,
    BottomLeft,
    BottomCenter,
    BottomRight,
    BaselineLeft,
    BaselineCenter,
    BaselineRight,
}

impl Pos {
    pub fn hpos(self) -> HPos {
        use Pos::*;
        match self {
            TopLeft | CenterLeft | BottomLeft | BaselineLeft => HPos::Left,
            TopCenter | Center | BottomCenter | BaselineCenter => HPos::Center,
            _ => HPos::Right,
        }
    }
    pub fn vpos(self) -> VPos {
        use Pos::*;
        match self {
            TopLeft | TopCenter | TopRight => VPos::Top,
            CenterLeft | Center | CenterRight => VPos::Center,
            BottomLeft | BottomCenter | BottomRight => VPos::Bottom,
            _ => VPos::Baseline,
        }
    }
    pub fn parse(text: &str) -> Option<Pos> {
        use Pos::*;
        Some(match text.trim().to_ascii_uppercase().replace('-', "_").as_str() {
            "TOP_LEFT" => TopLeft,
            "TOP_CENTER" => TopCenter,
            "TOP_RIGHT" => TopRight,
            "CENTER_LEFT" => CenterLeft,
            "CENTER" => Center,
            "CENTER_RIGHT" => CenterRight,
            "BOTTOM_LEFT" => BottomLeft,
            "BOTTOM_CENTER" => BottomCenter,
            "BOTTOM_RIGHT" => BottomRight,
            "BASELINE_LEFT" => BaselineLeft,
            "BASELINE_CENTER" => BaselineCenter,
            "BASELINE_RIGHT" => BaselineRight,
            _ => return None,
        })
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Orientation {
    Horizontal,
    Vertical,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Default)]
pub enum Priority {
    #[default]
    Never,
    Sometimes,
    Always,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Side {
    Top,
    Right,
    Bottom,
    Left,
}

/// Java's `Math.round` (floor(x + 0.5)).
pub fn jround(v: f64) -> f64 {
    (v + 0.5).floor()
}

/// `Region.snapSpace*` / `snapPosition*`.
pub fn snap_space(v: f64, scale: f64) -> f64 {
    jround(v * scale) / scale
}

/// `Math.ulp`
fn ulp(d: f64) -> f64 {
    let a = d.abs();
    f64::from_bits(a.to_bits() + 1) - a
}

/// `ScaledMath.ceil` (`Region.snapSize*`).
pub fn snap_size(v: f64, scale: f64) -> f64 {
    let d = v * scale;
    if d.is_infinite() {
        return v;
    }
    (d - ulp(d)).ceil() / scale
}

/// `ScaledMath.floor`
pub fn scaled_floor(v: f64, scale: f64) -> f64 {
    let d = v * scale;
    if d.is_infinite() {
        return v;
    }
    (d + ulp(d)).floor() / scale
}

/// `Region.snapPortion*`: towards zero.
pub fn snap_portion(v: f64, scale: f64) -> f64 {
    if v == 0.0 {
        0.0
    } else if v > 0.0 {
        scaled_floor(v, scale)
    } else {
        snap_size(v, scale)
    }
}

/// `Region.boundedSize(min, pref, max)`.
pub fn bounded(min: f64, pref: f64, max: f64) -> f64 {
    let a = if pref >= min { pref } else { min };
    let b = if min >= max { min } else { max };
    if a <= b {
        a
    } else {
        b
    }
}
