#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct ThemeOption {
    pub id: String,
    pub name: String,
    pub light: bool,
    pub swatch: Vec<u32>,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct ThemePalette {
    pub id: String,
    pub light: bool,
    pub background: u32,
    pub surface: u32,
    pub raised: u32,
    pub elevated: u32,
    pub line: u32,
    pub text: u32,
    pub muted: u32,
    pub faint: u32,
    pub accent: u32,
    pub on_text: u32,
    pub error: u32,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct AccentOption {
    pub id: String,
    pub name: String,
    pub color: u32,
}

const ACCENTS: [(&str, &str, u32); 10] = [
    ("red", "Red", 0xef4444),
    ("orange", "Orange", 0xf97316),
    ("amber", "Amber", 0xf5b70b),
    ("lime", "Lime", 0x84cc16),
    ("green", "Green", 0x22c55e),
    ("teal", "Teal", 0x14b8a6),
    ("sky", "Sky", 0x38bdf8),
    ("blue", "Blue", 0x3b82f6),
    ("violet", "Violet", 0x8b5cf6),
    ("pink", "Pink", 0xec4899),
];

pub fn accent_color(accent: &str) -> Option<u32> {
    let a = accent.trim();
    if let Some(hex) = a.strip_prefix('#') {
        return (hex.len() == 6).then(|| u32::from_str_radix(hex, 16).ok()).flatten();
    }
    ACCENTS.iter().find(|x| x.0 == a).map(|x| x.2)
}

#[uniffi::export]
pub fn accent_options() -> Vec<AccentOption> {
    ACCENTS.iter().map(|&(id, name, color)| AccentOption { id: id.into(), name: name.into(), color }).collect()
}

struct Css {
    id: &'static str,
    name: &'static str,
    light: bool,
    bg: u32,
    fg: u32,
    card: u32,
    secondary: u32,
    muted_fg: u32,
    border: u32,
    highlight: u32,
}

const fn css(id: &'static str, name: &'static str, light: bool, c: [u32; 7]) -> Css {
    Css { id, name, light, bg: c[0], fg: c[1], card: c[2], secondary: c[3], muted_fg: c[4], border: c[5], highlight: c[6] }
}

const THEMES: [Css; 10] = [
    css("monochrome", "Black", false, [0x0a0a0a, 0xf5f5f5, 0x141414, 0x1f1f1f, 0xa0a0a0, 0x2a2a2a, 0xf5f5f5]),
    css("dark", "Dark", false, [0x0a0a0a, 0xededed, 0x1a1a1a, 0x2a2a2a, 0xa0a0a0, 0x2a2a2a, 0x3b82f6]),
    css("white", "White", true, [0xf5f5f5, 0x1a1a1a, 0xe8e8e8, 0xdddddd, 0x555555, 0xcccccc, 0x1a1a1a]),
    css("ocean", "Ocean", false, [0x0c1821, 0xe0f4ff, 0x1b2838, 0x1e3a52, 0x94c5e0, 0x1e3a52, 0x06b6d4]),
    css("purple", "Purple", false, [0x0f0514, 0xf3e8ff, 0x1e0a2e, 0x2d1545, 0xc4b5fd, 0x2d1545, 0xa855f7]),
    css("forest", "Forest", false, [0x0a1409, 0xe8f5e9, 0x1a2e1a, 0x2d4a2d, 0x86efac, 0x2d4a2d, 0x22c55e]),
    css("mocha", "Mocha", false, [0x1e1e2e, 0xcdd6f4, 0x313244, 0x45475a, 0xa6adc8, 0x313244, 0x89b4fa]),
    css("machiatto", "Macchiato", false, [0x24273a, 0xcad3f5, 0x363a4f, 0x494d64, 0xa5adcb, 0x363a4f, 0x8aadf4]),
    css("frappe", "Frappé", false, [0x303446, 0xc6d0f5, 0x414559, 0x51576d, 0xa5adce, 0x414559, 0x8caaee]),
    css("latte", "Latte", true, [0xeff1f5, 0x4c4f69, 0xccd0da, 0xbcc0cc, 0x6c6f85, 0xccd0da, 0x1e66f5]),
];

pub const DEFAULT_THEME: &str = "monochrome";

fn blend(a: u32, b: u32, t: f64) -> u32 {
    let ch = |s: u32| {
        let x = ((a >> s) & 0xff) as f64;
        let y = ((b >> s) & 0xff) as f64;
        ((x + (y - x) * t).round() as u32) << s
    };
    ch(16) | ch(8) | ch(0)
}

fn palette(c: &Css) -> ThemePalette {
    if c.id == DEFAULT_THEME {
        return ThemePalette {
            id: c.id.into(),
            light: false,
            background: 0x000000,
            surface: 0x0c0c0c,
            raised: 0x151515,
            elevated: 0x1e1e1e,
            line: 0x262626,
            text: 0xf5f5f5,
            muted: 0x9b9b9b,
            faint: 0x5e5e5e,
            accent: 0xbdbdbd,
            on_text: 0x000000,
            error: 0xff6b6b,
        };
    }
    ThemePalette {
        id: c.id.into(),
        light: c.light,
        background: c.bg,
        surface: blend(c.bg, c.card, 0.5),
        raised: c.card,
        elevated: c.secondary,
        line: c.border,
        text: c.fg,
        muted: c.muted_fg,
        faint: blend(c.muted_fg, c.bg, 0.45),
        accent: c.highlight,
        on_text: c.bg,
        error: if c.light { 0xd92d20 } else { 0xff6b6b },
    }
}

#[uniffi::export]
pub fn theme_options() -> Vec<ThemeOption> {
    let system = ThemeOption { id: "system".into(), name: "System".into(), light: false, swatch: vec![0x000000, 0xf5f5f5, 0xf5f5f5] };
    std::iter::once(system)
        .chain(THEMES.iter().map(|c| ThemeOption { id: c.id.into(), name: c.name.into(), light: c.light, swatch: vec![c.bg, c.fg, c.highlight] }))
        .collect()
}

#[uniffi::export]
pub fn theme_palette(id: String, system_dark: bool, accent: String) -> ThemePalette {
    let id = match id.as_str() {
        "system" if system_dark => DEFAULT_THEME,
        "system" => "white",
        "macchiato" => "machiatto",
        other => other,
    };
    let c = THEMES.iter().find(|c| c.id == id).unwrap_or(&THEMES[0]);
    let mut p = palette(c);
    if let Some(a) = accent_color(&accent) {
        p.accent = a;
    }
    p
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn palettes() {
        assert_eq!(theme_options().len(), 11);
        assert_eq!(theme_palette("system".into(), true, String::new()).background, 0);
        let w = theme_palette("system".into(), false, String::new());
        assert!(w.light);
        assert_eq!((w.background, w.surface, w.on_text), (0xf5f5f5, 0xefefef, 0xf5f5f5));
        assert_eq!(theme_palette("nope".into(), false, String::new()).id, "monochrome");
        assert_eq!(theme_palette("macchiato".into(), false, String::new()).background, 0x24273a);
        assert_eq!(blend(0x000000, 0xffffff, 0.5), 0x808080);
        assert_eq!(theme_palette("ocean".into(), true, "red".into()).accent, 0xef4444);
        assert_eq!(theme_palette("ocean".into(), true, "#b00020".into()).accent, 0xb00020);
        assert_eq!(theme_palette("ocean".into(), true, "#zz".into()).accent, 0x06b6d4);
        assert_eq!(accent_options().len(), 10);
    }
}
