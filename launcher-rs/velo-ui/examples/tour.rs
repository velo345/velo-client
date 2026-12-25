//! Every snippet of README.md in one compiling program. Runs without a window and writes tour.png.
//! `cargo run -p velo-ui --example tour -- /some/dir`; add `--window` to open it (only inside a virtual display).

use std::cell::RefCell;
use std::rc::Rc;

use velo_ui::prelude::*;

/// A screen with state: the Java class's fields live in an `Rc<RefCell<..>>` captured by the handlers.
struct Counter {
    count: u32,
    label: NodeId,
}

/// A `Region` subclass overriding `layoutChildren()` / `computePrefHeight()` (an ImageView is not resizable: set its
/// fit size, as in Java).
struct CoverImage {
    image: NodeId,
}

impl Custom for CoverImage {
    fn layout_children(&self, ui: &mut Ui, id: NodeId) {
        let (w, h) = (ui.width(id), ui.height(id));
        ui.set_fit_width(self.image, w);
        ui.set_fit_height(self.image, h);
        ui.relocate(self.image, 0.0, 0.0);
    }
    fn compute_pref_height(&self, _ui: &mut Ui, _id: NodeId, width: f64) -> Option<f64> {
        Some(if width > 0.0 { width * 9.0 / 16.0 } else { 90.0 })
    }
}

fn build(ui: &mut Ui) -> NodeId {
    // labels, classes, inline style, layout constraints
    let title = ui.label("Profiles");
    ui.add_class(title, "page-title");
    let note = ui.label("A long explanation that wraps onto several lines when the column is too narrow for it.");
    ui.set_wrap_text(note, true);
    ui.set_style(note, "-fx-text-fill: -velo-text-3; -fx-font-size: 12px;");

    let counted = ui.label("0 clicks");
    let state = Rc::new(RefCell::new(Counter { count: 0, label: counted }));
    let button = ui.button("Play");
    ui.add_class(button, "primary-button");
    ui.set_graphic(button, None);
    let s = state.clone();
    ui.on_action(button, move |ui, _| {
        let mut c = s.borrow_mut();
        c.count += 1;
        let (label, text) = (c.label, format!("{} clicks", c.count));
        drop(c); // release before calling back into the ui
        ui.set_text(label, &text);
    });
    ui.install_tooltip(button, Tooltip::new("Start the game"));

    let spacer = ui.region();
    ui.set_hgrow(spacer, Priority::Always);
    let row = ui.hbox(8.0, &[title, spacer, counted, button]);
    ui.set_alignment(row, Pos::CenterLeft);

    // controls
    let field = ui.text_field("");
    ui.set_prompt_text(field, "Search");
    ui.listen(field, Prop::Text, |ui, id| {
        let _typed = ui.get_text(id);
    });
    let combo = ui.combo_box(&["Vanilla", "Fabric"]);
    ui.select_index(combo, Some(1));
    ui.on_action(combo, |ui, e| {
        let _value = ui.combo_value(e.source);
    });
    let check = ui.check_box("Close after launch");
    ui.set_selected(check, true);
    let slider = ui.slider(0.0, 100.0, 40.0);
    let progress = ui.progress_bar(0.6);
    let controls = ui.flow(10.0, 10.0, &[field, combo, check, slider, progress]);

    // images, shapes, canvas, custom region
    let picture = Image::from_argb(2, 2, &[0xffd7262d, 0xff141011, 0xff141011, 0xffd7262d]).expect("image");
    let view = ui.image_view(Some(picture));
    ui.set_smooth(view, false);
    let cover = ui.custom("CoverImage", CoverImage { image: view }, &[view]);
    ui.set_pref_width(cover, 160.0);
    let dot = ui.circle(6.0);
    ui.set_shape_fill(dot, Some(Rgba::web("#3ddc97").into()));
    let icon = icons::icon(ui, "home", 22.0, Rgba::web("#F4EFEE"));
    let canvas = ui.canvas(60.0, 24.0);
    ui.set_painter(canvas, |c, w, h| {
        let mut paint = velo_ui::skia::Paint::default();
        paint.set_color(velo_ui::skia::Color::from_rgb(215, 38, 45));
        c.draw_rect(velo_ui::skia::Rect::from_wh(w as f32 / 2.0, h as f32), &paint);
    });
    let art = ui.hbox(12.0, &[cover, dot, icon, canvas]);
    ui.set_alignment(art, Pos::CenterLeft);

    // a list that builds only the rows in view
    let keys: Vec<Rc<str>> = (0..1000).map(|i| Rc::from(format!("line {i}"))).collect();
    let list = ui.list_view(keys, |ui, _, key| ui.label(key));
    ui.set_pref_height(list, 120.0);

    let content = ui.vbox(14.0, &[row, note, controls, art, list]);
    ui.set_padding(content, 24.0);
    ui.add_class(content, "card");
    let scroll = ui.scroll_pane(Some(content));
    ui.set_fit_to_width(scroll, true);

    let root = ui.stack(&[scroll]);
    // the theme's colours, as LauncherApp.applyTheme sets them
    let theme = theme::velo_dark();
    let style = format!("{} -fx-background-color: -velo-background;", theme::tokens::style(&theme));
    ui.set_style(root, &style);

    // animations
    let fade = ui.fade(200.0, content, Some(0.0), Some(1.0));
    let rise = ui.translate(260.0, content, (None, Some(10.0)), (None, Some(0.0)));
    ui.set_interpolator(rise, EASE_OUT_VELO);
    let enter = ui.parallel(vec![fade, rise]);
    ui.play(enter);
    let glide = ui.timeline(vec![KeyFrame::new(320.0, vec![KeyValue::eased(Target::TranslateX(dot), 4.0, Interpolator::spline(0.2, 0.8, 0.25, 1.0))])]);
    ui.play(glide);

    // background work: results come back with run_later
    let handle = ui.handle();
    std::thread::spawn(move || {
        let loaded = "loaded".to_string();
        handle.run_later(move |ui| ui.set_text(counted, &loaded));
    });
    root
}

fn ask(ui: &mut Ui, win: WindowId) {
    let mut dialog = Dialog::alert(AlertType::Confirmation);
    dialog.title = "Delete profile".into();
    dialog.header_text = Some("Delete profile".into());
    dialog.content_text = Some("This removes its mods and worlds. This cannot be undone.".into());
    ui.show_alert(win, dialog, |_ui, result| {
        if result == Some(ButtonType::ok()) {
            // delete it
        }
    });
    let items = vec![MenuItem::new("Rename").action(|_| {}), MenuItem::separator(), MenuItem::new("Delete").disabled(true)];
    let _menu = ui.show_context_menu(win, &items, 40.0, 40.0);
}

fn main() {
    let args: Vec<String> = std::env::args().collect();
    if args.iter().any(|a| a == "--window") {
        let spec = WindowSpec { undecorated: true, width: 900.0, height: 640.0, ..Default::default() };
        velo_ui::app::run(Ui::new(), move |ui| {
            let root = build(ui);
            ui.create_window(spec, root);
        })
        .expect("window");
        return;
    }
    std::env::set_var("VELO_UI_HEADLESS", "1");
    let out = std::path::PathBuf::from(args.get(1).cloned().unwrap_or_else(|| ".".into()));
    let mut ui = Ui::new();
    let root = build(&mut ui);
    let win = ui.offscreen(root, 900.0, 640.0);
    for _ in 0..40 {
        ui.pulse(Some(16.0));
    }
    ui.save_png(win, &out.join("tour.png")).expect("png");
    ask(&mut ui, win);
    for _ in 0..40 {
        ui.pulse(Some(16.0));
    }
    ui.save_png(win, &out.join("tour-dialog.png")).expect("png");
    std::fs::write(out.join("tour.json"), ui.dump_bounds(win).to_string()).expect("json");
}
