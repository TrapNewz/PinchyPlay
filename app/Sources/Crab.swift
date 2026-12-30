// The crab next to the search dances. It is drawn out of shapes and not a picture, so that
// claws, eyes and legs can move on their own. A tap makes it jump and turn around once.

import SwiftUI

struct DancingCrab: View {
    var size: CGFloat = 40
    /// Nothing lies over the page it is on.
    var isSeen = true
    /// Scrolling took it away.
    @State private var isGone = false
    @State private var router = Router.shared
    @State private var player = PlayerModel.shared
    @State private var rest = ShortsBreak.shared
    @AppStorage("crabDances") private var dances = true
    @State private var start = Date()
    @State private var jumped = Date.distantPast
    @State private var jumps = 0
    @Environment(\.scenePhase) private var phase
    @Environment(\.tab) private var tab

    /// It rests while nobody can see it, and that costs nothing.
    private var isPaused: Bool {
        !isSeen || isGone || phase != .active || tab != nil && router.tab != tab || player.item != nil && player.isOpen || rest.isInTheWay
    }

    var body: some View {
        if dances, !Motion.isOff {
            // It needs some room around it to move in.
            let room = size * 1.5
            TimelineView(.animation(minimumInterval: 1 / 60, paused: isPaused)) { time in
                Canvas { canvas, area in
                    canvas.translateBy(x: (area.width - size) / 2, y: (area.height - size) / 2)
                    canvas.scaleBy(x: size / 300, y: size / 300)
                    let now = time.date.timeIntervalSince(start)
                    CrabDrawing(pose: CrabPose.at(now).jumping(time.date.timeIntervalSince(jumped)), time: now).draw(in: canvas)
                }
            }
            .frame(width: room, height: room)
            .frame(width: size, height: size)
            .onScrollVisibilityChange(threshold: 0.1) { isGone = !$0 }
            .contentShape(Circle())
            .onTapGesture {
                guard -jumped.timeIntervalSinceNow > 0.8 else { return }
                jumped = Date()
                jumps += 1
            }
            .sensoryFeedback(.impact(weight: .light), trigger: jumps)
            .accessibilityHidden(true)
        } else {
            Image("Crab").resizable().scaledToFit().frame(width: size, height: size).accessibilityHidden(true)
        }
    }
}

/// Where everything is at one moment, in a square of 300. All zero is how it stands still.
private struct CrabPose {
    var x = 0.0
    var y = 0.0
    var turn = 0.0
    var wide = 1.0
    var high = 1.0
    /// 1 from the front, -1 from behind.
    var flip = 1.0
    var left = 0.0
    var right = 0.0
    var open = 0.0
    var lookX = 0.0
    var lookY = 0.0
    var leftEye = 0.0
    var rightEye = 0.0
    var legs = 0.0

    private static let length = 4.0

    /// One move after the other, each flows into the next.
    static func at(_ time: Double) -> CrabPose {
        let number = Int(time / length)
        let inside = time - Double(number) * length
        let now = move(number % 5, inside)
        let part = smooth((inside - 3.4) / 0.6)
        guard part > 0 else { return now }
        return now.mixed(with: move((number + 1) % 5, inside - length), part)
    }

    static func smooth(_ x: Double) -> Double {
        let x = min(max(x, 0), 1)
        return x * x * (3 - 2 * x)
    }

    private static func move(_ number: Int, _ time: Double) -> CrabPose {
        // Two beats a second
        let beat = time * 2 * .pi
        let swing = sin(beat)
        let other = cos(beat)
        let hop = (1 - cos(2 * beat)) / 2
        var pose = CrabPose()
        switch number {
        case 0: // Sways from side to side.
            pose.turn = 11 * swing
            pose.x = 9 * swing
            pose.y = -9 * hop
            pose.left = 16 * swing
            pose.right = 16 * swing
            pose.lookX = 6 * swing
            pose.high = 0.95 + 0.05 * hop
            pose.legs = 0.6
        case 1: // Waves, and snaps with its claws.
            pose.turn = 4 * swing
            pose.left = -10 + 24 * other
            pose.right = 10 + 24 * other
            pose.open = hop
            pose.high = 1 + 0.05 * cos(2 * beat)
            pose.leftEye = 5 * swing
            pose.rightEye = -5 * swing
            pose.lookY = -3
        case 2: // Runs sideways, as crabs do.
            let way = sin(beat / 2)
            pose.x = 22 * way
            pose.turn = -7 * cos(beat / 2)
            pose.y = -5 * hop
            pose.left = 12 * sin(2 * beat)
            pose.right = -12 * sin(2 * beat)
            pose.lookX = 8 * way
            pose.open = 0.4
            pose.legs = 1
        case 3: // Jumps and turns around.
            let part = smooth((time - 1) / 1.2)
            let height = sin(.pi * part)
            pose.flip = cos(2 * .pi * part)
            pose.y = -30 * height - 5 * hop * (1 - height)
            pose.left = -18 * height + 6 * swing
            pose.right = 18 * height + 6 * swing
            pose.open = height
            pose.legs = 0.5
        default: // Wobbles like jelly, and rolls its eyes.
            pose.wide = 1 - 0.09 * swing
            pose.high = 1 + 0.09 * swing
            pose.lookX = 6 * other
            pose.lookY = 6 * swing
            pose.leftEye = 7 * swing
            pose.rightEye = -7 * swing
            pose.left = 8 * swing
            pose.right = -8 * swing
            pose.open = (1 + other) / 2
            pose.turn = 3 * other
        }
        return pose
    }

    private static var all: [WritableKeyPath<CrabPose, Double>] {
        [\.x, \.y, \.turn, \.wide, \.high, \.flip, \.left, \.right, \.open, \.lookX, \.lookY, \.leftEye, \.rightEye, \.legs]
    }

    private func mixed(with next: CrabPose, _ part: Double) -> CrabPose {
        var pose = self
        for key in Self.all { pose[keyPath: key] = self[keyPath: key] * (1 - part) + next[keyPath: key] * part }
        return pose
    }

    /// Someone touched it, that many seconds ago.
    func jumping(_ since: Double) -> CrabPose {
        guard since >= 0, since < 0.8 else { return self }
        let part = Self.smooth(since / 0.8)
        let height = sin(.pi * part)
        var pose = self
        pose.y -= 45 * height
        pose.flip *= cos(2 * .pi * part)
        pose.left -= 20 * height
        pose.right += 20 * height
        pose.open = max(pose.open, height)
        return pose
    }
}

private struct CrabDrawing {
    var pose: CrabPose
    var time: Double

    private static let claw = Color(red: 1, green: 143 / 255, blue: 94 / 255)
    private static let shell = Color(red: 217 / 255, green: 82 / 255, blue: 31 / 255)
    private static let leg = Color(red: 156 / 255, green: 52 / 255, blue: 16 / 255)
    private static let face = Color(red: 1, green: 231 / 255, blue: 216 / 255)
    private static let dark = Color(red: 58 / 255, green: 18 / 255, blue: 6 / 255)

    func draw(in canvas: GraphicsContext) {
        var canvas = canvas
        // It stands on its feet, so it turns and stretches from there.
        canvas.translateBy(x: 150 + pose.x, y: 288 + pose.y)
        canvas.scaleBy(x: pose.flip, y: 1)
        canvas.rotate(by: .degrees(pose.turn))
        canvas.scaleBy(x: pose.wide, y: pose.high)
        canvas.translateBy(x: -150, y: -288)
        for isLeft in [true, false] {
            var side = canvas
            if !isLeft {
                // The right one is the left one in a mirror.
                side.translateBy(x: 300, y: 0)
                side.scaleBy(x: -1, y: 1)
            }
            legs(side, isLeft)
            arm(side, angle: isLeft ? pose.left : -pose.right)
        }
        eye(canvas, x: 120, lift: pose.leftEye)
        eye(canvas, x: 180, lift: pose.rightEye)
        canvas.fill(Path(ellipseIn: CGRect(x: 44, y: 112, width: 212, height: 163)), with: .color(Self.shell))
        look(canvas, x: 120, lift: pose.leftEye, inwards: 5)
        look(canvas, x: 180, lift: pose.rightEye, inwards: -5)
        circle(canvas, 150, 193.5, 54.7, Self.face)
        var play = Path()
        play.addLines([CGPoint(x: 139, y: 172), CGPoint(x: 139, y: 217), CGPoint(x: 176, y: 194.5)])
        play.closeSubpath()
        canvas.fill(play, with: .color(Self.dark))
        canvas.stroke(play, with: .color(Self.dark), style: StrokeStyle(lineWidth: 18, lineCap: .round, lineJoin: .round))
    }

    private func circle(_ canvas: GraphicsContext, _ x: Double, _ y: Double, _ radius: Double, _ color: Color) {
        canvas.fill(Path(ellipseIn: CGRect(x: x - radius, y: y - radius, width: radius * 2, height: radius * 2)), with: .color(color))
    }

    private func legs(_ canvas: GraphicsContext, _ isLeft: Bool) {
        let step = time * 4 * .pi + (isLeft ? 0 : .pi)
        let outer = max(0, sin(step)) * 12 * pose.legs
        let inner = max(0, sin(step + .pi)) * 12 * pose.legs
        var path = Path()
        path.move(to: CGPoint(x: 75, y: 236))
        path.addLine(to: CGPoint(x: 34, y: 256 - outer))
        path.move(to: CGPoint(x: 98, y: 258))
        path.addLine(to: CGPoint(x: 72, y: 284 - inner))
        canvas.stroke(path, with: .color(Self.leg), style: StrokeStyle(lineWidth: 21, lineCap: .round))
    }

    private func arm(_ canvas: GraphicsContext, angle: Double) {
        var canvas = canvas
        // Around the shoulder, which is behind the shell.
        canvas.translateBy(x: 60, y: 172)
        canvas.rotate(by: .degrees(angle))
        canvas.translateBy(x: -60, y: -172)
        var arm = Path()
        arm.move(to: CGPoint(x: 46, y: 108))
        arm.addQuadCurve(to: CGPoint(x: 62, y: 174), control: CGPoint(x: 30, y: 142))
        canvas.stroke(arm, with: .color(Self.claw), style: StrokeStyle(lineWidth: 28, lineCap: .round))
        // A circle with a piece cut out of it. Snapping makes the piece bigger.
        let gap = pose.open * 16
        var claw = Path()
        claw.move(to: CGPoint(x: 46, y: 76))
        claw.addArc(center: CGPoint(x: 45.5, y: 77.5), radius: 42.3, startAngle: .degrees(-46 + gap), endAngle: .degrees(268 - gap * 0.4), clockwise: false)
        claw.closeSubpath()
        canvas.fill(claw, with: .color(Self.claw))
    }

    private func eye(_ canvas: GraphicsContext, x: Double, lift: Double) {
        canvas.fill(Path(CGRect(x: x - 11, y: 80 - lift, width: 22, height: 50 + lift)), with: .color(Self.shell))
        circle(canvas, x, 68 - lift, 30.5, Self.shell)
    }

    private func look(_ canvas: GraphicsContext, x: Double, lift: Double, inwards: Double) {
        circle(canvas, x, 69 - lift, 21.3, .white)
        circle(canvas, x + inwards * (1 - abs(pose.lookX) / 8) + pose.lookX, 72 - lift + pose.lookY, 12, Self.dark)
    }
}
