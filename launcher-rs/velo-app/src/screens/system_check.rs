//! `ui/SystemCheckDialog`: the system check's findings, before a launch and from Settings.

use crate::widgets;
use velo_system::system_health::{self, Finding, Level};
use velo_ui::prelude::*;

fn build(ui: &mut Ui, findings: &[Finding]) -> NodeId {
    let list = ui.vbox(10.0, &[]);
    ui.set_padding(list, (4.0, 0.0, 0.0, 0.0));
    ui.set_pref_width(list, 480.0);
    for finding in findings {
        let color = Rgba::web(match finding.level {
            Level::Ok => "#6FE39A",
            Level::Info => "#7FB2FF",
            Level::Warn => "#FFC53D",
        });
        let dot = ui.circle(5.0);
        ui.set_shape_fill(dot, Some(velo_ui::value::Paint::Color(color)));
        let name = widgets::label(ui, &finding.title, &["settings-row-label"]);
        let detail = widgets::label(ui, &finding.detail, &["settings-row-hint"]);
        ui.set_wrap_text(detail, true);
        let text = ui.vbox(2.0, &[name, detail]);
        ui.set_min_width(text, 0.0);
        ui.set_hgrow(text, Priority::Always);
        let row = ui.hbox(10.0, &[dot, text]);
        ui.set_alignment(row, Pos::TopLeft);
        ui.set_margin(dot, (5.0, 0.0, 0.0, 0.0));
        ui.add(list, row);
    }
    ui.set_min_height(list, USE_PREF_SIZE);
    list
}

/// `confirmLaunch`: `done(true)` = play anyway.
pub fn confirm_launch(ui: &mut Ui, warnings: Vec<Finding>, done: impl FnOnce(&mut Ui, bool) + 'static) {
    let list = build(ui, &warnings);
    let silence = ui.check_box("Don't warn me about this again");
    ui.add(list, silence);
    let play = ButtonType::new("Play anyway", 'O');
    let dialog = Dialog {
        title: "Before you play".into(),
        header_text: Some("The system check found something that may freeze or crash the game:".into()),
        content: Some(list),
        buttons: vec![play.clone(), ButtonType::new("Cancel", 'C')],
        ..Default::default()
    };
    let handle = ui.build_dialog(dialog);
    let done = std::cell::RefCell::new(Some(done));
    handle.set_on_result(move |ui, result| {
        let go = result.as_ref() == Some(&play);
        if go && ui.is_selected(silence) {
            if let Err(e) = system_health::silence(&crate::app::app().env, &warnings) {
                velo_system::log::info(format!("Couldn't save the silenced checks: {e}"));
            }
        }
        if let Some(done) = done.borrow_mut().take() {
            done(ui, go);
        }
    });
    ui.show_dialog(crate::app::app().shell().win, &handle);
}

/// `showAll`.
pub fn show_all(ui: &mut Ui, findings: Vec<Finding>) {
    let problems = findings.iter().filter(|f| f.level == Level::Warn).count();
    let header = if problems == 0 {
        "Everything looks good for playing.".to_string()
    } else {
        format!("{problems}{} attention:", if problems == 1 { " thing needs" } else { " things need" })
    };
    let list = build(ui, &findings);
    let dialog = Dialog {
        title: "System check".into(),
        header_text: Some(header),
        content: Some(list),
        buttons: vec![ButtonType::new("Close", 'O')],
        ..Default::default()
    };
    let handle = ui.build_dialog(dialog);
    ui.show_dialog(crate::app::app().shell().win, &handle);
}
