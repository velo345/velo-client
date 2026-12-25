//! Pages and dialogs that are not ported yet say so, instead of pretending: the next screen replaces its line in
//! `App::navigate`.

use crate::app::App;
use crate::widgets;
use std::rc::Rc;
use velo_ui::prelude::*;

/// A navigation to a page that has no screen yet.
pub fn show(app: &Rc<App>, ui: &mut Ui, page: &str) {
    let name = match page {
        "locker" => "The Locker",
        "store" | "coins" | "plus" => "The Store",
        "friends" => "Friends",
        "servers" => "Servers",
        "news" => "News",
        "clips" => "Clips",
        "testing" => "Testing",
        "customize" => "Customize",
        "profile" => "This profile's page",
        "edit-profile" => "Renaming a profile",
        "profile-memory" => "A profile's memory settings",
        "share-code" => "Sharing a profile as a code",
        "join-code" => "Joining a profile code",
        "new-profile" => "Creating a profile",
        "client-import" => "Switching from another client",
        "themes" => "The theme editor",
        "account" => "Your account page",
        "skins" => "Skins",
        "referrals" => "Invites",
        "bug-report" => "Bug reports",
        _ => "This page",
    };
    let id = page.to_string();
    // the side nav keeps lighting the page that was picked
    if ["locker", "store", "friends", "servers", "news", "clips", "customize"].contains(&page) {
        app.set_active_page(ui, page);
    }
    app.set_current_page_with(Rc::new(move |ui| show(&crate::app::app(), ui, &id)));
    build(app, ui, name);
}

/// The page that says `what` is missing.
pub fn build(app: &Rc<App>, ui: &mut Ui, what: &str) {
    let title = widgets::label(ui, what, &["page-title"]);
    let words = widgets::label(ui, "Not in this launcher yet.", &["empty-state"]);
    let page = ui.vbox(14.0, &[title, words]);
    app.set_content(ui, page);
}
