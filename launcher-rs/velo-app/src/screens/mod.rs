//! One file per page. A page is a function `show(app, ui)` that builds its node and hands it to `app.set_content`;
//! `app.navigate` is the table of pages (see README.md).

pub mod dialogs;
pub mod home;
pub mod kit;
pub mod library;
pub mod news;
pub mod not_ported;
pub mod settings;
pub mod skeleton_more;
