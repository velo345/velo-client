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
        let mut surface = surfaces::raster_n32_premul(((w * scale).ceil() as i32, (h * scale).ceil() as i32))?;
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
        self.layout();
        let mut out = Vec::new();
        let root = self.window_root(win);
        self.dump_node(root, "0".into(), &mut out);
        serde_json::Value::Array(out)
    }

    fn dump_node(&mut self, id: NodeId, path: String, out: &mut Vec<serde_json::Value>) {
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
        let Some(n) = self.get(id) else { return };
        let kids: Vec<NodeId> = match &n.kind {
            Kind::Labeled(l) => {
                o.insert("text".into(), json!(l.text.to_string()));
                let graphic = l.graphic;
                if let Some(layout) = self.data::<crate::controls::LabelLayout>(id) {
                    let p = self.local_to_scene(id, layout.x, layout.y);
                    o.insert("tx".into(), json!(round(p.x)));
                    o.insert("ty".into(), json!(round(p.y)));
                    o.insert("tw".into(), json!(round(layout.layout.width)));
                    o.insert("th".into(), json!(round(layout.layout.height)));
                    o.insert("shown".into(), json!(layout.shown));
                }
                graphic.into_iter().collect()
            }
            Kind::Text(t) => {
                o.insert("text".into(), json!(t.text.to_string()));
                Vec::new()
            }
            Kind::Scroll(s) => s.content.into_iter().collect(),
            Kind::ScrollBar(_) | Kind::Slider(_) | Kind::Progress(_) | Kind::TextInput(_) | Kind::Combo(_) | Kind::Menu(_) | Kind::List(_) | Kind::Tabs(_) | Kind::Titled(_) => Vec::new(),
            _ => self.content_children(id),
        };
        out.push(Value::Object(o));
        for (i, k) in kids.into_iter().enumerate() {
            self.dump_node(k, format!("{path}/{i}"), out);
        }
    }
}
