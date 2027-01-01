// What PinchyPlay can do beyond YouTube: words that are filtered out, channels without
// spoilers, folders for subscriptions, and what it remembers for each channel. All of it
// stays on this phone, and each part can be turned off.

import Observation
import SwiftUI

@MainActor @Observable
final class Features {
    static let shared = Features()

    enum Kind: String { case time, folders, find, habits, words, spoilers, recap }

    /// The names of what was turned off, so that new things start turned on.
    private var off = Set(UserDefaults.standard.stringArray(forKey: "featuresOff") ?? []) {
        didSet { UserDefaults.standard.set(off.sorted(), forKey: "featuresOff") }
    }

    func isOn(_ kind: Kind) -> Bool { !off.contains(kind.rawValue) }

    func toggle(_ kind: Kind) -> Binding<Bool> {
        Binding(
            get: { self.isOn(kind) },
            set: { on in if on { self.off.remove(kind.rawValue) } else { self.off.insert(kind.rawValue) } }
        )
    }

    // MARK: Words

    var words: [String] = Features.saved("hiddenWords") ?? [] {
        didSet {
            Self.save(words, "hiddenWords")
            pattern = Self.pattern(for: words)
        }
    }
    @ObservationIgnored private var pattern: NSRegularExpression?

    /// Whole words only: "AI" must not hide "rain". Chinese, Japanese and Korean don't put
    /// spaces between words, so there every place counts.
    private static func pattern(for words: [String]) -> NSRegularExpression? {
        guard !words.isEmpty else { return nil }
        let all = words.map { word in
            let safe = NSRegularExpression.escapedPattern(for: word)
            return word.unicodeScalars.contains { $0.value >= 0x2E80 } ? safe : "(?<![\\p{L}\\p{N}])\(safe)(?![\\p{L}\\p{N}])"
        }.joined(separator: "|")
        return try? NSRegularExpression(pattern: all, options: [.caseInsensitive])
    }

    func hides(_ item: Item) -> Bool {
        guard !words.isEmpty, isOn(.words), let pattern, item.kind != .channel else { return false }
        return pattern.firstMatch(in: item.title, range: NSRange(item.title.startIndex..., in: item.title)) != nil
    }

    // MARK: Spoilers

    /// Channels whose titles, pictures and lengths are hidden.
    var secrets: [Channel] = Features.saved("secretChannels") ?? [] { didSet { Self.save(secrets, "secretChannels") } }
    /// Videos someone wanted to see anyway, until the app ends.
    private var revealed: Set<String> = []

    func isSecret(_ item: Item?) -> Bool {
        guard let item, !secrets.isEmpty, item.kind != .channel, isOn(.spoilers), !revealed.contains(item.id) else { return false }
        return isSecret(item.channel)
    }

    func isSecret(_ channel: Channel?) -> Bool { channel.map { channel in secrets.contains { $0.isSame(as: channel) } } ?? false }

    func setSecret(_ channel: Channel, _ on: Bool) {
        secrets.removeAll { $0.isSame(as: channel) }
        if on { secrets.append(channel) }
    }

    func reveal(_ item: Item) { revealed.insert(item.id) }

    func title(of item: Item) -> String { isSecret(item) ? said("Title hidden, no spoilers") : item.title }

    // MARK: Folders

    struct Folder: Codable, Hashable, Identifiable {
        var id = UUID()
        var name = ""
        var channels: [Channel] = []

        func has(_ item: Item) -> Bool { item.channel.map { channel in channels.contains { $0.isSame(as: channel) } } ?? false }
    }

    var folders: [Folder] = Features.saved("folders") ?? [] { didSet { Self.save(folders, "folders") } }

    // MARK: Habits

    /// What someone chose for a channel.
    struct Habit: Codable, Hashable, Identifiable {
        var channel: Channel
        var speed: Double?
        /// A language, or nothing at all in the text for "Off".
        var captions: String?
        var id: String { channel.id ?? channel.name }
    }

    var habits: [Habit] = Features.saved("habits") ?? [] { didSet { Self.save(habits, "habits") } }

    func habit(for channel: Channel?) -> Habit? {
        guard let channel, isOn(.habits) else { return nil }
        return habits.first { $0.channel.isSame(as: channel) }
    }

    func remember(_ channel: Channel?, _ change: (inout Habit) -> Void) {
        guard let channel, isOn(.habits) else { return }
        var habit = habit(for: channel) ?? Habit(channel: channel)
        change(&habit)
        habits.removeAll { $0.channel.isSame(as: channel) }
        habits.append(habit)
        if habits.count > 200 { habits.removeFirst() }
    }

    // MARK: Captions and pauses

    /// The language of the second captions, or nothing.
    var second = UserDefaults.standard.string(forKey: "secondCaptions") ?? "" {
        didSet {
            UserDefaults.standard.set(second, forKey: "secondCaptions")
            PlayerModel.shared.loadSecond()
        }
    }
    var skipsSilence = UserDefaults.standard.bool(forKey: "skipsSilence") {
        didSet {
            UserDefaults.standard.set(skipsSilence, forKey: "skipsSilence")
            PlayerModel.shared.findPauses()
        }
    }

    // MARK: Saving

    private init() { pattern = Self.pattern(for: words) }

    /// The words, channels and folders of another profile. For the anonymous one there are none,
    /// and what somebody chooses there is gone afterwards.
    func openProfile() {
        words = Self.saved("hiddenWords") ?? []
        secrets = Self.saved("secretChannels") ?? []
        folders = Self.saved("folders") ?? []
        habits = Self.saved("habits") ?? []
        revealed = []
    }

    private static func saved<Value: Decodable>(_ key: String) -> Value? {
        (Profiles.shared.drawer.value(key) as? Data).flatMap { try? JSONDecoder().decode(Value.self, from: $0) }
    }

    private static func save(_ value: some Encodable, _ key: String) {
        Profiles.shared.drawer.set(try? JSONEncoder().encode(value), key)
    }
}

// MARK: Settings

/// Everything about lists: what is in them and what stays out.
struct ListsPage: View {
    @State private var features = Features.shared
    @State private var word = ""
    @AppStorage("newestFirst") private var newestFirst = true
    @AppStorage("suggests") private var suggests = true
    @State private var searches = Searches.shared
    @Environment(\.palette) private var palette
    @Environment(\.isGlass) private var isGlass

    var body: some View {
        Page(title: "Home and search") {
            Rows(title: "Find something to watch") {
                toggle("I have 20 minutes", "The clock on Home makes a mix that fits your time, and then stops.", features.toggle(.time))
                toggle("Folders for subscriptions", "Sort channels under Subscriptions. Each folder has its own new videos.", features.toggle(.folders))
            }
            Rows(title: "Subscriptions") {
                Toggle(isOn: $newestFirst) { Explained(name: "Newest first", words: "Sorted by when a video came out. Turned off, YouTube decides the order.") }
                    .toggleStyle(MaterialSwitch()).row(palette)
            }
            Rows(title: "Search") {
                Toggle(isOn: $suggests) { Explained(name: "Suggestions while you search", words: "YouTube gets the letters while you type, without your name, and says what fits.") }
                    .toggleStyle(MaterialSwitch()).row(palette)
                Toggle(isOn: $searches.isKept) { Explained(name: "Remember searches", words: "The last 12, on this iPhone only. Turning it off forgets them.") }
                    .toggleStyle(MaterialSwitch()).disabled(Profiles.shared.current.isAnonymous).row(palette)
            }
            Rows(title: "Hidden words") {
                toggle("Hide videos by their title", "On Home, under Subscriptions and below videos. Searching still finds them.", features.toggle(.words))
                if features.isOn(.words) {
                    HStack(spacing: 12) {
                        TextField("A word, like \"reaction\"", text: $word)
                            .font(.words)
                            .foregroundStyle(palette[.onSurface])
                            .submitLabel(.done)
                            .onSubmit(add)
                        Button(action: add) { Image(systemName: "plus") }
                            .buttonStyle(MaterialButton(height: 36, icon: true))
                            .disabled(trimmed.isEmpty)
                            .accessibilityLabel("Add")
                    }
                    .row(palette)
                    ForEach(features.words, id: \.self) { word in
                        removable(word) { features.words.removeAll { $0 == word } }
                    }
                }
            }
            Rows(title: "No spoilers") {
                toggle("Hide spoilers", "Titles, pictures and lengths of the channels you choose. Good for sports.", features.toggle(.spoilers))
                if features.isOn(.spoilers) {
                    if features.secrets.isEmpty {
                        Text("Hold a video, or open its channel, to choose \"No spoilers\".")
                            .font(.small)
                            .foregroundStyle(palette[.onSurfaceVariant])
                            .row(palette)
                    }
                    ForEach(features.secrets, id: \.self) { channel in
                        removable(channel.name) { features.setSecret(channel, false) }
                    }
                }
            }
        }
        .animation(Motion.spatial, value: features.words)
        .animation(Motion.spatial, value: features.secrets)
    }

    private var trimmed: String { word.trimmingCharacters(in: .whitespacesAndNewlines) }

    private func add() {
        guard !trimmed.isEmpty else { return }
        if !features.words.contains(where: { $0.caseInsensitiveCompare(trimmed) == .orderedSame }) { features.words.append(trimmed) }
        word = ""
    }

    private func toggle(_ name: String, _ words: String, _ isOn: Binding<Bool>) -> some View {
        Toggle(isOn: isOn) { Explained(name: name, words: words) }.toggleStyle(MaterialSwitch()).row(palette)
    }

    private func removable(_ name: String, _ remove: @escaping () -> Void) -> some View {
        HStack {
            Text(name).font(.words).foregroundStyle(palette[.onSurface])
            Spacer()
            Button(action: remove) { Image(systemName: "xmark") }
                .buttonStyle(MaterialButton(look: .plain, height: 36, icon: true))
                .accessibilityLabel("Remove \(name)")
        }
        .row(palette)
    }
}

/// The channels with a speed or captions of their own.
struct HabitsPage: View {
    @State private var features = Features.shared
    @Environment(\.palette) private var palette

    var body: some View {
        Page(title: "Remembered for channels") {
            if features.habits.isEmpty {
                Text("Nothing yet. Change the speed or the captions of a video, and its channel keeps them.")
                    .font(.words)
                    .foregroundStyle(palette[.onSurfaceVariant])
                    .padding(.horizontal, 16)
            } else {
                Rows(title: nil) {
                    ForEach(features.habits.reversed()) { habit in
                        HStack {
                            Explained(name: habit.channel.name, isOwn: false, words: words(habit))
                            Spacer()
                            Button { withAnimation(Motion.spatial) { features.habits.removeAll { $0.id == habit.id } } } label: { Image(systemName: "xmark") }
                                .buttonStyle(MaterialButton(look: .plain, height: 36, icon: true))
                                .accessibilityLabel("Forget \(habit.channel.name)")
                        }
                        .row(palette)
                    }
                }
                Button("Forget all") { withAnimation(Motion.spatial) { features.habits = [] } }.buttonStyle(MaterialButton())
            }
        }
    }

    private func words(_ habit: Features.Habit) -> String {
        var all: [String] = []
        if let speed = habit.speed { all.append(speed == 1 ? said("Normal speed") : "\(speed.formatted())×") }
        if let captions = habit.captions { all.append(captions.isEmpty ? said("No captions") : String(localized: "Captions: \(languageName(captions))")) }
        return all.joined(separator: " · ")
    }
}

func languageName(_ code: String) -> String {
    Locale.current.localizedString(forLanguageCode: code)?.localizedCapitalized ?? code
}

struct ShortsPage: View {
    @State private var router = Router.shared
    @State private var rest = ShortsBreak.shared
    @State private var watching = Watching.shared
    @AppStorage("hidesShorts") private var hidesShorts = false
    @Environment(\.palette) private var palette

    var body: some View {
        Page(title: "Shorts") {
            Rows(title: nil) {
                toggle("Shorts tab", "Adds Shorts to the dock, to swipe through one after the other.", Binding { router.has(.shorts) } set: { router.set(.shorts, isThere: $0) })
                toggle("Hide Shorts", "Leaves them out of every list.", $hidesShorts)
                toggle("Double tap to like", "Anywhere on a Short. Needs your account.", $watching.likesShortsByTap)
                ChoiceRow(name: "Quality", value: $watching.shortsHeight, all: [0, 2160, 1440, 1080, 720, 480, 360], words: WatchingPage.height)
            }
            Rows(title: "Break from Shorts") {
                toggle("Remind me to take a break", "Asks after some Shorts if you want to go on. Turned off, you can swipe as long as you like.", $rest.isOn.animation(Motion.spatial))
                if rest.isOn {
                    ChoiceRow(name: "Ask me after", value: $rest.after, all: [10, 20, 30, 50, 100]) { String(localized: "\($0) Shorts") }
                    ChoiceRow(name: "How long a break is", value: $rest.minutes, all: [1, 5, 10, 15, 30, 60], words: BreakCover.name)
                }
            }
            if rest.isOn {
                Text("After that many swipes PinchyPlay asks if you want to go on. If you take the break, the app is covered until it is over.")
                    .font(.small)
                    .foregroundStyle(palette[.onSurfaceVariant])
                    .padding(.horizontal, 16)
            }
        }
    }

    private func toggle(_ name: String, _ words: String, _ isOn: Binding<Bool>) -> some View {
        Toggle(isOn: isOn) { Explained(name: name, words: words) }.toggleStyle(MaterialSwitch()).row(palette)
    }
}
