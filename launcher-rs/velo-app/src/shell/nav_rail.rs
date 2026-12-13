//! `ui/glass/NavRail`: the 72 px frosted column with the logo, the pages as icons, Settings and the account head.

use crate::{res, widgets};
use std::cell::RefCell;
use std::rc::Rc;
use velo_ui::glass::glass;
use velo_ui::prelude::*;
use velo_ui::ui_motion;

const WIDTH: f64 = 72.0;

/// `NavRail.Host`.
pub struct Host {
    pub navigate: fn(&mut Ui, &str),
    pub open_account_menu: fn(&mut Ui, NodeId),
}

struct State {
    buttons: Vec<(&'static str, NodeId, NodeId, NodeId)>, // id, button, icon, its dark copy on the ink layer
    dots: Vec<(&'static str, NodeId)>,
    active: String,
    selection_move: Option<AnimationId>,
    tip_in: Option<AnimationId>,
}

pub struct NavRail {
    pub node: NodeId,
    bar: NodeId,
    selection: NodeId,
    /// dark copies of every icon over the rail, clipped to the white pill: the pill inverts exactly what it covers (VELO-298)
    ink: NodeId,
    ink_clip: NodeId,
    tip: NodeId,
    avatar: NodeId,
    account: NodeId,
    state: RefCell<State>,
}

struct Layout {
    bar: NodeId,
    tip: NodeId,
}

impl Custom for Layout {
    fn layout_children(&self, ui: &mut Ui, id: NodeId) {
        let h = ui.height(id);
        ui.resize_relocate(self.bar, 0.0, 0.0, WIDTH, h);
        ui.autosize(self.tip);
    }
}

impl NavRail {
    pub fn new(ui: &mut Ui, host: Host, tester: bool) -> Rc<NavRail> {
        let host = Rc::new(host);
        let bar = ui.vbox(6.0, &[]);
        let selection = ui.region();
        let ink = ui.pane(&[]);
        let ink_clip = ui.rectangle(0.0, 0.0);
        let tip = ui.label("");
        let avatar = ui.stack(&[]);
        let account = ui.button("");
        let node = ui.custom("NavRail", Layout { bar, tip }, &[]);
        ui.add_class(node, "nav-rail");
        ui.set_min_width(node, WIDTH);
        ui.set_pref_width(node, WIDTH);
        ui.set_max_width(node, WIDTH);
        ui.set_pick_on_bounds(node, false);
        ui.set_view_order(node, -10.0);

        let rail = Rc::new(NavRail {
            node,
            bar,
            selection,
            ink,
            ink_clip,
            tip,
            avatar,
            account,
            state: RefCell::new(State { buttons: Vec::new(), dots: Vec::new(), active: String::new(), selection_move: None, tip_in: None }),
        });

        ui.add_class(bar, "nav-bar");
        ui.set_alignment(bar, Pos::TopCenter);
        ui.set_padding(bar, (18.0, 10.0, 14.0, 10.0));
        let logo = ui.image_view(res::resource("logo.png", 40.0, 40.0));
        let logo_box = ui.stack(&[logo]);
        ui.set_padding(logo_box, (0.0, 0.0, 14.0, 0.0));
        let h = host.clone();
        ui.on_mouse_clicked(logo_box, move |ui, _| (h.navigate)(ui, "home"));
        ui.set_style(logo_box, "-fx-cursor: hand;");
        ui.add(bar, logo_box);
        ui.add_class(selection, "nav-selection");
        ui.set_managed(selection, false);
        ui.set_mouse_transparent(selection, true);
        ui.set_opacity(selection, 0.0);
        ui.add(bar, selection);

        let top = [
            ("home", "Home", "home"),
            ("library", "Profiles", "layers"),
            ("locker", "Locker", "hanger"),
            ("store", "Store", "store"),
            ("friends", "Friends", "friends"),
            ("servers", "Servers", "server"),
            ("news", "News", "news"),
            ("clips", "Clips", "clips"),
        ];
        for (id, name, icon) in top {
            let item = rail.item(ui, id, name, icon, &host);
            ui.add(bar, item);
        }
        if tester {
            let item = rail.item(ui, "testing", "Testing", "bug", &host);
            ui.add(bar, item);
        }
        let fill = widgets::vspacer(ui);
        ui.add(bar, fill);
        let item = rail.item(ui, "customize", "Customize", "palette", &host);
        ui.add(bar, item);
        let item = rail.item(ui, "settings", "Settings", "settings", &host);
        ui.add(bar, item);

        ui.set_min_size(avatar, 32.0, 32.0);
        ui.set_max_size(avatar, 32.0, 32.0);
        widgets::round_clip(ui, avatar, 32.0, 32.0, 16.0);
        ui.set_graphic(account, Some(avatar));
        ui.set_classes(account, &["button", "nav-account"]);
        let h = host.clone();
        ui.on_action(account, move |ui, _| (h.open_account_menu)(ui, account));
        rail.hover_tip(ui, account, "Account");
        ui.set_margin(account, (6.0, 0.0, 0.0, 0.0));
        ui.add(bar, account);
        // last in the rail, so it draws over the icons; it never takes the mouse
        ui.set_managed(ink, false);
        ui.set_mouse_transparent(ink, true);
        ui.set_arc(ink_clip, 32.0, 32.0);
        ui.set_clip(ink, Some(ink_clip));
        ui.set_opacity(ink, 0.0);
        ui.add(bar, ink);

        ui.add_class(tip, "nav-tip");
        ui.set_managed(tip, false);
        ui.set_mouse_transparent(tip, true);
        ui.set_visible(tip, false);
        ui.add_all(node, &[bar, tip]);
        let r = rail.clone();
        ui.listen(node, Prop::Height, move |ui, _| r.move_selection(ui, false));
        glass::install(ui, bar, 24.0);
        rail
    }

    fn item(self: &Rc<Self>, ui: &mut Ui, id: &'static str, name: &'static str, icon: &str, host: &Rc<Host>) -> NodeId {
        let button = ui.button("");
        let glyph = icons::icon(ui, icon, 22.0, Rgba::web("#F4EFEE"));
        let dark = icons::icon(ui, icon, 22.0, Rgba::web("#1A0A10"));
        ui.set_managed(dark, false);
        ui.add(self.ink, dark);
        ui.set_graphic(button, Some(glyph));
        ui.set_classes(button, &["button", "nav-item", "no-motion"]);
        let (h, rail) = (host.clone(), self.clone());
        ui.on_action(button, move |ui, _| {
            rail.hide_tip(ui);
            (h.navigate)(ui, id);
        });
        self.hover_tip(ui, button, name);
        let dot = widgets::region(ui, &["nav-dot"]);
        ui.set_mouse_transparent(dot, true);
        ui.set_visible(dot, false);
        ui.set_min_size(dot, 9.0, 9.0);
        ui.set_max_size(dot, 9.0, 9.0);
        {
            let mut s = self.state.borrow_mut();
            s.buttons.push((id, button, glyph, dark));
            s.dots.push((id, dot));
        }
        let holder = ui.stack(&[button, dot]);
        ui.set_child_alignment(dot, Pos::TopRight);
        ui.set_margin(dot, (7.0, 7.0, 0.0, 0.0));
        ui.set_max_size(holder, USE_PREF_SIZE, USE_PREF_SIZE);
        holder
    }

    /// The account button at the bottom.
    pub fn account(&self) -> NodeId {
        self.account
    }

    /// A page's button in the rail (the launcher tour lights it up).
    pub fn item_node(&self, id: &str) -> Option<NodeId> {
        self.state.borrow().buttons.iter().find(|b| b.0 == id).map(|b| b.1)
    }

    fn hover_tip(self: &Rc<Self>, ui: &mut Ui, node: NodeId, text: &'static str) {
        let rail = self.clone();
        ui.on_mouse_entered(node, move |ui, _| rail.show_tip(ui, node, text));
        let rail = self.clone();
        ui.on_mouse_exited(node, move |ui, _| rail.hide_tip(ui));
    }

    fn show_tip(&self, ui: &mut Ui, anchor: NodeId, text: &str) {
        ui.set_text(self.tip, text);
        ui.apply_css(self.tip);
        ui.autosize(self.tip);
        let a = ui.bounds_in_scene(anchor);
        let top = ui.scene_to_local(self.node, a.x, a.y);
        let y = top.y + (a.h - ui.height(self.tip)) / 2.0;
        ui.relocate(self.tip, WIDTH + 10.0, y);
        if let Some(old) = self.state.borrow_mut().tip_in.take() {
            ui.dispose_animation(old);
        }
        ui.set_visible(self.tip, true);
        ui.set_opacity(self.tip, 0.0);
        ui.set_translate_x(self.tip, -6.0);
        let fade = ui.fade(120.0, self.tip, None, Some(1.0));
        let slide = ui.translate(160.0, self.tip, (None, None), (Some(0.0), None));
        ui.set_interpolator(slide, ui_motion::EASE_OUT);
        let both = ui.parallel(vec![fade, slide]);
        ui.set_delay(both, 60.0);
        ui.play(both);
        self.state.borrow_mut().tip_in = Some(both);
    }

    fn hide_tip(&self, ui: &mut Ui) {
        if let Some(old) = self.state.borrow_mut().tip_in.take() {
            ui.dispose_animation(old);
        }
        ui.set_visible(self.tip, false);
    }

    /// Highlights the page's icon (the white pill glides there); other ids fade it out.
    pub fn set_active(self: &Rc<Self>, ui: &mut Ui, page: &str) {
        let buttons = {
            let mut s = self.state.borrow_mut();
            s.active = page.to_string();
            s.buttons.clone()
        };
        let attached = ui.window_of(self.node).is_some();
        for (id, button, _, _) in buttons {
            let on = id == page;
            ui.toggle_class(button, "nav-item-active", on);
            ui.set_opacity(button, if on { 1.0 } else { 0.72 });
        }
        self.move_selection(ui, true);
        if !attached || ui.height(self.bar) == 0.0 {
            let rail = self.clone();
            ui.run_later(move |ui| rail.move_selection(ui, false));
        }
    }

    /// The ink layer covers the rail with each dark icon exactly over its light one.
    fn place_ink(&self, ui: &mut Ui) {
        let (w, h) = (ui.width(self.bar), ui.height(self.bar));
        ui.resize_relocate(self.ink, 0.0, 0.0, w, h);
        let buttons = self.state.borrow().buttons.clone();
        for (_, _, glyph, dark) in buttons {
            let b = ui.bounds_in_scene(glyph);
            let at = ui.scene_to_local(self.ink, b.x, b.y);
            ui.resize_relocate(dark, at.x, at.y, b.w, b.h);
        }
    }

    /// The ink's clip takes the pill's place, size and stretch.
    fn sync_clip(ui: &mut Ui, selection: NodeId, clip: NodeId) {
        let (x, y) = (ui.layout_x(selection), ui.layout_y(selection));
        let (w, h) = (ui.width(selection), ui.height(selection));
        ui.set_shape_size(clip, w, h);
        ui.set_layout_x(clip, x);
        ui.set_layout_y(clip, y);
        ui.set_scale_y(clip, ui.scale_y(selection));
    }

    fn move_selection(&self, ui: &mut Ui, animate: bool) {
        let target = {
            let mut s = self.state.borrow_mut();
            if let Some(old) = s.selection_move.take() {
                ui.dispose_animation(old);
            }
            s.buttons.iter().find(|b| b.0 == s.active).map(|b| b.1)
        };
        let Some(target) = target.filter(|t| ui.height(*t) > 0.0 && ui.parent(*t).is_some()) else {
            self.fade(ui, 0.0);
            return;
        };
        let a = ui.bounds_in_scene(target);
        let at = ui.scene_to_local(self.bar, a.x, a.y);
        // the button is scaled 1:1 here, so its scene size is its own size
        ui.resize(self.selection, a.w, a.h);
        ui.set_layout_x(self.selection, at.x);
        self.place_ink(ui);
        let (s, clip) = (self.selection, self.ink_clip);
        if !animate || ui.opacity(self.selection) < 0.01 {
            ui.set_layout_y(self.selection, at.y);
            Self::sync_clip(ui, s, clip);
            self.fade(ui, 1.0);
            return;
        }
        Self::sync_clip(ui, s, clip);
        let distance = (at.y - ui.layout_y(self.selection)).abs();
        // the pill's y and stretch, each moving the ink's clip along in the same frame
        let y = Target::Double(
            Rc::new(move |ui: &mut Ui, v: f64| {
                ui.set_layout_y(s, v);
                Self::sync_clip(ui, s, clip);
            }),
            Rc::new(move |ui: &Ui| ui.layout_y(s)),
        );
        let stretch = || {
            Target::Double(
                Rc::new(move |ui: &mut Ui, v: f64| {
                    ui.set_scale_y(s, v);
                    Self::sync_clip(ui, s, clip);
                }),
                Rc::new(move |ui: &Ui| ui.scale_y(s)),
            )
        };
        let frames = vec![
            KeyFrame::new(130.0, vec![KeyValue::eased(stretch(), 1.0 + (distance / 700.0).min(0.2), ui_motion::EASE_OUT)]),
            KeyFrame::new(
                320.0,
                vec![KeyValue::eased(y, at.y, ui_motion::back_out_soft()), KeyValue::eased(stretch(), 1.0, Interpolator::EaseOut)],
            ),
        ];
        let glide = ui.timeline(frames);
        ui.play(glide);
        self.state.borrow_mut().selection_move = Some(glide);
        self.fade(ui, 1.0);
    }

    fn fade(&self, ui: &mut Ui, to: f64) {
        for node in [self.selection, self.ink] {
            let fade = ui.fade(160.0, node, None, Some(to));
            ui.play(fade);
        }
    }

    /// A small accent dot on a page's icon (unread news, friend requests).
    pub fn set_dot(&self, ui: &mut Ui, page: &str, show: bool) {
        let dot = self.state.borrow().dots.iter().find(|(i, _)| *i == page).map(|d| d.1);
        if let Some(dot) = dot {
            ui.set_visible(dot, show);
        }
    }

    pub fn set_account(&self, ui: &mut Ui, head: NodeId) {
        ui.rebuild(self.avatar, &[head]);
    }
}
