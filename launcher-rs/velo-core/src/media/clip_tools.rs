//! `velo.client.clips.core.ClipTools`: clip work with FFmpeg that the game and the launcher share - finding or
//! fetching it, reading a clip, trimming, squeezing for a share link and uploading. FFmpeg is a separate program,
//! fetched into `<velo root>/tools/ffmpeg/`.

use crate::env::Env;
use crate::{download, files, modrinth};
use anyhow::{anyhow, bail, Context, Result};
use regex::Regex;
use std::collections::HashMap;
use std::io::Read;
use std::path::{Path, PathBuf};
use std::process::{Command, ExitStatus, Stdio};
use std::sync::{Mutex, OnceLock};
use std::time::{Duration, Instant};

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Info {
    pub seconds: f64,
    pub width: i32,
    pub height: i32,
    /// 0 when unknown.
    pub fps: f64,
    pub audio: bool,
}

/// Shared clips are deleted by the server this many days after sharing (the fallback; it tells the real number).
pub const DEFAULT_RETENTION_DAYS: i32 = 60;
/// The longest piece a share link keeps (the end of a longer clip).
pub const SHARE_MAX_SECONDS: f64 = 120.0;

pub fn tools_dir(env: &Env) -> PathBuf {
    env.root.join("tools").join("ffmpeg")
}

fn binary() -> &'static str {
    if cfg!(windows) {
        "ffmpeg.exe"
    } else {
        "ffmpeg"
    }
}

fn executable(path: &Path) -> bool {
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        std::fs::metadata(path).is_ok_and(|m| m.permissions().mode() & 0o111 != 0)
    }
    #[cfg(not(unix))]
    {
        path.exists()
    }
}

/// A child with both outputs merged, no window on Windows.
fn command(program: impl AsRef<std::ffi::OsStr>) -> Command {
    #[allow(unused_mut)]
    let mut command = Command::new(program);
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        command.creation_flags(0x0800_0000);
    }
    command.stdin(Stdio::null());
    command
}

/// Runs to the end (or `timeout`), returning stdout and stderr together; None as status when it had to be killed.
fn output(command: &mut Command, timeout: Duration) -> std::io::Result<(Option<ExitStatus>, String)> {
    let (mut reader, writer) = std::io::pipe()?;
    command.stdout(writer.try_clone()?).stderr(writer);
    let mut child = command.spawn()?;
    // drop our copies of the write end, or the read never finishes
    command.stdout(Stdio::null()).stderr(Stdio::null());
    let text = std::thread::spawn(move || {
        let mut bytes = Vec::new();
        let _ = reader.read_to_end(&mut bytes);
        String::from_utf8_lossy(&bytes).into_owned()
    });
    let deadline = Instant::now() + timeout;
    let status = loop {
        if let Some(status) = child.try_wait()? {
            break Some(status);
        }
        if Instant::now() >= deadline {
            let _ = child.kill();
            let _ = child.wait();
            break None;
        }
        std::thread::sleep(Duration::from_millis(20));
    };
    Ok((status, text.join().unwrap_or_default()))
}

fn works(program: &Path) -> bool {
    output(command(program).args(["-hide_banner", "-version"]), Duration::from_secs(10))
        .is_ok_and(|(status, _)| status.is_some_and(|s| s.success()))
}

/// The FFmpeg in `tools_dir` (Velo's own download) or on the PATH, or None.
pub fn find_ffmpeg(tools_dir: &Path) -> Option<PathBuf> {
    let own = tools_dir.join(binary());
    if executable(&own) && works(&own) {
        return Some(own);
    }
    if works(Path::new("ffmpeg")) {
        return Some(PathBuf::from("ffmpeg"));
    }
    // macOS: Homebrew's FFmpeg isn't on a Dock-started app's PATH
    ["/opt/homebrew/bin/ffmpeg", "/usr/local/bin/ffmpeg"]
        .iter()
        .map(PathBuf::from)
        .find(|p| executable(p) && works(p))
}

/// Downloads FFmpeg once into `tools_dir`; returns it. Blocks.
pub fn download_ffmpeg(tools_dir: &Path) -> Result<PathBuf> {
    std::fs::create_dir_all(tools_dir)?;
    let arm = cfg!(any(target_arch = "aarch64", target_arch = "arm"));
    let url = if cfg!(windows) {
        "https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/ffmpeg-master-latest-win64-gpl.zip".to_string()
    } else if cfg!(target_os = "macos") {
        "https://evermeet.cx/ffmpeg/getrelease/zip".to_string()
    } else {
        format!(
            "https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/ffmpeg-master-latest-{}-gpl.tar.xz",
            if arm { "linuxarm64" } else { "linux64" }
        )
    };
    let target = tools_dir.join(binary());
    let tar = url.ends_with(".tar.xz");
    let archive = tools_dir.join(if tar { "download.tar.xz" } else { "download.zip" });
    let run = || -> Result<()> {
        let response = download::agent(Duration::from_secs(600)).get(&url).call()?;
        let status = response.status().as_u16();
        if status != 200 {
            bail!("HTTP {status}");
        }
        std::io::copy(&mut response.into_body().into_reader(), &mut std::fs::File::create(&archive)?)?;
        if tar {
            let unpack = tools_dir.join("unpack");
            std::fs::create_dir_all(&unpack)?;
            let (status, _) = output(command("tar").arg("-xJf").arg(&archive).arg("-C").arg(&unpack), Duration::from_secs(300))?;
            if !status.is_some_and(|s| s.success()) {
                bail!("Couldn't unpack FFmpeg (tar)");
            }
            let found = files::walk(&unpack, usize::MAX)?
                .into_iter()
                .find(|p| files::name(p) == "ffmpeg" && p.parent().is_some_and(|d| files::name(d) == "bin"))
                .context("No ffmpeg in the download")?;
            std::fs::rename(found, &target)?;
            files::delete_tree(&unpack, true)?;
        } else {
            let wanted = binary();
            let mut zip = zip::ZipArchive::new(std::io::BufReader::new(std::fs::File::open(&archive)?))?;
            let name = zip
                .file_names()
                .find(|n| *n == wanted || n.ends_with(&format!("/{wanted}")))
                .map(str::to_string)
                .with_context(|| format!("No {wanted} in the download"))?;
            let temp = target.with_file_name(format!("{wanted}.part"));
            std::io::copy(&mut zip.by_name(&name)?, &mut std::fs::File::create(&temp)?)?;
            std::fs::rename(&temp, &target)?;
        }
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            let mut permissions = std::fs::metadata(&target)?.permissions();
            permissions.set_mode(permissions.mode() | 0o100);
            std::fs::set_permissions(&target, permissions)?;
        }
        Ok(())
    };
    let result = run();
    let _ = files::delete_if_exists(&archive);
    result.map(|_| target)
}

/// Whether this FFmpeg has `name` (libsvtav1, libopus, libx264...).
pub fn has_encoder(ffmpeg: &Path, name: &str) -> bool {
    static ENCODERS: OnceLock<Mutex<HashMap<PathBuf, String>>> = OnceLock::new();
    let mut cache = ENCODERS.get_or_init(Default::default).lock().unwrap_or_else(|e| e.into_inner());
    cache
        .entry(ffmpeg.to_path_buf())
        .or_insert_with(|| {
            output(command(ffmpeg).args(["-hide_banner", "-encoders"]), Duration::from_secs(10)).map(|o| o.1).unwrap_or_default()
        })
        .contains(&format!(" {name} "))
}

/// Length, size and frame rate of a file or URL, from FFmpeg's own report of it; an error when it isn't a video.
pub fn parse_info(out: &str) -> Result<Info> {
    let video = Regex::new(r"Stream #[^\n]*Video:[^\n]*?([0-9]{2,5})x([0-9]{2,5})")?;
    let Some(v) = video.captures(out) else {
        bail!(if out.contains("No such file") { "The clip file is missing" } else { "Not a video FFmpeg can read" });
    };
    let duration = Regex::new(r"Duration: ([0-9]+):([0-9]+):([0-9]+(?:\.[0-9]+)?)")?;
    let number = |s: &str| s.parse::<f64>().unwrap_or(0.0);
    let seconds = duration.captures(out).map_or(0.0, |d| number(&d[1]) * 3600.0 + number(&d[2]) * 60.0 + number(&d[3]));
    let fps = Regex::new(r"Stream #[^\n]*Video:[^\n]*?([0-9.]+) (?:fps|tbr)")?.captures(out).map_or(0.0, |f| number(&f[1]));
    Ok(Info {
        seconds,
        width: v[1].parse()?,
        height: v[2].parse()?,
        fps,
        audio: Regex::new(r"Stream #[^\n]*Audio:")?.is_match(out),
    })
}

pub fn probe(ffmpeg: &Path, source: &str) -> Result<Info> {
    let (_, out) = output(command(ffmpeg).args(["-hide_banner", "-i", source]), Duration::from_secs(20))?;
    parse_info(&out)
}

/// `%.3f`.
pub fn fmt(seconds: f64) -> String {
    files::java_fixed(seconds, 3)
}

fn strings(items: &[&str]) -> Vec<String> {
    items.iter().map(|s| s.to_string()).collect()
}

fn run(ffmpeg: &Path, args: &[String], timeout_seconds: u64) -> Result<()> {
    let (status, out) = output(command(ffmpeg).args(args), Duration::from_secs(timeout_seconds))?;
    let Some(status) = status else {
        bail!("FFmpeg took too long");
    };
    if !status.success() {
        let last = out.lines().last().map_or_else(|| format!("exit {}", status.code().unwrap_or(-1)), str::to_string);
        bail!("FFmpeg failed: {last}");
    }
    Ok(())
}

/// Saves `from..to` seconds of `input` as `out`: frame-exact with x264, else cut at the nearest keyframes.
pub fn trim(ffmpeg: &Path, input: &Path, out: &Path, from: f64, to: f64) -> Result<()> {
    let length = (to - from).max(0.1);
    let mut args = strings(&["-hide_banner", "-loglevel", "error", "-y", "-ss"]);
    args.extend([fmt(from), "-i".into(), input.to_string_lossy().into_owned(), "-t".into(), fmt(length)]);
    args.extend(if has_encoder(ffmpeg, "libx264") {
        strings(&["-c:v", "libx264", "-preset", "veryfast", "-crf", "18", "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "192k"])
    } else {
        strings(&["-c", "copy", "-avoid_negative_ts", "make_zero"])
    });
    args.extend(["-movflags".into(), "+faststart".into(), out.to_string_lossy().into_owned()]);
    run(ffmpeg, &args, 1800)
}

/// A JPEG still at `seconds` (480 wide).
pub fn thumbnail(ffmpeg: &Path, clip: &Path, seconds: f64, jpg: &Path) -> Result<()> {
    let mut args = strings(&["-hide_banner", "-loglevel", "error", "-y", "-ss"]);
    args.extend([fmt(seconds.max(0.0)), "-i".into(), clip.to_string_lossy().into_owned()]);
    args.extend(strings(&["-frames:v", "1", "-vf", "scale=480:-2", "-q:v", "4"]));
    args.push(jpg.to_string_lossy().into_owned());
    run(ffmpeg, &args, 30)
}

/// Squeezes a clip for a share link: AV1 + Opus at most 720p60 (H.264 + AAC without an AV1 encoder);
/// `last_seconds` > 0 keeps only the end.
pub fn compress_for_sharing(ffmpeg: &Path, input: &Path, out: &Path, last_seconds: f64, threads: usize) -> Result<()> {
    let mut args = strings(&["-hide_banner", "-loglevel", "error", "-y"]);
    if last_seconds > 0.0 {
        args.extend(["-sseof".into(), format!("-{}", fmt(last_seconds))]);
    }
    args.extend(["-i".into(), input.to_string_lossy().into_owned()]);
    args.extend(strings(&[
        "-vf",
        "hqdn3d=3:2:4:4,scale=-2:'min(720,ih)':flags=lanczos,fps='min(60,source_fps)'",
        "-pix_fmt",
        "yuv420p",
    ]));
    if has_encoder(ffmpeg, "libsvtav1") {
        args.extend(strings(&["-c:v", "libsvtav1", "-preset", "8", "-crf", "50", "-g", "300", "-svtav1-params"]));
        args.push(format!("tune=0:enable-overlays=1:scd=1:film-grain=0:mbr=1000:lp={threads}"));
    } else {
        args.extend(strings(&["-c:v", "libx264", "-preset", "slow", "-tune", "animation", "-crf", "32", "-maxrate", "1500k", "-bufsize", "3000k", "-profile:v", "high", "-threads"]));
        args.push(threads.to_string());
    }
    args.extend(if has_encoder(ffmpeg, "libopus") {
        strings(&["-c:a", "libopus", "-b:a", "48k", "-ac", "2"])
    } else {
        strings(&["-c:a", "aac", "-b:a", "64k"])
    });
    args.extend(["-movflags".into(), "+faststart".into(), out.to_string_lossy().into_owned()]);
    run(ffmpeg, &args, 3600)
}

// ---- Sharing ----

/// The link and when it's deleted (0 when the server didn't say).
#[derive(Clone, Debug, PartialEq)]
pub struct Shared {
    pub id: String,
    pub url: String,
    pub expires_at: i64,
}

/// A string field of a small flat JSON answer.
fn field(json: &str, key: &str) -> Option<String> {
    let pattern = format!(r#""{}"\s*:\s*"((?:[^"\\]|\\.)*)""#, regex::escape(key));
    let value = Regex::new(&pattern).ok()?.captures(json)?.get(1)?.as_str().to_string();
    Some(value.replace("\\/", "/").replace("\\\"", "\"").replace("\\\\", "\\"))
}

fn number(json: &str, key: &str) -> Option<i64> {
    let pattern = format!(r#""{}"\s*:\s*([0-9]+)"#, regex::escape(key));
    Regex::new(&pattern).ok()?.captures(json)?[1].parse().ok()
}

fn error_of(body: &str, status: u16) -> String {
    field(body, "error").unwrap_or_else(|| format!("HTTP {status}"))
}

/// Uploads an already compressed MP4 (`POST /v1/clips/upload`, Velo+ only) with its thumbnail; the error is the
/// server's message. `meta`: query values in order.
pub fn upload(base_url: &str, token: &str, mp4: &Path, thumbnail: &Path, meta: &[(String, String)]) -> Result<Shared> {
    let query: String = meta
        .iter()
        .enumerate()
        .map(|(i, (k, v))| format!("{}{k}={}", if i == 0 { '?' } else { '&' }, modrinth::encode(v)))
        .collect();
    let mut response = download::agent(Duration::from_secs(900))
        .post(format!("{base_url}/v1/clips/upload{query}"))
        .header("Authorization", format!("Bearer {token}"))
        .header("Content-Type", "video/mp4")
        .send(std::fs::File::open(mp4)?)?;
    let status = response.status().as_u16();
    let body = response.body_mut().read_to_string()?;
    if status / 100 != 2 {
        return Err(anyhow!(error_of(&body, status)));
    }
    let id = field(&body, "id").unwrap_or_default();
    let url = field(&body, "url").unwrap_or_default();
    let expires_at = number(&body, "expiresAt").unwrap_or(0);
    if std::fs::metadata(thumbnail).is_ok_and(|m| m.len() < 1024 * 1024) {
        // a clip without a thumbnail still plays
        if let Ok(file) = std::fs::File::open(thumbnail) {
            let _ = download::agent(Duration::from_secs(60))
                .post(format!("{base_url}/v1/clips/thumb?id={id}"))
                .header("Authorization", format!("Bearer {token}"))
                .header("Content-Type", "image/jpeg")
                .send(file);
        }
    }
    Ok(Shared { id, url, expires_at })
}

/// Reports someone else's shared clip.
pub fn report(base_url: &str, token: Option<&str>, clip_id: &str, category: &str, reason: &str) -> Result<()> {
    let json = serde_json::json!({"id": clip_id, "category": category, "reason": reason}).to_string();
    let mut request = download::agent(Duration::from_secs(20))
        .post(format!("{base_url}/v1/clips/report"))
        .header("Content-Type", "application/json");
    if let Some(token) = token {
        request = request.header("Authorization", format!("Bearer {token}"));
    }
    let mut response = request.send(json.as_str())?;
    let status = response.status().as_u16();
    if status / 100 != 2 {
        return Err(anyhow!(error_of(&response.body_mut().read_to_string()?, status)));
    }
    Ok(())
}

/// The clip id in a share link (`https://velo-client.com/c/<id>`), or None.
pub fn share_id(url: &str) -> Option<String> {
    let found = Regex::new(r"velo-client\.com/c/([0-9A-Za-z]{10})(?-u:\b)").ok()?;
    Some(found.captures(url)?[1].to_string())
}
