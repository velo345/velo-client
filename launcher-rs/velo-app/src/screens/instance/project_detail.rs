//! `ui/ProjectDetailView` and `InstanceDetailView.showProjectDetail`: a Modrinth project's page (description, gallery,
//! every compatible version) in place of the section's lists.

use super::install::{self, Refresh};
use super::packs::{icon_view, text_color};
use crate::screens::kit;
use crate::{data, widgets};
use regex::Regex;
use std::rc::Rc;
use velo_core::data::installed_assets::{self, Kind};
use velo_core::instance::Instance;
use velo_core::modrinth::{self, GalleryImage, Project, ProjectVersion};
use velo_ui::prelude::*;

fn count(n: i64) -> String {
    if n >= 1_000_000 {
        format!("{}M", velo_core::files::java_fixed(n as f64 / 1_000_000.0, 1))
    } else if n >= 1000 {
        format!("{}K", velo_core::files::java_fixed(n as f64 / 1_000.0, 1))
    } else {
        n.to_string()
    }
}

/// Strips the common Markdown tokens down to plain, readable text.
fn plain_text(markdown: Option<&str>) -> String {
    let Some(text) = markdown.filter(|m| !m.trim().is_empty()) else { return "No description provided.".into() };
    let step = |p: &str, with: &str, s: String| Regex::new(p).map(|r| r.replace_all(&s, with).into_owned()).unwrap_or(s);
    let s = step(r"!\[[^\]]*\]\([^)]*\)", "", text.to_string());
    let s = step(r"\[([^\]]*)\]\([^)]*\)", "$1", s);
    let s = step(r"(?m)^#{1,6}\s*", "", s);
    let s = step(r"[*_`]{1,3}", "", s);
    let s = step(r"</?[a-zA-Z][^>]*>", "", s);
    step(r"\n{3,}", "\n\n", s).trim().to_string()
}

/// `statLabel`: version-tag label in the theme's text colour.
fn stat(ui: &mut Ui, text: &str) -> NodeId {
    let l = widgets::label(ui, text, &["version-tag"]);
    ui.set_text_fill(l, text_color());
    l
}

fn heading(ui: &mut Ui, text: &str) -> NodeId {
    let l = ui.label(text);
    ui.set_font(l, FontSpec::new("Geist", 15.0).weight(700));
    ui.set_text_fill(l, text_color());
    l
}

fn gallery_thumb(ui: &mut Ui, image: &GalleryImage, on_click: impl Fn(&mut Ui) + 'static) -> NodeId {
    let view = ui.image_view(None);
    ui.set_fit_width(view, 180.0);
    ui.set_fit_height(view, 110.0);
    ui.set_preserve_ratio(view, true);
    load_into(ui, view, &image.url);
    let holder = ui.stack(&[view]);
    ui.set_pref_size(holder, 180.0, 110.0);
    ui.add_class(holder, "glass-panel");
    ui.set_cursor(holder, Cursor::Hand);
    ui.on_mouse_clicked(holder, move |ui, _| on_click(ui));
    holder
}

fn load_into(ui: &mut Ui, view: NodeId, url: &str) {
    let (loader, url) = (crate::app::app().net.icons.clone(), url.to_string());
    widgets::background(ui, move || loader.fetch(&url).and_then(|b| Image::from_bytes(&b)), move |ui, image| {
        if ui.exists(view) {
            ui.set_image(view, image);
        }
    });
}

fn open_lightbox(ui: &mut Ui, page: NodeId, images: Rc<Vec<GalleryImage>>, start: usize) {
    let index = Rc::new(std::cell::Cell::new(start));
    let big = ui.image_view(None);
    ui.set_preserve_ratio(big, true);
    let caption = ui.label("");
    ui.set_wrap_text(caption, true);
    ui.set_text_fill(caption, Rgba::WHITE);
    ui.set_max_width(caption, 640.0);
    ui.set_alignment(caption, Pos::Center);
    ui.set_text_alignment(caption, TextAlignment::Center);
    let counter = ui.label("");
    ui.set_text_fill(counter, Rgba::web("#cccccc"));
    let prev = widgets::button(ui, "<", &["button-compact"]);
    let next = widgets::button(ui, ">", &["button-compact"]);
    let multi = images.len() > 1;
    ui.set_shown(prev, multi);
    ui.set_shown(next, multi);
    let show: Rc<dyn Fn(&mut Ui)> = {
        let (images, index) = (images.clone(), index.clone());
        Rc::new(move |ui| {
            let image = &images[index.get()];
            ui.set_image(big, None);
            load_into(ui, big, &image.url);
            let title = image.title.clone().unwrap_or_default();
            let title = title.trim();
            let description = image.description.clone().unwrap_or_default();
            let description = description.trim();
            let text = if title.is_empty() {
                description.to_string()
            } else if description.is_empty() {
                title.to_string()
            } else {
                format!("{title}  -  {description}")
            };
            ui.set_text(caption, &text);
            ui.set_text(counter, &format!("{} / {}", index.get() + 1, images.len()));
        })
    };
    for (button, step) in [(prev, -1i32), (next, 1)] {
        let (images, index, show) = (images.clone(), index.clone(), show.clone());
        ui.on_action(button, move |ui, _| {
            let n = images.len() as i32;
            index.set((((index.get() as i32 + step) % n + n) % n) as usize);
            show(ui);
        });
    }
    show(ui);
    let column = ui.vbox(8.0, &[big, caption, counter]);
    ui.set_alignment(column, Pos::Center);
    let nav = ui.hbox(20.0, &[prev, column, next]);
    ui.set_alignment(nav, Pos::Center);
    let close = widgets::button(ui, "\u{2715}", &["button-compact"]);
    let content = ui.stack(&[nav, close]);
    ui.set_child_alignment(close, Pos::TopRight);
    ui.set_margin(close, 16.0);
    let backdrop = ui.stack(&[content]);
    ui.add_class(backdrop, "modal-backdrop");
    ui.listen(page, Prop::Width, move |ui, p| ui.set_fit_width(big, ui.width(p) - 180.0));
    ui.listen(page, Prop::Height, move |ui, p| ui.set_fit_height(big, ui.height(p) - 160.0));
    let dismiss = move |ui: &mut Ui| {
        ui.remove(page, backdrop);
        ui.dispose(backdrop);
    };
    ui.on_action(close, move |ui, _| dismiss(ui));
    ui.on_mouse_clicked(backdrop, move |ui, e| {
        if e.target == backdrop {
            dismiss(ui);
        }
    });
    ui.add(page, backdrop);
}

fn version_row(ui: &mut Ui, version: &ProjectVersion, installed: bool, on_install: Rc<dyn Fn(&mut Ui, ProjectVersion)>) -> NodeId {
    let name = version.name.clone().filter(|n| !n.trim().is_empty()).map(|n| format!("  -  {n}")).unwrap_or_default();
    let number = ui.label(&format!("{}{name}", version.version_number.clone().unwrap_or_default()));
    ui.set_font(number, FontSpec::new("Geist", 13.0).weight(700));
    ui.set_text_fill(number, text_color());
    let meta = format!(
        "{}  \u{b7}  {}",
        version.game_versions.clone().unwrap_or_default().join(", "),
        version.loaders.clone().unwrap_or_default().join(", ")
    );
    let meta = widgets::label(ui, &meta, &["version-tag"]);
    ui.set_text_fill(meta, text_color());
    let info = ui.vbox(2.0, &[number, meta]);
    ui.set_hgrow(info, Priority::Always);
    let install = widgets::button(ui, if installed { "Installed" } else { "Install" }, &["button-compact"]);
    ui.set_disable(install, installed);
    let v = version.clone();
    ui.on_action(install, move |ui, _| {
        ui.set_disable(install, true);
        ui.set_text(install, "Installing...");
        on_install(ui, v.clone());
    });
    let row = ui.hbox(10.0, &[info, install]);
    ui.add_class(row, "mod-row");
    ui.set_alignment(row, Pos::CenterLeft);
    row
}

pub fn build(ui: &mut Ui, back: Rc<dyn Fn(&mut Ui)>, detail: &Project, versions: &[ProjectVersion], installed_ids: &[String], on_install: Rc<dyn Fn(&mut Ui, ProjectVersion)>) -> NodeId {
    let page = ui.stack(&[]);
    let back_button = kit::back_button(ui, "", Some(back));
    let content = ui.vbox(16.0, &[back_button]);
    ui.set_padding(content, (4.0, 10.0, 14.0, 4.0));
    let icon = icon_view(ui, detail.icon_url.as_deref(), 96.0);
    let title = ui.label(&detail.title);
    ui.set_font(title, FontSpec::new("Geist", 22.0).weight(700));
    ui.set_text_fill(title, widgets::accent_color());
    let description = widgets::label(ui, &detail.description, &["section-subtitle"]);
    ui.set_wrap_text(description, true);
    ui.set_text_fill(description, text_color());
    let downloads = stat(ui, &format!("{} downloads", count(detail.downloads)));
    let followers = stat(ui, &format!("{} followers", count(detail.followers)));
    let stats = ui.hbox(14.0, &[downloads, followers]);
    let info = ui.vbox(6.0, &[title, description, stats]);
    let categories = detail.categories.clone().unwrap_or_default();
    if !categories.is_empty() {
        let flow = ui.flow(6.0, 6.0, &[]);
        for category in &categories {
            let chip = widgets::label(ui, category, &["version-tag"]);
            ui.set_text_fill(chip, text_color());
            ui.add_class(chip, "category-chip");
            ui.set_padding(chip, (2.0, 6.0, 2.0, 6.0));
            ui.add(flow, chip);
        }
        ui.add(info, flow);
    }
    ui.set_hgrow(info, Priority::Always);
    let header = ui.hbox(16.0, &[icon, info]);
    ui.set_alignment(header, Pos::TopLeft);
    ui.add(content, header);
    let gallery = Rc::new(detail.gallery.clone().unwrap_or_default());
    if !gallery.is_empty() {
        let h = heading(ui, "Gallery");
        let flow = ui.flow(10.0, 10.0, &[]);
        for (i, image) in gallery.iter().enumerate() {
            let images = gallery.clone();
            let thumb = gallery_thumb(ui, image, move |ui| open_lightbox(ui, page, images.clone(), i));
            ui.add(flow, thumb);
        }
        ui.add_all(content, &[h, flow]);
    }
    let desc_heading = heading(ui, "Description");
    let body = ui.label(&plain_text(detail.body.as_deref()));
    ui.set_wrap_text(body, true);
    ui.set_text_fill(body, text_color());
    let versions_heading = heading(ui, "Versions");
    ui.add_all(content, &[desc_heading, body, versions_heading]);
    if versions.is_empty() {
        let none = widgets::label(ui, "No compatible versions published.", &["section-subtitle"]);
        ui.set_text_fill(none, text_color());
        ui.add(content, none);
    }
    for v in versions {
        let row = version_row(ui, v, installed_ids.contains(&v.id), on_install.clone());
        ui.add(content, row);
    }
    let scroll = ui.scroll_pane(Some(content));
    ui.set_fit_to_width(scroll, true);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);
    let root = ui.vbox(0.0, &[scroll]);
    ui.set_vgrow(root, Priority::Always);
    ui.add(page, root);
    page
}

/// `showProjectDetail`: loads the project (and its versions for this profile) and swaps it into `container`.
pub fn show(ui: &mut Ui, container: NodeId, instance: &Instance, kind: Kind, folder: std::path::PathBuf, project_id: String, back: Rc<dyn Fn(&mut Ui)>) {
    let loading = crate::screens::skeleton_more::detail(ui);
    ui.rebuild(container, &[loading]);
    let (mc, id) = (data::version_of(instance).to_string(), data::id_of(instance).to_string());
    let env = crate::app::app().env.clone();
    let tour = crate::app::app().tour && !crate::gate_flow::network();
    let (p, m) = (project_id.clone(), mc.clone());
    widgets::background(
        ui,
        move || {
            if tour {
                return None;
            }
            let detail = modrinth::project(&p)?;
            let versions = modrinth::versions(&p, Some(&m), kind.modrinth_project_type(), "fabric").unwrap_or_default();
            let installed: Vec<String> = installed_assets::load_all(&env, &id, kind).into_iter().filter_map(|a| a.version_id).collect();
            Some((detail, versions, installed))
        },
        {
            let instance = instance.clone();
            move |ui, found: Option<(Project, Vec<ProjectVersion>, Vec<String>)>| {
                if !ui.exists(container) {
                    return;
                }
                let Some((detail, versions, installed)) = found else {
                    let none = super::worlds_tab::message_label(ui, "Couldn't load project details.");
                    ui.rebuild(container, &[none]);
                    return;
                };
                let again: Refresh = {
                    let (instance, folder, project_id, back) = (instance.clone(), folder.clone(), project_id.clone(), back.clone());
                    Rc::new(move |ui| show(ui, container, &instance, kind, folder.clone(), project_id.clone(), back.clone()))
                };
                let on_install: Rc<dyn Fn(&mut Ui, ProjectVersion)> = {
                    let (instance, folder) = (instance.clone(), folder.clone());
                    Rc::new(move |ui, version| {
                        let bar = ui.progress_bar(0.0);
                        install::install_version(ui, &instance, kind, folder.clone(), version, None, bar, again.clone());
                    })
                };
                let view = build(ui, back.clone(), &detail, &versions, &installed, on_install);
                ui.rebuild(container, &[view]);
            }
        },
    );
}
