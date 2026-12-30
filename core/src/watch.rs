//! The page below the player.

use crate::{
    feed::{Channel, Feed, continuation, feed, is_id, picture},
    json::Json,
    words::{Chapter, chapters},
};
use serde::Serialize;

#[derive(Debug, Default, PartialEq, Serialize)]
pub struct Watch {
    pub title: Option<String>,
    pub views: Option<String>,
    pub date: Option<String>,
    pub likes: Option<String>,
    pub description: Option<String>,
    pub channel: Option<Channel>,
    pub subscribers: Option<String>,
    pub next: Feed,
    /// Ask with this for the comments. Not there if they are switched off.
    pub comments: Option<String>,
    pub chapters: Vec<Chapter>,
}

pub fn watch(reply: &Json) -> Watch {
    let page = reply.at("contents/twoColumnWatchNextResults");
    let parts = page.map_or(&[][..], |p| p.list_at("results/results/contents"));
    let part = |key| parts.iter().find_map(|p| p.get(key));
    let first = part("videoPrimaryInfoRenderer");
    let second = part("videoSecondaryInfoRenderer");
    let owner = second.and_then(|s| s.at("owner/videoOwnerRenderer"));
    let counts = first.and_then(|f| f.at("viewCount/videoViewCountRenderer"));

    Watch {
        title: first.and_then(|f| f.words_at("title")),
        views: counts.and_then(|c| {
            c.words_at("shortViewCount")
                .or_else(|| c.words_at("viewCount"))
        }),
        date: first.and_then(|f| {
            f.words_at("relativeDateText")
                .or_else(|| f.words_at("dateText"))
        }),
        likes: first
            .and_then(|f| f.find("likeButtonViewModel"))
            .and_then(|l| l.find("buttonViewModel"))
            .and_then(|b| b.words_at("title"))
            .filter(|t| t.starts_with(char::is_numeric)),
        description: second.and_then(|s| {
            s.words_at("attributedDescription")
                .or_else(|| s.words_at("description"))
        }),
        channel: owner.and_then(|o| {
            Some(Channel {
                name: o.words_at("title")?,
                id: o
                    .text_at("navigationEndpoint/browseEndpoint/browseId")
                    .filter(|id| is_id(id))
                    .map(str::to_owned),
                avatar: picture(o.list_at("thumbnail/thumbnails")),
                verified: !o.list_at("badges").is_empty(),
            })
        }),
        subscribers: owner.and_then(|o| o.words_at("subscriberCountText")),
        next: page
            .and_then(|p| p.get("secondaryResults"))
            .map(feed)
            .unwrap_or_default(),
        comments: parts
            .iter()
            .filter_map(|p| p.get("itemSectionRenderer"))
            .find(|s| s.text_at("sectionIdentifier") == Some("comment-item-section"))
            .and_then(continuation),
        chapters: chapters(reply),
    }
}
