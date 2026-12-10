use crate::error::Result;
use std::path::PathBuf;
use std::sync::RwLock;
use std::time::Duration;

pub const DEFAULT_API_ROOT: &str = "https://apiv2.monochrome.st";

pub struct Ctx {
    pub http: reqwest::Client,
    pub data_dir: PathBuf,
    pub lyrics_ua: String,
    root: RwLock<String>,
}

impl Ctx {
    pub fn new(data_dir: PathBuf, user_agent: &str, lyrics_ua: String, root: String) -> Self {
        let http = reqwest::Client::builder()
            .user_agent(user_agent)
            .connect_timeout(Duration::from_secs(15))
            .read_timeout(Duration::from_secs(30))
            .build()
            .expect("http client");
        Ctx { http, data_dir, lyrics_ua, root: RwLock::new(root) }
    }

    pub fn root(&self) -> String {
        self.root.read().unwrap().clone()
    }

    pub fn set_root(&self, root: String) {
        *self.root.write().unwrap() = root;
    }

    pub fn is_default_root(&self) -> bool {
        self.root() == DEFAULT_API_ROOT
    }

    pub fn file(&self, name: &str) -> PathBuf {
        self.data_dir.join(name)
    }
}

pub fn enc(s: &str) -> String {
    form_urlencoded::byte_serialize(s.as_bytes()).collect()
}

pub fn enc_component(s: &str) -> String {
    let mut out = String::new();
    for b in s.bytes() {
        if b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_' | b'.' | b'~') {
            out.push(b as char);
        } else {
            out.push_str(&format!("%{b:02X}"));
        }
    }
    out
}

pub fn android_uri_encode(s: &str) -> String {
    let mut out = String::new();
    for b in s.bytes() {
        if b.is_ascii_alphanumeric() || matches!(b, b'_' | b'-' | b'!' | b'.' | b'~' | b'\'' | b'(' | b')' | b'*') {
            out.push(b as char);
        } else {
            out.push_str(&format!("%{b:02X}"));
        }
    }
    out
}

pub fn host_of(url: &str) -> Option<String> {
    url::Url::parse(url).ok().and_then(|u| u.host_str().map(str::to_string))
}

pub async fn read_prefix(mut res: reqwest::Response, n: usize) -> Result<Vec<u8>> {
    let mut out = Vec::with_capacity(n);
    while out.len() < n {
        let Some(chunk) = res.chunk().await? else { break };
        let take = (n - out.len()).min(chunk.len());
        out.extend_from_slice(&chunk[..take]);
    }
    Ok(out)
}

pub fn normalize_root(input: &str) -> Option<String> {
    let mut u = input.trim().trim_end_matches('/').to_string();
    if u.is_empty() {
        return None;
    }
    if !u.starts_with("http://") && !u.starts_with("https://") {
        u = format!("https://{u}");
    }
    let authority = u.split("://").nth(1).unwrap_or("").split(['/', '?', '#']).next().unwrap_or("");
    if authority.ends_with(':') {
        return None;
    }
    let parsed = url::Url::parse(&u).ok()?;
    if !matches!(parsed.scheme(), "http" | "https") || parsed.host_str().map_or(true, str::is_empty) {
        return None;
    }
    Some(parsed.to_string().trim_end_matches('/').to_string())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn normalizes_roots() {
        assert_eq!(normalize_root(" apiv2.monochrome.st/ "), Some("https://apiv2.monochrome.st".into()));
        assert_eq!(normalize_root("http://Example.com:8080/api/"), Some("http://example.com:8080/api".into()));
        assert_eq!(normalize_root("   "), None);
        assert_eq!(normalize_root("https://"), None);
    }

    #[test]
    fn encodes_like_java() {
        assert_eq!(enc("a b&c/é*~"), "a+b%26c%2F%C3%A9*%7E");
        assert_eq!(android_uri_encode("a b+c"), "a%20b%2Bc");
    }
}
