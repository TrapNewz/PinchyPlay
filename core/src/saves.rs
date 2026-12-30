//! The account's playlists, as a list to save a video in. Learned from Opaline by
//! verback2308 (GPL-3.0).

use crate::json::Json;
use serde::Serialize;
use serde_json::Value;

#[derive(Debug, PartialEq, Serialize)]
pub struct Save {
    pub id: String,
    pub title: String,
    /// The video is in it already.
    pub has: bool,
}

/// Playlists nobody can add to, like "Liked videos", are not in it.
pub fn saves(reply: &Json) -> Vec<Save> {
    reply
        .list_at("contents")
        .iter()
        .filter_map(|part| part.get("addToPlaylistRenderer"))
        .flat_map(|part| part.list_at("playlists"))
        .filter_map(|one| {
            let one = one.get("playlistAddToOptionRenderer")?;
            Some(Save {
                id: one.text_at("playlistId")?.to_owned(),
                title: one.words_at("title")?,
                has: one.text_at("containsSelectedVideos") == Some("ALL"),
            })
        })
        .collect()
}

/// Whether YouTube changed a playlist. It has to say so.
pub fn was_saved(reply: &[u8]) -> bool {
    serde_json::from_slice::<Value>(reply).is_ok_and(|r| r["status"] == "STATUS_SUCCEEDED")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn playlists_say_whether_they_have_the_video() {
        let reply = br#"{"contents":[{"addToPlaylistRenderer":{"playlists":[
            {"playlistAddToOptionRenderer":{"playlistId":"WL","title":{"simpleText":"Watch later"},"containsSelectedVideos":"NONE"}},
            {"playlistAddToOptionRenderer":{"playlistId":"PL1","title":{"runs":[{"text":"My"},{"text":" music"}]},"containsSelectedVideos":"ALL"}},
            {"somethingElse":{}}]}}]}"#;
        let all = saves(&crate::json::read(reply).unwrap());
        let save = |id: &str, title: &str, has| Save {
            id: id.into(),
            title: title.into(),
            has,
        };
        assert_eq!(
            all,
            [
                save("WL", "Watch later", false),
                save("PL1", "My music", true)
            ]
        );
        assert!(was_saved(br#"{"status":"STATUS_SUCCEEDED"}"#));
        assert!(!was_saved(br#"{"status":"STATUS_FAILED"}"#) && !was_saved(b"no"));
    }
}
