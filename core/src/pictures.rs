//! Which file of a video's picture to load. The lists name small ones: 336 pixels wide next to a
//! video and 320 on the pages for televisions, where a phone shows more than 1100.

use crate::feed::is_video_id;
use serde::Deserialize;

#[derive(Debug, Deserialize)]
pub struct Wish {
    /// The one from the list.
    pub address: String,
    /// How wide it is drawn.
    pub pixels: f64,
}

const PLACE: &str = "https://i.ytimg.com/vi";

/// The addresses to try, the best one first. Old videos have no large picture, and YouTube
/// answers with "404" then.
pub fn addresses(wish: Wish) -> Vec<String> {
    let mut all = larger(&wish.address, wish.pixels).unwrap_or_default();
    all.push(wish.address);
    all
}

fn larger(address: &str, pixels: f64) -> Option<Vec<String>> {
    let path = address
        .strip_prefix("https://i.ytimg.com/vi/")
        .or_else(|| address.strip_prefix("https://i.ytimg.com/vi_webp/"))?;
    let (id, file) = path.split_once('/')?;
    let (name, _) = file.split_once('.')?;
    if !is_video_id(id) {
        return None;
    }
    // About a tenth more than it has can't be seen.
    let enough = match name {
        "hqdefault" | "mqdefault" | "hqdefault_live" | "mqdefault_live" => 360.0,
        "sddefault" => 700.0,
        "hq720" | "hq720_live" => 800.0,
        // Shorts are tall, and one of several pictures has only this address.
        _ => return None,
    };
    if pixels <= enough {
        return None;
    }
    if name.ends_with("_live") {
        return Some(vec![format!("{PLACE}/{id}/hq720_live.jpg")]);
    }
    // WebP is half as much to load as JPEG.
    let best = if pixels <= 600.0 {
        "sddefault"
    } else {
        "hq720"
    };
    let mut all = vec![format!("{PLACE}_webp/{id}/{best}.webp")];
    if enough < 480.0 {
        // Every video has this one, and it is still larger than what the list names.
        all.push(format!("{PLACE}/{id}/hqdefault.jpg"));
    }
    Some(all)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn of(address: &str, pixels: f64) -> Vec<String> {
        let address = address.to_owned();
        addresses(Wish { address, pixels })
    }

    #[test]
    fn a_small_picture_gets_larger_with_its_card() {
        let small = "https://i.ytimg.com/vi/jNQXAC9IVRw/hqdefault.jpg?sqp=-oaymw&rs=AOn4";
        assert_eq!(of(small, 312.0), [small]);
        let webp = "https://i.ytimg.com/vi_webp/jNQXAC9IVRw";
        let safe = "https://i.ytimg.com/vi/jNQXAC9IVRw/hqdefault.jpg";
        assert_eq!(
            of(small, 468.0),
            [&format!("{webp}/sddefault.webp"), safe, small]
        );
        assert_eq!(
            of(small, 1110.0),
            [&format!("{webp}/hq720.webp"), safe, small]
        );
    }

    #[test]
    fn what_is_large_enough_stays() {
        let search = "https://i.ytimg.com/vi/jNQXAC9IVRw/hq720.jpg?sqp=-oaymw";
        assert_eq!(of(search, 720.0), [search]);
        let sharp = "https://i.ytimg.com/vi_webp/jNQXAC9IVRw/hq720.webp";
        assert_eq!(of(search, 1110.0), [sharp, search]);
    }

    #[test]
    fn a_live_video_keeps_its_own_picture() {
        let live = "https://i.ytimg.com/vi/jNQXAC9IVRw/hqdefault_live.jpg?sqp=-oaymw";
        let large = "https://i.ytimg.com/vi/jNQXAC9IVRw/hq720_live.jpg";
        assert_eq!(of(live, 1110.0), [large, live]);
    }

    #[test]
    fn other_pictures_are_left_alone() {
        for other in [
            "https://i.ytimg.com/vi/jNQXAC9IVRw/oar2.jpg?sqp=a",
            "https://i.ytimg.com/vi/jNQXAC9IVRw/hq720_custom_3.jpg?sqp=a",
            "https://i.ytimg.com/vi/jNQXAC9IVRw/maxresdefault.jpg",
            "https://i.ytimg.com/vi/../hqdefault.jpg",
            "https://yt3.ggpht.com/a=s176-c",
            "",
        ] {
            assert_eq!(of(other, 2000.0), [other]);
        }
    }
}
