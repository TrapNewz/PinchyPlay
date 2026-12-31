//! PinchyPlay's core. It decides what to ask YouTube, reads the replies, builds
//! the playlists for Apple's player and works out the colours. It never touches
//! the network or the disk itself, so all of it can be tested anywhere.
//!
//! Swift calls the functions at the end of this file. Each takes bytes and
//! gives bytes back, as JSON unless it says otherwise. Nothing at all means it
//! did not work out.

pub mod account;
pub mod comments;
pub mod feed;
pub mod fresh;
pub mod glow;
pub mod hls;
pub mod json;
pub mod newest;
pub mod pictures;
pub mod plan;
pub mod player;
pub mod quality;
pub mod report;
pub mod request;
pub mod saves;
pub mod standing;
pub mod theme;
pub mod votes;
pub mod watch;
pub mod words;

use serde::{Deserialize, Serialize, de::DeserializeOwned};
use std::panic::{UnwindSafe, catch_unwind};

/// Bytes that belong to Rust. Give them back with [`rt_free`].
#[repr(C)]
pub struct Bytes {
    pub data: *mut u8,
    pub len: usize,
}

impl Bytes {
    const NONE: Self = Self {
        data: std::ptr::null_mut(),
        len: 0,
    };

    fn new(bytes: Vec<u8>) -> Self {
        if bytes.is_empty() {
            return Self::NONE;
        }
        let bytes = Box::leak(bytes.into_boxed_slice());
        Self {
            data: bytes.as_mut_ptr(),
            len: bytes.len(),
        }
    }
}

/// # Safety
/// `bytes` must come from this library and must not be used again.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rt_free(bytes: Bytes) {
    if !bytes.data.is_null() {
        let whole = std::ptr::slice_from_raw_parts_mut(bytes.data, bytes.len);
        // SAFETY: `Bytes::new` made it from a box of exactly this length.
        drop(unsafe { Box::from_raw(whole) });
    }
}

/// Runs `work` on what Swift sent. A mistake in here must not end the app.
///
/// # Safety
/// `data` must be readable for `len` bytes, or `len` must be 0.
unsafe fn answer(
    data: *const u8,
    len: usize,
    work: impl FnOnce(&[u8]) -> Option<Vec<u8>> + UnwindSafe,
) -> Bytes {
    let input = if data.is_null() || len == 0 {
        &[]
    } else {
        // SAFETY: promised by the caller.
        unsafe { std::slice::from_raw_parts(data, len) }
    };
    catch_unwind(|| work(input))
        .ok()
        .flatten()
        .map_or(Bytes::NONE, Bytes::new)
}

fn from<T: DeserializeOwned>(input: &[u8]) -> Option<T> {
    serde_json::from_slice(input).ok()
}

fn to(value: &impl Serialize) -> Option<Vec<u8>> {
    serde_json::to_vec(value).ok()
}

/// Two inputs in one: a line of JSON, then raw bytes.
fn two<T: DeserializeOwned>(input: &[u8]) -> Option<(T, &[u8])> {
    let end = input.iter().position(|b| *b == b'\n')?;
    Some((from(&input[..end])?, &input[end + 1..]))
}

macro_rules! functions {
    ($($(#[$about:meta])* $name:ident($input:ident) $work:block)*) => {$(
        $(#[$about])*
        ///
        /// # Safety
        /// `data` must be readable for `len` bytes.
        #[unsafe(no_mangle)]
        pub unsafe extern "C" fn $name(data: *const u8, len: usize) -> Bytes {
            // SAFETY: promised by the caller.
            unsafe { answer(data, len, |$input| $work) }
        }
    )*};
}

functions! {
    /// [`request::Ask`] together with [`request::Place`] and, if there is an
    /// account, its `"key"` in. [`request::Request`] out.
    rt_request(input) {
        #[derive(Deserialize)]
        struct Question {
            #[serde(flatten)]
            ask: request::Ask,
            place: request::Place,
            key: Option<String>,
        }
        let question: Question = from(input)?;
        to(&request::request(&question.ask, &question.place, question.key.as_deref())?)
    }

    /// A reply with a list in it in, [`feed::Feed`] out.
    rt_feed(input) { to(&feed::feed(&json::read(input)?)) }

    /// The same for the pages of an account, as one list for a phone.
    rt_mine(input) { to(&feed::flat(feed::feed(&json::read(input)?))) }

    /// `{"held":[…]}`, a line break and a part of the subscriptions in, [`newest::Newest`]
    /// out: the same as [`rt_mine`], with the newest videos first.
    rt_newest(input) {
        #[derive(Deserialize)]
        struct Before {
            #[serde(default)]
            held: Vec<feed::Item>,
        }
        let (before, reply): (Before, _) = two(input)?;
        to(&newest::newest(before.held, feed::feed(&json::read(reply)?)))
    }

    /// The reply to [`request::Ask::Shorts`] in, [`feed::Feed`] out.
    rt_shorts(input) { to(&feed::sequence(&json::read(input)?)) }

    /// YouTube's page for televisions in, the address of its script out, as text.
    rt_script(input) {
        account::script_address(&String::from_utf8_lossy(input)).map(String::into_bytes)
    }

    /// That script in, [`account::App`] out.
    rt_app(input) { to(&account::app(&String::from_utf8_lossy(input))?) }

    /// The reply to [`request::Ask::Code`] in, [`account::Code`] out.
    rt_code(input) { to(&account::code(&json::read(input)?)?) }

    /// The reply to [`request::Ask::Key`] or `Refresh` in, [`account::Key`] out.
    rt_key(input) { to(&account::key(&json::read(input)?)) }

    /// The front page in, the number of the current player out, as text.
    rt_stamp(input) {
        account::stamp(&String::from_utf8_lossy(input)).map(|n| n.to_string().into_bytes())
    }

    /// The reply to [`request::Ask::History`] in, [`account::History`] out.
    rt_history(input) { to(&account::history(&json::read(input)?)?) }

    /// What [`request::report`] needs in, the address to call out, as text.
    rt_report(input) {
        #[derive(Deserialize)]
        struct Report { address: String, play: String, from: f64, seconds: f64, started: bool }
        let r: Report = from(input)?;
        request::report(&r.address, &r.play, r.from, r.seconds, r.started).map(String::into_bytes)
    }

    /// The reply of Return YouTube Dislike in, [`votes::Votes`] out.
    rt_votes(input) { to(&votes::votes(&json::read(input)?)?) }

    /// Captions in YouTube's `json3` form in, a list of [`words::Line`] out.
    rt_captions(input) { to(&words::captions(&json::read(input)?)) }

    /// A list of [`words::Line`] in, a list of [`words::Pause`] out.
    rt_pauses(input) { to(&words::pauses(&from::<Vec<words::Line>>(input)?)) }

    /// [`plan::Wish`] in, the ids of the videos that fit out.
    rt_plan(input) { to(&plan::plan(&from(input)?)) }

    /// A video's or channel's page asked for with the account in,
    /// [`standing::Standing`] out.
    rt_standing(input) { to(&standing::standing(input)?) }

    /// The reply to [`request::Ask::WatchMore`] with a token for comments in,
    /// [`comments::Comments`] out.
    rt_comments(input) { to(&comments::comments(input)?) }

    /// The reply to [`request::Ask::Comment`] in, `true` out if YouTube took it.
    rt_written(input) { to(&comments::was_written(input)) }

    /// The reply to [`request::Ask::Saves`] in, a list of [`saves::Save`] out.
    rt_saves(input) { to(&saves::saves(&json::read(input)?)) }

    /// The reply to [`request::Ask::Save`] in, `true` out if YouTube took it.
    rt_saved(input) { to(&saves::was_saved(input)) }

    /// The reply about a video's page in, [`watch::Watch`] out.
    rt_watch(input) { to(&watch::watch(&json::read(input)?)) }

    /// `{"av1":true}`, a line break and the reply about the streams in,
    /// [`player::Player`] out.
    rt_player(input) {
        #[derive(Deserialize)]
        struct Phone { av1: bool, voice: Option<String> }
        let (phone, reply) = two::<Phone>(input)?;
        to(&player::player(&json::read(reply)?, phone.av1, phone.voice.as_deref()))
    }

    /// The same as for [`rt_player`], together with [`hls::Wish`], in.
    /// The first playlist for Apple's player out, as text.
    rt_master(input) {
        #[derive(Deserialize)]
        struct Phone { av1: bool, voice: Option<String>, #[serde(flatten)] wish: hls::Wish }
        let (phone, reply) = two::<Phone>(input)?;
        let player = player::player(&json::read(reply)?, phone.av1, phone.voice.as_deref());
        hls::master(&player, &phone.wish).map(String::into_bytes)
    }

    /// [`quality::Now`] in, [`quality::Answer`] out.
    rt_quality(input) { to(&quality::decide(&from(input)?)?) }

    /// `{"av1":true,"itag":137,"reply":1234}`, a line break, the reply (that many
    /// bytes) and the stream's table of contents in. Its playlist out, as text.
    rt_pieces(input) {
        #[derive(Deserialize)]
        struct Which { av1: bool, itag: u64, reply: usize, voice: Option<String> }
        let (which, rest) = two::<Which>(input)?;
        let (reply, index) = rest.split_at_checked(which.reply)?;
        let player = player::player(&json::read(reply)?, which.av1, which.voice.as_deref());
        let stream = player.video.iter().chain(&player.audio).find(|s| s.itag == which.itag)?;
        hls::pieces(stream, index).map(String::into_bytes)
    }

    /// Several replies in, one after the other, each with its length in front
    /// (four bytes, largest first). The very first is a list of videos to leave
    /// out. One [`feed::Feed`] out.
    rt_mix(input) {
        let mut parts = Vec::new();
        let mut rest = input;
        while let Some((len, later)) = rest.split_first_chunk::<4>() {
            let (part, later) = later.split_at_checked(u32::from_be_bytes(*len) as usize)?;
            parts.push(part);
            rest = later;
        }
        let (watched, replies) = parts.split_first()?;
        let watched: Vec<String> = from(watched)?;
        let feeds: Vec<_> = replies
            .iter()
            .filter_map(|r| Some(watch::watch(&json::read(r)?).next))
            .collect();
        to(&feed::mix(&feeds, &watched))
    }

    /// [`pictures::Wish`] in, the addresses to try one after the other out.
    rt_pictures(input) { to(&pictures::addresses(from(input)?)) }

    /// The reply to [`request::Ask::Logo`] in, the address of the picture out, as text.
    rt_logo(input) { feed::logo(json::read(input)?.find("thumbnails")?.list()).map(String::into_bytes) }

    /// [`fresh::Watched`] in, the videos [`rt_mix`] should start from out.
    rt_starts(input) { to(&fresh::starts(from(input)?)) }

    /// [`fresh::Shown`] in, [`fresh::Fresh`] out.
    rt_fresh(input) { to(&fresh::fresh(from(input)?)) }

    /// The reply of the search box in, a list of suggestions out.
    rt_suggestions(input) { to(&request::suggestions(input)) }

    /// Any reply in, the visitor code out, as text.
    rt_visitor(input) { request::visitor(input).map(String::into_bytes) }

    /// [`theme::Settings`] in, all colours out.
    rt_theme(input) { Some(theme::theme(&from(input).unwrap_or_default()).into_bytes()) }

    /// RGBA pixels in, the colour that suits the picture best out, as `#rrggbb`.
    rt_seed(input) { Some(format!("#{:06x}", theme::seed_from_pixels(input)).into_bytes()) }

    /// [`report::Report`] in, [`report::Page`] out.
    rt_issue(input) { to(&report::page(&from(input)?)) }

    /// A tiny picture of a video as RGBA pixels in, the light around it out, see [`glow::glow`].
    rt_glow(input) { glow::glow(input) }
}
