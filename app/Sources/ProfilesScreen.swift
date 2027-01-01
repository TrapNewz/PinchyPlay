// The profiles on the iPhone: on the page You, on a page of their own, and the question at the start.

import SwiftUI

extension Profiles {
    /// Everything on the screen ends, while the old profile is still the open one.
    func leaveScreens() {
        Saving.shared.leaveProfile()
        PlayerModel.shared.leaveProfile()
        ShortsModel.shared.leaveProfile()
        Ahead.shared.leaveProfile()
        Router.shared.leaveProfile()
    }

    /// The new one is there, and its screens aren't yet.
    func openScreens() {
        Features.shared.openProfile()
        // Whoever was asked a moment ago knows it.
        guard !isAsking else { return }
        let words = current.isAnonymous ? said("Anonymous: nothing is saved") : String(localized: "Watching as \(current.name)")
        Saving.shared.tell(words, current.isAnonymous ? "sunglasses" : "person.crop.circle")
    }

    /// `stays` on You, for a new one that wants to sign in.
    func open(_ profile: Profile, stays: Bool = false) {
        Router.shared.lands = stays ? .you : nil
        choose(profile)
    }
}

// MARK: The start

/// Who is there comes first, then everything else. The app is built anew for each profile, so that
/// no page can keep something of the last one.
struct Entrance<Content: View>: View {
    @ViewBuilder var main: Content
    @State private var profiles = Profiles.shared
    @Environment(\.scenePhase) private var phase
    @Environment(\.palette) private var palette

    var body: some View {
        ZStack {
            Ground().ignoresSafeArea()
            if profiles.isAsking {
                ProfileChooser().transition(.opacity)
            } else if !profiles.isChanging {
                main.id(profiles.round).transition(.asymmetric(insertion: .opacity, removal: .identity))
            }
        }
        .animation(Motion.effect, value: profiles.isAsking)
        .animation(Motion.effect, value: profiles.isChanging)
        .overlay { if profiles.current.isAnonymous, phase == .background { cover } }
    }

    /// iOS takes a picture of an app that is left, for the list of open apps.
    private var cover: some View {
        ZStack {
            Ground()
            Image(systemName: "sunglasses.fill").font(.system(size: 64)).foregroundStyle(palette[.primary])
        }
        .ignoresSafeArea()
        .accessibilityHidden(true)
    }
}

private struct ProfileChooser: View {
    @State private var profiles = Profiles.shared
    @State private var chosen: String?
    @Environment(\.palette) private var palette

    var body: some View {
        GeometryReader { area in
            ScrollView {
                VStack(spacing: 36) {
                    Text("Who's watching?")
                        .font(.headline1)
                        .foregroundStyle(palette[.onSurface])
                        .multilineTextAlignment(.center)
                        .accessibilityAddTraits(.isHeader)
                    InTheMiddle {
                        ForEach(Array((profiles.all + [.anonymous]).enumerated()), id: \.element.id) { place, profile in
                            Button {
                                chosen = profile.id
                                profiles.choose(profile)
                            } label: {
                                FaceWithName(profile: profile, size: 88, isWaiting: profiles.isChanging && chosen == profile.id)
                            }
                            .buttonStyle(Soft(scale: 0.94))
                            .rises(place)
                        }
                    }
                    .frame(maxWidth: 520)
                    .disabled(profiles.isChanging)
                }
                .padding(24)
                .frame(maxWidth: .infinity, minHeight: area.size.height)
            }
            .scrollBounceBehavior(.basedOnSize)
        }
        .sensoryFeedback(.selection, trigger: chosen)
    }
}

/// Rows as even as they get, each in the middle: a grid would leave two faces on the left.
private struct InTheMiddle: Layout {
    private typealias Row = [(view: LayoutSubview, height: CGFloat)]
    private let side: CGFloat = 104
    private let gaps = CGSize(width: 16, height: 28)

    private func lines(_ views: Subviews, in space: CGFloat) -> [Row] {
        let fits = max(1, Int((space + gaps.width + 0.5) / (side + gaps.width)))
        let count = max(1, (views.count + fits - 1) / fits)
        let each = max(1, (views.count + count - 1) / count)
        let all: Row = views.map { ($0, $0.sizeThatFits(ProposedViewSize(width: side, height: nil)).height) }
        return stride(from: 0, to: all.count, by: each).map { Array(all[$0 ..< min($0 + each, all.count)]) }
    }

    private func height(of row: Row) -> CGFloat { row.map(\.height).max() ?? 0 }

    private func width(of row: Row) -> CGFloat { CGFloat(row.count) * (side + gaps.width) - gaps.width }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let all = lines(subviews, in: min(proposal.width ?? 520, 520))
        let heights = all.map { height(of: $0) }.reduce(0, +) + gaps.height * CGFloat(max(0, all.count - 1))
        return CGSize(width: all.map { width(of: $0) }.max() ?? 0, height: heights)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var top = bounds.minY
        for row in lines(subviews, in: bounds.width) {
            var middle = bounds.midX - width(of: row) / 2 + side / 2
            for (view, _) in row {
                view.place(at: CGPoint(x: middle, y: top), anchor: .top, proposal: ProposedViewSize(width: side, height: nil))
                middle += side + gaps.width
            }
            top += height(of: row) + gaps.height
        }
    }
}

// MARK: The picture of a profile

/// Its color and the first letter of its name.
struct Face: View {
    var profile: Profile
    var size: CGFloat = 40
    @Environment(\.palette) private var palette

    var body: some View {
        // Black and white has no other color at all.
        let isPlain = ThemeStore.shared.isAlwaysBlack
        Circle()
            .fill(isPlain ? palette[.surfaceHighest] : profile.paint)
            .frame(width: size, height: size)
            .overlay {
                Group {
                    if profile.isAnonymous {
                        Image(systemName: "sunglasses.fill").font(.system(size: size * 0.4, weight: .medium))
                    } else {
                        Text(verbatim: profile.letter).font(.custom("GoogleSansFlex-Regular", fixedSize: size * 0.44).weight(.semibold))
                    }
                }
                .foregroundStyle(isPlain ? palette[.onSurface] : .white)
            }
            .accessibilityHidden(true)
    }
}

private struct FaceWithName: View {
    var profile: Profile
    var size: CGFloat
    /// The open one has a ring.
    var isOpen = false
    var isWaiting = false
    @Environment(\.palette) private var palette

    var body: some View {
        VStack(spacing: 10) {
            Face(profile: profile, size: size)
                .overlay { if isWaiting { ZStack { Circle().fill(.black.opacity(0.45)); Loader(size: size * 0.5) } } }
                .padding(5)
                .overlay { Circle().strokeBorder(palette[.primary], lineWidth: 3).opacity(isOpen ? 1 : 0) }
            Text(verbatim: profile.title)
                .font(.google(13, isOpen ? .semibold : .regular, like: .footnote))
                .foregroundStyle(palette[isOpen ? .onSurface : .onSurfaceVariant])
                .lineLimit(2)
                .multilineTextAlignment(.center)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(profile.title)
        .accessibilityAddTraits(isOpen ? [.isButton, .isSelected] : .isButton)
    }
}

// MARK: On the page You

/// All of them in a row. A tap opens one, a tap on the open one changes its name or color.
struct ProfilesCard: View {
    @State private var profiles = Profiles.shared
    @State private var sheet = SheetState()
    /// A name below needs more room with larger letters.
    @ScaledMetric(relativeTo: .footnote) private var width: CGFloat = 76
    @Environment(\.palette) private var palette

    var body: some View {
        Rows(title: "Profiles") {
            ScrollViewReader { row in
                ScrollView(.horizontal) {
                    HStack(alignment: .top, spacing: 6) {
                        ForEach(profiles.all + [.anonymous]) { profile in
                            let isOpen = profile.id == profiles.current.id
                            Button {
                                if !isOpen { profiles.open(profile) } else if profile.isAnonymous { Router.shared.show(.profiles) } else { sheet.edited = profile }
                            } label: {
                                FaceWithName(profile: profile, size: 54, isOpen: isOpen).frame(width: width)
                            }
                            .buttonStyle(Soft(scale: 0.92))
                            .accessibilityHint(isOpen ? "" : said("Opens this profile"))
                        }
                        if profiles.all.count < Profiles.most { new }
                    }
                }
                .scrollIndicators(.hidden)
                .contentMargins(.horizontal, 10, for: .scrollContent)
                // With many of them the open one could be outside.
                .onAppear { row.scrollTo(profiles.current.id, anchor: .center) }
            }
            .padding(.vertical, 14)
            .frame(maxWidth: .infinity)
            .modifier(RowPaper(color: palette[.surfaceContainer]))
            Button { Router.shared.show(.profiles) } label: {
                HStack(spacing: 16) {
                    Image(systemName: "person.2.badge.gearshape").font(.system(size: 19)).foregroundStyle(palette[.primary]).frame(width: 28)
                    Explained(name: "Manage profiles", words: "Names, colors, and how the app starts")
                    Spacer()
                    Image(systemName: "chevron.right").font(.system(size: 13, weight: .bold)).foregroundStyle(palette[.outline])
                }
                .row(palette)
            }
            .buttonStyle(Soft(scale: 0.985))
        }
        .modifier(ProfileSheets(state: $sheet))
    }

    private var new: some View {
        Button { sheet.addNew() } label: {
            VStack(spacing: 10) {
                Circle()
                    .strokeBorder(palette[.outline], style: StrokeStyle(lineWidth: 2, dash: [5, 5]))
                    .frame(width: 54, height: 54)
                    .overlay { Image(systemName: "plus").font(.system(size: 20, weight: .semibold)).foregroundStyle(palette[.primary]) }
                    .padding(5)
                Text("New").font(.google(13, like: .footnote)).foregroundStyle(palette[.onSurfaceVariant])
            }
            .frame(width: width)
        }
        .buttonStyle(Soft(scale: 0.92))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("New profile")
        .accessibilityAddTraits(.isButton)
    }
}

/// In place of the card for signing in.
struct AnonymousCard: View {
    @State private var profiles = Profiles.shared
    @Environment(\.palette) private var palette

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Label("You are anonymous", systemImage: "sunglasses.fill").font(.title1)
            Text("Nobody is signed in, and nothing you search for or watch is saved here. YouTube and your network still see your connection.").font(.words)
            Button { profiles.open(profiles.before) } label: { Text("Back to \(profiles.before.name)") }.buttonStyle(MaterialButton(look: .filled))
        }
        .foregroundStyle(palette[.onSecondaryContainer])
        .padding(20)
        .frame(maxWidth: .infinity, alignment: .leading)
        .paper(palette[.secondaryContainer], in: RoundedRectangle(cornerRadius: 28, style: .continuous), tint: 0.3)
    }
}

// MARK: Making and changing one

/// What the sheet is open for, and what happens once it is closed: a sheet must not be on the
/// screen while the app is built anew under it.
struct SheetState {
    /// A new one has no id yet.
    var edited: Profile?
    var opens: Profile?
    var removes: Profile?

    @MainActor
    mutating func addNew() {
        edited = Profile(id: "", name: Profiles.shared.freeName, color: Profiles.shared.freeColor)
    }
}

private struct ProfileSheets: ViewModifier {
    @Binding var state: SheetState

    func body(content: Content) -> some View {
        content.sheet(item: $state.edited, onDismiss: closed) { profile in
            ProfileSheet(profile: profile) { state.opens = $0 } removes: { state.removes = $0 }
                .themed()
                .presentationDetents([.medium, .large])
                .presentationDragIndicator(.visible)
                .presentationCornerRadius(32)
        }
    }

    private func closed() {
        let (opens, removes) = (state.opens, state.removes)
        state = SheetState()
        if let opens { Profiles.shared.open(opens, stays: true) }
        if let removes { Profiles.shared.remove(removes) }
    }
}

private struct ProfileSheet: View {
    @State var profile: Profile
    var opens: (Profile) -> Void
    var removes: (Profile) -> Void
    @State private var isRemoving = false
    @Environment(\.palette) private var palette
    @Environment(\.isGlass) private var isGlass
    @Environment(\.dismiss) private var dismiss

    private var isNew: Bool { profile.id.isEmpty }

    var body: some View {
        ScrollView {
            VStack(spacing: 22) {
                HStack {
                    Text(isNew ? "New profile" : "Change profile").font(.title1).foregroundStyle(palette[.onSurface]).accessibilityAddTraits(.isHeader)
                    Spacer()
                    Button("Save") { save() }.buttonStyle(MaterialButton(look: .filled))
                }
                Face(profile: profile, size: 84).animation(Motion.effect, value: profile.color)
                TextField("Name", text: $profile.name)
                    .font(.words)
                    .foregroundStyle(palette[.onSurface])
                    .autocorrectionDisabled()
                    .submitLabel(.done)
                    .padding(.horizontal, 18)
                    .frame(minHeight: 50)
                    .background(isGlass ? Color.primary.opacity(0.08) : palette[.surfaceHighest], in: Capsule())
                if !ThemeStore.shared.isAlwaysBlack { colors }
                if isNew {
                    Text("It gets its own YouTube sign-in, history, searches and recommendations.")
                        .font(.small)
                        .foregroundStyle(palette[.onSurfaceVariant])
                        .multilineTextAlignment(.center)
                } else if Profiles.shared.canRemove(profile) {
                    Button("Remove profile") { isRemoving = true }.buttonStyle(MaterialButton())
                        .confirmationDialog("Remove \(profile.name)?", isPresented: $isRemoving, titleVisibility: .visible) {
                            Button("Remove", role: .destructive) {
                                removes(profile)
                                dismiss()
                            }
                        } message: {
                            Text("Its sign-in, history, searches, folders and places in videos are deleted from this iPhone. What is in its YouTube account stays there.")
                        }
                }
            }
            .padding(.horizontal, 20)
            .padding(.top, 24)
            .padding(.bottom, 20)
        }
        .scrollBounceBehavior(.basedOnSize)
        .sheetPaper(palette[.surfaceContainer])
        .onChange(of: profile.name) { if profile.name.count > 24 { profile.name = String(profile.name.prefix(24)) } }
    }

    private var colors: some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible()), count: 4), spacing: 14) {
            ForEach(Profile.colors.indices, id: \.self) { color in
                let isOn = color == profile.color
                Button { profile.color = color } label: {
                    Circle()
                        .fill(Color(hex: Profile.colors[color]))
                        .frame(width: 44, height: 44)
                        .overlay { if isOn { Image(systemName: "checkmark").font(.system(size: 17, weight: .bold)).foregroundStyle(.white) } }
                        .padding(4)
                        .overlay { Circle().strokeBorder(palette[.primary], lineWidth: 2).opacity(isOn ? 1 : 0) }
                }
                .buttonStyle(Soft(scale: 0.88))
                .accessibilityLabel("Color \(color + 1)")
                .accessibilityAddTraits(isOn ? .isSelected : [])
            }
        }
        .sensoryFeedback(.selection, trigger: profile.color)
    }

    private func save() {
        let name = profile.name.trimmingCharacters(in: .whitespacesAndNewlines)
        // Somebody who types nothing still gets a profile with a name.
        profile.name = !name.isEmpty ? name : isNew ? Profiles.shared.freeName : Profiles.shared.all.first { $0.id == profile.id }?.name ?? ""
        if isNew { opens(Profiles.shared.add(profile.name, color: profile.color)) } else { Profiles.shared.change(profile) }
        dismiss()
    }
}

// MARK: The page

struct ProfilesPage: View {
    @State private var profiles = Profiles.shared
    @State private var account = Account.shared
    @State private var sheet = SheetState()
    @Environment(\.palette) private var palette

    var body: some View {
        Page(title: "Profiles") {
            Rows(title: "Who uses PinchyPlay") {
                ForEach(profiles.all) { profile in
                    Button { sheet.edited = profile } label: {
                        HStack(spacing: 16) {
                            Face(profile: profile, size: 44)
                            VStack(alignment: .leading, spacing: 3) {
                                Text(verbatim: profile.name).font(.title2).foregroundStyle(palette[.onSurface])
                                Text(state(of: profile)).font(.small).foregroundStyle(palette[.onSurfaceVariant])
                            }
                            .multilineTextAlignment(.leading)
                            Spacer()
                            Image(systemName: "pencil").font(.system(size: 16, weight: .semibold)).foregroundStyle(palette[.outline])
                        }
                        .row(palette)
                        .accessibilityElement(children: .combine)
                    }
                    .buttonStyle(Soft(scale: 0.985))
                    .accessibilityHint("Name, color, remove")
                }
                if profiles.all.count < Profiles.most {
                    Button { sheet.addNew() } label: {
                        HStack(spacing: 16) {
                            Image(systemName: "plus").font(.system(size: 19, weight: .semibold)).foregroundStyle(palette[.primary]).frame(width: 44, height: 28)
                            Text("New profile").font(.title2).foregroundStyle(palette[.onSurface])
                            Spacer()
                        }
                        .row(palette)
                    }
                    .buttonStyle(Soft(scale: 0.985))
                }
            }
            if profiles.isShown {
                Rows(title: "When PinchyPlay starts") {
                    choice(.last, "Use the last profile", "Opens the one you used last, also the anonymous one.")
                    choice(.ask, "Ask which profile", "Only after the app was really closed, not each time you come back to it.")
                }
                .transition(.opacity)
            }
            Rows(title: "On the page You") {
                Toggle(isOn: $profiles.isShown.animation(Motion.effect)) {
                    Explained(name: "Profiles on the You page", words: "Turned off, nobody is asked at the start, and Profiles moves down to App on that page. Nothing in them is lost.")
                }
                .toggleStyle(MaterialSwitch())
                .row(palette)
            }
            Rows(title: "Good to know") {
                Explained(name: "What each profile has for itself", words: "Its YouTube sign-in, history, searches, recommendations, folders, hidden words, and what is remembered for a channel. The look of the app and the player are the same for all.").row(palette)
                Explained(name: "Anonymous", words: "Nobody is signed in there, and the app keeps nothing: no history, no searches, no places in videos. YouTube, your internet provider and your network still see your connection, so it doesn't hide you from them.").row(palette)
            }
        }
        .modifier(ProfileSheets(state: $sheet))
    }

    private func state(of profile: Profile) -> String {
        let account = said(account.isSignedIn(in: profile) ? "Signed in to YouTube" : "Not signed in")
        return profile.id == profiles.current.id ? "\(said("Open now")) · \(account)" : account
    }

    private func choice(_ start: Profiles.Start, _ name: String, _ words: String) -> some View {
        let isOn = profiles.start == start
        return Button { withAnimation(Motion.spatialFast) { profiles.start = start } } label: {
            HStack(spacing: 16) {
                Explained(name: name, words: words)
                Spacer(minLength: 8)
                Image(systemName: isOn ? "checkmark.circle.fill" : "circle")
                    .font(.system(size: 24))
                    .foregroundStyle(palette[isOn ? .primary : .outline])
                    .contentTransition(.symbolEffect(.replace))
            }
            .row(palette)
        }
        .buttonStyle(Soft(scale: 0.985))
        .sensoryFeedback(.selection, trigger: isOn)
        .accessibilityAddTraits(isOn ? .isSelected : [])
    }
}
