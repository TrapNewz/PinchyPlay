// "Report a bug" and "Request a feature". Someone writes here, and GitHub's page opens with
// it filled in. They send it there with their own account: a key for GitHub inside the app
// could be taken out by anyone.

import RustTubeCore
import SwiftUI

struct ReportPage: View {
    enum Kind: String { case bug, idea }

    private struct Report: Encodable {
        var kind: String
        var title: String
        var what: String
        var device: String
    }

    private struct Answer: Decodable {
        var address: String
        var is_cut: Bool
    }

    let kind: Kind
    /// Kept until someone deletes it: GitHub can ask for a password first, or be left again.
    @AppStorage private var title: String
    @AppStorage private var what: String
    @State private var device = Self.phone
    @State private var wasCut = false
    @State private var failed = false
    @FocusState private var writes: Field?
    @Environment(\.palette) private var palette
    @Environment(\.isGlass) private var isGlass
    @Environment(\.openURL) private var openURL

    private enum Field { case title, what, device }

    init(kind: Kind) {
        self.kind = kind
        _title = AppStorage(wrappedValue: "", "report.\(kind.rawValue).title")
        _what = AppStorage(wrappedValue: "", "report.\(kind.rawValue).what")
    }

    private var isEmpty: Bool { what.allSatisfy(\.isWhitespace) }

    var body: some View {
        Page(title: kind == .bug ? "Report a bug" : "Request a feature") {
            VStack(alignment: .leading, spacing: 14) {
                field("Title", $title, .title, lines: 1...3)
                field(kind == .bug ? "What did you do, and what happened?" : "What should it do, and what do you need it for?", $what, .what, lines: 6...16)
                field("Version and device", $device, .device, lines: 1...3)
            }
            Text("GitHub opens with this filled in. You send it there with your own account, and everybody can read it. Nothing is sent before that.")
                .font(.small)
                .foregroundStyle(palette[.onSurfaceVariant])
                .padding(.horizontal, 16)
            HStack(spacing: 10) {
                Button(action: open) { Label("Open GitHub", systemImage: "arrow.up.right") }
                    .buttonStyle(MaterialButton(look: .filled))
                    .disabled(isEmpty)
                if !title.isEmpty || !what.isEmpty {
                    Button("Delete") { withAnimation(Motion.spatial) { (title, what, wasCut) = ("", "", false) } }
                        .buttonStyle(MaterialButton())
                        .transition(.scale(scale: 0.8).combined(with: .opacity))
                }
            }
            .animation(Motion.spatial, value: title.isEmpty && what.isEmpty)
            if wasCut || failed {
                Text(said(failed ? "GitHub can't be opened right now." : "That is too long for GitHub's page. The whole text is copied: paste it there."))
                    .font(.small)
                    .foregroundStyle(palette[.onSurface])
                    .padding(.horizontal, 16)
                    .transition(.opacity)
            }
        }
        .scrollDismissesKeyboard(.interactively)
    }

    private func field(_ name: String, _ words: Binding<String>, _ field: Field, lines: ClosedRange<Int>) -> some View {
        TextField(said(name), text: words, axis: .vertical)
            .lineLimit(lines)
            .focused($writes, equals: field)
            .font(.words)
            .foregroundStyle(palette[.onSurface])
            .padding(.horizontal, 18)
            .padding(.vertical, 14)
            .background(isGlass ? Color.primary.opacity(0.08) : palette[.surfaceContainer], in: RoundedRectangle(cornerRadius: 24, style: .continuous))
            .contentShape(Rectangle())
            .onTapGesture { writes = field }
            .accessibilityLabel(said(name))
    }

    private func open() {
        writes = nil
        let report = Report(kind: kind.rawValue, title: title, what: what, device: device)
        guard let input = try? JSONEncoder().encode(report), let page: Answer = Core.value(rt_issue, input), let url = URL(string: page.address) else {
            return failed = true
        }
        if page.is_cut { UIPasteboard.general.string = what }
        withAnimation(Motion.effect) { (wasCut, failed) = (page.is_cut, false) }
        openURL(url) { isOpen in withAnimation(Motion.effect) { failed = !isOpen } }
    }

    /// Only what helps to find a bug. No name, no account, nothing that was watched.
    private static var phone: String {
        var about = utsname()
        uname(&about)
        let model = withUnsafeBytes(of: about.machine) { String(decoding: $0.prefix { $0 != 0 }, as: UTF8.self) }
        let build = Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? ""
        return "PinchyPlay \(Updates.mine) (\(build)), \(model), \(UIDevice.current.systemName) \(UIDevice.current.systemVersion)"
    }
}
