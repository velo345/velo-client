//! Party voice chat from the launcher (the game's `voice/VoiceChat`, `VoiceSpeaker`, `AudioIo` for kind "launcher"):
//! join a party and you're in voice here too - always 2D (you have no position), same relay and keys as the game.
//! While a game runs the game is the voice (the relay prefers it), so the launcher steps out.
//!
//! Threads: `velo-voice` (supervisor: join, keepalive, leave), `velo-voice-audio` (owns the cpal streams, which are
//! not Send), `velo-voice-send` (VAD + Opus encode), `velo-voice-net` (velo-net: decrypt, then [`Engine::on_audio`]).

use cpal::traits::{DeviceTrait, HostTrait, StreamTrait};
use cpal::{FromSample, Sample, SampleFormat, SizedSample};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::{HashMap, VecDeque};
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, Instant};
use velo_net::social::LauncherSocial;
use velo_net::voice::{Connection, Event};

const RATE: u32 = 48_000;
const FRAME: usize = 960;
const F_MUTED: u8 = 1;
const F_DEAFENED: u8 = 2;
const F_NO_MIC: u8 = 4;

/// `config/launcher-voice.json`
#[derive(Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct VoiceConfig {
    pub enabled: bool,
    pub muted: bool,
    pub deafened: bool,
    /// None = the system default
    pub input_device: Option<String>,
    pub output_device: Option<String>,
    /// microphone gain 0..2 (1 = unchanged)
    pub input_volume: f32,
    /// master volume of everybody 0..2
    pub output_volume: f32,
    /// the voice gate follows the room noise (true) or sits at `threshold` dBFS
    pub auto_sensitivity: bool,
    pub threshold: f32,
    /// 90 Hz high-pass on the microphone (rumble, mains hum, DC offset)
    pub high_pass: bool,
    /// soft limiter on playback
    pub limiter: bool,
}

impl Default for VoiceConfig {
    fn default() -> Self {
        VoiceConfig {
            enabled: true,
            muted: false,
            deafened: false,
            input_device: None,
            output_device: None,
            input_volume: 1.0,
            output_volume: 1.0,
            auto_sensitivity: true,
            threshold: -45.0,
            high_pass: true,
            limiter: true,
        }
    }
}

impl VoiceConfig {
    /// One key of the shared voice settings (launcher-rs/VOICE_SETTINGS.md); keys the launcher's voice doesn't use are ignored.
    pub fn apply_key(&mut self, key: &str, value: &Value) {
        let text = || value.as_str().filter(|s| !s.is_empty()).map(str::to_string);
        match key {
            "enabled" => self.enabled = value.as_bool().unwrap_or(true),
            "muted" => self.muted = value.as_bool().unwrap_or(false),
            "deafened" => self.deafened = value.as_bool().unwrap_or(false),
            "inputDevice" => self.input_device = text(),
            "outputDevice" => self.output_device = text(),
            "inputVolume" => self.input_volume = value.as_f64().unwrap_or(1.0).clamp(0.0, 2.0) as f32,
            "outputVolume" => self.output_volume = value.as_f64().unwrap_or(1.0).clamp(0.0, 2.0) as f32,
            "autoSensitivity" => self.auto_sensitivity = value.as_bool().unwrap_or(true),
            "highPass" => self.high_pass = value.as_bool().unwrap_or(true),
            "limiter" => self.limiter = value.as_bool().unwrap_or(true),
            "threshold" => self.threshold = value.as_f64().unwrap_or(-45.0).clamp(-80.0, 0.0) as f32,
            _ => {}
        }
    }
}

/// Rewrites one JSON object file with `change` applied, keeping every key it doesn't touch (the game adds keys over time),
/// in one rename so nobody reads half a file.
pub fn patch_file(path: &std::path::Path, change: impl FnOnce(&mut serde_json::Map<String, Value>)) {
    let mut object = std::fs::read_to_string(path).ok().and_then(|t| serde_json::from_str::<Value>(&t).ok()).and_then(|v| v.as_object().cloned()).unwrap_or_default();
    change(&mut object);
    let Ok(text) = serde_json::to_string_pretty(&Value::Object(object)) else { return };
    if let Some(dir) = path.parent() {
        let _ = std::fs::create_dir_all(dir);
    }
    let temp = path.with_extension(format!("json.{}.tmp", std::process::id()));
    if std::fs::write(&temp, text).is_ok() && std::fs::rename(&temp, path).is_err() {
        let _ = std::fs::remove_file(&temp);
    }
}

/// The names match loosely (the game's OpenAL names carry an "OpenAL Soft on " prefix): case-insensitive, one contains the other.
fn loose_match(wanted: &str, name: &str) -> bool {
    let plain = |s: &str| s.trim().trim_start_matches("OpenAL Soft on ").to_lowercase();
    let (w, n) = (plain(wanted), plain(name));
    !w.is_empty() && (w == n || n.contains(&w) || w.contains(&n))
}

/// A microphone level meter for the settings screen: opens the chosen device on its own thread and keeps the last
/// block's level (0..1, a dBFS scale from -60 to 0) until dropped.
pub struct MicTest {
    level: Arc<AtomicU64>,
    stop: Arc<AtomicBool>,
    pub failed: Arc<AtomicBool>,
}

impl MicTest {
    pub fn start(device: Option<String>, gain: f32) -> MicTest {
        let level = Arc::new(AtomicU64::new(0));
        let stop = Arc::new(AtomicBool::new(false));
        let failed = Arc::new(AtomicBool::new(false));
        let (l, s, f) = (level.clone(), stop.clone(), failed.clone());
        let _ = std::thread::Builder::new().name("velo-voice-test".into()).spawn(move || {
            let host = cpal::default_host();
            let picked = device.and_then(|w| host.input_devices().ok()?.find(|d| d.name().ok().is_some_and(|n| loose_match(&w, &n))));
            let Some(dev) = picked.or_else(|| host.default_input_device()) else { return f.store(true, Ordering::Relaxed) };
            let Some(stream) = test_stream(&dev, l, gain) else { return f.store(true, Ordering::Relaxed) };
            while !s.load(Ordering::Relaxed) {
                std::thread::sleep(Duration::from_millis(50));
            }
            drop(stream);
        });
        MicTest { level, stop, failed }
    }

    /// 0..1
    pub fn level(&self) -> f32 {
        f32::from_bits(self.level.load(Ordering::Relaxed) as u32)
    }
}

impl Drop for MicTest {
    fn drop(&mut self) {
        self.stop.store(true, Ordering::Relaxed);
    }
}

fn test_stream(device: &cpal::Device, level: Arc<AtomicU64>, gain: f32) -> Option<cpal::Stream> {
    let supported = device.default_input_config().ok()?;
    let format = supported.sample_format();
    let config: cpal::StreamConfig = supported.into();
    fn build<T: SizedSample>(device: &cpal::Device, config: &cpal::StreamConfig, level: Arc<AtomicU64>, gain: f32) -> Option<cpal::Stream>
    where
        f32: FromSample<T>,
    {
        device
            .build_input_stream(
                config,
                move |data: &[T], _: &cpal::InputCallbackInfo| {
                    if data.is_empty() {
                        return;
                    }
                    let energy = data.iter().map(|s| f32::from_sample(*s)).map(|v| v * gain * v * gain).sum::<f32>() / data.len() as f32;
                    let db = 10.0 * energy.max(1e-9).log10();
                    let shown = ((db + 60.0) / 60.0).clamp(0.0, 1.0);
                    // a fast rise and a slow fall, like a real meter
                    let old = f32::from_bits(level.load(Ordering::Relaxed) as u32);
                    let next = if shown > old { shown } else { old * 0.85 + shown * 0.15 };
                    level.store(next.to_bits() as u64, Ordering::Relaxed);
                },
                |e| eprintln!("[voice] microphone test: {e}"),
                None,
            )
            .ok()
    }
    let stream = match format {
        SampleFormat::F32 => build::<f32>(device, &config, level, gain),
        SampleFormat::I16 => build::<i16>(device, &config, level, gain),
        SampleFormat::U16 => build::<u16>(device, &config, level, gain),
        SampleFormat::I32 => build::<i32>(device, &config, level, gain),
        _ => None,
    }?;
    stream.play().ok()?;
    Some(stream)
}

struct Speaker {
    decoder: opus::Decoder,
    pcm: VecDeque<f32>,
    next_seq: Option<u32>,
    /// playing (after the 2-frame prebuffer, or the end of a talk spurt)
    primed: bool,
    last: Instant,
}

pub struct Engine {
    social: Arc<LauncherSocial>,
    path: PathBuf,
    config: Mutex<VoiceConfig>,
    conn: Mutex<Option<Arc<Connection>>>,
    mic: Mutex<VecDeque<f32>>,
    speakers: Mutex<HashMap<String, Speaker>>,
    /// bumped to end the current audio thread
    audio_gen: AtomicU64,
    status: Mutex<String>,
    no_mic: AtomicBool,
    talking: AtomicBool,
    stop: AtomicBool,
}

static ENGINE: OnceLock<Arc<Engine>> = OnceLock::new();

pub fn engine() -> Option<Arc<Engine>> {
    ENGINE.get().cloned()
}

/// Once, at start-up (UI thread): voice runs on its own from here.
pub fn start(social: Arc<LauncherSocial>, config_dir: PathBuf) {
    let path = config_dir.join("launcher-voice.json");
    let config = std::fs::read_to_string(&path).ok().and_then(|t| serde_json::from_str(&t).ok()).unwrap_or_default();
    let engine = Arc::new(Engine {
        social,
        path,
        config: Mutex::new(config),
        conn: Mutex::new(None),
        mic: Mutex::new(VecDeque::new()),
        speakers: Mutex::new(HashMap::new()),
        audio_gen: AtomicU64::new(0),
        status: Mutex::new("Not in voice".into()),
        no_mic: AtomicBool::new(false),
        talking: AtomicBool::new(false),
        stop: AtomicBool::new(false),
    });
    if ENGINE.set(engine.clone()).is_err() {
        return;
    }
    let _ = std::thread::Builder::new().name("velo-voice".into()).spawn(move || engine.supervise());
}

/// Launcher closing: leave voice right away.
pub fn shutdown() {
    if let Some(e) = engine() {
        e.stop.store(true, Ordering::Relaxed);
        e.disconnect(true);
    }
}

fn lock<T>(m: &Mutex<T>) -> std::sync::MutexGuard<'_, T> {
    m.lock().unwrap_or_else(|e| e.into_inner())
}

pub fn input_devices() -> Vec<String> {
    cpal::default_host().input_devices().map(|it| it.filter_map(|d| d.name().ok()).collect()).unwrap_or_default()
}

pub fn output_devices() -> Vec<String> {
    cpal::default_host().output_devices().map(|it| it.filter_map(|d| d.name().ok()).collect()).unwrap_or_default()
}

fn game_running() -> bool {
    velo_system::running::running().iter().any(|r| r.is_alive())
}

fn party_size(social: &LauncherSocial) -> usize {
    social.party().and_then(|p| p.get("members").and_then(Value::as_array).map(Vec::len)).unwrap_or(0)
}

impl Engine {
    pub fn config(&self) -> VoiceConfig {
        lock(&self.config).clone()
    }

    /// Changes and saves the settings; a device change restarts the audio.
    pub fn update(self: &Arc<Self>, change: impl FnOnce(&mut VoiceConfig)) {
        let (before, after) = {
            let mut c = lock(&self.config);
            let before = c.clone();
            change(&mut c);
            (before, c.clone())
        };
        // keys of the shared file this engine doesn't know stay as they are
        if let Ok(Value::Object(fields)) = serde_json::to_value(&after) {
            patch_file(&self.path, |o| o.extend(fields));
        }
        if before.input_device != after.input_device || before.output_device != after.output_device {
            if lock(&self.conn).is_some() {
                self.start_audio();
            }
        }
        if let Some(conn) = lock(&self.conn).clone() {
            conn.keepalive(self.flags());
        }
    }

    /// Who is talking right now as heard here (uuids without dashes).
    pub fn speakers(&self) -> Vec<String> {
        lock(&self.speakers).iter().filter(|(_, s)| s.next_seq.is_some() && s.last.elapsed() < Duration::from_millis(250)).map(|(u, _)| u.clone()).collect()
    }

    /// Your own microphone is open and sending.
    pub fn talking(&self) -> bool {
        self.talking.load(Ordering::Relaxed)
    }

    pub fn status(&self) -> String {
        lock(&self.status).clone()
    }

    pub fn connected(&self) -> bool {
        lock(&self.conn).as_ref().is_some_and(|c| c.healthy())
    }

    fn set_status(&self, text: impl Into<String>) {
        *lock(&self.status) = text.into();
    }

    fn flags(&self) -> u8 {
        let c = lock(&self.config);
        let mut f = 0;
        if c.muted {
            f |= F_MUTED;
        }
        if c.deafened {
            f |= F_DEAFENED;
        }
        if self.no_mic.load(Ordering::Relaxed) {
            f |= F_NO_MIC;
        }
        f
    }

    fn supervise(self: Arc<Self>) {
        let mut retry_at = Instant::now();
        let mut backoff = Duration::from_secs(3);
        let mut next_ping = Instant::now();
        let mut connected_at = Instant::now();
        while !self.stop.load(Ordering::Relaxed) {
            std::thread::sleep(Duration::from_millis(200));
            let enabled = lock(&self.config).enabled;
            let signed_in = self.social.session_token().is_some();
            let party = party_size(&self.social) >= 2;
            let game = game_running();
            let want = enabled && signed_in && party && !game;
            let current = lock(&self.conn).clone();
            match current {
                None if want => {
                    if Instant::now() < retry_at {
                        continue;
                    }
                    self.set_status("Connecting...");
                    let me = self.clone();
                    match Connection::open(&self.social, "launcher", self.flags(), move |event| me.on_event(event)) {
                        Ok(conn) => {
                            let conn = Arc::new(conn);
                            conn.keepalive(self.flags());
                            next_ping = Instant::now() + Duration::from_millis(conn.keepalive_millis);
                            *lock(&self.conn) = Some(conn);
                            connected_at = Instant::now();
                            backoff = Duration::from_secs(3);
                            self.start_audio();
                        }
                        Err(e) => {
                            let wait = if e.status == 403 || e.status == 429 { Duration::from_secs(60) } else { backoff };
                            backoff = (backoff * 2).min(Duration::from_secs(30));
                            retry_at = Instant::now() + wait;
                            self.set_status(e.message);
                        }
                    }
                }
                None => {
                    self.set_status(if !enabled {
                        "Voice chat is off"
                    } else if game {
                        "The game has the voice while it runs"
                    } else if !party {
                        "Join a party and you're in voice"
                    } else {
                        "Sign in to use voice chat"
                    });
                }
                Some(conn) if !want => {
                    let _ = conn;
                    self.disconnect(true);
                }
                Some(conn) => {
                    if !conn.is_open() {
                        // kicked: the reason is already the status
                        self.disconnect(false);
                        retry_at = Instant::now() + Duration::from_secs(60);
                        continue;
                    }
                    let age_ms = conn.keepalive_millis;
                    if Instant::now() >= next_ping {
                        conn.keepalive(self.flags());
                        next_ping = Instant::now() + Duration::from_millis(age_ms);
                    }
                    if !conn.ever_answered() {
                        // no pong at all: UDP is blocked somewhere on the way
                        if connected_at.elapsed() > Duration::from_secs(8) {
                            self.set_status("Can't reach the voice server (UDP 25600 blocked?)");
                            self.disconnect(true);
                            retry_at = Instant::now() + Duration::from_secs(30);
                        }
                    } else if !conn.healthy() {
                        self.set_status("Voice connection lost - reconnecting");
                        self.disconnect(false);
                        retry_at = Instant::now() + backoff;
                    } else {
                        let mates = conn.mates();
                        let rtt = conn.rtt();
                        let c = self.config();
                        let mode = if c.deafened {
                            " \u{b7} deafened"
                        } else if c.muted {
                            " \u{b7} muted"
                        } else if self.no_mic.load(Ordering::Relaxed) {
                            " \u{b7} no microphone"
                        } else {
                            ""
                        };
                        self.set_status(format!(
                            "In voice \u{b7} {mates} {} \u{b7} {rtt} ms{mode}",
                            if mates == 1 { "other" } else { "others" }
                        ));
                    }
                }
            }
        }
    }

    fn disconnect(&self, leave: bool) {
        let conn = lock(&self.conn).take();
        self.audio_gen.fetch_add(1, Ordering::Relaxed);
        lock(&self.speakers).clear();
        lock(&self.mic).clear();
        self.talking.store(false, Ordering::Relaxed);
        if let Some(conn) = conn {
            conn.shutdown();
            if leave {
                self.social.voice_leave("launcher");
            }
        }
    }

    fn on_event(&self, event: Event) {
        match event {
            Event::Kicked(reason) => self.set_status(if reason.is_empty() { "Removed from voice chat".into() } else { reason }),
            Event::Audio { speaker, seq, end, opus, .. } => self.on_audio(speaker, seq, end, &opus),
        }
    }

    /// One frame from someone: decoded into their buffer (with concealment for up to 3 lost frames).
    fn on_audio(&self, speaker: String, seq: u32, end: bool, opus: &[u8]) {
        if lock(&self.config).deafened {
            return;
        }
        let mut speakers = lock(&self.speakers);
        if !speakers.contains_key(&speaker) {
            let Ok(decoder) = opus::Decoder::new(RATE, opus::Channels::Mono) else { return };
            speakers.insert(speaker.clone(), Speaker { decoder, pcm: VecDeque::new(), next_seq: None, primed: false, last: Instant::now() });
        }
        let Some(s) = speakers.get_mut(&speaker) else { return };
        let mut pcm = [0i16; FRAME * 6];
        let mut lost_pcm = [0i16; FRAME];
        if let Some(expected) = s.next_seq {
            if seq < expected && expected - seq < 1000 {
                return; // late
            }
            let lost = seq.wrapping_sub(expected);
            if (1..=3).contains(&lost) {
                for i in 0..lost {
                    // the last lost frame can come back from this packet's FEC, the others are concealed
                    let n = if i + 1 == lost { s.decoder.decode(opus, &mut lost_pcm, true) } else { s.decoder.decode(&[], &mut lost_pcm, false) };
                    if let Ok(n) = n {
                        s.pcm.extend(lost_pcm[..n.min(FRAME)].iter().map(|v| *v as f32 / 32768.0));
                    }
                }
            }
        }
        // the end-of-speech packet is only a marker: decoding it would append ~120 ms of concealment (a quiet tail that sounds like hum)
        if !end {
            if let Ok(n) = s.decoder.decode(opus, &mut pcm, false) {
                s.pcm.extend(pcm[..n.min(pcm.len())].iter().map(|v| *v as f32 / 32768.0));
            }
        }
        s.next_seq = if end { None } else { Some(seq.wrapping_add(1)) };
        s.last = Instant::now();
        if s.pcm.len() > FRAME * 12 {
            let drop = s.pcm.len() - FRAME * 4;
            s.pcm.drain(..drop);
        }
        if end || s.pcm.len() >= FRAME * 2 {
            s.primed = true;
        }
        speakers.retain(|_, s| s.last.elapsed() < Duration::from_secs(30));
    }

    /// One mixed 48 kHz sample of everyone (the output callback pulls these).
    fn mix_into(speakers: &mut HashMap<String, Speaker>, out: &mut [f32]) {
        out.iter_mut().for_each(|v| *v = 0.0);
        for s in speakers.values_mut() {
            if !s.primed {
                continue;
            }
            for v in out.iter_mut() {
                match s.pcm.pop_front() {
                    Some(x) => *v += x,
                    None => {
                        s.primed = false;
                        break;
                    }
                }
            }
        }
    }

    /// (Re)starts the audio thread for the current devices.
    fn start_audio(self: &Arc<Self>) {
        let generation = self.audio_gen.fetch_add(1, Ordering::Relaxed) + 1;
        let me = self.clone();
        let _ = std::thread::Builder::new().name("velo-voice-audio".into()).spawn(move || me.run_audio(generation));
        let me = self.clone();
        let _ = std::thread::Builder::new().name("velo-voice-send".into()).spawn(move || me.run_send(generation));
    }

    fn alive(&self, generation: u64) -> bool {
        self.audio_gen.load(Ordering::Relaxed) == generation && !self.stop.load(Ordering::Relaxed)
    }

    fn run_audio(self: Arc<Self>, generation: u64) {
        let c = self.config();
        let host = cpal::default_host();
        let pick = |devices: Option<Vec<cpal::Device>>, wanted: &Option<String>| {
            wanted.as_ref().and_then(|w| devices.into_iter().flatten().find(|d| d.name().ok().is_some_and(|n| loose_match(w, &n))))
        };
        let input = pick(host.input_devices().ok().map(Iterator::collect), &c.input_device).or_else(|| host.default_input_device());
        let output = pick(host.output_devices().ok().map(Iterator::collect), &c.output_device).or_else(|| host.default_output_device());
        let input_stream = input.and_then(|d| self.clone().open_input(&d, generation));
        self.no_mic.store(input_stream.is_none(), Ordering::Relaxed);
        let output_stream = output.and_then(|d| self.clone().open_output(&d, generation));
        if output_stream.is_none() {
            eprintln!("[voice] no output device");
        }
        while self.alive(generation) {
            std::thread::sleep(Duration::from_millis(100));
        }
        drop(input_stream);
        drop(output_stream);
    }

    fn open_input(self: Arc<Self>, device: &cpal::Device, generation: u64) -> Option<cpal::Stream> {
        let supported = device.default_input_config().ok()?;
        let format = supported.sample_format();
        let config: cpal::StreamConfig = supported.into();
        let stream = match format {
            SampleFormat::F32 => self.build_input::<f32>(device, &config, generation),
            SampleFormat::I16 => self.build_input::<i16>(device, &config, generation),
            SampleFormat::U16 => self.build_input::<u16>(device, &config, generation),
            SampleFormat::I32 => self.build_input::<i32>(device, &config, generation),
            _ => None,
        }?;
        stream.play().ok()?;
        Some(stream)
    }

    fn build_input<T: SizedSample>(self: Arc<Self>, device: &cpal::Device, config: &cpal::StreamConfig, generation: u64) -> Option<cpal::Stream>
    where
        f32: FromSample<T>,
    {
        let channels = config.channels.max(1) as usize;
        let mut resampler = Resampler::new(config.sample_rate.0 as f64 / RATE as f64);
        let me = self.clone();
        let mut mono = Vec::new();
        let mut out = Vec::new();
        device
            .build_input_stream(
                config,
                move |data: &[T], _: &cpal::InputCallbackInfo| {
                    if !me.alive(generation) {
                        return;
                    }
                    mono.clear();
                    for frame in data.chunks(channels) {
                        mono.push(frame.iter().map(|s| f32::from_sample(*s)).sum::<f32>() / channels as f32);
                    }
                    out.clear();
                    resampler.push(&mono, &mut out);
                    let mut mic = lock(&me.mic);
                    mic.extend(out.iter().copied());
                    if mic.len() > RATE as usize {
                        let drop = mic.len() - RATE as usize / 2;
                        mic.drain(..drop);
                    }
                },
                |e| eprintln!("[voice] microphone: {e}"),
                None,
            )
            .ok()
    }

    fn open_output(self: Arc<Self>, device: &cpal::Device, generation: u64) -> Option<cpal::Stream> {
        let supported = device.default_output_config().ok()?;
        let format = supported.sample_format();
        let config: cpal::StreamConfig = supported.into();
        let stream = match format {
            SampleFormat::F32 => self.build_output::<f32>(device, &config, generation),
            SampleFormat::I16 => self.build_output::<i16>(device, &config, generation),
            SampleFormat::U16 => self.build_output::<u16>(device, &config, generation),
            SampleFormat::I32 => self.build_output::<i32>(device, &config, generation),
            _ => None,
        }?;
        stream.play().ok()?;
        Some(stream)
    }

    fn build_output<T: SizedSample + FromSample<f32>>(
        self: Arc<Self>,
        device: &cpal::Device,
        config: &cpal::StreamConfig,
        generation: u64,
    ) -> Option<cpal::Stream> {
        let channels = config.channels.max(1) as usize;
        let mut puller = Puller::new(RATE as f64 / config.sample_rate.0 as f64);
        let me = self.clone();
        let mut block = Vec::new();
        device
            .build_output_stream(
                config,
                move |data: &mut [T], _: &cpal::OutputCallbackInfo| {
                    let frames = data.len() / channels;
                    let deafened = lock(&me.config).deafened;
                    if !me.alive(generation) || deafened {
                        data.iter_mut().for_each(|v| *v = T::from_sample(0.0f32));
                        return;
                    }
                    let (gain, limiter) = {
                        let c = lock(&me.config);
                        (c.output_volume, c.limiter)
                    };
                    let mut speakers = lock(&me.speakers);
                    let mut i = 0;
                    puller.pull(frames, &mut |n| {
                        block.resize(n, 0.0);
                        Engine::mix_into(&mut speakers, &mut block);
                        block.iter_mut().for_each(|v| *v = if limiter { soft_limit(*v * gain) } else { (*v * gain).clamp(-1.0, 1.0) });
                        block.clone()
                    }, &mut |v| {
                        let s = T::from_sample(v);
                        for c in 0..channels {
                            data[i * channels + c] = s;
                        }
                        i += 1;
                    });
                },
                |e| eprintln!("[voice] speakers: {e}"),
                None,
            )
            .ok()
    }

    /// Voice activity (auto sensitivity: noise floor + 10 dB) -> Opus 32 kbit/s with FEC -> the relay.
    fn run_send(self: Arc<Self>, generation: u64) {
        let Ok(mut encoder) = opus::Encoder::new(RATE, opus::Channels::Mono, opus::Application::Voip) else { return };
        let _ = encoder.set_bitrate(opus::Bitrate::Bits(32_000));
        let _ = encoder.set_inband_fec(true);
        let _ = encoder.set_packet_loss_perc(8);
        let mut recent = VecDeque::from(vec![-60f32; 100]);
        let mut hang = 0u32;
        let mut gate_open = false;
        let mut high_pass = HighPass::new(90.0);
        let mut seq = 0u32;
        let mut frame = [0i16; FRAME];
        let mut packet = [0u8; 1000];
        let mut was_talking = false;
        while self.alive(generation) {
            let samples: Option<Vec<f32>> = {
                let mut mic = lock(&self.mic);
                (mic.len() >= FRAME).then(|| mic.drain(..FRAME).collect())
            };
            let Some(mut samples) = samples else {
                std::thread::sleep(Duration::from_millis(5));
                continue;
            };
            let c = self.config();
            for v in samples.iter_mut() {
                let x = if c.high_pass { high_pass.process(*v) } else { *v };
                *v = (x * c.input_volume).clamp(-1.0, 1.0);
            }
            let energy = samples.iter().map(|v| v * v).sum::<f32>() / FRAME as f32;
            let db = 10.0 * energy.max(1e-9).log10();
            // the room's noise floor = the quietest frame of the last 2 s (it cannot creep up while someone talks)
            recent.pop_front();
            recent.push_back(db);
            let floor = recent.iter().copied().fold(f32::MAX, f32::min);
            // open 10 dB over the floor, stay open down to 6 dB over it
            let (open_at, close_at) = if c.auto_sensitivity {
                ((floor + 10.0).clamp(-62.0, -22.0), (floor + 6.0).clamp(-66.0, -26.0))
            } else {
                (c.threshold, c.threshold - 4.0)
            };
            let open = !c.muted && !c.deafened;
            if open && db > if gate_open { close_at } else { open_at } {
                hang = 15; // 300 ms
            } else if hang > 0 {
                hang -= 1;
            }
            let talking = open && hang > 0;
            gate_open = talking;
            if talking && !was_talking {
                // 5 ms fade-in: the gate opening never clicks
                let n = (RATE as usize * 5 / 1000).min(samples.len());
                for (i, v) in samples.iter_mut().take(n).enumerate() {
                    *v *= i as f32 / n as f32;
                }
            }
            self.talking.store(talking, Ordering::Relaxed);
            let Some(conn) = lock(&self.conn).clone() else { continue };
            if talking || was_talking {
                for (o, v) in frame.iter_mut().zip(&samples) {
                    *o = (v.clamp(-1.0, 1.0) * 32767.0) as i16;
                }
                if let Ok(n) = encoder.encode(&frame, &mut packet) {
                    conn.send_audio(seq, !talking, &packet[..n]);
                    seq = seq.wrapping_add(1);
                }
            }
            was_talking = talking;
        }
        self.talking.store(false, Ordering::Relaxed);
    }
}

/// Second-order Butterworth high-pass.
struct HighPass {
    b: [f32; 3],
    a: [f32; 2],
    z: [f32; 2],
}

impl HighPass {
    fn new(hz: f32) -> Self {
        let w = 2.0 * std::f32::consts::PI * hz / RATE as f32;
        let alpha = w.sin() / (2.0 * std::f32::consts::FRAC_1_SQRT_2);
        let a0 = 1.0 + alpha;
        let c = w.cos();
        HighPass { b: [(1.0 + c) / 2.0 / a0, -(1.0 + c) / a0, (1.0 + c) / 2.0 / a0], a: [-2.0 * c / a0, (1.0 - alpha) / a0], z: [0.0; 2] }
    }

    fn process(&mut self, x: f32) -> f32 {
        let y = self.b[0] * x + self.z[0];
        self.z[0] = self.b[1] * x - self.a[0] * y + self.z[1];
        self.z[1] = self.b[2] * x - self.a[1] * y;
        y
    }
}

/// Transparent up to 0.8, then bends towards 1 (never clips hard).
fn soft_limit(x: f32) -> f32 {
    const KNEE: f32 = 0.8;
    let a = x.abs();
    if a <= KNEE {
        x
    } else {
        x.signum() * (KNEE + (1.0 - KNEE) * ((a - KNEE) / (1.0 - KNEE)).tanh())
    }
}

/// Streaming linear resampler: `ratio` input samples per output sample.
struct Resampler {
    ratio: f64,
    t: f64,
    prev: f32,
}

impl Resampler {
    fn new(ratio: f64) -> Self {
        Resampler { ratio: ratio.max(1e-3), t: 0.0, prev: 0.0 }
    }

    fn push(&mut self, input: &[f32], out: &mut Vec<f32>) {
        for &cur in input {
            while self.t < 1.0 {
                out.push(self.prev + (cur - self.prev) * self.t as f32);
                self.t += self.ratio;
            }
            self.t -= 1.0;
            self.prev = cur;
        }
    }
}

/// The same, pulled: 48 kHz blocks in, `frames` device samples out.
struct Puller {
    ratio: f64,
    t: f64,
    prev: f32,
    cur: f32,
    pending: VecDeque<f32>,
}

impl Puller {
    fn new(ratio: f64) -> Self {
        Puller { ratio: ratio.max(1e-3), t: 0.0, prev: 0.0, cur: 0.0, pending: VecDeque::new() }
    }

    fn pull(&mut self, frames: usize, source: &mut dyn FnMut(usize) -> Vec<f32>, sink: &mut dyn FnMut(f32)) {
        let mut done = 0;
        while done < frames {
            while self.t < 1.0 && done < frames {
                sink(self.prev + (self.cur - self.prev) * self.t as f32);
                self.t += self.ratio;
                done += 1;
            }
            if done >= frames {
                break;
            }
            self.t -= 1.0;
            if self.pending.is_empty() {
                let need = ((frames - done) as f64 * self.ratio).ceil() as usize + 2;
                self.pending.extend(source(need));
            }
            self.prev = self.cur;
            self.cur = self.pending.pop_front().unwrap_or(0.0);
        }
    }
}
