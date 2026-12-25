//! Port of `ui/glass/Glass`: frosted panels. A glass pane gets an unmanaged frost layer under its children (it draws
//! the backdrop's pre-blurred picture where the pane is) and a light edge on top.

use std::cell::Cell;
use std::rc::Rc;
use std::time::Instant;

use crate::node::{Kind, NodeId, Prop};
use crate::ui::Ui;

const KEY: &str = "velo.glass";

/// No frosted panels any more: surfaces are solid.
const FLAT: bool = true;

/// Page pieces that become glass automatically when a page is shown.
const AUTO: &[&str] = &[
    "card", "card-2", "server-card", "friend-group", "partner-card", "aside-card", "store-cat", "tile", "settings-card",
    "search-card", "news-card", "mod-table", "locker-slot", "locker-slot-active", "popover-card", "glass",
];

#[derive(Clone)]
pub struct GlassData {
    frost: NodeId,
    edge: NodeId,
    fallback: f64,
    shown_radius: Rc<Cell<f64>>,
}

/// What the frost node needs to draw itself.
#[derive(Clone)]
pub struct FrostData {
    pub radius: f64,
    pub born: Instant,
}

/// Makes `pane` glass with rounded corners of `radius` px (idempotent).
pub fn install(ui: &mut Ui, pane: NodeId, radius: f64) {
    if !ui.exists(pane) || ui.has_property(pane, KEY) {
        return;
    }
    // the 2026 look is flat: the pane only gets its class (surface and corners come from redesign.css)
    if FLAT && !ui.has_class(pane, "server-glass") {
        ui.put_property(pane, KEY, true);
        if !ui.has_class(pane, "glass-on") {
            ui.add_class(pane, "glass-on");
        }
        return;
    }
    let frost = ui.alloc(Kind::Frost(Box::new(FrostData { radius, born: Instant::now() })), "ImageView");
    ui.set_classes(frost, &["glass-frost"]);
    let edge = ui.region();
    ui.set_classes(edge, &["glass-edge"]);
    for (node, order) in [(frost, 1000.0), (edge, -1000.0)] {
        ui.set_managed(node, false);
        ui.set_mouse_transparent(node, true);
        ui.set_view_order(node, order);
        ui.n_mut(node).internal = true;
    }
    ui.set_style(edge, &edge_style(radius));
    let data = GlassData { frost, edge, fallback: radius, shown_radius: Rc::new(Cell::new(radius)) };
    ui.put_property(pane, KEY, data);
    if !ui.has_class(pane, "glass-on") {
        ui.add_class(pane, "glass-on");
    }
    ui.insert(pane, 0, frost);
    ui.add(pane, edge);
    ui.listen(pane, Prop::LayoutBounds, |ui, pane| place(ui, pane));
    place(ui, pane);
}

fn edge_style(radius: f64) -> String {
    let r = if radius.fract() == 0.0 { format!("{radius:.1}") } else { radius.to_string() };
    format!("-fx-border-radius: {r}; -fx-background-radius: {r};")
}

fn place(ui: &mut Ui, pane: NodeId) {
    let Some(data) = ui.property::<GlassData>(pane, KEY) else { return };
    let b = ui.layout_bounds(pane);
    ui.resize_relocate(data.edge, b.x, b.y, b.w, b.h);
    ui.resize_relocate(data.frost, b.x, b.y, b.w, b.h);
    // the corners follow the panel's own (CSS) radius, so the frost and the edge always match its shape
    ui.apply_css(pane);
    let own = ui.corner_radius(pane);
    let radius = if own > 0.0 { own } else { data.fallback };
    if data.shown_radius.get() != radius {
        data.shown_radius.set(radius);
        ui.set_style(data.edge, &edge_style(radius));
    }
    if let Some(Kind::Frost(f)) = ui.get_mut(data.frost).map(|n| &mut n.kind) {
        f.radius = radius;
    }
}

/// Re-places the frost of a glass pane now (a dropdown that has just been shown and positioned).
pub fn refresh(ui: &mut Ui, pane: NodeId) {
    place(ui, pane);
    ui.request_paint(pane);
}

pub fn is_installed(ui: &Ui, pane: NodeId) -> bool {
    ui.has_property(pane, KEY)
}

/// Panels that arrive later (lists loaded in the background) become glass too: after layout pulses the window is
/// walked again, at most every 120 ms. `page` says where to walk.
pub fn watch(ui: &mut Ui, scene_root: NodeId, page: impl Fn() -> Option<NodeId> + 'static) {
    let last = Cell::new(None::<Instant>);
    ui.listen(scene_root, Prop::LayoutPulse, move |ui, _| {
        if last.get().is_some_and(|t| t.elapsed().as_millis() < 120) {
            return;
        }
        last.set(Some(Instant::now()));
        if let Some(root) = page() {
            walk(ui, root, 0);
        }
    });
}

/// Dropdowns, context menus and tooltips never get the page's background here, so there is nothing to clear.
pub fn clear_popup_backdrops() {}

/// Turns every panel of a freshly shown page into glass, now (no frame without glass).
pub fn apply_now(ui: &mut Ui, node: NodeId) {
    walk(ui, node, 0);
}

/// Turns every panel of a freshly shown page into glass (cards, tiles, groups...).
pub fn apply_tree(ui: &mut Ui, node: NodeId) {
    ui.run_later(move |ui| walk(ui, node, 0));
}

fn walk(ui: &mut Ui, node: NodeId, depth: u32) {
    if depth > 40 {
        return;
    }
    let Some(n) = ui.get(node) else { return };
    let pane = matches!(
        n.kind,
        Kind::Pane | Kind::HBox { .. } | Kind::VBox { .. } | Kind::StackPane | Kind::Flow(_) | Kind::Grid(_) | Kind::BorderPane(_) | Kind::TextFlow | Kind::Custom(_)
    );
    let auto = pane && n.classes.iter().any(|c| AUTO.contains(&c.as_str()));
    let children = n.children.clone();
    if auto && !is_installed(ui, node) {
        ui.apply_css(node);
        let r = ui.corner_radius(node);
        install(ui, node, if r > 0.0 { r } else { 18.0 });
    }
    for c in children {
        walk(ui, c, depth + 1);
    }
}
