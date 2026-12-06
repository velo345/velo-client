//! `ui/OnboardingView`, `onboardingHost` and `offerClientImport`: the setup card of the very first start (sign in, menus,
//! bring your stuff over, a friend's code), and `maybeStartPendingTour` (the launcher tour once Home has settled).

use crate::screens::{client_import, kit, menu_theme, screen_style};
use crate::{res, widgets};
use std::cell::{Cell, RefCell};
use std::rc::Rc;
use velo_core::data::client_import::Source;
use velo_ui::prelude::*;
use velo_ui::ui_motion;

#[derive(Clone, Copy, PartialEq)]
#[allow(dead_code)] // the long setup's steps: still reachable through show_at_step (tours, gates)
enum Step {
    Welcome,
    SignIn,
    Screens,
    Look,
    Import,
    Code,
    Done,
}

struct View {
    layers: NodeId,
    sources: Vec<Source>,
    steps: Vec<Step>,
    rail: NodeId,
    stage: NodeId,
    scrim: Cell<Option<NodeId>>,
    index: Cell<usize>,
    import_chosen: Cell<bool>,
    code_note: RefCell<Option<String>>,
    closed: Cell<bool>,
}

fn account_name() -> Option<String> {
    crate::app::app().session().map(|s| s.username)
}

/// `Host.signIn(done)`: the sign-in dialog; `done` runs once an account is there.
fn sign_in(ui: &mut Ui, view: &Rc<View>) {
    crate::app::app().begin_sign_in(ui);
    let view = view.clone();
    let timer: Rc<Cell<Option<AnimationId>>> = Rc::default();
    let t = timer.clone();
    let poll = ui.timeline(vec![KeyFrame::new(500.0, vec![]).with_action(move |ui| {
        let gone = view.closed.get();
        if gone || account_name().is_some() {
            if let Some(timer) = t.take() {
                ui.stop_animation(timer);
            }
            if !gone {
                render(ui, &view, false);
            }
        }
    })]);
    ui.set_cycle_count(poll, INDEFINITE);
    timer.set(Some(poll));
    ui.play(poll);
}

/// `Host.finished`: the tour waits for the first visit to Home after the setup (also after a restart, hence the marker).
fn finished(ui: &mut Ui) {
    // no tour after the setup any more: a small "Getting started" card in Home's corner, first launch only
    crate::screens::getting_started::show(ui);
}

fn tour_pending_marker() -> std::path::PathBuf {
    crate::app::app().env.config().join("launcher-tour-pending")
}

thread_local! {
    static PENDING_TOUR: Cell<Option<AnimationId>> = const { Cell::new(None) };
}

/// The launcher tour after the setup guide: on Home, once Home has settled and nothing (import, a dialog) is on top.
pub fn maybe_start_pending_tour(ui: &mut Ui) {
    if !tour_pending_marker().exists() || crate::screens::launcher_tour::done() {
        return;
    }
    if let Some(old) = PENDING_TOUR.with(Cell::take) {
        ui.stop_animation(old);
    }
    let pause = widgets::later(ui, 1100.0, |ui| {
        PENDING_TOUR.with(|p| p.set(None));
        let app = crate::app::app();
        // still busy (setup / import / a dialog): the next Home visit tries again
        if app.active_page() != "home" || ui.children(app.shell().layers).len() > 2 {
            return;
        }
        // shows again next time if this fails - harmless
        let _ = std::fs::remove_file(tour_pending_marker());
        crate::screens::launcher_tour::start(&app, ui, 0);
    });
    PENDING_TOUR.with(|p| p.set(Some(pause)));
}

fn open(ui: &mut Ui, view: &Rc<View>) {
    let brand = widgets::label(ui, "Velo Client", &["t-heading"]);
    let logo = ui.image_view(res::resource("logo.png", 128.0, 128.0));
    ui.set_fit_width(logo, 26.0);
    ui.set_preserve_ratio(logo, true);
    let brand_row = ui.hbox(10.0, &[logo, brand]);
    ui.set_alignment(brand_row, Pos::CenterLeft);
    let side = ui.vbox(26.0, &[brand_row, view.rail]);
    ui.set_padding(side, (28.0, 22.0, 28.0, 26.0));
    ui.set_min_width(side, 220.0);
    ui.set_pref_width(side, 220.0);
    ui.set_style(side, "-fx-background-color: rgba(255,255,255,0.025); -fx-background-radius: 20 0 0 20;");
    ui.set_padding(view.stage, (36.0, 40.0, 30.0, 40.0));
    ui.set_alignment(view.stage, Pos::TopLeft);
    ui.set_hgrow(view.stage, Priority::Always);
    let card = ui.hbox(0.0, &[side, view.stage]);
    ui.add_class(card, "card");
    ui.set_style(card, "-fx-background-radius: 20; -fx-border-radius: 20; -fx-border-color: -velo-hairline-2; -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.5), 40, 0.2, 0, 12);");
    ui.set_max_size(card, 860.0, 520.0);
    ui.set_pref_size(card, 860.0, 520.0);
    let scrim = ui.stack(&[card]);
    ui.add_class(scrim, "modal-scrim");
    ui.set_padding(scrim, 24.0);
    view.scrim.set(Some(scrim));
    ui.add(view.layers, scrim);
    render(ui, view, false);
    if !crate::app::app().tour {
        ui.set_opacity(scrim, 0.0);
        ui.set_scale(card, 0.95);
        let fade = ui.fade(240.0, scrim, None, Some(1.0));
        let grow = ui.scale_transition(320.0, card, (None, None), (Some(1.0), Some(1.0)));
        ui.set_interpolator(grow, ui_motion::EASE_OUT);
        let both = ui.parallel(vec![fade, grow]);
        ui.play(both);
    }
}

fn close(ui: &mut Ui, view: &Rc<View>) {
    let Some(scrim) = view.scrim.get() else { return };
    if view.closed.replace(true) {
        return;
    }
    let out = ui.fade(200.0, scrim, None, Some(0.0));
    let v = view.clone();
    ui.set_on_finished(out, move |ui| {
        ui.remove(v.layers, scrim);
        ui.dispose(scrim);
        finished(ui);
    });
    ui.play(out);
    if view.import_chosen.get() {
        crate::app::app().navigate(ui, "client-import");
    }
}

fn go(ui: &mut Ui, view: &Rc<View>, next: usize) {
    // the short setup: past its last step the card closes and Play is right there
    if next >= view.steps.len() {
        close(ui, view);
        return;
    }
    view.index.set(next);
    render(ui, view, true);
}

fn render(ui: &mut Ui, view: &Rc<View>, animate: bool) {
    let index = view.index.get();
    ui.rebuild(view.rail, &[]);
    for (i, step) in view.steps.iter().enumerate() {
        let (done, current) = (i < index, i == index);
        let dot = ui.stack(&[]);
        ui.set_min_size(dot, 22.0, 22.0);
        ui.set_max_size(dot, 22.0, 22.0);
        if done {
            let check = icons::icon_width(ui, "check", 12.0, Rgba::WHITE, 2.4);
            ui.add(dot, check);
            ui.set_style(dot, "-fx-background-color: -velo-accent; -fx-background-radius: 11;");
        } else {
            let number = ui.label(&(i + 1).to_string());
            ui.set_style(number, &format!("-fx-font-size: 11px; -fx-font-family: 'Geist'; -fx-font-weight: bold; -fx-text-fill: {};", if current { "-velo-text" } else { "-velo-text-3" }));
            ui.add(dot, number);
            ui.set_style(dot, &format!("-fx-background-radius: 11; -fx-border-radius: 11; -fx-border-color: {}; -fx-border-width: 1.5;", if current { "-velo-accent" } else { "-velo-hairline-2" }));
        }
        let name = ui.label(match step {
            Step::Welcome => "Welcome",
            Step::SignIn => "Sign in",
            Step::Screens => "Menus",
            Step::Look => "Menu look",
            Step::Import => "Bring your stuff",
            Step::Code => "Friend's code",
            Step::Done => "Ready",
        });
        ui.add_class(name, if current { "t-strong" } else { "t-muted" });
        let row = ui.hbox(12.0, &[dot, name]);
        ui.set_alignment(row, Pos::CenterLeft);
        ui.set_padding(row, (7.0, 0.0, 7.0, 0.0));
        ui.add(view.rail, row);
    }
    let content = match view.steps[index] {
        Step::Welcome => welcome(ui, view),
        Step::SignIn => sign_in_step(ui, view),
        Step::Screens => screens_step(ui, view),
        Step::Look => look_step(ui, view),
        Step::Import => import_step(ui, view),
        Step::Code => code_step(ui, view),
        Step::Done => done_step(ui, view),
    };
    ui.rebuild(view.stage, &[content]);
    if animate {
        ui.set_opacity(content, 0.0);
        ui.set_translate_x(content, 18.0);
        let fade = ui.fade(220.0, content, None, Some(1.0));
        let slide = ui.translate(280.0, content, (None, None), (Some(0.0), None));
        ui.set_interpolator(slide, ui_motion::EASE_OUT);
        let both = ui.parallel(vec![fade, slide]);
        ui.play(both);
    }
}

// ---- steps ----

fn welcome(ui: &mut Ui, view: &Rc<View>) -> NodeId {
    let a = feature(ui, "zap", "Fast out of the box", "Performance mods and a tuned profile, ready to play.");
    let b = feature(ui, "wings", "Cosmetics everyone sees", "Wings, cloaks and auras that show on every Velo player.");
    let c = feature(ui, "friends", "Play together", "Friends, parties and one-click joining.");
    let features = ui.vbox(14.0, &[a, b, c]);
    let v = view.clone();
    let start = primary(ui, "Get started", Some(Rc::new(move |ui| go(ui, &v, v.index.get() + 1))));
    let foot = footer(ui, view, None, start);
    page(ui, "WELCOME", "Let's get you set up", "Takes about a minute. You can skip anything.", features, foot)
}

fn sign_in_step(ui: &mut Ui, view: &Rc<View>) -> NodeId {
    let v = view.clone();
    let next_step: Rc<dyn Fn(&mut Ui)> = Rc::new(move |ui| go(ui, &v, v.index.get() + 1));
    let (body, next) = match account_name() {
        Some(name) => {
            let signed = widgets::label(ui, &format!("Signed in as {name}"), &["t-strong"]);
            let check = icons::icon_width(ui, "check", 18.0, Rgba::web("#3DDC97"), 2.4);
            let row = ui.hbox(12.0, &[check, signed]);
            ui.set_alignment(row, Pos::CenterLeft);
            ui.add_class(row, "card-2");
            ui.set_padding(row, (14.0, 16.0, 14.0, 16.0));
            let last = v_last(view);
            (row, primary(ui, if last { "Start playing" } else { "Continue" }, Some(next_step)))
        }
        None => {
            let microsoft = ui.button("Sign in with Microsoft");
            let glyph = icons::icon(ui, "user", 15.0, Rgba::WHITE);
            ui.set_graphic(microsoft, Some(glyph));
            ui.add_classes(microsoft, &["primary-button", "button-lg"]);
            let v = view.clone();
            ui.on_action(microsoft, move |ui, _| sign_in(ui, &v));
            let why = widgets::label(ui, "You need a Minecraft account to play. Signing in also turns on friends, cosmetics and Velo Coins.", &["t-body"]);
            ui.set_wrap_text(why, true);
            let body = ui.vbox(16.0, &[why, microsoft]);
            (body, ghost(ui, "Skip for now", next_step))
        }
    };
    let back = back_button(ui, view);
    let foot = footer(ui, view, Some(back), next);
    page(ui, "WELCOME TO VELO", "Sign in", "Your Microsoft account, the same one the Minecraft Launcher uses.", body, foot)
}

fn v_last(view: &Rc<View>) -> bool {
    view.index.get() + 1 >= view.steps.len()
}

fn screens_step(ui: &mut Ui, view: &Rc<View>) -> NodeId {
    let cards = screen_style::cards(ui, Rc::new(|_, _| {}));
    let later = widgets::label(ui, "You can switch any time in the game: R-Shift > Settings > Velo screens.", &["t-muted"]);
    ui.set_wrap_text(later, true);
    let body = ui.vbox(14.0, &[cards, later]);
    let v = view.clone();
    let go_on = primary(
        ui,
        "Continue",
        Some(Rc::new(move |ui| {
            if !screen_style::chosen() {
                screen_style::save(true);
            }
            go(ui, &v, v.index.get() + 1);
        })),
    );
    let back = back_button(ui, view);
    let foot = footer(ui, view, Some(back), go_on);
    page(ui, "MENUS", "Velo menus or Minecraft's?", "How the title screen, server list, worlds and pause menu look in the game.", body, foot)
}

/// Glass or Classic for Velo's own in-game menus (R-Shift, Edit HUD, module settings): two real renders side by side.
fn look_step(ui: &mut Ui, view: &Rc<View>) -> NodeId {
    let cards = menu_theme::cards(ui, Rc::new(|_, _| {}));
    let later = widgets::label(ui, "Same menus and buttons, only the style differs. Switch any time in the game: R-Shift > Settings > Menu look.", &["t-muted"]);
    ui.set_wrap_text(later, true);
    let body = ui.vbox(14.0, &[cards, later]);
    let v = view.clone();
    let go_on = primary(
        ui,
        "Continue",
        Some(Rc::new(move |ui| {
            if !menu_theme::chosen() {
                menu_theme::save(false);
            }
            go(ui, &v, v.index.get() + 1);
        })),
    );
    let back = back_button(ui, view);
    let foot = footer(ui, view, Some(back), go_on);
    page(ui, "MENU LOOK", "Glass or Classic?", "How Velo's R-Shift menu and its windows look in the game.", body, foot)
}

fn names(clients: &[String]) -> String {
    match clients {
        [one] => one.clone(),
        [first @ .., last] => format!("{} and {last}", first.join(", ")),
        [] => String::new(),
    }
}

fn import_step(ui: &mut Ui, view: &Rc<View>) -> NodeId {
    let mut clients: Vec<String> = Vec::new();
    for s in &view.sources {
        if !clients.contains(&s.client) {
            clients.push(s.client.clone());
        }
    }
    let logos = ui.hbox(14.0, &[]);
    for client in clients.iter().take(5) {
        let caption = widgets::label(ui, client, &["t-muted"]);
        let logo = client_import::brand_logo(ui, client, 56.0);
        let boxed = ui.vbox(8.0, &[logo, caption]);
        ui.set_alignment(boxed, Pos::Center);
        ui.add(logos, boxed);
    }
    let what = widgets::label(ui, "Keybinds, servers, resource packs and mods come along. Nothing in the other client changes.", &["t-body"]);
    ui.set_wrap_text(what, true);
    let v = view.clone();
    let bring = primary(
        ui,
        "Bring my stuff over",
        Some(Rc::new(move |ui| {
            v.import_chosen.set(true);
            close(ui, &v);
        })),
    );
    let v = view.clone();
    let fresh = ghost(
        ui,
        "Start fresh",
        Rc::new(move |ui| {
            v.import_chosen.set(false);
            close(ui, &v);
        }),
    );
    let right = ui.hbox(8.0, &[fresh, bring]);
    let body = ui.vbox(22.0, &[logos, what]);
    let back = back_button(ui, view);
    let foot = footer(ui, view, Some(back), right);
    page(ui, "SWITCH", "Coming from another client?", &format!("We found {} on this PC.", names(&clients)), body, foot)
}

fn code_step(ui: &mut Ui, view: &Rc<View>) -> NodeId {
    let field = ui.text_field("");
    ui.set_prompt_text(field, "Code or friend's name");
    ui.set_pref_width(field, 260.0);
    ui.set_style(field, "-fx-font-family: 'Geist Mono Medium'; -fx-font-size: 15px;");
    let result = widgets::label(ui, view.code_note.borrow().as_deref().unwrap_or(""), &["t-muted"]);
    ui.set_wrap_text(result, true);
    let apply = primary(ui, "Use code", None);
    let busy = Rc::new(Cell::new(false));
    {
        let busy = busy.clone();
        let sync = move |ui: &mut Ui, f: NodeId| {
            if !busy.get() {
                let empty = ui.get_text(f).is_empty();
                ui.set_disable(apply, empty);
            }
        };
        ui.listen(field, Prop::Text, sync.clone());
        sync(ui, field);
    }
    let redeem: Rc<dyn Fn(&mut Ui)> = {
        let view = view.clone();
        Rc::new(move |ui| {
            let code = ui.get_text(field).trim().to_string();
            if code.is_empty() {
                return;
            }
            let app = crate::app::app();
            let store = app.net.store.clone();
            if account_name().is_none() || !store.connected() {
                store.save_pending_referral(&code);
                *view.code_note.borrow_mut() = Some("Saved. It's applied as soon as you sign in.".into());
                go(ui, &view, view.index.get() + 1);
                return;
            }
            busy.set(true);
            ui.set_disable(apply, true);
            ui.set_text(result, "Checking...");
            let (view, busy) = (view.clone(), busy.clone());
            widgets::background(
                ui,
                move || match store.redeem_referral(&code) {
                    Ok(_) => None,
                    Err(e) if e.status == 0 || e.status == 401 => {
                        store.save_pending_referral(&code);
                        Some(String::new())
                    }
                    Err(e) => Some(e.message),
                },
                move |ui, error| {
                    if view.closed.get() || !ui.exists(result) {
                        return;
                    }
                    match error {
                        Some(e) if !e.is_empty() => {
                            busy.set(false);
                            let empty = ui.get_text(field).is_empty();
                            ui.set_disable(apply, empty);
                            ui.set_text(result, &e);
                        }
                        other => {
                            *view.code_note.borrow_mut() = Some(if other.is_none() {
                                "Code saved. Your 300 coins arrive after 2 hours of play.".into()
                            } else {
                                "Saved. It's applied once the Velo server is reachable.".into()
                            });
                            go(ui, &view, view.index.get() + 1);
                        }
                    }
                },
            );
        })
    };
    let r = redeem.clone();
    ui.on_action(apply, move |ui, _| r(ui));
    ui.on_action(field, move |ui, _| redeem(ui));
    let how = widgets::label(ui, "A friend invited you? Enter their code and you both get Velo Coins once you've played 2 hours.", &["t-body"]);
    ui.set_wrap_text(how, true);
    let form = ui.hbox(8.0, &[field, apply]);
    ui.set_alignment(form, Pos::CenterLeft);
    let coin = kit::coin(ui, 18.0);
    let gold = widgets::label(ui, "300 for you", &["t-gold"]);
    let reward = ui.hbox(8.0, &[coin, gold]);
    ui.set_alignment(reward, Pos::CenterLeft);
    let body = ui.vbox(16.0, &[how, reward, form, result]);
    let v = view.clone();
    let none = ghost(ui, "I don't have one", Rc::new(move |ui| go(ui, &v, v.index.get() + 1)));
    let back = back_button(ui, view);
    let foot = footer(ui, view, Some(back), none);
    page(ui, "INVITED?", "Got a friend's code?", "Only now or in your first 7 days.", body, foot)
}

fn done_step(ui: &mut Ui, view: &Rc<View>) -> NodeId {
    let list = ui.vbox(10.0, &[]);
    let name = account_name();
    let line = match &name {
        Some(n) => format!("Signed in as {n}"),
        None => "Not signed in - do it any time top right".into(),
    };
    let row = summary(ui, name.is_some(), &line);
    ui.add(list, row);
    if view.steps.contains(&Step::Import) {
        let import = view.import_chosen.get();
        let row = summary(ui, import, if import { "Import opens next" } else { "Starting fresh" });
        ui.add(list, row);
    }
    let note = view.code_note.borrow().clone();
    if let Some(note) = note {
        let row = summary(ui, true, &note);
        ui.add(list, row);
    }
    let row = summary(ui, true, "Your Velo Client profile is ready on the newest version");
    ui.add(list, row);
    let v = view.clone();
    let label = if view.import_chosen.get() { "Continue to import" } else { "Start playing" };
    let play = primary(ui, label, Some(Rc::new(move |ui| close(ui, &v))));
    let foot = footer(ui, view, None, play);
    page(ui, "READY", "You're all set", "Press Play at the bottom whenever you're ready.", list, foot)
}

// ---- building blocks ----

fn page(ui: &mut Ui, overline: &str, title: &str, subtitle: &str, body: NodeId, footer: NodeId) -> NodeId {
    let over = widgets::label(ui, overline, &["t-overline"]);
    let heading = widgets::label(ui, title, &["t-title"]);
    ui.set_wrap_text(heading, true);
    let sub = widgets::label(ui, subtitle, &["t-muted"]);
    ui.set_wrap_text(sub, true);
    let grow = widgets::vspacer(ui);
    let page = ui.vbox(6.0, &[over, heading, sub, body, grow, footer]);
    ui.set_margin(body, (24.0, 0.0, 0.0, 0.0));
    page
}

fn footer(ui: &mut Ui, view: &Rc<View>, left: Option<NodeId>, right: NodeId) -> NodeId {
    let spacer = widgets::hspacer(ui);
    let row = ui.hbox(10.0, &[]);
    ui.set_alignment(row, Pos::CenterLeft);
    if let Some(left) = left {
        ui.add(row, left);
    }
    if view.steps.len() > 2 && view.steps[view.index.get()] != Step::Done {
        let skip = widgets::button(ui, "Skip setup", &["icon-button-flat"]);
        let v = view.clone();
        ui.on_action(skip, move |ui, _| {
            v.import_chosen.set(false);
            close(ui, &v);
        });
        ui.add(row, skip);
    }
    ui.add_all(row, &[spacer, right]);
    row
}

fn back_button(ui: &mut Ui, view: &Rc<View>) -> NodeId {
    let glyph = icons::icon(ui, "arrow-left", 16.0, Rgba::web("#E4E4E8"));
    let back = ui.button("");
    ui.set_graphic(back, Some(glyph));
    ui.add_class(back, "icon-button");
    let v = view.clone();
    ui.on_action(back, move |ui, _| go(ui, &v, v.index.get().saturating_sub(1)));
    back
}

fn primary(ui: &mut Ui, text: &str, action: Option<Rc<dyn Fn(&mut Ui)>>) -> NodeId {
    let button = widgets::button(ui, text, &["primary-button"]);
    ui.set_default_button(button, true);
    if let Some(action) = action {
        ui.on_action(button, move |ui, _| action(ui));
    }
    button
}

fn ghost(ui: &mut Ui, text: &str, action: Rc<dyn Fn(&mut Ui)>) -> NodeId {
    let button = widgets::button(ui, text, &["ghost-button"]);
    ui.on_action(button, move |ui, _| action(ui));
    button
}

fn feature(ui: &mut Ui, icon: &str, title: &str, text: &str) -> NodeId {
    let glyph = icons::icon(ui, icon, 18.0, Rgba::WHITE);
    let badge = ui.stack(&[glyph]);
    ui.set_min_size(badge, 40.0, 40.0);
    ui.set_max_size(badge, 40.0, 40.0);
    ui.set_style(badge, "-fx-background-color: -velo-accent-soft; -fx-background-radius: 11;");
    let name = widgets::label(ui, title, &["t-strong"]);
    let detail = widgets::label(ui, text, &["t-muted"]);
    ui.set_wrap_text(detail, true);
    let words = ui.vbox(2.0, &[name, detail]);
    let row = ui.hbox(14.0, &[badge, words]);
    ui.set_alignment(row, Pos::CenterLeft);
    row
}

fn summary(ui: &mut Ui, ok: bool, text: &str) -> NodeId {
    let label = widgets::label(ui, text, &["t-body"]);
    ui.set_wrap_text(label, true);
    let glyph = icons::icon_width(ui, if ok { "check" } else { "info" }, 16.0, Rgba::web(if ok { "#3DDC97" } else { "#A9A9B3" }), 2.2);
    let row = ui.hbox(12.0, &[glyph, label]);
    ui.set_alignment(row, Pos::CenterLeft);
    row
}

fn make(ui: &mut Ui, sources: Vec<Source>) -> Rc<View> {
    // fast first start: sign in, bring your stuff over (only when another client is there), Play. The menu questions
    // take their defaults (Velo menus, Glass) - both stay in R-Shift > Settings; the friend's code sits in the
    // Getting started corner card.
    if !screen_style::chosen() {
        screen_style::save(true);
    }
    if !menu_theme::chosen() {
        menu_theme::save(false);
    }
    let mut steps = vec![Step::SignIn];
    if !sources.is_empty() {
        steps.push(Step::Import);
    }
    let rail = ui.vbox(4.0, &[]);
    let stage = ui.stack(&[]);
    Rc::new(View {
        layers: crate::app::app().shell().layers,
        sources,
        steps,
        rail,
        stage,
        scrim: Cell::new(None),
        index: Cell::new(0),
        import_chosen: Cell::new(false),
        code_note: RefCell::new(None),
        closed: Cell::new(false),
    })
}

/// `OnboardingView.showAtStep` (step 0-based; 0 = `show`).
pub fn show_at_step(ui: &mut Ui, sources: Vec<Source>, step: usize) {
    let view = make(ui, sources);
    view.index.set(step.min(view.steps.len() - 1));
    open(ui, &view);
}

/// `offerClientImport`: very first start - the setup card.
pub fn offer(ui: &mut Ui) {
    let env = crate::app::app().env.clone();
    widgets::background(ui, move || velo_core::data::client_import::detect(&env), |ui, sources| show_at_step(ui, sources, 0));
}
