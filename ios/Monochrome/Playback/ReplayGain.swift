import Foundation
import MonochromeCore

enum ReplayGain {
    static func scale(trackId: String, mode: ReplayGainMode, preamp: Double) -> Double {
        guard mode != .off else { return 1 }
        return replayGainScale(info: replayGainInfo(trackId: trackId), mode: mode.rawValue, preampDb: preamp)
    }
}
