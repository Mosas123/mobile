use crate::catalog::{parse_track, Catalog};
use crate::error::{CoreError, Result};
use crate::http::{enc, Ctx};
use crate::json::{arr_of, obj_of, objects, str_of, Obj};
use crate::models::{Artist, Track};
use crate::recommendations::{distinct_by, shuffled, Recommendations};
use crate::rt::{now_ms, run};
use crate::MonoCore;
use serde_json::Value;
use std::collections::{HashMap, HashSet};
use std::sync::{Arc, LazyLock, Mutex};

const TTL: i64 = 30 * 60 * 1000;
const SIZE: usize = 40;

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct Mix {
    pub id: String,
    pub title: String,
    pub subtitle: String,
    pub cover: Option<String>,
    pub kind: String,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct MixPage {
    pub mix: Mix,
    pub tracks: Vec<Track>,
}

static CACHE: LazyLock<Mutex<HashMap<String, (i64, MixPage)>>> = LazyLock::new(Mutex::default);

#[uniffi::export]
pub fn mix_id(kind: String, id: String) -> String {
    format!("{kind}:{id}")
}

pub(crate) fn split_id(id: &str) -> (&str, &str) {
    match id.split_once(':') {
        Some((k @ ("track" | "artist"), rest)) if !rest.is_empty() => (k, rest),
        _ => ("mix", id),
    }
}

pub(crate) fn summary(tracks: &[Track]) -> String {
    let names = distinct_by(tracks.iter().filter_map(|t| t.artists.first()).map(|a| a.name.clone()), |n| n.to_lowercase());
    let head = names.iter().take(3).cloned().collect::<Vec<_>>().join(", ");
    if names.len() > 3 { format!("{head} and more") } else { head }
}

pub(crate) fn parse_legacy(o: &Obj) -> Option<(Option<String>, Option<String>, Option<String>, Vec<Track>)> {
    let tracks: Vec<Track> = objects(arr_of(o, "items")).filter_map(|i| obj_of(i, "item").or(Some(i))).filter_map(parse_track).collect();
    if tracks.is_empty() {
        return None;
    }
    let mix = obj_of(o, "mix");
    let cover = mix.and_then(|m| obj_of(m, "images")).and_then(|i| ["LARGE", "MEDIUM", "SMALL"].iter().find_map(|k| obj_of(i, k).and_then(|x| str_of(x, "url"))));
    Some((mix.and_then(|m| str_of(m, "title")), mix.and_then(|m| str_of(m, "subTitle")), cover, tracks))
}

async fn fetch_track(ctx: &Ctx, id: &str) -> Result<Track> {
    let url = format!("{}/catalog/tracks/{}", ctx.root(), enc(id));
    let res = ctx.http.get(&url).header("Accept", "application/json").send().await?;
    if !res.status().is_success() {
        return Err(CoreError::api(res.status().as_u16(), "Track not found"));
    }
    let v: Value = serde_json::from_str(&res.text().await?)?;
    v.as_object().and_then(parse_track).ok_or_else(|| CoreError::Malformed("Malformed track".into()))
}

async fn fetch_legacy(ctx: &Ctx, id: &str) -> Option<(Option<String>, Option<String>, Option<String>, Vec<Track>)> {
    let url = format!("{}/mix/?id={}", ctx.root(), enc(id));
    let res = ctx.http.get(&url).send().await.ok()?;
    if !res.status().is_success() {
        return None;
    }
    let v: Value = serde_json::from_str(&res.text().await.ok()?).ok()?;
    let o = v.as_object()?;
    parse_legacy(obj_of(o, "data").unwrap_or(o))
}

async fn track_mix(ctx: &Ctx, catalog: &Catalog, recs: &Recommendations, id: &str) -> Result<MixPage> {
    let seed = fetch_track(ctx, id).await?;
    let exclude: HashSet<String> = HashSet::from([seed.id.clone()]);
    let mut tracks = vec![seed.clone()];
    tracks.extend(recs.similar_to_inner(std::slice::from_ref(&seed), &exclude, SIZE - 1, &|_| {}).await);
    if tracks.len() < SIZE / 2 {
        if let Some(a) = seed.artists.iter().find(|a| !a.id.is_empty()) {
            if let Ok(p) = catalog.artist_inner(&a.id).await {
                tracks.extend(p.top_tracks);
            }
        }
    }
    let tracks = distinct_by(tracks.into_iter().filter(|t| t.playable), |t| t.id.clone());
    let mix = Mix { id: mix_id("track".into(), seed.id.clone()), title: format!("{} Mix", seed.title), subtitle: summary(&tracks), cover: seed.artwork.clone(), kind: "track".into() };
    Ok(MixPage { mix, tracks })
}

async fn artist_mix(catalog: &Catalog, recs: &Recommendations, artist: Artist) -> Result<MixPage> {
    let page = catalog.artist_inner(&artist.id).await?;
    let top: Vec<Track> = page.top_tracks.into_iter().filter(|t| t.playable).take(10).collect();
    let seeds: Vec<Track> = top.iter().take(5).cloned().collect();
    let exclude: HashSet<String> = top.iter().map(|t| t.id.clone()).collect();
    let similar = if seeds.is_empty() { vec![] } else { recs.similar_to_inner(&seeds, &exclude, SIZE, &|_| {}).await };
    let mut tracks = shuffled(top.into_iter().take(5).collect());
    tracks.extend(similar);
    let tracks = distinct_by(tracks.into_iter().filter(|t| t.playable), |t| t.id.clone());
    if tracks.is_empty() {
        return Err(CoreError::Malformed("Could not load mix details. No tracks found".into()));
    }
    let name = page.artist.name.clone();
    let mix = Mix { id: mix_id("artist".into(), page.artist.id.clone()), title: format!("{name} Mix"), subtitle: summary(&tracks), cover: page.artist.avatar.clone().or_else(|| tracks[0].artwork.clone()), kind: "artist".into() };
    Ok(MixPage { mix, tracks })
}

async fn load(ctx: &Ctx, catalog: &Catalog, recs: &Recommendations, id: &str, title: Option<String>, subtitle: Option<String>) -> Result<MixPage> {
    match split_id(id) {
        ("track", t) => track_mix(ctx, catalog, recs, t).await,
        ("artist", a) => artist_mix(catalog, recs, Artist { id: a.into(), name: String::new(), avatar: None }).await,
        _ => {
            if let Some((t, s, cover, tracks)) = fetch_legacy(ctx, id).await {
                let cover = cover.or_else(|| tracks[0].artwork.clone());
                let mix = Mix { id: id.into(), title: t.or(title).unwrap_or_else(|| "Mix".into()), subtitle: s.or(subtitle).unwrap_or_else(|| summary(&tracks)), cover, kind: "mix".into() };
                return Ok(MixPage { mix, tracks });
            }
            let query = subtitle.as_deref().and_then(|s| s.split([',', '&']).next()).map(|s| s.trim_end_matches(" and more").trim().to_string()).filter(|s| !s.is_empty());
            let Some(query) = query.or_else(|| title.as_deref().map(|t| t.trim_end_matches(" Mix").trim().to_string()).filter(|s| !s.is_empty())) else {
                return Err(CoreError::Malformed("Could not load mix details. This mix is no longer available".into()));
            };
            let found = catalog.search_inner(&query).await?;
            let artist = found.artists.into_iter().next().ok_or_else(|| CoreError::Malformed("Could not load mix details. This mix is no longer available".into()))?;
            let mut page = artist_mix(catalog, recs, artist).await?;
            page.mix.id = id.into();
            page.mix.kind = "mix".into();
            if let Some(t) = title {
                page.mix.title = t;
            }
            Ok(page)
        }
    }
}

#[uniffi::export]
impl MonoCore {
    pub async fn mix(self: Arc<Self>, id: String, title: Option<String>, subtitle: Option<String>) -> Result<MixPage> {
        if let Some((at, page)) = CACHE.lock().unwrap().get(&id) {
            if now_ms() - at < TTL {
                return Ok(page.clone());
            }
        }
        let (ctx, catalog, recs) = (self.ctx.clone(), self.catalog.clone(), self.recommendations.clone());
        run(async move {
            let page = load(&ctx, &catalog, &recs, &id, title, subtitle).await?;
            let mut c = CACHE.lock().unwrap();
            if c.len() > 30 {
                c.clear();
            }
            c.insert(id, (now_ms(), page.clone()));
            Ok(page)
        })
        .await
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn ids() {
        assert_eq!(split_id("track:12"), ("track", "12"));
        assert_eq!(split_id("artist:9"), ("artist", "9"));
        assert_eq!(split_id("0012abcd"), ("mix", "0012abcd"));
        assert_eq!(split_id("track:"), ("mix", "track:"));
        assert_eq!(mix_id("track".into(), "5".into()), "track:5");
    }

    #[test]
    fn legacy_and_summary() {
        let v = json!({
            "mix": {"title": "My Mix", "subTitle": "A, B", "images": {"MEDIUM": {"url": "m"}}},
            "items": [{"item": {"id": "1", "title": "x", "artistNames": ["A"]}}, {"item": {"id": "2", "title": "y", "artistNames": ["B"]}}, {"item": {"nope": 1}}]
        });
        let (t, s, c, tracks) = parse_legacy(v.as_object().unwrap()).unwrap();
        assert_eq!((t.as_deref(), s.as_deref(), c.as_deref(), tracks.len()), (Some("My Mix"), Some("A, B"), Some("m"), 2));
        assert!(parse_legacy(json!({"items": []}).as_object().unwrap()).is_none());
        assert_eq!(summary(&tracks), "A, B");
        let many: Vec<Track> = ["A", "B", "a", "C", "D"]
            .iter()
            .map(|n| parse_track(json!({"id": n, "title": "t", "artistNames": [n]}).as_object().unwrap()).unwrap())
            .collect();
        assert_eq!(summary(&many), "A, B, C and more");
    }
}
