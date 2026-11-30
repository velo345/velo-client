//! `ui/NewsView`: the News page - a rotating banner of the newest posts, every post as a card, and the community
//! polls. Owners also get "New post", "New poll" and "Bug reports" here. `LauncherApp.showNews` / `showNewsPost` /
//! `newsHost` are the first functions.

use super::{carousel, news_ui};
use crate::app::App;
use crate::screens::home::news::{banner_posts, flag, num, posts, text};
use crate::screens::kit;
use crate::{data, widgets};
use serde_json::{json, Value};
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_ui::prelude::*;
use velo_ui::ui_motion;

/// `LauncherApp.showNews`.
pub fn show_news(app: &Rc<App>, ui: &mut Ui) {
    app.set_current_page(show_news);
    let page = build(app, ui);
    app.set_content(ui, page);
    app.set_active_page(ui, "news");
    // opening News counts as seeing what's there now - the fresh feed confirms it once it arrives
    if let Some(feed) = app.news_feed() {
        mark_seen(app, &feed);
    }
    app.update_news_badge(ui);
}

/// `LauncherApp.showNewsPost`.
pub fn show_news_post(app: &Rc<App>, ui: &mut Ui, post: &Value) {
    app.set_current_page(show_news);
    mark_seen_post(app, post);
    app.update_news_badge(ui);
    let owner = app.news_feed().is_some_and(|f| flag(&f, "owner"));
    let page = post_page(app, ui, post, owner);
    app.set_content(ui, page);
    app.set_active_page(ui, "news");
}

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
    let page = ui.stack(&[spin]);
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
                        ui.rebuild(page, &[error]);
                    }
                }
            }
        },
    );
    page
}

fn list(app: &Rc<App>, ui: &mut Ui, feed: &Value) -> NodeId {
    let owner = flag(feed, "owner");
    let title = widgets::label(ui, "News", &["page-title"]);
    let sub = widgets::label(ui, "What's new in Velo Client - and your say in what comes next.", &["page-subtitle"]);
    let titles = ui.vbox(2.0, &[title, sub]);
    ui.set_min_width(titles, 0.0);
    ui.set_hgrow(titles, Priority::Always);
    let header = ui.hbox(8.0, &[titles]);
    ui.set_alignment(header, Pos::CenterLeft);
    if owner {
        let reports = widgets::button(ui, "Bug reports", &["glass-button"]);
        ui.on_action(reports, |ui, _| {
            let app = crate::app::app();
            let page = super::bug_reports::build(&app, ui);
            app.set_content(ui, page);
        });
        let new_poll = widgets::button(ui, "+  Poll", &["glass-button"]);
        ui.on_action(new_poll, |ui, _| super::poll_editor::open(ui, None));
        let new_post = widgets::button(ui, "+  New post", &["primary-button"]);
        ui.on_action(new_post, |ui, _| {
            let app = crate::app::app();
            let page = super::editor::build(&app, ui, None);
            app.set_content(ui, page);
        });
        for b in [reports, new_poll, new_post] {
            ui.set_min_width(b, USE_PREF_SIZE);
            ui.add(header, b);
        }
    }

    let root = ui.vbox(22.0, &[header]);
    ui.set_padding(root, (0.0, 4.0, 24.0, 0.0));
    let banner = banner_posts(feed);
    if !banner.is_empty() {
        let open: Rc<dyn Fn(&mut Ui, &Value)> = Rc::new(move |ui, p| {
            let app = crate::app::app();
            let page = post_page(&app, ui, p, owner);
            app.set_content(ui, page);
        });
        let carousel = carousel::build(ui, &banner, false, open);
        ui.set_pref_height(carousel, 300.0);
        ui.set_min_height(carousel, 240.0);
        ui.add(root, carousel);
    }

    let all = posts(feed);
    let polls: Vec<Value> = feed.get("polls").and_then(Value::as_array).cloned().unwrap_or_default();
    if all.is_empty() && polls.is_empty() {
        let words = if owner { "No posts yet - write the first one with \"New post\"." } else { "No news yet - check back soon." };
        let empty = widgets::label(ui, words, &["empty-state"]);
        ui.add(root, empty);
    }
    if !polls.is_empty() {
        let label = kit::section_label(ui, "Polls");
        let grid = ui.flow(14.0, 14.0, &[]);
        for p in &polls {
            let card = poll_card(app, ui, p, owner);
            ui.add(grid, card);
        }
        ui.add_all(root, &[label, grid]);
    }
    if !all.is_empty() {
        let grid = ui.flow(14.0, 14.0, &[]);
        for p in &all {
            let card = post_card(app, ui, p, owner);
            ui.add(grid, card);
        }
        kit::stagger(ui, grid, 9);
        let label = kit::section_label(ui, "All posts");
        ui.add_all(root, &[label, grid]);
    }
    kit::page_scroll(ui, root)
}

fn post_card(_app: &Rc<App>, ui: &mut Ui, post: &Value, owner: bool) -> NodeId {
    let accent = text(post, "accent");
    let cover = news_ui::cover(ui, text(post, "cover"), accent, text(post, "tag"), 14.0);
    ui.set_pref_size(cover, 268.0, 140.0);
    ui.set_max_size(cover, 268.0, 140.0);
    let published = flag(post, "published");
    if !published || flag(post, "pinned") {
        let badge = widgets::label(ui, if published { "PINNED" } else { "DRAFT" }, &["news-draft-badge"]);
        ui.set_child_alignment(badge, Pos::TopLeft);
        ui.set_margin(badge, 10.0);
        ui.add(cover, badge);
    }
    let tag = news_ui::tag(ui, text(post, "tag"), accent);
    let when = widgets::label(ui, &news_ui::date(if published { num(post, "publishedAt") } else { 0 }), &["news-card-date"]);
    let meta = ui.hbox(8.0, &[tag, when]);
    ui.set_alignment(meta, Pos::CenterLeft);
    let title = widgets::label(ui, text(post, "title").unwrap_or(""), &["news-card-title"]);
    ui.set_wrap_text(title, true);
    let summary = widgets::label(ui, text(post, "summary").unwrap_or(""), &["news-card-summary"]);
    ui.set_wrap_text(summary, true);
    ui.set_max_height(summary, 52.0);
    let card = ui.vbox(10.0, &[cover, meta, title, summary]);
    ui.add_classes(card, &["news-card", "motion-card"]);
    ui.set_pref_width(card, 290.0);
    ui.set_max_width(card, 290.0);
    let post = post.clone();
    ui.on_mouse_clicked(card, move |ui, _| {
        let app = crate::app::app();
        let page = post_page(&app, ui, &post, owner);
        app.set_content(ui, page);
    });
    card
}

/// `NewsView.post`: a post on its own page - back arrow (and the owner's Edit / Delete), then the article.
pub fn post_page(app: &Rc<App>, ui: &mut Ui, post: &Value, owner: bool) -> NodeId {
    let back = kit::back_button(ui, "News", None);
    ui.on_action(back, |ui, _| show_news(&crate::app::app(), ui));
    let top = ui.hbox(8.0, &[back]);
    ui.set_alignment(top, Pos::CenterLeft);
    if owner {
        let spacer = widgets::hspacer(ui);
        let edit = widgets::button(ui, "Edit", &["glass-button"]);
        let p = post.clone();
        ui.on_action(edit, move |ui, _| {
            let app = crate::app::app();
            let page = super::editor::build(&app, ui, Some(&p));
            app.set_content(ui, page);
        });
        let delete = widgets::button(ui, "Delete", &["danger-ghost-button"]);
        let p = post.clone();
        ui.on_action(delete, move |ui, _| {
            let title = format!("Delete \"{}\"?", text(&p, "title").unwrap_or(""));
            let id = text(&p, "id").unwrap_or("").to_string();
            kit::confirm(ui, &title, "Players won't see it anymore. This can't be undone.", move |ui| {
                let news = crate::app::app().net.news.clone();
                kit::run(ui, move || news.delete_post(&id).map_err(|e| e.to_string()), |ui, _| show_news(&crate::app::app(), ui), |_, _| {});
            });
        });
        ui.add_all(top, &[spacer, edit, delete]);
    }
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
    let when = widgets::label(ui, &line, &["news-card-date"]);
    let meta = ui.hbox(8.0, &[tag, when]);
    ui.set_alignment(meta, Pos::CenterLeft);
    let title_text = text(post, "title").filter(|t| !t.trim().is_empty()).unwrap_or("Untitled post");
    let title = widgets::label(ui, title_text, &["news-article-title"]);
    ui.set_wrap_text(title, true);
    let words = ui.vbox(10.0, &[meta, title]);
    if let Some(summary) = text(post, "summary").filter(|s| !s.trim().is_empty()) {
        let sub = widgets::label(ui, summary, &["news-article-summary"]);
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
    let meta = widgets::label(ui, &format!("{timing}{votes}"), &["news-card-date"]);
    let top = ui.hbox(8.0, &[badge, meta]);
    ui.set_alignment(top, Pos::CenterLeft);
    if owner {
        let spacer = widgets::hspacer(ui);
        let edit = widgets::button(ui, "Edit", &["mini-button"]);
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

    let status = widgets::label(ui, "", &["news-card-date"]);
    let options: Vec<Value> = poll.get("options").and_then(Value::as_array).cloned().unwrap_or_default();
    let total = num(poll, "totalVotes").max(1);
    let picked: Rc<RefCell<Vec<i64>>> = Rc::new(RefCell::new(mine.clone()));
    let rows = ui.vbox(8.0, &[]);
    let show_results = visible && (voted || closed || owner);
    let submit = widgets::button(ui, if voted { "Update vote" } else { "Vote" }, &["primary-button"]);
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
