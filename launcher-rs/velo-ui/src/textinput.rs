//! TextField, PasswordField and TextArea: editing, selection, caret, clipboard and scrolling
//! (`TextInputControl`, `TextFieldSkin`, `TextAreaSkin`).

use std::rc::Rc;

use crate::event::{Event, EventType, KeyCode, MouseButton};
use crate::geom::*;
use crate::layout::Dim;
use crate::node::*;
use crate::text;
use crate::ui::Ui;

/// Where the text of an input is drawn (computed on demand from the node's size and scroll).
pub(crate) struct TiGeom {
    pub layout: Rc<text::Layout>,
    /// The text layout's top-left in node coordinates (scrolled).
    pub x: f64,
    pub y: f64,
    pub inner: Bounds,
    pub display: String,
}

impl TextInputData {
    /// (vertical bar width, horizontal bar height) the viewport hints add; plus the scroll pane's padding.
    fn children_bar_breadth(&self, ui: &mut Ui, id: NodeId) -> (f64, f64) {
        let vsb = ui.n(id).children.last().copied();
        let width = match vsb {
            Some(b) if matches!(ui.n(b).kind, Kind::ScrollBar(_)) => ui.pref_width(b, -1.0),
            _ => 0.0,
        };
        // the horizontal bar is as thick as its padding (its buttons are empty)
        let height = match vsb {
            Some(b) if matches!(ui.n(b).kind, Kind::ScrollBar(_)) => ui.snapped_insets(b).vertical(),
            _ => 0.0,
        };
        (width + 2.0, height + 2.0)
    }
}

impl Ui {
    fn new_input(&mut self, text: &str, multiline: bool, password: bool, class: &'static str, type_name: &'static str) -> NodeId {
        let data = TextInputData {
            text: text.to_string(),
            caret: text.len(),
            anchor: text.len(),
            prompt: "".into(),
            multiline,
            password,
            editable: true,
            wrap: false,
            pref_column_count: if multiline { 40 } else { 12 },
            pref_row_count: 10,
            scroll_x: 0.0,
            scroll_y: 0.0,
            undo: Vec::new(),
            redo: Vec::new(),
            preedit: String::new(),
            filter: None,
            content: NodeId::NONE,
        };
        let id = self.alloc(Kind::TextInput(Box::new(data)), type_name);
        let n = self.n_mut(id);
        n.classes = vec!["text-input".into(), class.into()];
        if password {
            n.classes = vec!["text-input".into(), "text-field".into(), "password-field".into()];
        }
        n.focus_traversable = true;
        self.set_pseudo_bit(id, pseudo::EDITABLE, true);
        if multiline {
            let content = self.region();
            self.set_classes(content, &["content"]);
            self.n_mut(content).internal = true;
            self.n_mut(content).mouse_transparent = true;
            self.add(id, content);
            let vsb = self.scroll_bar(Orientation::Vertical);
            self.n_mut(vsb).internal = true;
            self.n_mut(vsb).visible = false;
            self.add(id, vsb);
            if let Kind::TextInput(t) = &mut self.n_mut(id).kind {
                t.content = content;
            }
        }
        id
    }

    /// `new TextField(text)`
    pub fn text_field(&mut self, text: &str) -> NodeId {
        self.new_input(text, false, false, "text-field", "TextField")
    }

    /// `new PasswordField()`
    pub fn password_field(&mut self) -> NodeId {
        self.new_input("", false, true, "password-field", "PasswordField")
    }

    /// `new TextArea(text)`
    pub fn text_area(&mut self, text: &str) -> NodeId {
        self.new_input(text, true, false, "text-area", "TextArea")
    }

    fn ti(&self, id: NodeId) -> Option<&TextInputData> {
        match &self.get(id)?.kind {
            Kind::TextInput(t) => Some(t),
            _ => None,
        }
    }

    fn ti_mut(&mut self, id: NodeId) -> Option<&mut TextInputData> {
        match &mut self.get_mut(id)?.kind {
            Kind::TextInput(t) => Some(t),
            _ => None,
        }
    }

    /// `getPromptText()` (None for anything that is not a text input)
    pub fn prompt_text(&self, id: NodeId) -> Option<String> {
        match &self.get(id)?.kind {
            Kind::TextInput(t) => Some(t.prompt.to_string()),
            _ => None,
        }
    }

    pub fn set_prompt_text(&mut self, id: NodeId, text: &str) {
        if let Some(t) = self.ti_mut(id) {
            t.prompt = text.into();
        }
        self.request_paint(id);
    }
    pub fn set_editable(&mut self, id: NodeId, on: bool) {
        if let Some(t) = self.ti_mut(id) {
            t.editable = on;
        }
        self.set_pseudo_bit(id, pseudo::EDITABLE, on);
    }
    pub fn set_pref_column_count(&mut self, id: NodeId, n: u32) {
        if let Some(t) = self.ti_mut(id) {
            t.pref_column_count = n;
        }
        self.request_layout(id);
    }
    pub fn set_pref_row_count(&mut self, id: NodeId, n: u32) {
        if let Some(t) = self.ti_mut(id) {
            t.pref_row_count = n;
        }
        self.request_layout(id);
    }
    /// A `TextFormatter` filter: return false to reject the new text.
    pub fn set_text_filter(&mut self, id: NodeId, f: impl Fn(&str) -> bool + 'static) {
        if let Some(t) = self.ti_mut(id) {
            t.filter = Some(Rc::new(f));
        }
    }
    pub fn caret_position(&self, id: NodeId) -> usize {
        self.ti(id).map_or(0, |t| t.text[..t.caret].chars().count())
    }
    pub fn selected_text(&self, id: NodeId) -> String {
        self.ti(id).map_or(String::new(), |t| t.text[t.caret.min(t.anchor)..t.caret.max(t.anchor)].to_string())
    }
    pub fn select_all(&mut self, id: NodeId) {
        if let Some(t) = self.ti_mut(id) {
            t.anchor = 0;
            t.caret = t.text.len();
        }
        self.request_paint(id);
    }
    pub fn select_range(&mut self, id: NodeId, anchor: usize, caret: usize) {
        if let Some(t) = self.ti_mut(id) {
            let byte = |chars: usize| t.text.char_indices().nth(chars).map_or(t.text.len(), |c| c.0);
            t.anchor = byte(anchor);
            t.caret = byte(caret);
        }
        self.request_paint(id);
    }
    pub fn position_caret(&mut self, id: NodeId, chars: usize) {
        self.select_range(id, chars, chars);
    }
    pub fn clear_text(&mut self, id: NodeId) {
        self.set_input_text(id, "");
    }

    pub(crate) fn set_input_text(&mut self, id: NodeId, text: &str) {
        let Some(t) = self.ti_mut(id) else { return };
        if t.text == text {
            return;
        }
        t.text = text.to_string();
        t.caret = t.caret.min(text.len());
        while !text.is_char_boundary(t.caret) {
            t.caret -= 1;
        }
        t.anchor = t.caret;
        t.undo.clear();
        t.redo.clear();
        // like JavaFX, replacing the whole text puts the caret at the end
        t.caret = t.text.len();
        t.anchor = t.caret;
        self.after_edit(id);
    }

    fn after_edit(&mut self, id: NodeId) {
        self.request_layout(id);
        self.reveal_caret(id);
        self.notify(id, Prop::Text);
        self.request_paint(id);
    }

    // ---- sizes ----

    fn char_w(&self, id: NodeId) -> f64 {
        text::width(&self.n(id).style.font, "W")
    }

    pub(crate) fn compute_text_input(&mut self, id: NodeId, which: usize, dim: Dim, arg: f64) -> f64 {
        let t = self.ti(id).unwrap().clone();
        let i = self.snapped_insets(id);
        let font = self.n(id).style.font.clone();
        if !t.multiline {
            return match dim {
                Dim::Width => {
                    if which == 0 {
                        i.horizontal()
                    } else {
                        t.pref_column_count as f64 * self.char_w(id) + i.horizontal()
                    }
                }
                Dim::Height => i.vertical() + text::layout_cached(&font, &t.text, 0.0, 0.0, true).height,
            };
        }
        // TextAreaSkin: a ScrollPane (1 px padding) around the content; like every SkinBase the preferred size leaves
        // the control's own insets out, the minimum keeps them
        let c = self.content_insets(id);
        let line = text::layout_mode(&font, "", 0.0, 0.0, false).line_height;
        let char_w = self.char_w(id);
        let bars = t.children_bar_breadth(self, id);
        match (dim, which) {
            (Dim::Width, 0) => i.horizontal() + char_w + c.horizontal() + bars.0,
            (Dim::Width, _) => t.pref_column_count as f64 * char_w + c.horizontal() + bars.0,
            (Dim::Height, 0) => i.vertical() + line + c.vertical() + bars.1,
            (Dim::Height, _) => t.pref_row_count as f64 * line + c.vertical() + bars.1,
        }
    }

    pub(crate) fn text_input_max(&mut self, id: NodeId, dim: Dim, arg: f64) -> f64 {
        let multiline = self.ti(id).is_some_and(|t| t.multiline);
        match dim {
            Dim::Width => MAX,
            Dim::Height if multiline => MAX,
            Dim::Height => self.pref_height(id, arg),
        }
    }

    pub(crate) fn text_input_baseline(&mut self, id: NodeId) -> f64 {
        let i = self.snapped_insets(id);
        let t = self.ti(id).unwrap().clone();
        let font = self.n(id).style.font.clone();
        let l = text::layout_cached(&font, &t.text, 0.0, 0.0, true);
        if t.multiline {
            let c = self.content_insets(id);
            return i.top + 1.0 + c.top + l.ascent;
        }
        // the field centres its text in the content area (`-fx-alignment`)
        let inner_h = self.n(id).height - i.vertical();
        let align = self.n(id).style.alignment.unwrap_or(Pos::CenterLeft);
        let y = match align.vpos() {
            VPos::Top => 0.0,
            VPos::Bottom => inner_h - l.height,
            _ => (inner_h - l.height) / 2.0,
        };
        i.top + y.max(0.0) + l.ascent
    }

    /// Padding of the TextArea's inner `.content` region.
    fn content_insets(&self, id: NodeId) -> Insets {
        match self.ti(id).map(|t| t.content) {
            Some(c) if self.get(c).is_some() => {
                let p = self.n(c).style.padding;
                Insets::new(self.snap_space(id, p.top), self.snap_space(id, p.right), self.snap_space(id, p.bottom), self.snap_space(id, p.left))
            }
            _ => Insets::EMPTY,
        }
    }

    pub(crate) fn layout_text_input(&mut self, id: NodeId) {
        let Some(t) = self.ti(id).cloned() else { return };
        if t.multiline {
            let i = self.snapped_insets(id);
            let c = t.content;
            if self.get(c).is_some() {
                self.resize_relocate(c, i.left, i.top, (self.n(id).width - i.horizontal()).max(0.0), (self.n(id).height - i.vertical()).max(0.0));
            }
            self.layout_text_area_bar(id);
        }
        self.reveal_caret(id);
    }

    fn layout_text_area_bar(&mut self, id: NodeId) {
        let t = self.ti(id).unwrap().clone();
        let i = self.snapped_insets(id);
        let Some(&vsb) = self.n(id).children.last() else { return };
        let g = self.geom(id);
        let view_h = self.n(id).height - i.vertical();
        let content_h = g.layout.height + self.content_insets(id).vertical();
        let show = content_h > view_h && matches!(self.n(vsb).kind, Kind::ScrollBar(_));
        self.n_mut(vsb).visible = show;
        if show {
            let bw = { let v = self.pref_width(vsb, -1.0); self.snap_size(id, v) };
            self.resize_relocate(vsb, i.left + self.n(id).width - i.horizontal() - bw, i.top, bw, view_h);
            let max = (content_h - view_h).max(0.0);
            self.set_scroll_bar_range(vsb, 0.0, max, view_h / content_h * max.max(1.0));
            self.set_scroll_bar_value(vsb, t.scroll_y.clamp(0.0, max));
        } else if let Some(tt) = self.ti_mut(id) {
            tt.scroll_y = 0.0;
        }
    }

    /// The scroll bar of a TextArea moved.
    pub(crate) fn text_scrolled(&mut self, input: NodeId, bar: NodeId) {
        let v = self.scroll_bar_value(bar);
        if let Some(t) = self.ti_mut(input) {
            t.scroll_y = v;
        }
        self.request_paint(input);
    }

    // ---- geometry of the text ----

    fn display_of(&self, t: &TextInputData) -> String {
        if t.password {
            "\u{25cf}".repeat(t.text.chars().count())
        } else {
            t.text.clone()
        }
    }

    pub(crate) fn geom(&self, id: NodeId) -> TiGeom {
        let n = self.n(id);
        let t = self.ti(id).unwrap();
        let display = self.display_of(t);
        let font = &n.style.font;
        let i = self.snapped_insets(id);
        if !t.multiline {
            let layout = text::layout_cached(font, &display, 0.0, 0.0, true);
            let inner = Bounds::new(i.left, i.top, (n.width - i.horizontal()).max(0.0), (n.height - i.vertical()).max(0.0));
            let align = n.style.alignment.unwrap_or(Pos::CenterLeft);
            let y = match align.vpos() {
                VPos::Top => inner.y,
                VPos::Bottom => inner.y + inner.h - layout.height,
                _ => inner.y + (inner.h - layout.height) / 2.0,
            };
            let x = match align.hpos() {
                HPos::Left => inner.x - t.scroll_x,
                HPos::Center => inner.x + ((inner.w - layout.width) / 2.0).max(0.0) - t.scroll_x,
                HPos::Right => inner.x + (inner.w - layout.width).max(0.0) - t.scroll_x,
            };
            return TiGeom { layout, x, y, inner, display };
        }
        let c = self.content_insets(id);
        let bar_w = match n.children.last() {
            Some(&b) if matches!(self.n(b).kind, Kind::ScrollBar(_)) && self.n(b).visible => self.n(b).width,
            _ => 0.0,
        };
        let inner = Bounds::new(
            i.left + 1.0 + c.left,
            i.top + 1.0 + c.top,
            (n.width - i.horizontal() - 2.0 - c.horizontal() - bar_w).max(0.0),
            (n.height - i.vertical() - 2.0 - c.vertical()).max(0.0),
        );
        let wrap = if t.wrap { inner.w } else { 0.0 };
        let layout = text::layout_cached(font, &display, wrap, 0.0, true);
        TiGeom { layout, x: inner.x - t.scroll_x, y: inner.y - t.scroll_y, inner, display }
    }

    /// (line index, x within the line) of a byte offset.
    fn locate(layout: &text::Layout, byte: usize) -> (usize, f64) {
        for (li, line) in layout.lines.iter().enumerate() {
            let last = li + 1 == layout.lines.len();
            if byte < line.end || last || (byte == line.end && !last && layout.lines[li + 1].start != line.end) {
                if byte <= line.start && !line.glyphs.is_empty() {
                    return (li, 0.0);
                }
                for g in &line.glyphs {
                    if g.byte >= byte {
                        return (li, g.x as f64);
                    }
                }
                return (li, line.full_width);
            }
        }
        (0, 0.0)
    }

    /// Caret position and line height in node coordinates.
    pub(crate) fn caret_rect(&self, id: NodeId) -> (f64, f64, f64) {
        let g = self.geom(id);
        let t = self.ti(id).unwrap();
        // password text is made of one bullet per character
        let byte = if t.password { t.text[..t.caret].chars().count() * '\u{25cf}'.len_utf8() } else { t.caret };
        let (line, x) = Ui::locate(&g.layout, byte);
        (g.x + x, g.y + g.layout.baseline(line) - g.layout.ascent, g.layout.line_height)
    }

    fn reveal_caret(&mut self, id: NodeId) {
        let Some(t) = self.ti(id).cloned() else { return };
        if self.get(id).is_none() || self.n(id).width <= 0.0 {
            return;
        }
        let g = self.geom(id);
        let (cx, cy, lh) = self.caret_rect(id);
        let scroll_x = t.scroll_x;
        let scroll_y = t.scroll_y;
        let (mut nx, mut ny) = (scroll_x, scroll_y);
        if !t.multiline {
            if g.layout.width <= g.inner.w {
                nx = 0.0;
            } else {
                if cx > g.inner.x + g.inner.w {
                    nx += cx - (g.inner.x + g.inner.w);
                }
                if cx < g.inner.x {
                    nx -= g.inner.x - cx;
                }
                nx = nx.clamp(0.0, (g.layout.width - g.inner.w + 1.0).max(0.0));
            }
        } else {
            if cy + lh > g.inner.y + g.inner.h {
                ny += cy + lh - (g.inner.y + g.inner.h);
            }
            if cy < g.inner.y {
                ny -= g.inner.y - cy;
            }
            ny = ny.max(0.0);
            if !t.wrap && g.layout.width > g.inner.w {
                if cx > g.inner.x + g.inner.w {
                    nx += cx - (g.inner.x + g.inner.w);
                }
                if cx < g.inner.x {
                    nx -= g.inner.x - cx;
                }
                nx = nx.max(0.0);
            } else {
                nx = 0.0;
            }
        }
        if (nx, ny) != (scroll_x, scroll_y) {
            if let Some(tt) = self.ti_mut(id) {
                tt.scroll_x = nx;
                tt.scroll_y = ny;
            }
            if t.multiline {
                self.layout_text_area_bar(id);
            }
            self.request_paint(id);
        }
    }

    /// Byte offset under a point in node coordinates.
    fn hit(&self, id: NodeId, x: f64, y: f64) -> usize {
        let g = self.geom(id);
        let t = self.ti(id).unwrap();
        let rel_y = y - g.y;
        let step = g.layout.line_height + g.layout.spacing;
        let li = ((rel_y / step).floor().max(0.0) as usize).min(g.layout.lines.len().saturating_sub(1));
        let line = &g.layout.lines[li];
        let lx = x - g.x;
        let mut byte = line.end.min(g.display.len());
        // a line that ends in a newline: the caret goes before it
        if g.display[..byte].ends_with('\n') {
            byte -= 1;
        }
        for gl in &line.glyphs {
            if lx < gl.x as f64 + gl.advance as f64 / 2.0 {
                byte = gl.byte;
                break;
            }
        }
        if t.password {
            let chars = byte / '\u{25cf}'.len_utf8();
            return t.text.char_indices().nth(chars).map_or(t.text.len(), |c| c.0);
        }
        byte
    }

    // ---- editing ----

    fn replace(&mut self, id: NodeId, from: usize, to: usize, with: &str) -> bool {
        let Some(t) = self.ti_mut(id) else { return false };
        if !t.editable {
            return false;
        }
        let mut s = String::with_capacity(t.text.len() + with.len());
        s.push_str(&t.text[..from]);
        s.push_str(with);
        s.push_str(&t.text[to..]);
        if let Some(f) = &t.filter {
            if !f(&s) {
                return false;
            }
        }
        let before = (t.text.clone(), t.caret);
        if t.undo.last().map_or(true, |u| u.0 != before.0) {
            t.undo.push(before);
            if t.undo.len() > 200 {
                t.undo.remove(0);
            }
        }
        t.redo.clear();
        t.text = s;
        t.caret = from + with.len();
        t.anchor = t.caret;
        self.after_edit(id);
        true
    }

    /// Typed or pasted text replaces the selection.
    pub fn insert_text(&mut self, id: NodeId, s: &str) {
        let Some(t) = self.ti(id) else { return };
        let (a, b) = (t.caret.min(t.anchor), t.caret.max(t.anchor));
        let multiline = t.multiline;
        let clean: String = if multiline { s.replace("\r\n", "\n").replace('\r', "\n") } else { s.replace(['\r', '\n'], "") };
        if clean.is_empty() && a == b {
            return;
        }
        self.replace(id, a, b, &clean);
    }

    fn word_end(s: &str, from: usize, forward: bool) -> usize {
        let is_word = |c: char| c.is_alphanumeric() || c == '_';
        if forward {
            let mut at = from;
            let mut it = s[from..].char_indices().peekable();
            // skip the rest of the current word, then spaces
            while let Some(&(i, c)) = it.peek() {
                if is_word(c) {
                    at = from + i + c.len_utf8();
                    it.next();
                } else {
                    break;
                }
            }
            if at == from {
                if let Some(&(i, c)) = it.peek() {
                    if !c.is_whitespace() {
                        at = from + i + c.len_utf8();
                        it.next();
                    }
                }
            }
            while let Some(&(i, c)) = it.peek() {
                if c.is_whitespace() && c != '\n' {
                    at = from + i + c.len_utf8();
                    it.next();
                } else {
                    break;
                }
            }
            at
        } else {
            let head: Vec<(usize, char)> = s[..from].char_indices().collect();
            let mut k = head.len();
            while k > 0 && head[k - 1].1.is_whitespace() && head[k - 1].1 != '\n' {
                k -= 1;
            }
            if k > 0 && is_word(head[k - 1].1) {
                while k > 0 && is_word(head[k - 1].1) {
                    k -= 1;
                }
            } else if k > 0 {
                k -= 1;
            }
            head.get(k).map_or(if k == head.len() { from } else { 0 }, |c| c.0)
        }
    }

    fn move_caret(&mut self, id: NodeId, to: usize, extend: bool) {
        if let Some(t) = self.ti_mut(id) {
            t.caret = to;
            if !extend {
                t.anchor = to;
            }
        }
        self.reveal_caret(id);
        self.request_paint(id);
    }

    fn vertical_move(&mut self, id: NodeId, down: bool, extend: bool) {
        let g = self.geom(id);
        let (cx, cy, lh) = self.caret_rect(id);
        let y = if down { cy + lh * 1.5 } else { cy - lh * 0.5 };
        let byte = self.hit(id, cx, y);
        let t = self.ti(id).unwrap();
        let _ = g;
        let at = if !down && cy <= self.geom(id).y + 0.5 { 0 } else if down && y > self.geom(id).y + self.geom(id).layout.height { t.text.len() } else { byte };
        self.move_caret(id, at, extend);
    }

    pub(crate) fn text_input_focus(&mut self, id: NodeId, gained: bool) {
        if let Some(t) = self.ti_mut(id) {
            if !gained {
                t.preedit.clear();
            }
        }
        self.caret_epoch.set(Some(std::time::Instant::now()));
        self.request_paint(id);
    }

    pub(crate) fn text_input_behave(&mut self, id: NodeId, e: &Event) {
        let Some(t) = self.ti(id).cloned() else { return };
        let shortcut = e.mods.shortcut();
        // word and line steps: Ctrl+arrow on Windows and Linux; on macOS Option+arrow is a word, Cmd+arrow a line
        let mac = cfg!(target_os = "macos");
        let word = if mac { e.mods.alt } else { shortcut };
        let line = mac && e.mods.meta;
        match e.ty {
            EventType::MousePressed if e.button == MouseButton::Primary => {
                if self.n(id).children.iter().any(|c| matches!(self.n(*c).kind, Kind::ScrollBar(_)) && self.is_ancestor(*c, e.target)) {
                    return;
                }
                // the press is consumed below, so the generic focus-follows-press never runs for a text input
                if !self.is_disabled(id) {
                    self.request_focus(id);
                }
                let at = self.hit(id, e.x, e.y);
                if e.click_count >= 3 {
                    let (a, b) = self.line_bounds(&t.text, at, t.multiline);
                    self.select_bytes(id, a, b);
                } else if e.click_count == 2 {
                    let a = Ui::word_end(&t.text, at, false);
                    let mut b = at;
                    let is_word = |c: char| c.is_alphanumeric() || c == '_';
                    while let Some(c) = t.text[b..].chars().next().filter(|c| is_word(*c)) {
                        b += c.len_utf8();
                    }
                    let a = if t.text[a..at].chars().all(is_word) { a } else { at };
                    self.select_bytes(id, a, b.max(a));
                } else {
                    self.move_caret(id, at, e.mods.shift);
                }
                e.consume();
            }
            EventType::MouseDragged if e.button == MouseButton::Primary || e.button == MouseButton::None => {
                if self.input.press_target == Some(id) || self.input.press_target.is_some_and(|p| self.is_ancestor(id, p)) {
                    let at = self.hit(id, e.x, e.y);
                    if let Some(tt) = self.ti_mut(id) {
                        tt.caret = at;
                    }
                    self.reveal_caret(id);
                    self.request_paint(id);
                    e.consume();
                }
            }
            EventType::KeyTyped => {
                let s = &e.character;
                if s.chars().any(|c| c.is_control() && c != '\n' && c != '\t') && s != "\n" {
                    return;
                }
                if !s.is_empty() && !e.mods.ctrl && !e.mods.meta {
                    if s == "\n" && !t.multiline {
                        return;
                    }
                    self.insert_text(id, s);
                    e.consume();
                }
            }
            EventType::KeyPressed => {
                let extend = e.mods.shift;
                let (a, b) = (t.caret.min(t.anchor), t.caret.max(t.anchor));
                let has_sel = a != b;
                match e.key {
                    KeyCode::Left => {
                        let to = if line {
                            self.line_bounds(&t.text, t.caret, true).0
                        } else if has_sel && !extend && !word {
                            a
                        } else if word {
                            Ui::word_end(&t.text, t.caret, false)
                        } else {
                            t.text[..t.caret].char_indices().next_back().map_or(0, |c| c.0)
                        };
                        self.move_caret(id, to, extend);
                    }
                    KeyCode::Right => {
                        let to = if line {
                            self.line_bounds(&t.text, t.caret, true).1
                        } else if has_sel && !extend && !word {
                            b
                        } else if word {
                            Ui::word_end(&t.text, t.caret, true)
                        } else {
                            t.text[t.caret..].chars().next().map_or(t.caret, |c| t.caret + c.len_utf8())
                        };
                        self.move_caret(id, to, extend);
                    }
                    // macOS: Cmd+Up / Cmd+Down go to the start / end of the text
                    KeyCode::Up if t.multiline && line => self.move_caret(id, 0, extend),
                    KeyCode::Down if t.multiline && line => self.move_caret(id, t.text.len(), extend),
                    KeyCode::Up if t.multiline => self.vertical_move(id, false, extend),
                    KeyCode::Down if t.multiline => self.vertical_move(id, true, extend),
                    KeyCode::Home => {
                        let to = if shortcut || !t.multiline { 0 } else { self.line_bounds(&t.text, t.caret, true).0 };
                        self.move_caret(id, to, extend);
                    }
                    KeyCode::End => {
                        let to = if shortcut || !t.multiline { t.text.len() } else { self.line_bounds(&t.text, t.caret, true).1 };
                        self.move_caret(id, to, extend);
                    }
                    KeyCode::Backspace => {
                        if has_sel {
                            self.replace(id, a, b, "");
                        } else if t.caret > 0 {
                            let from = if line {
                                self.line_bounds(&t.text, t.caret, true).0.min(t.caret)
                            } else if word {
                                Ui::word_end(&t.text, t.caret, false)
                            } else {
                                t.text[..t.caret].char_indices().next_back().map_or(0, |c| c.0)
                            };
                            self.replace(id, from, t.caret, "");
                        }
                    }
                    KeyCode::Delete => {
                        if has_sel {
                            self.replace(id, a, b, "");
                        } else if t.caret < t.text.len() {
                            let to = if word { Ui::word_end(&t.text, t.caret, true) } else { t.caret + t.text[t.caret..].chars().next().map_or(0, |c| c.len_utf8()) };
                            self.replace(id, t.caret, to, "");
                        }
                    }
                    KeyCode::A if shortcut => self.select_all(id),
                    KeyCode::C if shortcut => self.copy_selection(id),
                    KeyCode::X if shortcut => {
                        self.copy_selection(id);
                        if has_sel {
                            self.replace(id, a, b, "");
                        }
                    }
                    KeyCode::V if shortcut => {
                        if let Some(s) = self.clipboard.get_string() {
                            self.insert_text(id, &s);
                        }
                    }
                    KeyCode::Z if shortcut => self.undo(id, !e.mods.shift),
                    KeyCode::Y if shortcut => self.undo(id, false),
                    KeyCode::Enter => {
                        if t.multiline && t.editable {
                            self.insert_text(id, "\n");
                        } else {
                            // TextField: ActionEvent; the key stays unconsumed so a dialog's default button also sees it
                            let w = e.window;
                            let ev = Event { ty: EventType::Action, target: id, source: id, ..e.clone() };
                            let _ = w;
                            self.dispatch_action_only(id, ev);
                            return;
                        }
                    }
                    KeyCode::Tab if t.multiline => {
                        // TextArea takes a tab character; Ctrl+Tab traverses
                        if !e.mods.ctrl {
                            self.insert_text(id, "\t");
                        } else {
                            return;
                        }
                    }
                    _ => return,
                }
                if !matches!(e.key, KeyCode::Enter) {
                    e.consume();
                }
            }
            EventType::Scroll if t.multiline => {
                let g = self.geom(id);
                let i = self.snapped_insets(id);
                let view_h = self.n(id).height - i.vertical();
                let content_h = g.layout.height + self.content_insets(id).vertical();
                let max = (content_h - view_h).max(0.0);
                if max > 0.0 {
                    let ny = (t.scroll_y - e.delta_y).clamp(0.0, max);
                    if ny != t.scroll_y {
                        if let Some(tt) = self.ti_mut(id) {
                            tt.scroll_y = ny;
                        }
                        self.layout_text_area_bar(id);
                        self.request_paint(id);
                        e.consume();
                    }
                }
            }
            _ => {}
        }
        self.caret_epoch.set(Some(std::time::Instant::now()));
    }

    fn dispatch_action_only(&mut self, id: NodeId, e: Event) {
        let found: Vec<crate::event::HandlerFn> = self.n(id).handlers.iter().filter(|h| h.ty == EventType::Action).map(|h| h.f.clone()).collect();
        for f in found {
            f(self, &e);
        }
    }

    fn line_bounds(&self, s: &str, at: usize, multiline: bool) -> (usize, usize) {
        if !multiline {
            return (0, s.len());
        }
        let start = s[..at].rfind('\n').map_or(0, |p| p + 1);
        let end = s[at..].find('\n').map_or(s.len(), |p| at + p);
        (start, end)
    }

    fn select_bytes(&mut self, id: NodeId, a: usize, b: usize) {
        if let Some(t) = self.ti_mut(id) {
            t.anchor = a;
            t.caret = b;
        }
        self.request_paint(id);
    }

    fn copy_selection(&mut self, id: NodeId) {
        let Some(t) = self.ti(id) else { return };
        if t.password {
            return;
        }
        let s = self.selected_text(id);
        if !s.is_empty() {
            self.clipboard.set_string(&s);
        }
    }

    fn undo(&mut self, id: NodeId, undo: bool) {
        let Some(t) = self.ti_mut(id) else { return };
        let step = if undo { t.undo.pop() } else { t.redo.pop() };
        let Some((s, caret)) = step else { return };
        let current = (t.text.clone(), t.caret);
        if undo {
            t.redo.push(current);
        } else {
            t.undo.push(current);
        }
        t.text = s;
        t.caret = caret.min(t.text.len());
        t.anchor = t.caret;
        self.after_edit(id);
    }

    /// The input method's pre-edit string (shown at the caret, underlined).
    pub fn set_preedit(&mut self, id: NodeId, s: &str) {
        if let Some(t) = self.ti_mut(id) {
            t.preedit = s.to_string();
        }
        self.request_paint(id);
    }

    /// Where the input method's candidate window goes (window coordinates).
    pub fn ime_cursor_area(&self, win: crate::ui::WindowId) -> Option<Bounds> {
        let id = self.focus_owner(win)?;
        self.ti(id)?;
        let (x, y, h) = self.caret_rect(id);
        let p = self.local_to_scene(id, x, y);
        Some(Bounds::new(p.x, p.y, 1.0, h))
    }
}
