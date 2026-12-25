//! `NewsView.bannerPosts` / `unread` / `homeLeadCard` and the pieces of `NewsUi` they use.

use crate::app::app;
use crate::widgets;
use serde_json::Value;
use velo_ui::image::Image;
use velo_ui::prelude::*;

pub fn text<'a>(post: &'a Value, key: &str) -> Option<&'a str> {
    post.get(key).and_then(Value::as_str)
}

pub fn num(post: &Value, key: &str) -> i64 {
    post.get(key).and_then(Value::as_i64).unwrap_or(0)
}

pub fn flag(post: &Value, key: &str) -> bool {
    post.get(key).and_then(Value::as_bool).unwrap_or(false)
}

pub fn posts(feed: &Value) -> Vec<Value> {
    feed.get("posts").and_then(Value::as_array).cloned().unwrap_or_default()
}

/// The banner's slides: published only, at most 5.
pub fn banner_posts(feed: &Value) -> Vec<Value> {
    posts(feed).into_iter().filter(|p| flag(p, "published")).take(5).collect()
}

pub fn unread(feed: &Value, seen_at: i64) -> usize {
    posts(feed).iter().filter(|p| flag(p, "published") && num(p, "publishedAt") > seen_at).count()
}

pub fn date(millis: i64) -> String {
    use chrono::{Local, TimeZone};
    if millis <= 0 {
        return "Draft".into();
    }
    let Some(at) = Local.timestamp_millis_opt(millis).single() else { return "Draft".into() };
    let day = at.date_naive();
    match (Local::now().date_naive() - day).num_days() {
        0 => "Today".into(),
        1 => "Yesterday".into(),
        d if d > 1 && d < 7 => format!("{d} days ago"),
        _ => day.format("%-d %b %Y").to_string(),
    }
}

fn valid_color(color: Option<&str>) -> Option<&str> {
    color.filter(|c| c.len() == 7 && c.starts_with('#') && c[1..].bytes().all(|b| b.is_ascii_hexdigit()))
}

fn fallback_style(accent: Option<&str>) -> String {
    let color = valid_color(accent).unwrap_or("-velo-accent-start");
    format!(
        "-fx-background-color: radial-gradient(center 80% 10%, radius 90%, derive({color}, 10%) 0%, transparent 70%), linear-gradient(to bottom right, derive({color}, -35%), derive({color}, -82%));"
    )
}

/// `NewsUi.cover` (without the watermark, which Home never asks for).
fn cover(ui: &mut Ui, image_id: Option<&str>, accent: Option<&str>, radius: f64) -> NodeId {
    let boxed = ui.stack(&[]);
    ui.add_class(boxed, "news-cover");
    ui.set_min_size(boxed, 0.0, 0.0);
    let fallback = ui.region();
    ui.set_style(fallback, &fallback_style(accent));
    ui.add(boxed, fallback);
    widgets::follow_clip(ui, boxed, radius * 2.0);
    if let Some(id) = image_id {
        let view = ui.image_view(None);
        ui.set_smooth(view, true);
        ui.set_preserve_ratio(view, false);
        ui.set_managed(view, false);
        let crop = move |ui: &mut Ui, _: NodeId| {
            let (w, h) = (ui.width(boxed), ui.height(boxed));
            ui.set_fit_width(view, w);
            ui.set_fit_height(view, h);
            let Some(image) = ui.image(view) else { return };
            if w <= 0.0 || h <= 0.0 {
                return;
            }
            let scale = (w / image.width()).max(h / image.height());
            let (vw, vh) = (w / scale, h / scale);
            ui.set_viewport(view, Some(Bounds { x: (image.width() - vw) / 2.0, y: (image.height() - vh) / 2.0, w: vw, h: vh }));
            ui.resize_relocate(view, 0.0, 0.0, w, h);
        };
        ui.listen(boxed, Prop::Width, crop);
        ui.listen(boxed, Prop::Height, crop);
        let news = app().net.news.clone();
        let id = id.to_string();
        widgets::background(
            ui,
            move || news.image(&id).and_then(|b| Image::from_bytes(&b)),
            move |ui, image| {
                let Some(image) = image.filter(|_| ui.exists(boxed)) else { return };
                ui.set_image(view, Some(image));
                ui.set_opacity(view, 0.0);
                ui.add(boxed, view);
                crop(ui, boxed);
                let fade = ui.fade(260.0, view, None, Some(1.0));
                ui.play(fade);
            },
        );
    }
    boxed
}

/// `NewsUi.tag`.
fn tag(ui: &mut Ui, tag: Option<&str>, accent: Option<&str>) -> NodeId {
    let words = tag.filter(|t| !t.trim().is_empty()).unwrap_or("News");
    let chip = widgets::label(ui, words, &["news-tag"]);
    if let Some(a) = valid_color(accent) {
        ui.set_style(chip, &format!("-fx-background-color: derive({a}, -55%); -fx-text-fill: derive({a}, 45%);"));
    }
    chip
}

/// Home's big "What's new" card: the post's cover with its tag, date and title over the bottom.
pub fn home_lead_card(ui: &mut Ui, post: &Value, on_open: fn(&mut Ui, &Value)) -> NodeId {
    let accent = text(post, "accent");
    let cover = cover(ui, text(post, "cover"), accent, 14.0);
    ui.set_min_height(cover, 150.0);
    let shade = ui.region();
    ui.set_mouse_transparent(shade, true);
    ui.set_style(shade, "-fx-background-color: linear-gradient(to top, rgba(11,11,14,0.96) 12%, rgba(11,11,14,0) 70%); -fx-background-radius: 14;");
    let chip = tag(ui, text(post, "tag"), accent);
    let when = widgets::label(ui, &date(num(post, "publishedAt")), &["t-mono"]);
    let meta = ui.hbox(8.0, &[chip, when]);
    ui.set_alignment(meta, Pos::CenterLeft);
    let title = widgets::label(ui, text(post, "title").unwrap_or(""), &["t-heading"]);
    ui.set_wrap_text(title, true);
    let words = ui.vbox(6.0, &[meta, title]);
    ui.set_padding(words, (14.0, 16.0, 14.0, 16.0));
    ui.set_mouse_transparent(words, true);
    ui.set_child_alignment(words, Pos::BottomLeft);
    ui.set_max_height(words, USE_PREF_SIZE);
    let card = ui.stack(&[cover, shade, words]);
    // no-motion: the card grew on hover past the clip of the column it sits in
    ui.add_classes(card, &["tile", "motion-card", "no-motion"]);
    ui.set_min_height(card, 150.0);
    let post = post.clone();
    ui.on_mouse_clicked(card, move |ui, _| on_open(ui, &post));
    card
}
