//! Something new on the home page each time it is loaded. YouTube often sends the same
//! videos again, so the ones that were on the screen already go behind the others.

use crate::feed::{Feed, Item, Kind, flat};
use serde::{Deserialize, Serialize};
use std::collections::{HashMap, HashSet};

/// How many lists the recommendations without an account are made from.
const STARTS: usize = 4;

#[derive(Debug, Deserialize)]
pub struct Watched {
    /// The last one first.
    pub watched: Vec<String>,
    /// Any number, another one each time.
    pub chance: u64,
}

/// The videos to ask YouTube about: always the last one, and any of the others.
pub fn starts(wish: Watched) -> Vec<String> {
    let mut rest = wish.watched.into_iter();
    let mut starts: Vec<String> = rest.next().into_iter().collect();
    let mut rest: Vec<String> = rest.collect();
    let mut chance = wish.chance;
    while starts.len() < STARTS && !rest.is_empty() {
        let place = next(&mut chance) % rest.len() as u64;
        starts.push(rest.swap_remove(place as usize));
    }
    starts
}

/// SplitMix64: good enough to shuffle with, and the same everywhere.
fn next(state: &mut u64) -> u64 {
    *state = state.wrapping_add(0x9E37_79B9_7F4A_7C15);
    let mut z = *state;
    z = (z ^ (z >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
    z = (z ^ (z >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
    z ^ (z >> 31)
}

#[derive(Debug, Deserialize)]
pub struct Shown {
    pub feed: Feed,
    /// What was on the screen, the last one last.
    #[serde(default)]
    pub seen: Vec<String>,
}

#[derive(Debug, PartialEq, Serialize)]
pub struct Fresh {
    pub feed: Feed,
    /// How many videos nobody has seen yet. With only a few the next part is worth a question.
    pub new: usize,
}

/// New videos first, the way YouTube had them. Behind them come the others, and what was on
/// the screen a moment ago is the very last.
pub fn fresh(shown: Shown) -> Fresh {
    let Shown { feed, seen } = shown;
    // The last place counts for one that was there twice.
    let seen: HashMap<&str, usize> = seen
        .iter()
        .enumerate()
        .map(|(place, id)| (id.as_str(), place + 1))
        .collect();
    let place = |item: &Item| seen.get(item.id.as_str()).copied().unwrap_or(0);
    let mut once = HashSet::new();
    let mut items: Vec<Item> = feed
        .blocks
        .into_iter()
        .flat_map(|b| b.items)
        .filter(|i| once.insert((i.kind, i.id.clone())))
        .collect();
    items.sort_by_key(place);
    let new = items
        .iter()
        .filter(|i| i.kind != Kind::Short && place(i) == 0)
        .count();
    Fresh {
        // The rest of the list is asked for as before: its token only says where YouTube is.
        feed: Feed {
            about: feed.about,
            ..flat(Feed::of(items, feed.more))
        },
        new,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn ids(all: &str) -> Vec<String> {
        all.split_whitespace().map(str::to_owned).collect()
    }

    fn item(kind: Kind, id: &str) -> Item {
        serde_json::from_value(serde_json::json!({ "kind": kind, "id": id, "title": id })).unwrap()
    }

    fn list(all: &str) -> Feed {
        let items = ids(all).iter().map(|id| item(Kind::Video, id)).collect();
        Feed::of(items, Some("next".into()))
    }

    fn after(feed: Feed, seen: &str) -> (String, usize) {
        let seen = ids(seen);
        let fresh = fresh(Shown { feed, seen });
        assert_eq!(fresh.feed.more.as_deref(), Some("next"));
        let all = fresh.feed.blocks.iter().flat_map(|b| &b.items);
        let all: Vec<_> = all.map(|i| i.id.as_str()).collect();
        (all.join(" "), fresh.new)
    }

    #[test]
    fn what_was_on_the_screen_goes_last() {
        assert_eq!(after(list("a b c d"), ""), ("a b c d".into(), 4));
        assert_eq!(after(list("a b c d"), "a b"), ("c d a b".into(), 2));
        // A list of the same videos goes round and round.
        assert_eq!(after(list("a b c d"), "a b c d"), ("a b c d".into(), 0));
        assert_eq!(after(list("a b c d"), "a b c d a b"), ("c d a b".into(), 0));
    }

    #[test]
    fn a_video_comes_only_once() {
        let mut feed = list("a b");
        feed.blocks.extend(list("b c").blocks);
        assert_eq!(after(feed, "a"), ("b c a".into(), 2));
    }

    #[test]
    fn shorts_stay_in_a_row_of_their_own() {
        let mut feed = list("a b c d e f g h");
        let shorts = ["s", "t"].map(|id| item(Kind::Short, id));
        feed.blocks[0].items.splice(2..2, shorts);
        let fresh = fresh(Shown {
            feed,
            seen: ids("a s"),
        });
        let blocks: Vec<Vec<_>> = fresh
            .feed
            .blocks
            .iter()
            .map(|b| b.items.iter().map(|i| i.id.as_str()).collect())
            .collect();
        assert_eq!(
            blocks,
            [
                vec!["b", "c", "d", "e", "f", "g"],
                vec!["t", "s"],
                vec!["h", "a"]
            ]
        );
        assert_eq!(fresh.new, 7);
    }

    #[test]
    fn the_last_video_always_counts_and_the_others_change() {
        let watched = ids("a b c d e f g h i j");
        let starts = |chance| {
            starts(Watched {
                watched: watched.clone(),
                chance,
            })
        };
        let mut all = HashSet::new();
        for chance in 0..50 {
            let one = starts(chance);
            assert_eq!(one[0], "a");
            assert_eq!(one.iter().collect::<HashSet<_>>().len(), 4);
            assert_eq!(one, starts(chance));
            all.extend(one);
        }
        assert_eq!(all.len(), watched.len());
    }

    #[test]
    fn a_few_videos_are_all_there_is() {
        for few in ["", "a", "a b", "a b c"] {
            let watched = ids(few);
            let mut found = starts(Watched {
                watched: watched.clone(),
                chance: u64::MAX,
            });
            found.sort();
            assert_eq!(found, watched);
        }
    }
}
