//! `ui/NewsView`: the News page - a rotating banner of the newest posts, every post as a card, and the community
//! polls. Owners also get "New post", "New poll" and "Bug reports" here. `LauncherApp.showNews` / `showNewsPost` /
//! `newsHost` are the first functions.

use super::{carousel, news_ui};
use crate::app::App;
use crate::screens::home::news::{banner_posts, flag, num, posts, text, unread};
use crate::screens::{kit, parts};
use crate::{data, widgets};
use serde_json::{json, Value};
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_ui::prelude::*;
use velo_ui::ui_motion;

/// `LauncherApp.showNews`.
pub fn show_news(app: &Rc<App>, ui: &mut Ui) {
    app.set_current_page(show_news);
    SEEN_AT.with(|s| s.set(data::settings(&app.env).news_seen_at));
    app.set_active_page(ui, "news");
    let page = build(app, ui);
    parts::side_page(app, ui, page, WIDTH);
    app.shell().top_bar.set_own_search(ui, true);
    // opening News counts as seeing what's there now - the fresh feed confirms it once it arrives
    if let Some(feed) = app.news_feed() {
        mark_seen(app, &feed);
    }
    app.update_news_badge(ui);
}

/// `LauncherApp.showNewsPost`.
pub fn show_news_post(app: &Rc<App>, ui: &mut Ui, post: &Value) {
    // a subpage of News: the News button leads back to the list
    app.set_current_page_with(Rc::new(|ui| show_news(&crate::app::app(), ui)));
    mark_seen_post(app, post);
    app.update_news_badge(ui);
    let owner = app.news_feed().is_some_and(|f| flag(&f, "owner"));
    app.set_active_page(ui, "news");
    let page = post_page(app, ui, post, owner);
    parts::side_page(app, ui, page, WIDTH);
}

/// The news panel's width.
pub const WIDTH: f64 = 780.0;

/// `NewsView.markSeen(feed)`: remembers what the player has seen, for the sidebar's unread dot.
pub fn mark_seen(app: &Rc<App>, feed: &Value) {
    let newest = posts(feed).iter().filter(|p| flag(p, "published")).map(|p| num(p, "publishedAt")).max().unwrap_or(0);
    data::update_settings(&app.env, |s| {
        if newest > s.news_seen_at {
            s.news_seen_at = newest;
        }
    });
}

/// `NewsView.markSeen(feed, post)`: reading one post counts as having seen it (and everything older).
pub fn mark_seen_post(app: &Rc<App>, post: &Value) {
    let at = num(post, "publishedAt");
    data::update_settings(&app.env, |s| {
        if at > s.news_seen_at {
            s.news_seen_at = at;
        }
    });
}

pub fn signed_in(app: &Rc<App>) -> bool {
    app.net.social.session_token().is_some()
}

/// Home's compact banner: newest posts rotating, with a "News" label; clicking opens the post.
pub fn home_banner(ui: &mut Ui, list: &[Value], on_open: Rc<dyn Fn(&mut Ui, &Value)>) -> NodeId {
    let carousel = carousel::build(ui, list, true, on_open);
    ui.set_pref_size(carousel, 300.0, 158.0);
    let label = widgets::label(ui, "NEWS", &["news-home-label"]);
    ui.set_child_alignment(label, Pos::TopLeft);
    ui.set_margin(label, (12.0, 0.0, 0.0, 14.0));
    ui.set_mouse_transparent(label, true);
    let boxed = ui.stack(&[carousel, label]);
    ui.add_class(boxed, "news-home-banner");
    boxed
}

/// A compact news row (small cover, title, tag and date) for Home's "What's new" list.
pub fn home_row(ui: &mut Ui, post: &Value, on_open: Rc<dyn Fn(&mut Ui, &Value)>) -> NodeId {
    let thumb = news_ui::cover(ui, text(post, "cover"), text(post, "accent"), None, 8.0);
    widgets::fixed(ui, thumb, 42.0, 42.0);
    let title = widgets::label(ui, text(post, "title").unwrap_or(""), &["t-strong"]);
    ui.set_max_width(title, 260.0);
    let tag = text(post, "tag").unwrap_or("");
    let line = format!("{}{}", if tag.trim().is_empty() { String::new() } else { format!("{tag}  \u{b7}  ") }, news_ui::date(num(post, "publishedAt")));
    let meta = widgets::label(ui, &line, &["t-muted"]);
    let words = ui.vbox(2.0, &[title, meta]);
    let row = ui.hbox(12.0, &[thumb, words]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.set_padding(row, (10.0, 14.0, 10.0, 12.0));
    ui.add_class(row, "row-hover");
    ui.set_style(row, "-fx-cursor: hand;");
    let post = post.clone();
    ui.on_mouse_clicked(row, move |ui, _| on_open(ui, &post));
    row
}

/// `NewsView.build(host)`.
pub fn build(app: &Rc<App>, ui: &mut Ui) -> NodeId {
    let spin = kit::spinner(ui, 30.0);
    let waiting = titled(ui, spin);
    let page = ui.stack(&[waiting]);
    // the last feed (from disk) shows straight away; the fresh one follows and replaces it only if it changed
    let shown: Rc<RefCell<Option<Value>>> = Rc::new(RefCell::new(None));
    let news = app.net.news.clone();
    let shown_cached = shown.clone();
    widgets::background(
        ui,
        move || news.cached_feed(),
        move |ui, cached| {
            if let Some(feed) = cached {
                if shown_cached.borrow().is_none() && ui.exists(page) {
                    *shown_cached.borrow_mut() = Some(feed.clone());
                    let list = list(&crate::app::app(), ui, &feed);
                    ui.rebuild(page, &[list]);
                }
            }
        },
    );
    let news = app.net.news.clone();
    widgets::background(
        ui,
        move || news.feed().map_err(|e| e.to_string()),
        move |ui, result| {
            let app = crate::app::app();
            match result {
                Ok(feed) => {
                    mark_seen(&app, &feed);
                    app.set_news_feed(ui, feed.clone());
                    if ui.exists(page) && shown.borrow().as_ref() != Some(&feed) {
                        *shown.borrow_mut() = Some(feed.clone());
                        let list = list(&app, ui, &feed);
                        ui.rebuild(page, &[list]);
                    }
                }
                Err(message) => {
                    if shown.borrow().is_none() && ui.exists(page) {
                        let error = widgets::label(ui, &message, &["empty-state"]);
                        let error = titled(ui, error);
                        ui.rebuild(page, &[error]);
                    }
                }
            }
        },
    );
    page
}

/// Without a feed the panel still has its title and its close button.
fn titled(ui: &mut Ui, body: NodeId) -> NodeId {
    let close = parts::close_button(ui);
    let header = parts::page_header(ui, "News", &[close]);
    let body = ui.stack(&[body]);
    ui.set_vgrow(body, Priority::Always);
    ui.vbox(14.0, &[header, body])
}

thread_local! {
    /// What the player had seen when News was opened (opening it marks everything seen): drives the NEW badges.
    static SEEN_AT: Cell<i64> = const { Cell::new(i64::MAX) };
}

#[derive(Default)]
struct Filter {
    kind: String,
    query: String,
}

/// Which tab a post belongs to: its tag says "update" / "release" / "patch", or "event".
fn matches(post: &Value, f: &Filter) -> bool {
    let tag = text(post, "tag").unwrap_or("").to_lowercase();
    let kind_ok = match f.kind.as_str() {
        "update" => ["update", "release", "patch"].iter().any(|k| tag.contains(k)),
        "event" => tag.contains("event"),
        _ => true,
    };
    let q = f.query.as_str();
    kind_ok && (q.is_empty() || [text(post, "title"), text(post, "summary"), text(post, "tag")].iter().flatten().any(|t| t.to_lowercase().contains(q)))
}

fn open_post(ui: &mut Ui, post: &Value, owner: bool) {
    let app = crate::app::app();
    let page = post_page(&app, ui, post, owner);
    parts::side_page(&app, ui, page, WIDTH);
}

fn list(app: &Rc<App>, ui: &mut Ui, feed: &Value) -> NodeId {
    let owner = flag(feed, "owner");
    let all = posts(feed);
    let polls: Vec<Value> = feed.get("polls").and_then(Value::as_array).cloned().unwrap_or_default();
    let seen = Rc::new(Cell::new(SEEN_AT.with(Cell::get)));
    let state = Rc::new(RefCell::new(Filter { kind: "all".into(), query: String::new() }));
    let body = ui.vbox(22.0, &[]);
    ui.set_padding(body, (0.0, 10.0, 24.0, 0.0));

    let render: Rc<dyn Fn(&mut Ui)> = {
        let (app, feed, all, polls, seen, state) = (app.clone(), feed.clone(), all.clone(), polls.clone(), seen.clone(), state.clone());
        Rc::new(move |ui: &mut Ui| {
            if !ui.exists(body) {
                return;
            }
            let f = state.borrow();
            let filtering = f.kind != "all" || !f.query.is_empty();
            let shown: Vec<Value> = all.iter().filter(|p| matches(p, &f)).cloned().collect();
            let main = ui.vbox(22.0, &[]);
            let banner = banner_posts(&feed);
            if !banner.is_empty() && !filtering {
                let open: Rc<dyn Fn(&mut Ui, &Value)> = Rc::new(move |ui, p| open_post(ui, p, owner));
                let carousel = carousel::build(ui, &banner, false, open);
                ui.set_pref_height(carousel, 250.0);
                ui.set_min_height(carousel, 250.0);
                ui.add(main, carousel);
            }
            if all.is_empty() && polls.is_empty() {
                let words = if owner { "No posts yet - write the first one with \"New post\"." } else { "No news yet - check back soon." };
                let empty = widgets::label(ui, words, &["v-mute"]);
                ui.add(main, empty);
            }
            if !polls.is_empty() && !filtering {
                let label = widgets::label(ui, "Polls", &["v-h2"]);
                let grid = ui.vbox(12.0, &[]);
                for p in &polls {
                    let card = poll_card(&app, ui, p, owner);
                    ui.set_max_width(card, MAX);
                    ui.add(grid, card);
                }
                ui.add_all(main, &[label, grid]);
            }
            if filtering && shown.is_empty() {
                let none = widgets::label(ui, "No posts match.", &["v-mute"]);
                ui.add(main, none);
            }
            if !shown.is_empty() {
                let line = timeline(ui, &shown, &seen, owner);
                ui.add(main, line);
            }
            ui.rebuild(body, &[main]);
        })
    };

    // the header: filter, search, the owner's actions, Mark all read
    let tabs = parts::segmented(ui, &[("all", "All"), ("update", "Updates"), ("event", "Events")], "all", {
        let (state, render) = (state.clone(), render.clone());
        move |ui, id| {
            state.borrow_mut().kind = id.to_string();
            render(ui);
            if let Some(way) = parts::turn() {
                let pieces: Vec<NodeId> = ui.content_children(body).into_iter().flat_map(|main| ui.content_children(main)).collect();
                crate::shell::motion::swap(ui, &pieces, way);
            }
        }
    });
    let (search_box, _field) = parts::search(ui, "Search the changelog", {
        let (state, render) = (state.clone(), render.clone());
        move |ui, text| {
            state.borrow_mut().query = text.trim().to_lowercase();
            render(ui);
        }
    });
    ui.set_pref_width(search_box, 260.0);
    let read_button: Rc<Cell<Option<NodeId>>> = Rc::default();
    let read = {
        let (app, feed, seen, render, slot) = (app.clone(), feed.clone(), seen.clone(), render.clone(), read_button.clone());
        parts::button(ui, "Mark all read", parts::Kind::Ghost, move |ui| {
            mark_seen(&app, &feed);
            app.update_news_badge(ui);
            seen.set(i64::MAX);
            if let Some(b) = slot.get() {
                ui.set_disable(b, true);
            }
            render(ui);
        })
    };
    read_button.set(Some(read));
    ui.set_disable(read, unread(feed, seen.get()) == 0);
    let mut tools = Vec::new();
    if owner {
        tools.push(parts::button(ui, "Bug reports", parts::Kind::Ghost, |ui| {
            let app = crate::app::app();
            let page = super::bug_reports::build(&app, ui);
            app.set_content(ui, page);
        }));
        tools.push(parts::button(ui, "+  Poll", parts::Kind::Plain, |ui| super::poll_editor::open(ui, None)));
        tools.push(parts::button(ui, "+  New post", parts::Kind::Primary, |ui| {
            let app = crate::app::app();
            let page = super::editor::build(&app, ui, None);
            app.set_content(ui, page);
        }));
    }
    tools.push(read);
    tools.push(parts::close_button(ui));
    let header = parts::page_header(ui, "News", &tools);
    let space = widgets::hspacer(ui);
    let filters = ui.hbox(10.0, &[tabs, space, search_box]);
    ui.set_alignment(filters, Pos::CenterLeft);

    render(ui);
    let scroll = kit::page_scroll(ui, body);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.set_vgrow(scroll, Priority::Always);
    let _ = app;
    ui.vbox(14.0, &[header, filters, scroll])
}

/// The posts as a timeline, newest first: date, a continuous line with one node per post (red while unread), the entry.
/// A new month gets its name on the line.
fn timeline(ui: &mut Ui, shown: &[Value], seen: &Rc<Cell<i64>>, owner: bool) -> NodeId {
    let mut sorted: Vec<&Value> = shown.iter().collect();
    // drafts (no date yet) on top, where their owner is working
    sorted.sort_by_key(|p| std::cmp::Reverse(if flag(p, "published") { num(p, "publishedAt") } else { i64::MAX }));
    let rail = ui.vbox(0.0, &[]);
    let mut month = String::new();
    let count = sorted.len();
    for (i, p) in sorted.into_iter().enumerate() {
        let published = flag(p, "published");
        let at = if published { num(p, "publishedAt") } else { 0 };
        let time = chrono::DateTime::from_timestamp_millis(at).filter(|_| at > 0).map(|t| t.with_timezone(&chrono::Local));
        let this_month = time.map_or_else(|| "Drafts".to_string(), |t| t.format("%B %Y").to_string());
        if this_month != month {
            month = this_month;
            let name = widgets::label(ui, &month, &["pg-tl-month"]);
            let row = tl_row(ui, None, None, name, i > 0, true);
            ui.add(rail, row);
        }
        let day = widgets::label(ui, &time.map_or_else(|| "-".to_string(), |t| t.format("%-d %b").to_string()), &["pg-tl-day"]);
        let fresh = published && at > seen.get();
        let card = post_card(ui, p, owner, fresh);
        let row = tl_row(ui, Some(day), Some(if fresh { "pg-tl-dot-new" } else { "pg-tl-dot" }), card, true, i + 1 < count);
        ui.add(rail, row);
    }
    rail
}

/// One line of the timeline; `above` / `below` say whether the line goes on there.
fn tl_row(ui: &mut Ui, date: Option<NodeId>, dot: Option<&str>, content: NodeId, above: bool, below: bool) -> NodeId {
    let when = ui.vbox(0.0, &[]);
    if let Some(date) = date {
        ui.add(when, date);
    }
    ui.set_alignment(when, Pos::TopRight);
    ui.set_min_width(when, 62.0);
    ui.set_pref_width(when, 62.0);
    ui.set_padding(when, (20.0, 0.0, 0.0, 0.0));
    let top = widgets::region(ui, if above { &["pg-tl-line"] } else { &[] });
    ui.set_min_height(top, 22.0);
    ui.set_pref_height(top, 22.0);
    ui.set_max_height(top, 22.0);
    ui.set_max_width(top, 2.0);
    let bottom = widgets::region(ui, if below { &["pg-tl-line"] } else { &[] });
    ui.set_max_width(bottom, 2.0);
    ui.set_vgrow(bottom, Priority::Always);
    let line = ui.vbox(0.0, &[top]);
    if let Some(dot) = dot {
        let node = widgets::region(ui, &[dot]);
        ui.set_min_size(node, 12.0, 12.0);
        ui.set_max_size(node, 12.0, 12.0);
        ui.add(line, node);
    }
    ui.add(line, bottom);
    ui.set_alignment(line, Pos::TopCenter);
    ui.set_min_width(line, 14.0);
    ui.set_pref_width(line, 14.0);
    ui.set_min_width(content, 0.0);
    ui.set_hgrow(content, Priority::Always);
    let holder = ui.vbox(0.0, &[content]);
    ui.set_padding(holder, (6.0, 0.0, 6.0, 0.0));
    ui.set_min_width(holder, 0.0);
    ui.set_hgrow(holder, Priority::Always);
    let row = ui.hbox(12.0, &[when, line, holder]);
    ui.set_alignment(row, Pos::TopLeft);
    row
}

fn post_card(ui: &mut Ui, post: &Value, owner: bool, fresh: bool) -> NodeId {
    let accent = text(post, "accent");
    let cover = news_ui::cover(ui, text(post, "cover"), accent, None, 8.0);
    widgets::fixed(ui, cover, 144.0, 84.0);
    let tag = news_ui::tag(ui, text(post, "tag"), accent);
    let meta = ui.hbox(8.0, &[tag]);
    ui.set_alignment(meta, Pos::CenterLeft);
    let published = flag(post, "published");
    if !published || flag(post, "pinned") || fresh {
        let words = if !published { "Draft" } else if flag(post, "pinned") { "Pinned" } else { "New" };
        let badge = widgets::label(ui, words, &["v-small"]);
        ui.add(meta, badge);
    }
    let title = widgets::label(ui, text(post, "title").unwrap_or(""), &["v-news-card-title"]);
    ui.set_wrap_text(title, true);
    let summary = widgets::label(ui, text(post, "summary").unwrap_or(""), &["v-news-card-summary"]);
    ui.set_wrap_text(summary, true);
    ui.set_max_height(summary, 38.0);
    let words = ui.vbox(5.0, &[meta, title, summary]);
    ui.set_min_width(words, 0.0);
    ui.set_hgrow(words, Priority::Always);
    let card = ui.hbox(14.0, &[cover, words]);
    ui.set_alignment(card, Pos::TopLeft);
    ui.add_class(card, "pg-tl-card");
    ui.set_cursor(card, Cursor::Hand);
    let post = post.clone();
    ui.on_mouse_clicked(card, move |ui, _| open_post(ui, &post, owner));
    card
}

/// `NewsView.post`: a post on its own page - back arrow (and the owner's Edit / Delete), then the article.
pub fn post_page(app: &Rc<App>, ui: &mut Ui, post: &Value, owner: bool) -> NodeId {
    let back = parts::button_icon(ui, "left", "All news", parts::Kind::Plain, |ui| show_news(&crate::app::app(), ui));
    ui.add_class(back, "v-escape");
    let top = ui.hbox(8.0, &[back]);
    ui.set_alignment(top, Pos::CenterLeft);
    if owner {
        let spacer = widgets::hspacer(ui);
        let p = post.clone();
        let edit = parts::button(ui, "Edit", parts::Kind::Plain, move |ui| {
            let app = crate::app::app();
            let page = super::editor::build(&app, ui, Some(&p));
            app.set_content(ui, page);
        });
        let p = post.clone();
        let delete = parts::button(ui, "Delete", parts::Kind::Danger, move |ui| {
            let title = format!("Delete \"{}\"?", text(&p, "title").unwrap_or(""));
            let id = text(&p, "id").unwrap_or("").to_string();
            kit::confirm(ui, &title, "Players won't see it anymore. This can't be undone.", move |ui| {
                let news = crate::app::app().net.news.clone();
                kit::run(ui, move || news.delete_post(&id).map_err(|e| e.to_string()), |ui, _| show_news(&crate::app::app(), ui), |_, _| {});
            });
        });
        ui.add_class(delete, "v-ghost");
        ui.add_all(top, &[spacer, edit, delete]);
    } else {
        let spacer = widgets::hspacer(ui);
        ui.add(top, spacer);
    }
    let close = parts::close_button(ui);
    ui.add(top, close);
    let art = article(ui, post);
    let scroll = kit::page_scroll(ui, art);
    ui.set_vgrow(scroll, Priority::Always);
    let _ = app;
    ui.vbox(14.0, &[top, scroll])
}

/// `NewsView.article`: the readable part of a post (also the editor's live preview).
pub fn article(ui: &mut Ui, post: &Value) -> NodeId {
    let accent = text(post, "accent");
    let cover = news_ui::cover(ui, text(post, "cover"), accent, text(post, "tag"), 20.0);
    ui.set_pref_height(cover, 260.0);
    ui.set_min_height(cover, 200.0);
    let tag = news_ui::tag(ui, text(post, "tag"), accent);
    let author = text(post, "author").filter(|a| !a.trim().is_empty());
    let published = flag(post, "published");
    let line = format!("{}{}", news_ui::date(if published { num(post, "publishedAt") } else { 0 }), author.map(|a| format!("  \u{b7}  by {a}")).unwrap_or_default());
    let when = widgets::label(ui, &line, &["v-small"]);
    let meta = ui.hbox(8.0, &[tag, when]);
    ui.set_alignment(meta, Pos::CenterLeft);
    let title_text = text(post, "title").filter(|t| !t.trim().is_empty()).unwrap_or("Untitled post");
    let title = widgets::label(ui, title_text, &["v-news-title"]);
    ui.set_wrap_text(title, true);
    let words = ui.vbox(10.0, &[meta, title]);
    if let Some(summary) = text(post, "summary").filter(|s| !s.trim().is_empty()) {
        let sub = widgets::label(ui, summary, &["v-news-lede"]);
        ui.set_wrap_text(sub, true);
        ui.add(words, sub);
    }
    let body = news_ui::blocks(ui, post.get("blocks").and_then(Value::as_array), accent);
    let column = ui.vbox(22.0, &[words, body]);
    ui.set_max_width(column, 760.0);
    ui.set_padding(column, (4.0, 8.0, 30.0, 8.0));
    let article = ui.vbox(22.0, &[cover, column]);
    ui.set_alignment(article, Pos::TopCenter);
    article
}

// ---- Polls ----

/// A poll: answer buttons until you vote, then animated result bars (with your choice ticked).
pub fn poll_card(app: &Rc<App>, ui: &mut Ui, poll: &Value, owner: bool) -> NodeId {
    let card = ui.vbox(12.0, &[]);
    ui.add_class(card, "poll-card");
    ui.set_pref_width(card, 420.0);
    ui.set_max_width(card, 420.0);
    fill_poll(app, ui, card, poll, owner, false);
    card
}

fn ends_in(millis: i64) -> String {
    let left = millis - std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis() as i64);
    if left <= 0 {
        return "soon".into();
    }
    let hours = left / 3_600_000;
    if hours < 1 {
        return format!("in {} min", (left / 60_000).max(1));
    }
    if hours < 48 {
        return format!("in {hours} h");
    }
    format!("in {} days", hours / 24)
}

fn fill_poll(app: &Rc<App>, ui: &mut Ui, card: NodeId, poll: &Value, owner: bool, animate: bool) {
    let old = ui.children(card);
    ui.set_children(card, &[]);
    for node in old {
        ui.dispose(node);
    }
    let closed = flag(poll, "closed");
    let multi = flag(poll, "multi");
    let visible = flag(poll, "resultsVisible");
    let mine: Vec<i64> = poll.get("myVote").and_then(Value::as_array).map(|a| a.iter().filter_map(Value::as_i64).collect()).unwrap_or_default();
    let voted = !mine.is_empty();

    let badge = widgets::label(ui, if closed { "ENDED" } else { "POLL" }, &["news-tag", if closed { "poll-badge-closed" } else { "poll-badge-open" }]);
    let closes_at = num(poll, "closesAt");
    let timing = if closed {
        "Final results".to_string()
    } else if closes_at > 0 {
        format!("Ends {}", ends_in(closes_at))
    } else if multi {
        "Pick one or more".into()
    } else {
        "Pick one".into()
    };
    let votes = if visible { format!("  \u{b7}  {} votes", num(poll, "totalVotes")) } else { String::new() };
    let meta = widgets::label(ui, &format!("{timing}{votes}"), &["v-small"]);
    let top = ui.hbox(8.0, &[badge, meta]);
    ui.set_alignment(top, Pos::CenterLeft);
    if owner {
        let spacer = widgets::hspacer(ui);
        let edit = widgets::button(ui, "Edit", &["v-btn", "v-btn-small"]);
        let p = poll.clone();
        ui.on_action(edit, move |ui, _| super::poll_editor::open(ui, Some(&p)));
        ui.add_all(top, &[spacer, edit]);
    }
    let question = widgets::label(ui, text(poll, "question").unwrap_or(""), &["poll-question"]);
    ui.set_wrap_text(question, true);
    ui.add_all(card, &[top, question]);
    if let Some(description) = text(poll, "description").filter(|d| !d.trim().is_empty()) {
        let flow = news_ui::rich_text(ui, Some(description), "news-card-summary-flow");
        ui.add(card, flow);
    }
    if let Some(image) = text(poll, "image") {
        let cover = news_ui::cover(ui, Some(image), None, Some("poll"), 12.0);
        ui.set_pref_height(cover, 150.0);
        ui.add(card, cover);
    }

    let status = widgets::label(ui, "", &["v-small"]);
    let options: Vec<Value> = poll.get("options").and_then(Value::as_array).cloned().unwrap_or_default();
    let total = num(poll, "totalVotes").max(1);
    let picked: Rc<RefCell<Vec<i64>>> = Rc::new(RefCell::new(mine.clone()));
    let rows = ui.vbox(8.0, &[]);
    let show_results = visible && (voted || closed || owner);
    let submit = widgets::button(ui, if voted { "Update vote" } else { "Vote" }, &["v-btn", "v-primary"]);
    for (i, option) in options.iter().enumerate() {
        let index = i as i64;
        let words = text(option, "text").unwrap_or("").to_string();
        if show_results && !(multi && !closed && !voted && !owner) {
            let share = num(option, "votes") as f64 / total as f64;
            let mine_here = mine.contains(&index);
            let fill = widgets::region(ui, &[if mine_here { "poll-bar-fill-mine" } else { "poll-bar-fill" }]);
            ui.set_max_width(fill, USE_PREF_SIZE);
            let label = widgets::label(ui, &format!("{}{words}", if mine_here { "\u{2713}  " } else { "" }), &["poll-option-text"]);
            let percent = widgets::label(ui, &format!("{}%", (share * 100.0).round() as i64), &["poll-option-percent"]);
            let spacer = widgets::hspacer(ui);
            let labels = ui.hbox(0.0, &[label, spacer, percent]);
            ui.set_alignment(labels, Pos::CenterLeft);
            ui.set_padding(labels, (0.0, 12.0, 0.0, 12.0));
            let bar = ui.stack(&[fill, labels]);
            ui.add_class(bar, "poll-bar");
            ui.set_child_alignment(fill, Pos::CenterLeft);
            if !animate {
                ui.listen(bar, Prop::Width, move |ui, b| {
                    let w = ui.width(b);
                    ui.set_pref_width(fill, w * share);
                });
            } else {
                ui.set_pref_width(fill, 0.0);
                let finished = Rc::new(Cell::new(false));
                let done = finished.clone();
                ui.listen(bar, Prop::Width, move |ui, b| {
                    if done.get() {
                        let w = ui.width(b);
                        ui.set_pref_width(fill, w * share);
                    }
                });
                ui.run_later(move |ui| {
                    if !ui.exists(bar) {
                        return;
                    }
                    let w = if ui.width(bar) > 0.0 { ui.width(bar) } else { 400.0 };
                    let grow = ui.timeline(vec![KeyFrame::new(650.0, vec![KeyValue::eased(Target::PrefWidth(fill), w * share, ui_motion::EASE_OUT)])]);
                    ui.set_on_finished(grow, move |_| finished.set(true));
                    ui.play(grow);
                });
            }
            if !closed && !owner && voted {
                // clicking a result row starts changing your vote
                let (p, app) = (poll.clone(), app.clone());
                ui.on_mouse_clicked(bar, move |ui, _| {
                    let mut copy = p.clone();
                    copy["resultsVisible"] = json!(false);
                    copy["myVote"] = json!([]);
                    fill_poll(&app, ui, card, &copy, false, false);
                });
                ui.set_cursor(bar, Cursor::Hand);
            }
            ui.add(rows, bar);
        } else {
            let choice = ui.button(&words);
            ui.add_class(choice, if picked.borrow().contains(&index) { "poll-option-picked" } else { "poll-option" });
            ui.set_max_width(choice, MAX);
            ui.set_alignment(choice, Pos::CenterLeft);
            ui.set_disable(choice, closed);
            let (picked, p, app) = (picked.clone(), poll.clone(), app.clone());
            ui.on_action(choice, move |ui, _| {
                if multi {
                    {
                        let mut list = picked.borrow_mut();
                        if let Some(at) = list.iter().position(|x| *x == index) {
                            list.remove(at);
                        } else {
                            list.push(index);
                        }
                    }
                    let on = picked.borrow().contains(&index);
                    ui.set_classes(choice, &["button", if on { "poll-option-picked" } else { "poll-option" }]);
                } else {
                    *picked.borrow_mut() = vec![index];
                    vote(&app, ui, card, &p, &picked.borrow(), status);
                }
            });
            ui.add(rows, choice);
        }
    }
    ui.add(card, rows);
    if multi && !closed && !owner && !(show_results && voted) {
        let (picked, p, app) = (picked.clone(), poll.clone(), app.clone());
        ui.on_action(submit, move |ui, _| {
            if picked.borrow().is_empty() {
                ui.set_text(status, "Pick at least one answer.");
                return;
            }
            vote(&app, ui, card, &p, &picked.borrow(), status);
        });
        ui.add(card, submit);
    } else {
        ui.dispose(submit);
    }
    if voted && !closed && show_results && !owner {
        ui.set_text(status, "Thanks for voting! Click an answer to change your vote.");
    }
    ui.add(card, status);
}

fn vote(app: &Rc<App>, ui: &mut Ui, card: NodeId, poll: &Value, picked: &[i64], status: NodeId) {
    if !signed_in(app) {
        ui.set_text(status, "Sign in to vote.");
        return;
    }
    ui.set_text(status, "Sending your vote...");
    let choice: Vec<i32> = picked.iter().map(|i| *i as i32).collect();
    let id = text(poll, "id").unwrap_or("").to_string();
    let news = app.net.news.clone();
    let app = app.clone();
    kit::run(
        ui,
        move || news.vote(&id, &choice).map_err(|e| e.to_string()),
        move |ui, updated| fill_poll(&app, ui, card, &updated, false, true),
        move |ui, message| ui.set_text(status, &message),
    );
}
