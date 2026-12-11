use crate::json::{obj_of, Obj};
use serde_json::Value;
use std::collections::HashMap;
use std::sync::{LazyLock, Mutex};

#[derive(Debug, Clone, Default, PartialEq, uniffi::Record)]
pub struct ReplayGainInfo {
    #[uniffi(default = None)]
    pub track_gain: Option<f64>,
    #[uniffi(default = None)]
    pub track_peak: Option<f64>,
    #[uniffi(default = None)]
    pub album_gain: Option<f64>,
    #[uniffi(default = None)]
    pub album_peak: Option<f64>,
    #[uniffi(default = None)]
    pub program_loudness: Option<f64>,
}

static GAINS: LazyLock<Mutex<HashMap<String, ReplayGainInfo>>> = LazyLock::new(Default::default);

fn number(v: &Value) -> Option<f64> {
    match v {
        Value::Number(n) => n.as_f64(),
        Value::String(s) => {
            let t = s.trim();
            let end = t
                .char_indices()
                .take_while(|&(i, c)| c.is_ascii_digit() || c == '.' || (i == 0 && (c == '-' || c == '+')))
                .map(|(i, c)| i + c.len_utf8())
                .last()?;
            t[..end].parse().ok()
        }
        _ => None,
    }
    .filter(|f: &f64| f.is_finite())
}

fn first(o: &Obj, keys: &[&str]) -> Option<f64> {
    keys.iter().find_map(|k| o.get(*k).and_then(number))
}

fn nested(o: &Obj, keys: &[&str], field: &str) -> Option<f64> {
    keys.iter().find_map(|k| obj_of(o, k).and_then(|n| n.get(field)).and_then(number))
}

pub fn parse(o: &Obj) -> ReplayGainInfo {
    let src = obj_of(o, "replayGain").or_else(|| obj_of(o, "rgInfo")).unwrap_or(o);
    let track_norm = ["trackAudioNormalizationData", "audioNormalizationData"];
    let album_norm = ["albumAudioNormalizationData"];
    ReplayGainInfo {
        track_gain: first(src, &["trackReplayGain", "trackGain", "replayGain"])
            .or_else(|| nested(src, &track_norm, "replayGain")),
        track_peak: first(src, &["trackPeakAmplitude", "trackPeak", "peakAmplitude"])
            .or_else(|| nested(src, &track_norm, "peakAmplitude")),
        album_gain: first(src, &["albumReplayGain", "albumGain"]).or_else(|| nested(src, &album_norm, "replayGain")),
        album_peak: first(src, &["albumPeakAmplitude", "albumPeak"]).or_else(|| nested(src, &album_norm, "peakAmplitude")),
        program_loudness: first(src, &["programLoudnessLufs", "programLoudness"]),
    }
}

#[allow(dead_code)]
pub fn remember(track_id: &str, o: &Obj) {
    let info = parse(o);
    let mut g = GAINS.lock().unwrap();
    if info == ReplayGainInfo::default() {
        g.remove(track_id);
    } else {
        g.insert(track_id.to_string(), info);
    }
}

#[uniffi::export]
pub fn replay_gain_info(track_id: String) -> Option<ReplayGainInfo> {
    GAINS.lock().unwrap().get(&track_id).cloned()
}

#[uniffi::export]
pub fn replay_gain_scale(info: Option<ReplayGainInfo>, mode: String, preamp_db: f64) -> f64 {
    let Some(i) = info else { return 1.0 };
    if mode == "off" {
        return 1.0;
    }
    let nz = |v: Option<f64>| v.filter(|g| *g != 0.0);
    let (gain, peak) = if let (true, Some(g)) = (mode == "album", nz(i.album_gain)) {
        (g, i.album_peak.unwrap_or(1.0))
    } else if let Some(g) = nz(i.track_gain) {
        (g, i.track_peak.unwrap_or(1.0))
    } else if let Some(l) = i.program_loudness {
        (-18.0 - l, i.track_peak.unwrap_or(1.0))
    } else {
        (i.track_gain.unwrap_or(0.0), i.track_peak.unwrap_or(1.0))
    };
    let scale = 10f64.powf((gain + preamp_db) / 20.0);
    if peak > 0.0 && scale * peak > 1.0 {
        1.0 / peak
    } else {
        scale
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn info(v: Value) -> ReplayGainInfo {
        parse(v.as_object().unwrap())
    }

    #[test]
    fn parses_fields() {
        let i = info(json!({"trackReplayGain": "-6.5 dB", "trackPeakAmplitude": 0.9, "albumReplayGain": -7, "albumPeakAmplitude": "0.95"}));
        assert_eq!(i.track_gain, Some(-6.5));
        assert_eq!(i.track_peak, Some(0.9));
        assert_eq!(i.album_gain, Some(-7.0));
        assert_eq!(i.album_peak, Some(0.95));
        let n = info(json!({"trackAudioNormalizationData": {"replayGain": -3, "peakAmplitude": 0.5}}));
        assert_eq!(n.track_gain, Some(-3.0));
        assert_eq!(n.track_peak, Some(0.5));
        assert_eq!(info(json!({"url": "/x"})), ReplayGainInfo::default());
    }

    #[test]
    fn remembers_by_track() {
        remember("t1", json!({"replayGain": -4}).as_object().unwrap());
        assert_eq!(replay_gain_info("t1".into()).and_then(|i| i.track_gain), Some(-4.0));
        remember("t1", json!({}).as_object().unwrap());
        assert_eq!(replay_gain_info("t1".into()), None);
    }

    #[test]
    fn computes_scale() {
        let close = |a: f64, b: f64| (a - b).abs() < 1e-9;
        assert_eq!(replay_gain_scale(None, "track".into(), 3.0), 1.0);
        let i = ReplayGainInfo { track_gain: Some(-9.0), track_peak: Some(0.5), album_gain: Some(-12.0), album_peak: Some(0.6), program_loudness: None };
        assert_eq!(replay_gain_scale(Some(i.clone()), "off".into(), 3.0), 1.0);
        assert!(close(replay_gain_scale(Some(i.clone()), "track".into(), 3.0), 10f64.powf(-6.0 / 20.0)));
        assert!(close(replay_gain_scale(Some(i.clone()), "album".into(), 0.0), 10f64.powf(-12.0 / 20.0)));
        assert!(close(replay_gain_scale(Some(i), "track".into(), 20.0), 2.0));
        let l = ReplayGainInfo { program_loudness: Some(-14.0), track_peak: Some(1.0), ..Default::default() };
        assert!(close(replay_gain_scale(Some(l), "track".into(), 0.0), 10f64.powf(-4.0 / 20.0)));
        let z = ReplayGainInfo { album_gain: Some(0.0), track_gain: Some(-6.0), ..Default::default() };
        assert!(close(replay_gain_scale(Some(z), "album".into(), 0.0), 10f64.powf(-6.0 / 20.0)));
    }
}
