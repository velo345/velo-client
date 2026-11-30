//! Layout as OpenJFX 21 does it: Region / HBox / VBox / StackPane / FlowPane / GridPane / BorderPane / Pane / Group,
//! min-pref-max with content bias, grow priorities, margins and pixel snapping.

use crate::geom::*;
use crate::node::*;
use crate::ui::{Ui, WindowId};

#[derive(Clone, Copy, PartialEq)]
pub(crate) enum Dim {
    Width,
    Height,
}

const MIN: usize = 0;
const PREF: usize = 1;
const MAXI: usize = 2;
/// sentinel for the cache: `arg` of -1 is common
const VALID: u64 = 1;

impl Ui {
    // ---- snapping ----

    pub(crate) fn sc(&self, id: NodeId) -> f64 {
        self.snap_scale(id)
    }
    pub(crate) fn snaps(&self, id: NodeId) -> bool {
        self.get(id).is_some_and(|n| n.snap_to_pixel)
    }
    pub(crate) fn snap_space(&self, id: NodeId, v: f64) -> f64 {
        if self.snaps(id) {
            snap_space(v, self.sc(id))
        } else {
            v
        }
    }
    pub(crate) fn snap_size(&self, id: NodeId, v: f64) -> f64 {
        if self.snaps(id) && v.is_finite() && v < 1e15 {
            snap_size(v, self.sc(id))
        } else {
            v
        }
    }
    pub(crate) fn snap_pos(&self, id: NodeId, v: f64) -> f64 {
        self.snap_space(id, v)
    }

    /// `getInsets()`: padding plus borders.
    pub fn insets(&self, id: NodeId) -> Insets {
        let Some(n) = self.get(id) else { return Insets::EMPTY };
        let p = n.style.padding;
        let b = n.style.border_insets();
        Insets::new(p.top + b.top, p.right + b.right, p.bottom + b.bottom, p.left + b.left)
    }

    /// `snappedTopInset()` and friends.
    pub fn snapped_insets(&self, id: NodeId) -> Insets {
        let i = self.insets(id);
        Insets::new(self.snap_space(id, i.top), self.snap_space(id, i.right), self.snap_space(id, i.bottom), self.snap_space(id, i.left))
    }

    pub(crate) fn managed_children(&self, id: NodeId) -> Vec<NodeId> {
        self.get(id).map(|n| n.children.iter().copied().filter(|c| self.get(*c).is_some_and(|c| c.managed)).collect()).unwrap_or_default()
    }

    pub(crate) fn margin(&self, id: NodeId) -> Insets {
        self.get(id).and_then(|n| n.constraints.margin).unwrap_or_default()
    }

    pub fn is_resizable(&self, id: NodeId) -> bool {
        self.get(id).is_some_and(|n| {
            !matches!(n.kind, Kind::Group | Kind::Shape(_) | Kind::Text(_) | Kind::Canvas(_) | Kind::Image(_))
        })
    }

    pub fn content_bias(&mut self, id: NodeId) -> Option<Orientation> {
        let Some(n) = self.get(id) else { return None };
        match &n.kind {
            Kind::Labeled(_) => n.style.wrap_text.then_some(Orientation::Horizontal),
            Kind::Flow(f) => Some(f.orientation),
            Kind::TextFlow => Some(Orientation::Horizontal),
            Kind::Custom(c) => {
                let c = c.clone();
                c.content_bias(self, id)
            }
            Kind::HBox { .. } | Kind::VBox { .. } | Kind::StackPane | Kind::Pane | Kind::Region | Kind::Grid(_) => {
                let mut bias = None;
                for c in self.managed_children(id) {
                    if let Some(b) = self.content_bias(c) {
                        bias = Some(b);
                        if b == Orientation::Horizontal {
                            break;
                        }
                    }
                }
                bias
            }
            Kind::BorderPane(b) => {
                let (c, l, r) = (b.center, b.left, b.right);
                if let Some(bias) = c.filter(|c| self.n(*c).managed).and_then(|c| self.content_bias(c)) {
                    return Some(bias);
                }
                for side in [r, l].into_iter().flatten() {
                    if self.n(side).managed && self.content_bias(side) == Some(Orientation::Vertical) {
                        return Some(Orientation::Vertical);
                    }
                }
                None
            }
            _ => None,
        }
    }

    // ---- the six sizes ----

    fn cached(&self, id: NodeId, slot: usize, arg: f64) -> Option<f64> {
        let n = self.get(id)?;
        let (a, v, ok) = n.size_cache[slot].get();
        (ok == VALID && a == arg).then_some(v)
    }

    fn store(&self, id: NodeId, slot: usize, arg: f64, v: f64) -> f64 {
        if let Some(n) = self.get(id) {
            n.size_cache[slot].set((arg, v, VALID));
        }
        v
    }

    /// The override in force (CSS beats code, code beats the user-agent value).
    fn override_of(&self, id: NodeId, which: usize, dim: Dim) -> f64 {
        let Some(n) = self.get(id) else { return USE_COMPUTED_SIZE };
        let s = &n.style;
        let (css, code) = match (which, dim) {
            (MIN, Dim::Width) => (s.min_w, n.min_w),
            (MIN, Dim::Height) => (s.min_h, n.min_h),
            (PREF, Dim::Width) => (s.pref_w, n.pref_w),
            (PREF, Dim::Height) => (s.pref_h, n.pref_h),
            (_, Dim::Width) => (s.max_w, n.max_w),
            (_, Dim::Height) => (s.max_h, n.max_h),
        };
        css.unwrap_or(code)
    }

    pub fn min_width(&mut self, id: NodeId, height: f64) -> f64 {
        self.size(id, MIN, Dim::Width, height)
    }
    pub fn pref_width(&mut self, id: NodeId, height: f64) -> f64 {
        self.size(id, PREF, Dim::Width, height)
    }
    pub fn max_width(&mut self, id: NodeId, height: f64) -> f64 {
        self.size(id, MAXI, Dim::Width, height)
    }
    pub fn min_height(&mut self, id: NodeId, width: f64) -> f64 {
        self.size(id, MIN, Dim::Height, width)
    }
    pub fn pref_height(&mut self, id: NodeId, width: f64) -> f64 {
        self.size(id, PREF, Dim::Height, width)
    }
    pub fn max_height(&mut self, id: NodeId, width: f64) -> f64 {
        self.size(id, MAXI, Dim::Height, width)
    }

    fn size(&mut self, id: NodeId, which: usize, dim: Dim, arg: f64) -> f64 {
        if self.get(id).is_none() {
            return 0.0;
        }
        if !self.is_resizable(id) {
            let b = self.layout_bounds(id);
            return if dim == Dim::Width { b.w } else { b.h };
        }
        let over = self.override_of(id, which, dim);
        if over != USE_COMPUTED_SIZE {
            if which != PREF && over == USE_PREF_SIZE {
                return self.size(id, PREF, dim, arg);
            }
            return if over.is_nan() || over < 0.0 { 0.0 } else { over };
        }
        let slot = match (which, dim) {
            (MIN, Dim::Width) => Some(0),
            (PREF, Dim::Width) => Some(1),
            (MIN, Dim::Height) => Some(2),
            (PREF, Dim::Height) => Some(3),
            _ => None,
        };
        if let Some(s) = slot {
            if let Some(v) = self.cached(id, s, arg) {
                return v;
            }
        }
        let v = self.compute(id, which, dim, arg);
        let v = if v.is_nan() || v < 0.0 { 0.0 } else { v };
        match slot {
            Some(s) => self.store(id, s, arg, v),
            None => v,
        }
    }

    fn compute(&mut self, id: NodeId, which: usize, dim: Dim, arg: f64) -> f64 {
        let kind = self.n(id).kind.clone_light();
        match kind {
            LightKind::Custom(c) => {
                let got = match (which, dim) {
                    (MIN, Dim::Width) => c.compute_min_width(self, id, arg),
                    (MIN, Dim::Height) => c.compute_min_height(self, id, arg),
                    (PREF, Dim::Width) => c.compute_pref_width(self, id, arg),
                    (PREF, Dim::Height) => c.compute_pref_height(self, id, arg),
                    _ => None,
                };
                got.unwrap_or_else(|| self.compute_pane(id, which, dim, arg))
            }
            LightKind::Region | LightKind::Pane => self.compute_pane(id, which, dim, arg),
            LightKind::HBox(fill) => {
                if which == MAXI {
                    MAX
                } else {
                    let fill = fill && self.fills_height(id);
                    self.compute_box(id, true, fill, which == MIN, dim, arg)
                }
            }
            LightKind::VBox(fill) => {
                if which == MAXI {
                    MAX
                } else {
                    self.compute_box(id, false, fill, which == MIN, dim, arg)
                }
            }
            LightKind::Stack => {
                if which == MAXI {
                    MAX
                } else {
                    self.compute_stack(id, which == MIN, dim, arg)
                }
            }
            LightKind::Flow => {
                if which == MAXI {
                    MAX
                } else {
                    self.compute_flow(id, which == MIN, dim, arg)
                }
            }
            LightKind::Grid => {
                if which == MAXI {
                    MAX
                } else {
                    self.compute_grid(id, which == MIN, dim, arg)
                }
            }
            LightKind::Border => {
                if which == MAXI {
                    MAX
                } else {
                    self.compute_border(id, which == MIN, dim, arg)
                }
            }
            LightKind::TextFlow => {
                if which == MAXI {
                    MAX
                } else {
                    self.compute_text_flow(id, which, dim, arg)
                }
            }
            LightKind::Control => self.compute_control(id, which, dim, arg),
            LightKind::Other => 0.0,
        }
    }

    /// Region / Pane: the insets plus where the children are.
    fn compute_pane(&mut self, id: NodeId, which: usize, dim: Dim, _arg: f64) -> f64 {
        let i = self.insets(id);
        let (a, b) = if dim == Dim::Width { (i.left, i.right) } else { (i.top, i.bottom) };
        match which {
            MAXI => MAX,
            MIN => a + b,
            _ => {
                let mut low = 0.0f64;
                let mut high = 0.0f64;
                for c in self.managed_children(id) {
                    let bounds = self.layout_bounds(c);
                    let (start, size) = if dim == Dim::Width {
                        let s = bounds.x + self.n(c).layout_x;
                        (s, bounded(self.min_width(c, -1.0), self.pref_width(c, -1.0), self.max_width(c, -1.0)))
                    } else {
                        let s = bounds.y + self.n(c).layout_y;
                        (s, bounded(self.min_height(c, -1.0), self.pref_height(c, -1.0), self.max_height(c, -1.0)))
                    };
                    low = low.min(start);
                    high = high.max(start + size);
                }
                a + (high - low) + b
            }
        }
    }

    // ---- child areas (Region.computeChild*Area*) ----

    pub(crate) fn child_min_area_width(&mut self, parent: NodeId, child: NodeId, margin: Insets, height: f64, fill_height: bool) -> f64 {
        let left = self.snap_space(parent, margin.left);
        let right = self.snap_space(parent, margin.right);
        let mut alt = -1.0;
        if height != -1.0 && self.is_resizable(child) && self.content_bias(child) == Some(Orientation::Vertical) {
            let content = height - self.snap_space(parent, margin.top) - self.snap_space(parent, margin.bottom);
            alt = if fill_height {
                { let v = bounded(self.min_height(child, -1.0), content, self.max_height(child, -1.0)); self.snap_size(parent, v) }
            } else {
                let max = self.max_height(child, -1.0).min(content);
                { let v = bounded(self.min_height(child, -1.0), self.pref_height(child, -1.0), max); self.snap_size(parent, v) }
            };
        }
        let w = self.min_width(child, alt);
        left + self.snap_size(parent, w) + right
    }

    pub(crate) fn child_pref_area_width(&mut self, parent: NodeId, child: NodeId, margin: Insets, height: f64, fill_height: bool) -> f64 {
        let left = self.snap_space(parent, margin.left);
        let right = self.snap_space(parent, margin.right);
        let mut alt = -1.0;
        if height != -1.0 && self.is_resizable(child) && self.content_bias(child) == Some(Orientation::Vertical) {
            let content = height - self.snap_space(parent, margin.top) - self.snap_space(parent, margin.bottom);
            alt = if fill_height {
                { let v = bounded(self.min_height(child, -1.0), content, self.max_height(child, -1.0)); self.snap_size(parent, v) }
            } else {
                let max = self.max_height(child, -1.0).min(content);
                { let v = bounded(self.min_height(child, -1.0), self.pref_height(child, -1.0), max); self.snap_size(parent, v) }
            };
        }
        let w = bounded(self.min_width(child, alt), self.pref_width(child, alt), self.max_width(child, alt));
        left + self.snap_size(parent, w) + right
    }

    pub(crate) fn child_max_area_width(&mut self, parent: NodeId, child: NodeId, margin: Insets, height: f64, fill_height: bool) -> f64 {
        let mut max = self.max_width(child, -1.0);
        if max == MAX {
            return max;
        }
        let left = self.snap_space(parent, margin.left);
        let right = self.snap_space(parent, margin.right);
        let mut alt = -1.0;
        if height != -1.0 && self.is_resizable(child) && self.content_bias(child) == Some(Orientation::Vertical) {
            let content = height - self.snap_space(parent, margin.top) - self.snap_space(parent, margin.bottom);
            alt = if fill_height {
                { let v = bounded(self.min_height(child, -1.0), content, self.max_height(child, -1.0)); self.snap_size(parent, v) }
            } else {
                let m = self.max_height(child, -1.0).min(content);
                { let v = bounded(self.min_height(child, -1.0), self.pref_height(child, -1.0), m); self.snap_size(parent, v) }
            };
            max = self.max_width(child, alt);
        }
        let v = bounded(self.min_width(child, alt), max, MAX);
        left + self.snap_size(parent, v) + right
    }

    pub(crate) fn child_min_area_height(&mut self, parent: NodeId, child: NodeId, complement: f64, margin: Insets, width: f64) -> f64 {
        let top = self.snap_space(parent, margin.top);
        let bottom = self.snap_space(parent, margin.bottom);
        let mut alt = -1.0;
        if self.is_resizable(child) && self.content_bias(child) == Some(Orientation::Horizontal) {
            let left = self.snap_space(parent, margin.left);
            let right = self.snap_space(parent, margin.right);
            let max = self.max_width(child, -1.0);
            let v = if width != -1.0 { bounded(self.min_width(child, -1.0), width - left - right, max) } else { max };
            alt = self.snap_size(parent, v);
        }
        if complement != -1.0 {
            match self.baseline_offset(child) {
                None if self.is_resizable(child) => {
                    let h = self.min_height(child, alt);
                    top + self.snap_size(parent, h) + bottom + complement
                }
                b => b.unwrap_or_else(|| self.layout_bounds(child).h) + complement,
            }
        } else {
            let h = self.min_height(child, alt);
            top + self.snap_size(parent, h) + bottom
        }
    }

    pub(crate) fn child_pref_area_height(&mut self, parent: NodeId, child: NodeId, complement: f64, margin: Insets, width: f64) -> f64 {
        let top = self.snap_space(parent, margin.top);
        let bottom = self.snap_space(parent, margin.bottom);
        let mut alt = -1.0;
        if self.is_resizable(child) && self.content_bias(child) == Some(Orientation::Horizontal) {
            let left = self.snap_space(parent, margin.left);
            let right = self.snap_space(parent, margin.right);
            let v = if width != -1.0 { width - left - right } else { self.pref_width(child, -1.0) };
            let v = bounded(self.min_width(child, -1.0), v, self.max_width(child, -1.0));
            alt = self.snap_size(parent, v);
        }
        let h = bounded(self.min_height(child, alt), self.pref_height(child, alt), self.max_height(child, alt));
        if complement != -1.0 {
            match self.baseline_offset(child) {
                None if self.is_resizable(child) => top + self.snap_size(parent, h) + bottom + complement,
                b => top + b.unwrap_or_else(|| self.layout_bounds(child).h) + complement + bottom,
            }
        } else {
            top + self.snap_size(parent, h) + bottom
        }
    }

    pub(crate) fn child_max_area_height(&mut self, parent: NodeId, child: NodeId, margin: Insets, width: f64) -> f64 {
        let mut max = self.max_height(child, -1.0);
        if max == MAX {
            return max;
        }
        let top = self.snap_space(parent, margin.top);
        let bottom = self.snap_space(parent, margin.bottom);
        let mut alt = -1.0;
        if self.is_resizable(child) && self.content_bias(child) == Some(Orientation::Horizontal) {
            let left = self.snap_space(parent, margin.left);
            let right = self.snap_space(parent, margin.right);
            let v = if width != -1.0 {
                bounded(self.min_width(child, -1.0), width - left - right, self.max_width(child, -1.0))
            } else {
                self.min_width(child, -1.0)
            };
            alt = self.snap_size(parent, v);
            max = self.max_height(child, alt);
        }
        let v = bounded(self.min_height(child, alt), max, MAX);
        top + self.snap_size(parent, v) + bottom
    }

    /// `None` = `BASELINE_OFFSET_SAME_AS_HEIGHT`.
    pub fn baseline_offset(&mut self, id: NodeId) -> Option<f64> {
        let n = self.get(id)?;
        match &n.kind {
            Kind::Labeled(_) => Some(self.labeled_baseline(id)),
            Kind::TextInput(_) => Some(self.text_input_baseline(id)),
            Kind::Text(_) => {
                if let Some(span) = self.flow_span(n) {
                    return Some(span.runs.first().map_or(0.0, |r| r.baseline - span.bounds.y));
                }
                let l = self.text_layout_of(id);
                Some(l.baseline(0))
            }
            Kind::HBox { .. } => {
                let align = self.n(id).style.alignment.unwrap_or(Pos::TopLeft);
                if align.vpos() != VPos::Baseline {
                    return None;
                }
                let mut max = 0.0f64;
                for c in self.managed_children(id) {
                    let offset = self.baseline_offset(c)?;
                    let top = self.margin(c).top;
                    max = max.max(top + self.layout_bounds(c).y + offset);
                }
                Some(max + self.snapped_insets(id).top)
            }
            Kind::Group => {
                for c in self.managed_children(id) {
                    if let Some(o) = self.baseline_offset(c) {
                        let b = self.bounds_in_parent(c);
                        return Some(b.y + o);
                    }
                }
                Some(self.layout_bounds(id).h)
            }
            Kind::Shape(_) | Kind::Canvas(_) | Kind::Image(_) => Some(self.layout_bounds(id).h),
            Kind::StackPane | Kind::VBox { .. } | Kind::Flow(_) | Kind::Grid(_) | Kind::BorderPane(_) => None,
            _ => None,
        }
    }

    fn area_baseline_offset(&mut self, children: &[NodeId], widths: &dyn Fn(usize) -> f64, height: f64, fill: bool, complement: f64) -> f64 {
        let mut b = 0.0f64;
        for (i, &c) in children.iter().enumerate() {
            let margin = self.margin(c);
            let top = self.snap_space(c, margin.top);
            let bottom = self.snap_space(c, margin.bottom);
            match self.baseline_offset(c) {
                None => {
                    let alt = if self.content_bias(c) == Some(Orientation::Horizontal) { widths(i) } else { -1.0 };
                    let v = if fill {
                        bounded(self.min_height(c, alt), height - complement - top - bottom, self.max_height(c, alt))
                    } else {
                        let max = self.max_height(c, alt).min(height - complement - top - bottom);
                        bounded(self.min_height(c, alt), self.pref_height(c, alt), max)
                    };
                    b = b.max(top + v);
                }
                Some(o) => b = b.max(top + o),
            }
        }
        b
    }

    fn baseline_complement(&mut self, children: &[NodeId], min: bool) -> f64 {
        let mut bc = 0.0f64;
        for &c in children {
            let Some(o) = self.baseline_offset(c) else { continue };
            let h = if !self.is_resizable(c) {
                self.layout_bounds(c).h
            } else if min {
                self.min_height(c, -1.0)
            } else {
                self.pref_height(c, -1.0)
            };
            bc = bc.max(h - o);
        }
        bc
    }

    // ---- placing children ----

    /// `Region.layoutInArea(child, x, y, w, h, baseline, margin, fillWidth, fillHeight, hpos, vpos)`.
    #[allow(clippy::too_many_arguments)]
    pub fn layout_in_area(
        &mut self,
        parent: NodeId,
        child: NodeId,
        area: Bounds,
        baseline: f64,
        margin: Insets,
        fill_width: bool,
        fill_height: bool,
        hpos: HPos,
        vpos: VPos,
    ) {
        let mut top = self.snap_space(parent, margin.top);
        let mut bottom = self.snap_space(parent, margin.bottom);
        let left = self.snap_space(parent, margin.left);
        let right = self.snap_space(parent, margin.right);
        if vpos == VPos::Baseline {
            match self.baseline_offset(child) {
                None => {
                    if self.is_resizable(child) {
                        bottom += self.snap_space(parent, area.h - baseline);
                    } else {
                        let h = self.layout_bounds(child).h;
                        top = self.snap_space(parent, baseline - h);
                    }
                }
                Some(o) => top = self.snap_space(parent, baseline - o),
            }
        }
        if self.is_resizable(child) {
            let (w, h) = self.bounded_with_bias(child, area.w - left - right, area.h - top - bottom, fill_width, fill_height);
            let w = self.snap_size(parent, w);
            let h = self.snap_size(parent, h);
            self.resize(child, w, h);
        }
        self.position(parent, child, area, baseline, top, right, bottom, left, hpos, vpos);
    }

    pub(crate) fn bounded_with_bias(&mut self, child: NodeId, area_w: f64, area_h: f64, fill_w: bool, fill_h: bool) -> (f64, f64) {
        match self.content_bias(child) {
            None => {
                let w = if fill_w { area_w } else { area_w.min(self.pref_width(child, -1.0)) };
                let w = bounded(self.min_width(child, -1.0), w, self.max_width(child, -1.0));
                let h = if fill_h { area_h } else { area_h.min(self.pref_height(child, -1.0)) };
                let h = bounded(self.min_height(child, -1.0), h, self.max_height(child, -1.0));
                (w, h)
            }
            Some(Orientation::Horizontal) => {
                let w = if fill_w { area_w } else { area_w.min(self.pref_width(child, -1.0)) };
                let w = bounded(self.min_width(child, -1.0), w, self.max_width(child, -1.0));
                let h = if fill_h { area_h } else { area_h.min(self.pref_height(child, w)) };
                let h = bounded(self.min_height(child, w), h, self.max_height(child, w));
                (w, h)
            }
            Some(Orientation::Vertical) => {
                let h = if fill_h { area_h } else { area_h.min(self.pref_height(child, -1.0)) };
                let h = bounded(self.min_height(child, -1.0), h, self.max_height(child, -1.0));
                let w = if fill_w { area_w } else { area_w.min(self.pref_width(child, h)) };
                let w = bounded(self.min_width(child, h), w, self.max_width(child, h));
                (w, h)
            }
        }
    }

    #[allow(clippy::too_many_arguments)]
    fn position(&mut self, parent: NodeId, child: NodeId, area: Bounds, baseline: f64, top: f64, right: f64, bottom: f64, left: f64, hpos: HPos, vpos: VPos) {
        let b = self.layout_bounds(child);
        let xoffset = left + x_offset(area.w - left - right, b.w, hpos);
        let yoffset = if vpos == VPos::Baseline {
            match self.baseline_offset(child) {
                None => baseline - b.h,
                Some(o) => baseline - o,
            }
        } else {
            top + y_offset(area.h - top - bottom, b.h, vpos)
        };
        let mut x = area.x + xoffset;
        let mut y = area.y + yoffset;
        if self.snaps(parent) {
            x = snap_space(x, self.sc(parent));
            y = snap_space(y, self.sc(parent));
        }
        self.relocate(child, x, y);
    }

    /// `positionInArea` (no resize).
    pub fn position_in_area(&mut self, parent: NodeId, child: NodeId, area: Bounds, margin: Insets, hpos: HPos, vpos: VPos) {
        let top = self.snap_space(parent, margin.top);
        let bottom = self.snap_space(parent, margin.bottom);
        let left = self.snap_space(parent, margin.left);
        let right = self.snap_space(parent, margin.right);
        self.position(parent, child, area, 0.0, top, right, bottom, left, hpos, vpos);
    }

    // ---- HBox / VBox ----

    fn grow_of(&self, child: NodeId, horizontal: bool) -> Priority {
        let c = &self.n(child).constraints;
        (if horizontal { c.hgrow } else { c.vgrow }).unwrap_or_default()
    }

    /// The main-axis sizes of an HBox/VBox's children (min or pref), including margins.
    #[allow(clippy::too_many_arguments)]
    fn main_sizes(&mut self, id: NodeId, managed: &[NodeId], horizontal: bool, cross: f64, fill: bool, minimum: bool, complement: f64) -> Vec<f64> {
        let insets = self.snapped_insets(id);
        let inside = if cross == -1.0 {
            -1.0
        } else if horizontal {
            cross - insets.vertical()
        } else {
            cross - insets.horizontal()
        };
        managed
            .iter()
            .map(|&c| {
                let m = self.margin(c);
                if horizontal {
                    if minimum {
                        self.child_min_area_width(id, c, m, inside, fill)
                    } else {
                        self.child_pref_area_width(id, c, m, inside, fill)
                    }
                } else {
                    let width = if fill { inside } else { -1.0 };
                    let _ = complement;
                    if minimum {
                        self.child_min_area_height(id, c, -1.0, m, width)
                    } else {
                        self.child_pref_area_height(id, c, -1.0, m, width)
                    }
                }
            })
            .collect()
    }

    /// `growOrShrinkArea{Widths,Heights}`: hands out `extra` in whole pixels, returns what is left.
    fn grow_or_shrink(&mut self, id: NodeId, managed: &[NodeId], sizes: &mut [f64], priority: Priority, extra: f64, horizontal: bool, cross: f64, fill: bool) -> f64 {
        let shrinking = extra < 0.0;
        let mut count = 0usize;
        let mut limits = vec![-1.0f64; managed.len()];
        let mut used = vec![false; managed.len()];
        for (i, &c) in managed.iter().enumerate() {
            let m = self.margin(c);
            if shrinking {
                limits[i] = if horizontal {
                    self.child_min_area_width(id, c, m, cross, fill)
                } else {
                    self.child_min_area_height(id, c, -1.0, m, cross)
                };
                used[i] = true;
                count += 1;
            } else if self.grow_of(c, horizontal) == priority {
                limits[i] = if horizontal { self.child_max_area_width(id, c, m, cross, fill) } else { self.child_max_area_height(id, c, m, cross) };
                used[i] = true;
                count += 1;
            }
        }
        let scale = self.sc(id);
        let snaps = self.snaps(id);
        let pixel = if snaps { 1.0 / scale } else { 0.0 };
        let mut available = extra;
        'outer: while available.abs() >= pixel && count > 0 {
            let share = available / count as f64;
            let mut portion = if snaps { snap_portion(share, scale) } else { share };
            if portion == 0.0 {
                if pixel == 0.0 {
                    break;
                }
                portion = pixel * available.signum();
            }
            for i in 0..managed.len() {
                if !used[i] {
                    continue;
                }
                let limit = limits[i] - sizes[i];
                let change = if limit.abs() <= portion.abs() { limit } else { portion };
                sizes[i] += change;
                available -= change;
                if available.abs() < pixel {
                    break 'outer;
                }
                if change.abs() < portion.abs() {
                    used[i] = false;
                    count -= 1;
                }
            }
            if pixel == 0.0 && portion.abs() < 1e-9 {
                break;
            }
        }
        available
    }

    /// `adjustAreaWidths/Heights`: applies grow priorities to fit `length`; returns the content length.
    fn adjust(&mut self, id: NodeId, managed: &[NodeId], sizes: &mut [f64], length: f64, horizontal: bool, cross: f64, fill: bool) -> f64 {
        let insets = self.snapped_insets(id);
        let spacing = { let v = self.n(id).style.spacing; self.snap_space(id, v) };
        let mut content: f64 = sizes.iter().sum::<f64>() + (managed.len() as f64 - 1.0) * spacing;
        let extra = length - if horizontal { insets.horizontal() } else { insets.vertical() } - content;
        if extra != 0.0 {
            let reference = if !fill || cross == -1.0 {
                -1.0
            } else if horizontal {
                cross - insets.vertical()
            } else {
                cross - insets.horizontal()
            };
            // a VBox passes the content width to the children even without fillWidth
            let reference = if !horizontal && cross != -1.0 { cross - insets.horizontal() } else { reference };
            let mut remaining = self.grow_or_shrink(id, managed, sizes, Priority::Always, extra, horizontal, reference, fill);
            remaining = self.grow_or_shrink(id, managed, sizes, Priority::Sometimes, remaining, horizontal, reference, fill);
            content += extra - remaining;
        }
        content
    }

    fn compute_box(&mut self, id: NodeId, horizontal: bool, fill: bool, minimum: bool, dim: Dim, arg: f64) -> f64 {
        let insets = self.snapped_insets(id);
        let managed = self.managed_children(id);
        let spacing = { let v = self.n(id).style.spacing; self.snap_space(id, v) };
        let along = (dim == Dim::Width) == horizontal;
        let align = self.n(id).style.alignment.unwrap_or(Pos::TopLeft);
        if along {
            // the main axis: sum of the children
            let sizes = self.main_sizes(id, &managed, horizontal, arg, fill, minimum, -1.0);
            let sum: f64 = sizes.iter().sum::<f64>() + (managed.len() as f64 - 1.0).max(-1.0) * spacing;
            let sum = if managed.is_empty() { 0.0 } else { sum };
            return sum + if horizontal { insets.horizontal() } else { insets.vertical() };
        }
        // the cross axis: the largest child, sized for the main length given
        let content = if arg != -1.0 && self.content_bias(id).is_some() {
            let mut sizes = self.main_sizes(id, &managed, horizontal, -1.0, fill, false, -1.0);
            self.adjust(id, &managed, &mut sizes, arg, horizontal, -1.0, fill);
            self.max_cross(id, &managed, horizontal, Some(&sizes), -1.0, minimum, align)
        } else {
            self.max_cross(id, &managed, horizontal, None, -1.0, minimum, align)
        };
        content + if horizontal { insets.vertical() } else { insets.horizontal() }
    }

    #[allow(clippy::too_many_arguments)]
    fn max_cross(&mut self, id: NodeId, managed: &[NodeId], horizontal: bool, mains: Option<&[f64]>, single: f64, minimum: bool, align: Pos) -> f64 {
        if horizontal && align.vpos() == VPos::Baseline {
            let (mut above, mut below) = (0.0f64, 0.0f64);
            for (i, &c) in managed.iter().enumerate() {
                let w = mains.map_or(single, |m| m[i]);
                let m = self.margin(c);
                let h = if minimum { self.min_height(c, w) } else { self.pref_height(c, w) };
                let h = self.snap_size(id, h);
                match self.baseline_offset(c) {
                    None => above = above.max(h + m.top),
                    Some(b) => {
                        above = above.max(b + m.top);
                        below = below.max(h - b + m.bottom);
                    }
                }
            }
            return above + below;
        }
        let mut max = 0.0f64;
        for (i, &c) in managed.iter().enumerate() {
            let m = self.margin(c);
            let main = mains.map_or(single, |s| s[i]);
            let v = if horizontal {
                if minimum {
                    self.child_min_area_height(id, c, -1.0, m, main)
                } else {
                    self.child_pref_area_height(id, c, -1.0, m, main)
                }
            } else if minimum {
                self.child_min_area_width(id, c, m, main, false)
            } else {
                self.child_pref_area_width(id, c, m, main, false)
            };
            max = max.max(v);
        }
        max
    }

    /// `HBox.shouldFillHeight()`: never with a baseline alignment.
    fn fills_height(&self, id: NodeId) -> bool {
        self.n(id).style.alignment.unwrap_or(Pos::TopLeft).vpos() != VPos::Baseline
    }

    fn layout_box(&mut self, id: NodeId, horizontal: bool, fill: bool) {
        let managed = self.managed_children(id);
        let insets = self.snapped_insets(id);
        let align = self.n(id).style.alignment.unwrap_or(Pos::TopLeft);
        let spacing = { let v = self.n(id).style.spacing; self.snap_space(id, v) };
        let (width, height) = (self.n(id).width, self.n(id).height);
        let content_w = width - insets.horizontal();
        let content_h = height - insets.vertical();
        if horizontal {
            let mut sizes = self.main_sizes(id, &managed, true, height, fill, false, -1.0);
            let content = self.adjust(id, &managed, &mut sizes, width, true, height, fill);
            let mut x = insets.left + x_offset(content_w, content, align.hpos());
            let mut baseline = -1.0;
            if align.vpos() == VPos::Baseline {
                let complement = self.baseline_complement(&managed, true);
                let s = sizes.clone();
                baseline = self.area_baseline_offset(&managed, &|i| s[i], content_h, fill, complement);
            }
            for (i, &c) in managed.iter().enumerate() {
                let m = self.margin(c);
                self.layout_in_area(id, c, Bounds::new(x, insets.top, sizes[i], content_h), baseline, m, true, fill, align.hpos(), align.vpos());
                x += sizes[i] + spacing;
            }
        } else {
            let mut sizes = self.main_sizes(id, &managed, false, width, fill, false, -1.0);
            let content = self.adjust(id, &managed, &mut sizes, height, false, width, fill);
            let mut y = insets.top + y_offset(content_h, content, align.vpos());
            for (i, &c) in managed.iter().enumerate() {
                let m = self.margin(c);
                self.layout_in_area(id, c, Bounds::new(insets.left, y, content_w, sizes[i]), -1.0, m, fill, true, align.hpos(), align.vpos());
                y += sizes[i] + spacing;
            }
        }
    }

    // ---- StackPane ----

    fn compute_stack(&mut self, id: NodeId, minimum: bool, dim: Dim, arg: f64) -> f64 {
        let i = self.insets(id);
        let managed = self.managed_children(id);
        let align = self.n(id).style.alignment.unwrap_or(Pos::Center);
        match dim {
            Dim::Width => {
                let inside = if arg == -1.0 { -1.0 } else { arg - i.top - i.bottom };
                let mut max = 0.0f64;
                for &c in &managed {
                    let m = self.margin(c);
                    let v = if minimum {
                        self.child_min_area_width(id, c, m, inside, true)
                    } else {
                        self.child_pref_area_width(id, c, m, inside, true)
                    };
                    max = max.max(v);
                }
                i.left + max + i.right
            }
            Dim::Height => {
                let inside = if arg == -1.0 {
                    -1.0
                } else if minimum {
                    arg
                } else {
                    arg - i.left - i.right
                };
                let v = self.max_cross(id, &managed, true, None, inside, minimum, align);
                i.top + v + i.bottom
            }
        }
    }

    fn layout_stack(&mut self, id: NodeId) {
        let managed = self.managed_children(id);
        let align = self.n(id).style.alignment.unwrap_or(Pos::Center);
        let i = self.insets(id);
        let (width, height) = (self.n(id).width, self.n(id).height);
        let area = Bounds::new(i.left, i.top, width - i.left - i.right, height - i.top - i.bottom);
        let baseline = if align.vpos() == VPos::Baseline { self.area_baseline_offset(&managed, &|_| width, area.h, true, 0.0) } else { 0.0 };
        for c in managed {
            let own = self.n(c).constraints.alignment;
            let m = self.margin(c);
            let hpos = own.map_or(align.hpos(), Pos::hpos);
            let vpos = own.map_or(align.vpos(), Pos::vpos);
            self.layout_in_area(id, c, area, baseline, m, true, true, hpos, vpos);
        }
    }

    // ---- Pane / Region ----

    /// `Pane.layoutChildren()`: managed children get their preferred size and stay where they are.
    pub fn pane_layout_children(&mut self, id: NodeId) {
        for c in self.managed_children(id) {
            self.autosize(c);
        }
    }

    // ---- FlowPane ----

    fn flow_runs(&mut self, id: NodeId, max_length: f64) -> Vec<Run> {
        let Kind::Flow(f) = &self.n(id).kind else { return Vec::new() };
        let horizontal = f.orientation == Orientation::Horizontal;
        let row_valign = f.row_valignment;
        let vgap = { let v = self.n(id).style.vgap; self.snap_space(id, v) };
        let hgap = { let v = self.n(id).style.hgap; self.snap_space(id, v) };
        let mut runs = Vec::new();
        let mut run = Run::default();
        let (mut length, mut offset) = (0.0, 0.0);
        for c in self.managed_children(id) {
            let m = self.margin(c);
            let w = self.child_pref_area_width(id, c, m, -1.0, false);
            let h = self.child_pref_area_height(id, c, -1.0, m, -1.0);
            let node_length = if horizontal { w } else { h };
            if length + node_length > max_length && length > 0.0 {
                self.normalize_run(id, &mut run, offset, horizontal, row_valign, hgap, vgap);
                offset += if horizontal { run.height + vgap } else { run.width + hgap };
                runs.push(std::mem::take(&mut run));
                length = 0.0;
            }
            let mut rect = FlowRect { node: c, x: 0.0, y: 0.0, width: w, height: h };
            if horizontal {
                rect.x = length;
                length += w + hgap;
            } else {
                rect.y = length;
                length += h + vgap;
            }
            run.rects.push(rect);
        }
        self.normalize_run(id, &mut run, offset, horizontal, row_valign, hgap, vgap);
        runs.push(run);
        runs
    }

    #[allow(clippy::too_many_arguments)]
    fn normalize_run(&mut self, id: NodeId, run: &mut Run, offset: f64, horizontal: bool, row_valign: VPos, hgap: f64, vgap: f64) {
        if horizontal {
            run.width = (run.rects.len() as f64 - 1.0) * hgap;
            for r in &mut run.rects {
                run.width += r.width;
                r.y = offset;
            }
            let nodes: Vec<NodeId> = run.rects.iter().map(|r| r.node).collect();
            let align = if row_valign == VPos::Baseline { Pos::BaselineLeft } else { Pos::TopLeft };
            run.height = self.max_cross(id, &nodes, true, None, -1.0, false, align);
            run.baseline = if row_valign == VPos::Baseline {
                let widths: Vec<f64> = run.rects.iter().map(|r| r.width).collect();
                self.area_baseline_offset(&nodes, &|i| widths[i], run.height, true, 0.0)
            } else {
                0.0
            };
        } else {
            run.height = (run.rects.len() as f64 - 1.0) * vgap;
            let mut max = 0.0f64;
            for r in &mut run.rects {
                run.height += r.height;
                r.x = offset;
                max = max.max(r.width);
            }
            run.width = max;
            run.baseline = run.height;
        }
    }

    fn flow_content(&self, id: NodeId, runs: &[Run], horizontal: bool, want_width: bool) -> f64 {
        let hgap = { let v = self.n(id).style.hgap; self.snap_space(id, v) };
        let vgap = { let v = self.n(id).style.vgap; self.snap_space(id, v) };
        if want_width {
            if horizontal {
                runs.iter().map(|r| r.width).fold(0.0, f64::max)
            } else {
                (runs.len() as f64 - 1.0) * hgap + runs.iter().map(|r| r.width).sum::<f64>()
            }
        } else if horizontal {
            (runs.len() as f64 - 1.0) * vgap + runs.iter().map(|r| r.height).sum::<f64>()
        } else {
            runs.iter().map(|r| r.height).fold(0.0, f64::max)
        }
    }

    fn compute_flow(&mut self, id: NodeId, minimum: bool, dim: Dim, arg: f64) -> f64 {
        let Kind::Flow(f) = &self.n(id).kind else { return 0.0 };
        let horizontal = f.orientation == Orientation::Horizontal;
        let wrap = f.pref_wrap_length;
        let i = self.insets(id);
        if minimum && (dim == Dim::Width) == horizontal {
            let mut max = 0.0f64;
            for c in self.managed_children(id) {
                max = max.max(if horizontal { self.pref_width(c, -1.0) } else { self.pref_height(c, -1.0) });
            }
            let max = self.snap_size(id, max);
            return max + if horizontal { i.left + i.right } else { i.top + i.bottom };
        }
        match (horizontal, dim) {
            (true, Dim::Width) => {
                let runs = self.flow_runs(id, wrap);
                let w = self.flow_content(id, &runs, true, true).max(wrap);
                i.left + self.snap_size(id, w) + i.right
            }
            (true, Dim::Height) => {
                let max = if arg != -1.0 { arg - i.left - i.right } else { wrap };
                let runs = self.flow_runs(id, max);
                i.top + self.flow_content(id, &runs, true, false) + i.bottom
            }
            (false, Dim::Width) => {
                let max = if arg != -1.0 { arg - i.top - i.bottom } else { wrap };
                let runs = self.flow_runs(id, max);
                i.left + self.flow_content(id, &runs, false, true) + i.right
            }
            (false, Dim::Height) => {
                let runs = self.flow_runs(id, wrap);
                let h = self.flow_content(id, &runs, false, false).max(wrap);
                i.top + self.snap_size(id, h) + i.bottom
            }
        }
    }

    fn layout_flow(&mut self, id: NodeId) {
        let Kind::Flow(f) = &self.n(id).kind else { return };
        let horizontal = f.orientation == Orientation::Horizontal;
        let column_halign = f.column_halignment;
        let row_valign = f.row_valignment;
        let i = self.insets(id);
        let align = self.n(id).style.alignment.unwrap_or(Pos::TopLeft);
        let inside_w = self.n(id).width - i.left - i.right;
        let inside_h = self.n(id).height - i.top - i.bottom;
        let runs = self.flow_runs(id, if horizontal { inside_w } else { inside_h });
        let content_w = self.flow_content(id, &runs, horizontal, true);
        let content_h = self.flow_content(id, &runs, horizontal, false);
        for run in &runs {
            let xoff = i.left + x_offset(inside_w, if horizontal { run.width } else { content_w }, align.hpos());
            let yoff = i.top + y_offset(inside_h, if horizontal { content_h } else { run.height }, align.vpos());
            for r in &run.rects {
                let area = Bounds::new(xoff + r.x, yoff + r.y, if horizontal { r.width } else { run.width }, if horizontal { run.height } else { r.height });
                let m = self.margin(r.node);
                self.layout_in_area(id, r.node, area, run.baseline, m, true, true, column_halign, row_valign);
            }
        }
    }

    // ---- BorderPane ----

    fn border_slots(&self, id: NodeId) -> BorderData {
        match &self.n(id).kind {
            Kind::BorderPane(b) => {
                let keep = |n: Option<NodeId>| n.filter(|c| self.get(*c).is_some_and(|c| c.managed));
                BorderData { top: keep(b.top), left: keep(b.left), center: keep(b.center), right: keep(b.right), bottom: keep(b.bottom) }
            }
            _ => BorderData::default(),
        }
    }

    fn area_width(&mut self, parent: NodeId, child: Option<NodeId>, height: f64, minimum: bool) -> f64 {
        let Some(c) = child else { return 0.0 };
        let m = self.margin(c);
        if minimum {
            self.child_min_area_width(parent, c, m, height, false)
        } else {
            self.child_pref_area_width(parent, c, m, height, false)
        }
    }

    fn area_height(&mut self, parent: NodeId, child: Option<NodeId>, width: f64, minimum: bool) -> f64 {
        let Some(c) = child else { return 0.0 };
        let m = self.margin(c);
        if minimum {
            self.child_min_area_height(parent, c, -1.0, m, width)
        } else {
            self.child_pref_area_height(parent, c, -1.0, m, width)
        }
    }

    fn compute_border(&mut self, id: NodeId, minimum: bool, dim: Dim, arg: f64) -> f64 {
        let s = self.border_slots(id);
        let i = self.insets(id);
        match dim {
            Dim::Width => {
                let top = self.area_width(id, s.top, -1.0, minimum);
                let bottom = self.area_width(id, s.bottom, -1.0, minimum);
                let mut side_height = -1.0;
                let vertical = [s.left, s.right, s.center].into_iter().flatten().any(|c| self.content_bias(c) == Some(Orientation::Vertical));
                if arg != -1.0 && vertical {
                    let th = self.area_height(id, s.top, -1.0, false);
                    let bh = self.area_height(id, s.bottom, -1.0, false);
                    side_height = (arg - th - bh).max(0.0);
                }
                let left = self.area_width(id, s.left, side_height, false);
                let right = self.area_width(id, s.right, side_height, false);
                let center = self.area_width(id, s.center, side_height, minimum);
                i.left + (left + center + right).max(top.max(bottom)) + i.right
            }
            Dim::Height => {
                let top = self.area_height(id, s.top, arg, false);
                let bottom = self.area_height(id, s.bottom, arg, false);
                let left = self.area_height(id, s.left, -1.0, minimum);
                let right = self.area_height(id, s.right, -1.0, minimum);
                let biased = s.center.is_some_and(|c| self.content_bias(c) == Some(Orientation::Horizontal));
                let center = if arg != -1.0 && biased {
                    let lw = self.area_width(id, s.left, -1.0, false);
                    let rw = self.area_width(id, s.right, -1.0, false);
                    self.area_height(id, s.center, (arg - lw - rw).max(0.0), minimum)
                } else {
                    self.area_height(id, s.center, -1.0, minimum)
                };
                i.top + top + center.max(right.max(left)) + bottom + i.bottom
            }
        }
    }

    fn layout_border(&mut self, id: NodeId) {
        let s = self.border_slots(id);
        let i = self.insets(id);
        let mut width = self.n(id).width;
        let mut height = self.n(id).height;
        match self.content_bias(id) {
            None => {
                width = width.max(self.min_width(id, -1.0));
                height = height.max(self.min_height(id, -1.0));
            }
            Some(Orientation::Horizontal) => {
                width = width.max(self.min_width(id, -1.0));
                height = height.max(self.min_height(id, width));
            }
            Some(Orientation::Vertical) => {
                height = height.max(self.min_height(id, -1.0));
                width = width.max(self.min_width(id, height));
            }
        }
        let (ix, iy) = (i.left, i.top);
        let iw = width - ix - i.right;
        let ih = height - iy - i.bottom;
        let align_of = |ui: &Ui, c: NodeId, h: HPos, v: VPos| {
            let a = ui.n(c).constraints.alignment;
            (a.map_or(h, Pos::hpos), a.map_or(v, Pos::vpos))
        };
        let (mut top_h, mut bottom_h, mut left_w, mut right_w) = (0.0, 0.0, 0.0, 0.0);
        for (child, is_top) in [(s.top, true), (s.bottom, false)] {
            let Some(c) = child else { continue };
            let m = self.margin(c);
            let w = iw - self.snap_space(id, m.left) - self.snap_space(id, m.right);
            let avail = ih - if is_top { 0.0 } else { top_h } - self.snap_space(id, m.top) - self.snap_space(id, m.bottom);
            let h = self.pref_height(c, w);
            let h = self.snap_size(id, h).min(avail);
            let (rw, rh) = self.bounded_with_bias(c, w, h, true, true);
            let rh = self.snap_size(id, rh);
            let rw = self.snap_size(id, rw);
            self.resize(c, rw, rh);
            let total = self.snap_space(id, m.bottom) + rh + self.snap_space(id, m.top);
            let (hp, vp) = align_of(self, c, HPos::Left, if is_top { VPos::Top } else { VPos::Bottom });
            let y = if is_top { iy } else { iy + ih - total };
            self.position_in_area(id, c, Bounds::new(ix, y, iw, total), m, hp, vp);
            if is_top {
                top_h = total;
            } else {
                bottom_h = total;
            }
        }
        for (child, is_left) in [(s.left, true), (s.right, false)] {
            let Some(c) = child else { continue };
            let m = self.margin(c);
            let avail_w = iw - if is_left { 0.0 } else { left_w } - self.snap_space(id, m.left) - self.snap_space(id, m.right);
            let avail_h = ih - top_h - bottom_h - self.snap_space(id, m.top) - self.snap_space(id, m.bottom);
            let w = self.pref_width(c, avail_h);
            let w = self.snap_size(id, w).min(avail_w);
            let (rw, rh) = self.bounded_with_bias(c, w, avail_h, true, true);
            let rw = self.snap_size(id, rw);
            let rh = self.snap_size(id, rh);
            self.resize(c, rw, rh);
            let total = self.snap_space(id, m.left) + rw + self.snap_space(id, m.right);
            let (hp, vp) = align_of(self, c, if is_left { HPos::Left } else { HPos::Right }, VPos::Top);
            let x = if is_left { ix } else { ix + iw - total };
            self.position_in_area(id, c, Bounds::new(x, iy + top_h, total, ih - top_h - bottom_h), m, hp, vp);
            if is_left {
                left_w = total;
            } else {
                right_w = total;
            }
        }
        if let Some(c) = s.center {
            let m = self.margin(c);
            let (hp, vp) = align_of(self, c, HPos::Center, VPos::Center);
            let area = Bounds::new(ix + left_w, iy + top_h, iw - left_w - right_w, ih - top_h - bottom_h);
            self.layout_in_area(id, c, area, 0.0, m, true, true, hp, vp);
        }
    }

    // ---- GridPane ----

    fn grid_info(&self, id: NodeId, columns: bool) -> GridAxis {
        let Kind::Grid(data) = &self.n(id).kind else { return GridAxis::default() };
        let children = self.managed_children(id);
        let mut count = if columns { data.columns.len() } else { data.rows.len() };
        for &c in &children {
            let k = &self.n(c).constraints;
            let (at, span) = if columns { (k.column.unwrap_or(0), k.column_span.unwrap_or(1)) } else { (k.row.unwrap_or(0), k.row_span.unwrap_or(1)) };
            count = count.max(at + span);
        }
        let mut axis = GridAxis { gap: self.snap_space(id, if columns { self.n(id).style.hgap } else { self.n(id).style.vgap }), ..GridAxis::default() };
        for i in 0..count {
            let (min, pref, max, percent, grow) = if columns {
                data.columns.get(i).map_or((USE_COMPUTED_SIZE, USE_COMPUTED_SIZE, USE_COMPUTED_SIZE, -1.0, None), |c| (c.min_width, c.pref_width, c.max_width, c.percent_width, c.hgrow))
            } else {
                data.rows.get(i).map_or((USE_COMPUTED_SIZE, USE_COMPUTED_SIZE, USE_COMPUTED_SIZE, -1.0, None), |r| (r.min_height, r.pref_height, r.max_height, r.percent_height, r.vgrow))
            };
            axis.min.push(min);
            axis.pref.push(pref);
            axis.max.push(max);
            axis.percent.push(percent);
            axis.grow.push(grow.unwrap_or_default());
            axis.fixed_grow.push(grow.is_some());
        }
        for &c in &children {
            let k = &self.n(c).constraints;
            let (at, span, grow) = if columns {
                (k.column.unwrap_or(0), k.column_span.unwrap_or(1), k.hgrow)
            } else {
                (k.row.unwrap_or(0), k.row_span.unwrap_or(1), k.vgrow)
            };
            if span == 1 && !axis.fixed_grow[at] {
                if let Some(g) = grow {
                    axis.grow[at] = axis.grow[at].max_priority(g);
                }
            }
        }
        axis
    }

    /// `computePrefWidths` / `computeMinWidths` and the row versions: single-track sizes plus the spanning ones.
    /// `other` holds the other axis' sizes when this one depends on them.
    fn grid_sizes(&mut self, id: NodeId, columns: bool, minimum: bool, other: Option<&[f64]>) -> Composite {
        let axis = self.grid_info(id, columns);
        let n = axis.min.len();
        let mut out = Composite { single: vec![0.0; n], preset: vec![false; n], multi: Vec::new(), gap: axis.gap };
        for i in 0..n {
            let (min, pref, max) = (axis.min[i], axis.pref[i], axis.max[i]);
            if minimum {
                if min == USE_PREF_SIZE {
                    let p = self.grid_sizes(id, columns, false, None).single[i];
                    out.preset_size(i, p);
                } else if min != USE_COMPUTED_SIZE {
                    out.preset_size(i, self.snap_size(id, min));
                }
            } else if pref != USE_COMPUTED_SIZE {
                let mut v = self.snap_size(id, pref);
                if min >= 0.0 || max >= 0.0 {
                    let lo = if min < 0.0 { 0.0 } else { self.snap_size(id, min) };
                    let hi = if max < 0.0 { f64::INFINITY } else { self.snap_size(id, max) };
                    v = bounded(lo, v, hi);
                }
                out.preset_size(i, v);
            } else if min > 0.0 {
                out.single[i] = self.snap_size(id, min);
            }
        }
        for c in self.managed_children(id) {
            let k = self.n(c).constraints.clone();
            let (at, span) = if columns { (k.column.unwrap_or(0), k.column_span.unwrap_or(1)) } else { (k.row.unwrap_or(0), k.row_span.unwrap_or(1)) };
            let (o_at, o_span) = if columns { (k.row.unwrap_or(0), k.row_span.unwrap_or(1)) } else { (k.column.unwrap_or(0), k.column_span.unwrap_or(1)) };
            if span == 1 && out.preset[at] {
                continue;
            }
            let cross = other.map_or(-1.0, |o| {
                let gap = self.snap_space(id, if columns { self.n(id).style.vgap } else { self.n(id).style.hgap });
                o.iter().skip(o_at).take(o_span).sum::<f64>() + gap * (o_span as f64 - 1.0)
            });
            let m = self.margin(c);
            let size = match (columns, minimum) {
                (true, false) => self.child_pref_area_width(id, c, m, cross, false),
                (true, true) => self.child_min_area_width(id, c, m, cross, false),
                (false, false) => self.child_pref_area_height(id, c, -1.0, m, cross),
                (false, true) => self.child_min_area_height(id, c, -1.0, m, cross),
            };
            if span == 1 {
                let size = if minimum {
                    size
                } else {
                    let lo = if axis.min[at] < 0.0 { 0.0 } else { axis.min[at] };
                    let hi = if axis.max[at] < 0.0 { MAX } else { axis.max[at] };
                    bounded(lo, size, hi)
                };
                out.single[at] = out.single[at].max(size);
            } else {
                match out.multi.iter_mut().find(|e| e.0 == (at, at + span)) {
                    Some(e) => e.1 = e.1.max(size),
                    None => out.multi.push(((at, at + span), size)),
                }
            }
        }
        out.multi.sort_by_key(|e| e.0);
        out
    }

    fn grid_total_with_multi(&self, id: NodeId, columns: bool, c: &Composite) -> f64 {
        let axis = self.grid_info(id, columns);
        let n = c.single.len();
        let mut total = c.total(0, n);
        for ((a, b), v) in &c.multi {
            if !(*a..*b).all(|i| c.preset[i]) {
                let sub = c.total(*a, *b);
                if *v > sub {
                    total += v - sub;
                }
            }
        }
        let percent: f64 = axis.percent.iter().filter(|p| **p >= 0.0).sum();
        if percent > 0.0 {
            let mut other = 0.0;
            for i in 0..n {
                if axis.percent[i] < 0.0 {
                    total -= c.single[i];
                }
            }
            for i in 0..n {
                if axis.percent[i] > 0.0 {
                    total = total.max(c.single[i] * (100.0 / axis.percent[i]));
                } else if axis.percent[i] < 0.0 {
                    other += c.single[i];
                }
            }
            if percent < 100.0 {
                total = total.max(other * 100.0 / (100.0 - percent));
            }
        }
        total
    }

    /// `adjustColumnWidths` / `adjustRowHeights`: fits the preferred sizes into `length`. Returns the used length.
    fn grid_adjust(&mut self, id: NodeId, columns: bool, c: &mut Composite, length: f64) -> f64 {
        let axis = self.grid_info(id, columns);
        let i = self.insets(id);
        let (a, b) = if columns { (self.snap_space(id, i.left), self.snap_space(id, i.right)) } else { (self.snap_space(id, i.top), self.snap_space(id, i.bottom)) };
        let n = c.single.len();
        let gaps = c.gap * (n as f64 - 1.0);
        let content = length - a - b;
        let percent_total: f64 = axis.percent.iter().filter(|p| **p >= 0.0).sum();
        if percent_total > 0.0 {
            let mut remainder = 0.0;
            for k in 0..n {
                if axis.percent[k] >= 0.0 {
                    let size = (content - gaps) * (axis.percent[k] / 100.0);
                    let mut floor = size.floor();
                    remainder += size - floor;
                    if remainder >= 0.5 {
                        floor += 1.0;
                        remainder -= 1.0;
                    }
                    c.single[k] = floor;
                }
            }
        }
        let mut total = c.total(0, n);
        if percent_total < 100.0 {
            let available = length - a - b - total;
            if available != 0.0 {
                let mut rest = self.grid_grow_to_spans(&axis, c, available);
                rest = self.grid_grow_or_shrink(id, columns, &axis, c, Priority::Always, rest);
                rest = self.grid_grow_or_shrink(id, columns, &axis, c, Priority::Sometimes, rest);
                total += available - rest;
            }
        }
        total
    }

    fn grid_grow_to_spans(&self, axis: &GridAxis, c: &mut Composite, extra: f64) -> f64 {
        if extra <= 0.0 {
            return extra;
        }
        let (mut always, mut sometimes, mut last) = (Vec::new(), Vec::new(), Vec::new());
        for ((a, b), _) in &c.multi {
            for i in *a..*b {
                if axis.percent[i] < 0.0 {
                    match axis.grow[i] {
                        Priority::Always if !always.contains(&i) => always.push(i),
                        Priority::Sometimes if !sometimes.contains(&i) => sometimes.push(i),
                        _ => {}
                    }
                }
            }
            if axis.percent[b - 1] < 0.0 && !last.contains(&(b - 1)) {
                last.push(b - 1);
            }
        }
        let mut remaining = extra;
        for (pass, set) in [always, sometimes, last].into_iter().enumerate() {
            let mut set = set;
            set.sort_unstable();
            while !set.is_empty() && remaining > set.len() as f64 {
                let share = (remaining / set.len() as f64).floor();
                let mut done = Vec::new();
                for &i in &set {
                    let mut portion = share;
                    for ((a, b), want) in &c.multi {
                        let current = c.total(*a, *b);
                        if pass < 2 {
                            if (*a..*b).contains(&i) {
                                let n = (*a..*b).filter(|j| set.contains(j)).count().max(1);
                                portion = ((want - current).max(0.0) / n as f64).floor().min(portion);
                            }
                        } else if b - 1 == i {
                            portion = (want - current).max(0.0).min(portion);
                        }
                    }
                    let current = c.single[i];
                    let max = axis.max[i];
                    let bound = if max >= 0.0 {
                        bounded(0.0, current + portion, max)
                    } else if max == USE_PREF_SIZE && axis.pref[i] > 0.0 {
                        bounded(0.0, current + portion, axis.pref[i])
                    } else {
                        current + portion
                    };
                    let used = bound - current;
                    remaining -= used;
                    if used != portion || used == 0.0 {
                        done.push(i);
                    }
                    c.single[i] = bound;
                }
                set.retain(|i| !done.contains(i));
            }
        }
        remaining
    }

    fn grid_grow_or_shrink(&mut self, id: NodeId, columns: bool, axis: &GridAxis, c: &mut Composite, priority: Priority, extra: f64) -> f64 {
        if extra == 0.0 {
            return 0.0;
        }
        let shrinking = extra < 0.0;
        let mut adjusting: Vec<usize> = (0..c.single.len()).filter(|&i| axis.percent[i] < 0.0 && (shrinking || axis.grow[i] == priority)).collect();
        if adjusting.is_empty() {
            return extra;
        }
        let limits: Vec<f64> = if shrinking {
            self.grid_sizes(id, columns, true, None).single
        } else {
            (0..c.single.len())
                .map(|i| {
                    let max = axis.max[i];
                    if max == USE_PREF_SIZE {
                        c.single[i]
                    } else if max != USE_COMPUTED_SIZE {
                        max
                    } else {
                        MAX
                    }
                })
                .collect()
        };
        let mut available = extra;
        let mut remainder = false;
        let mut portion = 0.0;
        let positive = available >= 0.0;
        while available != 0.0 && positive == (available >= 0.0) && !adjusting.is_empty() {
            if !remainder {
                let share = available / adjusting.len() as f64;
                portion = if available > 0.0 { share.floor() } else { share.ceil() };
            }
            if portion != 0.0 {
                let mut done = Vec::new();
                for &i in &adjusting {
                    let mut limit = self.snap_space(id, limits[i]) - c.single[i];
                    if (shrinking && limit > 0.0) || (!shrinking && limit < 0.0) {
                        limit = 0.0;
                    }
                    let change = if limit.abs() <= portion.abs() { limit } else { portion };
                    c.single[i] += change;
                    available -= change;
                    if change.abs() < portion.abs() {
                        done.push(i);
                    }
                    if available == 0.0 {
                        break;
                    }
                }
                adjusting.retain(|i| !done.contains(i));
            } else {
                if (available as i64) % (adjusting.len() as i64) == 0 {
                    break;
                }
                portion = if shrinking { -1.0 } else { 1.0 };
                remainder = true;
            }
        }
        available
    }

    fn compute_grid(&mut self, id: NodeId, minimum: bool, dim: Dim, arg: f64) -> f64 {
        let i = self.snapped_insets(id);
        let columns = dim == Dim::Width;
        // the size on the other axis, fitted to what is available there
        let other = if arg != -1.0 && self.content_bias(id) == Some(if columns { Orientation::Vertical } else { Orientation::Horizontal }) {
            let mut c = self.grid_sizes(id, !columns, false, None);
            self.grid_adjust(id, !columns, &mut c, arg);
            Some(c.single)
        } else {
            None
        };
        let c = self.grid_sizes(id, columns, minimum, other.as_deref());
        self.grid_total_with_multi(id, columns, &c) + if columns { i.left + i.right } else { i.top + i.bottom }
    }

    fn layout_grid(&mut self, id: NodeId) {
        let Kind::Grid(g) = &self.n(id).kind else { return };
        let data = (**g).clone();
        let i = self.snapped_insets(id);
        let (width, height) = (self.n(id).width, self.n(id).height);
        let align = self.n(id).style.alignment.unwrap_or(Pos::TopLeft);
        let bias = self.content_bias(id);
        let (columns, rows, total_w, total_h) = if bias == Some(Orientation::Vertical) {
            let mut rows = self.grid_sizes(id, false, false, None);
            let th = self.grid_adjust(id, false, &mut rows, height);
            let mut cols = self.grid_sizes(id, true, false, Some(&rows.single));
            let tw = self.grid_adjust(id, true, &mut cols, width);
            (cols, rows, tw, th)
        } else {
            let mut cols = self.grid_sizes(id, true, false, None);
            let tw = self.grid_adjust(id, true, &mut cols, width);
            let other = (bias == Some(Orientation::Horizontal)).then(|| cols.single.clone());
            let mut rows = self.grid_sizes(id, false, false, other.as_deref());
            let th = self.grid_adjust(id, false, &mut rows, height);
            (cols, rows, tw, th)
        };
        let (widths, heights) = (columns.single.clone(), rows.single.clone());
        let (hgap, vgap) = (columns.gap, rows.gap);
        let x0 = i.left + x_offset(width - i.left - i.right, total_w, align.hpos());
        let y0 = i.top + y_offset(height - i.top - i.bottom, total_h, align.vpos());
        for c in self.managed_children(id) {
            let k = self.n(c).constraints.clone();
            let col = k.column.unwrap_or(0);
            let row = k.row.unwrap_or(0);
            let cs = k.column_span.unwrap_or(1);
            let rs = k.row_span.unwrap_or(1);
            let x = x0 + widths.iter().take(col).sum::<f64>() + hgap * col as f64;
            let y = y0 + heights.iter().take(row).sum::<f64>() + vgap * row as f64;
            let w = widths.iter().skip(col).take(cs).sum::<f64>() + hgap * (cs as f64 - 1.0);
            let h = heights.iter().skip(row).take(rs).sum::<f64>() + vgap * (rs as f64 - 1.0);
            let column = data.columns.get(col);
            let line = data.rows.get(row);
            let halign = k.halignment.or(column.and_then(|c| c.halignment)).unwrap_or(HPos::Left);
            let valign = k.valignment.or(line.and_then(|r| r.valignment)).unwrap_or(VPos::Center);
            let fill_w = k.fill_width.unwrap_or(column.map_or(true, |c| c.fill_width));
            let fill_h = k.fill_height.unwrap_or(line.map_or(true, |r| r.fill_height));
            let m = self.margin(c);
            self.layout_in_area(id, c, Bounds::new(x, y, w, h), -1.0, m, fill_w, fill_h, halign, valign);
        }
    }

    // ---- the pass ----

    /// Restyles and lays out every window. Call before painting or reading geometry.
    pub fn layout(&mut self) {
        for _ in 0..4 {
            self.style_requested = false;
            self.layout_requested = false;
            for w in 0..self.windows.len() {
                if !self.windows[w].alive {
                    continue;
                }
                self.layout_window(WindowId(w));
            }
            self.fire_resized();
            if !self.style_requested && !self.layout_requested && self.resized.is_empty() {
                break;
            }
        }
        self.fire_layout_pulse();
    }

    fn layout_window(&mut self, id: WindowId) {
        let root = self.windows[id.0].root;
        let (w, h) = (self.windows[id.0].width, self.windows[id.0].height);
        self.restyle_tree(root, false);
        self.resize(root, w, h);
        self.layout_tree(root);
        let overlays = self.windows[id.0].overlays.clone();
        for o in overlays {
            self.restyle_tree(o, false);
            self.place_overlay(id, o);
            self.layout_tree(o);
        }
    }

    /// `Parent.layout()`
    pub fn layout_tree(&mut self, id: NodeId) {
        let Some(n) = self.get_mut(id) else { return };
        let own = n.layout_dirty;
        let below = n.child_layout_dirty;
        if !own && !below {
            return;
        }
        n.layout_dirty = false;
        n.child_layout_dirty = false;
        if own {
            self.layout_children(id);
        }
        let mut children = self.n(id).children.clone();
        children.extend(self.n(id).clip);
        for c in children {
            if self.get(c).is_some_and(|c| c.visible) {
                self.layout_tree(c);
            }
        }
    }

    /// `layout()` on one node from outside a pass (`applyCss(); layout()`).
    pub fn apply_css_and_layout(&mut self, id: NodeId) {
        self.apply_css(id);
        self.layout_tree(id);
    }

    fn layout_children(&mut self, id: NodeId) {
        let kind = self.n(id).kind.clone_light();
        match kind {
            LightKind::Custom(c) => c.layout_children(self, id),
            LightKind::Region | LightKind::Pane => self.pane_layout_children(id),
            LightKind::HBox(fill) => {
                let fill = fill && self.fills_height(id);
                self.layout_box(id, true, fill)
            }
            LightKind::VBox(fill) => self.layout_box(id, false, fill),
            LightKind::Stack => self.layout_stack(id),
            LightKind::Flow => self.layout_flow(id),
            LightKind::Grid => self.layout_grid(id),
            LightKind::Border => self.layout_border(id),
            LightKind::TextFlow => self.layout_text_flow(id),
            LightKind::Control => self.layout_control(id),
            LightKind::Other => {
                // Group: children keep their places, resizable ones get their preferred size
                if matches!(self.n(id).kind, Kind::Group) {
                    for c in self.managed_children(id) {
                        self.autosize(c);
                    }
                }
            }
        }
    }

    fn fire_resized(&mut self) {
        let list = std::mem::take(&mut self.resized);
        let mut seen = std::collections::HashSet::new();
        for id in list {
            if !seen.insert(id) {
                continue;
            }
            self.notify(id, Prop::Width);
            self.notify(id, Prop::Height);
            self.notify(id, Prop::LayoutBounds);
        }
    }

    fn fire_layout_pulse(&mut self) {
        let roots: Vec<NodeId> = self.windows.iter().filter(|w| w.alive).map(|w| w.root).collect();
        for r in roots {
            self.notify(r, Prop::LayoutPulse);
        }
    }
}

fn x_offset(width: f64, content: f64, hpos: HPos) -> f64 {
    match hpos {
        HPos::Left => 0.0,
        HPos::Center => (width - content) / 2.0,
        HPos::Right => width - content,
    }
}

fn y_offset(height: f64, content: f64, vpos: VPos) -> f64 {
    match vpos {
        VPos::Top => 0.0,
        VPos::Center => (height - content) / 2.0,
        VPos::Baseline => 0.0,
        VPos::Bottom => height - content,
    }
}

#[derive(Default)]
struct Run {
    rects: Vec<FlowRect>,
    width: f64,
    height: f64,
    baseline: f64,
}

struct FlowRect {
    node: NodeId,
    x: f64,
    y: f64,
    width: f64,
    height: f64,
}

/// The constraints of one axis of a grid.
#[derive(Default)]
struct GridAxis {
    gap: f64,
    min: Vec<f64>,
    pref: Vec<f64>,
    max: Vec<f64>,
    percent: Vec<f64>,
    grow: Vec<Priority>,
    fixed_grow: Vec<bool>,
}

/// GridPane's `CompositeSize`.
struct Composite {
    single: Vec<f64>,
    preset: Vec<bool>,
    multi: Vec<((usize, usize), f64)>,
    gap: f64,
}

impl Composite {
    fn preset_size(&mut self, i: usize, v: f64) {
        self.single[i] = v;
        self.preset[i] = true;
    }
    fn total(&self, from: usize, to: usize) -> f64 {
        self.gap * (to as f64 - from as f64 - 1.0) + self.single[from..to].iter().sum::<f64>()
    }
}

trait MaxPriority {
    fn max_priority(self, o: Priority) -> Priority;
}

impl MaxPriority for Priority {
    fn max_priority(self, o: Priority) -> Priority {
        match (self, o) {
            (Priority::Always, _) | (_, Priority::Always) => Priority::Always,
            (Priority::Sometimes, _) | (_, Priority::Sometimes) => Priority::Sometimes,
            _ => Priority::Never,
        }
    }
}

enum LightKind {
    Region,
    Pane,
    HBox(bool),
    VBox(bool),
    Stack,
    Flow,
    Grid,
    Border,
    TextFlow,
    Control,
    Custom(std::rc::Rc<dyn Custom>),
    Other,
}

impl Kind {
    fn clone_light(&self) -> LightKind {
        match self {
            Kind::Region => LightKind::Region,
            Kind::Pane => LightKind::Pane,
            Kind::HBox { fill_height } => LightKind::HBox(*fill_height),
            Kind::VBox { fill_width } => LightKind::VBox(*fill_width),
            Kind::StackPane => LightKind::Stack,
            Kind::Flow(_) => LightKind::Flow,
            Kind::Grid(_) => LightKind::Grid,
            Kind::BorderPane(_) => LightKind::Border,
            Kind::TextFlow => LightKind::TextFlow,
            Kind::Labeled(_)
            | Kind::Scroll(_)
            | Kind::ScrollBar(_)
            | Kind::Slider(_)
            | Kind::Progress(_)
            | Kind::TextInput(_)
            | Kind::Combo(_)
            | Kind::Tabs(_)
            | Kind::Titled(_)
            | Kind::Menu(_)
            | Kind::List(_) => LightKind::Control,
            Kind::Custom(c) => LightKind::Custom(c.clone()),
            Kind::Group | Kind::Text(_) | Kind::Image(_) | Kind::Shape(_) | Kind::Canvas(_) | Kind::Frost(_) => LightKind::Other,
        }
    }
}
