//! `LauncherApp.showServers` / `serversAside` / `buildServerRow` / `pingInto` / `motdTexts`, `ui/ServerEditDialog` and
//! the hosted-world join (`discoverJoiner`, `joinHostedWorld`, `joinFriendServer`).

use crate::app::App;
use super::parts;
use crate::{data, widgets};
use std::cell::RefCell;
use std::rc::Rc;
use velo_core::instance::Instance;
use velo_core::paths::Layout;
use velo_core::server::SavedServer;
use velo_core::store;
use velo_net::net::motd::{self, Segment};
use velo_ui::prelude::*;
use velo_ui::value::{Paint, Shadow};

fn layout() -> Layout {
    Layout::new(crate::app::app().env.root.clone())
}

fn name_of(s: &SavedServer) -> String {
    s.name.clone().unwrap_or_default()
}

// ---- favourites: the same file and key the in-game list uses (`config/velo-servers.json`, "favourites") ----

fn fav_file() -> std::path::PathBuf {
    crate::app::app().env.root.join("velo-servers.json")
}

fn favourites() -> Vec<String> {
    let text = std::fs::read_to_string(fav_file()).unwrap_or_default();
    let json: serde_json::Value = serde_json::from_str(&text).unwrap_or_default();
    json.get("favourites")
        .and_then(|v| v.as_array())
        .map(|a| a.iter().filter_map(|v| v.as_str().map(str::to_lowercase)).collect())
        .unwrap_or_default()
}

fn toggle_favourite(address: &str) {
    let text = std::fs::read_to_string(fav_file()).unwrap_or_default();
    let mut json: serde_json::Value = serde_json::from_str(&text).unwrap_or_else(|_| serde_json::json!({}));
    if !json.is_object() {
        json = serde_json::json!({});
    }
    let key = address.to_lowercase();
    let mut list = favourites();
    if let Some(i) = list.iter().position(|a| *a == key) {
        list.remove(i);
    } else {
        list.push(key);
    }
    json["favourites"] = serde_json::json!(list);
    if let Err(e) = std::fs::write(fav_file(), json.to_string()) {
        velo_system::log::info(format!("Couldn't save favourites: {e}"));
    }
}

fn add_server_dialog(ui: &mut Ui) {
    edit_dialog(ui, "Add Server", "", "", 25565, None, |ui, r| {
        if let Err(e) = store::add_server(&layout(), &r.name, &r.host, r.port, r.instance_id.as_deref()) {
            velo_system::log::info(format!("Couldn't save the server: {e}"));
        }
        show(&crate::app::app(), ui);
    });
}

/// A section label with its count ("FAVOURITES  2"), like the in-game list.
fn section_head(ui: &mut Ui, title: &str, count: usize) -> NodeId {
    let t = widgets::label(ui, &title.to_uppercase(), &["v-sec-title"]);
    let n = widgets::label(ui, &count.to_string(), &["v-sec-count"]);
    let head = ui.hbox(8.0, &[t, n]);
    ui.set_alignment(head, Pos::CenterLeft);
    ui.set_padding(head, (12.0, 4.0, 0.0, 4.0));
    head
}

pub fn show(app: &Rc<App>, ui: &mut Ui) {
    show_filter(app, ui, "all");
}

fn show_filter(app: &Rc<App>, ui: &mut Ui, filter: &'static str) {
    app.set_current_page(show);
    app.set_active_page(ui, "servers");
    let servers = data::servers(&app.env);
    let favs = favourites();
    let (search_box, search) = parts::search(ui, "Search servers", |_, _| {});
    ui.set_pref_width(search_box, 260.0);
    let refresh_all = parts::icon_button(ui, "refresh", "Refresh all", |_, _| {});
    let direct = parts::button_small(ui, "Add server", parts::Kind::Plain, |ui| add_server_dialog(ui));
    let add = parts::button_icon(ui, "plus", "Add server", parts::Kind::Primary, |ui| add_server_dialog(ui));

    // filter chips: what the list shows
    let chips = parts::segmented(
        ui,
        &[("all", "All"), ("favourites", "Favourites"), ("partners", "Partners")],
        filter,
        |ui, id| {
            let f: &'static str = match id {
                "favourites" => "favourites",
                "partners" => "partners",
                _ => "all",
            };
            show_filter(&crate::app::app(), ui, f);
        },
    );

    let list = ui.vbox(10.0, &[]);
    let refreshers: Rc<RefCell<Vec<Rc<dyn Fn(&mut Ui)>>>> = Rc::default();
    let mut rows = Vec::new();
    let is_fav = |s: &SavedServer| favs.contains(&s.address().to_lowercase());
    let fav_servers: Vec<&SavedServer> = servers.iter().filter(|s| is_fav(s)).collect();
    let other_servers: Vec<&SavedServer> = servers.iter().filter(|s| !is_fav(s)).collect();

    // Discover: partner servers and friends' worlds (hidden under Favourites)
    if filter != "favourites" {
        let discover = crate::screens::discover::build(ui, joiner(), false);
        ui.add(list, discover);
    }
    if filter != "partners" {
        if servers.is_empty() {
            let empty_title = parts::heading(ui, "No servers yet");
            let hint = parts::mute(ui, "Add the servers you play on - you'll see who's online and can launch straight into them.");
            let add_here = parts::button_icon(ui, "plus", "Add server", parts::Kind::Primary, |ui| add_server_dialog(ui));
            let direct_here = parts::button(ui, "Add server", parts::Kind::Plain, |ui| add_server_dialog(ui));
            let buttons = ui.hbox(8.0, &[add_here, direct_here]);
            ui.set_alignment(buttons, Pos::Center);
            let empty = ui.vbox(12.0, &[empty_title, hint, buttons]);
            ui.add_class(empty, "dashed-tile");
            ui.set_alignment(empty, Pos::Center);
            ui.set_padding(empty, 40.0);
            let head = section_head(ui, "All servers", 0);
            ui.add(list, head);
            ui.add(list, empty);
        } else {
            for (title, group, pinned) in [("Favourites", &fav_servers, true), ("All servers", &other_servers, false)] {
                if group.is_empty() && (pinned && filter != "favourites" || !pinned && filter == "favourites") {
                    continue;
                }
                if !pinned && filter == "favourites" {
                    continue;
                }
                let head = section_head(ui, title, group.len());
                ui.add(list, head);
                if group.is_empty() {
                    let hint = parts::mute(ui, "Star a server to pin it here.");
                    ui.add(list, hint);
                }
                for server in group {
                    let row = server_row(app, ui, server, &refreshers, pinned);
                    rows.push((row, format!("{} {}", name_of(server), server.address()).to_lowercase()));
                    ui.add(list, row);
                }
            }
        }
    }
    ui.listen(search, Prop::Text, move |ui, s| {
        let q = ui.get_text(s).trim().to_lowercase();
        for (row, key) in &rows {
            ui.set_shown(*row, q.is_empty() || key.contains(&q));
        }
    });
    {
        let refreshers = refreshers.clone();
        ui.on_action(refresh_all, move |ui, _| {
            let all = refreshers.borrow().clone();
            for f in all {
                f(ui);
            }
        });
    }
    let scroll = ui.scroll_pane(Some(list));
    ui.set_fit_to_width(scroll, true);
    ui.set_hbar_policy(scroll, ScrollPolicy::Never);
    ui.set_vgrow(scroll, Priority::Always);
    let page = ui.vbox(14.0, &[chips, scroll]);
    ui.add_class(page, "page");
    app.set_content(ui, page);
    parts::page_tools(ui, &[search_box, refresh_all, direct, add]);
    app.shell().top_bar.set_own_search(ui, true);
}

fn server_row(app: &Rc<App>, ui: &mut Ui, server: &SavedServer, refreshers: &Rc<RefCell<Vec<Rc<dyn Fn(&mut Ui)>>>>, pinned: bool) -> NodeId {
    // crisp pixel favicon | name, version, "via <profile>" and the MOTD | PLAYERS and PING | edit, more, Join
    let icon = ui.image_view(widgets::fallback_server_icon());
    ui.set_fit_width(icon, 56.0);
    ui.set_fit_height(icon, 56.0);
    ui.set_smooth(icon, false);
    let icon_holder = ui.stack(&[icon]);
    ui.add_class(icon_holder, "server-icon");
    ui.set_min_size(icon_holder, 56.0, 56.0);
    ui.set_max_size(icon_holder, 56.0, 56.0);
    widgets::round_clip(ui, icon_holder, 56.0, 56.0, 12.0);

    let name = widgets::label(ui, &name_of(server), &["server-name"]);
    ui.set_min_width(name, USE_PREF_SIZE);
    let version = widgets::label(ui, "", &["server-version"]);
    ui.set_min_width(version, 0.0);
    let instances = data::instances(&app.env);
    let chosen: Rc<RefCell<Option<Instance>>> =
        Rc::new(RefCell::new(instances.iter().find(|i| i.id.is_some() && i.id == server.instance_id).cloned()));
    let refresh_connect: Rc<RefCell<Option<Rc<dyn Fn(&mut Ui)>>>> = Rc::default();
    let via_cell: Rc<std::cell::Cell<Option<NodeId>>> = Rc::default();
    let show_via: Rc<dyn Fn(&mut Ui)> = {
        let (chosen, via_cell) = (chosen.clone(), via_cell.clone());
        Rc::new(move |ui| {
            let Some(via) = via_cell.get() else { return };
            let text = match chosen.borrow().as_ref() {
                None => "Choose a profile".to_string(),
                Some(i) => format!("via {}", data::name_of(i)),
            };
            // a MenuButton's words are its label
            if let Some(words) = ui.menu_label(via) {
                ui.set_text(words, &text);
            }
        })
    };
    let items: Vec<MenuItem> = instances
        .iter()
        .map(|instance| {
            let (instance, chosen, show_via, refresh_connect, server) =
                (instance.clone(), chosen.clone(), show_via.clone(), refresh_connect.clone(), server.clone());
            MenuItem::new(&format!("{}  \u{b7}  {}", data::name_of(&instance), data::version_of(&instance))).action(move |ui| {
                *chosen.borrow_mut() = Some(instance.clone());
                let updated = SavedServer { instance_id: instance.id.clone(), ..server.clone() };
                if let Err(e) = store::update_server(&layout(), &updated) {
                    velo_system::log::info(format!("Couldn't save the server: {e}"));
                }
                show_via(ui);
                let f = refresh_connect.borrow().clone();
                if let Some(f) = f {
                    f(ui);
                }
            })
        })
        .collect();
    let via = ui.menu_button("", items);
    ui.add_class(via, "server-via");
    via_cell.set(Some(via));
    show_via(ui);
    let title_row = ui.hbox(10.0, &[name, version, via]);
    ui.set_alignment(title_row, Pos::CenterLeft);
    let pinging = pinging_text(ui);
    let motd_flow = ui.text_flow(&[pinging]);
    ui.add_class(motd_flow, "server-motd");
    ui.set_max_width(motd_flow, MAX);
    ui.set_max_height(motd_flow, 40.0);
    ui.set_line_spacing(motd_flow, 1.0);
    let info = ui.vbox(7.0, &[title_row, motd_flow]);
    ui.set_hgrow(info, Priority::Always);
    ui.set_min_width(info, 160.0);

    let players = ui.label("\u{2026}");
    let ping = ui.label("\u{2026}");
    let bars = ui.hbox(2.0, &[]);
    ui.set_alignment(bars, Pos::BottomLeft);
    for h in [3.0, 5.0, 8.0, 11.0] {
        let bar = widgets::region(ui, &["ping-bar"]);
        ui.set_min_size(bar, 2.0, h);
        ui.set_max_size(bar, 2.0, h);
        ui.add(bars, bar);
    }
    let user = icons::icon_width(ui, "user", 11.0, Rgba::web("#8A8486"), 2.2);
    let players_box = server_stat(ui, "Players", user, players, 104.0);
    let ping_box = server_stat(ui, "Ping", bars, ping, 84.0);
    let stats = ui.hbox(6.0, &[players_box, ping_box]);

    let progress = ui.progress_bar(0.0);
    ui.set_max_width(progress, MAX);
    ui.set_shown(progress, false);
    let status = widgets::label(ui, "", &["version-tag"]);
    ui.set_text_fill(status, widgets::argb(app.theme().text));
    ui.set_shown(status, false);
    ui.set_wrap_text(status, true);

    let connect = parts::button(ui, "Join", parts::Kind::Primary, |_| {});
    let refresh: Rc<dyn Fn(&mut Ui)> = {
        let (chosen, server) = (chosen.clone(), server.clone());
        Rc::new(move |ui| {
            let signed_in = crate::app::app().session().is_some();
            let (disabled, text, tip) = match chosen.borrow().as_ref() {
                None => (true, "Join", "Choose which profile to launch with first.".to_string()),
                Some(_) if !signed_in => (false, "Sign in", "Sign in with your Microsoft account first.".to_string()),
                Some(i) => (false, "Join", format!("Launch {} straight into {}", data::name_of(i), name_of(&server))),
            };
            ui.set_disable(connect, disabled);
            ui.set_text(connect, text);
            ui.install_tooltip(connect, Tooltip::new(&tip));
        })
    };
    *refresh_connect.borrow_mut() = Some(refresh.clone());
    refresh(ui);
    {
        let (chosen, server) = (chosen.clone(), server.clone());
        ui.on_action(connect, move |ui, _| {
            let app = crate::app::app();
            let Some(instance) = chosen.borrow().clone() else {
                ui.set_showing(via, true);
                return;
            };
            if app.session().is_none() {
                app.ask_sign_in(ui, "Sign in to join servers.");
                return;
            }
            crate::launch::launch(&app, ui, instance, Some(server.address()), crate::launch::Widgets { trigger: connect, progress, status });
        });
    }

    let ping_again: Rc<dyn Fn(&mut Ui)> = {
        let server = server.clone();
        let row = PingRow { motd: motd_flow, players, ping, bars, version, icon };
        Rc::new(move |ui| {
            if !ui.exists(row.motd) {
                return;
            }
            let t = pinging_text(ui);
            ui.rebuild(row.motd, &[t]);
            ping_into(ui, &server, row);
        })
    };
    refreshers.borrow_mut().push(ping_again.clone());

    let edit_button = parts::icon_button(ui, "edit", "Edit server", |_, _| {});
    {
        let server = server.clone();
        ui.on_action(edit_button, move |ui, _| {
            let now = server.clone();
            let server = server.clone();
            edit_dialog(ui, "Edit Server", &name_of(&now), &now.host, now.port, now.instance_id.as_deref(), move |ui, r| {
                let updated = SavedServer { name: Some(r.name), host: r.host, port: r.port, instance_id: r.instance_id, ..server.clone() };
                if let Err(e) = store::update_server(&layout(), &updated) {
                    velo_system::log::info(format!("Couldn't save the server: {e}"));
                }
                show(&crate::app::app(), ui);
            });
        });
    }
    let more = parts::icon_button(ui, "more", "More", |_, _| {});
    let menu = {
        let (address, again, server) = (server.address(), ping_again.clone(), server.clone());
        vec![
            MenuItem::new("Copy address").action(move |ui| ui.set_clipboard_text(&address)),
            MenuItem::new("Refresh status").action(move |ui| again(ui)),
            MenuItem::separator(),
            MenuItem::new("Remove").action(move |ui| {
                let mut dialog = crate::screens::dialogs::alert(ui, AlertType::Confirmation);
                dialog.title = "Remove server?".into();
                dialog.header_text = Some(format!("Remove \"{}\"?", name_of(&server)));
                dialog.content_text = Some("It's only removed from this list - you can add it again any time.".into());
                let server = server.clone();
                ui.show_alert(crate::app::app().shell().win, dialog, move |ui, result| {
                    if result.is_some_and(|b| b == ButtonType::ok()) {
                        if let Err(e) = store::remove_server(&layout(), server.id.as_deref().unwrap_or("")) {
                            velo_system::log::info(format!("Couldn't remove the server: {e}"));
                        }
                        show(&crate::app::app(), ui);
                    }
                });
            }),
        ]
    };
    ui.on_action(more, move |ui, _| {
        let b = ui.bounds_in_scene(more);
        if let Some(win) = ui.window_of(more) {
            ui.show_context_menu(win, &menu, b.x, b.y + b.h + 4.0);
        }
    });
    let star = parts::icon_button(ui, "star", if pinned { "Unpin" } else { "Pin to Favourites" }, |_, _| {});
    if pinned {
        ui.add_class(star, "v-fav-on");
    }
    {
        let address = server.address();
        ui.on_action(star, move |ui, _| {
            toggle_favourite(&address);
            show(&crate::app::app(), ui);
        });
    }
    let actions = ui.hbox(4.0, &[star, edit_button, more, connect]);
    ui.set_alignment(actions, Pos::CenterRight);
    ui.set_margin(connect, (0.0, 0.0, 0.0, 6.0));
    let row = ui.hbox(16.0, &[icon_holder, info, stats, actions]);
    ui.set_alignment(row, Pos::CenterLeft);
    let card = ui.vbox(8.0, &[row, progress, status]);
    ui.add_class(card, "server-card");
    ui.on_mouse_clicked(card, move |ui, e| {
        if e.click_count == 2 {
            ui.fire(connect);
        }
    });
    ping_again(ui);
    card
}

/// One labelled box of a server row: small icon and caption over the value.
fn server_stat(ui: &mut Ui, caption: &str, icon: NodeId, value: NodeId, width: f64) -> NodeId {
    let label = widgets::label(ui, caption, &["server-stat-label"]);
    ui.set_graphic(label, Some(icon));
    ui.set_graphic_text_gap(label, 6.0);
    ui.add_class(value, "server-stat-value");
    let boxed = ui.vbox(6.0, &[label, value]);
    ui.add_class(boxed, "server-stat");
    // at least this wide, wider when the value needs it ("2,104 / 15,000")
    ui.set_min_width(boxed, USE_PREF_SIZE);
    let size = move |ui: &mut Ui| {
        let w = (ui.pref_width(value, -1.0) + 22.0).max(width);
        ui.set_pref_width(boxed, w);
    };
    size(ui);
    ui.listen(value, Prop::Text, move |ui, _| size(ui));
    ui.set_max_height(boxed, USE_PREF_SIZE);
    boxed
}

#[derive(Clone, Copy)]
struct PingRow {
    motd: NodeId,
    players: NodeId,
    ping: NodeId,
    bars: NodeId,
    version: NodeId,
    icon: NodeId,
}

fn pinging_text(ui: &mut Ui) -> NodeId {
    let text = ui.text("Pinging...");
    let color = widgets::argb(crate::app::app().theme().text);
    ui.set_shape_fill(text, Some(Paint::Color(color)));
    text
}

fn paint_ping_bars(ui: &mut Ui, bars: NodeId, lit: usize, color: &str) {
    for (i, bar) in ui.children(bars).into_iter().enumerate() {
        for class in ["v-pbar-good", "v-pbar-ok", "v-pbar-bad"] {
            ui.remove_class(bar, class);
        }
        if i < lit {
            ui.add_class(bar, color);
        }
    }
}

fn ping_into(ui: &mut Ui, server: &SavedServer, row: PingRow) {
    ping_address(ui, server.host.clone(), u16::try_from(server.port).unwrap_or(25565), row, || true);
}

/// Why a ping found nothing, in the player's words.
fn ping_failure(e: &std::io::Error) -> &'static str {
    let text = e.to_string().to_ascii_lowercase();
    if text.contains("lookup") || text.contains("unresolved") || text.contains("resolve") || text.contains("name or service") {
        "Unknown host - check the address"
    } else if matches!(e.kind(), std::io::ErrorKind::TimedOut | std::io::ErrorKind::WouldBlock) {
        "No answer from the server (timed out)"
    } else {
        "Can't connect to server"
    }
}

/// Pings `host:port` into `row`; the answer is dropped when `current()` says it's stale by then.
fn ping_address(ui: &mut Ui, host: String, port: u16, row: PingRow, current: impl Fn() -> bool + 'static) {
    ui.set_text(row.players, "\u{2026}");
    ui.set_text(row.ping, "\u{2026}");
    for class in ["server-ping-good", "server-ping-ok", "server-ping-bad", "server-dim"] {
        ui.remove_class(row.ping, class);
    }
    ui.remove_class(row.players, "server-dim");
    paint_ping_bars(ui, row.bars, 0, "");
    ui.set_opacity(row.icon, 1.0);
    widgets::background(ui, move || velo_net::net::pinger::ping(&host, port).map_err(|e| ping_failure(&e)), move |ui, result| {
        if !ui.exists(row.motd) || !current() {
            return;
        }
        match result {
            Ok(p) => {
                let has = !motd::plain_text(&p.motd).trim().is_empty();
                let texts = if has { motd_texts(ui, &p.motd) } else { Vec::new() };
                ui.rebuild(row.motd, &texts);
                ui.set_shown(row.motd, has);
                // the " / max" graphic first: the box sizes itself on the text change (Java also on the graphic's)
                let max = widgets::label(ui, &format!(" / {}", crate::screens::discover::grouped(i64::from(p.max_players))), &["server-stat-max"]);
                ui.set_graphic(row.players, Some(max));
                ui.set_content_display(row.players, ContentDisplay::Right);
                ui.set_graphic_text_gap(row.players, 0.0);
                ui.set_text(row.players, &crate::screens::discover::grouped(i64::from(p.online_players)));
                let ms = p.latency_millis;
                ui.set_text(row.ping, &format!("{ms} ms"));
                let (quality, lit, color) = if ms < 60 {
                    ("server-ping-good", 4, "v-pbar-good")
                } else if ms < 120 {
                    ("server-ping-ok", 3, "v-pbar-ok")
                } else {
                    ("server-ping-bad", 2, "v-pbar-bad")
                };
                ui.add_class(row.ping, quality);
                paint_ping_bars(ui, row.bars, lit, color);
                ui.set_text(row.version, &p.version_name);
                // favicons are 64 px pixel art: decoded at full size, scaled without smoothing
                let image = p.favicon_png_base64.and_then(|b| widgets::decode_base64(&b)).and_then(|b| Image::from_bytes(&b));
                ui.set_image(row.icon, image.or_else(widgets::fallback_server_icon));
            }
            Err(why) => {
                let offline = ui.text(why);
                ui.set_shape_fill(offline, Some(Paint::Color(Rgba::web("#AA0000"))));
                ui.set_style(offline, "-fx-font-family: 'Monocraft'; -fx-font-size: 13px;");
                ui.rebuild(row.motd, &[offline]);
                ui.set_text(row.players, "Offline");
                ui.set_graphic(row.players, None);
                ui.add_class(row.players, "server-dim");
                ui.set_text(row.ping, "\u{2013}");
                ui.add_class(row.ping, "server-dim");
                ui.set_opacity(row.icon, 0.45);
            }
        }
    });
}

/// Each MOTD segment as its own styled `Text` run, with Minecraft's quarter-brightness shadow.
fn motd_texts(ui: &mut Ui, segments: &[Segment]) -> Vec<NodeId> {
    segments
        .iter()
        .map(|segment| {
            let text = ui.text(&segment.text);
            let argb = segment.argb_color;
            let (r, g, b) = ((argb >> 16) as u8, (argb >> 8) as u8, argb as u8);
            ui.set_shape_fill(text, Some(Paint::Color(Rgba::rgb(r, g, b))));
            // inline style, not set_font: the root's family is inherited through CSS and beats fonts set in code
            ui.set_style(
                text,
                &format!(
                    "-fx-font-family: 'Monocraft'; -fx-font-size: 13px; -fx-font-weight: {}; -fx-font-style: {};",
                    if segment.bold { "bold" } else { "normal" },
                    if segment.italic { "italic" } else { "normal" }
                ),
            );
            ui.set_effect(text, Some(Effect::Shadow(Shadow { inner: false, color: Rgba::rgb(r >> 2, g >> 2, b >> 2), radius: 0.0, spread: 0.0, dx: 1.5, dy: 1.5 })));
            ui.set_underline(text, segment.underlined);
            ui.set_strikethrough(text, segment.strikethrough);
            text
        })
        .collect()
}

// ---- the add / edit dialog ----

/// `ServerEditDialog.Result`.
pub struct ServerResult {
    pub name: String,
    pub host: String,
    pub port: i32,
    pub instance_id: Option<String>,
}

fn labeled(ui: &mut Ui, label: &str, control: NodeId) -> NodeId {
    let l = widgets::label(ui, label, &["field-label"]);
    ui.vbox(6.0, &[l, control])
}

/// `ServerEditDialog.show`; `done` runs only when the dialog was confirmed with an address.
pub fn edit_dialog(ui: &mut Ui, title: &str, name: &str, host: &str, port: i32, instance_id: Option<&str>, done: impl FnOnce(&mut Ui, ServerResult) + 'static) {
    let app = crate::app::app();
    let instances = data::instances(&app.env);
    let name_field = ui.text_field(name);
    ui.set_prompt_text(name_field, "Display name, e.g. My Server");
    let host_field = ui.text_field(host);
    ui.set_prompt_text(host_field, "play.example.net");
    let port_field = ui.text_field(&if port > 0 { port.to_string() } else { "25565".into() });
    ui.set_prompt_text(port_field, "25565");
    let mut labels = vec!["None - just save the address".to_string()];
    labels.extend(instances.iter().map(|i| format!("{}  (Minecraft {})", data::name_of(i), data::version_of(i))));
    let refs: Vec<&str> = labels.iter().map(String::as_str).collect();
    let instance_box = ui.combo_box(&refs);
    let selected = instances.iter().position(|i| instance_id.is_some() && i.id.as_deref() == instance_id).map_or(0, |i| i + 1);
    ui.select_index(instance_box, Some(selected));
    ui.set_hgrow(host_field, Priority::Always);
    ui.set_pref_width(port_field, 96.0);
    let address_col = labeled(ui, "Address", host_field);
    let port_col = labeled(ui, "Port", port_field);
    let address = ui.hbox(10.0, &[address_col, port_col]);
    ui.set_hgrow(address_col, Priority::Always);
    ui.set_max_width(instance_box, MAX);
    let name_col = labeled(ui, "Name", name_field);
    let with_col = labeled(ui, "Launch with", instance_box);
    let preview = live_preview(ui, host_field, port_field);
    let content = ui.vbox(18.0, &[name_col, address, preview, with_col]);
    ui.set_padding(content, (4.0, 0.0, 4.0, 0.0));
    ui.set_pref_width(content, 440.0);
    let confirm = ButtonType::new(if host.trim().is_empty() { "Add server" } else { "Save" }, 'O');
    let dialog = Dialog {
        title: title.into(),
        header_text: Some(title.into()),
        content: Some(content),
        buttons: vec![ButtonType::cancel(), confirm.clone()],
        ..Default::default()
    };
    let handle = ui.build_dialog(dialog);
    let done = RefCell::new(Some(done));
    handle.set_on_result(move |ui, result| {
        if result.as_ref() != Some(&confirm) {
            return;
        }
        let typed_host = ui.get_text(host_field);
        let typed_name = ui.get_text(name_field);
        let name = if typed_name.trim().is_empty() { typed_host.clone() } else { typed_name.trim().to_string() };
        let host = typed_host.trim().to_string();
        let port = ui.get_text(port_field).trim().parse().unwrap_or(25565);
        if host.is_empty() {
            return;
        }
        let instance_id = ui.selected_index(instance_box).filter(|i| *i > 0).and_then(|i| instances.get(i - 1)).and_then(|i| i.id.clone());
        if let Some(done) = done.borrow_mut().take() {
            done(ui, ServerResult { name, host, port, instance_id });
        }
    });
    ui.show_dialog(app.shell().win, &handle);
}

/// The server as the list will show it, filled in live while the address is typed: icon, name, version, MOTD in its
/// own colours, players and ping. Pinged (the normal status handshake) only once the address stopped changing for
/// 400 ms; an answer for an address that has since changed is dropped.
fn live_preview(ui: &mut Ui, host_field: NodeId, port_field: NodeId) -> NodeId {
    let icon = ui.image_view(widgets::fallback_server_icon());
    ui.set_fit_width(icon, 48.0);
    ui.set_fit_height(icon, 48.0);
    ui.set_smooth(icon, false);
    let icon_holder = ui.stack(&[icon]);
    ui.add_class(icon_holder, "server-icon");
    ui.set_min_size(icon_holder, 48.0, 48.0);
    ui.set_max_size(icon_holder, 48.0, 48.0);
    widgets::round_clip(ui, icon_holder, 48.0, 48.0, 10.0);

    let name = widgets::label(ui, "", &["server-name"]);
    ui.set_min_width(name, 0.0);
    let version = widgets::label(ui, "", &["server-version"]);
    ui.set_min_width(version, 0.0);
    let title_row = ui.hbox(10.0, &[name, version]);
    ui.set_alignment(title_row, Pos::CenterLeft);
    let motd_flow = ui.text_flow(&[]);
    ui.add_class(motd_flow, "server-motd");
    ui.set_max_width(motd_flow, MAX);
    ui.set_max_height(motd_flow, 40.0);
    ui.set_line_spacing(motd_flow, 1.0);
    let info = ui.vbox(6.0, &[title_row, motd_flow]);
    ui.set_hgrow(info, Priority::Always);
    ui.set_min_width(info, 0.0);

    let players = ui.label("");
    let ping = ui.label("");
    let bars = ui.hbox(2.0, &[]);
    ui.set_alignment(bars, Pos::BottomLeft);
    for h in [3.0, 5.0, 8.0, 11.0] {
        let bar = widgets::region(ui, &["ping-bar"]);
        ui.set_min_size(bar, 2.0, h);
        ui.set_max_size(bar, 2.0, h);
        ui.add(bars, bar);
    }
    let user = icons::icon_width(ui, "user", 11.0, Rgba::web("#8A8486"), 2.2);
    let players_box = server_stat(ui, "Players", user, players, 92.0);
    let ping_box = server_stat(ui, "Ping", bars, ping, 76.0);
    let stats = ui.hbox(6.0, &[players_box, ping_box]);

    let row = ui.hbox(14.0, &[icon_holder, info, stats]);
    ui.set_alignment(row, Pos::CenterLeft);
    let card = ui.vbox(0.0, &[row]);
    ui.add_class(card, "server-card");
    let preview_row = PingRow { motd: motd_flow, players, ping, bars, version, icon };

    // host[:port] as typed (the port box wins when the host has none)
    let address = move |ui: &mut Ui| -> Option<(String, u16)> {
        let typed = ui.get_text(host_field).trim().to_string();
        let port = ui.get_text(port_field).trim().parse::<u16>().unwrap_or(25565);
        if typed.is_empty() || typed.contains(char::is_whitespace) {
            return None;
        }
        match typed.rsplit_once(':') {
            Some((h, p)) if !h.contains(':') && !h.is_empty() => p.parse::<u16>().ok().map(|p| (h.to_string(), p)),
            _ => Some((typed, port)),
        }
    };
    // what the card shows before an answer: a hint, or "Pinging..."
    let idle = move |ui: &mut Ui, hint: Option<&str>, shown: &str| {
        ui.set_text(name, shown);
        ui.set_text(version, "");
        let line = match hint {
            Some(h) => {
                let t = ui.text(h);
                ui.set_shape_fill(t, Some(Paint::Color(widgets::argb(crate::app::app().theme().text))));
                ui.set_opacity(t, 0.6);
                t
            }
            None => pinging_text(ui),
        };
        ui.rebuild(motd_flow, &[line]);
        ui.set_shown(motd_flow, true);
        ui.set_text(players, "\u{2013}");
        ui.set_graphic(players, None);
        ui.set_text(ping, "\u{2013}");
        paint_ping_bars(ui, bars, 0, "");
        ui.set_image(icon, widgets::fallback_server_icon());
        ui.set_opacity(icon, 0.45);
    };
    let generation: Rc<std::cell::Cell<u64>> = Rc::default();
    let pause = ui.pause_transition(400.0);
    {
        let generation = generation.clone();
        ui.set_on_finished(pause, move |ui| {
            if !ui.exists(motd_flow) {
                return;
            }
            let Some((host, port)) = address(ui) else {
                return;
            };
            let mine = generation.get();
            let generation = generation.clone();
            ping_address(ui, host, port, preview_row, move || generation.get() == mine);
        });
    }
    let typed = {
        let generation = generation.clone();
        move |ui: &mut Ui| {
            // a new address: any answer still on its way is stale now
            generation.set(generation.get() + 1);
            ui.stop_animation(pause);
            match address(ui) {
                None if ui.get_text(host_field).trim().is_empty() => idle(ui, Some("Type an address to see the server here"), "New server"),
                None => {
                    let shown = ui.get_text(host_field).trim().to_string();
                    idle(ui, Some("That isn't a valid address"), &shown);
                }
                Some((host, port)) => {
                    let shown = if port == 25565 { host } else { format!("{host}:{port}") };
                    idle(ui, None, &shown);
                    ui.play_from_start(pause);
                }
            }
        }
    };
    let typed = Rc::new(typed);
    for field in [host_field, port_field] {
        let typed = typed.clone();
        ui.listen(field, Prop::Text, move |ui, _| typed(ui));
    }
    typed(ui);
    card
}

// ---- joining from Discover and friends ----

/// `joinFriendServer`: the first launch target joins `address`; `trigger` shows the busy state.
pub fn join_friend_server(ui: &mut Ui, address: &str, trigger: Option<NodeId>) {
    let app = crate::app::app();
    let targets = data::ordered_launch_targets(&app.env);
    let Some(first) = targets.first() else {
        app.show_placeholder_alert(ui, "No profile yet", "Create a profile on the Home screen first - Join launches it straight into your friend's server.");
        return;
    };
    let trigger = trigger.unwrap_or_else(|| ui.button(""));
    let progress = ui.progress_bar(0.0);
    let status = ui.label("");
    crate::launch::launch(&app, ui, first.instance.clone(), Some(address.to_string()), crate::launch::Widgets { trigger, progress, status });
}

fn join_hosted_world(ui: &mut Ui, world_id: &str, version: &str, trigger: NodeId) {
    let app = crate::app::app();
    let targets = data::ordered_launch_targets(&app.env);
    if targets.is_empty() {
        app.show_placeholder_alert(ui, "No profile yet", "Create a profile on the Home screen first.");
        return;
    }
    let Some(instance) = targets.iter().map(|t| &t.instance).find(|i| data::version_of(i) == version).cloned() else {
        app.show_placeholder_alert(ui, &format!("Needs Minecraft {version}"), &format!("That world runs Minecraft {version} - make a {version} profile to join it."));
        return;
    };
    let note = serde_json::json!({"world": world_id, "at": velo_net::auth::session::now_millis()});
    let config = app.env.config();
    if let Err(e) = std::fs::create_dir_all(&config).and_then(|()| std::fs::write(config.join("pending-world-join.json"), note.to_string())) {
        app.show_placeholder_alert(ui, "Couldn't join", &e.to_string());
        return;
    }
    let progress = ui.progress_bar(0.0);
    let status = ui.label("");
    crate::launch::launch(&app, ui, instance, None, crate::launch::Widgets { trigger, progress, status });
}

/// `discoverJoiner`.
pub fn joiner() -> Rc<crate::screens::discover::Joiner> {
    Rc::new(crate::screens::discover::Joiner {
        server: Rc::new(|ui, address, trigger| join_friend_server(ui, address, Some(trigger))),
        world: Rc::new(join_hosted_world),
    })
}
