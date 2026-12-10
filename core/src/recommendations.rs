use crate::catalog::{parse_album, parse_track, Catalog};
use crate::error::Result;
use crate::http::{enc_component, Ctx};
use crate::json::{arr_of, content_of, long_of, objects, obj_of, Obj};
use crate::lyrics::norm;
use crate::models::*;
use crate::rt::{now_ms, run_ok};
use futures::future::join_all;
use indexmap::IndexMap;
use rand::seq::SliceRandom;
use regex::Regex;
use serde_json::Value;
use std::collections::{HashMap, HashSet};
use std::future::Future;
use std::hash::Hash;
use std::sync::{Arc, LazyLock, Mutex};
use tokio::sync::Semaphore;

const DEEZER: &str = "https://api.deezer.com";
const EXPLORE: &str = "https://cache12345.opsectron3000.workers.dev";
const TTL: i64 = 30 * 60_000;
static COMPILATION: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(?i)\b(best of|greatest hits|gold|essential|collection|anthology|hits|live|unplugged|b-sides)\b").unwrap()
});

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct Genre {
    pub id: i32,
    pub name: String,
}

#[derive(Debug, Clone, PartialEq)]
pub struct Explore {
    pub new_albums: Vec<Album>,
    pub albums: Vec<Album>,
    pub tracks: Vec<Track>,
}

#[uniffi::export(with_foreign)]
pub trait TrackBatchListener: Send + Sync {
    fn on_batch(&self, tracks: Vec<Track>);
}

struct Candidate {
    id: i64,
    title: String,
    artist: String,
    duration_sec: i64,
}

#[derive(uniffi::Object)]
pub struct Recommendations {
    ctx: Arc<Ctx>,
    catalog: Arc<Catalog>,
    artist_ids: Mutex<HashMap<String, i64>>,
    matches: Mutex<IndexMap<i64, Option<Track>>>,
    radios: Mutex<HashMap<i64, (i64, Vec<Obj>)>>,
    gate: Semaphore,
    net: Semaphore,
    album_matches: Mutex<IndexMap<i64, Option<Album>>>,
    artist_matches: Mutex<IndexMap<String, Option<Artist>>>,
    memo: Mutex<IndexMap<String, (i64, Arc<Obj>)>>,
}

pub(crate) fn shuffled<T>(mut v: Vec<T>) -> Vec<T> {
    v.shuffle(&mut rand::rng());
    v
}

pub(crate) fn distinct_by<T, K: Hash + Eq>(v: impl IntoIterator<Item = T>, key: impl Fn(&T) -> K) -> Vec<T> {
    let mut seen = HashSet::new();
    v.into_iter().filter(|x| seen.insert(key(x))).collect()
}

fn interleave<T: Clone>(lists: &[Vec<T>]) -> Vec<T> {
    let max = lists.iter().map(Vec::len).max().unwrap_or(0);
    let mut out = Vec::new();
    for i in 0..max {
        for l in lists {
            if let Some(x) = l.get(i) {
                out.push(x.clone());
            }
        }
    }
    out
}

fn key(artist: &str, title: &str) -> String {
    format!("{}|{}", norm(artist), norm(title))
}

fn items(o: &Obj) -> Vec<Obj> {
    objects(arr_of(o, "data")).cloned().collect()
}

fn release_time(o: &Obj) -> i64 {
    content_of(o, "release_date")
        .and_then(|d| chrono::NaiveDate::parse_from_str(&d, "%Y-%m-%d").ok())
        .map(|d| (d - chrono::NaiveDate::from_ymd_opt(1970, 1, 1).unwrap()).num_days() * 86_400_000)
        .unwrap_or(0)
}

fn candidate(o: &Obj) -> Option<Candidate> {
    let id = long_of(o, "id")?;
    let title = content_of(o, "title_short").or_else(|| content_of(o, "title"))?;
    let artist = obj_of(o, "artist").and_then(|a| content_of(a, "name"))?;
    Some(Candidate { id, title, artist, duration_sec: long_of(o, "duration").unwrap_or(0) })
}

fn artist_ok(names: &[ArtistRef], want: &str) -> bool {
    names.iter().any(|a| {
        let n = norm(&a.name);
        !n.is_empty() && (n == want || n.contains(want) || want.contains(n.as_str()))
    })
}

fn first_artist_lower(t: &Track) -> Option<String> {
    t.artists.first().map(|a| a.name.to_lowercase())
}

fn trim_cache<K: Hash + Eq, V>(m: &mut IndexMap<K, V>, max: usize, drop: usize) {
    if m.len() > max {
        m.drain(..drop);
    }
}

async fn gather<T, F>(limit: usize, work: Vec<F>, key: impl Fn(&T) -> String, on_found: &(dyn Fn(T) + Send + Sync)) -> Vec<T>
where
    T: Clone,
    F: Future<Output = Option<T>>,
{
    let out = Mutex::new((Vec::<T>::new(), HashSet::<String>::new()));
    join_all(work.into_iter().map(|w| async {
        if let Some(v) = w.await {
            let mut g = out.lock().unwrap();
            if g.0.len() < limit && g.1.insert(key(&v)) {
                g.0.push(v.clone());
                on_found(v);
            }
        }
    }))
    .await;
    out.into_inner().unwrap().0
}

impl Recommendations {
    pub fn new(ctx: Arc<Ctx>, catalog: Arc<Catalog>) -> Self {
        Recommendations {
            ctx,
            catalog,
            artist_ids: Mutex::default(),
            matches: Mutex::default(),
            radios: Mutex::default(),
            gate: Semaphore::new(4),
            net: Semaphore::new(4),
            album_matches: Mutex::default(),
            artist_matches: Mutex::default(),
            memo: Mutex::default(),
        }
    }

    async fn get(&self, url: &str) -> Result<Option<Obj>> {
        let res = self.ctx.http.get(url).send().await?;
        if !res.status().is_success() {
            return Ok(None);
        }
        let text = res.text().await?;
        let v: Value = serde_json::from_str(&text)?;
        Ok(match v {
            Value::Object(o) if !o.contains_key("error") => Some(o),
            _ => None,
        })
    }

    async fn cached(&self, url: &str) -> Arc<Obj> {
        let now = now_ms();
        if let Some((t, v)) = self.memo.lock().unwrap().get(url) {
            if now - t < TTL {
                return v.clone();
            }
        }
        let fetched = {
            let _p = self.net.acquire().await;
            self.get(url).await.ok().flatten()
        };
        let Some(v) = fetched else { return Arc::new(Obj::new()) };
        let v = Arc::new(v);
        let mut m = self.memo.lock().unwrap();
        m.shift_remove(url);
        m.insert(url.to_string(), (now, v.clone()));
        trim_cache(&mut m, 300, 60);
        v
    }

    async fn artist_id(&self, seed: &Track) -> Result<Option<i64>> {
        let Some(name) = seed.artists.first().map(|a| a.name.clone()) else { return Ok(None) };
        let cache_key = name.to_lowercase();
        if let Some(id) = self.artist_ids.lock().unwrap().get(&cache_key) {
            return Ok(Some(*id));
        }
        let mut id = None;
        if let Some(isrc) = seed.isrc.as_deref().filter(|i| !i.trim().is_empty()) {
            id = self.get(&format!("{DEEZER}/track/isrc:{isrc}")).await?.and_then(|o| obj_of(&o, "artist").and_then(|a| long_of(a, "id")));
        }
        if id.is_none() {
            let url = format!("{DEEZER}/search/artist?q={}&limit=5", enc_component(&name));
            let list = self.get(&url).await?.map(|o| items(&o)).unwrap_or_default();
            let want = norm(&name);
            id = list
                .iter()
                .find(|o| norm(&content_of(o, "name").unwrap_or_default()) == want)
                .or(list.first())
                .and_then(|o| long_of(o, "id"));
        }
        let Some(id) = id else { return Ok(None) };
        self.artist_ids.lock().unwrap().insert(cache_key, id);
        Ok(Some(id))
    }

    async fn radio(&self, artist: i64) -> Result<Vec<Obj>> {
        let now = now_ms();
        if let Some((t, l)) = self.radios.lock().unwrap().get(&artist) {
            if now - t < 3 * 3_600_000 {
                return Ok(l.clone());
            }
        }
        let list = self.get(&format!("{DEEZER}/artist/{artist}/radio?limit=40")).await?.map(|o| items(&o)).unwrap_or_default();
        self.radios.lock().unwrap().insert(artist, (now, list.clone()));
        Ok(list)
    }

    async fn seed_ids(&self, seeds: &[Track], n: usize) -> Vec<i64> {
        let seed_artists: Vec<&Track> = distinct_by(seeds.iter(), |t| first_artist_lower(t)).into_iter().take(n).collect();
        let ids = join_all(seed_artists.iter().map(|t| self.artist_id(t))).await;
        distinct_by(ids.into_iter().filter_map(|r| r.ok().flatten()), |i| *i)
    }

    async fn match_track(&self, c: &Candidate) -> Result<Option<Track>> {
        if let Some(m) = self.matches.lock().unwrap().get(&c.id) {
            return Ok(m.clone());
        }
        let results = self.catalog.search_inner(&format!("{} {}", c.artist, c.title)).await?;
        let mut pool = Vec::new();
        if let Some(TopResult::OfTrack { track }) = results.top {
            pool.push(track);
        }
        pool.extend(results.tracks);
        let want_title = norm(&c.title);
        let want_artist = norm(&c.artist);
        let best = pool.into_iter().filter(|t| t.playable).find(|t| {
            let dur_ok = c.duration_sec <= 0 || t.duration_ms <= 0 || (t.duration_ms / 1000 - c.duration_sec).abs() <= 6;
            norm(&t.title) == want_title && artist_ok(&t.artists, &want_artist) && dur_ok
        });
        let mut m = self.matches.lock().unwrap();
        m.insert(c.id, best.clone());
        trim_cache(&mut m, 1500, 300);
        Ok(best)
    }

    async fn gated_match(&self, c: &Candidate) -> Option<Track> {
        let _p = self.gate.acquire().await;
        self.match_track(c).await.ok().flatten()
    }

    async fn match_album(&self, o: &Obj, artist: &str) -> Option<Album> {
        let id = long_of(o, "id")?;
        let title = content_of(o, "title")?;
        if let Some(m) = self.album_matches.lock().unwrap().get(&id) {
            return m.clone();
        }
        let results = {
            let _p = self.gate.acquire().await;
            self.catalog.search_inner(&format!("{artist} {title}")).await.ok()?
        };
        let mut pool = Vec::new();
        if let Some(TopResult::OfAlbum { album }) = results.top {
            pool.push(album);
        }
        pool.extend(results.albums);
        let want_title = norm(&title);
        let want_artist = norm(artist);
        let by_artist: Vec<Album> = pool.into_iter().filter(|a| artist_ok(&a.artists, &want_artist)).collect();
        let best = by_artist.iter().find(|a| norm(&a.title) == want_title).or_else(|| {
            by_artist.iter().find(|a| {
                let t = norm(&a.title);
                !t.is_empty() && !want_title.is_empty() && (t.contains(&want_title) || want_title.contains(t.as_str()))
            })
        });
        let best = best.cloned();
        let mut m = self.album_matches.lock().unwrap();
        m.insert(id, best.clone());
        trim_cache(&mut m, 800, 200);
        best
    }

    async fn match_artist(&self, name: &str) -> Option<Artist> {
        let want = norm(name);
        if want.is_empty() {
            return None;
        }
        if let Some(m) = self.artist_matches.lock().unwrap().get(&want) {
            return m.clone();
        }
        let results = {
            let _p = self.gate.acquire().await;
            self.catalog.search_inner(name).await.ok()?
        };
        let mut pool = Vec::new();
        if let Some(TopResult::OfArtist { artist }) = results.top {
            pool.push(artist);
        }
        pool.extend(results.artists);
        let best = pool.into_iter().find(|a| norm(&a.name) == want);
        let mut m = self.artist_matches.lock().unwrap();
        m.insert(want, best.clone());
        trim_cache(&mut m, 800, 200);
        best
    }

    async fn match_albums(&self, list: Vec<Obj>, limit: usize, on_found: &(dyn Fn(Album) + Send + Sync)) -> Vec<Album> {
        let work: Vec<_> = list
            .into_iter()
            .take(limit * 3 / 2)
            .map(|o| async move {
                let name = obj_of(&o, "artist").and_then(|a| content_of(a, "name"))?;
                self.match_album(&o, &name).await
            })
            .collect();
        gather(limit, work, |a| a.id.clone(), on_found).await
    }

    pub async fn similar_to_inner(&self, seeds: &[Track], exclude: &HashSet<String>, limit: usize, on_batch: &(dyn Fn(Vec<Track>) + Send + Sync)) -> Vec<Track> {
        let ids = self.seed_ids(seeds, 3).await;
        if ids.is_empty() {
            return vec![];
        }
        let lists: Vec<Vec<Obj>> = join_all(ids.iter().map(|id| async move { shuffled(self.radio(*id).await.unwrap_or_default()) })).await;
        let seed_keys: HashSet<String> = seeds.iter().map(|t| key(&t.artists.first().map(|a| a.name.clone()).unwrap_or_default(), &t.title)).collect();
        let mut seen = HashSet::new();
        let candidates: Vec<Candidate> = interleave(&lists)
            .iter()
            .filter_map(candidate)
            .filter(|c| {
                let k = key(&c.artist, &c.title);
                !seed_keys.contains(&k) && seen.insert(k)
            })
            .collect();
        let mut out: Vec<Track> = Vec::new();
        for chunk in candidates.chunks(6) {
            if out.len() >= limit {
                break;
            }
            let found = join_all(chunk.iter().map(|c| self.gated_match(c))).await;
            let mut fresh: Vec<Track> = Vec::new();
            for t in found.into_iter().flatten() {
                if fresh.len() >= limit - out.len() {
                    break;
                }
                if !exclude.contains(&t.id) && !out.iter().any(|o| o.id == t.id) && !crate::blocking::hides_track(&t) {
                    fresh.push(t);
                }
            }
            if !fresh.is_empty() {
                out.extend(fresh.iter().cloned());
                on_batch(fresh);
            }
        }
        out.truncate(limit);
        out
    }

    pub async fn albums_for(&self, seeds: &[Track], exclude: &HashSet<String>, limit: usize, on_found: &(dyn Fn(Album) + Send + Sync)) -> Vec<Album> {
        let ids = self.seed_ids(seeds, 4).await;
        if ids.is_empty() {
            return vec![];
        }
        let related: Vec<Vec<Obj>> =
            join_all(ids.iter().map(|id| async move { shuffled(items(&*self.cached(&format!("{DEEZER}/artist/{id}/related?limit=12")).await)) })).await;
        let mut seen: HashSet<i64> = ids.iter().copied().collect();
        let artists: Vec<Obj> =
            interleave(&related).into_iter().filter(|o| long_of(o, "id").is_some_and(|i| seen.insert(i))).take(limit * 3 / 2).collect();
        let work: Vec<_> = artists
            .into_iter()
            .map(|a| async move {
                let id = long_of(&a, "id")?;
                let name = content_of(&a, "name")?;
                let albums = items(&*self.cached(&format!("{DEEZER}/artist/{id}/albums?limit=25")).await);
                let full: Vec<Obj> = albums
                    .iter()
                    .filter(|o| {
                        content_of(o, "record_type").as_deref() == Some("album")
                            && !COMPILATION.is_match(&content_of(o, "title").unwrap_or_default())
                    })
                    .cloned()
                    .collect();
                let mut pool = if full.is_empty() { albums } else { full };
                pool.sort_by_key(|o| std::cmp::Reverse(long_of(o, "fans").unwrap_or(0)));
                pool.truncate(3);
                if pool.is_empty() {
                    return None;
                }
                let idx = rand::random_range(0..pool.len());
                let mut found = self.match_album(&pool[idx], &name).await;
                if found.is_none() && idx != 0 {
                    found = self.match_album(&pool[0], &name).await;
                }
                found.filter(|a| !exclude.contains(&a.id))
            })
            .collect();
        gather(limit, work, |a| a.id.clone(), on_found).await
    }

    pub async fn similar_artists(&self, seed: &Track, exclude: &HashSet<String>, limit: usize, on_found: &(dyn Fn(Artist) + Send + Sync)) -> Vec<Artist> {
        let Some(id) = self.artist_id(seed).await.ok().flatten() else { return vec![] };
        let related: Vec<Obj> = items(&*self.cached(&format!("{DEEZER}/artist/{id}/related?limit=20")).await).into_iter().take(limit + 4).collect();
        let mut skip = exclude.clone();
        skip.extend(seed.artists.iter().map(|a| a.id.clone()));
        let skip = &skip;
        let work: Vec<_> = related
            .into_iter()
            .map(|a| async move {
                let name = content_of(&a, "name")?;
                let mut m = self.match_artist(&name).await?;
                if m.avatar.is_none() {
                    m.avatar = content_of(&a, "picture_xl").or_else(|| content_of(&a, "picture_big"));
                }
                (!skip.contains(&m.id)).then_some(m)
            })
            .collect();
        gather(limit, work, |a| a.id.clone(), on_found).await
    }

    pub async fn genres_inner(&self) -> Vec<Genre> {
        items(&*self.cached(&format!("{DEEZER}/genre")).await)
            .iter()
            .filter_map(|o| {
                let id = long_of(o, "id")? as i32;
                if id == 0 {
                    None
                } else {
                    content_of(o, "name").map(|name| Genre { id, name })
                }
            })
            .collect()
    }

    pub async fn explore_cached(&self, genre: i32) -> Option<Explore> {
        let o = self.cached(&format!("{EXPLORE}/explore?genre={genre}")).await;
        if o.is_empty() {
            return None;
        }
        let list = |k: &str| objects(arr_of(&o, k)).cloned().collect::<Vec<Obj>>();
        Some(Explore {
            new_albums: list("newAlbums").iter().filter_map(parse_album).collect(),
            albums: list("albums").iter().filter_map(parse_album).collect(),
            tracks: list("tracks").iter().filter_map(parse_track).filter(|t| t.playable).collect(),
        })
    }

    pub async fn explore_new(&self, genre: i32, limit: usize, on_found: &(dyn Fn(Album) + Send + Sync)) -> Vec<Album> {
        let mut chart = items(&*self.cached(&format!("{DEEZER}/chart/{genre}/tracks?limit=40")).await);
        chart.extend(items(&*self.cached(&format!("{DEEZER}/chart/{genre}/albums?limit=40")).await));
        let chart_artists: Vec<Obj> =
            distinct_by(chart.iter().filter_map(|o| obj_of(o, "artist").cloned()), |a| long_of(a, "id")).into_iter().take(16).collect();
        let cutoff = now_ms() - 120 * 24 * 3_600_000;
        let latest = join_all(chart_artists.into_iter().map(|a| async move {
            let id = long_of(&a, "id")?;
            let albums = items(&*self.cached(&format!("{DEEZER}/artist/{id}/albums?limit=25")).await);
            let mut best: Option<Obj> = None;
            for o in albums.into_iter().filter(|o| content_of(o, "record_type").as_deref() != Some("single") && release_time(o) >= cutoff) {
                if best.as_ref().is_none_or(|b| release_time(&o) > release_time(b)) {
                    best = Some(o);
                }
            }
            best.map(|mut o| {
                o.insert("artist".into(), Value::Object(a));
                o
            })
        }))
        .await;
        let mut latest: Vec<Obj> = latest.into_iter().flatten().collect();
        latest.sort_by_key(|o| std::cmp::Reverse(release_time(o)));
        let mut fresh = items(&*self.cached(&format!("{DEEZER}/editorial/{genre}/releases?limit=30")).await);
        fresh.extend(latest);
        fresh.extend(items(&*self.cached(&format!("{DEEZER}/editorial/{genre}/selection")).await));
        self.match_albums(distinct_by(fresh, |o| long_of(o, "id")), limit, on_found).await
    }

    pub async fn explore_albums(&self, genre: i32, limit: usize, on_found: &(dyn Fn(Album) + Send + Sync)) -> Vec<Album> {
        let list = items(&*self.cached(&format!("{DEEZER}/chart/{genre}/albums?limit=40")).await);
        self.match_albums(list, limit, on_found).await
    }

    pub async fn explore_tracks(&self, genre: i32, limit: usize, on_found: &(dyn Fn(Track) + Send + Sync)) -> Vec<Track> {
        let candidates: Vec<Candidate> =
            items(&*self.cached(&format!("{DEEZER}/chart/{genre}/tracks?limit=40")).await).iter().filter_map(candidate).take(limit * 4 / 3).collect();
        let work: Vec<_> = candidates.iter().map(|c| self.gated_match(c)).collect();
        gather(limit, work, |t| t.id.clone(), on_found).await
    }
}

#[uniffi::export]
impl Recommendations {
    pub async fn similar_to(self: Arc<Self>, seeds: Vec<Track>, exclude: Vec<String>, limit: u32, listener: Option<Arc<dyn TrackBatchListener>>) -> Vec<Track> {
        run_ok(async move {
            let exclude: HashSet<String> = exclude.into_iter().collect();
            let cb = move |b: Vec<Track>| {
                if let Some(l) = &listener {
                    l.on_batch(b)
                }
            };
            self.similar_to_inner(&seeds, &exclude, limit as usize, &cb).await
        })
        .await
    }

    pub async fn genres(self: Arc<Self>) -> Vec<Genre> {
        run_ok(async move { self.genres_inner().await }).await
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn helpers() {
        assert_eq!(interleave(&[vec![1, 2, 3], vec![4], vec![5, 6]]), vec![1, 4, 5, 2, 6, 3]);
        assert_eq!(key("The Band (Live)", "Song - Remastered"), "the band|song");
        let o = json!({"release_date": "1970-01-02"});
        assert_eq!(release_time(o.as_object().unwrap()), 86_400_000);
        assert_eq!(release_time(json!({"release_date": "x"}).as_object().unwrap()), 0);
        assert!(COMPILATION.is_match("The Very Best Of Me"));
        assert!(COMPILATION.is_match("LIVE at Wembley"));
        assert!(!COMPILATION.is_match("Golden"));
        let c = candidate(json!({"id": 5, "title": "T", "title_short": "S", "artist": {"name": "A"}}).as_object().unwrap()).unwrap();
        assert_eq!((c.id, c.title.as_str(), c.artist.as_str(), c.duration_sec), (5, "S", "A", 0));
        let mut m: IndexMap<i32, ()> = (0..10).map(|i| (i, ())).collect();
        trim_cache(&mut m, 9, 3);
        assert_eq!(m.keys().next(), Some(&3));
        assert_eq!(distinct_by(vec![(1, 'a'), (2, 'a'), (3, 'b')], |x| x.1), vec![(1, 'a'), (3, 'b')]);
    }
}
