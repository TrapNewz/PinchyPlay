//! Apple's player only takes playlists, YouTube hands out plain files with a
//! table of contents inside. These two functions turn one into the other. The
//! phone then loads the pieces straight from YouTube's servers, and changes
//! quality by itself when the connection does.
//!
//! The way to do this was learned from Opaline by verback2308 (GPL-3.0).

use crate::player::{Player, Stream};
use crate::quality::START;
use serde::Deserialize;
use std::fmt::Write;

/// Addresses that start with this are answered inside the app.
pub const SCHEME: &str = "rusttube";

/// What the list of qualities should look like. All sizes are [`Stream::size`].
#[derive(Debug, Default, Deserialize)]
#[serde(default)]
pub struct Wish {
    /// The player starts with this one or the next smaller.
    pub first: Option<u64>,
    /// Nothing but this one or the next smaller.
    pub only: Option<u64>,
    /// The app decides alone, see [`crate::quality`]. The list then says that every quality
    /// needs hardly any internet, so that the player always takes the best one it may.
    pub led: bool,
}

/// The list of qualities. It has all of them, so that another one never needs a new start.
pub fn master(player: &Player, wish: &Wish) -> Option<String> {
    let sound = player.audio.as_ref()?;
    let mut videos: Vec<&Stream> = player.video.iter().collect();
    if let Some(only) = wish.only {
        let best = videos.iter().find(|s| s.size() <= only).or(videos.last())?;
        videos = vec![*best];
    }
    // The player starts with the first one, and gets sharper by itself. The app loads
    // the index of the same one early, see `first` in YouTube.swift.
    // Without one that small it is the smallest there is.
    let first = wish.first.unwrap_or(START);
    let first = videos.iter().position(|s| s.size() <= first);
    if let Some(first) = first.or(videos.len().checked_sub(1)) {
        let stream = videos.remove(first);
        videos.insert(0, stream);
    }
    let mut list = format!(
        "#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-INDEPENDENT-SEGMENTS\n\
         #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"sound\",NAME=\"Sound\",DEFAULT=YES,AUTOSELECT=YES,URI=\"{SCHEME}://stream/{}.m3u8\"\n",
        sound.itag
    );
    for video in &videos {
        let place = player.video.iter().rev().position(|s| s.itag == video.itag);
        let bitrate = if wish.led {
            64_000 + 1_000 * place.unwrap_or(0) as u64
        } else {
            video.bitrate + sound.bitrate
        };
        let _ = write!(
            list,
            "#EXT-X-STREAM-INF:BANDWIDTH={},CODECS=\"{},{}\",RESOLUTION={}x{},FRAME-RATE={},AUDIO=\"sound\"\n{SCHEME}://stream/{}.m3u8\n",
            bitrate, video.codecs, sound.codecs, video.width, video.height, video.fps, video.itag
        );
    }
    (!videos.is_empty()).then_some(list)
}

struct Piece {
    size: u64,
    seconds: f64,
}

/// The pieces of one stream. `index` holds the bytes of [`Stream::index`].
pub fn pieces(stream: &Stream, index: &[u8]) -> Option<String> {
    let (skip, pieces) = contents(index)?;
    let longest = pieces.iter().map(|p| p.seconds).fold(0.0, f64::max);
    let mut list = format!(
        "#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-TARGETDURATION:{}\n#EXT-X-PLAYLIST-TYPE:VOD\n\
         #EXT-X-MAP:URI=\"{}\",BYTERANGE=\"{}@{}\"\n",
        longest.ceil().max(1.0),
        stream.url,
        stream.init.1 - stream.init.0 + 1,
        stream.init.0
    );
    let mut at = stream.index.1 + 1 + skip;
    for piece in pieces {
        if stream.size > 0 && at + piece.size > stream.size {
            return None;
        }
        let _ = write!(
            list,
            "#EXTINF:{:.6},\n#EXT-X-BYTERANGE:{}@{at}\n{}\n",
            piece.seconds, piece.size, stream.url
        );
        at += piece.size;
    }
    list.push_str("#EXT-X-ENDLIST\n");
    Some(list)
}

/// Reads the `sidx` box: how far behind it the first piece starts, and the size
/// and length of every piece.
fn contents(bytes: &[u8]) -> Option<(u64, Vec<Piece>)> {
    let mut rest = bytes;
    while rest.len() >= 8 {
        let size = u32::from_be_bytes(rest[..4].try_into().ok()?) as usize;
        if &rest[4..8] == b"sidx" {
            return sidx(rest.get(8..size.clamp(8, rest.len()))?);
        }
        rest = rest.get(size.max(8)..)?;
    }
    None
}

fn sidx(mut body: &[u8]) -> Option<(u64, Vec<Piece>)> {
    let mut take = |n: usize| -> Option<u64> {
        let (now, later) = body.split_at_checked(n)?;
        body = later;
        Some(now.iter().fold(0, |all, b| all << 8 | u64::from(*b)))
    };
    let version = take(4)? >> 24;
    take(4)?;
    let scale = take(4)?;
    let wide = if version == 0 { 4 } else { 8 };
    take(wide)?;
    let skip = take(wide)?;
    take(2)?;
    let count = take(2)?;
    if scale == 0 || count == 0 {
        return None;
    }
    let mut pieces = Vec::with_capacity(count as usize);
    for _ in 0..count {
        let size = take(4)?;
        let length = take(4)?;
        take(4)?;
        // The top bit says that this points to another table. YouTube has none.
        if size >> 31 == 1 {
            return None;
        }
        pieces.push(Piece {
            size,
            seconds: length as f64 / scale as f64,
        });
    }
    Some((skip, pieces))
}
