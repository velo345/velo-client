use crate::app::App;
use std::rc::Rc;
use velo_ui::prelude::*;

pub fn show(app: &Rc<App>, ui: &mut Ui) {
    crate::screens::not_ported::build(app, ui, "settings");
}
