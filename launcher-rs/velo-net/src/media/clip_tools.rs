//! The mod's `clips/core/ClipTools` (the launcher build copies that package): FFmpeg work and the share upload.

use crate::http::{Body, Client, HttpError, Redirect, Request};
use crate::json::compact;
use serde_json::Value;
use std::collections::HashMap;
use std::io::{self, Read};
use std::path::{Path, PathBuf};
use std::process::{Command, Stdio};
use std::sync::{Mutex, OnceLock};
use std::time::{Duration, Instant};

/// Fallback for how long shared clips stay (the server tells the real number).
pub const DEFAULT_RETENTION_DAYS: i32 = 60;
/// The longest piece a share link keeps (the end of a longer clip).
pub const SHARE_MAX_SECONDS: f64 = 120.0;

/// What FFmpeg says about a video; `fps` 0 when unknown.
#[derive(Clone, Copy, Debug)]
pub struct Info {
    pub seconds: f64,
    pub width: u32,
    pub height: u32,
    pub fps: f64,
    pub audio: bool,
}

/// What the server answered for an upload; `expires_at` 0 when it didn't say.
#[derive(Clone, Debug)]
pub struct Shared {
    pub id: String,
    pub url: String,
    pub expires_at: i64,
}

fn binary_name() -> &'static str {
    if cfg!(windows) {
        "ffmpeg.exe"
    } else {
        "ffmpeg"
    }
}

fn command(program: impl AsRef<std::ffi::OsStr>) -> Command {
    #[allow(unused_mut)]
    let mut command = Command::new(program);
    #[cfg(windows)]
    {
        // no console window
        std::os::windows::process::CommandExt::creation_flags(&mut command, 0x0800_0000);
    }
    command
}

/// Runs `command` with stdout and stderr together; None when it didn't end in time.
fn output(mut command: Command, timeout: Duration) -> io::Result<Option<(std::process::ExitStatus, String)>> {
    let mut child = command.stdin(Stdio::null()).stdout(Stdio::piped()).stderr(Stdio::piped()).spawn()?;
    let mut readers = Vec::new();
    for pipe in [child.stdout.take().map(|p| Box::new(p) as Box<dyn Read + Send>), child.stderr.take().map(|p| Box::new(p) as Box<dyn Read + Send>)]
        .into_iter()
        .flatten()
    {
        readers.push(std::thread::spawn(move || {
            let mut pipe = pipe;
            let mut out = Vec::new();
            let _ = pipe.read_to_end(&mut out);
            out
        }));
    }
    let deadline = Instant::now() + timeout;
    let status = loop {
        if let Some(status) = child.try_wait()? {
            break status;
        }
        if Instant::now() > deadline {
            let _ = child.kill();
            let _ = child.wait();
            return Ok(None);
        }
        std::thread::sleep(Duration::from_millis(20));
    };
    let text: Vec<u8> = readers.into_iter().flat_map(|r| r.join().unwrap_or_default()).collect();
    Ok(Some((status, String::from_utf8_lossy(&text).into_owned())))
}

fn works(program: &Path) -> bool {
    let mut c = command(program);
    c.args(["-hide_banner", "-version"]);
    matches!(output(c, Duration::from_secs(10)), Ok(Some((status, _))) if status.success())
}

/// The FFmpeg in `tools_dir` or on the PATH, or None.
pub fn find_ffmpeg(tools_dir: &Path) -> Option<PathBuf> {
    let own = tools_dir.join(binary_name());
    if own.is_file() && works(&own) {
        return Some(own);
    }
    if works(Path::new("ffmpeg")) {
        return Some("ffmpeg".into());
    }
    ["/opt/homebrew/bin/ffmpeg", "/usr/local/bin/ffmpeg"].iter().map(PathBuf::from).find(|c| c.is_file() && works(c))
}

/// Downloads FFmpeg once into `tools_dir`. Blocking.
pub fn download_ffmpeg(tools_dir: &Path) -> io::Result<PathBuf> {
    std::fs::create_dir_all(tools_dir)?;
    let arm = cfg!(any(target_arch = "aarch64", target_arch = "arm"));
    let url = if cfg!(windows) {
        "https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/ffmpeg-master-latest-win64-gpl.zip".to_string()
    } else if cfg!(target_os = "macos") {
        "https://evermeet.cx/ffmpeg/getrelease/zip".to_string()
    } else {
        let arch = if arm { "linuxarm64" } else { "linux64" };
        format!("https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/ffmpeg-master-latest-{arch}-gpl.tar.xz")
    };
    let target = tools_dir.join(binary_name());
    let tar_xz = url.ends_with(".tar.xz");
    let archive = tools_dir.join(if tar_xz { "download.tar.xz" } else { "download.zip" });
    let client = Client::secs(20, Redirect::Always);
    let response = client.send(Request::get(url).timeout_secs(600)).map_err(io::Error::other)?;
    if response.status != 200 {
        return Err(io::Error::other(format!("HTTP {}", response.status)));
    }
    io::copy(&mut response.reader(), &mut std::fs::File::create(&archive)?)?;
    let result = unpack(tools_dir, &archive, &target, tar_xz);
    let _ = std::fs::remove_file(&archive);
    result?;
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        let mode = std::fs::metadata(&target)?.permissions().mode();
        std::fs::set_permissions(&target, std::fs::Permissions::from_mode(mode | 0o100))?;
    }
    Ok(target)
}

fn find_in(dir: &Path) -> Option<PathBuf> {
    for entry in std::fs::read_dir(dir).ok()?.flatten() {
        let path = entry.path();
        if path.is_dir() {
            if let Some(found) = find_in(&path) {
                return Some(found);
            }
        } else if path.file_name().is_some_and(|n| n == "ffmpeg") && dir.file_name().is_some_and(|n| n == "bin") {
            return Some(path);
        }
    }
    None
}

fn unpack(tools_dir: &Path, archive: &Path, target: &Path, tar_xz: bool) -> io::Result<()> {
    if tar_xz {
        let into = tools_dir.join("unpack");
        std::fs::create_dir_all(&into)?;
        let mut tar = command("tar");
        tar.arg("-xJf").arg(archive).arg("-C").arg(&into);
        if !matches!(output(tar, Duration::from_secs(300))?, Some((status, _)) if status.success()) {
            return Err(io::Error::other("Couldn't unpack FFmpeg (tar)"));
        }
        let found = find_in(&into).ok_or_else(|| io::Error::other("No ffmpeg in the download"))?;
        std::fs::rename(found, target)?;
        return std::fs::remove_dir_all(into);
    }
    let wanted = binary_name();
    let mut zip = zip::ZipArchive::new(std::fs::File::open(archive)?).map_err(io::Error::other)?;
    for i in 0..zip.len() {
        let mut entry = zip.by_index(i).map_err(io::Error::other)?;
        let name = entry.name().to_string();
        if !entry.is_dir() && (name == wanted || name.ends_with(&format!("/{wanted}"))) {
            let temp = target.with_file_name(format!("{wanted}.part"));
            io::copy(&mut entry, &mut std::fs::File::create(&temp)?)?;
            return std::fs::rename(temp, target);
        }
    }
    Err(io::Error::other(format!("No {wanted} in the download")))
}

/// Whether this FFmpeg has the encoder `name`.
pub fn has_encoder(ffmpeg: &Path, name: &str) -> bool {
    static ENCODERS: OnceLock<Mutex<HashMap<PathBuf, String>>> = OnceLock::new();
    let mut known = ENCODERS.get_or_init(Default::default).lock().unwrap_or_else(|e| e.into_inner());
    let list = known.entry(ffmpeg.to_path_buf()).or_insert_with(|| {
        let mut c = command(ffmpeg);
        c.args(["-hide_banner", "-encoders"]);
        output(c, Duration::from_secs(10)).ok().flatten().map(|(_, text)| text).unwrap_or_default()
    });
    list.contains(&format!(" {name} "))
}

/// The digits at the start of `s` (and a fraction when `decimal`).
fn number(s: &str, decimal: bool) -> &str {
    let end = s.find(|c: char| !(c.is_ascii_digit() || decimal && c == '.')).unwrap_or(s.len());
    &s[..end]
}

/// Length, size and frame rate of a file or URL; errors when it isn't a video.
pub fn probe(ffmpeg: &Path, source: &str) -> io::Result<Info> {
    let mut c = command(ffmpeg);
    c.args(["-hide_banner", "-i", source]);
    let text = output(c, Duration::from_secs(20))?.map(|(_, t)| t).unwrap_or_default();
    let video = text.lines().filter(|l| l.contains("Stream #")).find_map(|l| l.split_once("Video:").map(|(_, rest)| rest));
    let size = video.and_then(|v| {
        v.match_indices('x').find_map(|(i, _)| {
            let width = &v[v[..i].rfind(|c: char| !c.is_ascii_digit()).map_or(0, |p| p + 1)..i];
            let height = number(&v[i + 1..], false);
            ((2..=5).contains(&width.len()) && (2..=5).contains(&height.len())).then(|| (width.parse().ok(), height.parse().ok()))
        })
    });
    let Some((Some(width), Some(height))) = size else {
        let why = if text.contains("No such file") { "The clip file is missing" } else { "Not a video FFmpeg can read" };
        return Err(io::Error::other(why));
    };
    let seconds = text
        .split_once("Duration: ")
        .and_then(|(_, rest)| {
            let mut parts = rest.splitn(3, ':');
            let hours: f64 = parts.next()?.parse().ok()?;
            let minutes: f64 = parts.next()?.parse().ok()?;
            let secs: f64 = number(parts.next()?, true).parse().ok()?;
            Some(hours * 3600.0 + minutes * 60.0 + secs)
        })
        .unwrap_or(0.0);
    let fps = video
        .and_then(|v| {
            [" fps", " tbr"].iter().filter_map(|unit| v.find(unit)).min().and_then(|end| {
                let start = v[..end].rfind(|c: char| !(c.is_ascii_digit() || c == '.')).map_or(0, |p| p + 1);
                v[start..end].parse().ok()
            })
        })
        .unwrap_or(0.0);
    let audio = text.lines().any(|l| l.split_once("Stream #").is_some_and(|(_, rest)| rest.contains("Audio:")));
    Ok(Info { seconds, width, height, fps, audio })
}

pub(crate) fn fmt(seconds: f64) -> String {
    format!("{seconds:.3}")
}

fn run(args: Command, timeout_seconds: u64) -> io::Result<()> {
    match output(args, Duration::from_secs(timeout_seconds))? {
        None => Err(io::Error::other("FFmpeg took too long")),
        Some((status, text)) if !status.success() => {
            let last = text.lines().last().map(str::to_string).unwrap_or_else(|| format!("exit {}", status.code().unwrap_or(-1)));
            Err(io::Error::other(format!("FFmpeg failed: {last}")))
        }
        Some(_) => Ok(()),
    }
}

fn quiet(ffmpeg: &Path) -> Command {
    let mut c = command(ffmpeg);
    c.args(["-hide_banner", "-loglevel", "error", "-y"]);
    c
}

/// Saves `from..to` seconds as `out`: frame exact with x264, else cut at keyframes.
pub fn trim(ffmpeg: &Path, input: &Path, out: &Path, from: f64, to: f64) -> io::Result<()> {
    let length = (to - from).max(0.1);
    let mut c = quiet(ffmpeg);
    c.args(["-ss", &fmt(from), "-i"]).arg(input).args(["-t", &fmt(length)]);
    if has_encoder(ffmpeg, "libx264") {
        c.args(["-c:v", "libx264", "-preset", "veryfast", "-crf", "18", "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "192k"]);
    } else {
        c.args(["-c", "copy", "-avoid_negative_ts", "make_zero"]);
    }
    c.args(["-movflags", "+faststart"]).arg(out);
    run(c, 1800)
}

/// A JPEG still at `seconds` (480 wide).
pub fn thumbnail(ffmpeg: &Path, clip: &Path, seconds: f64, jpg: &Path) -> io::Result<()> {
    let mut c = quiet(ffmpeg);
    c.args(["-ss", &fmt(seconds.max(0.0)), "-i"]).arg(clip).args(["-frames:v", "1", "-vf", "scale=480:-2", "-q:v", "4"]).arg(jpg);
    run(c, 30)
}

/// Squeezes a clip for a share link (AV1 + Opus, at most 720p60; H.264 + AAC without AV1).
pub fn compress_for_sharing(ffmpeg: &Path, input: &Path, out: &Path, last_seconds: f64, threads: usize) -> io::Result<()> {
    let mut c = quiet(ffmpeg);
    if last_seconds > 0.0 {
        c.args(["-sseof", &format!("-{}", fmt(last_seconds))]);
    }
    c.arg("-i").arg(input).args([
        "-vf",
        "hqdn3d=3:2:4:4,scale=-2:'min(720,ih)':flags=lanczos,fps='min(60,source_fps)'",
        "-pix_fmt",
        "yuv420p",
    ]);
    if has_encoder(ffmpeg, "libsvtav1") {
        let params = format!("tune=0:enable-overlays=1:scd=1:film-grain=0:mbr=1000:lp={threads}");
        c.args(["-c:v", "libsvtav1", "-preset", "8", "-crf", "50", "-g", "300", "-svtav1-params", &params]);
    } else {
        c.args([
            "-c:v", "libx264", "-preset", "slow", "-tune", "animation", "-crf", "32", "-maxrate", "1500k", "-bufsize", "3000k",
            "-profile:v", "high", "-threads", &threads.to_string(),
        ]);
    }
    if has_encoder(ffmpeg, "libopus") {
        c.args(["-c:a", "libopus", "-b:a", "48k", "-ac", "2"]);
    } else {
        c.args(["-c:a", "aac", "-b:a", "64k"]);
    }
    c.args(["-movflags", "+faststart"]).arg(out);
    run(c, 3600)
}

/// A string field of a small flat JSON answer.
fn field(body: &str, key: &str) -> Option<String> {
    serde_json::from_str::<Value>(body).ok()?.get(key)?.as_str().map(str::to_string)
}

fn error_of(body: &str, status: u16) -> io::Error {
    io::Error::other(field(body, "error").unwrap_or_else(|| format!("HTTP {status}")))
}

fn net(e: HttpError) -> io::Error {
    io::Error::other(e)
}

/// `POST /v1/clips/upload` (Velo+ only), then the thumbnail. `meta` is the query, in order.
pub fn upload(
    http: &Client,
    base_url: &str,
    token: &str,
    mp4: &Path,
    thumbnail: Option<&Path>,
    meta: &[(String, String)],
) -> io::Result<Shared> {
    let mut query = String::new();
    for (key, value) in meta {
        query.push(if query.is_empty() { '?' } else { '&' });
        query.push_str(key);
        query.push('=');
        query.push_str(&velo_core::modrinth::encode(value));
    }
    let bearer = format!("Bearer {token}");
    let request = Request::post(format!("{base_url}/v1/clips/upload{query}"), Body::File(mp4.to_path_buf()))
        .timeout_secs(15 * 60)
        .header("Authorization", bearer.clone())
        .header("Content-Type", "video/mp4");
    let response = http.send(request).map_err(net)?;
    let status = response.status;
    let body = response.text().map_err(net)?;
    if status / 100 != 2 {
        return Err(error_of(&body, status));
    }
    let id = field(&body, "id").unwrap_or_default();
    let url = field(&body, "url").unwrap_or_default();
    let expires_at = serde_json::from_str::<Value>(&body).ok().and_then(|v| v.get("expiresAt")?.as_i64()).unwrap_or(0);
    if let Some(thumbnail) = thumbnail.filter(|t| std::fs::metadata(t).is_ok_and(|m| m.len() < 1024 * 1024)) {
        let request = Request::post(format!("{base_url}/v1/clips/thumb?id={id}"), Body::File(thumbnail.to_path_buf()))
            .timeout_secs(60)
            .header("Authorization", bearer)
            .header("Content-Type", "image/jpeg");
        // a clip without a thumbnail still plays
        if let Ok(answer) = http.send(request) {
            let _ = answer.bytes();
        }
    }
    Ok(Shared { id, url, expires_at })
}

/// Reports someone else's shared clip.
pub fn report(http: &Client, base_url: &str, token: Option<&str>, clip_id: &str, category: &str, reason: Option<&str>) -> io::Result<()> {
    let body = crate::json::object([("id", clip_id.into()), ("category", category.into()), ("reason", reason.unwrap_or("").into())]);
    let mut request = Request::post(format!("{base_url}/v1/clips/report"), Body::Bytes(compact(&body).into_bytes()))
        .timeout_secs(20)
        .header("Content-Type", "application/json");
    if let Some(token) = token {
        request = request.header("Authorization", format!("Bearer {token}"));
    }
    let response = http.send(request).map_err(net)?;
    let status = response.status;
    let text = response.text().map_err(net)?;
    if status / 100 != 2 {
        return Err(error_of(&text, status));
    }
    Ok(())
}

/// The clip id in a share link (`https://velo-client.com/c/<id>`).
pub fn share_id(url: &str) -> Option<String> {
    let (_, rest) = url.split_once("velo-client.com/c/")?;
    let id: String = rest.chars().take_while(char::is_ascii_alphanumeric).collect();
    let boundary = rest[id.len()..].chars().next().is_none_or(|c| c != '_');
    (id.len() == 10 && boundary).then_some(id)
}
