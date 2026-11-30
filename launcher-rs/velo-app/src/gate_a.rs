//! Dev only: the gate steps of the instance / dialog / settings screens (the Java tour's step names).

use crate::app::App;
use std::rc::Rc;
use velo_ui::prelude::*;

/// Opens what the Java tour step `name` opens. False when the step is not one of these.
pub fn step(app: &Rc<App>, ui: &mut Ui, name: &str) -> bool {
    match name {
        "10c-dialog-confirm" => {
            // the Java tour shows the dialog over the page of the step before
            app.navigate(ui, "client-import");
            let mut dialog = crate::screens::dialogs::alert(ui, AlertType::Confirmation);
            dialog.header_text = Some("Delete \"AsteriaSMP\"?".into());
            dialog.content_text = Some("Its mods, worlds and settings are removed from this PC. This can't be undone.".into());
            ui.show_alert(app.shell().win, dialog, |_, _| {});
            true
        }
        _ => false,
    }
}
