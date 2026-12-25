//! `net/MotdText`: a server list MOTD (chat component, with legacy `§` codes) as styled segments.

use serde_json::Value;

#[derive(Clone, Debug, PartialEq)]
pub struct Segment {
    pub text: String,
    pub argb_color: u32,
    pub bold: bool,
    pub italic: bool,
    pub underlined: bool,
    pub strikethrough: bool,
}

#[derive(Clone, Copy, PartialEq)]
struct Style {
    color: u32,
    bold: bool,
    italic: bool,
    underlined: bool,
    strikethrough: bool,
}

const DEFAULT: Style = Style { color: 0xFFFF_FFFF, bold: false, italic: false, underlined: false, strikethrough: false };

/// In legacy code order 0-9, a-f.
const NAMED_COLORS: [(&str, u32); 16] = [
    ("black", 0xFF000000), ("dark_blue", 0xFF0000AA), ("dark_green", 0xFF00AA00), ("dark_aqua", 0xFF00AAAA),
    ("dark_red", 0xFFAA0000), ("dark_purple", 0xFFAA00AA), ("gold", 0xFFFFAA00), ("gray", 0xFFAAAAAA),
    ("dark_gray", 0xFF555555), ("blue", 0xFF5555FF), ("green", 0xFF55FF55), ("aqua", 0xFF55FFFF),
    ("red", 0xFFFF5555), ("light_purple", 0xFFFF55FF), ("yellow", 0xFFFFFF55), ("white", 0xFFFFFFFF),
];

const LEGACY_CODE_CHARS: &str = "0123456789abcdef";

pub fn parse(description: Option<&Value>) -> Vec<Segment> {
    let mut out = Vec::new();
    if let Some(d) = description {
        walk(d, DEFAULT, &mut out);
    }
    out
}

/// Java's `Character.isWhitespace` (what `strip` uses): the non-breaking spaces don't count.
fn is_java_whitespace(c: char) -> bool {
    match c {
        '\u{a0}' | '\u{2007}' | '\u{202f}' | '\u{85}' => false,
        '\u{1c}'..='\u{1f}' => true,
        c => c.is_whitespace(),
    }
}

pub fn plain_text(segments: &[Segment]) -> String {
    let all: String = segments.iter().map(|s| s.text.as_str()).collect();
    all.trim_matches(is_java_whitespace).to_string()
}

fn walk(element: &Value, inherited: Style, out: &mut Vec<Segment>) {
    match element {
        Value::Null => {}
        Value::Array(children) => {
            // siblings inherit from the component that owns the array, not from one another
            for child in children {
                walk(child, inherited, out);
            }
        }
        Value::Object(object) => {
            let style = resolve_style(element, inherited);
            if let Some(text) = object.get("text").and_then(crate::json::as_string) {
                append_legacy_text(&text, style, out);
            }
            if let Some(extra) = object.get("extra") {
                walk(extra, style, out);
            }
        }
        primitive => {
            if let Some(text) = crate::json::as_string(primitive) {
                append_legacy_text(&text, inherited, out);
            }
        }
    }
}

fn resolve_style(object: &Value, inherited: Style) -> Style {
    let flag = |key: &str, or: bool| object.get(key).and_then(crate::json::as_bool).unwrap_or(or);
    Style {
        color: object.get("color").and_then(crate::json::as_string).map_or(inherited.color, |c| parse_color(&c, inherited.color)),
        bold: flag("bold", inherited.bold),
        italic: flag("italic", inherited.italic),
        underlined: flag("underlined", inherited.underlined),
        strikethrough: flag("strikethrough", inherited.strikethrough),
    }
}

fn parse_color(value: &str, fallback: u32) -> u32 {
    if value.starts_with('#') && value.encode_utf16().count() == 7 {
        return i32::from_str_radix(&value[1..], 16).map_or(fallback, |v| 0xFF00_0000 | v as u32);
    }
    NAMED_COLORS.iter().find(|(n, _)| *n == value).map_or(fallback, |(_, c)| *c)
}

fn append_legacy_text(text: &str, base: Style, out: &mut Vec<Segment>) {
    let mut current = base;
    let mut buffer = String::new();
    let mut chars = text.chars().peekable();
    while let Some(c) = chars.next() {
        if c == '§' {
            if let Some(&code) = chars.peek() {
                let lower = code.to_lowercase().next().unwrap_or(code);
                if let Some(next) = apply_legacy_code(current, base, lower) {
                    flush(&mut buffer, current, out);
                    current = next;
                    chars.next();
                    continue;
                }
            }
        }
        buffer.push(c);
    }
    flush(&mut buffer, current, out);
}

fn apply_legacy_code(current: Style, base: Style, code: char) -> Option<Style> {
    if let Some(index) = LEGACY_CODE_CHARS.find(code) {
        // a color code resets the formatting too, as vanilla does
        return Some(Style { color: NAMED_COLORS[index].1, ..DEFAULT });
    }
    Some(match code {
        'l' => Style { bold: true, ..current },
        'o' => Style { italic: true, ..current },
        'n' => Style { underlined: true, ..current },
        'm' => Style { strikethrough: true, ..current },
        'r' => base,
        _ => return None,
    })
}

fn flush(buffer: &mut String, style: Style, out: &mut Vec<Segment>) {
    if buffer.is_empty() {
        return;
    }
    out.push(Segment {
        text: std::mem::take(buffer),
        argb_color: style.color,
        bold: style.bold,
        italic: style.italic,
        underlined: style.underlined,
        strikethrough: style.strikethrough,
    });
}
