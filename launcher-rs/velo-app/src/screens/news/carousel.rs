//! `ui/NewsCarousel`: the rotating news banner. Each slide is a post's cover with its tag, title and summary over a
//! dark fade (on Home just the cover image, when there is one). Slides change every few seconds with a crossfade and a
//! small slide (paused while hovered), with dots and arrows to jump around.

use super::news_ui;
use crate::screens::home::news::{num, text};
use crate::widgets;
use serde_json::Value;
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_ui::prelude::*;
use velo_ui::ui_motion;

type Open = Rc<dyn Fn(&mut Ui, &Value)>;

struct Carousel {
    posts: Vec<Value>,
    on_open: Open,
    compact: bool,
    stage: NodeId,
    dots: NodeId,
    index: Cell<usize>,
    /// The slide that is leaving, if a change is running.
    old: RefCell<Option<NodeId>>,
}

/// `new NewsCarousel(posts, compact, onOpen)`.
pub fn build(ui: &mut Ui, posts: &[Value], compact: bool, on_open: Open) -> NodeId {
    let stage = ui.stack(&[]);
    ui.set_min_size(stage, 0.0, 0.0);
    let dots = ui.hbox(6.0, &[]);
    ui.set_alignment(dots, Pos::CenterRight);
    ui.set_pick_on_bounds(dots, false);
    ui.set_max_size(dots, USE_PREF_SIZE, USE_PREF_SIZE);
    ui.set_child_alignment(dots, if compact { Pos::TopRight } else { Pos::BottomRight });
    ui.set_margin(dots, if compact { (12.0, 12.0, 0.0, 0.0) } else { (0.0, 22.0, 22.0, 0.0) });
    let root = ui.stack(&[stage]);
    ui.add_classes(root, &["news-carousel", if compact { "news-carousel-compact" } else { "news-carousel-large" }]);
    ui.set_min_size(root, 0.0, 0.0);
    let c = Rc::new(Carousel { posts: posts.to_vec(), on_open, compact, stage, dots, index: Cell::new(0), old: RefCell::new(None) });

    if c.posts.len() > 1 {
        ui.add(root, dots);
        if !compact {
            let prev = arrow(ui, &c, "chevron-left", -1);
            let next = arrow(ui, &c, "chevron-right", 1);
            ui.set_child_alignment(prev, Pos::CenterLeft);
            ui.set_child_alignment(next, Pos::CenterRight);
            ui.set_margin(prev, (0.0, 0.0, 0.0, 12.0));
            ui.set_margin(next, (0.0, 12.0, 0.0, 0.0));
            ui.add_all(root, &[prev, next]);
            ui.set_visible(prev, false);
            ui.set_visible(next, false);
            ui.listen(root, Prop::Hover, move |ui, r| {
                let on = ui.is_hover(r);
                ui.set_visible(prev, on);
                ui.set_visible(next, on);
            });
        }
    }
    let timer_c = c.clone();
    let timer = ui.timeline(vec![KeyFrame::new(if compact { 6000.0 } else { 7000.0 }, vec![]).with_action(move |ui| {
        if !ui.is_hover(root) && timer_c.posts.len() > 1 {
            show(ui, &timer_c, timer_c.index.get() as i64 + 1, 1);
        }
    })]);
    ui.set_cycle_count(timer, INDEFINITE);
    // stops when the page goes away (removed from the scene), so old pages don't keep ticking
    ui.listen(root, Prop::Scene, move |ui, r| {
        if ui.window_of(r).is_some() {
            ui.play(timer);
        } else {
            ui.stop_animation(timer);
        }
    });
    if !c.posts.is_empty() {
        let first = slide(ui, &c, &c.posts[0].clone());
        ui.add(stage, first);
        update_dots(ui, &c);
    }
    root
}

/// A glass circle with a clean chevron.
fn arrow(ui: &mut Ui, c: &Rc<Carousel>, glyph: &str, step: i64) -> NodeId {
    let button = ui.button("");
    let icon = icons::icon_width(ui, glyph, 18.0, Rgba::WHITE, 2.4);
    ui.set_graphic(button, Some(icon));
    ui.add_class(button, "news-carousel-arrow");
    let c = c.clone();
    ui.on_action(button, move |ui, _| show(ui, &c, c.index.get() as i64 + step, step));
    button
}

fn show(ui: &mut Ui, c: &Rc<Carousel>, target: i64, direction: i64) {
    if c.posts.is_empty() {
        return;
    }
    let count = c.posts.len() as i64;
    let next = target.rem_euclid(count) as usize;
    if next == c.index.get() && ui.children(c.stage).len() == 1 {
        return;
    }
    c.index.set(next);
    let old = ui.children(c.stage).last().copied();
    let incoming = slide(ui, c, &c.posts[next].clone());
    ui.set_opacity(incoming, 0.0);
    ui.set_translate_x(incoming, direction as f64 * 26.0);
    ui.add(c.stage, incoming);
    let fade = ui.fade(420.0, incoming, None, Some(1.0));
    let slide_in = ui.translate(420.0, incoming, (None, None), (Some(0.0), None));
    ui.set_interpolator(slide_in, ui_motion::EASE_OUT);
    let both = ui.parallel(vec![fade, slide_in]);
    let (stage, c2) = (c.stage, c.clone());
    ui.set_on_finished(both, move |ui| {
        if let Some(old) = old.filter(|o| ui.exists(*o)) {
            ui.remove(stage, old);
            ui.dispose(old);
        }
        *c2.old.borrow_mut() = None;
    });
    *c.old.borrow_mut() = old;
    ui.play(both);
    update_dots(ui, c);
}

fn update_dots(ui: &mut Ui, c: &Rc<Carousel>) {
    let mut dots = Vec::new();
    for i in 0..c.posts.len() {
        let dot = widgets::region(ui, &[if i == c.index.get() { "news-dot-active" } else { "news-dot" }]);
        let c = c.clone();
        ui.on_mouse_clicked(dot, move |ui, e| {
            e.consume();
            let current = c.index.get();
            show(ui, &c, i as i64, if i > current { 1 } else { -1 });
        });
        dots.push(dot);
    }
    ui.rebuild(c.dots, &dots);
}

fn slide(ui: &mut Ui, c: &Rc<Carousel>, post: &Value) -> NodeId {
    let accent = text(post, "accent");
    let compact = c.compact;
    let cover = news_ui::cover(ui, text(post, "cover"), accent, if compact { None } else { text(post, "tag") }, if compact { 16.0 } else { 22.0 });
    let open = {
        let (on_open, post) = (c.on_open.clone(), post.clone());
        move |ui: &mut Ui| on_open(ui, &post)
    };
    if compact && text(post, "cover").is_some_and(|i| !i.trim().is_empty()) {
        // Home: just the banner image - covers carry their own title
        let slide = ui.stack(&[cover]);
        ui.set_min_size(slide, 0.0, 0.0);
        ui.set_cursor(slide, Cursor::Hand);
        ui.on_mouse_clicked(slide, move |ui, _| open(ui));
        return slide;
    }
    let shade = widgets::region(ui, &["news-slide-shade"]);
    ui.set_mouse_transparent(shade, true);
    let chip = news_ui::tag(ui, text(post, "tag"), accent);
    let when = widgets::label(ui, &news_ui::date(num(post, "publishedAt")), &["news-slide-date"]);
    let meta = ui.hbox(8.0, &[chip, when]);
    ui.set_alignment(meta, Pos::CenterLeft);
    let title = widgets::label(ui, text(post, "title").unwrap_or(""), &[if compact { "news-slide-title-compact" } else { "news-slide-title" }]);
    ui.set_wrap_text(title, true);
    let words = ui.vbox(if compact { 4.0 } else { 8.0 }, &[meta, title]);
    if let Some(summary) = text(post, "summary").filter(|s| !s.trim().is_empty()) {
        let sub = widgets::label(ui, summary, &[if compact { "news-slide-summary-compact" } else { "news-slide-summary" }]);
        ui.set_wrap_text(sub, true);
        ui.set_max_height(sub, if compact { 34.0 } else { 60.0 });
        ui.add(words, sub);
    }
    if !compact {
        let read = widgets::button(ui, "Read more  \u{2192}", &["primary-button"]);
        let again = open.clone();
        ui.on_action(read, move |ui, _| again(ui));
        ui.set_margin(read, (6.0, 0.0, 0.0, 0.0));
        ui.add(words, read);
        ui.set_max_width(words, 560.0);
    }
    ui.set_alignment(words, Pos::BottomLeft);
    ui.set_pick_on_bounds(words, false);
    ui.set_child_alignment(words, Pos::BottomLeft);
    ui.set_margin(words, if compact { (0.0, 14.0, 14.0, 16.0) } else { (0.0, 28.0, 26.0, 30.0) });
    ui.set_max_height(words, USE_PREF_SIZE);
    let slide = ui.stack(&[cover, shade, words]);
    ui.set_min_size(slide, 0.0, 0.0);
    ui.set_cursor(slide, Cursor::Hand);
    ui.on_mouse_clicked(slide, move |ui, _| open(ui));
    slide
}
