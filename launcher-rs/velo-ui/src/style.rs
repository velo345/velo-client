//! The cascade: Modena (user agent) < values set from code < stylesheet < inline style, and the computed values
//! each node is drawn and laid out with.

use std::collections::HashMap;
use std::rc::Rc;

use crate::color::Rgba;
use crate::css::{self, split_top, Element, Stylesheet};
use crate::geom::{Insets, Pos};
use crate::node::{pseudo, ContentDisplay, Cursor, Effect, FontSpec, LineCap, LineJoin, Node, NodeId, Overrun, ScrollPolicy, TextAlignment};
use crate::value::{self, Paint, Shadow, Size};

#[derive(Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Debug)]
pub enum Origin {
    UserAgent,
    Author,
    Inline,
}

#[derive(Clone, Debug)]
pub struct Decl {
    pub value: Rc<str>,
    pub origin: Origin,
}

pub type Decls = HashMap<Rc<str>, Decl>;

/// One background layer.
#[derive(Clone, Debug, PartialEq)]
pub struct Fill {
    pub paint: Paint,
    /// top, right, bottom, left (px or em already resolved)
    pub insets: [f64; 4],
    /// top-left, top-right, bottom-right, bottom-left; percent stays relative to the region
    pub radii: [Size; 4],
}

#[derive(Clone, Copy, Debug, PartialEq, Default)]
pub enum StrokeType {
    #[default]
    Centered,
    Inside,
    Outside,
}

/// One border layer.
#[derive(Clone, Debug, PartialEq)]
pub struct BorderStroke {
    /// top, right, bottom, left
    pub paints: [Paint; 4],
    pub widths: [f64; 4],
    pub radii: [Size; 4],
    pub insets: [f64; 4],
    /// None = solid
    pub dashes: Option<Vec<f64>>,
    pub round_cap: bool,
    pub stroke_type: StrokeType,
}

/// What a node's styleable properties resolve to. `None` = not set by any stylesheet or code.
#[derive(Clone, Debug, Default)]
pub struct Computed {
    pub decls: Rc<Decls>,
    pub font: FontSpec,
    pub padding: Insets,
    pub background: Vec<Fill>,
    pub border: Vec<BorderStroke>,
    pub text_fill: Option<Paint>,
    pub cursor: Option<Cursor>,
    pub opacity: Option<f64>,
    pub effect: Option<Effect>,
    pub shape: Option<Rc<str>>,
    pub scale_shape: bool,
    pub position_shape: bool,
    pub min_w: Option<f64>,
    pub min_h: Option<f64>,
    pub pref_w: Option<f64>,
    pub pref_h: Option<f64>,
    pub max_w: Option<f64>,
    pub max_h: Option<f64>,
    pub spacing: f64,
    pub hgap: f64,
    pub vgap: f64,
    pub alignment: Option<Pos>,
    pub graphic_text_gap: f64,
    pub content_display: ContentDisplay,
    pub text_alignment: TextAlignment,
    pub wrap_text: bool,
    pub underline: bool,
    pub strikethrough: bool,
    pub line_spacing: f64,
    pub overrun: Overrun,
    pub label_padding: Insets,
    pub fill: Option<Paint>,
    pub stroke: Option<Paint>,
    pub stroke_width: f64,
    pub stroke_line_cap: LineCap,
    pub stroke_line_join: LineJoin,
    /// `StrokeType` of a shape (JavaFX's default is centred).
    pub stroke_type: StrokeType,
    pub stroke_dashes: Option<Vec<f64>>,
    pub translate_x: Option<f64>,
    pub translate_y: Option<f64>,
    pub scale_x: Option<f64>,
    pub scale_y: Option<f64>,
    pub rotate: Option<f64>,
    pub highlight_fill: Option<Paint>,
    pub highlight_text_fill: Option<Paint>,
    pub prompt_fill: Option<Paint>,
    pub arc_width: Option<f64>,
    pub arc_height: Option<f64>,
    pub hbar_policy: Option<ScrollPolicy>,
    pub vbar_policy: Option<ScrollPolicy>,
    pub fit_to_width: Option<bool>,
    pub fit_to_height: Option<bool>,
    pub visibility_hidden: bool,
    /// `-fx-bounds-type: logical_vertical_center` (Modena's `.text`).
    pub bounds_center: bool,
}

impl Computed {
    /// Region insets: padding plus what the borders take.
    pub fn border_insets(&self) -> Insets {
        let mut out = Insets::EMPTY;
        for b in &self.border {
            let side = |i: usize| {
                let w = b.widths[i];
                let reach = match b.stroke_type {
                    StrokeType::Inside => w,
                    StrokeType::Centered => w / 2.0,
                    StrokeType::Outside => 0.0,
                };
                (b.insets[i] + reach).max(0.0)
            };
            out.top = out.top.max(side(0));
            out.right = out.right.max(side(1));
            out.bottom = out.bottom.max(side(2));
            out.left = out.left.max(side(3));
        }
        out
    }
}

struct Matcher<'a> {
    nodes: &'a [Node],
    index: u32,
}

impl Clone for Matcher<'_> {
    fn clone(&self) -> Self {
        *self
    }
}
impl Copy for Matcher<'_> {}

impl Element for Matcher<'_> {
    fn type_name(&self) -> &str {
        self.nodes[self.index as usize].type_name
    }
    fn has_class(&self, class: &str) -> bool {
        self.nodes[self.index as usize].classes.iter().any(|c| c == class)
    }
    fn classes(&self) -> &[String] {
        &self.nodes[self.index as usize].classes
    }
    fn id(&self) -> Option<&str> {
        self.nodes[self.index as usize].id.as_deref()
    }
    fn has_pseudo(&self, name: &str) -> bool {
        let n = &self.nodes[self.index as usize];
        match pseudo::bit(name) {
            Some(bit) => n.pseudo & bit != 0,
            None => n.extra_pseudo.iter().any(|p| p == name),
        }
    }
    fn parent(&self) -> Option<Self> {
        let n = &self.nodes[self.index as usize];
        n.parent.or(n.style_parent).map(|p| Matcher { nodes: self.nodes, index: p.index })
    }
}

fn expand(out: &mut Decls, name: &str, value: &str, origin: Origin) {
    let mut put = |name: &str, value: &str| {
        out.insert(name.into(), Decl { value: value.into(), origin });
    };
    if name == "-fx-font" {
        let f = value::font_shorthand(value);
        if let Some(italic) = f.italic {
            put("-fx-font-style", if italic { "italic" } else { "normal" });
        }
        put("-fx-font-weight", &f.weight.unwrap_or(400).to_string());
        if let Some(size) = f.size {
            let text = match size {
                Size::Px(v) => format!("{v}px"),
                Size::Em(v) => format!("{v}em"),
                Size::Percent(v) => format!("{v}%"),
            };
            put("-fx-font-size", &text);
        }
        if let Some(family) = f.family {
            put("-fx-font-family", family);
        }
        return;
    }
    put(name, value);
}

/// The declarations that apply to node `index`, strongest last-write.
pub(crate) fn cascade(nodes: &[Node], index: u32, ua: &Stylesheet, author: &Stylesheet) -> Decls {
    let element = Matcher { nodes, index };
    let node = &nodes[index as usize];
    let mut out = Decls::new();
    for (sheet, origin) in [(ua, Origin::UserAgent), (author, Origin::Author)] {
        for rule in sheet.matching(element) {
            for (name, value) in &sheet.blocks[rule.block] {
                expand(&mut out, name, value, origin);
            }
        }
    }
    for (name, value) in node.inline_decls.iter() {
        expand(&mut out, name, value, Origin::Inline);
    }
    out
}

/// A looked-up color/value: the node's own cascade first, then its ancestors'.
pub(crate) fn lookup(nodes: &[Node], mut at: Option<NodeId>, own: &Decls, name: &str) -> Option<String> {
    if let Some(d) = own.get(name) {
        return Some(d.value.to_string());
    }
    while let Some(id) = at {
        let n = &nodes[id.index as usize];
        if let Some(d) = n.style.decls.get(name) {
            return Some(d.value.to_string());
        }
        at = n.parent.or(n.style_parent);
    }
    None
}

/// A CSS length in px. JavaFX keeps lengths given in `em` to a tenth of a pixel.
fn length(s: Size, em: f64) -> f64 {
    match s {
        Size::Em(v) => crate::geom::jround(v * em * 10.0) / 10.0,
        other => other.px(em, 0.0),
    }
}

struct Ctx<'a> {
    nodes: &'a [Node],
    decls: &'a Decls,
    parent: Option<NodeId>,
    em: f64,
}

impl Ctx<'_> {
    fn lookup(&self, name: &str) -> Option<String> {
        lookup(self.nodes, self.parent, self.decls, name)
    }

    /// The declaration if a stylesheet or inline style set it (it beats values from code).
    fn author(&self, name: &str) -> Option<&str> {
        self.decls.get(name).filter(|d| d.origin > Origin::UserAgent).map(|d| &*d.value)
    }

    fn ua(&self, name: &str) -> Option<&str> {
        self.decls.get(name).filter(|d| d.origin == Origin::UserAgent).map(|d| &*d.value)
    }

    /// author/inline < code < user agent
    fn pick<T>(&self, name: &str, user: Option<T>, parse: impl Fn(&str) -> Option<T>) -> Option<T> {
        // `inherit` takes the parent's cascaded value
        let resolve = |text: &str| -> Option<T> {
            if text.trim() == "inherit" {
                let mut at = self.parent;
                while let Some(id) = at {
                    let n = &self.nodes[id.index as usize];
                    if let Some(d) = n.style.decls.get(name).filter(|d| &*d.value != "inherit") {
                        return parse(&d.value);
                    }
                    at = n.parent.or(n.style_parent);
                }
                return None;
            }
            parse(text)
        };
        if let Some(v) = self.author(name) {
            if let Some(t) = resolve(v) {
                return Some(t);
            }
        }
        if user.is_some() {
            return user;
        }
        self.ua(name).and_then(resolve)
    }

    fn size_px(&self, text: &str) -> Option<f64> {
        match value::size(text) {
            Some(s) => Some(length(s, self.em)),
            None => {
                let v = self.lookup(text.trim())?;
                value::size(&v).map(|s| length(s, self.em))
            }
        }
    }

    fn insets(&self, text: &str) -> Option<[f64; 4]> {
        let all: Vec<f64> = text.split_whitespace().map(|w| self.size_px(w)).collect::<Option<_>>()?;
        Some(match all.len() {
            1 => [all[0]; 4],
            2 => [all[0], all[1], all[0], all[1]],
            3 => [all[0], all[1], all[2], all[1]],
            4 => [all[0], all[1], all[2], all[3]],
            _ => return None,
        })
    }

    fn radii(&self, text: &str) -> Option<[Size; 4]> {
        // an elliptical "h / v" keeps the horizontal radius
        let text = text.split('/').next().unwrap_or(text);
        let all: Vec<Size> = text
            .split_whitespace()
            .map(|w| {
                value::size(w).map(|s| match s {
                    Size::Em(_) => Size::Px(length(s, self.em)),
                    other => other,
                })
            })
            .collect::<Option<_>>()?;
        Some(match all.len() {
            1 => [all[0]; 4],
            2 => [all[0], all[1], all[0], all[1]],
            3 => [all[0], all[1], all[2], all[1]],
            4 => [all[0], all[1], all[2], all[3]],
            _ => return None,
        })
    }

    fn paint(&self, text: &str) -> Option<Paint> {
        value::paint(text, &|n| self.lookup(n))
    }

    fn paint_or_null(&self, text: &str) -> Option<Option<Paint>> {
        if text.trim() == "null" || text.trim() == "none" {
            return Some(None);
        }
        self.paint(text).map(Some)
    }

    fn shadow(&self, text: &str) -> Option<Shadow> {
        value::shadow(text, &|n| self.lookup(n))
    }
}

/// A list of comma separated layers, each parsed by `f`; the last repeats for missing layers.
fn layers<T: Clone>(text: Option<&str>, f: impl Fn(&str) -> Option<T>) -> Vec<T> {
    text.map(|t| split_top(t, ',').iter().filter_map(|p| f(p.trim())).collect()).unwrap_or_default()
}

fn layer<T: Clone>(list: &[T], i: usize, or: T) -> T {
    list.get(i).or(list.last()).cloned().unwrap_or(or)
}

fn boolean(text: &str) -> Option<bool> {
    match text.trim() {
        "true" => Some(true),
        "false" => Some(false),
        _ => None,
    }
}

fn policy(text: &str) -> Option<ScrollPolicy> {
    match text.trim().to_ascii_lowercase().replace('_', "-").as_str() {
        "never" => Some(ScrollPolicy::Never),
        "always" => Some(ScrollPolicy::Always),
        "as-needed" => Some(ScrollPolicy::AsNeeded),
        _ => None,
    }
}

fn font(nodes: &[Node], decls: &Decls, parent: Option<NodeId>, user: Option<&FontSpec>) -> FontSpec {
    let inherited = parent.map(|p| nodes[p.index as usize].style.font.clone()).unwrap_or_default();
    let own = |name: &str, min: Origin| decls.get(name).filter(|d| d.origin >= min && &*d.value != "inherit").map(|d| d.value.clone());
    // a font set from code beats inherited values and the user agent's rules, not a rule for this node
    let base = user.cloned();
    let floor = if base.is_some() { Origin::Author } else { Origin::UserAgent };
    let mut out = base.unwrap_or_else(|| inherited.clone());
    let resolve_name = |v: &str| -> String {
        let t = v.trim();
        if t.starts_with('-') {
            lookup(nodes, parent, decls, t).unwrap_or_else(|| t.to_string())
        } else {
            t.to_string()
        }
    };
    if let Some(v) = own("-fx-font-family", floor) {
        let v = resolve_name(&v);
        out.family = value::unquote(split_top(&v, ',')[0]).into();
    }
    if let Some(v) = own("-fx-font-size", floor) {
        if let Some(size) = value::size(&resolve_name(&v)) {
            out.size = size.px(inherited.size, inherited.size);
        }
    }
    if let Some(v) = own("-fx-font-weight", floor) {
        if let Some(w) = value::weight(&v) {
            out.weight = w;
        }
    }
    if let Some(v) = own("-fx-font-style", floor) {
        out.italic = v.trim() == "italic";
    }
    out
}

/// Everything `node`'s declarations and code values come to. Parents must be computed first.
pub(crate) fn compute(nodes: &[Node], index: u32, decls: Decls) -> Computed {
    let node = &nodes[index as usize];
    let user = &node.user;
    let parent = node.parent.or(node.style_parent);
    let font = font(nodes, &decls, parent, user.font.as_ref());
    let cx = Ctx { nodes, decls: &decls, parent, em: font.size };
    let mut c = Computed { font: font.clone(), scale_shape: true, position_shape: true, stroke_width: 1.0, graphic_text_gap: 4.0, ..Computed::default() };

    c.padding = cx
        .pick("-fx-padding", user.padding.map(|p| [p.top, p.right, p.bottom, p.left]), |t| cx.insets(t))
        .map(|p| Insets::new(p[0], p[1], p[2], p[3]))
        .unwrap_or_default();

    // background
    let colors = cx.author("-fx-background-color").map(|t| (t, true)).or_else(|| cx.ua("-fx-background-color").map(|t| (t, false)));
    let use_user_background = user.background.is_some() && !colors.is_some_and(|c| c.1);
    if use_user_background {
        c.background = user.background.clone().unwrap_or_default();
    } else if let Some((text, _)) = colors {
        let paints: Vec<Option<Paint>> = {
            // a looked-up value may stand for the whole list
            let whole = text.trim();
            let expanded = if whole.starts_with('-') && !whole.contains(',') && !whole.contains(' ') { cx.lookup(whole) } else { None };
            let list = expanded.as_deref().unwrap_or(whole);
            split_top(list, ',').iter().map(|p| cx.paint_or_null(p.trim()).flatten()).collect()
        };
        let insets = layers(cx.decls.get("-fx-background-insets").map(|d| &*d.value), |p| cx.insets(p));
        let radii = layers(cx.decls.get("-fx-background-radius").map(|d| &*d.value), |p| cx.radii(p));
        c.background = paints
            .into_iter()
            .enumerate()
            .filter_map(|(i, paint)| {
                paint.map(|paint| Fill { paint, insets: layer(&insets, i, [0.0; 4]), radii: layer(&radii, i, [Size::Px(0.0); 4]) })
            })
            .collect();
    }

    // border
    // a border style without a colour still makes a (black) border
    let border_color = cx
        .decls
        .get("-fx-border-color")
        .map(|d| d.value.clone())
        .or_else(|| cx.author("-fx-border-style").filter(|v| v.trim() != "none").map(|_| "black".into()));
    if let Some(text) = border_color {
        if text.trim() != "null" {
            let paints: Vec<[Paint; 4]> = split_top(&text, ',')
                .iter()
                .filter_map(|p| value::side_paints(p.trim(), &|n| cx.lookup(n)))
                .collect();
            let get = |name: &str| cx.decls.get(name).map(|d| &*d.value);
            let widths = layers(get("-fx-border-width"), |p| cx.insets(p));
            let radii = layers(get("-fx-border-radius"), |p| cx.radii(p));
            let insets = layers(get("-fx-border-insets"), |p| cx.insets(p));
            let styles = layers(get("-fx-border-style"), |p| Some(p.to_string()));
            for (i, paints) in paints.into_iter().enumerate() {
                let style = layer(&styles, i, "solid".to_string());
                let words: Vec<&str> = value::words(&style);
                if words.first() == Some(&"none") || words.first() == Some(&"hidden") {
                    continue;
                }
                let widths = layer(&widths, i, [1.0; 4]);
                let mut dashes = None;
                let width = widths[0].max(widths[1]).max(1.0);
                if style.contains("dashed") {
                    dashes = Some(vec![2.0 * width, 1.4 * width]);
                } else if style.contains("dotted") {
                    dashes = Some(vec![width, width]);
                }
                if let Some(at) = style.find("segments(") {
                    let inner = &style[at + 9..];
                    let inner = &inner[..inner.find(')').unwrap_or(inner.len())];
                    let list: Vec<f64> = inner.split(',').filter_map(|v| cx.size_px(v.trim())).collect();
                    if !list.is_empty() {
                        dashes = Some(if list.len() % 2 == 0 { list } else { [list.clone(), list].concat() });
                    }
                }
                let stroke_type = if words.contains(&"inside") {
                    StrokeType::Inside
                } else if words.contains(&"outside") {
                    StrokeType::Outside
                } else if words.contains(&"centered") {
                    StrokeType::Centered
                } else {
                    // the default for a region border is inside its area
                    StrokeType::Inside
                };
                c.border.push(BorderStroke {
                    paints,
                    widths,
                    radii: layer(&radii, i, [Size::Px(0.0); 4]),
                    insets: layer(&insets, i, [0.0; 4]),
                    dashes,
                    round_cap: words.windows(2).any(|w| w[0] == "line-cap" && w[1] == "round"),
                    stroke_type,
                });
            }
        }
    }

    c.text_fill = cx.pick("-fx-text-fill", user.text_fill.clone(), |t| cx.paint(t));
    c.cursor = cx.pick("-fx-cursor", user.cursor, Cursor::parse);
    c.opacity = cx.pick("-fx-opacity", None, value::number);
    c.effect = cx
        .pick("-fx-effect", user.effect.clone(), |t| {
            if t.trim() == "null" || t.trim() == "none" {
                Some(None)
            } else {
                cx.shadow(t).map(|s| Some(Effect::Shadow(s)))
            }
        })
        .flatten();
    c.shape = cx.pick("-fx-shape", None, |t| {
        let s = value::unquote(t);
        (s != "null" && !s.is_empty()).then(|| Some(Rc::<str>::from(s))).or(Some(None))
    })
    .flatten();
    c.scale_shape = cx.pick("-fx-scale-shape", None, boolean).unwrap_or(true);
    c.position_shape = cx.pick("-fx-position-shape", None, boolean).unwrap_or(true);

    let size = |name: &str| cx.pick(name, None, |t| cx.size_px(t));
    c.min_w = size("-fx-min-width");
    c.min_h = size("-fx-min-height");
    c.pref_w = size("-fx-pref-width");
    c.pref_h = size("-fx-pref-height");
    c.max_w = size("-fx-max-width");
    c.max_h = size("-fx-max-height");

    c.spacing = cx.pick("-fx-spacing", user.spacing, |t| cx.size_px(t)).unwrap_or(0.0);
    c.hgap = cx.pick("-fx-hgap", user.hgap, |t| cx.size_px(t)).unwrap_or(0.0);
    c.vgap = cx.pick("-fx-vgap", user.vgap, |t| cx.size_px(t)).unwrap_or(0.0);
    c.alignment = cx.pick("-fx-alignment", user.alignment, Pos::parse);
    c.graphic_text_gap = cx.pick("-fx-graphic-text-gap", user.graphic_text_gap, |t| cx.size_px(t)).unwrap_or(4.0);
    c.content_display = cx
        .pick("-fx-content-display", user.content_display, |t| {
            Some(match t.trim().to_ascii_lowercase().as_str() {
                "left" => ContentDisplay::Left,
                "right" => ContentDisplay::Right,
                "top" => ContentDisplay::Top,
                "bottom" => ContentDisplay::Bottom,
                "center" => ContentDisplay::Center,
                "graphic-only" => ContentDisplay::GraphicOnly,
                "text-only" => ContentDisplay::TextOnly,
                _ => return None,
            })
        })
        .unwrap_or_default();
    c.text_alignment = cx
        .pick("-fx-text-alignment", user.text_alignment, |t| {
            Some(match t.trim().to_ascii_lowercase().as_str() {
                "left" => TextAlignment::Left,
                "center" => TextAlignment::Center,
                "right" => TextAlignment::Right,
                "justify" => TextAlignment::Justify,
                _ => return None,
            })
        })
        .unwrap_or_default();
    c.wrap_text = cx.pick("-fx-wrap-text", user.wrap_text, boolean).unwrap_or(false);
    c.underline = cx.pick("-fx-underline", user.underline, boolean).unwrap_or(false);
    c.strikethrough = cx.pick("-fx-strikethrough", user.strikethrough, boolean).unwrap_or(false);
    c.line_spacing = cx.pick("-fx-line-spacing", user.line_spacing, |t| cx.size_px(t)).unwrap_or(0.0);
    c.overrun = cx
        .pick("-fx-text-overrun", user.text_overrun, |t| {
            Some(match t.trim().to_ascii_lowercase().as_str() {
                "ellipsis" => Overrun::Ellipsis,
                "clip" => Overrun::Clip,
                "center-ellipsis" => Overrun::CenterEllipsis,
                "leading-ellipsis" => Overrun::LeadingEllipsis,
                "word-ellipsis" | "center-word-ellipsis" | "leading-word-ellipsis" => Overrun::WordEllipsis,
                _ => return None,
            })
        })
        .unwrap_or_default();
    c.label_padding = cx
        .pick("-fx-label-padding", None, |t| cx.insets(t))
        .map(|p| Insets::new(p[0], p[1], p[2], p[3]))
        .unwrap_or_default();

    // shape defaults: filled black, except lines which are stroked
    let line_like = matches!(node.type_name, "Line" | "Polyline" | "Path");
    let black = Paint::Color(Rgba::BLACK);
    c.fill = cx
        .pick("-fx-fill", user.fill.clone(), |t| cx.paint_or_null(t))
        .unwrap_or_else(|| (!line_like && !matches!(node.kind, crate::node::Kind::Region)).then(|| black.clone()));
    c.stroke = cx.pick("-fx-stroke", user.stroke.clone(), |t| cx.paint_or_null(t)).unwrap_or_else(|| line_like.then(|| black.clone()));
    c.stroke_width = cx.pick("-fx-stroke-width", user.stroke_width, |t| cx.size_px(t)).unwrap_or(1.0);
    c.stroke_line_cap = cx
        .pick("-fx-stroke-line-cap", user.stroke_line_cap, |t| {
            Some(match t.trim().to_ascii_lowercase().as_str() {
                "round" => LineCap::Round,
                "butt" => LineCap::Butt,
                "square" => LineCap::Square,
                _ => return None,
            })
        })
        .unwrap_or(LineCap::Square);
    c.stroke_line_join = cx
        .pick("-fx-stroke-line-join", user.stroke_line_join, |t| {
            Some(match t.trim().to_ascii_lowercase().as_str() {
                "round" => LineJoin::Round,
                "bevel" => LineJoin::Bevel,
                "miter" => LineJoin::Miter,
                _ => return None,
            })
        })
        .unwrap_or_default();
    c.stroke_type = cx
        .pick("-fx-stroke-type", user.stroke_type, |t| {
            Some(match t.trim().to_ascii_lowercase().as_str() {
                "inside" => StrokeType::Inside,
                "outside" => StrokeType::Outside,
                _ => StrokeType::Centered,
            })
        })
        .unwrap_or(StrokeType::Centered);
    c.stroke_dashes = cx.pick("-fx-stroke-dash-array", None, |t| {
        let v: Vec<f64> = t.split([' ', ',']).filter_map(|w| w.trim().parse().ok()).collect();
        (!v.is_empty()).then_some(v)
    });

    c.translate_x = cx.pick("-fx-translate-x", None, |t| cx.size_px(t));
    c.translate_y = cx.pick("-fx-translate-y", None, |t| cx.size_px(t));
    c.scale_x = cx.pick("-fx-scale-x", None, value::number);
    c.scale_y = cx.pick("-fx-scale-y", None, value::number);
    c.rotate = cx.pick("-fx-rotate", None, value::number);
    let paint = |name: &str| cx.pick(name, None, |t| cx.paint(t));
    c.highlight_fill = paint("-fx-highlight-fill");
    c.highlight_text_fill = paint("-fx-highlight-text-fill");
    c.prompt_fill = paint("-fx-prompt-text-fill");
    c.arc_width = cx.pick("-fx-arc-width", None, |t| cx.size_px(t));
    c.arc_height = cx.pick("-fx-arc-height", None, |t| cx.size_px(t));
    c.hbar_policy = cx.pick("-fx-hbar-policy", None, policy);
    c.vbar_policy = cx.pick("-fx-vbar-policy", None, policy);
    c.fit_to_width = cx.pick("-fx-fit-to-width", None, boolean);
    c.fit_to_height = cx.pick("-fx-fit-to-height", None, boolean);
    c.bounds_center = cx.pick("-fx-bounds-type", None, |t| Some(t.trim().eq_ignore_ascii_case("logical_vertical_center"))).unwrap_or(false);
    c.visibility_hidden = cx.pick("visibility", None, |t| Some(t.trim() == "hidden")).unwrap_or(false);
    c.decls = Rc::new(decls);
    c
}

/// Parses an inline style string once.
pub(crate) fn inline_declarations(text: &str) -> Vec<(String, String)> {
    css::parse_declarations(text)
}
