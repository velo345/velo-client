//! The scene graph: an arena of nodes behind copyable [`NodeId`] handles, stylesheets, listeners, windows and the
//! work queue (`Platform.runLater`). Layout is in `layout.rs`, input in `event.rs`, painting in `paint.rs`.

use std::any::{Any, TypeId};
use std::cell::Cell;
use std::collections::VecDeque;
use std::rc::Rc;
use std::sync::mpsc;
use std::sync::Arc;

use crate::css::Stylesheet;
use crate::geom::{Bounds, Point};
use crate::node::{Geometry, pseudo, Cursor, Kind, Listener, Node, NodeId, Prop};
use crate::style::{self, Computed};

/// The Java launcher's stylesheet, unchanged.
pub const LAUNCHER_CSS: &str = include_str!("../../../launcher/src/main/resources/net/veloclient/launcher/launcher.css");
/// The 2026 look on top of it: tokens (`-v-*`), the parts (`.v-*`) and flat surfaces for the older pages.
pub const REDESIGN_CSS: &str = include_str!("../assets/redesign.css");
/// The design pass: spacing, radii and Home, loaded after `redesign.css` so it wins.
pub const DESIGN_CSS: &str = include_str!("../assets/design.css");
/// The redesigned screens, one sheet per area.
pub const AREA_CSS: [(&str, &str); 3] = [
    ("profiles.css", include_str!("../assets/profiles.css")),
    ("shop.css", include_str!("../assets/shop.css")),
    ("pages.css", include_str!("../assets/pages.css")),
];
/// JavaFX's default theme (from javafx-controls 21): the user-agent stylesheet.
const MODENA_CSS: &str = include_str!("../assets/modena.css");

#[derive(Clone, Copy, PartialEq, Eq, Hash, Debug)]
pub struct WindowId(pub usize);

/// Settings of a window (`Stage`).
#[derive(Clone)]
pub struct WindowSpec {
    pub title: String,
    pub width: f64,
    pub height: f64,
    pub min_width: f64,
    pub min_height: f64,
    /// `StageStyle.UNDECORATED`
    pub undecorated: bool,
    /// `StageStyle.TRANSPARENT`: no background of its own
    pub transparent: bool,
    pub resizable: bool,
    pub always_on_top: bool,
    /// PNG bytes for the taskbar icon.
    pub icon: Option<Arc<Vec<u8>>>,
    pub app_id: String,
    /// Decides position and size when the window opens, from the screens (primary first); see `window_placement`.
    pub placement: Option<std::sync::Arc<dyn Fn(&[crate::geom::Bounds]) -> crate::window_placement::Placement + Send + Sync>>,
}

impl Default for WindowSpec {
    fn default() -> Self {
        WindowSpec {
            title: "Velo Client Launcher".into(),
            width: 1100.0,
            height: 680.0,
            min_width: 0.0,
            min_height: 0.0,
            undecorated: false,
            transparent: false,
            resizable: true,
            always_on_top: false,
            icon: None,
            app_id: "velo-launcher".into(),
            placement: None,
        }
    }
}

/// Things only the real window can do; the window loop picks these up.
#[derive(Clone, Debug)]
pub enum WindowRequest {
    Close,
    Minimize,
    SetTitle(String),
    SetSize(f64, f64),
    SetPosition(f64, f64),
    SetMaximized(bool),
    /// Let the window manager move the window (during a mouse press).
    DragMove,
    DragResize(Cursor),
    Show,
    Hide,
    RequestFocus,
}

#[derive(Default, Clone, Copy, Debug)]
pub struct ScreenInfo {
    pub bounds: Bounds,
    pub scale: f64,
}

pub(crate) struct Win {
    pub spec: WindowSpec,
    pub root: NodeId,
    /// Popups, dialogs, tooltips: drawn above the scene, picked first.
    pub overlays: Vec<NodeId>,
    pub width: f64,
    pub height: f64,
    pub scale: f64,
    pub x: f64,
    pub y: f64,
    pub maximized: bool,
    pub iconified: bool,
    pub focused: bool,
    pub focus_owner: Option<NodeId>,
    pub needs_paint: bool,
    pub requests: Vec<WindowRequest>,
    pub alive: bool,
    /// `Scene.setCursor`
    pub cursor: Option<Cursor>,
    /// Wins over node cursors (resize edges).
    pub cursor_override: Option<Cursor>,
    /// `setOnCloseRequest`: return false to keep the window.
    pub on_close: Option<Rc<dyn Fn(&mut Ui) -> bool>>,
    pub listeners: Vec<(WindowProp, Rc<dyn Fn(&mut Ui)>)>,
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum WindowProp {
    Size,
    Position,
    Maximized,
    Iconified,
    Focused,
    FocusOwner,
}

/// A queued job and the name of its closure (for the perf log: which job held the thread up).
type Task = (Box<dyn FnOnce(&mut Ui)>, &'static str);
type SendTask = (Box<dyn FnOnce(&mut Ui) + Send>, &'static str);

/// `Platform.runLater` from any thread.
#[derive(Clone)]
pub struct UiHandle {
    sender: mpsc::Sender<SendTask>,
    waker: Arc<std::sync::Mutex<Option<Box<dyn Fn() + Send>>>>,
}

impl UiHandle {
    pub fn run_later<F: FnOnce(&mut Ui) + Send + 'static>(&self, task: F) {
        if self.sender.send((Box::new(task), std::any::type_name::<F>())).is_ok() {
            if let Ok(waker) = self.waker.lock() {
                if let Some(wake) = waker.as_ref() {
                    wake();
                }
            }
        }
    }
}

pub struct Ui {
    pub(crate) nodes: Vec<Node>,
    free: Vec<u32>,
    pub(crate) ua: Rc<Stylesheet>,
    pub(crate) author: Rc<Stylesheet>,
    author_sources: Vec<(String, String)>,
    pub(crate) windows: Vec<Win>,
    tasks: VecDeque<Task>,
    receiver: mpsc::Receiver<SendTask>,
    handle: UiHandle,
    /// Nodes whose size changed in this layout pass.
    pub(crate) resized: Vec<NodeId>,
    next_listener: u64,
    /// Bumped on every change that can move something.
    pub(crate) layout_requested: bool,
    pub(crate) style_requested: bool,
    pub(crate) input: crate::event::InputState,
    pub(crate) anim: crate::anim::Animator,
    pub(crate) popups: crate::popup::Popups,
    pub(crate) toggle_groups: u32,
    pub(crate) screens: Vec<ScreenInfo>,
    /// The clipboard when there is no system one (headless tests).
    pub(crate) clipboard: crate::clipboard::Clipboard,
    pub(crate) quit: Cell<bool>,
    wake_after: Cell<Option<std::time::Duration>>,
    pub(crate) accelerators: Vec<(WindowId, crate::event::KeyCode, crate::event::Modifiers, Rc<dyn Fn(&mut Ui)>)>,
    /// ScrollBar/Slider track geometry.
    pub(crate) slider_geom: std::collections::HashMap<NodeId, (f64, f64, f64)>,
    pub(crate) popup_closed_at: std::collections::HashMap<NodeId, std::time::Instant>,
    pub(crate) caret_epoch: Cell<Option<std::time::Instant>>,
    pub(crate) started: std::time::Instant,
    /// Fixed time for animated content (snapshots, tests).
    pub(crate) fixed_clock: Option<u64>,
    pub(crate) frame_deadline: std::collections::HashMap<usize, std::time::Duration>,
    timer_deadline: Cell<Option<std::time::Instant>>,
    pub(crate) pending_choosers: std::collections::HashMap<u64, Box<dyn FnOnce(&mut Ui, Vec<std::path::PathBuf>)>>,
    pub(crate) chooser_serial: u64,
    pub(crate) backdrop: crate::glass::backdrop::Shared,
    /// The blurred copy of the 3D place behind the window, and the node the sharp one is shown in: what frosted
    /// panels look through. None while no place is on screen.
    pub(crate) frost_source: Option<(skia_safe::Image, NodeId)>,
    /// Pictures of filtered leaf nodes and the GPU copies of canvases, kept between frames (paint.rs).
    pub(crate) paint_cache: crate::paint::PaintCache,
}

impl Default for Ui {
    fn default() -> Self {
        Ui::new()
    }
}

impl Ui {
    /// A scene graph with the launcher's stylesheet loaded and no window yet.
    pub fn new() -> Ui {
        let mut ui = Ui::bare();
        ui.add_stylesheet("launcher.css", LAUNCHER_CSS);
        ui.add_stylesheet("redesign.css", REDESIGN_CSS);
        ui.add_stylesheet("design.css", DESIGN_CSS);
        for (name, css) in AREA_CSS {
            ui.add_stylesheet(name, css);
        }
        ui
    }

    /// Only the user-agent stylesheet.
    pub fn bare() -> Ui {
        let (sender, receiver) = mpsc::channel();
        thread_local! {
            static UA: Rc<Stylesheet> = Rc::new({
                let mut sheet = Stylesheet::parse(MODENA_CSS);
                sheet.append(crate::controls::ENGINE_CSS);
                sheet
            });
        }
        Ui {
            nodes: Vec::new(),
            free: Vec::new(),
            ua: UA.with(Rc::clone),
            author: Rc::new(Stylesheet::default()),
            author_sources: Vec::new(),
            windows: Vec::new(),
            tasks: VecDeque::new(),
            receiver,
            handle: UiHandle { sender, waker: Arc::new(std::sync::Mutex::new(None)) },
            resized: Vec::new(),
            next_listener: 1,
            layout_requested: true,
            style_requested: true,
            input: Default::default(),
            anim: Default::default(),
            popups: Default::default(),
            toggle_groups: 0,
            screens: Vec::new(),
            clipboard: Default::default(),
            quit: Cell::new(false),
            wake_after: Cell::new(None),
            accelerators: Vec::new(),
            slider_geom: Default::default(),
            popup_closed_at: Default::default(),
            caret_epoch: Cell::new(None),
            started: std::time::Instant::now(),
            fixed_clock: None,
            frame_deadline: Default::default(),
            paint_cache: Default::default(),
            timer_deadline: Cell::new(None),
            pending_choosers: Default::default(),
            chooser_serial: 0,
            backdrop: Default::default(),
            frost_source: None,
        }
    }

    // ---- stylesheets ----

    /// `scene.getStylesheets().add(...)`; a name already present is replaced.
    pub fn add_stylesheet(&mut self, name: &str, css: &str) {
        self.author_sources.retain(|s| s.0 != name);
        self.author_sources.push((name.to_string(), css.to_string()));
        self.rebuild_author();
    }

    pub fn remove_stylesheet(&mut self, name: &str) {
        let before = self.author_sources.len();
        self.author_sources.retain(|s| s.0 != name);
        if before != self.author_sources.len() {
            self.rebuild_author();
        }
    }

    fn rebuild_author(&mut self) {
        let mut sheet = Stylesheet::default();
        for (_, css) in &self.author_sources {
            sheet.append(css);
        }
        self.author = Rc::new(sheet);
        self.restyle_all();
    }

    pub(crate) fn restyle_all(&mut self) {
        for n in &mut self.nodes {
            n.style_dirty = true;
            n.subtree_style_dirty = true;
        }
        self.style_requested = true;
    }

    // ---- arena ----

    pub(crate) fn alloc(&mut self, kind: Kind, type_name: &'static str) -> NodeId {
        if let Some(index) = self.free.pop() {
            let generation = self.nodes[index as usize].generation + 1;
            self.nodes[index as usize] = Node::new(generation, kind, type_name);
            NodeId { index, generation }
        } else {
            self.nodes.push(Node::new(1, kind, type_name));
            NodeId { index: self.nodes.len() as u32 - 1, generation: 1 }
        }
    }

    #[inline]
    pub(crate) fn get(&self, id: NodeId) -> Option<&Node> {
        self.nodes.get(id.index as usize).filter(|n| n.alive && n.generation == id.generation)
    }

    #[inline]
    pub(crate) fn get_mut(&mut self, id: NodeId) -> Option<&mut Node> {
        self.nodes.get_mut(id.index as usize).filter(|n| n.alive && n.generation == id.generation)
    }

    /// Panics on a disposed handle; engine code only calls this with live ones.
    #[inline]
    pub(crate) fn n(&self, id: NodeId) -> &Node {
        &self.nodes[id.index as usize]
    }

    #[inline]
    pub(crate) fn n_mut(&mut self, id: NodeId) -> &mut Node {
        &mut self.nodes[id.index as usize]
    }

    pub fn exists(&self, id: NodeId) -> bool {
        self.get(id).is_some()
    }

    /// Frees a node and everything below it. Handles to them go stale (using them does nothing).
    pub fn dispose(&mut self, id: NodeId) {
        if self.get(id).is_none() {
            return;
        }
        self.detach(id);
        self.free_subtree(id);
    }

    fn free_subtree(&mut self, id: NodeId) {
        let Some(node) = self.get(id) else { return };
        let mut below = node.children.clone();
        below.extend(node.clip);
        for child in below {
            self.free_subtree(child);
        }
        self.input.forget(id);
        self.slider_geom.remove(&id);
        self.popup_closed_at.remove(&id);
        for w in &mut self.windows {
            if w.focus_owner == Some(id) {
                w.focus_owner = None;
            }
        }
        let n = &mut self.nodes[id.index as usize];
        n.alive = false;
        n.children = Vec::new();
        n.handlers = Vec::new();
        n.listeners = Vec::new();
        n.data = Default::default();
        n.props = Default::default();
        n.kind = Kind::Region;
        n.style = Rc::new(Computed::default());
        self.free.push(id.index);
    }

    // ---- tree ----

    pub fn parent(&self, id: NodeId) -> Option<NodeId> {
        self.get(id)?.parent
    }

    /// `getChildrenUnmodifiable()` (internal skin nodes included).
    pub fn children(&self, id: NodeId) -> Vec<NodeId> {
        self.get(id).map(|n| n.children.clone()).unwrap_or_default()
    }

    /// `getChildren()` as the screen added them (without the engine's own parts).
    pub fn content_children(&self, id: NodeId) -> Vec<NodeId> {
        self.get(id).map(|n| n.children.iter().copied().filter(|c| !self.n(*c).internal).collect()).unwrap_or_default()
    }

    pub fn is_ancestor(&self, ancestor: NodeId, of: NodeId) -> bool {
        let mut at = Some(of);
        while let Some(id) = at {
            if id == ancestor {
                return true;
            }
            at = self.parent(id);
        }
        false
    }

    pub(crate) fn detach(&mut self, child: NodeId) {
        let Some(parent) = self.get(child).and_then(|n| n.parent) else { return };
        if let Some(p) = self.get_mut(parent) {
            p.children.retain(|c| *c != child);
            self.forget_slot(parent, child);
        }
        self.n_mut(child).parent = None;
        self.unhover(child);
        self.request_layout(parent);
        self.notify(child, Prop::Parent);
        self.notify_scene(child);
        self.notify(parent, Prop::Children);
    }

    /// Drops a named slot (graphic, BorderPane side, content) that held `child`.
    fn forget_slot(&mut self, parent: NodeId, child: NodeId) {
        let gone = |slot: &mut Option<NodeId>| {
            if *slot == Some(child) {
                *slot = None;
            }
        };
        match &mut self.n_mut(parent).kind {
            Kind::Labeled(l) => gone(&mut l.graphic),
            Kind::BorderPane(b) => {
                gone(&mut b.top);
                gone(&mut b.left);
                gone(&mut b.center);
                gone(&mut b.right);
                gone(&mut b.bottom);
            }
            Kind::Titled(t) => gone(&mut t.content),
            Kind::Scroll(s) => gone(&mut s.content),
            _ => {}
        }
    }

    pub(crate) fn insert_raw(&mut self, parent: NodeId, index: usize, child: NodeId) {
        if parent == child || self.get(parent).is_none() || self.get(child).is_none() || self.is_ancestor(child, parent) {
            return;
        }
        self.detach(child);
        let p = self.n_mut(parent);
        let at = index.min(p.children.len());
        p.children.insert(at, child);
        let c = self.n_mut(child);
        c.parent = Some(parent);
        c.style_dirty = true;
        c.subtree_style_dirty = true;
        self.mark_style(child);
        self.request_layout(parent);
        self.notify(child, Prop::Parent);
        self.notify_scene(child);
        self.notify(parent, Prop::Children);
    }

    /// `getChildren().add(child)`
    pub fn add(&mut self, parent: NodeId, child: NodeId) {
        self.insert(parent, usize::MAX, child);
    }

    /// `getChildren().add(index, child)`
    pub fn insert(&mut self, parent: NodeId, index: usize, child: NodeId) {
        self.insert_raw(parent, index, child);
    }

    /// `getChildren().addAll(...)`
    pub fn add_all(&mut self, parent: NodeId, children: &[NodeId]) {
        for c in children {
            self.add(parent, *c);
        }
    }

    /// `getChildren().remove(child)`: detaches, keeps it alive.
    pub fn remove(&mut self, parent: NodeId, child: NodeId) {
        if self.parent(child) == Some(parent) {
            self.detach(child);
        }
    }

    /// `getChildren().setAll(...)`: the old children are only detached (they can be added again).
    pub fn set_children(&mut self, parent: NodeId, children: &[NodeId]) {
        for old in self.content_children(parent) {
            if !children.contains(&old) {
                self.detach(old);
            }
        }
        for c in children {
            if self.parent(*c) == Some(parent) {
                self.detach(*c);
            }
            self.add(parent, *c);
        }
    }

    /// `setAll` for lists that are built anew each time: old children that aren't in `children` are freed.
    pub fn rebuild(&mut self, parent: NodeId, children: &[NodeId]) {
        let old = self.content_children(parent);
        self.set_children(parent, children);
        for o in old {
            if !children.contains(&o) && self.get(o).is_some_and(|n| n.parent.is_none()) {
                self.dispose(o);
            }
        }
    }

    /// `getChildren().clear()` (frees nothing).
    pub fn clear_children(&mut self, parent: NodeId) {
        self.set_children(parent, &[]);
    }

    /// `getChildren().indexOf`
    pub fn index_of(&self, parent: NodeId, child: NodeId) -> Option<usize> {
        self.get(parent)?.children.iter().position(|c| *c == child)
    }

    /// `node.lookup(".class")` / `"#id"`: first match below (and including) `id`.
    pub fn lookup(&self, id: NodeId, selector: &str) -> Option<NodeId> {
        self.lookup_all(id, selector).first().copied()
    }

    /// `node.lookupAll(...)` for `.class` and `#id` selectors.
    pub fn lookup_all(&self, id: NodeId, selector: &str) -> Vec<NodeId> {
        let mut out = Vec::new();
        let mut stack = vec![id];
        while let Some(at) = stack.pop() {
            let Some(n) = self.get(at) else { continue };
            let hit = match selector.split_at(1.min(selector.len())) {
                (".", class) => n.classes.iter().any(|c| c == class),
                ("#", name) => n.id.as_deref() == Some(name),
                _ => n.type_name == selector,
            };
            if hit {
                out.push(at);
            }
            stack.extend(n.children.iter().rev().copied());
        }
        out
    }

    /// Visible nodes below (and including) `id` that satisfy `test`, in tree order.
    pub fn lookup_all_where(&self, id: NodeId, test: impl Fn(&Ui, NodeId) -> bool) -> Vec<NodeId> {
        let mut out = Vec::new();
        let mut stack = vec![id];
        while let Some(at) = stack.pop() {
            let Some(n) = self.get(at) else { continue };
            if !n.visible {
                continue;
            }
            if test(self, at) {
                out.push(at);
            }
            stack.extend(n.children.iter().rev().copied());
        }
        out
    }

    /// The window a node is shown in (`getScene() != null`).
    pub fn window_of(&self, id: NodeId) -> Option<WindowId> {
        let mut at = id;
        loop {
            let n = self.get(at)?;
            if let Some(p) = n.parent {
                at = p;
            } else if let Some(owner) = n.clip_of {
                at = owner;
            } else {
                break;
            }
        }
        self.windows
            .iter()
            .position(|w| w.alive && (w.root == at || w.overlays.contains(&at)))
            .map(WindowId)
    }

    pub(crate) fn notify_scene(&mut self, id: NodeId) {
        let mut stack = vec![id];
        let mut with = Vec::new();
        while let Some(at) = stack.pop() {
            let Some(n) = self.get(at) else { continue };
            if n.listeners.iter().any(|l| l.0 == Prop::Scene) {
                with.push(at);
            }
            stack.extend(n.children.iter().copied());
        }
        for at in with {
            self.notify(at, Prop::Scene);
        }
    }

    // ---- dirtiness ----

    /// `requestLayout()`
    pub fn request_layout(&mut self, id: NodeId) {
        if crate::perf::enabled() {
            let mut chain = String::from("layout ");
            let mut up = Some(id);
            for _ in 0..4 {
                let Some(n) = up else { break };
                chain += &format!("{}/", self.classes(n).join("."));
                up = self.parent(n);
            }
            crate::perf::count(chain);
        }
        let mut at = Some(id);
        let mut first = true;
        while let Some(i) = at {
            let Some(n) = self.get_mut(i) else { break };
            n.layout_dirty = true;
            if !first {
                n.child_layout_dirty = true;
            }
            for c in &n.size_cache {
                c.set((0.0, 0.0, 0));
            }
            n.baseline_cache.set((0.0, 0));
            first = false;
            at = n.parent.or(n.clip_of);
        }
        self.layout_requested = true;
        self.request_paint(id);
    }

    pub fn request_paint(&mut self, id: NodeId) {
        if crate::perf::enabled() {
            let mut chain = String::new();
            let mut at = Some(id);
            for _ in 0..5 {
                let Some(n) = at else { break };
                chain += &format!("{}/", self.classes(n).join("."));
                at = self.parent(n);
            }
            crate::perf::count(chain);
        }
        if let Some(n) = self.get_mut(id) {
            n.paint_version = n.paint_version.wrapping_add(1);
        }
        match self.window_of(id) {
            Some(w) => self.windows[w.0].needs_paint = true,
            None => {}
        }
    }

    pub(crate) fn mark_style(&mut self, id: NodeId) {
        if let Some(n) = self.get_mut(id) {
            n.style_dirty = true;
        }
        let mut at = Some(id);
        while let Some(i) = at {
            let Some(n) = self.get_mut(i) else { break };
            n.subtree_style_dirty = true;
            at = n.parent.or(n.clip_of);
        }
        self.style_requested = true;
        self.request_paint(id);
    }

    // ---- restyle (applyCss) ----

    /// `applyCss()`: computes the styles of `id` and below (ancestors first).
    pub fn apply_css(&mut self, id: NodeId) {
        let mut chain = Vec::new();
        let mut at = self.parent(id);
        while let Some(p) = at {
            chain.push(p);
            at = self.parent(p);
        }
        for p in chain.into_iter().rev() {
            if self.n(p).style_dirty {
                self.restyle_one(p);
                let children = self.n(p).children.clone();
                for c in children {
                    self.n_mut(c).style_dirty = true;
                    self.n_mut(c).subtree_style_dirty = true;
                }
            }
        }
        self.restyle_tree(id, false);
    }

    pub(crate) fn restyle_tree(&mut self, id: NodeId, force: bool) {
        let Some(n) = self.get(id) else { return };
        let dirty = force || n.style_dirty;
        if !dirty && !n.subtree_style_dirty {
            return;
        }
        if dirty {
            self.restyle_one(id);
        }
        let n = self.n_mut(id);
        n.subtree_style_dirty = false;
        let mut below = n.children.clone();
        below.extend(n.clip);
        for c in below {
            self.restyle_tree(c, dirty);
        }
    }

    fn restyle_one(&mut self, id: NodeId) {
        let disabled = {
            let n = self.n(id);
            n.disable || n.parent.is_some_and(|p| self.n(p).pseudo & pseudo::DISABLED != 0)
        };
        let n = self.n_mut(id);
        if disabled {
            n.pseudo |= pseudo::DISABLED;
        } else {
            n.pseudo &= !pseudo::DISABLED;
        }
        let decls = style::cascade(&self.nodes, id.index, &self.ua, &self.author);
        let computed = style::compute(&self.nodes, id.index, decls);
        let node = self.n(id);
        let old = &node.style;
        let moved = old.font != computed.font
            || old.padding != computed.padding
            || old.border_insets() != computed.border_insets()
            || old.spacing != computed.spacing
            || old.hgap != computed.hgap
            || old.vgap != computed.vgap
            || old.alignment != computed.alignment
            || old.wrap_text != computed.wrap_text
            || old.content_display != computed.content_display
            || old.graphic_text_gap != computed.graphic_text_gap
            || old.label_padding != computed.label_padding
            || old.shape != computed.shape
            || old.line_spacing != computed.line_spacing
            || old.stroke_width != computed.stroke_width
            || (old.min_w, old.min_h, old.pref_w, old.pref_h, old.max_w, old.max_h)
                != (computed.min_w, computed.min_h, computed.pref_w, computed.pref_h, computed.max_w, computed.max_h)
            || old.fit_to_width != computed.fit_to_width
            || old.fit_to_height != computed.fit_to_height
            || old.hbar_policy != computed.hbar_policy
            || old.vbar_policy != computed.vbar_policy;
        let n = self.n_mut(id);
        // the stylesheet wins over what code set on a Rectangle, as for any styleable property
        let mut resized = false;
        if let Kind::Shape(geometry) = &mut n.kind {
          if let Geometry::Rect { arc_width, arc_height, .. } = &mut **geometry {
            for (field, css) in [(arc_width, computed.arc_width), (arc_height, computed.arc_height)] {
                if let Some(v) = css.filter(|v| *v != *field) {
                    *field = v;
                    resized = true;
                }
            }
          }
        }
        n.style = Rc::new(computed);
        n.style_dirty = false;
        if moved || resized {
            self.request_layout(id);
        }
    }

    // ---- pseudo classes ----

    pub(crate) fn set_pseudo_bit(&mut self, id: NodeId, bit: u32, on: bool) {
        let Some(n) = self.get_mut(id) else { return };
        let before = n.pseudo;
        if on {
            n.pseudo |= bit;
        } else {
            n.pseudo &= !bit;
        }
        if before != n.pseudo {
            self.mark_style(id);
        }
    }

    pub(crate) fn has_pseudo_bit(&self, id: NodeId, bit: u32) -> bool {
        self.get(id).is_some_and(|n| n.pseudo & bit != 0)
    }

    /// `pseudoClassStateChanged(PseudoClass.getPseudoClass(name), on)`
    pub fn set_pseudo_class(&mut self, id: NodeId, name: &str, on: bool) {
        if let Some(bit) = pseudo::bit(name) {
            self.set_pseudo_bit(id, bit, on);
            return;
        }
        let Some(n) = self.get_mut(id) else { return };
        let has = n.extra_pseudo.iter().any(|p| p == name);
        if on != has {
            if on {
                n.extra_pseudo.push(name.to_string());
            } else {
                n.extra_pseudo.retain(|p| p != name);
            }
            self.mark_style(id);
        }
    }

    pub(crate) fn unhover(&mut self, id: NodeId) {
        self.input.unhover_subtree(id);
        let mut stack = vec![id];
        while let Some(at) = stack.pop() {
            let Some(n) = self.get_mut(at) else { continue };
            n.pseudo &= !(pseudo::HOVER | pseudo::PRESSED);
            stack.extend(n.children.iter().copied());
        }
    }

    // ---- listeners ----

    /// Adds a change listener; the returned token removes it.
    pub fn listen(&mut self, id: NodeId, prop: Prop, listener: impl Fn(&mut Ui, NodeId) + 'static) -> u64 {
        let token = self.next_listener;
        self.next_listener += 1;
        if let Some(n) = self.get_mut(id) {
            n.listeners.push((prop, token, Rc::new(listener)));
        }
        token
    }

    pub fn unlisten(&mut self, id: NodeId, token: u64) {
        if let Some(n) = self.get_mut(id) {
            n.listeners.retain(|l| l.1 != token);
        }
    }

    pub(crate) fn notify(&mut self, id: NodeId, prop: Prop) {
        let Some(n) = self.get(id) else { return };
        if n.listeners.is_empty() {
            return;
        }
        let found: Vec<Listener> = n.listeners.iter().filter(|l| l.0 == prop).map(|l| l.2.clone()).collect();
        for l in found {
            l(self, id);
        }
    }

    // ---- per-node data ----

    /// Keeps one value of type `T` on the node (a screen's state, a controller).
    pub fn set_data<T: 'static>(&mut self, id: NodeId, value: T) {
        if let Some(n) = self.get_mut(id) {
            n.data.insert(TypeId::of::<T>(), Rc::new(value));
        }
    }

    pub fn data<T: 'static>(&self, id: NodeId) -> Option<Rc<T>> {
        self.get(id)?.data.get(&TypeId::of::<T>()).and_then(|v| v.clone().downcast::<T>().ok())
    }

    /// `getProperties().put(key, value)`
    pub fn put_property(&mut self, id: NodeId, key: &str, value: impl Any) {
        if let Some(n) = self.get_mut(id) {
            n.props.insert(key.to_string(), Rc::new(value));
        }
    }

    pub fn property<T: 'static>(&self, id: NodeId, key: &str) -> Option<Rc<T>> {
        self.get(id)?.props.get(key).and_then(|v| v.clone().downcast::<T>().ok())
    }

    pub fn has_property(&self, id: NodeId, key: &str) -> bool {
        self.get(id).is_some_and(|n| n.props.contains_key(key))
    }

    pub fn remove_property(&mut self, id: NodeId, key: &str) {
        if let Some(n) = self.get_mut(id) {
            n.props.remove(key);
        }
    }

    // ---- work queue ----

    /// `Platform.runLater` on the UI thread.
    pub fn run_later<F: FnOnce(&mut Ui) + 'static>(&mut self, task: F) {
        self.tasks.push_back((Box::new(task), std::any::type_name::<F>()));
        self.wake();
    }

    /// For other threads.
    pub fn handle(&self) -> UiHandle {
        self.handle.clone()
    }

    pub(crate) fn set_waker(&mut self, wake: Box<dyn Fn() + Send>) {
        if let Ok(mut w) = self.handle.waker.lock() {
            *w = Some(wake);
        }
    }

    pub(crate) fn wake_public(&self) {
        self.wake();
    }

    /// Asks for a pulse after `delay` (tooltips and other timed things).
    pub(crate) fn arm_timer(&self, delay: std::time::Duration) {
        let at = std::time::Instant::now() + delay;
        self.timer_deadline.set(Some(self.timer_deadline.get().map_or(at, |d| d.min(at))));
    }

    /// When the next timed work is due, if any (cleared by reading).
    pub(crate) fn take_deadline(&self) -> Option<std::time::Instant> {
        self.timer_deadline.take()
    }

    /// Freezes the clock animated images and spinners run on (snapshots).
    pub fn set_fixed_clock(&mut self, ms: Option<u64>) {
        self.fixed_clock = ms;
    }

    /// One pulse of the toolkit: queued work, animations, tooltip delays, then styles and layout.
    /// `dt_ms` overrides the elapsed time (tests). Returns true while something keeps running.
    pub fn pulse(&mut self, dt_ms: Option<f64>) -> bool {
        self.run_tasks();
        let active = self.tick(std::time::Instant::now(), dt_ms);
        self.tooltip_tick();
        self.layout();
        crate::scene3d::view::render_dirty(self);
        let waiting = self.has_tasks();
        self.wake_after.set(if waiting { Some(std::time::Duration::ZERO) } else { self.anim.wake_interval(crate::render_gate::active(), &crate::render_gate::is_gated) });
        active || self.has_tasks()
    }

    /// Between two pulses: queued work, layout and changed 3D scenes, without moving the animations (work that came from
    /// another thread while only slow decorations run must not cost an extra animation step and frame).
    pub(crate) fn run_between_pulses(&mut self) {
        self.run_tasks();
        self.layout();
        crate::scene3d::view::render_dirty(self);
    }

    /// How long the window loop may sleep after the last pulse (see [`Animator::wake_interval`]).
    pub fn wake_after(&self) -> Option<std::time::Duration> {
        self.wake_after.get()
    }

    pub fn needs_paint(&self, win: WindowId) -> bool {
        self.windows.get(win.0).is_some_and(|w| w.alive && w.needs_paint)
    }

    fn wake(&self) {
        if let Ok(w) = self.handle.waker.lock() {
            if let Some(w) = w.as_ref() {
                w();
            }
        }
    }

    /// Runs queued work; tasks queued while running wait for the next call (like a new pulse).
    pub fn run_tasks(&mut self) {
        while let Ok((task, name)) = self.receiver.try_recv() {
            self.tasks.push_back((task, name));
        }
        let count = self.tasks.len();
        for _ in 0..count {
            if let Some((task, name)) = self.tasks.pop_front() {
                if crate::perf::enabled() {
                    let began = std::time::Instant::now();
                    task(self);
                    let took = began.elapsed();
                    if took.as_micros() > 3000 {
                        crate::perf::mark(format!("slow_task {} {name}", took.as_micros()));
                    }
                } else {
                    task(self);
                }
            }
        }
    }

    /// Also takes in what other threads sent: left in the channel, their work waited for the next pulse, which with only
    /// a far planned stop running was seconds away (or the next click).
    pub(crate) fn has_tasks(&mut self) -> bool {
        while let Ok(task) = self.receiver.try_recv() {
            self.tasks.push_back((task.0, task.1));
        }
        !self.tasks.is_empty()
    }

    /// `Platform.exit()`
    pub fn exit(&mut self) {
        self.quit.set(true);
        self.wake();
    }

    pub fn exit_requested(&self) -> bool {
        self.quit.get()
    }

    // ---- clipboard ----

    /// `Clipboard.getSystemClipboard().getString()`
    pub fn clipboard_text(&mut self) -> Option<String> {
        self.clipboard.get_string()
    }

    /// `content.putString(...)`
    pub fn set_clipboard_text(&mut self, text: &str) {
        self.clipboard.set_string(text);
    }

    /// `content.putImage(...)`
    pub fn set_clipboard_image(&mut self, image: &crate::image::Image) {
        self.clipboard.set_image(image);
    }

    /// `clipboard.getImage()`
    pub fn clipboard_image(&mut self) -> Option<crate::image::Image> {
        self.clipboard.get_image()
    }

    // ---- windows ----

    /// `stage.setIconified(...)`
    pub fn set_iconified(&mut self, id: WindowId, on: bool) {
        self.window_request(id, if on { WindowRequest::Minimize } else { WindowRequest::Show });
    }

    /// For the offscreen gate only: what the window manager's maximize leaves behind (state and listeners) without one.
    pub fn simulate_maximized(&mut self, id: WindowId, on: bool) {
        if self.windows[id.0].maximized != on {
            self.windows[id.0].maximized = on;
            self.notify_window(id, WindowProp::Maximized);
        }
    }

    pub fn set_maximized(&mut self, id: WindowId, on: bool) {
        self.window_request(id, WindowRequest::SetMaximized(on));
    }

    pub fn set_title(&mut self, id: WindowId, title: &str) {
        self.window_request(id, WindowRequest::SetTitle(title.to_string()));
    }

    /// A `Stage` with `root` as its scene root. The first window made is the main one.
    pub fn create_window(&mut self, spec: WindowSpec, root: NodeId) -> WindowId {
        let (w, h) = (spec.width, spec.height);
        let win = Win {
            spec,
            root,
            overlays: Vec::new(),
            width: w,
            height: h,
            scale: 1.0,
            x: 0.0,
            y: 0.0,
            maximized: false,
            iconified: false,
            focused: true,
            focus_owner: None,
            needs_paint: true,
            requests: Vec::new(),
            alive: true,
            cursor: None,
            cursor_override: None,
            on_close: None,
            listeners: Vec::new(),
        };
        self.add_class(root, "root");
        let id = match self.windows.iter().position(|w| !w.alive) {
            Some(i) => {
                self.windows[i] = win;
                WindowId(i)
            }
            None => {
                self.windows.push(win);
                WindowId(self.windows.len() - 1)
            }
        };
        self.mark_style(root);
        self.request_layout(root);
        // a tree built before its window: its `sceneProperty` listeners hear about it now
        self.notify_scene(root);
        self.wake();
        id
    }

    pub fn close_window(&mut self, id: WindowId) {
        let mut roots = Vec::new();
        if let Some(w) = self.windows.get_mut(id.0) {
            w.alive = false;
            roots.push(w.root);
            roots.extend(w.overlays.iter().copied());
        }
        for root in roots {
            self.notify_scene(root);
        }
        if id.0 == 0 {
            self.quit.set(true);
        }
        self.wake();
    }

    /// The user asked to close the window (title bar, Alt+F4, our own button).
    pub fn request_close(&mut self, id: WindowId) {
        let handler = self.windows.get(id.0).and_then(|w| w.on_close.clone());
        let close = handler.map_or(true, |h| h(self));
        if close {
            self.close_window(id);
        }
    }

    pub fn set_on_close_request(&mut self, id: WindowId, handler: impl Fn(&mut Ui) -> bool + 'static) {
        if let Some(w) = self.windows.get_mut(id.0) {
            w.on_close = Some(Rc::new(handler));
        }
    }

    pub fn window_listen(&mut self, id: WindowId, prop: WindowProp, listener: impl Fn(&mut Ui) + 'static) {
        if let Some(w) = self.windows.get_mut(id.0) {
            w.listeners.push((prop, Rc::new(listener)));
        }
    }

    pub(crate) fn notify_window(&mut self, id: WindowId, prop: WindowProp) {
        let found: Vec<Rc<dyn Fn(&mut Ui)>> = match self.windows.get(id.0) {
            Some(w) => w.listeners.iter().filter(|l| l.0 == prop).map(|l| l.1.clone()).collect(),
            None => return,
        };
        for l in found {
            l(self);
        }
    }

    pub fn window_request(&mut self, id: WindowId, request: WindowRequest) {
        if let Some(w) = self.windows.get_mut(id.0) {
            w.requests.push(request);
        }
        self.wake();
    }

    pub fn window_root(&self, id: WindowId) -> NodeId {
        self.windows.get(id.0).map(|w| w.root).unwrap_or(NodeId::NONE)
    }

    /// Scene size in logical pixels.
    /// `stage.getTitle()`
    pub fn window_title(&self, id: WindowId) -> String {
        self.windows.get(id.0).map(|w| w.spec.title.clone()).unwrap_or_default()
    }

    pub fn window_size(&self, id: WindowId) -> (f64, f64) {
        self.windows.get(id.0).map(|w| (w.width, w.height)).unwrap_or_default()
    }

    pub fn set_window_size(&mut self, id: WindowId, width: f64, height: f64) {
        let Some(w) = self.windows.get_mut(id.0) else { return };
        if (w.width, w.height) == (width, height) {
            return;
        }
        w.width = width;
        w.height = height;
        w.needs_paint = true;
        let roots: Vec<NodeId> = std::iter::once(w.root).chain(w.overlays.iter().copied()).collect();
        for r in roots {
            self.request_layout(r);
        }
        self.notify_window(id, WindowProp::Size);
    }

    pub fn window_position(&self, id: WindowId) -> Point {
        self.windows.get(id.0).map(|w| Point::new(w.x, w.y)).unwrap_or_default()
    }

    pub fn window_scale(&self, id: WindowId) -> f64 {
        self.windows.get(id.0).map(|w| w.scale).unwrap_or(1.0)
    }

    pub fn set_window_scale(&mut self, id: WindowId, scale: f64) {
        let Some(w) = self.windows.get_mut(id.0) else { return };
        if w.scale == scale || scale <= 0.0 {
            return;
        }
        w.scale = scale;
        w.needs_paint = true;
        let root = w.root;
        self.invalidate_layout_below(root);
    }

    fn invalidate_layout_below(&mut self, id: NodeId) {
        let mut stack = vec![id];
        while let Some(at) = stack.pop() {
            self.request_layout(at);
            stack.extend(self.children(at));
        }
    }

    pub fn window_maximized(&self, id: WindowId) -> bool {
        self.windows.get(id.0).is_some_and(|w| w.maximized)
    }

    pub fn window_iconified(&self, id: WindowId) -> bool {
        self.windows.get(id.0).is_some_and(|w| w.iconified)
    }

    pub fn window_focused(&self, id: WindowId) -> bool {
        self.windows.get(id.0).is_some_and(|w| w.focused)
    }

    /// A cursor that wins over every node's (the window frame's resize edges).
    pub fn set_scene_cursor_override(&mut self, id: WindowId, cursor: Option<Cursor>) {
        if let Some(w) = self.windows.get_mut(id.0) {
            w.cursor_override = cursor;
        }
        self.wake();
    }

    pub fn scene_cursor_override(&self, id: WindowId) -> Option<Cursor> {
        self.windows.get(id.0).and_then(|w| w.cursor_override)
    }

    /// `scene.setCursor` (`None` = what the nodes say).
    pub fn set_scene_cursor(&mut self, id: WindowId, cursor: Option<Cursor>) {
        if let Some(w) = self.windows.get_mut(id.0) {
            w.cursor = cursor;
        }
        self.wake();
    }

    pub fn screens(&self) -> &[ScreenInfo] {
        &self.screens
    }

    /// The scale used for pixel snapping where `id` is shown.
    pub(crate) fn snap_scale(&self, id: NodeId) -> f64 {
        self.window_of(id).map(|w| self.windows[w.0].scale).unwrap_or(1.0)
    }
}
