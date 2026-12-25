//! `ui/NewsUi`: shared pieces of the News page, the Home banner and the post editor's live preview - cover images,
//! tag chips, dates, rich text and the block renderer that turns a post's blocks into nodes.

use crate::screens::kit::open_url;
use crate::app::app;
use crate::screens::home::news::{flag, num, text};
use crate::{res, widgets};
use serde_json::Value;
use std::cell::RefCell;
use std::collections::HashMap;
use std::rc::Rc;
use velo_ui::image::Image;
use velo_ui::prelude::*;

pub use crate::screens::home::news::date;

/// Widest a news picture is ever shown; bigger ones are decoded down to it.
const MAX_WIDTH: f64 = 1280.0;

thread_local! {
    /// `IMAGES = LauncherCaches.lru(16)`.
    static IMAGES: RefCell<HashMap<String, Image>> = RefCell::new(HashMap::new());
}

/// `NewsUi.decode`.
pub fn decode(bytes: &[u8]) -> Option<Image> {
    let image = Image::from_bytes(bytes)?;
    Some(if image.width() > MAX_WIDTH { res::scaled(&image, MAX_WIDTH, MAX_WIDTH * 100.0) } else { image })
}

/// Loads a news image (memory + disk cached) and hands it over on the UI thread; None if it can't be loaded.
pub fn image(ui: &mut Ui, id: Option<&str>, on_ready: impl FnOnce(&mut Ui, Option<Image>) + 'static) {
    let Some(id) = id else { return on_ready(ui, None) };
    if let Some(cached) = IMAGES.with(|c| c.borrow().get(id).cloned()) {
        return on_ready(ui, Some(cached));
    }
    let news = app().net.news.clone();
    let key = id.to_string();
    widgets::background(
        ui,
        move || news.image(&key).and_then(|b| decode(&b)).map(|i| (key, i)),
        move |ui, loaded| {
            if let Some((key, image)) = &loaded {
                IMAGES.with(|c| {
                    let mut c = c.borrow_mut();
                    if c.len() >= 16 {
                        c.clear();
                    }
                    c.insert(key.clone(), image.clone());
                });
            }
            on_ready(ui, loaded.map(|l| l.1));
        },
    );
}

/// `NewsUi.remember`: the editor puts a picture in right after an upload.
pub fn remember(id: &str, image: Image) {
    IMAGES.with(|c| c.borrow_mut().insert(id.to_string(), image));
}

pub fn valid_color(color: Option<&str>) -> Option<&str> {
    color.filter(|c| c.len() == 7 && c.starts_with('#') && c[1..].bytes().all(|b| b.is_ascii_hexdigit()))
}

pub fn fallback_style(accent: Option<&str>) -> String {
    let color = valid_color(accent).unwrap_or("-velo-accent-start");
    format!(
        "-fx-background-color: radial-gradient(center 80% 10%, radius 90%, derive({color}, 10%) 0%, transparent 70%), linear-gradient(to bottom right, derive({color}, -35%), derive({color}, -82%));"
    )
}

/// `NewsUi.cover(imageId, accent, tag, radius)`: a rounded box that shows the picture cropped to fill it, or - without
/// one, or while it loads - a gradient in the post's accent colour with its tag as a watermark.
pub fn cover(ui: &mut Ui, image_id: Option<&str>, accent: Option<&str>, tag: Option<&str>, radius: f64) -> NodeId {
    let boxed = ui.stack(&[]);
    ui.add_class(boxed, "news-cover");
    ui.set_min_size(boxed, 0.0, 0.0);
    let fallback = ui.region();
    ui.set_style(fallback, &fallback_style(accent));
    ui.add(boxed, fallback);
    if let Some(tag) = tag {
        let watermark = widgets::label(ui, &tag.to_uppercase(), &["news-cover-watermark"]);
        let logo = ui.image_view(res::resource("logo.png", 26.0, 26.0));
        ui.set_opacity(logo, 0.22);
        let mark = ui.hbox(8.0, &[logo, watermark]);
        ui.set_alignment(mark, Pos::CenterRight);
        ui.set_mouse_transparent(mark, true);
        ui.set_max_size(mark, USE_PREF_SIZE, USE_PREF_SIZE);
        ui.set_child_alignment(mark, Pos::TopRight);
        ui.set_margin(mark, (14.0, 16.0, 0.0, 0.0));
        ui.add(boxed, mark);
    }
    widgets::follow_clip(ui, boxed, radius * 2.0);
    if let Some(id) = image_id {
        let view = ui.image_view(None);
        ui.set_smooth(view, true);
        ui.set_preserve_ratio(view, false);
        let crop = move |ui: &mut Ui, _: NodeId| {
            let (w, h) = (ui.width(boxed), ui.height(boxed));
            ui.set_fit_width(view, w);
            ui.set_fit_height(view, h);
            crop_to_fill(ui, view, w, h);
        };
        ui.listen(boxed, Prop::Width, crop);
        ui.listen(boxed, Prop::Height, crop);
        ui.set_managed(view, false);
        image(ui, Some(id), move |ui, picture| {
            let Some(picture) = picture.filter(|_| ui.exists(boxed)) else { return };
            ui.set_image(view, Some(picture));
            crop(ui, boxed);
            ui.set_opacity(view, 0.0);
            ui.add(boxed, view);
            let fade = ui.fade(260.0, view, None, Some(1.0));
            ui.play(fade);
        });
    }
    boxed
}

/// `NewsUi.cropToFill`.
pub fn crop_to_fill(ui: &mut Ui, view: NodeId, width: f64, height: f64) {
    let Some(picture) = ui.image(view) else { return };
    if width <= 0.0 || height <= 0.0 {
        return;
    }
    let scale = (width / picture.width()).max(height / picture.height());
    let (w, h) = (width / scale, height / scale);
    ui.set_viewport(view, Some(Bounds { x: (picture.width() - w) / 2.0, y: (picture.height() - h) / 2.0, w, h }));
    ui.resize_relocate(view, 0.0, 0.0, width, height);
}

/// `NewsUi.tag`.
pub fn tag(ui: &mut Ui, tag: Option<&str>, accent: Option<&str>) -> NodeId {
    let words = tag.filter(|t| !t.trim().is_empty()).unwrap_or("News");
    let chip = widgets::label(ui, words, &["news-tag"]);
    let fallback = match words.to_ascii_lowercase().as_str() {
        "event" | "events" => "#9865ea",
        "update" | "updates" => "#2879db",
        _ => "#258775",
    };
    let a = valid_color(accent).unwrap_or(fallback);
    ui.set_style(chip, &format!("-fx-background-color: derive({a}, -55%); -fx-text-fill: white; -fx-background-radius: 20; -fx-padding: 3 10;"));
    ui.set_min_width(chip, USE_PREF_SIZE);
    chip
}

// ---- Rich text ----

/// One piece of `INLINE`: `**bold**`, `*italic*`, `` `code` `` and `[text](https://...)`.
enum Run<'a> {
    Plain(&'a str),
    Bold(&'a str),
    Italic(&'a str),
    Code(&'a str),
    Link(&'a str, &'a str),
}

/// The Java pattern `\*\*(.+?)\*\*|\*(.+?)\*|`(.+?)`|\[(.+?)]\((https?://[^)\s]+)\)`, tried at every position.
fn runs(source: &str) -> Vec<Run<'_>> {
    let b = source.as_bytes();
    let mut out = Vec::new();
    let (mut last, mut i) = (0, 0);
    // `(.+?)` is at least one character and never crosses a line break
    let lazy = |from: usize, close: &str| -> Option<usize> {
        let rest = &source[from..];
        let first = rest.chars().next().filter(|c| *c != '\n')?;
        let start = first.len_utf8();
        let mut at = start;
        while at <= rest.len() {
            if rest.is_char_boundary(at) && rest[at..].starts_with(close) {
                return Some(from + at);
            }
            let c = rest[at..].chars().next()?;
            if c == '\n' {
                return None;
            }
            at += c.len_utf8();
        }
        None
    };
    while i < b.len() {
        let rest = &source[i..];
        let found = if rest.starts_with("**") {
            lazy(i + 2, "**").map(|end| (Run::Bold(&source[i + 2..end]), end + 2))
        } else {
            None
        }
        .or_else(|| {
            if rest.starts_with('*') {
                lazy(i + 1, "*").map(|end| (Run::Italic(&source[i + 1..end]), end + 1))
            } else {
                None
            }
        })
        .or_else(|| {
            if rest.starts_with('`') {
                lazy(i + 1, "`").map(|end| (Run::Code(&source[i + 1..end]), end + 1))
            } else {
                None
            }
        })
        .or_else(|| {
            if !rest.starts_with('[') {
                return None;
            }
            // [text](url): the text is lazy up to the first "](http" that has a valid url
            let mut from = i + 1;
            loop {
                let end = lazy(from, "](")?;
                let tail = &source[end + 2..];
                if tail.starts_with("http://") || tail.starts_with("https://") {
                    let url_len = tail.find(|c: char| c == ')' || c.is_whitespace()).unwrap_or(tail.len());
                    let scheme = if tail.starts_with("https://") { 8 } else { 7 };
                    if url_len > scheme && tail[url_len..].starts_with(')') {
                        return Some((Run::Link(&source[i + 1..end], &tail[..url_len]), end + 2 + url_len + 1));
                    }
                }
                from = end + 1;
                if from >= source.len() {
                    return None;
                }
            }
        });
        match found {
            Some((run, end)) => {
                if i > last {
                    out.push(Run::Plain(&source[last..i]));
                }
                out.push(run);
                i = end;
                last = end;
            }
            None => i += rest.chars().next().map_or(1, char::len_utf8),
        }
    }
    if last < source.len() {
        out.push(Run::Plain(&source[last..]));
    }
    out
}

fn styled(ui: &mut Ui, text: &str, classes: &[&str]) -> NodeId {
    let node = ui.text(text);
    ui.add_classes(node, classes);
    node
}

/// `NewsUi.richText(source, styleClass)`: text with bold, italic, code and links as a wrapping TextFlow.
pub fn rich_text(ui: &mut Ui, source: Option<&str>, style_class: &str) -> NodeId {
    let flow = ui.text_flow(&[]);
    ui.add_class(flow, style_class);
    // a Pane: as wide as the column it sits in
    ui.set_max_width(flow, MAX);
    let mut kids = Vec::new();
    for run in runs(source.unwrap_or("")) {
        let node = match run {
            Run::Plain(t) => styled(ui, t, &["news-run"]),
            Run::Bold(t) => styled(ui, t, &["news-run", "news-run-bold"]),
            Run::Italic(t) => styled(ui, t, &["news-run", "news-run-italic"]),
            Run::Code(t) => styled(ui, t, &["news-run", "news-run-code"]),
            Run::Link(t, url) => {
                let link = styled(ui, t, &["news-run", "news-run-link"]);
                let url = url.to_string();
                ui.on_mouse_clicked(link, move |_, _| open_url(Some(&url)));
                ui.set_cursor(link, Cursor::Hand);
                link
            }
        };
        kids.push(node);
    }
    ui.add_all(flow, &kids);
    flow
}

// ---- Post body ----

/// `NewsUi.blocks(blocks, accent)`: a post's blocks as nodes (the post page and the editor's live preview).
pub fn blocks(ui: &mut Ui, blocks: Option<&Vec<Value>>, accent: Option<&str>) -> NodeId {
    let body = ui.vbox(14.0, &[]);
    ui.add_class(body, "news-body");
    let Some(blocks) = blocks else { return body };
    for b in blocks {
        if let Some(node) = block(ui, b, accent) {
            ui.add(body, node);
        }
    }
    body
}

fn block(ui: &mut Ui, b: &Value, accent: Option<&str>) -> Option<NodeId> {
    let kind = text(b, "type")?;
    let words = text(b, "text");
    match kind {
        "heading" => {
            let heading = widgets::label(ui, words.unwrap_or(""), &["news-heading"]);
            ui.set_wrap_text(heading, true);
            if let Some(color) = valid_color(accent) {
                let bar = widgets::region(ui, &["news-heading-bar"]);
                ui.set_style(bar, &format!("-fx-background-color: {color};"));
                let row = ui.hbox(10.0, &[bar, heading]);
                ui.set_alignment(row, Pos::CenterLeft);
                return Some(row);
            }
            Some(heading)
        }
        "text" => Some(rich_text(ui, words, "news-text")),
        "image" => {
            let id = text(b, "image")?;
            let view = ui.image_view(None);
            ui.set_preserve_ratio(view, true);
            ui.set_smooth(view, true);
            let frame = ui.stack(&[view]);
            ui.add_class(frame, "news-image");
            ui.set_min_height(frame, 60.0);
            // the image follows the frame's width but doesn't size it (unmanaged)
            ui.set_min_width(frame, 0.0);
            ui.set_pref_width(frame, 0.0);
            ui.set_max_width(frame, MAX);
            ui.set_managed(view, false);
            ui.set_layout_x(view, 1.0);
            let clip = ui.rectangle(0.0, 0.0);
            ui.set_arc(clip, 20.0, 20.0);
            ui.set_clip(view, Some(clip));
            let fit = move |ui: &mut Ui| {
                let width = (ui.width(frame) - 2.0).max(0.0);
                ui.set_fit_width(view, width);
                let height = match ui.image(view) {
                    Some(img) if img.width() > 0.0 => {
                        let h = width * img.height() / img.width();
                        ui.set_min_height(frame, h);
                        ui.set_pref_height(frame, h);
                        h
                    }
                    _ => 0.0,
                };
                ui.set_shape_size(clip, width, height);
            };
            ui.listen(frame, Prop::Width, move |ui, _| fit(ui));
            image(ui, Some(id), move |ui, picture| {
                if !ui.exists(view) {
                    return;
                }
                ui.set_image(view, picture);
                fit(ui);
            });
            let boxed = ui.vbox(6.0, &[frame]);
            if let Some(caption) = text(b, "caption").filter(|c| !c.trim().is_empty()) {
                let label = widgets::label(ui, caption, &["news-caption"]);
                ui.set_wrap_text(label, true);
                ui.add(boxed, label);
            }
            Some(boxed)
        }
        "callout" => {
            let style = text(b, "style").unwrap_or("info");
            let glyph = match style {
                "success" => "\u{2713}",
                "warning" => "!",
                _ => "i",
            };
            let icon = widgets::label(ui, glyph, &["news-callout-icon"]);
            ui.add_class(icon, &format!("news-callout-icon-{style}"));
            let flow = rich_text(ui, words, "news-text");
            ui.set_hgrow(flow, Priority::Always);
            let callout = ui.hbox(12.0, &[icon, flow]);
            ui.set_alignment(callout, Pos::TopLeft);
            ui.add_classes(callout, &["news-callout", &format!("news-callout-{style}")]);
            Some(callout)
        }
        "list" => {
            let list = ui.vbox(7.0, &[]);
            let items: Vec<String> = b.get("items").and_then(Value::as_array).map(|a| a.iter().filter_map(|i| i.as_str().map(str::to_string)).collect()).unwrap_or_default();
            for item in items {
                let dot = widgets::region(ui, &["news-list-dot"]);
                if let Some(color) = valid_color(accent) {
                    ui.set_style(dot, &format!("-fx-background-color: {color};"));
                }
                let dot_box = ui.stack(&[dot]);
                ui.set_padding(dot_box, (6.0, 0.0, 0.0, 0.0));
                ui.set_alignment(dot_box, Pos::TopCenter);
                let flow = rich_text(ui, Some(&item), "news-text");
                ui.set_hgrow(flow, Priority::Always);
                let row = ui.hbox(10.0, &[dot_box, flow]);
                ui.add(list, row);
            }
            Some(list)
        }
        "divider" => Some(widgets::region(ui, &["news-divider"])),
        "button" => {
            let label = words.filter(|w| !w.trim().is_empty()).unwrap_or("Open link");
            let button = widgets::button(ui, label, &["primary-button"]);
            let url = text(b, "url").map(str::to_string);
            ui.on_action(button, move |_, _| open_url(url.as_deref()));
            Some(button)
        }
        _ => None,
    }
}

/// `NewsUi.strings(o, key)`.
pub fn strings(o: &Value, key: &str) -> Vec<String> {
    o.get(key).and_then(Value::as_array).map(|a| a.iter().filter_map(|e| e.as_str().map(str::to_string)).collect()).unwrap_or_default()
}

pub fn published(post: &Value) -> bool {
    flag(post, "published")
}

pub fn published_at(post: &Value) -> i64 {
    num(post, "publishedAt")
}

/// A shared handle for screens that keep a rebuild callback.
pub type Action = Rc<dyn Fn(&mut Ui)>;
