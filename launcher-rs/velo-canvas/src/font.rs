//! javafx.scene.text.Font: families are registered from bytes (`Font.loadFont`), looked up by name and weight.

use skia_safe::{font::Edging, FontHinting, FontMgr, Typeface};
use std::cell::RefCell;
use std::collections::HashMap;
use std::sync::{Arc, Mutex};

type Faces = Mutex<HashMap<(String, bool), Arc<[u8]>>>;

fn registry() -> &'static Faces {
    static FACES: std::sync::OnceLock<Faces> = std::sync::OnceLock::new();
    FACES.get_or_init(Default::default)
}

thread_local! {
    static CACHE: RefCell<HashMap<(String, bool), Option<Typeface>>> = RefCell::new(HashMap::new());
    /// The system font manager: `FontMgr::new()` builds a whole fontconfig manager (several ms), so one per thread.
    static MGR: FontMgr = FontMgr::new();
    /// The system's face for a character the primary face lacks (`None` = nothing has it): asked once per character.
    static FALLBACK: RefCell<HashMap<char, Option<Typeface>>> = RefCell::new(HashMap::new());
}

fn fallback_face(c: char) -> Option<Typeface> {
    FALLBACK.with(|f| {
        f.borrow_mut().entry(c).or_insert_with(|| MGR.with(|m| m.match_family_style_character("", skia_safe::FontStyle::normal(), &[], c as i32))).clone()
    })
}

/// `Font.loadFont`: makes a TTF available under a family name and weight.
pub fn register(family: &str, bold: bool, ttf: &[u8]) {
    registry().lock().unwrap().insert((family.to_string(), bold), Arc::from(ttf));
    CACHE.with(|c| c.borrow_mut().clear());
}

#[derive(Debug, Clone, PartialEq)]
pub struct Font {
    pub family: String,
    pub bold: bool,
    pub size: f64,
}

impl Default for Font {
    fn default() -> Self {
        Font::new("System", 13.0)
    }
}

impl Font {
    pub fn new(family: &str, size: f64) -> Font {
        Font { family: family.to_string(), bold: false, size }
    }

    pub fn weighted(family: &str, bold: bool, size: f64) -> Font {
        Font { family: family.to_string(), bold, size }
    }

    fn typeface(&self) -> Option<Typeface> {
        CACHE.with(|c| {
            c.borrow_mut()
                .entry((self.family.clone(), self.bold))
                .or_insert_with(|| {
                    let mgr = MGR.with(|m| m.clone());
                    let faces = registry().lock().unwrap();
                    let bytes = faces.get(&(self.family.clone(), self.bold)).or_else(|| faces.get(&(self.family.clone(), false)));
                    if let Some(t) = bytes.and_then(|b| mgr.new_from_data(skia_safe::Data::new_copy(b), None)) {
                        return Some(t);
                    }
                    let style = if self.bold { skia_safe::FontStyle::bold() } else { skia_safe::FontStyle::normal() };
                    // the logical font "Monospaced" (JavaFX asks fontconfig for "monospace": DejaVu Sans Mono on Linux);
                    // DirectWrite and CoreText do not know the generic name, so their usual fixed fonts follow
                    if matches!(self.family.to_lowercase().as_str(), "monospaced" | "monospace") {
                        for name in ["monospace", "DejaVu Sans Mono", "Consolas", "Menlo", "Courier New"] {
                            if name == "monospace" && cfg!(any(windows, target_os = "macos")) {
                                continue;
                            }
                            if let Some(t) = mgr.match_family_style(name, style) {
                                if name == "monospace" || t.family_name().eq_ignore_ascii_case(name) {
                                    return Some(t);
                                }
                            }
                        }
                    }
                    mgr.match_family_style(&self.family, style).or_else(|| mgr.match_family_style("sans-serif", style))
                })
                .clone()
        })
    }

    fn with_face(&self, face: Typeface) -> skia_safe::Font {
        let mut font = skia_safe::Font::new(face, self.size as f32);
        font.set_edging(Edging::AntiAlias);
        font.set_subpixel(true);
        font.set_hinting(FontHinting::None);
        font.set_linear_metrics(true);
        font
    }

    pub(crate) fn skia(&self) -> skia_safe::Font {
        match self.typeface() {
            Some(face) => self.with_face(face),
            None => skia_safe::Font::default(),
        }
    }

    /// The text split into runs by the font that has each glyph (system fallback for the rest).
    pub(crate) fn runs<'t>(&self, text: &'t str) -> Vec<(skia_safe::Font, &'t str)> {
        let primary = self.skia();
        if text.chars().all(|c| primary.unichar_to_glyph(c as i32) != 0) {
            return vec![(primary, text)];
        }
        let mut out: Vec<(skia_safe::Font, std::ops::Range<usize>, u32)> = Vec::new();
        for (i, c) in text.char_indices() {
            let font = if primary.unichar_to_glyph(c as i32) != 0 {
                primary.clone()
            } else {
                fallback_face(c).map(|face| self.with_face(face)).unwrap_or_else(|| primary.clone())
            };
            let id = font.typeface().unique_id();
            match out.last_mut() {
                Some(last) if last.2 == id => last.1.end = i + c.len_utf8(),
                _ => out.push((font, i..i + c.len_utf8(), id)),
            }
        }
        out.into_iter().map(|(f, r, _)| (f, &text[r])).collect()
    }

    /// The advance width of `text` (what `Text.getLayoutBounds().getWidth()` returns for one line).
    pub fn measure(&self, text: &str) -> f64 {
        self.runs(text).iter().map(|(f, s)| f.measure_str(s, None).0 as f64).sum()
    }

    /// (ascent, descent), both positive.
    pub fn metrics(&self) -> (f64, f64) {
        let (_, m) = self.skia().metrics();
        (-m.ascent as f64, m.descent as f64)
    }

    pub fn line_height(&self) -> f64 {
        let (_, m) = self.skia().metrics();
        (-m.ascent + m.descent + m.leading) as f64
    }
}
