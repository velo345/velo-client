//! `LauncherApp`: the window, the shell around the pages, page switching, the account and the badges. Screens live
//! in `screens/`, the Play flow in `launch.rs`. One `App` per process, reached through [`app`].

use crate::screens::{self, home, home::HomeNodes};
use crate::shell::{home_search, launch_bar, nav_rail::NavRail, place, splash::Splash, stage, toasts, top_bar::TopBar, world::WorldView};
use crate::{data, res, widgets};
use serde_json::Value;
use std::cell::{Cell, OnceCell, RefCell};
use std::collections::HashMap;
use std::rc::Rc;
use std::sync::Arc;
use std::time::Instant;
use velo_core::env::EnvRef;
use velo_core::instance::Instance;
use velo_core::theme::LauncherTheme;
use velo_net::auth::session::MinecraftSession;
use velo_net::Net;
use velo_system::rust_mode;
use velo_system::game::Games;
use velo_system::running::{self, RunningInstance};
use velo_system::update_service::{Release, Updater};
use velo_system::{app_update, connectivity, idle, startup};
use velo_ui::glass::{backdrop::Backdrop, glass};
use velo_ui::place::PlaceView;
use velo_ui::prelude::*;
use velo_ui::window_chrome::WindowChrome;
use velo_ui::{ui_motion, window_placement};

const MIN_WIDTH: f64 = 1240.0;
/// Around every page but Home, which fills the space itself.
pub const CONTENT_PADDING: (f64, f64, f64, f64) = (14.0, 20.0, 16.0, 20.0);
/// Around the panel a page sits on: clear of the window's edges and of the bar at the bottom.
/// Where the floating panels of a page without its own panel stand.
const STAGE_MARGIN: (f64, f64, f64, f64) = (8.0, 28.0, 98.0, 28.0);
const PAGE_MARGIN: (f64, f64, f64, f64) = (2.0, 20.0, 94.0, 20.0);
const MIN_HEIGHT: f64 = 790.0;
const TAB_ORDER: [&str; 11] = ["home", "library", "servers", "locker", "store", "friends", "clips", "news", "testing", "customize", "settings"];

/// What `main` hands over.
pub struct Boot {
    pub env: EnvRef,
    pub net: Arc<Net>,
    pub updater: Arc<Updater>,
    pub instance_lock: Option<velo_system::single_instance::Guard>,
    pub safe_graphics: bool,
    pub cli_launch: Option<String>,
}

/// A page: builds itself and calls [`App::set_content`].
pub type Page = fn(&Rc<App>, &mut Ui);
type Watcher = (NodeId, Rc<dyn Fn(&mut Ui)>);

#[derive(Default)]
struct State {
    theme: Option<LauncherTheme>,
    session: Option<MinecraftSession>,
    active_page: String,
    /// The last page of the dock that was on show: where a panel's close button goes back to.
    dock_page: Option<&'static str>,
    nav_direction: i32,
    current_page: Option<Rc<dyn Fn(&mut Ui)>>,
    page_node: Option<NodeId>,
    /// Which page function is on show (0 = a page built from a closure) and which one `page_node` was built by.
    current_page_id: usize,
    content_page_id: usize,
    /// The next build of the same page starts at the top (another tab of it was picked).
    scroll_fresh: bool,
    leaving: Option<(NodeId, Option<AnimationId>)>,
    /// Where the page on its way out stood in the window before the frame around it changed.
    leaving_stood: Option<velo_ui::geom::Bounds>,
    home: Option<HomeNodes>,
    home_profile_index: usize,
    /// The index was just picked (by a click, a new profile...): take it as is instead of following the last target.
    home_index_picked: bool,
    home_target: Option<data::Target>,
    launch_override: Option<String>,
    news_feed: Option<Value>,
    running_watchers: Vec<Watcher>,
    party_watchers: Vec<Watcher>,
    skin_checked: HashMap<String, Instant>,
    available_update: Option<Release>,
    launcher_update_ready: bool,
    /// `backgroundUpdating`, `bgVersion`, `bgProgress` (-1 = unknown), `bgStatus` and `readyRelease`.
    background_updating: bool,
    bg_version: Option<String>,
    bg_progress: f64,
    bg_status: String,
    ready_release: Option<Release>,
    /// The bell's live download row (progress bar, detail line), while it is open.
    bg_nodes: Option<(NodeId, NodeId)>,
    /// Set when the owner marked this version too old: Play asks to update first.
    required_update: Option<velo_system::update_service::Policy>,
    /// Every new version pops up once per start.
    popup_shown_for: Option<String>,
}

/// Store and Locker each hang a name over the one figure, a little apart: showing both would read as a glitch, so
/// the new one takes over from where the old one was.
fn carry_name_tag(ui: &mut Ui, from: NodeId, to: NodeId) {
    let find = |ui: &Ui, root: NodeId| {
        let mut open = vec![root];
        while let Some(node) = open.pop() {
            if ui.has_class(node, "name-tag") {
                return Some(node);
            }
            open.extend(ui.children(node));
        }
        None
    };
    let (Some(old), Some(new)) = (find(ui, from), find(ui, to)) else { return };
    ui.layout();
    let (a, b) = (ui.bounds_in_scene(old), ui.bounds_in_scene(new));
    ui.set_visible(old, false);
    if crate::shell::motion::off() {
        return;
    }
    let dx = (a.x + a.w / 2.0) - (b.x + b.w / 2.0);
    let dy = a.y - b.y;
    let glide = ui.translate(300.0, new, (Some(dx), Some(dy)), (Some(0.0), Some(0.0)));
    ui.set_interpolator(glide, velo_ui::ui_motion::EASE_OUT);
    ui.play(glide);
}

impl State {
    fn pick_home_index(&mut self, index: usize) {
        self.home_profile_index = index;
        self.home_index_picked = true;
    }
}

/// The shell's nodes, made once.
#[derive(Clone)]
pub struct Shell {
    pub win: WindowId,
    pub root: NodeId,
    pub layers: NodeId,
    pub column: NodeId,
    pub content: NodeId,
    pub backdrop: Backdrop,
    pub nav_rail: Rc<NavRail>,
    pub top_bar: Rc<TopBar>,
    /// The pixel world behind Home.
    pub world: WorldView,
    /// The captured place behind everything, when the game is there to draw it.
    pub place: PlaceView,
}

pub struct App {
    pub env: EnvRef,
    pub net: Arc<Net>,
    pub games: Arc<Games>,
    pub updater: Arc<Updater>,
    /// The headless gate: no timers that talk to the outside, as `-Dvelo.launcherTour`.
    pub tour: bool,
    shell: OnceCell<Shell>,
    launch_bar: OnceCell<launch_bar::LaunchBar>,
    pub(crate) starting: RefCell<HashMap<String, Instant>>,
    pub(crate) last_quick_play: RefCell<HashMap<String, Option<String>>>,
    idle: RefCell<Option<idle::IdleMode>>,
    periodic: Cell<bool>,
    state: RefCell<State>,
}

thread_local! {
    static APP: OnceCell<Rc<App>> = const { OnceCell::new() };
}

/// The thread the app was started on (set once, with `APP`): lets `app()` say which kind of mistake it caught.
static UI_THREAD: std::sync::OnceLock<std::thread::ThreadId> = std::sync::OnceLock::new();

/// Is this the UI thread (the one the app was started on)?
pub fn on_ui_thread() -> bool {
    UI_THREAD.get().is_some_and(|id| *id == std::thread::current().id())
}

/// The running launcher (UI thread only: capture what a background job needs before it starts, or hand the work to
/// `run_later`; `gate/lint-app-off-thread.py` checks the common shapes).
pub fn app() -> Rc<App> {
    APP.with(|a| a.get().cloned()).unwrap_or_else(|| {
        let thread = std::thread::current();
        let name = thread.name().unwrap_or("unnamed").to_string();
        if UI_THREAD.get().is_some() {
            panic!("app() was called on the background thread '{name}': the app lives on the UI thread only (read what you need before spawning, or use run_later)")
        } else {
            panic!("app() was called on thread '{name}' before the app was started")
        }
    })
}

impl App {
    pub fn theme(&self) -> LauncherTheme {
        self.state.borrow().theme.clone().unwrap_or_else(velo_core::theme::velo_dark)
    }

    pub fn set_theme(&self, ui: &mut Ui, theme: LauncherTheme) {
        self.state.borrow_mut().theme = Some(theme);
        self.apply_theme(ui);
    }

    pub fn session(&self) -> Option<MinecraftSession> {
        self.state.borrow().session.clone()
    }

    pub fn try_shell_win(&self) -> Option<WindowId> {
        self.shell.get().map(|s| s.win)
    }

    pub fn shell(&self) -> Shell {
        self.shell.get().cloned().expect("the shell is built")
    }

    pub fn content(&self) -> NodeId {
        self.shell().content
    }

    pub fn launch_bar(&self) -> Option<launch_bar::LaunchBar> {
        self.launch_bar.get().cloned()
    }

    pub fn active_page(&self) -> String {
        self.state.borrow().active_page.clone()
    }

    pub fn news_feed(&self) -> Option<Value> {
        self.state.borrow().news_feed.clone()
    }

    pub fn home(&self) -> Option<HomeNodes> {
        self.state.borrow().home
    }

    pub fn set_home(&self, home: Option<HomeNodes>) {
        self.state.borrow_mut().home = home;
    }

    pub fn launch_override(&self) -> Option<String> {
        self.state.borrow().launch_override.clone()
    }

    pub fn set_launch_override(&self, value: Option<String>) {
        self.state.borrow_mut().launch_override = value;
    }

    /// `currentPage = this::showX`.
    pub fn set_current_page(&self, page: Page) {
        let mut s = self.state.borrow_mut();
        s.current_page = Some(Rc::new(move |ui| page(&app(), ui)));
        s.current_page_id = page as usize;
    }

    /// A page that needs an argument (a post, a running game).
    /// The next build of the page on show starts at the top instead of where the last one was scrolled to.
    pub fn scroll_from_top_once(&self) {
        self.state.borrow_mut().scroll_fresh = true;
    }

    pub fn set_current_page_with(&self, page: Rc<dyn Fn(&mut Ui)>) {
        let mut s = self.state.borrow_mut();
        s.current_page = Some(page);
        s.current_page_id = 0;
    }

    /// The page on screen right now, to ask later "still the same page?" (Java compares `currentPage` with what it was).
    pub fn current_page_token(&self) -> Option<Rc<dyn Fn(&mut Ui)>> {
        self.state.borrow().current_page.clone()
    }

    /// `if (currentPage == page) page.run()`: shows the page again only if nothing else was opened meanwhile.
    pub fn rerun_if_still_on(&self, ui: &mut Ui, token: &Option<Rc<dyn Fn(&mut Ui)>>) {
        let now = self.state.borrow().current_page.clone();
        if let (Some(a), Some(b)) = (&now, token) {
            if Rc::ptr_eq(a, b) {
                a(ui);
            }
        }
    }

    pub fn rerun_current_page(&self, ui: &mut Ui) {
        let page = self.state.borrow().current_page.clone();
        match page {
            Some(page) => page(ui),
            None => home::show(&app(), ui),
        }
    }

    // ---- theme, backdrop ----

    fn theme_style(&self) -> String {
        let shell = self.shell();
        let tint = if shell.backdrop.is_plain() { Rgba::rgb(26, 24, 29) } else { shell.backdrop.tint() };
        velo_ui::theme::theme_style(&self.theme(), tint, data::settings(&self.env).glass_darkness)
    }

    pub fn apply_theme(&self, ui: &mut Ui) {
        let Some(shell) = self.shell.get().cloned() else { return };
        let style = self.theme_style();
        ui.set_style(shell.root, &format!("{style} -fx-background-color: transparent;"));
        ui.set_style(shell.layers, &style);
        velo_ui::theme::apply_radii(ui, self.theme().corner_radius);
    }

    /// The player's own picture behind Home (Velo+), when one is picked.
    fn own_background(&self) -> Option<std::path::PathBuf> {
        let settings = data::settings(&self.env);
        (settings.backdrop_picked && settings.backdrop == "custom" && self.net.store.is_plus_cached())
            .then(|| velo_core::data::home_background::file(&self.env))
            .flatten()
    }

    /// The world behind Home for a profile: the one picked in the settings, else the profile's own.
    pub fn world_for(&self, profile: &str) -> &'static velo_ui::world::World {
        let settings = data::settings(&self.env);
        let picked = if settings.backdrop_picked { crate::shell::world::picked(&settings.backdrop) } else { None };
        picked.unwrap_or_else(|| crate::shell::world::of_profile(profile))
    }

    /// The background settings changed: the world or the player's own picture.
    pub fn apply_backdrop(&self, ui: &mut Ui) {
        let Some(shell) = self.shell.get().cloned() else { return };
        let settings = data::settings(&self.env);
        shell.backdrop.set_glass_alpha(ui, settings.glass_darkness);
        if let Some(own) = self.own_background().filter(|_| !self.tour) {
            shell.backdrop.show(ui, "custom", Some(own.as_path()), settings.custom_blur, settings.custom_dim, settings.animate_home_background);
        }
        self.refresh_world(ui);
        self.show_background(ui);
    }

    /// Puts the picked profile's world behind Home and into the dock.
    fn refresh_world(&self, ui: &mut Ui) {
        let Some(shell) = self.shell.get().cloned() else { return };
        let target = self.state.borrow().home_target.clone();
        let (id, name) = target.as_ref().map_or(("", "No profiles yet"), |t| (data::id_of(&t.instance), data::name_of(&t.instance)));
        let world = self.world_for(id);
        shell.world.set_world(ui, world);
        shell.nav_rail.set_dock_profile(ui, world, name);
        self.refresh_place(ui, &shell);
    }

    /// The place Play leads to stands behind the launcher, and Home's headline names it.
    fn refresh_place(&self, ui: &mut Ui, shell: &Shell) {
        let target = self.state.borrow().home_target.clone();
        let address = self.state.borrow().launch_override.clone().or_else(|| target.as_ref().and_then(|t| t.server_address.clone())).filter(|a| !a.trim().is_empty());
        let version = target.as_ref().map(|t| data::version_of(&t.instance).to_string()).unwrap_or_default();
        let settings = data::settings(&self.env);
        let picked = settings.backdrop_picked && crate::shell::world::picked(&settings.backdrop).is_some();
        let world = self.world_for(target.as_ref().map_or("", |t| data::id_of(&t.instance))).id;
        let about = PlaceView::available().then(|| place::show(ui, &self.env, &shell.place, address.as_deref(), &version, world, picked)).flatten();
        let Some(bar) = self.launch_bar() else { return };
        let (line, title) = match about {
            Some(place::About { server: Some(server), left: Some(at) }) => (format!("You logged out here {}", place::ago(at)), server),
            Some(place::About { server: Some(server), .. }) => ("Next stop".to_string(), server),
            _ => match &address {
                Some(address) => ("Next stop".to_string(), data::server_name_for(&self.env, address)),
                None => ("Opens the game without joining anything".to_string(), "Minecraft".to_string()),
            },
        };
        bar.set_place(ui, &line, &title);
    }

    /// Home shows the world or the player's own picture; every other page the plain ground.
    fn show_background(&self, ui: &mut Ui) {
        let Some(shell) = self.shell.get().cloned() else { return };
        let home = self.active_page() == "home";
        let own = home && self.own_background().is_some();
        let placed = shell.place.has_place() && !own;
        shell.place.set_shown(ui, placed);
        shell.world.set_shown(ui, home && !own && !placed);
        shell.top_bar.set_over_world(ui, home || ui.has_class(shell.content, "v-open"), true);
        let changed = shell.backdrop.is_plain() == own;
        shell.backdrop.set_plain(ui, !own);
        shell.backdrop.set_plain_top(ui, 0.0);
        if changed {
            self.apply_theme(ui);
        }
    }

    // ---- pages ----

    pub fn navigate(self: &Rc<Self>, ui: &mut Ui, page: &str) {
        let active = self.active_page();
        let index = |p: &str| TAB_ORDER.iter().position(|t| *t == p);
        let direction = match (index(&active), index(page)) {
            (Some(from), Some(to)) if from != to => {
                if to > from {
                    1
                } else {
                    -1
                }
            }
            _ => 0,
        };
        self.state.borrow_mut().nav_direction = direction;
        // the bar's title and the rail's highlight follow the page being opened (not the one before it): not every page's
        // `show` sets them itself
        let own = match page {
            "party" => "friends",
            "skins" => "locker",
            "store-featured" | "plus" => "store",
            other => other,
        };
        if !page_name(own).is_empty() {
            self.set_active_page(ui, own);
        }
        match page {
            "home" => home::show(self, ui),
            "library" => screens::library::show(self, ui),
            "settings" => screens::settings::show(self, ui),
            "servers" => screens::servers::show(self, ui),
            "themes" => screens::theme_editor::show(self, ui),
            "client-import" => screens::client_import::show(self, ui),
            "bug-report" => screens::bug_report::show(ui, None, None, None),
            "new-profile" => screens::instance_edit::create_new(ui),
            "join-code" => screens::profile_code::join_and_open(ui),
            "news" => screens::news::view::show_news(self, ui),
            "coins" => screens::store::coins::show(self, ui),
            "referrals" => screens::store::referral::show(self, ui),
            "store" => screens::store::view::show(self, ui),
            "store-featured" => {
                screens::store::view::show_tab(screens::store::view::Page::Featured);
                screens::store::view::show(self, ui)
            }
            "plus" => {
                screens::store::view::show_tab(screens::store::view::Page::Plus);
                screens::store::view::show(self, ui)
            }
            "account" => screens::account::profile::show(self, ui),
            "customize" => screens::customize::show(self, ui),
            "locker" => screens::locker::view::show(self, ui),
            "skins" => screens::locker::view::show_skins(self, ui),
            "clips" => screens::media::view::show(self, ui),
            "owner" => screens::owner::show(self, ui),
            // the Testing row opens the Tester window (it replaced the in-launcher page)
            "testing" => {
                screens::tester::open(self, ui);
                screens::tester::to_front(ui);
            }
            "friends" => screens::social::friends::show(self, ui),
            "party" => screens::social::friends::show_party(self, ui),
            "profile" => match self.current_profile() {
                Some(instance) => screens::instance::show(self, ui, &instance),
                None => screens::library::show(self, ui),
            },
            // `navigate`'s `default -> showHome()`
            other => {
                velo_system::log::info(format!("navigate: no page called \"{other}\" - showing Home"));
                home::show(self, ui)
            }
        }
    }

    // ---- what a click on a page's button does (one policy for the bar, the rail, menus and keys) ----

    /// Whether `page` is already on show at its root: a click on its button then changes nothing.
    /// The aliases that ask for a tab of a page ("skins", "plus", "party", ...) never count.
    fn showing(&self, page: &str) -> bool {
        let active = self.active_page();
        let id = self.state.borrow().current_page_id;
        let is = |show: Page| id == show as usize;
        let import = is(screens::client_import::show);
        match page {
            "home" | "servers" => active == page,
            "library" => active == "library" && !import && (id == 0 || is(screens::library::show) || data::instances(&self.env).is_empty()),
            "store" => is(screens::store::view::show) && !screens::store::view::subpage_open(),
            "coins" => is(screens::store::coins::show),
            "referrals" => is(screens::store::referral::show),
            "owner" => is(screens::owner::show),
            "account" => is(screens::account::profile::show),
            "client-import" => import,
            "news" => is(screens::news::view::show_news),
            "settings" | "themes" | "customize" | "locker" | "clips" | "friends" => active == page && id != 0,
            _ => false,
        }
    }

    /// The player asked for a page: the one on show stays as it is, from a subpage it goes back to the
    /// page's root. Code that needs a page built again calls [`App::navigate`].
    pub fn open(self: &Rc<Self>, ui: &mut Ui, page: &str) {
        if self.showing(page) {
            return;
        }
        if page == "store" {
            screens::store::view::close_subpage();
        }
        self.navigate(ui, page);
    }

    /// The bar's buttons (News, Customize, Settings, Coins): pressed on their own page they lead Home.
    pub fn toggle(self: &Rc<Self>, ui: &mut Ui, page: &str) {
        let on = match page {
            "coins" => self.showing(page),
            _ => self.active_page() == page,
        };
        self.navigate(ui, if on { "home" } else { page });
    }

    /// Number keys pick the rail's pages in order, like a hotbar. Not while typing, not under a dialog.
    fn hotbar(self: &Rc<Self>, ui: &mut Ui, e: &Event) -> bool {
        let slot = match e.key {
            KeyCode::Digit1 => 0,
            KeyCode::Digit2 => 1,
            KeyCode::Digit3 => 2,
            KeyCode::Digit4 => 3,
            KeyCode::Digit5 => 4,
            KeyCode::Digit6 => 5,
            KeyCode::Digit7 => 6,
            KeyCode::Digit8 => 7,
            KeyCode::Digit9 => 8,
            _ => return false,
        };
        if e.is_consumed() || e.mods.ctrl || e.mods.meta || e.mods.alt || e.mods.shift || screens::home::arcade::playing() {
            return false;
        }
        let shell = self.shell();
        let field = ui.focus_owner(shell.win).is_some_and(|f| matches!(ui.type_name(f), "TextField" | "PasswordField" | "TextArea"));
        // a toast is no dialog: it covers nothing
        let dialog = ui.content_children(shell.layers).into_iter().any(|l| {
            l != shell.backdrop.node() && l != shell.place.node && l != shell.root && !ui.has_class(l, "warm-up-holder") && !ui.has_class(l, "v-toast")
        });
        if field || dialog {
            return false;
        }
        let Some(page) = shell.nav_rail.page_at(slot) else { return false };
        self.open(ui, page);
        true
    }

    pub fn set_active_page(&self, ui: &mut Ui, page: &str) {
        {
            let mut s = self.state.borrow_mut();
            s.active_page = page.to_string();
            if let Some(dock) = ["home", "servers", "library", "friends", "locker", "store", "clips"].into_iter().find(|p| *p == page) {
                s.dock_page = Some(dock);
            }
        }
        let Some(shell) = self.shell.get().cloned() else { return };
        if page != "home" {
            shell.top_bar.set_promo(ui, None);
        }
        shell.top_bar.set_back(ui, page != "home");
        shell.nav_rail.set_active(ui, page);
        self.show_background(ui);
    }

    /// Closes a panel (Settings, News, ...): back to the page it was opened from, else Home.
    pub fn close_panel(self: &Rc<Self>, ui: &mut Ui) {
        let back = self.state.borrow().dock_page.unwrap_or("home");
        self.navigate(ui, back);
    }

    /// The node with `class` in the page on show.
    pub fn page_body(&self, ui: &Ui, class: &str) -> Option<NodeId> {
        let mut open = vec![self.state.borrow().page_node.filter(|p| ui.exists(*p))?];
        while let Some(node) = open.pop() {
            if ui.has_class(node, class) {
                return Some(node);
            }
            open.extend(ui.children(node));
        }
        None
    }

    /// [`set_content`] for a page built again because one of its own tabs was picked: the page does not come in, the
    /// caller moves its body.
    pub fn set_content_turned(self: &Rc<Self>, ui: &mut Ui, node: NodeId) {
        self.put_content(ui, node, true);
    }

    pub fn set_content(self: &Rc<Self>, ui: &mut Ui, node: NodeId) {
        self.put_content(ui, node, false);
    }

    fn put_content(self: &Rc<Self>, ui: &mut Ui, node: NodeId, turned: bool) {
        let content = self.content();
        let (previous, leaving) = {
            let mut s = self.state.borrow_mut();
            let previous = s.page_node.filter(|p| ui.exists(*p) && ui.parent(*p) == Some(content));
            (previous, s.leaving.take())
        };
        if previous == Some(node) {
            self.state.borrow_mut().leaving = leaving;
            return;
        }
        if let Some((old, fade)) = leaving {
            if let Some(fade) = fade {
                ui.dispose_animation(fade);
            }
            self.release_page(ui, old);
            ui.dispose(old);
        }
        // where the page being left stands, before the frame around it changes
        let stood = previous.map(|p| ui.bounds_in_scene(p));
        // a page that puts its title, header or controls into the bar does so after this
        let shell = self.shell();
        shell.top_bar.set_page(ui, None);
        shell.top_bar.set_tools(ui, &[]);
        shell.top_bar.set_own_search(ui, false);
        let home = self.active_page() == "home";
        let title = page_name(&self.active_page());
        shell.top_bar.set_title(ui, title);
        // the Locker and the Store in the place: floating panels around the figure, no page panel
        let staged = ui.has_class(node, "v-staged");
        let bare = home || staged;
        ui.set_padding(content, if bare { (0.0, 0.0, 0.0, 0.0) } else { CONTENT_PADDING });
        ui.set_margin(content, if home { (0.0, 0.0, 0.0, 0.0) } else if staged { STAGE_MARGIN } else { PAGE_MARGIN });
        let from_home = !["v-page", "v-open", "v-unframed"].iter().any(|c| ui.has_class(content, c));
        ui.remove_class(content, "v-unframed");
        ui.toggle_class(content, "v-page", !bare);
        ui.toggle_class(content, "server-page", self.active_page() == "servers");
        ui.toggle_class(content, "v-open", staged);
        shell.top_bar.set_over_world(ui, bare, true);
        if !staged {
            stage::leave(ui);
            stage::beside(ui, (!home).then_some(content));
        }
        // coming to the Store or the Locker (not one of its own pages being built again): its panels slide in
        let entering = staged && !turned && previous.is_none_or(|p| staged_kind(ui, p) != staged_kind(ui, node));
        let rises = !home && from_home && !staged && !self.tour;
        if rises {
            // the panel itself rises out of the place
            ui.set_opacity(content, velo_ui::ui_motion::ENTER_OPACITY);
            ui.set_translate_y(content, 34.0);
            let fade = ui.fade(200.0, content, None, Some(1.0));
            ui.set_interpolator(fade, velo_ui::ui_motion::EASE_OUT);
            let rise = ui.translate(420.0, content, (None, None), (None, Some(0.0)));
            ui.set_interpolator(rise, velo_ui::ui_motion::EASE_OUT);
            let both = ui.parallel(vec![fade, rise]);
            ui.play(both);
        } else if home || staged {
            ui.set_opacity(content, 1.0);
            ui.set_translate_y(content, 0.0);
        }
        // the same page rebuilt (`ScrollKeeper.samePage`): it keeps its scroll position and does not animate in
        let page = self.state.borrow().active_page.clone();
        if page != "home" {
            screens::home::arcade::left_home(ui);
        }
        // the same page built again keeps its scroll position: by its first label (Java), or - for the pages whose
        // title can change between builds (a count, a name) - by being built by the same page function again
        let again = previous.is_some() && {
            let s = self.state.borrow();
            s.current_page_id != 0 && s.current_page_id == s.content_page_id
        } && previous.is_some_and(|p| crate::shell::scroll_keeper::pane_count(ui, p) == crate::shell::scroll_keeper::pane_count(ui, node));
        let rebuilt = turned || again || crate::shell::scroll_keeper::same_page(ui, previous, node);
        {
            let mut s = self.state.borrow_mut();
            s.content_page_id = s.current_page_id;
        }
        let fresh = std::mem::take(&mut self.state.borrow_mut().scroll_fresh);
        // another tab's list starts at its own top
        let scroll = previous.filter(|_| rebuilt).map(|p| if fresh || turned { Vec::new() } else { crate::shell::scroll_keeper::capture(ui, p) });
        self.state.borrow_mut().page_node = Some(node);
        // Home is not kept to fade out inside a panel that rises from nothing: it would blink out and come back moving
        let replaced = rebuilt || rises;
        if previous.is_none() || replaced {
            // `rebuild` frees what was there (a page that is only faded out keeps its parts until then)
            for gone in ui.children(content).into_iter().filter(|c| *c != node) {
                self.release_page(ui, gone);
            }
        }
        match previous {
            None => ui.rebuild(content, &[node]),
            Some(_) if replaced => ui.rebuild(content, &[node]),
            Some(leaving) => {
                ui.set_mouse_transparent(leaving, true);
                ui.set_children(content, &[node, leaving]);
                self.state.borrow_mut().leaving = Some((leaving, None));
                let app = self.clone();
                ui.after_first_frame(move |ui| {
                    if app.state.borrow().leaving.map(|l| l.0) != Some(leaving) {
                        return;
                    }
                    let out = ui.fade(90.0, leaving, None, Some(0.0));
                    let app2 = app.clone();
                    ui.set_on_finished(out, move |ui| {
                        if app2.state.borrow().leaving.map(|l| l.0) == Some(leaving) {
                            app2.release_page(ui, leaving);
                            ui.dispose(leaving);
                            app2.state.borrow_mut().leaving = None;
                        }
                    });
                    app.state.borrow_mut().leaving = Some((leaving, Some(out)));
                    ui.play(out);
                });
            }
        }
        glass::apply_now(ui, node);
        // the old page's views and pictures are garbage now: the next quiet check hands malloc's free pages back
        self.want_trim();
        match scroll {
            _ if entering => crate::shell::motion::panels(ui, node),
            Some(saved) => crate::shell::scroll_keeper::restore(ui, node, saved),
            // the Store and Locker are moved panel by panel, never as a whole; a page inside a rising panel moves with
            // it (a second fade on top left the screen empty for the first frames)
            None if staged || rises => {}
            None => {
                let direction = self.state.borrow().nav_direction;
                crate::shell::motion::page(ui, node, direction);
            }
        }
        self.state.borrow_mut().nav_direction = 0;
        self.state.borrow_mut().leaving_stood = stood;
        self.hold_leaving(ui);
        if let Some(leaving) = self.state.borrow().leaving.map(|l| l.0).filter(|_| entering) {
            carry_name_tag(ui, leaving, node);
        }
    }

    /// Takes the page panel away for a page that brings its own (still not Home: the next page does not rise).
    pub fn unframe(&self, ui: &mut Ui) {
        ui.remove_class(self.content(), "v-page");
        ui.add_class(self.content(), "v-unframed");
    }

    /// The page fading out stays where it stood: the new page's padding and margins would move it for those frames.
    pub fn hold_leaving(&self, ui: &mut Ui) {
        let (leaving, stood) = {
            let s = self.state.borrow();
            (s.leaving.map(|l| l.0), s.leaving_stood)
        };
        let (Some(leaving), Some(was)) = (leaving, stood) else { return };
        ui.layout();
        let now = ui.bounds_in_scene(leaving);
        let (top, left) = (was.y - now.y, was.x - now.x);
        let (right, bottom) = (now.x + now.w - was.x - was.w, now.y + now.h - was.y - was.h);
        let m = ui.margin(leaving);
        ui.set_margin(leaving, (m.top + top, m.right + right, m.bottom + bottom, m.left + left));
    }

    /// Something sits on top of the window's two base layers (backdrop and the launcher): the splash, a dialog drawn in
    /// the window, the update pop-up, setup, a toast. (Java's own pop-ups count the 3D warm-up node too, for 25 s; it is
    /// invisible and takes no clicks, so it does not count here.)
    pub fn covered(&self, ui: &Ui) -> bool {
        let shell = self.shell();
        ui.content_children(shell.layers).into_iter().any(|l| l != shell.backdrop.node() && l != shell.place.node && l != shell.root && !ui.has_class(l, "warm-up-holder"))
    }

    /// Escape: one step back. A dialog or pop-over closes itself first; then the page's own back button; then where a
    /// panel was opened from, else Home. On Home nothing happens.
    fn escape(self: &Rc<Self>, ui: &mut Ui) {
        if self.covered(ui) {
            return;
        }
        let leaving = self.state.borrow().leaving.map(|l| l.0);
        // the last one in the tree is the innermost step
        let mut open = vec![self.shell().root];
        let mut back = None;
        while let Some(node) = open.pop() {
            if !ui.is_visible(node) || Some(node) == leaving {
                continue;
            }
            if ui.has_class(node, "v-escape") {
                back = Some(node);
            }
            open.extend(ui.children(node).into_iter().rev());
        }
        if let Some(back) = back {
            return ui.fire(back);
        }
        let (page, dock) = {
            let s = self.state.borrow();
            (s.active_page.clone(), s.dock_page)
        };
        if page != "home" {
            let to = dock.filter(|d| *d != page).unwrap_or("home");
            self.navigate(ui, to);
        }
    }

    /// What must outlive a page that is about to be freed (the Play card's parts).
    fn release_page(&self, ui: &mut Ui, page: NodeId) {
        if let Some(bar) = self.launch_bar() {
            bar.take_back(ui, page);
        }
    }

    // ---- launch targets and the Play card ----

    pub fn select_first_target(&self) {
        self.state.borrow_mut().pick_home_index(0);
    }

    /// `focusLaunchTarget`: Play now starts this profile.
    pub fn focus_launch_target(self: &Rc<Self>, ui: &mut Ui, instance: &Instance) {
        if self.current_target().is_some_and(|t| t.instance.id == instance.id) {
            return;
        }
        let targets = data::ordered_launch_targets(&self.env);
        if let Some(i) = targets.iter().position(|t| !t.is_server() && t.instance.id == instance.id) {
            self.state.borrow_mut().pick_home_index(i);
            self.refresh_launch_bar(ui);
        }
    }

    pub fn current_target(&self) -> Option<data::Target> {
        let targets = data::ordered_launch_targets(&self.env);
        let mut s = self.state.borrow_mut();
        // The list reorders whenever something is launched (the last launch goes first), a profile is added or deleted:
        // the picked profile stays picked instead of whatever moved into its old place (VELO-188, "switches on its own").
        if !s.home_index_picked {
            if let Some(prev) = s.home_target.as_ref() {
                let same = |t: &data::Target| data::id_of(&t.instance) == data::id_of(&prev.instance) && t.server_address == prev.server_address;
                if let Some(i) = targets.iter().position(same) {
                    s.home_profile_index = i;
                }
            }
        }
        s.home_index_picked = false;
        s.home_profile_index = s.home_profile_index.min(targets.len().saturating_sub(1));
        s.home_target = targets.get(s.home_profile_index).cloned();
        s.home_target.clone()
    }

    pub fn home_profile_index(&self) -> usize {
        self.current_target();
        self.state.borrow().home_profile_index
    }

    pub fn select_target(self: &Rc<Self>, ui: &mut Ui, index: usize) {
        {
            let mut s = self.state.borrow_mut();
            s.pick_home_index(index);
            s.launch_override = None;
        }
        self.refresh_launch_bar(ui);
    }

    pub fn jump_to_home_target(self: &Rc<Self>, ui: &mut Ui, index: usize) {
        self.state.borrow_mut().pick_home_index(index);
        home::show(self, ui);
    }

    /// `currentProfile()`.
    pub fn current_profile(&self) -> Option<Instance> {
        let target = self.state.borrow().home_target.clone();
        match target {
            Some(t) => Some(data::instance(&self.env, data::id_of(&t.instance)).unwrap_or(t.instance)),
            None => data::instances(&self.env).into_iter().next(),
        }
    }

    /// The address Play uses on Home right now (None = title screen).
    pub fn home_server_for(&self, target: &data::Target) -> Option<String> {
        match self.launch_override() {
            Some(o) if o.is_empty() => None,
            Some(o) => Some(o),
            None => target.server_address.clone(),
        }
    }

    pub fn refresh_launch_bar(self: &Rc<Self>, ui: &mut Ui) {
        let Some(bar) = self.launch_bar() else { return };
        let target = self.current_target();
        self.refresh_world(ui);
        self.show_background(ui);
        let quick = home::quick_icons(self, ui);
        bar.set_quick(ui, &quick);
        crate::screens::rust_note::refresh_home(ui, target.as_ref().map(|t| &t.instance));
        let Some(target) = target else {
            bar.set_target(
                ui,
                launch_bar::Target {
                    name: "No profiles yet".into(),
                    meta: "Create one to start playing.".into(),
                    mods: String::new(),
                    play_label: "New profile".into(),
                    can_pick_server: false,
                    version: String::new(),
                },
            );
            bar.set_running(ui, None, None, None, false);
            return;
        };
        let instance = &target.instance;
        let (id, mc) = (data::id_of(instance).to_string(), data::version_of(instance).to_string());
        let signed_in = self.session().is_some();
        let place = match self.home_server_for(&target).filter(|_| signed_in) {
            Some(address) => format!(" Joins {}.", data::server_name_for(&self.env, &address)),
            None => " Opens the title screen.".to_string(),
        };
        let played = home::played(data::last_launched(&data::quick_launch(&self.env), &id).unwrap_or(0));
        let mods = match data::mod_count(&self.env, &id) {
            0 => "Mods and packs".to_string(),
            1 => "1 mod".to_string(),
            n => format!("{n} mods"),
        };
        bar.set_target(
            ui,
            launch_bar::Target {
                name: data::name_of(instance).into(),
                meta: format!("Minecraft {mc}. {played}.{place}"),
                mods,
                play_label: if signed_in { "Play" } else { "Sign in" }.into(),
                can_pick_server: signed_in,
                version: format!("Minecraft {mc}"),
            },
        );
        match running::running().into_iter().find(|r| r.instance.id.as_deref() == Some(id.as_str())) {
            Some(r) => {
                let (stop, kill) = (r.clone(), r.clone());
                bar.set_running(ui, Some(r.started_at_epoch_millis), Some(Rc::new(move |_| stop.stop())), Some(Rc::new(move |_| kill.kill())), r.was_stopped());
            }
            None => bar.set_running(ui, None, None, None, false),
        }
    }

    pub fn relaunch_running(self: &Rc<Self>, ui: &mut Ui, running: Arc<RunningInstance>) {
        let instance = running.instance.clone();
        let server = running.server_address.clone();
        if !running.request_close() {
            running.stop();
        }
        let process = running.process.clone();
        widgets::background(
            ui,
            move || process.wait_timeout(std::time::Duration::from_secs(60)).is_some() || !process.is_alive(),
            move |ui, closed| {
                let app = app();
                if !closed {
                    app.show_placeholder_alert(ui, "Couldn't relaunch", "The game is taking long to close. Close it yourself, then press Play.");
                    return;
                }
                crate::launch::with_bar(&app, ui, instance, server);
            },
        );
    }

    /// `showRunningInstance`: the game's log page.
    pub fn show_running_instance(self: &Rc<Self>, ui: &mut Ui, running: Arc<RunningInstance>) {
        self.set_active_page(ui, "");
        let page = screens::running_instance::build(
            ui,
            running,
            Rc::new(|ui| crate::app::app().navigate(ui, "home")),
            Rc::new(|ui| crate::app::app().refresh_launch_bar(ui)),
        );
        self.set_content(ui, page);
    }

    pub fn show_news_post(self: &Rc<Self>, ui: &mut Ui, post: &Value) {
        screens::news::view::show_news_post(self, ui, post);
    }

    /// `NewsHost.seen(feed)`: the fresh feed is the one the badges count from.
    pub fn set_news_feed(&self, ui: &mut Ui, feed: Value) {
        self.state.borrow_mut().news_feed = Some(feed);
        self.update_news_badge(ui);
    }

    pub fn join_friend_server(self: &Rc<Self>, ui: &mut Ui, address: &str) {
        let Some(profile) = self.current_profile() else { return };
        crate::launch::with_bar(self, ui, profile, Some(address.to_string()));
    }

    // ---- watchers of running games and the party ----

    pub fn watch_running(&self, _ui: &mut Ui, owner: NodeId, f: Rc<dyn Fn(&mut Ui)>) {
        self.state.borrow_mut().running_watchers.push((owner, f));
    }

    pub fn watch_party(&self, owner: NodeId, f: Rc<dyn Fn(&mut Ui)>) {
        self.state.borrow_mut().party_watchers.push((owner, f));
    }

    fn running_changed(self: &Rc<Self>, ui: &mut Ui) {
        let watchers = {
            let mut s = self.state.borrow_mut();
            s.running_watchers.retain(|(n, _)| ui.exists(*n));
            s.running_watchers.clone()
        };
        for (_, f) in watchers {
            f(ui);
        }
        self.refresh_launch_bar(ui);
    }

    fn party_changed(self: &Rc<Self>, ui: &mut Ui) {
        let watchers = {
            let mut s = self.state.borrow_mut();
            s.party_watchers.retain(|(n, _)| ui.exists(*n));
            s.party_watchers.clone()
        };
        for (_, f) in watchers {
            f(ui);
        }
        // Home's lobby only hears of it while it is built
        if self.shell.get().is_some() && self.active_page() != "home" {
            screens::home::party_lobby::offstage(ui);
        }
    }

    // ---- badges, news, updates ----

    pub fn refresh_news(self: &Rc<Self>, ui: &mut Ui, rebuild_home: bool) {
        if self.state.borrow().news_feed.is_none() {
            let cached = self.net.news.cached_feed();
            self.state.borrow_mut().news_feed = cached;
            self.update_news_badge(ui);
        }
        let news = self.net.news.clone();
        widgets::background(
            ui,
            move || news.feed().ok(),
            move |ui, fresh| {
                let Some(fresh) = fresh else { return };
                let app = app();
                let changed = app.state.borrow().news_feed.as_ref() != Some(&fresh);
                app.state.borrow_mut().news_feed = Some(fresh);
                app.update_news_badge(ui);
                if changed && rebuild_home && app.active_page() == "home" {
                    home::show(&app, ui);
                }
            },
        );
    }

    pub fn unread_news(&self) -> usize {
        let seen = data::settings(&self.env).news_seen_at;
        self.news_feed().map_or(0, |f| home::news::unread(&f, seen))
    }

    pub fn update_news_badge(&self, ui: &mut Ui) {
        let Some(shell) = self.shell.get().cloned() else { return };
        shell.nav_rail.set_dot(ui, "news", self.unread_news() > 0);
        shell.nav_rail.set_highlight(ui, "testing", crate::screens::tester::unopened(self));
        self.refresh_notification_dot(ui);
    }

    pub fn refresh_friends_badge(&self, ui: &mut Ui) {
        let Some(shell) = self.shell.get().cloned() else { return };
        shell.nav_rail.set_dot(ui, "friends", self.net.social.badge_count() > 0);
        self.refresh_notification_dot(ui);
    }

    pub fn refresh_notification_dot(&self, ui: &mut Ui) {
        let Some(shell) = self.shell.get().cloned() else { return };
        let social = self.net.social.snapshot().is_some_and(|s| !s.incoming.is_empty() || s.friends.iter().any(|f| f.unread > 0));
        let update = {
            let s = self.state.borrow();
            s.available_update.is_some() || s.background_updating || s.ready_release.is_some()
        };
        let replies = crate::screens::report_questions::unread_replies() > 0;
        shell.top_bar.set_notification_dot(ui, update || social || replies || self.unread_news() > 0);
    }

    /// `availableUpdate = null` (the Settings button's test channel starts a fresh check).
    pub fn clear_available_update(&self) {
        self.state.borrow_mut().available_update = None;
    }

    pub fn available_update(&self) -> Option<Release> {
        self.state.borrow().available_update.clone()
    }

    pub fn launcher_update_ready(&self) -> bool {
        self.state.borrow().launcher_update_ready
    }

    pub fn background_updating(&self) -> bool {
        self.state.borrow().background_updating
    }

    /// `readyRelease`: the launcher update that finished downloading in the background.
    pub fn ready_release(&self) -> Option<Release> {
        self.state.borrow().ready_release.clone()
    }

    /// `bgVersion`, `bgProgress`, `bgStatus` for the bell's download row.
    pub fn background_download(&self) -> (Option<String>, f64, String) {
        let s = self.state.borrow();
        (s.bg_version.clone(), s.bg_progress, s.bg_status.clone())
    }

    pub fn set_background_nodes(&self, nodes: Option<(NodeId, NodeId)>) {
        self.state.borrow_mut().bg_nodes = nodes;
    }

    /// `track` of `backgroundUpdate`: the bell's row follows the download.
    fn set_background_progress(&self, ui: &mut Ui, fraction: f64, status: String) {
        let nodes = {
            let mut s = self.state.borrow_mut();
            s.bg_progress = fraction;
            s.bg_status = status.clone();
            s.bg_nodes
        };
        if let Some((bar, detail)) = nodes.filter(|(bar, _)| ui.exists(*bar)) {
            ui.set_progress(bar, fraction);
            ui.set_text(detail, &status);
        }
    }

    pub fn refresh_coins(&self, ui: &mut Ui) {
        let Some(shell) = self.shell.get().cloned() else { return };
        let known = self.session().is_some() && self.net.store.connected() && self.net.store.balance() >= 0;
        shell.top_bar.set_coins(ui, if known { self.net.store.balance() } else { -1 });
    }

    /// `checkForUpdates`: the start-up and periodic check (the pop-up is `offer_update`, the download `background_update`).
    pub fn check_for_updates(self: &Rc<Self>, ui: &mut Ui) {
        if self.tour {
            return;
        }
        let updater = self.updater.clone();
        widgets::background(
            ui,
            move || velo_system::update_flow::check_for_updates(&updater, false),
            move |ui, checked| {
                let app = app();
                if let Some(problem) = &checked.didnt_install {
                    let folder = app.updater.log_file().parent().map(std::path::Path::to_path_buf);
                    screens::error_dialog::show(ui, "Update didn't install", problem, None, folder);
                }
                app.apply_update_check(ui, &checked);
                if let (Some(policy), Some(release)) = (app.required_update(), checked.available.clone()) {
                    // a hotfix everyone needs: don't wait for the bell
                    screens::update_dialog::show(ui, release, Some(policy.message.unwrap_or_default()));
                } else if let (false, Some(release)) = (checked.background, checked.available.clone()) {
                    app.offer_update(ui, &release);
                }
                if let (true, Some(release)) = (checked.background, checked.available) {
                    app.background_update(ui, release);
                }
            },
        );
    }

    /// What both `checkForUpdates` callers (start-up and Settings) do first: remember the release and policy, redraw the bell.
    pub fn apply_update_check(&self, ui: &mut Ui, checked: &velo_system::update_flow::Checked) {
        {
            let mut s = self.state.borrow_mut();
            s.available_update = checked.available.clone();
            s.required_update = checked.required.clone().filter(|_| checked.available.is_some());
        }
        self.refresh_notification_dot(ui);
    }

    pub fn required_update(&self) -> Option<velo_system::update_service::Policy> {
        self.state.borrow().required_update.clone()
    }

    /// Every new version pops up once per start, not only a dot on the bell.
    fn offer_update(&self, ui: &mut Ui, release: &Release) {
        let automatic = data::settings(&self.env).auto_update && self.updater.packaged();
        if self.background_updating() || self.launcher_update_ready() || automatic || screens::update_popup::is_open() {
            return;
        }
        if self.state.borrow().popup_shown_for.as_deref() == Some(release.version.as_str()) {
            return;
        }
        self.state.borrow_mut().popup_shown_for = Some(release.version.clone());
        let post = screens::update_popup::post_for(self.news_feed().as_ref(), &release.version);
        let actions = screens::update_popup::actions(release, false);
        screens::update_popup::show(
            ui,
            post.as_ref(),
            "UPDATE AVAILABLE",
            &format!("{}  \u{2192}  {}", self.env.app_version, release.version),
            &format!("Velo Client {}", release.version),
            &release.notes,
            "Takes about a minute. Your profiles and settings stay as they are.",
            actions,
        );
    }

    /// `backgroundUpdate`: new mod builds install right away, the new launcher is prepared, then "Restart to update".
    pub fn background_update(&self, ui: &mut Ui, release: Release) {
        {
            let mut s = self.state.borrow_mut();
            if s.background_updating {
                return;
            }
            s.background_updating = true;
            s.bg_version = Some(release.version.clone());
            s.bg_progress = -1.0;
            s.bg_status = "Starting the download...".into();
        }
        self.refresh_notification_dot(ui);
        let updater = self.updater.clone();
        let shown = release.clone();
        let track = std::sync::Mutex::new(ui.handle());
        widgets::background(
            ui,
            move || {
                let progress = |t: &velo_system::update_service::Transfer| {
                    let (fraction, text) = (t.fraction(), velo_system::update_flow::describe(t));
                    track.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| app().set_background_progress(ui, fraction, text));
                };
                velo_system::update_flow::background_update(&updater, &release, &progress)
            },
            move |ui, outcome| {
                use velo_system::update_flow::Background;
                let app = app();
                match outcome {
                    Background::LauncherReady => {
                        {
                            let mut s = app.state.borrow_mut();
                            s.launcher_update_ready = true;
                            s.ready_release = Some(shown.clone());
                        }
                        app.refresh_notification_dot(ui);
                        screens::update_popup::show_ready(ui, &shown);
                    }
                    Background::ModsInstalled => {
                        app.state.borrow_mut().available_update = None;
                        app.refresh_notification_dot(ui);
                        if !screens::update_popup::is_open() {
                            let post = screens::update_popup::post_for(app.news_feed().as_ref(), &shown.version);
                            let got_it = screens::update_popup::Action {
                                label: "Got it",
                                primary: true,
                                run: Rc::new(|ui, h| h.close(ui)),
                            };
                            screens::update_popup::show(
                                ui,
                                post.as_ref(),
                                "INSTALLED",
                                &format!("Velo {}", shown.version),
                                &format!("Velo Client {}", shown.version),
                                &shown.notes,
                                "Already installed - your next game start uses it.",
                                vec![got_it],
                            );
                        }
                    }
                    Background::Nothing => {}
                }
                // the `finally`: whatever happened, the bell goes back to normal
                app.state.borrow_mut().background_updating = false;
                app.refresh_notification_dot(ui);
            },
        );
    }

    // ---- the account ----

    pub fn refresh_account_badge(self: &Rc<Self>, ui: &mut Ui) {
        let Some(shell) = self.shell.get().cloned() else { return };
        let session = self.session();
        let name = session.as_ref().map_or_else(|| "Sign in".to_string(), |s| s.username.clone());
        let plan = match &session {
            Some(_) if self.net.store.is_plus_cached() => "Velo+",
            Some(_) => "",
            None => "Microsoft account",
        };
        let head = match session {
            None => {
                let mark = widgets::badge_image(ui, "velo", 18.0);
                let tile = ui.stack(&[mark]);
                ui.set_style(tile, "-fx-background-color: rgba(255,255,255,0.08); -fx-background-radius: 8;");
                widgets::fixed(ui, tile, 24.0, 24.0);
                tile
            }
            Some(s) => widgets::head(ui, &s.uuid, &s.username, 24.0),
        };
        shell.nav_rail.set_account(ui, head, &name, plan);
        let badges = self.session().map(|_| widgets::badges_image(ui, &widgets::worn_badges(self.net.store.is_plus_cached()), 14.0));
        shell.nav_rail.set_badges(ui, badges);
        self.check_account_skin(ui);
    }

    pub fn check_account_skin(self: &Rc<Self>, _ui: &mut Ui) {
        let Some(shown) = self.session() else { return };
        {
            let mut s = self.state.borrow_mut();
            if s.skin_checked.get(&shown.uuid).is_some_and(|t| t.elapsed().as_secs() < 20) {
                return;
            }
            s.skin_checked.insert(shown.uuid.clone(), Instant::now());
        }
        let skin = self.net.skin.clone();
        std::thread::spawn(move || {
            skin.fetch(&shown);
        });
    }

    fn refresh_for_account_change(self: &Rc<Self>, ui: &mut Ui, had_account: bool) {
        self.refresh_account_badge(ui);
        self.refresh_launch_bar(ui);
        self.refresh_coins(ui);
        if home::refresh_for_account(self, ui, had_account) {
            return;
        }
        self.rerun_current_page(ui);
    }

    fn set_session(&self, session: Option<MinecraftSession>) {
        velo_core::data::velo_paths::set_account(session.as_ref().map(|s| s.uuid.as_str()));
        self.state.borrow_mut().session = session.clone();
        let social = self.net.social.clone();
        // the first contact with the server may block
        std::thread::spawn(move || social.set_session(session));
    }

    pub fn on_signed_in(self: &Rc<Self>, ui: &mut Ui, session: MinecraftSession) {
        let had = self.session().is_some();
        self.net.accounts.save(&session);
        self.set_session(Some(session));
        // a friend's code entered during setup: redeemed once the Velo server session is up
        let store = self.net.store.clone();
        widgets::background(
            ui,
            move || {
                for _ in 0..15 {
                    if store.connected() {
                        break;
                    }
                    std::thread::sleep(std::time::Duration::from_secs(2));
                }
                store.redeem_pending_referral()
            },
            |ui, error| {
                if let Some(error) = error {
                    let layers = app().shell().layers;
                    toasts::show(ui, layers, "check", "#3DDC97", &format!("Friend's code: {error}"));
                }
            },
        );
        self.refresh_for_account_change(ui, had);
    }

    pub fn sign_out(self: &Rc<Self>, ui: &mut Ui) {
        let Some(current) = self.session() else {
            home::show(self, ui);
            return;
        };
        let next = self.net.accounts.remove(&current.uuid);
        self.set_session(next);
        if self.active_page() == "home" {
            self.refresh_for_account_change(ui, true);
        } else {
            self.refresh_account_badge(ui);
            self.refresh_coins(ui);
            home::show(self, ui);
        }
    }

    pub fn switch_account(self: &Rc<Self>, ui: &mut Ui, target: MinecraftSession) {
        let had = self.session().is_some();
        self.net.accounts.switch_to(&target.uuid);
        self.set_session(Some(target));
        self.refresh_for_account_change(ui, had);
    }

    fn attempt_silent_sign_in(self: &Rc<Self>, ui: &mut Ui) {
        let Some(cached) = self.net.accounts.load_cached() else { return };
        velo_core::data::velo_paths::set_account(Some(&cached.uuid));
        let accounts = self.net.accounts.clone();
        widgets::background(
            ui,
            move || velo_net::auth::flow::restore(&accounts),
            move |ui, restored| {
                use velo_net::auth::flow::Restored;
                let app = app();
                match restored {
                    Restored::SignedIn(s) | Restored::Kept(s) => app.on_signed_in(ui, s),
                    Restored::Dead { next: Some(next) } => {
                        app.set_session(Some(next));
                        app.refresh_account_badge(ui);
                    }
                    _ => {}
                }
            },
        );
    }

    /// `beginSignIn`: the player pressed a sign-in button - the browser opens at once.
    pub fn begin_sign_in(self: &Rc<Self>, ui: &mut Ui) {
        screens::account::sign_in::begin(self, ui);
    }

    /// The launcher needs an account for something the player did: the sign-in dialog asks first (one button).
    pub fn ask_sign_in(self: &Rc<Self>, ui: &mut Ui, why: &str) {
        screens::account::sign_in::ask(self, ui, why);
    }

    /// `requireSignedIn`: a session good for a game, refreshed when needed.
    pub fn require_signed_in(self: &Rc<Self>, ui: &mut Ui, action: Rc<dyn Fn(&mut Ui, MinecraftSession)>) {
        let Some(session) = self.session() else {
            self.ask_sign_in(ui, "Sign in to play.");
            return;
        };
        if !session.too_short_for_game() {
            action(ui, session);
            return;
        }
        let accounts = self.net.accounts.clone();
        let kept = session.clone();
        widgets::background(
            ui,
            move || velo_net::auth::flow::refresh_for_game(&session, &accounts),
            move |ui, outcome| {
                use velo_net::auth::flow::ForGame;
                let app = app();
                match outcome {
                    ForGame::Refreshed(fresh) => {
                        app.on_signed_in(ui, fresh.clone());
                        action(ui, fresh);
                    }
                    ForGame::Kept { toast } => {
                        toasts::show(ui, app.content(), "info", "#f7c04a", toast);
                        action(ui, kept);
                    }
                    ForGame::Dead { next } => {
                        let retry = next.is_some();
                        app.set_session(next);
                        if retry {
                            app.require_signed_in(ui, action);
                        } else {
                            app.ask_sign_in(ui, "Your sign-in expired - sign in again.");
                        }
                    }
                }
            },
        );
    }

    pub fn retry_online(self: &Rc<Self>, ui: &mut Ui) {
        widgets::background(ui, connectivity::check_now, |ui, online| {
            let app = app();
            if online && app.session().is_some_and(|s| s.is_access_token_expired()) {
                app.require_signed_in(ui, Rc::new(|_, _| {}));
            }
            if !connectivity::offline() {
                app.rerun_current_page(ui);
            }
        });
    }

    pub fn show_placeholder_alert(&self, ui: &mut Ui, title: &str, message: &str) {
        let mut dialog = crate::screens::dialogs::alert(ui, AlertType::Information);
        dialog.title = title.into();
        dialog.header_text = Some(title.into());
        dialog.content_text = Some(message.into());
        ui.show_alert(self.shell().win, dialog, |_, _| {});
    }

    // ---- idle ----

    fn window_state(&self, ui: &Ui) -> idle::Window {
        let win = self.shell().win;
        idle::Window {
            iconified: ui.window_iconified(win),
            showing: true,
            focused: ui.window_focused(win),
            games_running: !running::running().is_empty(),
        }
    }

    /// `trimWanted = true`.
    pub fn want_trim(&self) {
        if let Some(i) = self.idle.borrow_mut().as_mut() {
            i.want_trim();
        }
    }

    fn idle_action(self: &Rc<Self>, ui: &mut Ui, action: Option<idle::Action>) {
        match action {
            Some(idle::Action::EnterIdle) => {
                self.release_page(ui, self.content());
                ui.rebuild(self.content(), &[]);
                {
                    let mut s = self.state.borrow_mut();
                    s.page_node = None;
                    s.leaving = None;
                }
                res::trim();
                velo_ui::wings3d::trim_caches();
                velo_ui::app::request_gpu_trim();
                std::thread::spawn(velo_system::native_memory::trim);
            }
            Some(idle::Action::LeaveIdle) => self.rerun_current_page(ui),
            Some(idle::Action::Trim) => {
                velo_ui::wings3d::trim_caches();
                velo_ui::app::request_gpu_trim();
                std::thread::spawn(velo_system::native_memory::trim);
            }
            None => {}
        }
    }

    /// Dev (the smoke run): what idle mode does when it starts and ends (a window without a screen can't be minimized).
    pub(crate) fn gate_idle(self: &Rc<Self>, ui: &mut Ui, enter: bool) {
        self.idle_action(ui, Some(if enter { idle::Action::EnterIdle } else { idle::Action::LeaveIdle }));
    }

    fn install_idle_mode(self: &Rc<Self>, ui: &mut Ui) {
        *self.idle.borrow_mut() = Some(idle::IdleMode::new(Instant::now()));
        let win = self.shell().win;
        for property in [WindowProp::Focused, WindowProp::Iconified] {
            let app = self.clone();
            ui.window_listen(win, property, move |ui| {
                let state = app.window_state(ui);
                app.net.social.set_window_active(state.focused && !state.iconified);
                if matches!(property, WindowProp::Focused) && state.focused {
                    app.check_account_skin(ui); // back from the game, where the skin may have changed
                }
                let action = app.idle.borrow_mut().as_mut().and_then(|i| match property {
                    WindowProp::Focused => i.focus_changed(state, Instant::now()),
                    _ => i.window_changed(state, Instant::now()),
                });
                app.idle_action(ui, action);
                app.arm_idle_tick(ui);
            });
        }
        let root = self.shell().layers;
        // `InputEvent.ANY`: every mouse, key and scroll event counts as the player being there
        for kind in [EventType::MousePressed, EventType::MouseReleased, EventType::MouseMoved, EventType::MouseDragged, EventType::KeyPressed, EventType::KeyReleased, EventType::KeyTyped, EventType::Scroll] {
            let app = self.clone();
            ui.add_event_filter(root, kind, move |_, _| {
                if let Some(i) = app.idle.borrow_mut().as_mut() {
                    i.input(Instant::now());
                }
            });
        }
        self.arm_idle_tick(ui);
    }

    /// Java checks once a second; here the check is set for when something can be due (the idle delay or the next quiet
    /// check, every 6 s), so a launcher nobody touches wakes up once in six seconds instead of every second.
    fn arm_idle_tick(self: &Rc<Self>, ui: &mut Ui) {
        thread_local!(static ARMED: std::cell::Cell<u64> = const { std::cell::Cell::new(0) });
        let Some(wake) = self.idle.borrow().as_ref().map(|i| i.next_wake()) else { return };
        let generation = ARMED.with(|a| {
            a.set(a.get() + 1);
            a.get()
        });
        let ms = wake.saturating_duration_since(Instant::now()).as_secs_f64() * 1000.0 + 5.0;
        let app = self.clone();
        widgets::later(ui, ms.max(50.0), move |ui| {
            if ARMED.with(|a| a.get()) != generation {
                return;
            }
            let unused = velo_system::native_memory::unused_bytes();
            let action = app.idle.borrow_mut().as_mut().and_then(|i| i.tick(Instant::now(), unused));
            app.idle_action(ui, action);
            app.arm_idle_tick(ui);
        });
    }
}

/// Which of the pages with floating panels `node` is.
fn staged_kind(ui: &Ui, node: NodeId) -> Option<&'static str> {
    let mut open = vec![node];
    while let Some(node) = open.pop() {
        if let Some(kind) = ["v-store", "v-locker"].into_iter().find(|kind| ui.has_class(node, kind)) {
            return Some(kind);
        }
        open.extend(ui.children(node));
    }
    None
}

/// The title the bar shows for a page (Home and the pages without a row of their own have none).
fn page_name(page: &str) -> &'static str {
    match page {
        "library" => "Profiles",
        "servers" => "Servers",
        "friends" => "Friends",
        "locker" => "Locker",
        "store" => "Store",
        "clips" => "Clips",
        "news" => "News",
        "customize" => "Customize",
        "settings" => "Settings",
        _ => "",
    }
}

/// `warmUp3d`'s invisible holder (kept so the window's layers are the same as Java's; there is no 3D to warm up).
fn warm_up_holder(ui: &mut Ui, layers: NodeId) {
    // a 2x2 box like the SubScene (a Group would measure 0x0)
    let warm = ui.pane(&[]);
    ui.resize(warm, 2.0, 2.0);
    let glow = ui.region();
    ui.set_style(glow, "-fx-background-color: -velo-accent; -fx-effect: dropshadow(gaussian, -velo-accent-glow, 18, 0.4, 0, 0);");
    ui.resize(glow, 2.0, 2.0);
    let holder = ui.pane(&[warm, glow]);
    ui.add_class(holder, "warm-up-holder");
    ui.set_managed(holder, false);
    ui.set_mouse_transparent(holder, true);
    ui.set_opacity(holder, 0.02);
    ui.resize_relocate(holder, 0.0, 0.0, 4.0, 4.0);
    ui.add(layers, holder);
    widgets::later(ui, 25_000.0, move |ui| ui.dispose(holder));
}

/// `SHORTCUT_DOWN` (Cmd on macOS, Ctrl elsewhere), with Shift when asked.
fn shortcut(shift: bool) -> Modifiers {
    let mac = cfg!(target_os = "macos");
    Modifiers { ctrl: !mac, meta: mac, shift, alt: false }
}

/// `startLauncher`: the window and its shell. Returns the splash that goes over it.
pub fn build_shell(app: &Rc<App>, ui: &mut Ui, offscreen: Option<(f64, f64)>) -> Splash {
    let layers = ui.stack(&[]);
    let root = ui.border_pane();
    ui.add_class(root, "root");
    let content = ui.stack(&[]);
    ui.set_padding(content, CONTENT_PADDING);
    // a page bigger than the space is clipped, never laid over the top bar
    widgets::follow_clip(ui, content, 0.0);
    ui.set_min_size(content, 0.0, 0.0);
    ui.set_alignment(content, Pos::TopLeft);

    let title = if app.env.dev { "Velo Client Tester" } else { "Velo Client Launcher" };
    let logo = if app.env.dev { "logo-dev.png" } else { "logo.png" };
    let win = match offscreen {
        Some((w, h)) => ui.offscreen(layers, w, h),
        None => {
            let config = app.env.config();
            let spec = WindowSpec {
                title: title.into(),
                undecorated: true,
                width: 1500.0,
                height: 940.0,
                min_width: MIN_WIDTH,
                min_height: MIN_HEIGHT,
                icon: res::bytes(logo).map(|b| Arc::new(b.to_vec())),
                // Linux taskbars group windows by this: it names the package's own .desktop file
                app_id: if app.env.dev { "velo-client-tester" } else { "velo-client-launcher" }.into(),
                placement: Some(Arc::new(move |screens: &[Bounds]| {
                    window_placement::restore(&config, screens, 1500.0, 940.0, MIN_WIDTH, MIN_HEIGHT)
                })),
                ..Default::default()
            };
            ui.create_window(spec, layers)
        }
    };

    // the sidebar runs the full height on the left; the bar and the page share the column next to it, over Home's world
    let column = ui.border_pane();
    let search = home_search::create(ui, |ui| crate::search::global_entries(ui));
    let top_bar = Rc::new(TopBar::new(
        ui,
        crate::shell::top_bar::Host {
            open_coins: |ui| crate::app::app().toggle(ui, "coins"),
            open_notifications: |ui, anchor| crate::shell::menus::show_notifications(&crate::app::app(), ui, anchor),
            navigate: |ui, page| crate::app::app().open(ui, page),
                toggle: |ui, page| crate::app::app().toggle(ui, page),
        },
        search,
    ));
    ui.set_top(column, Some(top_bar.node));
    ui.set_center(column, Some(content));
    ui.set_min_size(column, 0.0, 0.0);
    let nav_rail = NavRail::new(
        ui,
        crate::shell::nav_rail::Host {
            navigate: |ui, page| crate::app::app().open(ui, page),
            open_account_menu: |ui, anchor| crate::shell::menus::show_account_menu(&crate::app::app(), ui, anchor),
            dock_action: |ui| {
                if let Some(bar) = crate::app::app().launch_bar() {
                    bar.act(ui);
                }
            },
        },
        app.env.dev,
    );
    let world = WorldView::new(ui);
    // the bar lies over the page's bottom edge, only as big as its buttons
    ui.set_pick_on_bounds(nav_rail.node, false);
    ui.set_max_size(nav_rail.node, USE_PREF_SIZE, USE_PREF_SIZE);
    ui.set_child_alignment(nav_rail.node, Pos::BottomCenter);
    ui.set_margin(nav_rail.node, (0.0, 0.0, 20.0, 0.0));
    let center = ui.stack(&[world.node, column, nav_rail.node]);
    ui.set_min_size(center, 0.0, 0.0);
    ui.set_center(root, Some(center));

    let backdrop = Backdrop::new(ui);
    let place = PlaceView::new(ui);
    ui.insert(layers, 0, backdrop.node());
    ui.add(layers, place.node);
    ui.add(layers, root);
    top_bar.set_account_chip(ui, nav_rail.account());
    let shell = Shell { win, root, layers, column, content, backdrop: backdrop.clone(), nav_rail, top_bar, world, place };
    let _ = app.shell.set(shell.clone());
    look_around(ui, &shell);

    // the Play card's parts live in a bar that is never shown itself
    let bar = launch_bar::LaunchBar::new(
        ui,
        launch_bar::Host {
            open_profile_switcher: |ui, anchor| crate::shell::menus::show_profile_switcher(&crate::app::app(), ui, anchor),
            open_profile_options: |ui| {
                // `openProfileOptions`: the profile page, or a new profile when there is none
                let app = crate::app::app();
                match app.current_profile() {
                    Some(instance) => screens::instance::show(&app, ui, &instance),
                    None => screens::instance_edit::create_new(ui),
                }
            },
            play: |ui, trigger, progress, status| crate::launch::play_current(&crate::app::app(), ui, trigger, progress, status),
            open_play_menu: |ui, anchor| crate::shell::menus::show_profile_switcher(&crate::app::app(), ui, anchor),
        },
    );
    let _ = app.launch_bar.set(bar);
    app.refresh_account_badge(ui);

    // the glass tint follows the scene's colours (blue scenes get blue glass)
    backdrop.on_tint(|ui, _| crate::app::app().apply_theme(ui));
    app.apply_backdrop(ui);
    warm_up_holder(ui, layers);
    let logo_image = res::resource(logo, 240.0, 240.0);
    let splash = Splash::new(ui, &app.theme(), logo_image, &format!("v{}", app.env.app_version));
    ui.set_opacity(root, 0.0);
    splash
}

/// The scene's own setup after the shell: theme, motion, keys, the window buttons.
pub fn dress_window(app: &Rc<App>, ui: &mut Ui, splash: NodeId) {
    let shell = app.shell();
    ui.add(shell.layers, splash);
    app.apply_theme(ui);
    ui_motion::install(ui, shell.win);
    velo_ui::render_gate::install(ui, shell.win);
    // easter eggs (2026-11-28): Konami code = backflip + confetti; a party hat on the player's Velo birthday
    velo_ui::skin3d::set_party_hat(crate::easter_eggs::birthday(&app.env));
    crate::easter_eggs::watch_konami(ui, shell.layers, move |ui| {
        screens::home_player::backflip(ui);
        crate::easter_eggs::confetti(ui, shell.layers);
    });
    // the interface sounds (`UiSounds.install` / `preload`)
    let env = &app.env;
    velo_ui::ui_sounds::install(
        ui,
        shell.win,
        velo_core::env::Env {
            app_version: env.app_version.clone(),
            dev: env.dev,
            root: env.root.clone(),
            shared_root: env.shared_root.clone(),
            resources: env.resources.clone(),
            java_home: env.java_home.clone(),
            java_feature: env.java_feature,
        },
    );
    velo_ui::ui_sounds::preload();
    screens::home::arcade::install(app, ui);
    // the window's GL exists from the first frame on: only then can the place be drawn
    ui.after_first_frame(|ui| crate::app::app().apply_backdrop(ui));
    let layers = shell.layers;
    glass::watch(ui, layers, move || Some(layers));
    let a = app.clone();
    ui.add_event_filter(shell.layers, EventType::KeyPressed, move |ui, e| {
        if a.hotbar(ui, e) {
            e.consume();
        }
    });
    // only what nothing else took: a text field, a dialog or the arcade answers first
    let a = app.clone();
    ui.add_accelerator(shell.win, KeyCode::Escape, Modifiers::default(), move |ui| a.escape(ui));
    let a = app.clone();
    ui.add_accelerator(shell.win, KeyCode::K, shortcut(false), move |ui| a.shell().top_bar.open_search(ui));
    // our own window frame: the top bar is the title bar, with minimize / maximize / close on its right
    let chrome = WindowChrome::install(shell.win);
    chrome.drag_with(ui, shell.top_bar.node);
    chrome.resize_with(ui);
    let controls = chrome.controls(ui);
    shell.top_bar.add_window_buttons(ui, controls);
    ui.add_class(shell.layers, "window-frame");
    let layers = shell.layers;
    chrome.on_maximized(ui, move |ui, maximized| ui.set_pseudo_class(layers, "maximized", maximized));
    remember_window(ui, shell.win);
}

thread_local! {
    /// The window's bounds while not maximized, and whether it is maximized now (`WindowChrome.windowedBounds`).
    static WINDOWED: Cell<Option<(Bounds, bool)>> = const { Cell::new(None) };
}

fn remember_window(ui: &mut Ui, win: WindowId) {
    for property in [WindowProp::Size, WindowProp::Position, WindowProp::Maximized] {
        ui.window_listen(win, property, move |ui| {
            let maximized = ui.window_maximized(win);
            if ui.window_iconified(win) {
                return;
            }
            let (at, (w, h)) = (ui.window_position(win), ui.window_size(win));
            let before = WINDOWED.with(Cell::get).map(|(b, _)| b);
            let bounds = match before {
                Some(b) if maximized => b,
                _ => Bounds::new(at.x, at.y, w, h),
            };
            WINDOWED.with(|c| c.set(Some((bounds, maximized))));
        });
    }
}

/// `Application.stop`, first line: `homeArcade.save()`. `main` goes on with the window placement and Instant Play, then [`stop_social`].
pub fn stop() {
    screens::home::arcade::save();
}

/// `Application.stop`, last line: `LauncherSocial.shutdown()` tells the Velo server at once that the launcher went away
/// (friends see it offline immediately). Blocking, so it comes after everything that must not be lost.
pub fn stop_social() {
    let social = APP.with(|a| a.get().map(|app| app.net.social.clone()));
    // a slow or unreachable server must not hold the closing launcher for the request's 15 s (VELO-287): at most 3 s,
    // the session expires on its own otherwise
    let (done, wait) = std::sync::mpsc::channel();
    let worker = std::thread::spawn(move || {
        crate::voice::shutdown();
        if let Some(social) = social {
            social.shutdown();
        }
        let _ = done.send(());
    });
    if wait.recv_timeout(std::time::Duration::from_secs(3)).is_ok() {
        let _ = worker.join();
    }
}

/// `Application.stop`: `WindowPlacement.save(stage, windowChrome)`.
pub fn save_window_placement(config: &std::path::Path) {
    if let Some((bounds, maximized)) = WINDOWED.with(Cell::get) {
        window_placement::save(config, bounds, maximized);
    }
}

/// The application's start, run inside the UI loop.
pub fn start(ui: &mut Ui, boot: Boot) {
    velo_ui::perf::mark("setup_called");
    let app = create(ui, boot, false);
    velo_ui::perf::mark("created");
    begin(&app, ui, None);
    if let Some(out) = velo_system::flags::get("velo.smoke") {
        match velo_system::flags::get("velo.windowScript") {
            Some(file) => crate::gate_c::start_window_script(&app, ui, &file, out.into()),
            None => crate::gate_c::start_smoke(&app, ui, out.into()),
        }
    }
    crate::perf::start(ui);
    crate::perf::start_lag_tour(ui);
    // Dev-only (-Dvelo.tourPopover=<seconds>): opens the profile switcher that long after start, for a screenshot of the dropdown
    if let Some(seconds) = velo_system::flags::get("velo.tourPopover").and_then(|s| s.trim().parse::<f64>().ok()) {
        widgets::later(ui, seconds * 1000.0, |ui| {
            let app = crate::app::app();
            if let Some(bar) = app.launch_bar() {
                crate::shell::menus::show_profile_switcher(&app, ui, bar.play_button());
            }
        });
    }
    if let Some(target) = velo_system::flags::get("velo.autoLaunch").filter(|t| !t.trim().is_empty()) {
        auto_launch(ui, target, 0);
    }
}

/// Dev-only (`-Dvelo.autoLaunch=<profile name or id>`): launches that profile as soon as the account has loaded, exactly
/// like pressing Play.
fn auto_launch(ui: &mut Ui, target: String, attempt: u32) {
    widgets::later(ui, if attempt == 0 { 4000.0 } else { 2000.0 }, move |ui| {
        let app = crate::app::app();
        let found = data::instances(&app.env).into_iter().find(|i| data::id_of(i) == target || data::name_of(i).eq_ignore_ascii_case(&target));
        let Some(instance) = found else {
            velo_system::log::info(format!("Auto-launch: no profile called {target}"));
            return;
        };
        if app.session().is_none() {
            if attempt < 30 {
                auto_launch(ui, target.clone(), attempt + 1);
            } else {
                velo_system::log::info("Auto-launch: not signed in".to_string());
            }
            return;
        }
        velo_system::log::info(format!("Auto-launch: {}", data::name_of(&instance)));
        crate::launch::with_bar(&app, ui, instance, None);
    });
}

/// `startLauncher`: the window with the splash, the first profile, then the rest once the intro has played.
pub fn begin(app: &Rc<App>, ui: &mut Ui, offscreen: Option<(f64, f64)>) {
    velo_ui::perf::mark("begin");
    let splash = build_splash(app, ui, offscreen);
    velo_ui::perf::mark("splash_built");
    // Java makes the profile before it shows the window; here the window (the splash) comes first and the jar copy and the
    // Addons check (a network call) run beside it: Home waits for them below
    let first_start = {
        let (tx, rx) = std::sync::mpsc::channel::<bool>();
        let (env, server) = (app.env.clone(), app.net.server());
        let alert = std::sync::Mutex::new(ui.handle());
        std::thread::spawn(move || {
            let first = startup::ensure_default_profile(&env, server.as_ref(), move |name, why| {
                velo_system::log::info(format!("Fabric API for {name} didn't download: {why}"));
                alert.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| {
                    crate::app::app().show_placeholder_alert(ui, "Fabric API", &format!("Couldn't install Fabric API into {name}: {why}"));
                });
            });
            let _ = tx.send(first);
        });
        Rc::new(rx)
    };
    app_update::started(&app.updater);
    screens::instance::install::init(ui);
    screens::servers::seed_partners(screens::servers::BUILT_IN_PARTNERS);
    if crate::dev() {
        crate::shell::tester_logging::install(ui, app.shell().win);
    }
    let accounts = app.net.accounts.clone();
    app.games.instant_play.watch(move || accounts.load_cached().map(|s| crate::launch::account(&s)));
    let mut intro = splash;
    let a = app.clone();
    let splash = Rc::new(RefCell::new(None::<Splash>));
    let holder = splash.clone();
    intro.intro(ui, move |ui| start_when_profile_ready(&a, ui, &holder, &first_start));
    *splash.borrow_mut() = Some(intro);
}

/// The end of the splash intro: builds Home once the first profile exists (checked again every 25 ms until then).
fn start_when_profile_ready(app: &Rc<App>, ui: &mut Ui, holder: &Rc<RefCell<Option<Splash>>>, profile: &Rc<std::sync::mpsc::Receiver<bool>>) {
    let first_start = match profile.try_recv() {
        Ok(first) => first,
        Err(std::sync::mpsc::TryRecvError::Empty) => {
            let (app, holder, profile) = (app.clone(), holder.clone(), profile.clone());
            widgets::later(ui, 25.0, move |ui| start_when_profile_ready(&app, ui, &holder, &profile));
            return;
        }
        Err(std::sync::mpsc::TryRecvError::Disconnected) => false,
    };
    if let Some(splash) = holder.borrow_mut().take() {
        let node = splash.node;
        let built = screens::launcher_errors::guard_startup(|| finish_startup(app, ui, splash, first_start));
        if let Err(failure) = built {
            // never stuck on the splash: show whatever got built and say what broke
            if ui.exists(node) {
                ui.dispose(node);
            }
            let shell = app.shell();
            ui.set_opacity(shell.root, 1.0);
            screens::launcher_errors::show_report_dialog(ui, failure, true);
        }
    }
}

/// Builds the services and the [`App`].
pub fn create(ui: &mut Ui, boot: Boot, tour: bool) -> Rc<App> {
    let Boot { env, net, updater, instance_lock, safe_graphics: _, cli_launch } = boot;
    let games = Games::new(env.clone(), net.server());
    if let Err(e) = velo_core::data::velo_paths::ensure_directories(&env) {
        velo_system::log::info(format!("Failed to create the Velo Client folders: {e}"));
    }
    let state = State { theme: Some(velo_core::theme::store::load(&env)), active_page: "home".into(), ..Default::default() };
    let app = Rc::new(App {
        env,
        net,
        games,
        updater,
        tour,
        shell: OnceCell::new(),
        launch_bar: OnceCell::new(),
        starting: Default::default(),
        last_quick_play: Default::default(),
        idle: RefCell::new(None),
        periodic: Cell::new(false),
        state: RefCell::new(state),
    });
    let _ = UI_THREAD.set(std::thread::current().id());
    let _ = APP.with(|a| a.set(app.clone()));
    // the single-instance lock lives as long as the process
    std::mem::forget(instance_lock);
    CLI_LAUNCH.with(|c| *c.borrow_mut() = cli_launch);
    install_listeners(&app, ui);
    app
}

thread_local! {
    static CLI_LAUNCH: RefCell<Option<String>> = const { RefCell::new(None) };
}

/// Listeners of the services, handed to the UI thread.
fn install_listeners(app: &Rc<App>, ui: &mut Ui) {
    fn post(ui: &mut Ui, f: fn(&Rc<App>, &mut Ui)) -> impl Fn() + Send + Sync + 'static {
        let handle = std::sync::Mutex::new(ui.handle());
        move || handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| f(&app_of_thread(), ui))
    }
    running::on_change(post(ui, |a, ui| a.running_changed(ui)));
    app.net.store.on_wallet_changed(post(ui, |a, ui| {
        a.refresh_coins(ui);
        // what you own decides which bodywear is shown on the 3D players
        velo_core::data::wear::LISTENERS.run();
    }));
    // only what Velo+ changes on Home: the name tag (badge, Name Style) and a member's own background
    app.net.store.on_plus_change(post(ui, |a, ui| {
        a.apply_backdrop(ui);
        a.refresh_account_badge(ui);
        if a.active_page() == "home" {
            home::refresh_tag(a, ui);
        }
    }));
    let heads = post(ui, |a, ui| a.refresh_account_badge(ui));
    app.net.heads.on_change(move |uuid| {
        let _ = uuid;
        heads();
    });
    let party = post(ui, |a, ui| a.party_changed(ui));
    app.net.social.add_party_listener(move |_| party());
    let social = post(ui, |a, ui| a.refresh_friends_badge(ui));
    app.net.social.add_listener(move |_| social());
    screens::social_events::install(app, ui);
    if !app.tour {
        crate::voice::start(app.net.social.clone(), velo_core::paths::Layout::new(app.env.root.clone()).config());
    }
}

fn app_of_thread() -> Rc<App> {
    crate::app::app()
}

fn build_splash(app: &Rc<App>, ui: &mut Ui, offscreen: Option<(f64, f64)>) -> Splash {
    let splash = build_shell(app, ui, offscreen);
    dress_window(app, ui, splash.node);
    splash
}

/// The very first launcher start: only the short setup, no sale / Advent pop-ups on top (they come from the next start).
pub static FIRST_SESSION: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);

/// The rest of startup, once the splash is on screen: builds Home, reveals it, then everything that needs it.
fn finish_startup(app: &Rc<App>, ui: &mut Ui, splash: Splash, first_start: bool) {
    // Java's top bar has loaded the saved news feed before Home is built: its news card needs it
    if let Some(feed) = app.net.news.cached_feed() {
        app.set_news_feed(ui, feed);
    }
    home::show(app, ui);
    app.start_page_services(ui);
    let shell = app.shell();
    let node = splash.node;
    splash.reveal(ui, shell.root, shell.column, move |ui| ui.dispose(node));
    crate::perf::home_built();
    // `logStartup`: the opening sound plays with the first frame of the window
    ui.after_first_frame(|_| velo_ui::ui_sounds::startup());
    if first_start {
        FIRST_SESSION.store(true, std::sync::atomic::Ordering::Relaxed);
        screens::onboarding::offer(ui);
    }
    // no menu-style questions at start any more: Velo's menus are the default, switchable in Settings > Velo screens
    // screens.json from an older build: cleaned up now, not only when the Customize page is opened (VELO-202)
    screens::customize_file::migrate_at_start(&app.env);
    app.install_idle_mode(ui);
    install_relaunchers(app, ui);
    let handle = std::sync::Mutex::new(ui.handle());
    velo_system::single_instance::on_launch(move |request| {
        handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| crate::launch::from_command_line(&crate::app::app(), ui, &request));
    });
    let handle = std::sync::Mutex::new(ui.handle());
    velo_system::single_instance::on_activate(move || {
        handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(|ui| {
            let win = crate::app::app().shell().win;
            ui.set_iconified(win, false);
        });
    });
    if let Some(request) = CLI_LAUNCH.with(|c| c.borrow_mut().take()) {
        crate::launch::from_command_line(app, ui, &request);
    }
    velo_system::instant_play::install_exit_hook();
    startup::refresh_profiles_later(app.env.clone(), app.games.server.clone());
    if let Some(report) = velo_system::native_crash::offer(&app.env) {
        screens::bug_report::show(ui, Some(&report.title), Some(report.context), None);
    }
    // B on Home: the emote wheel
    screens::home_player::install(app, ui);
    if !app.tour {
        screens::launcher_errors::install(ui);
        screens::report_questions::watch(ui);
        // Ctrl+Shift+B: report a bug from anywhere
        ui.add_accelerator(shell.win, KeyCode::B, shortcut(true), |ui| {
            screens::bug_report::show(ui, None, None, None)
        });
    }
    install_token_refresher(app, ui);
    app.attempt_silent_sign_in(ui);
}

/// `LauncherSocial.setTokenRefresher` in `startLauncher`: the launcher stays open for days and the 24 h Minecraft token
/// runs out (or Mojang refuses it) - the social connection swaps it for a fresh one instead of staying dead.
fn install_token_refresher(app: &Rc<App>, ui: &mut Ui) {
    let accounts = app.net.accounts.clone();
    rust_mode::set_other_accounts(move || {
        // the engine can't refresh a token while it runs, so stale ones are refreshed here
        let all = accounts.load_all_accounts().into_iter();
        let fresh = all.filter_map(|session| {
            if !session.too_short_for_game() {
                return Some(session);
            }
            let fresh = velo_net::auth::flow::refresh(&session).ok()?;
            accounts.update(&fresh);
            Some(fresh)
        });
        fresh.map(|s| crate::launch::account(&s).session).collect()
    });
    let accounts = app.net.accounts.clone();
    let handle = std::sync::Mutex::new(ui.handle());
    app.net.social.set_token_refresher(move |expired| match velo_net::auth::flow::refresh(expired) {
        Ok(fresh) => {
            accounts.save(&fresh);
            let shown = fresh.clone();
            handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |_| {
                let app = crate::app::app();
                let mut state = app.state.borrow_mut();
                if state.session.as_ref().is_some_and(|s| s.uuid == shown.uuid) {
                    state.session = Some(shown);
                }
            });
            Some(fresh)
        }
        Err(e) => {
            velo_core::log::info(format!("Velo social: token refresh failed: {e}"));
            None
        }
    });
}

fn install_relaunchers(app: &Rc<App>, ui: &mut Ui) {
    let message: velo_net::party::mod_fix::MessageFn = {
        let handle = std::sync::Mutex::new(ui.handle());
        Arc::new(move |title: String, text: String| {
            handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| crate::app::app().show_placeholder_alert(ui, &title, &text));
        })
    };
    let launch = |ui: &mut Ui| {
        let handle = std::sync::Mutex::new(ui.handle());
        move |instance: Instance, server: Option<String>| {
            handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| crate::launch::with_bar(&crate::app::app(), ui, instance, server));
        }
    };
    app.net.mod_fix.start(Arc::new(launch(ui)), message.clone());
    let world = launch(ui);
    app.net.world_relaunch.start(Arc::new(move |instance| world(instance, None)), message);
}

impl App {
    /// What `buildTopBar` starts: news, coins, the update checks and the badges.
    pub fn start_page_services(self: &Rc<Self>, ui: &mut Ui) {
        self.refresh_news(ui, false);
        self.refresh_coins(ui);
        self.check_for_updates(ui);
        if !self.periodic.replace(true) && !self.tour {
            let app = self.clone();
            let every = 3.0 * 3_600_000.0;
            let timer = ui.timeline(vec![KeyFrame::new(every, vec![]).with_action(move |ui| {
                if !app.launcher_update_ready() {
                    app.check_for_updates(ui);
                }
            })]);
            ui.set_cycle_count(timer, INDEFINITE);
            ui.play(timer);
        }
        self.refresh_friends_badge(ui);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// `app()` lives on the UI thread: on any other it panics with the thread's name (the 2026-12-01 owner crash).
    #[test]
    fn app_off_the_ui_thread_names_the_thread() {
        let previous = std::panic::take_hook();
        std::panic::set_hook(Box::new(|_| {}));
        let result = std::thread::Builder::new().name("velo-test-background".into()).spawn(|| drop(app())).unwrap().join();
        std::panic::set_hook(previous);
        let payload = result.expect_err("app() must panic here");
        let message = payload.downcast_ref::<String>().cloned().or_else(|| payload.downcast_ref::<&str>().map(|s| s.to_string())).unwrap_or_default();
        assert!(message.contains("velo-test-background"), "{message}");
        assert!(!on_ui_thread());
    }
}

/// Dragging on empty space turns the camera around you on every page, as on Home (whose stage, like the Locker's,
/// does it itself: a node with its own mouse handlers is not empty space).
fn look_around(ui: &mut Ui, shell: &Shell) {
    let frame = [shell.layers, shell.root, shell.column];
    let scenery = [shell.place.node, shell.backdrop.node()];
    let last: Rc<Cell<Option<(f64, f64)>>> = Rc::default();
    let from = last.clone();
    ui.add_event_handler(shell.layers, EventType::MousePressed, move |ui, e| {
        let mut at = Some(e.target);
        let mut empty = e.button == MouseButton::Primary;
        while let Some(node) = at.filter(|n| empty && !frame.contains(n) && !scenery.contains(n)) {
            empty = ui.is_bare(node);
            at = ui.parent(node);
        }
        from.set(empty.then_some((e.scene_x, e.scene_y)));
    });
    let place = shell.place.clone();
    ui.add_event_handler(shell.layers, EventType::MouseDragged, move |ui, e| {
        let Some((x, y)) = last.get() else { return };
        last.set(Some((e.scene_x, e.scene_y)));
        place.orbit_by(ui, e.scene_x - x, e.scene_y - y);
    });
}
