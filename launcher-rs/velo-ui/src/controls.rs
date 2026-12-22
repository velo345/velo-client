//! Labeled controls (Label, Button, ToggleButton, CheckBox, RadioButton, Hyperlink): sizes, layout and behaviour as in
//! `LabeledSkinBase` / `CheckBoxSkin` / `RadioButtonSkin`, plus the dispatch to the other controls.

use std::rc::Rc;

use crate::geom::*;
use crate::layout::Dim;
use crate::node::*;
use crate::text;
use crate::ui::Ui;

/// Rules the engine adds to Modena for its own parts (none needed yet).
pub const ENGINE_CSS: &str = "";

/// Where a Labeled put its text (set during layout, read when painting).
pub(crate) struct LabelLayout {
    pub layout: Rc<text::Layout>,
    pub x: f64,
    pub y: f64,
    pub w: f64,
    pub h: f64,
    pub clip: bool,
    pub wrap_w: f64,
    pub wrap_h: f64,
    /// The string as shown (after ellipsis).
    pub shown: String,
}

fn mnemonic_clean(raw: &str, parse: bool) -> String {
    if !parse || !raw.contains('_') {
        return raw.to_string();
    }
    let mut out = String::with_capacity(raw.len());
    let mut it = raw.chars().peekable();
    let mut used = false;
    while let Some(c) = it.next() {
        if c == '_' {
            match it.peek() {
                Some('_') => {
                    out.push('_');
                    it.next();
                }
                Some(_) if !used => used = true,
                _ => {}
            }
        } else {
            out.push(c);
        }
    }
    out
}

impl Ui {
    pub(crate) fn init_button(&mut self, id: NodeId) {
        let n = self.n_mut(id);
        n.focus_traversable = true;
        if let Kind::Labeled(l) = &mut n.kind {
            l.mnemonic_parsing = !matches!(l.kind, LabeledKind::Label);
        }
    }

    /// CheckBox's `box`/`mark` and RadioButton's `radio`/`dot`.
    pub(crate) fn build_box_skin(&mut self, id: NodeId, outer: &'static str, inner: &'static str) {
        let mark = self.stack(&[]);
        self.set_classes(mark, &[inner]);
        self.n_mut(mark).internal = true;
        self.n_mut(mark).mouse_transparent = false;
        let b = self.stack(&[mark]);
        self.set_classes(b, &[outer]);
        self.n_mut(b).internal = true;
        self.n_mut(mark).internal = true;
        self.add(id, b);
        self.n_mut(b).mouse_transparent = false;
    }

    fn box_of(&self, id: NodeId) -> Option<NodeId> {
        self.n(id).children.iter().copied().find(|c| self.n(*c).internal)
    }

    pub(crate) fn clean_text(&self, id: NodeId) -> String {
        match &self.n(id).kind {
            Kind::Labeled(l) => mnemonic_clean(&l.text, l.mnemonic_parsing && l.kind != LabeledKind::Label),
            _ => String::new(),
        }
    }

    fn labeled_alignment(&self, id: NodeId) -> Pos {
        let n = self.n(id);
        n.style.alignment.unwrap_or(match &n.kind {
            Kind::Labeled(l) => match l.kind {
                LabeledKind::Button | LabeledKind::Toggle => Pos::Center,
                _ => Pos::CenterLeft,
            },
            _ => Pos::CenterLeft,
        })
    }

    fn ignore_text(&self, id: NodeId) -> bool {
        let n = self.n(id);
        self.clean_text(id).is_empty() || n.style.content_display == ContentDisplay::GraphicOnly
    }

    fn graphic_of(&self, id: NodeId) -> Option<NodeId> {
        match &self.n(id).kind {
            Kind::Labeled(l) => l.graphic.filter(|g| self.exists(*g)),
            _ => None,
        }
    }

    fn ignore_graphic(&self, id: NodeId) -> bool {
        self.graphic_of(id).is_none() || self.n(id).style.content_display == ContentDisplay::TextOnly
    }

    fn label_padding(&self, id: NodeId) -> Insets {
        let p = self.n(id).style.label_padding;
        Insets::new(self.snap_size(id, p.top), self.snap_size(id, p.right), self.snap_size(id, p.bottom), self.snap_size(id, p.left))
    }

    fn text_height_for(&self, id: NodeId, s: &str, wrap: f64) -> f64 {
        let n = self.n(id);
        let s = s.strip_suffix('\n').unwrap_or(s);
        text::layout_cached(&n.style.font, s, wrap.max(0.0), n.style.line_spacing, true).height
    }

    fn graphic_pref(&mut self, g: NodeId, width: f64, dim: Dim) -> f64 {
        match dim {
            Dim::Width => bounded(self.min_width(g, -1.0), self.pref_width(g, -1.0), self.max_width(g, -1.0)),
            Dim::Height => bounded(self.min_height(g, width), self.pref_height(g, width), self.max_height(g, width)),
        }
    }

    pub(crate) fn compute_labeled(&mut self, id: NodeId, which: usize, dim: Dim, arg: f64) -> f64 {
        let insets = self.snapped_insets(id);
        let is_box = matches!(&self.n(id).kind, Kind::Labeled(l) if matches!(l.kind, LabeledKind::Check | LabeledKind::Radio));
        let Some(b) = self.box_of(id).filter(|_| is_box) else {
            return self.compute_labeled_core(id, which, dim, arg);
        };
        match (which, dim) {
            (0, Dim::Width) => self.compute_labeled_core(id, which, dim, arg) + { let v = self.min_width(b, -1.0); self.snap_size(id, v) },
            (1, Dim::Width) => self.compute_labeled_core(id, which, dim, arg) + { let v = self.pref_width(b, -1.0); self.snap_size(id, v) },
            (0, Dim::Height) => {
                let w = self.min_width(b, -1.0);
                let inner = self.compute_labeled_core(id, 0, Dim::Height, arg - w);
                inner.max(insets.top + self.min_height(b, -1.0) + insets.bottom)
            }
            _ => {
                let w = self.pref_width(b, -1.0);
                let inner = self.compute_labeled_core(id, 1, Dim::Height, arg - w);
                inner.max(insets.top + self.pref_height(b, -1.0) + insets.bottom)
            }
        }
    }

    fn compute_labeled_core(&mut self, id: NodeId, which: usize, dim: Dim, arg: f64) -> f64 {
        let insets = self.snapped_insets(id);
        let style = self.n(id).style.clone();
        let cd = style.content_display;
        let gap = style.graphic_text_gap;
        let s = self.clean_text(id);
        let ignore_text = self.ignore_text(id);
        let g = self.graphic_of(id).filter(|_| !self.ignore_graphic(id));
        let lp = if ignore_text { Insets::EMPTY } else { self.label_padding(id) };
        match (which, dim) {
            (1, Dim::Width) => {
                let tx = if ignore_text || s.is_empty() { 0.0 } else { text::layout_cached(&style.font, &s, 0.0, 0.0, true).width };
                let content = match g {
                    None => tx,
                    Some(g) => {
                        let gw = self.graphic_pref(g, -1.0, Dim::Width);
                        if ignore_text {
                            gw
                        } else if matches!(cd, ContentDisplay::Left | ContentDisplay::Right) {
                            tx + gap + gw
                        } else {
                            tx.max(gw)
                        }
                    }
                };
                content + insets.horizontal() + lp.horizontal()
            }
            (1, Dim::Height) => {
                let mut width = arg - insets.horizontal();
                let mut padding = insets.vertical();
                if !ignore_text {
                    width -= lp.horizontal();
                    padding += lp.vertical();
                }
                let mut txw = width;
                if let Some(g) = g {
                    if matches!(cd, ContentDisplay::Left | ContentDisplay::Right) {
                        txw -= self.pref_width(g, -1.0) + gap;
                    }
                }
                let th = self.text_height_for(id, &s, if style.wrap_text { txw } else { 0.0 });
                let h = match g {
                    None => th,
                    Some(g) => {
                        let gh = self.graphic_pref(g, width, Dim::Height);
                        if ignore_text {
                            gh
                        } else if matches!(cd, ContentDisplay::Top | ContentDisplay::Bottom) {
                            gh + gap + th
                        } else {
                            th.max(gh)
                        }
                    }
                };
                h + padding
            }
            (0, Dim::Width) => {
                let mut min_text = 0.0;
                // a button's short label is never cut to "...": the button keeps room for all of it
                let whole = s.chars().count() <= 32
                    && !style.wrap_text
                    && matches!(&self.n(id).kind, Kind::Labeled(l) if matches!(l.kind, LabeledKind::Button | LabeledKind::Toggle | LabeledKind::Hyperlink));
                if !s.is_empty() {
                    if whole {
                        min_text = text::layout_cached(&style.font, &s, 0.0, 0.0, true).width;
                    } else if style.overrun == Overrun::Clip {
                        let first: String = s.chars().take(1).collect();
                        min_text = text::width(&style.font, &first);
                    } else {
                        min_text = text::width(&style.font, &s).min(text::width(&style.font, "..."));
                    }
                }
                let content = match g {
                    None => min_text,
                    Some(g) => {
                        let gm = self.min_width(g, -1.0);
                        if ignore_text {
                            gm
                        } else if matches!(cd, ContentDisplay::Left | ContentDisplay::Right) {
                            min_text + gm + gap
                        } else {
                            min_text.max(gm)
                        }
                    }
                };
                let mut padding = insets.horizontal();
                if !ignore_text {
                    padding += lp.horizontal();
                }
                content + padding
            }
            (0, Dim::Height) => {
                let first = s.split('\n').next().unwrap_or("");
                // an empty text has no glyph run to centre: its minimum is the plain logical line (measured: Geist Medium 14 px gives
                // 18.2 not 18, which makes a 9 + 9 padded icon-only button 39 high, not 38)
                let th = if first.is_empty() {
                    text::layout_mode(&style.font, "", 0.0, 0.0, false).height
                } else {
                    self.text_height_for(id, first, 0.0)
                };
                let h = match g {
                    None => th,
                    Some(g) => {
                        let gm = self.min_height(g, arg);
                        if matches!(cd, ContentDisplay::Top | ContentDisplay::Bottom) {
                            gm + gap + th
                        } else {
                            th.max(gm)
                        }
                    }
                };
                let mut padding = insets.vertical();
                if !ignore_text {
                    padding += lp.top - lp.bottom;
                }
                h + padding
            }
            _ => 0.0,
        }
    }

    pub(crate) fn labeled_baseline(&mut self, id: NodeId) -> f64 {
        let insets = self.snapped_insets(id);
        let style = self.n(id).style.clone();
        let ascent = text::layout_cached(&style.font, &self.clean_text(id), 0.0, style.line_spacing, true).ascent;
        let mut h = ascent;
        if let Some(g) = self.graphic_of(id).filter(|_| !self.ignore_graphic(id)) {
            let gh = self.pref_height(g, -1.0);
            let th = text::layout_cached(&style.font, &self.clean_text(id), 0.0, 0.0, true).height;
            match style.content_display {
                ContentDisplay::Top => h = gh + style.graphic_text_gap + ascent,
                ContentDisplay::Left | ContentDisplay::Right if gh > th => h = ascent + (gh - th) / 2.0,
                _ => {}
            }
        }
        let mut offset = insets.top + h;
        if !self.ignore_text(id) {
            offset += self.label_padding(id).top;
        }
        offset
    }

    pub(crate) fn layout_labeled(&mut self, id: NodeId) {
        let insets = self.snapped_insets(id);
        let (w, h) = (self.n(id).width, self.n(id).height);
        let (x, y) = (insets.left, insets.top);
        let (cw, ch) = (w - insets.horizontal(), h - insets.vertical());
        let align = self.labeled_alignment(id);
        let is_box = matches!(&self.n(id).kind, Kind::Labeled(l) if matches!(l.kind, LabeledKind::Check | LabeledKind::Radio));
        if !is_box {
            self.layout_label_in_area(id, x, y, cw, ch, align);
            return;
        }
        let Some(b) = self.box_of(id) else {
            self.layout_label_in_area(id, x, y, cw, ch, align);
            return;
        };
        let box_w = { let v = self.pref_width(b, -1.0); self.snap_size(id, v) };
        let box_h = { let v = self.pref_height(b, -1.0); self.snap_size(id, v) };
        let compute_w = self.pref_width(id, -1.0).max(self.min_width(id, -1.0));
        let label_w = (compute_w - box_w).min(cw - self.snap_size(id, box_w));
        let label_h = self.pref_height(id, label_w).min(ch);
        let max_h = box_h.max(label_h);
        let xo = {
            let c = label_w + box_w;
            match align.hpos() {
                HPos::Left => 0.0,
                HPos::Center => (cw - c) / 2.0,
                HPos::Right => cw - c,
            }
        } + x;
        let yo = match align.vpos() {
            VPos::Top => 0.0,
            VPos::Center | VPos::Baseline => (ch - max_h) / 2.0,
            VPos::Bottom => ch - max_h,
        } + y;
        self.layout_label_in_area(id, xo + box_w, yo, label_w, max_h, align);
        self.resize(b, box_w, box_h);
        self.position_in_area(id, b, Bounds::new(xo, yo, box_w, max_h), Insets::EMPTY, align.hpos(), align.vpos());
    }

    fn layout_label_in_area(&mut self, id: NodeId, mut x: f64, mut y: f64, mut w: f64, mut h: f64, align: Pos) {
        let style = self.n(id).style.clone();
        let cd = style.content_display;
        let gap0 = style.graphic_text_gap;
        let s = self.clean_text(id);
        let ignore_text = self.ignore_text(id);
        let ignore_graphic = self.ignore_graphic(id);
        let g = self.graphic_of(id);
        if !ignore_text {
            let lp = self.label_padding(id);
            x += lp.left;
            y += lp.top;
            w -= lp.horizontal();
            h -= lp.vertical();
        }
        let (gw, gh);
        if ignore_graphic {
            gw = 0.0;
            gh = 0.0;
        } else if ignore_text {
            let g = g.unwrap();
            if self.is_resizable(g) {
                let (rw, rh) = match self.content_bias(g) {
                    Some(Orientation::Horizontal) => {
                        let gw = { let (a, b) = (self.min_width(g, -1.0), self.max_width(g, -1.0)); bounded(a, w, b) };
                        let (a, b) = (self.min_height(g, gw), self.max_height(g, gw));
                        (gw, bounded(a, h, b))
                    }
                    Some(Orientation::Vertical) => {
                        let gh = { let (a, b) = (self.min_height(g, -1.0), self.max_height(g, -1.0)); bounded(a, h, b) };
                        let (a, b) = (self.min_width(g, gh), self.max_width(g, gh));
                        (bounded(a, w, b), gh)
                    }
                    None => {
                        let (a, b) = (self.min_width(g, -1.0), self.max_width(g, -1.0));
                        let (c, d) = (self.min_height(g, -1.0), self.max_height(g, -1.0));
                        (bounded(a, w, b), bounded(c, h, d))
                    }
                };
                self.resize(g, rw, rh);
                gw = rw;
                gh = rh;
            } else {
                let b = self.layout_bounds(g);
                gw = b.w;
                gh = b.h;
            }
        } else {
            let g = g.unwrap();
            self.autosize(g);
            let b = self.layout_bounds(g);
            gw = b.w;
            gh = b.h;
        }
        // wrapping area for the text
        // only the room is clamped: a graphic wider than it makes Java's text width negative, which pulls the graphic along
        let mut wrap_w = w.max(0.0);
        let mut wrap_h = h.max(0.0);
        if !ignore_graphic && !ignore_text {
            match cd {
                ContentDisplay::Left | ContentDisplay::Right => wrap_w = wrap_w - gw - gap0,
                ContentDisplay::Top | ContentDisplay::Bottom => wrap_h = wrap_h - gh - gap0,
                _ => {}
            }
        }
        let (tw, th, layout, clip);
        let mut shown = String::new();
        if ignore_text {
            tw = 0.0;
            th = 0.0;
            layout = text::layout_cached(&style.font, "", 0.0, 0.0, true);
            clip = false;
        } else {
            let spec = &style.font;
            let (room_w, room_h) = (wrap_w.max(0.0), wrap_h.max(0.0));
            let displayed = if style.wrap_text {
                text::clipped_wrapped(spec, &s, room_w, room_h, style.line_spacing, style.overrun)
            } else if s.contains('\n') {
                s.split('\n').map(|l| text::clipped(spec, l, room_w, style.overrun)).collect::<Vec<_>>().join("\n")
            } else {
                text::clipped(spec, &s, room_w, style.overrun)
            };
            let displayed = displayed.strip_suffix('\n').unwrap_or(&displayed).to_string();
            layout = text::layout_cached(spec, &displayed, if style.wrap_text { room_w } else { 0.0 }, style.line_spacing, true);
            shown = displayed;
            tw = self.snap_size(id, layout.width.min(wrap_w));
            th = self.snap_size(id, layout.height.min(wrap_h));
            clip = layout.height > wrap_h || layout.width > wrap_w;
        }
        let gap = if ignore_text || ignore_graphic { 0.0 } else { gap0 };
        let mut cw = gw.max(tw);
        let mut ch = gh.max(th);
        match cd {
            ContentDisplay::Top | ContentDisplay::Bottom => ch = gh + gap + th,
            ContentDisplay::Left | ContentDisplay::Right => cw = gw + gap + tw,
            _ => {}
        }
        let cx = match align.hpos() {
            HPos::Left => x,
            HPos::Right => x + (w - cw),
            HPos::Center => x + (w - cw) / 2.0,
        };
        let cy = match align.vpos() {
            VPos::Top => y,
            VPos::Bottom => y + (h - ch),
            _ => y + (h - ch) / 2.0,
        };
        let (mut gx, mut gy, mut tx, mut ty) = (cx, cy, cx, cy);
        if !ignore_graphic && !ignore_text {
            match cd {
                ContentDisplay::Top => {
                    gx = cx + (cw - gw) / 2.0;
                    tx = cx + (cw - tw) / 2.0;
                    gy = cy;
                    ty = gy + gh + gap;
                }
                ContentDisplay::Right => {
                    tx = cx;
                    gx = tx + tw + gap;
                    gy = cy + (ch - gh) / 2.0;
                    ty = cy + (ch - th) / 2.0;
                }
                ContentDisplay::Bottom => {
                    gx = cx + (cw - gw) / 2.0;
                    tx = cx + (cw - tw) / 2.0;
                    ty = cy;
                    gy = ty + th + gap;
                }
                ContentDisplay::Left => {
                    gx = cx;
                    tx = gx + gw + gap;
                    gy = cy + (ch - gh) / 2.0;
                    ty = cy + (ch - th) / 2.0;
                }
                _ => {
                    gx = cx + (cw - gw) / 2.0;
                    tx = cx + (cw - tw) / 2.0;
                    gy = cy + (ch - gh) / 2.0;
                    ty = cy + (ch - th) / 2.0;
                }
            }
        }
        let (sx, sy) = (self.snap_pos(id, tx), self.snap_pos(id, ty));
        if let Some(g) = g.filter(|_| !ignore_graphic) {
            let (gx, gy) = (self.snap_pos(id, gx), self.snap_pos(id, gy));
            self.relocate(g, gx, gy);
        }
        self.set_data(id, LabelLayout { layout, x: sx, y: sy, w: tw, h: th, clip, wrap_w, wrap_h, shown });
        self.request_paint(id);
    }

    // ---- dispatch to the controls ----

    pub(crate) fn compute_control(&mut self, id: NodeId, which: usize, dim: Dim, arg: f64) -> f64 {
        let kind = match &self.n(id).kind {
            Kind::Labeled(_) => 0,
            Kind::Scroll(_) => 1,
            Kind::ScrollBar(_) => 2,
            Kind::Slider(_) => 3,
            Kind::Progress(_) => 4,
            Kind::TextInput(_) => 5,
            Kind::Combo(_) => 6,
            Kind::Tabs(_) => 7,
            Kind::Titled(_) => 8,
            Kind::Menu(_) => 9,
            Kind::List(_) => 10,
            _ => 11,
        };
        if which == 2 {
            // Labeled: max = pref; other controls decide below
            return match kind {
                0 => self.size_pref(id, dim, arg),
                1 => MAX,
                2 => self.scrollbar_max(id, dim, arg),
                3 => self.slider_max(id, dim, arg),
                4 => self.progress_max(id, dim, arg),
                5 => self.text_input_max(id, dim, arg),
                6 | 9 => self.size_pref(id, dim, arg),
                _ => MAX,
            };
        }
        match kind {
            0 => self.compute_labeled(id, which, dim, arg),
            1 => self.compute_scroll(id, which, dim, arg),
            2 => self.compute_scrollbar(id, which, dim, arg),
            3 => self.compute_slider(id, which, dim, arg),
            4 => self.compute_progress(id, which, dim, arg),
            5 => self.compute_text_input(id, which, dim, arg),
            6 => self.compute_combo(id, which, dim, arg),
            7 => self.compute_tabs(id, which, dim, arg),
            8 => self.compute_titled(id, which, dim, arg),
            9 => self.compute_menu(id, which, dim, arg),
            10 => self.compute_list(id, which, dim, arg),
            _ => 0.0,
        }
    }

    fn size_pref(&mut self, id: NodeId, dim: Dim, arg: f64) -> f64 {
        match dim {
            Dim::Width => self.pref_width(id, arg),
            Dim::Height => self.pref_height(id, arg),
        }
    }

    pub(crate) fn layout_control(&mut self, id: NodeId) {
        match &self.n(id).kind {
            Kind::Labeled(_) => self.layout_labeled(id),
            Kind::Scroll(_) => self.layout_scroll(id),
            Kind::ScrollBar(_) => self.layout_scrollbar(id),
            Kind::Slider(_) => self.layout_slider(id),
            Kind::Progress(_) => self.layout_progress(id),
            Kind::TextInput(_) => self.layout_text_input(id),
            Kind::Combo(_) => self.layout_combo(id),
            Kind::Tabs(_) => self.layout_tabs(id),
            Kind::Titled(_) => self.layout_titled(id),
            Kind::Menu(_) => self.layout_menu(id),
            Kind::List(_) => self.layout_list(id),
            _ => {}
        }
    }

    // ---- behaviour ----

    /// Default handling of an event that reached `n` unconsumed (the control's "behavior").
    pub(crate) fn behave(&mut self, n: NodeId, e: &crate::event::Event) {
        use crate::event::{EventType, KeyCode, MouseButton};
        let Some(node) = self.get(n) else { return };
        match &node.kind {
            Kind::Labeled(l) => {
                let kind = l.kind.clone();
                if kind == LabeledKind::Label {
                    return;
                }
                match e.ty {
                    EventType::MouseReleased if e.button == MouseButton::Primary && e.source == n => {
                        let inside = e.x >= 0.0 && e.y >= 0.0 && e.x <= node.width && e.y <= node.height;
                        if inside {
                            self.activate(n);
                        }
                    }
                    EventType::KeyPressed if e.key == KeyCode::Enter && e.source == n => self.activate(n),
                    EventType::KeyReleased if e.key == KeyCode::Space && e.source == n => self.activate(n),
                    _ => {}
                }
            }
            Kind::TextInput(_) => self.text_input_behave(n, e),
            Kind::Scroll(_) => self.scroll_behave(n, e),
            Kind::ScrollBar(_) => self.scrollbar_behave(n, e),
            Kind::Slider(_) => self.slider_behave(n, e),
            Kind::Combo(_) => self.combo_behave(n, e),
            Kind::Tabs(_) => self.tabs_behave(n, e),
            Kind::Titled(_) => self.titled_behave(n, e),
            Kind::Menu(_) => self.menu_behave(n, e),
            Kind::List(_) => self.list_behave(n, e),
            _ => {}
        }
    }

    fn activate(&mut self, n: NodeId) {
        let Some(Kind::Labeled(l)) = self.get(n).map(|x| &x.kind) else { return };
        let (kind, selected, group) = (l.kind.clone(), l.selected, l.toggle_group);
        match kind {
            LabeledKind::Toggle | LabeledKind::Check => {
                // a toggle in a group can't be switched off by clicking it again
                if !(selected && group.is_some()) {
                    self.set_selected(n, !selected);
                }
            }
            LabeledKind::Radio => {
                if !selected {
                    self.set_selected(n, true);
                }
            }
            LabeledKind::Hyperlink => {
                if let Some(Kind::Labeled(l)) = self.get_mut(n).map(|x| &mut x.kind) {
                    l.visited = true;
                }
            }
            _ => {}
        }
        self.fire(n);
    }

    pub(crate) fn focus_gained(&mut self, id: NodeId) {
        if matches!(self.n(id).kind, Kind::TextInput(_)) {
            self.text_input_focus(id, true);
        }
    }

    pub(crate) fn focus_lost(&mut self, id: NodeId) {
        if matches!(self.n(id).kind, Kind::TextInput(_)) {
            self.text_input_focus(id, false);
        }
    }
}
