use crate::account::{Account, Profile};
use crate::error::{CoreError, Result};
use crate::http::enc_component;
use crate::json::{as_long, bool_opt, content_of, int_of, obj_of, objects, str_of, Obj};
use crate::models::{join_names, Album, Track};
use crate::rt::{run, run_ok};
use crate::MonoCore;
use futures::future::join_all;
use serde::{Deserialize, Serialize};
use serde_json::{json, Map, Value};
use std::sync::Arc;

const LASTFM_KEY: &str = "85214f5abbc730e78770f27784b9bdf7";
const LASTFM_PLACEHOLDERS: [&str; 2] = ["2a96cbd8b46e442fc41c2b86b821562f", "c6f59c1e5e7240a4c0d427abd71f3dbb"];
pub const MAX_FAVORITE_ALBUMS: usize = 5;

#[derive(Debug, Clone, Default, PartialEq, Serialize, uniffi::Record)]
pub struct FavoriteAlbum {
    pub id: String,
    pub title: String,
    pub artist: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    #[uniffi(default = None)]
    pub cover: Option<String>,
    #[uniffi(default = "")]
    pub description: String,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct ProfileStatus {
    pub kind: String,
    pub id: Option<String>,
    pub title: String,
    pub subtitle: Option<String>,
    pub image: Option<String>,
    pub text: String,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct ProfilePlaylist {
    pub id: String,
    pub name: String,
    pub cover: Option<String>,
    pub track_count: i32,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct PublicProfile {
    pub profile: Profile,
    pub is_owner: bool,
    pub show_playlists: bool,
    pub playlists: Vec<ProfilePlaylist>,
    pub show_lastfm: bool,
}

#[derive(Debug, Clone, Default, PartialEq, uniffi::Record)]
pub struct LastfmItem {
    pub name: String,
    pub artist: Option<String>,
    pub image: Option<String>,
    pub plays: Option<i64>,
    pub now_playing: bool,
    pub played_at: Option<i64>,
}

#[derive(Debug, Clone, Default, PartialEq, uniffi::Record)]
pub struct LastfmStats {
    pub recent: Vec<LastfmItem>,
    pub top_artists: Vec<LastfmItem>,
    pub top_albums: Vec<LastfmItem>,
    pub top_tracks: Vec<LastfmItem>,
}

#[derive(Debug, Clone, Copy, PartialEq, uniffi::Enum)]
pub enum LastfmKind {
    Track,
    Album,
    Artist,
}

#[derive(Debug, Clone, PartialEq, uniffi::Enum)]
pub enum LastfmTarget {
    Track { track: Track },
    Album { id: String },
    Artist { id: String },
    NotFound,
}

#[derive(Deserialize)]
#[serde(transparent)]
pub(crate) struct ProfileWire(Value);

impl From<ProfileWire> for Profile {
    fn from(w: ProfileWire) -> Self {
        w.0.as_object().map(parse_profile).unwrap_or_default()
    }
}

pub(crate) fn is_true(b: &bool) -> bool {
    *b
}

fn decoded(v: &Value) -> Option<Value> {
    match v {
        Value::String(s) => serde_json::from_str(s).ok(),
        Value::Null => None,
        v => Some(v.clone()),
    }
}

fn is_tidal_id(s: &str) -> bool {
    let parts: Vec<&str> = s.split('-').collect();
    parts.len() == 5
        && parts.iter().zip([8, 4, 4, 4, 12]).all(|(p, n)| p.len() == n && p.chars().all(|c| c.is_ascii_hexdigit()))
}

pub fn cover_url(s: Option<String>) -> Option<String> {
    let s = s?;
    if s.starts_with("https://") || s.starts_with("http://") {
        Some(s)
    } else if is_tidal_id(&s) {
        Some(format!("https://resources.tidal.com/images/{}/320x320.jpg", s.replace('-', "/")))
    } else {
        None
    }
}

fn parse_albums(v: &Value) -> Vec<FavoriteAlbum> {
    let Some(Value::Array(a)) = decoded(v) else { return vec![] };
    objects(&a)
        .filter_map(|o| {
            Some(FavoriteAlbum {
                id: str_of(o, "id")?,
                title: str_of(o, "title").unwrap_or_default(),
                artist: str_of(o, "artist")
                    .or_else(|| obj_of(o, "artist").and_then(|a| str_of(a, "name")))
                    .unwrap_or_else(|| "Unknown Artist".into()),
                cover: cover_url(str_of(o, "cover")),
                description: content_of(o, "description").unwrap_or_default(),
            })
        })
        .collect()
}

pub(crate) fn parse_profile(o: &Obj) -> Profile {
    let privacy = o.get("privacy").and_then(decoded);
    let privacy = privacy.as_ref().and_then(Value::as_object);
    let public = |flat: &str, nested: &str, b: &str| {
        bool_opt(o, b).unwrap_or_else(|| {
            str_of(o, flat).or_else(|| privacy.and_then(|p| str_of(p, nested))).as_deref() != Some("private")
        })
    };
    Profile {
        username: str_of(o, "username"),
        display_name: str_of(o, "display_name"),
        avatar_url: str_of(o, "avatar_url"),
        about: str_of(o, "about"),
        website: str_of(o, "website"),
        banner: str_of(o, "banner").or_else(|| str_of(o, "banner_url")),
        status: str_of(o, "status"),
        lastfm_username: str_of(o, "lastfm_username"),
        favorite_albums: o.get("favorite_albums").map(parse_albums).unwrap_or_default(),
        public_playlists: public("privacy_playlists", "playlists", "public_playlists"),
        public_lastfm: public("privacy_lastfm", "lastfm", "public_lastfm"),
    }
}

fn parse_playlists(v: Option<&Value>, owner: bool) -> Vec<ProfilePlaylist> {
    let items: Vec<Value> = match v.and_then(decoded) {
        Some(Value::Array(a)) => a,
        Some(Value::Object(m)) => m.into_iter().map(|(_, v)| v).collect(),
        _ => vec![],
    };
    objects(&items)
        .filter(|o| owner || bool_opt(o, "isPublic").unwrap_or(false))
        .filter_map(|o| {
            Some(ProfilePlaylist {
                id: str_of(o, "id")?,
                name: str_of(o, "name").or_else(|| str_of(o, "title")).unwrap_or_else(|| "Untitled".into()),
                cover: str_of(o, "cover").filter(|c| c.starts_with("http")),
                track_count: int_of(o, "numberOfTracks")
                    .or_else(|| o.get("tracks").and_then(Value::as_array).map(|t| t.len() as i32))
                    .unwrap_or(0),
            })
        })
        .collect()
}

fn clean(s: &Option<String>) -> Option<String> {
    s.as_deref().map(str::trim).filter(|s| !s.is_empty()).map(String::from)
}

fn profile_body(p: &Profile) -> Value {
    let text = |s: &Option<String>| Value::String(clean(s).unwrap_or_default());
    let privacy = |b: bool| if b { "public" } else { "private" };
    let albums: Vec<Value> = p
        .favorite_albums
        .iter()
        .take(MAX_FAVORITE_ALBUMS)
        .map(|a| json!({"id": a.id, "title": a.title, "artist": a.artist, "cover": a.cover.clone().unwrap_or_default(), "description": a.description.trim()}))
        .collect();
    json!({
        "username": clean(&p.username).unwrap_or_default(),
        "display_name": text(&p.display_name),
        "avatar_url": text(&p.avatar_url),
        "banner_url": text(&p.banner),
        "status": text(&p.status),
        "about": text(&p.about),
        "website": text(&p.website),
        "favorite_albums": albums,
        "lastfm_username": text(&p.lastfm_username),
        "privacy_playlists": privacy(p.public_playlists),
        "privacy_lastfm": privacy(p.public_lastfm),
    })
}

fn normalized(p: Profile) -> Profile {
    Profile {
        username: clean(&p.username),
        display_name: clean(&p.display_name),
        avatar_url: clean(&p.avatar_url),
        about: clean(&p.about),
        website: clean(&p.website),
        banner: clean(&p.banner),
        status: clean(&p.status),
        lastfm_username: clean(&p.lastfm_username),
        favorite_albums: p
            .favorite_albums
            .into_iter()
            .take(MAX_FAVORITE_ALBUMS)
            .map(|a| FavoriteAlbum { description: a.description.trim().to_string(), ..a })
            .collect(),
        ..p
    }
}

fn status_json(kind: &str, id: &str, title: &str, subtitle: &str, image: Option<String>) -> String {
    let mut m = Map::new();
    m.insert("type".into(), kind.into());
    m.insert("id".into(), id.into());
    m.insert("text".into(), format!("{title} - {subtitle}").into());
    m.insert("title".into(), title.into());
    m.insert("subtitle".into(), subtitle.into());
    m.insert("image".into(), image.map(Value::String).unwrap_or(Value::Null));
    m.insert("link".into(), format!("/{kind}/{id}").into());
    Value::Object(m).to_string()
}

fn lastfm_image(v: Option<&Value>) -> Option<String> {
    let imgs: Vec<&Obj> = match v? {
        Value::Array(a) => objects(a).collect(),
        Value::Object(o) => vec![o],
        _ => return None,
    };
    let valid = |o: &Obj| str_of(o, "#text").filter(|u| !LASTFM_PLACEHOLDERS.iter().any(|p| u.contains(p)));
    ["extralarge", "large", "medium", "small"]
        .iter()
        .find_map(|s| imgs.iter().find(|o| str_of(o, "size").as_deref() == Some(*s)).and_then(|o| valid(o)))
        .or_else(|| imgs.iter().find_map(|o| valid(o)))
}

fn name_of(o: &Obj, key: &str) -> Option<String> {
    str_of(o, key).or_else(|| obj_of(o, key).and_then(|a| str_of(a, "#text").or_else(|| str_of(a, "name"))))
}

fn lastfm_items(v: Option<&Value>) -> Vec<LastfmItem> {
    let list: Vec<&Obj> = match v {
        Some(Value::Array(a)) => objects(a).collect(),
        Some(Value::Object(o)) => vec![o],
        _ => vec![],
    };
    list.into_iter()
        .filter_map(|o| {
            Some(LastfmItem {
                name: str_of(o, "name")?,
                artist: name_of(o, "artist"),
                image: lastfm_image(o.get("image")),
                plays: o.get("playcount").and_then(as_long),
                now_playing: obj_of(o, "@attr").and_then(|a| str_of(a, "nowplaying")).as_deref() == Some("true"),
                played_at: obj_of(o, "date").and_then(|d| d.get("uts")).and_then(as_long),
            })
        })
        .collect()
}

fn parse_lastfm(method: &str, v: &Value) -> Vec<LastfmItem> {
    let (root, key) = match method {
        "user.getrecenttracks" => ("recenttracks", "track"),
        "user.gettopartists" => ("topartists", "artist"),
        "user.gettopalbums" => ("topalbums", "album"),
        _ => ("toptracks", "track"),
    };
    lastfm_items(v.as_object().and_then(|o| obj_of(o, root)).and_then(|o| o.get(key)))
}

fn album_artist(a: &Album) -> String {
    Some(join_names(&a.artists)).filter(|s| !s.trim().is_empty()).unwrap_or_else(|| "Unknown Artist".into())
}

fn query(name: &str, artist: Option<&str>) -> String {
    match artist {
        Some(a) => format!("{name} {a}"),
        None => name.to_string(),
    }
}

impl MonoCore {
    async fn lastfm_list(&self, method: &str, user: &str, limit: u32) -> Vec<LastfmItem> {
        let url = format!(
            "https://ws.audioscrobbler.com/2.0/?method={method}&user={}&api_key={LASTFM_KEY}&format=json&limit={limit}",
            enc_component(user)
        );
        let Ok(res) = self.ctx.http.get(url).send().await else { return vec![] };
        let Ok(text) = res.text().await else { return vec![] };
        let Ok(v) = serde_json::from_str::<Value>(&text) else { return vec![] };
        let mut items = parse_lastfm(method, &v);
        items.truncate(limit as usize);
        items
    }

    async fn fallback_image(&self, kind: LastfmKind, item: &LastfmItem) -> Option<String> {
        let q = query(&item.name, item.artist.as_deref());
        let found = match kind {
            LastfmKind::Track => self.catalog.search_inner(&q).await.ok().and_then(|r| r.tracks.into_iter().find_map(|t| t.artwork)),
            LastfmKind::Album => self.catalog.search_inner(&q).await.ok().and_then(|r| r.albums.into_iter().find_map(|a| a.artwork)),
            LastfmKind::Artist => None,
        };
        if found.is_some() {
            return found;
        }
        let artist = if kind == LastfmKind::Artist { Some(item.name.as_str()) } else { item.artist.as_deref() }?;
        self.catalog.search_inner(artist).await.ok().and_then(|r| r.artists.into_iter().find_map(|a| a.avatar))
    }

    async fn fill_images(&self, kind: LastfmKind, items: Vec<LastfmItem>) -> Vec<LastfmItem> {
        join_all(items.into_iter().map(|i| async move {
            if i.image.is_some() {
                return i;
            }
            let image = self.fallback_image(kind, &i).await;
            LastfmItem { image, ..i }
        }))
        .await
    }

    async fn lastfm_stats_inner(&self, user: String) -> LastfmStats {
        let u = user.trim();
        if u.is_empty() {
            return LastfmStats::default();
        }
        let (recent, artists, albums, tracks) = futures::join!(
            self.lastfm_list("user.getrecenttracks", u, 5),
            self.lastfm_list("user.gettopartists", u, 6),
            self.lastfm_list("user.gettopalbums", u, 6),
            self.lastfm_list("user.gettoptracks", u, 5),
        );
        let (recent, top_artists, top_albums, top_tracks) = futures::join!(
            self.fill_images(LastfmKind::Track, recent),
            self.fill_images(LastfmKind::Artist, artists),
            self.fill_images(LastfmKind::Album, albums),
            self.fill_images(LastfmKind::Track, tracks),
        );
        LastfmStats { recent, top_artists, top_albums, top_tracks }
    }

    async fn lastfm_target_inner(&self, kind: LastfmKind, name: String, artist: Option<String>) -> Result<LastfmTarget> {
        let q = if kind == LastfmKind::Artist { name } else { query(&name, artist.as_deref()) };
        let r = self.catalog.search_inner(&q).await?;
        let target = match kind {
            LastfmKind::Track => r.tracks.into_iter().next().map(|track| LastfmTarget::Track { track }),
            LastfmKind::Album => r.albums.into_iter().next().map(|a| LastfmTarget::Album { id: a.id }),
            LastfmKind::Artist => r.artists.into_iter().next().map(|a| LastfmTarget::Artist { id: a.id }),
        };
        Ok(target.unwrap_or(LastfmTarget::NotFound))
    }
}

#[uniffi::export]
impl MonoCore {
    pub async fn lastfm_stats(self: Arc<Self>, username: String) -> LastfmStats {
        run_ok(async move { self.lastfm_stats_inner(username).await }).await
    }

    pub async fn lastfm_target(self: Arc<Self>, kind: LastfmKind, name: String, artist: Option<String>) -> Result<LastfmTarget> {
        run(async move { self.lastfm_target_inner(kind, name, artist).await }).await
    }
}

impl Account {
    async fn save_profile_inner(&self, profile: Profile) -> Result<()> {
        if clean(&profile.username).is_none() {
            return Err(CoreError::msg("Username cannot be empty"));
        }
        self.request("PATCH", "/api/me/profile", Some(profile_body(&profile)), true).await?;
        self.set_profile_inner(Some(normalized(profile)));
        Ok(())
    }

    async fn public_profile_inner(&self, username: String) -> Result<Option<PublicProfile>> {
        let handle = username.trim().trim_start_matches('@').to_string();
        if handle.is_empty() {
            return Ok(None);
        }
        let res = match self.request("GET", &format!("/api/users/{}", enc_component(&handle)), None, false).await {
            Ok(v) => v,
            Err(CoreError::Api { code: 404, .. }) => return Ok(None),
            Err(e) => return Err(e),
        };
        let Some(o) = res.as_ref().and_then(Value::as_object) else { return Ok(None) };
        let o = obj_of(o, "profile").filter(|_| !o.contains_key("username")).unwrap_or(o);
        let mine = self.state().profile.and_then(|p| p.username);
        let mut profile = parse_profile(o);
        if profile.username.is_none() {
            profile.username = Some(handle);
        }
        let is_owner = mine.is_some() && mine == profile.username;
        let show_playlists = profile.public_playlists || is_owner;
        let playlists = if show_playlists {
            parse_playlists(o.get("user_playlists").or_else(|| o.get("userPlaylists")), is_owner)
        } else {
            vec![]
        };
        let show_lastfm = profile.lastfm_username.is_some() && profile.public_lastfm;
        Ok(Some(PublicProfile { profile, is_owner, show_playlists, playlists, show_lastfm }))
    }
}

#[uniffi::export]
impl Account {
    pub async fn save_profile(self: Arc<Self>, profile: Profile) -> Result<()> {
        run(async move { self.save_profile_inner(profile).await }).await
    }

    pub async fn public_profile(self: Arc<Self>, username: String) -> Result<Option<PublicProfile>> {
        run(async move { self.public_profile_inner(username).await }).await
    }
}

#[uniffi::export]
pub fn parse_profile_status(raw: String) -> Option<ProfileStatus> {
    let raw = raw.trim();
    if raw.is_empty() {
        return None;
    }
    let parsed = serde_json::from_str::<Value>(raw).ok();
    let Some(o) = parsed.as_ref().and_then(Value::as_object) else {
        return Some(ProfileStatus { kind: "text".into(), id: None, title: raw.into(), subtitle: None, image: None, text: raw.into() });
    };
    let title = str_of(o, "title").or_else(|| str_of(o, "text"))?;
    Some(ProfileStatus {
        kind: str_of(o, "type").unwrap_or_else(|| "text".into()),
        id: str_of(o, "id"),
        text: str_of(o, "text").unwrap_or_else(|| title.clone()),
        title,
        subtitle: str_of(o, "subtitle"),
        image: cover_url(str_of(o, "image")),
    })
}

#[uniffi::export]
pub fn track_status(track: Track) -> String {
    status_json("track", &track.id, &track.title, &track.artist_line(), track.artwork.clone())
}

#[uniffi::export]
pub fn album_status(album: Album) -> String {
    status_json("album", &album.id, &album.title, &album_artist(&album), album.artwork.clone())
}

#[uniffi::export]
pub fn favorite_album(album: Album) -> FavoriteAlbum {
    FavoriteAlbum { artist: album_artist(&album), id: album.id, title: album.title, cover: album.artwork, description: String::new() }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn lenient_profile() {
        let p: Profile = serde_json::from_value(json!({
            "username": "u",
            "banner": "https://b",
            "privacy": "{\"playlists\":\"private\",\"lastfm\":\"public\"}",
            "favorite_albums": "[{\"id\":12,\"title\":\"T\",\"artist\":\"A\",\"cover\":\"aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee\"}]",
        }))
        .unwrap();
        assert_eq!(p.banner.as_deref(), Some("https://b"));
        assert!(!p.public_playlists);
        assert!(p.public_lastfm);
        assert_eq!(p.favorite_albums[0].id, "12");
        assert_eq!(p.favorite_albums[0].cover.as_deref(), Some("https://resources.tidal.com/images/aaaaaaaa/bbbb/cccc/dddd/eeeeeeeeeeee/320x320.jpg"));
        let q: Profile = serde_json::from_value(json!({"banner_url": "https://c", "privacy_lastfm": "private"})).unwrap();
        assert_eq!(q.banner.as_deref(), Some("https://c"));
        assert!(!q.public_lastfm && q.public_playlists);
        let r: Profile = serde_json::from_str(&serde_json::to_string(&p).unwrap()).unwrap();
        assert_eq!(r, p);
    }

    #[test]
    fn body_shape() {
        let p = Profile {
            username: Some(" u ".into()),
            banner: Some("https://b".into()),
            public_lastfm: false,
            favorite_albums: vec![FavoriteAlbum { id: "1".into(), title: "T".into(), artist: "A".into(), cover: None, description: " d ".into() }],
            ..Default::default()
        };
        let b = profile_body(&p);
        assert_eq!(b["username"], "u");
        assert_eq!(b["banner_url"], "https://b");
        assert_eq!(b["status"], "");
        assert_eq!(b["privacy_playlists"], "public");
        assert_eq!(b["privacy_lastfm"], "private");
        assert_eq!(b["favorite_albums"][0]["description"], "d");
    }

    #[test]
    fn statuses() {
        let s = status_json("track", "5", "Song", "Artist", Some("https://i".into()));
        assert_eq!(s, r#"{"type":"track","id":"5","text":"Song - Artist","title":"Song","subtitle":"Artist","image":"https://i","link":"/track/5"}"#);
        let p = parse_profile_status(s).unwrap();
        assert_eq!((p.kind.as_str(), p.title.as_str(), p.subtitle.as_deref()), ("track", "Song", Some("Artist")));
        let t = parse_profile_status("vibing".into()).unwrap();
        assert_eq!((t.kind.as_str(), t.text.as_str()), ("text", "vibing"));
        assert!(parse_profile_status(" ".into()).is_none());
    }

    #[test]
    fn playlists_and_lastfm() {
        let v = json!({"a": {"id": "a", "name": "A", "numberOfTracks": 3, "isPublic": true}, "b": {"id": "b", "name": "B", "isPublic": false}});
        assert_eq!(parse_playlists(Some(&v), false).len(), 1);
        assert_eq!(parse_playlists(Some(&v), true).len(), 2);
        let recent = json!({"recenttracks": {"track": {"name": "N", "artist": {"#text": "Ar"}, "@attr": {"nowplaying": "true"},
            "image": [{"size": "small", "#text": "https://s"}, {"size": "extralarge", "#text": "https://x/2a96cbd8b46e442fc41c2b86b821562f.png"}]}}});
        let items = parse_lastfm("user.getrecenttracks", &recent);
        assert_eq!(items[0].artist.as_deref(), Some("Ar"));
        assert!(items[0].now_playing);
        assert_eq!(items[0].image.as_deref(), Some("https://s"));
        let top = json!({"topalbums": {"album": [{"name": "Al", "playcount": "42", "artist": {"name": "X"}}]}});
        let items = parse_lastfm("user.gettopalbums", &top);
        assert_eq!((items[0].plays, items[0].artist.as_deref()), (Some(42), Some("X")));
    }
}
