//! The bits of Java behaviour the Doctor's findings depend on: regex defaults, line splitting, whitespace,
//! `HashMap` iteration order and UTF-16 lengths.

use regex::Regex;
use serde_json::{Map, Value};

const TERMINATORS: &str = r"\n\r\x{85}\x{2028}\x{2029}";
const SPACES: &str = r" \t\n\x0B\x0C\r";

/// A `java.util.regex` pattern as the regex crate reads it: `\w \d \s \b` are ASCII, `.` stops at every line
/// terminator, `(?m)` knows `\r\n`, `(?i)` folds Unicode case where Java folds ASCII only (no pattern here has a letter that differs).
pub fn translate(java: &str) -> String {
    let mut pattern = java;
    let (mut multi, mut dotall, mut icase) = (false, false, false);
    while let Some(rest) = pattern.strip_prefix("(?") {
        match rest.find(')') {
            Some(end) if end > 0 && rest[..end].bytes().all(|b| b"ims".contains(&b)) => {
                multi |= rest[..end].contains('m');
                dotall |= rest[..end].contains('s');
                icase |= rest[..end].contains('i');
                pattern = &rest[end + 1..];
            }
            _ => break,
        }
    }
    let mut out = String::new();
    if multi {
        out.push_str("(?mR)");
    }
    if icase {
        out.push_str("(?i)");
    }
    let mut chars = pattern.chars().peekable();
    let mut in_class = false;
    while let Some(c) = chars.next() {
        match c {
            '\\' => {
                let Some(next) = chars.next() else {
                    out.push('\\');
                    break;
                };
                let (set, negated) = match next {
                    'w' => ("A-Za-z0-9_", false),
                    'W' => ("A-Za-z0-9_", true),
                    'd' => ("0-9", false),
                    'D' => ("0-9", true),
                    's' => (SPACES, false),
                    'S' => (SPACES, true),
                    'b' => {
                        out.push_str(r"(?-u:\b)");
                        continue;
                    }
                    'R' => {
                        out.push_str(r"(?:\r\n|[\n\x0B\x0C\r\x{85}\x{2028}\x{2029}])");
                        continue;
                    }
                    other => {
                        out.push('\\');
                        out.push(other);
                        continue;
                    }
                };
                if negated {
                    out.push_str("[^");
                    out.push_str(set);
                    out.push(']');
                } else if in_class {
                    out.push_str(set);
                } else {
                    out.push('[');
                    out.push_str(set);
                    out.push(']');
                }
            }
            '[' if !in_class => {
                in_class = true;
                out.push('[');
                if chars.peek() == Some(&'^') {
                    out.push('^');
                    chars.next();
                }
            }
            '[' | '&' | '~' if in_class => {
                out.push('\\');
                out.push(c);
            }
            ']' if in_class => {
                in_class = false;
                out.push(']');
            }
            '$' if !in_class && !multi => {
                // Java's `$` also matches before a final line terminator
                out.push_str(r"(?:\r\n|[\n\r\x{85}\x{2028}\x{2029}])?\z");
            }
            '.' if !in_class => {
                if dotall {
                    out.push_str("(?s:.)");
                } else {
                    out.push_str("[^");
                    out.push_str(TERMINATORS);
                    out.push(']');
                }
            }
            c => out.push(c),
        }
    }
    out
}

/// For `fancy_regex` (lookarounds): no ASCII-only mode there, so `(?i)` and `\b` follow Unicode.
pub fn translate_fancy(java: &str) -> String {
    translate(java).replace(r"(?-u:\b)", r"\b")
}

pub fn compile(java: &str) -> Regex {
    Regex::new(&translate(java)).unwrap_or_else(|e| panic!("pattern {java}: {e}"))
}

/// A pattern written as in the Java source, compiled once.
macro_rules! re {
    ($pattern:expr) => {{
        static RE: std::sync::LazyLock<regex::Regex> = std::sync::LazyLock::new(|| $crate::java::compile($pattern));
        &*RE
    }};
}
pub(crate) use re;

/// `Character.isWhitespace`.
pub fn is_whitespace(c: char) -> bool {
    matches!(c, '\t' | '\n' | '\u{b}' | '\u{c}' | '\r' | '\u{1c}'..='\u{1f}')
        || c.is_whitespace() && !matches!(c, '\u{a0}' | '\u{2007}' | '\u{202f}' | '\u{85}')
}

pub fn strip(s: &str) -> &str {
    s.trim_matches(is_whitespace)
}

pub fn is_blank(s: &str) -> bool {
    s.chars().all(is_whitespace)
}

/// `String.trim`.
pub fn trim(s: &str) -> &str {
    s.trim_matches(|c: char| c <= ' ')
}

/// `String.lines()` (and `BufferedReader.readLine`): `\n`, `\r\n` and `\r` end a line.
pub fn lines(text: &str) -> Vec<&str> {
    let bytes = text.as_bytes();
    let mut out = Vec::new();
    let (mut start, mut i) = (0, 0);
    while i < bytes.len() {
        if bytes[i] == b'\n' || bytes[i] == b'\r' {
            out.push(&text[start..i]);
            i += if bytes[i] == b'\r' && bytes.get(i + 1) == Some(&b'\n') { 2 } else { 1 };
            start = i;
        } else {
            i += 1;
        }
    }
    if start < bytes.len() {
        out.push(&text[start..]);
    }
    out
}

/// `text.split("\\R")`: trailing empty pieces are dropped.
pub fn split_r(text: &str) -> Vec<&str> {
    let mut out: Vec<&str> = re!(r"\R").split(text).collect();
    if out.len() > 1 {
        while out.last().is_some_and(|l| l.is_empty()) {
            out.pop();
        }
    }
    out
}

/// `text.substring(0, Math.min(length, units))`.
pub fn head_utf16(text: &str, units: usize) -> String {
    let wide: Vec<u16> = text.encode_utf16().take(units).collect();
    String::from_utf16_lossy(&wide)
}

pub fn len_utf16(text: &str) -> usize {
    text.encode_utf16().count()
}

/// String concatenation of a null: "null".
pub fn s(value: &Option<String>) -> &str {
    value.as_deref().unwrap_or("null")
}

fn string_hash(key: &str) -> u32 {
    let h = key.encode_utf16().fold(0u32, |h, c| h.wrapping_mul(31).wrapping_add(c as u32));
    h ^ (h >> 16)
}

/// The order Java's `HashMap` hands these keys out in - it decides the order of findings of one severity.
pub fn hash_order(map: &Map<String, Value>) -> Vec<(&String, &Value)> {
    let mut capacity = 16usize;
    while map.len() * 4 > capacity * 3 {
        capacity *= 2;
    }
    let mut out: Vec<(&String, &Value)> = map.iter().collect();
    out.sort_by_key(|(k, _)| string_hash(k) as usize & (capacity - 1));
    out
}

/// Gson's `getAsString` of a primitive.
pub fn primitive_string(value: &Value) -> Option<String> {
    match value {
        Value::String(s) => Some(s.clone()),
        Value::Number(n) => Some(n.to_string()),
        Value::Bool(b) => Some(b.to_string()),
        _ => None,
    }
}

/// `java.util.Properties.load`; `None` where Java throws.
pub fn properties(bytes: &[u8]) -> Option<std::collections::HashMap<String, String>> {
    let text: String = bytes.iter().map(|&b| b as char).collect();
    let blank = |c: char| c == ' ' || c == '\t' || c == '\u{c}';
    let mut out = std::collections::HashMap::new();
    let mut natural = lines(&text).into_iter();
    while let Some(first) = natural.next() {
        let first = first.trim_start_matches(blank);
        if first.is_empty() || first.starts_with('#') || first.starts_with('!') {
            continue;
        }
        let mut logical = first.to_string();
        while logical.chars().rev().take_while(|&c| c == '\\').count() % 2 == 1 {
            logical.pop();
            match natural.next() {
                Some(next) => logical.push_str(next.trim_start_matches(blank)),
                None => break,
            }
        }
        let chars: Vec<char> = logical.chars().collect();
        let (mut key_end, mut escaped) = (0, false);
        while key_end < chars.len() {
            let c = chars[key_end];
            if !escaped && (c == '=' || c == ':' || blank(c)) {
                break;
            }
            escaped = c == '\\' && !escaped;
            key_end += 1;
        }
        let mut value = key_end;
        while value < chars.len() && blank(chars[value]) {
            value += 1;
        }
        if value < chars.len() && (chars[value] == '=' || chars[value] == ':') {
            value += 1;
        }
        while value < chars.len() && blank(chars[value]) {
            value += 1;
        }
        out.insert(unescape(&chars[..key_end])?, unescape(&chars[value..])?);
    }
    Some(out)
}

fn unescape(chars: &[char]) -> Option<String> {
    let mut wide: Vec<u16> = Vec::new();
    let mut i = 0;
    let push = |wide: &mut Vec<u16>, c: char| wide.extend_from_slice(c.encode_utf16(&mut [0; 2]));
    while i < chars.len() {
        if chars[i] != '\\' {
            push(&mut wide, chars[i]);
            i += 1;
            continue;
        }
        i += 1;
        let Some(&c) = chars.get(i) else {
            break;
        };
        i += 1;
        match c {
            't' => wide.push(9),
            'n' => wide.push(10),
            'r' => wide.push(13),
            'f' => wide.push(12),
            'u' => {
                let hex: String = chars.get(i..i + 4)?.iter().collect();
                wide.push(u16::from_str_radix(&hex, 16).ok()?);
                i += 4;
            }
            other => push(&mut wide, other),
        }
    }
    Some(String::from_utf16_lossy(&wide))
}
