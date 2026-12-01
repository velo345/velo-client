//! Small pieces the social / store / news screens share: `ui/BackButton`, `ui/Confirm`, `CosmeticUi.spinner` /
//! `coin` / `priceChip`, `NewsApi`-style async calls and the section labels.

use crate::app::app;
use crate::{res, widgets};
use std::rc::Rc;
use velo_ui::prelude::*;
use velo_ui::value::Paint;

/// `BackButton.create(where, onBack)`: the round back arrow at the top of detail pages.
pub fn back_button(ui: &mut Ui, place: &str, on_back: Option<Rc<dyn Fn(&mut Ui)>>) -> NodeId {
    let arrow = ui.svg_path("M7.4 0.6 L8.8 2 L4.8 6 H16 V8 H4.8 L8.8 12 L7.4 13.4 L0.8 7 Z");
    ui.add_class(arrow, "back-arrow");
    let button = ui.button("");
    ui.set_graphic(button, Some(arrow));
    ui.add_class(button, "back-icon-button");
    let tip = if place.trim().is_empty() { "Back".to_string() } else { format!("Back to {place}") };
    ui.install_tooltip(button, Tooltip::new(&tip).show_delay(300));
    if let Some(back) = on_back {
        ui.on_action(button, move |ui, _| back(ui));
    }
    button
}

/// `Confirm.ask(owner, title, message)`: a styled yes/no question; `on_yes` runs when "OK" was picked (Java returns it).
pub fn confirm(ui: &mut Ui, title: &str, message: &str, on_yes: impl FnOnce(&mut Ui) + 'static) {
    let mut dialog = crate::screens::dialogs::alert(ui, AlertType::Confirmation);
    dialog.title = title.into();
    dialog.header_text = Some(title.into());
    dialog.content_text = Some(message.into());
    ui.show_alert(app().shell().win, dialog, move |ui, result| {
        if result.is_some_and(|b| b == ButtonType::ok()) {
            on_yes(ui);
        }
    });
}

/// An information / error `Alert` with its OK button.
pub fn inform(ui: &mut Ui, kind: AlertType, title: &str, header: Option<&str>, message: &str) {
    let mut dialog = crate::screens::dialogs::alert(ui, kind);
    dialog.title = title.into();
    dialog.header_text = header.map(str::to_string);
    dialog.content_text = Some(message.into());
    ui.show_alert(app().shell().win, dialog, |_, _| {});
}

/// `NewsView.run(call, onOk, onError)`: the call on its own thread, the answer on the UI thread.
pub fn run<T: Send + 'static>(
    ui: &mut Ui,
    call: impl FnOnce() -> Result<T, String> + Send + 'static,
    on_ok: impl FnOnce(&mut Ui, T) + 'static,
    on_error: impl FnOnce(&mut Ui, String) + 'static,
) {
    widgets::background(ui, call, move |ui, result| match result {
        Ok(value) => on_ok(ui, value),
        Err(message) => on_error(ui, if message.is_empty() { "Something went wrong".to_string() } else { message }),
    });
}

/// `CosmeticUi.spinner(size)`: a small spinning arc for "loading", running only while it is on screen.
pub fn spinner(ui: &mut Ui, size: f64) -> NodeId {
    let arc = ui.shape(Geometry::Arc { cx: 0.0, cy: 0.0, rx: size / 2.0, ry: size / 2.0, start: 0.0, length: 270.0, kind: ArcType::Open });
    ui.set_shape_fill(arc, Some(Paint::Color(Rgba::TRANSPARENT)));
    ui.set_stroke(arc, Some(Paint::Color(Rgba::web("#ffffff99"))));
    ui.set_stroke_width(arc, (size / 9.0).max(2.0));
    ui.set_stroke_line_cap(arc, LineCap::Round);
    let spin = ui.rotate_transition(900.0, arc, None, None, Some(360.0));
    ui.set_interpolator(spin, Interpolator::Linear);
    ui.set_cycle_count(spin, INDEFINITE);
    let holder = ui.stack(&[arc]);
    widgets::fixed(ui, holder, size + 4.0, size + 4.0);
    ui.listen(holder, Prop::Scene, move |ui, h| {
        if ui.window_of(h).is_some() {
            ui.play(spin);
        } else {
            ui.stop_animation(spin);
        }
    });
    ui.set_mouse_transparent(holder, true);
    holder
}

/// `CosmeticUi.coin(size)`: the Velo Coin, the one coin art everywhere.
pub fn coin(ui: &mut Ui, size: f64) -> NodeId {
    let view = coin_image(ui, size);
    let coin = ui.stack(&[view]);
    widgets::fixed(ui, coin, size, size);
    coin
}

pub fn coin_image(ui: &mut Ui, size: f64) -> NodeId {
    // decoded at twice the shown size (it's 96 px) so small coins stay crisp on scaled screens
    let decode = (size * 2.0).min(96.0);
    let view = ui.image_view(res::resource("velo-coin.png", decode, decode));
    ui.set_fit_width(view, size);
    ui.set_fit_height(view, size);
    ui.set_smooth(view, true);
    view
}

/// `CosmeticUi.priceChip(coins, owned)`: "<coin> 250", or a green "Owned" chip.
pub fn price_chip(ui: &mut Ui, coins: i64, owned: bool) -> NodeId {
    if owned {
        return widgets::label(ui, "Owned", &["chip", "chip-owned"]);
    }
    let amount = widgets::label(ui, &coins.to_string(), &["chip-amount"]);
    let coin = coin(ui, 15.0);
    let chip = ui.hbox(6.0, &[coin, amount]);
    ui.set_alignment(chip, Pos::CenterLeft);
    ui.add_class(chip, "chip");
    chip
}

/// `CosmeticUi.badge(text, extraClass)`.
pub fn chip_badge(ui: &mut Ui, text: &str, extra: Option<&str>) -> NodeId {
    let badge = widgets::label(ui, text, &["chip"]);
    if let Some(extra) = extra {
        ui.add_class(badge, extra);
    }
    badge
}

/// `CosmeticUi.stage(width, height)`: the lit stage a cape stands on.
pub fn stage(ui: &mut Ui, width: f64, height: f64) -> NodeId {
    let stage = ui.stack(&[]);
    ui.add_class(stage, "cape-stage");
    widgets::fixed(ui, stage, width, height);
    stage
}

/// A page's small upper-case section label (`NewsView.sectionLabel`).
pub fn section_label(ui: &mut Ui, text: &str) -> NodeId {
    widgets::label(ui, &text.to_uppercase(), &["news-section-label"])
}

/// `NewsUi.openUrl`: only http(s) links, opened by the system.
pub fn open_url(url: Option<&str>) {
    if let Some(url) = url.filter(|u| (u.starts_with("http://") || u.starts_with("https://")) && u.len() > 8) {
        widgets::open_external(url);
    }
}

/// `UiMotion.stagger(parent, maxItems)` (the gate takes its pictures after the motion, so it is off there).
pub fn stagger(ui: &mut Ui, parent: NodeId, max_items: usize) {
    if !app().tour {
        velo_ui::ui_motion::stagger_children(ui, parent, max_items);
    }
}

/// One cell of a long grid, built when its turn comes (see [`fill`]).
pub type GridCell = Box<dyn FnOnce(&mut Ui) -> Option<NodeId>>;

struct FillJob {
    parent: NodeId,
    began: std::time::Instant,
    added: usize,
    stagger: usize,
    cells: std::collections::VecDeque<GridCell>,
}

thread_local! {
    static FILLS: std::cell::RefCell<std::collections::VecDeque<FillJob>> = const { std::cell::RefCell::new(std::collections::VecDeque::new()) };
    /// When this pulse's building began (cleared by a task that runs in the next pulse): every grid built in one pulse
    /// shares one budget.
    static FILL_PULSE: std::cell::Cell<Option<std::time::Instant>> = const { std::cell::Cell::new(None) };
    static FILL_PUMPING: std::cell::Cell<bool> = const { std::cell::Cell::new(false) };
    /// Grids queued in this pulse: they go before older ones (a page being left builds last, if it still exists).
    static FILL_FRESH: std::cell::Cell<usize> = const { std::cell::Cell::new(0) };
}

/// UI work a page build may spend on grid cells in the pulse of the click, and per later pulse.
const FILL_FIRST_MS: u128 = 10;
const FILL_STEP_MS: u128 = 6;

/// Fills `parent` with `cells` and staggers the first `stagger` in (`stagger_children`, 25 ms apart). In a window the
/// cells are built over several pulses: as many as fit in about 10 ms of the click's pulse (shared by every grid of the
/// page, in page order), the rest 6 ms a pulse after. Each cell still comes in at its own stagger moment, so the grid
/// looks the same as when it was built at once - the Store's 46 cloak cards cost one 200 ms pulse before. The
/// headless gate builds everything at once (pictures compared with Java).
pub fn fill(ui: &mut Ui, parent: NodeId, cells: Vec<GridCell>, stagger: usize) {
    if app().tour {
        for cell in cells {
            if let Some(node) = cell(ui) {
                ui.add(parent, node);
            }
        }
        self::stagger(ui, parent, stagger);
        return;
    }
    let pulse = FILL_PULSE.with(|p| match p.get() {
        Some(t) => t,
        None => {
            let now = std::time::Instant::now();
            p.set(Some(now));
            ui.run_later(|_| {
                FILL_PULSE.with(|p| p.set(None));
                FILL_FRESH.with(|f| f.set(0));
            });
            now
        }
    });
    let mut job = FillJob { parent, began: std::time::Instant::now(), added: 0, stagger, cells: cells.into() };
    // the first cell of every grid now, so no section starts empty
    while job.added == 0 || pulse.elapsed().as_millis() < FILL_FIRST_MS {
        if !fill_one(ui, &mut job) {
            return;
        }
    }
    let at = FILL_FRESH.with(|f| f.replace(f.get() + 1));
    FILLS.with(|f| {
        let mut f = f.borrow_mut();
        let at = at.min(f.len());
        f.insert(at, job);
    });
    if !FILL_PUMPING.with(|p| p.replace(true)) {
        ui.run_later(fill_pump);
    }
}

/// Builds the next cell of `job`; false when it has none left.
fn fill_one(ui: &mut Ui, job: &mut FillJob) -> bool {
    loop {
        let Some(cell) = job.cells.pop_front() else { return false };
        if let Some(node) = cell(ui) {
            ui.add(job.parent, node);
            if job.added < job.stagger && !app().tour {
                let late = job.began.elapsed().as_secs_f64() * 1000.0;
                velo_ui::ui_motion::stagger_child(ui, node, 25.0 * job.added as f64 - late);
            }
            job.added += 1;
            return true;
        }
    }
}

fn fill_pump(ui: &mut Ui) {
    let start = std::time::Instant::now();
    loop {
        let Some(mut job) = FILLS.with(|f| f.borrow_mut().pop_front()) else {
            FILL_PUMPING.with(|p| p.set(false));
            return;
        };
        if !ui.exists(job.parent) {
            continue;
        }
        let mut more = true;
        while more && start.elapsed().as_millis() < FILL_STEP_MS {
            more = fill_one(ui, &mut job);
        }
        if more {
            FILLS.with(|f| f.borrow_mut().push_front(job));
            ui.run_later(fill_pump);
            return;
        }
    }
}

/// A `ScrollPane` that fits its content's width (the way most pages wrap their column).
pub fn page_scroll(ui: &mut Ui, content: NodeId) -> NodeId {
    let scroll = ui.scroll_pane(Some(content));
    ui.set_fit_to_width(scroll, true);
    ui.add_class(scroll, "scroll-pane");
    scroll
}

/// `ScrollKeeper.setAll(parent, content)`: replaces the children, keeping the scroll positions.
pub fn keep_scroll_set(ui: &mut Ui, parent: NodeId, content: NodeId) {
    crate::shell::scroll_keeper::set_all(ui, parent, content);
}
