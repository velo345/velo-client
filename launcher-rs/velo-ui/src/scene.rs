//! Geometry of nodes: layout bounds, transforms, shapes and their paths, Text / TextFlow, ImageView sizing.

use std::rc::Rc;

use skia_safe::{Matrix, Path, PathBuilder, Rect};

use crate::geom::Bounds;
use crate::node::*;
use crate::style::Fill;
use crate::text;
use crate::ui::Ui;
use crate::value::Size;

impl Ui {
    /// The font a node's text uses (computed).
    pub(crate) fn font_of(&self, id: NodeId) -> FontSpec {
        self.n(id).style.font.clone()
    }

    /// Layout of a `Text` node's string.
    pub(crate) fn text_layout_of(&self, id: NodeId) -> Rc<text::Layout> {
        let n = self.n(id);
        let (s, wrap) = match &n.kind {
            Kind::Text(t) => (t.text.clone(), t.wrapping_width),
            _ => (Rc::from(""), 0.0),
        };
        text::layout_cached(&n.style.font, &s, wrap, n.style.line_spacing, n.style.bounds_center)
    }

    pub(crate) fn local_bounds(&self, n: &Node) -> Bounds {
        match &n.kind {
            Kind::Group => {
                let mut out: Option<Bounds> = None;
                for &c in &n.children {
                    if !self.get(c).is_some_and(|c| c.visible) {
                        continue;
                    }
                    let b = self.bounds_in_parent(c);
                    out = Some(out.map_or(b, |o| o.union(&b)));
                }
                out.unwrap_or(Bounds::new(0.0, 0.0, 0.0, 0.0))
            }
            Kind::Shape(g) => {
                let b = self.geometry_bounds(g);
                match (&n.style.stroke, geometry_path(g)) {
                    // JavaFX's layout bounds of a shape take in its (centred) stroke
                    (Some(_), Some(path)) if n.style.stroke_type != crate::style::StrokeType::Inside => {
                        let mut p = skia_safe::Paint::default();
                        p.set_style(skia_safe::paint::Style::Stroke);
                        let grow = if n.style.stroke_type == crate::style::StrokeType::Outside { 2.0 } else { 1.0 };
                        p.set_stroke_width((n.style.stroke_width * grow) as f32);
                        p.set_stroke_cap(cap(n.style.stroke_line_cap));
                        p.set_stroke_join(join(n.style.stroke_line_join));
                        match stroke_outline(&path, &p) {
                            Some(out) => {
                                let r = out.compute_tight_bounds();
                                b.union(&Bounds::new(r.left as f64, r.top as f64, r.width() as f64, r.height() as f64))
                            }
                            None => b,
                        }
                    }
                    _ => b,
                }
            }
            Kind::Text(t) => {
                let l = text::layout_cached(&n.style.font, &t.text, t.wrapping_width, n.style.line_spacing, n.style.bounds_center);
                let w = if t.wrapping_width > 0.0 { l.width.max(0.0) } else { l.width };
                Bounds::new(0.0, -l.ascent, w, l.height)
            }
            Kind::Canvas(c) => Bounds::new(0.0, 0.0, c.width, c.height),
            Kind::Image(i) => {
                let (w, h) = self.image_size(i);
                Bounds::new(0.0, 0.0, w, h)
            }
            _ => Bounds::new(0.0, 0.0, n.width, n.height),
        }
    }

    fn image_size(&self, i: &ImageData) -> (f64, f64) {
        let Some(img) = &i.image else { return (0.0, 0.0) };
        let (iw, ih) = match i.viewport {
            Some(v) => (v.w, v.h),
            None => (img.width(), img.height()),
        };
        let (fw, fh) = (i.fit_width, i.fit_height);
        if fw <= 0.0 && fh <= 0.0 {
            return (iw, ih);
        }
        if i.preserve_ratio {
            let s = match (fw > 0.0, fh > 0.0) {
                (true, true) => (fw / iw).min(fh / ih),
                (true, false) => fw / iw,
                _ => fh / ih,
            };
            (iw * s, ih * s)
        } else {
            (if fw > 0.0 { fw } else { iw }, if fh > 0.0 { fh } else { ih })
        }
    }

    pub(crate) fn geometry_bounds(&self, g: &Geometry) -> Bounds {
        match g {
            Geometry::Rect { x, y, width, height, .. } => Bounds::new(*x, *y, *width, *height),
            Geometry::Circle { cx, cy, radius } => Bounds::new(cx - radius, cy - radius, radius * 2.0, radius * 2.0),
            Geometry::Ellipse { cx, cy, rx, ry } => Bounds::new(cx - rx, cy - ry, rx * 2.0, ry * 2.0),
            Geometry::Line { x1, y1, x2, y2 } => Bounds::new(x1.min(*x2), y1.min(*y2), (x1 - x2).abs(), (y1 - y2).abs()),
            Geometry::SvgPath { .. } | Geometry::Arc { .. } | Geometry::Polygon { .. } | Geometry::Polyline { .. } => {
                let r = geometry_path(g).map(|p| p.compute_tight_bounds()).unwrap_or(Rect::new(0.0, 0.0, 0.0, 0.0));
                Bounds::new(r.left as f64, r.top as f64, r.width() as f64, r.height() as f64)
            }
        }
    }

    /// Node to parent: translate(layout + translate) · around the centre of the layout bounds: rotate, scale.
    pub(crate) fn transform_of(&self, id: NodeId) -> Matrix {
        let Some(n) = self.get(id) else { return Matrix::new_identity() };
        let (sx, sy, rot) = (n.style.scale_x.unwrap_or(n.scale_x), n.style.scale_y.unwrap_or(n.scale_y), n.style.rotate.unwrap_or(n.rotate));
        let tx = n.style.translate_x.unwrap_or(n.translate_x);
        let ty = n.style.translate_y.unwrap_or(n.translate_y);
        let mut m = Matrix::translate(((n.layout_x + tx) as f32, (n.layout_y + ty) as f32));
        if sx != 1.0 || sy != 1.0 || rot != 0.0 {
            let b = self.local_bounds(n);
            let (cx, cy) = (b.center_x(), b.center_y());
            m.pre_translate((cx as f32, cy as f32));
            if rot != 0.0 {
                m.pre_rotate(rot as f32, None);
            }
            if sx != 1.0 || sy != 1.0 {
                m.pre_scale((sx as f32, sy as f32), None);
            }
            m.pre_translate((-cx as f32, -cy as f32));
        }
        m
    }

    pub(crate) fn to_scene_matrix(&self, id: NodeId) -> Matrix {
        let mut chain = Vec::new();
        let mut at = Some(id);
        while let Some(n) = at {
            chain.push(n);
            let node = match self.get(n) {
                Some(x) => x,
                None => break,
            };
            at = node.parent.or(node.clip_of);
        }
        let mut m = Matrix::new_identity();
        for n in chain.into_iter().rev() {
            m = Matrix::concat(&m, &self.transform_of(n));
        }
        m
    }

    pub(crate) fn sort_paint_order(&self, kids: &mut [NodeId]) {
        // lower viewOrder is drawn later (on top); stable for equal ones
        if kids.iter().any(|k| self.get(*k).is_some_and(|n| n.view_order != 0.0)) {
            kids.sort_by(|a, b| {
                let (va, vb) = (self.n(*a).view_order, self.n(*b).view_order);
                vb.total_cmp(&va)
            });
        }
    }

    // ---- shape geometry ----

    pub(crate) fn shape_path(&self, id: NodeId) -> Option<Path> {
        match &self.get(id)?.kind {
            Kind::Shape(g) => geometry_path(g),
            _ => None,
        }
    }

    pub(crate) fn shape_contains(&self, id: NodeId, x: f64, y: f64) -> bool {
        let n = self.n(id);
        let Some(path) = self.shape_path(id) else { return false };
        let filled = n.style.fill.is_some() || !matches!(n.kind, Kind::Shape(_));
        let stroked = n.style.stroke.is_some();
        if filled && path.contains((x as f32, y as f32)) {
            return true;
        }
        if stroked {
            let w = n.style.stroke_width as f32;
            let mut p = skia_safe::Paint::default();
            p.set_style(skia_safe::paint::Style::Stroke);
            p.set_stroke_width(w);
            if let Some(stroke) = stroke_outline(&path, &p) {
                return stroke.contains((x as f32, y as f32));
            }
        }
        // fills default to black when never set
        if !filled && !stroked && n.style.fill.is_none() && path.contains((x as f32, y as f32)) {
            return false;
        }
        false
    }

    /// A clip node's geometry contains the point (clip shapes fill whatever their paint).
    pub(crate) fn contains_clip(&self, clip: NodeId, x: f64, y: f64) -> bool {
        let Some(c) = self.get(clip) else { return true };
        let p = self.transform_of(clip).invert().map_or((x as f32, y as f32), |m| {
            let q = m.map_point((x as f32, y as f32));
            (q.x, q.y)
        });
        match &c.kind {
            Kind::Shape(_) => self.shape_path(clip).is_none_or(|path| path.contains(p)),
            _ => inside(Rect::from_xywh(0.0, 0.0, c.width as f32, c.height as f32), p.0, p.1),
        }
    }

    /// Background fills (when the region does not pick on its bounds).
    pub(crate) fn region_fill_contains(&mut self, id: NodeId, x: f64, y: f64) -> bool {
        let n = self.n(id);
        let (w, h) = (n.width, n.height);
        for fill in &n.style.background {
            if fill.paint.is_invisible() {
                continue;
            }
            let rr = fill_rrect(fill, w, h, n.style.font.size);
            if rr.contains(Rect::from_xywh(x as f32, y as f32, 0.01, 0.01)) {
                return true;
            }
        }
        for b in &n.style.border {
            let outer = Rect::from_xywh(0.0, 0.0, w as f32, h as f32);
            if inside(outer, x as f32, y as f32) {
                let inner = Rect::new(b.widths[3] as f32, b.widths[0] as f32, (w - b.widths[1]) as f32, (h - b.widths[2]) as f32);
                if !inside(inner, x as f32, y as f32) {
                    return true;
                }
            }
        }
        false
    }

    // ---- TextFlow ----

    pub(crate) fn compute_text_flow(&mut self, id: NodeId, which: usize, dim: crate::layout::Dim, arg: f64) -> f64 {
        use crate::layout::Dim;
        let i = self.insets(id);
        let kids = self.managed_children(id);
        let content = match dim {
            Dim::Width => {
                if which == 0 {
                    // min: the widest word-ish; the longest unbreakable run of any text
                    0.0
                } else {
                    kids.iter().map(|k| self.pref_width_of_text(*k)).sum::<f64>()
                }
            }
            Dim::Height => {
                let width = if arg < 0.0 { f64::MAX } else { arg - i.left - i.right };
                self.flow_text_height(&kids, width)
            }
        };
        content + if dim == Dim::Width { i.left + i.right } else { i.top + i.bottom }
    }

    fn pref_width_of_text(&mut self, k: NodeId) -> f64 {
        match &self.n(k).kind {
            Kind::Text(_) => self.layout_bounds(k).w,
            _ => self.pref_width(k, -1.0),
        }
    }

    fn flow_text_height(&mut self, kids: &[NodeId], width: f64) -> f64 {
        let mut y = 0.0;
        let mut x = 0.0;
        let mut line_h = 0.0f64;
        for &k in kids {
            if let Kind::Text(t) = &self.n(k).kind {
                let spec = self.n(k).style.font.clone();
                let s = t.text.clone();
                let l = text::layout_cached(&spec, &s, 0.0, 0.0, self.n(k).style.bounds_center);
                let mut first = true;
                for line in &l.lines {
                    if !first || (x + line.width > width && x > 0.0) {
                        y += line_h;
                        x = 0.0;
                        line_h = 0.0;
                    }
                    x += line.width;
                    line_h = line_h.max(l.line_height);
                    first = false;
                }
            }
        }
        y + line_h
    }

    pub(crate) fn layout_text_flow(&mut self, id: NodeId) {
        let i = self.insets(id);
        let width = self.n(id).width - i.left - i.right;
        let kids = self.managed_children(id);
        let (mut x, mut y, mut line_h) = (0.0, 0.0, 0.0f64);
        for k in kids {
            if !matches!(self.n(k).kind, Kind::Text(_)) {
                self.autosize(k);
                continue;
            }
            // a Text child inside a TextFlow wraps by the flow's width: lay it as one block starting at the cursor
            let b = self.layout_bounds(k);
            if x + b.w > width && x > 0.0 {
                y += line_h;
                x = 0.0;
                line_h = 0.0;
            }
            self.relocate(k, i.left + x, i.top + y);
            x += b.w;
            line_h = line_h.max(b.h);
        }
    }
}

/// The area a stroked path covers, as a path.
pub(crate) fn stroke_outline(path: &Path, paint: &skia_safe::Paint) -> Option<Path> {
    let mut out = PathBuilder::new();
    skia_safe::path_utils::fill_path_with_paint(path, paint, &mut out, None, None).then(|| out.detach())
}

pub(crate) fn cap(c: LineCap) -> skia_safe::paint::Cap {
    match c {
        LineCap::Butt => skia_safe::paint::Cap::Butt,
        LineCap::Round => skia_safe::paint::Cap::Round,
        LineCap::Square => skia_safe::paint::Cap::Square,
    }
}

pub(crate) fn join(j: LineJoin) -> skia_safe::paint::Join {
    match j {
        LineJoin::Miter => skia_safe::paint::Join::Miter,
        LineJoin::Round => skia_safe::paint::Join::Round,
        LineJoin::Bevel => skia_safe::paint::Join::Bevel,
    }
}

pub(crate) fn fill_rrect(fill: &Fill, w: f64, h: f64, em: f64) -> skia_safe::RRect {
    let rect = Rect::new(
        fill.insets[3] as f32,
        fill.insets[0] as f32,
        (w - fill.insets[1]) as f32,
        (h - fill.insets[2]) as f32,
    );
    let r = |s: Size| match s {
        Size::Px(v) => v,
        Size::Em(v) => v * em,
        Size::Percent(p) => p / 100.0 * w.min(h),
    } as f32;
    // JavaFX radii are for the *outer* shape; a `-fx-background-radius: 10` is the corner radius, not a diameter
    let radii = [
        skia_safe::Point::new(r(fill.radii[0]), r(fill.radii[0])),
        skia_safe::Point::new(r(fill.radii[1]), r(fill.radii[1])),
        skia_safe::Point::new(r(fill.radii[2]), r(fill.radii[2])),
        skia_safe::Point::new(r(fill.radii[3]), r(fill.radii[3])),
    ];
    skia_safe::RRect::new_rect_radii(rect, &radii)
}

pub(crate) fn geometry_path(g: &Geometry) -> Option<Path> {
    let mut b = PathBuilder::new();
    match g {
        Geometry::Rect { x, y, width, height, arc_width, arc_height } => {
            let r = Rect::from_xywh(*x as f32, *y as f32, *width as f32, *height as f32);
            if *arc_width > 0.0 || *arc_height > 0.0 {
                // JavaFX arcs are diameters
                b.add_rrect(skia_safe::RRect::new_rect_xy(r, (*arc_width / 2.0) as f32, (*arc_height / 2.0) as f32), None, None);
            } else {
                b.add_rect(r, None, None);
            }
        }
        Geometry::Circle { cx, cy, radius } => {
            b.add_circle((*cx as f32, *cy as f32), *radius as f32, None);
        }
        Geometry::Ellipse { cx, cy, rx, ry } => {
            b.add_oval(Rect::new((cx - rx) as f32, (cy - ry) as f32, (cx + rx) as f32, (cy + ry) as f32), None, None);
        }
        Geometry::Line { x1, y1, x2, y2 } => {
            b.move_to((*x1 as f32, *y1 as f32));
            b.line_to((*x2 as f32, *y2 as f32));
        }
        Geometry::SvgPath { content } => return skia_safe::utils::parse_path::from_svg(&**content),
        Geometry::Arc { cx, cy, rx, ry, start, length, kind } => {
            let oval = Rect::new((cx - rx) as f32, (cy - ry) as f32, (cx + rx) as f32, (cy + ry) as f32);
            // JavaFX angles are counter-clockwise from 3 o'clock
            let (s, l) = (-*start as f32, -*length as f32);
            if *kind == ArcType::Round {
                b.move_to((*cx as f32, *cy as f32));
            }
            b.arc_to(oval, s, l, *kind != ArcType::Round);
            if *kind != ArcType::Open {
                b.close();
            }
        }
        Geometry::Polygon { points } | Geometry::Polyline { points } => {
            for (i, p) in points.chunks_exact(2).enumerate() {
                if i == 0 {
                    b.move_to((p[0] as f32, p[1] as f32));
                } else {
                    b.line_to((p[0] as f32, p[1] as f32));
                }
            }
            if matches!(g, Geometry::Polygon { .. }) {
                b.close();
            }
        }
    }
    Some(b.detach())
}


fn inside(r: Rect, x: f32, y: f32) -> bool {
    x >= r.left && x < r.right && y >= r.top && y < r.bottom
}
