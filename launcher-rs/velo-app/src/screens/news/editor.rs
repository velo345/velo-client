//! `ui/NewsEditorView`: the owner-only post editor - basics (title, summary, tag, version, accent colour, pinned), a
//! cover image, and the body as a list of blocks (heading, text, image, callout, list, divider, button) you can add,
//! reorder and remove, with a live preview of the finished post next to it. Images are uploaded when picked (or dropped
//! onto the editor). "Import post" loads a prepared post file (JSON; images can be given as `file:relative/path.png`
//! and are uploaded on import).

use super::{news_ui, view};
use crate::app::App;
use crate::screens::home::news::{flag, text};
use crate::screens::kit;
use crate::widgets;
use serde_json::{json, Map, Value};
use std::cell::RefCell;
use std::path::{Path, PathBuf};
use std::rc::Rc;
use velo_ui::prelude::*;

const TAGS: [&str; 6] = ["Update", "News", "Event", "Community", "Sneak peek", "Fix"];
const BLOCK_TYPES: [(&str, &str); 7] =
    [("heading", "Heading"), ("text", "Text"), ("image", "Image"), ("callout", "Callout"), ("list", "List"), ("divider", "Divider"), ("button", "Button")];

struct Editor {
    post: RefCell<Value>,
    blocks_box: NodeId,
    preview: NodeId,
    preview_delay: AnimationId,
    status: NodeId,
    cover_box: NodeId,
    basics_box: NodeId,
}

/// `NewsEditorView.build(host, existing)`.
pub fn build(app: &Rc<App>, ui: &mut Ui, existing: Option<&Value>) -> NodeId {
    let post = existing.cloned().unwrap_or_else(fresh);
    let blocks_box = ui.vbox(10.0, &[]);
    let preview = ui.stack(&[]);
    let preview_delay = ui.pause_transition(160.0);
    let status = ui.label("");
    let cover_box = ui.stack(&[]);
    let basics_box = ui.vbox(0.0, &[]);
    let ed = Rc::new(Editor { post: RefCell::new(post), blocks_box, preview, preview_delay, status, cover_box, basics_box });
    let e = ed.clone();
    ui.set_on_finished(preview_delay, move |ui| render_preview(ui, &e));
    root(app, ui, &ed, existing.is_none())
}

fn fresh() -> Value {
    json!({"title": "", "summary": "", "tag": "Update", "blocks": [{"type": "text", "text": ""}]})
}

fn root(_app: &Rc<App>, ui: &mut Ui, ed: &Rc<Editor>, is_new: bool) -> NodeId {
    let back = kit::back_button(ui, "News", None);
    ui.on_action(back, |ui, _| {
        kit::confirm(ui, "Leave the editor?", "Unsaved changes to this post are lost.", |ui| view::show_news(&crate::app::app(), ui));
    });
    let heading = widgets::label(ui, if is_new { "New post" } else { "Edit post" }, &["page-title"]);
    let spacer = widgets::hspacer(ui);
    let import_button = widgets::button(ui, "Import post...", &["glass-button"]);
    let e = ed.clone();
    ui.on_action(import_button, move |ui, _| import_post(ui, &e));
    let published = flag(&ed.post.borrow(), "published");
    let draft = widgets::button(ui, if published { "Unpublish" } else { "Save draft" }, &["glass-button"]);
    let e = ed.clone();
    ui.on_action(draft, move |ui, _| save(ui, &e, false));
    let publish = widgets::button(ui, if published { "Save changes" } else { "Publish" }, &["primary-button"]);
    let e = ed.clone();
    ui.on_action(publish, move |ui, _| save(ui, &e, true));
    let top = ui.hbox(10.0, &[back, heading, spacer, ed.status, import_button, draft, publish]);
    ui.set_alignment(top, Pos::CenterLeft);
    ui.add_class(ed.status, "news-card-date");

    let cover_editor = cover_editor(ui, ed);
    let cover_section = section(ui, "Cover image", cover_editor);
    let content = content_editor(ui, ed);
    let content_section = section(ui, "Content", content);
    let form = ui.vbox(14.0, &[ed.basics_box, cover_section, content_section]);
    ui.set_padding(form, (0.0, 10.0, 20.0, 0.0));
    rebuild_basics(ui, ed);
    let form_scroll = kit::page_scroll(ui, form);
    ui.set_min_width(form_scroll, 380.0);
    ui.set_pref_width(form_scroll, 470.0);

    let preview_label = widgets::label(ui, "LIVE PREVIEW", &["news-section-label"]);
    let preview_scroll = kit::page_scroll(ui, ed.preview);
    ui.set_vgrow(preview_scroll, Priority::Always);
    let preview_column = ui.vbox(8.0, &[preview_label, preview_scroll]);
    ui.add_class(preview_column, "news-preview-frame");
    ui.set_hgrow(preview_column, Priority::Always);

    let body = ui.hbox(16.0, &[form_scroll, preview_column]);
    ui.set_vgrow(body, Priority::Always);
    render_preview(ui, ed);
    ui.vbox(14.0, &[top, body])
}

fn section(ui: &mut Ui, title: &str, content: NodeId) -> NodeId {
    let label = widgets::label(ui, title, &["section-label"]);
    let boxed = ui.vbox(10.0, &[label, content]);
    ui.add_class(boxed, "news-editor-section");
    boxed
}

fn schedule_preview(ui: &mut Ui, ed: &Rc<Editor>) {
    ui.play_from_start(ed.preview_delay);
}

fn render_preview(ui: &mut Ui, ed: &Rc<Editor>) {
    let post = ed.post.borrow().clone();
    let article = view::article(ui, &post);
    ui.rebuild(ed.preview, &[article]);
}

fn set(ui: &mut Ui, ed: &Rc<Editor>, key: &str, value: Option<&str>) {
    {
        let mut post = ed.post.borrow_mut();
        match value {
            None => {
                post.as_object_mut().map(|o| o.remove(key));
            }
            Some(v) => post[key] = json!(v),
        }
    }
    schedule_preview(ui, ed);
}

fn hex(c: Rgba) -> String {
    let [r, g, b, _] = c.bytes();
    format!("#{r:02x}{g:02x}{b:02x}")
}

fn labeled(ui: &mut Ui, label: &str, node: NodeId) -> NodeId {
    let l = widgets::label(ui, label, &["news-field-label"]);
    ui.vbox(4.0, &[l, node])
}

fn field(ui: &mut Ui, ed: &Rc<Editor>, prompt: &str, key: &'static str) -> NodeId {
    let value = text(&ed.post.borrow(), key).unwrap_or("").to_string();
    let f = ui.text_field(&value);
    ui.set_prompt_text(f, prompt);
    let e = ed.clone();
    ui.listen(f, Prop::Text, move |ui, f| {
        let v = ui.get_text(f);
        set(ui, &e, key, Some(&v));
    });
    f
}

fn rebuild_basics(ui: &mut Ui, ed: &Rc<Editor>) {
    let title = field(ui, ed, "Title - e.g. \"Velo Client 0.8.4 is here\"", "title");
    let summary = ui.text_area(text(&ed.post.borrow(), "summary").unwrap_or(""));
    ui.set_prompt_text(summary, "One or two sentences for the banner and the post card");
    ui.set_wrap_text(summary, true);
    ui.set_pref_row_count(summary, 2);
    let e = ed.clone();
    ui.listen(summary, Prop::Text, move |ui, s| {
        let v = ui.get_text(s);
        set(ui, &e, "summary", Some(&v));
    });

    // the editable ComboBox is a plain one here (velo-ui has no editable combo): the list plus the post's own tag
    let current = text(&ed.post.borrow(), "tag").unwrap_or("Update").to_string();
    let mut tags: Vec<&str> = TAGS.to_vec();
    if !tags.contains(&current.as_str()) {
        tags.push(&current);
    }
    let tag = ui.combo_box(&tags);
    ui.set_combo_value(tag, &current);
    let e = ed.clone();
    ui.listen(tag, Prop::Value, move |ui, c| {
        if let Some(v) = ui.combo_value(c) {
            set(ui, &e, "tag", Some(&v));
        }
    });
    ui.set_pref_width(tag, 150.0);
    // an editable ComboBox is a text field with an arrow: 43 px high in JavaFX
    ui.set_min_height(tag, 43.0);
    let version = field(ui, ed, "Version (optional)", "version");
    ui.set_pref_width(version, 130.0);

    let accent = text(&ed.post.borrow(), "accent").map(str::to_string);
    let valid = news_ui::valid_color(accent.as_deref()).is_some();
    let color = ui.color_picker(if valid { Rgba::web(accent.as_deref().unwrap_or("#ff4444")) } else { Rgba::web("#ff4444") });
    ui.add_class(color, "button");
    let themed = ui.check_box("Theme color");
    ui.set_selected(themed, !valid);
    ui.set_disable(color, !valid);
    let e = ed.clone();
    ui.listen(color, Prop::Value, move |ui, c| {
        let v = hex(ui.color_value(c));
        set(ui, &e, "accent", Some(&v));
    });
    let e = ed.clone();
    ui.listen(themed, Prop::Selected, move |ui, t| {
        let on = ui.is_selected(t);
        ui.set_disable(color, on);
        let v = hex(ui.color_value(color));
        set(ui, &e, "accent", if on { None } else { Some(&v) });
    });
    let pinned = ui.check_box("Pin to the top of the banner (unpins the post pinned before)");
    ui.set_selected(pinned, flag(&ed.post.borrow(), "pinned"));
    let e = ed.clone();
    ui.listen(pinned, Prop::Selected, move |ui, p| {
        let on = ui.is_selected(p);
        e.post.borrow_mut()["pinned"] = json!(on);
        schedule_preview(ui, &e);
    });

    let tag_l = labeled(ui, "Tag", tag);
    let version_l = labeled(ui, "Version", version);
    let tag_row = ui.hbox(10.0, &[tag_l, version_l]);
    let accent_l = labeled(ui, "Accent", color);
    let color_row = ui.hbox(10.0, &[accent_l, themed]);
    ui.set_alignment(color_row, Pos::BottomLeft);
    let column = ui.vbox(10.0, &[title, summary, tag_row, color_row, pinned]);
    let basics = section(ui, "Basics", column);
    ui.rebuild(ed.basics_box, &[basics]);
}

// ---- Cover ----

fn cover_editor(ui: &mut Ui, ed: &Rc<Editor>) -> NodeId {
    refresh_cover(ui, ed);
    let upload = widgets::button(ui, "Upload image...", &["glass-button"]);
    let e = ed.clone();
    ui.on_action(upload, move |ui, _| {
        let e = e.clone();
        pick_image(ui, &e.clone(), move |ui, id| {
            set(ui, &e, "cover", Some(&id));
            refresh_cover(ui, &e);
        });
    });
    let remove = widgets::button(ui, "Remove", &["ghost-button"]);
    let e = ed.clone();
    ui.on_action(remove, move |ui, _| {
        set(ui, &e, "cover", None);
        refresh_cover(ui, &e);
    });
    let hint = widgets::label(ui, "Wide images look best (16:9 or wider). You can also drop an image here.", &["settings-row-hint"]);
    ui.set_wrap_text(hint, true);
    let e = ed.clone();
    accept_drops(ui, ed.cover_box, &e, move |ui, e, id| {
        set(ui, e, "cover", Some(&id));
        refresh_cover(ui, e);
    });
    let buttons = ui.hbox(8.0, &[upload, remove]);
    ui.vbox(8.0, &[ed.cover_box, buttons, hint])
}

fn refresh_cover(ui: &mut Ui, ed: &Rc<Editor>) {
    let post = ed.post.borrow().clone();
    let cover = news_ui::cover(ui, text(&post, "cover"), text(&post, "accent"), text(&post, "tag"), 12.0);
    ui.set_pref_height(cover, 150.0);
    ui.rebuild(ed.cover_box, &[cover]);
}

// ---- Blocks ----

fn content_editor(ui: &mut Ui, ed: &Rc<Editor>) -> NodeId {
    rebuild_blocks(ui, ed);
    let add = ui.flow(6.0, 6.0, &[]);
    for (kind, name) in BLOCK_TYPES {
        let button = widgets::button(ui, &format!("+ {name}"), &["mini-button"]);
        let e = ed.clone();
        ui.on_action(button, move |ui, _| {
            let mut block = Map::new();
            block.insert("type".into(), json!(kind));
            if kind == "list" {
                block.insert("items".into(), json!([]));
            }
            if kind == "callout" {
                block.insert("style".into(), json!("info"));
            }
            blocks_mut(&e).push(Value::Object(block));
            rebuild_blocks(ui, &e);
            schedule_preview(ui, &e);
        });
        ui.add(add, button);
    }
    let hint = widgets::label(ui, "Text supports **bold**, *italic*, `code` and [links](https://example.com).", &["settings-row-hint"]);
    ui.set_wrap_text(hint, true);
    ui.vbox(10.0, &[ed.blocks_box, add, hint])
}

/// `blocks()`: the post's block array, made when missing.
fn blocks_mut(ed: &Rc<Editor>) -> std::cell::RefMut<'_, Vec<Value>> {
    {
        let mut post = ed.post.borrow_mut();
        if !post.get("blocks").is_some_and(Value::is_array) {
            post["blocks"] = json!([]);
        }
    }
    std::cell::RefMut::map(ed.post.borrow_mut(), |p| match p.get_mut("blocks") {
        Some(Value::Array(a)) => a,
        _ => unreachable!("made above"),
    })
}

fn rebuild_blocks(ui: &mut Ui, ed: &Rc<Editor>) {
    let blocks = blocks_mut(ed).clone();
    let mut nodes = Vec::new();
    for (i, b) in blocks.iter().enumerate() {
        nodes.push(block_editor(ui, ed, b, i, blocks.len()));
    }
    if blocks.is_empty() {
        nodes.push(widgets::label(ui, "No content yet - add a block below.", &["settings-row-hint"]));
    }
    ui.rebuild(ed.blocks_box, &nodes);
}

fn tool(ui: &mut Ui, glyph: &str, action: impl Fn(&mut Ui) + 'static) -> NodeId {
    let button = widgets::button(ui, glyph, &["mini-button"]);
    ui.on_action(button, move |ui, _| action(ui));
    button
}

fn block_editor(ui: &mut Ui, ed: &Rc<Editor>, block: &Value, index: usize, count: usize) -> NodeId {
    let kind = text(block, "type").unwrap_or("").to_string();
    let name = BLOCK_TYPES.iter().find(|t| t.0 == kind).map_or("Block", |t| t.1);
    let label = widgets::label(ui, &name.to_uppercase(), &["news-block-type"]);
    let spacer = widgets::hspacer(ui);
    let e = ed.clone();
    let up = tool(ui, "\u{2191}", move |ui| move_block(ui, &e, index, -1));
    ui.set_disable(up, index == 0);
    let e = ed.clone();
    let down = tool(ui, "\u{2193}", move |ui| move_block(ui, &e, index, 1));
    ui.set_disable(down, index + 1 == count);
    let e = ed.clone();
    let remove = tool(ui, "\u{2715}", move |ui| {
        blocks_mut(&e).remove(index);
        rebuild_blocks(ui, &e);
        schedule_preview(ui, &e);
    });
    let header = ui.hbox(6.0, &[label, spacer, up, down, remove]);
    ui.set_alignment(header, Pos::CenterLeft);
    let boxed = ui.vbox(8.0, &[header]);
    ui.add_class(boxed, "news-block-editor");

    match kind.as_str() {
        "heading" => {
            let f = block_field(ui, ed, block, index, "text", "Heading text");
            ui.add(boxed, f);
        }
        "text" => {
            let f = block_area(ui, ed, block, index, "text", "Write a paragraph...", 4);
            ui.add(boxed, f);
        }
        "callout" => {
            let style = ui.combo_box(&["info", "success", "warning"]);
            ui.set_combo_value(style, text(block, "style").unwrap_or("info"));
            let e = ed.clone();
            ui.listen(style, Prop::Value, move |ui, c| {
                if let Some(v) = ui.combo_value(c) {
                    set_block(&e, index, "style", json!(&*v));
                    schedule_preview(ui, &e);
                }
            });
            let area = block_area(ui, ed, block, index, "text", "Something to highlight", 2);
            ui.add_all(boxed, &[style, area]);
        }
        "list" => {
            let area = ui.text_area(&news_ui::strings(block, "items").join("\n"));
            ui.set_prompt_text(area, "One item per line");
            ui.set_pref_row_count(area, 4);
            ui.set_wrap_text(area, true);
            let e = ed.clone();
            ui.listen(area, Prop::Text, move |ui, a| {
                let typed = ui.get_text(a);
                let items: Vec<Value> = typed
                    .split('\n')
                    .map(|line| line.trim_start().trim_start_matches(['-', '*', '\u{2022}']).trim().to_string())
                    .filter(|l| !l.is_empty())
                    .map(Value::from)
                    .collect();
                set_block(&e, index, "items", Value::Array(items));
                schedule_preview(ui, &e);
            });
            ui.add(boxed, area);
        }
        "image" => {
            let thumb = ui.stack(&[]);
            refresh_block_cover(ui, ed, thumb, block);
            let e = ed.clone();
            let set_image = Rc::new(move |ui: &mut Ui, e2: &Rc<Editor>, id: String| {
                set_block(e2, index, "image", json!(id));
                let b = e2.post.borrow()["blocks"][index].clone();
                refresh_block_cover(ui, e2, thumb, &b);
                schedule_preview(ui, e2);
            });
            let again = set_image.clone();
            accept_drops(ui, thumb, &e, move |ui, e, id| again(ui, e, id));
            let pick = widgets::button(ui, if text(block, "image").is_none() { "Upload image..." } else { "Replace image..." }, &["glass-button"]);
            let e = ed.clone();
            ui.on_action(pick, move |ui, _| {
                let (e, set_image) = (e.clone(), set_image.clone());
                pick_image(ui, &e.clone(), move |ui, id| set_image(ui, &e, id));
            });
            let caption = block_field(ui, ed, block, index, "caption", "Caption (optional)");
            ui.add_all(boxed, &[thumb, pick, caption]);
        }
        "button" => {
            let a = block_field(ui, ed, block, index, "text", "Button text");
            let b = block_field(ui, ed, block, index, "url", "https://...");
            ui.add_all(boxed, &[a, b]);
        }
        _ => {}
    }
    boxed
}

fn refresh_block_cover(ui: &mut Ui, ed: &Rc<Editor>, thumb: NodeId, block: &Value) {
    let accent = text(&ed.post.borrow(), "accent").map(str::to_string);
    let cover = news_ui::cover(ui, text(block, "image"), accent.as_deref(), Some("image"), 10.0);
    ui.set_pref_height(cover, 110.0);
    ui.rebuild(thumb, &[cover]);
}

fn set_block(ed: &Rc<Editor>, index: usize, key: &str, value: Value) {
    if let Some(b) = blocks_mut(ed).get_mut(index) {
        b[key] = value;
    }
}

fn move_block(ui: &mut Ui, ed: &Rc<Editor>, index: usize, step: i64) {
    let target = index as i64 + step;
    {
        let mut blocks = blocks_mut(ed);
        if target < 0 || target as usize >= blocks.len() {
            return;
        }
        blocks.swap(index, target as usize);
    }
    rebuild_blocks(ui, ed);
    schedule_preview(ui, ed);
}

fn block_field(ui: &mut Ui, ed: &Rc<Editor>, block: &Value, index: usize, key: &'static str, prompt: &str) -> NodeId {
    let f = ui.text_field(text(block, key).unwrap_or(""));
    ui.set_prompt_text(f, prompt);
    let e = ed.clone();
    ui.listen(f, Prop::Text, move |ui, f| {
        let v = ui.get_text(f);
        set_block(&e, index, key, json!(v));
        schedule_preview(ui, &e);
    });
    f
}

fn block_area(ui: &mut Ui, ed: &Rc<Editor>, block: &Value, index: usize, key: &'static str, prompt: &str, rows: u32) -> NodeId {
    let a = ui.text_area(text(block, key).unwrap_or(""));
    ui.set_prompt_text(a, prompt);
    ui.set_wrap_text(a, true);
    ui.set_pref_row_count(a, rows);
    let e = ed.clone();
    ui.listen(a, Prop::Text, move |ui, a| {
        let v = ui.get_text(a);
        set_block(&e, index, key, json!(v));
        schedule_preview(ui, &e);
    });
    a
}

// ---- Images ----

fn pick_image(ui: &mut Ui, ed: &Rc<Editor>, on_uploaded: impl Fn(&mut Ui, String) + 'static) {
    let chooser = FileChooser::new("Choose an image").filter("Images", &["*.png", "*.jpg", "*.jpeg", "*.gif", "*.bmp"]);
    let (e, done) = (ed.clone(), Rc::new(on_uploaded));
    ui.show_open_dialog(chooser, move |ui, file| {
        if let Some(file) = file {
            upload(ui, &e, file, done);
        }
    });
}

fn accept_drops(ui: &mut Ui, target: NodeId, ed: &Rc<Editor>, on_uploaded: impl Fn(&mut Ui, &Rc<Editor>, String) + 'static) {
    ui.on_drag_over(target, |_, e| {
        if !e.files.is_empty() {
            e.accept_transfer();
        }
        e.consume();
    });
    let (e, done) = (ed.clone(), Rc::new(on_uploaded));
    ui.on_drag_dropped(target, move |ui, ev| {
        if let Some(file) = ev.files.first().cloned() {
            let (e2, done) = (e.clone(), done.clone());
            upload(ui, &e, file, Rc::new(move |ui, id| done(ui, &e2, id)));
        }
        ev.set_drop_completed(true);
        ev.consume();
    });
}

fn upload(ui: &mut Ui, ed: &Rc<Editor>, file: PathBuf, on_uploaded: Rc<dyn Fn(&mut Ui, String)>) {
    let name = file.file_name().map(|n| n.to_string_lossy().to_string()).unwrap_or_default();
    ui.set_text(ed.status, &format!("Uploading {name}..."));
    let news = crate::app::app().net.news.clone();
    let (status, status2) = (ed.status, ed.status);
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
            ui.set_text(status, "Image uploaded.");
            on_uploaded(ui, id);
        },
        move |ui, error| ui.set_text(status2, &format!("Upload failed: {error}")),
    );
}

/// Loads a prepared post (JSON). `file:...` image references are uploaded first.
fn import_post(ui: &mut Ui, ed: &Rc<Editor>) {
    let chooser = FileChooser::new("Import a post file").filter("Velo post", &["*.json"]);
    let e = ed.clone();
    ui.show_open_dialog(chooser, move |ui, file| {
        let Some(file) = file else { return };
        ui.set_text(e.status, "Importing...");
        let dir = file.parent().map(Path::to_path_buf).unwrap_or_default();
        let keep_id = text(&e.post.borrow(), "id").map(str::to_string);
        let was_published = flag(&e.post.borrow(), "published");
        let news = crate::app::app().net.news.clone();
        let (e_ok, e_err) = (e.clone(), e.clone());
        kit::run(
            ui,
            move || {
                let source = std::fs::read_to_string(&file).map_err(|e| e.to_string())?;
                let mut imported: Value = serde_json::from_str(&source).map_err(|e| e.to_string())?;
                let Some(object) = imported.as_object_mut() else { return Err("not a JSON object".into()) };
                object.remove("id");
                object.remove("published");
                resolve_image(&news, object, "cover", &dir)?;
                if let Some(blocks) = object.get_mut("blocks").and_then(Value::as_array_mut) {
                    for b in blocks {
                        if let Some(o) = b.as_object_mut() {
                            resolve_image(&news, o, "image", &dir)?;
                        }
                    }
                }
                Ok(imported)
            },
            move |ui, mut imported| {
                if let Some(id) = keep_id {
                    imported["id"] = json!(id);
                }
                imported["published"] = json!(was_published);
                *e_ok.post.borrow_mut() = imported;
                rebuild_basics(ui, &e_ok);
                refresh_cover(ui, &e_ok);
                rebuild_blocks(ui, &e_ok);
                render_preview(ui, &e_ok);
                ui.set_text(e_ok.status, "Imported - check the preview, then publish.");
            },
            move |ui, error| ui.set_text(e_err.status, &format!("Import failed: {error}")),
        );
    });
}

fn resolve_image(news: &velo_net::social::NewsApi, object: &mut Map<String, Value>, key: &str, dir: &Path) -> Result<(), String> {
    let Some(value) = object.get(key).and_then(Value::as_str).and_then(|v| v.strip_prefix("file:")).map(str::to_string) else { return Ok(()) };
    let path = dir.join(value);
    let bytes = std::fs::read(&path).map_err(|e| e.to_string())?;
    let id = news.upload_image(&bytes).map_err(|e| e.to_string())?;
    object.insert(key.into(), json!(id));
    Ok(())
}

// ---- Saving ----

fn save(ui: &mut Ui, ed: &Rc<Editor>, publish: bool) {
    let blank = text(&ed.post.borrow(), "title").is_none_or(|t| t.trim().is_empty());
    if blank {
        ui.set_text(ed.status, "Give the post a title first.");
        return;
    }
    let mut copy = ed.post.borrow().clone();
    copy["published"] = json!(publish);
    ui.set_text(ed.status, if publish { "Publishing..." } else { "Saving..." });
    let news = crate::app::app().net.news.clone();
    let status = ed.status;
    kit::run(
        ui,
        move || news.save_post(copy).map_err(|e| e.to_string()),
        move |ui, saved| {
            let app = crate::app::app();
            let page = view::post_page(&app, ui, &saved, true);
            app.set_content(ui, page);
        },
        move |ui, error| ui.set_text(status, &error),
    );
}
