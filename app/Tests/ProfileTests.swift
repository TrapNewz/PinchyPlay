// Nothing of one profile may show up in another one, and the anonymous one keeps nothing. These
// run inside the app in a simulator, with its real files and settings. Nobody signs in: the keys
// are made up, and no question with one of them is ever sent.

import RustTubeCore
import XCTest
@testable import RustTube

@MainActor
final class ProfileTests: XCTestCase {
    private var profiles: Profiles { .shared }
    private let first = Drawer(id: Profile.first)

    override func setUp() async throws {
        try await clean()
    }

    override func tearDown() async throws {
        try await clean()
    }

    /// Only the first profile, and nothing in it.
    private func clean() async throws {
        profiles.start = .last
        profiles.isShown = true
        if profiles.current.id != Profile.first, let one = profiles.all.first(where: { $0.id == Profile.first }) { await profiles.change(to: one) }
        for profile in profiles.all where profile.id != Profile.first { try await remove(profile) }
        Account.shared.remove(first)
        first.empty()
        await reopen()
    }

    /// Reads everything of the open profile again, as a start of the app does.
    private func reopen() async { await profiles.change(to: profiles.current) }

    private func remove(_ profile: Profile) async throws {
        profiles.remove(profile)
        for _ in 0..<100 where profiles.all.contains(where: { $0.id == profile.id }) || profiles.isChanging { try await Task.sleep(for: .milliseconds(50)) }
        XCTAssertFalse(profiles.all.contains { $0.id == profile.id })
        // What it had goes a moment after its name.
        try await Task.sleep(for: .milliseconds(100))
    }

    private func video(_ id: String, _ channel: String = "UCone") -> Item {
        Item(kind: .video, id: id, title: "Video \(id)", channel: Channel(name: channel, id: channel, avatar: nil, verified: false), length: "30:00", live: false)
    }

    private func signedIn(_ access: String) -> Saved {
        Saved(app: SignInApp(id: "app", secret: "secret"), refresh: "refresh-\(access)", access: access, until: Date(timeIntervalSinceNow: 3600))
    }

    /// The open profile gets an account that doesn't exist.
    private func signIn(_ access: String) {
        Account.shared.session.keep(signedIn(access))
        Account.shared.open(profiles.drawer)
        XCTAssertTrue(Account.shared.isSignedIn)
    }

    // MARK: Updating

    /// Everything where 0.4.2 had it, before there were profiles.
    func testUpdateKeepsEverything() async throws {
        let saved = UserDefaults.standard
        saved.set(["one", "two"], forKey: "watched")
        saved.set("cats\ndogs", forKey: "searches")
        saved.set(false, forKey: "keepsHistory")
        saved.set(try JSONEncoder().encode(["reaction"]), forKey: "hiddenWords")
        saved.set(try JSONEncoder().encode([Features.Folder(name: "Gaming", channels: [Channel(name: "A", id: "UCa", avatar: nil, verified: false)])]), forKey: "folders")
        saved.set(try JSONEncoder().encode([Features.Habit(channel: Channel(name: "A", id: "UCa", avatar: nil, verified: false), speed: 1.5)]), forKey: "habits")
        saved.set(try JSONEncoder().encode([Channel(name: "Sports", id: "UCs", avatar: nil, verified: false)]), forKey: "secretChannels")
        for name in ["profiles", "profile", "profileStart", "showsProfiles", "profileBefore"] { saved.removeObject(forKey: name) }
        try JSONEncoder().encode(["one": Places.Place(item: video("one"), seconds: 600, length: 1800)]).write(to: URL.own.appending(path: "places.json"))
        try JSONEncoder().encode(Places.Place(item: video("two"), seconds: 900, length: 1800)).write(to: URL.own.appending(path: "place.json"))
        try JSONEncoder().encode(Feed(blocks: [Block(title: nil, layout: .list, items: [video("home")])])).write(to: URL.cachesDirectory.appending(path: "home.json"))
        try JSONEncoder().encode(signedIn("old")).write(to: URL.own.appending(path: "account"))

        let fresh = Profiles()
        XCTAssertEqual(fresh.all.map(\.id), [Profile.first])
        XCTAssertEqual(fresh.current.id, Profile.first)
        XCTAssertFalse(fresh.isAsking, "An update must not ask anything")
        XCTAssertTrue(fresh.isShown)

        let account = Session(first)
        XCTAssertTrue(account.isThere, "The update signed somebody out")
        let key = try await account.key()
        XCTAssertEqual(key, "old")
        await reopen()
        XCTAssertEqual(Watched.all, ["one", "two"])
        XCTAssertEqual(Searches.shared.all, ["cats", "dogs"])
        XCTAssertFalse(Account.shared.keepsHistory)
        XCTAssertEqual(Features.shared.words, ["reaction"])
        XCTAssertEqual(Features.shared.folders.map(\.name), ["Gaming"])
        XCTAssertEqual(Features.shared.habits.first?.speed, 1.5)
        XCTAssertEqual(Features.shared.secrets.map(\.name), ["Sports"])
        XCTAssertEqual(try XCTUnwrap(Places.shared.share(of: "one")), 1 / 3, accuracy: 0.01)
        XCTAssertEqual(try XCTUnwrap(Places.shared.share(of: "two")), 0.5, accuracy: 0.01)
        XCTAssertEqual(HomeStore.shared.list.feed.blocks.first?.items.first?.id, "home")
    }

    // MARK: Between two profiles

    /// Fills the open profile with one of everything.
    private func fill(_ name: String) {
        signIn("key-\(name)")
        Account.shared.keepsHistory = false
        Watched.add("watched-\(name)")
        Searches.shared.add("search \(name)")
        Features.shared.words = ["word\(name)"]
        Features.shared.folders = [Features.Folder(name: "folder \(name)", channels: [])]
        Features.shared.secrets = [Channel(name: "secret \(name)", id: nil, avatar: nil, verified: false)]
        Features.shared.remember(Channel(name: "habit \(name)", id: nil, avatar: nil, verified: false)) { $0.speed = 2 }
        Places.shared.keep(video("place-\(name)"), at: 600, of: 1800, isLeaving: true)
        HomeStore.shared.list.feed = Feed(blocks: [Block(title: nil, layout: .list, items: [video("home-\(name)")])])
        Subscribed.shared.changed(Channel(name: "subscribed \(name)", id: "UC\(name)", avatar: nil, verified: false), isSubscribed: true)
        PlayerModel.shared.queue = [video("queue-\(name)")]
        Router.shared.paths[.home] = [.history]
    }

    private func assertEmpty(_ why: String) {
        XCTAssertFalse(Account.shared.isSignedIn, "The sign-in \(why)")
        XCTAssertEqual(Watched.all, [], "Watched videos \(why)")
        XCTAssertEqual(Searches.shared.all, [], "Searches \(why)")
        XCTAssertEqual(Features.shared.words, [], "Hidden words \(why)")
        XCTAssertTrue(Features.shared.folders.isEmpty, "Folders \(why)")
        XCTAssertTrue(Features.shared.secrets.isEmpty, "Channels without spoilers \(why)")
        XCTAssertTrue(Features.shared.habits.isEmpty, "Habits \(why)")
        XCTAssertTrue(Places.shared.all.isEmpty, "Places \(why)")
        XCTAssertTrue(Places.shared.unfinished.isEmpty, "Continue watching \(why)")
        XCTAssertTrue(HomeStore.shared.list.feed.isEmpty, "The home page \(why)")
        XCTAssertFalse(HomeStore.shared.hasOwn, "Recommendations \(why)")
        XCTAssertTrue(Subscribed.shared.channels.isEmpty && Subscribed.shared.told.isEmpty, "Subscriptions \(why)")
        XCTAssertTrue(PlayerModel.shared.queue.isEmpty, "The queue \(why)")
        XCTAssertNil(PlayerModel.shared.item, "The video \(why)")
        XCTAssertTrue(ShortsModel.shared.items.isEmpty && ShortsModel.shared.standings.isEmpty, "Shorts \(why)")
        XCTAssertEqual(Router.shared.paths, [:], "An open page \(why)")
    }

    func testNothingShowsUpInAnotherProfile() async throws {
        fill("A")
        let other = profiles.add("Other", color: 3)
        await profiles.change(to: other)
        assertEmpty("came along from A")
        XCTAssertTrue(Account.shared.keepsHistory, "A new profile starts with the usual choices")
        fill("B")

        await profiles.change(to: try XCTUnwrap(profiles.all.first))
        XCTAssertTrue(Account.shared.isSignedIn)
        let key = try await Account.shared.session.key()
        XCTAssertEqual(key, "key-A")
        XCTAssertFalse(Account.shared.keepsHistory)
        XCTAssertEqual(Watched.all, ["watched-A"])
        XCTAssertEqual(Searches.shared.all, ["search A"])
        XCTAssertEqual(Features.shared.words, ["wordA"])
        XCTAssertEqual(Features.shared.folders.map(\.name), ["folder A"])
        XCTAssertEqual(Features.shared.secrets.map(\.name), ["secret A"])
        XCTAssertEqual(Features.shared.habits.map(\.channel.name), ["habit A"])
        XCTAssertEqual(Array(Places.shared.all.keys), ["place-A"])

        await profiles.change(to: .anonymous)
        assertEmpty("came along into the anonymous one")
    }

    // MARK: The account

    /// YouTube would do with B's account what A asked for.
    func testKeysStayWithTheirProfile() async throws {
        signIn("key-A")
        let session = Account.shared.session
        let old = try await session.key()
        await profiles.change(to: profiles.add("Other", color: 1))
        signIn("key-B")
        let new = try await Account.shared.session.key()
        XCTAssertEqual(new, "key-B")
        do {
            _ = try await Account.shared.key(insteadOf: old)
            XCTFail("Something that A asked for was asked again with B's account")
        } catch {}
        // The last report about A's video goes out after the change, and still as A.
        let late = try await session.key()
        XCTAssertEqual(late, "key-A")
    }

    func testLateAnswersAreDropped() async throws {
        signIn("key-A")
        let old = try await Account.shared.session.key()
        // A page that takes its time
        HomeStore.shared.list.load { [self] in
            try? await Task.sleep(for: .milliseconds(400))
            return Feed(blocks: [Block(title: nil, layout: .list, items: [video("late")])])
        }
        await profiles.change(to: profiles.add("Other", color: 1))
        signIn("key-B")
        let new = try await Account.shared.session.key()
        var seen = video("seen")
        seen.watched = 60
        let history = Feed(blocks: [Block(title: nil, layout: .list, items: [seen])])
        Places.shared.hear(history, with: old)
        XCTAssertNil(Places.shared.share(of: "seen"), "What A's account watched shows up in B")
        Places.shared.hear(history, with: new)
        XCTAssertEqual(Places.shared.share(of: "seen"), 0.6)
        try await Task.sleep(for: .milliseconds(700))
        XCTAssertFalse(HomeStore.shared.list.feed.blocks.flatMap(\.items).contains { $0.id == "late" }, "A's page came into B")
    }

    // MARK: Anonymous

    /// Every setting and file of the app, without what iOS itself writes.
    private func everything() throws -> [String: Data] {
        var all: [String: Data] = [:]
        let domain = UserDefaults.standard.persistentDomain(forName: Bundle.main.bundleIdentifier ?? "") ?? [:]
        // How quick the internet is says nothing about anybody.
        for (key, value) in domain where !["wifiSpeed", "mobileSpeed", "askedUpdate"].contains(key) { all["setting \(key)"] = value as? Data ?? Data("\(value)".utf8) }
        for folder in [URL.own, .cachesDirectory, .documentsDirectory, .temporaryDirectory] {
            let files = FileManager.default.enumerator(at: folder, includingPropertiesForKeys: [.isRegularFileKey])
            while let file = files?.nextObject() as? URL {
                guard try file.resourceValues(forKeys: [.isRegularFileKey]).isRegularFile == true else { continue }
                all[file.path] = (try? Data(contentsOf: file)) ?? Data()
            }
        }
        return all
    }

    func testAnonymousKeepsNothing() async throws {
        fill("A")
        await profiles.change(to: .anonymous)
        // What was under way for A may still be written.
        try await Task.sleep(for: .seconds(1))
        let before = try everything()

        Watched.add("hidden")
        Searches.shared.add("hidden")
        Watched.isKept = true
        Searches.shared.isKept = true
        Searches.shared.add("hidden")
        Features.shared.words = ["hidden"]
        Features.shared.folders = [Features.Folder(name: "hidden", channels: [])]
        Features.shared.remember(Channel(name: "hidden", id: nil, avatar: nil, verified: false)) { $0.speed = 2 }
        Places.shared.keep(video("hidden"), at: 600, of: 1800, isLeaving: false)
        Places.shared.keep(video("hidden"), at: 900, of: 1800, isLeaving: true)
        HomeStore.shared.saw(video("hidden"))
        ThemeStore.shared.video = "#123456"
        Account.shared.keepsHistory = false
        Account.shared.session.keep(signedIn("hidden"))
        Account.shared.signIn()
        try await Task.sleep(for: .seconds(2))

        let after = try everything()
        let new = after.filter { before[$0.key] != $0.value }.keys.sorted()
        let ours = new.filter { !$0.contains("/com.apple") && !$0.contains("/Snapshots/") }
        XCTAssertEqual(ours, [], "The anonymous profile wrote something")
        XCTAssertFalse(after.contains { String(decoding: $0.value, as: UTF8.self).contains("hidden") }, "It can be found on the disk")
        XCTAssertFalse(Account.shared.isSignedIn)
        XCTAssertEqual(Searches.shared.all, [])
        XCTAssertEqual(Watched.all, [])
        XCTAssertNil(Places.shared.share(of: "hidden"))

        await profiles.change(to: profiles.before)
        XCTAssertEqual(profiles.current.id, Profile.first)
        XCTAssertEqual(Features.shared.words, ["wordA"])
        await profiles.change(to: .anonymous)
        assertEmpty("was still there the next time")
    }

    // MARK: Changing over

    /// The place belongs to whoever watched it.
    func testChangingInTheMiddleOfAVideo() async throws {
        let demo = "https://devstreaming-cdn.apple.com/videos/streaming/examples/bipbop_16x9/bipbop_16x9_variant.m3u8"
        PlayerModel.shared.showDemo(video("watching"), demo)
        PlayerModel.shared.queue = [video("next")]
        for _ in 0..<150 where PlayerModel.shared.length < 60 { try await Task.sleep(for: .milliseconds(200)) }
        try XCTSkipIf(PlayerModel.shared.length < 60, "Apple's test video didn't come")
        PlayerModel.shared.seek(to: 300)
        await profiles.change(to: profiles.add("Other", color: 1))
        XCTAssertNil(PlayerModel.shared.item, "The video goes on in the other profile")
        XCTAssertTrue(PlayerModel.shared.queue.isEmpty)
        XCTAssertNil(Places.shared.share(of: "watching"))
        await profiles.change(to: try XCTUnwrap(profiles.all.first))
        XCTAssertNotNil(Places.shared.share(of: "watching"), "The place got lost")
    }

    /// Another profile must not be a way around YouTube's bot check.
    func testRestGoesOn() async throws {
        await YouTube.shared.pretendRefused()
        await profiles.change(to: profiles.add("Other", color: 1))
        let isResting = await YouTube.shared.isResting
        XCTAssertTrue(isResting)
        await YouTube.shared.askAgain()
    }

    /// The twenty videos in ten minutes are for all profiles together.
    func testAskingAheadCountsOn() async throws {
        for number in 0..<20 { _ = Ahead.shared.mayAsk(for: "video\(number)") }
        XCTAssertFalse(Ahead.shared.mayAsk(for: "more"))
        await profiles.change(to: profiles.add("Other", color: 1))
        XCTAssertFalse(Ahead.shared.mayAsk(for: "more"))
        XCTAssertFalse(Ahead.shared.mayAsk(for: "video1"), "Its answer is gone, so it would be asked for again")
    }

    // MARK: The start

    func testStart() async throws {
        let other = profiles.add("Other", color: 1)
        await profiles.change(to: other)
        XCTAssertEqual(Profiles().current.id, other.id)
        XCTAssertFalse(Profiles().isAsking)
        await profiles.change(to: .anonymous)
        XCTAssertTrue(Profiles().current.isAnonymous, "Somebody who was anonymous must not be somebody else without knowing")
        XCTAssertEqual(Profiles().before.id, other.id)

        profiles.start = .ask
        XCTAssertTrue(Profiles().isAsking)
        profiles.isShown = false
        XCTAssertFalse(Profiles().isAsking, "Without profiles nobody is asked")
        XCTAssertEqual(Profiles().all.count, 2, "Turning them off must not lose any")
    }

    /// Whoever is asked and takes the last profile gets it as it is.
    func testChoosingTheSameAtTheStart() {
        profiles.start = .ask
        let fresh = Profiles()
        fresh.choose(fresh.current)
        XCTAssertFalse(fresh.isAsking)
        XCTAssertFalse(fresh.isChanging)
    }

    // MARK: Removing

    func testRemovingTakesOnlyItsOwn() async throws {
        fill("A")
        let other = profiles.add("Other", color: 1)
        await profiles.change(to: other)
        fill("B")
        let session = Account.shared.session
        let drawer = profiles.drawer
        try await remove(other)
        XCTAssertEqual(profiles.current.id, Profile.first)
        XCTAssertEqual(Searches.shared.all, ["search A"])
        XCTAssertTrue(Account.shared.isSignedIn)

        XCTAssertFalse(session.isThere)
        XCTAssertNil(Keychain.read(drawer))
        for name in ["watched", "searches", "folders", "hiddenWords", "habits", "secretChannels", "keepsHistory"] { XCTAssertNil(drawer.value(name), name) }
        let left = try everything().filter { $0.key.contains(other.id) || String(decoding: $0.value, as: UTF8.self).contains(other.id) }.keys
        XCTAssertEqual(left.filter { !$0.contains("/com.apple") }, [], "Something of it is still there")
        XCTAssertFalse(profiles.canRemove(try XCTUnwrap(profiles.all.first)), "Somebody has to stay")
        XCTAssertFalse(profiles.canRemove(.anonymous))
    }

    /// The first one lies where the app always had its things. The others don't.
    func testRemovingTheFirst() async throws {
        fill("A")
        let other = profiles.add("Other", color: 1)
        await profiles.change(to: other)
        fill("B")
        let me = try XCTUnwrap(profiles.all.first { $0.id == Profile.first })
        profiles.remove(me)
        try await Task.sleep(for: .milliseconds(400))
        XCTAssertEqual(profiles.all.map(\.id), [other.id])
        XCTAssertNil(UserDefaults.standard.object(forKey: "searches"))
        XCTAssertFalse(FileManager.default.fileExists(atPath: URL.own.appending(path: "places.json").path))
        XCTAssertEqual(Searches.shared.all, ["search B"])
        XCTAssertEqual(Array(Places.shared.all.keys), ["place-B"])
        XCTAssertTrue(Account.shared.isSignedIn)
        XCTAssertEqual(Profiles().all.map(\.id), [other.id])
        // For the tests after this one
        profiles.bringBackFirst()
        await profiles.change(to: try XCTUnwrap(profiles.all.first))
    }

    // MARK: Names

    func testNames() {
        let new = profiles.add(profiles.freeName, color: profiles.freeColor)
        XCTAssertNotEqual(new.name, profiles.freeName)
        XCTAssertNotEqual(new.color, profiles.all[0].color)
        profiles.change(Profile(id: new.id, name: "éloïse", color: 4))
        XCTAssertEqual(profiles.all.last?.letter, "É")
        XCTAssertEqual(Profiles().all.last?.name, "éloïse")
    }
}
