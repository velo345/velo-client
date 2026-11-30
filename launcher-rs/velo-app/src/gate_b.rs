//! Dev only: the gate tour's steps for the social / store / news screens (same names as `LauncherApp.runScreenshotTour`).

use crate::app::App;
use crate::screens::news::{editor, view};
use std::rc::Rc;
use velo_ui::prelude::*;

/// Runs the step if it is one of these; false when the name is not ours.
pub fn step(app: &Rc<App>, ui: &mut Ui, name: &str) -> bool {
    match name {
        "01b-news" => view::show_news(app, ui),
        "01c-news-post" => {
            let Some(post) = first_post(app) else { return false };
            view::show_news_post(app, ui, &post);
        }
        "01d-news-editor" => {
            let Some(post) = first_post(app) else { return false };
            let page = editor::build(app, ui, Some(&post));
            app.set_content(ui, page);
        }
        _ => return false,
    }
    true
}

fn first_post(app: &Rc<App>) -> Option<serde_json::Value> {
    let feed = app.net.news.cached_feed()?;
    crate::screens::home::news::banner_posts(&feed).into_iter().next()
}
