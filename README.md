<img src="app/Assets.xcassets/Crab.imageset/crab.png" width="96" alt="A crab with a play button for a body">

# RustTube Mobile

An open source app for watching YouTube on your phone, in Google's Material style. The part that does the thinking is written in Rust, and every RustTube app shares it.

Unofficial. Not connected to YouTube or Google.

| Device | Needs | Get it |
| --- | --- | --- |
| **iPhone and iPad** | iOS 18 or newer | [Install](#iphone-and-ipad) |
| **Android** | Android 8 or newer | [Install](#android) |
| **Apple TV** | tvOS 18 or newer | [RustTube TV](https://github.com/TrapNewz/RustTube-TV) |

> **Early version.** Expect bugs, and please [report them](https://github.com/TrapNewz/RustTube-Mobile/issues).

<p>
  <img src="docs/pictures/home.jpg" width="32%" alt="Home with recommendations and videos to go on with">
  <img src="docs/pictures/subscriptions.jpg" width="32%" alt="New videos of the subscriptions">
  <img src="docs/pictures/you.jpg" width="32%" alt="The page with the account and the settings">
</p>

## What it does

This is about the iPhone app. The Android app is new and starts smaller: no Shorts tab, folders, time mix or second captions yet. It can play up to 3× as fast.

- **Your YouTube:** recommendations, subscriptions with the pictures of your channels, playlists, Watch later, likes and history. Or no account at all
- **Keeps playing** with the screen off, or above other apps (PiP)
- **Quality and speed:** up to 4K where the phone can decode it, double tap to jump, faster while you hold the video
- **Comments:** read, sort and write them while the video goes on
- **SponsorBlock:** jumps over paid parts and more, off until you turn it on
- **Finding things:** search inside a video for a word, a mix that fits the time you have, folders for subscriptions
- **Captions** in two languages at once
- **Your look:** Material or Liquid Glass, eight colors, light, dark and black, six app icons, and movement you can calm down
- **Less tracking:** no usage reports, no ads and no ad tracking, no cookies. [What YouTube still sees](docs/DESIGN.md#privacy)
- English, French and Chinese

There are no downloads. [What else is planned](docs/FEATURES.md)

## Install

### iPhone and iPad

For iOS 18 or newer. It is not in the App Store, so it has to be sideloaded.

**Feather**

1. In Feather, open **Sources** and add this repo:

   ```
   https://raw.githubusercontent.com/TrapNewz/RustTube-Mobile/main/feather.json
   ```

2. Get RustTube from it, sign and install. New versions show up there by themselves.

You don't need a tweak.

**Other tools**

- **AltStore or SideStore:** add the same address as a source.
- **Anything else:** download `RustTube.ipa` from the [releases](https://github.com/TrapNewz/RustTube-Mobile/releases). It is not signed, your tool does that.

### Android

1. Download `RustTube.apk` from the [Android release](https://github.com/TrapNewz/RustTube-Mobile/releases/tag/android) with your phone.
2. Open it. Android asks once whether your browser may install apps: allow it.

The app looks once a day for a newer version and tells you. To open YouTube links with it: Android's settings, Apps, RustTube, "Open by default".

## Build it yourself

The iPhone app needs a Mac with Xcode 26, [Rust](https://rustup.rs) and [XcodeGen](https://github.com/yonaskolb/XcodeGen).

```bash
rustup target add aarch64-apple-ios aarch64-apple-ios-sim
cargo build --release --target aarch64-apple-ios --target aarch64-apple-ios-sim
xcodegen
open RustTube.xcodeproj
```

The Android app needs the Android SDK with an NDK, on any computer:

```bash
cd android
./core.sh
./gradlew :app:assembleRelease
```

The core alone builds and tests on any computer: `cargo test`. It is in `core`, the iPhone app in `app`, the Android app in `android`.

How it works and why it is made this way: [docs/DESIGN.md](docs/DESIGN.md).

## Help

Testers and contributors are welcome, also without writing code: [CONTRIBUTING.md](CONTRIBUTING.md).

## Thanks

To [Opaline](https://github.com/verback2308/Opaline), [YTKACE](https://github.com/itzzace/ytkace) and [YouTube-X](https://github.com/PoomSmart/YouTube-X), which showed how YouTube works from the inside. Font: Google Sans Flex, [SIL Open Font License](app/Resources/GoogleSansFlex-OFL.txt).

[GPL-3.0](LICENSE): use it, change it, share it, and keep it open.
