import SwiftUI

// MARK: - Glass icon button

/// Round Liquid Glass button used in the top bar and next to the search field.
struct GlassIconButton: View {
    let symbol: String
    let label: LocalizedStringKey
    var size: CGFloat = 48
    let action: () -> Void

    var body: some View {
        Button {
            Haptics.tap()
            action()
        } label: {
            Image(systemName: symbol)
                .font(.system(size: size * 0.38, weight: .semibold))
                .frame(width: size, height: size)
                .contentShape(.circle)
                .contentTransition(.symbolEffect(.replace))
        }
        .buttonStyle(.plain)
        .glassEffect(.regular.interactive(), in: .circle)
        .accessibilityLabel(label)
    }
}

// MARK: - (i) tooltip

/// A small (i) that reveals a 4–8 word explanation and closes when focus moves away.
struct InfoTip: View {
    let text: LocalizedStringKey
    @State private var shown = false

    var body: some View {
        Button {
            Haptics.select()
            shown.toggle()
        } label: {
            Image(systemName: "info.circle")
                .font(.footnote.weight(.medium))
                .foregroundStyle(.secondary)
                .contentShape(.circle)
        }
        .buttonStyle(.plain)
        .popover(isPresented: $shown, arrowEdge: .top) {
            Text(text)
                .font(.footnote)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 14)
                .padding(.vertical, 10)
                .presentationCompactAdaptation(.popover)
        }
        .accessibilityLabel(Text("More info"))
        .accessibilityHint(Text(text))
    }
}

// MARK: - Line badge

struct LineBadge: View {
    let label: String
    let color: Color
    let text: Color
    var compact = false

    init(_ line: Line, compact: Bool = false) {
        label = line.label
        color = line.tint
        text = line.foreground
        self.compact = compact
    }

    init(label: String, color: Color, text: Color, compact: Bool = false) {
        self.label = label
        self.color = color
        self.text = text
        self.compact = compact
    }

    var body: some View {
        Text(label)
            .font(compact ? .caption.weight(.bold) : .subheadline.weight(.bold))
            .monospacedDigit()
            .foregroundStyle(text)
            .lineLimit(1)
            .padding(.horizontal, compact ? 6 : 8)
            .frame(minWidth: compact ? 26 : 34, minHeight: compact ? 20 : 26)
            .background(color, in: .rect(cornerRadius: compact ? 6 : 8, style: .continuous))
    }
}

// MARK: - GPS vs schedule marker

/// Solid = GPS-tracked, hollow = schedule-estimated. Same language as the map markers.
struct VehicleKindDot: View {
    let isGPS: Bool
    var color: Color = .accentColor
    var size: CGFloat = 10

    var body: some View {
        ZStack {
            if isGPS {
                Circle().fill(color)
            } else {
                Circle().strokeBorder(color, lineWidth: 2)
            }
        }
        .frame(width: size, height: size)
            .accessibilityLabel(isGPS ? Text("Live GPS") : Text("Scheduled estimate"))
    }
}

/// Legend row with an (i) explaining the two marker styles.
struct VehicleKindLegend: View {
    var body: some View {
        HStack(spacing: 12) {
            Label { Text("GPS") } icon: { VehicleKindDot(isGPS: true) }
            Label { Text("Scheduled") } icon: { VehicleKindDot(isGPS: false) }
            InfoTip(text: "Metro positions are estimated from timetables")
        }
        .font(.caption)
        .foregroundStyle(.secondary)
        .labelStyle(.titleAndIcon)
    }
}

// MARK: - Section header

struct SectionTitle: View {
    let title: LocalizedStringKey
    var trailing: AnyView? = nil

    var body: some View {
        HStack {
            Text(title).font(.title3.weight(.semibold))
            Spacer()
            trailing
        }
        .padding(.horizontal, 4)
    }
}

// MARK: - Card container with concentric corners

/// Grouped card. Children using `ConcentricRectangle()` inherit concentric corners.
struct Card<Content: View>: View {
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) { content }
            .padding(6)
            .background(.background.secondary, in: .rect(cornerRadius: 26, style: .continuous))
            .containerShape(.rect(cornerRadius: 26, style: .continuous))
    }
}

/// A tappable row inside a Card, highlighted with a concentric shape.
struct CardRow<Content: View>: View {
    let action: () -> Void
    @ViewBuilder var content: Content

    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) { content }
                .padding(.horizontal, 12)
                .padding(.vertical, 10)
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(ConcentricRectangle())
        }
        .buttonStyle(ConcentricRowStyle())
    }
}

struct ConcentricRowStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .background(configuration.isPressed ? Color.primary.opacity(0.08) : .clear, in: ConcentricRectangle())
            .scaleEffect(configuration.isPressed ? 0.985 : 1)
            .animation(.snappy(duration: 0.18), value: configuration.isPressed)
    }
}

// MARK: - Avatar

struct Avatar: View {
    let user: User?
    var size: CGFloat = 48

    var body: some View {
        Group {
            if let s = user?.picture, let url = URL(string: s) {
                AsyncImage(url: url) { img in
                    img.resizable().scaledToFill()
                } placeholder: {
                    initials
                }
            } else {
                initials
            }
        }
        .frame(width: size, height: size)
        .clipShape(.circle)
    }

    private var initials: some View {
        let letter = (user?.name ?? user?.email ?? "?").prefix(1).uppercased()
        return Circle().fill(Color.accentColor.gradient)
            .overlay(Text(letter).font(.system(size: size * 0.42, weight: .semibold)).foregroundStyle(.white))
    }
}

// MARK: - Countdown

/// Minutes until a departure, live-updating every 15 s.
struct DepartureCountdown: View {
    let date: Date
    var live = false

    var body: some View {
        TimelineView(.periodic(from: .now, by: 15)) { ctx in
            HStack(spacing: 4) {
                if live {
                    Image(systemName: "dot.radiowaves.up.forward")
                        .font(.caption2.weight(.bold))
                        .symbolEffect(.variableColor.iterative, options: .repeating)
                        .foregroundStyle(.green)
                }
                Text(DepartureFormat.minutes(until: date, now: ctx.date))
                    .font(.headline.monospacedDigit())
                    .contentTransition(.numericText())
            }
        }
    }
}
