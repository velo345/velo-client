//! `TextFlow`: one paragraph made of its children (PrismTextLayout). Words wrap across `Text` boundaries, every line
//! has one baseline under the tallest run, lines are `lineSpacing` apart. A `Text` in a flow keeps its pieces and
//! paints them where the paragraph put them; other children sit on the baseline like a word.

use std::rc::Rc;

use crate::geom::Bounds;
use crate::node::TextAlignment;
use crate::layout::Dim;
use crate::node::{Kind, NodeId};
use crate::text;
use crate::ui::Ui;

/// One piece of a `Text` on one line, relative to the flow's content corner.
#[derive(Clone, Debug)]
pub struct FlowRun {
    pub x: f64,
    pub baseline: f64,
    pub text: Rc<str>,
    pub width: f64,
}

/// What a `Text` inside a flow draws, and the bounds of that (line tops to line bottoms).
#[derive(Clone, Debug)]
pub struct FlowSpan {
    pub runs: Vec<FlowRun>,
    pub bounds: Bounds,
}

struct Token {
    child: usize,
    text: Option<Rc<str>>,
    width: f64,
    /// without trailing spaces: what must fit
    visible: f64,
    ascent: f64,
    descent: f64,
    leading: f64,
    newline: bool,
}

struct Placed {
    child: usize,
    runs: Vec<FlowRun>,
    bounds: Option<Bounds>,
}

pub(crate) struct Flow {
    children: Vec<Placed>,
    pub width: f64,
    pub height: f64,
}

impl Ui {
    fn flow_measure(&self, id: NodeId, s: &str) -> f64 {
        let n = self.n(id);
        text::layout_cached(&n.style.font, s, 0.0, 0.0, false).lines.first().map_or(0.0, |l| l.full_width)
    }

    /// Breaks the managed children into lines no wider than `wrap` (`0` = only at newlines).
    pub(crate) fn flow_paragraph(&mut self, flow: NodeId, wrap: f64) -> Flow {
        let kids = self.managed_children(flow);
        let spacing = self.n(flow).style.line_spacing;
        let align = self.n(flow).style.text_alignment;
        let mut tokens: Vec<Token> = Vec::new();
        for (index, &k) in kids.iter().enumerate() {
            if let Kind::Text(t) = &self.n(k).kind {
                let s = t.text.clone();
                let n = self.n(k);
                let face = text::face(&n.style.font);
                let size = n.style.font.size as f32;
                let (ascent, height) = face.logical_metrics(size);
                let (ascent, descent, leading) = (ascent as f64, (height - ascent) as f64, face.leading_logical(size) as f64);
                // words with their trailing spaces; newlines on their own
                let mut rest: &str = &s;
                while !rest.is_empty() {
                    let newline = rest.starts_with('\n');
                    let end = if newline {
                        1
                    } else {
                        let line = rest.find('\n').unwrap_or(rest.len());
                        let word = rest[..line].find(' ').unwrap_or(line);
                        let spaces = rest[word..line].find(|c| c != ' ').map_or(line - word, |p| p);
                        (word + spaces).max(1)
                    };
                    let piece = &rest[..end];
                    rest = &rest[end..];
                    let (width, visible) = if newline { (0.0, 0.0) } else { (self.flow_measure(k, piece), self.flow_measure(k, piece.trim_end_matches(' '))) };
                    tokens.push(Token { child: index, text: Some(piece.into()), width, visible, ascent, descent, leading, newline });
                }
            } else {
                let w = self.pref_width(k, -1.0);
                let h = self.pref_height(k, w);
                let w = self.bounded_width_of(k, w);
                let ascent = self.baseline_offset(k).unwrap_or(h);
                tokens.push(Token { child: index, text: None, width: w, visible: w, ascent, descent: h - ascent, leading: 0.0, newline: false });
            }
        }
        // a word longer than the whole line breaks between characters
        if wrap > 0.0 {
            let mut at = 0;
            while at < tokens.len() {
                if tokens[at].visible > wrap {
                    if let Some(s) = tokens[at].text.clone() {
                        let k = kids[tokens[at].child];
                        let mut cut = 0;
                        for (i, c) in s.char_indices() {
                            if self.flow_measure(k, &s[..i + c.len_utf8()]) > wrap && i > 0 {
                                break;
                            }
                            cut = i + c.len_utf8();
                        }
                        if cut > 0 && cut < s.len() {
                            let tail: Rc<str> = s[cut..].into();
                            let width = self.flow_measure(k, &tail);
                            let visible = self.flow_measure(k, tail.trim_end_matches(' '));
                            let t = &tokens[at];
                            let next = Token { child: t.child, text: Some(tail), width, visible, ascent: t.ascent, descent: t.descent, leading: t.leading, newline: false };
                            let head: Rc<str> = s[..cut].into();
                            tokens[at].width = self.flow_measure(k, &head);
                            tokens[at].visible = tokens[at].width;
                            tokens[at].text = Some(head);
                            tokens.insert(at + 1, next);
                        }
                    }
                }
                at += 1;
            }
        }
        let mut lines: Vec<Vec<Token>> = vec![Vec::new()];
        let mut x = 0.0;
        for t in tokens {
            if wrap > 0.0 && !t.newline && x > 0.0 && x + t.visible > wrap + 0.001 {
                lines.push(Vec::new());
                x = 0.0;
            }
            let newline = t.newline;
            x += t.width;
            lines.last_mut().unwrap().push(t);
            if newline {
                lines.push(Vec::new());
                x = 0.0;
            }
        }
        if lines.last().is_some_and(Vec::is_empty) && lines.len() > 1 {
            // a trailing newline still opens an empty line in JavaFX
        }
        let mut out = Flow { children: (0..kids.len()).map(|child| Placed { child, runs: Vec::new(), bounds: None }).collect(), width: 0.0, height: 0.0 };
        let widths: Vec<f64> = lines.iter().map(|l| l.iter().map(|t| t.width).sum()).collect();
        let widest = widths.iter().fold(0.0f64, |a, &b| a.max(b));
        let box_width = if wrap > 0.0 { wrap } else { widest };
        let mut top = 0.0;
        let count = lines.len();
        let mut previous = (0.0, 0.0, 0.0);
        for (i, line) in lines.into_iter().enumerate() {
            let (mut ascent, mut descent, mut leading) = (0.0f64, 0.0f64, 0.0f64);
            for t in &line {
                ascent = ascent.max(t.ascent);
                descent = descent.max(t.descent);
                leading = leading.max(t.leading);
            }
            if line.is_empty() {
                (ascent, descent, leading) = previous;
            }
            previous = (ascent, descent, leading);
            let height = ascent + descent + leading;
            let visible: f64 = {
                let trailing = line.last().map_or(0.0, |t| t.width - t.visible);
                widths[i] - trailing
            };
            let mut x = match align {
                TextAlignment::Center => (box_width - visible) / 2.0,
                TextAlignment::Right => box_width - visible,
                _ => 0.0,
            };
            for t in line {
                let placed = &mut out.children[t.child];
                let piece = Bounds::new(x, top, t.width, if t.text.is_some() { height } else { t.ascent + t.descent });
                let piece = if t.text.is_some() { piece } else { Bounds::new(x, top + ascent - t.ascent, t.width, t.ascent + t.descent) };
                placed.bounds = Some(placed.bounds.map_or(piece, |b| b.union(&piece)));
                if let (Some(s), false) = (&t.text, t.newline) {
                    // neighbouring words of one line stay one run
                    match placed.runs.last_mut() {
                        Some(r) if (r.baseline - (top + ascent)).abs() < 1e-9 => {
                            r.text = format!("{}{s}", r.text).into();
                            r.width += t.width;
                        }
                        _ => placed.runs.push(FlowRun { x, baseline: top + ascent, text: s.clone(), width: t.width }),
                    }
                }
                x += t.width;
            }
            out.width = out.width.max(widths[i]);
            if i + 1 < count {
                top += height + spacing;
            } else {
                top += height - leading;
            }
        }
        out.height = top;
        out
    }

    fn bounded_width_of(&mut self, k: NodeId, pref: f64) -> f64 {
        let min = self.min_width(k, -1.0);
        let max = self.max_width(k, -1.0);
        pref.min(max).max(min)
    }

    pub(crate) fn compute_text_flow(&mut self, id: NodeId, which: usize, dim: Dim, arg: f64) -> f64 {
        let i = self.insets(id);
        match dim {
            Dim::Width => {
                let natural = if which == 0 { 0.0 } else { self.flow_paragraph(id, 0.0).width };
                natural.ceil() + i.left + i.right
            }
            Dim::Height => {
                let wrap = if arg < 0.0 { 0.0 } else { (arg - i.left - i.right).max(0.001) };
                self.flow_paragraph(id, wrap).height.ceil() + i.top + i.bottom
            }
        }
    }

    pub(crate) fn layout_text_flow(&mut self, id: NodeId) {
        let i = self.insets(id);
        let width = (self.n(id).width - i.left - i.right).max(0.001);
        let flow = self.flow_paragraph(id, width);
        let kids = self.managed_children(id);
        for placed in flow.children {
            let k = kids[placed.child];
            let bounds = placed.bounds.unwrap_or(Bounds::new(0.0, 0.0, 0.0, 0.0));
            if matches!(self.n(k).kind, Kind::Text(_)) {
                if let Kind::Text(t) = &mut self.n_mut(k).kind {
                    t.flow = Some(Rc::new(FlowSpan { runs: placed.runs, bounds }));
                }
                self.request_paint(k);
                self.relocate(k, i.left + bounds.x, i.top + bounds.y);
            } else {
                self.resize(k, bounds.w, bounds.h);
                self.relocate(k, i.left + bounds.x, i.top + bounds.y);
            }
        }
    }

    /// The flow pieces of a `Text`, only while it is in a flow.
    pub(crate) fn flow_span(&self, n: &crate::node::Node) -> Option<Rc<FlowSpan>> {
        let Kind::Text(t) = &n.kind else { return None };
        let span = t.flow.clone()?;
        matches!(self.get(n.parent?)?.kind, Kind::TextFlow).then_some(span)
    }
}
