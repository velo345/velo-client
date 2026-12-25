//! The node tree's data: what a JavaFX `Node`/`Region`/`Control` holds.

use std::any::Any;
use std::cell::Cell;
use std::collections::HashMap;
use std::rc::Rc;

use crate::color::Rgba;
use crate::geom::{Bounds, HPos, Insets, Orientation, Pos, Priority, VPos};
use crate::image::Image;
use crate::style::Computed;
use crate::ui::Ui;
use crate::value::{Paint, Shadow};

/// A handle to a node. Cheap to copy; a removed and collected node's handle goes stale (operations on it do nothing).
#[derive(Clone, Copy, PartialEq, Eq, Hash, Debug)]
pub struct NodeId {
    pub(crate) index: u32,
    pub(crate) generation: u32,
}

impl NodeId {
    pub const NONE: NodeId = NodeId { index: u32::MAX, generation: 0 };
}

/// `Region.USE_COMPUTED_SIZE`
pub const USE_COMPUTED_SIZE: f64 = -1.0;
/// `Region.USE_PREF_SIZE`
pub const USE_PREF_SIZE: f64 = f64::NEG_INFINITY;
pub const MAX: f64 = f64::MAX;

/// Pseudo class bits.
pub mod pseudo {
    pub const HOVER: u32 = 1 << 0;
    pub const PRESSED: u32 = 1 << 1;
    pub const FOCUSED: u32 = 1 << 2;
    pub const DISABLED: u32 = 1 << 3;
    pub const SELECTED: u32 = 1 << 4;
    pub const SHOWING: u32 = 1 << 5;
    pub const DEFAULT: u32 = 1 << 6;
    pub const FILLED: u32 = 1 << 7;
    pub const EMPTY: u32 = 1 << 8;
    pub const VERTICAL: u32 = 1 << 9;
    pub const HORIZONTAL: u32 = 1 << 10;
    pub const ARMED: u32 = 1 << 11;
    pub const CONTAINS_FOCUS: u32 = 1 << 12;
    pub const FOCUS_VISIBLE: u32 = 1 << 13;
    pub const INDETERMINATE: u32 = 1 << 14;
    pub const CANCEL: u32 = 1 << 15;
    pub const EDITABLE: u32 = 1 << 16;
    pub const ODD: u32 = 1 << 17;
    pub const EVEN: u32 = 1 << 18;
    pub const READONLY: u32 = 1 << 19;
    /// MenuButton opening above / below rather than beside
    pub const OPENVERTICALLY: u32 = 1 << 20;

    pub fn bit(name: &str) -> Option<u32> {
        Some(match name {
            "hover" => HOVER,
            "pressed" => PRESSED,
            "focused" => FOCUSED,
            "disabled" => DISABLED,
            "selected" => SELECTED,
            "showing" => SHOWING,
            "default" => DEFAULT,
            "filled" => FILLED,
            "empty" => EMPTY,
            "vertical" => VERTICAL,
            "horizontal" => HORIZONTAL,
            "armed" => ARMED,
            "contains-focus" => CONTAINS_FOCUS,
            "focus-visible" => FOCUS_VISIBLE,
            "indeterminate" => INDETERMINATE,
            "cancel" => CANCEL,
            "editable" => EDITABLE,
            "odd" => ODD,
            "even" => EVEN,
            "readonly" => READONLY,
            "openvertically" => OPENVERTICALLY,
            _ => return None,
        })
    }
}

/// `javafx.scene.control.ContentDisplay`.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Default)]
pub enum ContentDisplay {
    #[default]
    Left,
    Right,
    Top,
    Bottom,
    Center,
    GraphicOnly,
    TextOnly,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Default)]
pub enum TextAlignment {
    #[default]
    Left,
    Center,
    Right,
    Justify,
}

/// `javafx.scene.control.OverrunStyle`.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Default)]
pub enum Overrun {
    #[default]
    Ellipsis,
    Clip,
    CenterEllipsis,
    LeadingEllipsis,
    WordEllipsis,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Cursor {
    Default,
    Hand,
    Text,
    OpenHand,
    ClosedHand,
    Move,
    Crosshair,
    Wait,
    None,
    HResize,
    VResize,
    NResize,
    SResize,
    EResize,
    WResize,
    NeResize,
    NwResize,
    SeResize,
    SwResize,
    Disappear,
}

impl Cursor {
    pub fn parse(text: &str) -> Option<Cursor> {
        Some(match text.trim().to_ascii_lowercase().replace('_', "-").as_str() {
            "default" => Cursor::Default,
            "hand" => Cursor::Hand,
            "text" => Cursor::Text,
            "open-hand" => Cursor::OpenHand,
            "closed-hand" => Cursor::ClosedHand,
            "move" => Cursor::Move,
            "crosshair" => Cursor::Crosshair,
            "wait" => Cursor::Wait,
            "none" => Cursor::None,
            "h-resize" => Cursor::HResize,
            "v-resize" => Cursor::VResize,
            "n-resize" => Cursor::NResize,
            "s-resize" => Cursor::SResize,
            "e-resize" => Cursor::EResize,
            "w-resize" => Cursor::WResize,
            "ne-resize" => Cursor::NeResize,
            "nw-resize" => Cursor::NwResize,
            "se-resize" => Cursor::SeResize,
            "sw-resize" => Cursor::SwResize,
            _ => return None,
        })
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Default)]
pub enum LineCap {
    #[default]
    Butt,
    Round,
    Square,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Default)]
pub enum LineJoin {
    #[default]
    Miter,
    Round,
    Bevel,
}

/// `javafx.scene.effect.*` as the launcher uses them.
#[derive(Clone, Debug, PartialEq)]
pub enum Effect {
    Shadow(Shadow),
    GaussianBlur { radius: f64 },
    /// `ColorAdjust`, -1..1 each.
    ColorAdjust { hue: f64, saturation: f64, brightness: f64, contrast: f64 },
    /// `PerspectiveTransform`: the node's bounds drawn into the quad `[ulx, uly, urx, ury, lrx, lry, llx, lly]` (in
    /// the node's own coordinates), after `input` (another effect) was applied.
    Perspective { quad: [f64; 8], input: Option<Box<Effect>> },
}

/// A font choice (`javafx.scene.text.Font`): family as in CSS or `Font.font(...)`, size in px, weight 100..900.
#[derive(Clone, Debug, PartialEq)]
pub struct FontSpec {
    pub family: Rc<str>,
    pub size: f64,
    pub weight: u32,
    pub italic: bool,
}

impl FontSpec {
    pub fn new(family: &str, size: f64) -> FontSpec {
        FontSpec { family: family.into(), size, weight: 400, italic: false }
    }
    pub fn bold(mut self) -> FontSpec {
        self.weight = 700;
        self
    }
    pub fn weight(mut self, w: u32) -> FontSpec {
        self.weight = w;
        self
    }
}

impl Default for FontSpec {
    fn default() -> FontSpec {
        FontSpec::new("System", 13.0)
    }
}

/// Layout constraints a parent reads (`HBox.setHgrow`, `StackPane.setAlignment`, `GridPane.add`...).
#[derive(Clone, Debug, Default)]
pub struct Constraints {
    pub margin: Option<Insets>,
    pub hgrow: Option<Priority>,
    pub vgrow: Option<Priority>,
    /// StackPane / BorderPane alignment.
    pub alignment: Option<Pos>,
    pub column: Option<usize>,
    pub row: Option<usize>,
    pub column_span: Option<usize>,
    pub row_span: Option<usize>,
    pub halignment: Option<HPos>,
    pub valignment: Option<VPos>,
    pub fill_width: Option<bool>,
    pub fill_height: Option<bool>,
}

/// Values set from code (`setPadding`, `setTextFill`...). A stylesheet rule or inline style beats them; the user-agent
/// stylesheet does not.
#[derive(Clone, Debug, Default)]
pub struct UserValues {
    pub padding: Option<Insets>,
    pub alignment: Option<Pos>,
    pub spacing: Option<f64>,
    pub hgap: Option<f64>,
    pub vgap: Option<f64>,
    pub text_fill: Option<Paint>,
    pub font: Option<FontSpec>,
    pub fill: Option<Option<Paint>>,
    pub stroke: Option<Option<Paint>>,
    pub stroke_width: Option<f64>,
    pub stroke_line_cap: Option<LineCap>,
    pub stroke_line_join: Option<LineJoin>,
    pub stroke_type: Option<crate::style::StrokeType>,
    pub cursor: Option<Cursor>,
    pub effect: Option<Option<Effect>>,
    pub opacity: Option<f64>,
    pub background: Option<Vec<crate::style::Fill>>,
    pub graphic_text_gap: Option<f64>,
    pub content_display: Option<ContentDisplay>,
    pub text_alignment: Option<TextAlignment>,
    pub wrap_text: Option<bool>,
    pub underline: Option<bool>,
    pub strikethrough: Option<bool>,
    pub line_spacing: Option<f64>,
    pub text_overrun: Option<Overrun>,
    pub translate: Option<(f64, f64)>,
    pub scale: Option<(f64, f64)>,
    pub rotate: Option<f64>,
}

pub type Painter = Rc<dyn Fn(&skia_safe::Canvas, f64, f64)>;

/// A custom Region/Pane subclass: override layout, sizes, painting.
pub trait Custom: Any {
    /// `layoutChildren()`. The default behaves like `Pane` (autosizes managed children, keeps their positions).
    fn layout_children(&self, ui: &mut Ui, id: NodeId) {
        ui.pane_layout_children(id);
    }
    fn compute_min_width(&self, _ui: &mut Ui, _id: NodeId, _height: f64) -> Option<f64> {
        None
    }
    fn compute_min_height(&self, _ui: &mut Ui, _id: NodeId, _width: f64) -> Option<f64> {
        None
    }
    fn compute_pref_width(&self, _ui: &mut Ui, _id: NodeId, _height: f64) -> Option<f64> {
        None
    }
    fn compute_pref_height(&self, _ui: &mut Ui, _id: NodeId, _width: f64) -> Option<f64> {
        None
    }
    fn content_bias(&self, _ui: &Ui, _id: NodeId) -> Option<Orientation> {
        None
    }
    /// Drawn after the region's background and before its children, in local coordinates.
    fn paint(&self, _canvas: &skia_safe::Canvas, _width: f64, _height: f64) {}
}

#[derive(Clone, Debug, PartialEq)]
pub enum LabeledKind {
    Label,
    Button,
    Toggle,
    Check,
    Radio,
    Hyperlink,
    /// A combo's button cell or a list cell.
    Cell,
}

#[derive(Clone)]
pub struct Labeled {
    pub kind: LabeledKind,
    pub text: Rc<str>,
    pub graphic: Option<NodeId>,
    pub default_button: bool,
    pub cancel_button: bool,
    pub selected: bool,
    pub indeterminate: bool,
    pub visited: bool,
    pub toggle_group: Option<u32>,
    pub mnemonic_parsing: bool,
}

#[derive(Clone)]
pub struct TextShape {
    pub text: Rc<str>,
    pub wrapping_width: f64,
    /// set by a parent `TextFlow`
    pub flow: Option<Rc<crate::text_flow::FlowSpan>>,
}

#[derive(Clone, Default)]
pub struct ImageData {
    pub image: Option<Image>,
    pub fit_width: f64,
    pub fit_height: f64,
    pub preserve_ratio: bool,
    pub smooth: bool,
    pub viewport: Option<Bounds>,
}

#[derive(Clone, Debug, PartialEq)]
pub enum Geometry {
    /// `Rectangle(x, y, width, height)` with arc diameters.
    Rect { x: f64, y: f64, width: f64, height: f64, arc_width: f64, arc_height: f64 },
    Circle { cx: f64, cy: f64, radius: f64 },
    Ellipse { cx: f64, cy: f64, rx: f64, ry: f64 },
    Line { x1: f64, y1: f64, x2: f64, y2: f64 },
    SvgPath { content: Rc<str> },
    Arc { cx: f64, cy: f64, rx: f64, ry: f64, start: f64, length: f64, kind: ArcType },
    Polygon { points: Vec<f64> },
    Polyline { points: Vec<f64> },
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Default)]
pub enum ArcType {
    #[default]
    Open,
    Chord,
    Round,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Default)]
pub enum ScrollPolicy {
    #[default]
    AsNeeded,
    Always,
    Never,
}

#[derive(Clone)]
pub struct ScrollData {
    pub content: Option<NodeId>,
    pub fit_to_width: bool,
    pub fit_to_height: bool,
    pub hbar_policy: ScrollPolicy,
    pub vbar_policy: ScrollPolicy,
    pub hvalue: f64,
    pub vvalue: f64,
    pub hmin: f64,
    pub hmax: f64,
    pub vmin: f64,
    pub vmax: f64,
    pub pannable: bool,
    pub pref_viewport_width: f64,
    pub pref_viewport_height: f64,
    pub min_viewport_width: f64,
    pub min_viewport_height: f64,
    pub viewport: NodeId,
    pub view_content: NodeId,
    pub hbar: NodeId,
    pub vbar: NodeId,
    pub corner: NodeId,
    pub viewport_bounds: Bounds,
    pub node_w: f64,
    pub node_h: f64,
    pub content_w: f64,
    pub content_h: f64,
    pub vsb_vis: bool,
    pub hsb_vis: bool,
    pub pan_start: Option<(f64, f64, f64, f64)>,
}

#[derive(Clone)]
pub struct ScrollBarData {
    pub orientation: Orientation,
    pub min: f64,
    pub max: f64,
    pub value: f64,
    pub visible_amount: f64,
    pub unit_increment: f64,
    pub block_increment: f64,
    pub track_bg: NodeId,
    pub dec: NodeId,
    pub inc: NodeId,
    pub track: NodeId,
    pub thumb: NodeId,
    pub track_length: f64,
    pub thumb_length: f64,
    /// While the thumb is dragged: (pointer position along the bar, value) at the press.
    pub drag: Option<(f64, f64)>,
}

#[derive(Clone)]
pub struct SliderData {
    pub orientation: Orientation,
    pub min: f64,
    pub max: f64,
    pub value: f64,
    pub block_increment: f64,
    pub major_tick_unit: f64,
    pub minor_tick_count: u32,
    pub snap_to_ticks: bool,
    pub show_tick_marks: bool,
    pub show_tick_labels: bool,
    pub value_changing: bool,
}

#[derive(Clone)]
pub struct ProgressData {
    /// 0..1, or negative for indeterminate.
    pub progress: f64,
    pub circular: bool,
}

#[derive(Clone)]
pub struct TextInputData {
    pub text: String,
    /// Byte offsets.
    pub caret: usize,
    pub anchor: usize,
    pub prompt: Rc<str>,
    pub multiline: bool,
    pub password: bool,
    pub editable: bool,
    pub wrap: bool,
    pub pref_column_count: u32,
    pub pref_row_count: u32,
    pub scroll_x: f64,
    pub scroll_y: f64,
    pub undo: Vec<(String, usize)>,
    pub redo: Vec<(String, usize)>,
    pub preedit: String,
    /// `TextFormatter`-style filter: return false to reject a new value.
    pub filter: Option<Rc<dyn Fn(&str) -> bool>>,
    /// TextArea: the inner `.content` and its scroll pane.
    pub content: NodeId,
}

#[derive(Clone)]
pub struct CanvasData {
    pub width: f64,
    pub height: f64,
    pub painter: Option<Painter>,
    pub image: Option<Image>,
}

#[derive(Clone)]
pub struct GridData {
    pub columns: Vec<ColumnConstraints>,
    pub rows: Vec<RowConstraints>,
    pub grid_lines_visible: bool,
}

/// `ColumnConstraints`.
#[derive(Clone, Debug)]
pub struct ColumnConstraints {
    pub min_width: f64,
    pub pref_width: f64,
    pub max_width: f64,
    pub percent_width: f64,
    pub hgrow: Option<Priority>,
    pub halignment: Option<HPos>,
    pub fill_width: bool,
}

impl Default for ColumnConstraints {
    fn default() -> Self {
        ColumnConstraints {
            min_width: USE_COMPUTED_SIZE,
            pref_width: USE_COMPUTED_SIZE,
            max_width: USE_COMPUTED_SIZE,
            percent_width: -1.0,
            hgrow: None,
            halignment: None,
            fill_width: true,
        }
    }
}

#[derive(Clone, Debug)]
pub struct RowConstraints {
    pub min_height: f64,
    pub pref_height: f64,
    pub max_height: f64,
    pub percent_height: f64,
    pub vgrow: Option<Priority>,
    pub valignment: Option<VPos>,
    pub fill_height: bool,
}

impl Default for RowConstraints {
    fn default() -> Self {
        RowConstraints {
            min_height: USE_COMPUTED_SIZE,
            pref_height: USE_COMPUTED_SIZE,
            max_height: USE_COMPUTED_SIZE,
            percent_height: -1.0,
            vgrow: None,
            valignment: None,
            fill_height: true,
        }
    }
}

#[derive(Clone)]
pub struct FlowData {
    pub orientation: Orientation,
    pub pref_wrap_length: f64,
    pub column_halignment: HPos,
    pub row_valignment: VPos,
}

#[derive(Clone, Default)]
pub struct BorderData {
    pub top: Option<NodeId>,
    pub left: Option<NodeId>,
    pub center: Option<NodeId>,
    pub right: Option<NodeId>,
    pub bottom: Option<NodeId>,
}

pub type CellFactory = Rc<dyn Fn(&mut Ui, usize, &str) -> NodeId>;

#[derive(Clone)]
pub struct ComboData {
    pub items: Vec<Rc<str>>,
    pub selected: Option<usize>,
    pub prompt: Rc<str>,
    pub button_cell: NodeId,
    pub arrow_button: NodeId,
    pub popup: Option<crate::popup::PopupId>,
    pub visible_row_count: usize,
    /// Builds a cell's content for item `index` (JavaFX `setCellFactory`).
    pub cell_factory: Option<CellFactory>,
    /// `setEditable(true)`: a text field instead of the cell
    pub editor: Option<NodeId>,
    /// a value typed there that is none of the items
    pub typed: Option<Rc<str>>,
}

/// MenuButton: a labeled button with an arrow that opens a context menu.
#[derive(Clone)]
pub struct MenuData {
    pub items: Rc<Vec<crate::popup::MenuItem>>,
    pub label: NodeId,
    pub arrow_button: NodeId,
    pub popup: Option<crate::popup::PopupId>,
}

#[derive(Clone)]
pub struct ListData {
    pub count: usize,
    /// Makes the cell node for a row; called only for rows in view.
    pub factory: CellFactory,
    pub keys: Rc<Vec<Rc<str>>>,
    pub fixed_cell_size: f64,
    pub scroll: f64,
    pub vbar: NodeId,
    pub sheet: NodeId,
    pub cells: Vec<(usize, NodeId)>,
    pub selected: Option<usize>,
    pub heights: Vec<f64>,
    /// A dropdown's list: releasing on a row picks it.
    pub on_pick: Option<Rc<dyn Fn(&mut Ui, usize)>>,
}

#[derive(Clone)]
pub struct TabData {
    pub tabs: Vec<crate::combo::Tab>,
    pub selected: usize,
    pub header: NodeId,
    pub headers: NodeId,
    pub content_area: NodeId,
    pub tab_nodes: Vec<NodeId>,
}

#[derive(Clone)]
pub struct TitledData {
    pub expanded: bool,
    pub animated: bool,
    pub collapsible: bool,
    pub title: NodeId,
    pub title_text: NodeId,
    pub arrow_button: NodeId,
    pub content_holder: NodeId,
    pub content: Option<NodeId>,
    /// 0..1 (1 = open) while animating.
    pub transition: f64,
}

#[derive(Clone)]
pub enum Kind {
    Region,
    Pane,
    Group,
    HBox { fill_height: bool },
    VBox { fill_width: bool },
    StackPane,
    Flow(Box<FlowData>),
    Grid(Box<GridData>),
    BorderPane(Box<BorderData>),
    Labeled(Box<Labeled>),
    Text(Box<TextShape>),
    TextFlow,
    Image(Box<ImageData>),
    Shape(Box<Geometry>),
    Canvas(Box<CanvasData>),
    Scroll(Box<ScrollData>),
    ScrollBar(Box<ScrollBarData>),
    Slider(Box<SliderData>),
    Progress(Box<ProgressData>),
    TextInput(Box<TextInputData>),
    Combo(Box<ComboData>),
    Menu(Box<MenuData>),
    /// The frost layer of a glass panel.
    Frost(Box<crate::glass::glass::FrostData>),
    List(Box<ListData>),
    Tabs(Box<TabData>),
    Titled(Box<TitledData>),
    Custom(Rc<dyn Custom>),
}

/// Which change a listener waits for.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum Prop {
    Width,
    Height,
    LayoutBounds,
    Scene,
    Hover,
    Focused,
    Visible,
    Text,
    Value,
    Selected,
    Showing,
    Pressed,
    Disabled,
    Hvalue,
    Vvalue,
    Parent,
    Children,
    Expanded,
    LayoutPulse,
}

pub type Listener = Rc<dyn Fn(&mut Ui, NodeId)>;

pub(crate) struct Node {
    pub generation: u32,
    pub alive: bool,
    pub parent: Option<NodeId>,
    pub children: Vec<NodeId>,
    pub kind: Kind,
    pub type_name: &'static str,
    pub classes: Vec<String>,
    pub id: Option<String>,
    pub inline: Rc<str>,
    pub inline_decls: Rc<Vec<(String, String)>>,
    pub pseudo: u32,
    pub extra_pseudo: Vec<String>,
    pub user: UserValues,
    pub style: Rc<Computed>,
    // geometry
    pub layout_x: f64,
    pub layout_y: f64,
    pub width: f64,
    pub height: f64,
    pub translate_x: f64,
    pub translate_y: f64,
    pub scale_x: f64,
    pub scale_y: f64,
    pub rotate: f64,
    pub opacity: f64,
    pub visible: bool,
    pub managed: bool,
    pub mouse_transparent: bool,
    pub pick_on_bounds: Option<bool>,
    pub view_order: f64,
    pub disable: bool,
    pub focus_traversable: bool,
    pub focus_by_mouse: bool,
    pub min_w: f64,
    pub min_h: f64,
    pub pref_w: f64,
    pub pref_h: f64,
    pub max_w: f64,
    pub max_h: f64,
    pub snap_to_pixel: bool,
    pub constraints: Constraints,
    /// A shape node used as clip (not part of the tree).
    pub clip: Option<NodeId>,
    pub clip_of: Option<NodeId>,
    pub cache_hint: bool,
    /// Bumped by every repaint request of this node: what a cached picture of it was drawn from (see `paint::LayerCache`).
    pub paint_version: u32,
    pub blend: Option<skia_safe::BlendMode>,
    // behaviour
    pub listeners: Vec<(Prop, u64, Listener)>,
    pub handlers: Vec<crate::event::Handler>,
    pub data: HashMap<std::any::TypeId, Rc<dyn Any>>,
    pub props: HashMap<String, Rc<dyn Any>>,
    pub tooltip: Option<Rc<crate::popup::Tooltip>>,
    pub context_menu: Option<Rc<Vec<crate::popup::MenuItem>>>,
    pub internal: bool,
    /// For popups: where selectors, looked-up colours and fonts continue (the owner).
    pub style_parent: Option<NodeId>,
    // caches
    pub style_dirty: bool,
    pub subtree_style_dirty: bool,
    pub layout_dirty: bool,
    pub child_layout_dirty: bool,
    pub size_cache: [Cell<(f64, f64, u64)>; 4],
    pub baseline_cache: Cell<(f64, u64)>,
}

impl Node {
    pub fn new(generation: u32, kind: Kind, type_name: &'static str) -> Node {
        Node {
            generation,
            alive: true,
            parent: None,
            children: Vec::new(),
            kind,
            type_name,
            classes: Vec::new(),
            id: None,
            inline: "".into(),
            inline_decls: Rc::new(Vec::new()),
            pseudo: 0,
            extra_pseudo: Vec::new(),
            user: UserValues::default(),
            style: Rc::new(Computed::default()),
            layout_x: 0.0,
            layout_y: 0.0,
            width: 0.0,
            height: 0.0,
            translate_x: 0.0,
            translate_y: 0.0,
            scale_x: 1.0,
            scale_y: 1.0,
            rotate: 0.0,
            opacity: 1.0,
            visible: true,
            managed: true,
            mouse_transparent: false,
            pick_on_bounds: None,
            view_order: 0.0,
            disable: false,
            focus_traversable: false,
            focus_by_mouse: false,
            min_w: USE_COMPUTED_SIZE,
            min_h: USE_COMPUTED_SIZE,
            pref_w: USE_COMPUTED_SIZE,
            pref_h: USE_COMPUTED_SIZE,
            max_w: USE_COMPUTED_SIZE,
            max_h: USE_COMPUTED_SIZE,
            snap_to_pixel: true,
            constraints: Constraints::default(),
            clip: None,
            clip_of: None,
            cache_hint: false,
            paint_version: 0,
            blend: None,
            listeners: Vec::new(),
            handlers: Vec::new(),
            data: HashMap::new(),
            props: HashMap::new(),
            tooltip: None,
            context_menu: None,
            internal: false,
            style_parent: None,
            style_dirty: true,
            subtree_style_dirty: true,
            layout_dirty: true,
            child_layout_dirty: true,
            size_cache: Default::default(),
            baseline_cache: Cell::new((0.0, 0)),
        }
    }
}

/// Solid color helper used by constructors.
pub fn color_paint(c: Rgba) -> Paint {
    Paint::Color(c)
}
