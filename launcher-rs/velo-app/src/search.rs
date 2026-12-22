//! What the top bar's search finds (`globalSearchEntries`, `homeSearchEntries`): profiles, servers, every page and
//! common action, and everything the Store sells.

use crate::app::app;
use crate::shell::home_search::Entry;
use crate::{data, widgets};
use std::collections::HashSet;
use std::rc::Rc;
use velo_core::data::{auras, kill_fx, shields, store_items, wings};
use velo_ui::prelude::*;

fn search_icon(ui: &mut Ui, icon: &str) -> NodeId {
    let glyph = icons::icon(ui, icon, 17.0, Rgba::web("#C9C9D1"));
    let boxed = ui.stack(&[glyph]);
    ui.set_style(boxed, "-fx-background-color: rgba(255,255,255,0.06); -fx-background-radius: 8;");
    ui.set_pref_size(boxed, 32.0, 32.0);
    boxed
}

/// `buildSidebarIcon(instance, serverAddress, size)`.
pub fn sidebar_icon(ui: &mut Ui, instance: Option<&velo_core::instance::Instance>, server: Option<&str>, size: f64) -> NodeId {
    let Some(address) = server else {
        return match instance {
            Some(i) => widgets::instance_icon(ui, i, size),
            None => ui.region(),
        };
    };
    let holder = ui.stack(&[]);
    ui.set_pref_size(holder, size, size);
    ui.set_min_size(holder, size, size);
    ui.add_class(holder, "instance-icon-custom");
    let view = ui.image_view(None);
    ui.set_fit_width(view, size);
    ui.set_fit_height(view, size);
    ui.set_preserve_ratio(view, true);
    ui.add(holder, view);
    let servers = data::servers(&app().env);
    // `s.address().equals(serverAddress)`: case matters here
    let known = servers.iter().find(|s| s.address() == address);
    let (host, port) = known.map_or_else(|| (data::parse_host(address), data::parse_port(address)), |s| (s.host.clone(), s.port));
    widgets::load_favicon(ui, view, &host, port);
    holder
}

fn entry(title: &str, subtitle: String, keywords: String, choose: impl Fn(&mut Ui) + 'static, icon: impl Fn(&mut Ui) -> NodeId + 'static) -> Entry {
    Entry { title: title.into(), subtitle, keywords, choose: Rc::new(choose), icon: Rc::new(icon) }
}

fn home_entries() -> Vec<Entry> {
    let env = &app().env;
    let mut entries = Vec::new();
    let targets = data::ordered_launch_targets(env);
    let mut listed = HashSet::new();
    for (index, target) in targets.iter().enumerate() {
        let instance = target.instance.clone();
        let (name, mc) = (data::name_of(&instance).to_string(), data::version_of(&instance).to_string());
        if let Some(address) = target.server_address.clone() {
            // a saved server is listed once, by its name, below
            if data::saved_server(&data::servers(env), &address).is_some() {
                continue;
            }
            let (i, a) = (instance.clone(), address.clone());
            entries.push(entry(
                &address,
                format!("via {name}  ·  {mc}"),
                format!("{name} {mc} {address}"),
                move |ui| app().jump_to_home_target(ui, index),
                move |ui| sidebar_icon(ui, Some(&i), Some(&a), 32.0),
            ));
        } else if listed.insert(data::id_of(&instance).to_string()) {
            let i = instance.clone();
            entries.push(entry(
                &name,
                format!("Fabric {mc}"),
                format!("{mc} fabric"),
                move |ui| app().jump_to_home_target(ui, index),
                move |ui| widgets::instance_icon(ui, &i, 32.0),
            ));
        }
    }
    let instances = data::instances(env);
    for server in data::servers(env) {
        let profile = instances.iter().find(|i| i.id.is_some() && i.id == server.instance_id).cloned();
        let address = server.address();
        let about = profile.as_ref().map(|p| format!("{} {}", data::name_of(p), data::version_of(p)));
        // name on top, the address under it
        let subtitle = address.clone();
        let at = targets.iter().position(|t| t.server_address.as_deref().is_some_and(|a| a.eq_ignore_ascii_case(&address)));
        let a = address.clone();
        entries.push(entry(
            server.name.as_deref().unwrap_or(""),
            subtitle,
            format!("{} {}", server.host, about.unwrap_or_default()),
            move |ui| match at {
                Some(i) => app().jump_to_home_target(ui, i),
                None => app().navigate(ui, "servers"),
            },
            move |ui| sidebar_icon(ui, profile.as_ref(), Some(&a), 32.0),
        ));
    }
    entries
}

pub fn global_entries(_ui: &mut Ui) -> Vec<Entry> {
    let mut entries = home_entries();
    let pages: [(&str, &str, &str, &str, &str); 19] = [
        ("Home", "Page", "start", "home", "home"),
        ("Library", "Page · all profiles", "profiles instances", "library", "library"),
        ("Servers", "Page", "multiplayer", "servers", "server"),
        ("Store", "Page · wings, cloaks, auras", "shop buy cosmetics", "store", "store"),
        ("Velo+", "Store · subscription", "plus membership cloud clips name style", "plus", "crown"),
        ("Get coins", "Store · Velo Coins", "coins buy balance", "coins", "store"),
        ("Locker", "Page · your cosmetics", "cosmetics cloaks capes wings auras equip", "locker", "locker"),
        ("Skins", "Locker · change your skin", "skin change upload", "skins", "skin"),
        ("News", "Page", "updates changelog", "news", "news"),
        ("Clips", "Page · recordings & screenshots", "media video screenshots", "clips", "clips"),
        ("Friends", "Page · friends & party", "chat party social", "friends", "friends"),
        ("Invite friends", "Earn Velo Coins", "referral code invite", "referrals", "gift"),
        ("Settings", "Page", "options preferences memory ram", "settings", "settings"),
        ("Customize", "Page · Velo+", "title screen pause menu escape loading screen background buttons font layout customize", "customize", "palette"),
        ("Report a bug", "Send the Velo team a bug report", "bug report problem broken issue feedback", "bug-report", "bug"),
        ("Themes", "Settings · colors", "theme colors appearance custom", "themes", "palette"),
        ("Switch from another client", "Import keybinds, servers, mods", "lunar dawn feather modrinth curseforge import", "client-import", "swap"),
        ("New profile", "Create a profile", "create add instance", "new-profile", "plus"),
        ("My profile", "Account", "account player stats", "account", "user"),
    ];
    for (title, subtitle, keywords, page, icon) in pages {
        // "My profile" signed out starts the sign-in
        entries.push(entry(
            title,
            subtitle.into(),
            keywords.into(),
            move |ui| {
                let a = app();
                if page == "account" && a.session().is_none() {
                    a.ask_sign_in(ui, "Sign in to see your profile.");
                } else {
                    a.navigate(ui, page);
                }
            },
            move |ui| search_icon(ui, icon),
        ));
    }
    store_entries(&mut entries);
    entries
}

/// Store items: everything that's for sale opens its own page.
fn store_entries(entries: &mut Vec<Entry>) {
    use crate::screens::store::item_pages;
    let env = &app().env;
    for kind in wings::all(env).iter().filter(|w| w.in_store) {
        let kind = kind.clone();
        let name = kind.name.clone();
        entries.push(entry(&name, "Store · Wings".into(), "wings store item".into(), move |ui| item_pages::show_wings(&app(), ui, &kind), |ui| search_icon(ui, "wings")));
    }
    for item in store_items::all(env).into_iter().filter(|c| c.in_store) {
        let name = item.name.clone();
        entries.push(entry(&name, "Store · Cloak".into(), "cloak store item".into(), move |ui| item_pages::show_cape(&app(), ui, &item), |ui| search_icon(ui, "cape")));
    }
    for effect in kill_fx::all(env).into_iter().filter(|e| e.in_store) {
        let name = effect.name.clone();
        entries.push(entry(&name, "Store · Kill effect".into(), "kill effect store item".into(), move |ui| item_pages::show_kill_fx(&app(), ui, &effect), |ui| search_icon(ui, "aura")));
    }
    for shield in shields::for_sale(env) {
        let name = shield.name.clone();
        entries.push(entry(&name, "Store · Shield".into(), "shield store item".into(), move |ui| item_pages::show_shield(&app(), ui, &shield), |ui| search_icon(ui, "shield")));
    }
    for aura in auras::all(env).into_iter().filter(|a| a.in_store) {
        let name = aura.name.clone();
        entries.push(entry(&name, "Store · Aura".into(), "aura store item".into(), move |ui| item_pages::show_aura(&app(), ui, &aura), |ui| search_icon(ui, "aura")));
    }
}
