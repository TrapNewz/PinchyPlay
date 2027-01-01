# What is new

The button "Publish" on GitHub shows the part of the current version.

## 0.4.3

- Profiles: everyone who uses the app can have their own, at the top of You. Each has its own YouTube sign-in, history, searches, recommendations, folders and hidden words. What you have now stays as it is and becomes the first one
- Anonymous: a profile for searching and watching without an account. It saves nothing, and it is empty again when you leave it or close the app. YouTube and your network still see your connection
- When the app starts, it opens the last profile, or asks who is watching. You choose that under Manage profiles
- Changing the profile closes the video. Its place stays with the profile that watched it
- Don't need profiles? Turn them off under Manage profiles

## 0.4.2

- Videos start sooner: the one you will most likely tap is prepared before you tap it. On the iPhone its first seconds are loaded on Wi-Fi, and so is the start of the next Short. So that YouTube has less reason to refuse the app, it asks for twenty videos in ten minutes at most this way. A switch is under Watching: Start sooner
- When YouTube refuses the app, for example with a VPN, you are told at once. Before, the app asked four times first, and again for every swipe in Shorts
- Another network or another VPN server: the app tries the video again by itself
- The message on a Short no longer lies over the like button

## 0.4.1

- The tab bar stays on Shorts. When you tapped Shorts while Home was still scrolling, it slid away and only closing the app brought it back
- With Liquid Glass and a light iPhone, the tab bar and the small player no longer turn black on Shorts with dark icons

## 0.4.0

- Thumbnails are sharp again. Next to a video and in "For you", YouTube only names small pictures, so the app now asks for the big one
- Channel logos show up instead of the first letter of the name, also with an account
- The iPhone's rotation lock counts: with the lock on, turning the phone no longer opens full screen. The button always does. If you liked it the old way: Watching, "Even with the rotation lock on"
- "For you" brings new videos every time you reload
- Shorts have their own quality: a button beside the Short, and a choice in the settings under Shorts
- Changing the quality no longer starts the video anew
- New theme: Black and white. A real black background, white buttons, no color at all. Under Customization
- Ambient mode: on a black background the colors of the video glow around it. Off at first, because light needs some battery. The switch is under Watching
- Quick quality, to try out: the app chooses the automatic quality itself and gets sharp faster when your internet does. Off at first, under Watching
- Report a bug or request a feature right from the settings. You write in the app, GitHub opens with it filled in, and you send it there

## 0.3.9

- **RustTube is now PinchyPlay!** The crab got a name, and so did the app. It is the same app: your settings, your account and your updates stay
- A new icon in Google's Material style, and two more to choose from under Customization. All of them have a version for dark mode. The old ones are gone
- Pinchy got a new shell, also when it dances
- Subscriptions show the newest videos first. YouTube mixes in what it finds "most relevant", so the app sorts them by itself. If you like YouTube's order more: Home and search, Newest first
- Chapters: the name of the chapter stands beside the time, and changes while you drag. Tap it to see all of them with their times and jump to one, also in full screen. A switch is under Watching

## 0.3.7

- iPhone Duo: the app fills the whole screen when it is open, and leaves room for the clock and the camera at the side
- Double tap in the middle of a video, or anywhere on a Short, to like it. The sides of a video still jump 10 seconds, a bit further out than before. There is a switch under Watching and one under Shorts
- Save a video to Watch later or to your playlists: hold a video in a list, or press Save below it. Needs your account
- A share button on the video, also in full screen
- New playback settings: every row shows what is chosen, a quality says how much data it takes, a speed how long the rest takes, and the sleep timer when it stops
- Uses much less internet: with automatic quality a video is as sharp as your screen can show and not more, a video you only listen to loads a small picture, and less is loaded ahead. Choose 4K yourself and you always get it. A switch is under Watching
- Starts a bit faster: YouTube is only asked for what the app needs
- Speeds up to 5×. Above 2× only a few pictures a second are shown, the sound stays whole
- A break from Shorts, if you want one: after as many as you choose the app asks whether to go on, and a break covers the app for some minutes. Under Shorts
- The settings are sorted into folders that open out of their tile, with new switches for search suggestions and remembered searches
- When YouTube cuts a video off, it no longer jumps back a few seconds or repeats them. Apple's player did that by itself, and now the app is faster
- Shorts no longer lag, load again and go back: one that breaks off goes on at the exact same picture, like videos do since 0.3.6
- Tapping the open tab always goes to the top now. In long lists it often stopped halfway
- Tap it once more at the top and new videos load
- A button to the top, far down in a list
- Hide the tabs you don't need, under Customization
- The crab next to the search dances. Tap it! If you want it calm: Customization, Dancing crab
- Every new button and gesture has a switch in the settings
- Built with the newest Xcode

## 0.3.6

Bug fixes only.

- Videos no longer play the same part again and again: YouTube sometimes cut a video off after a moment, and the app came back too early, twice, and with the same visitor code. Now it goes on at the exact second and with a new code
- "Sign in to confirm you're not a bot" on every video: that is about the same visitor code, so the app now takes a new one by itself
- A bad visitor code is noticed before the video starts
- When the internet is gone for a moment, the video waits and goes on, also with the phone locked
- "Search inside this video" no longer shows the words of the video before
- A Short that breaks off comes back by itself
- "Try again" really tries something new
- Shorts and a video that is still loading no longer play over each other
- The clock on the lock screen waits when the video waits
- Pulling the player down from the progress bar no longer jumps in the video
- SponsorBlock stays off until you turn it on
- Every list was empty in countries YouTube doesn't have, like Haiti, Cameroon or Ivory Coast. Now they get everything
- Search: suggestions stay when the keyboard goes away, and the results keep their place
- Turning to full screen and back keeps your place below the video
- A comment you didn't finish is still there later, and the next video waits while you write
- Home and subscriptions renew themselves when you come back after an hour
- Pictures that didn't load come by themselves, and are sharp after unfolding
- On iPad and an unfolded iPhone Duo, Shorts are shown whole
- Subscribing in one place is shown everywhere
- Shorts don't get stuck at the end, stop when another video plays, and give music back to other apps
- Mixes, which YouTube doesn't let anyone open, no longer lead to an empty page
- "From the video" as color works at once
- YouTube is asked in your own language
- And more small ones: lists that said nothing without internet, comments that loaded forever, two quick taps
- Under About you can copy what the player did, for when a video doesn't play well

## 0.3.5

- Suggestions are back while you type a search
- Goes on by itself after a call or an alarm
- The next video also starts when the phone is locked
- Autoplay no longer jumps back and forth between two videos
- Tall videos and Shorts are as sharp as the quality you chose
- "Try again" and Play work after the internet was gone, also for Shorts and the page below a video
- A live video can run all night, and goes on live after a pause
- SponsorBlock: a part at the very start can be brought back
- Small windows on the iPad, hidden words in Chinese and Japanese, and about 10 more
- Looks for updates in the app's own place on GitHub

## 0.3.4

- SponsorBlock is built in: turn it on under You > Watching.
- Your channels with their pictures above the subscriptions: tap one to see only its videos
- Playlists, "Watch later" and liked videos under You
- Read the comments and watch at the same time: they stay below the video
- Tap the tab you are on to go back to the top
- Subscribers and number of videos on channel pages
- A black theme, and five other app icons
- Choose how fast a video plays while you hold it
- The swipes for brightness and volume can be turned off
- More room on unfolded iPhones and iPads
- French and Chinese
- Works on iPhones set to China or Iran: YouTube refused every list there

## 0.3.3

- "I have 20 minutes": the clock on Home makes a mix that fits your time
- PiP is part of the app now
- Folders for subscriptions
- Second captions in another language, tap them to hear a sentence again
- Search inside a video for a word
- Every channel remembers its speed and captions
- Skip silence
- Hide videos by words in their title, and no spoilers from channels you choose
- "Where was I?", a short recap when you go on with a video (needs Apple Intelligence)
- A slider for how clear the glass is
- The dock hides while you scroll down (You > Look > Dock)
- Sorted settings
- Shorts can't get stuck between two videos anymore, and the keyboard of Search stays in Search
- Views and dates on channel pages
- About 50 bugs fixed: lists that stopped loading, lost places after changing the quality, videos that started by themselves, the wrong time on the lock screen, and many more

## 0.3.2

- New theme Liquid Glass, under You > Look > Theme. Real glass needs iOS 26 or newer, older iOS shows frosted glass
- Tells you once when there is a new version. You can check yourself or turn it off under You > Updates
- Fixes Shorts that got stuck between two videos

## 0.3.1

- Comments below videos and Shorts: read them, open the replies, sort them, write your own
- Subscribe button on the page of a channel
- The small player closes at once, and its buttons are easier to hit

## 0.3.0

- Floating dock instead of the tab bar
- Shorts to swipe through, with an optional Shorts tab (You > Look)
- Full screen when you turn the phone
- Videos play in their original language, other languages under You > Watching
- Videos go on where you stopped in YouTube's own app
- Pictures of subscribed channels are back
- Should fix videos that froze or looped after a few seconds
