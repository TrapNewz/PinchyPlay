//! Ambient mode: the light a video throws on the black page around it. A tiny picture of the
//! video goes in, and a soft one that fades into black comes out.

/// How large the picture of the video has to be. Its shape doesn't matter, it is stretched.
pub const WIDTH: usize = 32;
pub const HEIGHT: usize = 18;
/// How far the light reaches on each side, in the same small squares.
pub const REACH: usize = 16;
/// How large the light is. The video stands in its middle.
pub const WIDE: usize = WIDTH + 2 * REACH;
pub const HIGH: usize = HEIGHT + 2 * REACH;

/// How soft it is, so that nothing is left of it at its own edge.
const SOFT: f32 = 5.0;
/// Next to the video only half of what is around a square is video, so it needs more.
const MORE: f32 = 1.6;
/// Dark pictures would look grey otherwise.
const COLOURFUL: f32 = 1.3;
/// It never gets brighter than this, or nobody could read the words on it.
const BRIGHTEST: f32 = 0.055;

type Row = [[f32; 3]; WIDE];

/// RGBA pixels, row by row, in and out.
pub fn glow(video: &[u8]) -> Option<Vec<u8>> {
    if video.len() != WIDTH * HEIGHT * 4 {
        return None;
    }
    // The page is black, so there is nothing around the video.
    let mut light: Vec<Row> = vec![[[0.0; 3]; WIDE]; HIGH];
    for (at, pixel) in video.as_chunks::<4>().0.iter().enumerate() {
        let colour = [pixel[0], pixel[1], pixel[2]].map(|v| f32::from(v) / 255.0);
        let grey = colour.iter().sum::<f32>() / 3.0;
        light[REACH + at / WIDTH][REACH + at % WIDTH] =
            colour.map(|v| (grey + (v - grey) * COLOURFUL).max(0.0) * MORE);
    }
    // One way after the other is the same as both at once, and much quicker.
    let weights = weights();
    let mix = |weight: &dyn Fn(isize) -> Option<[f32; 3]>| {
        let mut sum = [0.0; 3];
        for (at, share) in weights.iter().enumerate() {
            if let Some(colour) = weight(at as isize - REACH as isize) {
                for (sum, v) in sum.iter_mut().zip(colour) {
                    *sum += v * share;
                }
            }
        }
        sum
    };
    let across: Vec<Row> = light
        .iter()
        .map(|row| std::array::from_fn(|x| mix(&|by| row.get(x.checked_add_signed(by)?).copied())))
        .collect();
    let mut out = Vec::with_capacity(WIDE * HIGH * 4);
    for y in 0..HIGH {
        for x in 0..WIDE {
            let colour = mix(&|by| Some(across.get(y.checked_add_signed(by)?)?[x]));
            out.extend(dimmed(colour).map(|v| (v * 255.0).round() as u8));
            out.push(255);
        }
    }
    Some(out)
}

fn weights() -> [f32; 2 * REACH + 1] {
    let bell: [f32; 2 * REACH + 1] = std::array::from_fn(|at| {
        let away = (at as f32 - REACH as f32) / SOFT;
        (-away * away / 2.0).exp()
    });
    let all: f32 = bell.iter().sum();
    bell.map(|v| v / all)
}

/// Bright colours lose the most and dark ones nearly nothing, so a dark film still glows and a
/// white page doesn't blind.
fn dimmed(colour: [f32; 3]) -> [f32; 3] {
    let real = colour.map(|v| {
        if v <= 0.04045 {
            v / 12.92
        } else {
            ((v + 0.055) / 1.055).powf(2.4)
        }
    });
    let less = 1.0 / (1.0 + (0.2126 * real[0] + 0.7152 * real[1] + 0.0722 * real[2]) / BRIGHTEST);
    real.map(|v| {
        let v = v * less;
        let v = if v <= 0.003_130_8 {
            v * 12.92
        } else {
            1.055 * v.powf(1.0 / 2.4) - 0.055
        };
        v.clamp(0.0, 1.0)
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::theme::{CHOICES, Settings, palette};

    fn video(colour: impl Fn(usize, usize) -> [u8; 3]) -> Vec<u8> {
        (0..WIDTH * HEIGHT)
            .flat_map(|at| {
                let [r, g, b] = colour(at % WIDTH, at / WIDTH);
                [r, g, b, 255]
            })
            .collect()
    }

    fn at(glow: &[u8], x: usize, y: usize) -> [u8; 3] {
        let start = (y * WIDE + x) * 4;
        [glow[start], glow[start + 1], glow[start + 2]]
    }

    fn light([r, g, b]: [u8; 3]) -> f64 {
        let part = |v: u8| {
            let v = f64::from(v) / 255.0;
            if v <= 0.04045 {
                v / 12.92
            } else {
                ((v + 0.055) / 1.055).powf(2.4)
            }
        };
        0.2126 * part(r) + 0.7152 * part(g) + 0.0722 * part(b)
    }

    #[test]
    fn a_black_picture_gives_no_light() {
        let glow = glow(&video(|_, _| [0; 3])).unwrap();
        assert_eq!(glow.len(), WIDE * HIGH * 4);
        assert!(glow.as_chunks::<4>().0.iter().all(|p| *p == [0, 0, 0, 255]));
    }

    #[test]
    fn it_fades_into_black_on_every_side() {
        let glow = glow(&video(|_, _| [255; 3])).unwrap();
        let below: Vec<u8> = (REACH + HEIGHT..HIGH)
            .map(|y| at(&glow, WIDE / 2, y)[0])
            .collect();
        assert!(below[0] > 50, "{below:?}");
        assert!(below.is_sorted_by(|a, b| a >= b), "{below:?}");
        for x in 0..WIDE {
            assert!(at(&glow, x, 0)[0] <= 6 && at(&glow, x, HIGH - 1)[0] <= 6);
        }
        for y in 0..HIGH {
            assert!(at(&glow, 0, y)[0] <= 6 && at(&glow, WIDE - 1, y)[0] <= 6);
        }
    }

    #[test]
    fn each_side_has_the_colour_of_the_video_there() {
        let glow = glow(&video(|x, _| {
            if x < WIDTH / 2 {
                [220, 30, 30]
            } else {
                [30, 30, 220]
            }
        }))
        .unwrap();
        let [r, _, b] = at(&glow, REACH + 4, REACH + HEIGHT + 1);
        assert!(r > 40 && r > b * 2, "{r} {b}");
        let [r, _, b] = at(&glow, WIDE - REACH - 4, REACH + HEIGHT + 1);
        assert!(b > 40 && b > r * 2, "{r} {b}");
    }

    #[test]
    fn words_on_it_can_be_read() {
        let settings = Settings {
            black: true,
            ..Settings::default()
        };
        for colour in [
            [255; 3],
            [255, 255, 0],
            [0, 255, 255],
            [0, 255, 0],
            [255, 0, 0],
        ] {
            let glow = glow(&video(|_, _| colour)).unwrap();
            // Only outside the video: nothing is written on it.
            let brightest = (0..WIDE * HIGH)
                .map(|n| (n % WIDE, n / WIDE))
                .filter(|(x, y)| {
                    !(REACH..REACH + WIDTH).contains(x) || !(REACH..REACH + HEIGHT).contains(y)
                })
                .map(|(x, y)| light(at(&glow, x, y)))
                .fold(0.0, f64::max);
            for (choice, name) in CHOICES {
                for (tone, words) in palette(&settings, choice, true) {
                    if ["on-surface", "on-surface-variant", "primary"].contains(&tone) {
                        let ratio = (light([words.red, words.green, words.blue]) + 0.05)
                            / (brightest + 0.05);
                        assert!(ratio >= 4.5, "{name}: {tone} on {colour:?} is {ratio:.2}");
                    }
                }
            }
        }
    }

    #[test]
    fn a_picture_of_another_size_is_refused() {
        assert_eq!(glow(&[]), None);
        assert_eq!(glow(&[0; 100]), None);
    }
}
