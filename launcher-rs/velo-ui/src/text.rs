//! Fonts and text layout as JavaFX does them (PrismTextLayout): advances from hmtx without kerning, line metrics
//! with `-fx-bounds-type: logical_vertical_center` (Modena's `.text` rule), its simple wrapping and ellipsis.

use std::cell::RefCell;
use std::collections::HashMap;
use std::rc::Rc;

use skia_safe::{font, Data, Font, FontMgr, FontStyle, Typeface};

use crate::node::FontSpec;

macro_rules! bundled {
    ($($file:literal => $family:literal, $bold:literal, $full:literal;)*) => {
        &[$((include_bytes!(concat!("../../../launcher/src/main/resources/net/veloclient/launcher/fonts/", $file)) as &[u8], $family, $bold, $full)),*]
    };
}

/// (bytes, family, bold, full name) - the names JavaFX reports for these files (`gate/ui/FontProbe.java`).
const BUNDLED: &[(&[u8], &str, bool, &str)] = bundled! {
    "Geist-Regular.ttf" => "Geist", false, "Geist Regular";
    "Geist-Medium.ttf" => "Geist Medium", false, "Geist Medium";
    "Geist-SemiBold.ttf" => "Geist SemiBold", false, "Geist SemiBold";
    "Geist-Bold.ttf" => "Geist", true, "Geist Bold";
    "GeistMono-Medium.ttf" => "Geist Mono Medium", false, "Geist Mono Medium";
    "GeistMono-SemiBold.ttf" => "Geist Mono SemiBold", false, "Geist Mono SemiBold";
    "ArchivoSemiExpanded-Bold.ttf" => "Archivo SemiExpanded", true, "Archivo SemiExpanded Bold";
    "ArchivoSemiExpanded-ExtraBold.ttf" => "Archivo SemiExpanded ExtraBold", false, "Archivo SemiExpanded ExtraBold";
    "Audiowide-Regular.ttf" => "Audiowide", false, "Audiowide Regular";
    "Monocraft-Regular.ttf" => "Monocraft", false, "Monocraft";
    "Monocraft-Bold.ttf" => "Monocraft", true, "Monocraft Bold";
};

/// The redesign's faces (SIL OFL, `assets/fonts`).
const REDESIGN: &[(&[u8], &str, bool, &str)] = &[
    (include_bytes!("../assets/fonts/Gabarito-Bold.ttf"), "Gabarito", true, "Gabarito Bold"),
    (include_bytes!("../assets/fonts/Gabarito-ExtraBold.ttf"), "Gabarito ExtraBold", false, "Gabarito ExtraBold"),
    (include_bytes!("../assets/fonts/Onest-Regular.ttf"), "Onest", false, "Onest Regular"),
    (include_bytes!("../assets/fonts/Onest-Medium.ttf"), "Onest Medium", false, "Onest Medium"),
    (include_bytes!("../assets/fonts/Onest-SemiBold.ttf"), "Onest SemiBold", false, "Onest SemiBold"),
    (include_bytes!("../assets/fonts/Onest-SemiBold.ttf"), "Onest", true, "Onest Bold"),
];

pub struct Face {
    pub typeface: Typeface,
    pub name: String,
    upem: f32,
    ascender: f32,
    descender: f32,
    line_gap: f32,
    cap_height: f32,
    underline_pos: f32,
    underline_thick: f32,
    strike_pos: f32,
    strike_thick: f32,
    advances: Vec<u16>,
}

fn table(face: &Typeface, tag: &[u8; 4]) -> Vec<u8> {
    let tag = u32::from_be_bytes(*tag);
    let size = face.get_table_size(tag).unwrap_or(0);
    let mut out = vec![0; size];
    if size > 0 {
        face.get_table_data(tag, &mut out);
    }
    out
}

fn be16(data: &[u8], at: usize) -> u16 {
    data.get(at..at + 2).map(|b| u16::from_be_bytes([b[0], b[1]])).unwrap_or(0)
}

fn be16s(data: &[u8], at: usize) -> i16 {
    be16(data, at) as i16
}

impl Face {
    fn new(typeface: Typeface, name: &str) -> Face {
        let head = table(&typeface, b"head");
        let hhea = table(&typeface, b"hhea");
        let os2 = table(&typeface, b"OS/2");
        let post = table(&typeface, b"post");
        let hmtx = table(&typeface, b"hmtx");
        let upem = be16(&head, 18).max(16) as f32;
        let metrics = be16(&hhea, 34) as usize;
        let advances = (0..metrics.min(hmtx.len() / 4)).map(|i| be16(&hmtx, i * 4)).collect();
        let cap = if os2.len() >= 90 && be16(&os2, 0) >= 2 { be16s(&os2, 88) as f32 } else { upem * 0.7 };
        Face {
            name: name.to_string(),
            upem,
            ascender: be16s(&hhea, 4) as f32,
            descender: be16s(&hhea, 6) as f32,
            line_gap: be16s(&hhea, 8) as f32,
            cap_height: cap,
            underline_pos: -be16s(&post, 8) as f32,
            underline_thick: be16s(&post, 10) as f32,
            strike_pos: -(be16s(&os2, 28) as f32),
            strike_thick: be16s(&os2, 26) as f32,
            advances,
            typeface,
        }
    }

    pub fn advance(&self, glyph: u16, size: f32) -> f32 {
        let units = self.advances.get(glyph as usize).or(self.advances.last()).copied().unwrap_or(0);
        units as f32 * size / self.upem
    }

    /// Logical bounds (a bare `Text`): ascent and line height without the cap-height balancing.
    pub fn logical_metrics(&self, size: f32) -> (f32, f32) {
        let scale = size / self.upem;
        let ascent = self.ascender * scale;
        let descent = -self.descender * scale;
        (ascent, ascent + descent)
    }

    pub fn leading_logical(&self, size: f32) -> f32 {
        self.line_gap * size / self.upem
    }

    /// (ascent as a positive distance, line height) in the center-bounds mode Modena uses for all control text.
    pub fn center_metrics(&self, size: f32) -> (f32, f32) {
        let scale = size / self.upem;
        let ascent = (-(self.ascender * scale) - 0.75) as i32 as f32;
        let mut ascent = ascent;
        let mut descent = ((-self.descender * scale) + 0.75) as i32 as f32;
        let leading = ((self.line_gap * scale) + 0.75) as i32 as f32;
        let cap = ((self.cap_height * scale) + 0.75) as i32 as f32;
        let top_padding = -ascent - cap;
        if top_padding > descent {
            descent = top_padding;
        } else {
            ascent += top_padding - descent;
        }
        let _ = leading;
        (-ascent, -ascent + descent)
    }

    pub fn leading(&self, size: f32) -> f32 {
        ((self.line_gap * size / self.upem) + 0.75) as i32 as f32
    }
}

struct Library {
    mgr: FontMgr,
    /// lower-case family -> (regular, bold)
    families: HashMap<String, (Option<Rc<Face>>, Option<Rc<Face>>)>,
    full: HashMap<String, Rc<Face>>,
    resolved: HashMap<(String, bool, bool), Rc<Face>>,
    fallback: HashMap<(char, bool), Option<Rc<Face>>>,
}

impl Library {
    fn new() -> Library {
        let mut lib = Library { mgr: FontMgr::new(), families: HashMap::new(), full: HashMap::new(), resolved: HashMap::new(), fallback: HashMap::new() };
        for (bytes, family, bold, full) in BUNDLED.iter().chain(REDESIGN) {
            // SAFETY: the bundled fonts are in the binary (`'static`): Skia reads them in place instead of a 1.7 MB copy
            lib.add_data(unsafe { Data::new_bytes(bytes) }, family, *bold, full);
        }
        lib
    }

    fn add(&mut self, bytes: &[u8], family: &str, bold: bool, full: &str) {
        self.add_data(Data::new_copy(bytes), family, bold, full);
    }

    fn add_data(&mut self, data: Data, family: &str, bold: bool, full: &str) {
        let Some(typeface) = self.mgr.new_from_data(data, None) else {
            return;
        };
        let face = Rc::new(Face::new(typeface, full));
        let entry = self.families.entry(family.to_lowercase()).or_default();
        if bold {
            entry.1 = Some(face.clone());
        } else {
            entry.0 = Some(face.clone());
        }
        self.full.insert(full.to_lowercase(), face);
        self.resolved.clear();
    }

    fn system(&mut self, family: &str, bold: bool, italic: bool) -> Option<Rc<Face>> {
        let style = FontStyle::new(
            if bold { skia_safe::font_style::Weight::BOLD } else { skia_safe::font_style::Weight::NORMAL },
            skia_safe::font_style::Width::NORMAL,
            if italic { skia_safe::font_style::Slant::Italic } else { skia_safe::font_style::Slant::Upright },
        );
        let typeface = self.mgr.match_family_style(family, style)?;
        // fontconfig substitutes freely: only accept the family that was asked for (generic names excepted)
        let generic = matches!(family, "sans-serif" | "monospace" | "serif");
        if !generic && !typeface.family_name().eq_ignore_ascii_case(family) {
            return None;
        }
        let name = typeface.family_name();
        Some(Rc::new(Face::new(typeface, &name)))
    }

    fn resolve(&mut self, family: &str, bold: bool, italic: bool) -> Rc<Face> {
        let key = (family.to_lowercase(), bold, italic);
        if let Some(face) = self.resolved.get(&key) {
            return face.clone();
        }
        // none of the bundled families has an italic cut: JavaFX then answers with the regular one, bold or not
        let found = self
            .families
            .get(&key.0)
            .and_then(|(regular, b)| if bold && !italic { b.clone().or(regular.clone()) } else { regular.clone().or(b.clone()) })
            .or_else(|| self.full.get(&key.0).cloned())
            .or_else(|| match key.0.as_str() {
                "system" | "sansserif" | "sans-serif" => None,
                "monospace" | "monospaced" => self.system("monospace", bold, italic),
                "serif" => self.system("serif", bold, italic),
                _ => self.system(family, bold, italic),
            })
            .or_else(|| self.system("sans-serif", bold, italic))
            .unwrap_or_else(|| self.families.get("geist").and_then(|f| f.0.clone()).expect("bundled font"));
        self.resolved.insert(key, found.clone());
        found
    }

    fn for_char(&mut self, c: char, bold: bool) -> Option<Rc<Face>> {
        if let Some(hit) = self.fallback.get(&(c, bold)) {
            return hit.clone();
        }
        let style = if bold { FontStyle::bold() } else { FontStyle::normal() };
        // "sans-serif" is fontconfig's generic name; DirectWrite and CoreText do not know it and take the default family
        let family = if cfg!(any(windows, target_os = "macos")) { "" } else { "sans-serif" };
        let face = self
            .mgr
            .match_family_style_character(family, style, &[], c as i32)
            .map(|t| {
                let name = t.family_name();
                Rc::new(Face::new(t, &name))
            });
        self.fallback.insert((c, bold), face.clone());
        face
    }
}

thread_local! {
    static LIBRARY: RefCell<Library> = RefCell::new(Library::new());
}

/// `Font.loadFont`: adds a font under the family JavaFX would give it.
pub fn register_font(bytes: &[u8], family: &str, bold: bool, full_name: &str) {
    LIBRARY.with(|l| l.borrow_mut().add(bytes, family, bold, full_name));
}

pub fn face(spec: &FontSpec) -> Rc<Face> {
    // JavaFX's CSS takes the first family of a list
    let family = spec.family.split(',').next().unwrap_or("System").trim().trim_matches(['"', '\'']);
    LIBRARY.with(|l| l.borrow_mut().resolve(family, spec.weight >= 700, spec.italic))
}

fn fallback_face(c: char, bold: bool) -> Option<Rc<Face>> {
    LIBRARY.with(|l| l.borrow_mut().for_char(c, bold))
}

/// A Skia font for drawing `face` at `size`.
pub fn skia_font(face: &Face, size: f64) -> Font {
    let mut f = Font::new(face.typeface.clone(), size as f32);
    f.set_subpixel(true);
    f.set_edging(font::Edging::AntiAlias);
    // JavaFX rasterises unhinted
    f.set_hinting(skia_safe::FontHinting::None);
    f.set_linear_metrics(true);
    f
}

/// One character placed on a line.
#[derive(Clone, Copy)]
pub struct Glyph {
    pub byte: usize,
    pub glyph: u16,
    /// 0 = the line's own face, else index+1 into `Layout::extra_faces`.
    pub face: u8,
    pub x: f32,
    pub advance: f32,
}

#[derive(Clone, Default)]
pub struct Line {
    pub start: usize,
    pub end: usize,
    pub glyphs: Vec<Glyph>,
    /// Width without trailing spaces.
    pub width: f64,
    /// Width with every character.
    pub full_width: f64,
}

pub struct Layout {
    pub face: Rc<Face>,
    pub extra_faces: Vec<Rc<Face>>,
    pub size: f64,
    pub lines: Vec<Line>,
    pub width: f64,
    pub height: f64,
    /// From the top of a line to its baseline.
    pub ascent: f64,
    pub line_height: f64,
    pub spacing: f64,
}

impl Layout {
    pub fn baseline(&self, line: usize) -> f64 {
        self.ascent + line as f64 * (self.line_height + self.spacing)
    }

    pub fn underline(&self) -> (f64, f64) {
        let s = self.size as f32 / self.face.upem;
        ((self.face.underline_pos * s) as f64, (self.face.underline_thick * s) as f64)
    }

    pub fn strikethrough(&self) -> (f64, f64) {
        let s = self.size as f32 / self.face.upem;
        ((self.face.strike_pos * s) as f64, (self.face.strike_thick * s) as f64)
    }

    /// Draws the lines with their left edges at `x` + alignment offset within `box_width`; `y` is the layout's top.
    pub fn draw(&self, canvas: &skia_safe::Canvas, x: f64, y: f64, box_width: f64, align: crate::node::TextAlignment, paint: &skia_safe::Paint) {
        self.draw_smoothed(canvas, x, y, box_width, align, paint, false)
    }

    /// `lcd`: Modena's `.text { -fx-font-smoothing-type: lcd }`; like JavaFX for plain colours (translucent too), not gradients.
    #[allow(clippy::too_many_arguments)]
    pub fn draw_smoothed(&self, canvas: &skia_safe::Canvas, x: f64, y: f64, box_width: f64, align: crate::node::TextAlignment, paint: &skia_safe::Paint, lcd: bool) {
        use crate::node::TextAlignment;
        let lcd = lcd && paint.shader().is_none();
        let smoothed = |face: &Face| {
            let mut f = skia_font(face, self.size);
            if lcd {
                f.set_edging(font::Edging::SubpixelAntiAlias);
            }
            f
        };
        let main = smoothed(&self.face);
        let extras: Vec<Font> = self.extra_faces.iter().map(|f| smoothed(f)).collect();
        for (i, line) in self.lines.iter().enumerate() {
            let offset = match align {
                TextAlignment::Center => (box_width - line.width) / 2.0,
                TextAlignment::Right => box_width - line.width,
                _ => 0.0,
            };
            let baseline = (y + self.baseline(i)) as f32;
            let left = (x + offset) as f32;
            let mut at = 0;
            while at < line.glyphs.len() {
                let face = line.glyphs[at].face;
                let end = line.glyphs[at..].iter().position(|g| g.face != face).map_or(line.glyphs.len(), |p| at + p);
                let ids: Vec<u16> = line.glyphs[at..end].iter().map(|g| g.glyph).collect();
                let positions: Vec<skia_safe::Point> = line.glyphs[at..end].iter().map(|g| skia_safe::Point::new(g.x, 0.0)).collect();
                let font = if face == 0 { &main } else { &extras[face as usize - 1] };
                canvas.draw_glyphs_at(&ids, &positions[..], (left, baseline), font, paint);
                at = end;
            }
        }
    }
}

fn shape(face: &Rc<Face>, extra: &mut Vec<Rc<Face>>, text: &str, offset: usize, size: f32, bold: bool) -> Vec<Glyph> {
    let mut out = Vec::with_capacity(text.len());
    let mut x = 0.0f32;
    for (i, c) in text.char_indices() {
        // control characters and joiners take no room
        let invisible = matches!(c, '\r' | '\u{200b}'..='\u{200f}' | '\u{fe00}'..='\u{fe0f}' | '\u{2060}');
        let draw = if c == '\t' { ' ' } else { c };
        let mut index = 0u8;
        let mut glyph = face.typeface.unichar_to_glyph(draw as i32);
        let mut used = face.clone();
        if glyph == 0 && !invisible && !draw.is_control() {
            if let Some(other) = fallback_face(draw, bold) {
                let g = other.typeface.unichar_to_glyph(draw as i32);
                if g != 0 {
                    glyph = g;
                    index = match extra.iter().position(|f| f.name == other.name) {
                        Some(p) => p as u8 + 1,
                        None => {
                            extra.push(other.clone());
                            extra.len() as u8
                        }
                    };
                    used = extra[index as usize - 1].clone();
                }
            }
        }
        let advance = if invisible {
            0.0
        } else if c == '\t' {
            used.advance(glyph, size) * 8.0
        } else {
            used.advance(glyph, size)
        };
        out.push(Glyph { byte: offset + i, glyph, face: index, x, advance });
        x += advance;
    }
    out
}

/// Lays `text` out like a JavaFX `Text`: paragraphs at newlines, wrapped at `wrap` px when > 0.
pub fn layout(spec: &FontSpec, text: &str, wrap: f64, line_spacing: f64) -> Layout {
    layout_mode(spec, text, wrap, line_spacing, true)
}

thread_local! {
    static LAYOUTS: RefCell<HashMap<(String, u64, u32, bool, String, u64, u64, bool), Rc<Layout>>> = RefCell::new(HashMap::new());
}

/// Cached layouts: the same label text is measured many times per pass.
pub fn layout_cached(spec: &FontSpec, text: &str, wrap: f64, line_spacing: f64, center: bool) -> Rc<Layout> {
    let key = (spec.family.to_string(), spec.size.to_bits(), spec.weight, spec.italic, text.to_string(), wrap.to_bits(), line_spacing.to_bits(), center);
    if let Some(l) = LAYOUTS.with(|c| c.borrow().get(&key).cloned()) {
        return l;
    }
    let l = Rc::new(layout_mode(spec, text, wrap, line_spacing, center));
    LAYOUTS.with(|c| {
        let mut c = c.borrow_mut();
        if c.len() > 4000 {
            c.clear();
        }
        c.insert(key, l.clone());
    });
    l
}

/// `center`: `-fx-bounds-type: logical_vertical_center` (labels, fields); false = plain logical bounds (a bare `Text`).
pub fn layout_mode(spec: &FontSpec, text: &str, wrap: f64, line_spacing: f64, center: bool) -> Layout {
    let face = face(spec);
    let size = spec.size as f32;
    let (ascent, line_height, leading) = if center {
        let (a, h) = face.center_metrics(size);
        (a, h, face.leading(size))
    } else {
        let (a, h) = face.logical_metrics(size);
        (a, h, face.leading_logical(size))
    };
    let mut extra = Vec::new();
    let mut lines = Vec::new();
    let bold = spec.weight >= 700;
    let mut paragraph_start = 0;
    for paragraph in text.split('\n') {
        let glyphs = shape(&face, &mut extra, paragraph, paragraph_start, size, bold);
        wrap_paragraph(paragraph, paragraph_start, glyphs, wrap as f32, &mut lines);
        paragraph_start += paragraph.len() + 1;
    }
    let n = lines.len() as f64;
    let full = lines.iter().map(|l| l.full_width).fold(0.0, f64::max);
    // a text that had to wrap reports the wrapping width, one that fitted its own
    let wrapped = lines.len() > text.split('\n').count();
    let full = if wrap <= 0.0 { full } else if wrapped { wrap } else { full.min(wrap) };
    let line_height = line_height as f64 + leading as f64;
    let height = n * line_height - leading as f64 + (n - 1.0) * line_spacing;
    Layout { face, extra_faces: extra, size: spec.size, lines, width: full, height, ascent: ascent as f64, line_height, spacing: line_spacing }
}

fn make_line(source: &str, start: usize, base: usize, glyphs: &[Glyph]) -> Line {
    let origin = glyphs.first().map_or(0.0, |g| g.x);
    let placed: Vec<Glyph> = glyphs.iter().map(|g| Glyph { x: g.x - origin, ..*g }).collect();
    let full: f32 = placed.iter().fold(0.0, |w, g| w + g.advance);
    let trimmed = placed
        .iter()
        .rev()
        .skip_while(|g| source[g.byte - base..].starts_with(char::is_whitespace))
        .map(|g| g.x + g.advance)
        .next()
        .unwrap_or(0.0);
    let end = glyphs.last().map_or(start, |g| g.byte + source[g.byte - base..].chars().next().map_or(1, char::len_utf8));
    Line { start, end, glyphs: placed, width: trimmed as f64, full_width: full as f64 }
}

fn wrap_paragraph(source: &str, base: usize, glyphs: Vec<Glyph>, wrap: f32, lines: &mut Vec<Line>) {
    let chars: Vec<char> = source.chars().collect();
    let mut start = 0;
    let total = glyphs.len();
    if wrap <= 0.0 || total == 0 {
        lines.push(make_line(source, base, base, &glyphs));
        return;
    }
    while start < total {
        let origin = glyphs[start].x;
        let hit = (start..total).find(|&i| glyphs[i].x + glyphs[i].advance - origin > wrap);
        let Some(hit) = hit else {
            lines.push(make_line(source, glyphs[start].byte, base, &glyphs[start..]));
            break;
        };
        let mut offset = hit;
        if offset + 1 < total && chars[offset] == ' ' {
            offset += 1;
        }
        let mut brk = offset;
        let cjk = |c: char| matches!(c, '\u{2e80}'..='\u{9fff}' | '\u{ac00}'..='\u{d7af}' | '\u{f900}'..='\u{faff}');
        let mut current = chars[brk].is_whitespace();
        while brk > start {
            let previous = chars[brk - 1].is_whitespace();
            if (!current && previous) || cjk(chars[brk]) || cjk(chars[brk - 1]) {
                break;
            }
            current = previous;
            brk -= 1;
        }
        if brk <= start {
            brk = hit.max(start + 1);
        }
        lines.push(make_line(source, glyphs[start].byte, base, &glyphs[start..brk]));
        start = brk;
    }
}

/// `Utils.computeTextWidth(font, text, 0)` (control text: center bounds).
pub fn width(spec: &FontSpec, text: &str) -> f64 {
    layout_cached(spec, text, 0.0, 0.0, true).width
}

/// Height of `text` wrapped at `wrap` (0 = no wrapping).
pub fn height(spec: &FontSpec, text: &str, wrap: f64, line_spacing: f64) -> f64 {
    layout_cached(spec, text, wrap, line_spacing, true).height
}

/// `Utils.computeClippedText` for the ellipsis styles.
pub fn clipped(spec: &FontSpec, text: &str, available: f64, overrun: crate::node::Overrun) -> String {
    use crate::node::Overrun;
    let full = width(spec, text);
    if full - available < 0.001 {
        return text.to_string();
    }
    let ellipsis = if overrun == Overrun::Clip { "" } else { "..." };
    let ellipsis_width = width(spec, ellipsis);
    if available < ellipsis_width {
        return String::new();
    }
    let room = available - ellipsis_width;
    let chars: Vec<char> = text.chars().collect();
    let l = layout(spec, text, 0.0, 0.0);
    let glyphs: Vec<Glyph> = l.lines.iter().flat_map(|line| line.glyphs.iter().copied()).collect();
    match overrun {
        Overrun::LeadingEllipsis => {
            let total = l.lines[0].full_width;
            let from = glyphs.iter().position(|g| total - g.x as f64 <= room).unwrap_or(chars.len());
            format!("{ellipsis}{}", chars[from..].iter().collect::<String>())
        }
        Overrun::CenterEllipsis => {
            let (mut head, mut tail, mut used) = (0, 0, 0.0);
            loop {
                if head + tail >= chars.len() {
                    break;
                }
                let front = glyphs[head].advance as f64;
                if used + front > room {
                    break;
                }
                used += front;
                head += 1;
                if head + tail >= chars.len() {
                    break;
                }
                let back = glyphs[chars.len() - 1 - tail].advance as f64;
                if used + back > room {
                    break;
                }
                used += back;
                tail += 1;
            }
            let h: String = chars[..head].iter().collect();
            let t: String = chars[chars.len() - tail..].iter().collect();
            format!("{h}{ellipsis}{t}")
        }
        _ => {
            // computeTruncationIndex: the character under the point 2 px before the room ends
            let at = room - 2.0;
            let mut n = glyphs.iter().position(|g| at < (g.x + g.advance) as f64).unwrap_or(chars.len());
            if n >= chars.len() {
                return text.to_string();
            }
            if overrun == Overrun::WordEllipsis {
                if let Some(space) = chars[..n].iter().rposition(|c| c.is_whitespace()) {
                    n = space;
                }
            }
            format!("{}{ellipsis}", chars[..n].iter().collect::<String>())
        }
    }
}

/// `Utils.computeClippedWrappedText` (trailing styles): cut at the first line that starts below `max_height`, then
/// drop characters until text and ellipsis fit.
pub fn clipped_wrapped(spec: &FontSpec, text: &str, wrap: f64, max_height: f64, line_spacing: f64, overrun: crate::node::Overrun) -> String {
    let ellipsis = if overrun == crate::node::Overrun::Clip { "" } else { "..." };
    let height = max_height + line_spacing;
    let one = layout_cached(spec, "...", 0.0, line_spacing, true);
    if wrap < width(spec, ellipsis) || height < one.height {
        return text.to_string();
    }
    let wrap = wrap.ceil();
    // the byte where the line under y = height starts, if there is one
    let hit = |s: &str| -> Option<usize> {
        let l = layout_cached(spec, s, wrap, line_spacing, true);
        let index = ((height + 0.001) / (l.line_height + line_spacing)).floor() as usize;
        l.lines.get(index).map(|line| line.start)
    };
    let Some(at) = hit(text) else { return text.to_string() };
    if at == 0 || at >= text.len() {
        return text.to_string();
    }
    let mut head = text[..at].to_string();
    loop {
        let result = format!("{head}{ellipsis}");
        match hit(&result) {
            Some(h) if h > 0 && h < result.len() && !head.is_empty() => {
                head.pop();
            }
            _ => return result,
        }
    }
}
