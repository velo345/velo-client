//! Drawing a scene without a window (PNG) and dumping node bounds as JSON, for tests and the geometry gate.

use skia_safe::{surfaces, EncodedImageFormat};

use crate::node::*;
use crate::ui::{Ui, WindowId, WindowSpec};

impl Ui {
    /// A window that is never shown: for snapshots and tests.
    pub fn offscreen(&mut self, root: NodeId, width: f64, height: f64) -> WindowId {
        let win = self.create_window(WindowSpec { width, height, ..Default::default() }, root);
        self.settle();
        win
    }

    /// Runs queued work and layout until nothing changes (without advancing animations).
    pub fn settle(&mut self) {
        for _ in 0..8 {
            self.run_tasks();
            self.layout();
            if !self.has_tasks() {
                break;
            }
        }
    }

    /// The window's scene drawn into a new picture, `scale` device pixels per logical pixel.
    pub fn snapshot(&mut self, win: WindowId, scale: f64) -> Option<crate::image::Image> {
        self.layout();
        let (w, h) = self.window_size(win);
        let info = skia_safe::ImageInfo::new_n32_premul(((w * scale).ceil() as i32, (h * scale).ceil() as i32), None);
        let mut surface = surfaces::raster(&info, None, Some(&crate::paint::surface_props()))?;
        let canvas = surface.canvas();
        canvas.clear(skia_safe::Color::TRANSPARENT);
        canvas.scale((scale as f32, scale as f32));
        self.paint_window(win, canvas);
        Some(crate::image::Image::from_skia(surface.image_snapshot()))
    }

    /// `node.snapshot(...)`: one node (and its subtree) at its layout size.
    pub fn snapshot_node(&mut self, id: NodeId, scale: f64) -> Option<crate::image::Image> {
        self.apply_css(id);
        self.layout_tree(id);
        let b = self.layout_bounds(id);
        let mut surface = surfaces::raster_n32_premul(((b.w * scale).ceil().max(1.0) as i32, (b.h * scale).ceil().max(1.0) as i32))?;
        let canvas = surface.canvas();
        canvas.clear(skia_safe::Color::TRANSPARENT);
        canvas.scale((scale as f32, scale as f32));
        // the node's own place and transforms are not part of its picture
        let m = self.transform_of(id).invert().unwrap_or_default();
        canvas.translate((-b.x as f32, -b.y as f32));
        canvas.concat(&m);
        self.paint_node(canvas, id);
        Some(crate::image::Image::from_skia(surface.image_snapshot()))
    }

    pub fn save_png(&mut self, win: WindowId, path: &std::path::Path) -> std::io::Result<()> {
        let image = self.snapshot(win, 1.0).ok_or_else(|| std::io::Error::other("no surface"))?;
        let data = image.skia().encode(None, EncodedImageFormat::PNG, None).ok_or_else(|| std::io::Error::other("encode"))?;
        std::fs::write(path, data.as_bytes())
    }

    /// Every node's style classes and scene bounds, in the same shape as the Java gate (`gate/ui/DumpUi.java`).
    pub fn dump_bounds(&mut self, win: WindowId) -> serde_json::Value {
        self.dump_bounds_ids(win).0
    }

    /// `dump_bounds`, and the node of every entry (same order): the gate scripts press a node without hitting it.
    pub fn dump_bounds_ids(&mut self, win: WindowId) -> (serde_json::Value, Vec<NodeId>) {
        self.layout();
        let mut out = Vec::new();
        let mut ids = Vec::new();
        let root = self.window_root(win);
        self.dump_node(root, "0".into(), &mut out, &mut ids);
        for (i, o) in self.windows.get(win.0).map(|w| w.overlays.clone()).unwrap_or_default().into_iter().enumerate() {
            self.dump_node(o, format!("o{i}"), &mut out, &mut ids);
        }
        (serde_json::Value::Array(out), ids)
    }

    fn dump_node(&mut self, id: NodeId, path: String, out: &mut Vec<serde_json::Value>, ids: &mut Vec<NodeId>) {
        use serde_json::{json, Map, Value};
        let b = self.bounds_in_scene(id);
        let round = |v: f64| (v * 1000.0).round() / 1000.0;
        let mut o = Map::new();
        o.insert("p".into(), json!(path));
        o.insert("t".into(), json!(self.type_name(id)));
        o.insert("c".into(), json!(self.classes(id)));
        if let Some(i) = self.node_id_string(id) {
            o.insert("id".into(), json!(i));
        }
        o.insert("x".into(), json!(round(b.x)));
        o.insert("y".into(), json!(round(b.y)));
        o.insert("w".into(), json!(round(b.w)));
        o.insert("h".into(), json!(round(b.h)));
        o.insert("v".into(), json!(self.is_visible(id)));
        if std::env::var_os("DUMP_DEBUG").is_some() {
            let (pw, ph, mh, ins) = (self.pref_width(id, -1.0), self.pref_height(id, -1.0), self.min_height(id, -1.0), self.insets(id));
            o.insert("dbg".into(), json!(format!("pw={} ph={} mh={} ins=[{}, {}, {}, {}]", round(pw), round(ph), round(mh), ins.top, ins.right, ins.bottom, ins.left)));
        }
        let Some(n) = self.get(id) else { return };
        let button_bar = n.classes.iter().any(|c| c == "button-bar");
        let kids: Vec<NodeId> = match &n.kind {
            // the bar's buttons only, in the order they are laid out
            _ if button_bar => self.content_children(id).into_iter().flat_map(|c| self.content_children(c)).filter(|&c| self.type_name(c) == "Button").collect(),
            Kind::Labeled(_) | Kind::Menu(_) => {
                let words = self.menu_label(id).unwrap_or(id);
                let graphic = self.graphic(words);
                o.insert("text".into(), json!(self.get_text(words)));
                if let Some(layout) = self.data::<crate::controls::LabelLayout>(words) {
                    let p = self.local_to_scene(words, layout.x, layout.y);
                    o.insert("tx".into(), json!(round(p.x)));
                    o.insert("ty".into(), json!(round(p.y)));
                    // JavaFX transforms the text's box through every parent: a scaled label scales it too
                    let far = self.local_to_scene(words, layout.x + layout.layout.width, layout.y + layout.layout.height);
                    o.insert("tw".into(), json!(round(far.x - p.x)));
                    o.insert("th".into(), json!(round(far.y - p.y)));
                    o.insert("shown".into(), json!(layout.shown));
                }
                graphic.into_iter().collect()
            }
            Kind::Text(t) => {
                o.insert("text".into(), json!(t.text.to_string()));
                Vec::new()
            }
            Kind::Scroll(s) => s.content.into_iter().collect(),
            Kind::ScrollBar(_) | Kind::Slider(_) | Kind::Progress(_) | Kind::TextInput(_) | Kind::Combo(_) | Kind::List(_) | Kind::Tabs(_) | Kind::Titled(_) => Vec::new(),
            Kind::Custom(_) if matches!(self.type_name(id), "Spinner" | "ColorPicker") => Vec::new(),
            _ => self.content_children(id),
        };
        out.push(Value::Object(o));
        ids.push(id);
        for (i, k) in kids.into_iter().enumerate() {
            self.dump_node(k, format!("{path}/{i}"), out, ids);
        }
    }
}
