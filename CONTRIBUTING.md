# Helping with PinchyPlay

Thank you for wanting to help. You don't have to be a programmer: trying the app on a real phone and [telling what broke](https://github.com/TrapNewz/PinchyPlay/issues) helps the most.

## Good first things

- Test on phones we don't have: older iPhones, iPads, foldables, Android phones of every brand
- Translations: `app/Resources/Localizable.xcstrings` (both phones) and `android/app/src/main/assets/words.json` (only Android)
- Bugs from the [issues](https://github.com/TrapNewz/PinchyPlay/issues)

For something bigger, open an issue first. Then nobody works on it twice, or on something that doesn't fit.

## How a change gets in

1. Fork the repository and make a branch.
2. Change **one thing**. Small pull requests get read, large ones wait.
3. Run the checks: `cargo fmt --check`, `cargo clippy --all-targets -- -D warnings`, `cargo test`. For Android also `./gradlew :app:testDebugUnitTest :app:lintRelease` in `android/`.
4. Open a pull request. Say what changes for people who use the app, and on which device you tried it.

Every change is read before it goes in. Only the owner of the repository publishes.

## What is not taken

- Code you can't explain. AI tools are fine, this app is made with one. But you have read it, tried it, and can answer questions about it
- New servers the app talks to, trackers, or anything that reports what people do
- Ready-made binaries, minified code, or scripts that download something and run it
- New libraries without a good reason
- Downloading videos
- Changes to the sign-in, the signing key or `.github/` without an issue where it was agreed on

## Found a security problem?

Please don't write it into a public issue. Use [Report a vulnerability](https://github.com/TrapNewz/PinchyPlay/security) instead.

By contributing you agree that your work is under the [GPL-3.0](LICENSE), like the rest.
