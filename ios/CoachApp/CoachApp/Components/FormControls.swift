import SwiftUI

// Small form building blocks shared by the check-in, finish, and
// settings screens — each ports one CSS class from src/index.css.

/// `.q-label` (+ `.q-label--row` with a `.q-label__value` on the right).
struct QLabel: View {
    let text: String
    var value: String? = nil

    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(text).capsLabel()
            Spacer()
            if let value {
                Text(value).font(Theme.head(22, weight: .bold)).foregroundStyle(Theme.amberText)
            }
        }
        .padding(.top, 20)
        .padding(.bottom, 8)
    }
}

/// `.seg-group` / `.seg-btn` / `.seg-on` — equal-width choices. One row
/// by default; pass `columns` for the wrapping variant.
struct SegGroup: View {
    let options: [(value: String, label: String)]
    @Binding var value: String
    var columns: Int? = nil

    var body: some View {
        let n = max(columns ?? options.count, 1)
        let wrap = columns != nil // .seg-group--wrap: tighter padding, smaller type
        // one row is a plain HStack: beside other views a lazy grid shrinks and cuts its words
        if wrap {
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: n), spacing: 8) { choices(wrap: true) }
        } else {
            HStack(spacing: 8) { choices(wrap: false) }
        }
    }

    private func choices(wrap: Bool) -> some View {
        ForEach(options, id: \.value) { opt in
            let on = value == opt.value
            Button { value = opt.value } label: {
                Text(opt.label)
                    .font(Theme.body(wrap ? 14 : 15, weight: on ? .bold : .regular))
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, wrap ? 11 : 13)
                    .padding(.horizontal, 6)
                    .foregroundStyle(on ? Theme.amberText : Theme.textBody)
                    .background(on ? Theme.amberBg : Theme.bgCard)
                    .overlay(RoundedRectangle(cornerRadius: Theme.radiusSm).stroke(on ? Theme.amber : Theme.border))
                    .clipShape(RoundedRectangle(cornerRadius: Theme.radiusSm))
            }
            .buttonStyle(.plain)
            .accessibilityAddTraits(on ? .isSelected : [])
        }
    }
}

/// `.pill` / `.pill-on` / `.pill-warn` — a full-width toggle row.
struct Pill: View {
    let on: Bool
    var warn = false
    let text: String
    let action: () -> Void

    var body: some View {
        let fg = on ? (warn ? Theme.red : Theme.amberText) : Theme.text
        let bg = on ? (warn ? Theme.redBg : Theme.amberBg) : Theme.bgCard
        let stroke = on ? (warn ? Theme.red : Theme.amber) : Theme.border
        Button(action: action) {
            Text(text)
                .font(Theme.body(15))
                .multilineTextAlignment(.leading)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, 18)
                .padding(.vertical, 15)
                .foregroundStyle(fg)
                .background(bg)
                .overlay(RoundedRectangle(cornerRadius: Theme.radius).stroke(stroke))
                .clipShape(RoundedRectangle(cornerRadius: Theme.radius))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

/// `.err-box` — red inline error.
struct ErrorBox: View {
    let text: String

    var body: some View {
        Text(text)
            .font(Theme.body(13.5))
            .foregroundStyle(Theme.red)
            .accessibilityIdentifier("error")
            .padding(12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Theme.redBg)
            .overlay(RoundedRectangle(cornerRadius: Theme.radius).stroke(Theme.red))
            .clipShape(RoundedRectangle(cornerRadius: Theme.radius))
    }
}

/// `.input` — full-width text field / editor chrome.
private struct CoachInputStyle: ViewModifier {
    func body(content: Content) -> some View {
        content
            .font(Theme.body(15))
            .foregroundStyle(Theme.text)
            .padding(.horizontal, 14)
            .padding(.vertical, 13)
            .background(Theme.bgInput)
            .overlay(RoundedRectangle(cornerRadius: Theme.radiusSm).stroke(Theme.borderDim))
            .clipShape(RoundedRectangle(cornerRadius: Theme.radiusSm))
    }
}

extension View {
    func coachInput() -> some View { modifier(CoachInputStyle()) }
}
