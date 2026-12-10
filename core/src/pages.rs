use crate::catalog::{parse_album, parse_artist, parse_track};
use crate::error::{CoreError, Result};
use crate::http::{enc, enc_component, Ctx};
use crate::json::*;
use crate::models::*;
use crate::rt::{run, run_ok};
use crate::MonoCore;
use regex::Regex;
use serde_json::Value;
use std::collections::{HashMap, HashSet};
use std::sync::{Arc, LazyLock, Mutex};

const PICKS: &str = "https://monochrome.st/editors-picks.json";
const MUSICBRAINZ: &str = "https://musicbrainz.org/ws/2";
const MB_UA: &str = "Monochrome/2.0.0 ( https://github.com/monochrome-music/monochrome )";
const MB_TYPES: [&str; 13] = [
    "social network",
    "streaming",
    "official homepage",
    "youtube",
    "video channel",
    "free streaming",
    "soundcloud",
    "bandcamp",
    "patronage",
    "last.fm",
    "discogs",
    "songkick",
    "bandsintown",
];
const PRIMARY: [&str; 10] = ["spotify", "applemusic", "youtube", "ytmusic", "instagram", "x", "tiktok", "facebook", "soundcloud", "bandcamp"];
const MAX_PRIMARY: usize = 7;

const SERVICES: &[(&str, &str, &str)] = &[
    ("ytmusic", "YouTube Music", r"music\.youtube\.com"),
    ("youtube", "YouTube", r"youtube\.com|youtu\.be"),
    ("x", "X", r"twitter\.com|x\.com"),
    ("instagram", "Instagram", r"instagram\.com"),
    ("facebook", "Facebook", r"facebook\.com|fb\.com|fb\.me"),
    ("tiktok", "TikTok", r"tiktok\.com"),
    ("threads", "Threads", r"threads\.net|threads\.com"),
    ("bluesky", "Bluesky", r"bsky\.app"),
    ("spotify", "Spotify", r"spotify\.com|spotify\.link"),
    ("applemusic", "Apple Music", r"music\.apple\.com|itunes\.apple\.com|apple\.co"),
    ("deezer", "Deezer", r"deezer\.com|deezer\.page\.link"),
    ("soundcloud", "SoundCloud", r"soundcloud\.com"),
    ("bandcamp", "Bandcamp", r"bandcamp\.com"),
    ("audiomack", "Audiomack", r"audiomack\.com"),
    ("mixcloud", "Mixcloud", r"mixcloud\.com"),
    ("beatport", "Beatport", r"beatport\.com"),
    ("napster", "Napster", r"napster\.com"),
    ("pandora", "Pandora", r"pandora\.com"),
    ("iheart", "iHeartRadio", r"iheart\.com"),
    ("shazam", "Shazam", r"shazam\.com"),
    ("netease", "NetEase Cloud Music", r"music\.163\.com"),
    ("twitch", "Twitch", r"twitch\.tv"),
    ("discord", "Discord", r"discord\.gg|discord\.com"),
    ("reddit", "Reddit", r"reddit\.com"),
    ("tumblr", "Tumblr", r"tumblr\.com"),
    ("snapchat", "Snapchat", r"snapchat\.com"),
    ("pinterest", "Pinterest", r"pinterest\.[a-z.]+"),
    ("telegram", "Telegram", r"t\.me|telegram\.me"),
    ("whatsapp", "WhatsApp", r"whatsapp\.com|wa\.me"),
    ("vk", "VK", r"vk\.com|vk\.ru"),
    ("weibo", "Weibo", r"weibo\.com|weibo\.cn"),
    ("bilibili", "bilibili", r"bilibili\.com"),
    ("line", "LINE", r"line\.me"),
    ("naver", "Naver", r"naver\.com"),
    ("vimeo", "Vimeo", r"vimeo\.com"),
    ("dailymotion", "Dailymotion", r"dailymotion\.com"),
    ("flickr", "Flickr", r"flickr\.com"),
    ("myspace", "Myspace", r"myspace\.com"),
    ("patreon", "Patreon", r"patreon\.com"),
    ("kofi", "Ko-fi", r"ko-fi\.com"),
    ("linktree", "Linktree", r"linktr\.ee"),
    ("linkfire", "Linkfire", r"lnk\.to"),
    ("substack", "Substack", r"substack\.com"),
    ("medium", "Medium", r"medium\.com"),
    ("amazonmusic", "Amazon Music", r"music\.amazon\.[a-z.]+"),
    ("qobuz", "Qobuz", r"qobuz\.com"),
    ("boomplay", "Boomplay", r"boomplay\.com|boomplaymusic\.com"),
    ("audius", "Audius", r"audius\.co"),
    ("anghami", "Anghami", r"anghami\.com"),
    ("jiosaavn", "JioSaavn", r"jiosaavn\.com|saavn\.com"),
    ("yandexmusic", "Yandex Music", r"music\.yandex\.[a-z.]+"),
    ("kkbox", "KKBOX", r"kkbox\.com"),
    ("melon", "Melon", r"melon\.com"),
    ("github", "GitHub", r"github\.com"),
    ("bandsintown", "Bandsintown", r"bandsintown\.com"),
    ("songkick", "Songkick", r"songkick\.com"),
    ("genius", "Genius", r"genius\.com"),
    ("lastfm", "Last.fm", r"last\.fm|lastfm\.[a-z.]+"),
    ("discogs", "Discogs", r"discogs\.com"),
    ("musicbrainz", "MusicBrainz", r"musicbrainz\.org"),
    ("wikipedia", "Wikipedia", r"wikipedia\.org"),
    ("wikidata", "Wikidata", r"wikidata\.org"),
    ("imdb", "IMDb", r"imdb\.com"),
];

static SERVICE_RX: LazyLock<Vec<Regex>> = LazyLock::new(|| SERVICES.iter().map(|(_, _, p)| Regex::new(&format!(r"(?:^|\.)(?:{p})$")).unwrap()).collect());
static HIDDEN: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"(?:^|\.)(?:tidal\.com|plus\.google\.com)$").unwrap());
static BIO_WIMP: LazyLock<Regex> = LazyLock::new(|| Regex::new(r#"\[wimpLink (?:artist|album|track|playlist)Id="[^"]*"\](.*?)\[/wimpLink\]"#).unwrap());
static BIO_LEGACY: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"\[(artist|album|track|playlist):[^\]]*\](.*?)\[/(?:artist|album|track|playlist)\]").unwrap());
static BIO_DOUBLE: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"\[\[(.*?)\|(.*?)\]\]").unwrap());
static BIO_BR: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"(?i)<br\s*/?>").unwrap());
static BIO_TAG: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"<[^>]+>").unwrap());
static EDITION: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"\s*[(\[].*$|\s+-\s+.*$").unwrap());

static EXTRAS: LazyLock<Mutex<HashMap<String, ArtistExtras>>> = LazyLock::new(Mutex::default);
static POPULAR: LazyLock<Mutex<HashMap<String, PopularState>>> = LazyLock::new(Mutex::default);
static SEARCHES: LazyLock<Mutex<Vec<(String, FullSearch)>>> = LazyLock::new(Mutex::default);
static RESOLVED: LazyLock<Mutex<HashMap<String, Option<String>>>> = LazyLock::new(Mutex::default);

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct SocialLink {
    pub service: String,
    pub label: String,
    pub url: String,
    pub text: String,
    pub primary: bool,
}

#[derive(Debug, Clone, Default, PartialEq, uniffi::Record)]
pub struct ArtistExtras {
    pub bio: Option<String>,
    pub bio_source: Option<String>,
    pub links: Vec<SocialLink>,
    pub popularity: Option<i32>,
}

#[derive(Debug, Clone, Default, PartialEq, uniffi::Record)]
pub struct AlbumExtras {
    pub more_albums: Vec<Album>,
    pub eps_singles: Vec<Album>,
    pub original_year: Option<String>,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct CatalogPlaylist {
    pub id: String,
    pub title: String,
    pub description: Option<String>,
    pub artwork: Option<String>,
    pub track_count: Option<i32>,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct FullSearch {
    pub results: SearchResults,
    pub playlists: Vec<CatalogPlaylist>,
}

#[derive(Debug, Clone, Default, PartialEq, uniffi::Record)]
pub struct ArtistTracksPage {
    pub tracks: Vec<Track>,
    pub has_more: bool,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct EditorPick {
    pub kind: String,
    pub id: String,
    pub title: String,
    pub subtitle: String,
    pub artwork: Option<String>,
    pub explicit: bool,
    pub year: Option<String>,
}

#[derive(Debug, Clone, Default, PartialEq, uniffi::Record)]
pub struct Discography {
    pub albums: Vec<Album>,
    pub eps: Vec<Album>,
    pub singles: Vec<Album>,
}

#[derive(Default)]
struct PopularState {
    tracks: Vec<Track>,
    pending: Vec<String>,
    seeded: bool,
}

fn norm(s: &str) -> String {
    s.to_lowercase().chars().filter(|c| c.is_alphanumeric()).collect()
}

fn base_title(s: &str) -> String {
    norm(&EDITION.replace(s, ""))
}

pub fn strip_bio(text: &str) -> String {
    let s = BIO_BR.replace_all(text, "\n");
    let s = BIO_WIMP.replace_all(&s, "$1");
    let s = BIO_LEGACY.replace_all(&s, "$2");
    let s = BIO_DOUBLE.replace_all(&s, "$1");
    let s = BIO_TAG.replace_all(&s, "");
    s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").trim().to_string()
}

fn host_path(raw: &str) -> Option<(String, String, String)> {
    let u = url::Url::parse(raw.trim()).ok()?;
    if u.scheme() != "http" && u.scheme() != "https" {
        return None;
    }
    let host = u.host_str()?.to_lowercase();
    let path = u.path().trim_end_matches('/').to_string();
    Some((host, path, u.to_string()))
}

pub fn group_links(urls: &[String]) -> Vec<SocialLink> {
    let mut seen = HashSet::new();
    let mut out: Vec<(usize, SocialLink)> = Vec::new();
    for raw in urls {
        let Some((host, path, href)) = host_path(raw) else { continue };
        if HIDDEN.is_match(&host) {
            continue;
        }
        let bare = host.trim_start_matches("www.").trim_start_matches("m.").trim_start_matches("mobile.").to_string();
        if !seen.insert(format!("{bare}{}", path.to_lowercase())) {
            continue;
        }
        let idx = SERVICE_RX.iter().position(|r| r.is_match(&host));
        let (service, label) = idx.map(|i| (SERVICES[i].0, SERVICES[i].1)).unwrap_or(("web", "Website"));
        let shown = host.trim_start_matches("www.");
        let decoded = percent_decode(&path);
        let text = if decoded.is_empty() || decoded == "/" { shown.to_string() } else { format!("{shown}{decoded}") };
        out.push((idx.unwrap_or(usize::MAX), SocialLink { service: service.into(), label: label.into(), url: href, text, primary: false }));
    }
    out.sort_by_key(|(i, _)| *i);
    let mut links: Vec<SocialLink> = out.into_iter().map(|(_, l)| l).collect();
    let mut services: Vec<String> = Vec::new();
    for l in &links {
        if !services.contains(&l.service) {
            services.push(l.service.clone());
        }
    }
    let mut primary: Vec<String> = services.iter().filter(|s| PRIMARY.contains(&s.as_str())).take(MAX_PRIMARY).cloned().collect();
    let rest: Vec<&String> = services.iter().filter(|s| !primary.contains(s)).collect();
    if rest.len() == 1 {
        primary.push(rest[0].clone());
    }
    for l in links.iter_mut() {
        l.primary = primary.contains(&l.service);
    }
    links
}

fn percent_decode(s: &str) -> String {
    let bytes = s.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' && i + 2 < bytes.len() {
            if let Some(b) = std::str::from_utf8(&bytes[i + 1..i + 3]).ok().and_then(|h| u8::from_str_radix(h, 16).ok()) {
                out.push(b);
                i += 3;
                continue;
            }
        }
        out.push(bytes[i]);
        i += 1;
    }
    String::from_utf8(out).unwrap_or_else(|_| s.to_string())
}

pub fn tidal_image(uuid: &str, size: u32) -> Option<String> {
    let u = uuid.trim();
    if u.is_empty() {
        return None;
    }
    if u.starts_with("http") {
        return Some(u.to_string());
    }
    Some(format!("https://resources.tidal.com/images/{}/{size}x{size}.jpg", u.replace('-', "/")))
}

pub fn parse_pick(o: &Obj) -> Option<EditorPick> {
    let kind = str_of(o, "type")?;
    let id = str_of(o, "id")?;
    let artist = obj_of(o, "artist").and_then(|a| str_of(a, "name")).unwrap_or_default();
    let album = obj_of(o, "album");
    match kind.as_str() {
        "album" => Some(EditorPick {
            kind: "album".into(),
            id,
            title: str_of(o, "title")?,
            subtitle: artist,
            artwork: str_of(o, "cover").and_then(|c| tidal_image(&c, 640)),
            explicit: bool_of(o, "explicit"),
            year: str_of(o, "releaseDate").map(|d| d.chars().take(4).collect()),
        }),
        "artist" => Some(EditorPick {
            kind: "artist".into(),
            id,
            title: str_of(o, "name")?,
            subtitle: "Artist".into(),
            artwork: str_of(o, "picture").and_then(|c| tidal_image(&c, 750)),
            explicit: false,
            year: None,
        }),
        "track" => Some(EditorPick {
            kind: "track".into(),
            id,
            title: str_of(o, "title")?,
            subtitle: artist,
            artwork: album.and_then(|a| str_of(a, "cover")).and_then(|c| tidal_image(&c, 640)),
            explicit: bool_of(o, "explicit"),
            year: None,
        }),
        "userplaylist" | "user-playlist" => Some(EditorPick {
            kind: "playlist".into(),
            id,
            title: str_of(o, "title").or_else(|| str_of(o, "name"))?,
            subtitle: if artist.is_empty() { "Playlist".into() } else { artist },
            artwork: str_of(o, "cover").filter(|c| c.starts_with("http")),
            explicit: false,
            year: None,
        }),
        _ => None,
    }
}

fn parse_playlist(o: &Obj) -> Option<CatalogPlaylist> {
    Some(CatalogPlaylist {
        id: str_of(o, "playlistId").or_else(|| str_of(o, "id"))?,
        title: str_of(o, "title")?,
        description: str_of(o, "description").filter(|d| !d.trim().is_empty()),
        artwork: str_of(o, "thumbnail").or_else(|| str_of(o, "artwork")).filter(|t| t.starts_with("http")),
        track_count: long_of(o, "trackCount").map(|v| v as i32),
    })
}

pub fn parse_full_search(root: &Obj) -> FullSearch {
    let top = arr_of(root, "topResults").first().and_then(Value::as_object).and_then(|t| match str_of(t, "entityType").as_deref() {
        Some("artist") => parse_artist(t).map(|artist| TopResult::OfArtist { artist }),
        Some("release") | Some("album") => parse_album(t).map(|album| TopResult::OfAlbum { album }),
        Some("track") => parse_track(t).map(|track| TopResult::OfTrack { track }),
        _ => None,
    });
    FullSearch {
        results: SearchResults {
            top,
            tracks: objects(arr_of(root, "tracks")).filter_map(parse_track).collect(),
            albums: objects(arr_of(root, "releases")).filter_map(parse_album).collect(),
            artists: objects(arr_of(root, "artists")).filter_map(parse_artist).collect(),
        },
        playlists: objects(arr_of(root, "playlists")).filter_map(parse_playlist).collect(),
    }
}

fn distinct_releases(list: &[Album], current: &Album, limit: usize) -> Vec<Album> {
    let mut seen: HashSet<String> = HashSet::from([norm(&current.title)]);
    list.iter().filter(|a| a.id != current.id && seen.insert(norm(&a.title))).take(limit).cloned().collect()
}

pub fn original_year(album: &Album, pool: &[Album]) -> Option<String> {
    let year = album.year()?;
    let base = base_title(&album.title);
    if base.is_empty() {
        return None;
    }
    pool.iter()
        .filter(|a| a.id != album.id && base_title(&a.title) == base)
        .filter_map(|a| a.year())
        .filter(|y| y.len() == 4 && *y < year)
        .min()
}

fn seed(artist: &ArtistRef) -> Track {
    Track {
        id: String::new(),
        title: String::new(),
        artists: vec![artist.clone()],
        album_id: None,
        album_title: None,
        artwork: None,
        duration_ms: 0,
        explicit: false,
        track_number: None,
        disc_number: None,
        playable: true,
        isrc: None,
    }
}

fn by_artist(t: &Track, id: &str, name: &str) -> bool {
    let n = norm(name);
    t.artists.iter().any(|a| (!id.is_empty() && a.id == id) || (!n.is_empty() && norm(&a.name) == n))
}

async fn get_json(ctx: &Ctx, url: &str, ua: Option<&str>) -> Result<Value> {
    let mut req = ctx.http.get(url).header("Accept", "application/json");
    if let Some(ua) = ua {
        req = req.header(reqwest::header::USER_AGENT, ua);
    }
    let res = req.send().await?;
    let code = res.status().as_u16();
    if !res.status().is_success() {
        return Err(CoreError::api(code, format!("Request failed ({code})")));
    }
    Ok(serde_json::from_str(&res.text().await?)?)
}

async fn catalog_json(ctx: &Ctx, path: &str) -> Result<Obj> {
    match get_json(ctx, &format!("{}/catalog{path}", ctx.root()), None).await? {
        Value::Object(o) => Ok(o),
        _ => Err(CoreError::Malformed("Malformed response".into())),
    }
}

async fn musicbrainz_links(ctx: &Ctx, name: &str) -> Vec<String> {
    let q = format!("{MUSICBRAINZ}/artist/?query=artist:{}&fmt=json", enc_component(name));
    let Ok(Value::Object(found)) = get_json(ctx, &q, Some(MB_UA)).await else { return vec![] };
    let Some(mbid) = objects(arr_of(&found, "artists")).next().and_then(|a| str_of(a, "id")) else { return vec![] };
    let Ok(Value::Object(details)) = get_json(ctx, &format!("{MUSICBRAINZ}/artist/{mbid}?inc=url-rels&fmt=json"), Some(MB_UA)).await else {
        return vec![];
    };
    objects(arr_of(&details, "relations"))
        .filter(|r| str_of(r, "type").is_some_and(|t| MB_TYPES.contains(&t.as_str())))
        .filter_map(|r| obj_of(r, "url").and_then(|u| str_of(u, "resource")))
        .collect()
}

impl MonoCore {
    async fn search_tracks_inner(&self, query: &str, limit: u32) -> Result<Vec<Track>> {
        let root = catalog_json(&self.ctx, &format!("/search/tracks?q={}&limit={limit}", enc(query.trim()))).await?;
        Ok(objects(arr_of(&root, "tracks")).filter_map(parse_track).collect())
    }

    async fn artist_extras_inner(&self, id: &str, name: &str) -> ArtistExtras {
        if let Some(e) = EXTRAS.lock().unwrap().get(id) {
            return e.clone();
        }
        let root = catalog_json(&self.ctx, &format!("/artists/{}", enc(id))).await.ok().unwrap_or_default();
        let name = str_of(&root, "displayName").or_else(|| str_of(&root, "name")).unwrap_or_else(|| name.to_string());
        let bio_obj = obj_of(&root, "biography").or_else(|| obj_of(&root, "bio"));
        let raw_bio = bio_obj
            .and_then(|b| str_of(b, "text"))
            .or_else(|| str_of(&root, "biography"))
            .or_else(|| str_of(&root, "bio"))
            .filter(|b| !b.trim().is_empty());
        let bio_source = bio_obj.and_then(|b| str_of(b, "source"));
        let mut urls: Vec<String> = arr_of(&root, "socialLinks")
            .iter()
            .filter_map(|v| content(v).or_else(|| v.as_object().and_then(|o| str_of(o, "url").or_else(|| str_of(o, "link")))))
            .collect();
        urls.extend(str_of(&root, "externalLink"));
        if !name.trim().is_empty() {
            urls.extend(musicbrainz_links(&self.ctx, &name).await);
        }
        let extras = ArtistExtras {
            bio: raw_bio.map(|b| strip_bio(&b)).filter(|b| !b.is_empty()),
            bio_source,
            links: group_links(&urls),
            popularity: int_of(&root, "popularity").filter(|p| *p > 0),
        };
        EXTRAS.lock().unwrap().insert(id.to_string(), extras.clone());
        extras
    }

    async fn artist_tracks_inner(&self, id: &str, name: &str, count: usize) -> Result<ArtistTracksPage> {
        let seeded = POPULAR.lock().unwrap().get(id).is_some_and(|s| s.seeded);
        if !seeded {
            let page = self.catalog.artist_inner(id).await?;
            let mut tracks = page.top_tracks.clone();
            if let Ok(found) = self.search_tracks_inner(name, 50).await {
                tracks.extend(found.into_iter().filter(|t| t.playable && by_artist(t, id, name)));
            }
            let mut releases = page.albums.clone();
            releases.extend(page.singles.clone());
            let pending = releases.into_iter().filter(|a| !a.id.starts_with("x:")).map(|a| a.id).collect();
            let mut map = POPULAR.lock().unwrap();
            let s = map.entry(id.to_string()).or_default();
            if !s.seeded {
                s.tracks = dedupe(tracks);
                s.pending = pending;
                s.seeded = true;
            }
        }
        loop {
            let next = {
                let mut map = POPULAR.lock().unwrap();
                let s = map.entry(id.to_string()).or_default();
                if s.tracks.len() > count || s.pending.is_empty() {
                    let has_more = s.tracks.len() > count || !s.pending.is_empty();
                    return Ok(ArtistTracksPage { tracks: s.tracks.iter().take(count).cloned().collect(), has_more });
                }
                s.pending.remove(0)
            };
            let extra = self.catalog.album_inner(&next).await.map(|p| p.tracks).unwrap_or_default();
            let mut map = POPULAR.lock().unwrap();
            let s = map.entry(id.to_string()).or_default();
            let mut all = std::mem::take(&mut s.tracks);
            all.extend(extra.into_iter().filter(|t| t.playable && by_artist(t, id, name)));
            s.tracks = dedupe(all);
        }
    }

    async fn search_full_inner(&self, query: &str) -> Result<FullSearch> {
        let q = query.trim();
        let key = q.to_lowercase();
        if let Some((_, r)) = SEARCHES.lock().unwrap().iter().find(|(k, _)| *k == key) {
            return Ok(r.clone());
        }
        let root = catalog_json(&self.ctx, &format!("/search?q={}", enc(q))).await?;
        let r = parse_full_search(&root);
        let mut c = SEARCHES.lock().unwrap();
        c.retain(|(k, _)| *k != key);
        c.push((key, r.clone()));
        if c.len() > 30 {
            c.remove(0);
        }
        Ok(r)
    }

    async fn resolve_pick_inner(&self, pick: &EditorPick) -> Option<String> {
        let key = format!("{}:{}", pick.kind, pick.id);
        if let Some(r) = RESOLVED.lock().unwrap().get(&key) {
            return r.clone();
        }
        let query = if pick.kind == "artist" { pick.title.clone() } else { format!("{} {}", pick.subtitle, pick.title) };
        let r = self.catalog.search_inner(&query).await.ok()?;
        let title = norm(&pick.title);
        let artist = norm(&pick.subtitle);
        let artist_ok = |list: &[ArtistRef]| artist.is_empty() || list.iter().any(|a| norm(&a.name) == artist);
        let found = match pick.kind.as_str() {
            "artist" => {
                let mut pool: Vec<Artist> = r.top.iter().filter_map(|t| if let TopResult::OfArtist { artist } = t { Some(artist.clone()) } else { None }).collect();
                pool.extend(r.artists);
                pool.into_iter().find(|a| norm(&a.name) == title).map(|a| a.id)
            }
            "track" => {
                let mut pool: Vec<Track> = r.top.iter().filter_map(|t| if let TopResult::OfTrack { track } = t { Some(track.clone()) } else { None }).collect();
                pool.extend(r.tracks);
                pool.into_iter().find(|t| norm(&t.title) == title && artist_ok(&t.artists)).and_then(|t| t.album_id)
            }
            _ => {
                let mut pool: Vec<Album> = r.top.iter().filter_map(|t| if let TopResult::OfAlbum { album } = t { Some(album.clone()) } else { None }).collect();
                pool.extend(r.albums);
                let pool: Vec<Album> = pool.into_iter().filter(|a| artist_ok(&a.artists)).collect();
                pool.iter()
                    .find(|a| norm(&a.title) == title)
                    .or_else(|| pool.iter().find(|a| base_title(&a.title) == base_title(&pick.title)))
                    .map(|a| a.id.clone())
            }
        };
        RESOLVED.lock().unwrap().insert(key, found.clone());
        found
    }
}

fn dedupe(tracks: Vec<Track>) -> Vec<Track> {
    let mut ids = HashSet::new();
    let mut titles = HashSet::new();
    tracks.into_iter().filter(|t| ids.insert(t.id.clone()) && titles.insert(base_title(&t.title))).collect()
}

#[uniffi::export]
impl MonoCore {
    pub async fn album_extras(self: Arc<Self>, album: Album) -> AlbumExtras {
        run_ok(async move {
            let Some(artist) = album.artists.first().filter(|a| !a.id.is_empty()) else { return AlbumExtras::default() };
            let Ok(page) = self.catalog.artist_inner(&artist.id).await else { return AlbumExtras::default() };
            let mut pool = page.albums.clone();
            pool.extend(page.singles.clone());
            pool.extend(page.compilations.clone());
            AlbumExtras {
                more_albums: distinct_releases(&page.albums, &album, 12),
                eps_singles: distinct_releases(&page.singles, &album, 12),
                original_year: original_year(&album, &pool),
            }
        })
        .await
    }

    pub async fn similar_artists_for(self: Arc<Self>, artist: ArtistRef, limit: u32) -> Vec<Artist> {
        run_ok(async move {
            let exclude = HashSet::from([artist.id.clone()]);
            self.recommendations.similar_artists(&seed(&artist), &exclude, limit as usize, &|_| {}).await
        })
        .await
    }

    pub async fn similar_albums_for(self: Arc<Self>, artist: ArtistRef, exclude_album: Option<String>, limit: u32) -> Vec<Album> {
        run_ok(async move {
            let exclude: HashSet<String> = exclude_album.into_iter().collect();
            self.recommendations.albums_for(&[seed(&artist)], &exclude, limit as usize, &|_| {}).await
        })
        .await
    }

    pub async fn artist_extras(self: Arc<Self>, id: String, name: String) -> ArtistExtras {
        run_ok(async move { self.artist_extras_inner(&id, &name).await }).await
    }

    pub async fn artist_tracks(self: Arc<Self>, id: String, name: String, count: u32) -> Result<ArtistTracksPage> {
        run(async move { self.artist_tracks_inner(&id, &name, count as usize).await }).await
    }

    pub async fn discography(self: Arc<Self>, artist_id: String) -> Result<Discography> {
        run(async move {
            let page = self.catalog.artist_inner(&artist_id).await?;
            let kind = |a: &Album, k: &str| a.release_type.as_deref().is_some_and(|t| t.eq_ignore_ascii_case(k));
            Ok(Discography {
                albums: page.albums.clone(),
                eps: page.singles.iter().filter(|a| kind(a, "EP")).cloned().collect(),
                singles: page.singles.iter().filter(|a| !kind(a, "EP")).cloned().collect(),
            })
        })
        .await
    }

    pub async fn release_tracks(self: Arc<Self>, albums: Vec<Album>) -> Vec<Track> {
        run_ok(async move {
            let mut out = Vec::new();
            for chunk in albums.chunks(4) {
                let pages = futures::future::join_all(chunk.iter().map(|a| self.catalog.album_inner(&a.id))).await;
                out.extend(pages.into_iter().filter_map(|p| p.ok()).flat_map(|p| p.tracks));
            }
            let mut seen = HashSet::new();
            out.retain(|t: &Track| t.playable && seen.insert(t.id.clone()));
            out
        })
        .await
    }

    pub async fn search_full(self: Arc<Self>, query: String) -> Result<FullSearch> {
        run(async move { self.search_full_inner(&query).await }).await
    }

    pub async fn search_tracks(self: Arc<Self>, query: String, limit: u32) -> Result<Vec<Track>> {
        run(async move { self.search_tracks_inner(&query, limit).await }).await
    }

    pub async fn search_albums(self: Arc<Self>, query: String, limit: u32) -> Result<Vec<Album>> {
        run(async move {
            let root = catalog_json(&self.ctx, &format!("/search/releases?q={}&limit={limit}", enc(query.trim()))).await?;
            Ok(objects(arr_of(&root, "releases")).filter_map(parse_album).collect())
        })
        .await
    }

    pub async fn search_artists(self: Arc<Self>, query: String, limit: u32) -> Result<Vec<Artist>> {
        run(async move {
            let root = catalog_json(&self.ctx, &format!("/search/artists?q={}&limit={limit}", enc(query.trim()))).await?;
            Ok(objects(arr_of(&root, "artists")).filter_map(parse_artist).collect())
        })
        .await
    }

    pub async fn track(self: Arc<Self>, id: String) -> Result<Track> {
        run(async move {
            let root = catalog_json(&self.ctx, &format!("/tracks/{}", enc(&id))).await?;
            parse_track(&root).ok_or_else(|| CoreError::Malformed("Malformed track".into()))
        })
        .await
    }

    pub async fn editors_picks(self: Arc<Self>) -> Result<Vec<EditorPick>> {
        run(async move {
            let v = get_json(&self.ctx, PICKS, None).await?;
            Ok(v.as_array().map(|a| objects(a).filter_map(parse_pick).collect()).unwrap_or_default())
        })
        .await
    }

    pub async fn resolve_pick(self: Arc<Self>, pick: EditorPick) -> Option<String> {
        run_ok(async move { self.resolve_pick_inner(&pick).await }).await
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn album(id: &str, title: &str, date: &str) -> Album {
        Album {
            id: id.into(),
            title: title.into(),
            artists: vec![],
            artwork: None,
            release_date: Some(date.into()),
            release_type: None,
            explicit: false,
            label: None,
            track_count: None,
        }
    }

    #[test]
    fn strips_bio_markup() {
        let s = strip_bio(r#"Formed by [wimpLink artistId="12"]Thom Yorke[/wimpLink] and [[Jonny|34]].<br/>See [album:5]Kid A[/album]."#);
        assert_eq!(s, "Formed by Thom Yorke and Jonny.\nSee Kid A.");
    }

    #[test]
    fn groups_social_links_like_web() {
        let links = group_links(&[
            "https://www.instagram.com/radiohead/".into(),
            "https://instagram.com/radiohead".into(),
            "https://open.spotify.com/artist/4Z8W4fKeB5YxbusRsdQVPb".into(),
            "https://tidal.com/artist/1".into(),
            "https://radiohead.com".into(),
            "ftp://x.com/a".into(),
        ]);
        let services: Vec<&str> = links.iter().map(|l| l.service.as_str()).collect();
        assert_eq!(services, ["instagram", "spotify", "web"]);
        assert!(links.iter().all(|l| l.primary));
        assert_eq!(links[2].label, "Website");
        assert_eq!(links[2].text, "radiohead.com");
    }

    #[test]
    fn more_links_stay_secondary() {
        let links = group_links(&["https://genius.com/a".into(), "https://discogs.com/b".into(), "https://x.com/c".into()]);
        let primary: Vec<&str> = links.iter().filter(|l| l.primary).map(|l| l.service.as_str()).collect();
        assert_eq!(primary, ["x"]);
    }

    #[test]
    fn finds_original_year_from_reissues() {
        let current = album("2", "OK Computer (Remastered)", "2009-03-24");
        let pool = vec![album("1", "OK Computer", "1997-05-28"), album("3", "Kid A", "2000-10-02"), current.clone()];
        assert_eq!(original_year(&current, &pool).as_deref(), Some("1997"));
        assert_eq!(original_year(&pool[0], &pool), None);
    }

    #[test]
    fn distinct_releases_skip_current_and_duplicates() {
        let current = album("1", "A", "2000");
        let list = vec![album("1", "A", "2000"), album("2", "B", "2001"), album("3", "b", "2002"), album("4", "a", "2003")];
        let ids: Vec<String> = distinct_releases(&list, &current, 12).into_iter().map(|a| a.id).collect();
        assert_eq!(ids, ["2"]);
    }

    #[test]
    fn parses_search_playlists() {
        let v = json!({"tracks": [], "releases": [], "artists": [], "topResults": [],
            "playlists": [{"description":"Curated","id":"p1","playlistId":"p1","thumbnail":"qYQyzM","title":"Top J-Pop","trackCount":34}]});
        let r = parse_full_search(v.as_object().unwrap());
        assert_eq!(r.playlists.len(), 1);
        assert_eq!(r.playlists[0].title, "Top J-Pop");
        assert_eq!(r.playlists[0].artwork, None);
        assert_eq!(r.playlists[0].track_count, Some(34));
    }

    #[test]
    fn parses_editor_picks() {
        let v = json!({"type":"album","id":324660713,"title":"JOECHILLWORLD","artist":{"id":40978758,"name":"Devon Hendryx"},
            "releaseDate":"2010-07-10","cover":"25d45544-3e82-4184-b8c2-2c2c6f0f152a","explicit":true});
        let p = parse_pick(v.as_object().unwrap()).unwrap();
        assert_eq!(p.kind, "album");
        assert_eq!(p.id, "324660713");
        assert_eq!(p.subtitle, "Devon Hendryx");
        assert_eq!(p.year.as_deref(), Some("2010"));
        assert_eq!(p.artwork.as_deref(), Some("https://resources.tidal.com/images/25d45544/3e82/4184/b8c2/2c2c6f0f152a/640x640.jpg"));
    }
}
