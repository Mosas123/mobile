use crate::rt::spawn;
use serde::de::DeserializeOwned;
use serde::Serialize;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, RwLock};
use std::time::Duration;
use tokio::sync::mpsc;

pub fn read_json<T: DeserializeOwned + Default>(path: &Path) -> T {
    std::fs::read_to_string(path).ok().and_then(|s| serde_json::from_str(&s).ok()).unwrap_or_default()
}

pub fn write_atomic(path: &Path, content: &str) {
    if let Some(dir) = path.parent() {
        let _ = std::fs::create_dir_all(dir);
    }
    let mut tmp = path.as_os_str().to_owned();
    tmp.push(".tmp");
    let tmp = PathBuf::from(tmp);
    if std::fs::write(&tmp, content).is_ok() {
        let _ = std::fs::rename(&tmp, path);
    }
}

fn saver<T: Serialize + Send + 'static>(path: PathBuf, debounce: Duration) -> mpsc::UnboundedSender<T> {
    let (tx, mut rx) = mpsc::unbounded_channel::<T>();
    spawn(async move {
        while let Some(mut latest) = rx.recv().await {
            if debounce.is_zero() {
                while let Ok(n) = rx.try_recv() {
                    latest = n;
                }
            } else {
                while let Ok(Some(n)) = tokio::time::timeout(debounce, rx.recv()).await {
                    latest = n;
                }
            }
            if let Ok(s) = serde_json::to_string(&latest) {
                let p = path.clone();
                let _ = tokio::task::spawn_blocking(move || write_atomic(&p, &s)).await;
            }
        }
    });
    tx
}

pub struct JsonFile<T> {
    value: RwLock<T>,
    tx: mpsc::UnboundedSender<T>,
}

impl<T: Clone + Serialize + DeserializeOwned + Default + Send + Sync + 'static> JsonFile<T> {
    pub fn load(path: PathBuf) -> Self {
        let value = read_json(&path);
        JsonFile { value: RwLock::new(value), tx: saver(path, Duration::ZERO) }
    }

    pub fn read<R>(&self, f: impl FnOnce(&T) -> R) -> R {
        f(&self.value.read().unwrap())
    }

    pub fn update(&self, f: impl FnOnce(&mut T) -> bool) {
        let mut v = self.value.write().unwrap();
        if f(&mut v) {
            let _ = self.tx.send(v.clone());
        }
    }

    pub fn set(&self, value: T) {
        self.update(|v| {
            *v = value;
            true
        })
    }
}

pub type Observer<T> = Box<dyn Fn(&T, &T) + Send + Sync>;

pub struct Store<T> {
    state: Mutex<(Arc<T>, u64)>,
    tx: mpsc::UnboundedSender<Arc<T>>,
    observers: RwLock<Vec<Observer<T>>>,
}

impl<T: Clone + PartialEq + Serialize + DeserializeOwned + Default + Send + Sync + 'static> Store<T> {
    pub fn load(path: PathBuf, debounce: Duration) -> Self {
        let value: T = read_json(&path);
        Store { state: Mutex::new((Arc::new(value), 0)), tx: saver(path, debounce), observers: RwLock::default() }
    }

    pub fn get(&self) -> Arc<T> {
        self.state.lock().unwrap().0.clone()
    }

    pub fn snapshot(&self) -> (Arc<T>, u64) {
        let s = self.state.lock().unwrap();
        (s.0.clone(), s.1)
    }

    pub fn observe(&self, f: Observer<T>) {
        self.observers.write().unwrap().push(f);
    }

    pub fn update(&self, f: impl FnOnce(&T) -> Option<T>) -> bool {
        let (old, new) = {
            let mut s = self.state.lock().unwrap();
            let Some(next) = f(&s.0) else { return false };
            if next == *s.0 {
                return false;
            }
            let old = std::mem::replace(&mut s.0, Arc::new(next));
            s.1 += 1;
            let _ = self.tx.send(s.0.clone());
            (old, s.0.clone())
        };
        for o in self.observers.read().unwrap().iter() {
            o(&old, &new);
        }
        true
    }
}
