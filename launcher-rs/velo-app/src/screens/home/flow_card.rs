//! `ui/glass/FlowCard`: Home's glass play card, one outline that flows into a narrower tab underneath.

use std::cell::RefCell;
use velo_ui::glass::backdrop;
use velo_ui::prelude::*;

const R_BOTTOM: f64 = 18.0;
const R_FLOW: f64 = 18.0;
const INSET: f64 = R_BOTTOM + R_FLOW;
const R_TAB: f64 = 22.0;
const R_BODY: f64 = 30.0;

#[derive(Clone, Copy)]
struct Parts {
    body: NodeId,
    tab: NodeId,
    column: NodeId,
    frost: NodeId,
    clip: NodeId,
    edge: NodeId,
}

struct Layout(Parts);

impl Custom for Layout {
    fn compute_pref_width(&self, ui: &mut Ui, _id: NodeId, height: f64) -> Option<f64> {
        Some(ui.pref_width(self.0.column, height))
    }

    fn compute_pref_height(&self, ui: &mut Ui, _id: NodeId, width: f64) -> Option<f64> {
        Some(ui.pref_height(self.0.column, width))
    }

    fn compute_min_height(&self, ui: &mut Ui, _id: NodeId, width: f64) -> Option<f64> {
        Some(ui.min_height(self.0.column, width))
    }

    fn layout_children(&self, ui: &mut Ui, id: NodeId) {
        let p = self.0;
        let (w, h) = (ui.width(id), ui.height(id));
        ui.resize_relocate(p.column, 0.0, 0.0, w, h);
        ui.layout_tree(p.column);
        let main_h = ui.height(p.body);
        let outline = outline(w, h, if ui.children(p.tab).is_empty() { h } else { main_h });
        ui.edit_geometry(p.clip, |g| *g = Geometry::SvgPath { content: outline.as_str().into() });
        ui.edit_geometry(p.edge, |g| *g = Geometry::SvgPath { content: outline.as_str().into() });
        ui.relocate(p.frost, 0.0, 0.0);
        ui.set_fit_width(p.frost, w);
        ui.set_fit_height(p.frost, h);
        place_frost(ui, id, p.frost);
    }
}

thread_local! {
    static CURRENT: RefCell<Option<(NodeId, NodeId)>> = const { RefCell::new(None) };
}

/// The backdrop changed (another scene, another tint): the card on screen takes the new frost.
pub fn refresh(ui: &mut Ui) {
    if let Some((card, frost)) = CURRENT.with(|c| *c.borrow()) {
        if ui.exists(card) {
            place_frost(ui, card, frost);
        }
    }
}

fn place_frost(ui: &mut Ui, card: NodeId, frost: NodeId) {
    let backdrop = backdrop::current();
    let picture = backdrop.as_ref().and_then(|b| b.frosted());
    let (Some(backdrop), Some(picture)) = (backdrop, picture) else {
        ui.set_visible(frost, false);
        return;
    };
    if ui.width(card) <= 0.0 || ui.window_of(card).is_none() {
        ui.set_visible(frost, false);
        return;
    }
    ui.set_image(frost, Some(picture));
    let scene = ui.bounds_in_scene(card);
    let back = ui.bounds_in_scene(backdrop.node());
    let m = backdrop.mapping(ui);
    let sx = (scene.x - back.x - m[1]) / m[0] * m[3];
    let sy = (scene.y - back.y - m[2]) / m[0] * m[3];
    let view = Bounds { x: sx, y: sy, w: (scene.w / m[0] * m[3]).max(1.0), h: (scene.h / m[0] * m[3]).max(1.0) };
    ui.set_viewport(frost, Some(view));
    ui.set_visible(frost, true);
}

fn outline(w: f64, h: f64, main_h: f64) -> String {
    let i = INSET;
    let b = R_BODY;
    if main_h >= h - 1.0 {
        return format!(
            "M {b:.1} 0 H {:.1} A {b:.1} {b:.1} 0 0 1 {w:.1} {b:.1} V {:.1} A {b:.1} {b:.1} 0 0 1 {:.1} {h:.1} H {b:.1} A {b:.1} {b:.1} 0 0 1 0 {:.1} V {b:.1} A {b:.1} {b:.1} 0 0 1 {b:.1} 0 Z",
            w - b,
            h - b,
            w - b,
            h - b
        );
    }
    let mut d = format!("M {b:.1} 0 H {:.1} ", w - b);
    d += &format!("A {b:.1} {b:.1} 0 0 1 {w:.1} {b:.1} ");
    d += &format!("V {:.1} ", main_h - R_BOTTOM);
    d += &format!("A {R_BOTTOM:.1} {R_BOTTOM:.1} 0 0 1 {:.1} {main_h:.1} ", w - R_BOTTOM);
    d += &format!("A {R_FLOW:.1} {R_FLOW:.1} 0 0 0 {:.1} {:.1} ", w - i, main_h + R_FLOW);
    d += &format!("V {:.1} ", h - R_TAB);
    d += &format!("A {R_TAB:.1} {R_TAB:.1} 0 0 1 {:.1} {h:.1} ", w - i - R_TAB);
    d += &format!("H {:.1} ", i + R_TAB);
    d += &format!("A {R_TAB:.1} {R_TAB:.1} 0 0 1 {i:.1} {:.1} ", h - R_TAB);
    d += &format!("V {:.1} ", main_h + R_FLOW);
    d += &format!("A {R_FLOW:.1} {R_FLOW:.1} 0 0 0 {:.1} {main_h:.1} ", i - R_FLOW);
    d += &format!("A {R_BOTTOM:.1} {R_BOTTOM:.1} 0 0 1 0 {:.1} ", main_h - R_BOTTOM);
    d += &format!("V {b:.1} ");
    d += &format!("A {b:.1} {b:.1} 0 0 1 {b:.1} 0 Z");
    d
}

/// `new FlowCard(tabContent, main...)`.
pub fn create(ui: &mut Ui, tab_content: NodeId, main: &[NodeId]) -> NodeId {
    let body = ui.vbox(10.0, main);
    ui.set_padding(body, (14.0, 14.0, 8.0, 14.0));
    let tab = ui.vbox(0.0, &[tab_content]);
    ui.set_padding(tab, (6.0, INSET + 8.0, 12.0, INSET + 8.0));
    let column = ui.vbox(0.0, &[body, tab]);
    let frost = ui.image_view(None);
    ui.set_managed(frost, false);
    ui.set_mouse_transparent(frost, true);
    ui.set_smooth(frost, true);
    let clip = ui.svg_path("");
    ui.set_clip(frost, Some(clip));
    let edge = ui.svg_path("");
    ui.set_managed(edge, false);
    ui.set_mouse_transparent(edge, true);
    ui.set_shape_fill(edge, Some(Rgba::TRANSPARENT.into()));
    ui.set_stroke(edge, Some(Rgba::WHITE.with_alpha(0.14).into()));
    ui.set_stroke_width(edge, 1.0);
    ui.add_class(edge, "flow-card-edge");
    let card = ui.custom("FlowCard", Layout(Parts { body, tab, column, frost, clip, edge }), &[frost, column, edge]);
    ui.add_class(card, "flow-card");
    CURRENT.with(|c| *c.borrow_mut() = Some((card, frost)));
    card
}
