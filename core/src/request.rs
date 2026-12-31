//! What to ask YouTube, and how. The bytes themselves are carried by the
//! phone's own network code, which keeps connections warm and knows about VPNs.

use crate::feed::{is_id, is_video_id};
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use std::collections::BTreeMap;

#[derive(Debug, Deserialize)]
#[serde(tag = "ask", rename_all = "lowercase")]
pub enum Ask {
    Search {
        query: String,
        /// YouTube's code for a filter.
        filter: Option<String>,
    },
    /// The rest of a search.
    SearchMore {
        token: String,
    },
    Suggest {
        query: String,
    },
    Browse {
        id: String,
        params: Option<String>,
    },
    BrowseMore {
        token: String,
    },
    /// Everything on the page around a video.
    Watch {
        video: String,
    },
    WatchMore {
        token: String,
    },
    /// The streams of a video.
    Player {
        video: String,
        visitor: Option<String>,
    },
    /// Only the picture of a channel, for [`crate::feed::logo`]. Where the channel has no id,
    /// one of its videos does as well.
    Logo {
        channel: Option<String>,
        video: Option<String>,
    },
    /// The front page, for [`crate::account::stamp`] and [`visitor`].
    Front,
    /// Shorts to swipe through: the next part, those after a video, or a first one.
    /// With an account they are the person's own.
    Shorts {
        token: Option<String>,
        video: Option<String>,
    },

    // From here on only with an account
    /// Recommendations, subscriptions, history or playlists.
    Mine {
        page: Page,
    },
    MineMore {
        token: String,
    },
    /// A playlist that only the person can see, like "Watch later".
    MineList {
        id: String,
    },
    /// Where to report that a video was watched, for the history.
    History {
        video: String,
        stamp: u64,
    },
    Like {
        video: String,
        like: Like,
    },
    Subscribe {
        channel: String,
        on: bool,
    },
    /// A new visitor code, and nothing else.
    Visitor,
    /// The playlists a video can be saved in, see [`crate::saves`].
    Saves {
        video: String,
    },
    /// Puts a video into a playlist or takes it out.
    Save {
        video: String,
        id: String,
        on: bool,
    },
    /// Writes below a video.
    Comment {
        video: String,
        text: String,
    },
    /// Whether the account likes a video and is subscribed to its channel, see
    /// [`crate::standing`]. Without the video only the channel is named.
    Standing {
        video: Option<String>,
        channel: Option<String>,
    },

    // Signing in, see [`crate::account`]
    Television,
    Script {
        url: String,
    },
    Code {
        app: String,
        device: String,
    },
    Key {
        app: String,
        secret: String,
        code: String,
    },
    Refresh {
        app: String,
        secret: String,
        refresh: String,
    },
    /// Takes the key back at Google.
    Revoke {
        refresh: String,
    },
}

#[derive(Debug, Clone, Copy, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Page {
    Home,
    Subscriptions,
    Channels,
    History,
    Library,
    Playlists,
}

#[derive(Debug, Clone, Copy, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Like {
    Like,
    Dislike,
    None,
}

/// Language and country, so titles and results fit the person.
#[derive(Debug, Deserialize)]
pub struct Place {
    #[serde(deserialize_with = "youtubes_language")]
    pub language: String,
    #[serde(deserialize_with = "youtubes_country")]
    pub country: String,
}

/// The countries YouTube has. For every other one it answers "Something went wrong", with an
/// empty list.
const COUNTRIES: &str = "AE AM AR AT AU AZ BA BD BE BG BH BO BR BY CA CH CL CO CR CY CZ DE DK DO \
    DZ EC EE EG ES FI FR GB GE GH GR GT HK HN HR HU ID IE IL IN IQ IS IT JM JO JP KE KH KR KW KZ \
    LA LB LI LK LT LU LV LY MA MD ME MK MT MX MY NG NI NL NO NP NZ OM PA PE PG PH PK PL PR PT PY \
    QA RO RS RU SA SE SG SI SK SN SV TH TN TR TW TZ UA UG US UY VE VN YE ZA ZW";

/// Any other country is asked for as the United States, wherever someone really is.
fn youtubes_country<'a, D: serde::Deserializer<'a>>(from: D) -> Result<String, D::Error> {
    let country = String::deserialize(from)?;
    Ok(if COUNTRIES.split(' ').any(|known| known == country) {
        country
    } else {
        "US".to_owned()
    })
}

/// The languages YouTube has. "he" and "iw" are the same one.
const LANGUAGES: &str = "af am ar as az be bg bn bs ca cs da de el en es et eu fa fi fil fr gl gu \
    he hi hr hu hy id is it iw ja ka kk km kn ko ky lo lt lv mk ml mn mr ms my ne nl no or pa pl pt \
    ro ru si sk sl sq sr sv sw ta te th tr uk ur uz vi zh-CN zh-TW zu";

/// YouTube refuses everything asked for in plain "zh": it wants to know which Chinese. Some
/// languages have another name there, and what it doesn't know at all is asked for in English.
fn youtubes_language<'a, D: serde::Deserializer<'a>>(from: D) -> Result<String, D::Error> {
    let language = String::deserialize(from)?;
    let name = match language.as_str() {
        "zh" => "zh-CN",
        "nb" | "nn" => "no",
        "tl" => "fil",
        "in" => "id",
        other => other,
    };
    let known = LANGUAGES.split(' ').any(|known| known == name);
    Ok(if known { name } else { "en" }.to_owned())
}

#[derive(Debug, PartialEq, Serialize)]
pub struct Request {
    pub url: String,
    pub headers: BTreeMap<&'static str, String>,
    /// Nothing here means a plain GET.
    pub body: Option<String>,
}

const API: &str = "https://www.youtube.com/youtubei/v1/";
const DESKTOP: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36";
const TELEVISION: &str = "Mozilla/5.0 (Web0S; Linux/SmartTV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/85.0.4183.93/7.1 Safari/537.36 WebAppManager";
/// The agent that belongs to [`player_client`]. The video servers want to see
/// the same one again.
pub const PLAYER_AGENT: &str = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15";

const WEB_VERSION: &str = "2.20260206.01.00";
const TV_VERSION: &str = "7.20260311.12.00";
const PLAYER_VERSION: &str = "1.02";

fn web_client(place: &Place) -> Value {
    json!({
        "clientName": "WEB", "clientVersion": WEB_VERSION,
        "hl": place.language, "gl": place.country,
    })
}

/// YouTube's app for televisions, the only one that takes the key we get.
fn tv_client(place: &Place) -> Value {
    json!({
        "clientName": "TVHTML5", "clientVersion": TV_VERSION, "platform": "TV",
        "hl": place.language, "gl": place.country,
    })
}

/// Apple's headset. Its replies carry streams that Apple's player can read, and
/// it is the one Opaline and YTKACE found to play without an account.
fn player_client(place: &Place) -> Value {
    json!({
        "clientName": "VISIONOS", "clientVersion": PLAYER_VERSION,
        "hl": place.language, "gl": place.country, "timeZone": "UTC", "utcOffsetMinutes": 0,
        "deviceMake": "Apple", "deviceModel": "RealityDevice17,1",
        "osName": "visionOS", "osVersion": "26.5.23O471", "userAgent": PLAYER_AGENT,
    })
}

/// `key` is the account's. It is added to requests about the account and to no
/// others: searching and playing work without telling YouTube who it is.
pub fn request(ask: &Ask, place: &Place, key: Option<&str>) -> Option<Request> {
    let web = |path: &str, extra: Value| {
        let client = web_client(place);
        Some(post(path, client, extra, DESKTOP, "1", WEB_VERSION))
    };
    let mine = |path: &str, extra: Value| {
        let client = tv_client(place);
        let mut request = post(path, client, extra, TELEVISION, "7", TV_VERSION);
        let key = format!("Bearer {}", key?);
        request.headers.insert("Authorization", key);
        Some(request)
    };
    match ask {
        Ask::Search { query, filter } => web("search", json!({ "query": query, "params": filter })),
        Ask::SearchMore { token } => web("search", json!({ "continuation": token })),
        Ask::Suggest { query } => Some(Request {
            url: format!(
                "https://suggestqueries-clients6.youtube.com/complete/search?client=youtube&ds=yt&hl={}&gl={}&q={}",
                escaped(&place.language),
                escaped(&place.country),
                escaped(query)
            ),
            headers: BTreeMap::from([("User-Agent", DESKTOP.to_owned())]),
            body: None,
        }),
        Ask::Browse { id, params } if is_id(id) => {
            web("browse", json!({ "browseId": id, "params": params }))
        }
        Ask::BrowseMore { token } => web("browse", json!({ "continuation": token })),
        Ask::Watch { video } if is_video_id(video) => web(
            "next",
            json!({ "videoId": video, "contentCheckOk": true, "racyCheckOk": true }),
        ),
        Ask::WatchMore { token } => web("next", json!({ "continuation": token })),
        Ask::Player { video, visitor } if is_video_id(video) => {
            let extra = json!({ "videoId": video, "contentCheckOk": true, "racyCheckOk": true });
            let client = player_client(place);
            let mut request = post("player", client, extra, PLAYER_AGENT, "101", PLAYER_VERSION);
            // Only what is read: the rest is about ads and YouTube's own buttons.
            request
                .url
                .push_str("&fields=playabilityStatus,videoDetails,captions,streamingData");
            if let Some(visitor) = visitor {
                request.headers.insert("X-Goog-Visitor-Id", visitor.clone());
            }
            Some(request)
        }
        Ask::Logo { channel, video } => {
            let (mut request, fields) = match (channel, video) {
                (Some(id), _) if is_id(id) => (
                    web("browse", json!({ "browseId": id }))?,
                    "metadata/channelMetadataRenderer/avatar",
                ),
                (None, Some(id)) if is_video_id(id) => (
                    web("next", json!({ "videoId": id }))?,
                    "contents/twoColumnWatchNextResults/results/results/contents/videoSecondaryInfoRenderer/owner/videoOwnerRenderer/thumbnail",
                ),
                _ => return None,
            };
            // The whole page is a thousand times as much.
            request.url.push_str("&fields=");
            request.url.push_str(fields);
            Some(request)
        }
        Ask::Visitor => web("visitor_id", json!({})),
        Ask::Front => Some(page("https://www.youtube.com/", DESKTOP)),
        Ask::Shorts { token, video } => {
            let start = match (token, video) {
                (Some(token), _) => token.clone(),
                // YouTube's own way to write "after this video"
                (None, Some(video)) if is_video_id(video) => {
                    base64(&[&[0x0A, video.len() as u8], video.as_bytes()].concat())
                }
                (None, Some(_)) => return None,
                (None, None) => base64(&[0x10, 0x01]),
            };
            let extra = json!({ "sequenceParams": start });
            if key.is_some() {
                mine("reel/reel_watch_sequence", extra)
            } else {
                web("reel/reel_watch_sequence", extra)
            }
        }

        Ask::Mine { page } => {
            let id = match page {
                Page::Home => "FEwhat_to_watch",
                Page::Subscriptions => "FEsubscriptions",
                Page::Channels => "FEchannels",
                Page::History => "FEhistory",
                Page::Library => "FEmy_youtube",
                Page::Playlists => "FEplaylist_aggregation",
            };
            mine("browse", json!({ "browseId": id }))
        }
        Ask::MineMore { token } => mine("browse", json!({ "continuation": token })),
        Ask::MineList { id } if is_id(id) => {
            mine("browse", json!({ "browseId": format!("VL{id}") }))
        }
        Ask::History { video, stamp } if is_video_id(video) => mine(
            "player",
            json!({
                "videoId": video, "contentCheckOk": true, "racyCheckOk": true,
                "playbackContext": { "contentPlaybackContext": { "signatureTimestamp": stamp } },
            }),
        ),
        Ask::Like { video, like } if is_video_id(video) => {
            let path = match like {
                Like::Like => "like/like",
                Like::Dislike => "like/dislike",
                Like::None => "like/removelike",
            };
            mine(path, json!({ "target": { "videoId": video } }))
        }
        Ask::Subscribe { channel, on } if is_id(channel) => {
            let path = if *on {
                "subscription/subscribe"
            } else {
                "subscription/unsubscribe"
            };
            mine(path, json!({ "channelIds": [channel] }))
        }

        Ask::Saves { video } if is_video_id(video) => mine(
            "playlist/get_add_to_playlist",
            json!({ "videoIds": [video] }),
        ),
        Ask::Save { video, id, on } if is_video_id(video) && is_id(id) => {
            let action = if *on {
                json!({ "action": "ACTION_ADD_VIDEO", "addedVideoId": video })
            } else {
                json!({ "action": "ACTION_REMOVE_VIDEO_BY_VIDEO_ID", "removedVideoId": video })
            };
            let change = json!({ "playlistId": id, "actions": [action] });
            mine("browse/edit_playlist", change)
        }
        Ask::Comment { video, text } if is_video_id(video) && !text.trim().is_empty() => {
            // Which video, as YouTube's own page writes it
            let start = [0x12, video.len() as u8];
            let place = [&start[..], video.as_bytes(), &[0x2A, 0, 0x50, 7]].concat();
            let params = escaped(&base64(&place));
            mine(
                "comment/create_comment",
                json!({ "commentText": text.trim(), "createCommentParams": params }),
            )
        }

        Ask::Standing {
            video: Some(video), ..
        } if is_video_id(video) => mine("next", json!({ "videoId": video })),
        Ask::Standing {
            video: None,
            channel: Some(channel),
        } if is_id(channel) => mine("browse", json!({ "browseId": channel })),

        Ask::Television => {
            let agent = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version";
            Some(page("https://www.youtube.com/tv", agent))
        }
        Ask::Script { url } if url.starts_with("https://www.youtube.com/") => {
            Some(page(url, DESKTOP))
        }
        Ask::Code { app, device } => google(
            "device/code",
            json!({
                "client_id": app, "device_id": device, "device_model": "ytlr::",
                "scope": "http://gdata.youtube.com https://www.googleapis.com/auth/youtube-paid-content",
            }),
        ),
        Ask::Key { app, secret, code } => google(
            "token",
            json!({
                "client_id": app, "client_secret": secret, "code": code,
                "grant_type": "http://oauth.net/grant_type/device/1.0",
            }),
        ),
        Ask::Refresh {
            app,
            secret,
            refresh,
        } => google(
            "token",
            json!({
                "client_id": app, "client_secret": secret, "refresh_token": refresh,
                "grant_type": "refresh_token",
            }),
        ),
        Ask::Revoke { refresh } => Some(Request {
            url: "https://oauth2.googleapis.com/revoke".to_owned(),
            headers: BTreeMap::from([(
                "Content-Type",
                "application/x-www-form-urlencoded".to_owned(),
            )]),
            body: Some(format!("token={}", escaped(refresh))),
        }),

        // Something that is no id was given as one.
        Ask::Browse { .. }
        | Ask::Watch { .. }
        | Ask::Player { .. }
        | Ask::MineList { .. }
        | Ask::History { .. }
        | Ask::Like { .. }
        | Ask::Subscribe { .. }
        | Ask::Saves { .. }
        | Ask::Save { .. }
        | Ask::Comment { .. }
        | Ask::Standing { .. }
        | Ask::Script { .. } => None,
    }
}

fn post(
    path: &str,
    client: Value,
    extra: Value,
    agent: &str,
    number: &str,
    version: &str,
) -> Request {
    let mut body = json!({ "context": { "client": client } });
    if let (Value::Object(body), Value::Object(extra)) = (&mut body, extra) {
        body.extend(extra.into_iter().filter(|(_, v)| !v.is_null()));
    }
    Request {
        url: format!("{API}{path}?prettyPrint=false"),
        headers: BTreeMap::from([
            ("Content-Type", "application/json".to_owned()),
            ("User-Agent", agent.to_owned()),
            ("X-Youtube-Client-Name", number.to_owned()),
            ("X-Youtube-Client-Version", version.to_owned()),
        ]),
        body: Some(body.to_string()),
    }
}

fn page(url: &str, agent: &str) -> Request {
    Request {
        url: url.to_owned(),
        headers: BTreeMap::from([
            ("User-Agent", agent.to_owned()),
            ("Accept-Language", "en-US".to_owned()),
        ]),
        body: None,
    }
}

fn google(path: &str, body: Value) -> Option<Request> {
    Some(Request {
        url: format!("https://www.youtube.com/o/oauth2/{path}"),
        headers: BTreeMap::from([("Content-Type", "application/json".to_owned())]),
        body: Some(body.to_string()),
    })
}

fn base64(bytes: &[u8]) -> String {
    const LETTERS: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let mut out = String::new();
    for part in bytes.chunks(3) {
        let all = part
            .iter()
            .chain(&[0, 0])
            .take(3)
            .fold(0usize, |all, b| all << 8 | usize::from(*b));
        for place in 0..4 {
            if place <= part.len() {
                out.push(char::from(LETTERS[all >> (18 - 6 * place) & 63]));
            } else {
                out.push('=');
            }
        }
    }
    out
}

/// Makes text safe inside an address.
pub fn escaped(text: &str) -> String {
    use std::fmt::Write;
    text.bytes().fold(String::new(), |mut out, b| {
        if b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_' | b'.' | b'~') {
            out.push(char::from(b));
        } else {
            let _ = write!(out, "%{b:02X}");
        }
        out
    })
}

/// `window.google.ac.h(["rust",[["rust programming",0,[512]],["rust game",0]],…])`. For other
/// askers it was only the list, with the words directly in it.
pub fn suggestions(reply: &[u8]) -> Vec<String> {
    // The server answers in Latin-1 for some languages.
    let latin: String;
    let reply = if std::str::from_utf8(reply).is_ok() {
        reply
    } else {
        latin = reply.iter().map(|b| char::from(*b)).collect();
        latin.as_bytes()
    };
    let ends = |b: u8| reply.iter().rposition(|c| *c == b);
    let (Some(start), Some(end)) = (reply.iter().position(|c| *c == b'['), ends(b']')) else {
        return Vec::new();
    };
    let Some(json) = crate::json::read(&reply[start..end.max(start) + 1]) else {
        return Vec::new();
    };
    json.list_at("1")
        .iter()
        .filter_map(|s| s.text().or_else(|| s.text_at("0")).map(str::to_owned))
        .collect()
}

/// YouTube gives every visitor a code and expects to see it again.
pub fn visitor(reply: &[u8]) -> Option<String> {
    let page = String::from_utf8_lossy(reply);
    let start = ["\"visitorData\":\"", "\"VISITOR_DATA\":\""]
        .into_iter()
        .find_map(|key| page.find(key).map(|at| at + key.len()))?;
    let code = page[start..].split('"').next()?;
    (!code.is_empty() && code.len() < 1000).then(|| code.to_owned())
}

/// Two short reports let a video appear in the history and count for the
/// recommendations: one when it starts, one with how far it got. They are the
/// only reports the app ever sends, and only with an account.
/// `play` is a fresh code for each time a video is played, `from` where the part
/// begins that was watched since the last report.
pub fn report(address: &str, play: &str, from: f64, seconds: f64, started: bool) -> Option<String> {
    let mark = if address.contains('?') { '&' } else { '?' };
    let at = format!("{:.3}", seconds.max(0.0));
    let span = if started {
        String::new()
    } else {
        // Every report counts as the last one. SmartTube found out that YouTube
        // otherwise forgets the place, and other apps start from the beginning.
        let from = from.clamp(0.0, seconds.max(0.0));
        format!("&st={from:.3}&et={at}&final=1")
    };
    is_id(play).then(|| format!("{address}{mark}ver=2&cpn={play}&cmt={at}&el=detailpage{span}"))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn youtube_is_only_asked_for_places_it_knows() {
        let place = |language: &str, country: &str| {
            let place = format!(r#"{{"language":"{language}","country":"{country}"}}"#);
            let place = serde_json::from_str::<Place>(&place).unwrap();
            (place.language, place.country)
        };
        let pair = |a: &str, b: &str| (a.to_owned(), b.to_owned());
        assert_eq!(place("zh", "CN"), pair("zh-CN", "US"));
        assert_eq!(place("zh-TW", "TW"), pair("zh-TW", "TW"));
        assert_eq!(place("fr", "CA"), pair("fr", "CA"));
        assert_eq!(place("fa", "IR"), pair("fa", "US"));
        assert_eq!(place("ht", "HT"), pair("en", "US"));
        assert_eq!(place("fr", "CI"), pair("fr", "US"));
        assert_eq!(place("es", "419"), pair("es", "US"));
        assert_eq!(place("nb", "NO"), pair("no", "NO"));
    }

    const VIDEO: &str = "jNQXAC9IVRw";

    fn ask(ask: &str, key: Option<&str>) -> Option<Request> {
        let place = Place {
            language: "en".into(),
            country: "CA".into(),
        };
        request(&serde_json::from_str(ask).unwrap(), &place, key)
    }

    #[test]
    fn the_account_is_only_named_where_it_is_needed() {
        let without = [
            r#"{"ask":"search","query":"cats"}"#.to_owned(),
            r#"{"ask":"suggest","query":"cats"}"#.to_owned(),
            r#"{"ask":"front"}"#.to_owned(),
            format!(r#"{{"ask":"watch","video":"{VIDEO}"}}"#),
            format!(r#"{{"ask":"player","video":"{VIDEO}"}}"#),
        ];
        for question in without {
            let request = ask(&question, Some("SECRET")).unwrap();
            assert!(!format!("{request:?}").contains("SECRET"), "{question}");
        }
        for question in [
            r#"{"ask":"mine","page":"home"}"#.to_owned(),
            r#"{"ask":"mine","page":"playlists"}"#.to_owned(),
            r#"{"ask":"minelist","id":"WL"}"#.to_owned(),
            format!(r#"{{"ask":"like","video":"{VIDEO}","like":"like"}}"#),
            format!(r#"{{"ask":"standing","video":"{VIDEO}"}}"#),
        ] {
            let request = ask(&question, Some("SECRET")).unwrap();
            assert_eq!(request.headers["Authorization"], "Bearer SECRET");
            assert!(request.url.starts_with("https://www.youtube.com/"));
            assert_eq!(ask(&question, None), None, "nothing to ask without a key");
        }
    }

    #[test]
    fn a_logo_is_asked_for_alone_and_without_the_account() {
        for (question, path) in [
            (r#"{"ask":"logo","channel":"UCbob"}"#, "/browse?"),
            (r#"{"ask":"logo","video":"jNQXAC9IVRw"}"#, "/next?"),
        ] {
            let request = ask(question, Some("SECRET")).unwrap();
            assert!(request.url.contains(path) && request.url.contains("&fields="));
            assert!(!format!("{request:?}").contains("SECRET"));
        }
        assert_eq!(ask(r#"{"ask":"logo"}"#, None), None);
        assert_eq!(ask(r#"{"ask":"logo","channel":"a/b"}"#, None), None);
    }

    #[test]
    fn only_ids_get_into_a_request() {
        for bad in ["", "short", "jNQXAC9IVR/", "jNQXAC9IVRw&x=1"] {
            let question = format!(r#"{{"ask":"player","video":"{bad}"}}"#);
            assert_eq!(ask(&question, None), None, "{bad}");
        }
        let strange = r#"{"ask":"script","url":"https://example.org/a.js"}"#;
        assert_eq!(ask(strange, None), None);
    }

    #[test]
    fn words_are_safe_in_an_address() {
        let request = ask(r#"{"ask":"suggest","query":"a b&c=é"}"#, None).unwrap();
        assert!(request.url.ends_with("&q=a%20b%26c%3D%C3%A9"));
        assert_eq!(request.body, None);
    }

    #[test]
    fn empty_filters_are_left_out() {
        let request = ask(r#"{"ask":"search","query":"cats"}"#, None).unwrap();
        let body: Value = serde_json::from_str(&request.body.unwrap()).unwrap();
        assert_eq!(body["query"], "cats");
        assert_eq!(body["context"]["client"]["gl"], "CA");
        assert!(body.get("params").is_none());
    }

    #[test]
    fn suggestions_in_both_encodings() {
        assert_eq!(
            suggestions(br#"["r",["rust","ruby"],[]]"#),
            ["rust", "ruby"]
        );
        assert_eq!(suggestions(b"[\"caf\",[\"caf\xe9\"]]"), ["café"]);
        // What YouTube's own page gets
        let own = br#"window.google.ac.h(["cat",[["cat tv",0,[512,433]],["cat\u0027s eye",0]],{"q":"x"}])"#;
        assert_eq!(suggestions(own), ["cat tv", "cat's eye"]);
        assert!(suggestions(b"<html>").is_empty());
    }

    #[test]
    fn the_visitor_code_is_found() {
        let page = br#"x"VISITOR_DATA":"Cgt%3D"y"#;
        assert_eq!(visitor(page).as_deref(), Some("Cgt%3D"));
        assert_eq!(visitor(b"nothing"), None);
    }

    #[test]
    fn a_comment_needs_an_account_and_words() {
        let wish = r#"{"ask":"comment","video":"jNQXAC9IVRw","text":" Nice elephants "}"#;
        assert!(ask(wish, None).is_none());
        let body = ask(wish, Some("k")).unwrap().body.unwrap();
        assert!(body.contains(r#""commentText":"Nice elephants""#));
        assert!(body.contains(r#""createCommentParams":"EgtqTlFYQUM5SVZSdyoAUAc%3D""#));
        let empty = r#"{"ask":"comment","video":"jNQXAC9IVRw","text":" "}"#;
        assert!(ask(empty, Some("k")).is_none());
    }

    #[test]
    fn shorts_go_on_from_a_video() {
        assert_eq!(base64(b"any carnal pleas"), "YW55IGNhcm5hbCBwbGVhcw==");
        let first = ask(r#"{"ask":"shorts"}"#, None).unwrap();
        assert!(first.url.contains("/reel/reel_watch_sequence?"));
        assert!(first.body.unwrap().contains(r#""sequenceParams":"EAE=""#));
        let after = ask(r#"{"ask":"shorts","video":"jNQXAC9IVRw"}"#, Some("k")).unwrap();
        assert_eq!(after.headers["Authorization"], "Bearer k");
        assert!(after.body.unwrap().contains("CgtqTlFYQUM5SVZSdw=="));
        assert!(ask(r#"{"ask":"shorts","video":"no"}"#, None).is_none());
    }

    #[test]
    fn reports_say_how_far_the_video_got() {
        let started = report("https://s.youtube.com/a?b=1", "abc", 0.0, 0.0, true).unwrap();
        assert_eq!(
            started,
            "https://s.youtube.com/a?b=1&ver=2&cpn=abc&cmt=0.000&el=detailpage"
        );
        let later = report("https://s.youtube.com/a", "abc", 20.0, 61.5, false).unwrap();
        assert!(
            later.ends_with("a?ver=2&cpn=abc&cmt=61.500&el=detailpage&st=20.000&et=61.500&final=1")
        );
        let back = report("https://s.youtube.com/a", "abc", 90.0, 30.0, false).unwrap();
        assert!(back.ends_with("&st=30.000&et=30.000&final=1"));
        assert_eq!(
            report("https://s.youtube.com/a", "a&b", 0.0, 1.0, true),
            None
        );
    }
}
