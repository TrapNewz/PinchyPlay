# How PinchyPlay is made

For anyone who wants to change it or use parts of it.

## What it should be

- YouTube, faster than YouTube's own app, in Google's Material style with real Material movement.
- With a normal YouTube account: own recommendations, subscriptions, likes and history. Less tracking around it.
- No ads.
- Open source, with an IPA anyone can install.

It is not on the App Store and can't be: apps that leave out YouTube's ads are not allowed there. It has nothing of Google's app in it.

## The ways to build it

| Way | For | Against |
| --- | --- | --- |
| **An app of its own (chosen)** | Fast, all ours, the IPA can be shared | YouTube changes its replies now and then, and the core has to follow |
| YouTube's website in an app | uBlock's filters work there | Only as fast as the website, background play depends on tricks |
| Changing YouTube's own app, like YTKACE or YouTube Plus | Every feature is there | Contains Google's app, so it can't be shared, and hardly any of it could be Rust |

## Who does what

```
finger ─▶ Swift (app/) ─▶ question ─▶ Rust (core/) ─▶ web request ─▶ URLSession ─▶ YouTube
             ▲                                                                       │
             └───────── small, clean list ◀─ Rust reads the reply ◀──────────────────┘
```

The core never touches the network or the disk. It turns questions into requests and replies into lists, so all of it can be tested on any computer. Swift draws, carries the bytes and runs Apple's player.

| File | Job |
| --- | --- |
| `core/src/request.rs` | What to ask, as which of YouTube's apps, and where the account is named |
| `core/src/json.rs` | Reads replies and steps over what nobody needs |
| `core/src/feed.rs`, `watch.rs` | Lists and the page below a video |
| `core/src/fresh.rs`, `pictures.rs` | What is new on the home page comes first, and which size of a picture to load |
| `core/src/player.rs`, `hls.rs` | Picks streams, writes playlists for Apple's player |
| `core/src/quality.rs` | How sharp a video may be right now, from the speed of the internet and what is loaded |
| `core/src/account.rs` | Signing in with a code, history |
| `core/src/theme.rs` | Colors, the same as in the [Firefox extension](https://github.com/TrapNewz/PinchyPlay-Firefox) |
| `core/src/glow.rs` | Ambient mode: the light around a video on a black page |
| `core/src/report.rs` | "Report a bug" and "Request a feature": the address of GitHub's page with it filled in. The forms are in `.github/ISSUE_TEMPLATE` |
| `core/src/lib.rs` | The functions Swift calls. Bytes in, bytes out |
| `app/Sources/Profiles.swift` | Who is watching. `Drawer` is the only place that knows where a profile keeps its things, and the anonymous one has none. Each profile has a `Session` in `Account.swift`: whoever asks YouTube something takes it before waiting, so that an answer or a report never goes to the wrong account. `app/Tests` checks that nothing gets from one profile into another |
| `app/Sources/YouTube.swift` | Sends requests, remembers replies, starts loading early |
| `app/Sources/Refusal.swift` | When YouTube takes the app for a bot: one question, then it rests for ten minutes, until the network changes or someone taps "Try again" |
| `app/Sources/Ahead.swift` | Prepares the video somebody will most likely tap |
| `app/Sources/Player.swift` | Plays, also in the background |
| `app/Sources/Quality.swift` | Tells the core what it sees and sets its answer as a limit, for videos and Shorts. Its automatic choice is off at first: Apple's player beat an earlier rule, and this one is not measured yet. A quality chosen by hand always goes through here |
| `app/Sources/WatchScreen.swift` | The large player, the small one and everything between |
| `app/Sources/Ambient.swift` | Takes a tiny picture of the video every two seconds for that light, while someone sees it |
| `app/Sources/Parts.swift`, `Theme.swift` | Material parts and springs |
| `Core`, `Profiles`, `Account`, `YouTube`, `Refusal`, `Stores`, `Places`, `Opened`, `Pictures`, `Quality`, `Theme` in `app/Sources`, and `app/Resources` | Also used by [PinchyPlay TV](https://github.com/TrapNewz/PinchyPlay-TV), which has this repository as a folder |

## Why it is fast

- A page of search results is 900 KB. The core turns it into a finished list in about 1 ms. Reading it the usual way takes 5 ms before any sorting (`cargo run --release --example speed -- reply.json`, on a computer, not a phone).
- Loading starts when a finger touches a card, not when it lifts. The video and its page are asked for at the same time.
- Up to two videos that stay on the screen are prepared before the tap, one after the other. Shorts have a second player with the start of the next one.
- The last home page is shown at once when the app starts, and the new one follows.
- Phones that can decode AV1 get it: the same picture with less data.
- Lists name small pictures. The sharp one is loaded as WebP, half of what JPEG needs, and only where a card is large enough.
- Pictures are made small and decoded away from the main thread.
- Nothing is loaded for ads, reports or tracking.
- One other service is asked, and it can be turned off: Return YouTube Dislike gets the video id.

How it compares with YouTube's own app was not measured yet.

## No ads

There is no ad blocker, because nothing has to be blocked. The core picks videos, channels and playlists out of a reply and leaves everything it doesn't know. The player gets the video's own streams and no list of ads.

## Privacy

- Requests about the account carry its key. Searching, video pages and streams never do; a test checks that.
- Lists of an account have no pictures of channels. Each one is asked for alone, a few hundred bytes and without the account.
- What was on the home page is remembered on the device only, so that the next list starts with something new.
- No cookies, and a new visitor code each time the app starts and for each profile.
- Each profile has its own sign-in, history, searches, lists and choices for channels. Changing it throws away everything that was loaded. The rest after a refusal goes on, so profiles are no way around YouTube's bot check.
- The anonymous profile has no sign-in and writes nothing to the disk, not even thumbnails. YouTube and the network still see the internet address.
- Once a day GitHub is asked for the newest version, without anything about the person. There is a switch.
- Two reports can be sent per video, "started" and "got this far", so that history and recommendations work. Only with an account, and there is a switch.
- YouTube still sees the internet address, and what someone does with their account.

## Signing in

The app shows a code, the person types it in at Google. The password never comes near the app. This is how televisions sign in, and YouTube has no other way for apps like this one, so Google's page speaks of a TV. The key lies in the iPhone's keychain, one for each profile. Signing out also takes it back at Google.

## What was learned from others

- [Opaline](https://github.com/verback2308/Opaline) by verback2308, GPL-3.0: which of YouTube's apps gets streams without an account, turning streams into playlists, signing in with a code, the history.
- [YTKACE](https://github.com/itzzace/ytkace), MIT: the details of the request for streams.
- [YouTube-X](https://github.com/PoomSmart/YouTube-X) by PoomSmart, MIT: what ads look like in YouTube's data.

No code was copied from them. PinchyPlay is GPL-3.0, like Opaline and the extension.

## Known gaps

- Comments, posting, downloads, Shorts as a feed of their own, notifications.
- Videos made for kids and videos with an age limit may not play.
- YouTube refuses videos to many data centers, so tests on GitHub can't play one. A cloud iPhone could, on 2026-12-29.
