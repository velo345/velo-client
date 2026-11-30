//! The bits of `java.nio.file` the data classes lean on, with Java's ordering and replace behaviour.

use std::fs;
use std::io;
use std::path::{Path, PathBuf};

/// `Files.list`: directory order; empty when it can't be read.
pub fn list(dir: &Path) -> Vec<PathBuf> {
    fs::read_dir(dir).into_iter().flatten().flatten().map(|e| e.path()).collect()
}

/// `getFileName().toString()`.
pub fn name(path: &Path) -> String {
    path.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default()
}

/// `Path.compareTo`: the whole path string, not component by component (Windows ignores case).
pub fn path_cmp(a: &Path, b: &Path) -> std::cmp::Ordering {
    if cfg!(windows) {
        a.to_string_lossy().to_uppercase().cmp(&b.to_string_lossy().to_uppercase())
    } else {
        a.as_os_str().as_encoded_bytes().cmp(b.as_os_str().as_encoded_bytes())
    }
}

pub fn sort(paths: &mut [PathBuf]) {
    paths.sort_by(|a, b| path_cmp(a, b));
}

/// `Files.walk(dir, depth)`: `dir` itself first, depth-first, links not followed. An unreadable folder is an error,
/// as the Java stream's is.
pub fn walk(dir: &Path, depth: usize) -> io::Result<Vec<PathBuf>> {
    fn visit(dir: &Path, depth: usize, out: &mut Vec<PathBuf>) -> io::Result<()> {
        for entry in fs::read_dir(dir)? {
            let entry = entry?;
            let path = entry.path();
            out.push(path.clone());
            if depth > 1 && entry.file_type()?.is_dir() {
                visit(&path, depth - 1, out)?;
            }
        }
        Ok(())
    }
    // Files.walk fails for a missing start
    let meta = fs::symlink_metadata(dir)?;
    let mut out = vec![dir.to_path_buf()];
    if depth > 0 && meta.is_dir() {
        visit(dir, depth, &mut out)?;
    }
    Ok(out)
}

/// `Files.copy(source, target, REPLACE_EXISTING)`: the old target goes first (so a link is replaced, not written
/// through); permissions travel with the copy.
pub fn copy_replace(source: &Path, target: &Path) -> io::Result<()> {
    if fs::symlink_metadata(target).is_ok() {
        if fs::canonicalize(source).ok().is_some_and(|s| fs::canonicalize(target).ok() == Some(s)) {
            return Ok(());
        }
        remove(target)?;
    }
    if fs::metadata(source)?.is_dir() {
        return fs::create_dir(target);
    }
    fs::copy(source, target).map(|_| ())
}

/// `Files.delete`: a file, a link or an empty folder.
pub fn remove(path: &Path) -> io::Result<()> {
    if fs::symlink_metadata(path)?.is_dir() {
        fs::remove_dir(path)
    } else {
        fs::remove_file(path)
    }
}

/// `Files.deleteIfExists`.
pub fn delete_if_exists(path: &Path) -> io::Result<()> {
    match remove(path) {
        Err(e) if e.kind() == io::ErrorKind::NotFound => Ok(()),
        other => other,
    }
}

/// Everything below and including `dir`, deepest first; `strict` stops at the first failure.
pub fn delete_tree(dir: &Path, strict: bool) -> io::Result<()> {
    if fs::symlink_metadata(dir).is_err() {
        return Ok(());
    }
    let mut all = walk(dir, usize::MAX)?;
    sort(&mut all);
    for path in all.iter().rev() {
        let result = delete_if_exists(path);
        if strict {
            result?;
        }
    }
    Ok(())
}

pub fn write(path: &Path, bytes: impl AsRef<[u8]>) -> io::Result<()> {
    fs::write(path, bytes)
}

/// `Files.writeString` into a folder that may not exist yet.
pub fn write_in(path: &Path, bytes: impl AsRef<[u8]>) -> io::Result<()> {
    if let Some(parent) = path.parent() {
        fs::create_dir_all(parent)?;
    }
    fs::write(path, bytes)
}

pub fn modified_millis(path: &Path) -> io::Result<i64> {
    let time = fs::metadata(path)?.modified()?;
    Ok(time.duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis() as i64))
}

/// `System.currentTimeMillis()`.
pub fn now_millis() -> i64 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis() as i64)
}

/// `name.toLowerCase().replaceAll("[^a-z0-9_-]+", "-")`.
pub fn sanitize(name: &str) -> String {
    let mut out = String::new();
    let mut dash = false;
    for c in name.to_lowercase().chars() {
        if c.is_ascii_lowercase() || c.is_ascii_digit() || c == '_' || c == '-' {
            out.push(c);
            dash = false;
        } else if !dash {
            out.push('-');
            dash = true;
        }
    }
    out
}

/// Java's `String.strip()`.
pub fn strip(s: &str) -> &str {
    s.trim_matches(|c: char| c.is_whitespace() && !matches!(c, '\u{a0}' | '\u{2007}' | '\u{202f}' | '\u{85}'))
}

/// Java's `String.trim()`.
pub fn trim(s: &str) -> &str {
    s.trim_matches(|c: char| c <= ' ')
}

/// `UUID.randomUUID().toString()`.
pub fn uuid() -> String {
    uuid::Uuid::new_v4().to_string()
}

/// A `List<Runnable>` of change listeners.
pub struct Listeners(std::sync::Mutex<Vec<std::sync::Arc<dyn Fn() + Send + Sync>>>);

impl Listeners {
    pub const fn new() -> Self {
        Self(std::sync::Mutex::new(Vec::new()))
    }

    pub fn add(&self, listener: impl Fn() + Send + Sync + 'static) {
        self.0.lock().unwrap_or_else(|e| e.into_inner()).push(std::sync::Arc::new(listener));
    }

    pub fn run(&self) {
        // copied, so a listener may add another
        let all = self.0.lock().unwrap_or_else(|e| e.into_inner()).clone();
        all.iter().for_each(|l| l());
    }
}

impl Default for Listeners {
    fn default() -> Self {
        Self::new()
    }
}

/// `Base64.getDecoder()`: the plain alphabet, padding optional, anything else is an error.
pub fn base64_decode(text: &str) -> Option<Vec<u8>> {
    let body = text.trim_end_matches('=');
    if text.len() - body.len() > 2 || body.len() % 4 == 1 {
        return None;
    }
    let mut out = Vec::with_capacity(body.len() * 3 / 4);
    let (mut bits, mut have) = (0u32, 0);
    for c in body.bytes() {
        let v = match c {
            b'A'..=b'Z' => c - b'A',
            b'a'..=b'z' => c - b'a' + 26,
            b'0'..=b'9' => c - b'0' + 52,
            b'+' => 62,
            b'/' => 63,
            _ => return None,
        };
        bits = (bits << 6) | v as u32;
        have += 6;
        if have >= 8 {
            have -= 8;
            out.push((bits >> have) as u8);
        }
    }
    Some(out)
}

/// A file's JSON object, or an empty one (the "start over" behaviour of the settings the game shares).
pub fn read_object(file: &Path) -> serde_json::Value {
    fs::read_to_string(file)
        .ok()
        .and_then(|t| serde_json::from_str::<serde_json::Value>(&t).ok())
        .filter(serde_json::Value::is_object)
        .unwrap_or_else(|| serde_json::Value::Object(Default::default()))
}

/// `String.format("%.<decimals>f", value)`: half-up on the value's shortest decimal digits.
pub fn java_fixed(value: f64, decimals: usize) -> String {
    if !value.is_finite() {
        return value.to_string();
    }
    let shortest = value.abs().to_string();
    let (whole, fraction) = shortest.split_once('.').unwrap_or((&shortest, ""));
    let mut digits: Vec<u8> = whole.bytes().chain(fraction.bytes().chain(std::iter::repeat(b'0')).take(decimals)).collect();
    if fraction.as_bytes().get(decimals).is_some_and(|&d| d >= b'5') {
        let mut i = digits.len();
        loop {
            if i == 0 {
                digits.insert(0, b'1');
                break;
            }
            i -= 1;
            if digits[i] == b'9' {
                digits[i] = b'0';
            } else {
                digits[i] += 1;
                break;
            }
        }
    }
    let point = digits.len() - decimals;
    let mut out = String::new();
    if value.is_sign_negative() {
        out.push('-');
    }
    out.push_str(&String::from_utf8_lossy(&digits[..point]));
    if decimals > 0 {
        out.push('.');
        out.push_str(&String::from_utf8_lossy(&digits[point..]));
    }
    out
}
