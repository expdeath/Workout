import SwiftUI

// Building blocks shared by the screens — the SwiftUI twins of
// index.css's .card, .label-caps, .tab-header, .pill, .chip and friends.

/// `.card` — raised panel.
struct CoachCard<Content: View>: View {
    var stroke: Color = Theme.border
    var padding: CGFloat = 16
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 8) { content }
            .padding(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Theme.bgCard)
            .overlay(RoundedRectangle(cornerRadius: Theme.radius).stroke(stroke))
            .clipShape(RoundedRectangle(cornerRadius: Theme.radius))
    }
}

/// `.label-caps` — small tracked uppercase section label.
struct CardLabel: View {
    let text: String
    var color: Color = Theme.muted
    var body: some View { Text(text).capsLabel(color) }
}

/// Section label with an optional amber action/annotation on the right.
struct SectionHead: View {
    let title: String
    var trailing: String? = nil
    var trailingColor: Color = Theme.amberText
    var action: (() -> Void)? = nil

    var body: some View {
        HStack {
            Text(title).capsLabel()
            Spacer()
            if let trailing {
                if let action {
                    Button(action: action) { Text(trailing).capsLabel(trailingColor, size: 12) }
                } else {
                    Text(trailing).capsLabel(trailingColor, size: 12)
                }
            }
        }
    }
}

/// Initials in an amber circle.
struct Avatar: View {
    let name: String
    var size: CGFloat = 32
    var body: some View {
        let initials = name.split(separator: " ").prefix(2).compactMap(\.first).map(String.init).joined().uppercased()
        Text(initials.isEmpty ? "?" : initials)
            .font(Theme.head(size * 0.45, weight: .bold))
            .foregroundStyle(Theme.onAmber)
            .frame(width: size, height: size)
            .background(Theme.amber)
            .clipShape(Circle())
    }
}

/// A 44pt tap target around an SF Symbol.
struct IconButton: View {
    let icon: String
    let label: String
    var color: Color = Theme.muted
    var word = ""
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            VStack(spacing: 3) {
                Image(systemName: icon).font(.system(size: word.isEmpty ? 18 : 16, weight: .medium))
                if !word.isEmpty { Caption(word, color: color, size: 10.5) }
            }
                .foregroundStyle(color)
                .frame(width: 40, height: 44)
        }
        .accessibilityLabel(label)
    }
}

/// Rounded-square icon well (rows, tiles, record lines).
struct IconWell: View {
    let icon: String
    var tint: Color = Theme.amberText
    var size: CGFloat = 36
    var body: some View {
        Image(systemName: icon).font(.system(size: size * 0.46, weight: .semibold))
            .foregroundStyle(tint)
            .frame(width: size, height: size)
            .background(Theme.bgHigh)
            .clipShape(RoundedRectangle(cornerRadius: Theme.radiusSm))
    }
}

/// `.status-pill` — dot + caps text on a tinted capsule.
struct StatusPill: View {
    let text: String
    var color: Color = Theme.green
    var dot = true
    var body: some View {
        HStack(spacing: 6) {
            if dot { Circle().fill(color).frame(width: 6, height: 6) }
            Text(text).capsLabel(color, size: 12)
        }
        .padding(.horizontal, 10).padding(.vertical, 5)
        .background(color.opacity(0.12))
        .clipShape(Capsule())
    }
}

/// Centered big number over a caps label (Today's three stats).
struct StatBlock: View {
    let value: String
    let label: String
    var color: Color = Theme.text
    var body: some View {
        VStack(spacing: 4) {
            Text(value).font(Theme.head(38, weight: .bold)).foregroundStyle(color).lineLimit(1).minimumScaleFactor(0.6)
            Text(label).capsLabel(Theme.muted, size: 11).lineLimit(1).minimumScaleFactor(0.8)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 16)
        .background(Theme.bgCard)
        .overlay(RoundedRectangle(cornerRadius: Theme.radius).stroke(Theme.border))
        .clipShape(RoundedRectangle(cornerRadius: Theme.radius))
    }
}

/// Thin rounded progress bar.
struct ProgressLine: View {
    let fraction: Double
    var color: Color = Theme.amber
    var height: CGFloat = 6
    var body: some View {
        GeometryReader { geo in
            ZStack(alignment: .leading) {
                Capsule().fill(Theme.bgInput)
                Capsule().fill(color).frame(width: geo.size.width * min(max(fraction, 0), 1))
            }
        }
        .frame(height: height)
    }
}

/// 8 WEEKS · 3 MONTHS · YEAR style segmented switch — a glass track with
/// an amber thumb that slides to the choice.
struct SegmentedTabs: View {
    let options: [(value: String, label: String)]
    @Binding var value: String
    @Namespace private var thumb

    var body: some View {
        HStack(spacing: 4) {
            ForEach(options, id: \.value) { opt in
                let on = opt.value == value
                Button {
                    withAnimation(.snappy(duration: 0.28)) { value = opt.value }
                } label: {
                    Text(opt.label).capsLabel(on ? Theme.onAmber : Theme.muted, size: 12)
                        .frame(maxWidth: .infinity).padding(.vertical, 9)
                        .background {
                            if on { Capsule().fill(Theme.amber).matchedGeometryEffect(id: "thumb", in: thumb) }
                        }
                        .contentShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(on ? .isSelected : [])
            }
        }
        .padding(4)
        .glassEffect(.regular, in: .capsule)
    }
}

/// Square launcher tile: just the picture (VoiceOver reads the name).
struct LaunchTile: View {
    let icon: String
    let label: String
    /// the word shown under the icon, when `label` is too long for it
    var word: String? = nil
    var tint: Color = Theme.amberText
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            VStack(spacing: 4) {
                Image(systemName: icon).font(.system(size: 22, weight: .medium)).foregroundStyle(tint).frame(height: 26)
                Caption(word ?? label, color: Theme.textBody)
            }
                .frame(maxWidth: .infinity).frame(height: 62)
            .background(Theme.bgCard)
            .overlay(RoundedRectangle(cornerRadius: Theme.radius).stroke(Theme.border))
            .clipShape(RoundedRectangle(cornerRadius: Theme.radius))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }
}

/// A round glass button: an icon, and its word inside when there is one.
struct RoundIconButton: View {
    let icon: String
    let label: String
    var size: CGFloat = 46
    var color: Color = Theme.amberText
    var word = ""
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            VStack(spacing: 1) {
                Image(systemName: icon).font(.system(size: size * (word.isEmpty ? 0.36 : 0.3), weight: .bold)).foregroundStyle(color)
                if !word.isEmpty { Caption(word, color: Theme.textBody, size: size * 0.19).padding(.horizontal, 3) }
            }
                .frame(width: size, height: size)
                .glassEffect(.regular.interactive(), in: .circle)
                .contentShape(Circle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }
}

/// A workout as a picture: the muscles it works lit up on a body, its name
/// and a few icons. `list` can be unfolded with the chevron.
struct WorkoutCard<Badges: View, Corner: View, Actions: View>: View {
    let name: String
    /// names, for the picture (or the session itself: a run shows a runner)
    var exercises: [String] = []
    var session: Session?
    var list: [SavedWorkout.Exercise] = []
    var color: Color = Theme.amber
    @ViewBuilder var badges: Badges
    @ViewBuilder var corner: Corner
    @ViewBuilder var actions: Actions
    @State private var open = false

    var body: some View {
        CoachCard(padding: 14) {
            HStack(spacing: 16) {
                if let session { SessionPicture(session: session, height: 136, color: color) } else { BodyPair.works(exercises, height: 136, color: color) }
                VStack(alignment: .leading, spacing: 8) {
                    HStack(alignment: .top, spacing: 2) {
                        Text(name).font(Theme.head(24, weight: .bold)).textCase(.uppercase).tracking(0.5)
                            .foregroundStyle(Theme.text).lineLimit(2).minimumScaleFactor(0.8).padding(.top, 6)
                        Spacer(minLength: 0)
                        corner
                    }
                    Wrap(spacing: 12, lineSpacing: 8) { badges }
                    Spacer(minLength: 0)
                    HStack(alignment: .bottom) {
                        if !list.isEmpty {
                            Button { withAnimation(.snappy(duration: 0.25)) { open.toggle() } } label: {
                                HStack(spacing: 6) {
                                    Image(systemName: "list.bullet").font(.system(size: 14, weight: .semibold))
                                    Text("\(list.count)").font(Theme.head(17, weight: .bold))
                                    Caption("exercises")
                                    Image(systemName: "chevron.down").font(.system(size: 10, weight: .bold)).rotationEffect(.degrees(open ? 180 : 0))
                                }
                                .foregroundStyle(Theme.muted).frame(height: 40).contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(open ? "Hide the exercises" : "Show the \(list.count) exercises")
                        }
                        Spacer(minLength: 0)
                        actions
                    }
                }
                .frame(minHeight: 136)
            }
            if open { ExerciseSummary(exercises: list) }
        }
    }
}

/// The same picture for the same thing everywhere.
enum Icon {
    static let effort = "gauge.with.dots.needle.67percent"
    static let sets = "square.stack.3d.up"
    static let rest = "timer"
    static let volume = "scalemass"
}

/// `.chip` — small pill button.
struct Chip: View {
    let title: String
    var on = false
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Text(title).capsLabel(on ? Theme.onAmber : Theme.textBody, size: 12).lineLimit(1).fixedSize()
                .padding(.horizontal, 12).padding(.vertical, 7)
                .background(on ? Theme.amber : Theme.bgPill)
                .clipShape(Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

/// A grouped settings row: icon well, title + subtitle, value, chevron.
struct SettingsRow<Trailing: View>: View {
    let icon: String
    var tint: Color = Theme.amberText
    let title: String
    var subtitle: String? = nil
    var action: (() -> Void)? = nil
    @ViewBuilder var trailing: Trailing

    var body: some View {
        let row = HStack(spacing: 14) {
            IconWell(icon: icon, tint: tint)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(Theme.body(16, weight: .medium)).foregroundStyle(Theme.text).lineLimit(1).minimumScaleFactor(0.7)
                if let subtitle, !subtitle.isEmpty {
                    Text(subtitle).font(Theme.meta(13)).foregroundStyle(Theme.muted).lineLimit(1)
                }
            }
            Spacer(minLength: 6)
            trailing
            if action != nil {
                Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Theme.dim)
            }
        }
        .padding(.horizontal, 14).padding(.vertical, 12)
        .contentShape(Rectangle())
        if let action {
            Button(action: action) { row }.buttonStyle(.plain)
        } else {
            row
        }
    }
}

extension SettingsRow where Trailing == EmptyView {
    init(icon: String, tint: Color = Theme.amberText, title: String, subtitle: String? = nil, action: (() -> Void)? = nil) {
        self.init(icon: icon, tint: tint, title: title, subtitle: subtitle, action: action) { EmptyView() }
    }
}

/// A rounded group of SettingsRows with inset hairlines between them.
struct RowGroup<Content: View>: View {
    @ViewBuilder var content: Content
    var body: some View {
        VStack(spacing: 0) {
            _VariadicView.Tree(DividedLayout()) { content }
        }
        .background(Theme.bgCard)
        .overlay(RoundedRectangle(cornerRadius: Theme.radius).stroke(Theme.border))
        .clipShape(RoundedRectangle(cornerRadius: Theme.radius))
    }

    private struct DividedLayout: _VariadicView_MultiViewRoot {
        func body(children: _VariadicView.Children) -> some View {
            ForEach(children) { child in
                child
                if child.id != children.last?.id {
                    Rectangle().fill(Theme.border).frame(height: 1).padding(.leading, 64)
                }
            }
        }
    }
}

/// `.chat-bubble` (coach, left) / `.chat-bubble--user` (right).
struct ChatBubble: View {
    let text: String
    var user = false
    var body: some View {
        HStack {
            if user { Spacer(minLength: 40) }
            Text(text)
                .font(Theme.body(15))
                .foregroundStyle(user ? Theme.onAmber : Theme.textBody)
                .padding(.horizontal, 13).padding(.vertical, 10)
                .background(user ? Theme.amber : Theme.bgCard)
                .clipShape(RoundedRectangle(cornerRadius: 14))
                .textSelection(.enabled)
            if !user { Spacer(minLength: 40) }
        }
    }
}

/// Text input + ↑ send button, used by both chats — a glass capsule with
/// an amber glass send button beside it.
struct ChatInputRow: View {
    @Binding var text: String
    var placeholder: String
    var busy: Bool
    var send: () -> Void

    private var canSend: Bool { !busy && !text.trimmingCharacters(in: .whitespaces).isEmpty }

    var body: some View {
        HStack(spacing: 10) {
            // single line: Return sends, like the web app
            TextField("", text: Binding(get: { text }, set: { text = String($0.prefix(500)) }),
                      prompt: Text(placeholder).foregroundStyle(Theme.dim))
                .font(Theme.body(16))
                .accessibilityIdentifier("chat-input")
                .submitLabel(.send)
                .onSubmit(send)
                .padding(.horizontal, 16).padding(.vertical, 12)
                .glassEffect(.regular.interactive(), in: .capsule)
            // its own glass button — sharing a GlassEffectContainer with the
            // field merged the two shapes and the field took the tap
            Button(action: send) {
                Image(systemName: "arrow.up").font(.system(size: 17, weight: .bold))
                    .frame(width: 30, height: 30)
            }
            .buttonStyle(.glassProminent)
            .buttonBorderShape(.circle)
            .tint(Theme.amber)
            .foregroundStyle(Theme.onAmber)
            .disabled(!canSend)
            .accessibilityLabel("Send")
            .accessibilityIdentifier("chat-send")
        }
    }
}

/// Number field used for set inputs (kg / reps / min / km).
struct SetField: View {
    let value: String
    let placeholder: String
    var decimal = true
    let set: (String) -> Void

    var body: some View {
        TextField("", text: Binding(get: { value }, set: set), prompt: Text(placeholder).foregroundStyle(Theme.dim))
            .keyboardType(decimal ? .decimalPad : .numberPad)
            .multilineTextAlignment(.center)
            .font(Theme.data(19))
            .frame(maxWidth: 76)
            .padding(.vertical, 7)
            .background(Theme.bgInput)
            .overlay(RoundedRectangle(cornerRadius: Theme.radiusSm).stroke(Theme.borderDim))
            .clipShape(RoundedRectangle(cornerRadius: Theme.radiusSm))
    }
}

/// Long coach text clamped to a few lines; tap to read the rest.
struct ExpandableText: View {
    let text: String
    var lines = 4
    @State private var open = false
    var body: some View {
        Text(text)
            .font(Theme.body(14.5)).foregroundStyle(Theme.textBody)
            .lineLimit(open ? nil : lines)
            .contentShape(Rectangle())
            .onTapGesture { withAnimation(.easeOut(duration: 0.2)) { open.toggle() } }
    }
}
