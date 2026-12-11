use crate::downloads::DownloadIndex;
use crate::error::{CoreError, Result};
use crate::http::{android_uri_encode, enc, host_of, read_prefix, Ctx};
use crate::json::*;
use crate::rt::{now_ms, run, run_ok, spawn};
use crate::session::Session;
use crate::store::JsonFile;
use std::collections::{BTreeMap, HashMap};
use std::sync::{Arc, Mutex};

const TTL_MS: i64 = 20 * 60 * 1000;
const PROTECTED_HOSTS: [&str; 3] = ["apiv2.monochrome.st", "apiv2n2.monochrome.st", "senl.monochrome.st"];

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct StreamProbe {
    pub codec: String,
    pub lossless: bool,
    pub sample_rate_hz: Option<i32>,
    pub channels: Option<i32>,
    pub bit_depth: Option<i32>,
    pub bitrate_kbps: Option<i32>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ProbeDetail {
    pub name: String,
    pub value: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct StreamInfo {
    pub url: String,
    pub format: String,
    pub source: String,
    pub lossless: bool,
    pub bitrate: Option<i32>,
    pub quality: String,
    pub excluded: i32,
    pub resolved_at: i64,
}

fn khz(hz: i32) -> String {
    if hz % 1000 == 0 {
        format!("{}", hz / 1000)
    } else {
        format!("{:.1}", hz as f64 / 1000.0)
    }
}

impl StreamProbe {
    fn new(codec: &str, lossless: bool) -> Self {
        StreamProbe { codec: codec.into(), lossless, sample_rate_hz: None, channels: None, bit_depth: None, bitrate_kbps: None }
    }

    fn is_flac(&self) -> bool {
        self.codec == "flac" || self.lossless
    }

    pub fn label(&self) -> String {
        if self.is_flac() {
            match (self.bit_depth, self.sample_rate_hz) {
                (Some(d), Some(r)) => format!("FLAC {d}/{}", khz(r)),
                _ => "FLAC".into(),
            }
        } else {
            let name = if self.codec.contains("aac") || self.codec.contains("mp4") {
                "AAC".to_string()
            } else if self.codec.is_empty() {
                "LOSSY".to_string()
            } else {
                self.codec.to_uppercase()
            };
            match self.bitrate_kbps {
                Some(k) => format!("{name} {k}"),
                None => name,
            }
        }
    }

    pub fn details(&self, excluded: i32) -> Vec<ProbeDetail> {
        let mut out = Vec::new();
        let mut add = |n: &str, v: String| out.push(ProbeDetail { name: n.into(), value: v });
        add("Source", "Auto".into());
        if self.is_flac() {
            add("Format", "FLAC (lossless)".into());
            if let Some(d) = self.bit_depth {
                add("Bit depth", format!("{d}-bit"));
            }
            if let Some(r) = self.sample_rate_hz {
                add("Sample rate", format!("{} kHz", khz(r)));
            }
        } else {
            let base = StreamProbe { bitrate_kbps: None, ..self.clone() };
            add("Format", format!("{} (lossy)", base.label()));
            if let Some(k) = self.bitrate_kbps {
                add("Bitrate", format!("{k} kbps"));
            }
        }
        if let Some(c) = self.channels {
            add(
                "Channels",
                match c {
                    2 => "Stereo".into(),
                    1 => "Mono".into(),
                    _ => c.to_string(),
                },
            );
        }
        if excluded > 0 {
            add("Note", format!("Switched after {excluded} {} failed", if excluded == 1 { "source" } else { "sources" }));
        }
        out
    }

    fn encode(&self) -> String {
        let o = |v: Option<i32>| v.map(|x| x.to_string()).unwrap_or_default();
        [
            self.codec.clone(),
            if self.lossless { "1" } else { "0" }.into(),
            o(self.sample_rate_hz),
            o(self.channels),
            o(self.bit_depth),
            o(self.bitrate_kbps),
        ]
        .join("|")
    }

    fn decode(s: &str) -> Option<Self> {
        let p: Vec<&str> = s.split('|').collect();
        if p.len() < 6 {
            return None;
        }
        let i = |x: &str| x.parse::<i32>().ok();
        Some(StreamProbe {
            codec: p[0].into(),
            lossless: p[1] == "1",
            sample_rate_hz: i(p[2]),
            channels: i(p[3]),
            bit_depth: i(p[4]),
            bitrate_kbps: i(p[5]),
        })
    }
}

impl StreamInfo {
    pub fn label(&self) -> String {
        if self.lossless {
            "FLAC".into()
        } else {
            match self.bitrate {
                Some(b) if b > 0 => format!("{} {b}k", self.format.to_uppercase()),
                _ => self.format.to_uppercase(),
            }
        }
    }
}

pub fn parse_head(b: &[u8]) -> Option<StreamProbe> {
    let u = |i: usize| b[i] as u32;
    let ascii = |from: usize, len: usize| if b.len() >= from + len { &b[from..from + len] } else { &b[0..0] };
    if ascii(0, 4) == b"fLaC" && b.len() >= 22 {
        let rate = (u(18) << 12) | (u(19) << 4) | (u(20) >> 4);
        let channels = ((u(20) >> 1) & 0x7) + 1;
        let depth = (((u(20) & 0x1) << 4) | (u(21) >> 4)) + 1;
        return Some(StreamProbe {
            sample_rate_hz: Some(rate as i32),
            channels: Some(channels as i32),
            bit_depth: Some(depth as i32),
            ..StreamProbe::new("flac", true)
        });
    }
    if ascii(4, 4) == b"ftyp" {
        return Some(StreamProbe::new("aac", false));
    }
    if ascii(0, 3) == b"ID3" || (b.len() > 1 && u(0) == 0xff && (u(1) & 0xe0) == 0xe0) {
        return Some(StreamProbe::new("mp3", false));
    }
    if ascii(0, 4) == b"OggS" {
        return Some(StreamProbe::new("ogg", false));
    }
    None
}

fn node_host(h: &str) -> bool {
    h.strip_prefix("https://").and_then(|r| r.strip_suffix(".monochrome.st")).is_some_and(|l| !l.is_empty() && l.bytes().all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'-'))
}

pub fn protect_url(absolute: &str, s: &str, root_host: Option<&str>) -> String {
    if s.is_empty() {
        return absolute.to_string();
    }
    let Ok(u) = url::Url::parse(absolute) else { return absolute.to_string() };
    let host = u.host_str().unwrap_or("");
    if !PROTECTED_HOSTS.contains(&host) && Some(host) != root_host {
        return absolute.to_string();
    }
    let mut order: Vec<String> = Vec::new();
    let mut values: HashMap<String, Vec<String>> = HashMap::new();
    for (k, v) in u.query_pairs() {
        if k == "s" {
            continue;
        }
        if !values.contains_key(k.as_ref()) {
            order.push(k.to_string());
        }
        values.entry(k.to_string()).or_default().push(v.to_string());
    }
    let mut parts: Vec<String> = Vec::new();
    for k in &order {
        for v in &values[k] {
            parts.push(format!("{}={}", android_uri_encode(k), android_uri_encode(v)));
        }
    }
    parts.push(format!("s={}", android_uri_encode(s)));
    let mut out = u.clone();
    out.set_query(Some(&parts.join("&")));
    out.to_string()
}

#[derive(uniffi::Object)]
pub struct Streams {
    ctx: Arc<Ctx>,
    session: Arc<Session>,
    downloads: Arc<DownloadIndex>,
    cache: Mutex<HashMap<String, StreamInfo>>,
    failed: Mutex<HashMap<String, Vec<String>>>,
    probes: Mutex<HashMap<String, StreamProbe>>,
    saved: JsonFile<BTreeMap<String, String>>,
}

impl Streams {
    pub(crate) fn new(ctx: Arc<Ctx>, session: Arc<Session>, downloads: Arc<DownloadIndex>) -> Self {
        let saved = JsonFile::load(ctx.file("stream_probes.json"));
        Streams {
            ctx,
            session,
            downloads,
            cache: Mutex::default(),
            failed: Mutex::default(),
            probes: Mutex::default(),
            saved,
        }
    }

    pub fn import_saved(&self, entries: HashMap<String, String>) {
        self.saved.update(|m| {
            for (k, v) in entries {
                m.entry(k).or_insert(v);
            }
            true
        });
    }

    pub fn clear(&self) {
        self.cache.lock().unwrap().clear();
        self.failed.lock().unwrap().clear();
    }

    fn failed_for(&self, track_id: &str) -> Vec<String> {
        self.failed.lock().unwrap().get(track_id).cloned().unwrap_or_default()
    }

    pub async fn resolve_inner(&self, track_id: &str, quality: &str) -> Result<StreamInfo> {
        if let Some(local) = self.downloads.local_info(track_id) {
            return Ok(local);
        }
        self.resolve_remote(track_id, quality).await
    }

    pub async fn resolve_remote(&self, track_id: &str, quality: &str) -> Result<StreamInfo> {
        let key = format!("{track_id}|{quality}");
        if let Some(i) = self.cache.lock().unwrap().get(&key) {
            if now_ms() - i.resolved_at < TTL_MS {
                return Ok(i.clone());
            }
        }
        let s = self.session.ensure_inner(false).await;
        let info = self.request(track_id, quality, &s).await?;
        self.cache.lock().unwrap().insert(key, info.clone());
        Ok(info)
    }

    async fn request(&self, track_id: &str, quality: &str, s: &str) -> Result<StreamInfo> {
        let root = self.ctx.root();
        let exclude = self.failed_for(track_id).join(",");
        let mut url = format!("{root}/play/{}?q={quality}", enc(track_id));
        if quality.eq_ignore_ascii_case("dolby_atmos_eac3_high")
            || quality.eq_ignore_ascii_case("dolby_atmos_eac3_low")
        {
            url.push_str("&formats=EAC3_JOC");
        }
        if !s.is_empty() {
            url.push_str(&format!("&s={}", enc(s)));
        }
        if !exclude.is_empty() {
            url.push_str(&format!("&exclude={}", enc(&exclude)));
        }
        let res = self.ctx.http.get(&url).send().await?;
        let code = res.status().as_u16();
        if code == 401 {
            self.session.invalidate();
            return Err(CoreError::SessionRequired);
        }
        if !res.status().is_success() {
            return Err(CoreError::api(code, format!("No stream available ({code})")));
        }
        let v: serde_json::Value = serde_json::from_str(&res.text().await?)?;
        let o = v.as_object().ok_or_else(|| CoreError::Malformed("Malformed response".into()))?;
        crate::audio::remember(track_id, o);
        let path = content_of(o, "url").ok_or_else(|| CoreError::msg("No stream available"))?;
        let base = content_of(o, "host").filter(|h| node_host(h)).unwrap_or_else(|| root.clone());
        let absolute = if path.starts_with("http") { path } else { format!("{base}{path}") };
        let stream_url = protect_url(&absolute, s, host_of(&root).as_deref());
        Ok(StreamInfo {
            url: stream_url,
            format: content_of(o, "format").unwrap_or_else(|| "audio".into()),
            source: content_of(o, "source").unwrap_or_default(),
            lossless: bool_of(o, "lossless"),
            bitrate: int_of(o, "bitrate"),
            quality: quality.into(),
            excluded: self.failed_for(track_id).len() as i32,
            resolved_at: now_ms(),
        })
    }

    pub fn info_any(&self, track_id: &str) -> Option<StreamInfo> {
        let prefix = format!("{track_id}|");
        self.cache.lock().unwrap().iter().find(|(k, _)| k.starts_with(&prefix)).map(|(_, v)| v.clone())
    }

    pub fn forget_inner(&self, track_id: &str) {
        let prefix = format!("{track_id}|");
        self.cache.lock().unwrap().retain(|k, _| !k.starts_with(&prefix));
    }

    async fn probe_inner(&self, info: &StreamInfo) -> Option<StreamProbe> {
        if let Some(p) = self.probes.lock().unwrap().get(&info.url) {
            return Some(p.clone());
        }
        if !info.url.starts_with("http") {
            return None;
        }
        let res = self.ctx.http.get(&info.url).header("Range", "bytes=0-41").send().await.ok()?;
        if !res.status().is_success() {
            return None;
        }
        let bitrate = res
            .headers()
            .get("X-Bitrate")
            .and_then(|h| h.to_str().ok())
            .and_then(|s| s.parse::<i32>().ok())
            .filter(|b| *b > 0);
        let bytes = read_prefix(res, 42).await.ok()?;
        let mut p = parse_head(&bytes)?;
        if !p.lossless {
            p.bitrate_kbps = bitrate.or(info.bitrate);
        }
        self.probes.lock().unwrap().insert(info.url.clone(), p.clone());
        Some(p)
    }

    async fn post_report(ctx: Arc<Ctx>, track_id: String, source: String, ok: bool, quality: String) {
        let body = serde_json::json!({"source": source, "ok": ok, "q": quality}).to_string();
        let url = format!("{}/play/{}/report", ctx.root(), enc(&track_id));
        let _ = ctx.http.post(url).header("Content-Type", "text/plain; charset=utf-8").body(body).send().await;
    }
}

#[uniffi::export]
impl Streams {
    pub async fn resolve(self: Arc<Self>, track_id: String, quality: String) -> Result<StreamInfo> {
        run(async move { self.resolve_inner(&track_id, &quality).await }).await
    }

    pub fn info(&self, track_id: String) -> Option<StreamInfo> {
        self.info_any(&track_id)
    }

    pub fn info_for(&self, track_id: String, quality: String) -> Option<StreamInfo> {
        self.cache.lock().unwrap().get(&format!("{track_id}|{quality}")).cloned()
    }

    pub fn forget(&self, track_id: String) {
        self.forget_inner(&track_id)
    }

    pub fn report(&self, track_id: String, ok: bool) {
        let Some(info) = self.info_any(&track_id) else { return };
        if info.source.is_empty() {
            return;
        }
        if !ok {
            let mut f = self.failed.lock().unwrap();
            let set = f.entry(track_id.clone()).or_default();
            if !set.contains(&info.source) {
                set.push(info.source.clone());
            }
            drop(f);
            self.forget_inner(&track_id);
        }
        spawn(Self::post_report(self.ctx.clone(), track_id, info.source, ok, info.quality));
    }

    pub fn probed(&self, info: StreamInfo) -> Option<StreamProbe> {
        self.probes.lock().unwrap().get(&info.url).cloned()
    }

    pub async fn probe(self: Arc<Self>, info: StreamInfo) -> Option<StreamProbe> {
        run_ok(async move { self.probe_inner(&info).await }).await
    }

    pub fn saved(&self, track_id: String, quality: String) -> Option<StreamProbe> {
        self.saved.read(|m| m.get(&format!("{track_id}|{quality}")).and_then(|s| StreamProbe::decode(s)))
    }

    pub fn save(&self, track_id: String, quality: String, probe: StreamProbe) {
        let k = format!("{track_id}|{quality}");
        let v = probe.encode();
        self.saved.update(|m| {
            if m.get(&k) == Some(&v) {
                false
            } else {
                m.insert(k, v);
                true
            }
        });
    }

    pub fn clear_cache(&self) {
        self.clear()
    }
}

#[uniffi::export]
pub fn probe_label(probe: StreamProbe) -> String {
    probe.label()
}

#[uniffi::export]
pub fn probe_details(probe: StreamProbe, excluded: i32) -> Vec<ProbeDetail> {
    probe.details(excluded)
}

#[uniffi::export]
pub fn stream_info_label(info: StreamInfo) -> String {
    info.label()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn flac_head(rate: u32, channels: u32, depth: u32) -> Vec<u8> {
        let mut b = vec![0u8; 42];
        b[..4].copy_from_slice(b"fLaC");
        b[18] = (rate >> 12) as u8;
        b[19] = (rate >> 4) as u8;
        b[20] = (((rate & 0xf) << 4) | ((channels - 1) << 1) | ((depth - 1) >> 4)) as u8;
        b[21] = (((depth - 1) & 0xf) << 4) as u8;
        b
    }

    #[test]
    fn parses_flac_streaminfo() {
        let p = parse_head(&flac_head(96000, 2, 24)).unwrap();
        assert_eq!((p.sample_rate_hz, p.channels, p.bit_depth), (Some(96000), Some(2), Some(24)));
        assert_eq!(p.label(), "FLAC 24/96");
        let p = parse_head(&flac_head(44100, 1, 16)).unwrap();
        assert_eq!(p.label(), "FLAC 16/44.1");
        let d = p.details(2);
        assert_eq!(d[1].value, "FLAC (lossless)");
        assert_eq!(d[3].value, "44.1 kHz");
        assert_eq!(d[4].value, "Mono");
        assert_eq!(d[5].value, "Switched after 2 sources failed");
    }

    #[test]
    fn detects_lossy_containers() {
        let mut mp4 = vec![0u8; 12];
        mp4[4..8].copy_from_slice(b"ftyp");
        assert_eq!(parse_head(&mp4).unwrap().codec, "aac");
        assert_eq!(parse_head(b"ID3\x04").unwrap().codec, "mp3");
        assert_eq!(parse_head(&[0xff, 0xfb, 0x90]).unwrap().codec, "mp3");
        assert_eq!(parse_head(b"OggS\0").unwrap().codec, "ogg");
        assert!(parse_head(b"fLaC").is_none());
        assert!(parse_head(b"").is_none());
        let mut p = parse_head(&mp4).unwrap();
        p.bitrate_kbps = Some(320);
        assert_eq!(p.label(), "AAC 320");
        assert_eq!(p.details(0)[1].value, "AAC (lossy)");
        assert_eq!(StreamProbe::new("", false).label(), "LOSSY");
    }

    #[test]
    fn saved_probe_round_trip() {
        let p = StreamProbe { bitrate_kbps: None, ..parse_head(&flac_head(48000, 2, 16)).unwrap() };
        assert_eq!(p.encode(), "flac|1|48000|2|16|");
        assert_eq!(StreamProbe::decode(&p.encode()), Some(p));
        assert_eq!(StreamProbe::decode("aac|0||||"), Some(StreamProbe::new("aac", false)));
        assert_eq!(StreamProbe::decode("aac|0|"), None);
    }

    #[test]
    fn protects_stream_urls() {
        let u = protect_url("https://senl.monochrome.st/a/b?x=1&s=old&y=a+b&x=2", "tok en", None);
        assert_eq!(u, "https://senl.monochrome.st/a/b?x=1&x=2&y=a%20b&s=tok%20en");
        assert!(node_host("https://apiv2n2.monochrome.st"));
        assert!(!node_host("https://evil.com/.monochrome.st"));
        assert!(!node_host("https://a.monochrome.st.evil.com"));
        let u = protect_url("https://cdn.example.com/a?s=1", "t", Some("apiv2.monochrome.st"));
        assert_eq!(u, "https://cdn.example.com/a?s=1");
        let u = protect_url("https://my.host/a", "t", Some("my.host"));
        assert_eq!(u, "https://my.host/a?s=t");
        assert_eq!(protect_url("https://senl.monochrome.st/a?s=1", "", None), "https://senl.monochrome.st/a?s=1");
    }

    #[test]
    fn info_label() {
        let i = StreamInfo {
            url: "".into(),
            format: "aac".into(),
            source: "".into(),
            lossless: false,
            bitrate: Some(256),
            quality: "high".into(),
            excluded: 0,
            resolved_at: 0,
        };
        assert_eq!(i.label(), "AAC 256k");
    }
}
