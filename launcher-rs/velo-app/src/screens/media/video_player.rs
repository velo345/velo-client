//! `velo.client.clips.core.VideoPlayer` (shared with the game): FFmpeg decodes the picture to raw BGRA (scaled down to
//! what's shown) and the sound to PCM in two processes; the sound plays and is the clock the picture follows.

use std::collections::VecDeque;
use std::io::Read;
use std::path::PathBuf;
use std::process::{Child, ChildStdout, Command, Stdio};
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, Ordering::SeqCst};
use std::sync::{Arc, Condvar, Mutex, MutexGuard};
use std::time::{Duration, Instant};
use velo_core::media::clip_tools::{self, Info};

const RATE: u32 = 48_000;
const QUEUE: usize = 6;
/// The sound waiting to be played (samples): a fifth of a second of stereo.
const LINE_SAMPLES: usize = RATE as usize / 5 * 2;

fn lock<T>(m: &Mutex<T>) -> MutexGuard<'_, T> {
    m.lock().unwrap_or_else(|e| e.into_inner())
}

/// One decoded picture; `data` is width * height * 4 bytes (BGRA).
pub struct Frame {
    pub data: Vec<u8>,
    pub width: usize,
    pub height: usize,
    pub pts: f64,
}

/// What the player and its decoding threads share.
struct Common {
    ffmpeg: PathBuf,
    source: String,
    info: Info,
    width: usize,
    height: usize,
    fps: f64,
    pool: Mutex<Vec<Frame>>,
    playing: AtomicBool,
    /// `f32` bits.
    volume: AtomicU32,
    muted: AtomicBool,
    error: Mutex<Option<String>>,
    /// `f64` bits: where the trimmed part ends.
    range_to: AtomicU64,
    held: AtomicU64,
}

impl Common {
    fn range_to(&self) -> f64 {
        f64::from_bits(self.range_to.load(SeqCst))
    }

    fn held(&self) -> f64 {
        f64::from_bits(self.held.load(SeqCst))
    }

    fn set_held(&self, at: f64) {
        self.held.store(at.to_bits(), SeqCst);
    }

    fn playing(&self) -> bool {
        self.playing.load(SeqCst)
    }

    fn gain(&self) -> f32 {
        if self.muted.load(SeqCst) {
            0.0
        } else {
            f32::from_bits(self.volume.load(SeqCst))
        }
    }

    fn recycle(&self, frame: Frame) {
        let mut pool = lock(&self.pool);
        if frame.width == self.width && frame.height == self.height && pool.len() < QUEUE + 4 {
            pool.push(frame);
        }
    }
}

struct Clock {
    use_audio: bool,
    line_open: bool,
    wall_start: Instant,
    wall_base: f64,
    wall_running: bool,
}

/// One pair of FFmpeg processes from one spot.
struct Session {
    start: f64,
    frames: Mutex<VecDeque<Frame>>,
    space: Condvar,
    processes: Mutex<Vec<Child>>,
    stopped: AtomicBool,
    video_done: AtomicBool,
    audio_done: AtomicBool,
    shown_first: AtomicBool,
    /// `f64` bits.
    last_pts: AtomicU64,
    clock: Mutex<Clock>,
    sound: Mutex<VecDeque<i16>>,
    /// Stereo frames the sound card has taken (twice: samples).
    played: AtomicU64,
}

impl Session {
    /// Seconds into the clip by the sound card (or the wall clock); -1 before the sound has started.
    fn time(&self, c: &Common) -> f64 {
        let clock = lock(&self.clock);
        if clock.use_audio {
            if !clock.line_open {
                return if c.playing() { -1.0 } else { c.held() };
            }
            return self.start + (self.played.load(SeqCst) / 2) as f64 / f64::from(RATE);
        }
        if clock.wall_running {
            clock.wall_base + clock.wall_start.elapsed().as_secs_f64()
        } else {
            clock.wall_base
        }
    }

    fn pause(&self) {
        let mut clock = lock(&self.clock);
        if clock.wall_running {
            clock.wall_base += clock.wall_start.elapsed().as_secs_f64();
            clock.wall_running = false;
        }
    }

    fn resume(&self) {
        let mut clock = lock(&self.clock);
        if !clock.wall_running {
            clock.wall_start = Instant::now();
            clock.wall_running = true;
        }
    }

    /// Without (any more) sound: the picture runs on the wall clock from `base`.
    fn wall_clock(&self, c: &Common, base: f64) {
        let mut clock = lock(&self.clock);
        clock.use_audio = false;
        clock.wall_base = base;
        clock.wall_start = Instant::now();
        clock.wall_running = c.playing();
    }

    fn stopped(&self) -> bool {
        self.stopped.load(SeqCst)
    }

    /// Starts FFmpeg and hands back its output, unless the session is over already.
    fn spawn(&self, c: &Common, args: &[String]) -> std::io::Result<Option<ChildStdout>> {
        let mut command = Command::new(&c.ffmpeg);
        command.args(["-hide_banner", "-loglevel", "error", "-nostdin"]).args(args).stdin(Stdio::null()).stdout(Stdio::piped()).stderr(Stdio::null());
        #[cfg(windows)]
        {
            use std::os::windows::process::CommandExt;
            command.creation_flags(0x0800_0000);
        }
        let mut child = command.spawn()?;
        let mut processes = lock(&self.processes);
        if self.stopped() {
            let _ = child.kill();
            let _ = child.wait();
            return Ok(None);
        }
        let out = child.stdout.take();
        processes.push(child);
        Ok(out)
    }

    fn stop(&self, c: &Common) {
        self.stopped.store(true, SeqCst);
        for mut child in lock(&self.processes).drain(..) {
            let _ = child.kill();
            let _ = child.wait();
        }
        lock(&self.sound).clear();
        let left: Vec<Frame> = lock(&self.frames).drain(..).collect();
        for frame in left {
            c.recycle(frame);
        }
        self.space.notify_all();
    }
}

/// FFmpeg's input arguments for `source` starting at `at`: links reconnect on hiccups instead of ending.
fn input(source: &str, at: f64) -> Vec<String> {
    let mut args: Vec<&str> = Vec::new();
    if source.starts_with("http://") || source.starts_with("https://") {
        // ... but give up after 15 s without data, so a dead link ends with an error instead of loading forever
        args.extend(["-reconnect", "1", "-reconnect_streamed", "1", "-reconnect_delay_max", "4", "-rw_timeout", "15000000"]);
    }
    let at = clip_tools::fmt(at);
    args.extend(["-ss", &at, "-i", source]);
    args.into_iter().map(str::to_string).collect()
}

fn decode_video(c: Arc<Common>, s: Arc<Session>) {
    let mut args = input(&c.source, s.start);
    let filter = format!("scale={}:{}:flags=bilinear,fps={}", c.width, c.height, clip_tools::fmt(c.fps));
    args.extend(["-an", "-sn", "-vf", &filter, "-pix_fmt", "bgra", "-f", "rawvideo", "-"].map(str::to_string));
    match s.spawn(&c, &args) {
        Ok(Some(mut out)) => {
            let size = c.width * c.height * 4;
            let mut n = 0u64;
            while !s.stopped() {
                let mut frame = lock(&c.pool).pop().unwrap_or_else(|| Frame { data: vec![0; size], width: c.width, height: c.height, pts: 0.0 });
                if out.read_exact(&mut frame.data).is_err() {
                    break;
                }
                frame.pts = s.start + n as f64 / c.fps;
                n += 1;
                s.last_pts.store(frame.pts.to_bits(), SeqCst);
                // waits while the queue is full (paused, or decoding ahead)
                let mut frames = lock(&s.frames);
                while frames.len() >= QUEUE && !s.stopped() {
                    frames = s.space.wait_timeout(frames, Duration::from_millis(100)).map_or_else(|e| e.into_inner().0, |r| r.0);
                }
                if !s.stopped() {
                    frames.push_back(frame);
                }
            }
        }
        Ok(None) => {}
        Err(e) => {
            if !s.stopped() {
                *lock(&c.error) = Some(format!("Couldn't play the clip: {e}"));
            }
        }
    }
    s.video_done.store(true, SeqCst);
}

/// The sound card's side: takes samples while playing, counting what it took.
struct Speaker {
    c: Arc<Common>,
    s: Arc<Session>,
    block: VecDeque<i16>,
}

impl Iterator for Speaker {
    type Item = i16;

    fn next(&mut self) -> Option<i16> {
        if self.s.stopped() {
            return None;
        }
        if !self.c.playing() {
            return Some(0);
        }
        if self.block.is_empty() {
            let mut sound = lock(&self.s.sound);
            let take = sound.len().min(512) & !1;
            self.block.extend(sound.drain(..take));
        }
        match self.block.pop_front() {
            Some(sample) => {
                self.s.played.fetch_add(1, SeqCst);
                Some((f32::from(sample) * self.c.gain()) as i16)
            }
            None => Some(0),
        }
    }
}

impl rodio::Source for Speaker {
    fn current_frame_len(&self) -> Option<usize> {
        None
    }

    fn channels(&self) -> u16 {
        2
    }

    fn sample_rate(&self) -> u32 {
        RATE
    }

    fn total_duration(&self) -> Option<Duration> {
        None
    }
}

fn play_audio(c: Arc<Common>, s: Arc<Session>) {
    let mut args = input(&c.source, s.start);
    let rate = RATE.to_string();
    args.extend(["-vn", "-sn", "-ac", "2", "-ar", &rate, "-f", "s16le", "-"].map(str::to_string));
    let out = match s.spawn(&c, &args) {
        Ok(Some(out)) => out,
        Ok(None) => return,
        Err(_) => return s.wall_clock(&c, s.start),
    };
    // no sound device after all: the picture runs on the wall clock
    let Ok((_stream, handle)) = rodio::OutputStream::try_default() else { return s.wall_clock(&c, s.start) };
    let Ok(sink) = rodio::Sink::try_new(&handle) else { return s.wall_clock(&c, s.start) };
    sink.append(Speaker { c: c.clone(), s: s.clone(), block: VecDeque::new() });
    lock(&s.clock).line_open = true;
    feed(&c, &s, out);
    // the stream stays open (and silent) until the session is over
    while !s.stopped() && lock(&s.clock).use_audio {
        std::thread::sleep(Duration::from_millis(20));
    }
}

fn feed(c: &Common, s: &Session, mut out: ChildStdout) {
    let mut buffer = vec![0u8; RATE as usize / 50 * 4];
    let mut written = 0u64;
    while !s.stopped() {
        let mut read = 0;
        while read < buffer.len() {
            match out.read(&mut buffer[read..]) {
                Ok(0) | Err(_) => break,
                Ok(n) => read += n,
            }
        }
        if read == 0 {
            break;
        }
        // never fill the line while it's stopped
        while (!c.playing() || lock(&s.sound).len() >= LINE_SAMPLES) && !s.stopped() {
            std::thread::sleep(Duration::from_millis(10));
        }
        let whole = read - read % 4;
        lock(&s.sound).extend(buffer[..whole].chunks_exact(2).map(|b| i16::from_le_bytes([b[0], b[1]])));
        written += whole as u64;
    }
    // drain
    while !s.stopped() && !lock(&s.sound).is_empty() {
        std::thread::sleep(Duration::from_millis(10));
    }
    let heard = s.start + written as f64 / 4.0 / f64::from(RATE);
    if !s.stopped() && heard < c.range_to().min(c.info.seconds) - 1.5 {
        // The sound stopped early (a stream that broke off, or never delivered): the clock was the sound line, so the
        // picture would freeze there - it goes on by the wall clock from where it is now.
        let now = s.start + (s.played.load(SeqCst) / 2) as f64 / f64::from(RATE);
        s.wall_clock(c, s.start.max(now));
        return;
    }
    s.audio_done.store(true, SeqCst);
}

pub struct VideoPlayer {
    common: Arc<Common>,
    session: Option<Arc<Session>>,
    range_from: f64,
    ended: bool,
    released: bool,
}

impl VideoPlayer {
    /// `info` is the probe of `source` (it blocks briefly: do it off the UI thread); `max_width` caps the decoded size.
    pub fn new(ffmpeg: PathBuf, source: String, info: Info, max_width: i32) -> VideoPlayer {
        let w = (max_width.min(info.width).max(2) & !1) as usize;
        let h = ((((f64::from(info.height) * w as f64 / f64::from(info.width.max(1))) + 0.5).floor() as usize).max(2)) & !1;
        let fps = if info.fps > 1.0 { info.fps.min(60.0) } else { 30.0 };
        let common = Arc::new(Common {
            ffmpeg,
            source,
            info,
            width: w,
            height: h,
            fps,
            pool: Mutex::default(),
            playing: AtomicBool::new(false),
            volume: AtomicU32::new(0.8f32.to_bits()),
            muted: AtomicBool::new(false),
            error: Mutex::default(),
            // an unknown length plays until the stream ends
            range_to: AtomicU64::new((if info.seconds > 0.0 { info.seconds } else { f64::MAX }).to_bits()),
            held: AtomicU64::new(0f64.to_bits()),
        });
        let mut player = VideoPlayer { common, session: None, range_from: 0.0, ended: false, released: false };
        player.start(0.0, false);
        player
    }

    fn length(&self) -> f64 {
        if self.common.info.seconds > 0.0 {
            self.common.info.seconds
        } else {
            f64::MAX
        }
    }

    pub fn width(&self) -> usize {
        self.common.width
    }

    pub fn height(&self) -> usize {
        self.common.height
    }

    pub fn duration(&self) -> f64 {
        self.common.info.seconds
    }

    pub fn error(&self) -> Option<String> {
        lock(&self.common.error).clone()
    }

    pub fn playing(&self) -> bool {
        self.common.playing()
    }

    pub fn volume(&self) -> f32 {
        f32::from_bits(self.common.volume.load(SeqCst))
    }

    pub fn set_volume(&self, value: f32) {
        self.common.volume.store(value.clamp(0.0, 1.0).to_bits(), SeqCst);
    }

    pub fn muted(&self) -> bool {
        self.common.muted.load(SeqCst)
    }

    pub fn set_muted(&self, value: bool) {
        self.common.muted.store(value, SeqCst);
    }

    pub fn play(&mut self) {
        if self.released {
            return;
        }
        if self.ended || self.position() >= self.common.range_to() - 0.05 {
            return self.start(self.range_from, true);
        }
        let Some(s) = self.session.clone() else { return self.start(self.common.held(), true) };
        self.common.playing.store(true, SeqCst);
        s.resume();
    }

    pub fn pause(&mut self) {
        if let Some(s) = &self.session {
            let clock = s.time(&self.common);
            if clock >= 0.0 {
                self.common.set_held(clock);
            }
            s.pause();
        }
        self.common.playing.store(false, SeqCst);
    }

    pub fn toggle(&mut self) {
        if self.playing() {
            self.pause();
        } else {
            self.play();
        }
    }

    /// Jumps to `seconds` (kept inside the trimmed range); keeps playing if it was.
    pub fn seek(&mut self, seconds: f64) {
        let at = seconds.min(self.common.range_to() - 0.02).max(self.range_from);
        let playing = self.playing();
        self.start(at, playing);
    }

    /// Plays only `from..to` (the trim marks).
    pub fn set_range(&mut self, from: f64, to: f64) {
        self.range_from = from.min(self.length()).max(0.0);
        let to = to.min(self.length()).max(self.range_from + 0.1);
        self.common.range_to.store(to.to_bits(), SeqCst);
    }

    /// Where playback is now (seconds).
    pub fn position(&self) -> f64 {
        match &self.session {
            Some(s) if self.playing() => {
                let clock = s.time(&self.common);
                if clock < 0.0 {
                    self.common.held()
                } else {
                    clock
                }
            }
            _ => self.common.held(),
        }
    }

    /// The picture to show now, or None when the one already shown is still right. Pass it back to `recycle` once
    /// copied. Also notices the end of the clip / trimmed range.
    pub fn frame(&mut self) -> Option<Frame> {
        let c = &self.common;
        let s = self.session.as_ref()?;
        if !c.playing() {
            // paused (or just seeked while paused): show the first picture at the spot once
            if !s.shown_first.load(SeqCst) {
                let first = lock(&s.frames).pop_front();
                if first.is_some() {
                    s.shown_first.store(true, SeqCst);
                    s.space.notify_all();
                }
                return first;
            }
            return None;
        }
        let now = s.time(c);
        if now < 0.0 {
            return None;
        }
        let empty = lock(&s.frames).is_empty();
        let last = f64::from_bits(s.last_pts.load(SeqCst));
        if now >= c.range_to() || s.video_done.load(SeqCst) && empty && (now > last + 0.2 || s.audio_done.load(SeqCst)) {
            c.playing.store(false, SeqCst);
            self.ended = true;
            c.set_held(now.min(c.range_to()));
            s.pause();
            return None;
        }
        let mut best = None;
        let mut frames = lock(&s.frames);
        while frames.front().is_some_and(|f| f.pts <= now) {
            if let Some(older) = std::mem::replace(&mut best, frames.pop_front()) {
                c.recycle(older);
            }
        }
        drop(frames);
        if best.is_some() {
            s.shown_first.store(true, SeqCst);
            s.space.notify_all();
        }
        best
    }

    pub fn recycle(&self, frame: Frame) {
        self.common.recycle(frame);
    }

    /// Stops everything (processes, sound); the player can't be used after.
    pub fn release(&mut self) {
        self.released = true;
        self.common.playing.store(false, SeqCst);
        if let Some(s) = self.session.take() {
            s.stop(&self.common);
        }
    }

    fn start(&mut self, at: f64, play: bool) {
        if self.released {
            return;
        }
        if let Some(old) = self.session.take() {
            old.stop(&self.common);
        }
        self.ended = false;
        self.common.set_held(at);
        self.common.playing.store(play, SeqCst);
        let use_audio = self.common.info.audio;
        let session = Arc::new(Session {
            start: at,
            frames: Mutex::default(),
            space: Condvar::new(),
            processes: Mutex::default(),
            stopped: AtomicBool::new(false),
            video_done: AtomicBool::new(false),
            audio_done: AtomicBool::new(false),
            shown_first: AtomicBool::new(false),
            last_pts: AtomicU64::new(0f64.to_bits()),
            clock: Mutex::new(Clock { use_audio, line_open: false, wall_start: Instant::now(), wall_base: at, wall_running: play }),
            sound: Mutex::default(),
            played: AtomicU64::new(0),
        });
        self.session = Some(session.clone());
        let (c, s) = (self.common.clone(), session.clone());
        let _ = std::thread::Builder::new().name("velo-video-decode".into()).spawn(move || decode_video(c, s));
        if use_audio {
            let c = self.common.clone();
            let _ = std::thread::Builder::new().name("velo-video-audio".into()).spawn(move || play_audio(c, session));
        }
    }
}

impl Drop for VideoPlayer {
    fn drop(&mut self) {
        self.release();
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// A silent test clip (no audio: nothing may come out of the speakers), when this PC has an FFmpeg.
    #[test]
    fn decodes_seeks_and_stops_at_the_trim_end() {
        let ffmpeg = PathBuf::from("ffmpeg");
        let dir = std::env::temp_dir().join(format!("velo-player-test-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let clip = dir.join("clip.mp4");
        let made = Command::new(&ffmpeg)
            .args(["-hide_banner", "-loglevel", "error", "-y", "-f", "lavfi", "-i", "testsrc=duration=2:size=320x180:rate=30", "-pix_fmt", "yuv420p"])
            .arg(&clip)
            .status();
        if !made.is_ok_and(|s| s.success()) {
            eprintln!("no FFmpeg here: skipped");
            let _ = std::fs::remove_dir_all(&dir);
            return;
        }
        let info = clip_tools::probe(&ffmpeg, &clip.to_string_lossy()).unwrap();
        let mut p = VideoPlayer::new(ffmpeg, clip.to_string_lossy().into_owned(), info, 1600);
        assert_eq!((p.width(), p.height()), (320, 180));
        assert!((p.duration() - 2.0).abs() < 0.05);
        let wait = |p: &mut VideoPlayer| {
            let until = Instant::now() + Duration::from_secs(8);
            loop {
                if let Some(f) = p.frame() {
                    return f;
                }
                assert!(Instant::now() < until, "no frame");
                std::thread::sleep(Duration::from_millis(5));
            }
        };
        // paused: the first picture, once
        let first = wait(&mut p);
        assert_eq!(first.data.len(), 320 * 180 * 4);
        assert_eq!(first.pts, 0.0);
        p.recycle(first);
        assert!(p.frame().is_none());
        // a trimmed range: from the seek to its end, then it stops there
        p.set_range(0.5, 1.2);
        p.seek(0.0);
        assert_eq!(p.position(), 0.5);
        let at = wait(&mut p);
        assert!((at.pts - 0.5).abs() < 0.001);
        p.play();
        assert!(p.playing());
        let until = Instant::now() + Duration::from_secs(8);
        let mut shown = 0;
        while p.playing() {
            if let Some(f) = p.frame() {
                shown += 1;
                p.recycle(f);
            }
            assert!(Instant::now() < until, "never ended");
            std::thread::sleep(Duration::from_millis(5));
        }
        assert!(shown > 5, "{shown} frames");
        assert!((p.position() - 1.2).abs() < 0.05, "{}", p.position());
        p.release();
        std::fs::remove_dir_all(&dir).unwrap();
    }
}
