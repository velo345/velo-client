//! javafx.scene.paint: Paint, LinearGradient, RadialGradient, Stop, CycleMethod.

use crate::color::Color;
use skia_safe::gradient::{interpolation, shaders, Colors, Gradient, Interpolation};
use skia_safe::{Color4f, Matrix, Point, Rect, Shader, TileMode};

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Stop {
    pub offset: f64,
    pub color: Color,
}

impl Stop {
    pub fn new(offset: f64, color: Color) -> Stop {
        Stop { offset, color }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CycleMethod {
    NoCycle,
    Reflect,
    Repeat,
}

impl CycleMethod {
    fn tile(self) -> TileMode {
        match self {
            CycleMethod::NoCycle => TileMode::Clamp,
            CycleMethod::Reflect => TileMode::Mirror,
            CycleMethod::Repeat => TileMode::Repeat,
        }
    }
}

#[derive(Debug, Clone, PartialEq)]
pub struct LinearGradient {
    pub start_x: f64,
    pub start_y: f64,
    pub end_x: f64,
    pub end_y: f64,
    pub proportional: bool,
    pub cycle: CycleMethod,
    pub stops: Vec<Stop>,
}

impl LinearGradient {
    pub fn new(start_x: f64, start_y: f64, end_x: f64, end_y: f64, proportional: bool, cycle: CycleMethod, stops: &[Stop]) -> Self {
        LinearGradient { start_x, start_y, end_x, end_y, proportional, cycle, stops: stops.to_vec() }
    }
}

/// Focus angle and distance are always zero in the launcher.
#[derive(Debug, Clone, PartialEq)]
pub struct RadialGradient {
    pub center_x: f64,
    pub center_y: f64,
    pub radius: f64,
    pub proportional: bool,
    pub cycle: CycleMethod,
    pub stops: Vec<Stop>,
}

impl RadialGradient {
    pub fn new(center_x: f64, center_y: f64, radius: f64, proportional: bool, cycle: CycleMethod, stops: &[Stop]) -> Self {
        RadialGradient { center_x, center_y, radius, proportional, cycle, stops: stops.to_vec() }
    }
}

#[derive(Debug, Clone, PartialEq)]
pub enum Paint {
    Color(Color),
    Linear(LinearGradient),
    Radial(RadialGradient),
}

impl From<Color> for Paint {
    fn from(c: Color) -> Self {
        Paint::Color(c)
    }
}

impl From<LinearGradient> for Paint {
    fn from(g: LinearGradient) -> Self {
        Paint::Linear(g)
    }
}

impl From<RadialGradient> for Paint {
    fn from(g: RadialGradient) -> Self {
        Paint::Radial(g)
    }
}

/// JavaFX interpolates gradient stops on premultiplied colours.
fn gradient<R>(stops: &[Stop], cycle: CycleMethod, make: impl FnOnce(&Gradient) -> R) -> R {
    let mut list: Vec<(f32, Color4f)> = stops.iter().map(|s| (s.offset.clamp(0.0, 1.0) as f32, s.color.color4f())).collect();
    list.sort_by(|a, b| a.0.total_cmp(&b.0));
    if let Some(&(first, c)) = list.first() {
        if first > 0.0 {
            list.insert(0, (0.0, c));
        }
    }
    if let Some(&(last, c)) = list.last() {
        if last < 1.0 {
            list.push((1.0, c));
        }
    }
    let colors: Vec<Color4f> = list.iter().map(|s| s.1).collect();
    let pos: Vec<f32> = list.iter().map(|s| s.0).collect();
    let interp = Interpolation { in_premul: interpolation::InPremul::Yes, ..Default::default() };
    let g = Gradient::new(Colors::new(&colors, Some(&pos), cycle.tile(), None), interp);
    make(&g)
}

impl LinearGradient {
    /// `bounds` is the shape being filled (proportional gradients are relative to it).
    pub(crate) fn shader(&self, bounds: Rect) -> Option<Shader> {
        let (mut x0, mut y0, mut x1, mut y1) = (self.start_x as f32, self.start_y as f32, self.end_x as f32, self.end_y as f32);
        let mut matrix = None;
        if self.proportional {
            // Unit space mapped onto the bounds, so the isolines skew with the shape like JavaFX's.
            let mut m = Matrix::new_identity();
            m.pre_translate((bounds.left, bounds.top));
            m.pre_scale((bounds.width(), bounds.height()), None);
            matrix = Some(m);
        }
        if x0 == x1 && y0 == y1 {
            (x0, y0, x1, y1) = (x0, y0, x1 + 0.001, y1);
        }
        gradient(&self.stops, self.cycle, |g| {
            shaders::linear_gradient((Point::new(x0, y0), Point::new(x1, y1)), g, matrix.as_ref())
        })
    }
}

impl RadialGradient {
    pub(crate) fn shader(&self, bounds: Rect) -> Option<Shader> {
        let mut matrix = None;
        if self.proportional {
            let mut m = Matrix::new_identity();
            m.pre_translate((bounds.left, bounds.top));
            m.pre_scale((bounds.width(), bounds.height()), None);
            matrix = Some(m);
        }
        let radius = (self.radius as f32).max(0.001);
        gradient(&self.stops, self.cycle, |g| {
            shaders::radial_gradient((Point::new(self.center_x as f32, self.center_y as f32), radius), g, matrix.as_ref())
        })
    }
}
