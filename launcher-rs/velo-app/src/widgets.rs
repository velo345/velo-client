//! Small pieces many screens use: classed labels, background work, `BuiltinIcons`, `Heads` / `PlayerHeadView`,
//! `NameTag` and the instance / server icons.

use crate::app::app;
use crate::{data, res};
use velo_core::instance::{builtin_icons, Instance};
use velo_ui::image::Image;
use velo_ui::prelude::*;

/// `new Label(text)` with style classes.
pub fn label(ui: &mut Ui, text: &str, classes: &[&str]) -> NodeId {
    let l = ui.label(text);
    ui.add_classes(l, classes);
    l
}

pub fn region(ui: &mut Ui, classes: &[&str]) -> NodeId {
    let r = ui.region();
    ui.add_classes(r, classes);
    r
}

/// A `Region` that takes the free space of an HBox.
pub fn hspacer(ui: &mut Ui) -> NodeId {
    let r = ui.region();
    ui.set_hgrow(r, Priority::Always);
    r
}

pub fn vspacer(ui: &mut Ui) -> NodeId {
    let r = ui.region();
    ui.set_vgrow(r, Priority::Always);
    r
}

pub fn button(ui: &mut Ui, text: &str, classes: &[&str]) -> NodeId {
    let b = ui.button(text);
    ui.add_classes(b, classes);
    b
}

pub fn tooltip(ui: &mut Ui, node: NodeId, text: &str) {
    ui.install_tooltip(node, Tooltip::new(text));
}

pub fn fixed(ui: &mut Ui, node: NodeId, w: f64, h: f64) {
    ui.set_min_size(node, w, h);
    ui.set_pref_size(node, w, h);
    ui.set_max_size(node, w, h);
}

/// A rounded-rectangle clip (`setArcWidth` / `setArcHeight` are diameters).
pub fn round_clip(ui: &mut Ui, node: NodeId, w: f64, h: f64, arc: f64) {
    let r = ui.rectangle(w, h);
    ui.set_arc(r, arc, arc);
    ui.set_clip(node, Some(r));
}

/// A clip that follows the node's own size (the Java bindings of width / height).
pub fn follow_clip(ui: &mut Ui, node: NodeId, arc: f64) {
    let r = ui.rectangle(0.0, 0.0);
    if arc > 0.0 {
        ui.set_arc(r, arc, arc);
    }
    ui.set_clip(node, Some(r));
    let size = move |ui: &mut Ui, n: NodeId| {
        let (w, h) = (ui.width(n), ui.height(n));
        ui.set_shape_size(r, w, h);
    };
    ui.listen(node, Prop::Width, size);
    ui.listen(node, Prop::Height, size);
}

type Done = Box<dyn FnOnce(&mut Ui, Box<dyn std::any::Any>)>;

thread_local! {
    static WAITING: std::cell::RefCell<(u64, std::collections::HashMap<u64, Done>)> = Default::default();
}

/// `supplyAsync(work).thenAccept(r -> Platform.runLater(done))`. `done` stays on the UI thread, so it may hold
/// screen state.
pub fn background<T: Send + 'static>(ui: &mut Ui, work: impl FnOnce() -> T + Send + 'static, done: impl FnOnce(&mut Ui, T) + 'static) {
    let id = wait_for(done);
    let mut handle = ui.handle();
    // named, so a panic in `work` says where it came from (and the launcher knows it isn't the UI thread)
    std::thread::Builder::new()
        .name("velo-background".into())
        .spawn(move || {
            let result = work();
            handle.run_later(move |ui| deliver(ui, id, result));
        })
        .expect("couldn't start a background thread");
}

fn wait_for<T: Send + 'static>(done: impl FnOnce(&mut Ui, T) + 'static) -> u64 {
    WAITING.with(|w| {
        let mut w = w.borrow_mut();
        w.0 += 1;
        let id = w.0;
        let done: Done = Box::new(move |ui, result| {
            if let Ok(result) = result.downcast::<T>() {
                done(ui, *result);
            }
        });
        w.1.insert(id, done);
        id
    })
}

fn deliver<T: Send + 'static>(ui: &mut Ui, id: u64, result: T) {
    if let Some(done) = WAITING.with(|w| w.borrow_mut().1.remove(&id)) {
        done(ui, Box::new(result));
    }
}

type ArtJob = Box<dyn FnOnce() + Send>;

/// [`background`] for the pictures of a page (decoding, drawing stills): all on one thread, in the order asked, so a grid of fifty
/// fills in top to bottom without fifty threads fighting for the cores, and what the thread keeps for itself (the aura atlas) is
/// loaded once. The UI thread never waits for it.
pub fn art_task<T: Send + 'static>(ui: &mut Ui, work: impl FnOnce() -> T + Send + 'static, done: impl FnOnce(&mut Ui, T) + 'static) {
    static QUEUE: Queue = std::sync::OnceLock::new();
    queued(&QUEUE, "velo-art", ui, work, done);
}

/// [`art_task`] with a thread of its own for what is read out of the mod jars, so a list shows before its jars are open.
pub fn jar_task<T: Send + 'static>(ui: &mut Ui, work: impl FnOnce() -> T + Send + 'static, done: impl FnOnce(&mut Ui, T) + 'static) {
    static QUEUE: Queue = std::sync::OnceLock::new();
    queued(&QUEUE, "velo-jars", ui, work, done);
}

/// The Doctor's checks, one profile after the other: each reads every jar of its profile.
pub fn doctor_task<T: Send + 'static>(ui: &mut Ui, work: impl FnOnce() -> T + Send + 'static, done: impl FnOnce(&mut Ui, T) + 'static) {
    static QUEUE: Queue = std::sync::OnceLock::new();
    queued(&QUEUE, "velo-doctor", ui, work, done);
}

type Queue = std::sync::OnceLock<std::sync::Mutex<std::sync::mpsc::Sender<ArtJob>>>;

fn queued<T: Send + 'static>(queue: &'static Queue, name: &str, ui: &mut Ui, work: impl FnOnce() -> T + Send + 'static, done: impl FnOnce(&mut Ui, T) + 'static) {
    let id = wait_for(done);
    let mut handle = ui.handle();
    let queue = queue.get_or_init(|| {
        let (tx, rx) = std::sync::mpsc::channel::<ArtJob>();
        let _ = std::thread::Builder::new().name(name.into()).spawn(move || rx.into_iter().for_each(|job| job()));
        std::sync::Mutex::new(tx)
    });
    let job: ArtJob = Box::new(move || {
        let result = work();
        handle.run_later(move |ui| deliver(ui, id, result));
    });
    if let Ok(q) = queue.lock() {
        let _ = q.send(job);
    }
}

/// Runs `action` once after `ms` (a `PauseTransition` with `setOnFinished`).
pub fn later(ui: &mut Ui, ms: f64, action: impl Fn(&mut Ui) + 'static) -> AnimationId {
    let pause = ui.pause_transition(ms);
    ui.set_on_finished(pause, action);
    ui.play(pause);
    pause
}

/// `BuiltinIcons.render(id, size, accentStart, accentEnd)`.
pub fn builtin_icon(ui: &mut Ui, id: &str, size: f64, start: Rgba, end: Rgba) -> NodeId {
    let tile = ui.stack(&[]);
    fixed(ui, tile, size, size);
    ui.set_padding(tile, size * 0.16);
    let rgb = {
        let b = start.bytes();
        (i32::from(b[0]) << 16) | (i32::from(b[1]) << 8) | i32::from(b[2])
    };
    // a (nearly) white accent made the white glyph vanish on its own tile
    let light = builtin_icons::is_light(rgb);
    let css = |c: Rgba| {
        let b = c.bytes();
        format!("rgba({},{},{},{:.3})", b[0], b[1], b[2], c.a)
    };
    let fill = if light {
        "#FFFFFF;".to_string()
    } else {
        format!("linear-gradient(to bottom right, {}, {});", css(start), css(end))
    };
    ui.set_style(tile, &format!("-fx-background-radius: {}; -fx-background-color: {fill}", size * 0.22));
    let path = format!("icons/{}.png", builtin_icons::resolve(id));
    let mut glyph = res::resource(&path, size * 0.68, size * 0.68);
    if light {
        glyph = glyph.and_then(|g| blackened(&g));
    }
    let view = ui.image_view(glyph);
    ui.set_child_alignment(view, Pos::Center);
    ui.add(tile, view);
    tile
}

/// The same glyph in black (its alpha kept).
fn blackened(source: &Image) -> Option<Image> {
    let pixels: Vec<u32> = source.argb_pixels().into_iter().map(|p| p & 0xFF00_0000).collect();
    Image::from_argb(source.width() as usize, source.height() as usize, &pixels)
}

pub fn accent_color() -> Rgba {
    argb(app().theme().accent_start)
}

pub fn argb(v: i32) -> Rgba {
    let u = v as u32;
    Rgba::rgb((u >> 16) as u8, (u >> 8) as u8, u as u8).with_alpha(f64::from(u >> 24) / 255.0)
}

/// `renderInstanceIcon(instance, size)`.
pub fn instance_icon(ui: &mut Ui, instance: &Instance, size: f64) -> NodeId {
    let kind = instance.icon.as_ref().and_then(|i| i.kind.as_deref()).unwrap_or("BUILTIN");
    if kind == "CUSTOM" {
        let file = velo_core::instance::paths::icon_file(&app().env, data::id_of(instance));
        if file.exists() {
            let view = ui.image_view(res::file(&file, size, size));
            let wrapper = ui.stack(&[view]);
            ui.set_pref_size(wrapper, size, size);
            ui.add_class(wrapper, "instance-icon-custom");
            return wrapper;
        }
    }
    let id = instance.icon.as_ref().filter(|_| kind == "BUILTIN").and_then(|i| i.value.clone()).unwrap_or_else(|| builtin_icons::DEFAULT.into());
    // no icon of its own: the picture of its version
    if builtin_icons::resolve(&id) == builtin_icons::DEFAULT {
        if let Some(picture) = crate::screens::version_art::square(ui, data::version_of(instance), size) {
            return picture;
        }
    }
    let accent = accent_color();
    let darker = Rgba { r: accent.r * 0.7, g: accent.g * 0.7, b: accent.b * 0.7, a: accent.a };
    builtin_icon(ui, &id, size, accent, darker)
}

/// The server list's icon before a real favicon arrives.
pub fn fallback_server_icon() -> Option<Image> {
    res::resource("logo.png", 36.0, 36.0)
}

/// `ServerFaviconCache.loadInto`: the fallback at once, the server's own favicon when its ping answers.
pub fn load_favicon(ui: &mut Ui, view: NodeId, host: &str, port: i32) {
    thread_local! {
        static ICONS: std::cell::RefCell<std::collections::HashMap<String, Image>> = Default::default();
    }
    let key = format!("{host}:{port}");
    if let Some(icon) = ICONS.with(|c| c.borrow().get(&key).cloned()) {
        ui.set_image(view, Some(icon));
        return;
    }
    ui.set_image(view, fallback_server_icon());
    let (host, port) = (host.to_string(), u16::try_from(port).unwrap_or(25565));
    background(
        ui,
        move || velo_net::net::pinger::ping(&host, port).ok().and_then(|r| r.favicon_png_base64),
        move |ui, favicon| {
            let Some(image) = favicon.and_then(|b| decode_base64(&b)).and_then(|b| Image::from_bytes(&b)) else { return };
            ICONS.with(|c| c.borrow_mut().insert(key, image.clone()));
            ui.set_image(view, Some(image));
        },
    );
}

pub fn decode_base64(text: &str) -> Option<Vec<u8>> {
    let mut out = Vec::with_capacity(text.len() * 3 / 4);
    let (mut bits, mut count) = (0u32, 0);
    for c in text.bytes() {
        let v = match c {
            b'A'..=b'Z' => c - b'A',
            b'a'..=b'z' => c - b'a' + 26,
            b'0'..=b'9' => c - b'0' + 52,
            b'+' => 62,
            b'/' => 63,
            b'=' => break,
            b'\r' | b'\n' => continue,
            _ => return None,
        };
        bits = (bits << 6) | u32::from(v);
        count += 6;
        if count >= 8 {
            count -= 8;
            out.push((bits >> count) as u8);
        }
    }
    Some(out)
}

/// `Heads.head(uuid, name, size)`: the initial until the skin is there, then the face with its hat layer.
pub fn head(ui: &mut Ui, uuid: &str, name: &str, size: f64) -> NodeId {
    let holder = ui.stack(&[]);
    fixed(ui, holder, size, size);
    let initial: String = name.chars().next().map_or_else(|| "?".into(), |c| c.to_uppercase().collect());
    let initial = ui.label(&initial);
    ui.set_text_fill(initial, Rgba::WHITE);
    ui.set_font(initial, FontSpec::new("Geist", size * 0.45).weight(700));
    ui.set_style(holder, &format!("-fx-background-color: rgba(255,255,255,0.12); -fx-background-radius: {};", size / 5.0));
    ui.add(holder, initial);
    if !uuid.is_empty() {
        // a head seen before is there from the first frame: rebuilding a list never flashes the letter
        let key = uuid.to_string();
        let seen = SKINS.with(|c| c.borrow().get(&key).cloned());
        if let Some(face) = seen.as_ref().and_then(|png| head_view(ui, png, size)) {
            ui.set_style(holder, "");
            ui.rebuild(holder, &[face]);
        }
        let promise = app().net.heads.skin(uuid);
        background(
            ui,
            move || promise.wait(),
            move |ui, skin| {
                let Some(png) = skin else { return };
                let png: std::rc::Rc<[u8]> = png.to_vec().into();
                let old = SKINS.with(|c| c.borrow_mut().insert(key, png.clone()));
                if !ui.exists(holder) || old.is_some_and(|old| old == png && seen.is_some()) {
                    return;
                }
                if let Some(face) = head_view(ui, &png, size) {
                    ui.set_style(holder, "");
                    ui.rebuild(holder, &[face]);
                }
            },
        );
    }
    holder
}

thread_local! {
    static SKINS: std::cell::RefCell<std::collections::HashMap<String, std::rc::Rc<[u8]>>> = std::cell::RefCell::default();
}

/// `PlayerHeadView.build(skinPng, size)`.
pub fn head_view(ui: &mut Ui, png: &[u8], size: f64) -> Option<NodeId> {
    let skin = Image::from_bytes(png)?;
    let (w, h) = (skin.width() as usize, skin.height() as usize);
    if w < 64 || h < 16 {
        return None;
    }
    let source = skin.argb_pixels();
    let pixels = size.round() as usize;
    let mut out = vec![0u32; pixels * pixels];
    let mut blit = |u: usize, v: usize, skip_transparent: bool| {
        let scale = pixels as f64 / 8.0;
        for dy in 0..pixels {
            let sy = v + ((dy as f64 / scale) as usize).min(7);
            for dx in 0..pixels {
                let sx = u + ((dx as f64 / scale) as usize).min(7);
                let color = source[sy * w + sx];
                if skip_transparent && (color >> 24) < 13 {
                    continue;
                }
                out[dy * pixels + dx] = color;
            }
        }
    };
    blit(8, 8, false);
    let hat_transparent = (8..16).any(|y| (40..48).any(|x| (source[y * w + x] >> 24) < 128));
    if h > 32 || hat_transparent {
        blit(40, 8, true);
    }
    let view = ui.image_view(Image::from_argb(pixels, pixels, &out));
    ui.set_smooth(view, false);
    let pane = ui.stack(&[view]);
    fixed(ui, pane, size, size);
    Some(pane)
}

/// The one or two badges that go beside the own name.
pub fn worn_badges(plus: bool) -> Vec<&'static str> {
    velo_core::data::badges::worn(&app().env, plus)
}

/// Badges side by side, as they stand in front of a name.
pub fn badges_image(ui: &mut Ui, badges: &[&str], height: f64) -> NodeId {
    // the Velo+ badge already carries the logo: never show it twice
    let plus = badges.contains(&"plus");
    let images: Vec<NodeId> = badges.iter().filter(|b| !(plus && **b == "velo")).map(|b| badge_image(ui, b, height)).collect();
    let row = ui.hbox((height / 5.0).round(), &images);
    ui.set_alignment(row, Pos::Center);
    ui.set_min_width(row, USE_PREF_SIZE);
    row
}

/// Saves the worn badges. The older one-badge files follow the first of them, for whatever still reads those.
pub fn wear_badges(list: &[&str]) {
    use velo_core::data::badges;
    let env = app().env.clone();
    let Some(&first) = list.first() else { return };
    let staff = badges::STAFF.contains(&first);
    badges::creator_set_use(&env, first == "creator");
    badges::og_set_use(&env, first == "og");
    badges::partner_set_use(&env, badges::PARTNERS.into_iter().find(|p| *p == first));
    if staff || first == "velo" || first == "plus" {
        badges::staff_set_show(&env, staff);
    }
    if list.contains(&"plus") {
        badges::plus_set(&env, true);
    } else if first == "velo" {
        badges::plus_set(&env, false);
    }
    badges::set_worn(&env, list);
}

/// Puts `badge` into the first slot (`on`) or takes it off, keeping the other one.
pub fn switch_badge(badge: &'static str, on: bool, plus: bool) {
    let mut list = worn_badges(plus);
    list.retain(|b| *b != badge);
    if on {
        list.insert(0, badge);
        list.truncate(velo_core::data::badges::MAX_WORN);
    } else if list.is_empty() {
        list.push("velo");
    }
    wear_badges(&list);
}

pub fn badge_image(ui: &mut Ui, badge: &str, height: f64) -> NodeId {
    // one sign per badge, square; only Velo+ (logo and plus) is wider
    let ratio = if badge == "plus" { 1.5 } else { 1.0 };
    let image = res::resource(&format!("badges/{badge}.png"), (height * ratio * 2.0).round(), (height * 2.0).round());
    let view = ui.image_view(image);
    ui.set_fit_height(view, height);
    ui.set_fit_width(view, height * ratio);
    ui.set_smooth(view, true);
    view
}

/// `NameTag`: badges and name above a player. A styled Velo+ name (`NamePreview`) is not ported yet: plain text.
pub fn name_tag(ui: &mut Ui, name: &str, badges: &[&str]) -> NodeId {
    let badge = badges_image(ui, badges, 18.0);
    let plain = label(ui, name, &["name-tag-plain"]);
    let tag = ui.hbox(7.0, &[badge, plain]);
    ui.set_alignment(tag, Pos::Center);
    ui.set_padding(tag, (4.0, 12.0, 4.0, 8.0));
    ui.add_class(tag, "name-tag");
    ui.set_max_size(tag, USE_PREF_SIZE, USE_PREF_SIZE);
    ui.set_mouse_transparent(tag, true);
    tag
}

/// A popover row: icon, bold title, muted line (`playMenuRow`).
pub fn menu_row(ui: &mut Ui, icon: NodeId, title: &str, subtitle: &str, action: impl Fn(&mut Ui) + 'static) -> NodeId {
    let name = label(ui, title, &["t-strong"]);
    let meta = label(ui, subtitle, &["t-muted"]);
    let text = ui.vbox(2.0, &[name, meta]);
    let row = ui.hbox(12.0, &[icon, text]);
    ui.set_alignment(row, Pos::CenterLeft);
    ui.add_class(row, "popover-row");
    ui.on_mouse_clicked(row, move |ui, _| action(ui));
    row
}

/// Opens a web page or folder with the system's program.
pub fn open_external(target: &str) {
    if let Err(e) = velo_system::open::open(target) {
        velo_system::log::info(format!("Couldn't open {target}: {e}"));
    }
}

/// Keep the page heading paired with the same symbol as its sidebar entry.
pub fn page_heading(ui: &mut Ui, text: &str, icon: &str) -> NodeId {
    let heading = label(ui, text, &["page-title"]);
    let glyph = velo_ui::icons::icon(ui, icon, 19.0, Rgba::WHITE);
    ui.set_style(glyph, "-fx-background-color: -velo-accent; -fx-background-radius: 9; -fx-padding: 7;");
    ui.set_graphic(heading, Some(glyph));
    heading
}
