//! One file per page. A page is a function `show(app, ui)` that builds its node and hands it to `app.set_content`;
//! `app.navigate` is the table of pages (see README.md).

pub mod home;
pub mod library;
pub mod not_ported;
pub mod settings;
