//! The Voice Chat card of the settings page. It edits the shared voice settings the game reads live
//! (`config/voice.json`, keys in launcher-rs/VOICE_SETTINGS.md) and the launcher's own voice (`launcher-voice.json`).

use super::parts::choice;
use super::settings::{card, row};
use crate::voice::{self, MicTest, VoiceConfig};
use crate::widgets;
use serde_json::{json, Value};
use std::cell::RefCell;
use std::rc::Rc;
use velo_ui::prelude::*;

const SYSTEM_DEFAULT: &str = "System default";

fn shared_file() -> std::path::PathBuf {
    crate::app::app().env.config().join("voice.json")
}

/// The settings as they are: the game's file first, then what only the launcher's own file says.
fn current() -> serde_json::Map<String, Value> {
    let read = |name: &str| {
        std::fs::read_to_string(crate::app::app().env.config().join(name))
            .ok()
            .and_then(|t| serde_json::from_str::<Value>(&t).ok())
            .and_then(|v| v.as_object().cloned())
            .unwrap_or_default()
    };
    let mut all = read("launcher-voice.json");
    all.extend(read("voice.json"));
    all
}

/// Saves one key to the game's file and to the launcher's own voice.
fn set(key: &'static str, value: Value) {
    let v = value.clone();
    voice::patch_file(&shared_file(), move |o| {
        o.insert(key.into(), v);
    });
    if let Some(engine) = voice::engine() {
        engine.update(move |c: &mut VoiceConfig| c.apply_key(key, &value));
    }
}

fn flag(o: &serde_json::Map<String, Value>, key: &str, default: bool) -> bool {
    o.get(key).and_then(Value::as_bool).unwrap_or(default)
}

fn number(o: &serde_json::Map<String, Value>, key: &str, default: f64) -> f64 {
    o.get(key).and_then(Value::as_f64).unwrap_or(default)
}

fn switch(ui: &mut Ui, on: bool, key: &'static str) -> NodeId {
    crate::screens::parts::toggle(ui, on, move |_, on| set(key, json!(on)))
}

/// A slider that saves 250 ms after the last move (the files are written once, not for every pixel).
fn slider(ui: &mut Ui, min: f64, max: f64, value: f64, shown: fn(f64) -> String, key: &'static str, width: f64) -> (NodeId, NodeId) {
    let s = ui.slider(min, max, value);
    ui.set_pref_width(s, width);
    ui.set_min_width(s, width);
    let number = widgets::label(ui, &shown(value), &["t-mono"]);
    ui.set_min_width(number, 52.0);
    ui.set_alignment(number, Pos::CenterRight);
    let pause = ui.pause_transition(250.0);
    ui.set_on_finished(pause, move |ui| {
        if ui.exists(s) {
            set(key, json!(ui.slider_value(s)));
        }
    });
    ui.listen(s, Prop::Value, move |ui, s| {
        let v = ui.slider_value(s);
        ui.set_text(number, &shown(v));
        ui.play_from_start(pause);
    });
    (s, number)
}

fn percent(v: f64) -> String {
    format!("{}%", (v * 100.0).round() as i32)
}

fn decibel(v: f64) -> String {
    format!("{} dB", v.round() as i32)
}

fn device_combo(ui: &mut Ui, input: bool, saved: Option<String>) -> NodeId {
    let combo = ui.combo_box(&[SYSTEM_DEFAULT]);
    ui.set_pref_width(combo, 210.0);
    ui.set_min_width(combo, 0.0);
    let shown = saved.clone().unwrap_or_else(|| SYSTEM_DEFAULT.into());
    ui.set_combo_value(combo, &shown);
    // listing devices can take a moment (ALSA): off the UI thread
    widgets::background(
        ui,
        move || if input { voice::input_devices() } else { voice::output_devices() },
        move |ui, names: Vec<String>| {
            if !ui.exists(combo) {
                return;
            }
            let mut items: Vec<&str> = vec![SYSTEM_DEFAULT];
            items.extend(names.iter().map(String::as_str));
            // a device that is unplugged right now stays listed, so the choice isn't lost by looking at the page
            if let Some(s) = saved.as_deref().filter(|s| !names.iter().any(|n| n == s)) {
                items.push(s);
            }
            ui.set_items(combo, &items);
            ui.set_combo_value(combo, &shown);
        },
    );
    ui.on_action(combo, move |ui, _| {
        let Some(v) = ui.combo_value(combo) else { return };
        let pick = if &*v == SYSTEM_DEFAULT { String::new() } else { v.to_string() };
        set(if input { "inputDevice" } else { "outputDevice" }, json!(pick));
    });
    combo
}

pub fn voice_card(ui: &mut Ui) -> NodeId {
    let boxed = card(ui, "Voice chat");
    let o = current();

    let on = switch(ui, flag(&o, "enabled", true), "enabled");
    row(ui, boxed, "Voice chat", Some("Join a party and you're in voice - in the launcher and in the game"), None, &[on]);

    let input = device_combo(ui, true, o.get("inputDevice").and_then(Value::as_str).filter(|s| !s.is_empty()).map(str::to_string));
    let input = choice(ui, "Input device", input);
    row(ui, boxed, "Input device", Some("Your microphone"), None, &[input]);
    let output = device_combo(ui, false, o.get("outputDevice").and_then(Value::as_str).filter(|s| !s.is_empty()).map(str::to_string));
    let output = choice(ui, "Output device", output);
    row(ui, boxed, "Output device", Some("Speakers or headphones"), None, &[output]);

    let (in_slider, in_number) = slider(ui, 0.0, 2.0, number(&o, "inputVolume", 1.0), percent, "inputVolume", 130.0);
    row(ui, boxed, "Input volume", Some("How loud your microphone is (100% = unchanged)"), None, &[in_slider, in_number]);
    let (out_slider, out_number) = slider(ui, 0.0, 2.0, number(&o, "outputVolume", 1.0), percent, "outputVolume", 130.0);
    row(ui, boxed, "Output volume", Some("How loud everybody else is"), None, &[out_slider, out_number]);

    // voice activity or push to talk
    let mode = ui.combo_box(&["Voice activity", "Push to talk"]);
    ui.set_pref_width(mode, 150.0);
    ui.set_combo_value(mode, if flag(&o, "pushToTalk", false) { "Push to talk" } else { "Voice activity" });
    ui.on_action(mode, move |ui, _| {
        if let Some(v) = ui.combo_value(mode) {
            set("pushToTalk", json!(&*v == "Push to talk"));
        }
    });
    let mode = choice(ui, "Talk mode", mode);
    row(
        ui,
        boxed,
        "Talk mode",
        Some("Push to talk uses the key you set in the game's voice menu (V); in the launcher you always use voice activity"),
        None,
        &[mode],
    );

    let auto = switch(ui, flag(&o, "autoSensitivity", true), "autoSensitivity");
    row(ui, boxed, "Automatic sensitivity", Some("The gate follows the noise in your room"), None, &[auto]);
    let (threshold, threshold_number) = slider(ui, -80.0, 0.0, number(&o, "threshold", -45.0), decibel, "threshold", 130.0);
    row(ui, boxed, "Voice threshold", Some("Used when automatic sensitivity is off: louder than this opens the microphone"), None, &[threshold, threshold_number]);

    let noise = switch(ui, flag(&o, "noiseSuppression", true), "noiseSuppression");
    row(ui, boxed, "Noise suppression", Some("Takes fans, hiss and hum out of your microphone (in the game)"), None, &[noise]);
    let echo = switch(ui, flag(&o, "echoCancellation", true), "echoCancellation");
    row(ui, boxed, "Echo cancellation", Some("Keeps your friends' voices from coming back through your microphone (in the game)"), None, &[echo]);

    let hp = switch(ui, flag(&o, "highPass", true), "highPass");
    row(ui, boxed, "Rumble filter", Some("A 90 Hz high-pass on your microphone: desk thumps, mains hum"), None, &[hp]);
    let lim = switch(ui, flag(&o, "limiter", true), "limiter");
    row(ui, boxed, "Loudness limiter", Some("Loud volume settings bend softly instead of crackling"), None, &[lim]);

    // microphone test: a level meter on the chosen device
    let meter = ui.progress_bar(0.0);
    ui.set_pref_width(meter, 150.0);
    let test = widgets::button(ui, "Test microphone", &["v-btn", "v-btn-small"]);
    let state: Rc<RefCell<Option<(MicTest, TimerId)>>> = Rc::default();
    let stop = {
        let state = state.clone();
        move |ui: &mut Ui| {
            if let Some((_, timer)) = state.borrow_mut().take() {
                ui.dispose_timer(timer);
            }
            if ui.exists(meter) {
                ui.set_progress(meter, 0.0);
            }
            if ui.exists(test) {
                ui.set_text(test, "Test microphone");
            }
        }
    };
    {
        let (state, stop) = (state.clone(), stop.clone());
        ui.on_action(test, move |ui, _| {
            if state.borrow().is_some() {
                return stop(ui);
            }
            let c = current();
            let device = c.get("inputDevice").and_then(Value::as_str).filter(|s| !s.is_empty()).map(str::to_string);
            let probe = MicTest::start(device, number(&c, "inputVolume", 1.0) as f32);
            let (s2, stop2) = (state.clone(), stop.clone());
            let timer = ui.animation_timer(move |ui, _| {
                let shown = s2.borrow().as_ref().map(|(p, _)| (f64::from(p.level()), p.failed.load(std::sync::atomic::Ordering::Relaxed)));
                match shown {
                    Some((_, true)) => {
                        stop2(ui);
                        ui.set_text(test, "No microphone found");
                    }
                    Some((level, false)) => ui.set_progress(meter, level),
                    None => {}
                }
            });
            *state.borrow_mut() = Some((probe, timer));
            ui.start_timer(timer);
            ui.set_text(test, "Stop test");
        });
    }
    // leaving the page (or the settings) ends the test
    ui.listen(test, Prop::Scene, move |ui, n| {
        if ui.window_of(n).is_none() {
            stop(ui);
        }
    });
    row(ui, boxed, "Microphone test", Some("Speak and watch the bar - nothing is sent to anyone"), None, &[meter, test]);
    boxed
}
