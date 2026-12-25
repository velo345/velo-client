//! `theme/ThemeRadii`: the "Corners" setting - every radius in launcher.css scaled by `radius / 10`.

use crate::env::Env;
use regex::Regex;
use std::sync::OnceLock;

pub const STOCK: i32 = 10;

fn regex(cell: &'static OnceLock<Regex>, pattern: &str) -> &'static Regex {
    cell.get_or_init(|| Regex::new(pattern).expect("a fixed pattern"))
}

/// The extra stylesheet for a corner radius; None for the stock look (and for 0, which stays square).
pub fn sheet_for(env: &Env, radius: i32) -> Option<String> {
    if radius == STOCK || radius <= 0 {
        return None;
    }
    let css = std::fs::read_to_string(env.resources.join("launcher.css")).ok()?;
    Some(scaled(&css, radius as f64 / STOCK as f64))
}

/// Only the radius declarations of `css`, scaled.
pub fn scaled(css: &str, factor: f64) -> String {
    static COMMENT: OnceLock<Regex> = OnceLock::new();
    static BLOCK: OnceLock<Regex> = OnceLock::new();
    static DECL: OnceLock<Regex> = OnceLock::new();
    let rules = regex(&COMMENT, r"(?s)/\*.*?\*/").replace_all(css, "");
    let mut out = String::new();
    for block in regex(&BLOCK, r"([^{}]+)\{([^{}]*)\}").captures_iter(&rules) {
        let selector = crate::files::trim(&block[1]);
        if selector.starts_with('@') {
            continue;
        }
        let mut decls = String::new();
        for decl in regex(&DECL, r"(-fx-(?:background|border)-radius)[ \t\n\x0B\x0C\r]*:[ \t\n\x0B\x0C\r]*([^;]+);").captures_iter(&block[2]) {
            decls.push_str(&format!("\t{}: {};\n", &decl[1], scale(crate::files::trim(&decl[2]), factor)));
        }
        if !decls.is_empty() {
            out.push_str(&format!("{selector} {{\n{decls}}}\n"));
        }
    }
    out
}

fn scale(value: &str, factor: f64) -> String {
    static NUMBER: OnceLock<Regex> = OnceLock::new();
    regex(&NUMBER, r"([0-9]+(?:\.[0-9]+)?)(px)?")
        .replace_all(value, |m: &regex::Captures| {
            let n: f64 = m[1].parse().unwrap_or(0.0);
            let scaled = if n == 0.0 || n >= 50.0 { n } else { (n * factor + 0.5).floor().max(1.0) };
            let number =
                if scaled.fract() == 0.0 { format!("{}", scaled as i64) } else { crate::gson::java_double(scaled) };
            format!("{number}{}", m.get(2).map_or("", |u| u.as_str()))
        })
        .into_owned()
}
