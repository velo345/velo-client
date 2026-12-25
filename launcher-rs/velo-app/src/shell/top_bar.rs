//! The bar above the page: title, the page's own controls, search, coins, notifications; `app::dress_window` adds the window buttons.
//! It is the window's title bar too.

use crate::{res, widgets};
use std::cell::Cell;
use velo_ui::prelude::*;

pub struct Host {
    pub open_coins: fn(&mut Ui),
    pub open_notifications: fn(&mut Ui, NodeId),
    pub navigate: fn(&mut Ui, &str),
    /// Opens the page, or Home when it is already open.
    pub toggle: fn(&mut Ui, &str),
}

pub struct TopBar {
    pub node: NodeId,
    title: NodeId,
    /// Back to Home, on every page but Home.
    back: NodeId,
    tools: NodeId,
    search: NodeId,
    search_box: NodeId,
    find: NodeId,
    promo_slot: NodeId,
    page_slot: NodeId,
    bell: NodeId,
    bell_dot: NodeId,
    /// The Advent calendar's present, in December.
    advent: NodeId,
    coins: NodeId,
    has_promo: Cell<bool>,
    /// The page brings its own search field: no second one beside it.
    own_search: Cell<bool>,
    /// Search, coins, bell and the window buttons.
    right: NodeId,
    /// Where the account chip goes.
    account: NodeId,
}

fn icon_button(ui: &mut Ui, icon: &str, tip: &str) -> NodeId {
    let button = widgets::button(ui, "", &["v-ib"]);
    let glyph = icons::icon(ui, icon, 18.0, Rgba::web("#a59ea3"));
    ui.set_graphic(button, Some(glyph));
    widgets::tooltip(ui, button, tip);
    button
}

impl TopBar {
    pub fn new(ui: &mut Ui, host: Host, search: NodeId) -> TopBar {
        let node = ui.hbox(10.0, &[]);
        ui.add_class(node, "v-bar");
        ui.set_alignment(node, Pos::CenterLeft);

        let title = widgets::label(ui, "", &["v-h1"]);
        ui.set_min_width(title, USE_PREF_SIZE);
        ui.set_margin(title, (0.0, 14.0, 0.0, 0.0));
        let logo = ui.image_view(res::resource("logo.png", 44.0, 44.0));
        ui.set_fit_width(logo, 22.0);
        ui.set_fit_height(logo, 22.0);
        let word = widgets::label(ui, "Velo", &["v-brand"]);
        let brand = ui.hbox(9.0, &[logo, word]);
        ui.set_alignment(brand, Pos::CenterLeft);
        ui.add_class(brand, "v-brand-chip");
        ui.set_min_width(brand, USE_PREF_SIZE);
        ui.set_cursor(brand, Cursor::Hand);
        let go = host.navigate;
        ui.on_mouse_clicked(brand, move |ui, _| go(ui, "home"));
        // the chip stays where it is on every page; the arrow beside it shows everywhere but Home
        let back = widgets::button(ui, "", &["v-back"]);
        let arrow = icons::icon(ui, "arrow-left", 18.0, Rgba::web("#f5f3ee"));
        ui.set_graphic(back, Some(arrow));
        widgets::tooltip(ui, back, "Back to Home");
        ui.on_action(back, move |ui, _| go(ui, "home"));
        ui.set_shown(back, false);
        let offline = crate::shell::offline_banner::build(ui, |ui| crate::app::app().retry_online(ui));
        let lead = ui.hbox(8.0, &[brand, back, offline]);
        ui.set_alignment(lead, Pos::CenterLeft);
        ui.set_min_width(lead, USE_PREF_SIZE);
        ui.set_margin(lead, (0.0, 8.0, 0.0, 0.0));
        // a page's own title row (the profile page)
        let page_slot = ui.hbox(0.0, &[]);
        ui.set_alignment(page_slot, Pos::CenterLeft);
        ui.set_min_width(page_slot, 0.0);
        ui.set_hgrow(page_slot, Priority::Always);
        ui.set_shown(page_slot, false);
        let tools = ui.hbox(10.0, &[]);
        ui.set_alignment(tools, Pos::CenterLeft);
        ui.set_min_width(tools, 0.0);
        ui.set_shown(tools, false);
        // Home's sale strip
        let promo_slot = ui.hbox(0.0, &[]);
        ui.set_alignment(promo_slot, Pos::CenterLeft);
        ui.set_min_width(promo_slot, 0.0);
        ui.set_max_width(promo_slot, 640.0);
        ui.set_shown(promo_slot, false);
        let space = widgets::hspacer(ui);

        ui.add_class(search, "v-bar-search");
        ui.set_prompt_text(search, "Search profiles, servers, news");
        ui.set_pref_width(search, 280.0);
        ui.set_min_width(search, 160.0);
        ui.set_hgrow(search, Priority::Always);
        let glyph = icons::icon(ui, "search", 16.0, Rgba::web("#a59ea3"));
        let search_box = ui.hbox(8.0, &[glyph, search]);
        ui.add_class(search_box, "v-search");
        ui.set_shown(search_box, false);
        let find = icon_button(ui, "search", if cfg!(target_os = "macos") { "Search (Cmd K)" } else { "Search (Ctrl K)" });
        ui.on_action(find, |ui, _| crate::app::app().shell().top_bar.open_search(ui));

        // the field folds away again when it is left empty
        ui.listen(search, Prop::Focused, move |ui, s| {
            let focused = ui.is_focused(s);
            ui.toggle_class(search_box, "v-search-focused", focused);
            if !focused && ui.get_text(s).trim().is_empty() {
                crate::app::app().shell().top_bar.close_search(ui);
            }
        });

        let coin = ui.image_view(res::resource("velo-coin.png", 36.0, 36.0));
        ui.set_fit_width(coin, 18.0);
        ui.set_fit_height(coin, 18.0);
        let coins = widgets::button(ui, "", &["v-coins"]);
        ui.set_graphic(coins, Some(coin));
        ui.set_min_width(coins, USE_PREF_SIZE);
        let open_coins = host.open_coins;
        ui.on_action(coins, move |ui, _| open_coins(ui));
        widgets::tooltip(ui, coins, "Velo Coins");

        let bell = icon_button(ui, "bell", "Notifications");
        let open = host.open_notifications;
        ui.on_action(bell, move |ui, _| open(ui, bell));
        let bell_dot = widgets::region(ui, &["v-nav-dot"]);
        ui.set_mouse_transparent(bell_dot, true);
        ui.set_visible(bell_dot, false);
        let bell_box = ui.stack(&[bell, bell_dot]);
        ui.set_child_alignment(bell_dot, Pos::TopRight);
        ui.set_margin(bell_dot, (7.0, 7.0, 0.0, 0.0));
        ui.set_max_size(bell_box, USE_PREF_SIZE, USE_PREF_SIZE);

        let go = host.toggle;
        let [news, customize, settings] = [("news", "news", "News"), ("palette", "customize", "Customize"), ("gear", "settings", "Settings")].map(|(icon, page, tip)| {
            let button = icon_button(ui, icon, tip);
            ui.on_action(button, move |ui, _| go(ui, page));
            button
        });
        let advent = icon_button(ui, "gift", "Advent calendar");
        let present = icons::icon(ui, "gift", 18.0, Rgba::web("#f3b73b"));
        ui.set_graphic(advent, Some(present));
        ui.on_action(advent, |ui, _| crate::screens::advent::show_from_home(ui, true));
        ui.set_shown(advent, false);
        let account = ui.hbox(0.0, &[]);
        ui.set_alignment(account, Pos::Center);
        ui.set_min_width(account, USE_PREF_SIZE);
        // everything on the right sits on one plate over a bright world
        let right = ui.hbox(2.0, &[find, coins, account, advent, news, customize, bell_box, settings]);
        ui.set_padding(right, (3.0, 4.0, 3.0, 4.0));
        ui.set_alignment(right, Pos::Center);
        ui.set_min_width(right, USE_PREF_SIZE);
        ui.add_class(right, "v-bar-right");
        ui.set_max_height(right, 40.0);
        let party = crate::shell::party_presence::strip(ui);
        ui.add_all(node, &[lead, title, page_slot, tools, promo_slot, space, party, search_box, right]);
        let bar = TopBar {
            node,
            title,
            back,
            tools,
            search,
            search_box,
            find,
            promo_slot,
            page_slot,
            bell,
            bell_dot,
            advent,
            coins,
            has_promo: Cell::new(false),
            own_search: Cell::new(false),
            right,
            account,
        };
        bar.set_coins(ui, -1);
        bar
    }

    pub fn set_account_chip(&self, ui: &mut Ui, chip: NodeId) {
        ui.rebuild(self.account, &[chip]);
    }

    /// The window buttons go to the end of the right group.
    pub fn add_window_buttons(&self, ui: &mut Ui, controls: NodeId) {
        ui.set_margin(controls, (0.0, 0.0, 0.0, 2.0));
        ui.add(self.right, controls);
    }

    /// Home over a bright world: a dark plate under the right group, and white icons over every world.
    pub fn set_over_world(&self, ui: &mut Ui, over: bool, bright: bool) {
        ui.toggle_class(self.node, "v-bar-over", over);
        ui.toggle_class(self.right, "v-bar-plate", over && bright);
    }

    pub fn bell(&self) -> NodeId {
        self.bell
    }

    /// `balance < 0`: not signed in / wallet unknown.
    pub fn set_coins(&self, ui: &mut Ui, balance: i32) {
        let text = if balance >= 0 { grouped(balance) } else { String::new() };
        ui.set_text(self.coins, &text);
        ui.toggle_class(self.coins, "v-coins-bare", balance < 0);
    }

    pub fn set_advent(&self, ui: &mut Ui, shown: bool) {
        ui.set_shown(self.advent, shown);
    }

    pub fn set_notification_dot(&self, ui: &mut Ui, show: bool) {
        ui.set_visible(self.bell_dot, show);
    }

    /// Ctrl+K and the search button: shows the field and puts the cursor in it.
    pub fn open_search(&self, ui: &mut Ui) {
        ui.set_shown(self.search_box, true);
        ui.set_shown(self.find, false);
        ui.request_focus(self.search);
    }

    pub fn close_search(&self, ui: &mut Ui) {
        ui.set_shown(self.search_box, false);
        ui.set_shown(self.find, !self.own_search.get());
    }

    // ---- what the page puts here ----

    /// The page's name; empty hides it (Home, and pages with their own header).
    pub fn set_title(&self, ui: &mut Ui, title: &str) {
        ui.set_text(self.title, title);
        ui.set_shown(self.title, !title.is_empty());
    }

    pub fn set_back(&self, ui: &mut Ui, shown: bool) {
        ui.set_shown(self.back, shown);
    }

    /// The page's own controls, left aligned after the title.
    pub fn set_tools(&self, ui: &mut Ui, nodes: &[NodeId]) {
        ui.rebuild(self.tools, nodes);
        ui.set_shown(self.tools, !nodes.is_empty());
    }

    /// The page has its own search field, so the bar hides its button (Ctrl+K still opens the big search).
    pub fn set_own_search(&self, ui: &mut Ui, own: bool) {
        self.own_search.set(own);
        let open = ui.is_visible(self.search_box);
        ui.set_shown(self.find, !own && !open);
    }

    pub fn set_promo(&self, ui: &mut Ui, promo: Option<NodeId>) {
        match promo {
            Some(p) => {
                ui.set_hgrow(p, Priority::Always);
                ui.rebuild(self.promo_slot, &[p]);
            }
            None => ui.rebuild(self.promo_slot, &[]),
        }
        ui.set_shown(self.promo_slot, promo.is_some());
        self.has_promo.set(promo.is_some());
    }

    /// Shows a page's header in the bar instead of the title, or takes it away.
    pub fn set_page(&self, ui: &mut Ui, header: Option<NodeId>) {
        match header {
            Some(h) => ui.rebuild(self.page_slot, &[h]),
            None => ui.rebuild(self.page_slot, &[]),
        }
        ui.set_shown(self.page_slot, header.is_some());
        if header.is_some() {
            self.set_title(ui, "");
        }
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
