//! `ui/PollEditor`: owner-only - create or edit a poll (question, optional description / image, 2-10 answers, timing).

use super::{news_ui, view};
use crate::screens::home::news::{flag, num, text};
use crate::screens::kit;
use crate::widgets;
use serde_json::{json, Value};
use std::cell::RefCell;
use std::rc::Rc;
use velo_ui::prelude::*;

const DURATIONS: [&str; 6] = ["Never ends", "1 day", "3 days", "1 week", "2 weeks", "1 month"];
const DURATION_MILLIS: [i64; 6] = [0, 86_400_000, 3 * 86_400_000, 7 * 86_400_000, 14 * 86_400_000, 30 * 86_400_000];

struct Form {
    image: RefCell<Option<String>>,
    image_box: NodeId,
    status: NodeId,
    options_box: NodeId,
    option_fields: RefCell<Vec<NodeId>>,
    add_option: NodeId,
}

fn refresh_image(ui: &mut Ui, f: &Rc<Form>) {
    let image = f.image.borrow().clone();
    match image {
        None => ui.rebuild(f.image_box, &[]),
        Some(id) => {
            let cover = news_ui::cover(ui, Some(&id), None, Some("poll"), 10.0);
            widgets::fixed(ui, cover, 420.0, 110.0);
            ui.set_max_size(cover, 420.0, 110.0);
            ui.rebuild(f.image_box, &[cover]);
        }
    }
}

fn rebuild_options(ui: &mut Ui, f: &Rc<Form>) {
    let fields = f.option_fields.borrow().clone();
    // the fields live on: take them out of the old rows, then drop the rows
    for field in &fields {
        if let Some(parent) = ui.parent(*field) {
            ui.remove(parent, *field);
        }
    }
    let old = ui.children(f.options_box);
    ui.set_children(f.options_box, &[]);
    for node in old {
        ui.dispose(node);
    }
    let mut rows = Vec::new();
    for (i, field) in fields.iter().enumerate() {
        ui.set_prompt_text(*field, &format!("Answer {}", i + 1));
        // Enter in the last answer adds the next one
        if i + 1 == fields.len() {
            let again = f.clone();
            ui.on_action(*field, move |ui, _| add_answer(ui, &again));
        }
        ui.set_hgrow(*field, Priority::Always);
        let remove = widgets::button(ui, "\u{2715}", &["mini-button"]);
        ui.set_disable(remove, fields.len() <= 2);
        let (again, field) = (f.clone(), *field);
        ui.on_action(remove, move |ui, _| {
            again.option_fields.borrow_mut().retain(|x| *x != field);
            rebuild_options(ui, &again);
        });
        let row = ui.hbox(6.0, &[field, remove]);
        ui.set_alignment(row, Pos::CenterLeft);
        rows.push(row);
    }
    ui.set_children(f.options_box, &rows);
}

fn add_answer(ui: &mut Ui, f: &Rc<Form>) {
    if f.option_fields.borrow().len() < 10 {
        let next = ui.text_field("");
        f.option_fields.borrow_mut().push(next);
        rebuild_options(ui, f);
        ui.request_focus(next);
    }
    let full = f.option_fields.borrow().len() >= 10;
    ui.set_disable(f.add_option, full);
}

/// `PollEditor.open(host, existing)`.
pub fn open(ui: &mut Ui, existing: Option<&Value>) {
    let app = crate::app::app();
    let existing = existing.cloned();
    let ex = existing.as_ref();
    let question = ui.text_field(ex.and_then(|e| text(e, "question")).unwrap_or(""));
    ui.set_prompt_text(question, "Question - e.g. \"What should we add next?\"");
    let description = ui.text_area(ex.and_then(|e| text(e, "description")).unwrap_or(""));
    ui.set_prompt_text(description, "Details (optional)");
    ui.set_pref_row_count(description, 2);
    ui.set_wrap_text(description, true);

    let image_box = ui.stack(&[]);
    let status = widgets::label(ui, "", &["settings-row-hint"]);
    let options_box = ui.vbox(6.0, &[]);
    let add_option = widgets::button(ui, "+ Answer", &["mini-button"]);
    let form = Rc::new(Form {
        image: RefCell::new(ex.and_then(|e| text(e, "image")).map(str::to_string)),
        image_box,
        status,
        options_box,
        option_fields: RefCell::new(Vec::new()),
        add_option,
    });
    refresh_image(ui, &form);

    let pick_image = widgets::button(ui, "Add image...", &["glass-button"]);
    let f = form.clone();
    ui.on_action(pick_image, move |ui, _| {
        let chooser = FileChooser::new("").filter("Images", &["*.png", "*.jpg", "*.jpeg", "*.gif"]);
        let f = f.clone();
        ui.show_open_dialog(chooser, move |ui, file| {
            let Some(file) = file else { return };
            ui.set_text(f.status, "Uploading...");
            let news = crate::app::app().net.news.clone();
            let (ok, err) = (f.clone(), f.clone());
            kit::run(
                ui,
                move || {
                    let bytes = std::fs::read(&file).map_err(|e| e.to_string())?;
                    let id = news.upload_image(&bytes).map_err(|e| e.to_string())?;
                    Ok((id, bytes))
                },
                move |ui, (id, bytes)| {
                    if let Some(image) = news_ui::decode(&bytes) {
                        news_ui::remember(&id, image);
                    }
                    *ok.image.borrow_mut() = Some(id);
                    refresh_image(ui, &ok);
                    ui.set_text(ok.status, "");
                },
                move |ui, e| ui.set_text(err.status, &e),
            );
        });
    });
    let remove_image = widgets::button(ui, "Remove image", &["ghost-button"]);
    let f = form.clone();
    ui.on_action(remove_image, move |ui, _| {
        *f.image.borrow_mut() = None;
        refresh_image(ui, &f);
    });

    let mut texts: Vec<String> = ex
        .and_then(|e| e.get("options").and_then(Value::as_array))
        .map(|o| o.iter().map(|x| text(x, "text").unwrap_or("").to_string()).collect())
        .unwrap_or_default();
    while texts.len() < 2 {
        texts.push(String::new());
    }
    for t in &texts {
        let field = ui.text_field(t);
        form.option_fields.borrow_mut().push(field);
    }
    rebuild_options(ui, &form);
    let f = form.clone();
    ui.on_action(add_option, move |ui, _| add_answer(ui, &f));

    let multi = ui.check_box("Allow picking more than one answer");
    ui.set_selected(multi, ex.is_some_and(|e| flag(e, "multi")));
    let results_first = ui.check_box("Show results before people vote");
    let ends = ui.combo_box(&DURATIONS);
    let current_end = ex.map_or(0, |e| num(e, "closesAt"));
    if current_end > 0 {
        let mut items = vec!["Keep current end date"];
        items.extend(DURATIONS);
        ui.set_items(ends, &items);
    }
    ui.select_index(ends, Some(if ex.is_none() { 3 } else { 0 }));
    let closed = ui.check_box("Ended (no more votes)");
    ui.set_selected(closed, ex.is_some_and(|e| flag(e, "closed")));
    if ex.is_some() {
        let note = widgets::label(ui, "Changing the number of answers resets the votes.", &["settings-row-hint"]);
        ui.add(options_box, note);
    }

    let buttons_row = ui.hbox(8.0, &[pick_image, remove_image]);
    let answers = ui.label("Answers");
    let ends_label = ui.label("Ends");
    let ends_row = ui.hbox(8.0, &[ends_label, ends]);
    let content = ui.vbox(
        10.0,
        &[question, description, buttons_row, image_box, answers, options_box, add_option, multi, results_first, ends_row, closed, status],
    );
    ui.set_pref_width(content, 460.0);
    ui.set_padding(content, (0.0, 10.0, 0.0, 0.0));
    // scrolls inside a fixed-height area, so Create stays on screen however many answers there are
    let scroll = ui.scroll_pane(Some(content));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.add_class(scroll, "scroll-pane");
    let screen = ui.screens().first().map_or(1080.0, |s| s.bounds.h);
    ui.set_pref_viewport(scroll, 480.0, (screen * 0.62).min(560.0));

    let save = ButtonType::new(if ex.is_none() { "Create poll" } else { "Save" }, 'O');
    let delete = ButtonType::new("Delete poll", 'L');
    let mut buttons = vec![save.clone(), ButtonType::cancel()];
    if ex.is_some() {
        buttons.push(delete.clone());
    }
    let heading = if ex.is_none() { "Ask the community" } else { "Edit poll" };
    let dialog = Dialog {
        title: if ex.is_none() { "New poll" } else { "Edit poll" }.into(),
        header_text: Some(heading.into()),
        content: Some(scroll),
        buttons,
        ..Default::default()
    };
    let handle = ui.build_dialog(dialog);
    if let Some(b) = handle.button(&delete) {
        ui.add_class(b, "danger-ghost-button");
    }
    let (h2, f) = (handle.clone(), form.clone());
    let existing_for_filter = existing.clone();
    let multi_n = multi;
    handle.set_button_filter(move |ui, kind| {
        if *kind == ButtonType::cancel() {
            return true;
        }
        if *kind == delete {
            // consumed: it asks first, closes when the server agreed
            let (h, status) = (h2.clone(), f.status);
            let id = existing_for_filter.as_ref().and_then(|e| text(e, "id")).unwrap_or("").to_string();
            kit::confirm(ui, "Delete this poll?", "Its votes are deleted too.", move |ui| {
                let news = crate::app::app().net.news.clone();
                kit::run(
                    ui,
                    move || news.delete_poll(&id).map_err(|e| e.to_string()),
                    move |ui, _| {
                        h.close(ui);
                        view::show_news(&crate::app::app(), ui);
                    },
                    move |ui, e| ui.set_text(status, &e),
                );
            });
            return false;
        }
        // the save button: kept open until the server accepted it
        let mut poll = json!({});
        if let Some(id) = existing_for_filter.as_ref().and_then(|e| text(e, "id")) {
            poll["id"] = json!(id);
        }
        poll["question"] = json!(ui.get_text(question));
        poll["description"] = json!(ui.get_text(description));
        if let Some(image) = f.image.borrow().as_ref() {
            poll["image"] = json!(image);
        }
        let options: Vec<Value> =
            f.option_fields.borrow().iter().map(|x| ui.get_text(*x)).filter(|t| !t.trim().is_empty()).map(Value::from).collect();
        poll["options"] = Value::Array(options);
        poll["multi"] = json!(ui.is_selected(multi_n));
        poll["showResults"] = json!(if ui.is_selected(results_first) { "always" } else { "after_vote" });
        let selected = ui.selected_index(ends).unwrap_or(0) as i64;
        let choice = selected - i64::from(current_end > 0);
        let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis() as i64);
        poll["closesAt"] = json!(if choice < 0 {
            current_end
        } else if DURATION_MILLIS[choice as usize] == 0 {
            0
        } else {
            now + DURATION_MILLIS[choice as usize]
        });
        poll["closed"] = json!(ui.is_selected(closed));
        let save_button = h2.button(&ButtonType::new(&if existing_for_filter.is_none() { "Create poll" } else { "Save" }.to_string(), 'O'));
        if let Some(b) = save_button {
            ui.set_disable(b, true);
        }
        ui.set_text(f.status, "Saving...");
        let news = crate::app::app().net.news.clone();
        let (h, status) = (h2.clone(), f.status);
        kit::run(
            ui,
            move || news.save_poll(poll).map_err(|e| e.to_string()),
            move |ui, _| {
                h.close(ui);
                view::show_news(&crate::app::app(), ui);
            },
            move |ui, e| {
                if let Some(b) = save_button {
                    ui.set_disable(b, false);
                }
                ui.set_text(status, &e);
            },
        );
        false
    });
    ui.show_dialog(app.shell().win, &handle);
}
