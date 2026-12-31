//! Lists of videos: search results, channels, and what to watch next.
//!
//! YouTube has many layouts for the same thing. Everything known is picked out
//! wherever it stands, and all else is left behind. That is also why there are
//! no ads: they are not on the list of things to pick.

use crate::json::Json;
use serde::{Deserialize, Serialize};
use std::collections::HashSet;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Kind {
    Video,
    Short,
    Playlist,
    Channel,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Channel {
    pub name: String,
    pub id: Option<String>,
    pub avatar: Option<String>,
    #[serde(default)]
    pub verified: bool,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Item {
    pub kind: Kind,
    pub id: String,
    pub title: String,
    pub thumbnail: Option<String>,
    pub channel: Option<Channel>,
    pub views: Option<String>,
    pub age: Option<String>,
    /// "13:59:10" for a video, "9 lessons" for a playlist.
    pub length: Option<String>,
    #[serde(default)]
    pub live: bool,
    /// How much of it the account has watched, in percent.
    pub watched: Option<u64>,
}

#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Layout {
    /// One below the other.
    #[default]
    List,
    /// Side by side, to be swiped.
    Shelf,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Block {
    pub title: Option<String>,
    #[serde(default)]
    pub layout: Layout,
    #[serde(default)]
    pub items: Vec<Item>,
}

#[derive(Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct Feed {
    #[serde(default)]
    pub blocks: Vec<Block>,
    /// Ask with this for the rest.
    pub more: Option<String>,
    /// What the page says about itself: "@TED", "28.1M subscribers", "5.9K videos".
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub about: Vec<String>,
}

impl Feed {
    /// One list, one below the other.
    pub fn of(items: Vec<Item>, more: Option<String>) -> Self {
        let block = Block {
            title: None,
            layout: Layout::List,
            items,
        };
        Self {
            blocks: vec![block],
            more,
            about: Vec::new(),
        }
    }
}

pub fn feed(reply: &Json) -> Feed {
    let mut picker = Picker::default();
    picker.walk(reply);
    picker.feed.about = about(reply).unwrap_or_default();
    picker.feed
}

/// The lines below the name of a channel or a playlist.
fn about(reply: &Json) -> Option<Vec<String>> {
    let rows = reply
        .get("header")?
        .find("pageHeaderViewModel")?
        .list_at("metadata/contentMetadataViewModel/metadataRows");
    let parts = rows.iter().flat_map(|row| row.list_at("metadataParts"));
    let words = parts.filter_map(|part| part.words_at("text"));
    Some(words.filter(|w| w != "Playlist").collect())
}

#[derive(Default)]
struct Picker {
    feed: Feed,
    seen: HashSet<(Kind, String)>,
}

/// Parts of a reply that hold no list, or a list that belongs elsewhere.
const ELSEWHERE: [&str; 6] = [
    "engagementPanels",
    "header",
    "metadata",
    "microformat",
    "playerOverlays",
    "sidebar",
];

impl Picker {
    fn walk(&mut self, here: &Json) {
        for item in here.list() {
            self.walk(item);
        }
        for (key, value) in here.entries() {
            if let Some(item) = item(key, value) {
                self.add(item);
                continue;
            }
            match &**key {
                "gridShelfViewModel" | "shelfRenderer" | "reelShelfRenderer"
                | "richShelfRenderer" => self.shelf(value),
                "continuationItemRenderer" => {
                    if let Some(token) = continuation(value) {
                        self.feed.more = Some(token);
                    }
                }
                // How the pages for televisions say that there is more
                "nextContinuationData" => {
                    if let Some(token) = value.text_at("continuation") {
                        self.feed.more = Some(token.to_owned());
                    }
                }
                key if ELSEWHERE.contains(&key) || known(key) => {}
                _ => self.walk(value),
            }
        }
    }

    fn add(&mut self, item: Item) {
        if !self.seen.insert((item.kind, item.id.clone())) {
            return;
        }
        match self.feed.blocks.last_mut() {
            Some(block) if block.layout == Layout::List => block.items.push(item),
            _ => self.feed.blocks.push(Block {
                title: None,
                layout: Layout::List,
                items: vec![item],
            }),
        }
    }

    fn shelf(&mut self, shelf: &Json) {
        let mut inside = Picker {
            seen: std::mem::take(&mut self.seen),
            ..Picker::default()
        };
        inside.walk(shelf);
        self.seen = inside.seen;
        let items: Vec<Item> = inside
            .feed
            .blocks
            .into_iter()
            .flat_map(|b| b.items)
            .collect();
        if items.is_empty() {
            return;
        }
        let title = shelf
            .words_at("title")
            .or_else(|| shelf.words_at("header/gridShelfHeaderViewModel/title"))
            .or_else(|| shelf.get("headerRenderer")?.find("title")?.words());
        self.feed.blocks.push(Block {
            title,
            layout: Layout::Shelf,
            items,
        });
    }
}

pub fn continuation(item: &Json) -> Option<String> {
    item.find("continuationCommand")?
        .text_at("token")
        .map(str::to_owned)
}

const KNOWN: [&str; 12] = [
    "tileRenderer",
    "videoRenderer",
    "compactVideoRenderer",
    "gridVideoRenderer",
    "playlistVideoRenderer",
    "lockupViewModel",
    "shortsLockupViewModel",
    "reelItemRenderer",
    "channelRenderer",
    "gridChannelRenderer",
    "playlistRenderer",
    "gridPlaylistRenderer",
];

fn known(key: &str) -> bool {
    KNOWN.contains(&key)
}

fn item(key: &str, value: &Json) -> Option<Item> {
    match key {
        "videoRenderer"
        | "compactVideoRenderer"
        | "gridVideoRenderer"
        | "playlistVideoRenderer" => video(value),
        "tileRenderer" => tile(value),
        "lockupViewModel" => lockup(value),
        "shortsLockupViewModel" => short(value),
        "reelItemRenderer" => old_short(value),
        "channelRenderer" | "gridChannelRenderer" => channel(value),
        "playlistRenderer" | "gridPlaylistRenderer" => playlist(value),
        _ => None,
    }
}

/// Ids end up in addresses, so nothing but an id may pass.
pub fn is_video_id(id: &str) -> bool {
    id.len() == 11 && is_id(id)
}

pub fn is_id(id: &str) -> bool {
    !id.is_empty()
        && id.len() <= 100
        && id
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_'))
}

/// The largest picture of a list. YouTube leaves "https:" out sometimes.
pub fn picture(sources: &[Json]) -> Option<String> {
    let best = sources
        .iter()
        .max_by_key(|s| s.whole_at("width").unwrap_or(0))?;
    let url = best.text_at("url")?;
    let url = match url.strip_prefix("//") {
        Some(rest) => format!("https://{rest}"),
        None => url.to_owned(),
    };
    url.starts_with("https://").then_some(url)
}

/// The picture of a channel. YouTube names it 68 pixels wide or 900. It comes in any size, and
/// this one is sharp also where a channel has a page of its own.
pub fn logo(sources: &[Json]) -> Option<String> {
    let url = picture(sources)?;
    let sized = url.split_once("=s").and_then(|(front, back)| {
        let end = back.find(|c: char| !c.is_ascii_digit())?;
        (end > 0 && url.starts_with("https://yt3."))
            .then(|| format!("{front}=s176{}", &back[end..]))
    });
    Some(sized.unwrap_or(url))
}

fn verified(badges: &[Json]) -> bool {
    badges.iter().any(|badge| {
        badge
            .text_at("metadataBadgeRenderer/style")
            .is_some_and(|style| style.contains("VERIFIED"))
    })
}

fn video(v: &Json) -> Option<Item> {
    let id = v.text_at("videoId").filter(|id| is_video_id(id))?;
    let byline = ["ownerText", "longBylineText", "shortBylineText"]
        .into_iter()
        .find_map(|key| v.get(key));
    let overlay = v
        .list_at("thumbnailOverlays")
        .iter()
        .find_map(|o| o.get("thumbnailOverlayTimeStatusRenderer"));
    let style = overlay.and_then(|o| o.text_at("style")).unwrap_or_default();
    let live = style == "LIVE"
        || v.list_at("badges")
            .iter()
            .any(|b| b.text_at("metadataBadgeRenderer/style") == Some("BADGE_STYLE_TYPE_LIVE_NOW"));
    Some(Item {
        kind: if style == "SHORTS" { Kind::Short } else { Kind::Video },
        id: id.to_owned(),
        title: v.words_at("title")?,
        thumbnail: picture(v.list_at("thumbnail/thumbnails")),
        channel: byline.and_then(|b| {
            Some(Channel {
                name: b.words()?,
                id: channel_id(b),
                avatar: v
                    .at("channelThumbnailSupportedRenderers/channelThumbnailWithLinkRenderer/thumbnail/thumbnails")
                    .or_else(|| v.at("channelThumbnail/thumbnails"))
                    .and_then(|t| logo(t.list())),
                verified: verified(v.list_at("ownerBadges")),
            })
        }),
        views: v
            .words_at("shortViewCountText")
            .or_else(|| v.words_at("viewCountText")),
        age: v.words_at("publishedTimeText"),
        length: v
            .words_at("lengthText")
            .or_else(|| overlay?.words_at("text"))
            .filter(|_| !live && style != "SHORTS"),
        live,
        watched: watched(v),
    })
}

/// The red line under a picture. The older layouts and the newest one name it differently.
fn watched(v: &Json) -> Option<u64> {
    let percent = v
        .find("thumbnailOverlayResumePlaybackRenderer")
        .and_then(|o| o.whole_at("percentDurationWatched"))
        .or_else(|| {
            v.find("thumbnailOverlayProgressBarViewModel")?
                .whole_at("startPercent")
        })?;
    Some(percent.min(100))
}

fn channel_id(near: &Json) -> Option<String> {
    near.find("browseEndpoint")?
        .text_at("browseId")
        .filter(|id| id.starts_with("UC") && is_id(id))
        .map(str::to_owned)
}

/// A mix is made for one person and one moment, and YouTube doesn't show it as a list:
/// "This playlist type is unviewable". The ones of YouTube Music are normal lists.
fn opens(id: &str) -> bool {
    is_id(id) && (!id.starts_with("RD") || id.starts_with("RDCLAK"))
}

fn lockup(v: &Json) -> Option<Item> {
    let id = v.text_at("contentId").filter(|id| is_id(id))?;
    let kind = match v
        .text_at("contentType")?
        .strip_prefix("LOCKUP_CONTENT_TYPE_")?
    {
        "VIDEO" if is_video_id(id) => Kind::Video,
        "PLAYLIST" | "ALBUM" | "PODCAST" | "COURSE" if opens(id) => Kind::Playlist,
        "CHANNEL" => Kind::Channel,
        _ => return None,
    };
    let about = v.at("metadata/lockupMetadataViewModel")?;
    let image = v.get("contentImage");
    let rows = about.list_at("metadata/contentMetadataViewModel/metadataRows");
    // On a channel's own page nobody says whose video it is, and the first line is about
    // the views already. YouTube answers in the language of the phone, so what counts is
    // how the line is built: a name stands alone.
    let is_own = kind == Kind::Video
        && rows.first().is_some_and(|row| {
            let parts = row.list_at("metadataParts");
            parts.len() > 1
                || parts.iter().any(|part| {
                    part.get("leadingIcon").is_some()
                        || part.words_at("text").is_some_and(|w| is_age(part, &w))
                })
        });
    let mut rows = rows.iter();
    let owner = if is_own { None } else { rows.next() };
    let owner = owner.and_then(|row| row.list_at("metadataParts").first());
    let mut views = None;
    let mut age = None;
    if kind == Kind::Video {
        for part in rows.flat_map(|row| row.list_at("metadataParts")) {
            let Some(words) = part.words_at("text") else {
                continue;
            };
            if views.is_none() && age.is_none() && !is_age(part, &words) {
                views = Some(with_unit(words));
            } else if age.is_none() {
                age = Some(words);
            }
        }
    }
    let badge = image.and_then(|i| i.find("thumbnailBadgeViewModel"));
    let live = badge
        .and_then(|b| b.text_at("badgeStyle"))
        .is_some_and(|style| style.ends_with("_LIVE"));
    Some(Item {
        kind,
        id: id.to_owned(),
        title: about.words_at("title")?,
        thumbnail: image
            .and_then(|i| i.find("sources"))
            .and_then(|s| picture(s.list())),
        channel: owner.and_then(|part| {
            Some(Channel {
                name: part.words_at("text")?,
                id: channel_id(part).or_else(|| channel_id(about.get("image")?)),
                avatar: about
                    .get("image")
                    .and_then(|i| i.find("sources"))
                    .and_then(|s| logo(s.list())),
                verified: part.find("name").and_then(Json::text) == Some("CHECK_CIRCLE_FILLED")
                    || part.find("imageName").and_then(Json::text) == Some("CHECK_CIRCLE_FILLED"),
            })
        }),
        views,
        age,
        length: badge.and_then(|b| b.words_at("text")).filter(|_| !live),
        live,
        watched: watched(v),
    })
}

/// "7d ago" has no icon in front, "31M" has one.
fn is_age(part: &Json, words: &str) -> bool {
    part.get("leadingIcon").is_none() && words.ends_with("ago")
}

/// The newest layout shows a bare "31M" beside an icon.
fn with_unit(views: String) -> String {
    let bare = views
        .chars()
        .all(|c| c.is_ascii_digit() || matches!(c, '.' | ',' | 'K' | 'M' | 'B'));
    if bare {
        format!("{views} views")
    } else {
        views
    }
}

fn short(v: &Json) -> Option<Item> {
    let endpoint = v.find("reelWatchEndpoint")?;
    let id = endpoint.text_at("videoId").filter(|id| is_video_id(id))?;
    Some(Item {
        kind: Kind::Short,
        id: id.to_owned(),
        title: v.words_at("overlayMetadata/primaryText")?,
        thumbnail: v
            .at("thumbnailViewModel")
            .or_else(|| v.get("thumbnail"))
            .and_then(|t| t.find("sources"))
            .and_then(|s| picture(s.list()))
            .or_else(|| picture(endpoint.list_at("thumbnail/thumbnails"))),
        channel: None,
        views: shorts_line(v).0,
        age: shorts_line(v).1,
        length: None,
        live: false,
        watched: None,
    })
}

/// "70K views · 6d ago", or only the first half in the older layout.
fn shorts_line(v: &Json) -> (Option<String>, Option<String>) {
    let line = v
        .words_at("overlayMetadata/secondRow/metadataParts/0/text")
        .or_else(|| v.words_at("overlayMetadata/secondaryText"));
    let Some(line) = line else {
        return (None, None);
    };
    match line.split_once(" · ") {
        Some((views, age)) => (Some(views.to_owned()), Some(age.to_owned())),
        None => (Some(line), None),
    }
}

/// What YouTube sends to televisions. Home, subscriptions and history of a
/// signed-in person come like this.
fn tile(v: &Json) -> Option<Item> {
    let id = v.text_at("contentId").filter(|id| is_id(id))?;
    let kind = match v
        .text_at("contentType")?
        .strip_prefix("TILE_CONTENT_TYPE_")?
    {
        "VIDEO" if is_video_id(id) => Kind::Video,
        "SHORTS" if is_video_id(id) => Kind::Short,
        "PLAYLIST" if opens(id) => Kind::Playlist,
        "CHANNEL" => Kind::Channel,
        _ => return None,
    };
    let about = v.at("metadata/tileMetadataRenderer")?;
    let head = v.at("header/tileHeaderRenderer");
    let overlay = head.and_then(|h| h.find("thumbnailOverlayTimeStatusRenderer"));
    let style = overlay.and_then(|o| o.text_at("style")).unwrap_or_default();
    let live = style == "LIVE";
    let lines: Vec<Vec<String>> = about
        .list_at("lines")
        .iter()
        .map(|line| {
            line.list_at("lineRenderer/items")
                .iter()
                .filter_map(|i| i.words_at("lineItemRenderer/text"))
                .map(|words| words.trim().to_owned())
                .filter(|words| !matches!(words.as_str(), "" | "•" | "·"))
                .collect()
        })
        .collect();
    // Views and age have a line of their own, or stand behind the name.
    let behind = lines.first().into_iter().flat_map(|l| l.iter().skip(1));
    let below = lines.get(1).into_iter().flatten();
    let mut details = behind.chain(below).cloned();
    let picture_of_channel = about
        .find("lineItemRenderer")
        .and_then(|i| i.find("thumbnails"))
        .and_then(|t| logo(t.list()));
    let title = about.words_at("title")?;
    let best: fn(&[Json]) -> Option<String> = match kind {
        Kind::Channel => logo,
        _ => picture,
    };
    let thumbnail = head
        .and_then(|h| best(h.list_at("thumbnail/thumbnails")))
        .or_else(|| best(v.find("thumbnails")?.list()));
    // A channel is its own channel: without this its picture had no place to go.
    let itself = (kind == Kind::Channel).then(|| Channel {
        name: title.clone(),
        id: Some(id.to_owned()),
        avatar: thumbnail.clone(),
        verified: false,
    });
    Some(Item {
        kind: if style == "SHORTS" { Kind::Short } else { kind },
        id: id.to_owned(),
        title,
        thumbnail,
        channel: itself.or_else(|| {
            lines
                .first()
                .and_then(|l| l.first())
                .filter(|_| kind != Kind::Channel)
                .map(|name| Channel {
                    name: name.clone(),
                    id: v
                        .get("onSelectCommand")
                        .and_then(channel_id)
                        .or_else(|| channel_id(about))
                        .or_else(|| channel_id(v.get("onLongPressCommand")?)),
                    avatar: picture_of_channel,
                    verified: false,
                })
        }),
        views: details.next().map(|words| match kind {
            Kind::Playlist => words,
            _ => with_unit(words),
        }),
        age: details.next(),
        length: overlay
            .and_then(|o| o.words_at("text"))
            .filter(|_| !live && style != "SHORTS"),
        live,
        watched: watched(v),
    })
}

fn old_short(v: &Json) -> Option<Item> {
    let id = v.text_at("videoId").filter(|id| is_video_id(id))?;
    Some(Item {
        kind: Kind::Short,
        id: id.to_owned(),
        title: v.words_at("headline")?,
        thumbnail: picture(v.list_at("thumbnail/thumbnails")),
        channel: None,
        views: v.words_at("viewCountText"),
        age: None,
        length: None,
        live: false,
        watched: None,
    })
}

fn channel(v: &Json) -> Option<Item> {
    let id = v.text_at("channelId").filter(|id| is_id(id))?;
    let avatar = logo(v.list_at("thumbnail/thumbnails"));
    let name = v.words_at("title")?;
    // Channels with an @name have the subscribers where the videos used to be.
    let subscribers = v
        .words_at("subscriberCountText")
        .filter(|words| !words.starts_with('@'))
        .or_else(|| {
            v.words_at("subscriberCountText")
                .and_then(|_| v.words_at("videoCountText"))
        });
    Some(Item {
        kind: Kind::Channel,
        id: id.to_owned(),
        title: name.clone(),
        thumbnail: avatar.clone(),
        channel: Some(Channel {
            name,
            id: Some(id.to_owned()),
            avatar,
            verified: verified(v.list_at("ownerBadges")),
        }),
        views: subscribers,
        age: None,
        length: None,
        live: false,
        watched: None,
    })
}

fn playlist(v: &Json) -> Option<Item> {
    let id = v.text_at("playlistId").filter(|id| opens(id))?;
    Some(Item {
        kind: Kind::Playlist,
        id: id.to_owned(),
        title: v.words_at("title")?,
        thumbnail: v.find("thumbnails").and_then(|t| {
            picture(t.list().first().map_or(&[], |f| {
                if f.get("url").is_some() {
                    t.list()
                } else {
                    f.list_at("thumbnails")
                }
            }))
        }),
        channel: v
            .get("longBylineText")
            .or_else(|| v.get("shortBylineText"))
            .and_then(|b| {
                Some(Channel {
                    name: b.words()?,
                    id: channel_id(b),
                    avatar: None,
                    verified: false,
                })
            }),
        views: None,
        age: None,
        length: v
            .words_at("videoCountText")
            .or_else(|| Some(format!("{} videos", v.whole_at("videoCount")?))),
        live: false,
        watched: None,
    })
}

/// The Shorts that follow each other in YouTube's own app. They come without titles,
/// the page of each one knows them.
pub fn sequence(reply: &Json) -> Feed {
    let items: Vec<Item> = reply
        .list_at("entries")
        .iter()
        .filter_map(|entry| {
            let endpoint = entry.at("command/reelWatchEndpoint")?;
            // Only this tells an ad from a short.
            if endpoint.get("adClientParams").is_some() {
                return None;
            }
            let id = endpoint.text_at("videoId").filter(|id| is_video_id(id))?;
            Some(Item {
                kind: Kind::Short,
                id: id.to_owned(),
                title: String::new(),
                thumbnail: picture(endpoint.list_at("thumbnail/thumbnails")),
                channel: None,
                views: None,
                age: None,
                length: None,
                live: false,
                watched: None,
            })
        })
        .collect();
    let more = reply
        .text_at("continuation")
        .or_else(|| reply.text_at("continuationEndpoint/continuationCommand/token"));
    Feed {
        blocks: vec![Block {
            title: None,
            layout: Layout::List,
            items,
        }],
        more: more.map(str::to_owned),
        about: Vec::new(),
    }
}

/// Televisions get rows to go through sideways. On a phone everything goes into
/// one list, with the Shorts together in a row of their own near the top.
pub fn flat(feed: Feed) -> Feed {
    let items = feed.blocks.into_iter().flat_map(|b| b.items);
    let (shorts, mut videos): (Vec<_>, Vec<_>) = items.partition(|i| i.kind == Kind::Short);
    let list = |items: Vec<Item>| Block {
        title: None,
        layout: Layout::List,
        items,
    };
    let mut blocks = Vec::new();
    // Six fill the rows with one, two and three beside each other.
    let first = if shorts.is_empty() { videos.len() } else { 6 };
    let rest = videos.split_off(videos.len().min(first));
    blocks.push(list(videos));
    blocks.push(Block {
        title: Some("Shorts".to_owned()),
        layout: Layout::Shelf,
        items: shorts,
    });
    blocks.push(list(rest));
    blocks.retain(|b| !b.items.is_empty());
    Feed {
        blocks,
        more: feed.more,
        about: feed.about,
    }
}

/// Several lists into one, taking turns, without repeats and without videos in
/// `watched`. This is the home page of someone who is not signed in: what
/// YouTube would play after the last few videos. It goes on with the first list.
pub fn mix(feeds: &[Feed], watched: &[String]) -> Feed {
    let mut seen: HashSet<&str> = watched.iter().map(String::as_str).collect();
    let mut lists: Vec<_> = feeds
        .iter()
        .map(|f| {
            f.blocks
                .iter()
                .flat_map(|b| &b.items)
                .filter(|i| i.kind == Kind::Video)
        })
        .collect();
    let mut items = Vec::new();
    loop {
        let before = items.len();
        for list in &mut lists {
            if let Some(item) = list.find(|i| seen.insert(&i.id)) {
                items.push(item.clone());
            }
        }
        if items.len() == before {
            break;
        }
    }
    let blocks = if items.is_empty() {
        Vec::new()
    } else {
        vec![Block {
            title: None,
            layout: Layout::List,
            items,
        }]
    };
    Feed {
        blocks,
        more: feeds.iter().find_map(|f| f.more.clone()),
        ..Feed::default()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_mix_is_not_a_list_anyone_can_open() {
        assert!(!opens("RDjNQXAC9IVRw"));
        assert!(!opens("RDMMjNQXAC9IVRw"));
        assert!(opens("RDCLAK5uy_kmPRjHDECIcuVwnKsx2Ng7fyNgFKWNJFs"));
        assert!(opens("PLBCF2DAC6FFB574DE"));
    }

    #[test]
    fn the_picture_of_a_channel_has_a_size_that_is_sharp() {
        let of = |url: &str| {
            let list = format!(r#"[{{"url":"{url}","width":68}}]"#);
            logo(crate::json::read(list.as_bytes()).unwrap().list()).unwrap()
        };
        assert_eq!(
            of("https://yt3.ggpht.com/ytc/a_b=s68-c-k-c0x00ffffff-no-rj"),
            "https://yt3.ggpht.com/ytc/a_b=s176-c-k-c0x00ffffff-no-rj"
        );
        for other in [
            "https://yt3.ggpht.com/a",
            "https://example.org/a=s68-c",
            "https://yt3.ggpht.com/a=small-c",
        ] {
            assert_eq!(of(other), other);
        }
    }

    #[test]
    fn a_channels_own_page_has_no_line_with_its_name() {
        let page = |rows: &str| {
            format!(
                r#"{{"contents":[{{"lockupViewModel":{{"contentId":"jNQXAC9IVRw","contentType":"LOCKUP_CONTENT_TYPE_VIDEO",
                "metadata":{{"lockupMetadataViewModel":{{"title":{{"content":"A video"}},"metadata":{{"contentMetadataViewModel":{{"metadataRows":[{rows}]}}}}}}}}}}}}]}}"#
            )
        };
        let views = r#"{"metadataParts":[{"text":{"content":"46K views"}},{"text":{"content":"19 hours ago"}}]}"#;
        let name = r#"{"metadataParts":[{"text":{"content":"Someone"}}]}"#;
        let french = r#"{"metadataParts":[{"text":{"content":"46K views"}},{"text":{"content":"il y a 19 heures"}}]}"#;
        for (rows, channel, age) in [
            (views.to_owned(), None, "19 hours ago"),
            (format!("{name},{views}"), Some("Someone"), "19 hours ago"),
            (french.to_owned(), None, "il y a 19 heures"),
            (
                format!("{name},{french}"),
                Some("Someone"),
                "il y a 19 heures",
            ),
        ] {
            let feed = feed(&crate::json::read(page(&rows).as_bytes()).unwrap());
            let item = &feed.blocks[0].items[0];
            assert_eq!(item.channel.as_ref().map(|c| c.name.as_str()), channel);
            assert_eq!(item.views.as_deref(), Some("46K views"));
            assert_eq!(item.age.as_deref(), Some(age));
        }
    }

    #[test]
    fn a_channel_has_its_subscribers_in_every_language() {
        for (videos, subscribers, shown) in [
            (
                "28,1 M d\u{2019}abonnés",
                "@TED",
                Some("28,1 M d\u{2019}abonnés"),
            ),
            (
                "5.9K videos",
                "28.1M subscribers",
                Some("28.1M subscribers"),
            ),
        ] {
            let page = format!(
                r#"{{"contents":[{{"channelRenderer":{{"channelId":"UCAuUUnT6oDeKwE6v1NGQxug","title":{{"simpleText":"TED"}},
                "videoCountText":{{"simpleText":"{videos}"}},"subscriberCountText":{{"simpleText":"{subscribers}"}}}}}}]}}"#
            );
            let feed = feed(&crate::json::read(page.as_bytes()).unwrap());
            assert_eq!(feed.blocks[0].items[0].views.as_deref(), shown);
        }
    }

    #[test]
    fn a_page_says_how_many_follow_it() {
        let page = r#"{"header":{"pageHeaderRenderer":{"content":{"pageHeaderViewModel":{"metadata":{"contentMetadataViewModel":{"metadataRows":[
            {"metadataParts":[{"text":{"content":"@TED"}}]},
            {"metadataParts":[{"text":{"content":"28.1M subscribers"}},{"text":{"content":"5.9K videos"}}]}]}}}}}},"contents":[]}"#;
        let feed = feed(&crate::json::read(page.as_bytes()).unwrap());
        assert_eq!(feed.about, ["@TED", "28.1M subscribers", "5.9K videos"]);
    }
}
