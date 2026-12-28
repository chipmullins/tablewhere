import SwiftUI
import PickerCore

/// Why it was picked: short facts as pills under a pick's name ("One of your
/// favorites", "3 of 4 votes"). On saffron (the spin result and a decided
/// plan) they're translucent white; on the dark meet-time card, translucent light.
/// Shared by the app and the iMessage extension.
struct ReasonPills: View {
    let reasons: [PickReason]
    var onDark = false

    var body: some View {
        if !reasons.isEmpty {
            ReasonWrapLayout(spacing: 8) {
                ForEach(reasons, id: \.text) { reason in
                    Label {
                        Text(reason.text)
                    } icon: {
                        Image(systemName: Self.symbol(reason.icon))
                            .font(.system(size: 11, weight: .bold))
                    }
                    .labelStyle(PillLabelStyle())
                    .font(Theme.body(13, .semibold))
                    .foregroundStyle(onDark ? Theme.onInk : Theme.onSaffron)
                    .padding(.leading, 10)
                    .padding(.trailing, 12)
                    .padding(.vertical, 7)
                    .background(onDark ? Color.white.opacity(0.1) : Color.white.opacity(0.62), in: Capsule())
                }
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(reasons.map(\.text).joined(separator: ", "))
        }
    }

    static func symbol(_ icon: PickReason.Icon) -> String {
        switch icon {
        case .heart: return "heart.fill"
        case .bookmark: return "bookmark.fill"
        case .check: return "checkmark"
        case .filter: return "line.3.horizontal.decrease"
        case .person: return "person.fill"
        case .list: return "list.bullet"
        }
    }
}

private struct PillLabelStyle: LabelStyle {
    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 6) {
            configuration.icon
            configuration.title
                .lineLimit(1)
        }
    }
}

/// Left to right, then a new line.
private struct ReasonWrapLayout: Layout {
    var spacing: CGFloat = 8

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? .infinity
        var x: CGFloat = 0, y: CGFloat = 0, rowHeight: CGFloat = 0, widest: CGFloat = 0
        for view in subviews {
            let size = view.sizeThatFits(.unspecified)
            if x > 0 && x + size.width > width {
                y += rowHeight + spacing
                x = 0
                rowHeight = 0
            }
            x += size.width + spacing
            rowHeight = max(rowHeight, size.height)
            widest = max(widest, x - spacing)
        }
        return CGSize(width: proposal.width ?? widest, height: y + rowHeight)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX, y = bounds.minY, rowHeight: CGFloat = 0
        for view in subviews {
            let size = view.sizeThatFits(.unspecified)
            if x > bounds.minX && x + size.width > bounds.maxX {
                y += rowHeight + spacing
                x = bounds.minX
                rowHeight = 0
            }
            view.place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(size))
            x += size.width + spacing
            rowHeight = max(rowHeight, size.height)
        }
    }
}
