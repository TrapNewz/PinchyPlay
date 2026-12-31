//! The core on replies in the shapes YouTube sends. All names and numbers are
//! made up.

use rusttube_core::{
    feed::{Feed, Kind, Layout, feed, flat, mix},
    hls::{self, Wish},
    json::read,
    player::{Player, player},
    watch::watch,
};
use serde_json::{Value, json};

fn list(reply: &Value) -> Feed {
    feed(&read(reply.to_string().as_bytes()).unwrap())
}

fn video(id: &str, title: &str) -> Value {
    json!({ "videoRenderer": {
        "videoId": id,
        "title": { "runs": [{ "text": title }] },
        "thumbnail": { "thumbnails": [
            { "url": "https://i.ytimg.com/small.jpg", "width": 360 },
            { "url": "//i.ytimg.com/large.jpg", "width": 720 },
        ]},
        "ownerText": { "runs": [{ "text": "Ann", "navigationEndpoint": { "browseEndpoint": { "browseId": "UCann" } } }] },
        "ownerBadges": [{ "metadataBadgeRenderer": { "style": "BADGE_STYLE_TYPE_VERIFIED" } }],
        "shortViewCountText": { "simpleText": "1.4M views" },
        "publishedTimeText": { "simpleText": "3 years ago" },
        "lengthText": { "simpleText": "13:59" },
    }})
}

fn ids(feed: &Feed) -> Vec<&str> {
    let items = feed.blocks.iter().flat_map(|b| &b.items);
    items.map(|i| i.id.as_str()).collect()
}

#[test]
fn a_video_keeps_everything_that_is_shown() {
    let feed = list(&json!({ "contents": [video("aaaaaaaaaaa", "One")] }));
    let item = &feed.blocks[0].items[0];
    assert_eq!(item.kind, Kind::Video);
    assert_eq!(item.title, "One");
    let large = "https://i.ytimg.com/large.jpg";
    assert_eq!(item.thumbnail.as_deref(), Some(large));
    assert_eq!(item.views.as_deref(), Some("1.4M views"));
    assert_eq!(item.age.as_deref(), Some("3 years ago"));
    assert_eq!(item.length.as_deref(), Some("13:59"));
    let channel = item.channel.as_ref().unwrap();
    assert_eq!(channel.name, "Ann");
    assert_eq!(channel.id.as_deref(), Some("UCann"));
    assert!(channel.verified && !item.live);
}

#[test]
fn ads_and_repeats_never_get_in() {
    let ad = |id| json!({ "adSlotRenderer": { "content": video(id, "Buy this") } });
    let feed = list(&json!({ "contents": [
        ad("adadadadada"),
        { "promotedSparklesWebRenderer": { "title": { "simpleText": "Buy that" } } },
        video("aaaaaaaaaaa", "One"),
        { "richItemRenderer": { "content": ad("adadadadad2") } },
        video("aaaaaaaaaaa", "One again"),
        video("bbbbbbbbbbb", "Two"),
    ]}));
    assert_eq!(ids(&feed), ["aaaaaaaaaaa", "bbbbbbbbbbb"]);
}

#[test]
fn shelves_keep_their_place_and_the_rest_can_be_asked_for() {
    let short = json!({ "shortsLockupViewModel": {
        "onTap": { "innertubeCommand": { "reelWatchEndpoint": { "videoId": "sssssssssss" } } },
        "overlayMetadata": {
            "primaryText": { "content": "Quick" },
            "secondRow": { "metadataParts": [{ "text": { "content": "70K views · 6d ago" } }] },
        },
    }});
    let shelf = json!({ "gridShelfViewModel": {
        "header": { "gridShelfHeaderViewModel": { "title": { "content": "Shorts" } } },
        "contents": [short],
    }});
    let feed = list(&json!({ "contents": [
        video("aaaaaaaaaaa", "One"),
        shelf,
        video("bbbbbbbbbbb", "Two"),
        { "continuationItemRenderer": { "continuationEndpoint": { "continuationCommand": { "token": "MORE" } } } },
    ]}));
    let layouts: Vec<_> = feed.blocks.iter().map(|b| b.layout).collect();
    assert_eq!(layouts, [Layout::List, Layout::Shelf, Layout::List]);
    assert_eq!(feed.blocks[1].title.as_deref(), Some("Shorts"));
    let quick = &feed.blocks[1].items[0];
    assert_eq!(quick.views.as_deref(), Some("70K views"));
    assert_eq!(quick.age.as_deref(), Some("6d ago"));
    assert_eq!(feed.more.as_deref(), Some("MORE"));
}

#[test]
fn the_newest_layout_is_read_too() {
    let to_channel =
        json!({ "onTap": { "innertubeCommand": { "browseEndpoint": { "browseId": "UCbob" } } } });
    let feed = list(&json!({ "lockupViewModel": {
        "contentId": "ccccccccccc",
        "contentType": "LOCKUP_CONTENT_TYPE_VIDEO",
        "contentImage": { "thumbnailViewModel": {
            "image": { "sources": [{ "url": "https://i.ytimg.com/c.jpg", "width": 336 }] },
            "overlays": [{ "thumbnailBottomOverlayViewModel": {
                "progressBar": { "thumbnailOverlayProgressBarViewModel": { "startPercent": 62 } },
                "badges": [{ "thumbnailBadgeViewModel": { "text": "1:22:05", "badgeStyle": "THUMBNAIL_OVERLAY_BADGE_STYLE_DEFAULT" } }],
            }}],
        }},
        "metadata": { "lockupMetadataViewModel": {
            "title": { "content": "Three" },
            "image": { "decoratedAvatarViewModel": {
                "avatar": { "avatarViewModel": { "image": { "sources": [{ "url": "https://yt3.ggpht.com/a", "width": 68 }] } } },
                "rendererContext": { "commandContext": to_channel },
            }},
            "metadata": { "contentMetadataViewModel": { "metadataRows": [
                { "metadataParts": [{ "text": { "content": "Bob" } }] },
                { "metadataParts": [
                    { "text": { "content": "31M" }, "leadingIcon": { "name": "PLAY_ARROW_OUTLINED" } },
                    { "text": { "content": "7d ago" } },
                ]},
            ]}},
        }},
    }}));
    let item = &feed.blocks[0].items[0];
    assert_eq!(item.views.as_deref(), Some("31M views"));
    assert_eq!(item.age.as_deref(), Some("7d ago"));
    assert_eq!(item.length.as_deref(), Some("1:22:05"));
    assert_eq!(item.watched, Some(62));
    assert_eq!(item.channel.as_ref().unwrap().id.as_deref(), Some("UCbob"));
}

fn tile(id: &str, kind: &str) -> Value {
    let word = |text: &str| json!({ "lineItemRenderer": { "text": { "simpleText": text } } });
    json!({ "tileRenderer": {
        "contentId": id,
        "contentType": format!("TILE_CONTENT_TYPE_{kind}"),
        "header": { "tileHeaderRenderer": {
            "thumbnail": { "thumbnails": [{ "url": "https://i.ytimg.com/t.jpg", "width": 640 }] },
            "thumbnailOverlays": [
                { "thumbnailOverlayTimeStatusRenderer": { "text": { "simpleText": "4:05" }, "style": "DEFAULT" } },
                { "thumbnailOverlayResumePlaybackRenderer": { "percentDurationWatched": 37 } }
            ],
        }},
        "metadata": { "tileMetadataRenderer": {
            "title": { "simpleText": "Mine" },
            "lines": [
                { "lineRenderer": { "items": [word("Cy")] } },
                { "lineRenderer": { "items": [word("9K views"), word("•"), word("2 days ago")] } },
            ],
        }},
    }})
}

#[test]
fn the_pages_of_an_account_become_one_list() {
    let row = |items: Vec<Value>| json!({ "shelfRenderer": { "content": { "horizontalListRenderer": { "items": items } } } });
    let first = row(vec![
        tile("aaaaaaaaaaa", "VIDEO"),
        tile("sssssssssss", "SHORTS"),
    ]);
    let second = row(vec![
        tile("bbbbbbbbbbb", "VIDEO"),
        tile("ccccccccccc", "VIDEO"),
        tile("ddddddddddd", "VIDEO"),
        tile("eeeeeeeeeee", "VIDEO"),
        tile("fffffffffff", "VIDEO"),
        tile("ggggggggggg", "VIDEO"),
    ]);
    let feed = flat(list(&json!({ "contents": { "sectionListRenderer": {
        "contents": [first, second],
        "continuations": [{ "nextContinuationData": { "continuation": "NEXT" } }],
    }}})));
    let order = [
        "aaaaaaaaaaa",
        "bbbbbbbbbbb",
        "ccccccccccc",
        "ddddddddddd",
        "eeeeeeeeeee",
        "fffffffffff",
        "sssssssssss",
        "ggggggggggg",
    ];
    assert_eq!(ids(&feed), order);
    assert_eq!(feed.blocks[1].layout, Layout::Shelf);
    assert_eq!(feed.more.as_deref(), Some("NEXT"));
    let mine = &feed.blocks[0].items[0];
    assert_eq!(mine.channel.as_ref().unwrap().name, "Cy");
    assert_eq!(mine.views.as_deref(), Some("9K views"));
    assert_eq!(mine.age.as_deref(), Some("2 days ago"));
    assert_eq!(mine.length.as_deref(), Some("4:05"));
    // Goes on where another app stopped
    assert_eq!(mine.watched, Some(37));
}

#[test]
fn mixed_lists_take_turns_without_what_was_watched() {
    let of = |ids: &[&str]| list(&ids.iter().map(|id| video(id, "x")).collect());
    let one = of(&["aaaaaaaaaaa", "bbbbbbbbbbb"]);
    let two = of(&["aaaaaaaaaaa", "ccccccccccc", "wwwwwwwwwww"]);
    let mixed = mix(&[one, two], &["wwwwwwwwwww".to_owned()]);
    assert_eq!(ids(&mixed), ["aaaaaaaaaaa", "ccccccccccc", "bbbbbbbbbbb"]);
    assert!(mix(&[], &[]).blocks.is_empty());
    let longer = Feed::of(mixed.blocks[0].items.clone(), Some("next".into()));
    assert_eq!(mix(&[mixed, longer], &[]).more.as_deref(), Some("next"));
}

#[test]
fn a_video_page_has_its_parts() {
    let first = json!({ "videoPrimaryInfoRenderer": {
        "title": { "runs": [{ "text": "One" }] },
        "viewCount": { "videoViewCountRenderer": {
            "viewCount": { "simpleText": "1,234 views" },
            "shortViewCount": { "simpleText": "1.2K views" },
        }},
        "relativeDateText": { "simpleText": "2 days ago" },
        "videoActions": { "likeButtonViewModel": { "x": { "buttonViewModel": { "title": "20M" } } } },
    }});
    let second = json!({ "videoSecondaryInfoRenderer": {
        "owner": { "videoOwnerRenderer": {
            "title": { "runs": [{ "text": "Ann" }] },
            "navigationEndpoint": { "browseEndpoint": { "browseId": "UCann" } },
            "subscriberCountText": { "simpleText": "5K subscribers" },
        }},
        "attributedDescription": { "content": "Hello" },
    }});
    let comments = json!({ "itemSectionRenderer": {
        "sectionIdentifier": "comment-item-section",
        "contents": [
            { "continuationItemRenderer": { "continuationEndpoint": { "continuationCommand": { "token": "COMMENTS" } } } }
        ],
    }});
    let reply = json!({ "contents": { "twoColumnWatchNextResults": {
        "results": { "results": { "contents": [first, second, comments] } },
        "secondaryResults": { "results": [video("bbbbbbbbbbb", "Two")] },
    }}});
    let page = watch(&read(reply.to_string().as_bytes()).unwrap());
    assert_eq!(page.title.as_deref(), Some("One"));
    assert_eq!(page.views.as_deref(), Some("1.2K views"));
    assert_eq!(page.likes.as_deref(), Some("20M"));
    assert_eq!(page.description.as_deref(), Some("Hello"));
    assert_eq!(page.channel.unwrap().id.as_deref(), Some("UCann"));
    assert_eq!(page.comments.as_deref(), Some("COMMENTS"));
    assert_eq!(ids(&page.next), ["bbbbbbbbbbb"]);
    assert_eq!(page.next.more, None, "the comments are not more videos");
}

fn stream(itag: u64, mime: &str, height: u64, bitrate: u64) -> Value {
    json!({
        "itag": itag, "url": format!("https://video.example/{itag}"), "mimeType": mime,
        "bitrate": bitrate, "width": height * 16 / 9, "height": height, "fps": 30,
        "qualityLabel": format!("{height}p"),
        "initRange": { "start": "0", "end": "99" }, "indexRange": { "start": "100", "end": "151" },
        "contentLength": "100000",
    })
}

fn streams() -> Value {
    let avc = "video/mp4; codecs=\"avc1.64001f\"";
    let av1 = "video/mp4; codecs=\"av01.0.08M.08\"";
    let sound = "audio/mp4; codecs=\"mp4a.40.2\"";
    let mut dub = stream(140, sound, 0, 200_000);
    dub["audioTrack"] = json!({ "id": "fr.10", "audioIsDefault": true });
    let mut original = stream(141, sound, 0, 130_000);
    original["audioTrack"] = json!({ "id": "en.4", "audioIsDefault": false });
    json!({
        "playabilityStatus": { "status": "OK" },
        "videoDetails": { "title": "One", "author": "Ann", "lengthSeconds": "19" },
        "adPlacements": [{ "adPlacementRenderer": {} }],
        "streamingData": { "expiresInSeconds": "21540", "adaptiveFormats": [
            stream(136, avc, 720, 1_000_000),
            stream(137, avc, 1080, 2_000_000),
            stream(399, av1, 1080, 1_200_000),
            stream(248, "video/webm; codecs=\"vp9\"", 1440, 900_000),
            dub,
            original,
        ]},
    })
}

fn play(reply: &Value, av1: bool) -> Player {
    player(&read(reply.to_string().as_bytes()).unwrap(), av1, None)
}

#[test]
fn the_phone_gets_the_streams_it_can_decode() {
    let itags = |av1| -> Vec<u64> {
        let player = play(&streams(), av1);
        player.video.iter().map(|s| s.itag).collect()
    };
    assert_eq!(itags(false), [137, 136]);
    assert_eq!(itags(true), [399, 136]);
    let player = play(&streams(), false);
    assert_eq!(player.audio.unwrap().itag, 141, "the original, not the dub");
    assert_eq!((player.problem, player.seconds), (None, 19));
}

#[test]
fn a_refusal_is_told_in_youtubes_words() {
    let words = "Sign in to confirm you’re not a bot";
    let refused = json!({ "playabilityStatus": { "status": "LOGIN_REQUIRED", "reason": words } });
    let player = play(&refused, false);
    assert!(player.wants_sign_in);
    assert_eq!(player.problem.as_deref(), Some(words));

    let empty = json!({ "playabilityStatus": { "status": "OK" } });
    assert!(play(&empty, false).problem.is_some());
}

#[test]
fn addresses_cannot_break_a_playlist() {
    let mut reply = streams();
    let all = &mut reply["streamingData"]["adaptiveFormats"];
    all[0]["url"] = json!("https://video.example/\n#EXT-X-ENDLIST");
    all[1]["url"] = json!("http://video.example/not-safe");
    assert!(play(&reply, false).video.is_empty());
}

/// Two pieces, of 1000 bytes and 5 s and of 500 bytes and 2.5 s.
fn index() -> Vec<u8> {
    let mut sidx = Vec::new();
    for part in [56_u32, u32::from_be_bytes(*b"sidx"), 0, 1, 1000, 0, 0] {
        sidx.extend(part.to_be_bytes());
    }
    sidx.extend([0, 0, 0, 2]);
    for (size, length) in [(1000_u32, 5000_u32), (500, 2500)] {
        for part in [size, length, 0x9000_0000] {
            sidx.extend(part.to_be_bytes());
        }
    }
    sidx
}

#[test]
fn playlists_name_every_piece() {
    let player = play(&streams(), false);
    let list = hls::pieces(&player.video[0], &index()).unwrap();
    let expected = "\
#EXTM3U
#EXT-X-VERSION:7
#EXT-X-TARGETDURATION:5
#EXT-X-PLAYLIST-TYPE:VOD
#EXT-X-MAP:URI=\"https://video.example/137\",BYTERANGE=\"100@0\"
#EXTINF:5.000000,
#EXT-X-BYTERANGE:1000@152
https://video.example/137
#EXTINF:2.500000,
#EXT-X-BYTERANGE:500@1152
https://video.example/137
#EXT-X-ENDLIST
";
    assert_eq!(list, expected);
}

#[test]
fn a_broken_table_of_contents_gives_no_playlist() {
    let player = play(&streams(), false);
    let whole = index();
    for end in 0..whole.len() {
        let list = hls::pieces(&player.video[0], &whole[..end]);
        assert_eq!(list, None, "cut after {end} bytes");
    }
}

#[test]
fn the_first_playlist_starts_with_a_small_picture_and_has_all_of_them() {
    let player = play(&streams(), false);
    let all = hls::master(&player, &Wish::default()).unwrap();
    let place = |itag: u64| all.find(&format!("rusttube://stream/{itag}.m3u8"));
    // There is no 480p here, so the smallest comes first
    assert!(place(136) < place(137) && place(141).is_some());
    let mut more = play(&streams(), false);
    let mut stream = more.video[0].clone();
    (stream.itag, stream.height) = (135, 480);
    let mut smaller = stream.clone();
    (smaller.itag, smaller.height) = (134, 360);
    more.video.extend([stream, smaller]);
    let all = hls::master(&more, &Wish::default()).unwrap();
    let place = |itag: u64| all.find(&format!("rusttube://stream/{itag}.m3u8"));
    assert!([136, 137, 134].iter().all(|i| place(135) < place(*i)));
    let only = |size: u64| {
        let only = Some(size);
        hls::master(
            &player,
            &Wish {
                only,
                ..Wish::default()
            },
        )
        .unwrap()
    };
    assert!(only(720).contains("136.m3u8") && !only(720).contains("137.m3u8"));
    assert!(only(1080).contains("137.m3u8") && !only(1080).contains("136.m3u8"));
    // Better a picture that is too large than none
    assert!(only(100).contains("136.m3u8"));
}

#[test]
fn the_app_can_say_which_quality_comes_first() {
    let player = play(&streams(), false);
    let first = |size: u64| {
        let first = Some(size);
        let all = hls::master(
            &player,
            &Wish {
                first,
                ..Wish::default()
            },
        )
        .unwrap();
        all.find("137.m3u8") < all.find("136.m3u8")
    };
    assert!(first(1080) && !first(720));
}

#[test]
fn a_tall_video_is_measured_by_its_width() {
    let mut player = play(&streams(), false);
    for stream in &mut player.video {
        (stream.width, stream.height) = (stream.height, stream.width.max(stream.height * 16 / 9));
    }
    assert!(
        player
            .video
            .iter()
            .any(|s| s.height == 1920 && s.size() == 1080)
    );
    let only = Some(1080);
    let small = hls::master(
        &player,
        &Wish {
            only,
            ..Wish::default()
        },
    )
    .unwrap();
    assert!(small.contains("RESOLUTION=1080x1920"));
}

#[test]
fn a_subscribed_channel_has_its_picture() {
    let feed = list(&tile("UCsomeone", "CHANNEL"));
    let channel = feed.blocks[0].items[0].channel.as_ref().unwrap();
    assert_eq!(channel.name, "Mine");
    assert_eq!(channel.id.as_deref(), Some("UCsomeone"));
    assert_eq!(channel.avatar.as_deref(), Some("https://i.ytimg.com/t.jpg"));
}

/// The newer pages for televisions have everything in one line, no picture of the channel
/// and a small one of the video.
#[test]
fn a_tile_with_everything_in_one_line() {
    let word = |text: &str| json!({ "lineItemRenderer": { "text": { "simpleText": text } } });
    let mut tile = tile("aaaaaaaaaaa", "VIDEO");
    tile["tileRenderer"]["metadata"]["tileMetadataRenderer"]["lines"] = json!([
        { "lineRenderer": { "items": [
            { "lineItemRenderer": { "text": { "runs": [{
                "text": "Cy ", "navigationEndpoint": { "browseEndpoint": { "browseId": "UCcy" } },
            }] } } },
            word("   "),
            { "lineItemRenderer": { "icon": { "iconType": "PLAY_ARROW_OUTLINED" } } },
            word("38K"),
            word("   "),
            word("21h ago"),
        ] } },
        { "lineRenderer": { "items": [
            { "lineItemRenderer": { "badge": { "metadataBadgeRenderer": { "label": "New" } } } },
        ] } },
    ]);
    let feed = list(&tile);
    let item = &feed.blocks[0].items[0];
    let channel = item.channel.as_ref().unwrap();
    assert_eq!(channel.name, "Cy");
    assert_eq!(channel.id.as_deref(), Some("UCcy"));
    assert_eq!(item.views.as_deref(), Some("38K views"));
    assert_eq!(item.age.as_deref(), Some("21h ago"));
}

/// What YouTube answers when only the picture of a channel is asked for.
#[test]
fn a_logo_is_found_in_both_answers() {
    let picture = |size: u32| json!({ "url": format!("https://yt3.ggpht.com/ab_c=s{size}-c-k-no-rj"), "width": size });
    let channel = json!({ "metadata": { "channelMetadataRenderer": { "avatar": { "thumbnails": [picture(900)] } } } });
    let owner = json!({ "videoOwnerRenderer": { "thumbnail": { "thumbnails": [picture(48), picture(88)] } } });
    let video = json!({ "contents": { "twoColumnWatchNextResults": { "results": { "results": {
        "contents": [{}, {}, { "videoSecondaryInfoRenderer": { "owner": owner } }, {}],
    } } } } });
    for reply in [channel, video] {
        let reply = reply.to_string();
        // SAFETY: the text lives longer than the call.
        let answer = unsafe { rusttube_core::rt_logo(reply.as_ptr(), reply.len()) };
        assert!(!answer.data.is_null());
        // SAFETY: the core made it, and gets it back.
        let text = unsafe { std::slice::from_raw_parts(answer.data, answer.len) }.to_vec();
        unsafe { rusttube_core::rt_free(answer) };
        assert_eq!(text, b"https://yt3.ggpht.com/ab_c=s176-c-k-no-rj");
    }
}

#[test]
fn shorts_follow_each_other_without_ads() {
    let entry = |id: &str| json!({ "command": { "reelWatchEndpoint": { "videoId": id } } });
    let mut ad = entry("bbbbbbbbbbb");
    ad["command"]["reelWatchEndpoint"]["adClientParams"] = json!({ "isAd": true });
    let reply = json!({ "entries": [entry("aaaaaaaaaaa"), ad, entry("ccccccccccc")], "continuation": "NEXT" });
    let feed = rusttube_core::feed::sequence(
        &rusttube_core::json::read(reply.to_string().as_bytes()).unwrap(),
    );
    assert_eq!(ids(&feed), ["aaaaaaaaaaa", "ccccccccccc"]);
    assert_eq!(feed.more.as_deref(), Some("NEXT"));
}

#[test]
fn a_video_speaks_its_own_language() {
    let sound = |id: &str, name: &str, kind: &str, usual: bool| {
        let mut s = stream(140, "audio/mp4; codecs=\"mp4a.40.2\"", 0, 130_000);
        s["url"] = json!(format!(
            "https://video.example/140?xtags=acont%3D{kind}%3Alang%3Dx"
        ));
        s["audioTrack"] = json!({ "id": id, "displayName": name, "audioIsDefault": usual });
        s
    };
    let speaks = |sounds: Vec<Value>, wish: Option<&str>| {
        let mut reply = streams();
        let video = reply["streamingData"]["adaptiveFormats"][0].clone();
        reply["streamingData"]["adaptiveFormats"] = json!([vec![video], sounds].concat());
        let player = player(&read(reply.to_string().as_bytes()).unwrap(), false, wish);
        player.voice.unwrap().id
    };
    let dub = || sound("en-US.10", "English (US)", "dubbed-auto", true);
    // YouTube calls the English dub "default". Any one sign of the original is enough.
    assert_eq!(
        speaks(vec![dub(), sound("fr.4", "French", "", false)], None),
        "fr.4"
    );
    assert_eq!(
        speaks(
            vec![dub(), sound("fr.9", "French", "original", false)],
            None
        ),
        "fr.9"
    );
    assert_eq!(
        speaks(
            vec![dub(), sound("fr.9", "French original", "", false)],
            None
        ),
        "fr.9"
    );
    assert_eq!(
        speaks(vec![dub(), sound("fr.9", "French", "", false)], None),
        "fr.9"
    );
    // A wish counts, but only if the video has it
    let both = || vec![sound("fr.4", "French", "original", false), dub()];
    assert_eq!(speaks(both(), Some("en")), "en-US.10");
    assert_eq!(speaks(both(), Some("en-US.10")), "en-US.10");
    assert_eq!(speaks(both(), Some("de")), "fr.4");
}

/// A television's page with what is "most relevant" on top, in French, and then the rest of
/// it. Android leaves out what is false, so the videos that wait come back shorter.
#[test]
fn subscriptions_come_with_the_newest_first() {
    let tile = |id: &str, age: &str| {
        serde_json::json!({ "tileRenderer": {
            "contentId": id, "contentType": "TILE_CONTENT_TYPE_VIDEO",
            "metadata": { "tileMetadataRenderer": {
                "title": { "simpleText": id },
                "lines": [
                    { "lineRenderer": { "items": [{ "lineItemRenderer": { "text": { "simpleText": "Channel" } } }] } },
                    { "lineRenderer": { "items": [
                        { "lineItemRenderer": { "text": { "simpleText": "12 k vues" } } },
                        { "lineItemRenderer": { "text": { "simpleText": "•" } } },
                        { "lineItemRenderer": { "text": { "simpleText": age } } },
                    ] } },
                ],
            } },
        } })
    };
    let ask = |held: serde_json::Value, reply: serde_json::Value| -> serde_json::Value {
        let input = format!("{}\n{reply}", serde_json::json!({ "held": held }));
        // SAFETY: `input` lives until the call is over, and the answer is given back once.
        unsafe {
            let bytes = rusttube_core::rt_newest(input.as_ptr(), input.len());
            let answer = serde_json::from_slice(std::slice::from_raw_parts(bytes.data, bytes.len));
            rusttube_core::rt_free(bytes);
            answer.unwrap()
        }
    };
    let ids = |feed: &serde_json::Value| -> Vec<String> {
        let blocks = feed["blocks"].as_array().unwrap().iter();
        blocks
            .flat_map(|b| b["items"].as_array().unwrap())
            .map(|i| i["id"].as_str().unwrap().to_owned())
            .collect()
    };
    let first = serde_json::json!({ "contents": [
        { "shelfRenderer": { "content": [tile("relevant_01", "il y a 3 semaines"), tile("relevant_02", "il y a 1 jour")] } },
        { "shelfRenderer": { "content": [tile("hour_two_02", "il y a 2 heures"), tile("hour_one_01", "il y a 1 heure"), tile("hour_ten_10", "il y a 10 heures")] } },
        { "nextContinuationData": { "continuation": "next" } },
    ] });
    let one = ask(serde_json::json!([]), first);
    assert_eq!(
        ids(&one["feed"]),
        ["hour_one_01", "hour_two_02", "hour_ten_10"]
    );
    assert_eq!(one["feed"]["more"], "next");
    let mut held = one["held"].clone();
    for item in held.as_array_mut().unwrap() {
        let item = item.as_object_mut().unwrap();
        item.retain(|_, value| !value.is_null() && value != false);
    }
    let two = ask(
        held,
        serde_json::json!({ "contents": [tile("two_days_02", "il y a 2 jours")] }),
    );
    assert_eq!(
        ids(&two["feed"]),
        ["relevant_02", "two_days_02", "relevant_01"]
    );
    assert_eq!(two["held"].as_array().unwrap().len(), 0);
}
