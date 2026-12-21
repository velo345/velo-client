//! Settings' table of contents (jump to a section, the current one highlighted) and "Reset all" (the redesign's
//! `.toc` and `#settings-reset`).

use super::parts;
use crate::{data, widgets};
use velo_core::settings::Settings;
use velo_ui::prelude::*;

const ON: &str = "settings-toc-on";

/// The title of a settings card (its first child label).
fn title_of(ui: &Ui, card: NodeId) -> String {
    ui.children(card).first().map(|c| ui.get_text(*c)).unwrap_or_default()
}

/// A row of section names above the cards: a click scrolls to the section; scrolling highlights the section at the top.
pub fn bar(ui: &mut Ui, scroll: NodeId, cards: &[NodeId]) -> NodeId {
    let mut buttons = Vec::new();
    for &card in cards {
        let name = title_of(ui, card);
        let button = widgets::label(ui, &name, &["settings-toc-btn"]);
        ui.set_min_width(button, USE_PREF_SIZE);
        ui.set_cursor(button, Cursor::Hand);
        ui.on_mouse_clicked(button, move |ui, _| {
            if ui.height(card) > 0.0 {
                ui.scroll_to_node(scroll, card);
            }
        });
        buttons.push((card, button));
    }
    let nodes: Vec<NodeId> = buttons.iter().map(|(_, b)| *b).collect();
    let bar = ui.hbox(26.0, &nodes);
    ui.set_alignment(bar, Pos::CenterLeft);
    ui.add_class(bar, "settings-toc");
    ui.set_min_height(bar, 46.0);
    ui.set_max_height(bar, 46.0);
    let spy = move |ui: &mut Ui| {
        let top = ui.bounds_in_scene(scroll).y + 60.0;
        let mut current = None;
        let mut best = f64::MIN;
        for (card, _) in &buttons {
            if ui.height(*card) <= 0.0 {
                continue;
            }
            let y = ui.bounds_in_scene(*card).y;
            if y <= top && y > best {
                best = y;
                current = Some(*card);
            }
        }
        // before the first card scrolled up: the first one that is shown
        let current = current.or_else(|| buttons.iter().map(|(c, _)| *c).find(|c| ui.height(*c) > 0.0));
        for (card, button) in &buttons {
            ui.toggle_class(*button, ON, Some(*card) == current);
        }
    };
    ui.listen(scroll, Prop::Vvalue, {
        let spy = spy.clone();
        move |ui, _| spy(ui)
    });
    ui.listen(scroll, Prop::Height, {
        let spy = spy.clone();
        move |ui, _| spy(ui)
    });
    widgets::later(ui, 120.0, move |ui| spy(ui));
    bar
}

/// "Reset all": asks first, then puts the launcher settings back to their defaults. Bookkeeping that isn't a setting
/// (seen news, handled crashes, first start, the AI token and its hidden flag, silenced checks) stays.
pub fn reset_all_button(ui: &mut Ui) -> NodeId {
    parts::button(ui, "Reset all", parts::Kind::Ghost, |ui| {
        parts::ask(ui, "Reset all settings?", "Every launcher setting goes back to its default. Your profiles, accounts and cosmetics are not touched.", "Reset all", true, |ui| {
            let env = crate::app::app().env.clone();
            data::update_settings(&env, |s| {
                let keep = Settings {
                    news_seen_at: s.news_seen_at,
                    handled_crashes: std::mem::take(&mut s.handled_crashes),
                    first_started_at: s.first_started_at,
                    ai_token: std::mem::take(&mut s.ai_token),
                    ai_hidden: s.ai_hidden,
                    silenced_checks: std::mem::take(&mut s.silenced_checks),
                    unknown: std::mem::take(&mut s.unknown),
                    ..Settings::default()
                };
                *s = keep;
            });
            let app = crate::app::app();
            app.apply_backdrop(ui);
            app.apply_theme(ui);
            app.rerun_current_page(ui);
            parts::toast(ui, "Settings reset");
        });
    })
}
