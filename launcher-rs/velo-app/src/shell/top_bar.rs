//! `ui/TopBar`: the slim strip above the page (search, the sale slot, coins, notifications, bug report; the launcher
//! appends the window controls). Java's class also builds the old 220 px sidebar, which the window no longer shows:
//! that part is not ported.

use crate::{res, widgets};
use std::cell::Cell;
use velo_ui::prelude::*;

/// `TopBar.Host`.
pub struct Host {
    pub open_coins: fn(&mut Ui),
    pub open_friends: fn(&mut Ui),
    pub open_notifications: fn(&mut Ui, NodeId),
    pub report_bug: fn(&mut Ui),
}

pub struct TopBar {
    pub node: NodeId,
    search: NodeId,
    search_box: NodeId,
    promo_slot: NodeId,
    page_left: NodeId,
    page_right: NodeId,
    bell: NodeId,
    bell_dot: NodeId,
    pill_coins: NodeId,
    has_promo: Cell<bool>,
}

fn icon_button(ui: &mut Ui, icon: &str, tip: &str) -> NodeId {
    let button = ui.button("");
    let glyph = icons::icon(ui, icon, 19.0, Rgba::web("#C9C2C3"));
    ui.set_graphic(button, Some(glyph));
    ui.set_classes(button, &["button", "icon-button", "icon-button-flat"]);
    widgets::tooltip(ui, button, tip);
    button
}

impl TopBar {
    pub fn new(ui: &mut Ui, host: Host, search: NodeId) -> TopBar {
        let node = ui.hbox(8.0, &[]);
        ui.add_class(node, "topbar");
        ui.set_alignment(node, Pos::CenterLeft);

        // a page's own title row and actions (the profile page): the left end of the bar and just before the coins
        let page_left = ui.hbox(0.0, &[]);
        let page_right = ui.hbox(0.0, &[]);
        for slot in [page_left, page_right] {
            ui.set_alignment(slot, Pos::CenterLeft);
            ui.set_shown(slot, false);
        }
        ui.set_min_width(page_left, 0.0);
        ui.set_min_width(page_right, USE_PREF_SIZE);
        ui.add(node, page_left);

        ui.add_class(search, "topbar-search-field");
        ui.set_prompt_text(search, "Search profiles, servers, mods, news");
        ui.set_pref_width(search, 360.0);
        ui.set_min_width(search, 160.0);
        let kbd = widgets::label(ui, "Ctrl K", &["kbd"]);
        ui.set_mouse_transparent(kbd, true);
        let search_box = ui.stack(&[search, kbd]);
        ui.set_child_alignment(kbd, Pos::CenterRight);
        ui.set_margin(kbd, (0.0, 10.0, 0.0, 0.0));
        let search_icon = icons::icon(ui, "search", 15.0, Rgba::web("#8A8486"));
        ui.set_child_alignment(search_icon, Pos::CenterLeft);
        ui.set_margin(search_icon, (0.0, 0.0, 0.0, 11.0));
        ui.add(search_box, search_icon);
        ui.listen(search, Prop::Focused, move |ui, s| {
            let show = !ui.is_focused(s) && ui.get_text(s).is_empty();
            ui.set_visible(kbd, show);
        });
        ui.listen(search, Prop::Text, move |ui, s| {
            let show = !ui.is_focused(s) && ui.get_text(s).is_empty();
            ui.set_visible(kbd, show);
        });
        ui.add(node, search_box);
        // Home's sale strip lives up here, in the empty part of the bar
        let promo_slot = ui.hbox(0.0, &[]);
        ui.set_alignment(promo_slot, Pos::CenterLeft);
        ui.set_min_width(promo_slot, 0.0);
        ui.set_hgrow(promo_slot, Priority::Sometimes);
        ui.set_max_width(promo_slot, 760.0);
        ui.add(node, promo_slot);

        let spacer = widgets::hspacer(ui);
        ui.add(node, spacer);
        ui.add(node, page_right);

        // "3 friends online" (never shown any more, kept in the row as in Java)
        let online_dot = widgets::region(ui, &["status-square"]);
        let friends_online = ui.label("");
        ui.set_graphic(friends_online, Some(online_dot));
        ui.set_graphic_text_gap(friends_online, 8.0);
        ui.add_class(friends_online, "topbar-friends");
        let open_friends = host.open_friends;
        ui.on_mouse_clicked(friends_online, move |ui, _| open_friends(ui));
        ui.set_shown(friends_online, false);
        ui.add(node, friends_online);

        let bell = icon_button(ui, "bell", "Notifications");
        let open = host.open_notifications;
        ui.on_action(bell, move |ui, _| open(ui, bell));
        let bell_dot = widgets::region(ui, &["bell-dot"]);
        ui.set_min_size(bell_dot, 9.0, 9.0);
        ui.set_max_size(bell_dot, 9.0, 9.0);
        ui.set_mouse_transparent(bell_dot, true);
        ui.set_visible(bell_dot, false);
        let bell_box = ui.stack(&[bell, bell_dot]);
        ui.set_child_alignment(bell_dot, Pos::TopRight);
        ui.set_margin(bell_dot, (8.0, 9.0, 0.0, 0.0));
        ui.set_max_size(bell_box, USE_PREF_SIZE, USE_PREF_SIZE);

        // coins as a glass pill
        let coin = ui.image_view(res::resource("velo-coin.png", 22.0, 22.0));
        let pill_coins = widgets::label(ui, "", &["coins-pill-text"]);
        let plus = icons::icon_width(ui, "plus", 11.0, Rgba::WHITE, 2.6);
        let plus_dot = ui.stack(&[plus]);
        ui.add_class(plus_dot, "coins-pill-plus");
        let content = ui.hbox(8.0, &[coin, pill_coins, plus_dot]);
        ui.set_alignment(content, Pos::CenterLeft);
        let pill = ui.button("");
        ui.set_graphic(pill, Some(content));
        ui.set_classes(pill, &["button", "coins-pill", "glass"]);
        let open_coins = host.open_coins;
        ui.on_action(pill, move |ui, _| open_coins(ui));
        widgets::tooltip(ui, pill, "Velo coins");
        ui.add(node, pill);

        let bug = icon_button(ui, "bug", "Report a problem (Ctrl+Shift+B)");
        let report = host.report_bug;
        ui.on_action(bug, move |ui, _| report(ui));
        let icons_box = ui.hbox(2.0, &[bell_box, bug]);
        ui.set_alignment(icons_box, Pos::Center);
        ui.add_class(icons_box, "top-icons");
        // its own height: the bar would stretch the pill from edge to edge
        ui.set_max_height(icons_box, USE_PREF_SIZE);
        ui.add(node, icons_box);

        // no search field in the bar: Ctrl+K opens it, it folds away again when left empty
        ui.set_shown(search_box, false);
        ui.listen(search, Prop::Focused, move |ui, s| {
            if !ui.is_focused(s) && ui.get_text(s).trim().is_empty() {
                ui.set_shown(search_box, false);
            }
        });
        let bar = TopBar { node, search, search_box, promo_slot, page_left, page_right, bell, bell_dot, pill_coins, has_promo: Cell::new(false) };
        bar.set_coins(ui, -1);
        bar
    }

    pub fn bell(&self) -> NodeId {
        self.bell
    }

    /// `balance < 0`: not signed in / wallet unknown.
    pub fn set_coins(&self, ui: &mut Ui, balance: i32) {
        let text = if balance >= 0 { grouped(balance) } else { "–".into() };
        ui.set_text(self.pill_coins, &text);
    }

    pub fn set_notification_dot(&self, ui: &mut Ui, show: bool) {
        ui.set_visible(self.bell_dot, show);
    }

    /// Ctrl+K: shows the search field and puts the cursor in it.
    pub fn open_search(&self, ui: &mut Ui) {
        ui.set_shown(self.search_box, true);
        ui.request_focus(self.search);
    }

    pub fn set_promo(&self, ui: &mut Ui, promo: Option<NodeId>) {
        match promo {
            Some(p) => {
                ui.set_hgrow(p, Priority::Always);
                ui.rebuild(self.promo_slot, &[p]);
            }
            None => ui.rebuild(self.promo_slot, &[]),
        }
        self.has_promo.set(promo.is_some());
    }

    /// Shows a page's header in the bar, or takes it away.
    pub fn set_page(&self, ui: &mut Ui, header: Option<(NodeId, NodeId)>) {
        for (slot, node) in [(self.page_left, header.map(|h| h.0)), (self.page_right, header.map(|h| h.1))] {
            match node {
                Some(n) => ui.rebuild(slot, &[n]),
                None => ui.rebuild(slot, &[]),
            }
            ui.set_shown(slot, node.is_some());
        }
        // with a page's header the bar's ends line up with the page below it
        ui.set_style(self.node, if header.is_some() { "-fx-padding: 12 32 0 32;" } else { "" });
    }

    pub fn has_promo(&self) -> bool {
        self.has_promo.get()
    }
}

/// `NumberFormat.getIntegerInstance(Locale.US)`.
pub fn grouped(value: i32) -> String {
    let digits = value.unsigned_abs().to_string();
    let mut out = String::new();
    for (i, c) in digits.chars().enumerate() {
        if i > 0 && (digits.len() - i) % 3 == 0 {
            out.push(',');
        }
        out.push(c);
    }
    if value < 0 {
        out.insert(0, '-');
    }
    out
}
