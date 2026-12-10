import SwiftUI
import UIKit

enum AccentExtractor {
    @MainActor private static var cache: [String: Color] = [:]

    @MainActor static func cached(_ url: String?) -> Color? {
        guard Appearance.shared.dynamicColors else { return nil }
        return url.flatMap { cache[$0] }
    }

    @MainActor static func accent(for url: String?) async -> Color {
        guard let url, Appearance.shared.dynamicColors else { return Mono.defaultAccent }
        if let hit = cache[url] { return hit }
        guard let img = await ImagePipeline.shared.image(url, pixels: 64) else { return Mono.defaultAccent }
        let color = await Task.detached { extract(img) }.value
        cache[url] = color
        return color
    }

    nonisolated static func extract(_ image: UIImage) -> Color {
        let side = 24
        var px = [UInt8](repeating: 0, count: side * side * 4)
        guard let cg = image.cgImage,
              let ctx = CGContext(data: &px, width: side, height: side, bitsPerComponent: 8, bytesPerRow: side * 4,
                                  space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        else { return Mono.defaultAccent }
        ctx.interpolationQuality = .medium
        ctx.draw(cg, in: CGRect(x: 0, y: 0, width: side, height: side))

        struct Bin { var weight: CGFloat = 0; var r: CGFloat = 0; var g: CGFloat = 0; var b: CGFloat = 0; var count = 0 }
        var bins = [Bin](repeating: Bin(), count: 12)
        var all = Bin()
        for i in stride(from: 0, to: px.count, by: 4) {
            let r = CGFloat(px[i]) / 255, g = CGFloat(px[i + 1]) / 255, b = CGFloat(px[i + 2]) / 255
            var h: CGFloat = 0, s: CGFloat = 0, l: CGFloat = 0, a: CGFloat = 0
            UIColor(red: r, green: g, blue: b, alpha: 1).hslComponents(&h, &s, &l, &a)
            all.r += r; all.g += g; all.b += b; all.count += 1
            guard l > 0.12, l < 0.9 else { continue }
            let w = s * s * (1 - abs(l - 0.55))
            let k = min(11, Int(h * 12))
            bins[k].weight += w
            bins[k].r += r * w; bins[k].g += g * w; bins[k].b += b * w
            bins[k].count += 1
        }
        let base: UIColor
        if let best = bins.max(by: { $0.weight < $1.weight }), best.weight > 0.6 {
            base = UIColor(red: best.r / best.weight, green: best.g / best.weight, blue: best.b / best.weight, alpha: 1)
        } else {
            let n = CGFloat(max(all.count, 1))
            base = UIColor(red: all.r / n, green: all.g / n, blue: all.b / n, alpha: 1)
        }
        return tune(base)
    }

    nonisolated static func tune(_ c: UIColor) -> Color {
        var h: CGFloat = 0, s: CGFloat = 0, l: CGFloat = 0, a: CGFloat = 0
        c.hslComponents(&h, &s, &l, &a)
        s = min(max(s, 0), 0.75)
        l = s < 0.08 ? 0.72 : min(max(l, 0.52), 0.72)
        return Color(UIColor(hue: h, saturation: s, lightness: l, alpha: 1))
    }
}
