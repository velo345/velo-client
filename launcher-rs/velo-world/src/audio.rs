//! Mirrors `ChipAudio`: retro sound for the Home mini-games - every effect and the music are synthesized here (square,
//! triangle and noise voices like an old console), nothing is bundled. The mixer is a plain function over a 22050 Hz
//! mono stream; `audio_out` plays it on the sound card, the gate calls it directly.

use crate::java::JRandom;
use std::collections::HashMap;
use std::sync::{Arc, Mutex};

pub const RATE: usize = 22050;
const RATE_F: f64 = RATE as f64;
const BLOCK: usize = 512;

struct Voice {
    data: Arc<Vec<f32>>,
    step: f64,
    gain: f32,
    pos: f64,
}

struct Inner {
    sounds: HashMap<String, Option<Arc<Vec<f32>>>>,
    voices: Vec<Voice>,
    running: bool,
    music: Option<Arc<Vec<f32>>>,
    track: String,
    music_pos: usize,
    music_gain: f32,
    pending_music: Option<Arc<Vec<f32>>>,
    sfx_on: bool,
    music_on: bool,
    music_volume: f32,
    sfx_volume: f32,
    fade_out: f32,
    queue: Vec<i16>,
    queue_at: usize,
    tour: bool,
}

/// Shared between the game and the sound card's callback.
#[derive(Clone)]
pub struct ChipAudio {
    inner: Arc<Mutex<Inner>>,
    /// Composed music handed over by the helper threads: (track name, samples).
    composed: Arc<Mutex<Option<(String, Arc<Vec<f32>>)>>>,
    output: Arc<Mutex<Option<OutputHook>>>,
    generation: Arc<std::sync::atomic::AtomicU64>,
}

/// Called with every new run of the games (see `audio_out`).
type OutputHook = fn(ChipAudio, u64);

impl Default for ChipAudio {
    fn default() -> Self {
        ChipAudio::new()
    }
}

impl ChipAudio {
    pub fn new() -> ChipAudio {
        ChipAudio {
            inner: Arc::new(Mutex::new(Inner {
                sounds: HashMap::new(),
                voices: Vec::new(),
                running: false,
                music: None,
                track: String::new(),
                music_pos: 0,
                music_gain: 0.0,
                pending_music: None,
                sfx_on: true,
                music_on: true,
                music_volume: 0.35,
                sfx_volume: 0.5,
                fade_out: 1.0,
                queue: Vec::new(),
                queue_at: 0,
                tour: false,
            })),
            composed: Arc::new(Mutex::new(None)),
            output: Default::default(),
            generation: Default::default(),
        }
    }

    pub fn on_start(&self, hook: OutputHook) {
        *self.output.lock().unwrap() = Some(hook);
    }

    pub fn generation(&self) -> u64 {
        self.generation.load(std::sync::atomic::Ordering::SeqCst)
    }

    /// For the determinism gate: the sounds that started since the last call, as (samples, pitch, volume).
    pub fn drain_voices(&self) -> Vec<(usize, f64, f32)> {
        self.inner.lock().unwrap().voices.drain(..).map(|v| (v.data.len(), v.step, v.gain)).collect()
    }

    /// For the determinism gate: counts as running without opening the sound card.
    pub fn force_running(&self) {
        self.inner.lock().unwrap().running = true;
    }

    pub fn track(&self) -> String {
        self.inner.lock().unwrap().track.clone()
    }

    /// The screenshot tour never opens audio (`Arcade.TOUR`).
    pub fn set_tour(&self, tour: bool) {
        self.inner.lock().unwrap().tour = tour;
    }

    pub fn start(&self) {
        {
            let mut a = self.inner.lock().unwrap();
            if a.running || a.tour {
                return;
            }
            a.running = true;
            a.fade_out = 1.0;
        }
        let generation = self.generation.fetch_add(1, std::sync::atomic::Ordering::SeqCst) + 1;
        let hook = *self.output.lock().unwrap();
        if let Some(hook) = hook {
            hook(self.clone(), generation);
        }
    }

    /// Stops the line (after a short fade) and frees the music.
    pub fn stop(&self) {
        let mut a = self.inner.lock().unwrap();
        a.running = false;
        a.music = None;
        a.pending_music = None;
        a.track.clear();
        a.voices.clear();
        *self.composed.lock().unwrap() = None;
    }

    pub fn running(&self) -> bool {
        self.inner.lock().unwrap().running
    }

    /// Music for one of the places: fades across when it changes. Composing runs on a helper thread.
    pub fn music(&self, name: &str) {
        {
            let mut a = self.inner.lock().unwrap();
            if name == a.track {
                return;
            }
            a.track = name.to_string();
        }
        let (inner, composed, name) = (self.inner.clone(), self.composed.clone(), name.to_string());
        std::thread::spawn(move || {
            let made = Arc::new(compose(&name));
            if name == inner.lock().unwrap().track {
                *composed.lock().unwrap() = Some((name, made));
            }
        });
    }

    /// For the gate: composes in the calling thread and installs it as the pending music right away.
    pub fn music_now(&self, name: &str) {
        let made = Arc::new(compose(name));
        let mut a = self.inner.lock().unwrap();
        a.track = name.to_string();
        a.pending_music = Some(made);
    }

    pub fn play(&self, name: &str) {
        self.play_with(name, 1.0, 1.0);
    }

    pub fn play_with(&self, name: &str, volume: f32, pitch: f64) {
        let mut a = self.inner.lock().unwrap();
        if !a.sfx_on || !a.running {
            return;
        }
        let data = a.sounds.entry(name.to_string()).or_insert_with(|| effect(name).map(Arc::new)).clone();
        let Some(data) = data else { return };
        if a.voices.len() < 12 {
            a.voices.push(Voice { data, step: pitch, gain: volume, pos: 0.0 });
        }
    }

    pub fn music_volume(&self) -> f32 {
        self.inner.lock().unwrap().music_volume
    }

    pub fn sfx_volume(&self) -> f32 {
        self.inner.lock().unwrap().sfx_volume
    }

    pub fn music_on(&self) -> bool {
        self.inner.lock().unwrap().music_on
    }

    pub fn sfx_on(&self) -> bool {
        self.inner.lock().unwrap().sfx_on
    }

    pub fn set_music_volume(&self, v: f32) {
        self.inner.lock().unwrap().music_volume = v;
    }

    pub fn set_sfx_volume(&self, v: f32) {
        self.inner.lock().unwrap().sfx_volume = v;
    }

    pub fn set_music_on(&self, v: bool) {
        self.inner.lock().unwrap().music_on = v;
    }

    pub fn set_sfx_on(&self, v: bool) {
        self.inner.lock().unwrap().sfx_on = v;
    }

    /// Fills `out` with signed 16 bit samples at 22050 Hz mono, in the 512 sample steps of the Java mixer.
    pub fn render(&self, out: &mut [i16]) {
        if let Some((name, made)) = self.composed.lock().unwrap().take() {
            let mut a = self.inner.lock().unwrap();
            if name == a.track {
                a.pending_music = Some(made);
            }
        }
        let mut a = self.inner.lock().unwrap();
        let mut at = 0;
        while at < out.len() {
            if a.queue_at >= a.queue.len() {
                a.next_block();
            }
            let n = (out.len() - at).min(a.queue.len() - a.queue_at);
            out[at..at + n].copy_from_slice(&a.queue[a.queue_at..a.queue_at + n]);
            a.queue_at += n;
            at += n;
        }
    }
}

impl Inner {
    /// One pass of `mixLoop`: 512 samples.
    fn next_block(&mut self) {
        let n = BLOCK;
        if !self.running && self.fade_out <= 0.0 {
            self.queue = vec![0; n];
            self.queue_at = 0;
            return;
        }
        if !self.running {
            self.fade_out -= n as f32 / (RATE as f32 * 0.25);
        }
        if self.pending_music.is_some() && (self.music.is_none() || self.music_gain < 0.01) {
            self.music = self.pending_music.take();
            self.music_pos = 0;
        }
        let m = self.music.clone();
        let target: f32 = if self.music_on && m.is_some() && self.running && self.pending_music.is_none() { 1.0 } else { 0.0 };
        let mut block = vec![0i16; n];
        for sample in block.iter_mut() {
            let mut s = 0.0f32;
            self.music_gain += (target - self.music_gain) * 0.00012;
            if let Some(m) = &m {
                s += m[self.music_pos] * self.music_gain * 0.55 * self.music_volume;
                self.music_pos = (self.music_pos + 1) % m.len();
            }
            let sfx = self.sfx_volume;
            let mut v = self.voices.len();
            while v > 0 {
                v -= 1;
                let p = self.voices[v].pos as usize;
                if p >= self.voices[v].data.len() {
                    self.voices.remove(v);
                    continue;
                }
                let voice = &mut self.voices[v];
                s += voice.data[p] * voice.gain * sfx;
                voice.pos += voice.step;
            }
            s *= self.fade_out.clamp(0.0, 1.0).max(0.0).min(1.0);
            s = ((s as f64) * 1.1).tanh() as f32;
            *sample = (s * 26000.0) as i32 as i16;
        }
        self.queue = block;
        self.queue_at = 0;
    }
}

// ------------------------------------------------------------------ effects

pub fn effect(name: &str) -> Option<Vec<f32>> {
    Some(match name {
        "jump" => sweep(0.11, 260.0, 600.0, 0.5, 0.32, false),
        "land" => noise(0.06, 0.08, 0.22),
        "step" => noise(0.035, 0.05, 0.10),
        "dig" => mix(&noise(0.05, 0.18, 0.22), &sweep(0.05, 150.0, 110.0, 0.5, 0.12, false)),
        "break" => mix(&noise(0.16, 0.25, 0.32), &sweep(0.14, 220.0, 80.0, 0.5, 0.16, false)),
        "place" => mix(&sweep(0.07, 190.0, 120.0, 0.5, 0.24, true), &noise(0.04, 0.1, 0.12)),
        "pickup" => seq(&[880.0, 1320.0], 0.045, 0.25, 0.22),
        "swing" => noise(0.09, 0.5, 0.14),
        "hit" => mix(&sweep(0.09, 320.0, 140.0, 0.5, 0.3, false), &noise(0.06, 0.3, 0.2)),
        "hurt" => sweep(0.22, 520.0, 170.0, 0.5, 0.32, false),
        "mobdie" => seq(&[660.0, 440.0, 330.0, 220.0], 0.045, 0.5, 0.26),
        "craft" => seq(&[523.0, 659.0, 784.0, 1046.0], 0.05, 0.25, 0.22),
        "click" => sweep(0.03, 1000.0, 900.0, 0.25, 0.14, false),
        "open" => sweep(0.08, 380.0, 620.0, 0.5, 0.18, true),
        "close" => sweep(0.08, 620.0, 380.0, 0.5, 0.18, true),
        "death" => sweep(0.7, 440.0, 70.0, 0.5, 0.32, false),
        "hop" => sweep(0.08, 150.0, 270.0, 0.5, 0.16, true),
        "bat" => sweep(0.03, 1800.0, 2500.0, 0.25, 0.06, false),
        "eat" => seq(&[660.0, 990.0], 0.04, 0.5, 0.24),
        "turn" => sweep(0.02, 700.0, 700.0, 0.25, 0.06, false),
        "move" => sweep(0.02, 520.0, 520.0, 0.25, 0.08, false),
        "rotate" => sweep(0.035, 700.0, 980.0, 0.25, 0.12, false),
        "drop" => mix(&sweep(0.08, 240.0, 90.0, 0.5, 0.24, true), &noise(0.05, 0.12, 0.16)),
        "clear" => seq(&[523.0, 659.0, 784.0, 1046.0, 1318.0], 0.05, 0.25, 0.24),
        "gameover" => seq(&[523.0, 466.0, 415.0, 349.0, 262.0], 0.12, 0.5, 0.26),
        "whoosh" => noise(0.35, 0.6, 0.18),
        "level" => seq(&[784.0, 988.0, 1175.0, 1568.0], 0.07, 0.25, 0.22),
        "bow" => mix(&sweep(0.06, 900.0, 300.0, 0.25, 0.14, false), &noise(0.08, 0.6, 0.12)),
        "fire" => mix(&noise(0.22, 0.25, 0.26), &sweep(0.18, 180.0, 90.0, 0.5, 0.1, true)),
        "orb" => sweep(0.2, 420.0, 900.0, 0.5, 0.14, true),
        "teleport" => mix(&sweep(0.25, 300.0, 1600.0, 0.25, 0.14, false), &sweep(0.25, 1600.0, 300.0, 0.5, 0.08, true)),
        "crumble" => noise(0.3, 0.15, 0.24),
        "unseal" => mix(&seq(&[196.0, 247.0, 294.0, 392.0], 0.12, 0.5, 0.22), &noise(0.5, 0.1, 0.2)),
        "roar" => mix(&sweep(0.9, 140.0, 60.0, 0.5, 0.34, false), &noise(0.9, 0.12, 0.3)),
        "telegraph" => sweep(0.25, 600.0, 1200.0, 0.125, 0.12, false),
        "slam" => mix(&sweep(0.35, 110.0, 40.0, 0.5, 0.4, true), &noise(0.3, 0.08, 0.38)),
        "volley" => mix(&noise(0.12, 0.7, 0.18), &sweep(0.1, 700.0, 400.0, 0.25, 0.1, false)),
        "erupt" => mix(&noise(0.6, 0.3, 0.34), &sweep(0.5, 90.0, 200.0, 0.5, 0.2, true)),
        "summon" => seq(&[330.0, 311.0, 294.0, 277.0], 0.09, 0.5, 0.2),
        "dive" => sweep(0.3, 1200.0, 200.0, 0.5, 0.2, false),
        "chest" => seq(&[523.0, 784.0, 1046.0, 1568.0], 0.06, 0.25, 0.22),
        "lever" => mix(&sweep(0.06, 300.0, 200.0, 0.5, 0.2, false), &noise(0.04, 0.3, 0.14)),
        "rune" => sweep(0.25, 660.0, 990.0, 0.5, 0.2, true),
        "rune_wrong" => seq(&[300.0, 200.0], 0.12, 0.5, 0.24),
        "potion" => mix(&sweep(0.25, 300.0, 700.0, 0.5, 0.14, true), &noise(0.2, 0.05, 0.08)),
        "equip" => mix(&noise(0.08, 0.5, 0.16), &sweep(0.08, 500.0, 800.0, 0.25, 0.12, false)),
        "clank" => mix(&sweep(0.06, 1800.0, 1400.0, 0.25, 0.16, false), &noise(0.05, 0.9, 0.1)),
        "shatter" => mix(&noise(0.3, 0.8, 0.26), &seq(&[1568.0, 1318.0, 1046.0], 0.05, 0.25, 0.14)),
        "vent" => noise(0.7, 0.35, 0.22),
        "talk" => seq(&[392.0, 523.0, 440.0, 494.0, 392.0], 0.035, 0.5, 0.12),
        "trade" => seq(&[988.0, 1318.0], 0.05, 0.25, 0.2),
        "gate" => mix(&sweep(0.6, 200.0, 900.0, 0.5, 0.16, true), &noise(0.6, 0.06, 0.12)),
        "victory" => seq(&[523.0, 659.0, 784.0, 1046.0, 784.0, 1046.0, 1318.0], 0.11, 0.25, 0.24),
        _ => return None,
    })
}

fn sweep(seconds: f64, from: f64, to: f64, duty: f64, volume: f64, triangle: bool) -> Vec<f32> {
    let n = (seconds * RATE_F) as usize;
    let mut out = vec![0f32; n];
    let mut phase = 0.0f64;
    for (i, o) in out.iter_mut().enumerate() {
        let t = i as f64 / n as f64;
        let f = from + (to - from) * t;
        phase += f / RATE_F;
        let p = phase % 1.0;
        let v = if triangle {
            4.0 * (p - 0.5).abs() - 1.0
        } else if p < duty {
            1.0
        } else {
            -1.0
        };
        *o = (v * volume * env(t)) as f32;
    }
    out
}

fn noise(seconds: f64, brightness: f64, volume: f64) -> Vec<f32> {
    let n = (seconds * RATE_F) as usize;
    let mut out = vec![0f32; n];
    let mut random = JRandom::new(n as i64);
    let mut y = 0.0f64;
    for (i, o) in out.iter_mut().enumerate() {
        let t = i as f64 / n as f64;
        y += brightness * ((random.next_double() * 2.0 - 1.0) - y);
        *o = (y * volume * 2.2 * env(t)) as f32;
    }
    out
}

fn seq(notes: &[f64], each: f64, duty: f64, volume: f64) -> Vec<f32> {
    let per = (each * RATE_F) as usize;
    let mut out = vec![0f32; per * notes.len()];
    for (k, &note) in notes.iter().enumerate() {
        let mut phase = 0.0f64;
        for i in 0..per {
            phase += note / RATE_F;
            let t = i as f64 / per as f64;
            out[k * per + i] = ((if phase % 1.0 < duty { 1.0 } else { -1.0 }) * volume * (1.0 - t * 0.7)) as f32;
        }
    }
    out
}

fn mix(a: &[f32], b: &[f32]) -> Vec<f32> {
    let n = a.len().max(b.len());
    (0..n).map(|i| a.get(i).copied().unwrap_or(0.0) + b.get(i).copied().unwrap_or(0.0)).collect()
}

fn env(t: f64) -> f64 {
    if t < 0.04 {
        t / 0.04
    } else {
        (1.0 - t).powf(1.6)
    }
}

// ------------------------------------------------------------------ music

fn freq(midi: i32) -> f64 {
    440.0 * 2f64.powf((midi - 69) as f64 / 12.0)
}

/// How a track is played: tempo, chords, lead voice, and which parts join in. `chords`: {root midi, quality} - 0 major,
/// 1 minor, 2 maj7, 3 min7, 4 dom7. `tune`: a written melody, per bar {slot (eighth), midi, length in eighths, ...} -
/// else one is made up from the chord's own pentatonic scale. `lowpass`: 0..1, lower = softer and darker.
struct Track {
    bpm: i32,
    chords: [[i32; 2]; 8],
    seed: i64,
    lead: &'static str,
    pad: bool,
    drums: i32,
    arp: bool,
    echo: f64,
    bass_style: i32,
    tune: Option<&'static [&'static [i32]]>,
    lowpass: f64,
}

/// Chord tones (semitones over the root) for a chord quality.
fn tones(quality: i32) -> &'static [i32] {
    match quality {
        1 => &[0, 3, 7],
        2 => &[0, 4, 7, 11],
        3 => &[0, 3, 7, 10],
        4 => &[0, 4, 7, 10],
        _ => &[0, 4, 7],
    }
}

// Written tunes (calmer, no clashing notes). Overworld: F major, Fmaj7 - Am7 - Bbmaj7 - C ...
const TUNE_WORLD: [&[i32]; 8] = [
    &[0, 69, 2, 2, 72, 2, 4, 76, 4],
    &[0, 72, 3, 3, 69, 1, 4, 67, 4],
    &[0, 65, 2, 2, 69, 2, 4, 74, 2, 6, 72, 2],
    &[0, 74, 2, 2, 72, 2, 4, 67, 4],
    &[0, 69, 2, 2, 72, 2, 4, 77, 2, 6, 76, 2],
    &[0, 74, 4, 4, 72, 2, 6, 69, 2],
    &[0, 65, 2, 2, 67, 2, 4, 69, 2, 6, 74, 2],
    &[0, 67, 2, 2, 69, 2, 4, 72, 4],
];
// Desert (Ashlands): D harmonic minor, slow and warm - Dm - C - Bbmaj7 - A (the C# only over the A chords).
const TUNE_DESERT: [&[i32]; 8] = [
    &[0, 69, 2, 2, 74, 2, 4, 77, 3, 7, 76, 1],
    &[0, 74, 4, 4, 72, 2, 6, 69, 2],
    &[0, 67, 2, 2, 72, 2, 4, 76, 2, 6, 74, 2],
    &[0, 70, 2, 2, 74, 2, 4, 77, 2, 6, 81, 2],
    &[0, 73, 3, 3, 76, 1, 4, 81, 4],
    &[0, 77, 2, 2, 76, 1, 3, 74, 1, 4, 72, 2, 6, 69, 2],
    &[0, 70, 2, 2, 74, 2, 4, 79, 2, 6, 77, 2],
    &[0, 76, 2, 2, 73, 2, 4, 69, 4],
];
// Snake: C major, bright but easy - C - G - Am7 - Fmaj7.
const TUNE_SNAKE: [&[i32]; 8] = [
    &[0, 76, 1, 1, 79, 1, 2, 76, 1, 3, 74, 1, 4, 72, 2, 6, 67, 2],
    &[0, 74, 2, 2, 71, 1, 3, 74, 1, 4, 79, 2, 6, 74, 2],
    &[0, 72, 1, 1, 76, 1, 2, 81, 2, 4, 79, 1, 5, 76, 1, 6, 72, 2],
    &[0, 69, 2, 2, 72, 2, 4, 77, 1, 5, 76, 1, 6, 74, 2],
    &[0, 76, 1, 1, 79, 1, 2, 76, 1, 3, 74, 1, 4, 72, 2, 6, 67, 2],
    &[0, 74, 2, 2, 71, 1, 3, 74, 1, 4, 79, 2, 6, 74, 2],
    &[0, 69, 2, 2, 72, 2, 4, 77, 2, 6, 81, 2],
    &[0, 79, 2, 2, 77, 1, 3, 76, 1, 4, 74, 4],
];
// Blockfall: A minor, steady - Am7 - Fmaj7 - C - G.
const TUNE_BLOCKS: [&[i32]; 8] = [
    &[0, 69, 2, 2, 72, 1, 3, 76, 1, 4, 81, 2, 6, 79, 1, 7, 76, 1],
    &[0, 77, 2, 2, 76, 1, 3, 72, 1, 4, 69, 4],
    &[0, 67, 1, 1, 72, 1, 2, 76, 2, 4, 79, 2, 6, 76, 2],
    &[0, 74, 3, 3, 71, 1, 4, 67, 4],
    &[0, 69, 2, 2, 72, 1, 3, 76, 1, 4, 81, 2, 6, 79, 1, 7, 76, 1],
    &[0, 81, 2, 2, 79, 1, 3, 77, 1, 4, 76, 2, 6, 72, 2],
    &[0, 76, 2, 2, 79, 2, 4, 83, 2, 6, 79, 2],
    &[0, 71, 2, 2, 74, 2, 4, 79, 4],
];

#[allow(clippy::too_many_arguments)]
fn tr(bpm: i32, chords: [[i32; 2]; 8], seed: i64, lead: &'static str, pad: bool, drums: i32, arp: bool, echo: f64, bass_style: i32) -> Track {
    Track { bpm, chords, seed, lead, pad, drums, arp, echo, bass_style, tune: None, lowpass: 0.5 }
}

fn track(name: &str) -> Track {
    match name {
        "forest" | "world" => Track {
            tune: Some(&TUNE_WORLD),
            lowpass: 0.35,
            ..tr(76, [[41, 2], [45, 3], [46, 2], [48, 0], [41, 2], [38, 3], [46, 2], [48, 4]], 3, "flute", true, 1, false, 0.4, 2)
        },
        "ash" => Track {
            tune: Some(&TUNE_DESERT),
            lowpass: 0.38,
            ..tr(76, [[38, 1], [38, 1], [36, 0], [46, 2], [45, 0], [38, 3], [43, 3], [45, 4]], 7, "pluck", true, 3, false, 0.4, 2)
        },
        "frost" => tr(70, [[40, 1], [48, 0], [43, 0], [50, 0], [40, 1], [48, 0], [45, 1], [47, 0]], 11, "bell", true, 0, false, 0.45, 2),
        "cave" => tr(62, [[45, 1], [50, 1], [45, 1], [40, 0], [45, 1], [41, 0], [38, 1], [40, 0]], 17, "bell", true, 0, false, 0.5, 2),
        "crypt" | "dungeon" => tr(78, [[45, 1], [50, 1], [40, 0], [45, 1], [41, 0], [50, 1], [40, 0], [40, 0]], 13, "organ", true, 2, false, 0.42, 2),
        "foundry" => tr(104, [[40, 1], [36, 0], [38, 0], [35, 0], [40, 1], [36, 0], [43, 0], [35, 0]], 19, "pulse", false, 4, true, 0.25, 1),
        "spire" => tr(84, [[45, 1], [51, 0], [50, 1], [44, 0], [45, 1], [51, 0], [41, 0], [44, 0]], 23, "bell", true, 2, true, 0.55, 2),
        "boss0" => tr(152, [[45, 1], [45, 1], [41, 0], [43, 0], [45, 1], [45, 1], [46, 0], [44, 0]], 21, "pulse", true, 5, true, 0.2, 3),
        "boss1" => tr(138, [[40, 1], [40, 1], [36, 0], [38, 0], [40, 1], [43, 0], [41, 0], [39, 0]], 27, "organ", true, 5, true, 0.22, 3),
        "boss2" => tr(160, [[45, 1], [51, 0], [45, 1], [51, 0], [41, 0], [47, 0], [44, 0], [44, 0]], 33, "bell", true, 5, true, 0.3, 3),
        "snake" => Track {
            tune: Some(&TUNE_SNAKE),
            lowpass: 0.45,
            ..tr(100, [[48, 0], [43, 0], [45, 3], [41, 2], [48, 0], [43, 0], [41, 2], [43, 4]], 5, "pluck", true, 3, true, 0.25, 0)
        },
        _ => Track {
            tune: Some(&TUNE_BLOCKS),
            lowpass: 0.45,
            ..tr(108, [[45, 3], [41, 2], [48, 0], [43, 0], [45, 3], [41, 2], [48, 2], [43, 0]], 9, "bell", true, 3, true, 0.3, 0)
        },
    }
}

const RHYTHMS: [[i32; 8]; 6] = [
    [2, 0, 1, 1, 2, 0, 2, 0],
    [1, 1, 2, 0, 1, 1, 2, 0],
    [3, 0, 0, 1, 2, 0, 1, 1],
    [2, 0, 2, 0, 1, 1, 1, 1],
    [4, 0, 0, 0, 2, 0, 1, 1],
    [1, 0, 1, 1, 0, 1, 2, 0],
];

/// A looping tune in the retro style, but warmer than raw chiptune: a soft pad, a bass, an arpeggio, a lead voice
/// (flute, bell, pluck, organ or pulse), drums in one of a few styles, and a circular echo for space.
pub fn compose(name: &str) -> Vec<f32> {
    let tr = track(name);
    let beat = 60.0 / tr.bpm as f64;
    let eighth = beat / 2.0;
    let bar_samples = (beat * 4.0 * RATE_F) as usize;
    let chord_count = tr.chords.len();
    let bars = chord_count * 2;
    let total = bar_samples * bars;
    let mut out = vec![0f32; total];
    let mut random = JRandom::new(tr.seed);
    let mut last_note = 72;
    let boss = name.starts_with("boss");
    let mut melody: Vec<Option<[i32; 8]>> = vec![None; chord_count];
    for bar in 0..bars {
        let chord = tr.chords[bar % chord_count];
        let root = chord[0];
        let minor = chord[1] == 1 || chord[1] == 3;
        let tns = tones(chord[1]);
        let start = bar * bar_samples;
        if tr.pad {
            for &t in tns {
                pad(&mut out, start, bar_samples, freq(root + 12 + t), if boss { 0.035 } else { 0.045 });
            }
        }
        let bass_pattern: [i32; 8] = match tr.bass_style {
            1 => [0, -1, 0, 0, -1, 0, 12, -1],
            2 => [0, -1, -1, -1, 7, -1, -1, -1],
            3 => [0, 0, 12, 0, 0, 12, 7, 0],
            _ => [0, -1, 0, 12, -1, 0, 7, -1],
        };
        for e in 0..8 {
            if bass_pattern[e] >= 0 {
                let len = (eighth * if tr.bass_style == 2 { 3.6 } else { 0.85 } * RATE_F) as usize;
                note(&mut out, start + (e as f64 * eighth * RATE_F) as usize, len, freq(root + bass_pattern[e]), 0.0, if tr.bass_style == 2 { 0.16 } else { 0.2 });
            }
        }
        if tr.arp {
            for st in 0..16usize {
                let tone = tns[st % tns.len()] + if st / tns.len() % 2 == 0 { 24 } else { 36 };
                note(
                    &mut out,
                    start + (st as f64 * eighth / 2.0 * RATE_F) as usize,
                    (eighth / 2.0 * 0.6 * RATE_F) as usize,
                    freq(root + tone),
                    if tr.tune.is_some() { 0.0 } else { 0.125 },
                    if boss {
                        0.04
                    } else if tr.tune.is_some() {
                        0.018
                    } else {
                        0.024
                    },
                );
            }
        }
        // the melody: a written tune, or made up once per chord (from that chord's own pentatonic scale, so it never
        // rubs against the harmony) and played again, varied, in the second half
        let repeat = bar >= chord_count;
        let index = bar % chord_count;
        if let Some(tune) = tr.tune {
            let line = tune[index % tune.len()];
            let mut notes = [-1i32; 8];
            let mut q = 0;
            while q + 2 < line.len() {
                notes[line[q] as usize] = line[q + 1] * 10 + line[q + 2];
                q += 3;
            }
            melody[index] = Some(notes);
        } else if !repeat || melody[index].is_none() {
            let penta: [i32; 5] = if minor { [0, 3, 5, 7, 10] } else { [0, 2, 4, 7, 9] };
            let mut pool: Vec<i32> = Vec::new();
            let mut o = root - 36;
            while o <= 96 {
                for pc in penta {
                    let n = o + pc;
                    if (64..=84).contains(&n) {
                        pool.push(n);
                    }
                }
                o += 12;
            }
            pool.sort();
            let rhythm = RHYTHMS[random.next_int(RHYTHMS.len() as i32) as usize];
            let mut notes = [0i32; 8];
            for e in 0..8 {
                if rhythm[e] == 0 {
                    notes[e] = -1;
                    continue;
                }
                let mut candidate;
                if e % 4 == 0 {
                    candidate = root + tns[random.next_int(tns.len() as i32) as usize];
                    while candidate < last_note - 6 {
                        candidate += 12;
                    }
                    while candidate > last_note + 6 {
                        candidate -= 12;
                    }
                } else {
                    let mut near = 0;
                    for q in 0..pool.len() {
                        if (pool[q] - last_note).abs() < (pool[near] - last_note).abs() {
                            near = q;
                        }
                    }
                    let k = 0.max((pool.len() as i32 - 1).min(near as i32 + random.next_int(3) - 1));
                    candidate = pool[k as usize];
                }
                candidate = 64.max(84.min(candidate));
                last_note = candidate;
                notes[e] = candidate * 10 + rhythm[e];
            }
            melody[index] = Some(notes);
        }
        let quiet_start = !boss && bar < 2 && tr.tune.is_none();
        if !quiet_start {
            let notes = melody[index].unwrap();
            for e in 0..8 {
                if notes[e] < 0 {
                    continue;
                }
                let n = notes[e] / 10;
                let length = notes[e] % 10;
                lead(
                    &mut out,
                    tr.lead,
                    start + (e as f64 * eighth * RATE_F) as usize,
                    (eighth * length as f64 * 0.92 * RATE_F) as usize,
                    freq(n + if boss { -12 } else { 0 }),
                    if boss {
                        0.07
                    } else if tr.tune.is_some() {
                        0.05
                    } else {
                        0.055
                    },
                );
            }
        }
        for b in 0..4 {
            let at = start + (b as f64 * beat * RATE_F) as usize;
            let e1 = (eighth * RATE_F) as usize;
            match tr.drums {
                1 => {
                    // soft: brushed
                    if b == 0 {
                        kick(&mut out, at);
                    }
                    hat(&mut out, at + e1, 0.03, 0.025, 0.85);
                }
                2 => {
                    // slow, heavy
                    if b % 2 == 0 {
                        kick(&mut out, at);
                    }
                    if b == 3 {
                        hat(&mut out, at, 0.18, 0.05, 0.2);
                    }
                }
                3 => {
                    // hand drums
                    if b % 2 == 0 {
                        kick(&mut out, at);
                    }
                    hat(&mut out, at + e1, 0.05, 0.05, 0.4);
                    hat(&mut out, at + (eighth * 1.5 * RATE_F) as usize, 0.03, 0.03, 0.6);
                }
                4 => {
                    // industrial
                    kick(&mut out, at);
                    hat(&mut out, at + e1, 0.04, 0.06, 0.95);
                    if b % 2 == 1 {
                        hat(&mut out, at, 0.12, 0.09, 0.3);
                    }
                }
                5 => {
                    // driving (bosses)
                    kick(&mut out, at);
                    if b % 2 == 1 {
                        hat(&mut out, at, 0.1, 0.11, 0.35);
                    }
                    hat(&mut out, at + e1, 0.025, 0.04, 0.9);
                    hat(&mut out, at, 0.02, 0.03, 0.9);
                }
                _ => {}
            }
        }
    }
    // circular echo (wraps around the loop so the seam stays seamless), then a gentle low-pass and normalise
    let delay = (eighth * 1.5 * RATE_F) as usize;
    let mut wet = out.clone();
    let feedback = 0.38f64;
    for _pass in 0..2 {
        for i in 0..total {
            wet[i] = (out[i] as f64 + feedback * wet[(i + total - delay) % total] as f64) as f32;
        }
    }
    let mut y = 0f32;
    let mut peak = 0.001f32;
    for i in 0..total {
        let mixed = (out[i] as f64 * (1.0 - tr.echo * 0.3) + (wet[i] - out[i]) as f64 * tr.echo) as f32;
        y += (tr.lowpass as f32) * (mixed - y);
        out[i] = y;
        peak = peak.max(y.abs());
    }
    for v in out.iter_mut() {
        *v = *v / peak * 0.72f32;
    }
    out
}

fn add(out: &mut [f32], at: usize, i: usize, v: f64) {
    if let Some(o) = out.get_mut(at + i) {
        *o += v as f32;
    }
}

/// Lead voices.
fn lead(out: &mut [f32], voice: &str, at: usize, length: usize, f: f64, volume: f64) {
    let tau = 2.0 * std::f64::consts::PI;
    match voice {
        "flute" => {
            let mut phase = 0.0f64;
            let mut i = 0;
            while i < length && at + i < out.len() {
                let t = i as f64 / RATE_F;
                let vib = if t > 0.12 { (t * tau * 5.0).sin() * 0.004 } else { 0.0 };
                phase += f * (1.0 + vib) / RATE_F;
                let p = phase % 1.0;
                let tri = 4.0 * (p - 0.5).abs() - 1.0;
                let env = f64::min(1.0, t / 0.05) * (1.0 - 0.35 * i as f64 / length as f64);
                add(out, at, i, (tri * 0.85 + (phase * tau).sin() * 0.3) * volume * env);
                i += 1;
            }
        }
        "bell" => {
            let mut i = 0;
            while i < (length as f64 * 1.6) as usize && at + i < out.len() {
                let t = i as f64 / RATE_F;
                let env = (-t * 3.2).exp();
                let v = (tau * f * t).sin() + 0.45 * (tau * f * 2.0 * t).sin() * (-t * 6.0).exp() + 0.25 * (tau * f * 3.01 * t).sin() * (-t * 9.0).exp();
                add(out, at, i, v * volume * 0.9 * env);
                i += 1;
            }
        }
        "pluck" => {
            let mut phase = 0.0f64;
            let mut i = 0;
            while i < length && at + i < out.len() {
                let t = i as f64 / RATE_F;
                phase += f / RATE_F;
                let p = phase % 1.0;
                let duty = 0.25 + 0.2 * (-t * 12.0).exp();
                let env = (-t * 7.0).exp();
                add(out, at, i, (if p < duty { 1.0 } else { -1.0 }) * volume * 0.8 * env);
                i += 1;
            }
        }
        "organ" => {
            let mut i = 0;
            while i < length && at + i < out.len() {
                let t = i as f64 / RATE_F;
                let env = f64::min(1.0, t / 0.03) * (1.0 - 0.2 * i as f64 / length as f64);
                let s = (tau * f * 0.5 * t).sin();
                let sign = if s > 0.0 { 1.0 } else if s < 0.0 { -1.0 } else { s };
                let v = (tau * f * t).sin() + 0.5 * (tau * f * 2.0 * t).sin() + 0.3 * (tau * f * 4.0 * t).sin() + 0.15 * sign;
                add(out, at, i, v * volume * 0.55 * env);
                i += 1;
            }
        }
        _ => note(out, at, length, f, 0.25, volume),
    }
}

/// A soft, slow pad: two detuned soft-saws per note, swelling in and out over the bar.
fn pad(out: &mut [f32], at: usize, length: usize, f: f64, volume: f64) {
    let tau = 2.0 * std::f64::consts::PI;
    let (mut p1, mut p2) = (0.0f64, 0.0f64);
    let mut i = 0;
    while i < length && at + i < out.len() {
        let t = i as f64 / length as f64;
        p1 += f * 1.003 / RATE_F;
        p2 += f * 0.997 / RATE_F;
        let s1 = (p1 * tau).sin() + 0.33 * (p1 * 2.0 * tau).sin() + 0.15 * (p1 * 3.0 * tau).sin();
        let s2 = (p2 * tau).sin() + 0.33 * (p2 * 2.0 * tau).sin();
        let env = f64::min(1.0, t / 0.3) * f64::min(1.0, (1.0 - t) / 0.25);
        add(out, at, i, (s1 + s2) * 0.5 * volume * env);
        i += 1;
    }
}

/// duty 0 = triangle.
fn note(out: &mut [f32], at: usize, length: usize, f: f64, duty: f64, volume: f64) {
    let mut phase = 0.0f64;
    let mut i = 0;
    while i < length && at + i < out.len() {
        phase += f / RATE_F;
        let mut p = phase % 1.0;
        let t = i as f64 / length as f64;
        let vib = if i as f64 > RATE_F * 0.15 { (i as f64 / RATE_F * 2.0 * std::f64::consts::PI * 5.5).sin() * 0.003 } else { 0.0 };
        p = (p + vib + 1.0) % 1.0;
        let v = if duty == 0.0 {
            4.0 * (p - 0.5).abs() - 1.0
        } else if p < duty {
            1.0
        } else {
            -1.0
        };
        let env = f64::min(1.0, i as f64 / (RATE_F * 0.004)) * if duty == 0.0 { 1.0 - t * 0.4 } else { (1.0 - t).powf(0.8) };
        add(out, at, i, v * volume * env);
        i += 1;
    }
}

fn kick(out: &mut [f32], at: usize) {
    let n = (0.13 * RATE_F) as usize;
    let mut phase = 0.0f64;
    let mut i = 0;
    while i < n && at + i < out.len() {
        let t = i as f64 / n as f64;
        phase += (125.0 - 80.0 * t) / RATE_F;
        add(out, at, i, (phase * 2.0 * std::f64::consts::PI).sin() * 0.32 * (1.0 - t));
        i += 1;
    }
}

fn hat(out: &mut [f32], at: usize, seconds: f64, volume: f64, brightness: f64) {
    let n = (seconds * RATE_F) as usize;
    let mut random = JRandom::new(at as i64);
    let mut y = 0.0f64;
    let mut i = 0;
    while i < n && at + i < out.len() {
        let t = i as f64 / n as f64;
        let x = random.next_double() * 2.0 - 1.0;
        y += brightness * (x - y);
        add(out, at, i, (x - y * (1.0 - brightness)) * volume * (1.0 - t));
        i += 1;
    }
}
