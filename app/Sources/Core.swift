// The bridge to the Rust core, and what comes over it. core/src/lib.rs says what
// each function wants and gives.

import Foundation
import RustTubeCore

/// The app's own words in the language of the phone, from Localizable.xcstrings. SwiftUI does
/// that by itself for words in quotes, but not for those that are handed on. What isn't in
/// there stays as it is.
func said(_ words: String) -> String { Bundle.main.localizedString(forKey: words, value: words, table: nil) }

enum Core {
    typealias Function = @convention(c) (UnsafePointer<UInt8>?, Int) -> RTBytes

    /// Runs a function of the core. Nothing comes back if it did not work out.
    static func call(_ function: Function, _ input: Data) -> Data? {
        let answer = input.withUnsafeBytes { bytes in
            function(bytes.bindMemory(to: UInt8.self).baseAddress, bytes.count)
        }
        guard let start = answer.data else { return nil }
        // The bytes stay where Rust put them, and Rust takes them back.
        return Data(bytesNoCopy: start, count: answer.len, deallocator: .custom { _, _ in rt_free(answer) })
    }

    static func text(_ function: Function, _ input: Data) -> String? {
        call(function, input).map { String(decoding: $0, as: UTF8.self) }
    }

    static func value<T: Decodable>(_ function: Function, _ input: Data) -> T? {
        guard let answer = call(function, input) else { return nil }
        do {
            return try JSONDecoder().decode(T.self, from: answer)
        } catch {
            assertionFailure("The core and the app disagree about \(T.self): \(error)")
            return nil
        }
    }

    /// A line of JSON in front of raw bytes, for functions that need both.
    static func joined(_ first: some Encodable, _ rest: Data...) -> Data {
        var input = (try? JSONEncoder().encode(first)) ?? Data("{}".utf8)
        input.append(0x0A)
        rest.forEach { input.append($0) }
        return input
    }
}

struct Channel: Codable, Hashable, Sendable {
    var name: String
    var id: String?
    var avatar: String?
    var verified: Bool

    func isSame(as other: Channel) -> Bool {
        if let id, let theirs = other.id { return id == theirs }
        return name == other.name
    }
}

struct Item: Codable, Hashable, Identifiable, Sendable {
    enum Kind: String, Codable, Sendable { case video, short, playlist, channel }

    var kind: Kind
    var id: String
    var title: String
    var thumbnail: String?
    var channel: Channel?
    var views: String?
    var age: String?
    var length: String?
    var live: Bool
    /// How much of it the account has watched, in percent.
    var watched: Int?

    /// The length as a number, from "13:59:10".
    var seconds: Double? {
        guard kind == .video, let parts = length?.split(separator: ":"), parts.count > 1 else { return nil }
        // Some languages have digits of their own, like "۱۲:۳۴".
        let numbers = parts.compactMap { Double(String($0.compactMap(\.wholeNumberValue).map(String.init).joined())) }
        return numbers.count == parts.count ? numbers.reduce(0) { $0 * 60 + $1 } : nil
    }

    /// "1.4M views · 3 years ago"
    var details: String { [views, age].compactMap { $0 }.joined(separator: " · ") }
}

struct Block: Codable, Hashable, Sendable {
    enum Layout: String, Codable, Sendable { case list, shelf }

    var title: String?
    var layout: Layout
    var items: [Item]
}

struct Feed: Codable, Hashable, Sendable {
    var blocks: [Block] = []
    var more: String?
    /// What a page says about itself: "@TED", "28.1M subscribers", "5.9K videos".
    var about: [String]?

    var isEmpty: Bool { blocks.isEmpty }

    /// On a channel's own page YouTube leaves the channel out.
    func named(_ channel: Channel) -> Feed {
        var feed = self
        for block in feed.blocks.indices {
            for item in feed.blocks[block].items.indices where feed.blocks[block].items[item].kind != .channel {
                feed.blocks[block].items[item].channel = channel
            }
        }
        return feed
    }

    private func only(_ isWanted: (Item) -> Bool) -> Feed {
        var feed = self
        feed.blocks = blocks.compactMap { block in
            var block = block
            block.items.removeAll { !isWanted($0) }
            return block.items.isEmpty ? nil : block
        }
        return feed
    }

    /// Nothing but the playlists in it.
    var playlists: Feed { only { $0.kind == .playlist } }

    /// Nothing but the videos that nobody has watched here.
    func videos(without watched: [String]) -> Feed { only { $0.kind == .video && !watched.contains($0.id) } }

    /// Adds the next part and leaves out what is already there. Two cards with
    /// the same id would confuse the list.
    mutating func add(_ next: Feed) {
        var seen = Set(blocks.flatMap(\.items).map(\.id))
        for var block in next.blocks {
            block.items.removeAll { !seen.insert($0.id).inserted }
            if block.items.isEmpty { continue }
            if block.layout == .list, let last = blocks.indices.last, blocks[last].layout == .list {
                blocks[last].items += block.items
            } else {
                blocks.append(block)
            }
        }
        more = next.more
    }
}

struct Watch: Codable, Sendable {
    var title: String?
    var views: String?
    var date: String?
    var likes: String?
    var description: String?
    var channel: Channel?
    var subscribers: String?
    var next: Feed
    var comments: String?
    var chapters: [Chapter] = []
}

struct Comment: Codable, Identifiable, Sendable {
    var id: String
    var author: String
    var channel: String?
    var avatar: String?
    var text: String
    var age: String?
    var likes: String?
    /// How many there are, and what to ask with for them.
    var replies: String?
    var more: String?
    var pinned: Bool
    var creator: Bool
    var verified: Bool
}

struct CommentSort: Codable, Sendable {
    var name: String
    var token: String
    var chosen: Bool
}

struct Comments: Codable, Sendable {
    var count: String?
    var sorts: [CommentSort] = []
    var items: [Comment] = []
    var more: String?
}

struct Chapter: Codable, Hashable, Sendable {
    var start: Double
    var title: String
}

/// What the account thinks of a video and its channel.
struct Standing: Codable, Sendable {
    var subscribed: Bool?
    /// "like", "dislike" or "none"
    var opinion: String?
}

struct Votes: Codable, Sendable {
    var likes: String
    var dislikes: String
}

struct Caption: Codable, Hashable, Sendable {
    var url: String
    var language: String
    var name: String
    var automatic: Bool
}

struct Line: Codable, Hashable, Sendable {
    var start: Double
    var end: Double
    /// When the last word is over.
    var spoken: Double
    var words: String
}

/// A stretch where nobody talks.
struct Pause: Codable, Hashable, Sendable {
    var start: Double
    var end: Double
}

/// A playlist of the account a video can be saved in.
struct Save: Decodable, Hashable, Identifiable, Sendable {
    var id: String
    var title: String
    /// The video is in it already.
    var has: Bool
}

struct Stream: Codable, Hashable, Sendable {
    var itag: Int
    var url: String
    var width: Int
    var height: Int
    var fps: Int
    var label: String?
    var index: [Int]
    /// How much the whole file is.
    var bytes: Int
    /// In a second, in bits.
    var bitrate: Int

    private enum CodingKeys: String, CodingKey {
        case itag, url, width, height, fps, label, index, bitrate
        case bytes = "size"
    }

    /// The number in "1080p". For a tall video that is its width.
    var size: Int { width > 0 ? min(width, height) : height }
}

/// A language a video can be heard in.
struct Voice: Codable, Hashable, Sendable {
    var id: String
    var language: String
    var name: String

    /// The language it wants to be, for the setting: nothing means the original.
    static var wish: String? {
        switch UserDefaults.standard.string(forKey: "voice") ?? "original" {
        case "original": nil
        case "phone": Locale.preferredLanguages.first
        case let language: language
        }
    }
}

struct Player: Codable, Sendable {
    var problem: String?
    var wants_sign_in: Bool
    var title: String?
    var author: String?
    var channel: String?
    var thumbnail: String?
    var seconds: Double
    var live: Bool
    var hls: String?
    var video: [Stream]
    var audio: Stream?
    var voice: Voice?
    /// The original first.
    var voices: [Voice] = []
    var simple: String?
    var captions: [Caption] = []
}

struct SignInApp: Codable, Sendable {
    var id: String
    var secret: String
}

struct SignInCode: Codable, Sendable, Equatable {
    var device: String
    var user: String
    var address: String
    var wait: Double
    var expires: Double
}

struct SignInKey: Codable, Sendable {
    enum State: String, Codable, Sendable { case ready, waiting, slower, over, gone }

    var `is`: State
    var access: String?
    var refresh: String?
    var seconds: Double?
}

struct HistoryAddresses: Codable, Sendable {
    var started: String
    var progress: String
    /// Where the account left the video, to the second.
    var start: Double?
}
