use crate::library::Library;
use crate::listener::CoreListener;
use crate::models::*;
use crate::playlists::Playlists;
use crate::recommendations::{distinct_by, shuffled, Genre, Recommendations};
use crate::rt::{now_ms, spawn};
use std::collections::{HashMap, HashSet};
use std::future::Future;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use tokio::task::JoinHandle;

const TTL: i64 = 30 * 60_000;

pub trait ShelfOf: Clone + Send + 'static {
    type Item: Clone + Send + Sync + 'static;
    fn make(items: Vec<Self::Item>, loading: bool, failed: bool, at: i64) -> Self;
    fn items(&self) -> &Vec<Self::Item>;
    fn items_mut(&mut self) -> &mut Vec<Self::Item>;
    fn loading(&self) -> bool;
    fn at(&self) -> i64;
    fn set_flags(&mut self, loading: bool, failed: bool);
}

macro_rules! shelf {
    ($name:ident, $t:ty) => {
        #[derive(Debug, Clone, Default, PartialEq, uniffi::Record)]
        pub struct $name {
            pub items: Vec<$t>,
            pub loading: bool,
            pub failed: bool,
            pub at: i64,
        }

        impl ShelfOf for $name {
            type Item = $t;
            fn make(items: Vec<$t>, loading: bool, failed: bool, at: i64) -> Self {
                $name { items, loading, failed, at }
            }
            fn items(&self) -> &Vec<$t> {
                &self.items
            }
            fn items_mut(&mut self) -> &mut Vec<$t> {
                &mut self.items
            }
            fn loading(&self) -> bool {
                self.loading
            }
            fn at(&self) -> i64 {
                self.at
            }
            fn set_flags(&mut self, loading: bool, failed: bool) {
                self.loading = loading;
                self.failed = failed;
            }
        }
    };
}

shelf!(TrackShelf, Track);
shelf!(AlbumShelf, Album);
shelf!(ArtistShelf, Artist);

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct ExploreFeed {
    pub new_albums: AlbumShelf,
    pub tracks: TrackShelf,
    pub albums: AlbumShelf,
}

impl Default for ExploreFeed {
    fn default() -> Self {
        ExploreFeed {
            new_albums: AlbumShelf::make(vec![], true, false, 0),
            tracks: TrackShelf::make(vec![], true, false, 0),
            albums: AlbumShelf::make(vec![], true, false, 0),
        }
    }
}

#[derive(Debug, Clone, Default, PartialEq, uniffi::Record)]
pub struct HomeState {
    pub songs: TrackShelf,
    pub albums: AlbumShelf,
    pub artists: ArtistShelf,
    pub genres: Vec<Genre>,
    pub explore: HashMap<i32, ExploreFeed>,
    pub revision: u64,
}

#[derive(uniffi::Object)]
pub struct Home {
    recs: Arc<Recommendations>,
    library: Arc<Library>,
    playlists: Arc<Playlists>,
    listener: Arc<dyn CoreListener>,
    state: Mutex<HomeState>,
    jobs: Mutex<HashMap<String, JoinHandle<()>>>,
    seeds: Mutex<Option<Vec<Track>>>,
    explore_at: Mutex<HashMap<i32, i64>>,
}

fn stale(at: i64) -> bool {
    now_ms() - at > TTL
}

type Sel<S> = fn(&mut HomeState) -> &mut S;
type ESel<S> = fn(&mut ExploreFeed) -> &mut S;

impl Home {
    pub fn new(recs: Arc<Recommendations>, library: Arc<Library>, playlists: Arc<Playlists>, listener: Arc<dyn CoreListener>) -> Self {
        Home {
            recs,
            library,
            playlists,
            listener,
            state: Mutex::default(),
            jobs: Mutex::default(),
            seeds: Mutex::default(),
            explore_at: Mutex::default(),
        }
    }

    fn update(&self, f: impl FnOnce(&mut HomeState)) {
        let snapshot = {
            let mut s = self.state.lock().unwrap();
            let before = s.clone();
            f(&mut s);
            if *s == before {
                return;
            }
            s.revision += 1;
            s.clone()
        };
        self.listener.on_home(crate::blocking::filter_home(snapshot));
    }

    fn seeds(&self, fresh: bool) -> Vec<Track> {
        let mut cached = self.seeds.lock().unwrap();
        if let Some(s) = cached.as_ref().filter(|s| !fresh && !s.is_empty()) {
            return s.clone();
        }
        let lib = self.library.get();
        let list_tracks: Vec<Track> =
            shuffled(self.playlists.get().playlists.iter().flat_map(|p| p.tracks.iter().map(|t| t.track.clone())).collect()).into_iter().take(20).collect();
        let liked: Vec<Track> = shuffled(lib.liked.iter().map(|t| t.track.clone()).collect()).into_iter().take(20).collect();
        let recent = lib.history.iter().take(10).map(|t| t.track.clone());
        let s = shuffled(distinct_by(list_tracks.into_iter().chain(liked).chain(recent), |t| t.id.clone()));
        *cached = Some(s.clone());
        s
    }

    fn known_tracks(&self) -> HashSet<String> {
        let lib = self.library.get();
        let mut out: HashSet<String> = lib.liked.iter().chain(lib.history.iter()).map(|t| t.track.id.clone()).collect();
        for p in &self.playlists.get().playlists {
            out.extend(p.tracks.iter().map(|t| t.track.id.clone()));
        }
        out
    }

    fn job_active(&self, key: &str) -> bool {
        self.jobs.lock().unwrap().get(key).is_some_and(|j| !j.is_finished())
    }

    fn launch(&self, key: String, force: bool, fut: impl Future<Output = ()> + Send + 'static) {
        let mut jobs = self.jobs.lock().unwrap();
        if !force && jobs.get(&key).is_some_and(|j| !j.is_finished()) {
            return;
        }
        if let Some(j) = jobs.remove(&key) {
            j.abort();
        }
        jobs.insert(key, spawn(fut));
    }

    async fn stream<S, F, Fut>(self: &Arc<Self>, sel: Sel<S>, block: F)
    where
        S: ShelfOf,
        F: FnOnce(Arc<dyn Fn(Vec<S::Item>) + Send + Sync>) -> Fut,
        Fut: Future<Output = Vec<S::Item>>,
    {
        let first = Arc::new(AtomicBool::new(true));
        self.update(|s| sel(s).set_flags(true, false));
        let me = self.clone();
        let f = first.clone();
        let emit: Arc<dyn Fn(Vec<S::Item>) + Send + Sync> = Arc::new(move |batch: Vec<S::Item>| {
            if batch.is_empty() {
                return;
            }
            let replace = f.swap(false, Ordering::SeqCst);
            me.update(|s| {
                let items = sel(s).items_mut();
                if replace {
                    *items = batch;
                } else {
                    items.extend(batch);
                }
            });
        });
        let list = block(emit).await;
        let none = first.load(Ordering::SeqCst);
        self.update(|s| {
            let sh = sel(s);
            let items = if none { list } else { sh.items().clone() };
            *sh = S::make(items, false, false, now_ms());
        });
    }

    fn put(&self, genre: i32, f: impl FnOnce(&mut ExploreFeed)) {
        self.update(|s| f(s.explore.entry(genre).or_default()))
    }

    async fn section<S, F, Fut>(self: &Arc<Self>, genre: i32, sel: ESel<S>, load: F)
    where
        S: ShelfOf,
        F: FnOnce(Arc<dyn Fn(S::Item) + Send + Sync>) -> Fut,
        Fut: Future<Output = Vec<S::Item>>,
    {
        self.put(genre, |e| *sel(e) = S::make(vec![], true, false, 0));
        let me = self.clone();
        let found: Arc<dyn Fn(S::Item) + Send + Sync> = Arc::new(move |v: S::Item| me.put(genre, |e| sel(e).items_mut().push(v)));
        load(found).await;
        self.put(genre, |e| {
            let sh = sel(e);
            *sh = S::make(sh.items().clone(), false, false, now_ms());
        });
    }

    fn refresh_songs_inner(self: &Arc<Self>, fresh: bool) {
        let me = self.clone();
        self.launch("songs".into(), true, async move {
            let s = me.seeds(fresh);
            if s.is_empty() {
                return;
            }
            let known = me.known_tracks();
            let recs = me.recs.clone();
            me.stream(|h| &mut h.songs, |emit| async move { recs.similar_to_inner(&s, &known, 20, &*emit).await }).await;
        });
    }

    fn refresh_albums_inner(self: &Arc<Self>, fresh: bool) {
        let me = self.clone();
        self.launch("albums".into(), true, async move {
            let s = shuffled(me.seeds(fresh));
            if s.is_empty() {
                return;
            }
            let saved: HashSet<String> = me.library.get().albums.iter().map(|a| a.album.id.clone()).collect();
            let recs = me.recs.clone();
            me.stream(|h| &mut h.albums, |emit| async move {
                let one = move |a: Album| emit(vec![a]);
                recs.albums_for(&s, &saved, 12, &one).await
            })
            .await;
        });
    }

    fn refresh_artists_inner(self: &Arc<Self>, fresh: bool) {
        let me = self.clone();
        self.launch("artists".into(), true, async move {
            let pool: Vec<Track> = me.seeds(fresh).into_iter().filter(|t| t.artists.iter().any(|a| !a.id.is_empty())).collect();
            if pool.is_empty() {
                return;
            }
            let followed: HashSet<String> = me.library.get().artists.iter().map(|a| a.artist.id.clone()).collect();
            let recs = me.recs.clone();
            me.stream(|h| &mut h.artists, |emit| async move {
                let one = move |a: Artist| emit(vec![a]);
                let mut acc: Vec<Artist> = Vec::new();
                let seeds: Vec<Track> = distinct_by(shuffled(pool), |t| t.artists.first().map(|a| a.id.clone())).into_iter().take(3).collect();
                for seed in seeds {
                    let mut skip = followed.clone();
                    skip.extend(acc.iter().map(|a| a.id.clone()));
                    let found = recs.similar_artists(&seed, &skip, 12usize.saturating_sub(acc.len()), &one).await;
                    acc.extend(found);
                    if acc.len() >= 6 {
                        break;
                    }
                }
                acc
            })
            .await;
        });
    }
}

#[uniffi::export]
impl Home {
    pub fn state(&self) -> HomeState {
        crate::blocking::filter_home(self.state.lock().unwrap().clone())
    }

    pub fn ensure(self: Arc<Self>) {
        if self.seeds(false).is_empty() {
            return;
        }
        let s = self.state();
        if stale(s.songs.at) && !s.songs.loading {
            self.refresh_songs_inner(false);
        }
        if stale(s.albums.at) && !s.albums.loading {
            self.refresh_albums_inner(false);
        }
        if stale(s.artists.at) && !s.artists.loading {
            self.refresh_artists_inner(false);
        }
    }

    pub fn refresh_songs(self: Arc<Self>) {
        self.refresh_songs_inner(true)
    }

    pub fn refresh_albums(self: Arc<Self>) {
        self.refresh_albums_inner(true)
    }

    pub fn refresh_artists(self: Arc<Self>) {
        self.refresh_artists_inner(true)
    }

    pub fn ensure_genres(self: Arc<Self>) {
        if !self.state.lock().unwrap().genres.is_empty() {
            return;
        }
        let me = self.clone();
        self.launch("genres".into(), false, async move {
            let g = me.recs.genres_inner().await;
            me.update(|s| s.genres = g);
        });
    }

    pub fn ensure_explore(self: Arc<Self>, genre: i32, force: bool) {
        let current = self.state.lock().unwrap().explore.contains_key(&genre);
        let at = self.explore_at.lock().unwrap().get(&genre).copied().unwrap_or(0);
        let key = format!("explore{genre}");
        if !force && current && (!stale(at) || self.job_active(&key)) {
            return;
        }
        self.explore_at.lock().unwrap().insert(genre, now_ms());
        self.put(genre, |_| {});
        let me = self.clone();
        self.launch(key, true, async move {
            let cached = me.recs.explore_cached(genre).await;
            if let Some(c) = cached.as_ref().filter(|c| c.new_albums.len() + c.tracks.len() + c.albums.len() >= 12) {
                let t = now_ms();
                let feed = ExploreFeed {
                    new_albums: AlbumShelf::make(c.new_albums.clone(), false, false, t),
                    tracks: TrackShelf::make(c.tracks.clone(), false, false, t),
                    albums: AlbumShelf::make(c.albums.clone(), false, false, t),
                };
                me.put(genre, |e| *e = feed);
                return;
            }
            let seeded = cached.map(|c| c.new_albums).unwrap_or_default();
            let recs = me.recs.clone();
            let new_albums = me.section(genre, |e| &mut e.new_albums, {
                let recs = recs.clone();
                move |found| async move {
                    for a in &seeded {
                        found(a.clone());
                    }
                    let known: HashSet<String> = seeded.iter().map(|a| a.id.clone()).collect();
                    let cb = move |a: Album| {
                        if !known.contains(&a.id) {
                            found(a)
                        }
                    };
                    let mut out = seeded.clone();
                    out.extend(recs.explore_new(genre, 12, &cb).await);
                    out
                }
            });
            let tracks = me.section(genre, |e| &mut e.tracks, {
                let recs = recs.clone();
                move |found| async move { recs.explore_tracks(genre, 20, &*found).await }
            });
            let albums = me.section(genre, |e| &mut e.albums, move |found| async move { recs.explore_albums(genre, 12, &*found).await });
            tokio::join!(new_albums, tracks, albums);
        });
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn explore_defaults_loading() {
        let e = ExploreFeed::default();
        assert!(e.new_albums.loading && e.tracks.loading && e.albums.loading);
        assert!(!HomeState::default().songs.loading);
        assert!(stale(0));
    }
}
