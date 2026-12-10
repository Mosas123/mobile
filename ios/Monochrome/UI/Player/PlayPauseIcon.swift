import SwiftUI

struct PlayPauseShape: Shape {
    var t: Double

    var animatableData: Double {
        get { t }
        set { t = newValue }
    }

    private static let pauseL: [CGPoint] = [.init(x: 0.25, y: 0.2), .init(x: 0.42, y: 0.2), .init(x: 0.42, y: 0.8), .init(x: 0.25, y: 0.8)]
    private static let pauseR: [CGPoint] = [.init(x: 0.58, y: 0.2), .init(x: 0.75, y: 0.2), .init(x: 0.75, y: 0.8), .init(x: 0.58, y: 0.8)]
    private static let playL: [CGPoint] = [.init(x: 0.3, y: 0.18), .init(x: 0.57, y: 0.335), .init(x: 0.57, y: 0.665), .init(x: 0.3, y: 0.82)]
    private static let playR: [CGPoint] = [.init(x: 0.57, y: 0.335), .init(x: 0.84, y: 0.5), .init(x: 0.84, y: 0.5), .init(x: 0.57, y: 0.665)]

    func path(in rect: CGRect) -> Path {
        var p = Path()
        let k = CGFloat(t)
        for (a, b) in [(Self.playL, Self.pauseL), (Self.playR, Self.pauseR)] {
            let pts = zip(a, b).map { pa, pb in
                CGPoint(x: rect.minX + (pa.x + (pb.x - pa.x) * k) * rect.width,
                        y: rect.minY + (pa.y + (pb.y - pa.y) * k) * rect.height)
            }
            p.addLines(pts)
            p.closeSubpath()
        }
        return p
    }
}

struct PlayPauseIcon: View {
    let playing: Bool
    var color: Color = .black
    var size: CGFloat = 38

    var body: some View {
        let shape = PlayPauseShape(t: playing ? 1 : 0)
        shape.fill(color)
            .overlay(shape.stroke(color, style: StrokeStyle(lineWidth: size * 0.07, lineJoin: .round)))
            .frame(width: size, height: size)
            .animation(.spring(ratio: 0.72, stiffness: 380), value: playing)
    }
}
