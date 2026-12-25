//! ScrollPane, ScrollBar, Slider, ProgressBar / ProgressIndicator: the skins' structure (internal nodes with the
//! style classes Modena and launcher.css address) and their layout.

use crate::event::{Event, EventType, KeyCode, MouseButton};
use crate::geom::*;
use crate::layout::Dim;
use crate::node::*;
use crate::ui::Ui;

const DEFAULT_PREF_SIZE: f64 = 100.0;
const DEFAULT_MIN_SIZE: f64 = 36.0;
const DEFAULT_SB_BREADTH: f64 = 12.0;
const DEFAULT_LENGTH: f64 = 100.0;

struct FixedContent;

impl Custom for FixedContent {
    fn layout_children(&self, _ui: &mut Ui, _id: NodeId) {}
}

/// A wheel step glides to its place, easing out: every frame the content covers the same share of the way left (time
/// constant 32 ms: 90 % after ~74 ms, there after ~120 ms; the in-game lists take ~128 ms for 90 %). A new notch only moves the target further, so a fast spin keeps flowing instead of jumping in 40 px steps - at
/// any frame rate.
const GLIDE_TAU_MS: f64 = 32.0;

/// A wheel notch (40 units) moves the content 80 px, whatever its length - JavaFX scaled it by the content's size, which
/// made long pages crawl (22 px a notch). A touchpad's pixel deltas are used as they come.
pub(crate) const NOTCH_SCALE: f64 = 2.0;

/// A ScrollPane's (h, v values) or a ListView's (0, pixels) way to the wheel's target; kept in the node's data.
#[derive(Default)]
struct Glide {
    to: (f64, f64),
    /// the last step (`None` while no glide runs)
    last: Option<std::time::Instant>,
    running: bool,
    timer: Option<crate::anim::TimerId>,
}

struct GlideCell(std::cell::RefCell<Glide>);

/// Wheel steps are eased in a window; windowless runs (gates, snapshots) scroll at once, as Java.
fn glide_wanted() -> bool {
    static ON: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *ON.get_or_init(|| std::env::var_os("VELO_UI_HEADLESS").is_none() && std::env::var_os("VELO_NO_SMOOTH_SCROLL").is_none())
}


impl Ui {
    fn internal_stack(&mut self, classes: &[&str]) -> NodeId {
        let n = self.stack(&[]);
        self.set_classes(n, classes);
        self.n_mut(n).internal = true;
        n
    }

    // ---- ScrollBar ----

    /// `new ScrollBar()`
    pub fn scroll_bar(&mut self, orientation: Orientation) -> NodeId {
        let track_bg = self.internal_stack(&["track-background"]);
        let dec = self.internal_stack(&[if orientation == Orientation::Vertical { "decrement-button" } else { "decrement-button" }]);
        let dec_arrow = self.internal_stack(&["decrement-arrow"]);
        self.add(dec, dec_arrow);
        let inc = self.internal_stack(&["increment-button"]);
        let inc_arrow = self.internal_stack(&["increment-arrow"]);
        self.add(inc, inc_arrow);
        let track = self.internal_stack(&["track"]);
        let thumb = self.internal_stack(&["thumb"]);
        let data = ScrollBarData {
            orientation,
            min: 0.0,
            max: 100.0,
            value: 0.0,
            visible_amount: 15.0,
            unit_increment: 1.0,
            block_increment: 10.0,
            track_bg,
            dec,
            inc,
            track,
            thumb,
            track_length: 0.0,
            thumb_length: 0.0,
            drag: None,
        };
        let id = self.alloc(Kind::ScrollBar(Box::new(data)), "ScrollBar");
        self.n_mut(id).classes = vec!["scroll-bar".into()];
        for c in [track_bg, dec, inc, track, thumb] {
            self.add(id, c);
        }
        self.set_pseudo_bit(id, pseudo::VERTICAL, orientation == Orientation::Vertical);
        self.set_pseudo_bit(id, pseudo::HORIZONTAL, orientation == Orientation::Horizontal);
        id
    }

    fn sb(&self, id: NodeId) -> Option<&ScrollBarData> {
        match &self.get(id)?.kind {
            Kind::ScrollBar(s) => Some(s),
            _ => None,
        }
    }

    fn sb_mut(&mut self, id: NodeId) -> Option<&mut ScrollBarData> {
        match &mut self.get_mut(id)?.kind {
            Kind::ScrollBar(s) => Some(s),
            _ => None,
        }
    }

    pub fn scroll_bar_value(&self, id: NodeId) -> f64 {
        self.sb(id).map_or(0.0, |s| s.value)
    }

    /// `ScrollBar.setValue` (clamped by the owner, not here, like JavaFX).
    pub fn set_scroll_bar_value(&mut self, id: NodeId, v: f64) {
        let Some(s) = self.sb_mut(id) else { return };
        if s.value == v {
            return;
        }
        s.value = v;
        self.position_thumb(id);
        self.notify(id, Prop::Value);
        self.request_paint(id);
    }

    pub fn set_scroll_bar_range(&mut self, id: NodeId, min: f64, max: f64, visible: f64) {
        let Some(s) = self.sb_mut(id) else { return };
        if (s.min, s.max, s.visible_amount) == (min, max, visible) {
            return;
        }
        s.min = min;
        s.max = max;
        s.visible_amount = visible;
        self.dirty_own_layout(id);
    }

    /// The node has to place its own children again, but nothing around it moves (used from inside a layout pass,
    /// where asking the parents again would never end).
    pub(crate) fn dirty_own_layout(&mut self, id: NodeId) {
        let mut at = self.parent(id);
        if let Some(n) = self.get_mut(id) {
            n.layout_dirty = true;
        }
        while let Some(p) = at {
            let Some(n) = self.get_mut(p) else { break };
            n.child_layout_dirty = true;
            at = n.parent;
        }
        self.request_paint(id);
    }

    fn breadth(&mut self, id: NodeId) -> f64 {
        let s = self.sb(id).unwrap();
        let (dec, inc, vertical) = (s.dec, s.inc, s.orientation == Orientation::Vertical);
        let i = self.snapped_insets(id);
        if vertical {
            self.pref_width(dec, -1.0).max(self.pref_width(inc, -1.0)) + i.left + i.right
        } else {
            self.pref_height(dec, -1.0).max(self.pref_height(inc, -1.0)) + i.top + i.bottom
        }
    }

    pub(crate) fn compute_scrollbar(&mut self, id: NodeId, which: usize, dim: Dim, _arg: f64) -> f64 {
        let s = self.sb(id).unwrap();
        let vertical = s.orientation == Orientation::Vertical;
        let (dec, inc) = (s.dec, s.inc);
        let i = self.snapped_insets(id);
        let min_track = 2.0 * self.breadth(id);
        match (dim, vertical) {
            (Dim::Width, true) => self.breadth(id),
            (Dim::Height, false) => self.breadth(id),
            (Dim::Width, false) => {
                if which == 0 {
                    self.min_width(dec, -1.0) + self.min_width(inc, -1.0) + min_track + i.left + i.right
                } else {
                    DEFAULT_LENGTH + i.left + i.right
                }
            }
            (Dim::Height, true) => {
                if which == 0 {
                    self.min_height(dec, -1.0) + self.min_height(inc, -1.0) + min_track + i.top + i.bottom
                } else {
                    DEFAULT_LENGTH + i.top + i.bottom
                }
            }
        }
    }

    pub(crate) fn scrollbar_max(&mut self, id: NodeId, dim: Dim, arg: f64) -> f64 {
        let vertical = self.sb(id).is_some_and(|s| s.orientation == Orientation::Vertical);
        match (dim, vertical) {
            (Dim::Width, true) => self.pref_width(id, arg),
            (Dim::Height, false) => self.pref_height(id, arg),
            _ => MAX,
        }
    }

    pub(crate) fn layout_scrollbar(&mut self, id: NodeId) {
        let s = self.sb(id).unwrap().clone();
        let i = self.snapped_insets(id);
        let (x, y) = (i.left, i.top);
        let (w, h) = (self.n(id).width - i.horizontal(), self.n(id).height - i.vertical());
        let visible_portion = if s.max > s.min { s.visible_amount / (s.max - s.min) } else { 1.0 };
        let vertical = s.orientation == Orientation::Vertical;
        let min_thumb = 1.5 * self.breadth(id);
        if vertical {
            let dec_h = { let v = self.pref_height(s.dec, -1.0); self.snap_size(id, v) };
            let inc_h = { let v = self.pref_height(s.inc, -1.0); self.snap_size(id, v) };
            self.resize(s.dec, w, dec_h);
            self.resize(s.inc, w, inc_h);
            let track = self.snap_size(id, h - (dec_h + inc_h));
            let thumb = self.snap_size(id, (track * visible_portion).max(min_thumb).min(track));
            self.resize_relocate(s.track_bg, self.snap_pos(id, x), self.snap_pos(id, y), w, track + dec_h + inc_h);
            self.relocate(s.dec, self.snap_pos(id, x), self.snap_pos(id, y));
            self.relocate(s.inc, self.snap_pos(id, x), self.snap_pos(id, y + h - inc_h));
            self.resize_relocate(s.track, self.snap_pos(id, x), self.snap_pos(id, y + dec_h), w, track);
            let tw = self.snap_size(id, if x >= 0.0 { w } else { w + x });
            self.resize(s.thumb, tw, thumb);
            if let Some(d) = self.sb_mut(id) {
                d.track_length = track;
                d.thumb_length = thumb;
            }
        } else {
            let dec_w = { let v = self.pref_width(s.dec, -1.0); self.snap_size(id, v) };
            let inc_w = { let v = self.pref_width(s.inc, -1.0); self.snap_size(id, v) };
            self.resize(s.dec, dec_w, h);
            self.resize(s.inc, inc_w, h);
            let track = self.snap_size(id, w - (dec_w + inc_w));
            let thumb = self.snap_size(id, (track * visible_portion).max(min_thumb).min(track));
            self.resize_relocate(s.track_bg, self.snap_pos(id, x), self.snap_pos(id, y), track + dec_w + inc_w, h);
            self.relocate(s.dec, self.snap_pos(id, x), self.snap_pos(id, y));
            self.relocate(s.inc, self.snap_pos(id, x + w - inc_w), self.snap_pos(id, y));
            self.resize_relocate(s.track, self.snap_pos(id, x + dec_w), self.snap_pos(id, y), track, h);
            let th = self.snap_size(id, if y >= 0.0 { h } else { h + y });
            self.resize(s.thumb, thumb, th);
            if let Some(d) = self.sb_mut(id) {
                d.track_length = track;
                d.thumb_length = thumb;
            }
        }
        self.position_thumb(id);
    }

    fn position_thumb(&mut self, id: NodeId) {
        let Some(s) = self.sb(id).cloned() else { return };
        let i = self.snapped_insets(id);
        let clamped = s.value.clamp(s.min, s.max.max(s.min));
        let mut pos = if s.max - s.min > 0.0 { (s.track_length - s.thumb_length) * (clamped - s.min) / (s.max - s.min) } else { 0.0 };
        if s.orientation == Orientation::Vertical {
            pos += self.n(s.dec).height;
            let (x, y) = (self.snap_pos(id, i.left), self.snap_pos(id, i.top + pos));
            self.relocate(s.thumb, x, y);
        } else {
            pos += self.n(s.dec).width;
            let (x, y) = (self.snap_pos(id, i.left + pos), self.snap_pos(id, i.top));
            self.relocate(s.thumb, x, y);
        }
    }

    pub(crate) fn scrollbar_behave(&mut self, id: NodeId, e: &Event) {
        let Some(s) = self.sb(id).cloned() else { return };
        let vertical = s.orientation == Orientation::Vertical;
        let along = |x: f64, y: f64| if vertical { y } else { x };
        match e.ty {
            EventType::MousePressed if e.button == MouseButton::Primary => {
                let on = |ui: &Ui, n: NodeId| ui.is_ancestor(n, e.target);
                if on(self, s.thumb) {
                    if let Some(d) = self.sb_mut(id) {
                        d.drag = Some((along(e.x, e.y), s.value));
                    }
                } else if on(self, s.dec) {
                    self.set_scroll_bar_value(id, (s.value - s.unit_increment).max(s.min));
                    self.user_scrolled(id);
                } else if on(self, s.inc) {
                    self.set_scroll_bar_value(id, (s.value + s.unit_increment).min(s.max));
                    self.user_scrolled(id);
                } else {
                    // a click on the track pages towards it
                    let thumb = self.n(s.thumb);
                    let thumb_start = if vertical { thumb.layout_y } else { thumb.layout_x };
                    let page = if vertical { e.y } else { e.x };
                    let dir = if page < thumb_start { -1.0 } else { 1.0 };
                    let v = (s.value + dir * s.block_increment).clamp(s.min, s.max);
                    self.set_scroll_bar_value(id, v);
                    self.user_scrolled(id);
                }
            }
            EventType::MouseDragged => {
                if let Some((start, value0)) = s.drag {
                    let range = s.track_length - s.thumb_length;
                    if range > 0.0 {
                        let delta = along(e.x, e.y) - start;
                        let v = (value0 + delta / range * (s.max - s.min)).clamp(s.min, s.max);
                        self.set_scroll_bar_value(id, v);
                        self.user_scrolled(id);
                    }
                    e.consume();
                }
            }
            EventType::MouseReleased => {
                if let Some(d) = self.sb_mut(id) {
                    d.drag = None;
                }
            }
            _ => {}
        }
    }

    // ---- ScrollPane ----

    /// `new ScrollPane(content)`
    pub fn scroll_pane(&mut self, content: Option<NodeId>) -> NodeId {
        // ScrollPaneSkin's viewContent: the pane itself sizes the content, this node never does
        let view_content = self.custom("StackPane", FixedContent, &[]);
        self.n_mut(view_content).internal = true;
        // the pane places view_content (scrolled) itself: a stack layout here would move it back to the top whenever the
        // viewport is laid out after the pane (a rebuilt page that was given its old scroll position kept the value
        // but showed the top)
        let viewport = self.custom("StackPane", FixedContent, &[view_content]);
        self.set_classes(viewport, &["viewport"]);
        self.n_mut(viewport).internal = true;
        self.n_mut(viewport).managed = false;
        let vbar = self.scroll_bar(Orientation::Vertical);
        let hbar = self.scroll_bar(Orientation::Horizontal);
        let corner = self.internal_stack(&["corner"]);
        for b in [vbar, hbar, corner] {
            self.n_mut(b).internal = true;
        }
        let data = ScrollData {
            content: None,
            fit_to_width: false,
            fit_to_height: false,
            hbar_policy: ScrollPolicy::AsNeeded,
            vbar_policy: ScrollPolicy::AsNeeded,
            hvalue: 0.0,
            vvalue: 0.0,
            hmin: 0.0,
            hmax: 1.0,
            vmin: 0.0,
            vmax: 1.0,
            pannable: false,
            pref_viewport_width: 0.0,
            pref_viewport_height: 0.0,
            min_viewport_width: 0.0,
            min_viewport_height: 0.0,
            viewport,
            view_content,
            hbar,
            vbar,
            corner,
            viewport_bounds: Bounds::default(),
            node_w: 0.0,
            node_h: 0.0,
            content_w: 0.0,
            content_h: 0.0,
            vsb_vis: false,
            hsb_vis: false,
            pan_start: None,
        };
        // `resetClip()`: the content never shows outside the viewport
        let clip = self.rectangle(0.0, 0.0);
        self.set_clip(viewport, Some(clip));
        let id = self.alloc(Kind::Scroll(Box::new(data)), "ScrollPane");
        self.n_mut(id).classes = vec!["scroll-pane".into()];
        self.n_mut(id).focus_traversable = true;
        for c in [viewport, vbar, hbar, corner] {
            self.add(id, c);
        }
        self.set_hidden_bar(vbar, true);
        self.set_hidden_bar(hbar, true);
        self.set_visible(corner, false);
        if content.is_some() {
            self.set_content(id, content);
        }
        id
    }

    fn set_hidden_bar(&mut self, bar: NodeId, hidden: bool) {
        self.n_mut(bar).visible = !hidden;
    }

    fn sp(&self, id: NodeId) -> Option<&ScrollData> {
        match &self.get(id)?.kind {
            Kind::Scroll(s) => Some(s),
            _ => None,
        }
    }

    fn sp_mut(&mut self, id: NodeId) -> Option<&mut ScrollData> {
        match &mut self.get_mut(id)?.kind {
            Kind::Scroll(s) => Some(s),
            _ => None,
        }
    }

    /// `ScrollPane.setContent`
    pub fn set_content(&mut self, id: NodeId, content: Option<NodeId>) {
        let Some(s) = self.sp(id).cloned() else {
            // TitledPane / Tab content live elsewhere
            self.set_titled_content(id, content);
            return;
        };
        if let Some(old) = s.content {
            self.detach(old);
        }
        if let Some(c) = content {
            self.add(s.view_content, c);
        }
        self.sp_mut(id).unwrap().content = content;
        self.request_layout(id);
    }

    pub fn content(&self, id: NodeId) -> Option<NodeId> {
        self.sp(id).and_then(|s| s.content)
    }

    pub fn set_fit_to_width(&mut self, id: NodeId, on: bool) {
        if let Some(s) = self.sp_mut(id) {
            s.fit_to_width = on;
        }
        self.mark_style(id);
        self.request_layout(id);
    }
    pub fn set_fit_to_height(&mut self, id: NodeId, on: bool) {
        if let Some(s) = self.sp_mut(id) {
            s.fit_to_height = on;
        }
        self.mark_style(id);
        self.request_layout(id);
    }
    pub fn set_hbar_policy(&mut self, id: NodeId, p: ScrollPolicy) {
        if let Some(s) = self.sp_mut(id) {
            s.hbar_policy = p;
        }
        self.request_layout(id);
    }
    pub fn set_vbar_policy(&mut self, id: NodeId, p: ScrollPolicy) {
        if let Some(s) = self.sp_mut(id) {
            s.vbar_policy = p;
        }
        self.request_layout(id);
    }
    pub fn set_pannable(&mut self, id: NodeId, on: bool) {
        if let Some(s) = self.sp_mut(id) {
            s.pannable = on;
        }
    }
    pub fn set_pref_viewport(&mut self, id: NodeId, w: f64, h: f64) {
        if let Some(s) = self.sp_mut(id) {
            s.pref_viewport_width = w;
            s.pref_viewport_height = h;
        }
        self.request_layout(id);
    }
    pub fn set_min_viewport(&mut self, id: NodeId, w: f64, h: f64) {
        if let Some(s) = self.sp_mut(id) {
            s.min_viewport_width = w;
            s.min_viewport_height = h;
        }
        self.request_layout(id);
    }
    pub fn vvalue(&self, id: NodeId) -> f64 {
        self.sp(id).map_or(0.0, |s| s.vvalue)
    }
    pub fn hvalue(&self, id: NodeId) -> f64 {
        self.sp(id).map_or(0.0, |s| s.hvalue)
    }
    /// `setVvalue`: also ends a wheel glide that is under way (the code or the scroll bar now says where).
    pub fn set_vvalue(&mut self, id: NodeId, v: f64) {
        if self.sp(id).is_some_and(|s| s.vvalue != v.clamp(s.vmin, s.vmax)) {
            self.stop_glide(id);
        }
        self.put_vvalue(id, v);
    }
    pub fn set_hvalue(&mut self, id: NodeId, v: f64) {
        if self.sp(id).is_some_and(|s| s.hvalue != v.clamp(s.hmin, s.hmax)) {
            self.stop_glide(id);
        }
        self.put_hvalue(id, v);
    }
    fn put_vvalue(&mut self, id: NodeId, v: f64) {
        let Some(s) = self.sp_mut(id) else { return };
        let v = v.clamp(s.vmin, s.vmax);
        if s.vvalue == v {
            return;
        }
        s.vvalue = v;
        self.update_pos(id);
        self.notify(id, Prop::Vvalue);
    }
    fn put_hvalue(&mut self, id: NodeId, v: f64) {
        let Some(s) = self.sp_mut(id) else { return };
        let v = v.clamp(s.hmin, s.hmax);
        if s.hvalue == v {
            return;
        }
        s.hvalue = v;
        self.update_pos(id);
        self.notify(id, Prop::Hvalue);
    }

    /// Where a wheel glide of `id` is heading, if one is under way.
    fn glide_target(&self, id: NodeId) -> Option<(f64, f64)> {
        let cell = self.data::<GlideCell>(id)?;
        let g = cell.0.borrow();
        g.running.then_some(g.to)
    }

    /// Ends a glide where it is now.
    fn stop_glide(&mut self, id: NodeId) {
        let Some(cell) = self.data::<GlideCell>(id) else { return };
        let timer = {
            let mut g = cell.0.borrow_mut();
            g.running = false;
            g.last = None;
            g.timer.take()
        };
        if let Some(t) = timer {
            self.dispose_timer(t);
        }
    }

    /// Eases `id` (a ScrollPane: h and v values; a ListView: v pixels) from where it is to `to`, one step a frame.
    fn glide_to(&mut self, id: NodeId, to: (f64, f64)) {
        let cell = match self.data::<GlideCell>(id) {
            Some(c) => c,
            None => {
                self.set_data(id, GlideCell(Default::default()));
                let Some(c) = self.data::<GlideCell>(id) else { return };
                c
            }
        };
        let needs_timer = {
            let mut g = cell.0.borrow_mut();
            g.to = to;
            g.running = true;
            g.timer.is_none()
        };
        if needs_timer {
            // a pane disposed mid-glide takes its data along: the timer then ends itself
            let own: std::rc::Rc<std::cell::Cell<Option<crate::anim::TimerId>>> = Default::default();
            let me = own.clone();
            let timer = self.animation_timer(move |ui, _| {
                if ui.exists(id) {
                    ui.glide_step(id);
                } else if let Some(t) = me.take() {
                    ui.dispose_timer(t);
                }
            });
            own.set(Some(timer));
            cell.0.borrow_mut().timer = Some(timer);
            self.start_timer(timer);
        }
    }

    /// For ListView: whether this wheel event glides, where its glide is heading, and the glide itself.
    pub(crate) fn list_wheel_glides(&self, e: &Event) -> bool {
        !e.precise && glide_wanted()
    }
    pub(crate) fn list_glide_target(&self, id: NodeId) -> Option<f64> {
        self.glide_target(id).map(|t| t.1)
    }
    pub(crate) fn list_glide_to(&mut self, id: NodeId, to: f64) {
        self.glide_to(id, (0.0, to));
    }
    pub(crate) fn stop_list_glide(&mut self, id: NodeId) {
        self.stop_glide(id);
    }

    fn glide_step(&mut self, id: NodeId) {
        let Some(cell) = self.data::<GlideCell>(id).filter(|_| self.exists(id)) else {
            return;
        };
        let now = std::time::Instant::now();
        let (to, last, running) = {
            let mut g = cell.0.borrow_mut();
            (g.to, g.last.replace(now), g.running)
        };
        if !running {
            return self.stop_glide(id);
        }
        // the first step of a glide counts as one frame, so the notch moves the content at once
        let dt = last.map_or(16.0, |l| (now - l).as_secs_f64() * 1000.0).clamp(0.0, 50.0);
        let k = 1.0 - (-dt / GLIDE_TAU_MS).exp();
        // pixels per value unit (to end the glide once less than half a pixel is left)
        let (now_v, px) = match self.sp(id) {
            Some(s) => {
                let per = |range: f64, node: f64, view: f64| if range > 0.0 { (node - view).max(0.0) / range } else { 0.0 };
                ((s.hvalue, s.vvalue), (per(s.hmax - s.hmin, s.node_w, s.content_w), per(s.vmax - s.vmin, s.node_h, s.content_h)))
            }
            None => ((0.0, self.list_scroll(id)), (0.0, 1.0)),
        };
        let near = |at: f64, to: f64, px: f64| ((to - at) * px).abs() < 0.5;
        let done = near(now_v.0, to.0, px.0) && near(now_v.1, to.1, px.1);
        let (h, v) = if done { to } else { (now_v.0 + (to.0 - now_v.0) * k, now_v.1 + (to.1 - now_v.1) * k) };
        if self.sp(id).is_some() {
            self.put_hvalue(id, h);
            self.put_vvalue(id, v);
        } else {
            self.set_list_scroll(id, v);
        }
        if done {
            self.stop_glide(id);
        }
    }
    /// `getViewportBounds()`
    pub fn viewport_bounds(&self, id: NodeId) -> Bounds {
        self.sp(id).map_or(Bounds::default(), |s| s.viewport_bounds)
    }
    pub fn scroll_pane_content_height(&self, id: NodeId) -> f64 {
        self.sp(id).map_or(0.0, |s| s.node_h)
    }

    /// A scroll bar the user moved updates its pane.
    fn user_scrolled(&mut self, bar: NodeId) {
        let Some(pane) = self.parent(bar) else { return };
        let Some(s) = self.sp(pane).cloned() else {
            if matches!(self.get(pane).map(|n| &n.kind), Some(Kind::List(_))) {
                let v = self.scroll_bar_value(bar);
                self.list_scrolled(pane, v);
            } else {
                self.text_scrolled(pane, bar);
            }
            return;
        };
        let v = self.scroll_bar_value(bar);
        if bar == s.vbar {
            self.set_vvalue(pane, v);
        } else if bar == s.hbar {
            self.set_hvalue(pane, v);
        }
    }

    fn update_pos(&mut self, id: NodeId) {
        let Some(s) = self.sp(id).cloned() else { return };
        let vrange = s.vmax - s.vmin;
        let hrange = s.hmax - s.hmin;
        let min_y = if vrange > 0.0 { (-s.vvalue / vrange * (s.node_h - s.content_h)).min(0.0) } else { 0.0 };
        let min_x = if hrange > 0.0 { (-s.hvalue / hrange * (s.node_w - s.content_w)).min(0.0) } else { 0.0 };
        let (x, y) = (self.snap_pos(id, min_x), self.snap_pos(id, min_y));
        let (x, y) = (if s.node_w > s.content_w || s.hsb_vis { x } else { 0.0 }, if s.node_h > s.content_h || s.vsb_vis { y } else { 0.0 });
        self.set_layout_x(s.view_content, x);
        self.set_layout_y(s.view_content, y);
        self.set_scroll_bar_value_quiet(s.vbar, s.vvalue);
        self.set_scroll_bar_value_quiet(s.hbar, s.hvalue);
    }

    fn set_scroll_bar_value_quiet(&mut self, bar: NodeId, v: f64) {
        if let Some(b) = self.sb_mut(bar) {
            if b.value != v {
                b.value = v;
                self.position_thumb(bar);
            }
        }
    }

    fn node_size_for(&mut self, id: NodeId, cw: f64, ch: f64) -> (f64, f64) {
        let s = self.sp(id).cloned().unwrap();
        let Some(c) = s.content else { return (0.0, 0.0) };
        let (fit_w, fit_h) = (self.n(id).style.fit_to_width.unwrap_or(s.fit_to_width), self.n(id).style.fit_to_height.unwrap_or(s.fit_to_height));
        if !self.is_resizable(c) {
            let b = self.layout_bounds(c);
            return (b.w, b.h);
        }
        let snap = |ui: &Ui, v: f64| ui.snap_size(id, v);
        match self.content_bias(c) {
            None => {
                let w = bounded(self.min_width(c, -1.0), if fit_w { cw } else { self.pref_width(c, -1.0) }, self.max_width(c, -1.0));
                let h = bounded(self.min_height(c, -1.0), if fit_h { ch } else { self.pref_height(c, -1.0) }, self.max_height(c, -1.0));
                (snap(self, w), snap(self, h))
            }
            Some(Orientation::Horizontal) => {
                let w = { let v = bounded(self.min_width(c, -1.0), if fit_w { cw } else { self.pref_width(c, -1.0) }, self.max_width(c, -1.0)); snap(self, v) };
                let h = bounded(self.min_height(c, w), if fit_h { ch } else { self.pref_height(c, w) }, self.max_height(c, w));
                (w, snap(self, h))
            }
            Some(Orientation::Vertical) => {
                let h = { let v = bounded(self.min_height(c, -1.0), if fit_h { ch } else { self.pref_height(c, -1.0) }, self.max_height(c, -1.0)); snap(self, v) };
                let w = bounded(self.min_width(c, h), if fit_w { cw } else { self.pref_width(c, h) }, self.max_width(c, h));
                (snap(self, w), h)
            }
        }
    }

    fn policy_of(&self, id: NodeId) -> (ScrollPolicy, ScrollPolicy) {
        let s = self.sp(id).unwrap();
        let n = self.n(id);
        (n.style.hbar_policy.unwrap_or(s.hbar_policy), n.style.vbar_policy.unwrap_or(s.vbar_policy))
    }

    fn vsb_hint(&mut self, id: NodeId) -> f64 {
        let s = self.sp(id).cloned().unwrap();
        let (_, vp) = self.policy_of(id);
        if vp == ScrollPolicy::Always || (vp == ScrollPolicy::AsNeeded && (s.pref_viewport_width > 0.0 || s.min_viewport_width > 0.0)) {
            self.pref_width(s.vbar, -1.0)
        } else {
            0.0
        }
    }

    fn hsb_hint(&mut self, id: NodeId) -> f64 {
        let s = self.sp(id).cloned().unwrap();
        let (hp, _) = self.policy_of(id);
        if hp == ScrollPolicy::Always || (hp == ScrollPolicy::AsNeeded && (s.pref_viewport_height > 0.0 || s.min_viewport_height > 0.0)) {
            self.pref_height(s.hbar, -1.0)
        } else {
            0.0
        }
    }

    pub(crate) fn compute_scroll(&mut self, id: NodeId, which: usize, dim: Dim, arg: f64) -> f64 {
        let s = self.sp(id).cloned().unwrap();
        let i = self.snapped_insets(id);
        match (which, dim) {
            (1, Dim::Width) => {
                let min = self.vsb_hint(id) + i.left + i.right;
                if s.pref_viewport_width > 0.0 {
                    s.pref_viewport_width + min
                } else if let Some(c) = s.content {
                    self.pref_width(c, arg) + min
                } else {
                    min.max(DEFAULT_PREF_SIZE)
                }
            }
            (1, Dim::Height) => {
                let min = self.hsb_hint(id) + i.top + i.bottom;
                if s.pref_viewport_height > 0.0 {
                    s.pref_viewport_height + min
                } else if let Some(c) = s.content {
                    // content fitted to the width wraps at the viewport's width: measured unwrapped it came out
                    // too short and the pane scrolled what would have fitted
                    let fit_w = self.n(id).style.fit_to_width.unwrap_or(s.fit_to_width);
                    let width = if fit_w && arg > 0.0 { (arg - self.vsb_hint(id) - i.left - i.right).max(0.0) } else { arg };
                    self.pref_height(c, width) + min
                } else {
                    min.max(DEFAULT_PREF_SIZE)
                }
            }
            (_, Dim::Width) => {
                let min = self.vsb_hint(id) + i.left + i.right;
                if s.min_viewport_width > 0.0 {
                    s.min_viewport_width + min
                } else {
                    let w = self.min_width(s.corner, -1.0);
                    if w > 0.0 {
                        3.0 * w
                    } else {
                        DEFAULT_MIN_SIZE
                    }
                }
            }
            (_, Dim::Height) => {
                let min = self.hsb_hint(id) + i.top + i.bottom;
                if s.min_viewport_height > 0.0 {
                    s.min_viewport_height + min
                } else {
                    let h = self.min_height(s.corner, -1.0);
                    if h > 0.0 {
                        3.0 * h
                    } else {
                        DEFAULT_MIN_SIZE
                    }
                }
            }
        }
    }

    pub(crate) fn layout_scroll(&mut self, id: NodeId) {
        let s = self.sp(id).cloned().unwrap();
        let i = self.snapped_insets(id);
        let pad = self.n(id).style.padding;
        let (rp, lp, tp, bp) = (self.snap_size(id, pad.right), self.snap_size(id, pad.left), self.snap_size(id, pad.top), self.snap_size(id, pad.bottom));
        let (w, h) = (self.n(id).width - i.horizontal(), self.n(id).height - i.vertical());
        let (hpol, vpol) = self.policy_of(id);
        let (fit_w, fit_h) = (self.n(id).style.fit_to_width.unwrap_or(s.fit_to_width), self.n(id).style.fit_to_height.unwrap_or(s.fit_to_height));
        let content = s.content.filter(|c| self.exists(*c));
        let (mut cw, mut ch) = (w, h);
        let (mut nw, mut nh) = self.node_size_for(id, cw, ch);
        let vsb_w = {
            let v = { let v = self.pref_width(s.vbar, -1.0); self.snap_size(id, v) };
            if v == 0.0 { DEFAULT_SB_BREADTH } else { v }
        };
        let hsb_h = {
            let v = { let v = self.pref_height(s.hbar, -1.0); self.snap_size(id, v) };
            if v == 0.0 { DEFAULT_SB_BREADTH } else { v }
        };
        let resizable = content.is_some_and(|c| self.is_resizable(c));
        let content_min_w = content.map_or(0.0, |c| self.min_width(c, -1.0));
        let content_min_h = content.map_or(0.0, |c| self.min_height(c, -1.0));
        let det_v = |nh: f64, ch: f64| match vpol {
            ScrollPolicy::Never => false,
            ScrollPolicy::Always => true,
            _ => {
                if fit_h && resizable {
                    nh > ch && content_min_h > ch
                } else {
                    nh > ch
                }
            }
        };
        let det_h = |nw: f64, cw: f64| match hpol {
            ScrollPolicy::Never => false,
            ScrollPolicy::Always => true,
            _ => {
                if fit_w && resizable {
                    nw > cw && content_min_w > cw
                } else {
                    nw > cw
                }
            }
        };
        let (mut vis_v, mut vis_h) = (false, false);
        let (mut hsb_width, mut vsb_height) = (0.0, 0.0);
        for _ in 0..2 {
            vis_v = det_v(nh, ch);
            vis_h = det_h(nw, cw);
            if vis_v {
                cw = w - vsb_w;
            }
            hsb_width = w + lp + rp - if vis_v { vsb_w } else { 0.0 };
            if vis_h {
                ch = h - hsb_h;
            }
            vsb_height = h + tp + bp - if vis_h { hsb_h } else { 0.0 };
        }
        if resizable {
            if vis_v && vis_h {
                (nw, nh) = self.node_size_for(id, cw, ch);
            } else if vis_h && !vis_v {
                (nw, nh) = self.node_size_for(id, cw, ch);
                vis_v = det_v(nh, ch);
                if vis_v {
                    cw -= vsb_w;
                    hsb_width -= vsb_w;
                    (nw, nh) = self.node_size_for(id, cw, ch);
                }
            } else if vis_v && !vis_h {
                (nw, nh) = self.node_size_for(id, cw, ch);
                vis_h = det_h(nw, cw);
                if vis_h {
                    ch -= hsb_h;
                    vsb_height -= hsb_h;
                    (nw, nh) = self.node_size_for(id, cw, ch);
                }
            }
        }
        let (cx, cy) = (i.left - lp, i.top - tp);
        self.set_visible(s.vbar, vis_v);
        if vis_v {
            self.resize_relocate(s.vbar, i.left + w - vsb_w + if rp < 1.0 { 0.0 } else { rp - 1.0 }, cy, vsb_w, vsb_height);
        }
        self.set_visible(s.hbar, vis_h);
        if vis_h {
            self.resize_relocate(s.hbar, cx, i.top + h - hsb_h + if bp < 1.0 { 0.0 } else { bp - 1.0 }, hsb_width, hsb_h);
        }
        {
            let d = self.sp_mut(id).unwrap();
            d.node_w = nw;
            d.node_h = nh;
            d.content_w = cw;
            d.content_h = ch;
            d.vsb_vis = vis_v;
            d.hsb_vis = vis_h;
        }
        // bar ranges
        for (bar, node, content, vertical) in [(s.vbar, nh, ch, true), (s.hbar, nw, cw, false)] {
            let (min, max) = if vertical { (s.vmin, s.vmax) } else { (s.hmin, s.hmax) };
            let ratio = node * (max - min);
            let (va, bi, ui) = if ratio > 0.0 {
                let v = content / ratio;
                (v, 0.9 * v, 0.1 * v)
            } else {
                (0.0, 0.0, 0.0)
            };
            let mut changed = false;
            if let Some(b) = self.sb_mut(bar) {
                changed = (b.min, b.max, b.visible_amount) != (min, max, va);
                b.min = min;
                b.max = max;
                b.visible_amount = va;
                b.block_increment = bi;
                b.unit_increment = ui;
            }
            if changed {
                self.dirty_own_layout(bar);
            }
        }
        let (sx, sy) = (i.left, i.top);
        let (vw, vh) = (self.snap_size(id, cw), self.snap_size(id, ch));
        self.resize_relocate(s.viewport, sx, sy, vw, vh);
        if let Some(clip) = self.n(s.viewport).clip {
            self.set_shape_size(clip, vw, vh);
        }
        self.resize(s.view_content, vw, vh);
        if let Some(c) = content {
            if self.is_resizable(c) {
                let (rw, rh) = (self.snap_size(id, nw), self.snap_size(id, nh));
                self.resize(c, rw, rh);
            }
            self.relocate(c, 0.0, 0.0);
        }
        if vis_v && vis_h {
            self.set_visible(s.corner, true);
            let (x, y) = ({ let v = self.n(s.vbar).layout_x; self.snap_pos(id, v) }, { let v = self.n(s.hbar).layout_y; self.snap_pos(id, v) });
            self.resize_relocate(s.corner, x, y, self.snap_size(id, vsb_w), self.snap_size(id, hsb_h));
        } else {
            self.set_visible(s.corner, false);
        }
        let vb = Bounds::new({ let v = self.n(s.view_content).layout_x; self.snap_pos(id, v) }, { let v = self.n(s.view_content).layout_y; self.snap_pos(id, v) }, vw, vh);
        self.sp_mut(id).unwrap().viewport_bounds = vb;
        self.update_pos(id);
        // a scroll bar's own layout needs its new size
        self.layout_tree(s.vbar);
        self.layout_tree(s.hbar);
    }

    pub(crate) fn scroll_behave(&mut self, id: NodeId, e: &Event) {
        let Some(s) = self.sp(id).cloned() else { return };
        match e.ty {
            EventType::Scroll => {
                // a wheel step goes on from where the running glide is heading
                let glide = !e.precise && glide_wanted();
                let (h0, v0) = self.glide_target(id).filter(|_| glide).unwrap_or((s.hvalue, s.vvalue));
                let (mut h, mut v) = (h0, v0);
                let mut moved = false;
                // per pixel: the wheel as JavaFX (range / content size); a touchpad's pixels move the content as far
                let per_px = |range: f64, node: f64, view: f64| {
                    if node > view {
                        // pixels of content per pixel of delta: a notch is NOTCH_SCALE times as far
                        range / (node - view) * if e.precise { 1.0 } else { NOTCH_SCALE }
                    } else {
                        0.0
                    }
                };
                if s.vsb_vis || s.node_h > s.content_h {
                    let px = per_px(s.vmax - s.vmin, s.node_h, s.content_h);
                    let dy = e.delta_y;
                    if (dy > 0.0 && v0 > s.vmin) || (dy < 0.0 && v0 < s.vmax) {
                        v = (v0 + -dy * px).clamp(s.vmin, s.vmax);
                        moved = true;
                    }
                }
                if s.hsb_vis || s.node_w > s.content_w {
                    let px = per_px(s.hmax - s.hmin, s.node_w, s.content_w);
                    let dx = e.delta_x;
                    if (dx > 0.0 && h0 > s.hmin) || (dx < 0.0 && h0 < s.hmax) {
                        h = (h0 + -dx * px).clamp(s.hmin, s.hmax);
                        moved = true;
                    }
                }
                if moved {
                    if glide {
                        self.glide_to(id, (h, v));
                    } else {
                        self.stop_glide(id);
                        self.put_hvalue(id, h);
                        self.put_vvalue(id, v);
                    }
                    e.consume();
                }
            }
            EventType::MousePressed if s.pannable && e.button == MouseButton::Primary => {
                if let Some(d) = self.sp_mut(id) {
                    d.pan_start = Some((e.scene_x, e.scene_y, d.hvalue, d.vvalue));
                }
            }
            EventType::MouseDragged if s.pannable => {
                if let Some((x0, y0, h0, v0)) = s.pan_start {
                    let (dx, dy) = (e.scene_x - x0, e.scene_y - y0);
                    if s.node_w > s.content_w {
                        self.set_hvalue(id, h0 - dx / (s.node_w - s.content_w) * (s.hmax - s.hmin));
                    }
                    if s.node_h > s.content_h {
                        self.set_vvalue(id, v0 - dy / (s.node_h - s.content_h) * (s.vmax - s.vmin));
                    }
                }
            }
            EventType::MouseReleased => {
                if let Some(d) = self.sp_mut(id) {
                    d.pan_start = None;
                }
            }
            EventType::KeyPressed if self.focus_owner(e.window) == Some(id) => {
                let page = s.content_h;
                let step = |ui: &mut Ui, dy: f64| {
                    let range = s.vmax - s.vmin;
                    if s.node_h > s.content_h {
                        ui.set_vvalue(id, s.vvalue + dy / (s.node_h - s.content_h) * range);
                    }
                };
                match e.key {
                    KeyCode::Down => step(self, 10.0),
                    KeyCode::Up => step(self, -10.0),
                    KeyCode::PageDown => step(self, page),
                    KeyCode::PageUp => step(self, -page),
                    KeyCode::Home => self.set_vvalue(id, s.vmin),
                    KeyCode::End => self.set_vvalue(id, s.vmax),
                    _ => return,
                }
                e.consume();
            }
            _ => {}
        }
    }

    /// Scrolls so that `node` is visible (`ScrollPane.setVvalue` computed from a node's place).
    pub fn scroll_to_node(&mut self, pane: NodeId, node: NodeId) {
        let Some(s) = self.sp(pane).cloned() else { return };
        let Some(c) = s.content else { return };
        let b = self.bounds_in_scene(node);
        let cb = self.bounds_in_scene(c);
        let top = b.y - cb.y;
        if s.node_h > s.content_h {
            let v = (top / (s.node_h - s.content_h)).clamp(0.0, 1.0) * (s.vmax - s.vmin) + s.vmin;
            self.set_vvalue(pane, v);
        }
    }

    // ---- Slider ----

    /// `new Slider(min, max, value)`
    pub fn slider(&mut self, min: f64, max: f64, value: f64) -> NodeId {
        let track = self.internal_stack(&["track"]);
        let thumb = self.internal_stack(&["thumb"]);
        let data = SliderData {
            orientation: Orientation::Horizontal,
            min,
            max,
            value,
            block_increment: 10.0,
            major_tick_unit: 25.0,
            minor_tick_count: 3,
            snap_to_ticks: false,
            show_tick_marks: false,
            show_tick_labels: false,
            value_changing: false,
        };
        let id = self.alloc(Kind::Slider(Box::new(data)), "Slider");
        self.n_mut(id).classes = vec!["slider".into()];
        self.n_mut(id).focus_traversable = true;
        self.add(id, track);
        self.add(id, thumb);
        self.set_pseudo_bit(id, pseudo::HORIZONTAL, true);
        id
    }

    fn sl(&self, id: NodeId) -> Option<&SliderData> {
        match &self.get(id)?.kind {
            Kind::Slider(s) => Some(s),
            _ => None,
        }
    }

    pub fn slider_value(&self, id: NodeId) -> f64 {
        self.sl(id).map_or(0.0, |s| s.value)
    }

    pub fn set_slider_value(&mut self, id: NodeId, v: f64) {
        let Some(Kind::Slider(s)) = self.get_mut(id).map(|n| &mut n.kind) else { return };
        let v = v.clamp(s.min.min(s.max), s.max.max(s.min));
        if s.value == v {
            return;
        }
        s.value = v;
        self.position_slider_thumb(id);
        self.notify(id, Prop::Value);
        self.request_paint(id);
    }

    /// `Slider.adjustValue`: what the user's input goes through - clamped and, with `snapToTicks`, on the nearest tick.
    /// (`set_slider_value` is the plain `setValue`, which never snaps.)
    pub fn adjust_slider_value(&mut self, id: NodeId, v: f64) {
        let Some(s) = self.sl(id).cloned() else { return };
        if s.max <= s.min {
            return;
        }
        let mut v = v.clamp(s.min, s.max);
        if s.snap_to_ticks && s.major_tick_unit > 0.0 {
            let tick = s.major_tick_unit / (s.minor_tick_count as f64 + 1.0);
            let previous = s.min + ((v - s.min) / tick).trunc() * tick;
            let next = previous + tick;
            // `Utils.nearest`
            v = if v - previous < next - v { previous } else { next };
        }
        self.set_slider_value(id, v.clamp(s.min, s.max));
    }

    pub fn set_slider_range(&mut self, id: NodeId, min: f64, max: f64) {
        if let Some(Kind::Slider(s)) = self.get_mut(id).map(|n| &mut n.kind) {
            s.min = min;
            s.max = max;
        }
        self.request_layout(id);
    }

    pub fn set_slider_ticks(&mut self, id: NodeId, major: f64, minor: u32, snap: bool) {
        if let Some(Kind::Slider(s)) = self.get_mut(id).map(|n| &mut n.kind) {
            s.major_tick_unit = major;
            s.minor_tick_count = minor;
            s.snap_to_ticks = snap;
        }
    }

    pub fn set_block_increment(&mut self, id: NodeId, v: f64) {
        if let Some(Kind::Slider(s)) = self.get_mut(id).map(|n| &mut n.kind) {
            s.block_increment = v;
        }
    }

    fn slider_parts(&self, id: NodeId) -> (NodeId, NodeId) {
        let c = &self.n(id).children;
        (c[0], c[1])
    }

    pub(crate) fn compute_slider(&mut self, id: NodeId, which: usize, dim: Dim, _arg: f64) -> f64 {
        let s = self.sl(id).cloned().unwrap();
        let (track, thumb) = self.slider_parts(id);
        let i = self.snapped_insets(id);
        let horizontal = s.orientation == Orientation::Horizontal;
        match (dim, horizontal, which) {
            (Dim::Width, true, 0) => i.horizontal() + 0.0 + self.min_width(thumb, -1.0),
            (Dim::Width, true, _) => 140.0,
            (Dim::Width, false, 0) => i.horizontal() + self.pref_width(thumb, -1.0),
            (Dim::Width, false, _) => i.horizontal() + self.pref_width(thumb, -1.0).max(self.pref_width(track, -1.0)),
            (Dim::Height, true, 0) => i.vertical() + self.pref_height(thumb, -1.0),
            (Dim::Height, true, _) => i.vertical() + self.pref_height(thumb, -1.0).max(self.pref_height(track, -1.0)),
            (Dim::Height, false, 0) => i.vertical() + self.pref_height(thumb, -1.0),
            (Dim::Height, false, _) => 140.0,
        }
    }

    pub(crate) fn slider_max(&mut self, id: NodeId, dim: Dim, arg: f64) -> f64 {
        let horizontal = self.sl(id).is_some_and(|s| s.orientation == Orientation::Horizontal);
        match (dim, horizontal) {
            (Dim::Width, true) | (Dim::Height, false) => MAX,
            (Dim::Width, false) => self.pref_width(id, arg),
            (Dim::Height, true) => self.pref_height(id, arg),
        }
    }

    pub(crate) fn layout_slider(&mut self, id: NodeId) {
        let s = self.sl(id).cloned().unwrap();
        let (track, thumb) = self.slider_parts(id);
        let i = self.snapped_insets(id);
        let (x, y) = (i.left, i.top);
        let (w, h) = (self.n(id).width - i.horizontal(), self.n(id).height - i.vertical());
        let tw = { let v = self.pref_width(thumb, -1.0); self.snap_size(id, v) };
        let th = { let v = self.pref_height(thumb, -1.0); self.snap_size(id, v) };
        self.resize(thumb, tw, th);
        let radius = self.n(track).style.background.first().map_or(0.0, |f| match f.radii[0] {
            crate::value::Size::Px(v) => v,
            _ => 0.0,
        });
        if s.orientation == Orientation::Horizontal {
            let track_h = { let v = self.pref_height(track, -1.0); self.snap_size(id, v) };
            let area = track_h.max(th);
            let start_y = y + (h - area) / 2.0;
            let track_len = self.snap_size(id, w - tw);
            let track_start = self.snap_pos(id, x + tw / 2.0);
            let track_top = (start_y + (area - track_h) / 2.0).trunc();
            let thumb_top = (start_y + (area - th) / 2.0).trunc();
            self.resize_relocate(track, (track_start - radius).trunc(), track_top, (track_len + radius + radius).trunc(), track_h);
            self.slider_geom.insert(id, (track_start, track_len, thumb_top));
        } else {
            let track_w = { let v = self.pref_width(track, -1.0); self.snap_size(id, v) };
            let area = track_w.max(tw);
            let start_x = x + (w - area) / 2.0;
            let track_len = self.snap_size(id, h - th);
            let track_start = self.snap_pos(id, y + th / 2.0);
            let track_left = (start_x + (area - track_w) / 2.0).trunc();
            let thumb_left = (start_x + (area - tw) / 2.0).trunc();
            self.resize_relocate(track, track_left, (track_start - radius).trunc(), track_w, (track_len + radius + radius).trunc());
            self.slider_geom.insert(id, (track_start, track_len, thumb_left));
        }
        self.position_slider_thumb(id);
    }

    fn position_slider_thumb(&mut self, id: NodeId) {
        let Some(s) = self.sl(id).cloned() else { return };
        let Some(&(start, len, cross)) = self.slider_geom.get(&id) else { return };
        let (_, thumb) = self.slider_parts(id);
        let range = s.max - s.min;
        let frac = if range > 0.0 { (s.value - s.min) / range } else { 0.0 };
        let (tw, th) = (self.n(thumb).width, self.n(thumb).height);
        if s.orientation == Orientation::Horizontal {
            let x = start + len * frac - tw / 2.0;
            self.relocate(thumb, self.snap_pos(id, x), cross);
        } else {
            let y = start + len * (1.0 - frac) - th / 2.0;
            self.relocate(thumb, cross, self.snap_pos(id, y));
        }
    }

    pub(crate) fn slider_behave(&mut self, id: NodeId, e: &Event) {
        let Some(s) = self.sl(id).cloned() else { return };
        let Some(&(start, len, _)) = self.slider_geom.get(&id) else { return };
        let (track, thumb) = self.slider_parts(id);
        let pos = if s.orientation == Orientation::Horizontal { e.x } else { e.y };
        let to_value = |p: f64| {
            let f = if len > 0.0 { ((p - start) / len).clamp(0.0, 1.0) } else { 0.0 };
            let f = if s.orientation == Orientation::Horizontal { f } else { 1.0 - f };
            s.min + f * (s.max - s.min)
        };
        match e.ty {
            EventType::MousePressed if e.button == MouseButton::Primary => {
                if self.is_ancestor(thumb, e.target) {
                    if let Some(Kind::Slider(d)) = self.get_mut(id).map(|n| &mut n.kind) {
                        d.value_changing = true;
                    }
                } else if self.is_ancestor(track, e.target) {
                    self.adjust_slider_value(id, to_value(pos));
                    if let Some(Kind::Slider(d)) = self.get_mut(id).map(|n| &mut n.kind) {
                        d.value_changing = true;
                    }
                }
            }
            EventType::MouseDragged if s.value_changing => {
                self.set_slider_value(id, to_value(pos));
                e.consume();
            }
            EventType::MouseReleased => {
                if let Some(Kind::Slider(d)) = self.get_mut(id).map(|n| &mut n.kind) {
                    d.value_changing = false;
                }
                if s.value_changing {
                    let at = self.slider_value(id);
                    self.adjust_slider_value(id, at);
                }
            }
            EventType::KeyPressed => {
                let step = s.block_increment;
                // `SliderBehavior.computeIncrement`: with snapping, a step up is at least one tick
                let tick = s.major_tick_unit / (s.minor_tick_count as f64 + 1.0);
                let up = if s.snap_to_ticks && step > 0.0 && step < tick { tick } else { step };
                match e.key {
                    KeyCode::Left | KeyCode::Down => self.adjust_slider_value(id, s.value - up),
                    KeyCode::Right | KeyCode::Up => self.adjust_slider_value(id, s.value + up),
                    KeyCode::Home => self.adjust_slider_value(id, s.min),
                    KeyCode::End => self.adjust_slider_value(id, s.max),
                    _ => return,
                }
                e.consume();
            }
            _ => {}
        }
    }

    pub fn is_value_changing(&self, id: NodeId) -> bool {
        self.sl(id).is_some_and(|s| s.value_changing)
    }

    // ---- ProgressBar / ProgressIndicator ----

    /// `new ProgressBar(progress)`; negative = indeterminate.
    pub fn progress_bar(&mut self, progress: f64) -> NodeId {
        let track = self.internal_stack(&["track"]);
        let bar = self.internal_stack(&["bar"]);
        let id = self.alloc(Kind::Progress(Box::new(ProgressData { progress, circular: false })), "ProgressBar");
        self.n_mut(id).classes = vec!["progress-bar".into()];
        self.add(id, track);
        self.add(id, bar);
        self.set_pseudo_bit(id, pseudo::INDETERMINATE, progress < 0.0);
        id
    }

    /// `new ProgressIndicator(progress)`
    pub fn progress_indicator(&mut self, progress: f64) -> NodeId {
        let id = self.alloc(Kind::Progress(Box::new(ProgressData { progress, circular: true })), "ProgressIndicator");
        self.n_mut(id).classes = vec!["progress-indicator".into()];
        self.set_pseudo_bit(id, pseudo::INDETERMINATE, progress < 0.0);
        // `IndeterminateSpinner`: carries the style class "spinner", so the stylesheet's number-input rule frames it
        // (the launcher's sign-in spinner shows that frame)
        let spinner = self.internal_stack(&["spinner"]);
        self.n_mut(spinner).visible = progress < 0.0;
        self.add(id, spinner);
        id
    }

    pub fn set_progress(&mut self, id: NodeId, progress: f64) {
        let Some(Kind::Progress(p)) = self.get_mut(id).map(|n| &mut n.kind) else { return };
        if p.progress == progress {
            return;
        }
        let circular = p.circular;
        p.progress = progress;
        self.set_pseudo_bit(id, pseudo::INDETERMINATE, progress < 0.0);
        if circular {
            if let Some(&spinner) = self.n(id).children.first() {
                self.n_mut(spinner).visible = progress < 0.0;
            }
        }
        self.request_layout(id);
        self.notify(id, Prop::Value);
        if progress < 0.0 {
            self.request_frame();
        }
    }

    pub fn progress(&self, id: NodeId) -> f64 {
        match self.get(id).map(|n| &n.kind) {
            Some(Kind::Progress(p)) => p.progress,
            _ => 0.0,
        }
    }

    pub(crate) fn compute_progress(&mut self, id: NodeId, which: usize, dim: Dim, arg: f64) -> f64 {
        let Some(Kind::Progress(p)) = self.get(id).map(|n| &n.kind) else { return 0.0 };
        let i = self.snapped_insets(id);
        if p.circular {
            // the spinner / pie: Modena gives it `-fx-padding` and the indicator takes a square; it can shrink to nothing
            let base = if which == 0 { 0.0 } else { 30.0 };
            return base + if dim == Dim::Width { i.horizontal() } else { i.vertical() };
        }
        let bar = self.n(id).children[1];
        match (dim, which) {
            (Dim::Width, 1) => (i.left + self.pref_width(bar, self.n(id).width) + i.right).max(100.0),
            (Dim::Width, _) => (i.left + self.pref_width(bar, self.n(id).width) + i.right).max(100.0),
            (Dim::Height, _) => i.top + self.pref_height(bar, arg) + i.bottom,
        }
    }

    pub(crate) fn progress_max(&mut self, id: NodeId, dim: Dim, arg: f64) -> f64 {
        // the indicator grows with its parent, the bar doesn't
        if matches!(self.get(id).map(|n| &n.kind), Some(Kind::Progress(p)) if p.circular) {
            return f64::MAX;
        }
        match dim {
            Dim::Width => self.pref_width(id, arg),
            Dim::Height => self.pref_height(id, arg),
        }
    }

    pub(crate) fn layout_progress(&mut self, id: NodeId) {
        let Some(Kind::Progress(p)) = self.get(id).map(|n| &n.kind) else { return };
        if p.circular {
            if let Some(&spinner) = self.n(id).children.first() {
                let (w, h) = (self.n(id).width, self.n(id).height);
                self.resize_relocate(spinner, 0.0, 0.0, w, h);
            }
            return;
        }
        let progress = p.progress;
        let (track, bar) = (self.n(id).children[0], self.n(id).children[1]);
        let i = self.snapped_insets(id);
        let (x, y) = (i.left, i.top);
        let (w, h) = (self.n(id).width - i.horizontal(), self.n(id).height - i.vertical());
        self.resize_relocate(track, x, y, w, h);
        if progress < 0.0 {
            // the sweeping bar: 60 px long, moves across in 2 s and back flipped
            let len = 60.0;
            self.resize_relocate(bar, x, y, len, h);
            self.request_frame();
        } else {
            let bar_w = (((w as i64) as f64) * 2.0 * progress.clamp(0.0, 1.0)).trunc() / 2.0;
            self.resize_relocate(bar, x, y, bar_w, h);
        }
        self.n_mut(track).visible = true;
    }
}
