//! Offline check of the eased wheel scrolling: a ScrollPane over 3000 px, three wheel notches 16 ms apart, then the
//! content offset every pulse (should rise smoothly to the same place the old instant steps reached), and a touchpad
//! (precise) delta moving the content by exactly its pixels.   usage: scroll_glide_probe
use velo_ui::event::Modifiers;
use velo_ui::prelude::*;

fn main() {
    let mut ui = Ui::new();
    let content = ui.rectangle(300.0, 3000.0);
    let pane = ui.scroll_pane(Some(content));
    ui.set_pref_size(pane, 400.0, 600.0);
    let root = ui.stack(&[pane]);
    let win = ui.offscreen(root, 400.0, 600.0);
    ui.pointer_moved(win, Some((200.0, 300.0)));
    let offset = |ui: &Ui| ui.vvalue(pane) * (3000.0 - 600.0);
    let started = std::time::Instant::now();
    let mut last = 0.0;
    let mut worst_step: f64 = 0.0;
    for frame in 0..24 {
        if frame < 3 {
            ui.pointer_scroll(win, 0.0, -40.0, Modifiers::default());
        }
        ui.pulse(None);
        let y = offset(&ui);
        worst_step = worst_step.max(y - last);
        println!("{:6.1} ms  offset {:7.2} px  (+{:.2})", started.elapsed().as_secs_f64() * 1000.0, y, y - last);
        last = y;
        std::thread::sleep(std::time::Duration::from_millis(16));
    }
    // three instant JavaFX steps: 3 * 40 * range / content height
    println!("wheel target {:.2} px (instant steps: {:.2}), largest per-frame step {:.2} px", last, 3.0 * 40.0 * 2400.0 / 3000.0, worst_step);
    let before = offset(&ui);
    ui.pointer_scroll_with(win, 0.0, -25.0, Modifiers::default(), true);
    ui.pulse(None);
    println!("touchpad -25 px moved the content {:.2} px at once", offset(&ui) - before);
}
