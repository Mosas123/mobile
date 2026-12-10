use crate::error::{CoreError, Result};
use crate::rt::{now_ms, run};
use crate::store::{read_json, write_atomic, JsonFile};
use serde::{Deserialize, Serialize};
use std::f64::consts::PI;
use std::path::PathBuf;
use std::sync::{Arc, LazyLock, Mutex, OnceLock};
use std::time::Duration;

const TARGET_DATA: &str = include_str!("dsp_targets.txt");
const INDEX_URL: &str = "https://api.github.com/repos/jaakkopasanen/AutoEq/git/trees/master?recursive=1";
const INDEX_TTL_MS: i64 = 24 * 60 * 60 * 1000;
const MIN_BANDS: usize = 3;
const MAX_BANDS: usize = 32;
const GAIN_LIMIT: f64 = 30.0;
const PREAMP_LIMIT: f64 = 20.0;
const DEFAULT_SR: f64 = 48000.0;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize, uniffi::Enum)]
#[serde(rename_all = "lowercase")]
pub enum FilterKind {
    #[default]
    Peaking,
    Lowshelf,
    Highshelf,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize, uniffi::Enum)]
#[serde(rename_all = "lowercase")]
pub enum CrossfeedLevel {
    Low,
    #[default]
    Medium,
    High,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, uniffi::Record)]
pub struct EqBand {
    pub freq: f64,
    pub gain: f64,
    pub q: f64,
    #[serde(default)]
    pub kind: FilterKind,
    #[serde(default = "crate::models::yes")]
    pub enabled: bool,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, uniffi::Record)]
pub struct FreqPoint {
    pub freq: f64,
    pub gain: f64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct HeadphoneEntry {
    pub name: String,
    #[serde(rename = "type")]
    pub kind: String,
    pub path: String,
    pub file_name: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct AutoEqTarget {
    pub id: String,
    pub label: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct EqPreset {
    pub id: String,
    pub name: String,
    pub gains: Vec<f64>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct EqProfile {
    pub id: String,
    pub name: String,
    pub bands: Vec<EqBand>,
    pub preamp: f64,
    #[serde(default)]
    pub created_at: i64,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase", default)]
pub struct DspSettings {
    pub eq_enabled: bool,
    pub preamp: f64,
    pub auto_preamp: bool,
    pub bands: Vec<EqBand>,
    pub preset: Option<String>,
    pub mono: bool,
    pub spatial_enabled: bool,
    pub crossfeed_enabled: bool,
    pub crossfeed_level: CrossfeedLevel,
    pub width_enabled: bool,
    pub width: f64,
    pub autoeq_target: String,
    pub autoeq_bands: u32,
    pub autoeq_max_freq: u32,
    pub autoeq_sample_rate: u32,
    pub headphone: Option<HeadphoneEntry>,
}

impl Default for DspSettings {
    fn default() -> Self {
        DspSettings {
            eq_enabled: false,
            preamp: 0.0,
            auto_preamp: true,
            bands: graphic_bands(&[0.0; 16]),
            preset: Some("flat".into()),
            mono: false,
            spatial_enabled: false,
            crossfeed_enabled: true,
            crossfeed_level: CrossfeedLevel::Medium,
            width_enabled: true,
            width: 1.0,
            autoeq_target: "harman_oe_2018".into(),
            autoeq_bands: 10,
            autoeq_max_freq: 16000,
            autoeq_sample_rate: 48000,
            headphone: None,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct AutoEqCurves {
    pub measurement: Vec<FreqPoint>,
    pub target: Vec<FreqPoint>,
    pub corrected: Vec<FreqPoint>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct AutoEqResult {
    pub settings: DspSettings,
    pub applied: u32,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
struct Stored {
    settings: DspSettings,
    profiles: Vec<EqProfile>,
    measurement: Vec<FreqPoint>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
struct IndexCache {
    timestamp: i64,
    data: Vec<HeadphoneEntry>,
}

const PRESETS: &[(&str, &str, [f64; 16])] = &[
    ("flat", "Flat", [0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0]),
    ("bass_boost", "Bass Boost", [6.0, 5.0, 4.5, 4.0, 3.0, 2.0, 1.0, 0.5, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0]),
    ("bass_reducer", "Bass Reducer", [-6.0, -5.0, -4.0, -3.0, -2.0, -1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0]),
    ("treble_boost", "Treble Boost", [0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 2.0, 3.0, 4.0, 5.0, 5.5, 6.0]),
    ("treble_reducer", "Treble Reducer", [0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, -1.0, -2.0, -3.0, -4.0, -5.0, -5.5, -6.0]),
    ("vocal_boost", "Vocal Boost", [-2.0, -1.0, 0.0, 0.0, 1.0, 2.0, 3.0, 4.0, 4.0, 3.0, 2.0, 1.0, 0.0, 0.0, -1.0, -2.0]),
    ("loudness", "Loudness", [5.0, 4.0, 3.0, 1.0, 0.0, -1.0, -1.0, 0.0, 0.0, 1.0, 2.0, 3.0, 4.0, 4.5, 4.0, 3.0]),
    ("rock", "Rock", [4.0, 3.5, 3.0, 2.0, -1.0, -2.0, -1.0, 1.0, 2.0, 3.0, 3.5, 4.0, 4.0, 3.0, 2.0, 1.0]),
    ("pop", "Pop", [-1.0, 0.0, 1.0, 2.0, 3.0, 3.0, 2.0, 1.0, 0.0, 1.0, 2.0, 2.0, 2.0, 2.0, 1.0, 0.0]),
    ("classical", "Classical", [3.0, 2.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 2.0, 3.0, 3.0, 2.0]),
    ("jazz", "Jazz", [3.0, 2.0, 1.0, 1.0, -1.0, -1.0, 0.0, 1.0, 2.0, 2.0, 2.0, 2.0, 2.0, 2.0, 2.0, 2.0]),
    ("electronic", "Electronic", [4.0, 3.5, 3.0, 1.0, 0.0, -1.0, 0.0, 1.0, 2.0, 3.0, 3.0, 2.0, 2.0, 3.0, 4.0, 3.5]),
    ("hip_hop", "Hip-Hop", [5.0, 4.5, 4.0, 3.0, 1.0, 0.0, 0.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 2.0, 2.0, 2.0]),
    ("r_and_b", "R&B", [3.0, 5.0, 4.0, 2.0, 1.0, 0.0, 1.0, 1.0, 1.0, 1.0, 2.0, 2.0, 2.0, 1.0, 1.0, 1.0]),
    ("acoustic", "Acoustic", [3.0, 2.0, 1.0, 1.0, 2.0, 2.0, 1.0, 0.0, 0.0, 1.0, 1.0, 2.0, 3.0, 3.0, 2.0, 1.0]),
    ("podcast", "Podcast / Speech", [-3.0, -2.0, -1.0, 0.0, 1.0, 2.0, 3.0, 4.0, 4.0, 3.0, 2.0, 1.0, 0.0, -1.0, -2.0, -3.0]),
];

fn popular() -> Vec<HeadphoneEntry> {
    let e = |name: &str, kind: &str, path: &str, file: &str| HeadphoneEntry { name: name.into(), kind: kind.into(), path: path.into(), file_name: file.into() };
    vec![
        e("Sony WH-1000XM5 (Rtings)", "over-ear", "Rtings/Bruel & Kjaer 5128 over-ear/Sony WH-1000XM5", "Sony WH-1000XM5.csv"),
        e("Apple AirPods Pro2 (Rtings)", "in-ear", "Rtings/Bruel & Kjaer 5128 in-ear/Apple AirPods Pro2", "Apple AirPods Pro2.csv"),
        e("Sony WF-1000XM5 (Rtings)", "in-ear", "Rtings/Bruel & Kjaer 5128 in-ear/Sony WF-1000XM5", "Sony WF-1000XM5.csv"),
        e("Samsung Galaxy Buds3 Pro (Rtings)", "in-ear", "Rtings/Bruel & Kjaer 5128 in-ear/Samsung Galaxy Buds3 Pro", "Samsung Galaxy Buds3 Pro.csv"),
        e("Sennheiser HD 600 (Rtings)", "over-ear", "Rtings/Bruel & Kjaer 5128 over-ear/Sennheiser HD 600", "Sennheiser HD 600.csv"),
    ]
}

fn fallback_index() -> Vec<HeadphoneEntry> {
    let e = |name: &str, kind: &str, path: &str, file: &str| HeadphoneEntry { name: name.into(), kind: kind.into(), path: path.into(), file_name: file.into() };
    let mut v = popular();
    v.extend([
        e("Sennheiser HD 600 (Filk)", "over-ear", "Filk/over-ear/Sennheiser HD 600", "Sennheiser HD 600.csv"),
        e("Sennheiser HD 600 (Innerfidelity)", "over-ear", "Innerfidelity/over-ear/Sennheiser HD 600", "Sennheiser HD 600.csv"),
        e("Samsung Galaxy Buds2 Pro (Rtings)", "in-ear", "Rtings/Bruel & Kjaer 5128 in-ear/Samsung Galaxy Buds2 Pro", "Samsung Galaxy Buds2 Pro.csv"),
        e("Sony WF-1000XM5 (Kazi)", "in-ear", "Kazi/in-ear/Sony WF-1000XM5", "Sony WF-1000XM5.csv"),
        e("Samsung Galaxy Buds3 Pro (DHRME)", "in-ear", "DHRME/in-ear/Samsung Galaxy Buds3 Pro", "Samsung Galaxy Buds3 Pro.csv"),
        e("Apple AirPods Pro (Super Review)", "in-ear", "Super Review/in-ear/Apple AirPods Pro", "Apple AirPods Pro.csv"),
        e("Sennheiser HD 600 (2020) (Kuulokenurkka)", "over-ear", "Kuulokenurkka/over-ear/Sennheiser HD 600 (2020)", "Sennheiser HD 600 (2020).csv"),
    ]);
    v
}

static TARGETS: LazyLock<Vec<(String, String, Vec<FreqPoint>)>> = LazyLock::new(|| {
    let mut out: Vec<(String, String, Vec<FreqPoint>)> = Vec::new();
    for line in TARGET_DATA.lines() {
        if let Some(h) = line.strip_prefix('#') {
            let (id, label) = h.split_once('|').unwrap_or((h, h));
            out.push((id.into(), label.into(), Vec::new()));
        } else if let Some(last) = out.last_mut() {
            let mut it = line.split_whitespace().filter_map(|s| s.parse::<f64>().ok());
            if let (Some(freq), Some(gain)) = (it.next(), it.next()) {
                last.2.push(FreqPoint { freq, gain });
            }
        }
    }
    out
});

fn target(id: &str) -> Option<&'static [FreqPoint]> {
    TARGETS.iter().find(|t| t.0 == id).map(|t| t.2.as_slice())
}

fn generate_frequencies(count: usize, min: f64, max: f64) -> Vec<f64> {
    let lo = min.max(10.0);
    let hi = max.min(96000.0);
    if count <= 1 {
        return vec![(lo * hi).sqrt().round()];
    }
    (0..count).map(|i| (lo * (hi / lo).powf(i as f64 / (count - 1) as f64)).round()).collect()
}

fn graphic_q(count: usize) -> f64 {
    2.5 * (16.0 / count.max(1) as f64).sqrt()
}

fn graphic_bands(gains: &[f64]) -> Vec<EqBand> {
    let q = graphic_q(gains.len());
    generate_frequencies(gains.len(), 20.0, 20000.0)
        .into_iter()
        .zip(gains)
        .map(|(freq, &gain)| EqBand { freq, gain, q, kind: FilterKind::Peaking, enabled: true })
        .collect()
}

fn interpolate_gains(source: &[f64], target: usize) -> Vec<f64> {
    if source.len() == target {
        return source.to_vec();
    }
    if source.is_empty() {
        return vec![0.0; target];
    }
    (0..target)
        .map(|i| {
            let idx = if target > 1 { i as f64 / (target - 1) as f64 * (source.len() - 1) as f64 } else { 0.0 };
            let lo = idx.floor() as usize;
            let hi = (idx.ceil() as usize).min(source.len() - 1);
            let v = source[lo] + (source[hi] - source[lo]) * (idx - lo as f64);
            (v * 10.0).round() / 10.0
        })
        .collect()
}

fn biquad_response(f: f64, band: &EqBand, sr: f64) -> f64 {
    if !band.enabled {
        return 0.0;
    }
    let w = 2.0 * PI * band.freq / sr;
    let p = 2.0 * PI * f / sr;
    let s = w.sin() / (2.0 * band.q);
    let a = 10f64.powf(band.gain / 40.0);
    let c = w.cos();
    let (b0, b1, b2, a0, a1, a2) = match band.kind {
        FilterKind::Peaking => (1.0 + s * a, -2.0 * c, 1.0 - s * a, 1.0 + s / a, -2.0 * c, 1.0 - s / a),
        FilterKind::Lowshelf => {
            let sq = 2.0 * a.sqrt() * s;
            (
                a * (a + 1.0 - (a - 1.0) * c + sq),
                2.0 * a * (a - 1.0 - (a + 1.0) * c),
                a * (a + 1.0 - (a - 1.0) * c - sq),
                a + 1.0 + (a - 1.0) * c + sq,
                -2.0 * (a - 1.0 + (a + 1.0) * c),
                a + 1.0 + (a - 1.0) * c - sq,
            )
        }
        FilterKind::Highshelf => {
            let sq = 2.0 * a.sqrt() * s;
            (
                a * (a + 1.0 + (a - 1.0) * c + sq),
                -2.0 * a * (a - 1.0 + (a + 1.0) * c),
                a * (a + 1.0 + (a - 1.0) * c - sq),
                a + 1.0 - (a - 1.0) * c + sq,
                2.0 * (a - 1.0 - (a + 1.0) * c),
                a + 1.0 - (a - 1.0) * c - sq,
            )
        }
    };
    let (b0, b1, b2, a1, a2) = (b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0);
    let (cp, c2p) = (p.cos(), (2.0 * p).cos());
    let n = b0 * b0 + b1 * b1 + b2 * b2 + 2.0 * (b0 * b1 + b1 * b2) * cp + 2.0 * b0 * b2 * c2p;
    let d = 1.0 + a1 * a1 + a2 * a2 + 2.0 * (a1 + a1 * a2) * cp + 2.0 * a2 * c2p;
    10.0 * (n / d).log10()
}

fn total_response(f: f64, bands: &[EqBand], sr: f64) -> f64 {
    bands.iter().map(|b| biquad_response(f, b, sr)).sum()
}

fn auto_preamp(bands: &[EqBand], sr: f64) -> f64 {
    let step = 2f64.powf(1.0 / 24.0);
    let mut f = 20.0;
    let mut peak: f64 = 0.0;
    while f <= 20000.0 {
        peak = peak.max(total_response(f, bands, sr));
        f *= step;
    }
    if peak > 0.0 {
        -(peak * 10.0).round() / 10.0
    } else {
        0.0
    }
}

fn interpolate(freq: f64, data: &[FreqPoint]) -> f64 {
    let (Some(first), Some(last)) = (data.first(), data.last()) else { return 0.0 };
    if freq <= first.freq {
        return first.gain;
    }
    if freq >= last.freq {
        return last.gain;
    }
    for w in data.windows(2) {
        if freq >= w[0].freq && freq <= w[1].freq {
            return w[0].gain + (freq - w[0].freq) / (w[1].freq - w[0].freq) * (w[1].gain - w[0].gain);
        }
    }
    0.0
}

fn normalization_offset(measurement: &[FreqPoint], target: Option<&[FreqPoint]>) -> f64 {
    let mid = measurement.iter().filter(|p| p.freq >= 250.0 && p.freq <= 2500.0);
    match target {
        None => {
            let (sum, n) = mid.fold((0.0, 0), |(s, n), p| (s + p.gain, n + 1));
            if n > 0 {
                sum / n as f64
            } else {
                interpolate(1000.0, measurement)
            }
        }
        Some(t) => {
            let (st, sm, n) = mid.fold((0.0, 0.0, 0), |(st, sm, n), p| (st + interpolate(p.freq, t), sm + p.gain, n + 1));
            if n > 0 {
                st / n as f64 - sm / n as f64
            } else {
                interpolate(1000.0, t) - interpolate(1000.0, measurement)
            }
        }
    }
}

fn run_autoeq(measurement: &[FreqPoint], target: &[FreqPoint], band_count: usize, max_freq: f64, min_freq: f64, max_q: f64, sr: f64) -> Vec<EqBand> {
    const MAX_BOOST: f64 = 30.0;
    const MAX_CUT: f64 = 30.0;
    const MIN_Q: f64 = 0.6;
    if min_freq > max_freq {
        return Vec::new();
    }
    let off = normalization_offset(measurement, Some(target));
    let mut err: Vec<FreqPoint> = measurement.iter().map(|p| FreqPoint { freq: p.freq, gain: p.gain + off - interpolate(p.freq, target) }).collect();
    if !err.iter().any(|p| p.freq >= min_freq && p.freq <= max_freq) {
        return Vec::new();
    }
    let mut out: Vec<EqBand> = Vec::new();
    for _ in 0..band_count {
        let (mut max_dev, mut max_weighted, mut peak_freq, mut peak_idx) = (0.0f64, 0.0f64, 1000.0f64, 0usize);
        for j in 0..err.len() {
            let p = &err[j];
            if p.freq < min_freq || p.freq > max_freq {
                continue;
            }
            let mut v = p.gain;
            if j > 0 && j < err.len() - 1 {
                v = (err[j - 1].gain + v + err[j + 1].gain) / 3.0;
            }
            let w = if p.freq < 300.0 {
                1.5
            } else if p.freq < 4000.0 {
                1.0
            } else if p.freq < 8000.0 {
                0.5
            } else {
                0.25
            };
            if (v * w).abs() > max_weighted.abs() {
                max_weighted = (v * w).abs();
                max_dev = v;
                peak_freq = p.freq;
                peak_idx = j;
            }
        }
        let mut gain = -max_dev;
        let mut safe_boost = MAX_BOOST;
        if peak_freq > 3000.0 {
            safe_boost = 6.0;
        }
        if peak_freq > 6000.0 {
            safe_boost = 3.0;
        }
        gain = gain.min(safe_boost).max(-MAX_CUT);
        if gain.abs() < 0.2 {
            break;
        }
        let threshold = (max_dev / 2.0).abs();
        let lower = (0..=peak_idx).rev().find(|&k| err[k].gain.abs() < threshold).map(|k| err[k].freq);
        let upper = (peak_idx..err.len()).find(|&k| err[k].gain.abs() < threshold).map(|k| err[k].freq);
        let (lower_freq, upper_freq) = match (lower, upper) {
            (Some(l), Some(u)) => (l, u),
            (None, Some(u)) => (peak_freq * peak_freq / u, u),
            (Some(l), None) => (l, peak_freq * peak_freq / l),
            (None, None) => (peak_freq / std::f64::consts::SQRT_2, peak_freq * std::f64::consts::SQRT_2),
        };
        let bandwidth = (upper_freq / lower_freq.max(1.0)).log2().max(0.1);
        let mut q = 2f64.powf(bandwidth).sqrt() / (2f64.powf(bandwidth) - 1.0);
        q = q.min(max_q).max(MIN_Q);
        if peak_freq > 5000.0 && q > 3.0 {
            q = 3.0;
        }
        if gain > 0.0 && q > 2.0 {
            q = 2.0;
        }
        let mut band = EqBand { freq: peak_freq, gain, q, kind: FilterKind::Peaking, enabled: true };
        let cumulative = gain + total_response(peak_freq, &out, sr);
        if cumulative > MAX_BOOST {
            band.gain = gain - (cumulative - MAX_BOOST);
            if band.gain < 0.2 {
                continue;
            }
        }
        for p in err.iter_mut() {
            p.gain += biquad_response(p.freq, &band, sr);
        }
        out.push(band);
    }
    out.sort_by(|a, b| a.freq.total_cmp(&b.freq));
    out
}

fn parse_raw_data(raw: &str) -> Vec<FreqPoint> {
    let lines: Vec<&str> = raw.trim().lines().collect();
    let Some(first) = lines.first().map(|l| l.trim()) else { return Vec::new() };
    let delim: Option<char> = if first.contains(';') {
        Some(';')
    } else if first.contains(',') {
        Some(',')
    } else if first.contains('\t') {
        Some('\t')
    } else {
        None
    };
    let split = |l: &str| -> Vec<String> {
        match delim {
            Some(d) => l.split(d).map(|s| s.trim().to_string()).collect(),
            None => l.split_whitespace().map(str::to_string).collect(),
        }
    };
    let (mut fi, mut gi) = (0usize, 1usize);
    if first.chars().any(|c| c.is_ascii_alphabetic()) {
        let headers: Vec<String> = split(first).into_iter().map(|h| h.to_lowercase().replace(['\'', '"'], "")).collect();
        if let Some(i) = headers.iter().position(|h| h.contains("freq") || h == "f") {
            fi = i;
        }
        if let Some(i) = headers.iter().position(|h| h == "raw") {
            gi = i;
        } else if let Some(i) = headers.iter().position(|h| h.contains("spl") || h.contains("gain") || h.contains("db") || h.contains("mag")) {
            if i != fi {
                gi = i;
            }
        }
    }
    let mut points: Vec<FreqPoint> = Vec::new();
    for line in &lines {
        let l = line.trim();
        if !l.starts_with(|c: char| c.is_ascii_digit() || c == '-' || c == '.') {
            continue;
        }
        let parts = split(l);
        if parts.len() <= fi.max(gi) {
            continue;
        }
        let fix = |s: &str| if delim != Some(',') { s.replacen(',', ".", 1) } else { s.to_string() };
        if let (Ok(freq), Ok(gain)) = (fix(&parts[fi]).parse::<f64>(), fix(&parts[gi]).parse::<f64>()) {
            points.push(FreqPoint { freq, gain });
        }
    }
    points.sort_by(|a, b| a.freq.total_cmp(&b.freq));
    points
}

fn parse_index(paths: impl Iterator<Item = String>) -> Vec<HeadphoneEntry> {
    const SKIP: &[&str] = &["parametriceq", "fixedbandeq", "graphiceq", "convolution", "fixed band eq", "parametric eq", "graphic eq"];
    let mut out: Vec<HeadphoneEntry> = Vec::new();
    for path in paths {
        if !path.starts_with("results/") || !(path.ends_with(".csv") || path.ends_with(".txt")) {
            continue;
        }
        let mut parts: Vec<&str> = path.split('/').collect();
        if parts.len() < 4 {
            continue;
        }
        let file = parts.pop().unwrap_or_default();
        let lower = file.to_lowercase();
        if SKIP.iter().any(|s| lower.contains(s)) {
            continue;
        }
        let name = parts[parts.len() - 1];
        let lp = path.to_lowercase();
        let kind = if lp.contains("in-ear") || lp.contains("iem") || lp.contains("earbud") { "in-ear" } else { "over-ear" };
        out.push(HeadphoneEntry { name: format!("{name} ({})", parts[1]), kind: kind.into(), path: parts[1..].join("/"), file_name: file.into() });
    }
    out.sort_by_cached_key(|e| e.name.to_lowercase());
    out
}

fn log_grid(points: usize) -> Vec<f64> {
    let n = points.max(2);
    (0..n).map(|i| 20.0 * 1000f64.powf(i as f64 / (n - 1) as f64)).collect()
}

fn clamp_settings(mut s: DspSettings) -> DspSettings {
    s.bands.truncate(MAX_BANDS);
    for b in s.bands.iter_mut() {
        b.freq = if b.freq.is_finite() { b.freq.clamp(10.0, 22000.0) } else { 1000.0 };
        b.gain = if b.gain.is_finite() { b.gain.clamp(-GAIN_LIMIT, GAIN_LIMIT) } else { 0.0 };
        b.q = if b.q.is_finite() { b.q.clamp(0.1, 30.0) } else { 1.0 };
    }
    s.width = if s.width.is_finite() { s.width.clamp(0.0, 2.0) } else { 1.0 };
    s.autoeq_bands = s.autoeq_bands.clamp(1, MAX_BANDS as u32);
    s.autoeq_max_freq = s.autoeq_max_freq.clamp(1000, 22000);
    if ![44100, 48000, 96000].contains(&s.autoeq_sample_rate) {
        s.autoeq_sample_rate = 48000;
    }
    s.preamp = if s.auto_preamp {
        auto_preamp(&s.bands, DEFAULT_SR)
    } else if s.preamp.is_finite() {
        s.preamp.clamp(-PREAMP_LIMIT, PREAMP_LIMIT)
    } else {
        0.0
    };
    s
}

#[derive(uniffi::Object)]
pub struct Dsp {
    http: reqwest::Client,
    dir: PathBuf,
    store: JsonFile<Stored>,
    index: Mutex<Option<Vec<HeadphoneEntry>>>,
}

static ENGINE: OnceLock<Arc<Dsp>> = OnceLock::new();

#[uniffi::export]
pub fn dsp_engine(data_dir: String) -> Arc<Dsp> {
    ENGINE
        .get_or_init(|| {
            let dir = PathBuf::from(data_dir);
            let _ = std::fs::create_dir_all(&dir);
            let http = reqwest::Client::builder()
                .user_agent("Monochrome")
                .connect_timeout(Duration::from_secs(15))
                .timeout(Duration::from_secs(60))
                .build()
                .expect("http client");
            Arc::new(Dsp { http, store: JsonFile::load(dir.join("dsp.json")), dir, index: Mutex::new(None) })
        })
        .clone()
}

impl Dsp {
    fn save(&self, s: DspSettings) -> DspSettings {
        let s = clamp_settings(s);
        let out = s.clone();
        self.store.update(|st| {
            if st.settings == s {
                return false;
            }
            st.settings = s;
            true
        });
        out
    }

    fn cached_index(&self) -> Option<IndexCache> {
        let c: IndexCache = read_json(&self.dir.join("autoeq_index.json"));
        (!c.data.is_empty()).then_some(c)
    }

    async fn load_index(self: Arc<Self>) -> Vec<HeadphoneEntry> {
        if let Some(v) = self.index.lock().unwrap().clone() {
            return v;
        }
        let cached = self.cached_index();
        if let Some(c) = cached.as_ref().filter(|c| now_ms() - c.timestamp < INDEX_TTL_MS) {
            *self.index.lock().unwrap() = Some(c.data.clone());
            return c.data.clone();
        }
        #[derive(Deserialize)]
        struct Item {
            path: String,
        }
        #[derive(Deserialize)]
        struct Tree {
            tree: Vec<Item>,
        }
        let http = self.http.clone();
        let fetched = run(async move {
            let res = http.get(INDEX_URL).header("Accept", "application/vnd.github+json").send().await?;
            if !res.status().is_success() {
                return Err(CoreError::api(res.status().as_u16(), "GitHub error"));
            }
            let bytes = res.bytes().await?;
            let tree: Tree = serde_json::from_slice(&bytes)?;
            Ok(parse_index(tree.tree.into_iter().map(|i| i.path)))
        })
        .await;
        let list = match fetched {
            Ok(v) if !v.is_empty() => {
                if let Ok(s) = serde_json::to_string(&IndexCache { timestamp: now_ms(), data: v.clone() }) {
                    write_atomic(&self.dir.join("autoeq_index.json"), &s);
                }
                *self.index.lock().unwrap() = Some(v.clone());
                v
            }
            _ => cached.map(|c| c.data).unwrap_or_else(fallback_index),
        };
        list
    }
}

#[uniffi::export]
impl Dsp {
    pub fn settings(&self) -> DspSettings {
        self.store.read(|s| s.settings.clone())
    }

    pub fn update(&self, settings: DspSettings) -> DspSettings {
        self.save(settings)
    }

    pub fn presets(&self) -> Vec<EqPreset> {
        PRESETS.iter().map(|(id, name, g)| EqPreset { id: (*id).into(), name: (*name).into(), gains: g.to_vec() }).collect()
    }

    pub fn apply_preset(&self, id: String) -> DspSettings {
        let Some((_, _, gains)) = PRESETS.iter().find(|p| p.0 == id) else { return self.settings() };
        let mut s = self.settings();
        let n = s.bands.len().clamp(MIN_BANDS, MAX_BANDS);
        s.bands = graphic_bands(&interpolate_gains(gains, n));
        s.preset = Some(id);
        s.eq_enabled = true;
        self.save(s)
    }

    pub fn set_band_count(&self, count: u32) -> DspSettings {
        let mut s = self.settings();
        let n = (count as usize).clamp(MIN_BANDS, MAX_BANDS);
        let gains: Vec<f64> = s.bands.iter().map(|b| b.gain).collect();
        s.bands = graphic_bands(&interpolate_gains(&gains, n));
        self.save(s)
    }

    pub fn reset(&self) -> DspSettings {
        let mut s = self.settings();
        let n = s.bands.len().clamp(MIN_BANDS, MAX_BANDS);
        s.bands = graphic_bands(&vec![0.0; n]);
        s.preset = Some("flat".into());
        s.preamp = 0.0;
        self.save(s)
    }

    pub fn graphic_layout(&self, count: u32) -> Vec<EqBand> {
        graphic_bands(&vec![0.0; (count as usize).clamp(MIN_BANDS, MAX_BANDS)])
    }

    pub fn profiles(&self) -> Vec<EqProfile> {
        self.store.read(|s| s.profiles.clone())
    }

    pub fn save_profile(&self, name: String) -> Vec<EqProfile> {
        let name = name.trim().to_string();
        if name.is_empty() {
            return self.profiles();
        }
        let s = self.settings();
        let now = now_ms();
        self.store.update(|st| {
            st.profiles.retain(|p| p.name != name);
            st.profiles.push(EqProfile { id: format!("custom_{now}"), name, bands: s.bands.clone(), preamp: s.preamp, created_at: now });
            true
        });
        self.profiles()
    }

    pub fn delete_profile(&self, id: String) -> Vec<EqProfile> {
        self.store.update(|st| {
            let n = st.profiles.len();
            st.profiles.retain(|p| p.id != id);
            st.profiles.len() != n
        });
        self.profiles()
    }

    pub fn apply_profile(&self, id: String) -> DspSettings {
        let Some(p) = self.profiles().into_iter().find(|p| p.id == id) else { return self.settings() };
        let mut s = self.settings();
        s.bands = p.bands;
        s.preamp = p.preamp;
        s.preset = Some(p.id);
        s.eq_enabled = true;
        self.save(s)
    }

    pub fn response(&self, bands: Vec<EqBand>, points: u32) -> Vec<FreqPoint> {
        log_grid(points as usize).into_iter().map(|freq| FreqPoint { freq, gain: total_response(freq, &bands, DEFAULT_SR) }).collect()
    }

    pub fn peak_preamp(&self, bands: Vec<EqBand>) -> f64 {
        auto_preamp(&bands, DEFAULT_SR)
    }

    pub fn targets(&self) -> Vec<AutoEqTarget> {
        TARGETS.iter().map(|t| AutoEqTarget { id: t.0.clone(), label: t.1.clone() }).collect()
    }

    pub fn popular_headphones(&self) -> Vec<HeadphoneEntry> {
        popular()
    }

    pub async fn search_headphones(self: Arc<Self>, query: String, kind: Option<String>, limit: u32) -> Vec<HeadphoneEntry> {
        let all = self.load_index().await;
        let q = query.trim().to_lowercase();
        all.into_iter()
            .filter(|e| kind.as_deref().is_none_or(|k| k == "all" || e.kind == k))
            .filter(|e| q.is_empty() || e.name.to_lowercase().contains(&q))
            .take(limit as usize)
            .collect()
    }

    pub async fn measurement(self: Arc<Self>, entry: HeadphoneEntry) -> Result<Vec<FreqPoint>> {
        let last = self.store.read(|s| (s.settings.headphone.clone(), s.measurement.clone()));
        if last.0.as_ref() == Some(&entry) && !last.1.is_empty() {
            return Ok(last.1);
        }
        let path = entry.path.split('/').map(crate::http::enc_component).collect::<Vec<_>>().join("/");
        let file = crate::http::enc_component(&entry.file_name);
        let urls = [
            format!("https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results/{path}/{file}"),
            format!("https://cdn.jsdelivr.net/gh/jaakkopasanen/AutoEq@master/results/{path}/{file}"),
        ];
        let http = self.http.clone();
        let name = entry.name.clone();
        let points = run(async move {
            for url in urls {
                let Ok(res) = http.get(&url).send().await else { continue };
                if !res.status().is_success() {
                    continue;
                }
                let Ok(text) = res.text().await else { continue };
                let t = text.trim_start();
                if t.starts_with("<!") || t.starts_with("<html") {
                    continue;
                }
                let points = parse_raw_data(&text);
                if !points.is_empty() {
                    return Ok(points);
                }
            }
            Err(CoreError::msg(format!("Failed to fetch data for {name}")))
        })
        .await?;
        Ok(points)
    }

    pub fn autoeq(&self, measurement: Vec<FreqPoint>, target_id: String, band_count: u32, max_freq: f64, sample_rate: f64) -> Vec<EqBand> {
        let Some(t) = target(&target_id) else { return Vec::new() };
        run_autoeq(&measurement, t, band_count as usize, max_freq, 20.0, 5.0, sample_rate)
    }

    pub async fn apply_autoeq(self: Arc<Self>, entry: HeadphoneEntry) -> Result<AutoEqResult> {
        let measurement = self.clone().measurement(entry.clone()).await?;
        let mut s = self.settings();
        let t = target(&s.autoeq_target).ok_or_else(|| CoreError::Malformed("Invalid target curve".into()))?;
        let sr = s.autoeq_sample_rate as f64;
        let mut bands = run_autoeq(&measurement, t, s.autoeq_bands as usize, s.autoeq_max_freq as f64, 20.0, 5.0, sr);
        let applied = bands.len() as u32;
        let max = sr / 2.0 - 1.0;
        for b in bands.iter_mut() {
            b.freq = b.freq.min(max).round();
        }
        if !bands.is_empty() {
            while bands.len() < MIN_BANDS {
                let last = bands.last().map(|b| b.freq).unwrap_or(1000.0);
                bands.push(EqBand { freq: (last * 2.0).min(max).round(), gain: 0.0, q: 1.0, kind: FilterKind::Peaking, enabled: true });
            }
            s.bands = bands;
            s.preset = None;
            s.eq_enabled = true;
            if s.auto_preamp {
                s.preamp = auto_preamp(&s.bands, sr);
            }
        }
        s.headphone = Some(entry);
        let settings = self.save(s);
        self.store.update(|st| {
            st.measurement = measurement;
            true
        });
        Ok(AutoEqResult { settings, applied })
    }

    pub fn autoeq_curves(&self, points: u32) -> AutoEqCurves {
        let (s, measurement) = self.store.read(|st| (st.settings.clone(), st.measurement.clone()));
        let grid = log_grid(points as usize);
        let Some(t) = target(&s.autoeq_target) else { return AutoEqCurves { measurement: vec![], target: vec![], corrected: vec![] } };
        let t_center = normalization_offset(t, None);
        let target_curve: Vec<FreqPoint> = grid.iter().map(|&f| FreqPoint { freq: f, gain: interpolate(f, t) - t_center }).collect();
        if measurement.is_empty() || s.headphone.is_none() {
            return AutoEqCurves { measurement: vec![], target: target_curve, corrected: vec![] };
        }
        let off = normalization_offset(&measurement, Some(t)) - t_center;
        let m: Vec<FreqPoint> = grid.iter().map(|&f| FreqPoint { freq: f, gain: interpolate(f, &measurement) + off }).collect();
        let eq = if s.eq_enabled { s.bands.clone() } else { vec![] };
        let corrected = m.iter().map(|p| FreqPoint { freq: p.freq, gain: p.gain + total_response(p.freq, &eq, DEFAULT_SR) }).collect();
        AutoEqCurves { measurement: m, target: target_curve, corrected }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn targets_parse() {
        assert_eq!(TARGETS.len(), 12);
        assert!(TARGETS.iter().all(|t| t.2.len() >= 2));
        assert_eq!(target("flat").unwrap().len(), 2);
    }

    #[test]
    fn frequencies_and_presets() {
        let f = generate_frequencies(16, 20.0, 20000.0);
        assert_eq!(f.first(), Some(&20.0));
        assert_eq!(f.last(), Some(&20000.0));
        assert_eq!(interpolate_gains(&[0.0, 10.0], 3), vec![0.0, 5.0, 10.0]);
        assert_eq!(PRESETS.len(), 16);
    }

    #[test]
    fn response_and_preamp() {
        let b = EqBand { freq: 1000.0, gain: 6.0, q: 1.0, kind: FilterKind::Peaking, enabled: true };
        assert!((biquad_response(1000.0, &b, 48000.0) - 6.0).abs() < 0.01);
        assert!(biquad_response(20.0, &b, 48000.0).abs() < 0.1);
        let p = auto_preamp(&[b], 48000.0);
        assert!((p + 6.0).abs() < 0.11);
        let ls = EqBand { freq: 100.0, gain: -4.0, q: 0.7, kind: FilterKind::Lowshelf, enabled: true };
        assert!((biquad_response(20.0, &ls, 48000.0) + 4.0).abs() < 0.3);
    }

    #[test]
    fn parses_autoeq_csv() {
        let csv = "frequency,raw,smoothed,error\n20.00,9.97,9.97,2.34\n20.20,9.98,9.98,2.35\n";
        let p = parse_raw_data(csv);
        assert_eq!(p.len(), 2);
        assert_eq!(p[0].gain, 9.97);
        let eu = parse_raw_data("20;1,5\n40;2,5\n");
        assert_eq!(eu[1].gain, 2.5);
    }

    #[test]
    fn autoeq_flattens() {
        let t = target("harman_oe_2018").unwrap();
        let measurement: Vec<FreqPoint> = t.iter().map(|p| FreqPoint { freq: p.freq, gain: p.gain + if (2000.0..4000.0).contains(&p.freq) { 8.0 } else { 0.0 } }).collect();
        let bands = run_autoeq(&measurement, t, 10, 16000.0, 20.0, 5.0, 48000.0);
        assert!(!bands.is_empty());
        assert!(bands.iter().any(|b| b.gain < -3.0 && b.freq > 1500.0 && b.freq < 5000.0));
        assert!(run_autoeq(t, t, 10, 16000.0, 20.0, 5.0, 48000.0).is_empty());
    }

    #[test]
    fn index_parsing() {
        let paths = [
            "results/Rtings/Bruel & Kjaer 5128 in-ear/Apple AirPods Pro2/Apple AirPods Pro2.csv",
            "results/Rtings/Bruel & Kjaer 5128 in-ear/Apple AirPods Pro2/Apple AirPods Pro2 ParametricEQ.txt",
            "results/oratory1990/over-ear/Sennheiser HD 650/Sennheiser HD 650.csv",
            "README.md",
        ];
        let idx = parse_index(paths.iter().map(|s| s.to_string()));
        assert_eq!(idx.len(), 2);
        assert_eq!(idx[0].name, "Apple AirPods Pro2 (Rtings)");
        assert_eq!(idx[0].kind, "in-ear");
        assert_eq!(idx[0].path, "Rtings/Bruel & Kjaer 5128 in-ear/Apple AirPods Pro2");
        assert_eq!(idx[1].kind, "over-ear");
    }

    #[test]
    fn settings_roundtrip() {
        let s = DspSettings::default();
        let json = serde_json::to_string(&s).unwrap();
        let back: DspSettings = serde_json::from_str(&json).unwrap();
        assert_eq!(back, s);
        let partial: DspSettings = serde_json::from_str(r#"{"mono":true}"#).unwrap();
        assert!(partial.mono && partial.bands.len() == 16);
    }
}
