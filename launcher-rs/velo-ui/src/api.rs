//! The JavaFX-like surface: constructors and setters/getters, one method per Java call (`setPrefWidth` →
//! `set_pref_width`).

use std::rc::Rc;

use crate::color::Rgba;
use crate::geom::{Bounds, HPos, Insets, Orientation, Point, Pos, Priority, VPos};
use crate::image::Image;
use crate::node::*;
use crate::style::{self, Fill};
use crate::ui::Ui;
use crate::value::{Paint, Size};

impl From<Rgba> for Paint {
    fn from(c: Rgba) -> Paint {
        Paint::Color(c)
    }
}

impl Ui {
    // ---- constructors ----

    fn make(&mut self, kind: Kind, type_name: &'static str, classes: &[&str], children: &[NodeId]) -> NodeId {
        let id = self.alloc(kind, type_name);
        self.n_mut(id).classes = classes.iter().map(|c| c.to_string()).collect();
        for c in children {
            self.add(id, *c);
        }
        id
    }

    /// `new Region()`
    pub fn region(&mut self) -> NodeId {
        self.make(Kind::Region, "Region", &[], &[])
    }
    /// `new Pane(children)`
    pub fn pane(&mut self, children: &[NodeId]) -> NodeId {
        self.make(Kind::Pane, "Pane", &[], children)
    }
    /// `new Group(children)`
    pub fn group(&mut self, children: &[NodeId]) -> NodeId {
        self.make(Kind::Group, "Group", &[], children)
    }
    /// `new HBox(spacing, children)`
    pub fn hbox(&mut self, spacing: f64, children: &[NodeId]) -> NodeId {
        let id = self.make(Kind::HBox { fill_height: true }, "HBox", &[], children);
        if spacing != 0.0 {
            self.n_mut(id).user.spacing = Some(spacing);
        }
        id
    }
    /// `new VBox(spacing, children)`
    pub fn vbox(&mut self, spacing: f64, children: &[NodeId]) -> NodeId {
        let id = self.make(Kind::VBox { fill_width: true }, "VBox", &[], children);
        if spacing != 0.0 {
            self.n_mut(id).user.spacing = Some(spacing);
        }
        id
    }
    /// `new StackPane(children)`
    pub fn stack(&mut self, children: &[NodeId]) -> NodeId {
        self.make(Kind::StackPane, "StackPane", &[], children)
    }
    /// `new FlowPane(hgap, vgap, children)`
    pub fn flow(&mut self, hgap: f64, vgap: f64, children: &[NodeId]) -> NodeId {
        let data = FlowData { orientation: Orientation::Horizontal, pref_wrap_length: 400.0, column_halignment: HPos::Left, row_valignment: VPos::Center };
        let id = self.make(Kind::Flow(Box::new(data)), "FlowPane", &[], children);
        if hgap != 0.0 {
            self.n_mut(id).user.hgap = Some(hgap);
        }
        if vgap != 0.0 {
            self.n_mut(id).user.vgap = Some(vgap);
        }
        id
    }
    /// `new GridPane()`
    pub fn grid(&mut self) -> NodeId {
        self.make(Kind::Grid(Box::new(GridData { columns: Vec::new(), rows: Vec::new(), grid_lines_visible: false })), "GridPane", &[], &[])
    }
    /// `new BorderPane()`
    pub fn border_pane(&mut self) -> NodeId {
        self.make(Kind::BorderPane(Box::default()), "BorderPane", &[], &[])
    }
    /// A custom Region/Pane subclass; `type_name` is what type selectors see.
    pub fn custom(&mut self, type_name: &'static str, behaviour: impl Custom, children: &[NodeId]) -> NodeId {
        self.make(Kind::Custom(Rc::new(behaviour)), type_name, &[], children)
    }

    fn labeled(&mut self, kind: LabeledKind, type_name: &'static str, classes: &[&str], text: &str) -> NodeId {
        let data = Labeled {
            kind,
            text: text.into(),
            graphic: None,
            default_button: false,
            cancel_button: false,
            selected: false,
            indeterminate: false,
            visited: false,
            toggle_group: None,
            mnemonic_parsing: false,
        };
        let id = self.make(Kind::Labeled(Box::new(data)), type_name, classes, &[]);
        id
    }

    /// `new Label(text)`
    pub fn label(&mut self, text: &str) -> NodeId {
        self.labeled(LabeledKind::Label, "Label", &["label"], text)
    }
    /// `new Button(text)`
    pub fn button(&mut self, text: &str) -> NodeId {
        let id = self.labeled(LabeledKind::Button, "Button", &["button"], text);
        self.init_button(id);
        id
    }
    /// `new ToggleButton(text)`
    pub fn toggle_button(&mut self, text: &str) -> NodeId {
        let id = self.labeled(LabeledKind::Toggle, "ToggleButton", &["toggle-button"], text);
        self.init_button(id);
        id
    }
    /// `new Hyperlink(text)`
    pub fn hyperlink(&mut self, text: &str) -> NodeId {
        let id = self.labeled(LabeledKind::Hyperlink, "Hyperlink", &["hyperlink"], text);
        self.init_button(id);
        id
    }
    /// `new CheckBox(text)`
    pub fn check_box(&mut self, text: &str) -> NodeId {
        let id = self.labeled(LabeledKind::Check, "CheckBox", &["check-box"], text);
        self.init_button(id);
        self.build_box_skin(id, "box", "mark");
        id
    }
    /// `new RadioButton(text)`
    pub fn radio_button(&mut self, text: &str) -> NodeId {
        let id = self.labeled(LabeledKind::Radio, "RadioButton", &["radio-button"], text);
        self.init_button(id);
        self.build_box_skin(id, "radio", "dot");
        // RadioButtonSkin: `radio.setSnapToPixel(false)`
        let radio = self.children(id).first().copied();
        if let Some(radio) = radio {
            self.set_snap_to_pixel(radio, false);
        }
        id
    }

    /// `new Text(text)` (a shape, not a control)
    pub fn text(&mut self, text: &str) -> NodeId {
        self.make(Kind::Text(Box::new(TextShape { text: text.into(), wrapping_width: 0.0, flow: None })), "Text", &[], &[])
    }
    /// `new TextFlow(children)`
    pub fn text_flow(&mut self, children: &[NodeId]) -> NodeId {
        self.make(Kind::TextFlow, "TextFlow", &[], children)
    }
    /// `new ImageView(image)`
    pub fn image_view(&mut self, image: Option<Image>) -> NodeId {
        let data = ImageData { image, fit_width: 0.0, fit_height: 0.0, preserve_ratio: false, smooth: true, viewport: None };
        self.make(Kind::Image(Box::new(data)), "ImageView", &["image-view"], &[])
    }
    /// A shape node (`new Rectangle(...)`, `new Circle(...)`, ...). Filled black without a stroke unless told otherwise.
    pub fn shape(&mut self, geometry: Geometry) -> NodeId {
        let name = match geometry {
            Geometry::Rect { .. } => "Rectangle",
            Geometry::Circle { .. } => "Circle",
            Geometry::Ellipse { .. } => "Ellipse",
            Geometry::Line { .. } => "Line",
            Geometry::SvgPath { .. } => "SVGPath",
            Geometry::Arc { .. } => "Arc",
            Geometry::Polygon { .. } => "Polygon",
            Geometry::Polyline { .. } => "Polyline",
        };
        self.make(Kind::Shape(Box::new(geometry)), name, &[], &[])
    }
    /// `new Rectangle(width, height)`
    pub fn rectangle(&mut self, width: f64, height: f64) -> NodeId {
        self.shape(Geometry::Rect { x: 0.0, y: 0.0, width, height, arc_width: 0.0, arc_height: 0.0 })
    }
    /// `new Circle(radius)`
    pub fn circle(&mut self, radius: f64) -> NodeId {
        self.shape(Geometry::Circle { cx: 0.0, cy: 0.0, radius })
    }
    /// `new Line(x1, y1, x2, y2)`
    pub fn line(&mut self, x1: f64, y1: f64, x2: f64, y2: f64) -> NodeId {
        self.shape(Geometry::Line { x1, y1, x2, y2 })
    }
    /// `new SVGPath()` with `setContent`
    pub fn svg_path(&mut self, content: &str) -> NodeId {
        self.shape(Geometry::SvgPath { content: content.into() })
    }
    /// `new Canvas(width, height)`; draw with [`Ui::set_painter`] or [`Ui::set_canvas_image`].
    pub fn canvas(&mut self, width: f64, height: f64) -> NodeId {
        self.make(Kind::Canvas(Box::new(CanvasData { width, height, painter: None, image: None })), "Canvas", &["canvas"], &[])
    }

    // ---- identity and style ----

    pub fn add_class(&mut self, id: NodeId, class: &str) {
        let Some(n) = self.get_mut(id) else { return };
        n.classes.push(class.to_string());
        self.mark_style(id);
    }
    pub fn add_classes(&mut self, id: NodeId, classes: &[&str]) {
        for c in classes {
            self.add_class(id, c);
        }
    }
    /// `getStyleClass().remove(class)` (first occurrence).
    pub fn remove_class(&mut self, id: NodeId, class: &str) {
        let Some(n) = self.get_mut(id) else { return };
        if let Some(at) = n.classes.iter().position(|c| c == class) {
            n.classes.remove(at);
            self.mark_style(id);
        }
    }
    /// Adds or removes so the class is present exactly when `on`.
    pub fn toggle_class(&mut self, id: NodeId, class: &str, on: bool) {
        let has = self.has_class(id, class);
        if on && !has {
            self.add_class(id, class);
        } else if !on && has {
            while self.has_class(id, class) {
                self.remove_class(id, class);
            }
        }
    }
    /// `getStyleClass().setAll(...)`
    pub fn set_classes(&mut self, id: NodeId, classes: &[&str]) {
        let Some(n) = self.get_mut(id) else { return };
        n.classes = classes.iter().map(|c| c.to_string()).collect();
        self.mark_style(id);
    }
    pub fn has_class(&self, id: NodeId, class: &str) -> bool {
        self.get(id).is_some_and(|n| n.classes.iter().any(|c| c == class))
    }
    pub fn classes(&self, id: NodeId) -> Vec<String> {
        self.get(id).map(|n| n.classes.clone()).unwrap_or_default()
    }
    pub fn set_id(&mut self, id: NodeId, name: &str) {
        if let Some(n) = self.get_mut(id) {
            n.id = Some(name.to_string());
            self.mark_style(id);
        }
    }
    pub fn node_id_string(&self, id: NodeId) -> Option<String> {
        self.get(id)?.id.clone()
    }
    pub fn type_name(&self, id: NodeId) -> &'static str {
        self.get(id).map_or("", |n| n.type_name)
    }
    /// Empty space: a layout node or plain text with nothing painted and nothing that reacts to the mouse.
    pub fn is_bare(&self, id: NodeId) -> bool {
        use crate::event::EventType as E;
        use crate::node::Kind as K;
        let Some(n) = self.get(id) else { return false };
        let layout = matches!(n.kind, K::Region | K::Pane | K::Group | K::HBox { .. } | K::VBox { .. } | K::StackPane | K::Flow(_) | K::Grid(_) | K::BorderPane(_) | K::Scroll(_));
        (layout || matches!(n.type_name, "Label" | "StackPane"))
            && !n.handlers.iter().any(|h| matches!(h.ty, E::MousePressed | E::MouseReleased | E::MouseClicked | E::MouseDragged))
            && n.style.background.iter().all(|f| f.paint.is_invisible())
            && n.style.border.iter().all(|b| b.paints.iter().zip(b.widths).all(|(p, w)| w <= 0.0 || p.is_invisible()))
    }
    /// `setStyle("...")`
    pub fn set_style(&mut self, id: NodeId, css: &str) {
        let Some(n) = self.get_mut(id) else { return };
        if &*n.inline == css {
            return;
        }
        n.inline = css.into();
        n.inline_decls = Rc::new(style::inline_declarations(css));
        self.mark_style(id);
    }
    pub fn style(&self, id: NodeId) -> String {
        self.get(id).map(|n| n.inline.to_string()).unwrap_or_default()
    }
    /// The resolved value of a looked-up color or any declared property at `id`.
    pub fn lookup_css(&self, id: NodeId, name: &str) -> Option<String> {
        let n = self.get(id)?;
        style::lookup(&self.nodes, n.parent, &n.style.decls, name)
    }
    pub fn lookup_color(&self, id: NodeId, name: &str) -> Option<Rgba> {
        let value = self.lookup_css(id, name)?;
        crate::value::color(&value, &|k| self.lookup_css(id, k))
    }

    // ---- visibility, transforms, flags ----

    fn change<T: PartialEq>(&mut self, id: NodeId, field: impl Fn(&mut Node) -> &mut T, value: T) -> bool {
        let Some(n) = self.get_mut(id) else { return false };
        let slot = field(n);
        if *slot == value {
            return false;
        }
        *slot = value;
        true
    }

    pub fn set_visible(&mut self, id: NodeId, visible: bool) {
        if self.change(id, |n| &mut n.visible, visible) {
            self.request_layout(id);
            if !visible {
                self.unhover(id);
            }
            self.notify(id, Prop::Visible);
        }
    }
    pub fn is_visible(&self, id: NodeId) -> bool {
        self.get(id).is_some_and(|n| n.visible)
    }
    pub fn set_managed(&mut self, id: NodeId, managed: bool) {
        if self.change(id, |n| &mut n.managed, managed) {
            if let Some(p) = self.parent(id) {
                self.request_layout(p);
            }
        }
    }
    pub fn is_managed(&self, id: NodeId) -> bool {
        self.get(id).is_some_and(|n| n.managed)
    }
    /// `setVisible(v); setManaged(v)`
    pub fn set_shown(&mut self, id: NodeId, shown: bool) {
        self.set_visible(id, shown);
        self.set_managed(id, shown);
    }
    pub fn set_opacity(&mut self, id: NodeId, opacity: f64) {
        if self.change(id, |n| &mut n.opacity, opacity) {
            if let Some(n) = self.get_mut(id) {
                n.user.opacity = Some(opacity);
            }
            self.request_paint(id);
        }
    }
    pub fn opacity(&self, id: NodeId) -> f64 {
        self.get(id).map_or(1.0, |n| n.style.opacity.unwrap_or(n.opacity))
    }
    pub fn set_translate_x(&mut self, id: NodeId, v: f64) {
        if self.change(id, |n| &mut n.translate_x, v) {
            self.request_paint(id);
        }
    }
    pub fn set_translate_y(&mut self, id: NodeId, v: f64) {
        if self.change(id, |n| &mut n.translate_y, v) {
            self.request_paint(id);
        }
    }
    pub fn translate_x(&self, id: NodeId) -> f64 {
        self.get(id).map_or(0.0, |n| n.style.translate_x.unwrap_or(n.translate_x))
    }
    pub fn translate_y(&self, id: NodeId) -> f64 {
        self.get(id).map_or(0.0, |n| n.style.translate_y.unwrap_or(n.translate_y))
    }
    pub fn set_scale_x(&mut self, id: NodeId, v: f64) {
        if self.change(id, |n| &mut n.scale_x, v) {
            self.request_paint(id);
        }
    }
    pub fn set_scale_y(&mut self, id: NodeId, v: f64) {
        if self.change(id, |n| &mut n.scale_y, v) {
            self.request_paint(id);
        }
    }
    pub fn set_scale(&mut self, id: NodeId, v: f64) {
        self.set_scale_x(id, v);
        self.set_scale_y(id, v);
    }
    pub fn scale_x(&self, id: NodeId) -> f64 {
        self.get(id).map_or(1.0, |n| n.style.scale_x.unwrap_or(n.scale_x))
    }
    pub fn scale_y(&self, id: NodeId) -> f64 {
        self.get(id).map_or(1.0, |n| n.style.scale_y.unwrap_or(n.scale_y))
    }
    /// Degrees, around the centre of the layout bounds.
    pub fn set_rotate(&mut self, id: NodeId, v: f64) {
        if self.change(id, |n| &mut n.rotate, v) {
            self.request_paint(id);
        }
    }
    pub fn rotate(&self, id: NodeId) -> f64 {
        self.get(id).map_or(0.0, |n| n.style.rotate.unwrap_or(n.rotate))
    }
    pub fn set_disable(&mut self, id: NodeId, disable: bool) {
        if self.change(id, |n| &mut n.disable, disable) {
            self.mark_style(id);
            if disable {
                self.unhover(id);
            }
            self.notify(id, Prop::Disabled);
        }
    }
    /// `isDisabled()`: this node or any ancestor.
    pub fn is_disabled(&self, id: NodeId) -> bool {
        let mut at = Some(id);
        while let Some(i) = at {
            let Some(n) = self.get(i) else { break };
            if n.disable {
                return true;
            }
            at = n.parent;
        }
        false
    }
    pub fn set_mouse_transparent(&mut self, id: NodeId, on: bool) {
        self.change(id, |n| &mut n.mouse_transparent, on);
    }
    pub fn set_pick_on_bounds(&mut self, id: NodeId, on: bool) {
        self.change(id, |n| &mut n.pick_on_bounds, Some(on));
    }
    pub fn set_view_order(&mut self, id: NodeId, order: f64) {
        if self.change(id, |n| &mut n.view_order, order) {
            self.request_paint(id);
        }
    }
    pub fn set_snap_to_pixel(&mut self, id: NodeId, on: bool) {
        if self.change(id, |n| &mut n.snap_to_pixel, on) {
            self.request_layout(id);
        }
    }
    pub fn set_focus_traversable(&mut self, id: NodeId, on: bool) {
        self.change(id, |n| &mut n.focus_traversable, on);
    }
    pub fn set_cursor(&mut self, id: NodeId, cursor: Cursor) {
        if let Some(n) = self.get_mut(id) {
            n.user.cursor = Some(cursor);
            self.mark_style(id);
        }
    }
    pub fn set_effect(&mut self, id: NodeId, effect: Option<Effect>) {
        if let Some(n) = self.get_mut(id) {
            n.user.effect = Some(effect);
            self.mark_style(id);
        }
    }
    /// `setBlendMode`
    /// `setBlendMode`; `Plus` stands for JavaFX's `ADD` and is drawn with its formula.
    pub fn set_blend_mode(&mut self, id: NodeId, mode: Option<skia_safe::BlendMode>) {
        if self.change(id, |n| &mut n.blend, mode) {
            self.request_paint(id);
        }
    }
    /// `setClip(shape)`: the shape's coordinates are the node's local ones.
    pub fn set_clip(&mut self, id: NodeId, clip: Option<NodeId>) {
        if let Some(old) = self.get(id).and_then(|n| n.clip) {
            if let Some(o) = self.get_mut(old) {
                o.clip_of = None;
            }
        }
        if let Some(c) = clip {
            if let Some(n) = self.get_mut(c) {
                n.clip_of = Some(id);
                n.parent = None;
            }
        }
        if let Some(n) = self.get_mut(id) {
            n.clip = clip;
        }
        if let Some(c) = clip {
            self.mark_style(c);
        }
        self.request_paint(id);
    }
    pub fn clip(&self, id: NodeId) -> Option<NodeId> {
        self.get(id)?.clip
    }

    // ---- sizes and constraints ----

    fn size_field(&mut self, id: NodeId, field: impl Fn(&mut Node) -> &mut f64, v: f64) {
        if self.change(id, field, v) {
            self.request_layout(id);
        }
    }
    pub fn set_min_width(&mut self, id: NodeId, v: f64) {
        self.size_field(id, |n| &mut n.min_w, v);
    }
    pub fn set_min_height(&mut self, id: NodeId, v: f64) {
        self.size_field(id, |n| &mut n.min_h, v);
    }
    pub fn set_pref_width(&mut self, id: NodeId, v: f64) {
        self.size_field(id, |n| &mut n.pref_w, v);
    }
    pub fn set_pref_height(&mut self, id: NodeId, v: f64) {
        self.size_field(id, |n| &mut n.pref_h, v);
    }
    pub fn set_max_width(&mut self, id: NodeId, v: f64) {
        self.size_field(id, |n| &mut n.max_w, v);
    }
    pub fn set_max_height(&mut self, id: NodeId, v: f64) {
        self.size_field(id, |n| &mut n.max_h, v);
    }
    pub fn set_min_size(&mut self, id: NodeId, w: f64, h: f64) {
        self.set_min_width(id, w);
        self.set_min_height(id, h);
    }
    pub fn set_pref_size(&mut self, id: NodeId, w: f64, h: f64) {
        self.set_pref_width(id, w);
        self.set_pref_height(id, h);
    }
    pub fn set_max_size(&mut self, id: NodeId, w: f64, h: f64) {
        self.set_max_width(id, w);
        self.set_max_height(id, h);
    }
    pub fn set_padding(&mut self, id: NodeId, padding: impl Into<Insets>) {
        if let Some(n) = self.get_mut(id) {
            n.user.padding = Some(padding.into());
            self.mark_style(id);
        }
    }
    pub fn set_alignment(&mut self, id: NodeId, pos: Pos) {
        if let Some(n) = self.get_mut(id) {
            n.user.alignment = Some(pos);
            self.mark_style(id);
        }
    }
    /// HBox/VBox spacing.
    pub fn set_spacing(&mut self, id: NodeId, v: f64) {
        if let Some(n) = self.get_mut(id) {
            n.user.spacing = Some(v);
            self.mark_style(id);
        }
    }
    pub fn set_hgap(&mut self, id: NodeId, v: f64) {
        if let Some(n) = self.get_mut(id) {
            n.user.hgap = Some(v);
            self.mark_style(id);
        }
    }
    pub fn set_vgap(&mut self, id: NodeId, v: f64) {
        if let Some(n) = self.get_mut(id) {
            n.user.vgap = Some(v);
            self.mark_style(id);
        }
    }
    /// `VBox.setFillWidth` / `HBox.setFillHeight`
    pub fn set_fill(&mut self, id: NodeId, fill: bool) {
        if let Some(n) = self.get_mut(id) {
            match &mut n.kind {
                Kind::HBox { fill_height } => *fill_height = fill,
                Kind::VBox { fill_width } => *fill_width = fill,
                _ => return,
            }
            self.request_layout(id);
        }
    }

    fn constraint(&mut self, child: NodeId, set: impl FnOnce(&mut Constraints)) {
        if let Some(n) = self.get_mut(child) {
            set(&mut n.constraints);
            match n.parent {
                Some(p) => self.request_layout(p),
                None => self.request_layout(child),
            }
        }
    }
    /// `HBox.setHgrow` / `GridPane.setHgrow`
    pub fn set_hgrow(&mut self, child: NodeId, p: Priority) {
        self.constraint(child, |c| c.hgrow = Some(p));
    }
    pub fn set_vgrow(&mut self, child: NodeId, p: Priority) {
        self.constraint(child, |c| c.vgrow = Some(p));
    }
    /// `XxxPane.setMargin(child, insets)`
    pub fn set_margin(&mut self, child: NodeId, margin: impl Into<Insets>) {
        let m = margin.into();
        self.constraint(child, |c| c.margin = Some(m));
    }
    /// `StackPane.setAlignment(child, pos)` / `BorderPane.setAlignment`
    pub fn set_child_alignment(&mut self, child: NodeId, pos: Pos) {
        self.constraint(child, |c| c.alignment = Some(pos));
    }
    pub fn set_halignment(&mut self, child: NodeId, h: HPos) {
        self.constraint(child, |c| c.halignment = Some(h));
    }
    pub fn set_valignment(&mut self, child: NodeId, v: VPos) {
        self.constraint(child, |c| c.valignment = Some(v));
    }
    /// `GridPane.setFillWidth` / `setFillHeight`
    pub fn set_grid_fill(&mut self, child: NodeId, width: Option<bool>, height: Option<bool>) {
        self.constraint(child, |c| {
            c.fill_width = width;
            c.fill_height = height;
        });
    }

    /// `GridPane.add(child, column, row, colSpan, rowSpan)`
    pub fn grid_add(&mut self, grid: NodeId, child: NodeId, column: usize, row: usize, col_span: usize, row_span: usize) {
        self.constraint(child, |c| {
            c.column = Some(column);
            c.row = Some(row);
            c.column_span = Some(col_span.max(1));
            c.row_span = Some(row_span.max(1));
        });
        self.add(grid, child);
    }
    pub fn set_column_constraints(&mut self, grid: NodeId, columns: Vec<ColumnConstraints>) {
        if let Some(Node { kind: Kind::Grid(g), .. }) = self.get_mut(grid) {
            g.columns = columns;
            self.request_layout(grid);
        }
    }
    pub fn set_row_constraints(&mut self, grid: NodeId, rows: Vec<RowConstraints>) {
        if let Some(Node { kind: Kind::Grid(g), .. }) = self.get_mut(grid) {
            g.rows = rows;
            self.request_layout(grid);
        }
    }

    fn flow_data(&mut self, id: NodeId, set: impl FnOnce(&mut FlowData)) {
        if let Some(Node { kind: Kind::Flow(f), .. }) = self.get_mut(id) {
            set(f);
            self.request_layout(id);
        }
    }
    pub fn set_pref_wrap_length(&mut self, flow: NodeId, v: f64) {
        self.flow_data(flow, |f| f.pref_wrap_length = v);
    }
    pub fn set_orientation(&mut self, id: NodeId, o: Orientation) {
        match self.get_mut(id).map(|n| &mut n.kind) {
            Some(Kind::Flow(f)) => f.orientation = o,
            Some(Kind::Slider(s)) => s.orientation = o,
            Some(Kind::ScrollBar(s)) => s.orientation = o,
            _ => return,
        }
        self.set_pseudo_bit(id, pseudo::VERTICAL, o == Orientation::Vertical);
        self.set_pseudo_bit(id, pseudo::HORIZONTAL, o == Orientation::Horizontal);
        self.request_layout(id);
    }
    pub fn set_row_valignment(&mut self, flow: NodeId, v: VPos) {
        self.flow_data(flow, |f| f.row_valignment = v);
    }
    pub fn set_column_halignment(&mut self, flow: NodeId, h: HPos) {
        self.flow_data(flow, |f| f.column_halignment = h);
    }

    fn border_slot(&mut self, pane: NodeId, child: Option<NodeId>, pick: impl Fn(&mut BorderData) -> &mut Option<NodeId>) {
        let Some(Node { kind: Kind::BorderPane(b), .. }) = self.get_mut(pane) else { return };
        let old = *pick(b);
        if old == child {
            return;
        }
        if let Some(o) = old {
            self.detach(o);
        }
        if let Some(c) = child {
            self.add(pane, c);
            if let Some(Node { kind: Kind::BorderPane(b), .. }) = self.get_mut(pane) {
                *pick(b) = Some(c);
            }
        }
        self.request_layout(pane);
    }
    pub fn set_top(&mut self, pane: NodeId, child: Option<NodeId>) {
        self.border_slot(pane, child, |b| &mut b.top);
    }
    pub fn set_left(&mut self, pane: NodeId, child: Option<NodeId>) {
        self.border_slot(pane, child, |b| &mut b.left);
    }
    pub fn set_center(&mut self, pane: NodeId, child: Option<NodeId>) {
        self.border_slot(pane, child, |b| &mut b.center);
    }
    pub fn set_right(&mut self, pane: NodeId, child: Option<NodeId>) {
        self.border_slot(pane, child, |b| &mut b.right);
    }
    pub fn set_bottom(&mut self, pane: NodeId, child: Option<NodeId>) {
        self.border_slot(pane, child, |b| &mut b.bottom);
    }

    // ---- geometry ----

    /// `getWidth()`: a Region's laid out width, a Canvas's own width.
    pub fn width(&self, id: NodeId) -> f64 {
        self.get(id).map_or(0.0, |n| match &n.kind {
            Kind::Canvas(c) => c.width,
            _ => n.width,
        })
    }
    pub fn height(&self, id: NodeId) -> f64 {
        self.get(id).map_or(0.0, |n| match &n.kind {
            Kind::Canvas(c) => c.height,
            _ => n.height,
        })
    }
    pub fn layout_x(&self, id: NodeId) -> f64 {
        self.get(id).map_or(0.0, |n| n.layout_x)
    }
    pub fn layout_y(&self, id: NodeId) -> f64 {
        self.get(id).map_or(0.0, |n| n.layout_y)
    }
    pub fn set_layout_x(&mut self, id: NodeId, x: f64) {
        if self.change(id, |n| &mut n.layout_x, x) {
            self.parent_bounds_changed(id);
        }
    }
    pub fn set_layout_y(&mut self, id: NodeId, y: f64) {
        if self.change(id, |n| &mut n.layout_y, y) {
            self.parent_bounds_changed(id);
        }
    }
    fn parent_bounds_changed(&mut self, id: NodeId) {
        self.request_paint(id);
        // Group sizes follow their children's places
        if let Some(p) = self.parent(id) {
            if matches!(self.get(p).map(|n| &n.kind), Some(Kind::Group)) {
                self.request_layout(p);
            }
        }
    }
    /// `relocate(x, y)`: puts the node's layout bounds' top left at (x, y).
    pub fn relocate(&mut self, id: NodeId, x: f64, y: f64) {
        let b = self.layout_bounds(id);
        self.set_layout_x(id, x - b.x);
        self.set_layout_y(id, y - b.y);
    }
    /// `resize(w, h)` for resizable nodes.
    pub fn resize(&mut self, id: NodeId, width: f64, height: f64) {
        if !self.is_resizable(id) {
            return;
        }
        let Some(n) = self.get_mut(id) else { return };
        if n.width != width || n.height != height {
            n.width = width;
            n.height = height;
            n.layout_dirty = true;
            self.resized.push(id);
            self.request_paint(id);
            let mut at = self.parent(id);
            while let Some(p) = at {
                let Some(n) = self.get_mut(p) else { break };
                n.child_layout_dirty = true;
                at = n.parent;
            }
        }
    }
    pub fn resize_relocate(&mut self, id: NodeId, x: f64, y: f64, w: f64, h: f64) {
        self.resize(id, w, h);
        self.relocate(id, x, y);
    }
    /// `autosize()`
    pub fn autosize(&mut self, id: NodeId) {
        if !self.is_resizable(id) {
            return;
        }
        let (w, h) = match self.content_bias(id) {
            None => {
                let w = crate::geom::bounded(self.min_width(id, -1.0), self.pref_width(id, -1.0), self.max_width(id, -1.0));
                let h = crate::geom::bounded(self.min_height(id, -1.0), self.pref_height(id, -1.0), self.max_height(id, -1.0));
                (w, h)
            }
            Some(Orientation::Horizontal) => {
                let w = crate::geom::bounded(self.min_width(id, -1.0), self.pref_width(id, -1.0), self.max_width(id, -1.0));
                let h = crate::geom::bounded(self.min_height(id, w), self.pref_height(id, w), self.max_height(id, w));
                (w, h)
            }
            Some(Orientation::Vertical) => {
                let h = crate::geom::bounded(self.min_height(id, -1.0), self.pref_height(id, -1.0), self.max_height(id, -1.0));
                let w = crate::geom::bounded(self.min_width(id, h), self.pref_width(id, h), self.max_width(id, h));
                (w, h)
            }
        };
        self.resize(id, w, h);
    }

    /// `getLayoutBounds()` (local coordinates, before transforms).
    pub fn layout_bounds(&self, id: NodeId) -> Bounds {
        let Some(n) = self.get(id) else { return Bounds::default() };
        self.local_bounds(n)
    }

    /// `getBoundsInParent()`: transforms and layout position applied.
    pub fn bounds_in_parent(&self, id: NodeId) -> Bounds {
        let Some(n) = self.get(id) else { return Bounds::default() };
        let m = self.transform_of(id);
        let r = self.local_bounds(n);
        let (mapped, _) = m.map_rect(skia_safe::Rect::from_xywh(r.x as f32, r.y as f32, r.w as f32, r.h as f32));
        Bounds::new(mapped.left as f64, mapped.top as f64, mapped.width() as f64, mapped.height() as f64)
    }

    /// `localToScene(x, y)`
    pub fn local_to_scene(&self, id: NodeId, x: f64, y: f64) -> Point {
        let p = self.to_scene_matrix(id).map_point((x as f32, y as f32));
        Point::new(p.x as f64, p.y as f64)
    }
    pub fn scene_to_local(&self, id: NodeId, x: f64, y: f64) -> Point {
        let m = self.to_scene_matrix(id).invert().unwrap_or_default();
        let p = m.map_point((x as f32, y as f32));
        Point::new(p.x as f64, p.y as f64)
    }
    /// `localToScene(getLayoutBounds())`
    pub fn bounds_in_scene(&self, id: NodeId) -> Bounds {
        let b = self.layout_bounds(id);
        self.local_rect_to_scene(id, b)
    }
    pub fn local_rect_to_scene(&self, id: NodeId, b: Bounds) -> Bounds {
        let m = self.to_scene_matrix(id);
        let (r, _) = m.map_rect(skia_safe::Rect::from_xywh(b.x as f32, b.y as f32, b.w as f32, b.h as f32));
        Bounds::new(r.left as f64, r.top as f64, r.width() as f64, r.height() as f64)
    }

    // ---- state ----

    pub fn is_hover(&self, id: NodeId) -> bool {
        self.has_pseudo_bit(id, pseudo::HOVER)
    }
    pub fn is_pressed(&self, id: NodeId) -> bool {
        self.has_pseudo_bit(id, pseudo::PRESSED)
    }
    pub fn is_focused(&self, id: NodeId) -> bool {
        self.has_pseudo_bit(id, pseudo::FOCUSED)
    }

    // ---- labeled ----

    fn labeled_data(&mut self, id: NodeId) -> Option<&mut Labeled> {
        match self.get_mut(id).map(|n| &mut n.kind) {
            Some(Kind::Labeled(l)) => Some(l),
            _ => None,
        }
    }

    /// Text of labels, buttons, text shapes and text inputs.
    pub fn set_text(&mut self, id: NodeId, text: &str) {
        // a MenuButton is Labeled: its skin's label shows what it is given
        let id = self.menu_label(id).unwrap_or(id);
        let Some(n) = self.get_mut(id) else { return };
        match &mut n.kind {
            Kind::Labeled(l) => {
                if &*l.text == text {
                    return;
                }
                l.text = text.into();
            }
            Kind::Text(t) => {
                if &*t.text == text {
                    return;
                }
                t.text = text.into();
            }
            Kind::TextInput(_) => {
                self.set_input_text(id, text);
                return;
            }
            _ => return,
        }
        self.request_layout(id);
        self.notify(id, Prop::Text);
    }
    pub fn get_text(&self, id: NodeId) -> String {
        let id = self.menu_label(id).unwrap_or(id);
        match self.get(id).map(|n| &n.kind) {
            Some(Kind::Labeled(l)) => l.text.to_string(),
            Some(Kind::Text(t)) => t.text.to_string(),
            Some(Kind::TextInput(t)) => t.text.clone(),
            _ => String::new(),
        }
    }
    pub fn set_graphic(&mut self, id: NodeId, graphic: Option<NodeId>) {
        let id = self.menu_label(id).unwrap_or(id);
        let Some(old) = self.labeled_data(id).map(|l| l.graphic) else { return };
        if old == graphic {
            return;
        }
        if let Some(o) = old {
            self.detach(o);
        }
        if let Some(g) = graphic {
            self.add(id, g);
            if let Some(l) = self.labeled_data(id) {
                l.graphic = Some(g);
            }
        }
        self.request_layout(id);
    }
    pub fn graphic(&self, id: NodeId) -> Option<NodeId> {
        let id = self.menu_label(id).unwrap_or(id);
        match self.get(id).map(|n| &n.kind) {
            Some(Kind::Labeled(l)) => l.graphic,
            _ => None,
        }
    }
    /// `setTextFill(color)`
    pub fn set_text_fill(&mut self, id: NodeId, paint: impl Into<Paint>) {
        if let Some(n) = self.get_mut(id) {
            n.user.text_fill = Some(paint.into());
            self.mark_style(id);
        }
    }
    /// `setFont(...)`
    pub fn set_font(&mut self, id: NodeId, font: FontSpec) {
        if let Some(n) = self.get_mut(id) {
            n.user.font = Some(font);
            self.mark_style(id);
        }
    }
    /// The computed font.
    pub fn font(&mut self, id: NodeId) -> FontSpec {
        self.apply_css(id);
        self.get(id).map(|n| n.style.font.clone()).unwrap_or_default()
    }
    fn user_value(&mut self, id: NodeId, set: impl FnOnce(&mut UserValues)) {
        if let Some(n) = self.get_mut(id) {
            set(&mut n.user);
            self.mark_style(id);
            self.request_layout(id);
        }
    }
    pub fn set_wrap_text(&mut self, id: NodeId, wrap: bool) {
        if let Some(Node { kind: Kind::TextInput(t), .. }) = self.get_mut(id) {
            t.wrap = wrap;
        }
        self.user_value(id, |u| u.wrap_text = Some(wrap));
    }
    pub fn set_text_alignment(&mut self, id: NodeId, a: TextAlignment) {
        self.user_value(id, |u| u.text_alignment = Some(a));
    }
    pub fn set_content_display(&mut self, id: NodeId, c: ContentDisplay) {
        let id = self.menu_label(id).unwrap_or(id);
        self.user_value(id, |u| u.content_display = Some(c));
    }
    pub fn set_graphic_text_gap(&mut self, id: NodeId, gap: f64) {
        let id = self.menu_label(id).unwrap_or(id);
        self.user_value(id, |u| u.graphic_text_gap = Some(gap));
    }
    pub fn set_underline(&mut self, id: NodeId, on: bool) {
        self.user_value(id, |u| u.underline = Some(on));
    }
    /// `Text.setStrikethrough`
    pub fn set_strikethrough(&mut self, id: NodeId, on: bool) {
        self.user_value(id, |u| u.strikethrough = Some(on));
    }
    pub fn set_line_spacing(&mut self, id: NodeId, v: f64) {
        self.user_value(id, |u| u.line_spacing = Some(v));
    }
    pub fn set_text_overrun(&mut self, id: NodeId, o: Overrun) {
        self.user_value(id, |u| u.text_overrun = Some(o));
    }
    /// `Text.setWrappingWidth`
    pub fn set_wrapping_width(&mut self, id: NodeId, w: f64) {
        if let Some(Node { kind: Kind::Text(t), .. }) = self.get_mut(id) {
            t.wrapping_width = w;
            self.request_layout(id);
        }
    }

    /// `setSelected` for toggles, check boxes and radio buttons (toggle groups keep one selected).
    pub fn set_selected(&mut self, id: NodeId, selected: bool) {
        let Some(l) = self.labeled_data(id) else { return };
        if l.selected == selected && !l.indeterminate {
            return;
        }
        l.selected = selected;
        l.indeterminate = false;
        let group = l.toggle_group;
        self.set_pseudo_bit(id, pseudo::SELECTED, selected);
        self.set_pseudo_bit(id, pseudo::INDETERMINATE, false);
        self.notify(id, Prop::Selected);
        if selected {
            if let Some(g) = group {
                let others: Vec<NodeId> = self.toggle_group_members(g).into_iter().filter(|m| *m != id).collect();
                for o in others {
                    self.set_selected(o, false);
                }
            }
        }
    }
    pub fn is_selected(&self, id: NodeId) -> bool {
        matches!(self.get(id).map(|n| &n.kind), Some(Kind::Labeled(l)) if l.selected)
    }
    pub fn set_indeterminate(&mut self, id: NodeId, on: bool) {
        if let Some(l) = self.labeled_data(id) {
            l.indeterminate = on;
        }
        self.set_pseudo_bit(id, pseudo::INDETERMINATE, on);
    }
    /// `new ToggleGroup()`
    pub fn toggle_group(&mut self) -> u32 {
        self.toggle_groups += 1;
        self.toggle_groups
    }
    pub fn set_toggle_group(&mut self, id: NodeId, group: u32) {
        if let Some(l) = self.labeled_data(id) {
            l.toggle_group = Some(group);
        }
    }
    fn toggle_group_members(&self, group: u32) -> Vec<NodeId> {
        self.nodes
            .iter()
            .enumerate()
            .filter(|(_, n)| n.alive && matches!(&n.kind, Kind::Labeled(l) if l.toggle_group == Some(group)))
            .map(|(i, n)| NodeId { index: i as u32, generation: n.generation })
            .collect()
    }
    /// The selected member of a toggle group.
    pub fn selected_toggle(&self, group: u32) -> Option<NodeId> {
        self.toggle_group_members(group).into_iter().find(|m| self.is_selected(*m))
    }
    pub fn set_default_button(&mut self, id: NodeId, on: bool) {
        if let Some(l) = self.labeled_data(id) {
            l.default_button = on;
        }
        self.set_pseudo_bit(id, pseudo::DEFAULT, on);
    }
    pub fn set_cancel_button(&mut self, id: NodeId, on: bool) {
        if let Some(l) = self.labeled_data(id) {
            l.cancel_button = on;
        }
        self.set_pseudo_bit(id, pseudo::CANCEL, on);
    }

    // ---- shapes, images, canvas ----

    /// `shape.setFill(...)`; `None` for no fill.
    pub fn set_shape_fill(&mut self, id: NodeId, paint: Option<Paint>) {
        self.user_value(id, |u| u.fill = Some(paint));
    }
    pub fn set_stroke(&mut self, id: NodeId, paint: Option<Paint>) {
        self.user_value(id, |u| u.stroke = Some(paint));
    }
    pub fn set_stroke_width(&mut self, id: NodeId, w: f64) {
        self.user_value(id, |u| u.stroke_width = Some(w));
    }
    pub fn set_stroke_line_cap(&mut self, id: NodeId, cap: LineCap) {
        self.user_value(id, |u| u.stroke_line_cap = Some(cap));
    }
    pub fn set_stroke_line_join(&mut self, id: NodeId, join: LineJoin) {
        self.user_value(id, |u| u.stroke_line_join = Some(join));
    }
    pub fn set_stroke_type(&mut self, id: NodeId, t: crate::style::StrokeType) {
        self.user_value(id, |u| u.stroke_type = Some(t));
    }
    pub fn geometry(&self, id: NodeId) -> Option<Geometry> {
        match self.get(id).map(|n| &n.kind) {
            Some(Kind::Shape(g)) => Some((**g).clone()),
            _ => None,
        }
    }
    /// Changes a shape's geometry (`setWidth`, `setRadius`, `setContent`, ...).
    pub fn edit_geometry(&mut self, id: NodeId, edit: impl FnOnce(&mut Geometry)) {
        if let Some(Node { kind: Kind::Shape(g), .. }) = self.get_mut(id) {
            let before = g.clone();
            edit(g);
            // like a JavaFX property: setting what is already there asks for nothing (a layout that sets its own
            // outline would otherwise lay itself out again on every pulse)
            if *g != before {
                self.request_layout(id);
            }
        }
    }
    /// `Rectangle.setArcWidth` and `setArcHeight` (diameters).
    pub fn set_arc(&mut self, id: NodeId, width: f64, height: f64) {
        self.edit_geometry(id, |g| {
            if let Geometry::Rect { arc_width, arc_height, .. } = g {
                *arc_width = width;
                *arc_height = height;
            }
        });
    }
    /// `Rectangle.setWidth/Height`, `Canvas.setWidth/Height`
    pub fn set_shape_size(&mut self, id: NodeId, w: f64, h: f64) {
        if let Some(Node { kind: Kind::Canvas(c), .. }) = self.get_mut(id) {
            if c.width != w || c.height != h {
                c.width = w;
                c.height = h;
                self.request_layout(id);
                self.notify(id, Prop::Width);
                self.notify(id, Prop::Height);
            }
            return;
        }
        let changed = matches!(self.geometry(id), Some(Geometry::Rect { width, height, .. }) if width != w || height != h);
        if changed {
            self.edit_geometry(id, |g| {
                if let Geometry::Rect { width, height, .. } = g {
                    *width = w;
                    *height = h;
                }
            });
        }
    }

    fn image_data(&mut self, id: NodeId, set: impl FnOnce(&mut ImageData)) {
        if let Some(Node { kind: Kind::Image(i), .. }) = self.get_mut(id) {
            let before = (i.image.clone(), i.fit_width, i.fit_height, i.preserve_ratio, i.smooth, i.viewport);
            set(i);
            // setting what is already there must not ask for anything (layouts set fit sizes every pass)
            if before != (i.image.clone(), i.fit_width, i.fit_height, i.preserve_ratio, i.smooth, i.viewport) {
                self.request_layout(id);
            }
        }
    }
    pub fn set_image(&mut self, id: NodeId, image: Option<Image>) {
        self.image_data(id, |i| i.image = image);
    }
    pub fn image(&self, id: NodeId) -> Option<Image> {
        match self.get(id).map(|n| &n.kind) {
            Some(Kind::Image(i)) => i.image.clone(),
            _ => None,
        }
    }
    pub fn fit_width(&self, id: NodeId) -> Option<f64> {
        match self.get(id).map(|n| &n.kind) {
            Some(Kind::Image(i)) => Some(i.fit_width),
            _ => None,
        }
    }
    pub fn set_fit_width(&mut self, id: NodeId, w: f64) {
        self.image_data(id, |i| i.fit_width = w);
    }
    pub fn set_fit_height(&mut self, id: NodeId, h: f64) {
        self.image_data(id, |i| i.fit_height = h);
    }
    pub fn set_preserve_ratio(&mut self, id: NodeId, on: bool) {
        self.image_data(id, |i| i.preserve_ratio = on);
    }
    pub fn set_smooth(&mut self, id: NodeId, on: bool) {
        self.image_data(id, |i| i.smooth = on);
    }
    pub fn set_viewport(&mut self, id: NodeId, viewport: Option<Bounds>) {
        self.image_data(id, |i| i.viewport = viewport);
    }

    /// What a Canvas (or anything made with [`Ui::canvas`]) draws; call [`Ui::repaint`] when its content changes.
    pub fn set_painter(&mut self, id: NodeId, painter: impl Fn(&skia_safe::Canvas, f64, f64) + 'static) {
        if let Some(Node { kind: Kind::Canvas(c), .. }) = self.get_mut(id) {
            c.painter = Some(Rc::new(painter));
            self.request_paint(id);
        }
    }
    /// For canvases drawn elsewhere (offscreen `GraphicsContext`): shown at the canvas's size.
    pub fn set_canvas_image(&mut self, id: NodeId, image: Option<Image>) {
        if crate::perf::enabled() {
            let mut chain = format!("image {}x{} ", image.as_ref().map_or(0, |i| i.width() as i32), image.as_ref().map_or(0, |i| i.height() as i32));
            let mut at = Some(id);
            for _ in 0..3 {
                let Some(n) = at else { break };
                chain += &format!("{}/", self.classes(n).join("."));
                at = self.parent(n);
            }
            crate::perf::count(chain);
        }
        if let Some(Node { kind: Kind::Canvas(c), .. }) = self.get_mut(id) {
            c.image = image;
            self.request_paint(id);
        }
    }
    pub fn repaint(&mut self, id: NodeId) {
        self.request_paint(id);
    }

    // ---- backgrounds set from code ----

    /// `setBackground(new Background(new BackgroundFill(paint, radii, insets)))`
    pub fn set_background(&mut self, id: NodeId, layers: Vec<(Paint, f64, Insets)>) {
        let fills = layers
            .into_iter()
            .map(|(paint, radius, i)| Fill { paint, insets: [i.top, i.right, i.bottom, i.left], radii: [Size::Px(radius); 4] })
            .collect();
        self.user_value(id, |u| u.background = Some(fills));
    }

    /// The first background fill's top-left radius (as `Glass.radiusOf` reads it), else the first border's.
    pub fn corner_radius(&self, id: NodeId) -> f64 {
        let Some(n) = self.get(id) else { return 0.0 };
        let of = |s: Size| s.px(n.style.font.size, n.width);
        if let Some(r) = n.style.background.first().map(|f| of(f.radii[0])).filter(|r| *r > 0.0) {
            return r;
        }
        n.style.border.first().map(|b| of(b.radii[0])).unwrap_or(0.0)
    }
}
