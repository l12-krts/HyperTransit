import SwiftUI
import UIKit

// MARK: - Sheet page title bar

/// Title bar for the pages pushed inside the bottom sheet.
///
/// The system navigation bar is hidden everywhere in the sheet: coming from the root (where it is
/// hidden) it slid in with no top inset and only jumped into place once the push finished. This
/// bar is part of the page, so it moves with it, and it is laid out like the root search row
/// (48 pt tall, 12 pt above and below), which is exactly what the collapsed sheet shows.
struct SheetHeader<Trailing: View>: View {
    @Environment(AppModel.self) private var model
    let title: String
    @ViewBuilder var trailing: Trailing

    var body: some View {
        ZStack {
            Text(title)
                .font(.headline)
                .lineLimit(1)
                .padding(.horizontal, 58)
            HStack(spacing: 8) {
                GlassIconButton(symbol: "chevron.left", label: "Back", size: 44) { model.back() }
                Spacer(minLength: 0)
                trailing
            }
        }
        .frame(height: 48)
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
    }
}

extension View {
    /// Hides the system bar and pins a `SheetHeader` to the top of a sheet page. When the sheet
    /// is collapsed the page's content fades out and only the title bar remains.
    func sheetHeader<Trailing: View>(_ title: String, @ViewBuilder trailing: () -> Trailing) -> some View {
        let header = SheetHeader(title: title, trailing: trailing)
        return collapsedHidden()
            .toolbar(.hidden, for: .navigationBar)
            .safeAreaBar(edge: .top, spacing: 0) { header }
    }

    func sheetHeader(_ title: String) -> some View {
        sheetHeader(title) { EmptyView() }
    }
}

/// A 44 pt glass circle around an (i) tip, to sit in a `SheetHeader`.
struct HeaderInfoTip: View {
    let text: LocalizedStringKey
    var body: some View {
        InfoTip(text: text)
            .frame(width: 44, height: 44)
            .glassEffect(.regular.interactive(), in: .circle)
    }
}

/// Keeps the edge swipe-back gesture working in navigation stacks whose system bar is hidden.
extension UINavigationController: @retroactive UIGestureRecognizerDelegate {
    override open func viewDidLoad() {
        super.viewDidLoad()
        interactivePopGestureRecognizer?.delegate = self
    }

    public func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
        viewControllers.count > 1
    }
}

// MARK: - Wrapping layout

/// Lays children out in rows, wrapping to a new row when the width runs out. Used for line
/// badges: a busy interchange has more lines than fit on one row, and an `HStack` would push
/// the whole page wider than the screen (losing its side padding).
struct FlowLayout: Layout {
    var spacing: CGFloat = 6
    var lineSpacing: CGFloat = 6

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let rows = rows(for: subviews, width: proposal.width ?? .infinity)
        let width = rows.map(\.width).max() ?? 0
        let height = rows.map(\.height).reduce(0, +) + lineSpacing * CGFloat(max(0, rows.count - 1))
        return CGSize(width: proposal.width.map { min($0, width) } ?? width, height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var y = bounds.minY
        for row in rows(for: subviews, width: bounds.width) {
            var x = bounds.minX
            for i in row.indices {
                let size = subviews[i].sizeThatFits(.unspecified)
                subviews[i].place(at: CGPoint(x: x, y: y + (row.height - size.height) / 2), proposal: ProposedViewSize(size))
                x += size.width + spacing
            }
            y += row.height + lineSpacing
        }
    }

    private struct Row {
        var indices: [Int] = []
        var width: CGFloat = 0
        var height: CGFloat = 0
    }

    private func rows(for subviews: Subviews, width maxWidth: CGFloat) -> [Row] {
        var rows: [Row] = []
        var row = Row()
        for (i, view) in subviews.enumerated() {
            let size = view.sizeThatFits(.unspecified)
            let needed = row.indices.isEmpty ? size.width : row.width + spacing + size.width
            if needed > maxWidth, !row.indices.isEmpty {
                rows.append(row)
                row = Row()
            }
            row.width = row.indices.isEmpty ? size.width : row.width + spacing + size.width
            row.height = max(row.height, size.height)
            row.indices.append(i)
        }
        if !row.indices.isEmpty { rows.append(row) }
        return rows
    }
}
