//! Parsing property values: paints (with looked-up colors, gradients, derive), sizes, insets and effects.

use crate::color::Rgba;
use crate::css::split_top;

/// Resolves a looked-up color name (`-velo-accent`) to its raw value, searching up the tree.
pub type Lookup<'a> = &'a dyn Fn(&str) -> Option<String>;

#[derive(Clone, Debug, PartialEq)]
pub struct Stop {
    pub offset: f64,
    pub color: Rgba,
}

#[derive(Clone, Debug, PartialEq)]
pub enum Paint {
    Color(Rgba),
    /// Endpoints in fractions of the shape's box when `proportional`.
    Linear { from: (f64, f64), to: (f64, f64), proportional: bool, reflect: bool, repeat: bool, stops: Vec<Stop> },
    Radial { focus_angle: f64, focus_distance: f64, center: (f64, f64), radius: f64, proportional_center: bool, proportional_radius: bool, stops: Vec<Stop> },
    /// `new ImagePattern(image, x, y, width, height, false)`: the picture tiled at that size.
    Pattern { image: crate::image::Image, x: f64, y: f64, width: f64, height: f64 },
}

impl Paint {
    pub fn is_invisible(&self) -> bool {
        matches!(self, Paint::Color(c) if c.a == 0.0)
    }
}

/// A number with its unit: px (none), em or percent.
#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Size {
    Px(f64),
    Em(f64),
    Percent(f64),
}

impl Size {
    pub fn px(self, em: f64, whole: f64) -> f64 {
        match self {
            Size::Px(v) => v,
            Size::Em(v) => v * em,
            Size::Percent(v) => v / 100.0 * whole,
        }
    }
}

pub fn size(text: &str) -> Option<Size> {
    let t = text.trim();
    if let Some(v) = t.strip_suffix("em") {
        return v.trim().parse().ok().map(Size::Em);
    }
    if let Some(v) = t.strip_suffix('%') {
        return v.trim().parse().ok().map(Size::Percent);
    }
    t.strip_suffix("px").unwrap_or(t).trim().parse().ok().map(Size::Px)
}

/// Space-separated sizes expanded CSS style to top, right, bottom, left.
pub fn four(text: &str) -> Option<[Size; 4]> {
    let all: Vec<Size> = text.split_whitespace().map(size).collect::<Option<_>>()?;
    Some(match all.len() {
        1 => [all[0]; 4],
        2 => [all[0], all[1], all[0], all[1]],
        3 => [all[0], all[1], all[2], all[1]],
        4 => [all[0], all[1], all[2], all[3]],
        _ => return None,
    })
}

fn function<'a>(text: &'a str, name: &str) -> Option<&'a str> {
    text.strip_prefix(name)?.trim_start().strip_prefix('(')?.trim_end().strip_suffix(')')
}

fn channel(text: &str) -> Option<f64> {
    let t = text.trim();
    match t.strip_suffix('%') {
        Some(p) => p.trim().parse::<f64>().ok().map(|v| v / 100.0),
        None => t.parse::<f64>().ok().map(|v| v / 255.0),
    }
}

fn unit(text: &str) -> Option<f64> {
    let t = text.trim();
    match t.strip_suffix('%') {
        Some(p) => p.trim().parse::<f64>().ok().map(|v| v / 100.0),
        None => t.parse().ok(),
    }
}

pub fn color(text: &str, lookup: Lookup) -> Option<Rgba> {
    color_at(text.trim(), lookup, 0)
}

fn color_at(t: &str, lookup: Lookup, depth: u32) -> Option<Rgba> {
    if depth > 16 {
        return None;
    }
    if let Some(c) = Rgba::hex(t).or_else(|| Rgba::named(&t.to_ascii_lowercase())) {
        return Some(c);
    }
    if let Some(args) = function(t, "rgba").or_else(|| function(t, "rgb")) {
        let a: Vec<&str> = args.split(',').collect();
        let alpha = if a.len() > 3 { unit(a[3])? } else { 1.0 };
        return Some(Rgba { r: channel(a.first()?)?, g: channel(a.get(1)?)?, b: channel(a.get(2)?)?, a: alpha.clamp(0.0, 1.0) });
    }
    if let Some(args) = function(t, "hsba").or_else(|| function(t, "hsb")) {
        let a: Vec<&str> = args.split(',').collect();
        let alpha = if a.len() > 3 { unit(a[3])? } else { 1.0 };
        return Some(Rgba::hsb(a.first()?.trim().parse().ok()?, unit(a.get(1)?)?, unit(a.get(2)?)?, alpha));
    }
    if let Some(args) = function(t, "derive") {
        let a = split_top(args, ',');
        let base = color_at(a.first()?.trim(), lookup, depth + 1)?;
        let amount = a.get(1)?.trim().trim_end_matches('%').trim().parse::<f64>().ok()? / 100.0;
        return Some(base.derive(amount));
    }
    if let Some(args) = function(t, "ladder") {
        let a = split_top(args, ',');
        let base = color_at(a.first()?.trim(), lookup, depth + 1)?;
        let stops: Vec<(f64, Rgba)> = a[1..]
            .iter()
            .filter_map(|p| {
                let p = p.trim();
                let (name, offset) = p.rsplit_once(char::is_whitespace)?;
                Some((unit(offset)?, color_at(name.trim(), lookup, depth + 1)?))
            })
            .collect();
        return ladder(base, &stops);
    }
    let value = lookup(t)?;
    color_at(value.trim(), lookup, depth + 1)
}

/// OpenJFX `Utils.ladder`: the stop colour at the base colour's brightness.
fn ladder(base: Rgba, stops: &[(f64, Rgba)]) -> Option<Rgba> {
    let b = base.r.max(base.g).max(base.b);
    let first = stops.first()?;
    if b <= first.0 {
        return Some(first.1);
    }
    for pair in stops.windows(2) {
        let (lo, hi) = (pair[0], pair[1]);
        if b <= hi.0 {
            let t = if hi.0 > lo.0 { (b - lo.0) / (hi.0 - lo.0) } else { 1.0 };
            let mix = |x: f64, y: f64| x + (y - x) * t;
            return Some(Rgba { r: mix(lo.1.r, hi.1.r), g: mix(lo.1.g, hi.1.g), b: mix(lo.1.b, hi.1.b), a: mix(lo.1.a, hi.1.a) });
        }
    }
    stops.last().map(|s| s.1)
}

fn stops(parts: &[&str], lookup: Lookup) -> Option<Vec<Stop>> {
    let mut colors = Vec::new();
    for part in parts {
        let p = part.trim();
        // "color 20%" - the offset is the last word when it is a percentage or number
        let (name, offset) = match p.rsplit_once(char::is_whitespace) {
            Some((name, last)) if last.ends_with('%') || last.parse::<f64>().is_ok() => (name.trim(), unit(last)),
            _ => (p, None),
        };
        colors.push((color(name, lookup)?, offset));
    }
    let n = colors.len();
    if n < 2 {
        return None;
    }
    // missing offsets: ends at 0 and 1, the rest spread evenly between known neighbours
    let mut offsets: Vec<Option<f64>> = colors.iter().map(|c| c.1).collect();
    offsets[0] = offsets[0].or(Some(0.0));
    offsets[n - 1] = offsets[n - 1].or(Some(1.0));
    let mut i = 1;
    while i < n {
        if offsets[i].is_none() {
            let next = (i + 1..n).find(|&j| offsets[j].is_some()).unwrap_or(n - 1);
            let (a, b) = (offsets[i - 1].unwrap_or(0.0), offsets[next].unwrap_or(1.0));
            for (k, j) in (i..next).enumerate() {
                offsets[j] = Some(a + (b - a) * (k + 1) as f64 / (next - i + 1) as f64);
            }
            i = next;
        }
        i += 1;
    }
    Some(colors.iter().zip(offsets).map(|((color, _), o)| Stop { color: *color, offset: o.unwrap_or(1.0) }).collect())
}

fn point(words: &[&str]) -> Option<((f64, f64), bool)> {
    let a = size(words.first()?)?;
    let b = size(words.get(1)?)?;
    let proportional = matches!(a, Size::Percent(_)) && matches!(b, Size::Percent(_));
    Some(((a.px(1.0, 1.0), b.px(1.0, 1.0)), proportional))
}

pub fn paint(text: &str, lookup: Lookup) -> Option<Paint> {
    let t = text.trim();
    if let Some(args) = function(t, "linear-gradient") {
        let parts = split_top(args, ',');
        let mut at = 0;
        let (mut from, mut to, mut proportional) = ((0.0, 0.0), (0.0, 1.0), true);
        let first = parts.first()?.trim();
        if let Some(sides) = first.strip_prefix("to ") {
            let sides: Vec<&str> = sides.split_whitespace().collect();
            let has = |s: &str| sides.contains(&s);
            let axis = |low: &str, high: &str| if has(high) { (0.0, 1.0) } else if has(low) { (1.0, 0.0) } else { (0.0, 0.0) };
            let (x0, x1) = axis("left", "right");
            let (y0, y1) = axis("top", "bottom");
            (from, to) = ((x0, y0), (x1, y1));
            at = 1;
        } else if let Some(rest) = first.strip_prefix("from ") {
            let words: Vec<&str> = rest.split_whitespace().collect();
            let (a, pa) = point(&words)?;
            let (b, pb) = point(words.get(3..)?)?;
            (from, to, proportional) = (a, b, pa && pb);
            at = 1;
        }
        let (mut reflect, mut repeat) = (false, false);
        while let Some(word) = parts.get(at).map(|p| p.trim()) {
            match word {
                "reflect" => reflect = true,
                "repeat" => repeat = true,
                _ => break,
            }
            at += 1;
        }
        return Some(Paint::Linear { from, to, proportional, reflect, repeat, stops: stops(&parts[at..], lookup)? });
    }
    if let Some(args) = function(t, "radial-gradient") {
        let parts = split_top(args, ',');
        let (mut focus_angle, mut focus_distance, mut center, mut radius) = (0.0, 0.0, (0.5, 0.5), 0.5);
        let (mut proportional_center, mut proportional_radius) = (true, true);
        let mut at = 0;
        while let Some(part) = parts.get(at).map(|p| p.trim()) {
            if let Some(v) = part.strip_prefix("focus-angle ") {
                focus_angle = v.trim().trim_end_matches("deg").parse().ok()?;
            } else if let Some(v) = part.strip_prefix("focus-distance ") {
                focus_distance = unit(v)?;
            } else if let Some(v) = part.strip_prefix("center ") {
                let words: Vec<&str> = v.split_whitespace().collect();
                (center, proportional_center) = point(&words)?;
            } else if let Some(v) = part.strip_prefix("radius ") {
                let r = size(v)?;
                proportional_radius = matches!(r, Size::Percent(_));
                radius = r.px(1.0, 1.0);
            } else if part != "reflect" && part != "repeat" {
                break;
            }
            at += 1;
        }
        return Some(Paint::Radial {
            focus_angle,
            focus_distance,
            center,
            radius,
            proportional_center,
            proportional_radius,
            stops: stops(&parts[at..], lookup)?,
        });
    }
    if let Some(c) = color(t, lookup) {
        return Some(Paint::Color(c));
    }
    // a looked-up value may itself be a gradient
    let value = lookup(t)?;
    paint(&value, lookup)
}

/// Splits at whitespace, but not inside parentheses or quotes.
pub fn words(text: &str) -> Vec<&str> {
    let (mut depth, mut quote, mut from) = (0i32, None::<char>, None::<usize>);
    let mut out = Vec::new();
    for (i, c) in text.char_indices() {
        let space = c.is_whitespace() && depth == 0 && quote.is_none();
        if space {
            if let Some(f) = from.take() {
                out.push(&text[f..i]);
            }
            continue;
        }
        from.get_or_insert(i);
        match quote {
            Some(q) if c == q => quote = None,
            Some(_) => {}
            None => match c {
                '"' | '\'' => quote = Some(c),
                '(' => depth += 1,
                ')' => depth -= 1,
                _ => {}
            },
        }
    }
    if let Some(f) = from {
        out.push(&text[f..]);
    }
    out
}

/// One to four colours/paints (top, right, bottom, left), CSS style.
pub fn side_paints(text: &str, lookup: Lookup) -> Option<[Paint; 4]> {
    let all: Vec<Paint> = words(text).iter().map(|w| paint(w, lookup)).collect::<Option<_>>()?;
    Some(match all.len() {
        1 => [all[0].clone(), all[0].clone(), all[0].clone(), all[0].clone()],
        2 => [all[0].clone(), all[1].clone(), all[0].clone(), all[1].clone()],
        3 => [all[0].clone(), all[1].clone(), all[2].clone(), all[1].clone()],
        4 => [all[0].clone(), all[1].clone(), all[2].clone(), all[3].clone()],
        _ => return None,
    })
}

/// A size that may be a looked-up name (`-fx-text-base-size`) or plain number.
pub fn number(text: &str) -> Option<f64> {
    let t = text.trim();
    t.strip_suffix("px").unwrap_or(t).trim().parse().ok()
}

/// Strips matching quotes.
pub fn unquote(text: &str) -> &str {
    let t = text.trim();
    if t.len() >= 2 && ((t.starts_with('"') && t.ends_with('"')) || (t.starts_with('\'') && t.ends_with('\''))) {
        &t[1..t.len() - 1]
    } else {
        t
    }
}

/// CSS font weight words and numbers to 100..900.
pub fn weight(text: &str) -> Option<u32> {
    Some(match text.trim().to_ascii_lowercase().as_str() {
        "normal" => 400,
        "bold" => 700,
        "bolder" => 800,
        "lighter" => 300,
        other => other.parse::<u32>().ok().filter(|w| (1..=1000).contains(w))?,
    })
}

/// The parts of the `-fx-font` shorthand: [style] [weight] size family.
pub struct FontShorthand<'a> {
    pub italic: Option<bool>,
    pub weight: Option<u32>,
    pub size: Option<Size>,
    pub family: Option<&'a str>,
}

pub fn font_shorthand(text: &str) -> FontShorthand<'_> {
    let mut out = FontShorthand { italic: None, weight: None, size: None, family: None };
    let list = words(text);
    for (i, w) in list.iter().enumerate() {
        if w.eq_ignore_ascii_case("italic") || w.eq_ignore_ascii_case("oblique") {
            out.italic = Some(true);
        } else if let Some(v) = weight(w).filter(|_| out.size.is_none() && w.parse::<f64>().map(|n| n >= 100.0).unwrap_or(true)) {
            out.weight = Some(v);
        } else if let Some(s) = size(w) {
            out.size = Some(s);
            let rest = list[i + 1..].join(" ");
            if !rest.is_empty() {
                let at = text.find(list[i + 1]).unwrap_or(0);
                out.family = Some(unquote(split_top(&text[at..], ',')[0]));
            }
            break;
        }
    }
    out
}

/// Comma-separated paint layers, bottom first.
pub fn paints(text: &str, lookup: Lookup) -> Vec<Paint> {
    split_top(text, ',').iter().filter_map(|p| paint(p, lookup)).collect()
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Shadow {
    pub inner: bool,
    pub color: Rgba,
    pub radius: f64,
    pub spread: f64,
    pub dx: f64,
    pub dy: f64,
}

/// `dropshadow(type, color, radius, spread, dx, dy)` or `innershadow(...)`.
pub fn shadow(text: &str, lookup: Lookup) -> Option<Shadow> {
    let t = text.trim();
    let (inner, args) = match function(t, "dropshadow") {
        Some(a) => (false, a),
        None => (true, function(t, "innershadow")?),
    };
    let a = split_top(args, ',');
    let number = |i: usize| a.get(i).and_then(|v| v.trim().parse::<f64>().ok());
    Some(Shadow {
        inner,
        color: color(a.get(1)?.trim(), lookup)?,
        radius: number(2)?,
        spread: number(3)?,
        dx: number(4)?,
        dy: number(5)?,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn none(_: &str) -> Option<String> {
        None
    }

    #[test]
    fn colors_and_gradients() {
        assert_eq!(color("rgba(255, 255, 255, 0.055)", &none).unwrap().bytes(), [255, 255, 255, 14]);
        let lookup = |n: &str| (n == "-velo-a").then(|| "#d7262d".to_string());
        assert_eq!(color("-velo-a", &lookup).unwrap().bytes(), [215, 38, 45, 255]);
        let Paint::Linear { from, to, stops, .. } = paint("linear-gradient(to bottom right, derive(-velo-a, 8%), -velo-a)", &lookup).unwrap() else {
            panic!("not linear")
        };
        assert_eq!((from, to, stops.len()), ((0.0, 0.0), (1.0, 1.0), 2));
        assert_eq!(paints("transparent, rgba(0,0,0,0.5)", &none).len(), 2);
        assert!(shadow("dropshadow(gaussian, rgba(0,0,0,0.6), 4, 0.4, 0, 1)", &none).is_some());
    }

    #[test]
    fn selectors() {
        let sheet = crate::css::Stylesheet::parse(".a .b:hover, .c > .d { -fx-x: 1; } /* z */ .b { -fx-x: 2 }");
        assert_eq!(sheet.rules.len(), 3);
        assert_eq!(sheet.rules[0].selector.specificity(), (0, 3, 0));
    }
}
