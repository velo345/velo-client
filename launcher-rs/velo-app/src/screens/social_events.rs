//! The `LauncherSocial` events of `LauncherApp.start` that open something: the website / staff sign-in codes and,
//! once connected, the sale.

use crate::app::{app, App};
use crate::screens::store::{sale, web_code};
use std::rc::Rc;
use velo_ui::prelude::*;

pub fn install(app_: &Rc<App>, ui: &mut Ui) {
    crate::screens::social::party_host::install(app_, ui);
    crate::screens::locker::view::install_loadout_sync(ui);
    // the 3D viewers read worn bodywear from this environment
    velo_ui::skin3d::wear3d::set_env(app_.env.clone());
    let handle = std::sync::Mutex::new(ui.handle());
    app_.net.social.add_listener(move |event| {
        let kind = event.kind.clone();
        let from = event.from_name.clone().unwrap_or_default();
        handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| match kind.as_str() {
            "web_code" => web_code::show(ui, &from),
            "staff_code" => web_code::show_staff(ui, &from),
            "connected" => {
                // connected as this account (after start or a switch): its wallet decides what the Locker and Store unlock
                crate::screens::locker::view::refresh_owned(ui);
                sale::check(&app(), ui);
                crate::screens::advent::maybe_show(ui, 0);
                if app().env.dev {
                    crate::screens::tester::startup(&app(), ui);
                }
            }
            "og_badge" => crate::screens::account::og_badge::show(ui),
            _ => {}
        });
    });
}
