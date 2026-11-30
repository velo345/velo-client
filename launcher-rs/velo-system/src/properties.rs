//! `java.util.Properties`: the updater's marker files are read and written by both launchers.

use crate::platform::LocalTime;
use indexmap::IndexMap;
use std::io;
use std::path::Path;

pub type Properties = IndexMap<String, String>;

pub fn load(file: &Path) -> io::Result<Properties> {
    // Java reads the file as UTF-8 here (Files.newBufferedReader)
    Ok(parse(&std::fs::read_to_string(file)?))
}

pub fn parse(text: &str) -> Properties {
    let mut out = Properties::new();
    let mut lines = text.split(['\n', '\r']);
    while let Some(first) = lines.next() {
        let first = first.trim_start_matches([' ', '\t', '\x0c']);
        if first.is_empty() || first.starts_with('#') || first.starts_with('!') {
            continue;
        }
        let mut line = first.to_string();
        // an odd number of trailing backslashes joins the next line
        while line.chars().rev().take_while(|c| *c == '\\').count() % 2 == 1 {
            line.pop();
            match lines.next() {
                Some(next) => line.push_str(next.trim_start_matches([' ', '\t', '\x0c'])),
                None => break,
            }
        }
        let chars: Vec<char> = line.chars().collect();
        let mut i = 0;
        let mut escaped = false;
        while i < chars.len() {
            let c = chars[i];
            if !escaped && matches!(c, '=' | ':' | ' ' | '\t' | '\x0c') {
                break;
            }
            escaped = c == '\\' && !escaped;
            i += 1;
        }
        let key = unescape(&chars[..i]);
        while i < chars.len() && matches!(chars[i], ' ' | '\t' | '\x0c') {
            i += 1;
        }
        if i < chars.len() && matches!(chars[i], '=' | ':') {
            i += 1;
        }
        while i < chars.len() && matches!(chars[i], ' ' | '\t' | '\x0c') {
            i += 1;
        }
        out.insert(key, unescape(&chars[i..]));
    }
    out
}

fn unescape(chars: &[char]) -> String {
    let mut units: Vec<u16> = Vec::new();
    let mut i = 0;
    let push = |c: char, units: &mut Vec<u16>| units.extend_from_slice(c.encode_utf16(&mut [0; 2]));
    while i < chars.len() {
        let c = chars[i];
        i += 1;
        if c != '\\' || i >= chars.len() {
            push(c, &mut units);
            continue;
        }
        let e = chars[i];
        i += 1;
        match e {
            't' => push('\t', &mut units),
            'n' => push('\n', &mut units),
            'r' => push('\r', &mut units),
            'f' => push('\x0c', &mut units),
            'u' if i + 4 <= chars.len() => {
                let hex: String = chars[i..i + 4].iter().collect();
                units.push(u16::from_str_radix(&hex, 16).unwrap_or(b'?' as u16));
                i += 4;
            }
            other => push(other, &mut units),
        }
    }
    String::from_utf16_lossy(&units)
}

fn escape(text: &str, key: bool) -> String {
    let mut out = String::new();
    for (i, c) in text.chars().enumerate() {
        match c {
            ' ' if key || i == 0 => out.push_str("\\ "),
            '\t' => out.push_str("\\t"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\x0c' => out.push_str("\\f"),
            '\\' | '=' | ':' | '#' | '!' => {
                out.push('\\');
                out.push(c);
            }
            // Writer-based store() keeps non-ASCII characters as they are
            c => out.push(c),
        }
    }
    out
}

/// `Properties.store(writer, comment)`: the comment, the date, then the entries.
pub fn to_text(properties: &Properties, comment: &str) -> String {
    let eol = if cfg!(windows) { "\r\n" } else { "\n" };
    let t = LocalTime::now();
    const DAYS: [&str; 7] = ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"];
    const MONTHS: [&str; 12] = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
    let mut out = format!(
        "#{comment}{eol}#{} {} {:02} {:02}:{:02}:{:02} {} {}{eol}",
        DAYS[t.weekday as usize % 7],
        MONTHS[(t.month as usize + 11) % 12],
        t.day,
        t.hour,
        t.minute,
        t.second,
        zone_name(),
        t.year
    );
    for (key, value) in java_order(properties) {
        out.push_str(&escape(key, true));
        out.push('=');
        out.push_str(&escape(value, false));
        out.push_str(eol);
    }
    out
}

/// The order Java's `Properties` (a ConcurrentHashMap that starts at 16 buckets) writes its entries in, so the
/// files are byte for byte what Java writes.
fn java_order(properties: &Properties) -> Vec<(&String, &String)> {
    let mut capacity = 16usize;
    while properties.len() > capacity * 3 / 4 {
        capacity *= 2;
    }
    let bucket = |key: &str| {
        let hash = key.encode_utf16().fold(0i32, |h, c| h.wrapping_mul(31).wrapping_add(c as i32));
        (((hash ^ ((hash as u32) >> 16) as i32) & 0x7fff_ffff) as usize) & (capacity - 1)
    };
    let mut entries: Vec<(&String, &String)> = properties.iter().collect();
    entries.sort_by_key(|(key, _)| bucket(key)); // stable: a bucket keeps insertion order
    entries
}

fn zone_name() -> String {
    #[cfg(unix)]
    {
        // SAFETY: strftime writes at most the buffer's length
        unsafe {
            let seconds = (crate::platform::now_millis() / 1000) as libc::time_t;
            let mut tm: libc::tm = std::mem::zeroed();
            libc::localtime_r(&seconds, &mut tm);
            let mut buffer = [0u8; 32];
            let n = libc::strftime(buffer.as_mut_ptr().cast(), buffer.len(), c"%Z".as_ptr(), &tm);
            String::from_utf8_lossy(&buffer[..n]).into_owned()
        }
    }
    #[cfg(not(unix))]
    {
        "UTC".into()
    }
}

pub fn store(file: &Path, properties: &Properties, comment: &str) -> io::Result<()> {
    std::fs::write(file, to_text(properties, comment))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn escapes_like_java() {
        let mut p = Properties::new();
        p.insert("assets".into(), "123:456,7=8 # !x".into());
        p.insert("a key".into(), " lead\\back".into());
        let text = to_text(&p, "c");
        assert!(text.contains("assets=123\\:456,7\\=8 \\# \\!x"), "{text}");
        assert_eq!(parse(&text), p);
        assert_eq!(parse("a : b\\\n   c\n#x\n!y\nk\\u0041 v").get("a").map(String::as_str), Some("bc"));
    }
}
