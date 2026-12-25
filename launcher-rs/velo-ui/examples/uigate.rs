//! Geometry gate, Rust side: builds the scenes of a JSON corpus (gate/ui/corpus) like `gate/ui/DumpUi.java` does and
//! writes the same dump plus a PNG per scene. usage: uigate <corpus.json> <out dir> [scene name]

use serde_json::Value;
use velo_ui::geom::{Insets, Pos, Priority};
use velo_ui::node::*;
use velo_ui::ui::Ui;

fn num(v: &Value) -> f64 {
    match v.as_str() {
        Some("pref") => USE_PREF_SIZE,
        Some("max") => MAX,
        Some(_) => USE_COMPUTED_SIZE,
        None => v.as_f64().unwrap_or(0.0),
    }
}

fn insets(v: &Value) -> Insets {
    match v.as_array() {
        Some(a) => Insets::new(a[0].as_f64().unwrap(), a[1].as_f64().unwrap(), a[2].as_f64().unwrap(), a[3].as_f64().unwrap()),
        None => Insets::all(v.as_f64().unwrap_or(0.0)),
    }
}

fn priority(s: &str) -> Priority {
    match s {
        "ALWAYS" => Priority::Always,
        "SOMETIMES" => Priority::Sometimes,
        _ => Priority::Never,
    }
}

fn policy(s: &str) -> ScrollPolicy {
    match s {
        "ALWAYS" => ScrollPolicy::Always,
        "NEVER" => ScrollPolicy::Never,
        _ => ScrollPolicy::AsNeeded,
    }
}

fn build(ui: &mut Ui, s: &Value) -> NodeId {
    let t = s["t"].as_str().unwrap();
    let str_of = |k: &str| s.get(k).and_then(Value::as_str);
    let f = |k: &str| s.get(k).and_then(Value::as_f64);
    let flag = |k: &str| s.get(k).and_then(Value::as_bool);
    let n = match t {
        "Region" => ui.region(),
        "Pane" => ui.pane(&[]),
        "Group" => ui.group(&[]),
        "HBox" => ui.hbox(0.0, &[]),
        "VBox" => ui.vbox(0.0, &[]),
        "StackPane" => ui.stack(&[]),
        "FlowPane" => ui.flow(0.0, 0.0, &[]),
        "GridPane" => ui.grid(),
        "BorderPane" => ui.border_pane(),
        "Label" => ui.label(""),
        "Button" => ui.button(""),
        "ToggleButton" => ui.toggle_button(""),
        "CheckBox" => ui.check_box(""),
        "RadioButton" => ui.radio_button(""),
        "TextField" => ui.text_field(""),
        "TextArea" => ui.text_area(""),
        "ScrollPane" => ui.scroll_pane(None),
        "ProgressBar" => ui.progress_bar(-1.0),
        "Slider" => ui.slider(0.0, 100.0, 0.0),
        "ComboBox" => {
            let items: Vec<&str> = s["items"].as_array().map(|a| a.iter().filter_map(Value::as_str).collect()).unwrap_or_default();
            let c = ui.combo_box(&items);
            if let Some(i) = s.get("selected").and_then(Value::as_u64) {
                ui.select_index(c, Some(i as usize));
            }
            c
        }
        "TitledPane" => {
            let content = s.get("content").map(|c| build(ui, c));
            let p = ui.titled_pane(str_of("text").unwrap_or(""), content);
            ui.set_animated(p, false);
            if flag("expanded") == Some(false) {
                ui.set_expanded(p, false);
            }
            p
        }
        "DialogPane" => {
            let mut d = velo_ui::dialog::Dialog::default();
            d.header_text = str_of("header").map(String::from);
            d.content_text = str_of("contentText").map(String::from);
            d.content = s.get("content").map(|c| build(ui, c));
            for b in s.get("buttons").and_then(Value::as_array).into_iter().flatten() {
                use velo_ui::dialog::ButtonType;
                let name = b.as_str().unwrap();
                d.buttons.push(match name {
                    "OK" => ButtonType::ok(),
                    "CANCEL" => ButtonType::cancel(),
                    "YES" => ButtonType::yes(),
                    "NO" => ButtonType::no(),
                    "CLOSE" => ButtonType::close(),
                    other => ButtonType::new(other, 'O'),
                });
            }
            let h = ui.build_dialog(d);
            // ButtonBarSkin gives every button the widest one's width
            let pane = h.pane;
            ui.apply_css(pane);
            let widest = h.buttons.iter().fold(70.0_f64, |w, b| w.max(ui.pref_width(b.1, -1.0)));
            for (_, b) in h.buttons.iter() {
                ui.set_pref_width(*b, widest);
            }
            pane
        }
        "RidgelineView" => velo_ui::ridgeline_view::RidgelineView::new(ui).node(),
        "Text" => ui.text(""),
        "Rectangle" => ui.rectangle(f("w").unwrap_or(0.0), f("h").unwrap_or(0.0)),
        "Circle" => ui.circle(f("r").unwrap_or(0.0)),
        "SVGPath" => ui.svg_path(str_of("content").unwrap()),
        "Canvas" => ui.canvas(f("w").unwrap(), f("h").unwrap()),
        "MenuButton" => ui.menu_button("", Vec::new()),
        "ColorPicker" => ui.color_picker(velo_ui::color::Rgba::web(str_of("value").unwrap())),
        "ProgressIndicator" => ui.progress_indicator(f("value").unwrap_or(0.4)),
        "Spinner" => ui.spinner(0.0, 8192.0, f("value").unwrap_or(20.0), 20.0, true),
        "TextFlow" => {
            let flow = ui.text_flow(&[]);
            if let Some(v) = f("lineSpacing") {
                ui.set_line_spacing(flow, v);
            }
            flow
        }
        "Arc" => {
            let r = f("r").unwrap();
            let arc = ui.shape(velo_ui::node::Geometry::Arc { cx: 0.0, cy: 0.0, rx: r, ry: r, start: 90.0, length: f("length").unwrap(), kind: velo_ui::node::ArcType::Open });
            ui.set_style(arc, "-fx-fill: transparent; -fx-stroke: red; -fx-stroke-width: 3;");
            arc
        }
        other => panic!("unknown node {other}"),
    };
    for c in s.get("c").and_then(Value::as_array).into_iter().flatten() {
        ui.add_class(n, c.as_str().unwrap());
    }
    if let Some(list) = s.get("setc").and_then(Value::as_array) {
        let list: Vec<&str> = list.iter().filter_map(Value::as_str).collect();
        ui.set_classes(n, &list);
    }
    if let Some(v) = str_of("id") {
        ui.set_id(n, v);
    }
    if let Some(v) = str_of("style") {
        ui.set_style(n, v);
    }
    if let Some(a) = s.get("adjust").and_then(Value::as_array) {
        let v: Vec<f64> = a.iter().filter_map(Value::as_f64).collect();
        ui.set_effect(n, Some(velo_ui::node::Effect::ColorAdjust { hue: v[0], saturation: v[1], brightness: v[2], contrast: v[3] }));
    }
    if let Some(p) = s.get("persp") {
        let q: Vec<f64> = p["quad"].as_array().unwrap().iter().filter_map(Value::as_f64).collect();
        let input = p.get("dim").and_then(Value::as_f64).map(|b| Box::new(velo_ui::node::Effect::ColorAdjust { hue: 0.0, saturation: 0.0, brightness: b, contrast: 0.0 }));
        ui.set_effect(n, Some(velo_ui::node::Effect::Perspective { quad: [q[0], q[1], q[2], q[3], q[4], q[5], q[6], q[7]], input }));
    }
    if let Some(v) = flag("visible") {
        ui.set_visible(n, v);
    }
    if let Some(v) = flag("managed") {
        ui.set_managed(n, v);
    }
    if let Some(v) = flag("disabled") {
        ui.set_disable(n, v);
    }
    if !matches!(t, "Rectangle" | "Circle" | "SVGPath" | "Canvas" | "Text") {
        if let Some(v) = s.get("padding") {
            ui.set_padding(n, insets(v));
        }
        let sizes: [(&str, fn(&mut Ui, NodeId, f64)); 6] = [
            ("minW", Ui::set_min_width),
            ("minH", Ui::set_min_height),
            ("prefW", Ui::set_pref_width),
            ("prefH", Ui::set_pref_height),
            ("maxW", Ui::set_max_width),
            ("maxH", Ui::set_max_height),
        ];
        for (key, set) in sizes {
            if let Some(v) = s.get(key) {
                set(ui, n, num(v));
            }
        }
    }
    let pos = str_of("alignment").and_then(Pos::parse);
    if let Some(p) = pos {
        ui.set_alignment(n, p);
    }
    if let Some(v) = f("spacing") {
        ui.set_spacing(n, v);
    }
    if let Some(v) = f("hgap") {
        ui.set_hgap(n, v);
    }
    if let Some(v) = f("vgap") {
        ui.set_vgap(n, v);
    }
    if matches!(t, "HBox" | "VBox") {
        if let Some(v) = flag("fill") {
            ui.set_fill(n, v);
        }
    }
    if let Some(v) = f("wrapLength") {
        ui.set_pref_wrap_length(n, v);
    }
    if let Some(v) = str_of("text") {
        if t != "TitledPane" && t != "DialogPane" {
            ui.set_text(n, v);
        }
    }
    if let Some(v) = flag("wrap") {
        ui.set_wrap_text(n, v);
    }
    if let Some(v) = s.get("graphic") {
        let g = build(ui, v);
        ui.set_graphic(n, Some(g));
    }
    if let Some(v) = f("gap") {
        ui.set_graphic_text_gap(n, v);
    }
    if let Some(v) = str_of("display") {
        let d = match v {
            "TOP" => ContentDisplay::Top,
            "RIGHT" => ContentDisplay::Right,
            "BOTTOM" => ContentDisplay::Bottom,
            "CENTER" => ContentDisplay::Center,
            "GRAPHIC_ONLY" => ContentDisplay::GraphicOnly,
            "TEXT_ONLY" => ContentDisplay::TextOnly,
            _ => ContentDisplay::Left,
        };
        ui.set_content_display(n, d);
    }
    if let Some(v) = str_of("prompt") {
        ui.set_prompt_text(n, v);
    }
    if let Some(v) = f("rows") {
        ui.set_pref_row_count(n, v as u32);
    }
    if let Some(v) = f("wrappingWidth") {
        ui.set_wrapping_width(n, v);
    }
    if let Some(v) = f("progress") {
        ui.set_progress(n, v);
    }
    if t == "Slider" {
        if let Some(v) = f("value") {
            ui.set_slider_value(n, v);
        }
    }
    if let Some(v) = flag("strike") {
        ui.set_strikethrough(n, v);
    }
    if let Some(v) = flag("editable") {
        if t == "ComboBox" {
            ui.set_combo_editable(n, v);
        }
    }
    if let Some(v) = flag("selected") {
        if t != "ComboBox" {
            ui.set_selected(n, v);
        }
    }
    if t == "ScrollPane" {
        if let Some(v) = flag("fitW") {
            ui.set_fit_to_width(n, v);
        }
        if let Some(v) = flag("fitH") {
            ui.set_fit_to_height(n, v);
        }
        if let Some(v) = str_of("hbar") {
            ui.set_hbar_policy(n, policy(v));
        }
        if let Some(v) = str_of("vbar") {
            ui.set_vbar_policy(n, policy(v));
        }
        if let Some(v) = s.get("content") {
            let c = build(ui, v);
            ui.set_content(n, Some(c));
        }
    }
    if let Some(children) = s.get("children").and_then(Value::as_array) {
        let mut kids = Vec::new();
        for c in children {
            let k = build(ui, c);
            kids.push(k);
            if let Some(m) = c.get("m") {
                ui.set_margin(k, insets(m));
            }
            if let Some(p) = c.get("hgrow").and_then(Value::as_str) {
                ui.set_hgrow(k, priority(p));
            }
            if let Some(p) = c.get("vgrow").and_then(Value::as_str) {
                ui.set_vgrow(k, priority(p));
            }
            if let Some(x) = c.get("x").and_then(Value::as_f64) {
                ui.set_layout_x(k, x);
            }
            if let Some(y) = c.get("y").and_then(Value::as_f64) {
                ui.set_layout_y(k, y);
            }
            if let Some(a) = c.get("align").and_then(Value::as_str).and_then(Pos::parse) {
                ui.set_child_alignment(k, a);
            }
        }
        if t == "GridPane" {
            for (k, c) in kids.iter().zip(children) {
                let at = |key: &str, d: u64| c.get(key).and_then(Value::as_u64).unwrap_or(d) as usize;
                ui.grid_add(n, *k, at("col", 0), at("row", 0), at("cspan", 1), at("rspan", 1));
            }
        } else if t == "BorderPane" {
            for (k, c) in kids.iter().zip(children) {
                match c["slot"].as_str().unwrap_or("center") {
                    "top" => ui.set_top(n, Some(*k)),
                    "left" => ui.set_left(n, Some(*k)),
                    "right" => ui.set_right(n, Some(*k)),
                    "bottom" => ui.set_bottom(n, Some(*k)),
                    _ => ui.set_center(n, Some(*k)),
                }
            }
        } else {
            ui.set_children(n, &kids);
        }
    }
    n
}

fn main() {
    std::env::set_var("VELO_UI_HEADLESS", "1");
    let args: Vec<String> = std::env::args().collect();
    let corpus: Value = serde_json::from_str(&std::fs::read_to_string(&args[1]).expect("corpus")).expect("json");
    let out = std::path::PathBuf::from(&args[2]);
    std::fs::create_dir_all(&out).expect("out dir");
    for scene in corpus["scenes"].as_array().expect("scenes") {
        let name = scene["name"].as_str().unwrap();
        if args.get(3).is_some_and(|only| only != name) {
            continue;
        }
        let mut ui = if scene.get("noCss").is_some() { Ui::bare() } else { Ui::new() };
        ui.set_fixed_clock(Some(0));
        let root = build(&mut ui, &scene["root"]);
        let win = ui.offscreen(root, scene["w"].as_f64().unwrap(), scene["h"].as_f64().unwrap());
        // GATE_SCALE=1.25 compares with JavaFX run with -Dglass.gtk.uiScale=1.25
        if let Some(scale) = std::env::var("GATE_SCALE").ok().and_then(|v| v.parse::<f64>().ok()) {
            ui.set_window_scale(win, scale);
            ui.settle();
        }
        let dump = ui.dump_bounds(win);
        std::fs::write(out.join(format!("{name}.json")), serde_json::to_string_pretty(&dump).unwrap()).expect("write");
        ui.save_png(win, &out.join(format!("{name}.png"))).expect("png");
    }
}
