//! Colours. One colour goes in, a whole Material 3 scheme comes out, worked out
//! with Google's own colour maths (the `material-colors` crate).

use material_colors::{
    color::Rgb,
    dynamic_color::{Platform, SpecVersion},
    hct::Hct,
    image::extract_color,
    scheme::{Scheme, variant::SchemeTonalSpot},
};

use serde::{Deserialize, Serialize};
use serde_json::json;

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Color {
    Blue,
    Red,
    Yellow,
    Green,
    Violet,
    Mocha,
    /// White buttons on black, without any colour.
    Mono,
    /// Follows the thumbnail of the video that is playing.
    Video,
    /// The colour in [`Settings::custom`].
    Custom,
}

impl Color {
    /// Black day and night: it would not be itself on white. The apps then leave out
    /// the choice between light and dark.
    #[must_use]
    pub fn is_always_black(self) -> bool {
        self == Self::Mono
    }
}

/// The two colours that are not fixed, as `#rrggbb`.
#[derive(Clone, Debug, Deserialize)]
pub struct Settings {
    pub color: Color,
    pub custom: String,
    pub video: String,
    /// The dark side is black, for screens that turn black pixels off.
    #[serde(default)]
    pub black: bool,
}

impl Default for Settings {
    fn default() -> Self {
        Self {
            color: Color::Blue,
            custom: "#00897b".into(),
            video: "#4285f4".into(),
            black: false,
        }
    }
}

/// Everything the app paints with, light and dark, and a swatch for each choice.
pub fn theme(settings: &Settings) -> String {
    let named = |color, dark| -> serde_json::Map<String, serde_json::Value> {
        palette(settings, color, dark)
            .into_iter()
            .map(|(name, c)| (name.to_owned(), json!(format!("#{}", c.as_hex()))))
            .collect()
    };
    let choices: Vec<_> = CHOICES
        .iter()
        .map(|(color, name)| {
            json!({
                "id": color, "name": name, "always_black": color.is_always_black(),
                "light": named(*color, false), "dark": named(*color, true),
            })
        })
        .collect();
    json!({
        "light": named(settings.color, false),
        "dark": named(settings.color, true),
        "choices": choices,
    })
    .to_string()
}

/// Shown when a picture has no colour worth using.
const FALLBACK: u32 = 0x42_85f4;

pub const CHOICES: [(Color, &str); 9] = [
    (Color::Blue, "Blue"),
    (Color::Red, "Red"),
    (Color::Yellow, "Yellow"),
    (Color::Green, "Green"),
    (Color::Violet, "Violet"),
    (Color::Mocha, "Mocha"),
    (Color::Mono, "Black and white"),
    (Color::Video, "From the video"),
    (Color::Custom, "Your own"),
];

/// Every colour the stylesheet may use, by its Material name.
pub type Palette = Vec<(&'static str, Rgb)>;

pub fn palette(settings: &Settings, color: Color, dark: bool) -> Palette {
    let mut palette = grey(settings, color, dark);
    if dark && settings.black && !color.is_always_black() {
        for (name, color) in &mut palette {
            // What lies higher stays a bit lighter, or nobody would see where a card ends.
            let part = match *name {
                "surface" => 0.0,
                "surface-low" => 0.35,
                "surface-container" => 0.5,
                "surface-high" => 0.65,
                "surface-highest" => 0.8,
                _ => continue,
            };
            let less = |v: u8| (f64::from(v) * part).round() as u8;
            *color = Rgb::new(less(color.red), less(color.green), less(color.blue));
        }
    }
    palette
}

fn grey(settings: &Settings, color: Color, dark: bool) -> Palette {
    let seed = match color {
        Color::Mocha => return mocha(dark),
        Color::Mono => return mono(),
        Color::Blue => 0x42_85f4,
        Color::Red => 0xea_4335,
        Color::Yellow => 0xfb_bc05,
        Color::Green => 0x34_a853,
        Color::Violet => 0x67_50a4,
        Color::Video => parse(&settings.video),
        Color::Custom => parse(&settings.custom),
    };
    let scheme = SchemeTonalSpot::with_spec(
        Hct::new(Rgb::from_u32(seed)),
        dark,
        None,
        SpecVersion::Spec2025,
        Platform::Phone,
    );
    let s = Scheme::from(scheme.scheme);
    vec![
        ("primary", s.primary),
        ("on-primary", s.on_primary),
        ("primary-container", s.primary_container),
        ("on-primary-container", s.on_primary_container),
        ("secondary-container", s.secondary_container),
        ("on-secondary-container", s.on_secondary_container),
        ("tertiary", s.tertiary),
        ("surface", s.surface),
        ("surface-low", s.surface_container_low),
        ("surface-container", s.surface_container),
        ("surface-high", s.surface_container_high),
        ("surface-highest", s.surface_container_highest),
        ("on-surface", s.on_surface),
        ("on-surface-variant", s.on_surface_variant),
        ("outline", s.outline),
        ("outline-variant", s.outline_variant),
        ("inverse-surface", s.inverse_surface),
        ("inverse-on-surface", s.inverse_on_surface),
    ]
}

/// Catppuccin's own colours: Mocha when dark, Latte when light. A scheme worked
/// out from its mauve would lose the blue-grey background people pick it for.
fn mocha(dark: bool) -> Palette {
    let c = |dark_color, light_color| Rgb::from_u32(if dark { dark_color } else { light_color });
    vec![
        ("primary", c(0xcb_a6f7, 0x88_39ef)),
        ("on-primary", c(0x11_111b, 0xff_ffff)),
        ("primary-container", c(0x58_4a78, 0xe3_d3fb)),
        ("on-primary-container", c(0xed_dfff, 0x3b_1470)),
        ("secondary-container", c(0x45_475a, 0xd3_d7e6)),
        ("on-secondary-container", c(0xcd_d6f4, 0x3a_3d55)),
        ("tertiary", c(0xf5_c2e7, 0xb0_3d8f)),
        ("surface", c(0x1e_1e2e, 0xef_f1f5)),
        ("surface-low", c(0x23_2334, 0xe9_ecf2)),
        ("surface-container", c(0x28_293b, 0xe6_e9ef)),
        ("surface-high", c(0x31_3244, 0xdc_e0e8)),
        ("surface-highest", c(0x3b_3c50, 0xcc_d0da)),
        ("on-surface", c(0xcd_d6f4, 0x33_3650)),
        ("on-surface-variant", c(0xba_c2de, 0x4c_4f69)),
        ("outline", c(0x7f_849c, 0x7c_7f93)),
        ("outline-variant", c(0x45_475a, 0xbc_c0cc)),
        ("inverse-surface", c(0xcd_d6f4, 0x33_3650)),
        ("inverse-on-surface", c(0x1e_1e2e, 0xef_f1f5)),
    ]
}

/// Black and white, and greys for what lies between. The same for light and dark. What
/// has to be seen first is white: buttons, chosen things, switches.
fn mono() -> Palette {
    let grey = |light| Rgb::new(light, light, light);
    vec![
        ("primary", grey(0xff)),
        ("on-primary", grey(0x00)),
        ("primary-container", grey(0x44)),
        ("on-primary-container", grey(0xff)),
        ("secondary-container", grey(0x3a)),
        ("on-secondary-container", grey(0xff)),
        ("tertiary", grey(0xb3)),
        ("surface", grey(0x00)),
        ("surface-low", grey(0x0d)),
        ("surface-container", grey(0x14)),
        ("surface-high", grey(0x1f)),
        ("surface-highest", grey(0x2b)),
        ("on-surface", grey(0xff)),
        ("on-surface-variant", grey(0xbd)),
        ("outline", grey(0x8a)),
        ("outline-variant", grey(0x3a)),
        ("inverse-surface", grey(0xff)),
        ("inverse-on-surface", grey(0x00)),
    ]
}

fn parse(hex: &str) -> u32 {
    u32::from_str_radix(hex.trim_start_matches('#'), 16).unwrap_or(FALLBACK)
}

/// The colour that suits a picture best, the way Android picks one from a
/// wallpaper.
pub fn seed_from_pixels(rgba: &[u8]) -> u32 {
    let pixels: Vec<Rgb> = rgba
        .as_chunks::<4>()
        .0
        .iter()
        .filter(|p| p[3] == 255)
        .map(|p| Rgb::new(p[0], p[1], p[2]))
        .collect();
    if pixels.is_empty() {
        return FALLBACK;
    }
    let Rgb { red, green, blue } = extract_color(&pixels);
    u32::from_be_bytes([0, red, green, blue])
}

#[cfg(test)]
mod tests {
    use super::*;

    fn get(palette: &Palette, name: &str) -> Rgb {
        palette.iter().find(|(n, _)| *n == name).unwrap().1
    }

    fn contrast(a: Rgb, b: Rgb) -> f64 {
        let light = |c: Rgb| {
            let part = |v: u8| {
                let v = f64::from(v) / 255.0;
                if v <= 0.04045 {
                    v / 12.92
                } else {
                    ((v + 0.055) / 1.055).powf(2.4)
                }
            };
            0.2126 * part(c.red) + 0.7152 * part(c.green) + 0.0722 * part(c.blue)
        };
        let (a, b) = (light(a), light(b));
        (a.max(b) + 0.05) / (a.min(b) + 0.05)
    }

    #[test]
    fn text_is_readable_in_every_colour() {
        for (color, name) in CHOICES {
            for (dark, black) in [(false, false), (true, false), (true, true)] {
                let settings = Settings {
                    black,
                    ..Settings::default()
                };
                let p = palette(&settings, color, dark);
                let is_black = black || color.is_always_black();
                assert_eq!(get(&p, "surface") == Rgb::new(0, 0, 0), is_black, "{name}");
                for (text, behind) in [
                    ("on-surface", "surface"),
                    ("on-surface", "surface-highest"),
                    ("on-surface-variant", "surface"),
                    ("on-surface-variant", "surface-high"),
                    ("on-primary", "primary"),
                    ("on-primary-container", "primary-container"),
                    ("on-secondary-container", "secondary-container"),
                    ("inverse-on-surface", "inverse-surface"),
                    ("primary", "surface"),
                ] {
                    let ratio = contrast(get(&p, text), get(&p, behind));
                    assert!(
                        ratio >= 4.5,
                        "{name}, dark {dark}: {text} on {behind} is {ratio:.2}"
                    );
                }
            }
        }
    }

    #[test]
    fn every_palette_has_the_same_names() {
        let names = |c| {
            palette(&Settings::default(), c, true)
                .into_iter()
                .map(|(n, _)| n)
                .collect::<Vec<_>>()
        };
        for (color, _) in CHOICES {
            assert_eq!(names(color), names(Color::Blue));
        }
    }

    #[test]
    fn black_and_white_has_no_colour_and_no_light_side() {
        let usual = palette(&Settings::default(), Color::Mono, true);
        for (name, c) in &usual {
            assert!(c.red == c.green && c.green == c.blue, "{name} is no grey");
        }
        assert_eq!(get(&usual, "primary"), Rgb::new(255, 255, 255));
        assert_eq!(get(&usual, "on-primary"), Rgb::new(0, 0, 0));
        for (dark, black) in [(false, false), (false, true), (true, true)] {
            let settings = Settings {
                black,
                ..Settings::default()
            };
            assert_eq!(palette(&settings, Color::Mono, dark), usual);
        }
    }

    #[test]
    fn the_apps_hear_which_choice_is_always_black() {
        let wish: Settings =
            serde_json::from_str(r##"{"color":"mono","custom":"#00897b","video":"#4285f4"}"##)
                .unwrap();
        let answer: serde_json::Value = serde_json::from_str(&theme(&wish)).unwrap();
        assert_eq!(answer["light"], answer["dark"]);
        assert_eq!(answer["dark"]["surface"], "#000000");
        let black: Vec<_> = answer["choices"]
            .as_array()
            .unwrap()
            .iter()
            .filter(|c| c["always_black"] == true)
            .map(|c| &c["id"])
            .collect();
        assert_eq!(black, ["mono"]);
    }

    #[test]
    fn a_red_picture_gives_a_red_seed() {
        let red: Vec<u8> = [200, 30, 30, 255].repeat(400);
        let [_, r, g, b] = seed_from_pixels(&red).to_be_bytes();
        assert!(r > 150 && g < 90 && b < 90, "{r} {g} {b}");
    }

    #[test]
    fn pictures_without_colour_still_give_one() {
        assert_eq!(seed_from_pixels(&[]), FALLBACK);
        assert_eq!(seed_from_pixels(&[0; 40]), FALLBACK);
        seed_from_pixels(&[128, 128, 128, 255].repeat(100));
    }
}
