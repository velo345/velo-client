//! `velo.client.namestyle.NameStyle`: a Velo+ name style and its wire form
//! `1|effect|speed|flags|colors|icon|where`. (Effect list and presets generated from the Java file.)
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Effect {
    Solid,
    Gradient,
    Wave,
    Rainbow,
    Pulse,
    Shimmer,
    Neon,
    Sparkle,
    Fire,
    Aurora,
    Glitch,
    Chroma,
    Stripes,
    Scanner,
    Heartbeat,
    Strobe,
    Lava,
    Electric,
    Reveal,
    Matrix,
    Duo,
}
impl Effect {
    pub const ALL: [Effect; 21] = [Effect::Solid, Effect::Gradient, Effect::Wave, Effect::Rainbow, Effect::Pulse, Effect::Shimmer, Effect::Neon, Effect::Sparkle, Effect::Fire, Effect::Aurora, Effect::Glitch, Effect::Chroma, Effect::Stripes, Effect::Scanner, Effect::Heartbeat, Effect::Strobe, Effect::Lava, Effect::Electric, Effect::Reveal, Effect::Matrix, Effect::Duo];

    pub fn id(self) -> &'static str {
        match self {
            Effect::Solid => "solid",
            Effect::Gradient => "gradient",
            Effect::Wave => "wave",
            Effect::Rainbow => "rainbow",
            Effect::Pulse => "pulse",
            Effect::Shimmer => "shimmer",
            Effect::Neon => "neon",
            Effect::Sparkle => "sparkle",
            Effect::Fire => "fire",
            Effect::Aurora => "aurora",
            Effect::Glitch => "glitch",
            Effect::Chroma => "chroma",
            Effect::Stripes => "stripes",
            Effect::Scanner => "scanner",
            Effect::Heartbeat => "heartbeat",
            Effect::Strobe => "strobe",
            Effect::Lava => "lava",
            Effect::Electric => "electric",
            Effect::Reveal => "reveal",
            Effect::Matrix => "matrix",
            Effect::Duo => "duo",
        }
    }

    pub fn label(self) -> &'static str {
        match self {
            Effect::Solid => "Solid",
            Effect::Gradient => "Gradient",
            Effect::Wave => "Wave",
            Effect::Rainbow => "Rainbow",
            Effect::Pulse => "Pulse",
            Effect::Shimmer => "Shimmer",
            Effect::Neon => "Neon",
            Effect::Sparkle => "Sparkle",
            Effect::Fire => "Fire",
            Effect::Aurora => "Aurora",
            Effect::Glitch => "Glitch",
            Effect::Chroma => "Chroma",
            Effect::Stripes => "Stripes",
            Effect::Scanner => "Scanner",
            Effect::Heartbeat => "Heartbeat",
            Effect::Strobe => "Strobe",
            Effect::Lava => "Lava",
            Effect::Electric => "Electric",
            Effect::Reveal => "Reveal",
            Effect::Matrix => "Matrix",
            Effect::Duo => "Duo",
        }
    }

    pub fn blurb(self) -> &'static str {
        match self {
            Effect::Solid => "One colour, no movement",
            Effect::Gradient => "Your colours across the name",
            Effect::Wave => "A gradient that flows along",
            Effect::Rainbow => "Every colour, always moving",
            Effect::Pulse => "Breathes between your colours",
            Effect::Shimmer => "A bright shine sweeps across",
            Effect::Neon => "Glows and flickers like a sign",
            Effect::Sparkle => "Letters twinkle at random",
            Effect::Fire => "Flickers like flames",
            Effect::Aurora => "Slow northern lights",
            Effect::Glitch => "Breaks up now and then",
            Effect::Chroma => "Fast colour cycling per letter",
            Effect::Stripes => "Candy stripes sliding by",
            Effect::Scanner => "A light runs back and forth",
            Effect::Heartbeat => "Double pulse, like a heart",
            Effect::Strobe => "Hard flashes between colours",
            Effect::Lava => "Slow, thick molten glow",
            Effect::Electric => "Lightning cracks through",
            Effect::Reveal => "Letters light up one by one",
            Effect::Matrix => "Falling code over your name",
            Effect::Duo => "Letters swap between colours",
        }
    }

    pub fn animated(self) -> bool {
        !matches!(self, Effect::Solid | Effect::Gradient)
    }

    /// Whether the colours matter (rainbow and chroma make their own).
    pub fn uses_colors(self) -> bool {
        !matches!(self, Effect::Rainbow | Effect::Chroma)
    }

    /// Whether the Spread setting changes anything.
    pub fn uses_spread(self) -> bool {
        use Effect::*;
        matches!(self, Gradient | Wave | Rainbow | Chroma | Aurora | Stripes | Shimmer | Scanner | Pulse)
    }

    pub fn by_id(id: &str) -> Option<Effect> {
        Effect::ALL.into_iter().find(|e| e.id() == id)
    }
}

/// Icons that can go in front of the name (0 = none).
pub const ICONS: [&str; 21] = ["", "✦", "★", "♛", "⚡", "❤", "☠", "⚔", "✿", "♦", "☾", "❄", "♪", "☀", "✪", "❁", "♨", "☘", "⚜", "☢", "☯"];
/// Fonts a name can be drawn in: (label, font id).
pub const FONTS: [(&str, &str); 9] = [("Minecraft", "velo-client:mc"), ("Sora", "velo-client:hud_sora"), ("Space Grotesk", "velo-client:hud_space_grotesk"), ("Poppins", "velo-client:hud_poppins"), ("IBM Plex", "velo-client:hud_plex"), ("JetBrains Mono", "velo-client:hud_mono"), ("Audiowide", "velo-client:hud_audiowide"), ("Inter", "velo-client:ui"), ("Smooth", "minecraft:uniform")];

pub const MAX_COLORS: usize = 6;
pub const MIN_SPEED: i32 = 1;
pub const MAX_SPEED: i32 = 40;

#[derive(Clone, Debug)]
pub struct NameStyle {
    pub effect: Effect,
    pub speed: i32,
    pub spread: i32,
    pub font: i32,
    pub bold: bool,
    pub italic: bool,
    pub underline: bool,
    pub glow: bool,
    pub reverse: bool,
    pub colors: Vec<i32>,
    pub icon: i32,
    pub chat: bool,
    pub tab: bool,
    pub name_tag: bool,
}

impl PartialEq for NameStyle {
    fn eq(&self, other: &Self) -> bool {
        self.encode() == other.encode()
    }
}

impl Eq for NameStyle {}

impl Default for NameStyle {
    /// `NameStyle.defaults()`: the first preset.
    fn default() -> Self {
        presets()[0].1.clone()
    }
}

impl NameStyle {
    /// The Java record's constructor limits; call after changing fields by hand.
    pub fn normalized(mut self) -> Self {
        self.speed = self.speed.clamp(MIN_SPEED, MAX_SPEED);
        self.spread = self.spread.clamp(1, 9);
        if self.font < 0 || self.font as usize >= FONTS.len() {
            self.font = 0;
        }
        if self.colors.is_empty() {
            self.colors = vec![0xFFFFFF];
        }
        self.colors.truncate(MAX_COLORS);
        if self.icon < 0 || self.icon as usize >= ICONS.len() {
            self.icon = 0;
        }
        self
    }

    pub fn icon_text(&self) -> &'static str {
        ICONS[self.icon as usize]
    }

    /// The wire form (`1|wave|12|bg|ff4d4d,ffb84d|3|ctn`).
    pub fn encode(&self) -> String {
        let mut flags = String::new();
        for (on, c) in [(self.bold, 'b'), (self.italic, 'i'), (self.underline, 'u'), (self.glow, 'g'), (self.reverse, 'r')] {
            if on {
                flags.push(c);
            }
        }
        if self.spread != 5 {
            flags.push_str(&self.spread.to_string());
        }
        if self.font > 0 {
            flags.push((b'A' + self.font as u8) as char);
        }
        let colors: Vec<String> = self.colors.iter().map(|c| format!("{:06x}", c & 0xFFFFFF)).collect();
        let mut place = String::new();
        for (on, c) in [(self.chat, 'c'), (self.tab, 't'), (self.name_tag, 'n')] {
            if on {
                place.push(c);
            }
        }
        format!("1|{}|{}|{}|{}|{}|{}", self.effect.id(), self.speed, flags, colors.join(","), self.icon, place)
    }

    /// Parses the wire form; None for anything malformed.
    pub fn decode(text: &str) -> Option<NameStyle> {
        if text.encode_utf16().count() > 96 {
            return None;
        }
        let parts: Vec<&str> = text.split('|').collect();
        if parts.len() != 7 || parts[0] != "1" {
            return None;
        }
        let effect = Effect::by_id(parts[1])?;
        let speed: i32 = parts[2].parse().ok()?;
        let flags = parts[3];
        // Java's split drops trailing empty pieces
        let mut hex: Vec<&str> = parts[4].split(',').collect();
        while hex.len() > 1 && hex.last() == Some(&"") {
            hex.pop();
        }
        if hex.len() > MAX_COLORS || (parts[4].contains(',') && hex == [""]) {
            return None;
        }
        let mut colors = Vec::new();
        for h in hex {
            if h.len() != 6 || !h.bytes().all(|b| b.is_ascii_hexdigit()) {
                return None;
            }
            colors.push(i32::from_str_radix(h, 16).ok()?);
        }
        let icon: i32 = parts[5].parse().ok()?;
        let place = parts[6];
        let mut spread = 5;
        let mut font = 0;
        for c in flags.chars() {
            if ('1'..='9').contains(&c) {
                spread = c as i32 - '0' as i32;
            } else if c.is_ascii_uppercase() {
                font = c as i32 - 'A' as i32;
            }
        }
        Some(
            NameStyle {
                effect,
                speed,
                spread,
                font,
                bold: flags.contains('b'),
                italic: flags.contains('i'),
                underline: flags.contains('u'),
                glow: flags.contains('g'),
                reverse: flags.contains('r'),
                colors,
                icon,
                chat: place.contains('c'),
                tab: place.contains('t'),
                name_tag: place.contains('n'),
            }
            .normalized(),
        )
    }
}

fn make(effect: Effect, speed: i32, flags: &str, icon: i32, colors: &[i32]) -> NameStyle {
    NameStyle {
        effect,
        speed,
        spread: 5,
        font: 0,
        bold: flags.contains('b'),
        italic: flags.contains('i'),
        underline: flags.contains('u'),
        glow: flags.contains('g'),
        reverse: flags.contains('r'),
        colors: colors.to_vec(),
        icon,
        chat: true,
        tab: true,
        name_tag: true,
    }
    .normalized()
}

/// The preset gallery: (name, style).
pub fn presets() -> Vec<(&'static str, NameStyle)> {
    use Effect::*;
    vec![
        ("Velo", make(Wave, 10, "bg", 1, &[0xFF2D3C, 0xFF7A7E, 0xFFD1D3])),
        ("Inferno", make(Fire, 14, "bg", 15, &[0xFF2A00, 0xFF8A00, 0xFFE14D])),
        ("Aurora", make(Aurora, 6, "g", 10, &[0x3DDC97, 0x2DD4BF, 0x5AA9FF, 0xB46CFF])),
        ("Rainbow", make(Rainbow, 10, "b", 0, &[])),
        ("Neon Pink", make(Neon, 10, "bg", 14, &[0xFF4FD8, 0xFF9DEB])),
        ("Gold Rush", make(Shimmer, 12, "b", 3, &[0xF7C04A, 0xFFE08A, 0xC88A14])),
        ("Ocean", make(Wave, 7, "", 0, &[0x0B6CFF, 0x2DD4BF, 0x9BF6FF])),
        ("Glitch", make(Glitch, 16, "b", 19, &[0x00FFD0, 0xFF2D7A, 0xFFFFFF])),
        ("Sakura", make(Sparkle, 8, "i", 8, &[0xFFB7C5, 0xFF7AA2, 0xFFFFFF])),
        ("Toxic", make(Pulse, 9, "bg", 19, &[0x7CFF00, 0x00FF7F])),
        ("Frost", make(Shimmer, 8, "", 11, &[0x9BE7FF, 0xE6FAFF, 0x5AA9FF])),
        ("Blood Moon", make(Pulse, 6, "bg", 10, &[0x8B0000, 0xFF2D3C])),
        ("Vaporwave", make(Wave, 9, "i", 12, &[0xFF71CE, 0x01CDFE, 0xB967FF, 0xFFFB96])),
        ("Galaxy", make(Sparkle, 10, "g", 2, &[0x6A00FF, 0xB46CFF, 0x00B4FF])),
        ("Sunset", make(Gradient, 10, "b", 13, &[0xFF5E62, 0xFF9966, 0xFFD86F])),
        ("Chroma", make(Chroma, 18, "b", 4, &[])),
        ("Mint", make(Solid, 10, "", 18, &[0x3DDC97])),
        ("Royal", make(Gradient, 10, "bi", 3, &[0x7B2FF7, 0xF107A3])),
        ("Candy", make(Stripes, 10, "b", 8, &[0xFF4FA3, 0xFFFFFF])),
        ("Cyber Scan", make(Scanner, 12, "bg", 19, &[0x0A3D62, 0x00E5FF])),
        ("Lovesick", make(Heartbeat, 10, "bg", 5, &[0xB0003A, 0xFF4D6D])),
        ("Rave", make(Strobe, 12, "b", 4, &[0xFF00E6, 0x00FFE1, 0xFFF200])),
        ("Magma", make(Lava, 6, "bg", 15, &[0x5A0A00, 0xE23B00, 0xFFB100])),
        ("Storm", make(Electric, 12, "bg", 4, &[0x3B4CFF, 0x9FB4FF])),
        ("Spotlight", make(Reveal, 10, "b", 2, &[0x55555F, 0xFFFFFF])),
        ("Matrix", make(Matrix, 12, "g", 0, &[0x00FF41, 0x008F11])),
        ("Ice & Fire", make(Duo, 8, "b", 0, &[0x5AA9FF, 0xFF5A3C])),
    ]
}
