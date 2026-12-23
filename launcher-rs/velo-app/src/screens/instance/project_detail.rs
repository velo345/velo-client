//! A Modrinth project's page, in place of the section's list: icon, name and numbers with the install button, then
//! Description / Gallery / Versions as tabs.

use super::changelog;
use super::install::{self, Refresh};
use super::packs::{card_flow, format_count, icon_view};
use crate::screens::kit;
use crate::{data, widgets};
use regex::Regex;
use std::rc::Rc;
use velo_core::data::installed_assets::{self, Kind};
use velo_core::instance::Instance;
use velo_core::modrinth::{self, GalleryImage, Project, ProjectVersion};
use velo_ui::prelude::*;

/// Descriptions may only show pictures from the places project pages normally keep them.
const PICTURE_HOSTS: [&str; 6] = ["cdn.modrinth.com", "i.imgur.com", "raw.githubusercontent.com", "github.com", "user-images.githubusercontent.com", "camo.githubusercontent.com"];
const TEXT_WIDTH: f64 = 760.0;

fn picture_allowed(url: &str) -> bool {
    url.strip_prefix("https://").and_then(|rest| rest.split(['/', '?', '#']).next()).is_some_and(|host| PICTURE_HOSTS.contains(&host))
}

// ---- the description ----

#[derive(Debug, PartialEq)]
enum Block {
    Heading(usize, String),
    Text(String),
    Bullet(String),
    Quote(String),
    Code(String),
    Picture(String),
    Rule,
}

/// Links to their words; no emphasis marks, no html.
fn inline(s: &str) -> String {
    let step = |p: &str, with: &str, s: String| Regex::new(p).map(|r| r.replace_all(&s, with).into_owned()).unwrap_or(s);
    let s = step(r"\[!\[[^\]]*\]\([^)]*\)\]\([^)]*\)", "", s.to_string());
    let s = step(r"!\[[^\]]*\]\([^)]*\)", "", s);
    let s = step(r"\[([^\]]*)\]\([^)]*\)", "$1", s);
    let s = step(r"</?[a-zA-Z][^>]*>", "", s);
    let s = s.replace("**", "").replace("__", "").replace('`', "").replace("&nbsp;", " ").replace("&amp;", "&");
    s.trim().to_string()
}

/// The Markdown (with the HTML project pages mix in) as a list of blocks.
fn blocks(markdown: &str) -> Vec<Block> {
    let picture = Regex::new(r#"!\[[^\]]*\]\(\s*([^)\s]+)[^)]*\)|<img[^>]*?src\s*=\s*["']([^"']+)["']"#).expect("a fixed pattern");
    let html_heading = Regex::new(r"(?i)<h([1-6])[^>]*>(.*?)</h[1-6]>").expect("a fixed pattern");
    let mut out = Vec::new();
    let mut paragraph = String::new();
    let mut code: Option<String> = None;
    let flush = |out: &mut Vec<Block>, paragraph: &mut String| {
        let text = inline(paragraph);
        if !text.is_empty() {
            out.push(Block::Text(text));
        }
        paragraph.clear();
    };
    for raw in markdown.lines().take(2000) {
        let line = raw.trim();
        if line.starts_with("```") {
            flush(&mut out, &mut paragraph);
            match code.take() {
                Some(c) => out.push(Block::Code(c.trim_end().to_string())),
                None => code = Some(String::new()),
            }
            continue;
        }
        if let Some(c) = &mut code {
            c.push_str(raw);
            c.push('\n');
            continue;
        }
        let pictures: Vec<String> = picture.captures_iter(line).filter_map(|c| c.get(1).or_else(|| c.get(2))).map(|m| m.as_str().to_string()).filter(|u| picture_allowed(u)).collect();
        if !pictures.is_empty() {
            flush(&mut out, &mut paragraph);
            out.extend(pictures.into_iter().map(Block::Picture));
        }
        if line.is_empty() {
            flush(&mut out, &mut paragraph);
        } else if let Some(h) = html_heading.captures(line) {
            flush(&mut out, &mut paragraph);
            out.push(Block::Heading(h[1].parse().unwrap_or(2), inline(&h[2])));
        } else if line.starts_with('#') {
            flush(&mut out, &mut paragraph);
            let level = line.chars().take_while(|c| *c == '#').count();
            let text = inline(line.trim_start_matches('#'));
            if !text.is_empty() {
                out.push(Block::Heading(level, text));
            }
        } else if line.len() >= 3 && line.chars().all(|c| matches!(c, '-' | '*' | '_' | ' ')) {
            flush(&mut out, &mut paragraph);
            out.push(Block::Rule);
        } else if let Some(rest) = line.strip_prefix("- ").or_else(|| line.strip_prefix("* ")).or_else(|| line.strip_prefix("+ ")) {
            flush(&mut out, &mut paragraph);
            out.push(Block::Bullet(inline(rest)));
        } else if let Some(rest) = line.strip_prefix('>') {
            flush(&mut out, &mut paragraph);
            out.push(Block::Quote(inline(rest)));
        } else if !line.starts_with('|') || !line.chars().all(|c| matches!(c, '|' | '-' | ':' | ' ')) {
            paragraph.push_str(line);
            paragraph.push(' ');
        }
    }
    flush(&mut out, &mut paragraph);
    out.truncate(400);
    out
}

fn load_into(ui: &mut Ui, view: NodeId, url: &str) {
    let (loader, url) = (crate::app::app().net.icons.clone(), url.to_string());
    widgets::background(ui, move || loader.fetch(&url).and_then(|b| Image::from_bytes(&b)), move |ui, image| {
        if ui.exists(view) {
            ui.set_image(view, image);
        }
    });
}

/// A description picture: its own size, but never wider than the text.
fn picture_node(ui: &mut Ui, url: &str) -> NodeId {
    let view = ui.image_view(None);
    ui.set_preserve_ratio(view, true);
    let (loader, url) = (crate::app::app().net.icons.clone(), url.to_string());
    widgets::background(ui, move || loader.fetch(&url).and_then(|b| Image::from_bytes(&b)), move |ui, image| {
        if let (true, Some(image)) = (ui.exists(view), image) {
            ui.set_fit_width(view, image.width().min(TEXT_WIDTH));
            ui.set_image(view, Some(image));
        }
    });
    view
}

fn description(ui: &mut Ui, markdown: Option<&str>) -> NodeId {
    let column = ui.vbox(8.0, &[]);
    ui.set_max_width(column, TEXT_WIDTH);
    let mut pictures = 0;
    let parsed = blocks(markdown.unwrap_or(""));
    if parsed.is_empty() {
        let none = widgets::label(ui, "No description provided.", &["t-muted"]);
        ui.add(column, none);
    }
    for block in parsed {
        let node = match block {
            Block::Heading(level, text) => {
                let l = widgets::label(ui, &text, &[if level <= 2 { "md-h1" } else { "md-h2" }]);
                ui.set_wrap_text(l, true);
                l
            }
            Block::Text(text) => {
                let l = widgets::label(ui, &text, &["md-text"]);
                ui.set_wrap_text(l, true);
                l
            }
            Block::Bullet(text) => {
                let l = widgets::label(ui, &format!("\u{2022}   {text}"), &["md-text", "md-bullet"]);
                ui.set_wrap_text(l, true);
                l
            }
            Block::Quote(text) => {
                let l = widgets::label(ui, &text, &["md-quote"]);
                ui.set_wrap_text(l, true);
                ui.set_max_width(l, MAX);
                l
            }
            Block::Code(text) => {
                let l = widgets::label(ui, &text, &["md-code"]);
                ui.set_wrap_text(l, true);
                ui.set_max_width(l, MAX);
                l
            }
            Block::Picture(url) => {
                pictures += 1;
                if pictures > 14 {
                    continue;
                }
                picture_node(ui, &url)
            }
            Block::Rule => widgets::region(ui, &["md-rule"]),
        };
        ui.add(column, node);
    }
    column
}

// ---- the gallery ----

fn gallery_thumb(ui: &mut Ui, image: &GalleryImage, on_click: impl Fn(&mut Ui) + 'static) -> NodeId {
    let view = ui.image_view(None);
    ui.set_fit_width(view, 272.0);
    ui.set_fit_height(view, 156.0);
    ui.set_preserve_ratio(view, true);
    load_into(ui, view, &image.url);
    let holder = ui.stack(&[view]);
    ui.set_min_height(holder, 164.0);
    ui.add_class(holder, "schem-picture");
    ui.set_cursor(holder, Cursor::Hand);
    ui.on_mouse_clicked(holder, move |ui, _| on_click(ui));
    holder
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

// ---- versions ----

fn version_row(ui: &mut Ui, version: &ProjectVersion, installed: bool, on_install: Rc<dyn Fn(&mut Ui, ProjectVersion)>) -> NodeId {
    let kind = version.version_type.clone().unwrap_or_else(|| "release".into());
    let (letter, class) = match kind.as_str() {
        "beta" => ("B", "version-dot-beta"),
        "alpha" => ("A", "version-dot-alpha"),
        _ => ("R", "version-dot-release"),
    };
    let dot = widgets::label(ui, letter, &["version-dot", class]);
    ui.set_alignment(dot, Pos::Center);
    let number = widgets::label(ui, version.version_number.as_deref().unwrap_or(""), &["ps-label"]);
    ui.set_min_width(number, 0.0);
    ui.set_text_overrun(number, Overrun::Ellipsis);
    let games = version.game_versions.clone().unwrap_or_default();
    let games = match games.len() {
        0..=3 => games.join(", "),
        _ => format!("{} - {}", games[0], games[games.len() - 1]),
    };
    let meta = format!("{games}  \u{b7}  {}  \u{b7}  {}", version.loaders.clone().unwrap_or_default().join(", "), changelog::age(version.date_published.as_deref()));
    let meta = widgets::label(ui, &meta, &["mod-stat"]);
    ui.set_min_width(meta, 0.0);
    ui.set_text_overrun(meta, Overrun::Ellipsis);
    let info = ui.vbox(2.0, &[number, meta]);
    ui.set_min_width(info, 0.0);
    ui.set_hgrow(info, Priority::Always);
    let install = widgets::button(ui, if installed { "Installed" } else { "Install" }, &["glass-button", "button-sm"]);
    ui.set_min_width(install, 92.0);
    ui.set_disable(install, installed);
    let v = version.clone();
    ui.on_action(install, move |ui, _| {
        ui.set_disable(install, true);
        ui.set_text(install, "Installing");
        on_install(ui, v.clone());
    });
    let row = ui.hbox(12.0, &[dot, info, install]);
    ui.add_class(row, "mod-card");
    ui.set_style(row, "-fx-padding: 9 10 9 10;");
    ui.set_alignment(row, Pos::CenterLeft);
    let notes = changelog::preview(version.changelog.as_deref(), 420);
    if !notes.is_empty() {
        ui.install_tooltip(info, Tooltip::new(&notes).show_delay(350));
    }
    row
}

pub fn build(ui: &mut Ui, back: Rc<dyn Fn(&mut Ui)>, detail: &Project, versions: &[ProjectVersion], installed_ids: &[String], on_install: Rc<dyn Fn(&mut Ui, ProjectVersion)>) -> NodeId {
    let page = ui.stack(&[]);
    let back_button = kit::back_button(ui, "", Some(back));

    // ---- header ----
    let icon = icon_view(ui, detail.icon_url.as_deref(), 80.0);
    let title = widgets::label(ui, &detail.title, &["md-title"]);
    ui.set_min_width(title, 0.0);
    ui.set_text_overrun(title, Overrun::Ellipsis);
    let summary = widgets::label(ui, &detail.description, &["md-text"]);
    ui.set_wrap_text(summary, true);
    ui.set_max_height(summary, 40.0);
    let stat = |ui: &mut Ui, icon: &str, text: String| {
        let glyph = icons::icon(ui, icon, 13.0, Rgba::web("#8F8B93"));
        let l = widgets::label(ui, &text, &["mod-stat"]);
        ui.set_graphic(l, Some(glyph));
        ui.set_graphic_text_gap(l, 6.0);
        ui.set_min_width(l, USE_PREF_SIZE);
        l
    };
    let downloads = stat(ui, "download", format!("{} downloads", format_count(detail.downloads)));
    let followers = stat(ui, "heart", format!("{} followers", format_count(detail.followers)));
    let stats = ui.hbox(14.0, &[downloads, followers]);
    ui.set_alignment(stats, Pos::CenterLeft);
    for category in detail.categories.clone().unwrap_or_default().iter().take(4) {
        let chip = widgets::label(ui, category, &["mod-tag"]);
        ui.set_min_width(chip, USE_PREF_SIZE);
        ui.add(stats, chip);
    }
    let info = ui.vbox(6.0, &[title, summary, stats]);
    ui.set_min_width(info, 0.0);
    ui.set_hgrow(info, Priority::Always);
    // the one action of the page: get the newest version for this profile
    let newest = versions.iter().find(|v| v.version_type.as_deref().is_none_or(|t| t == "release")).or_else(|| versions.first()).cloned();
    let current = newest.as_ref().is_some_and(|v| installed_ids.contains(&v.id));
    let have = versions.iter().any(|v| installed_ids.contains(&v.id));
    let label = if current { "Installed" } else if have { "Update" } else { "Install" };
    let get = widgets::button(ui, if newest.is_none() { "No version" } else { label }, &["primary-button"]);
    ui.set_min_width(get, 120.0);
    ui.set_disable(get, current || newest.is_none());
    if let Some(version) = newest {
        let on_install = on_install.clone();
        ui.on_action(get, move |ui, _| {
            ui.set_disable(get, true);
            ui.set_text(get, "Installing");
            on_install(ui, version.clone());
        });
    }
    let web = widgets::button(ui, "Modrinth", &["glass-button", "button-sm"]);
    let url = format!("https://modrinth.com/project/{}", detail.slug);
    ui.on_action(web, move |_, _| kit::open_url(Some(&url)));
    let actions = ui.vbox(8.0, &[get, web]);
    ui.set_alignment(actions, Pos::TopRight);
    ui.set_max_width(web, MAX);
    ui.set_max_width(get, MAX);
    ui.set_min_width(actions, USE_PREF_SIZE);
    ui.set_max_width(actions, USE_PREF_SIZE);
    let header = ui.hbox(16.0, &[icon, info, actions]);
    ui.set_alignment(header, Pos::TopLeft);

    // ---- tabs ----
    let gallery = Rc::new(detail.gallery.clone().unwrap_or_default());
    let body = ui.stack(&[]);
    let about = description(ui, detail.body.as_deref());
    let shots = ui.vbox(0.0, &[]);
    if !gallery.is_empty() {
        let flow = card_flow(ui, shots, 280.0);
        ui.add(shots, flow);
        for (i, image) in gallery.iter().enumerate() {
            let images = gallery.clone();
            let thumb = gallery_thumb(ui, image, move |ui| open_lightbox(ui, page, images.clone(), i));
            ui.add(flow, thumb);
        }
    }
    let list = ui.vbox(6.0, &[]);
    if versions.is_empty() {
        let none = widgets::label(ui, "No compatible versions published.", &["t-muted"]);
        ui.add(list, none);
    }
    for v in versions.iter().take(60) {
        let row = version_row(ui, v, installed_ids.contains(&v.id), on_install.clone());
        ui.add(list, row);
    }
    let mut sections = vec![("Description".to_string(), about)];
    if !gallery.is_empty() {
        sections.push((format!("Gallery  {}", gallery.len()), shots));
    }
    sections.push((format!("Versions  {}", versions.len()), list));
    let tabs: Vec<NodeId> = sections
        .iter()
        .map(|(name, _)| {
            let tab = ui.button(name);
            ui.set_classes(tab, &["button", "segment", "no-motion"]);
            ui.set_min_width(tab, USE_PREF_SIZE);
            tab
        })
        .collect();
    let segments = ui.hbox(2.0, &tabs);
    ui.add_class(segments, "view-switch");
    ui.set_max_width(segments, USE_PREF_SIZE);
    for (i, (_, node)) in sections.iter().enumerate() {
        ui.add(body, *node);
        ui.set_child_alignment(*node, Pos::TopLeft);
        ui.set_max_height(*node, USE_PREF_SIZE);
        ui.set_shown(*node, i == 0);
    }
    ui.add_class(tabs[0], "segment-on");
    let scroll = ui.scroll_pane(Some(body));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.add_class(scroll, "scroll-pane");
    ui.set_vgrow(scroll, Priority::Always);
    let tabs = Rc::new(tabs);
    let nodes: Rc<Vec<NodeId>> = Rc::new(sections.iter().map(|(_, n)| *n).collect());
    for (i, tab) in tabs.iter().enumerate() {
        let (tabs, nodes) = (tabs.clone(), nodes.clone());
        ui.on_action(*tab, move |ui, _| {
            let old = tabs.iter().position(|t| ui.has_class(*t, "segment-on")).unwrap_or(0);
            for (j, (tab, node)) in tabs.iter().zip(nodes.iter()).enumerate() {
                ui.toggle_class(*tab, "segment-on", i == j);
                ui.set_shown(*node, i == j);
            }
            ui.set_vvalue(scroll, 0.0);
            if old != i {
                crate::shell::motion::swap(ui, &[nodes[i]], if i > old { 1 } else { -1 });
            }
        });
    }
    let root = ui.vbox(14.0, &[back_button, header, segments, scroll]);
    ui.set_vgrow(root, Priority::Always);
    ui.add(page, root);
    page
}

/// A click anywhere on a card or row (not on one of its buttons or switches) runs `open`.
pub fn opens_page(ui: &mut Ui, node: NodeId, open: Rc<dyn Fn(&mut Ui)>) {
    ui.set_cursor(node, Cursor::Hand);
    ui.on_mouse_clicked(node, move |ui, e| {
        let mut at = Some(e.target);
        while let Some(n) = at.filter(|n| *n != node) {
            if matches!(ui.type_name(n), "Button" | "CheckBox" | "ToggleButton" | "ComboBox" | "MenuButton") {
                return;
            }
            at = ui.parent(n);
        }
        open(ui);
    });
}

/// The page of any project (a modpack, say), with `on_install` for its versions.
pub fn show_with(ui: &mut Ui, container: NodeId, project_id: String, project_type: &'static str, mc: String, back: Rc<dyn Fn(&mut Ui)>, on_install: Rc<dyn Fn(&mut Ui, ProjectVersion)>) {
    let loading = crate::screens::skeleton_more::detail(ui);
    ui.rebuild(container, &[loading]);
    let tour = crate::app::app().tour && !crate::gate_flow::network();
    widgets::background(
        ui,
        move || {
            if tour {
                return None;
            }
            let detail = modrinth::project(&project_id)?;
            let versions = modrinth::versions(&project_id, Some(&mc), project_type, "fabric").unwrap_or_default();
            Some((detail, versions))
        },
        move |ui, found: Option<(Project, Vec<ProjectVersion>)>| {
            if !ui.exists(container) {
                return;
            }
            let view = match found {
                Some((detail, versions)) => build(ui, back.clone(), &detail, &versions, &[], on_install.clone()),
                None => unreachable_page(ui, back.clone()),
            };
            ui.rebuild(container, &[view]);
        },
    );
}

/// Nothing to show, but still a way back.
fn unreachable_page(ui: &mut Ui, back: Rc<dyn Fn(&mut Ui)>) -> NodeId {
    let back_button = kit::back_button(ui, "", Some(back));
    let none = widgets::label(ui, "Couldn't load this page. Check your connection and try again.", &["empty-state"]);
    ui.vbox(12.0, &[back_button, none])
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
                    let none = unreachable_page(ui, back.clone());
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

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reads_a_description() {
        let b = blocks("# Title\n\nSome **bold** [link](https://x.y) text\n- one\n![a](https://cdn.modrinth.com/a.png)\n![b](https://evil.example/b.png)\n```\ncode\n```");
        assert_eq!(b[0], Block::Heading(1, "Title".into()));
        assert_eq!(b[1], Block::Text("Some bold link text".into()));
        assert_eq!(b[2], Block::Bullet("one".into()));
        assert_eq!(b[3], Block::Picture("https://cdn.modrinth.com/a.png".into()));
        assert_eq!(b[4], Block::Code("code".into()));
        assert_eq!(b.len(), 5);
    }
}
