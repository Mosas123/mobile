import SwiftUI

extension Color {
    init(hex: UInt32, alpha: Double = 1) {
        self.init(
            .sRGB,
            red: Double((hex >> 16) & 0xFF) / 255,
            green: Double((hex >> 8) & 0xFF) / 255,
            blue: Double(hex & 0xFF) / 255,
            opacity: alpha
        )
    }
}

enum Mono {
    static var black: Color { Appearance.shared.colors.black }
    static var surface: Color { Appearance.shared.colors.surface }
    static var raised: Color { Appearance.shared.colors.raised }
    static var elevated: Color { Appearance.shared.colors.elevated }
    static var line: Color { Appearance.shared.colors.line }
    static var text: Color { Appearance.shared.colors.text }
    static var muted: Color { Appearance.shared.colors.muted }
    static var faint: Color { Appearance.shared.colors.faint }
    static var defaultAccent: Color { Appearance.shared.colors.accent }
    static var error: Color { Appearance.shared.colors.error }
    static var onText: Color { Appearance.shared.colors.onText }
}

struct MonoTextStyle: Sendable {
    let size: CGFloat
    let weight: Font.Weight
    let tracking: CGFloat
    let lineHeight: CGFloat

    var font: Font { .system(size: size * Appearance.shared.fontScale, weight: weight) }
    var lineSpacing: CGFloat { max(0, lineHeight - size * 1.19) * Appearance.shared.fontScale }

    static let displayLarge = MonoTextStyle(size: 44, weight: .black, tracking: -1.6, lineHeight: 46)
    static let displayMedium = MonoTextStyle(size: 36, weight: .black, tracking: -1.2, lineHeight: 40)
    static let headlineLarge = MonoTextStyle(size: 30, weight: .bold, tracking: -0.9, lineHeight: 34)
    static let headlineMedium = MonoTextStyle(size: 26, weight: .bold, tracking: -0.7, lineHeight: 30)
    static let headlineSmall = MonoTextStyle(size: 22, weight: .bold, tracking: -0.5, lineHeight: 26)
    static let titleLarge = MonoTextStyle(size: 20, weight: .bold, tracking: -0.4, lineHeight: 24)
    static let titleMedium = MonoTextStyle(size: 16, weight: .semibold, tracking: -0.15, lineHeight: 21)
    static let titleSmall = MonoTextStyle(size: 14, weight: .semibold, tracking: -0.1, lineHeight: 18)
    static let bodyLarge = MonoTextStyle(size: 16, weight: .regular, tracking: -0.1, lineHeight: 22)
    static let bodyMedium = MonoTextStyle(size: 14, weight: .regular, tracking: 0, lineHeight: 19)
    static let bodySmall = MonoTextStyle(size: 12, weight: .regular, tracking: 0.1, lineHeight: 16)
    static let labelLarge = MonoTextStyle(size: 14, weight: .semibold, tracking: 0, lineHeight: 18)
    static let labelMedium = MonoTextStyle(size: 12, weight: .semibold, tracking: 0.2, lineHeight: 16)
    static let labelSmall = MonoTextStyle(size: 10, weight: .bold, tracking: 0.8, lineHeight: 14)
}

extension View {
    func mono(_ style: MonoTextStyle) -> some View {
        font(style.font).tracking(style.tracking).lineSpacing(style.lineSpacing)
    }
}

extension Animation {
    static func spring(ratio: Double, stiffness: Double) -> Animation {
        .interpolatingSpring(mass: 1, stiffness: stiffness, damping: 2 * stiffness.squareRoot() * ratio)
    }
}

extension Color {
    func darken(_ amount: Double) -> Color {
        let ui = UIColor(self)
        var h: CGFloat = 0, s: CGFloat = 0, l: CGFloat = 0, a: CGFloat = 0
        ui.hslComponents(&h, &s, &l, &a)
        return Color(UIColor(hue: h, saturation: s, lightness: l * (1 - amount), alpha: a))
    }
}

extension UIColor {
    convenience init(hue: CGFloat, saturation: CGFloat, lightness: CGFloat, alpha: CGFloat) {
        let v = lightness + saturation * min(lightness, 1 - lightness)
        let sv = v == 0 ? 0 : 2 * (1 - lightness / v)
        self.init(hue: hue, saturation: sv, brightness: v, alpha: alpha)
    }

    func hslComponents(_ h: inout CGFloat, _ s: inout CGFloat, _ l: inout CGFloat, _ a: inout CGFloat) {
        var v: CGFloat = 0, sv: CGFloat = 0
        getHue(&h, saturation: &sv, brightness: &v, alpha: &a)
        l = v * (1 - sv / 2)
        s = (l == 0 || l == 1) ? 0 : (v - l) / min(l, 1 - l)
    }
}

func formatDuration(_ ms: Int64) -> String {
    let total = max(0, Int(ms / 1000))
    let h = total / 3600, m = (total % 3600) / 60, s = total % 60
    return h > 0 ? String(format: "%d:%02d:%02d", h, m, s) : String(format: "%d:%02d", m, s)
}

func formatMinutes(_ ms: Int64) -> String {
    let minutes = Int((Double(ms) / 60000).rounded())
    if minutes >= 60 { return "\(minutes / 60) hr \(minutes % 60) min" }
    return "\(max(minutes, 1)) min"
}

func plural(_ n: Int, _ one: String, _ many: String? = nil) -> String {
    "\(n) \(n == 1 ? one : (many ?? one + "s"))"
}
