//! How sharp a video may be right now. The players only follow this as a limit while they
//! play, so nothing has to start anew. The app tells what it sees about once a second, and
//! hands back the [`Memory`] of the last answer.

use serde::{Deserialize, Serialize};

/// Little to load for the first picture, and still good to look at. For as long as nobody
/// knows how fast the internet is.
pub const START: u64 = 480;

/// So many seconds have to be there before anything gets sharper, or can be lost before
/// anything gets less sharp.
const CALM: f64 = 10.0;
/// With less than this it is about to stop.
const THIN: f64 = 4.0;
const LONG: f64 = 30.0;
/// Loaded ahead while something sharper is about to come. What is loaded already is not
/// loaded again, so more would only delay it.
const SHORT: f64 = 12.0;
/// The same as long as it isn't as sharp as it could be: enough for a tunnel, and the internet
/// can get better.
const MIDDLING: f64 = 40.0;

#[derive(Debug, Clone, Deserialize)]
pub struct Picture {
    /// The number in "1080p".
    pub size: u64,
    /// In a second, in bits, with the sound.
    pub bitrate: u64,
}

#[derive(Debug, Clone, Default, Deserialize)]
#[serde(default)]
pub struct Now {
    pub pictures: Vec<Picture>,
    /// More than this is of no use, or not wanted. 0 for no limit.
    pub most: u64,
    /// Chosen by hand for this video, 0 for automatic.
    pub chosen: u64,
    /// Loaded and not played yet, and what is left of the video. 0 left if nobody knows.
    pub buffered: f64,
    pub left: f64,
    /// Seconds of video in a second.
    pub rate: f64,
    /// How long ago the last question was, and how often the video stopped since then.
    pub passed: f64,
    pub stalls: u64,
    /// Bits in a second as the player measured them, and at the start what they were the last
    /// time. 0 if nobody knows.
    pub speed: f64,
    /// How far to load ahead when all is well. 0 leaves it to the player.
    pub ahead: f64,
    /// The player goes up and down by itself below the limit, like Apple's. Then [`help`] is
    /// enough. What it loads now and what is on the screen, 0 if nobody knows.
    pub climbs: bool,
    pub loads: u64,
    pub shown: u64,
    /// Nothing may be loaded twice.
    pub saves: bool,
    pub memory: Option<Memory>,
}

#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Memory {
    pub size: u64,
    pub speed: f64,
    pub buffered: f64,
    /// Seconds since the last change, and how many it takes until it may get sharper.
    pub since: f64,
    pub patience: f64,
    /// Something was measured in this video already.
    pub measured: bool,
    /// The limit is only down for a moment, see [`help`].
    pub nudges: bool,
    /// The limit is down for a while, because the video stopped.
    pub is_low: bool,
}

#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct Answer {
    /// The largest [`Picture::size`] to load.
    pub size: u64,
    pub ahead: f64,
    pub memory: Memory,
}

/// Someone went to a part that isn't loaded: less is there all at once than can have been
/// played since the last question. That says nothing about the internet.
fn has_jumped(now: &Now, memory: &Memory) -> bool {
    memory.buffered - now.buffered > now.passed.max(0.0) * now.rate.max(1.0) + 1.0
}

/// Nothing if the video has no pictures.
pub fn decide(now: &Now) -> Option<Answer> {
    let mut all: Vec<&Picture> = now.pictures.iter().collect();
    all.sort_by_key(|p| p.size);
    let smallest = all.first()?.size;
    let below = |size: u64| all.iter().rev().find(|p| p.size <= size).map(|p| p.size);
    // Better a picture that is too large than none.
    let most = match now.most {
        0 => u64::MAX,
        most => below(most).unwrap_or(smallest),
    };
    let need = |p: &Picture| p.bitrate as f64 * now.rate.max(1.0);
    // The sharpest that still leaves `room` times its own speed.
    let fits = |speed: f64, room: f64| {
        let fits = all
            .iter()
            .rev()
            .find(|p| p.size <= most && need(p) * room <= speed);
        fits.map_or(smallest, |p| p.size)
    };

    let mut memory = now.memory.clone().unwrap_or_default();
    memory.since += now.passed.max(0.0);
    if has_jumped(now, &memory) {
        // It starts with little again, like a new video, and needs the same time.
        (memory.buffered, memory.since) = (now.buffered, 0.0);
    }
    if now.speed > 0.0 {
        memory.speed = now.speed;
        memory.measured = memory.size > 0;
    }
    let speed = memory.speed;
    // With much of it loaded it may even need a little more than comes in: it takes minutes
    // until that is used up.
    let better = fits(
        speed,
        match now.buffered {
            b if b < 2.0 * CALM => 1.3,
            b if b < LONG => 1.1,
            _ => 0.75,
        },
    );
    let isnt_known = speed <= 0.0;
    let old = memory.size;
    let mut ahead = now.ahead;

    if now.climbs && now.chosen == 0 {
        let top = below(most).unwrap_or(smallest);
        let safe = below(now.loads.saturating_sub(1)).unwrap_or(smallest);
        let safe = safe.min(fits(speed, 1.2));
        let enough = all
            .iter()
            .any(|p| p.size == now.loads && need(p) * 1.5 <= speed);
        help(now, &mut memory, top, safe, enough);
        return Some(Answer {
            size: memory.size,
            ahead,
            memory,
        });
    }

    memory.size = if now.chosen > 0 {
        below(now.chosen).unwrap_or(smallest)
    } else if old == 0 {
        // Half of what it was the last time: every start counts more than the first seconds.
        if isnt_known {
            below(START.min(most)).unwrap_or(smallest)
        } else {
            fits(speed, 2.5)
        }
    } else {
        let current = all
            .iter()
            .find(|p| p.size >= old.min(most))
            .copied()
            .or(all.last().copied())?;
        let less = below(current.size.saturating_sub(1)).unwrap_or(smallest);
        // The end of a video is loaded and only gets shorter.
        let is_whole = now.left > 0.0 && now.buffered > now.left - 1.0;
        let falls = now.buffered < memory.buffered && !is_whole;
        if now.stalls > 0 {
            // On a fast connection that is soon over, and then it may be sharp again.
            let calm = if need(current) * 3.0 <= speed {
                THIN
            } else {
                CALM
            };
            memory.patience = (memory.patience * 2.0).clamp(calm, 60.0);
            if is_whole {
                current.size
            } else {
                fits(speed, 1.5).min(less)
            }
        } else if falls && now.buffered < CALM && need(current) * 1.05 > speed && !isnt_known {
            memory.patience = memory.patience.max(CALM);
            fits(speed, 1.2).min(less)
        } else if falls && now.buffered < THIN && memory.since > THIN {
            // Nothing comes anymore, and so nothing was measured either.
            memory.patience = memory.patience.max(CALM);
            less
        } else if better > current.size && !isnt_known {
            let has_plenty = all
                .iter()
                .any(|p| p.size == better && need(p) * 3.0 <= speed);
            if memory.since >= memory.patience && (has_plenty || now.buffered >= THIN) {
                better
            } else {
                current.size
            }
        } else {
            current.size
        }
    };
    if memory.size != old {
        if old > 0 && memory.size > old {
            memory.patience = memory.patience.max(THIN);
        }
        memory.since = 0.0;
    }
    memory.buffered = now.buffered;
    let is_soon_sharper = now.chosen == 0 && (!memory.measured || better > memory.size);
    let enough = if is_soon_sharper {
        SHORT
    } else if now.chosen == 0 && memory.size < below(most).unwrap_or(smallest) {
        MIDDLING
    } else {
        f64::MAX
    };
    if ahead == 0.0 || ahead > enough {
        ahead = if enough == f64::MAX {
            now.ahead
        } else {
            enough
        };
    }
    Some(Answer {
        size: memory.size,
        ahead,
        memory,
    })
}

/// Measured on five connections, Apple's player finds the right quality at least as well as
/// [`decide`] does. Two things it doesn't do:
///
/// - When the internet gets faster, it plays everything that is loaded already first, and that
///   can be a minute. When its limit goes up, it loads the next seconds again at once. So a
///   limit that goes down for a moment brings the sharper picture now.
/// - When a video stops, it soon tries the same quality again.
fn help(now: &Now, memory: &mut Memory, top: u64, safe: u64, enough: bool) {
    let old = memory.size;
    let is_whole = now.left > 0.0 && now.buffered > now.left - 1.0;
    let falls = now.buffered < memory.buffered && !is_whole;
    let nudges = std::mem::take(&mut memory.nudges);
    if old == 0 || nudges {
        memory.size = top;
    } else if now.loads > 0
        && !is_whole
        && (now.stalls > 0 || falls && now.buffered < THIN && memory.since > CALM)
    {
        memory.patience = (memory.patience * 2.0).clamp(CALM, 60.0);
        (memory.size, memory.is_low) = (safe, true);
    } else if memory.is_low && (memory.since < memory.patience || now.buffered < CALM) {
        memory.size = old.min(top);
    } else if enough
        && !now.saves
        && now.shown > 0
        && now.loads > now.shown
        && now.buffered > CALM
        && memory.since > memory.patience.max(CALM)
    {
        (memory.nudges, memory.patience) = (true, LONG);
        memory.size = now.shown.min(top);
    } else {
        (memory.size, memory.is_low) = (top, false);
    }
    if memory.size != old {
        memory.since = 0.0;
    }
    memory.buffered = now.buffered;
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 144p to 2160p as YouTube sends them, with the sound.
    fn pictures() -> Vec<Picture> {
        [
            (144, 240),
            (240, 380),
            (360, 730),
            (480, 1_290),
            (720, 2_500),
            (1080, 4_600),
            (1440, 9_100),
            (2160, 18_300),
        ]
        .map(|(size, kilo)| Picture {
            size,
            bitrate: kilo * 1000,
        })
        .to_vec()
    }

    fn now() -> Now {
        Now {
            pictures: pictures(),
            most: 1080,
            buffered: 20.0,
            left: 600.0,
            rate: 1.0,
            passed: 1.0,
            ahead: 60.0,
            ..Now::default()
        }
    }

    fn known(size: u64, speed: f64) -> Option<Memory> {
        Some(Memory {
            size,
            speed,
            buffered: 20.0,
            since: 30.0,
            patience: 0.0,
            measured: true,
            nudges: false,
            is_low: false,
        })
    }

    #[test]
    fn a_video_starts_with_what_the_last_one_could_load() {
        let start = |speed: f64| decide(&Now { speed, ..now() }).unwrap().size;
        assert_eq!(start(0.0), START);
        assert_eq!(start(100e6), 1080);
        assert_eq!(start(7e6), 720);
        assert_eq!(start(0.7e6), 144);
    }

    #[test]
    fn a_height_chosen_by_hand_is_always_loaded() {
        let chosen = |chosen: u64| {
            let slow = Now {
                chosen,
                memory: known(480, 0.5e6),
                buffered: 1.0,
                stalls: 1,
                ..now()
            };
            decide(&slow).unwrap().size
        };
        assert_eq!(chosen(2160), 2160);
        // The next smaller one, if the video doesn't have it, or the smallest.
        assert_eq!(chosen(1000), 720);
        assert_eq!(chosen(100), 144);
    }

    #[test]
    fn it_never_goes_over_the_limit() {
        for most in [480, 500, 720, 100] {
            let answer = decide(&Now {
                most,
                memory: known(1080, 100e6),
                ..now()
            })
            .unwrap();
            assert!(answer.size <= most.max(144), "{most}: {}", answer.size);
        }
    }

    #[test]
    fn a_video_without_pictures_has_no_answer() {
        assert_eq!(decide(&Now::default()), None);
    }

    #[test]
    fn a_short_buffer_makes_it_less_sharp_and_a_long_one_does_not() {
        let at = |buffered: f64| {
            let mut memory = known(1080, 3e6);
            memory.as_mut().unwrap().buffered = buffered + 1.0;
            decide(&Now {
                buffered,
                memory,
                ..now()
            })
            .unwrap()
            .size
        };
        assert_eq!(at(19.0), 1080);
        assert!(at(8.0) < 1080);
    }

    /// A jump leaves nothing loaded. On a fast connection it has to stay as sharp as it was.
    #[test]
    fn jumps_do_not_make_it_less_sharp() {
        for climbs in [false, true] {
            let mut memory = known(1080, 100e6);
            for second in 0..300_u32 {
                // One each 20 seconds, the first pieces come a second later.
                let buffered = match second % 20 {
                    0 => 0.0,
                    1 => 3.5,
                    2 => 2.5,
                    since => f64::from(since) * 4.0,
                };
                let answer = decide(&Now {
                    buffered,
                    speed: 100e6,
                    climbs,
                    loads: 1080,
                    shown: 1080,
                    memory,
                    ..now()
                })
                .unwrap();
                assert_eq!(answer.size, 1080, "{climbs} at {second}");
                memory = Some(answer.memory);
            }
        }
    }

    #[test]
    fn the_end_of_a_video_is_no_reason_to_change() {
        let end = Now {
            buffered: 2.0,
            left: 2.0,
            memory: known(1080, 3e6),
            ..now()
        };
        assert_eq!(decide(&end).unwrap().size, 1080);
    }

    #[test]
    fn it_loads_only_little_ahead_until_it_is_sharp() {
        let answer = decide(&Now {
            memory: known(480, 0.0),
            ..now()
        })
        .unwrap();
        assert_eq!(answer.ahead, MIDDLING, "measured, and nothing better fits");
        let first = decide(&now()).unwrap();
        assert_eq!((first.size, first.ahead), (480, 12.0));
        // Without "Save internet" the player decides how far, but only then.
        let own = Now {
            ahead: 0.0,
            memory: known(1080, 100e6),
            ..now()
        };
        assert_eq!(decide(&own).unwrap().ahead, 0.0);
    }

    #[test]
    fn after_a_stop_it_waits_longer_on_a_slow_connection() {
        let patience = |speed: f64| {
            let stop = Now {
                stalls: 1,
                buffered: 0.0,
                memory: known(1080, speed),
                ..now()
            };
            let answer = decide(&stop).unwrap();
            assert_eq!(answer.size, 720);
            answer.memory.patience
        };
        assert!(patience(100e6) < patience(5e6));
    }

    /// Apple's player loads `loads` and shows `shown`.
    fn climbing(loads: u64, shown: u64, speed: f64) -> Now {
        Now {
            climbs: true,
            loads,
            shown,
            speed,
            memory: known(1080, speed),
            ..now()
        }
    }

    #[test]
    fn a_player_that_climbs_itself_is_only_kept_below_the_limit() {
        let start = decide(&Now {
            climbs: true,
            speed: 1e6,
            ..now()
        })
        .unwrap();
        assert_eq!(start.size, 1080);
        let runs = decide(&climbing(480, 480, 1e6)).unwrap();
        assert_eq!((runs.size, runs.ahead), (1080, 60.0));
        // Another screen counts at once, in both directions.
        let small = decide(&Now {
            most: 480,
            ..climbing(1080, 1080, 50e6)
        })
        .unwrap();
        assert_eq!(small.size, 480);
        let large = decide(&Now {
            most: 1440,
            ..climbing(1080, 1080, 50e6)
        })
        .unwrap();
        assert_eq!(large.size, 1440);
    }

    #[test]
    fn a_sharper_picture_does_not_wait_for_what_is_loaded() {
        let first = decide(&climbing(1080, 480, 50e6)).unwrap();
        assert_eq!(first.size, 480);
        let next = decide(&Now {
            memory: Some(first.memory),
            ..climbing(1080, 480, 50e6)
        })
        .unwrap();
        assert_eq!(next.size, 1080);
        // Once has to do for a while.
        let again = decide(&Now {
            memory: Some(next.memory.clone()),
            ..climbing(1080, 480, 50e6)
        })
        .unwrap();
        assert_eq!(again.size, 1080);
        // A larger screen doesn't have to wait.
        let memory = Some(next.memory);
        let larger = Now {
            most: 1440,
            memory,
            ..climbing(1080, 480, 50e6)
        };
        assert_eq!(decide(&larger).unwrap().size, 1440);
        // Not on a slow connection, not on mobile data, and not when it is about to come anyway.
        assert_eq!(decide(&climbing(1080, 480, 6e6)).unwrap().size, 1080);
        let saves = Now {
            saves: true,
            ..climbing(1080, 480, 50e6)
        };
        assert_eq!(decide(&saves).unwrap().size, 1080);
        let soon = Now {
            buffered: 8.0,
            ..climbing(1080, 480, 50e6)
        };
        assert_eq!(decide(&soon).unwrap().size, 1080);
    }

    #[test]
    fn after_a_stop_a_climbing_player_stays_low_for_a_while() {
        let stop = Now {
            stalls: 1,
            buffered: 0.0,
            ..climbing(720, 720, 1.5e6)
        };
        let low = decide(&stop).unwrap();
        assert_eq!(low.size, 360);
        let later = |since: f64, buffered: f64| {
            let memory = Some(Memory {
                since,
                buffered,
                ..low.memory.clone()
            });
            decide(&Now {
                memory,
                buffered,
                ..climbing(360, 360, 1.5e6)
            })
            .unwrap()
            .size
        };
        assert_eq!(later(5.0, 20.0), 360);
        assert_eq!(later(30.0, 5.0), 360);
        assert_eq!(later(30.0, 20.0), 1080);
    }

    // A whole video on an invented connection, once with this and once the way Android's
    // player does it. Apple doesn't say how its player works, so that one can't be in here.

    #[derive(Debug, Default)]
    struct Report {
        /// The mean size, every second the same.
        size: f64,
        stopped: f64,
        changes: u32,
        /// When 1080p was on the screen for the first time.
        sharp: Option<f64>,
    }

    enum Rule {
        Ours { last: f64 },
        Androids,
    }

    const PIECE: f64 = 5.0;
    const STEP: f64 = 0.1;

    fn watch(rule: &Rule, speed: impl Fn(f64) -> f64) -> Report {
        let all = pictures();
        let bits = |size: u64| all.iter().find(|p| p.size == size).unwrap().bitrate as f64;
        let mut report = Report::default();
        let (mut buffer, mut loaded): (Vec<u64>, f64) = (Vec::new(), 0.0);
        let (mut played, mut plays, mut shown) = (0.0, false, 0);
        let mut memory = None;
        let (mut size, mut ahead) = (480, 12.0);
        if let Rule::Ours { last } = rule {
            let answer = decide(&Now {
                speed: *last,
                buffered: 0.0,
                ..now()
            })
            .unwrap();
            (size, ahead, memory) = (answer.size, answer.ahead, Some(answer.memory));
        }
        let mut piece: Option<(u64, f64, f64)> = None;
        let mut stalls = 0;
        let mut estimate = 0.0;
        for step in 0..3000 {
            let at = f64::from(step) * STEP;
            let buffered = loaded - played;
            if step % 10 == 0
                && let Rule::Ours { .. } = rule
            {
                let answer = decide(&Now {
                    buffered,
                    speed: estimate,
                    stalls,
                    memory: memory.take(),
                    ..now()
                })
                .unwrap();
                (size, ahead, memory) = (answer.size, answer.ahead, Some(answer.memory));
                stalls = 0;
            }
            if piece.is_none() && buffered < ahead {
                if let Rule::Androids = rule {
                    // `AdaptiveTrackSelection` with the numbers it comes with.
                    ahead = 50.0;
                    let ideal = all
                        .iter()
                        .rev()
                        .find(|p| p.size <= 1080 && p.bitrate as f64 <= estimate * 0.7);
                    let ideal = if estimate == 0.0 {
                        480
                    } else {
                        ideal.map_or(144, |p| p.size)
                    };
                    let waits = ideal > size && buffered < 10.0 || ideal < size && buffered >= 25.0;
                    size = if waits { size } else { ideal };
                }
                piece = Some((size, bits(size) * PIECE, 0.0));
            }
            if let Some((size, left, time)) = &mut piece {
                *left -= speed(at) * STEP;
                *time += STEP;
                if *left <= 0.0 {
                    let new = bits(*size) * PIECE / *time;
                    estimate = if estimate == 0.0 {
                        new
                    } else {
                        estimate * 0.6 + new * 0.4
                    };
                    buffer.push(*size);
                    loaded += PIECE;
                    piece = None;
                }
            }
            if plays && buffered <= 0.0 {
                plays = false;
                stalls += 1;
            } else if !plays && buffered >= 2.5 {
                plays = true;
            }
            if plays {
                played += STEP;
                let next = buffer[((played / PIECE) as usize).min(buffer.len() - 1)];
                if next != shown {
                    report.changes += u32::from(shown > 0);
                    shown = next;
                }
                if shown >= 1080 && report.sharp.is_none() {
                    report.sharp = Some(at);
                }
            } else {
                report.stopped += STEP;
            }
            report.size += if plays { shown as f64 } else { 0.0 } / 3000.0;
        }
        report
    }

    /// Falls and rises, the same every time.
    fn shaky(at: f64) -> f64 {
        [6e6, 1.5e6, 9e6, 3e6, 0.8e6, 12e6, 2e6][(at / 7.0) as usize % 7]
    }

    #[test]
    fn against_the_rule_of_androids_player() {
        type Way = (&'static str, fn(f64) -> f64, f64);
        let ways: [Way; 7] = [
            ("fast", |_| 100e6, 90e6),
            ("fast, first video", |_| 100e6, 0.0),
            ("middling", |_| 5e6, 5e6),
            ("slow", |_| 1e6, 1e6),
            ("falls", |t| if t < 60.0 { 20e6 } else { 1.2e6 }, 20e6),
            ("rises", |t| if t < 60.0 { 1.2e6 } else { 20e6 }, 1.2e6),
            ("shaky", shaky, 4e6),
        ];
        for (name, speed, last) in ways {
            let (ours, theirs) = (
                watch(&Rule::Ours { last }, speed),
                watch(&Rule::Androids, speed),
            );
            println!("{name}\n  ours   {ours:?}\n  theirs {theirs:?}");
            assert!(ours.stopped <= theirs.stopped + 0.5, "{name} stops longer");
            assert!(ours.changes <= 12, "{name} jumps back and forth");
        }
    }
}
