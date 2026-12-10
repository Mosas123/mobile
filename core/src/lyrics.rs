use crate::http::{enc_component, Ctx};
use crate::json::*;
use crate::models::{LyricLine, LyricWord, Lyrics, Track};
use crate::rt::run_ok;
use quick_xml::events::Event;
use quick_xml::name::{QName, ResolveResult};
use quick_xml::NsReader;
use regex::Regex;
use std::collections::HashMap;
use std::sync::{Arc, LazyLock, Mutex};

const BASE: &str = "https://lrc.red";
const TTM: &[u8] = b"http://www.w3.org/ns/ttml#metadata";
const WS: &str = r"[ \t\n\x0B\x0C\r]";

static PARENS: LazyLock<Regex> = LazyLock::new(|| Regex::new(&format!(r"{WS}*[(\[].*?[)\]]")).unwrap());
static DASH: LazyLock<Regex> = LazyLock::new(|| Regex::new(&format!(r"{WS}+-{WS}+.*$")).unwrap());
static NON_WORD: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"[^\p{L}\p{N}]+").unwrap());
static WS_RUN: LazyLock<Regex> = LazyLock::new(|| Regex::new(&format!("{WS}+")).unwrap());

pub fn norm(s: &str) -> String {
    let s = s.to_lowercase();
    let s = PARENS.replace_all(&s, "");
    let s = DASH.replace_all(&s, "");
    let s = NON_WORD.replace_all(&s, " ");
    s.trim().to_string()
}

fn kotlin_double(s: &str) -> Option<f64> {
    let t = s.trim();
    if t.is_empty() {
        None
    } else {
        t.parse().ok()
    }
}

pub fn time(v: Option<&str>) -> i64 {
    let Some(v) = v.filter(|v| !v.trim().is_empty()) else { return 0 };
    let t = v.trim();
    if let Some(ms) = t.strip_suffix("ms") {
        return kotlin_double(ms).map(|d| d as i64).unwrap_or(0);
    }
    let t = t.strip_suffix('s').unwrap_or(t);
    (t.split(':').fold(0.0, |acc, part| acc * 60.0 + kotlin_double(part).unwrap_or(0.0)) * 1000.0) as i64
}

struct Span {
    begin: Option<i64>,
    end: Option<i64>,
    role: Option<String>,
}

fn pad(target: &mut [LyricWord]) {
    if let Some(last) = target.last_mut() {
        if !last.text.ends_with(' ') {
            last.text.push(' ');
        }
    }
}

struct Ttml {
    out: Vec<LyricLine>,
    first_agent: Option<String>,
    in_p: bool,
    begin: i64,
    end: i64,
    agent: Option<String>,
    words: Vec<LyricWord>,
    bg: Vec<LyricWord>,
    plain: String,
    stack: Vec<Span>,
}

impl Ttml {
    fn text(&mut self, raw: &str) {
        if !self.in_p || self.stack.iter().any(|s| matches!(s.role.as_deref(), Some("x-translation") | Some("x-roman"))) {
            return;
        }
        let chunk = WS_RUN.replace_all(raw, " ").into_owned();
        let in_bg = self.stack.iter().any(|s| s.role.as_deref() == Some("x-bg"));
        let top_begin = self.stack.last().and_then(|s| s.begin.map(|b| (b, s.end)));
        let target = if in_bg { &mut self.bg } else { &mut self.words };
        if chunk.is_empty() {
        } else if chunk.chars().all(char::is_whitespace) {
            pad(target);
        } else if let Some((b, e)) = top_begin {
            if chunk.starts_with(' ') {
                pad(target);
            }
            target.push(LyricWord { start_ms: b, end_ms: e.unwrap_or(b), text: chunk.trim_start().to_string() });
        } else {
            self.plain.push_str(&chunk);
        }
    }

    fn end_p(&mut self) {
        self.in_p = false;
        let main = if !self.words.is_empty() {
            self.words.iter().map(|w| w.text.as_str()).collect::<String>().trim().to_string()
        } else {
            self.plain.trim().to_string()
        };
        if main.is_empty() && self.bg.is_empty() {
            return;
        }
        let a = if self.begin > 0 { self.begin } else { i64::MAX };
        let b = self.words.first().map_or(i64::MAX, |w| w.start_ms);
        let t = a.min(b);
        self.out.push(LyricLine {
            time_ms: if t == i64::MAX { 0 } else { t },
            text: main,
            end_ms: self.end.max(self.words.last().map_or(0, |w| w.end_ms)).max(self.bg.last().map_or(0, |w| w.end_ms)),
            words: self.words.clone(),
            background: self.bg.clone(),
            align_end: self.agent.is_some() && self.first_agent.is_some() && self.agent != self.first_agent,
        });
    }
}

pub fn parse_ttml(xml: &str) -> Option<Vec<LyricLine>> {
    let mut r = NsReader::from_str(xml);
    r.config_mut().expand_empty_elements = true;
    let mut st = Ttml {
        out: vec![],
        first_agent: None,
        in_p: false,
        begin: 0,
        end: 0,
        agent: None,
        words: vec![],
        bg: vec![],
        plain: String::new(),
        stack: vec![],
    };
    let mut text = String::new();
    loop {
        let ev = r.read_event().ok()?;
        match &ev {
            Event::Text(t) => {
                text.push_str(&t.xml_content().ok()?);
                continue;
            }
            Event::CData(t) => {
                text.push_str(&t.decode().ok()?);
                continue;
            }
            Event::GeneralRef(g) => {
                if let Some(c) = g.resolve_char_ref().ok()? {
                    text.push(c);
                } else {
                    let name = g.decode().ok()?;
                    text.push_str(quick_xml::escape::resolve_predefined_entity(&name)?);
                }
                continue;
            }
            Event::Comment(_) | Event::PI(_) | Event::Decl(_) | Event::DocType(_) => continue,
            _ => {}
        }
        if !text.is_empty() {
            st.text(&std::mem::take(&mut text));
        }
        match ev {
            Event::Start(e) => {
                let mut plain_attr: HashMap<Vec<u8>, String> = HashMap::new();
                let mut ttm_attr: HashMap<Vec<u8>, String> = HashMap::new();
                for a in e.attributes().with_checks(false).flatten() {
                    let value = a.unescape_value().ok()?.into_owned();
                    let (ns, local) = r.resolve_attribute(a.key);
                    match ns {
                        ResolveResult::Unbound => {
                            plain_attr.insert(local.as_ref().to_vec(), value);
                        }
                        ResolveResult::Bound(n) if n.as_ref() == TTM => {
                            ttm_attr.insert(local.as_ref().to_vec(), value);
                        }
                        _ => {}
                    }
                }
                let attr = |k: &str| plain_attr.get(k.as_bytes()).cloned();
                let ttm = |k: &str| ttm_attr.get(k.as_bytes()).cloned();
                match e.local_name().as_ref() {
                    b"p" => {
                        st.in_p = true;
                        st.begin = time(attr("begin").as_deref());
                        st.end = time(attr("end").as_deref());
                        st.agent = ttm("agent");
                        if st.first_agent.is_none() && st.agent.is_some() {
                            st.first_agent = st.agent.clone();
                        }
                        st.words.clear();
                        st.bg.clear();
                        st.plain.clear();
                        st.stack.clear();
                    }
                    b"span" if st.in_p => st.stack.push(Span {
                        begin: attr("begin").map(|v| time(Some(&v))),
                        end: attr("end").map(|v| time(Some(&v))),
                        role: ttm("role"),
                    }),
                    b"br" if st.in_p => st.plain.push(' '),
                    _ => {}
                }
            }
            Event::End(e) => match local(e.name()) {
                b"span" if st.in_p => {
                    st.stack.pop();
                }
                b"p" => st.end_p(),
                _ => {}
            },
            Event::Eof => break,
            _ => {}
        }
    }
    let mut out = st.out;
    out.sort_by_key(|l| l.time_ms);
    Some(out)
}

fn local(q: QName<'_>) -> &[u8] {
    let b = q.into_inner();
    match b.iter().position(|c| *c == b':') {
        Some(i) => &b[i + 1..],
        None => b,
    }
}

#[derive(uniffi::Object)]
pub struct LyricsApi {
    ctx: Arc<Ctx>,
    cache: Mutex<HashMap<String, Lyrics>>,
}

impl LyricsApi {
    pub fn new(ctx: Arc<Ctx>) -> Self {
        LyricsApi { ctx, cache: Mutex::default() }
    }

    async fn call(&self, url: &str) -> Option<String> {
        let res = self.ctx.http.get(url).header("User-Agent", &self.ctx.lyrics_ua).send().await.ok()?;
        if !res.status().is_success() {
            return None;
        }
        res.text().await.ok()
    }

    async fn find_isrc(&self, track: &Track) -> Option<String> {
        let first = track.first_artist();
        let q = format!("{} {}", track.title, first);
        let url = format!("{BASE}/search.json?q={}", enc_component(q.trim()));
        let v: serde_json::Value = serde_json::from_str(&self.call(&url).await?).ok()?;
        let hits = v.as_object()?.get("hits")?.as_array()?.clone();
        let want = norm(&track.title);
        let artist = norm(&first);
        let target = track.duration_ms as f64 / 1000.0;
        let found = objects(&hits)
            .find(|h| {
                let title = norm(&content_of(h, "title").unwrap_or_default());
                let a = norm(&content_of(h, "artist").unwrap_or_default());
                let d = double_of(h, "duration").unwrap_or(0.0);
                title == want
                    && (artist.is_empty() || a.contains(&artist) || artist.contains(&a))
                    && (target <= 0.0 || d <= 0.0 || (d - target).abs() < 4.0)
            })
            .and_then(|h| content_of(h, "isrc"));
        found
    }

    async fn fetch(&self, isrc: &str) -> Option<Lyrics> {
        let ttml = self.call(&format!("{BASE}/s/{isrc}.ttml")).await?;
        let lines = parse_ttml(&ttml)?;
        if lines.is_empty() {
            return None;
        }
        Some(if lines.iter().any(|l| l.time_ms > 0) {
            Lyrics { synced: Some(lines), plain: None, instrumental: false }
        } else {
            Lyrics { synced: None, plain: Some(lines.iter().map(|l| l.text.as_str()).collect::<Vec<_>>().join("\n")), instrumental: false }
        })
    }

    async fn get_inner(&self, track: Track) -> Lyrics {
        if let Some(l) = self.peek(track.clone()) {
            return l;
        }
        let isrc = match track.isrc.clone().filter(|i| !i.trim().is_empty()) {
            Some(i) => Some(i),
            None => self.find_isrc(&track).await,
        };
        let result = match isrc {
            Some(i) => self.fetch(&i).await,
            None => None,
        };
        match result {
            Some(l) => {
                self.cache.lock().unwrap().insert(track.id.clone(), l.clone());
                l
            }
            None => Lyrics { synced: None, plain: None, instrumental: false },
        }
    }
}

impl Default for Lyrics {
    fn default() -> Self {
        Lyrics { synced: None, plain: None, instrumental: false }
    }
}

#[uniffi::export]
impl LyricsApi {
    pub fn peek(&self, track: Track) -> Option<Lyrics> {
        self.cache.lock().unwrap().get(&track.id).cloned()
    }

    pub async fn get(self: Arc<Self>, track: Track) -> Lyrics {
        run_ok(async move { self.get_inner(track).await }).await
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn normalizes_titles() {
        assert_eq!(norm("Song (feat. X) [Remastered] - Live at Y"), "song");
        assert_eq!(norm("Héllo, World!"), "héllo world");
        assert_eq!(norm("  A--B  "), "a b");
    }

    #[test]
    fn parses_times() {
        assert_eq!(time(Some("1500ms")), 1500);
        assert_eq!(time(Some("1:02.5")), 62500);
        assert_eq!(time(Some("12.25s")), 12250);
        assert_eq!(time(Some("00:01:00.000")), 60000);
        assert_eq!(time(Some(" ")), 0);
        assert_eq!(time(None), 0);
        assert_eq!(time(Some("x:2")), 2000);
    }

    const TTML: &str = r#"<?xml version="1.0" encoding="utf-8"?>
<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
<body><div>
<p begin="10.5" end="12.0" ttm:agent="v2"><span begin="10.6" end="11.0">World</span></p>
<p begin="1.0" end="3.0" ttm:agent="v1"><span begin="1.0" end="1.5">Hel</span><span begin="1.5" end="2.0">lo</span> <span begin="2.0" end="2.5">there &amp; you</span><span ttm:role="x-bg"><span begin="2.5" end="3.5">(ooh)</span></span><span ttm:role="x-translation">Hola</span></p>
<p begin="4.0" end="5.0" ttm:agent="v1">Plain<br/>line</p>
<p begin="6" end="7"><span ttm:role="x-translation">only</span></p>
</div></body></tt>"#;

    #[test]
    fn parses_word_synced_ttml() {
        let lines = parse_ttml(TTML).unwrap();
        assert_eq!(lines.len(), 3);
        let l = &lines[0];
        assert_eq!(l.time_ms, 1000);
        assert_eq!(l.text, "Hello there & you");
        assert_eq!(l.words.len(), 3);
        assert_eq!(l.words[1].text, "lo ");
        assert_eq!(l.background, vec![LyricWord { start_ms: 2500, end_ms: 3500, text: "(ooh)".into() }]);
        assert_eq!(l.end_ms, 3500);
        assert!(l.align_end);
        assert_eq!(lines[1].text, "Plain line");
        assert_eq!(lines[2].text, "World");
        assert!(!lines[2].align_end);
        assert_eq!(lines[2].time_ms, 10500);
    }

    #[test]
    fn plain_ttml_and_errors() {
        let lines = parse_ttml(r#"<tt><body><p>One</p><p>Two</p></body></tt>"#).unwrap();
        assert!(lines.iter().all(|l| l.time_ms == 0));
        assert_eq!(lines.iter().map(|l| l.text.as_str()).collect::<Vec<_>>(), vec!["One", "Two"]);
        assert!(parse_ttml("<tt><p>&bogus;</p></tt>").is_none());
    }
}
